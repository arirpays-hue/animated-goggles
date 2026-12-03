@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class AppReleaseUpdateInfo(
    val tagName: String,
    val title: String,
    val apkDownloadUrl: String,
    val apiAssetUrl: String = "",
    val htmlUrl: String,
    val releaseNotes: String = "",
    val apkSizeBytes: Long = 0L
)

data class AppAutoUpdaterPrefs(
    val notifyOnUpdateEnabled: Boolean = true,
    val autoDownloadApkEnabled: Boolean = false,
    val wifiOnlyDownload: Boolean = true,
    val checkIntervalHours: Int = 6,
    val repoOwner: String = AppAutoUpdaterEngine.DEFAULT_REPO_OWNER,
    val repoName: String = AppAutoUpdaterEngine.DEFAULT_REPO_NAME,
    val githubToken: String = ""
)

data class AppAutoUpdaterUiState(
    val prefs: AppAutoUpdaterPrefs = AppAutoUpdaterPrefs(),
    val isChecking: Boolean = false,
    val isDownloadingApk: Boolean = false,
    val downloadProgressPct: Int = 0,
    val availableUpdate: AppReleaseUpdateInfo? = null,
    val downloadedApkFile: File? = null,
    val lastCheckedAtMs: Long = 0L,
    val statusNoteHe: String = "",
    val statusNoteEn: String = ""
) {
    fun statusNote(isEn: Boolean): String = if (isEn) statusNoteEn else statusNoteHe
}

/**
 * Checks GitHub Releases (arirpays-hue/animated-goggles by default) for newer app versions,
 * posts a system notification once per new release, and downloads + launches the APK installer.
 */
object AppAutoUpdaterEngine {
    private const val PREF_NAME = "sonify_auto_updater_v1"
    private const val UPDATE_CHANNEL_ID = "sonify_app_updates_channel"
    private const val UPDATE_NOTIF_ID = 11099
    const val DEFAULT_REPO_OWNER = "arirpays-hue"
    const val DEFAULT_REPO_NAME = "animated-goggles"
    const val CURRENT_APP_VERSION = "12.2"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var periodicJob: Job? = null
    private var activeDownloadJob: Job? = null

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val streamClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val _state = MutableStateFlow(AppAutoUpdaterUiState())
    val state: StateFlow<AppAutoUpdaterUiState> = _state.asStateFlow()

    @Volatile private var loaded = false

    fun installedVersionName(context: Context): String {
        val pkgName = runCatching {
            val pm = context.applicationContext.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            info.versionName?.trim().orEmpty()
        }.getOrDefault("")
        return pkgName.ifBlank { CURRENT_APP_VERSION }
    }

    fun ensureLoaded(context: Context): AppAutoUpdaterPrefs {
        if (loaded) return _state.value.prefs
        synchronized(this) {
            if (loaded) return _state.value.prefs
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val savedOwner = p.getString("repo_owner", "").orEmpty().trim().ifBlank { DEFAULT_REPO_OWNER }
            val savedRepo = p.getString("repo_name", "").orEmpty().trim().ifBlank { DEFAULT_REPO_NAME }
            val savedToken = p.getString("github_token", "").orEmpty().trim()
            val prefs = AppAutoUpdaterPrefs(
                notifyOnUpdateEnabled = p.getBoolean("notify_update", true),
                autoDownloadApkEnabled = p.getBoolean("auto_dl_apk", false),
                wifiOnlyDownload = p.getBoolean("wifi_only_dl", true),
                checkIntervalHours = p.getInt("check_hours", 6).coerceIn(1, 72),
                repoOwner = savedOwner,
                repoName = savedRepo,
                githubToken = savedToken
            )
            val lastChecked = p.getLong("last_checked_ms", 0L)
            val existingApk = apkStorageDir(context.applicationContext)
                .listFiles { f -> f.isFile && f.name.endsWith(".apk", ignoreCase = true) && f.length() > 500_000L }
                ?.maxByOrNull { it.lastModified() }
            _state.value = _state.value.copy(
                prefs = prefs,
                lastCheckedAtMs = lastChecked,
                downloadedApkFile = existingApk
            )
            loaded = true
            return prefs
        }
    }

