@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.app.PendingIntent
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class AppReleaseUpdateInfo(
    val tagName: String,
    val title: String,
    val apkDownloadUrl: String,
    val releaseNotes: String = "",
    val apkSizeBytes: Long = 0L,
    val publishedAtMs: Long = 0L
)

data class AppAutoUpdaterPrefs(
    val notifyOnUpdateEnabled: Boolean = true,
    val autoDownloadApkEnabled: Boolean = false,
    val wifiOnlyDownload: Boolean = true,
    val checkIntervalHours: Int = 6
)

data class AppAutoUpdaterUiState(
    val prefs: AppAutoUpdaterPrefs = AppAutoUpdaterPrefs(),
    val isChecking: Boolean = false,
    val isDownloadingApk: Boolean = false,
    val downloadProgressPct: Int = 0,
    val hasInstallPermission: Boolean = true,
    val availableUpdate: AppReleaseUpdateInfo? = null,
    val downloadedApkFile: File? = null,
    val lastCheckedAtMs: Long = 0L,
    val statusNoteHe: String = "",
    val statusNoteEn: String = ""
) {
    fun statusNote(isEn: Boolean): String = if (isEn) statusNoteEn else statusNoteHe
}

/**
 * Triggered by Android immediately after the app finishes updating itself (if registered in AndroidManifest.xml).
 * Immediately deletes all downloaded installer APKs to free storage.
 */
class AppUpdateInstalledReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null) return
        if (intent?.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            AppAutoUpdaterEngine.deleteAllUpdateApks(context.applicationContext)
        }
    }
}

/**
 * Internal App Auto-Updater:
 * - Repository coordinates are strictly internal and never shown in UI or status text.
 * - Compares base semantic version, build number (-bNNN vs versionCode), release publish time,
 *   and verified APK PackageInfo so already-installed builds are never falsely flagged as updates.
 * - Accelerates APK downloads silently via parallel HTTP Range segments with automatic fallback.
 * - Automatically deletes downloaded APK files once installed or superseded.
 */
object AppAutoUpdaterEngine {
    private const val PREF_NAME = "sonify_auto_updater_v1"
    private const val REPO_OWNER = "arirpays-hue"
    private const val REPO_NAME = "animated-goggles"
    private const val PARALLEL_PARTS = 60
    private const val MAX_CONCURRENT_PARTS = 24
    const val CURRENT_APP_VERSION = "12.2"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var periodicJob: Job? = null
    private var activeDownloadJob: Job? = null
    private val isDownloadRunning = AtomicBoolean(false)
    @Volatile private var appInForeground: Boolean = true
    @Volatile private var activeDownloadTag: String = ""
    @Volatile private var activeDownloadIsEn: Boolean = false

