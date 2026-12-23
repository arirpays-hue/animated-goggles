@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

data class SonifyNotificationPrefs(
    val wifiOnlyChecks: Boolean = false,
    val checkIntervalHours: Int = 4,
    val quietHoursEnabled: Boolean = false,
    val maxReleaseAgeDays: Int = 14
)

data class SonifyNotificationsUiState(
    val prefs: SonifyNotificationPrefs = SonifyNotificationPrefs(),
    val hasRuntimePermission: Boolean = true,
    val areSystemNotificationsEnabled: Boolean = true,
    val isCheckingNow: Boolean = false,
    val lastCheckAtMs: Long = 0L,
    val lastDispatchedCount: Int = 0,
    val statusHe: String = "",
    val statusEn: String = ""
) {
    val canPostNotifications: Boolean
        get() = hasRuntimePermission && areSystemNotificationsEnabled

    fun statusText(isEn: Boolean): String = if (isEn) statusEn else statusHe
}

/**
 * Central Notifications & Notification-Permissions Engine for Sonify:
 * - Single source of truth for New Release, Concert, Podcast, and App Update alerts.
 * - Strict release-date verification (iTunes official releaseDate + YouTube player publishDate):
 *   NEVER notifies on tracks older than the configured recency window (default 14 days) or without a verified date.
 * - Strict already-heard & library exclusion (recentTracks, likedTracks, playlists, playCounts, offline, hidden, snoozed, currentTrack)
 *   matched by BOTH track ID and canonical normalized (artist + title) signature.
 * - Atomic concurrency lock + timestamped persistent seen-history prevents double notifications completely.
 */
object SonifyNotificationsEngine {
    private const val PREF_NAME = "sonify_notifications_engine_v1"

    const val CH_NEW_RELEASES = "sonify_ch_new_releases"
    const val CH_CONCERTS = "sonify_ch_concerts"
    const val CH_PODCASTS = "sonify_ch_podcasts"
    const val CH_UPDATES = "sonify_app_updates_channel"
    const val CH_UPDATE_DOWNLOAD = "sonify_app_update_progress_channel"
    const val CH_GENERAL = "sonify_ch_general"

    private const val NOTIF_ID_TEST = 12001
    private const val NOTIF_ID_RELEASE_BASE = 12100
    private const val NOTIF_ID_CONCERT_BASE = 12200
    private const val NOTIF_ID_PODCAST_BASE = 12300
    private const val NOTIF_ID_UPDATE = 11099
    private const val NOTIF_ID_UPDATE_PROGRESS = 11100
    private const val NOTIF_ID_UPDATE_READY = 11101