    fun updatePrefs(context: Context, transform: (AppAutoUpdaterPrefs) -> AppAutoUpdaterPrefs): AppAutoUpdaterPrefs {
        val cur = ensureLoaded(context)
        val next = transform(cur).let {
            it.copy(
                checkIntervalHours = it.checkIntervalHours.coerceIn(1, 72),
                repoOwner = it.repoOwner.trim(),
                repoName = it.repoName.trim(),
                githubToken = it.githubToken.trim()
            )
        }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("notify_update", next.notifyOnUpdateEnabled)
            .putBoolean("auto_dl_apk", next.autoDownloadApkEnabled)
            .putBoolean("wifi_only_dl", next.wifiOnlyDownload)
            .putInt("check_hours", next.checkIntervalHours)
            .putString("repo_owner", next.repoOwner)
            .putString("repo_name", next.repoName)
            .putString("github_token", next.githubToken)
            .apply()
        _state.value = _state.value.copy(prefs = next)
        return next
    }

    fun startPeriodicChecks(context: Context, vm: AppViewModel) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        if (periodicJob?.isActive == true) return
        periodicJob = scope.launch {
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
        activeDownloadJob?.cancel()
    }

    fun checkForUpdate(context: Context, vm: AppViewModel, silent: Boolean = false) {
        val appCtx = context.applicationContext
        val prefs = ensureLoaded(appCtx)
        if (_state.value.isChecking) return

        val installedVer = installedVersionName(appCtx)
        _state.value = _state.value.copy(
            isChecking = true,
            statusNoteHe = "בודק עדכונים ב-GitHub...",
            statusNoteEn = "Checking GitHub releases..."
        )

        scope.launch {
            val nowMs = System.currentTimeMillis()
            val sp = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            sp.edit().putLong("last_checked_ms", nowMs).apply()

            val targetRepo = resolveRepoSlug(prefs)
            if (targetRepo == null) {
                _state.value = _state.value.copy(
                    isChecking = false,
                    lastCheckedAtMs = nowMs,
                    statusNoteHe = "הגדר Owner/Repo של GitHub לבדיקת עדכונים אוטומטית",
                    statusNoteEn = "Set GitHub owner/repo to check releases automatically"
                )
                if (!silent) {
                    vm.notifyStatus(
                        if (vm.uiState.value.strings.isEn) "Set GitHub owner/repo first"
                        else "הגדר תחילה בעלים ושם ריפו של GitHub"
                    )
                }
                return@launch
            }

            val (owner, repoName) = targetRepo
            val (release, httpCode) = fetchLatestGitHubRelease(owner, repoName, prefs.githubToken)
            if (release == null) {
                val hintHe = when (httpCode) {
                    404 -> "לא נמצאו Releases ב-$owner/$repoName (אם הריפו פרטי, הזן GitHub Token)"
                    401, 403 -> "אין הרשאת גישה ל-$owner/$repoName (בדוק GitHub Token או מגבלת API)"
                    else -> "לא נמצאו שחרורים חדשים ב-$owner/$repoName (מותקן: v$installedVer)"
                }
                val hintEn = when (httpCode) {
                    404 -> "No release found on $owner/$repoName (if private repo, add GitHub Token)"
                    401, 403 -> "Access denied for $owner/$repoName (check GitHub Token or rate limit)"
                    else -> "No newer release on $owner/$repoName (Installed: v$installedVer)"
                }
                _state.value = _state.value.copy(
                    isChecking = false,
                    lastCheckedAtMs = nowMs,
                    statusNoteHe = hintHe,
                    statusNoteEn = hintEn
                )
                if (!silent) {
                    vm.notifyStatus(if (vm.uiState.value.strings.isEn) hintEn else hintHe)
                }
                return@launch
            }

            val isNewer = isRemoteVersionNewer(release.tagName, installedVer)
            if (!isNewer) {
                _state.value = _state.value.copy(
                    isChecking = false,
                    lastCheckedAtMs = nowMs,
                    availableUpdate = null,
                    statusNoteHe = "האפליקציה מעודכנת (מותקן v$installedVer • אחרון: ${release.tagName})",
                    statusNoteEn = "Up to date (Installed v$installedVer • Latest: ${release.tagName})"
                )
                if (!silent) {
                    vm.notifyStatus(
                        if (vm.uiState.value.strings.isEn) "App is up to date (v$installedVer)"
                        else "האפליקציה כבר מעודכנת (v$installedVer)"
                    )
                }
                return@launch
            }

            _state.value = _state.value.copy(
                isChecking = false,
                lastCheckedAtMs = nowMs,
                availableUpdate = release,
                statusNoteHe = "עדכון חדש זמין: ${release.tagName}",
                statusNoteEn = "New update available: ${release.tagName}"
            )

            val lastNotifiedTag = sp.getString("last_notified_tag", "").orEmpty()
            if (prefs.notifyOnUpdateEnabled && (!silent || lastNotifiedTag != release.tagName)) {
                sp.edit().putString("last_notified_tag", release.tagName).apply()
                postUpdateNotification(appCtx, release)
            }

            val canAutoDl = prefs.autoDownloadApkEnabled &&
                release.apkDownloadUrl.isNotBlank() &&
                (!prefs.wifiOnlyDownload || vm.repo.isOnWifi())
            if (canAutoDl) {
                downloadUpdateApk(appCtx, vm, release, promptInstallWhenDone = true)
            } else if (!silent) {
                vm.notifyStatus(
                    if (vm.uiState.value.strings.isEn) "Update ${release.tagName} is ready to download"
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
        val prefs = ensureLoaded(context)
        val hasToken = prefs.githubToken.isNotBlank()
        val downloadEndpoint = if (hasToken && target.apiAssetUrl.isNotBlank()) target.apiAssetUrl else target.apkDownloadUrl
        if (downloadEndpoint.isBlank()) {
            openReleasePageInBrowser(context, target.htmlUrl)
            return
        }
        if (_state.value.isDownloadingApk) return

        val appCtx = context.applicationContext
        _state.value = _state.value.copy(
            isDownloadingApk = true,
            downloadProgressPct = 1,
            statusNoteHe = "מוריד עדכון ${target.tagName}...",
            statusNoteEn = "Downloading ${target.tagName}..."
        )

        activeDownloadJob?.cancel()
        activeDownloadJob = scope.launch {
            val outFile = File(apkStorageDir(appCtx), "Sonify_${target.tagName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.apk")
            val tmpFile = File(outFile.parentFile, "${outFile.name}.part")
            val ok = runCatching {
                val reqBuilder = Request.Builder()
                    .url(downloadEndpoint)
                    .header("User-Agent", "Sonify-Updater/$CURRENT_APP_VERSION")
                    .header("Accept", "application/octet-stream")
                if (hasToken) {
                    reqBuilder.header("Authorization", "Bearer ${prefs.githubToken}")
                }
                streamClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val body = resp.body ?: return@use false
                    val totalBytes = body.contentLength().let { if (it > 0L) it else target.apkSizeBytes }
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
                                        _state.value = _state.value.copy(downloadProgressPct = pct)
                                    }
                                }
                            }
                            out.flush()
                        }
                    }
                    if (tmpFile.length() < 500_000L) {
                        tmpFile.delete()
                        return@use false
                    }
                    if (outFile.exists()) outFile.delete()
                    tmpFile.renameTo(outFile)
                }
            }.getOrDefault(false)

            if (ok && outFile.exists()) {
                _state.value = _state.value.copy(
                    isDownloadingApk = false,
                    downloadProgressPct = 100,
                    downloadedApkFile = outFile,
                    statusNoteHe = "העדכון ${target.tagName} הורד בהצלחה — מוכן להתקנה",
                    statusNoteEn = "Update ${target.tagName} downloaded — ready to install"
                )
                vm.notifyStatus(
                    if (vm.uiState.value.strings.isEn) "Update ${target.tagName} downloaded!"
                    else "העדכון ${target.tagName} ירד למכשיר!"
                )
                if (promptInstallWhenDone) {
                    withContext(Dispatchers.Main) {
                        launchApkInstaller(appCtx, outFile, vm)
                    }
                }
            } else {
                runCatching { tmpFile.delete() }
                _state.value = _state.value.copy(
                    isDownloadingApk = false,
                    downloadProgressPct = 0,
                    statusNoteHe = "הורדת ה-APK נכשלה — אפשר לפתוח את דף השחרור",
                    statusNoteEn = "APK download failed — open release page"
                )
                vm.notifyStatus(
                    if (vm.uiState.value.strings.isEn) "Could not download APK automatically"
                    else "הורדת קובץ העדכון נכשלה"
                )
            }
        }
    }

    fun installDownloadedApk(context: Context, vm: AppViewModel? = null, apkFile: File? = _state.value.downloadedApkFile) {
        val file = apkFile ?: return
        if (!file.exists() || file.length() < 500_000L) return
        launchApkInstaller(context.applicationContext, file, vm)
    }

    fun openReleasePageInBrowser(context: Context, htmlUrl: String) {
        val clean = htmlUrl.trim().ifBlank { "https://github.com/$DEFAULT_REPO_OWNER/$DEFAULT_REPO_NAME/releases" }
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(clean)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    private fun launchApkInstaller(appCtx: Context, apkFile: File, vm: AppViewModel? = null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !appCtx.packageManager.canRequestPackageInstalls()) {
            vm?.notifyStatus(
                if (vm.uiState.value.strings.isEn) "Allow 'Install unknown apps' for Sonify, then tap Install APK"
                else "אשר 'התקנת אפליקציות לא מוכרות' עבור Sonify ואז לחץ התקן APK"
            )
            runCatching {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${appCtx.packageName}")
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                appCtx.startActivity(permIntent)
            }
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
                if (vm.uiState.value.strings.isEn) "Could not launch installer (check FileProvider paths)"
                else "לא ניתן לפתוח את מתקין ה-APK — בדוק הרשאות"
            )
        }
    }

    private fun apkStorageDir(appCtx: Context): File =
        File(appCtx.cacheDir, "app_updates").apply { if (!exists()) mkdirs() }

    private fun resolveRepoSlug(prefs: AppAutoUpdaterPrefs): Pair<String, String>? {
        val rawOwner = prefs.repoOwner.trim()
            .replace(Regex("^https?://(?:www\\.)?github\\.com/", RegexOption.IGNORE_CASE), "")
            .trim('/')
        if (rawOwner.contains("/")) {
            val parts = rawOwner.split("/").filter { it.isNotBlank() }
            if (parts.size >= 2) return parts[0] to parts[1].removeSuffix(".git")
        }
        val cleanOwner = rawOwner.trim()
        val cleanRepo = prefs.repoName.trim()
            .replace(Regex("^https?://(?:www\\.)?github\\.com/[^/]+/", RegexOption.IGNORE_CASE), "")
            .substringBefore("/")
            .removeSuffix(".git")
        return if (cleanOwner.isNotBlank() && cleanRepo.isNotBlank()) cleanOwner to cleanRepo else null
    }

    private fun parseReleaseJson(obj: JSONObject, owner: String, repoName: String): AppReleaseUpdateInfo? {
        if (obj.optBoolean("draft", false)) return null
        val tag = obj.optString("tag_name").trim()
        if (tag.isBlank()) return null
        val title = obj.optString("name").trim().ifBlank { tag }
        val htmlUrl = obj.optString("html_url").trim().ifBlank { "https://github.com/$owner/$repoName/releases" }
        val notes = obj.optString("body").trim().take(240)

        val assets = obj.optJSONArray("assets") ?: JSONArray()
        var apkUrl = ""
        var apiAssetUrl = ""
        var apkSize = 0L
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name").lowercase()
            val dlUrl = a.optString("browser_download_url").trim()
            val assetApi = a.optString("url").trim()
            if (name.endsWith(".apk") && dlUrl.startsWith("https://")) {
                apkUrl = dlUrl
                apiAssetUrl = assetApi
                apkSize = a.optLong("size", 0L)
                if (!name.contains("unsigned")) break
            }
        }

        return AppReleaseUpdateInfo(
            tagName = tag,
            title = title,
            apkDownloadUrl = apkUrl,
            apiAssetUrl = apiAssetUrl,
            htmlUrl = htmlUrl,
            releaseNotes = notes,
            apkSizeBytes = apkSize
        )
    }

    private fun fetchLatestGitHubRelease(
        owner: String,
        repoName: String,
        token: String
    ): Pair<AppReleaseUpdateInfo?, Int> {
        var lastCode = 0
        fun buildReq(url: String): Request {
            val b = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Sonify-Updater/$CURRENT_APP_VERSION")
            if (token.isNotBlank()) b.header("Authorization", "Bearer $token")
            return b.build()
        }

        val latest = runCatching {
            httpClient.newCall(buildReq("https://api.github.com/repos/$owner/$repoName/releases/latest")).execute().use { resp ->
                lastCode = resp.code
                if (!resp.isSuccessful) return@use null
                parseReleaseJson(JSONObject(resp.body?.string() ?: return@use null), owner, repoName)
            }
        }.getOrNull()
        if (latest != null) return latest to lastCode

        // Fallback: query recent releases list (handles pre-releases or repos without a 'latest' stable marker)
        val fromList = runCatching {
            httpClient.newCall(buildReq("https://api.github.com/repos/$owner/$repoName/releases?per_page=5")).execute().use { resp ->
                if (resp.isSuccessful) lastCode = resp.code
                if (!resp.isSuccessful) return@use null
                val arr = JSONArray(resp.body?.string() ?: return@use null)
                var bestWithApk: AppReleaseUpdateInfo? = null
                var firstValid: AppReleaseUpdateInfo? = null
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val parsed = parseReleaseJson(item, owner, repoName) ?: continue
                    if (firstValid == null) firstValid = parsed
                    if (parsed.apkDownloadUrl.isNotBlank()) {
                        bestWithApk = parsed
                        break
                    }
                }
                bestWithApk ?: firstValid
            }
        }.getOrNull()
        return fromList to lastCode
    }

    private fun isRemoteVersionNewer(remoteTag: String, currentVersion: String): Boolean {
        val rParts = extractVersionParts(remoteTag)
        val cParts = extractVersionParts(currentVersion)
        if (rParts.isEmpty() || cParts.isEmpty()) {
            return remoteTag.trim().lowercase() != currentVersion.trim().lowercase()
        }
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val rv = rParts.getOrElse(i) { 0 }
            val cv = cParts.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    private fun extractVersionParts(raw: String): List<Int> =
        Regex("\\d+").findAll(raw).mapNotNull { it.value.toIntOrNull() }.take(4).toList()

    private fun postUpdateNotification(appCtx: Context, info: AppReleaseUpdateInfo) {
        runCatching {
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    UPDATE_CHANNEL_ID,
                    "Sonify App Updates",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
                nm.createNotificationChannel(ch)
            }
            val openIntent = Intent(appCtx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                appCtx,
                UPDATE_NOTIF_ID,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(appCtx, UPDATE_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("עדכון חדש ל-Sonify (${info.tagName})")
                .setContentText(info.releaseNotes.ifBlank { "גרסה חדשה זמינה להורדה והתקנה" })
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            nm.notify(UPDATE_NOTIF_ID, notif)
        }
    }
}

/**
 * Settings Card: Automatic App Update Checker, System Notification & Direct APK Downloader.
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
    val prefs = upState.prefs
    val installedVer = remember(context) { AppAutoUpdaterEngine.installedVersionName(context) }

    LaunchedEffect(Unit) {
        AppAutoUpdaterEngine.ensureLoaded(context)
    }

    var ownerInput by remember(prefs.repoOwner) { mutableStateOf(prefs.repoOwner) }
    var repoInput by remember(prefs.repoName) { mutableStateOf(prefs.repoName) }
    var tokenInput by remember(prefs.githubToken) { mutableStateOf(prefs.githubToken) }
    var showToken by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(34.dp).clip(CircleShape).background(SpotifyGreen.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.SystemUpdate, null, tint = SpotifyGreen, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        str.t("התראות והורדת עדכונים לאפליקציה", "App Update Alerts & APK Downloader"),
                        color = SpotifyGreen,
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
                        str.t("בודק אוטומטית שחרורים חדשים ב-GitHub ושולח התראה", "Checks GitHub Releases periodically and posts a notification"),
                        color = SpotifySubtle,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = prefs.notifyOnUpdateEnabled,
                    onCheckedChange = { v ->
                        AppAutoUpdaterEngine.updatePrefs(context) { it.copy(notifyOnUpdateEnabled = v) }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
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
                        str.t("מוריד אוטומטית את ה-APK כשנמצא עדכון ומציע להתקין", "Automatically downloads the release APK and opens installer"),
                        color = SpotifySubtle,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = prefs.autoDownloadApkEnabled,
                    onCheckedChange = { v ->
                        AppAutoUpdaterEngine.updatePrefs(context) { it.copy(autoDownloadApkEnabled = v) }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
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
                        str.t("חוסך חבילת נתונים סלולרית בעת הורדת קובץ ההתקנה", "Protects mobile data when downloading release APKs"),
                        color = SpotifySubtle,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = prefs.wifiOnlyDownload,
                    onCheckedChange = { v ->
                        AppAutoUpdaterEngine.updatePrefs(context) { it.copy(wifiOnlyDownload = v) }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = ownerInput,
                    onValueChange = {
                        ownerInput = it
                        AppAutoUpdaterEngine.updatePrefs(context) { p -> p.copy(repoOwner = it) }
                    },
                    label = { Text(str.t("בעלים (GitHub User)", "GitHub Owner")) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = repoInput,
                    onValueChange = {
                        repoInput = it
                        AppAutoUpdaterEngine.updatePrefs(context) { p -> p.copy(repoName = it) }
                    },
                    label = { Text(str.t("שם ריפו (Repo)", "Repo Name")) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = tokenInput,
                onValueChange = {
                    tokenInput = it
                    AppAutoUpdaterEngine.updatePrefs(context) { p -> p.copy(githubToken = it) }
                },
                label = { Text(str.t("GitHub Token (רק אם הריפו Private)", "GitHub Token (Private Repo Only)")) },
                singleLine = true,
                visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showToken = !showToken }) {
                        Icon(
                            if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = null,
                            tint = SpotifySubtle
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            if (upState.statusNote(isEn).isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(upState.statusNote(isEn), color = SpotifySubtle, fontSize = 11.5.sp)
            }

            if (upState.isDownloadingApk) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (upState.downloadProgressPct / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                    color = SpotifyGreen,
                    trackColor = SpotifyCard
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
                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.7f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Refresh, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        if (upState.isChecking) str.t("בודק...", "Checking...") else str.t("בדוק עדכון", "Check Now"),
                        color = SpotifyWhite,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }

                if (foundUpdate != null) {
                    Button(
                        onClick = { AppAutoUpdaterEngine.downloadUpdateApk(context, vm, foundUpdate, promptInstallWhenDone = true) },
                        enabled = !upState.isDownloadingApk,
                        colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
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
                } else if (readyApk != null && readyApk.exists()) {
                    Button(
                        onClick = { AppAutoUpdaterEngine.installDownloadedApk(context, vm, readyApk) },
                        colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1.1f)
                    ) {
                        Icon(Icons.Rounded.InstallMobile, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("התקן APK", "Install APK"), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