    fun setAppInForeground(inForeground: Boolean) {
        appInForeground = inForeground
    }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val streamClient: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 64
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(64, 30, TimeUnit.SECONDS))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(90, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val _state = MutableStateFlow(AppAutoUpdaterUiState())
    val state: StateFlow<AppAutoUpdaterUiState> = _state.asStateFlow()

    @Volatile private var loaded = false
    @Volatile private var cachedAppContext: Context? = null

    private fun postProgressNotificationSafe(tmpFile: File, pct: Int) {
        val ctx = cachedAppContext ?: return
        SonifyNotificationsEngine.postUpdateDownloadProgress(ctx, activeDownloadTag, pct, activeDownloadIsEn)
    }

    fun installedVersionName(context: Context): String {
        val info = getInstalledPackageInfo(context)
        return info?.versionName?.trim().orEmpty().ifBlank { CURRENT_APP_VERSION }
    }

    fun installedVersionCode(context: Context): Long {
        val info = getInstalledPackageInfo(context) ?: return 0L
        return extractLongVersionCode(info)
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.applicationContext.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else true
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val appCtx = context.applicationContext
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appCtx.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appCtx.startActivity(intent)
        }
    }

    fun ensureLoaded(context: Context): AppAutoUpdaterPrefs {
        val appCtx = context.applicationContext
        cachedAppContext = appCtx
        if (loaded) return _state.value.prefs
        synchronized(this) {
            if (loaded) return _state.value.prefs
            val p = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            if (p.contains("repo_owner") || p.contains("repo_name") || p.contains("github_token")) {
                p.edit().remove("repo_owner").remove("repo_name").remove("github_token").apply()
            }
            val prefs = AppAutoUpdaterPrefs(
                notifyOnUpdateEnabled = p.getBoolean("notify_update", true),
                autoDownloadApkEnabled = p.getBoolean("auto_dl_apk", false),
                wifiOnlyDownload = p.getBoolean("wifi_only_dl", true),
                checkIntervalHours = p.getInt("check_hours", 6).coerceIn(1, 72)
            )
            val lastChecked = p.getLong("last_checked_ms", 0L)
            val validNewerApk = cleanupInstalledOrObsoleteApksInternal(appCtx)
            _state.update { curState -> curState.copy(
                prefs = prefs,
                hasInstallPermission = canInstallPackages(appCtx),
                lastCheckedAtMs = lastChecked,
                downloadedApkFile = validNewerApk
            ) }
            loaded = true
            return prefs
        }
    }

    fun updatePrefs(context: Context, transform: (AppAutoUpdaterPrefs) -> AppAutoUpdaterPrefs): AppAutoUpdaterPrefs {
        val appCtx = context.applicationContext
        val cur = ensureLoaded(appCtx)
        val next = transform(cur).let {
            it.copy(checkIntervalHours = it.checkIntervalHours.coerceIn(1, 72))
        }
        appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("notify_update", next.notifyOnUpdateEnabled)
            .putBoolean("auto_dl_apk", next.autoDownloadApkEnabled)
            .putBoolean("wifi_only_dl", next.wifiOnlyDownload)
            .putInt("check_hours", next.checkIntervalHours)
            .apply()
        _state.update { curState -> curState.copy(prefs = next) }
        return next
    }

    fun onAppForegrounded(context: Context) {
        appInForeground = true
        refreshUiOnCardEnter(context)
    }

    /**
     * Safely refreshes permission & ready-APK state without EVER deleting or interrupting an active download!
     */
    fun refreshUiOnCardEnter(context: Context) {
        val appCtx = context.applicationContext
        scope.launch {
            val canInstall = canInstallPackages(appCtx)
            if (isDownloadRunning.get() || _state.value.isDownloadingApk) {
                // Active download in progress — NEVER touch .part files or clear state!
                _state.update { curState -> curState.copy(hasInstallPermission = canInstall) }
                return@launch
            }
            val validApk = cleanupInstalledOrObsoleteApksInternal(appCtx)
            val curAvailable = _state.value.availableUpdate
            val stillAvailable = curAvailable?.takeIf {
                isReleaseStrictlyNewerForDevice(appCtx, it)
            }
            val curState = _state.value
            val statusHe = if (validApk != null && curState.statusNoteHe.isBlank()) {
                "עדכון מוכן להתקנה — לחץ 'התקן עדכון'"
            } else curState.statusNoteHe
            val statusEn = if (validApk != null && curState.statusNoteEn.isBlank()) {
                "Update ready to install — tap 'Install Update'"
            } else curState.statusNoteEn
            _state.value = curState.copy(
                hasInstallPermission = canInstall,
                downloadedApkFile = validApk,
                availableUpdate = stillAvailable,
                statusNoteHe = statusHe,
                statusNoteEn = statusEn
            )
        }
    }

    fun cancelActiveDownload(context: Context) {
        val appCtx = context.applicationContext
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        isDownloadRunning.set(false)
        SonifyNotificationsEngine.cancelUpdateDownloadProgress(appCtx)
        _state.update { curState -> curState.copy(
            isDownloadingApk = false,
            downloadProgressPct = 0,
            statusNoteHe = "הורדת העדכון בוטלה",
            statusNoteEn = "Update download cancelled"
        ) }
    }

    fun deleteAllUpdateApks(context: Context) {
        val appCtx = context.applicationContext
        listOfNotNull(apkStorageDir(appCtx), legacyCacheApkStorageDir(appCtx), legacyApkStorageDir(appCtx)).forEach { dir ->
            runCatching {
                dir.listFiles()?.forEach { f ->
                    if (f.isFile && (f.name.endsWith(".apk", true) || f.name.endsWith(".part", true))) {
                        f.delete()
                    }
                }
            }
        }
        _state.update { curState -> curState.copy(downloadedApkFile = null) }
    }

    fun startPeriodicChecks(context: Context, vm: AppViewModel) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        if (periodicJob?.isActive == true) return
        periodicJob = scope.launch {
            cleanupInstalledOrObsoleteApksInternal(appCtx)
            delay(8_000L)
            while (true) {
                val cfg = ensureLoaded(appCtx)
                val st = vm.uiState.value
                val shouldCheck = !st.settings.offlineMode &&
                    (cfg.notifyOnUpdateEnabled || cfg.autoDownloadApkEnabled)
                if (shouldCheck) {
                    val elapsedMs = System.currentTimeMillis() - _state.value.lastCheckedAtMs
                    val intervalMs = cfg.checkIntervalHours * 3_600_000L
                    if (_state.value.lastCheckedAtMs == 0L || elapsedMs >= intervalMs) {
                        checkForUpdate(appCtx, vm, silent = true)
                    }
                }
                delay(30 * 60_000L)
            }
        }
    }

    fun stopPeriodicChecks() {
        periodicJob?.cancel()
        periodicJob = null
        // Intentionally do NOT cancel activeDownloadJob so background APK downloads finish cleanly!
    }

    fun checkForUpdate(context: Context, vm: AppViewModel, silent: Boolean = false) {
        val appCtx = context.applicationContext
        val prefs = ensureLoaded(appCtx)
        if (_state.value.isChecking) return

        val installedVer = installedVersionName(appCtx)
        _state.update { curState -> curState.copy(
            isChecking = true,
            hasInstallPermission = canInstallPackages(appCtx),
            statusNoteHe = "בודק אם קיים עדכון חדש...",
            statusNoteEn = "Checking for updates..."
        ) }

        scope.launch {
            val nowMs = System.currentTimeMillis()
            val sp = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            sp.edit().putLong("last_checked_ms", nowMs).apply()

            if (isDownloadRunning.get()) {
                _state.update { curState -> curState.copy(isChecking = false) }
                return@launch
            }
            val remainingValidApk = cleanupInstalledOrObsoleteApksInternal(appCtx)

            val release = fetchLatestReleaseInternal()
            if (release == null) {
                _state.update { curState -> curState.copy(
                    isChecking = false,
                    lastCheckedAtMs = nowMs,
                    downloadedApkFile = remainingValidApk,
                    statusNoteHe = "לא נמצאו עדכונים זמינים כרגע (מותקן v$installedVer)",
                    statusNoteEn = "No updates available right now (Installed v$installedVer)"
                ) }
                if (!silent) {
                    vm.notifyStatus(
                        if (vm.uiState.value.strings.isEn) "You are on v$installedVer (no new update)"
                        else "אתה בגרסה v$installedVer (אין עדכון חדש)"
                    )
                }
                return@launch
            }

            val isNewer = isReleaseStrictlyNewerForDevice(appCtx, release)
            if (!isNewer) {
                deleteAllUpdateApks(appCtx)
                _state.update { curState -> curState.copy(
                    isChecking = false,
                    lastCheckedAtMs = nowMs,
                    availableUpdate = null,
                    downloadedApkFile = null,
                    statusNoteHe = "האפליקציה מעודכנת לגרסה האחרונה (v$installedVer)",
                    statusNoteEn = "App is up to date (v$installedVer)"
                ) }
                if (!silent) {
                    vm.notifyStatus(
                        if (vm.uiState.value.strings.isEn) "App is already up to date (v$installedVer)"
                        else "האפליקציה כבר מעודכנת לגרסה האחרונה (v$installedVer)"
                    )
                }
                return@launch
            }

            SonifyWhatsNewManager.saveRemoteReleaseNotes(appCtx, release.tagName, release.releaseNotes)
            val alreadySameApk = remainingValidApk?.takeIf {
                it.exists() && it.name.contains(sanitizeTagForFilename(release.tagName), ignoreCase = true)
            }
            _state.update { curState -> curState.copy(
                isChecking = false,
                lastCheckedAtMs = nowMs,
                availableUpdate = release,
                downloadedApkFile = alreadySameApk ?: remainingValidApk,
                statusNoteHe = if (alreadySameApk != null) "העדכון ${release.tagName} כבר ירד ומוכן להתקנה" else "עדכון חדש זמין: ${release.tagName}",
                statusNoteEn = if (alreadySameApk != null) "Update ${release.tagName} is downloaded and ready to install" else "New update available: ${release.tagName}"
            ) }

            val lastNotifiedTag = sp.getString("last_notified_tag", "").orEmpty()
            if (prefs.notifyOnUpdateEnabled && (!silent || lastNotifiedTag != release.tagName)) {
                sp.edit().putString("last_notified_tag", release.tagName).apply()
                postUpdateNotification(appCtx, release)
            }

            val alreadyDownloadedSameTag = remainingValidApk != null &&
                remainingValidApk.name.contains(sanitizeTagForFilename(release.tagName), ignoreCase = true)

            val canAutoDl = !alreadyDownloadedSameTag &&
                prefs.autoDownloadApkEnabled &&
                release.apkDownloadUrl.isNotBlank() &&
                (!prefs.wifiOnlyDownload || vm.repo.isOnWifi())

            if (canAutoDl) {
                downloadUpdateApk(appCtx, vm, release, promptInstallWhenDone = true)
            } else if (!silent) {
                vm.notifyStatus(
                    if (vm.uiState.value.strings.isEn) "Update ${release.tagName} is ready"
                    else "עדכון ${release.tagName} זמין להורדה"
                )
            }
        }
    }

    fun downloadUpdateApk(
        context: Context,
        vm: AppViewModel,
        info: AppReleaseUpdateInfo? = _state.value.availableUpdate,
        promptInstallWhenDone: Boolean = true
    ) {
        val target = info ?: return
        val appCtx = context.applicationContext
        cachedAppContext = appCtx
        val installedVer = installedVersionName(appCtx)
        val isEn = vm.uiState.value.strings.isEn

        if (!isReleaseStrictlyNewerForDevice(appCtx, target)) {
            deleteAllUpdateApks(appCtx)
            _state.update { curState -> curState.copy(
                availableUpdate = null,
                downloadedApkFile = null,
                statusNoteHe = "האפליקציה כבר מעודכנת לגרסה האחרונה (v$installedVer)",
                statusNoteEn = "App is already up to date (v$installedVer)"
            ) }
            vm.notifyStatus(
                if (isEn) "Version $installedVer is already installed"
                else "הגרסה הזו כבר מותקנת במכשיר"
            )
            return
        }

        // If the exact APK for this tag is ALREADY downloaded & valid on disk, offer install immediately!
        val safeTag = sanitizeTagForFilename(target.tagName)
        val expectedFile = File(apkStorageDir(appCtx), "Sonify_$safeTag.apk")
        if (expectedFile.exists() && expectedFile.length() >= 500_000L && isApkStrictlyNewerThanInstalled(appCtx, expectedFile)) {
            _state.update { curState -> curState.copy(
                isDownloadingApk = false,
                downloadProgressPct = 100,
                downloadedApkFile = expectedFile,
                hasInstallPermission = canInstallPackages(appCtx),
                statusNoteHe = "העדכון ${target.tagName} כבר ירד ומוכן להתקנה",
                statusNoteEn = "Update ${target.tagName} is already downloaded and ready to install"
            ) }
            if (promptInstallWhenDone) {
                launchApkInstaller(appCtx, expectedFile, vm)
            }
            return
        }

        if (target.apkDownloadUrl.isBlank()) {
            _state.update { curState -> curState.copy(
                statusNoteHe = "לא נמצא קובץ התקנה בגרסה זו",
                statusNoteEn = "No installer package attached to this update"
            ) }
            vm.notifyStatus(
                if (isEn) "No APK file found for this release"
                else "לא נמצא קובץ APK זמין בעדכון זה"
            )
            return
        }

        // Atomic single-flight lock: NEVER cancel or restart an already running download!
        if (!isDownloadRunning.compareAndSet(false, true)) return

        activeDownloadTag = target.tagName
        activeDownloadIsEn = isEn

        SonifyWhatsNewManager.saveRemoteReleaseNotes(appCtx, target.tagName, target.releaseNotes)

        _state.update { curState -> curState.copy(
            isDownloadingApk = true,
            downloadProgressPct = 1,
            statusNoteHe = "מוריד עדכון ${target.tagName} ברקע...",
            statusNoteEn = "Downloading ${target.tagName} in background..."
        ) }
        SonifyNotificationsEngine.postUpdateDownloadProgress(appCtx, target.tagName, 1, isEn)

        activeDownloadJob = scope.launch {
            val wakeLock = runCatching {
                val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sonify:UpdateApkDownload")?.apply {
                    setReferenceCounted(false)
                    acquire(15 * 60_000L)
                }
            }.getOrNull()

            try {
                // Clean only stale files before starting, never touching our new target .part
                deleteStaleApksExcept(appCtx, expectedFile.name)
                val outFile = expectedFile
                val tmpFile = File(outFile.parentFile, "${outFile.name}.part")
                val userAgent = "Sonify-Updater/$installedVer"

                val ok = downloadParallel60Parts(
                    url = target.apkDownloadUrl,
                    expectedSizeBytes = target.apkSizeBytes,
                    tmpFile = tmpFile,
                    userAgent = userAgent
                ) || downloadSingleStreamFallback(
                    url = target.apkDownloadUrl,
                    expectedSizeBytes = target.apkSizeBytes,
                    tmpFile = tmpFile,
                    userAgent = userAgent
                )

                val moved = ok && tmpFile.exists() && tmpFile.length() >= 500_000L && runCatching {
                    if (outFile.exists()) outFile.delete()
                    tmpFile.renameTo(outFile)
                }.getOrDefault(false)

                if (moved && outFile.exists()) {
                    if (!isApkStrictlyNewerThanInstalled(appCtx, outFile)) {
                        runCatching { outFile.delete() }
                        rememberVerifiedSameRelease(appCtx, target)
                        SonifyNotificationsEngine.cancelUpdateDownloadProgress(appCtx)
                        _state.update { curState -> curState.copy(
                            isDownloadingApk = false,
                            downloadProgressPct = 0,
                            availableUpdate = null,
                            downloadedApkFile = null,
                            statusNoteHe = "האפליקציה מעודכנת לגרסה האחרונה (v$installedVer)",
                            statusNoteEn = "App is up to date (v$installedVer)"
                        ) }
                        vm.notifyStatus(
                            if (isEn) "Already on latest version (v$installedVer)"
                            else "כבר מותקנת אצלך הגרסה העדכנית ביותר"
                        )
                        return@launch
                    }

                    val installPi = buildDirectInstallPendingIntent(appCtx, outFile)
                    SonifyNotificationsEngine.postUpdateDownloadFinished(
                        appCtx = appCtx,
                        tagName = target.tagName,
                        installPendingIntent = installPi,
                        isEn = isEn
                    )

                    _state.update { curState -> curState.copy(
                        isDownloadingApk = false,
                        downloadProgressPct = 100,
                        downloadedApkFile = outFile,
                        hasInstallPermission = canInstallPackages(appCtx),
                        statusNoteHe = "העדכון ${target.tagName} הורד בהצלחה — לחץ 'התקן עדכון' (יימחק אוטומטית לאחר ההתקנה)",
                        statusNoteEn = "Update ${target.tagName} ready — tap 'Install Update' (auto-deletes after install)"
                    ) }
                    vm.notifyStatus(
                        if (isEn) "Update ${target.tagName} ready to install"
                        else "העדכון ${target.tagName} ירד ומוכן להתקנה!"
                    )
                    if (promptInstallWhenDone && appInForeground) {
                        withContext(Dispatchers.Main) {
                            launchApkInstaller(appCtx, outFile, vm)
                        }
                    }
                } else {
                    runCatching { tmpFile.delete() }
                    SonifyNotificationsEngine.postUpdateDownloadFailed(appCtx, target.tagName, isEn)
                    _state.update { curState -> curState.copy(
                        isDownloadingApk = false,
                        downloadProgressPct = 0,
                        statusNoteHe = "הורדת העדכון נכשלה — נסה שוב מאוחר יותר",
                        statusNoteEn = "Update download failed — please try again later"
                    ) }
                    vm.notifyStatus(
                        if (isEn) "Could not download update"
                        else "הורדת קובץ העדכון נכשלה"
                    )
                }
            } finally {
                isDownloadRunning.set(false)
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
            }
        }
    }

    /**
     * Silently splits the APK download into 60 parallel HTTP Range slices for maximum throughput,
     * writing directly to exact byte offsets via a thread-safe FileChannel.
     */
    private suspend fun downloadParallel60Parts(
        url: String,
        expectedSizeBytes: Long,
        tmpFile: File,
        userAgent: String
    ): Boolean = withContext(Dispatchers.IO) {
        val probe = runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept", "application/octet-stream")
                .header("Range", "bytes=0-0")
                .build()
            streamClient.newCall(req).execute().use { resp ->
                if (resp.code != 206) return@use null
                val finalUrl = resp.request.url.toString()
                val contentRange = resp.header("Content-Range").orEmpty()
                val parsedTotal = contentRange.substringAfter("/", "").trim().toLongOrNull() ?: 0L
                val total = if (parsedTotal > 0L) parsedTotal else expectedSizeBytes
                if (total < 1_000_000L) null else (finalUrl to total)
            }
        }.getOrNull() ?: return@withContext false

        val (directUrl, totalBytes) = probe
        val partCount = PARALLEL_PARTS
        val basePartSize = totalBytes / partCount
        if (basePartSize <= 0L) return@withContext false

        if (tmpFile.exists()) runCatching { tmpFile.delete() }

        val downloadedTotal = AtomicLong(0L)
        val lastReportedPct = AtomicInteger(1)
        val aborted = AtomicBoolean(false)
        val limiter = Semaphore(MAX_CONCURRENT_PARTS)

        val allSucceeded = runCatching {
            RandomAccessFile(tmpFile, "rw").use { raf ->
                raf.setLength(totalBytes)
                val channel = raf.channel
                val results = coroutineScope {
                    (0 until partCount).map { idx ->
                        val start = idx * basePartSize
                        val end = if (idx == partCount - 1) totalBytes - 1L else ((idx + 1) * basePartSize) - 1L
                        async(Dispatchers.IO) {
                            limiter.withPermit {
                                if (aborted.get()) return@withPermit false
                                var partOk = false
                                var attempt = 0
                                while (attempt < 3 && !partOk && !aborted.get()) {
                                    attempt++
                                    var writtenThisAttempt = 0L
                                    val attemptOk = runCatching {
                                        val reqUrl = if (attempt == 1) directUrl else url
                                        val req = Request.Builder()
                                            .url(reqUrl)
                                            .header("User-Agent", userAgent)
                                            .header("Accept", "application/octet-stream")
                                            .header("Range", "bytes=$start-$end")
                                            .build()
                                        streamClient.newCall(req).execute().use { resp ->
                                            if (resp.code != 206) return@use false
                                            val body = resp.body ?: return@use false
                                            val expectedLen = (end - start) + 1L
                                            var writePos = start
                                            val buf = ByteArray(32 * 1024)
                                            body.byteStream().use { inp ->
                                                while (!aborted.get()) {
                                                    val n = inp.read(buf)
                                                    if (n <= 0) break
                                                    val bb = ByteBuffer.wrap(buf, 0, n)
                                                    while (bb.hasRemaining()) {
                                                        val w = channel.write(bb, writePos)
                                                        if (w <= 0) break
                                                        writePos += w
                                                    }
                                                    writtenThisAttempt += n
                                                    val curTotal = downloadedTotal.addAndGet(n.toLong())
                                                    val pct = ((curTotal * 100L) / totalBytes).toInt().coerceIn(1, 99)
                                                    val prev = lastReportedPct.get()
                                                    if (pct > prev && lastReportedPct.compareAndSet(prev, pct)) {
                                                        _state.update { curState -> curState.copy(downloadProgressPct = pct) }
                                                        if (pct % 2 == 0 || pct >= 98) {
                                                            postProgressNotificationSafe(tmpFile, pct)
                                                        }
                                                    }
                                                }
                                            }
                                            writtenThisAttempt == expectedLen
                                        }
                                    }.getOrDefault(false)
                                    if (attemptOk) {
                                        partOk = true
                                    } else {
                                        if (writtenThisAttempt > 0L) {
                                            downloadedTotal.addAndGet(-writtenThisAttempt)
                                        }
                                        if (attempt < 3) delay(220L * attempt)
                                    }
                                }
                                if (!partOk) aborted.set(true)
                                partOk
                            }
                        }
                    }.awaitAll()
                }
                channel.force(false)
                results.all { it } && tmpFile.length() == totalBytes
            }
        }.getOrDefault(false)

        if (!allSucceeded) {
            runCatching { tmpFile.delete() }
        }
        allSucceeded
    }

    private fun downloadSingleStreamFallback(
        url: String,
        expectedSizeBytes: Long,
        tmpFile: File,
        userAgent: String
    ): Boolean {
        if (tmpFile.exists()) runCatching { tmpFile.delete() }
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept", "application/octet-stream")
                .build()
            streamClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val body = resp.body ?: return@use false
                val totalBytes = body.contentLength().let { if (it > 0L) it else expectedSizeBytes }
                var readBytes = 0L
                var lastPct = 1
                body.byteStream().use { inp ->
                    FileOutputStream(tmpFile).use { out ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            readBytes += n
                            if (totalBytes > 0L) {
                                val pct = ((readBytes * 100L) / totalBytes).toInt().coerceIn(1, 99)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    _state.update { curState -> curState.copy(downloadProgressPct = pct) }
                                    if (pct % 2 == 0 || pct >= 98) {
                                        postProgressNotificationSafe(tmpFile, pct)
                                    }
                                }
                            }
                        }
                        out.flush()
                    }
                }
                tmpFile.length() >= 500_000L
            }
        }.getOrDefault(false)
    }

    fun installDownloadedApk(context: Context, vm: AppViewModel? = null, apkFile: File? = _state.value.downloadedApkFile) {
        val appCtx = context.applicationContext
        val file = apkFile ?: return
        if (!file.exists() || file.length() < 500_000L) {
            _state.update { curState -> curState.copy(downloadedApkFile = null) }
            return
        }
        if (!isApkStrictlyNewerThanInstalled(appCtx, file)) {
            runCatching { file.delete() }
            _state.value.availableUpdate?.let { rememberVerifiedSameRelease(appCtx, it) }
            _state.update { curState -> curState.copy(
                downloadedApkFile = null,
                availableUpdate = null,
                statusNoteHe = "הגרסה כבר מותקנת — קובץ ההתקנה נמחק אוטומטית",
                statusNoteEn = "Already installed — installer APK deleted automatically"
            ) }
            vm?.notifyStatus(
                if (vm.uiState.value.strings.isEn) "Already installed — APK cleaned up"
                else "הגרסה כבר מותקנת — קובץ ה-APK נמחק"
            )
            return
        }
        launchApkInstaller(appCtx, file, vm)
    }

    private fun launchApkInstaller(appCtx: Context, apkFile: File, vm: AppViewModel? = null) {
        if (!canInstallPackages(appCtx)) {
            _state.update { curState -> curState.copy(hasInstallPermission = false) }
            vm?.notifyStatus(
                if (vm.uiState.value.strings.isEn) "Enable 'Install unknown apps' for Sonify, then tap Install Update"
                else "אשר 'התקנת אפליקציות לא מוכרות' עבור Sonify ואז לחץ התקן עדכון"
            )
            openInstallPermissionSettings(appCtx)
            return
        }
        runCatching {
            val authority = "${appCtx.packageName}.fileprovider"
            val apkUri = FileProvider.getUriForFile(appCtx, authority, apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appCtx.startActivity(intent)
        }.onFailure {
            vm?.notifyStatus(
                if (vm.uiState.value.strings.isEn) "Could not open APK installer"
                else "לא ניתן לפתוח את מתקין ה-APK — בדוק הרשאות"
            )
        }
    }

    private fun buildDirectInstallPendingIntent(appCtx: Context, apkFile: File): PendingIntent {
        val intent = if (canInstallPackages(appCtx)) {
            runCatching {
                val authority = "${appCtx.packageName}.fileprovider"
                val apkUri = FileProvider.getUriForFile(appCtx, authority, apkFile)
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(apkUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }.getOrNull()
        } else null

        val finalIntent = intent ?: Intent(appCtx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return PendingIntent.getActivity(
            appCtx,
            11101,
            finalIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun apkStorageDir(appCtx: Context): File =
        File(appCtx.filesDir, "app_updates").apply { if (!exists()) mkdirs() }

    private fun legacyCacheApkStorageDir(appCtx: Context): File =
        File(appCtx.cacheDir, "app_updates")

    private fun legacyApkStorageDir(appCtx: Context): File? =
        appCtx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, "app_updates") }

    private fun deleteStaleApksExcept(appCtx: Context, keepFileName: String) {
        listOfNotNull(apkStorageDir(appCtx), legacyCacheApkStorageDir(appCtx), legacyApkStorageDir(appCtx)).forEach { dir ->
            runCatching {
                dir.listFiles()?.forEach { f ->
                    if (f.isFile && f.name != keepFileName && f.name != "$keepFileName.part" &&
                        (f.name.endsWith(".apk", true) || f.name.endsWith(".part", true))
                    ) {
                        f.delete()
                    }
                }
            }
        }
    }

    private fun cleanupInstalledOrObsoleteApksInternal(appCtx: Context): File? {
        if (isDownloadRunning.get()) return _state.value.downloadedApkFile

        listOfNotNull(legacyCacheApkStorageDir(appCtx), legacyApkStorageDir(appCtx)).forEach { legacyDir ->
            runCatching {
                legacyDir.listFiles()?.forEach { f ->
                    if (f.isFile && (f.name.endsWith(".apk", true) || f.name.endsWith(".part", true))) {
                        f.delete()
                    }
                }
            }
        }

        val dir = apkStorageDir(appCtx)
        val files = dir.listFiles()?.toList().orEmpty()
        val validNewer = mutableListOf<File>()
        val nowMs = System.currentTimeMillis()

        for (f in files) {
            if (!f.isFile) continue
            if (f.name.endsWith(".part", ignoreCase = true)) {
                // Only purge stale crashed .part files older than 10 minutes
                if ((nowMs - f.lastModified()) > 10 * 60_000L) {
                    runCatching { f.delete() }
                }
                continue
            }
            if (!f.name.endsWith(".apk", ignoreCase = true)) {
                runCatching { f.delete() }
                continue
            }
            if (f.length() < 500_000L || !isApkStrictlyNewerThanInstalled(appCtx, f)) {
                runCatching { f.delete() }
            } else {
                validNewer.add(f)
            }
        }

        val newest = validNewer.maxByOrNull { it.lastModified() }
        validNewer.forEach { f ->
            if (f != newest) runCatching { f.delete() }
        }
        return newest
    }

    private fun getInstalledPackageInfo(context: Context): PackageInfo? {
        return runCatching {
            val pm = context.applicationContext.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
        }.getOrNull()
    }

    private fun getApkArchiveInfo(context: Context, apkFile: File): PackageInfo? {
        return runCatching {
            val pm = context.applicationContext.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
            }
        }.getOrNull()
    }

    private fun extractLongVersionCode(info: PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }

    private fun installedApkFile(appCtx: Context): File? {
        return runCatching {
            val path = appCtx.applicationInfo?.sourceDir.orEmpty()
            if (path.isBlank()) null else File(path).takeIf { it.exists() && it.isFile }
        }.getOrNull()
    }

    private fun installedApkSizeBytes(appCtx: Context): Long =
        installedApkFile(appCtx)?.length() ?: 0L

    private fun installedEffectiveTimestampMs(appCtx: Context, pkgInfo: PackageInfo?): Long {
        val lastUp = pkgInfo?.lastUpdateTime ?: 0L
        val firstIn = pkgInfo?.firstInstallTime ?: 0L
        val apkMod = installedApkFile(appCtx)?.lastModified() ?: 0L
        return maxOf(lastUp, firstIn, apkMod)
    }

    private fun computeFileSha256(file: File): String? {
        return runCatching {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { inp ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = inp.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    /**
     * Verifies a downloaded APK against the installed app:
     * - Must match this app's packageName and NEVER be a version downgrade.
     * - Accepts strictly higher base version or versionCode.
     * - For CI build releases sharing the same versionName & versionCode (e.g. v12.2.0-b651 over v12.2.0-b650),
     *   compares the APK's SHA-256 against the currently installed base.apk so a genuinely newer build installs cleanly,
     *   while the exact same build is rejected & deleted immediately.
     */
    private fun isApkStrictlyNewerThanInstalled(appCtx: Context, apkFile: File): Boolean {
        val archiveInfo = getApkArchiveInfo(appCtx, apkFile) ?: return false
        if (archiveInfo.packageName != appCtx.packageName) return false

        val installedVerName = installedVersionName(appCtx)
        val installedVerCode = installedVersionCode(appCtx)
        val apkVerName = archiveInfo.versionName?.trim().orEmpty()
        val apkVerCode = extractLongVersionCode(archiveInfo)

        // Never downgrade versionCode
        if (installedVerCode > 0L && apkVerCode in 1L until installedVerCode) return false

        val baseCmp = compareNumericVersions(extractBaseVersionString(apkVerName), extractBaseVersionString(installedVerName))
        if (baseCmp != null && baseCmp < 0) return false
        if (baseCmp != null && baseCmp > 0) return true
        if (apkVerCode > installedVerCode) return true

        // Same base version & same versionCode: check if the binary itself is genuinely different from installed base.apk
        val installedFile = installedApkFile(appCtx) ?: return false
        if (installedFile.length() == apkFile.length()) {
            val h1 = computeFileSha256(installedFile)
            val h2 = computeFileSha256(apkFile)
            if (h1 != null && h2 != null && h1 == h2) return false
        }
        val hInstalled = computeFileSha256(installedFile)
        val hCandidate = computeFileSha256(apkFile)
        return hInstalled != null && hCandidate != null && hInstalled != hCandidate
    }

    private fun releaseFingerprint(appCtx: Context, info: AppReleaseUpdateInfo): String {
        val installedVer = installedVersionName(appCtx)
        val installedCode = installedVersionCode(appCtx)
        val installedSize = installedApkSizeBytes(appCtx)
        return "${info.tagName}|${info.apkSizeBytes}|$installedVer|$installedCode|$installedSize"
    }

    private fun rememberVerifiedSameRelease(appCtx: Context, info: AppReleaseUpdateInfo) {
        val key = releaseFingerprint(appCtx, info)
        appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("verified_same_release_key", key)
            .apply()
    }

    private fun wasAlreadyVerifiedSame(appCtx: Context, info: AppReleaseUpdateInfo): Boolean {
        val saved = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString("verified_same_release_key", "").orEmpty()
        return saved.isNotBlank() && saved == releaseFingerprint(appCtx, info)
    }

    /**
     * Accurate pre-download update check:
     * 1. Immediately rejects if the remote APK byte size matches the installed base.apk exactly (0 false alerts!).
     * 2. Immediately rejects if previously verified identical for this installed build.
     * 3. Compares semantic base version (e.g. 12.3.0 > 12.2.0).
     * 4. When base version is equal (e.g. 12.2.0 vs v12.2.0-b650), checks build suffix, versionCode,
     *    and release publish timestamp against the device's install/update timestamp (with 10-minute grace window
     *    for builds installed directly from CI before/during Release creation).
     */
    private fun isReleaseStrictlyNewerForDevice(appCtx: Context, release: AppReleaseUpdateInfo): Boolean {
        if (wasAlreadyVerifiedSame(appCtx, release)) return false

        val pkgInfo = getInstalledPackageInfo(appCtx)
        val installedVerName = pkgInfo?.versionName?.trim().orEmpty().ifBlank { CURRENT_APP_VERSION }
        val installedVerCode = pkgInfo?.let { extractLongVersionCode(it) } ?: 0L
        val installedSize = installedApkSizeBytes(appCtx)

        // Exact byte-size match with the installed base.apk -> 100% already installed!
        if (release.apkSizeBytes > 500_000L && installedSize == release.apkSizeBytes) {
            return false
        }

        val remoteBaseStr = extractBaseVersionString(release.tagName).ifBlank { extractBaseVersionString(release.title) }
        val installedBaseStr = extractBaseVersionString(installedVerName)

        val baseCmp = compareNumericVersions(remoteBaseStr, installedBaseStr)
        if (baseCmp != null) {
            if (baseCmp > 0) return true
            if (baseCmp < 0) return false

            // Base semantic version is identical (e.g., 12.2.0 == 12.2.0)
            val remoteBuild = extractBuildSuffixNumber(release.tagName) ?: extractBuildSuffixNumber(release.title)
            if (remoteBuild == null) return false

            val installedBuild = extractBuildSuffixNumber(installedVerName)
            if (installedBuild != null) {
                return remoteBuild > installedBuild
            }

            if (installedVerCode >= remoteBuild) return false

            val installedTimeMs = installedEffectiveTimestampMs(appCtx, pkgInfo)
            if (release.publishedAtMs > 0L && installedTimeMs > 0L && release.publishedAtMs <= installedTimeMs + 10 * 60_000L) {
                return false
            }
            return release.publishedAtMs > 0L && installedTimeMs > 0L && release.publishedAtMs > installedTimeMs + 10 * 60_000L
        }
        return false
    }

    private fun extractBaseVersionString(raw: String): String {
        val trimmed = raw.trim().removePrefix("v").removePrefix("V")
        return trimmed.substringBefore("-").substringBefore("+").substringBefore("_").trim()
    }

    private fun extractBuildSuffixNumber(raw: String): Long? {
        val m = Regex("(?:[-_+.]?(?:b|build|r|rev)|\\+)(\\d+)", RegexOption.IGNORE_CASE).find(raw)
        return m?.groupValues?.getOrNull(1)?.toLongOrNull()
    }

    private fun parseIsoUtcMillis(raw: String): Long {
        val clean = raw.trim()
        if (clean.isBlank()) return 0L
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { return java.time.Instant.parse(clean).toEpochMilli() }
            runCatching { return java.time.OffsetDateTime.parse(clean).toInstant().toEpochMilli() }
        }
        val normalized = clean.replace(Regex("\\.\\d+(?=Z|[+-])"), "")
        for (pattern in listOf("yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ssXXX")) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.parse(normalized)?.time
            }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return 0L
    }

    private fun sanitizeTagForFilename(tag: String): String =
        tag.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "update" }

    private fun parseReleaseJson(obj: JSONObject): AppReleaseUpdateInfo? {
        if (obj.optBoolean("draft", false)) return null
        val tag = obj.optString("tag_name").trim()
        if (tag.isBlank()) return null
        val title = obj.optString("name").trim().ifBlank { tag }
        val notes = SonifyWhatsNewManager.sanitizeReleaseNotes(obj.optString("body")).take(240)
        val publishedMs = parseIsoUtcMillis(obj.optString("published_at").ifBlank { obj.optString("created_at") })

        val assets = obj.optJSONArray("assets") ?: JSONArray()
        var apkUrl = ""
        var apkSize = 0L
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name").lowercase()
            val dlUrl = a.optString("browser_download_url").trim()
            if (name.endsWith(".apk") && dlUrl.startsWith("https://")) {
                apkUrl = dlUrl
                apkSize = a.optLong("size", 0L)
                if (!name.contains("unsigned")) break
            }
        }

        return AppReleaseUpdateInfo(
            tagName = tag,
            title = title,
            apkDownloadUrl = apkUrl,
            releaseNotes = notes,
            apkSizeBytes = apkSize,
            publishedAtMs = publishedMs
        )
    }

    private fun fetchLatestReleaseInternal(): AppReleaseUpdateInfo? {
        fun buildReq(url: String): Request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Sonify-Updater/$CURRENT_APP_VERSION")
            .build()

        val latest = runCatching {
            httpClient.newCall(buildReq("https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest")).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                parseReleaseJson(JSONObject(resp.body?.string() ?: return@use null))
            }
        }.getOrNull()
        if (latest != null) return latest

        return runCatching {
            httpClient.newCall(buildReq("https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=5")).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val arr = JSONArray(resp.body?.string() ?: return@use null)
                var bestWithApk: AppReleaseUpdateInfo? = null
                var firstValid: AppReleaseUpdateInfo? = null
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val parsed = parseReleaseJson(item) ?: continue
                    if (firstValid == null) firstValid = parsed
                    if (parsed.apkDownloadUrl.isNotBlank()) {
                        bestWithApk = parsed
                        break
                    }
                }
                bestWithApk ?: firstValid
            }
        }.getOrNull()
    }

    private fun compareNumericVersions(vA: String, vB: String): Int? {
        val aParts = extractVersionParts(vA)
        val bParts = extractVersionParts(vB)
        if (aParts.isEmpty() || bParts.isEmpty()) return null
        val maxLen = maxOf(aParts.size, bParts.size)
        for (i in 0 until maxLen) {
            val av = aParts.getOrElse(i) { 0 }
            val bv = bParts.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    private fun extractVersionParts(raw: String): List<Int> =
        Regex("\\d+").findAll(raw).mapNotNull { it.value.toIntOrNull() }.take(3).toList()

    private fun postUpdateNotification(appCtx: Context, info: AppReleaseUpdateInfo) {
        SonifyNotificationsEngine.postAppUpdateNotification(
            appCtx = appCtx,
            title = "עדכון חדש ל-Sonify (${info.tagName})",
            body = info.releaseNotes.ifBlank { "גרסה חדשה זמינה להורדה והתקנה" }
        )
    }
}

/**
 * Clean Settings Card for App Updates (zero exposed repo URL, owner, repo name, token, or transfer details).
 */
@Composable
fun AppAutoUpdaterSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val upState by AppAutoUpdaterEngine.state.collectAsState()
    val notifState by SonifyNotificationsEngine.state.collectAsState()
    val prefs = upState.prefs
    val installedVer = remember(context) { AppAutoUpdaterEngine.installedVersionName(context) }
    val requestNotifPermission = rememberSonifyNotificationPermissionRequester { granted ->
        if (granted) {
            vm.notifyStatus(str.t("הרשאת התראות אושרה — תקבל התראה בכל עדכון חדש", "Notification permission granted for app updates"))
        } else {
            vm.notifyStatus(str.t("יש לאשר הרשאת התראות כדי לקבל התראת עדכון", "Grant notification permission to receive update alerts"))
        }
    }

    LaunchedEffect(Unit) {
        AppAutoUpdaterEngine.ensureLoaded(context)
        AppAutoUpdaterEngine.refreshUiOnCardEnter(context)
        SonifyNotificationsEngine.ensureLoaded(context)
        SonifyNotificationsEngine.refreshPermissionStatus(context)
    }

    val lg = LocalLiquidGlass.current
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier)
            .animateContentSize(),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(34.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.SystemUpdate, null, tint = accent, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        str.t("התראות והורדת עדכונים לאפליקציה", "App Update Alerts & Auto-Download"),
                        color = accent,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        str.t("גרסה מותקנת: v$installedVer", "Installed version: v$installedVer"),
                        color = SpotifySubtle,
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        str.t("הודע כשיצא עדכון חדש", "Notify When Update Is Available"),
                        color = SpotifyWhite,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        str.t("בודק אוטומטית גרסאות חדשות מעל הנוכחית ושולח התראה", "Automatically checks for newer versions and posts a notification"),
                        color = SpotifySubtle,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = prefs.notifyOnUpdateEnabled,
                    onCheckedChange = { v ->
                        AppAutoUpdaterEngine.updatePrefs(context) { it.copy(notifyOnUpdateEnabled = v) }
                        if (v && !SonifyNotificationsEngine.canPostNotifications(context)) {
                            requestNotifPermission()
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = onAccent, checkedTrackColor = accent)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        str.t("הורד קובץ עדכון (APK) אוטומטית", "Auto-Download Update APK"),
                        color = SpotifyWhite,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        str.t("מוריד רק גרסה חדשה יותר, מציע להתקין ומוחק את ה-APK לאחר ההתקנה", "Downloads only newer versions, prompts install & deletes APK afterward"),
                        color = SpotifySubtle,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = prefs.autoDownloadApkEnabled,
                    onCheckedChange = { v ->
                        AppAutoUpdaterEngine.updatePrefs(context) { it.copy(autoDownloadApkEnabled = v) }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = onAccent, checkedTrackColor = accent)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        str.t("הורדת עדכונים ב-Wi-Fi בלבד", "Download Updates on Wi-Fi Only"),
                        color = SpotifyWhite,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        str.t("חוסך חבילת נתונים סלולרית בעת הורדת קובץ ההתקנה", "Protects mobile data when downloading update files"),
                        color = SpotifySubtle,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = prefs.wifiOnlyDownload,
                    onCheckedChange = { v ->
                        AppAutoUpdaterEngine.updatePrefs(context) { it.copy(wifiOnlyDownload = v) }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = onAccent, checkedTrackColor = accent)
                )
            }

            if (prefs.notifyOnUpdateEnabled && !notifState.canPostNotifications) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { requestNotifPermission() },
                    shape = RoundedCornerShape(if (lg.isActive) 50.dp else 12.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.75f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.NotificationsActive, null, tint = accent, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        str.t("אשר הרשאת התראות כדי לקבל התראת עדכון", "Grant Notification Permission for Update Alerts"),
                        color = SpotifyWhite,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (!upState.hasInstallPermission) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { AppAutoUpdaterEngine.openInstallPermissionSettings(context) },
                    shape = RoundedCornerShape(if (lg.isActive) 50.dp else 12.dp),
                    border = BorderStroke(1.dp, Color(0xFFFFB74D).copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.VerifiedUser, null, tint = Color(0xFFFFB74D), modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        str.t("אשר הרשאת התקנת קובצי עדכון לאפליקציה", "Grant App Update Install Permission"),
                        color = SpotifyWhite,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (upState.statusNote(isEn).isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(upState.statusNote(isEn), color = SpotifySubtle, fontSize = 11.5.sp)
            }

            if (upState.isDownloadingApk) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = str.t(
                            "הורדה ברקע פעילה • ${upState.downloadProgressPct}%",
                            "Background download active • ${upState.downloadProgressPct}%"
                        ),
                        color = accent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(
                        onClick = { AppAutoUpdaterEngine.cancelActiveDownload(context) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text(str.cancel, color = Color(0xFFFF8A80), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
                LinearProgressIndicator(
                    progress = { (upState.downloadProgressPct / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                    color = accent,
                    trackColor = lgCardBg()
                )
            }

            Spacer(Modifier.height(10.dp))

            val foundUpdate = upState.availableUpdate
            val readyApk = upState.downloadedApkFile

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { AppAutoUpdaterEngine.checkForUpdate(context, vm, silent = false) },
                    enabled = !upState.isChecking && !upState.isDownloadingApk,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Refresh, null, tint = accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        if (upState.isChecking) str.t("בודק...", "Checking...") else str.t("בדוק עדכון", "Check Now"),
                        color = SpotifyWhite,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }

                if (!upState.isDownloadingApk && readyApk != null && readyApk.exists()) {
                    Button(
                        onClick = { AppAutoUpdaterEngine.installDownloadedApk(context, vm, readyApk) },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1.1f)
                    ) {
                        Icon(Icons.Rounded.InstallMobile, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("התקן עדכון", "Install Update"), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, maxLines = 1)
                    }
                } else if (foundUpdate != null) {
                    Button(
                        onClick = { AppAutoUpdaterEngine.downloadUpdateApk(context, vm, foundUpdate, promptInstallWhenDone = true) },
                        enabled = !upState.isDownloadingApk,
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1.1f)
                    ) {
                        Icon(Icons.Rounded.Download, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            str.t("הורד ${foundUpdate.tagName}", "Get ${foundUpdate.tagName}"),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