    private const val KEY_SEEN_RELEASES_V2 = "seen_release_history_v2"
    private const val KEY_SEEN_PODCASTS_V2 = "seen_podcast_history_v2"
    private const val KEY_SEEN_CONCERTS_V2 = "seen_concert_history_v2"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null
    private var activeCheckJob: Job? = null
    private val checkInFlight = AtomicBoolean(false)

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(14, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val _state = MutableStateFlow(SonifyNotificationsUiState())
    val state: StateFlow<SonifyNotificationsUiState> = _state.asStateFlow()

    @Volatile private var loaded = false

    private val junkReleaseTerms = listOf(
        "karaoke", "tribute", "ringtone", "8d audio", "slowed", "reverb",
        "sped up", "speed up", "nightcore", "bass boosted", "reaction",
        "tutorial", "piano cover", "guitar cover", "drum cover", "cover by",
        "fan made", "teaser", "trailer", "snippet", "leaked", "type beat",
        "קריוקי", "קאבר", "תגובה", "טריילר", "הצצה", "פלייבק"
    )

    private data class VerifiedReleaseCandidate(
        val track: Track,
        val displayArtist: String,
        val displayTitle: String,
        val releaseEpochMs: Long,
        val canonicalSig: String
    )

    private data class UserKnownTrackIndex(
        val ids: Set<String>,
        val sigs: Set<String>,
        val playedEpisodeIds: Set<String>
    )

    fun hasRuntimePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context.applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun areSystemNotificationsEnabled(context: Context): Boolean {
        return runCatching {
            NotificationManagerCompat.from(context.applicationContext).areNotificationsEnabled()
        }.getOrDefault(true)
    }

    fun canPostNotifications(context: Context): Boolean =
        hasRuntimePermission(context) && areSystemNotificationsEnabled(context)

    fun isChannelEnabled(context: Context, channelId: String): Boolean {
        if (!canPostNotifications(context)) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return runCatching {
            val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val ch = nm?.getNotificationChannel(channelId)
            ch == null || ch.importance != NotificationManager.IMPORTANCE_NONE
        }.getOrDefault(true)
    }

    fun openAppNotificationSettings(context: Context) {
        val appCtx = context.applicationContext
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, appCtx.packageName)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", appCtx.packageName, null)
            }
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appCtx.startActivity(intent) }
    }

    fun openChannelSettings(context: Context, channelId: String) {
        val appCtx = context.applicationContext
        ensureChannels(appCtx)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, appCtx.packageName)
                putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { appCtx.startActivity(intent); true }.getOrDefault(false)) return
        }
        openAppNotificationSettings(appCtx)
    }

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val appCtx = context.applicationContext
        runCatching {
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channels = listOf(
                NotificationChannel(
                    CH_NEW_RELEASES,
                    "שחרורים חדשים • New Releases",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "התראות על שירים ואלבומים חדשים מאמנים שאתה עוקב אחריהם"
                    enableVibration(true)
                },
                NotificationChannel(
                    CH_CONCERTS,
                    "הופעות קרובות • Concerts",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "התראות על הופעות ואירועים חיים של האמנים המובילים שלך"
                    enableVibration(true)
                },
                NotificationChannel(
                    CH_PODCASTS,
                    "פרקי פודקאסט חדשים • Podcasts",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "התראות כשעולה פרק פודקאסט חדש ומומלץ"
                },
                NotificationChannel(
                    CH_UPDATES,
                    "עדכוני אפליקציה • App Updates",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "התראות כשיוצאת גרסה חדשה של OmniBeat וכשההורדה מסתיימת"
                    enableVibration(true)
                },
                NotificationChannel(
                    CH_UPDATE_DOWNLOAD,
                    "התקדמות הורדת עדכון • Update Download Progress",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "פס התקדמות חי בזמן הורדת עדכון ברקע"
                    setSound(null, null)
                    enableVibration(false)
                },
                NotificationChannel(
                    CH_GENERAL,
                    "התראות כלליות • General",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "התראות מערכת ובדיקת התראות"
                    enableVibration(true)
                }
            )
            nm.createNotificationChannels(channels)
        }
    }

    fun ensureLoaded(context: Context): SonifyNotificationPrefs {
        val appCtx = context.applicationContext
        ensureChannels(appCtx)
        if (loaded) {
            refreshPermissionStatus(appCtx)
            return _state.value.prefs
        }
        synchronized(this) {
            if (loaded) return _state.value.prefs
            val sp = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val prefs = SonifyNotificationPrefs(
                wifiOnlyChecks = sp.getBoolean("wifi_only_checks", false),
                checkIntervalHours = sp.getInt("check_interval_hours", 4).coerceIn(1, 24),
                quietHoursEnabled = sp.getBoolean("quiet_hours_enabled", false),
                maxReleaseAgeDays = sp.getInt("max_release_age_days", 14).coerceIn(3, 30)
            )
            val lastCheck = sp.getLong("last_check_ms", 0L)
            _state.update { curState ->
                curState.copy(
                    prefs = prefs,
                    hasRuntimePermission = hasRuntimePermission(appCtx),
                    areSystemNotificationsEnabled = areSystemNotificationsEnabled(appCtx),
                    lastCheckAtMs = lastCheck
                )
            }
            loaded = true
            return prefs
        }
    }

    fun refreshPermissionStatus(context: Context): Boolean {
        val appCtx = context.applicationContext
        val runtimeOk = hasRuntimePermission(appCtx)
        val systemOk = areSystemNotificationsEnabled(appCtx)
        _state.update { curState ->
            curState.copy(
                hasRuntimePermission = runtimeOk,
                areSystemNotificationsEnabled = systemOk
            )
        }
        return runtimeOk && systemOk
    }

    fun updatePrefs(context: Context, transform: (SonifyNotificationPrefs) -> SonifyNotificationPrefs): SonifyNotificationPrefs {
        val appCtx = context.applicationContext
        val cur = ensureLoaded(appCtx)
        val next = transform(cur).let {
            it.copy(
                checkIntervalHours = it.checkIntervalHours.coerceIn(1, 24),
                maxReleaseAgeDays = it.maxReleaseAgeDays.coerceIn(3, 30)
            )
        }
        appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("wifi_only_checks", next.wifiOnlyChecks)
            .putInt("check_interval_hours", next.checkIntervalHours)
            .putBoolean("quiet_hours_enabled", next.quietHoursEnabled)
            .putInt("max_release_age_days", next.maxReleaseAgeDays)
            .apply()
        _state.update { curState -> curState.copy(prefs = next) }
        return next
    }

    fun startPeriodicMonitoring(context: Context, vm: AppViewModel) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        if (monitorJob?.isActive == true) return
        monitorJob = scope.launch {
            delay(14_000L)
            while (true) {
                val cfg = ensureLoaded(appCtx)
                val st = vm.uiState.value
                val anyEnabled = st.settings.notifyNewReleases || st.settings.notifyConcerts || st.settings.notifyPodcasts
                if (anyEnabled && !st.settings.offlineMode && canPostNotifications(appCtx) && !isInQuietHours(cfg)) {
                    val elapsed = System.currentTimeMillis() - _state.value.lastCheckAtMs
                    val intervalMs = cfg.checkIntervalHours * 3_600_000L
                    val wifiOk = !cfg.wifiOnlyChecks || vm.repo.isOnWifi()
                    if (wifiOk && (_state.value.lastCheckAtMs == 0L || elapsed >= intervalMs)) {
                        checkSelectedNotificationsNow(appCtx, vm, manualTrigger = false)
                    }
                }
                delay(20 * 60_000L)
            }
        }
    }

    fun stopPeriodicMonitoring() {
        monitorJob?.cancel()
        monitorJob = null
        activeCheckJob?.cancel()
        checkInFlight.set(false)
    }

    fun onAppForegrounded(context: Context, vm: AppViewModel) {
        val appCtx = context.applicationContext
        val ok = refreshPermissionStatus(appCtx)
        if (!ok) return
        val cfg = ensureLoaded(appCtx)
        val st = vm.uiState.value
        val anyEnabled = st.settings.notifyNewReleases || st.settings.notifyConcerts || st.settings.notifyPodcasts
        if (!anyEnabled || st.settings.offlineMode || isInQuietHours(cfg)) return
        val elapsed = System.currentTimeMillis() - _state.value.lastCheckAtMs
        val intervalMs = cfg.checkIntervalHours * 3_600_000L
        if (elapsed >= intervalMs && (!cfg.wifiOnlyChecks || vm.repo.isOnWifi())) {
            checkSelectedNotificationsNow(appCtx, vm, manualTrigger = false)
        }
    }

    fun onSettingsChanged(context: Context, vm: AppViewModel, prev: AppSettings, next: AppSettings) {
        val appCtx = context.applicationContext
        ensureChannels(appCtx)
        val turnedOnSomething = (next.notifyNewReleases && !prev.notifyNewReleases) ||
            (next.notifyConcerts && !prev.notifyConcerts) ||
            (next.notifyPodcasts && !prev.notifyPodcasts)
        if (!turnedOnSomething) return
        if (!canPostNotifications(appCtx)) {
            _state.update { curState ->
                curState.copy(
                    statusHe = "כדי לקבל התראות בפועל יש לאשר הרשאת התראות במכשיר",
                    statusEn = "Grant notification permission so alerts can be delivered"
                )
            }
            return
        }
        if (!next.offlineMode) {
            checkSelectedNotificationsNow(appCtx, vm, manualTrigger = false)
        }
    }

    fun checkSelectedNotificationsNow(context: Context, vm: AppViewModel, manualTrigger: Boolean) {
        val appCtx = context.applicationContext
        val cfg = ensureLoaded(appCtx)
        val st = vm.uiState.value
        val s = st.settings
        val isEn = st.strings.isEn

        if (!refreshPermissionStatus(appCtx)) {
            _state.update { curState ->
                curState.copy(
                    isCheckingNow = false,
                    statusHe = "חסרה הרשאת התראות — לחץ על 'אשר הרשאת התראות' למעלה",
                    statusEn = "Notification permission missing — tap 'Grant Notification Permission' above"
                )
            }
            if (manualTrigger) {
                vm.notifyStatus(
                    if (isEn) "Please grant notification permission first"
                    else "יש לאשר קודם הרשאת התראות כדי לקבל התרעות"
                )
            }
            return
        }

        val anyEnabled = s.notifyNewReleases || s.notifyConcerts || s.notifyPodcasts
        if (!anyEnabled) {
            _state.update { curState ->
                curState.copy(
                    isCheckingNow = false,
                    statusHe = "לא נבחרה אף אפשרות התראה — הפעל לפחות מתג אחד",
                    statusEn = "No alert categories enabled — enable at least one toggle"
                )
            }
            if (manualTrigger) {
                vm.notifyStatus(
                    if (isEn) "Turn on at least one notification option first"
                    else "הפעל לפחות אפשרות התראה אחת קודם"
                )
            }
            return
        }

        if (s.offlineMode) {
            _state.update { curState ->
                curState.copy(
                    isCheckingNow = false,
                    statusHe = "מצב אופליין פעיל — בדיקת התראות רשת מושהית",
                    statusEn = "Offline Mode active — network alert checks paused"
                )
            }
            if (manualTrigger) {
                vm.notifyStatus(if (isEn) "Disable Offline Mode to check alerts" else "כבה מצב אופליין כדי לבדוק התראות חדשות")
            }
            return
        }

        if (!manualTrigger && cfg.wifiOnlyChecks && !vm.repo.isOnWifi()) return
        if (!manualTrigger && isInQuietHours(cfg)) return

        // Atomic single-flight lock: prevents concurrent periodic + foreground + settings checks from double-posting!
        if (!checkInFlight.compareAndSet(false, true)) return

        activeCheckJob?.cancel()
        activeCheckJob = scope.launch {
            try {
                _state.update { curState ->
                    curState.copy(
                        isCheckingNow = true,
                        statusHe = "בודק שחרורים אמיתיים (${cfg.maxReleaseAgeDays} ימים אחרונים), הופעות ופודקאסטים...",
                        statusEn = "Checking verified releases (last ${cfg.maxReleaseAgeDays}d), concerts & podcasts..."
                    )
                }
                val nowMs = System.currentTimeMillis()
                val sp = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                sp.edit().putLong("last_check_ms", nowMs).apply()

                val knownIndex = buildUserKnownTrackIndex(appCtx, st)
                var dispatched = 0
                if (s.notifyNewReleases && isChannelEnabled(appCtx, CH_NEW_RELEASES)) {
                    dispatched += runCatching {
                        checkNewReleasesAndNotify(appCtx, vm, st, sp, cfg, knownIndex, nowMs)
                    }.getOrDefault(0)
                }
                if (s.notifyConcerts && isChannelEnabled(appCtx, CH_CONCERTS)) {
                    dispatched += runCatching {
                        checkConcertsAndNotify(appCtx, st, sp, manualTrigger, nowMs)
                    }.getOrDefault(0)
                }
                if (s.notifyPodcasts && isChannelEnabled(appCtx, CH_PODCASTS)) {
                    dispatched += runCatching {
                        checkPodcastsAndNotify(appCtx, vm, st, sp, cfg, knownIndex, nowMs)
                    }.getOrDefault(0)
                }

                val noteHe = if (dispatched > 0) {
                    "נשלחו $dispatched התראות חדשות למכשיר"
                } else {
                    "הבדיקה הושלמה • אין שחרורים חדשים שטרם שמעת"
                }
                val noteEn = if (dispatched > 0) {
                    "Sent $dispatched new notifications to your device"
                } else {
                    "Check complete • No unheard new releases found"
                }
                _state.update { curState ->
                    curState.copy(
                        isCheckingNow = false,
                        lastCheckAtMs = nowMs,
                        lastDispatchedCount = dispatched,
                        statusHe = noteHe,
                        statusEn = noteEn
                    )
                }
                if (manualTrigger) {
                    vm.notifyStatus(if (isEn) noteEn else noteHe)
                }
            } finally {
                checkInFlight.set(false)
                _state.update { it.copy(isCheckingNow = false) }
            }
        }
    }

    fun sendTestNotification(context: Context, vm: AppViewModel) {
        val appCtx = context.applicationContext
        val st = vm.uiState.value
        val s = st.settings
        val isEn = st.strings.isEn
        ensureChannels(appCtx)

        if (!refreshPermissionStatus(appCtx)) {
            _state.update { curState ->
                curState.copy(
                    statusHe = "ההתראה נחסמה כי אין הרשאת התראות — אשר הרשאה למעלה",
                    statusEn = "Blocked because notification permission is not granted"
                )
            }
            vm.notifyStatus(if (isEn) "Notification permission is not granted yet" else "עדיין לא אושרה הרשאת התראות במכשיר")
            return
        }

        val activeList = buildList<String> {
            if (s.notifyNewReleases) add(if (isEn) "New Releases" else "שחרורים חדשים")
            if (s.notifyConcerts) add(if (isEn) "Concerts" else "הופעות קרובות")
            if (s.notifyPodcasts) add(if (isEn) "Podcasts" else "פרקי פודקאסט")
            if (AppAutoUpdaterEngine.ensureLoaded(appCtx).notifyOnUpdateEnabled) {
                add(if (isEn) "App Updates" else "עדכוני אפליקציה")
            }
        }
        val body = if (activeList.isNotEmpty()) {
            if (isEn) "Active alerts: ${activeList.joinToString(", ")}"
            else "התרעות פעילות: ${activeList.joinToString(" • ")}"
        } else {
            if (isEn) "Permissions work! Enable any alert switch above to start receiving notifications."
            else "ההרשאה עובדת מצוין! הפעל למעלה את סוגי ההתראות שתרצה לקבל."
        }
        val title = if (isEn) "OmniBeat Notifications Active" else "התראות OmniBeat פעילות ומוכנות"

        val posted = postNotificationInternal(
            appCtx = appCtx,
            channelId = CH_GENERAL,
            notificationId = NOTIF_ID_TEST,
            smallIconRes = android.R.drawable.stat_sys_headset,
            title = title,
            body = body,
            pendingIntent = buildOpenAppPendingIntent(appCtx, NOTIF_ID_TEST, null),
            largeIcon = null
        )

        if (posted) {
            _state.update { curState ->
                curState.copy(
                    statusHe = "נשלחה התראת בדיקה בהצלחה!",
                    statusEn = "Test notification delivered successfully!"
                )
            }
            vm.notifyStatus(if (isEn) "Test notification sent!" else "נשלחה התראת בדיקה לווילון ההתראות!")
        } else {
            _state.update { curState ->
                curState.copy(
                    statusHe = "לא ניתן היה לשלוח התראה — בדוק את הגדרות ההתראות במערכת",
                    statusEn = "Could not deliver notification — check Android notification settings"
                )
            }
            vm.notifyStatus(if (isEn) "Could not post notification" else "שליחת ההתראה נחסמה ע״י המערכת")
        }
    }

    fun postAppUpdateNotification(appCtx: Context, title: String, body: String): Boolean {
        ensureChannels(appCtx)
        if (!canPostNotifications(appCtx) || !isChannelEnabled(appCtx, CH_UPDATES)) return false
        return postNotificationInternal(
            appCtx = appCtx,
            channelId = CH_UPDATES,
            notificationId = NOTIF_ID_UPDATE,
            smallIconRes = android.R.drawable.stat_sys_download_done,
            title = title,
            body = body,
            pendingIntent = buildOpenAppPendingIntent(appCtx, NOTIF_ID_UPDATE, null),
            largeIcon = null
        )
    }

    fun postUpdateDownloadProgress(
        appCtx: Context,
        tagName: String,
        progressPct: Int,
        isEn: Boolean
    ) {
        ensureChannels(appCtx)
        if (!canPostNotifications(appCtx)) return
        runCatching {
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val clamped = progressPct.coerceIn(0, 100)
            val title = if (isEn) "Downloading OmniBeat $tagName" else "מוריד עדכון OmniBeat $tagName"
            val text = if (isEn) "$clamped% • Downloading in background..." else "$clamped% • ממשיך לרדת ברקע..."
            val notif = NotificationCompat.Builder(appCtx, CH_UPDATE_DOWNLOAD)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(text)
                .setProgress(100, clamped, clamped <= 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(buildOpenAppPendingIntent(appCtx, NOTIF_ID_UPDATE_PROGRESS, null))
                .build()
            nm.notify(NOTIF_ID_UPDATE_PROGRESS, notif)
        }
    }

    fun cancelUpdateDownloadProgress(appCtx: Context) {
        runCatching {
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.cancel(NOTIF_ID_UPDATE_PROGRESS)
        }
    }

    fun postUpdateDownloadFinished(
        appCtx: Context,
        tagName: String,
        installPendingIntent: PendingIntent,
        isEn: Boolean
    ): Boolean {
        cancelUpdateDownloadProgress(appCtx)
        ensureChannels(appCtx)
        if (!canPostNotifications(appCtx) || !isChannelEnabled(appCtx, CH_UPDATES)) return false
        val title = if (isEn) "OmniBeat $tagName Ready to Install" else "עדכון OmniBeat $tagName הורד ומוכן להתקנה"
        val body = if (isEn) "Tap here to install the new version now" else "ההורדה הושלמה בהצלחה • לחץ כאן להתקנת הגרסה החדשה"
        return postNotificationInternal(
            appCtx = appCtx,
            channelId = CH_UPDATES,
            notificationId = NOTIF_ID_UPDATE_READY,
            smallIconRes = android.R.drawable.stat_sys_download_done,
            title = title,
            body = body,
            pendingIntent = installPendingIntent,
            largeIcon = null
        )
    }

    fun postUpdateDownloadFailed(
        appCtx: Context,
        tagName: String,
        isEn: Boolean
    ) {
        cancelUpdateDownloadProgress(appCtx)
        ensureChannels(appCtx)
        if (!canPostNotifications(appCtx) || !isChannelEnabled(appCtx, CH_UPDATES)) return
        val title = if (isEn) "Update $tagName Download Failed" else "הורדת העדכון $tagName נכשלה"
        val body = if (isEn) "Tap to open OmniBeat and retry" else "לחץ לפתיחת OmniBeat ונסה שוב"
        postNotificationInternal(
            appCtx = appCtx,
            channelId = CH_UPDATES,
            notificationId = NOTIF_ID_UPDATE_READY,
            smallIconRes = android.R.drawable.stat_notify_error,
            title = title,
            body = body,
            pendingIntent = buildOpenAppPendingIntent(appCtx, NOTIF_ID_UPDATE_READY, null),
            largeIcon = null
        )
    }

    // =========================================================================
    // STRICT VERIFIED NEW RELEASES CHECKER
    // - Verifies REAL release/publish dates via iTunes API + YouTube Player microformat
    // - Rejects any track older than `cfg.maxReleaseAgeDays` (default 14 days) or without a verified date
    // - Skips any song the user already listened to / liked / saved / downloaded / queued / playing
    // - Deduplicates by BOTH videoId AND normalized (artist::title) signature in ordered persistent history
    // =========================================================================
    private suspend fun checkNewReleasesAndNotify(
        appCtx: Context,
        vm: AppViewModel,
        st: UiState,
        sp: SharedPreferences,
        cfg: SonifyNotificationPrefs,
        knownIndex: UserKnownTrackIndex,
        nowMs: Long
    ): Int {
        val isEn = st.strings.isEn
        val targetArtists = buildList<String> {
            st.followedArtists
                .map { it.trim() }
                .filter { it.length >= 2 && !it.equals("YouTube", true) && !it.contains("unknown", true) }
                .filterNot { a -> st.excludedArtistsFromTaste.any { ex -> a.equals(ex, true) } || BlockedArtistsStore.isArtistBlocked(a) }
                .forEach { a -> if (none { it.equals(a, true) }) add(a) }
            if (isEmpty()) {
                st.stats.artistPlayCounts.entries
                    .sortedByDescending { it.value }
                    .map { it.key.trim() }
                    .filter { it.length >= 2 && !it.equals("YouTube", true) && !it.contains("unknown", true) }
                    .filterNot { a -> st.excludedArtistsFromTaste.any { ex -> a.equals(ex, true) } || BlockedArtistsStore.isArtistBlocked(a) }
                    .take(4)
                    .forEach { a -> if (none { it.equals(a, true) }) add(a) }
            }
        }.take(6)
        if (targetArtists.isEmpty()) return 0

        val maxAgeMs = cfg.maxReleaseAgeDays.coerceIn(3, 30).toLong() * 86_400_000L
        val seenHistory = loadSeenHistoryMap(sp, KEY_SEEN_RELEASES_V2, legacySetKey = "seen_release_ids", nowMs = nowMs)
        val sentSignaturesThisRun = HashSet<String>()
        var sentCount = 0

        for (artist in targetArtists) {
            if (sentCount >= 2) break

            val candidate = findVerifiedFreshReleaseForArtist(
                vm = vm,
                st = st,
                artist = artist,
                maxAgeMs = maxAgeMs,
                nowMs = nowMs,
                knownIndex = knownIndex,
                seenHistory = seenHistory,
                sentSignaturesThisRun = sentSignaturesThisRun
            ) ?: continue

            val trk = candidate.track
            val idKey = "id:${trk.id}"
            val sigKey = "sig:${candidate.canonicalSig}"

            // Double-check before posting + record in persistent history BEFORE calling nm.notify
            if (seenHistory.containsKey(idKey) || seenHistory.containsKey(sigKey)) continue
            if (!sentSignaturesThisRun.add(candidate.canonicalSig)) continue

            seenHistory[idKey] = nowMs
            seenHistory[sigKey] = nowMs
            saveSeenHistoryMap(sp, KEY_SEEN_RELEASES_V2, seenHistory, nowMs)

            val artBmp = fetchThumbnailBitmap(trk.artworkUrl)
            val ageBadge = formatReleaseAgeBadge(candidate.releaseEpochMs, nowMs, isEn)
            val title = if (isEn) "New Release • ${candidate.displayArtist}" else "שחרור חדש • ${candidate.displayArtist}"
            val body = if (isEn) {
                "${candidate.displayTitle} ($ageBadge) — tap to listen"
            } else {
                "${candidate.displayTitle} ($ageBadge) — לחץ להאזנה ב-OmniBeat"
            }
            // Deterministic notification ID derived from canonical (artist::title) so Android NEVER stacks duplicates!
            val nid = NOTIF_ID_RELEASE_BASE + (abs(candidate.canonicalSig.hashCode()) % 90)
            val deepLink = runCatching { SonifyShareLinks.trackUrl(trk, 0L) }.getOrNull()
            val ok = postNotificationInternal(
                appCtx = appCtx,
                channelId = CH_NEW_RELEASES,
                notificationId = nid,
                smallIconRes = android.R.drawable.stat_sys_headset,
                title = title,
                body = body,
                pendingIntent = buildOpenAppPendingIntent(appCtx, nid, deepLink),
                largeIcon = artBmp
            )
            if (ok) sentCount++
        }

        saveSeenHistoryMap(sp, KEY_SEEN_RELEASES_V2, seenHistory, nowMs)
        return sentCount
    }

    private suspend fun findVerifiedFreshReleaseForArtist(
        vm: AppViewModel,
        st: UiState,
        artist: String,
        maxAgeMs: Long,
        nowMs: Long,
        knownIndex: UserKnownTrackIndex,
        seenHistory: MutableMap<String, Long>,
        sentSignaturesThisRun: Set<String>
    ): VerifiedReleaseCandidate? = withContext(Dispatchers.IO) {
        val futureAllowanceMs = 36L * 3_600_000L

        fun isAlreadyKnownOrSeen(trackId: String?, sig: String): Boolean {
            if (sig.isBlank()) return true
            if (sig in sentSignaturesThisRun || sig in knownIndex.sigs) return true
            if (seenHistory.containsKey("sig:$sig")) return true
            if (!trackId.isNullOrBlank()) {
                if (trackId in knownIndex.ids || seenHistory.containsKey("id:$trackId")) return true
            }
            return false
        }

        // Source 1 (Most Accurate): Official iTunes Music Catalog with exact ISO-8601 releaseDate
        val itunesFresh = fetchFreshItunesReleasesForArtist(artist, maxAgeMs, nowMs, futureAllowanceMs)
        for (item in itunesFresh) {
            val sig = buildCanonicalTrackSignature(artist, item.trackName)
            if (isAlreadyKnownOrSeen(null, sig)) continue
            if (!st.settings.allowExplicit && item.isExplicit) continue

            // Resolve playable track on YouTube Music & double-check it hasn't been heard or seen
            val resolved = runCatching {
                vm.repo.searchTracks(
                    query = "$artist ${item.trackName}",
                    settings = st.settings,
                    podcastsOnly = false,
                    audiobooksOnly = false,
                    maxResults = 4
                )
            }.getOrDefault(emptyList())
                .firstOrNull { cand ->
                    cand.id.isNotBlank() &&
                        !cand.isPodcastOrAudiobook &&
                        (st.settings.allowExplicit || !cand.isExplicit) &&
                        !BlockedArtistsStore.isTrackBlocked(cand) &&
                        !isJunkReleaseTitle(cand.title) &&
                        matchesTargetTrackAndArtist(cand, artist, item.trackName)
                } ?: continue

            val resolvedSig = buildCanonicalTrackSignature(resolved.artist, resolved.title)
            if (isAlreadyKnownOrSeen(resolved.id, sig) || isAlreadyKnownOrSeen(resolved.id, resolvedSig)) {
                continue
            }

            return@withContext VerifiedReleaseCandidate(
                track = resolved.copy(artworkUrl = resolved.artworkUrl.ifBlank { item.artworkUrl }),
                displayArtist = artist,
                displayTitle = item.trackName,
                releaseEpochMs = item.releaseEpochMs,
                canonicalSig = sig
            )
        }

        // Source 2 (Fallback for indie/YouTube-first artists): Search + STRICT YouTube Player publishDate verification!
        val yearNow = Calendar.getInstance().get(Calendar.YEAR)
        val hasHeb = artist.any { it in '\u0590'..'\u05FF' }
        val q = if (hasHeb) "$artist שיר חדש $yearNow" else "$artist new song $yearNow"
        val ytResults = runCatching {
            vm.repo.searchTracks(
                query = q,
                settings = st.settings,
                podcastsOnly = false,
                audiobooksOnly = false,
                maxResults = 6
            )
        }.getOrDefault(emptyList())

        for (cand in ytResults) {
            if (cand.id.length != 11 || cand.isPodcastOrAudiobook) continue
            if (!st.settings.allowExplicit && cand.isExplicit) continue
            if (BlockedArtistsStore.isTrackBlocked(cand)) continue
            if (isJunkReleaseTitle(cand.title)) continue
            if (!artistMatchesStrictly(cand.artist, cand.title, artist)) continue

            val sig = buildCanonicalTrackSignature(artist, cand.title)
            val rawSig = buildCanonicalTrackSignature(cand.artist, cand.title)
            if (isAlreadyKnownOrSeen(cand.id, sig) || isAlreadyKnownOrSeen(cand.id, rawSig)) continue

            // MANDATORY: Verify exact YouTube upload/publish date! Never notify if unknown or older than window!
            val pubMs = fetchYouTubeExactPublishEpochMs(cand.id) ?: continue
            val ageMs = nowMs - pubMs
            if (pubMs > nowMs + futureAllowanceMs || ageMs > maxAgeMs) {
                continue
            }

            return@withContext VerifiedReleaseCandidate(
                track = cand,
                displayArtist = cand.artist.ifBlank { artist },
                displayTitle = cleanTrackTitleForDisplay(cand.title),
                releaseEpochMs = pubMs,
                canonicalSig = sig
            )
        }

        null
    }

    private data class ItunesFreshItem(
        val trackName: String,
        val artistName: String,
        val releaseEpochMs: Long,
        val artworkUrl: String,
        val isExplicit: Boolean
    )

    private fun fetchFreshItunesReleasesForArtist(
        artist: String,
        maxAgeMs: Long,
        nowMs: Long,
        futureAllowanceMs: Long
    ): List<ItunesFreshItem> {
        val hasHebrew = artist.any { it in '\u0590'..'\u05FF' }
        val countries = if (hasHebrew) listOf("IL") else listOf("US", "IL")
        val collected = mutableListOf<ItunesFreshItem>()

        for (country in countries) {
            runCatching {
                val enc = URLEncoder.encode(artist, "UTF-8")
                val url = "https://itunes.apple.com/search?term=$enc&media=music&entity=song&country=$country&limit=25"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val arr = JSONObject(resp.body?.string() ?: return@use).optJSONArray("results") ?: return@use
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val tName = o.optString("trackName").trim()
                        val aName = o.optString("artistName").trim()
                        val relIso = o.optString("releaseDate").trim()
                        if (tName.isBlank() || aName.isBlank() || relIso.isBlank()) continue
                        if (!artistMatchesStrictly(aName, tName, artist)) continue
                        if (isJunkReleaseTitle(tName)) continue

                        val relMs = parseIsoDateEpochMs(relIso) ?: continue
                        if (relMs > nowMs + futureAllowanceMs) continue
                        if ((nowMs - relMs) > maxAgeMs) continue

                        val art = o.optString("artworkUrl100").replace("100x100bb", "600x600bb")
                        val explicit = o.optString("trackExplicitness").equals("explicit", ignoreCase = true)
                        collected.add(ItunesFreshItem(tName, aName, relMs, art, explicit))
                    }
                }
            }
            if (collected.isNotEmpty()) break
        }

        return collected
            .sortedByDescending { it.releaseEpochMs }
            .distinctBy { buildCanonicalTrackSignature(artist, it.trackName) }
            .take(5)
    }

    private fun fetchYouTubeExactPublishEpochMs(videoId: String): Long? {
        if (videoId.length != 11) return null
        return runCatching {
            val bodyJson = JSONObject().apply {
                put("videoId", videoId)
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20260401.01.00")
                        put("hl", "en")
                        put("gl", "US")
                    })
                })
            }
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val root = JSONObject(resp.body?.string() ?: return@use null)
                val mf = root.optJSONObject("microformat")?.optJSONObject("playerMicroformatRenderer") ?: return@use null
                val rawDate = mf.optString("publishDate").trim()
                    .ifBlank { mf.optString("uploadDate").trim() }
                if (rawDate.isBlank()) return@use null
                parseIsoDateEpochMs(rawDate)
            }
        }.getOrNull()
    }

    private fun parseIsoDateEpochMs(raw: String): Long? {
        val clean = raw.trim()
        if (clean.length < 10) return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd"
        )
        for (pat in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pat, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                    isLenient = false
                }.parse(clean.take(if (pat == "yyyy-MM-dd") 10 else clean.length))?.time
            }.getOrNull()
            if (parsed != null && parsed > 946_684_800_000L) return parsed
        }
        return null
    }

    private fun buildUserKnownTrackIndex(appCtx: Context, st: UiState): UserKnownTrackIndex {
        val playedEps = PlayedEpisodesStore.ensureLoaded(appCtx)
        val ids = HashSet<String>()
        val sigs = HashSet<String>()

        fun ingest(track: Track?) {
            if (track == null) return
            if (track.id.isNotBlank()) ids.add(track.id)
            val sig = buildCanonicalTrackSignature(track.artist, track.title)
            if (sig.isNotBlank()) sigs.add(sig)
        }

        ingest(st.currentTrack)
        st.recentTracks.forEach(::ingest)
        st.likedTracks.forEach(::ingest)
        st.playlists.forEach { pl -> pl.tracks.forEach(::ingest) }
        st.localAudioTracks.forEach(::ingest)
        st.queue.forEach(::ingest)

        ids.addAll(st.offlineTrackIds)
        ids.addAll(st.hiddenTrackIds)
        ids.addAll(st.snoozedTracks.keys)
        ids.addAll(playedEps)
        st.stats.trackPlayCounts.forEach { (id, count) ->
            if (count > 0 && id.isNotBlank()) ids.add(id)
        }
        st.podcastProgressMap.forEach { (id, posMs) ->
            if (posMs > 0L && id.isNotBlank()) ids.add(id)
        }

        return UserKnownTrackIndex(ids = ids, sigs = sigs, playedEpisodeIds = playedEps)
    }

    private fun cleanTrackTitleForDisplay(raw: String): String {
        return raw
            .replace(Regex("\\s*[\\(\\[](?:official|lyrics?|audio|music\\s*video|video|visualizer|hd|4k|קליפ\\s*רשמי|מילים|רשמי)[^)\\]]*[\\)\\]]", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { raw.trim() }
    }

    private fun normalizeAlphaNum(raw: String): String {
        return raw.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]"), "")
    }

    private fun buildCanonicalTrackSignature(artist: String, title: String): String {
        val cleanedTitle = cleanTrackTitleForDisplay(title)
            .replace(Regex("\\s*[\\(\\[](?:feat\\.?|ft\\.?|with|prod\\.?)[^)\\]]*[\\)\\]]", RegexOption.IGNORE_CASE), "")
            .substringAfter(" - ", missingDelimiterValue = cleanTrackTitleForDisplay(title))
            .trim()
        val primaryArtist = artist
            .replace(Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*VEVO$", RegexOption.IGNORE_CASE), "")
            .split(",", "&", "feat.", "ft.", " x ", ignoreCase = true)
            .firstOrNull()
            .orEmpty()
            .trim()

        val normTitle = normalizeAlphaNum(cleanedTitle).take(30)
        val normArtist = normalizeAlphaNum(primaryArtist).take(18)
        if (normTitle.length < 2) return ""
        return if (normArtist.length >= 2) "${normArtist}::$normTitle" else normTitle
    }

    private fun artistMatchesStrictly(candidateArtist: String, candidateTitle: String, targetArtist: String): Boolean {
        val targetNorm = normalizeAlphaNum(targetArtist)
        if (targetNorm.length < 2) return false
        val candArtNorm = normalizeAlphaNum(
            candidateArtist
                .replace(Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s*VEVO$", RegexOption.IGNORE_CASE), "")
        )
        if (candArtNorm == targetNorm || candArtNorm.contains(targetNorm) || targetNorm.contains(candArtNorm.takeIf { it.length >= 3 } ?: "___")) {
            return true
        }
        val candTitleNorm = normalizeAlphaNum(candidateTitle)
        return candTitleNorm.contains(targetNorm)
    }

    private fun matchesTargetTrackAndArtist(cand: Track, targetArtist: String, targetTitle: String): Boolean {
        if (!artistMatchesStrictly(cand.artist, cand.title, targetArtist)) return false
        val wantTitleNorm = normalizeAlphaNum(cleanTrackTitleForDisplay(targetTitle))
        if (wantTitleNorm.length < 2) return true
        val candTitleNorm = normalizeAlphaNum(cleanTrackTitleForDisplay(cand.title))
        return candTitleNorm.contains(wantTitleNorm) || wantTitleNorm.contains(candTitleNorm.takeIf { it.length >= 3 } ?: "___")
    }

    private fun isJunkReleaseTitle(title: String): Boolean {
        val low = title.lowercase(Locale.ROOT)
        return junkReleaseTerms.any { low.contains(it) }
    }

    private fun formatReleaseAgeBadge(releaseMs: Long, nowMs: Long, isEn: Boolean): String {
        val days = ((nowMs - releaseMs).coerceAtLeast(0L) / 86_400_000L).toInt()
        return when {
            days <= 0 -> if (isEn) "Today" else "היום"
            days == 1 -> if (isEn) "Yesterday" else "אתמול"
            else -> if (isEn) "${days}d ago" else "לפני $days ימים"
        }
    }

    private fun loadSeenHistoryMap(
        sp: SharedPreferences,
        v2Key: String,
        legacySetKey: String,
        nowMs: Long
    ): MutableMap<String, Long> {
        val out = LinkedHashMap<String, Long>()
        sp.getStringSet(legacySetKey, emptySet())?.forEach { legacyId ->
            if (legacyId.isNotBlank()) {
                val prefixed = if (legacyId.startsWith("id:") || legacyId.startsWith("sig:")) legacyId else "id:$legacyId"
                out[prefixed] = nowMs - 86_400_000L
            }
        }
        val rawJson = sp.getString(v2Key, "{}") ?: "{}"
        runCatching {
            val obj = JSONObject(rawJson)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val ts = obj.optLong(k, 0L)
                if (k.isNotBlank() && ts > 0L) out[k] = ts
            }
        }
        return out
    }

    private fun saveSeenHistoryMap(
        sp: SharedPreferences,
        v2Key: String,
        map: Map<String, Long>,
        nowMs: Long
    ) {
        val cutoffMs = nowMs - 180L * 86_400_000L
        val pruned = map.entries
            .filter { it.value >= cutoffMs }
            .sortedByDescending { it.value }
            .take(500)
        val obj = JSONObject()
        pruned.forEach { (k, v) -> obj.put(k, v) }
        sp.edit().putString(v2Key, obj.toString()).apply()
    }

    private suspend fun checkConcertsAndNotify(
        appCtx: Context,
        st: UiState,
        sp: SharedPreferences,
        manualTrigger: Boolean,
        nowMs: Long
    ): Int {
        val isEn = st.strings.isEn
        val targetArtists = buildList<String> {
            addAll(st.followedArtists.filter { it.isNotBlank() })
            st.stats.artistPlayCounts.entries
                .sortedByDescending { it.value }
                .map { it.key }
                .filter { it.isNotBlank() && !it.equals("YouTube", true) && !it.contains("unknown", true) }
                .forEach { if (it !in this) add(it) }
        }.take(3)
        if (targetArtists.isEmpty()) return 0

        val seenHistory = loadSeenHistoryMap(sp, KEY_SEEN_CONCERTS_V2, legacySetKey = "seen_concert_keys", nowMs = nowMs)
        val isFirstBaseline = seenHistory.isEmpty()
        var sentCount = 0

        for (artist in targetArtists) {
            if (sentCount >= 1) break
            val eventHit = fetchUpcomingConcertHeadline(artist, isEn) ?: continue
            val key = "sig:${artist.lowercase(Locale.ROOT)}|${eventHit.first.take(60).lowercase(Locale.ROOT)}"
            val isNew = !seenHistory.containsKey(key)
            seenHistory[key] = nowMs

            if (isNew && (!isFirstBaseline || manualTrigger)) {
                saveSeenHistoryMap(sp, KEY_SEEN_CONCERTS_V2, seenHistory, nowMs)
                val nid = NOTIF_ID_CONCERT_BASE + (abs(key.hashCode()) % 90)
                val title = if (isEn) "Live Concert Alert • $artist" else "התראת הופעה • $artist"
                val pi = buildOpenExternalOrAppPendingIntent(appCtx, nid, eventHit.second)
                val ok = postNotificationInternal(
                    appCtx = appCtx,
                    channelId = CH_CONCERTS,
                    notificationId = nid,
                    smallIconRes = android.R.drawable.ic_menu_my_calendar,
                    title = title,
                    body = eventHit.first,
                    pendingIntent = pi,
                    largeIcon = null
                )
                if (ok) sentCount++
            }
        }

        saveSeenHistoryMap(sp, KEY_SEEN_CONCERTS_V2, seenHistory, nowMs)
        return sentCount
    }

    private suspend fun checkPodcastsAndNotify(
        appCtx: Context,
        vm: AppViewModel,
        st: UiState,
        sp: SharedPreferences,
        cfg: SonifyNotificationPrefs,
        knownIndex: UserKnownTrackIndex,
        nowMs: Long
    ): Int {
        val isEn = st.strings.isEn
        val shows = (st.recentTracks + st.likedTracks)
            .filter { it.isPodcast && it.artist.isNotBlank() }
            .map { it.artist.trim() }
            .distinct()
            .take(3)
        if (shows.isEmpty()) return 0

        val maxAgeMs = cfg.maxReleaseAgeDays.coerceIn(3, 30).toLong() * 86_400_000L
        val seenHistory = loadSeenHistoryMap(sp, KEY_SEEN_PODCASTS_V2, legacySetKey = "seen_podcast_ids", nowMs = nowMs)
        var sentCount = 0

        for (show in shows) {
            if (sentCount >= 1) break
            val eps = runCatching {
                vm.repo.searchTracks(
                    query = "$show episode",
                    settings = st.settings,
                    podcastsOnly = true,
                    audiobooksOnly = false,
                    maxResults = 5
                )
            }.getOrDefault(emptyList())

            for (ep in eps) {
                if (ep.id.length != 11) continue
                val epSig = buildCanonicalTrackSignature(ep.artist, ep.title)
                if (ep.id in knownIndex.ids || ep.id in knownIndex.playedEpisodeIds) continue
                if (epSig.isNotBlank() && epSig in knownIndex.sigs) continue
                if (seenHistory.containsKey("id:${ep.id}") || (epSig.isNotBlank() && seenHistory.containsKey("sig:$epSig"))) continue

                // Verify episode was genuinely published recently!
                val pubMs = fetchYouTubeExactPublishEpochMs(ep.id) ?: continue
                if ((nowMs - pubMs) > maxAgeMs) continue

                seenHistory["id:${ep.id}"] = nowMs
                if (epSig.isNotBlank()) seenHistory["sig:$epSig"] = nowMs
                saveSeenHistoryMap(sp, KEY_SEEN_PODCASTS_V2, seenHistory, nowMs)

                val artBmp = fetchThumbnailBitmap(ep.artworkUrl)
                val ageBadge = formatReleaseAgeBadge(pubMs, nowMs, isEn)
                val title = if (isEn) "New Podcast Episode • ${ep.artist}" else "פרק פודקאסט חדש • ${ep.artist}"
                val nid = NOTIF_ID_PODCAST_BASE + (abs((epSig.ifBlank { ep.id }).hashCode()) % 90)
                val deepLink = runCatching { SonifyShareLinks.trackUrl(ep, 0L) }.getOrNull()
                val ok = postNotificationInternal(
                    appCtx = appCtx,
                    channelId = CH_PODCASTS,
                    notificationId = nid,
                    smallIconRes = android.R.drawable.stat_sys_headset,
                    title = title,
                    body = "${ep.title} ($ageBadge)",
                    pendingIntent = buildOpenAppPendingIntent(appCtx, nid, deepLink),
                    largeIcon = artBmp
                )
                if (ok) {
                    sentCount++
                    break
                }
            }
        }

        saveSeenHistoryMap(sp, KEY_SEEN_PODCASTS_V2, seenHistory, nowMs)
        return sentCount
    }

    private suspend fun fetchUpcomingConcertHeadline(artist: String, isEn: Boolean): Pair<String, String>? = withContext(Dispatchers.IO) {
        runCatching {
            val qRaw = if (isEn) "\"$artist\" concert OR tour tickets" else "\"$artist\" הופעה OR כרטיסים OR סיבוב הופעות"
            val enc = URLEncoder.encode(qRaw, "UTF-8")
            val hl = if (isEn) "en-US&gl=US&ceid=US:en" else "he&gl=IL&ceid=IL:he"
            val url = "https://news.google.com/rss/search?q=$enc&hl=$hl"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val xml = resp.body?.string().orEmpty()
                val itemMatch = Regex("<item>(.*?)</item>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(xml)
                    ?: return@use null
                val itemBody = itemMatch.groupValues[1]
                val rawTitle = Regex("<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?<\\/title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                    .find(itemBody)?.groupValues?.get(1)?.trim().orEmpty()
                val rawLink = Regex("<link>(.*?)<\\/link>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                    .find(itemBody)?.groupValues?.get(1)?.trim().orEmpty()
                val cleanTitle = rawTitle
                    .replace("&amp;", "&")
                    .replace("&quot;", "\"")
                    .replace("&#39;", "'")
                    .replace(Regex("<[^>]+>"), "")
                    .trim()
                if (cleanTitle.length < 8) null else (cleanTitle to rawLink)
            }
        }.getOrNull()
    }

    private suspend fun fetchThumbnailBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext null
        runCatching {
            val fixedUrl = when {
                url.startsWith("//") -> "https:$url"
                url.startsWith("http://") -> url.replaceFirst("http://", "https://")
                else -> url
            }
            val req = Request.Builder().url(fixedUrl).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            }
        }.getOrNull()
    }

    private fun isInQuietHours(prefs: SonifyNotificationPrefs): Boolean {
        if (!prefs.quietHoursEnabled) return false
        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        return hour >= 23 || hour < 8
    }

    private fun buildOpenAppPendingIntent(appCtx: Context, reqCode: Int, deepLinkUrl: String?): PendingIntent {
        val intent = if (!deepLinkUrl.isNullOrBlank()) {
            Intent(Intent.ACTION_VIEW, Uri.parse(deepLinkUrl), appCtx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        } else {
            Intent(appCtx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }
        return PendingIntent.getActivity(
            appCtx,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildOpenExternalOrAppPendingIntent(appCtx: Context, reqCode: Int, externalUrl: String): PendingIntent {
        val intent = if (externalUrl.startsWith("https://") || externalUrl.startsWith("http://")) {
            Intent(Intent.ACTION_VIEW, Uri.parse(externalUrl)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
        } else {
            Intent(appCtx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }
        return PendingIntent.getActivity(
            appCtx,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun postNotificationInternal(
        appCtx: Context,
        channelId: String,
        notificationId: Int,
        smallIconRes: Int,
        title: String,
        body: String,
        pendingIntent: PendingIntent,
        largeIcon: Bitmap?
    ): Boolean {
        ensureChannels(appCtx)
        if (!canPostNotifications(appCtx)) return false
        return runCatching {
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
            val builder = NotificationCompat.Builder(appCtx, channelId)
                .setSmallIcon(smallIconRes)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
            if (largeIcon != null) {
                builder.setLargeIcon(largeIcon)
            }
            nm.notify(notificationId, builder.build())
            true
        }.getOrDefault(false)
    }
}

/**
 * Reusable Compose helper that requests Android 13+ POST_NOTIFICATIONS runtime permission,
 * or opens Android App Notification Settings if blocked at the OS level.
 */
@Composable
fun rememberSonifyNotificationPermissionRequester(
    onResult: (Boolean) -> Unit = {}
): () -> Unit {
    val context = LocalContext.current
    val latestOnResult by rememberUpdatedState(onResult)
    var askedRuntimeOnce by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val effective = granted && SonifyNotificationsEngine.refreshPermissionStatus(context)
        if (!effective && askedRuntimeOnce) {
            SonifyNotificationsEngine.openAppNotificationSettings(context)
        }
        askedRuntimeOnce = true
        latestOnResult(effective)
    }

    return {
        SonifyNotificationsEngine.ensureChannels(context)
        val runtimeOk = SonifyNotificationsEngine.hasRuntimePermission(context)
        val systemOk = SonifyNotificationsEngine.areSystemNotificationsEnabled(context)
        when {
            runtimeOk && systemOk -> {
                SonifyNotificationsEngine.refreshPermissionStatus(context)
                latestOnResult(true)
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !runtimeOk -> {
                if (askedRuntimeOnce) {
                    SonifyNotificationsEngine.openAppNotificationSettings(context)
                } else {
                    launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            else -> {
                SonifyNotificationsEngine.openAppNotificationSettings(context)
            }
        }
    }
}

/**
 * Full Notifications & Permissions Settings Card:
 * - Shows live Android notification permission status + one-tap Grant Permission button.
 * - Automatically requests POST_NOTIFICATIONS permission when the user turns ON any alert toggle.
 * - Controls New Releases (with verified release-date window), Concerts, Podcasts, Quiet Hours,
 *   Wi-Fi-only checks, Check Interval, Check Now, Send Test Notification, and Android Channel Settings.
 */
@Composable
fun SonifyNotificationsSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val s = state.settings
    val notifState by SonifyNotificationsEngine.state.collectAsState()
    val prefs = notifState.prefs

    var pendingToggleAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val requestNotifPermission = rememberSonifyNotificationPermissionRequester { granted ->
        if (granted) {
            vm.notifyStatus(str.t("הרשאת התראות אושרה בהצלחה!", "Notification permission granted!"))
            pendingToggleAction?.invoke()
        } else {
            vm.notifyStatus(str.t("יש לאשר התראות בהגדרות המכשיר כדי לקבל התרעות", "Allow notifications in device settings to receive alerts"))
        }
        pendingToggleAction = null
    }

    LaunchedEffect(Unit) {
        SonifyNotificationsEngine.ensureLoaded(context)
        SonifyNotificationsEngine.refreshPermissionStatus(context)
    }

    fun handleOptionToggle(enable: Boolean, applyUpdate: () -> Unit) {
        if (!enable) {
            applyUpdate()
            return
        }
        if (SonifyNotificationsEngine.canPostNotifications(context)) {
            applyUpdate()
        } else {
            pendingToggleAction = applyUpdate
            applyUpdate()
            requestNotifPermission()
        }
    }

    val lg = LocalLiquidGlass.current

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier.size(34.dp).clip(CircleShape)
                        .background((if (notifState.canPostNotifications) SpotifyGreen else Color(0xFFFFB74D)).copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (notifState.canPostNotifications) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsOff,
                        contentDescription = null,
                        tint = if (notifState.canPostNotifications) SpotifyGreen else Color(0xFFFFB74D),
                        modifier = Modifier.size(19.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        str.t("התראות והרשאות התראות", "Notifications & Permissions"),
                        color = SpotifyGreen,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp
                    )
                    Text(
                        if (notifState.canPostNotifications) {
                            str.t("הרשאת התראות במכשיר: מאושרת ופעילה", "Device notification permission: Active")
                        } else {
                            str.t("הרשאת התראות במכשיר: חסרה — לא ניתן להתריע בלי אישור", "Permission missing — grant access to receive alerts")
                        },
                        color = if (notifState.canPostNotifications) SpotifySubtle else Color(0xFFFFB74D),
                        fontSize = 11.sp
                    )
                }
            }

            if (!notifState.canPostNotifications) {
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { requestNotifPermission() },
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.NotificationsActive, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        str.t("אשר הרשאת התראות עכשיו", "Grant Notification Permission Now"),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            NotifSwitchRow(
                title = str.t("שחרורים חדשים מאמנים נעקבים", "New Releases from Followed Artists"),
                subtitle = str.t(
                    "מתריע רק על שירים חדשים באמת (לפי תאריך יציאה מאומת) שעדיין לא שמעת",
                    "Alerts only on genuinely recent releases (verified date) you haven't heard yet"
                ),
                checked = s.notifyNewReleases,
                onCheckedChange = { enabled ->
                    handleOptionToggle(enabled) { vm.updateSettings(s.copy(notifyNewReleases = enabled)) }
                }
            )
            NotifSwitchRow(
                title = str.t("הופעות קרובות", "Upcoming Concerts"),
                subtitle = str.t("מתריע על הופעות ואירועים חיים של האמנים המובילים שלך", "Alerts you about concerts & tours for your top artists"),
                checked = s.notifyConcerts,
                onCheckedChange = { enabled ->
                    handleOptionToggle(enabled) { vm.updateSettings(s.copy(notifyConcerts = enabled)) }
                }
            )
            NotifSwitchRow(
                title = str.t("פרקי פודקאסט חדשים", "New Podcast Episodes"),
                subtitle = str.t("מתריע כשעולה פרק חדש בפודקאסטים שאתה מאזין להם", "Notifies when new episodes drop for your podcasts"),
                checked = s.notifyPodcasts,
                onCheckedChange = { enabled ->
                    handleOptionToggle(enabled) { vm.updateSettings(s.copy(notifyPodcasts = enabled)) }
                }
            )

            HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 8.dp))

            NotifSwitchRow(
                title = str.t("בדיקה ב-Wi-Fi בלבד", "Check on Wi-Fi Only"),
                subtitle = str.t("חוסך נתונים סלולריים בזמן בדיקות רקע אוטומטיות", "Saves mobile data during automatic background checks"),
                checked = prefs.wifiOnlyChecks,
                onCheckedChange = { v ->
                    SonifyNotificationsEngine.updatePrefs(context) { it.copy(wifiOnlyChecks = v) }
                }
            )
            NotifSwitchRow(
                title = str.t("שעות שקטות בלילה (23:00–08:00)", "Quiet Hours at Night (23:00–08:00)"),
                subtitle = str.t("דוחה התראות אוטומטיות בזמן השינה", "Defers automatic notifications overnight"),
                checked = prefs.quietHoursEnabled,
                onCheckedChange = { v ->
                    SonifyNotificationsEngine.updatePrefs(context) { it.copy(quietHoursEnabled = v) }
                }
            )

            Spacer(Modifier.height(6.dp))
            Text(
                str.t("חלון טריות שחרורים (סינון שירים ישנים):", "New release recency window (blocks old tracks):"),
                color = SpotifySubtle,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(3, 7, 14, 30)) { days ->
                    val sel = prefs.maxReleaseAgeDays == days
                    Box(
                        modifier = Modifier
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyCard)
                            )
                            .clickable { SonifyNotificationsEngine.updatePrefs(context) { it.copy(maxReleaseAgeDays = days) } }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (isEn) "Last ${days}d" else "עד $days ימים",
                            color = if (sel) (if (lg.isActive) Color.White else lgOnAccent()) else SpotifyWhite,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                str.t("תדירות בדיקת התראות אוטומטית:", "Automatic check interval:"),
                color = SpotifySubtle,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(2, 4, 6, 12, 24)) { hrs ->
                    val sel = prefs.checkIntervalHours == hrs
                    Box(
                        modifier = Modifier
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyCard)
                            )
                            .clickable { SonifyNotificationsEngine.updatePrefs(context) { it.copy(checkIntervalHours = hrs) } }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (isEn) "Every ${hrs}h" else "כל $hrs שע'",
                            color = if (sel) (if (lg.isActive) Color.White else lgOnAccent()) else SpotifyWhite,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (notifState.statusText(isEn).isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(notifState.statusText(isEn), color = SpotifySubtle, fontSize = 11.5.sp)
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { SonifyNotificationsEngine.checkSelectedNotificationsNow(context, vm, manualTrigger = true) },
                    enabled = !notifState.isCheckingNow,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.7f)),
                    modifier = Modifier.weight(1f)
                ) {
                    if (notifState.isCheckingNow) {
                        CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    } else {
                        Icon(Icons.Rounded.Refresh, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(
                        if (notifState.isCheckingNow) str.t("בודק...", "Checking...") else str.t("בדוק עכשיו", "Check Now"),
                        color = SpotifyWhite,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }

                Button(
                    onClick = {
                        if (SonifyNotificationsEngine.canPostNotifications(context)) {
                            SonifyNotificationsEngine.sendTestNotification(context, vm)
                        } else {
                            pendingToggleAction = { SonifyNotificationsEngine.sendTestNotification(context, vm) }
                            requestNotifPermission()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Notifications, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        str.t("התראת בדיקה", "Test Alert"),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            TextButton(
                onClick = { SonifyNotificationsEngine.openAppNotificationSettings(context) },
                modifier = Modifier.align(Alignment.End)
            ) {
                Icon(Icons.Rounded.Settings, null, tint = SpotifySubtle, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    str.t("פתח הגדרות התראות באנדרואיד", "Open Android Notification Settings"),
                    color = SpotifySubtle,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun NotifSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) {
                Text(subtitle, color = SpotifySubtle, fontSize = 11.sp, lineHeight = 15.sp)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
        )
    }
}
