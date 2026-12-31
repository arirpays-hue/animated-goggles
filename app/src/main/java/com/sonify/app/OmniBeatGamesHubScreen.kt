// OmniBeat Games Hub & Fullscreen Web Player (v2.19 — High-FPS WebGL GPU Booster + Zero-Stutter DOM + Max Refresh Rate + Antivirus & Settings)
@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.webkit.RenderProcessGoneDetail
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.Manifest
import android.content.pm.PackageManager
import android.os.Message
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL

// =====================================================================
// 0. PERSISTENT GAMES SETTINGS, ANTIVIRUS SHIELD & CRASH-PROOF IMAGE CACHE
// =====================================================================
private enum class GamePerformanceMode(
    val dprCap: Float,
    val forceNoAntialias: Boolean,
    val labelHe: String,
    val labelEn: String
) {
    BALANCED_BOOST(1.35f, false, "בוסט חכם (חד + מהיר)", "Smart Boost (1.35x)"),
    MAX_FPS(1.0f, true, "מקסימום FPS (טורבו)", "Max FPS Turbo (1.0x)"),
    NATIVE_QUALITY(0f, false, "רזולוציה מקורית (כבד)", "Native Resolution");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun next(): GamePerformanceMode {
        val all = values()
        return all[(ordinal + 1) % all.size]
    }
}

private data class GamesSecuritySettings(
    val adBlockerEnabled: Boolean = true,
    val skipPrerollSdk: Boolean = true,
    val showExternalCatalog: Boolean = true,
    val antivirusEnabled: Boolean = true,
    val antivirusStrictMode: Boolean = true,
    val performanceMode: GamePerformanceMode = GamePerformanceMode.BALANCED_BOOST,
    val showFpsOverlay: Boolean = false
)

private object OmniBeatGamesSecurityPrefs {
    private const val PREFS_NAME = "omnibeat_games_settings_v1"
    private const val KEY_ADBLOCK = "adblock_enabled"
    private const val KEY_SKIP_PREROLL = "skip_preroll_sdk"
    private const val KEY_SHOW_EXTERNAL = "show_external_catalog"
    private const val KEY_AV_ENABLED = "antivirus_enabled"
    private const val KEY_AV_STRICT = "antivirus_strict"
    private const val KEY_PERF_MODE = "game_perf_mode"
    private const val KEY_SHOW_FPS = "show_fps_overlay"

    private var loaded = false
    private val _settings = MutableStateFlow(GamesSecuritySettings())
    val settings: StateFlow<GamesSecuritySettings> = _settings.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        runCatching {
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val perfName = sp.getString(KEY_PERF_MODE, GamePerformanceMode.BALANCED_BOOST.name)
            val perf = runCatching { GamePerformanceMode.valueOf(perfName ?: "") }
                .getOrDefault(GamePerformanceMode.BALANCED_BOOST)
            _settings.value = GamesSecuritySettings(
                adBlockerEnabled = sp.getBoolean(KEY_ADBLOCK, true),
                skipPrerollSdk = sp.getBoolean(KEY_SKIP_PREROLL, true),
                showExternalCatalog = sp.getBoolean(KEY_SHOW_EXTERNAL, true),
                antivirusEnabled = sp.getBoolean(KEY_AV_ENABLED, true),
                antivirusStrictMode = sp.getBoolean(KEY_AV_STRICT, true),
                performanceMode = perf,
                showFpsOverlay = sp.getBoolean(KEY_SHOW_FPS, false)
            )
        }
    }

    fun update(context: Context, transform: (GamesSecuritySettings) -> GamesSecuritySettings) {
        ensureLoaded(context)
        val next = transform(_settings.value)
        _settings.value = next
        runCatching {
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            sp.edit()
                .putBoolean(KEY_ADBLOCK, next.adBlockerEnabled)
                .putBoolean(KEY_SKIP_PREROLL, next.skipPrerollSdk)
                .putBoolean(KEY_SHOW_EXTERNAL, next.showExternalCatalog)
                .putBoolean(KEY_AV_ENABLED, next.antivirusEnabled)
                .putBoolean(KEY_AV_STRICT, next.antivirusStrictMode)
                .putString(KEY_PERF_MODE, next.performanceMode.name)
                .putBoolean(KEY_SHOW_FPS, next.showFpsOverlay)
                .apply()
        }
    }

    fun restoreRecommended(context: Context) {
        update(context) {
            GamesSecuritySettings(
                adBlockerEnabled = true,
                skipPrerollSdk = true,
                showExternalCatalog = true,
                antivirusEnabled = true,
                antivirusStrictMode = true,
                performanceMode = GamePerformanceMode.BALANCED_BOOST,
                showFpsOverlay = it.showFpsOverlay
            )
        }
    }
}

// =====================================================================
// 0B. WEBGL / 3D GPU PERFORMANCE BOOSTER (DPR SCALING + LOW-LATENCY GPU)
// =====================================================================
private object OmniBeatGamePerformanceBooster {
    fun buildBoostJs(mode: GamePerformanceMode, reportFps: Boolean): String {
        val dprCapStr = if (mode.dprCap > 0f) mode.dprCap.toString() else "0"
        val noAaLit = if (mode.forceNoAntialias) "true" else "false"
        val fpsLit = if (reportFps) "true" else "false"
        return """
        (function(){
          var cap = $dprCapStr;
          var noAa = $noAaLit;
          var reportFps = $fpsLit;

          // 1. Hardware-Adaptive DPR Scaling (dramatically lowers GPU fill-rate on 3x/3.5x displays!)
          try {
            if (!window.__omniRealDpr) {
              window.__omniRealDpr = Number(window.devicePixelRatio) || 1;
            }
            var targetDpr = cap > 0 ? Math.min(window.__omniRealDpr, cap) : window.__omniRealDpr;
            if (Math.abs((window.devicePixelRatio || 1) - targetDpr) > 0.01) {
              Object.defineProperty(window, 'devicePixelRatio', {
                configurable: true,
                get: function() { return targetDpr; }
              });
            }
          } catch(e){}

          // 2. Patch WebGL & 2D getContext for High-Performance GPU + Desynchronized Swapchain
          if (!window.__omniGpuPatched) {
            window.__omniGpuPatched = true;
            try {
              var origGetCtx = HTMLCanvasElement.prototype.getContext;
              HTMLCanvasElement.prototype.getContext = function(type, attrs) {
                var t = String(type || '').toLowerCase();
                if (t === 'webgl' || t === 'webgl2' || t === 'experimental-webgl') {
                  var opts = {};
                  if (attrs && typeof attrs === 'object') {
                    for (var k in attrs) {
                      if (Object.prototype.hasOwnProperty.call(attrs, k)) opts[k] = attrs[k];
                    }
                  }
                  opts.powerPreference = 'high-performance';
                  if (opts.desynchronized === undefined) opts.desynchronized = true;
                  if (window.__omniNoAa) opts.antialias = false;
                  return origGetCtx.call(this, type, opts);
                }
                if (t === '2d') {
                  var opts2d = (attrs && typeof attrs === 'object') ? Object.assign({}, attrs) : {};
                  if (opts2d.desynchronized === undefined) opts2d.desynchronized = true;
                  return origGetCtx.call(this, type, opts2d);
                }
                return origGetCtx.call(this, type, attrs);
              };
            } catch(e){}

            try {
              var st = document.createElement('style');
              st.textContent = 'canvas { touch-action: none; will-change: transform; }';
              (document.head || document.documentElement).appendChild(st);
            } catch(e){}
          }
          window.__omniNoAa = noAa;

          // 3. Trigger engine resize if a 3D canvas was already allocated at huge native 3x DPR
          try {
            if (cap > 0 && !window.__omniResizedOnce) {
              var cList = document.getElementsByTagName('canvas');
              for (var i = 0; i < cList.length; i++) {
                var c = cList[i];
                var cw = c.clientWidth || window.innerWidth;
                if (cw > 100 && c.width > cw * (cap + 0.35)) {
                  window.__omniResizedOnce = true;
                  window.dispatchEvent(new Event('resize'));
                  break;
                }
              }
            }
          } catch(e){}

          // 4. Optional lightweight FPS reporter (only runs when user enables FPS overlay)
          window.__omniReportFps = reportFps;
          if (reportFps && !window.__omniFpsLoop) {
            window.__omniFpsLoop = true;
            var frames = 0;
            var last = performance.now();
            function tick(now) {
              if (!window.__omniReportFps) {
                window.__omniFpsLoop = false;
                return;
              }
              frames++;
              if (now - last >= 1000) {
                var fps = Math.round((frames * 1000) / (now - last));
                frames = 0;
                last = now;
                try {
                  if (window.OmniBeatGameBridge && typeof window.OmniBeatGameBridge.reportFps === 'function') {
                    window.OmniBeatGameBridge.reportFps(fps);
                  }
                } catch(e){}
              }
              requestAnimationFrame(tick);
            }
            requestAnimationFrame(tick);
          }
        })();
        """.trimIndent()
    }
}

private enum class AntivirusVerdict { SAFE, WARNING, BLOCKED }

private data class GameSecurityReport(
    val gameId: String,
    val gameTitle: String,
    val verdict: AntivirusVerdict,
    val reasonsHe: List<String>,
    val reasonsEn: List<String>
)

private data class AntivirusThreatEvent(
    val id: Long,
    val timeLabel: String,
    val gameTitle: String,
    val categoryHe: String,
    val categoryEn: String,
    val detail: String,
    val severity: AntivirusVerdict
)

private object OmniBeatGameAntivirusEngine {
    private val DANGEROUS_SCHEMES = listOf(
        "javascript:", "vbscript:", "file:", "content:", "intent:", "market:", "tel:", "sms:", "data:text/html"
    )

    private val DANGEROUS_FILE_EXTENSIONS = listOf(
        ".apk", ".xapk", ".apks", ".aab", ".dex", ".odex", ".so", ".elf",
        ".exe", ".msi", ".bat", ".cmd", ".sh", ".vbs", ".ps1", ".scr",
        ".jar", ".dmg", ".pkg", ".crx", ".dll", ".pif", ".hta", ".reg"
    )

    private val DANGEROUS_MIME_TOKENS = listOf(
        "vnd.android.package-archive",
        "x-msdownload",
        "x-msdos-program",
        "x-sh",
        "x-shellscript",
        "x-executable",
        "x-dosexec",
        "x-elf",
        "java-archive"
    )

    private val MALICIOUS_HOST_SIGNATURES = listOf(
        "coinhive", "coin-hive", "cryptoloot", "minero.cc", "jsecoin",
        "webminepool", "authedmine", "deepminer", "ppoi.org", "cryptonight",
        "wasm-miner", "monerominer", "xmr-miner", "ad-maven", "admaven",
        "popads.net", "popcash.net", "propellerads", "adsterra", "exoclick",
        "highperformanceformat", "trafficjunky", "juicyads", "clickadu",
        "hilltopads", "monetag", "pushame", "pushnami", "notifpush"
    )

    private val XSS_OR_INJECTION_PATTERNS = listOf(
        "<script", "javascript:", "onerror=", "onload=", "document.cookie",
        "eval(", "fromcharcode(", "vnd.android.package-archive"
    )

    private val IPV4_HOST_REGEX = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    private val _threatLogs = MutableStateFlow<List<AntivirusThreatEvent>>(emptyList())
    val threatLogs: StateFlow<List<AntivirusThreatEvent>> = _threatLogs.asStateFlow()

    private val _quarantined = MutableStateFlow<Map<String, GameSecurityReport>>(emptyMap())
    val quarantined: StateFlow<Map<String, GameSecurityReport>> = _quarantined.asStateFlow()

    private val _blockedRuntimeCount = MutableStateFlow(0)
    val blockedRuntimeCount: StateFlow<Int> = _blockedRuntimeCount.asStateFlow()

    private val _lastScanStats = MutableStateFlow(0 to 0)
    val lastScanStats: StateFlow<Pair<Int, Int>> = _lastScanStats.asStateFlow()

    private val _userAllowedOverrides = MutableStateFlow<Set<String>>(emptySet())
    val userAllowedOverrides: StateFlow<Set<String>> = _userAllowedOverrides.asStateFlow()

    private val _latestAlert = MutableStateFlow<String?>(null)
    val latestAlert: StateFlow<String?> = _latestAlert.asStateFlow()

    fun clearLatestAlert() {
        _latestAlert.value = null
    }

    fun clearThreatLogs() {
        _threatLogs.value = emptyList()
        _blockedRuntimeCount.value = 0
    }

    fun allowQuarantinedGame(gameId: String) {
        _userAllowedOverrides.value = _userAllowedOverrides.value + gameId
    }

    fun reQuarantineGame(gameId: String) {
        _userAllowedOverrides.value = _userAllowedOverrides.value - gameId
    }

    private fun nowTimeLabel(): String = runCatching {
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
    }.getOrDefault("--:--")

    fun logThreat(
        gameTitle: String,
        categoryHe: String,
        categoryEn: String,
        detail: String,
        severity: AntivirusVerdict = AntivirusVerdict.BLOCKED,
        isEn: Boolean = false
    ) {
        val evt = AntivirusThreatEvent(
            id = System.nanoTime(),
            timeLabel = nowTimeLabel(),
            gameTitle = gameTitle.take(32),
            categoryHe = categoryHe,
            categoryEn = categoryEn,
            detail = detail.take(120),
            severity = severity
        )
        _threatLogs.value = (listOf(evt) + _threatLogs.value).take(50)
        _blockedRuntimeCount.value = _blockedRuntimeCount.value + 1
        _latestAlert.value = if (isEn) {
            "Shield blocked $categoryEn"
        } else {
            "אנטי-וירוס חסם: $categoryHe"
        }
    }

    private fun hasDangerousExtension(urlLower: String): String? {
        val cleanPath = urlLower.substringBefore("#").substringBefore("?")
        val extHit = DANGEROUS_FILE_EXTENSIONS.firstOrNull { cleanPath.endsWith(it) }
        if (extHit != null) return extHit
        val query = urlLower.substringAfter("?", "")
        if (query.isNotBlank()) {
            return DANGEROUS_FILE_EXTENSIONS.firstOrNull { ext ->
                query.contains("$ext&") || query.endsWith(ext) || query.contains("${ext}%")
            }
        }
        return null
    }

    fun scanGame(game: CloudGameItem, strict: Boolean): GameSecurityReport {
        val reasonsHe = mutableListOf<String>()
        val reasonsEn = mutableListOf<String>()
        var verdict = AntivirusVerdict.SAFE

        val play = game.playUrl.trim()
        val playLow = play.lowercase()
        val coverLow = game.coverUrl.trim().lowercase()

        if (play.isNotBlank()) {
            val badScheme = DANGEROUS_SCHEMES.firstOrNull { playLow.startsWith(it) }
            if (badScheme != null) {
                verdict = AntivirusVerdict.BLOCKED
                reasonsHe.add("פרוטוקול הזרקה מסוכן ($badScheme)")
                reasonsEn.add("Dangerous injection scheme ($badScheme)")
            }

            if (playLow.startsWith("http://") && strict) {
                verdict = AntivirusVerdict.BLOCKED
                reasonsHe.add("קישור לא מוצפן (HTTP) נחסם במצב מחמיר")
                reasonsEn.add("Unencrypted HTTP stream blocked in strict mode")
            }

            if (playLow.contains("../") || playLow.contains("..\\") || playLow.contains("%2e%2e")) {
                verdict = AntivirusVerdict.BLOCKED
                reasonsHe.add("ניסיון Path Traversal בקישור")
                reasonsEn.add("Path traversal pattern detected")
            }

            val extHit = hasDangerousExtension(playLow)
            if (extHit != null) {
                verdict = AntivirusVerdict.BLOCKED
                reasonsHe.add("קישור לקובץ הרצה/התקנה זדוני ($extHit)")
                reasonsEn.add("Executable/dropper file extension ($extHit)")
            }

            val parsedUri = runCatching { android.net.Uri.parse(play) }.getOrNull()
            val host = parsedUri?.host.orEmpty().lowercase()
            if (!parsedUri?.userInfo.isNullOrBlank()) {
                verdict = AntivirusVerdict.BLOCKED
                reasonsHe.add("כתובת התחזות עם פרטי משתמש ב-URL")
                reasonsEn.add("Credential phishing pattern in URL")
            }
            if (host.isNotBlank()) {
                if (IPV4_HOST_REGEX.matches(host) || host.startsWith("[")) {
                    verdict = AntivirusVerdict.BLOCKED
                    reasonsHe.add("שרת כתובת IP גולמית לא מאומת ($host)")
                    reasonsEn.add("Unverified raw IP host ($host)")
                }
                if (host.contains("xn--")) {
                    verdict = AntivirusVerdict.BLOCKED
                    reasonsHe.add("דומיין התחזות Punycode חשוד")
                    reasonsEn.add("Suspicious Punycode homograph domain")
                }
                val malSig = MALICIOUS_HOST_SIGNATURES.firstOrNull { host.contains(it) }
                if (malSig != null) {
                    verdict = AntivirusVerdict.BLOCKED
                    reasonsHe.add("זוהה דומיין כרייה/נוזקה מוכר ($malSig)")
                    reasonsEn.add("Known miner/malware domain ($malSig)")
                }
            }
        }

        if (coverLow.isNotBlank()) {
            if (DANGEROUS_SCHEMES.any { coverLow.startsWith(it) } || hasDangerousExtension(coverLow) != null) {
                verdict = AntivirusVerdict.BLOCKED
                reasonsHe.add("מטען חשוד בכתובת התמונה")
                reasonsEn.add("Suspicious payload in cover URL")
            }
        }

        val metaBlob = "${game.title} ${game.titleEn} ${game.description} ${game.descriptionEn}".lowercase()
        val xssHit = XSS_OR_INJECTION_PATTERNS.firstOrNull { metaBlob.contains(it) }
        if (xssHit != null) {
            verdict = AntivirusVerdict.BLOCKED
            reasonsHe.add("זוהתה הזרקת סקריפט בנתוני המשחק ($xssHit)")
            reasonsEn.add("Script injection in game metadata ($xssHit)")
        }

        return GameSecurityReport(
            gameId = game.id,
            gameTitle = game.title,
            verdict = verdict,
            reasonsHe = reasonsHe,
            reasonsEn = reasonsEn
        )
    }

    fun scanCatalog(games: List<CloudGameItem>, strict: Boolean): Pair<Int, Int> {
        val blockedMap = LinkedHashMap<String, GameSecurityReport>()
        for (g in games) {
            val rep = scanGame(g, strict)
            if (rep.verdict == AntivirusVerdict.BLOCKED) {
                blockedMap[g.id] = rep
            }
        }
        _quarantined.value = blockedMap
        val stats = games.size to blockedMap.size
        _lastScanStats.value = stats
        return stats
    }

    fun isGameQuarantined(gameId: String, settings: GamesSecuritySettings): Boolean {
        if (!settings.antivirusEnabled) return false
        if (gameId in _userAllowedOverrides.value) return false
        return _quarantined.value.containsKey(gameId)
    }

    fun inspectNetworkRequest(
        gameTitle: String,
        url: String,
        isMainFrame: Boolean,
        strict: Boolean,
        isEn: Boolean
    ): WebResourceResponse? {
        val low = url.trim().lowercase()
        if (low.isBlank()) return null

        val badScheme = DANGEROUS_SCHEMES.firstOrNull { low.startsWith(it) }
        if (badScheme != null) {
            logThreat(gameTitle, "חסימת סכמה זדונית ($badScheme)", "Malicious scheme ($badScheme)", url, isEn = isEn)
            return blockedResponse()
        }

        val badExt = hasDangerousExtension(low)
        if (badExt != null) {
            logThreat(gameTitle, "חסימת הזרקת קובץ ($badExt)", "Malicious file injection ($badExt)", url, isEn = isEn)
            return blockedResponse()
        }

        val host = runCatching { android.net.Uri.parse(low).host.orEmpty() }.getOrDefault("")
        val malSig = MALICIOUS_HOST_SIGNATURES.firstOrNull { host.contains(it) || low.contains(it) }
        if (malSig != null) {
            logThreat(gameTitle, "חסימת כורה קריפטו / נוזקה ($malSig)", "Cryptominer / malware ($malSig)", url, isEn = isEn)
            return blockedResponse()
        }

        if (strict && isMainFrame && (IPV4_HOST_REGEX.matches(host) || host.contains("xn--"))) {
            logThreat(gameTitle, "חסימת הפניה לשרת לא מאומת", "Unverified host redirect", url, isEn = isEn)
            return blockedResponse()
        }

        if (low.contains("stratum+tcp") || low.contains("cryptonight") || low.contains("coinhive")) {
            logThreat(gameTitle, "חסימת כריית קריפטו בדפדפן", "Browser cryptominer blocked", url, isEn = isEn)
            return blockedResponse()
        }

        return null
    }

    fun inspectBlockedDownload(gameTitle: String, url: String, mimeType: String?, isEn: Boolean) {
        val lowMime = mimeType.orEmpty().lowercase()
        val isDangerousMime = DANGEROUS_MIME_TOKENS.any { lowMime.contains(it) }
        val ext = hasDangerousExtension(url.lowercase())
        val catHe = when {
            ext != null -> "ניסיון הורדת קובץ זדוני ($ext)"
            isDangerousMime -> "ניסיון הזרקת קובץ הרצה ($lowMime)"
            else -> "חסימת הורדת קובץ לא מורשית מהמשחק"
        }
        val catEn = when {
            ext != null -> "Malicious file download ($ext)"
            isDangerousMime -> "Executable download ($lowMime)"
            else -> "Unauthorized file download"
        }
        logThreat(gameTitle, catHe, catEn, url.ifBlank { lowMime }, isEn = isEn)
    }

    private fun blockedResponse(): WebResourceResponse {
        val headers = mapOf("Access-Control-Allow-Origin" to "*")
        return WebResourceResponse("text/plain", "utf-8", 403, "Blocked by OmniBeat Shield", headers, ByteArrayInputStream(ByteArray(0)))
    }

    fun buildRuntimeSandboxJs(strict: Boolean): String {
        val strictLit = if (strict) "true" else "false"
        return """
        (function(){
          if (window.__omniAvShield) return;
          window.__omniAvShield = true;
          var strictMode = $strictLit;
          function report(cat, detail) {
            try {
              if (window.OmniBeatGameBridge && typeof window.OmniBeatGameBridge.reportThreat === 'function') {
                window.OmniBeatGameBridge.reportThreat(String(cat), String(detail || '').slice(0, 110));
              }
            } catch(e){}
          }
          var badExtRe = /\.(apk|xapk|apks|aab|dex|so|elf|exe|msi|bat|cmd|sh|vbs|ps1|scr|jar|dmg|pkg|crx)(\?|#|$)/i;
          var badMimeRe = /(vnd\.android\.package-archive|x-msdownload|x-sh|x-shellscript|x-executable|x-dosexec|java-archive)/i;

          try {
            var origClick = HTMLAnchorElement.prototype.click;
            HTMLAnchorElement.prototype.click = function() {
              var href = String(this.getAttribute('href') || this.href || '');
              var hasDl = this.hasAttribute('download');
              if (hasDl || badExtRe.test(href) || /^(intent:|market:|file:|content:|javascript:)/i.test(href)) {
                report('FILE_INJECTION', href || this.getAttribute('download') || 'blob-download');
                return;
              }
              return origClick.apply(this, arguments);
            };
          } catch(e){}

          document.addEventListener('click', function(ev) {
            try {
              var el = ev.target && ev.target.closest ? ev.target.closest('a') : null;
              if (!el) return;
              var href = String(el.getAttribute('href') || el.href || '');
              if (el.hasAttribute('download') || badExtRe.test(href) || /^(intent:|market:|file:|content:)/i.test(href)) {
                ev.preventDefault();
                ev.stopPropagation();
                report('FILE_INJECTION', href || 'download-link');
              }
            } catch(e){}
          }, true);

          try {
            if (window.URL && typeof window.URL.createObjectURL === 'function') {
              var origCreateObj = window.URL.createObjectURL.bind(window.URL);
              window.URL.createObjectURL = function(obj) {
                try {
                  var mime = String((obj && obj.type) || '');
                  if (badMimeRe.test(mime) || (strictMode && /text\/html/i.test(mime))) {
                    report('BLOB_DROPPER', mime);
                    return 'about:blank';
                  }
                } catch(e){}
                return origCreateObj(obj);
              };
            }
          } catch(e){}

          try {
            if (strictMode && navigator.serviceWorker && navigator.serviceWorker.register) {
              navigator.serviceWorker.register = function(u) {
                report('SERVICE_WORKER_BLOCKED', String(u || 'sw.js'));
                return Promise.reject(new Error('Blocked by OmniBeat Shield'));
              };
            }
          } catch(e){}

          try {
            if (strictMode && navigator.clipboard && navigator.clipboard.writeText) {
              navigator.clipboard.writeText = function(txt) {
                report('CLIPBOARD_HIJACK', String(txt || '').slice(0, 40));
                return Promise.reject(new Error('Blocked by OmniBeat Shield'));
              };
            }
          } catch(e){}

          function checkMiners() {
            try {
              if (window.CoinHive || window.CRLT || window.CoinImp) {
                try { if (window.CoinHive && window.CoinHive.stop) window.CoinHive.stop(); } catch(e){}
                window.CoinHive = null; window.CRLT = null; window.CoinImp = null;
                report('CRYPTOMINER', 'JS miner object neutralized');
              }
            } catch(e){}
          }
          function checkIframeNode(fr) {
            if (!strictMode || !fr || fr.tagName !== 'IFRAME') return;
            try {
              var op = fr.style && fr.style.opacity !== '' ? parseFloat(fr.style.opacity) : 1;
              if (op <= 0.05) {
                var r = fr.getBoundingClientRect();
                if (r.width > window.innerWidth * 0.6 && r.height > window.innerHeight * 0.6) {
                  fr.remove();
                  report('CLICKJACK_IFRAME', fr.src || 'hidden-overlay');
                }
              }
            } catch(e){}
          }
          checkMiners();
          try {
            if (window.MutationObserver && document.documentElement) {
              var avObs = new MutationObserver(function(muts) {
                for (var i = 0; i < muts.length; i++) {
                  var added = muts[i].addedNodes;
                  if (!added) continue;
                  for (var j = 0; j < added.length; j++) {
                    var n = added[j];
                    if (!n || n.nodeType !== 1) continue;
                    if (n.tagName === 'IFRAME') checkIframeNode(n);
                    else if (n.tagName === 'SCRIPT') checkMiners();
                  }
                }
              });
              avObs.observe(document.documentElement, { childList: true, subtree: true });
            }
          } catch(e){}
        })();
        """.trimIndent()
    }
}

// Memory-bounded, downsampled, concurrency-limited cover loader — eliminates OOM & recycled-bitmap crashes!
private object OmniBeatSafeCoverLoader {
    private const val MAX_COVER_BYTES = 2 * 1024 * 1024 // 2 MB max per cover image
    private const val TARGET_MAX_PX = 340
    private val downloadGate = Semaphore(4)

    private val cacheKb: Int = ((Runtime.getRuntime().maxMemory() / 1024L).toInt() / 12).coerceIn(4096, 14336)
    private val memCache = object : LruCache<String, Bitmap>(cacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }

    fun getCached(url: String): Bitmap? {
        val b = memCache.get(url)
        return if (b != null && !b.isRecycled) b else null
    }

    fun clearMemoryCache() {
        runCatching { memCache.evictAll() }
    }

    suspend fun loadDownsampled(context: Context, coverUrl: String): Bitmap? {
        val clean = coverUrl.trim()
        if (clean.isBlank()) return null
        getCached(clean)?.let { return it }

        return withContext(Dispatchers.IO) {
            downloadGate.withPermit {
                getCached(clean)?.let { return@withPermit it }
                try {
                    val bmp = if (clean.startsWith("http://", true) || clean.startsWith("https://", true)) {
                        fetchAndDecodeDownsampled(clean) ?: runCatching {
                            OmniBeatGamesRepository.loadCoverBitmap(context, clean)
                        }.getOrNull()
                    } else {
                        runCatching { OmniBeatGamesRepository.loadCoverBitmap(context, clean) }.getOrNull()
                    }
                    if (bmp != null && !bmp.isRecycled) {
                        val safeBmp = if (bmp.width > 560 || bmp.height > 560) {
                            val ratio = minOf(TARGET_MAX_PX.toFloat() / bmp.width, TARGET_MAX_PX.toFloat() / bmp.height)
                            val nw = (bmp.width * ratio).toInt().coerceAtLeast(64)
                            val nh = (bmp.height * ratio).toInt().coerceAtLeast(64)
                            runCatching { Bitmap.createScaledBitmap(bmp, nw, nh, true) }.getOrDefault(bmp)
                        } else bmp
                        memCache.put(clean, safeBmp)
                        safeBmp
                    } else null
                } catch (_: OutOfMemoryError) {
                    memCache.evictAll()
                    null
                } catch (_: Throwable) {
                    null
                }
            }
        }
    }

    private fun fetchAndDecodeDownsampled(urlStr: String): Bitmap? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "image/webp,image/png,image/jpeg,image/*")
            }
            if (conn.responseCode !in 200..299) return null
            if (conn.contentLength > MAX_COVER_BYTES) return null

            val baos = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            conn.inputStream.use { ins ->
                while (true) {
                    val read = ins.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_COVER_BYTES) return null
                    baos.write(buf, 0, read)
                }
            }
            val bytes = baos.toByteArray()
            if (bytes.isEmpty()) return null

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            while ((bounds.outWidth / sample) > TARGET_MAX_PX * 2 || (bounds.outHeight / sample) > TARGET_MAX_PX * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: OutOfMemoryError) {
            memCache.evictAll()
            null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}

// =====================================================================
// MULTI-CATALOG & EXTERNAL FEED ADAPTER (GamePix / GameDistribution / OmniBeat JSON)
// =====================================================================
private data class ExternalFeedResult(
    val games: List<CloudGameItem>,
    val streamOnlyIds: Set<String>,
    val offlineCapableIds: Set<String> = emptySet()
)

private data class CatalogOfflineScan(
    val loaded: Boolean,
    val streamOnlyIds: Set<String>,
    val offlineCapableIds: Set<String>
)

private object OmniBeatMultiCatalogFetcher {
    private fun mapCategoryHe(raw: String): String {
        val c = raw.trim().lowercase()
        return when {
            c.isBlank() -> "ארקייד"
            c.contains("sport") || c.contains("soccer") || c.contains("football") || c.contains("basketball") || c.contains("tennis") || c.contains("billiard") -> "ספורט"
            c.contains("rac") || c.contains("car") || c.contains("driv") || c.contains("bike") || c.contains("moto") -> "מירוץ"
            c.contains("puzzl") || c.contains("brain") || c.contains("logic") || c.contains("sudoku") || c.contains("maze") || c.contains("match") -> "חשיבה"
            c.contains("board") || c.contains("chess") || c.contains("card") || c.contains("table") -> "לוח 3D"
            c.contains("action") || c.contains("shoot") || c.contains("fight") || c.contains("combat") -> "אקשן"
            c.contains("adventure") || c.contains("platform") || c.contains("run") -> "הרפתקאות"
            else -> raw.trim().take(18)
        }
    }

    private fun slugId(prefix: String, raw: String, fallbackIdx: Int): String {
        val clean = raw.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(36)
        return if (clean.isNotBlank()) "${prefix}_$clean" else "${prefix}_game_$fallbackIdx"
    }

    private val KNOWN_EXTERNAL_GAME_HOSTS = listOf(
        "gamemonetize", "gamedistribution", "gamepix", "htmlgames",
        "crazygames", "poki.", "itch.io", "itch.zone", "famobi",
        "y8.com", "lagged", "miniclip", "kongregate", "armorgames",
        "newgrounds", "coolmathgames", "playhop", "yandex", "silvergames",
        "kizi", "friv", "addictinggames", "msn.com", "playgama",
        "igroutka", "gameforge", "wgplayer", "cloudfront.net", "amazonaws.com"
    )

    private val EXTERNAL_ID_PREFIXES = listOf("gm_", "hg_", "gpx_", "gd_", "ext_")

    private fun hostOfUrl(raw: String): String {
        val clean = raw.trim()
        if (clean.isBlank()) return ""
        return runCatching { android.net.Uri.parse(clean).host.orEmpty().lowercase().removePrefix("www.") }
            .getOrDefault("")
    }

    fun isKnownExternalGameUrl(url: String): Boolean {
        val low = url.trim().lowercase()
        if (low.isBlank()) return false
        return KNOWN_EXTERNAL_GAME_HOSTS.any { low.contains(it) }
    }

    // Safely reads offlineZipUrl/zipUrl from CloudGameItem if present on the data class (null = field not found)
    private fun reflectOfflineZipUrl(game: CloudGameItem): String? {
        return runCatching {
            val cls = game::class.java
            for (methodName in listOf("getOfflineZipUrl", "getZipUrl", "getBundleUrl")) {
                val m = runCatching { cls.getMethod(methodName) }.getOrNull()
                if (m != null) {
                    val v = m.invoke(game) as? String
                    if (v != null) return@runCatching v.trim()
                }
            }
            for (fieldName in listOf("offlineZipUrl", "zipUrl", "bundleUrl")) {
                val f = runCatching { cls.getDeclaredField(fieldName) }.getOrNull()
                if (f != null) {
                    f.isAccessible = true
                    val v = f.get(game) as? String
                    if (v != null) return@runCatching v.trim()
                }
            }
            null
        }.getOrNull()
    }

    /**
     * STRICT WHITELIST: returns true ONLY when a game is verifiably a first-party downloadable
     * offline bundle (NOT an external streamed game from GameMonetize/HTMLGames/GamePix/GameDistribution/etc.).
     */
    fun supportsOfflineDownload(
        game: CloudGameItem,
        sources: List<GameSourceSite>,
        streamOnlyIds: Set<String>,
        offlineCapableIds: Set<String>,
        catalogScanLoaded: Boolean
    ): Boolean {
        if (game.id in streamOnlyIds) return false
        val idLow = game.id.trim().lowercase()
        if (EXTERNAL_ID_PREFIXES.any { idLow.startsWith(it) }) return false

        val play = game.playUrl.trim()
        if (play.isBlank()) return false
        if (isKnownExternalGameUrl(play)) return false

        // If CloudGameItem exposes offlineZipUrl directly, enforce it strictly!
        val reflectedZip = reflectOfflineZipUrl(game)
        if (reflectedZip != null) {
            if (reflectedZip.isBlank()) return false
            if (isKnownExternalGameUrl(reflectedZip)) return false
            if (!reflectedZip.lowercase().substringBefore("?").endsWith(".zip")) return false
        }

        // If playUrl is absolute HTTP(S), it MUST belong to a built-in (first-party) server host!
        if (play.startsWith("http://", true) || play.startsWith("https://", true)) {
            val playHost = hostOfUrl(play)
            val builtInHosts = sources
                .filter { it.isBuiltIn }
                .map { hostOfUrl(it.catalogUrl) }
                .filter { h -> h.isNotBlank() && !isKnownExternalGameUrl(h) }
                .toSet()
            if (playHost.isBlank()) return false
            if (builtInHosts.isNotEmpty() && playHost !in builtInHosts) return false
            // First-party downloadable games always live under /games/<id>/...
            if (!play.lowercase().contains("/games/")) return false
        }

        // When catalog scan succeeded, require explicit membership in offlineCapableIds (non-empty .zip in catalog.json)
        if (catalogScanLoaded) {
            return game.id in offlineCapableIds
        }

        // Before/without network scan: require non-blank sizeLabel (all external feeds have sizeMb = 0.0 -> blank sizeLabel)
        return game.sizeLabel.isNotBlank()
    }

    fun isExternalStreamOnlyGame(
        game: CloudGameItem,
        sources: List<GameSourceSite>,
        streamOnlyIds: Set<String>,
        offlineCapableIds: Set<String> = emptySet(),
        catalogScanLoaded: Boolean = false
    ): Boolean = !supportsOfflineDownload(game, sources, streamOnlyIds, offlineCapableIds, catalogScanLoaded)

    private fun normalizeExternalFeedToCatalogJson(
        rawBody: String,
        catalogHost: String = ""
    ): Pair<String, Set<String>> {
        val trimmed = rawBody.trim()
        val streamOnly = mutableSetOf<String>()
        if (trimmed.isEmpty()) return rawBody to streamOnly

        // Case A: Standard OmniBeat catalog.json -> { "games": [ ... ] }
        if (trimmed.startsWith("{")) {
            val root = runCatching { JSONObject(trimmed) }.getOrNull() ?: return rawBody to streamOnly
            val existingGames = root.optJSONArray("games")
            if (existingGames != null) {
                for (i in 0 until existingGames.length()) {
                    val g = existingGames.optJSONObject(i) ?: continue
                    val id = g.optString("id").trim()
                    val zip = g.optString("offlineZipUrl").trim()
                    val playUrl = g.optString("playUrl").trim()
                    val isExtFlag = g.optBoolean("externalFeed", false)
                    val isAbsExtHost = isKnownExternalGameUrl(playUrl) ||
                        (catalogHost.isNotBlank() &&
                            (playUrl.startsWith("http://", true) || playUrl.startsWith("https://", true)) &&
                            hostOfUrl(playUrl).let { h -> h.isNotBlank() && h != catalogHost })
                    if (id.isNotBlank() && (zip.isBlank() || isExtFlag || isAbsExtHost)) {
                        streamOnly.add(id)
                    }
                }
                return trimmed to streamOnly
            }

            // Case B: GamePix JSON Feed -> { "items": [ { id, title, description, category, url, banner_image, image, orientation } ] }
            val items = root.optJSONArray("items") ?: root.optJSONArray("data")
            if (items != null) {
                val outGames = JSONArray()
                for (i in 0 until items.length()) {
                    val it = items.optJSONObject(i) ?: continue
                    val playUrl = it.optString("url").ifBlank { it.optString("playUrl") }.trim()
                    if (!playUrl.startsWith("https://", true) && !playUrl.startsWith("http://", true)) continue
                    val rawId = it.optString("namespace").ifBlank { it.optString("id") }.ifBlank { it.optString("title") }
                    val id = slugId("gpx", rawId, i)
                    val title = it.optString("title").trim().ifBlank { "Game #${i + 1}" }
                    val desc = it.optString("description").trim().take(180)
                    val cover = it.optString("banner_image").ifBlank { it.optString("image") }.trim()
                    val cat = mapCategoryHe(it.optString("category"))
                    val orient = it.optString("orientation").lowercase().let { o ->
                        when {
                            o.contains("land") -> "landscape"
                            o.contains("port") -> "portrait"
                            else -> "auto"
                        }
                    }
                    outGames.put(JSONObject().apply {
                        put("id", id)
                        put("title", title)
                        put("titleEn", title)
                        put("description", desc)
                        put("descriptionEn", desc)
                        put("category", cat)
                        put("version", "1.0.0")
                        put("sizeMb", 0.0)
                        put("orientation", orient)
                        put("coverUrl", cover)
                        put("playUrl", playUrl)
                        put("offlineZipUrl", "")
                        put("featured", false)
                    })
                    streamOnly.add(id)
                }
                val wrapped = JSONObject().apply {
                    put("portalName", "Cloud Partner Feed")
                    put("games", outGames)
                }
                return wrapped.toString() to streamOnly
            }
        }

        // Case C: Array JSON Feeds (GameMonetize / HTMLGames / GameDistribution)
        if (trimmed.startsWith("[")) {
            val arr = runCatching { JSONArray(trimmed) }.getOrNull() ?: return rawBody to streamOnly
            val outGames = JSONArray()
            for (i in 0 until arr.length()) {
                val it = arr.optJSONObject(i) ?: continue
                val playUrl = it.optString("Url")
                    .ifBlank { it.optString("url") }
                    .ifBlank { it.optString("embed") }
                    .trim()
                if (!playUrl.startsWith("https://", true) && !playUrl.startsWith("http://", true)) continue

                val title = it.optString("Title")
                    .ifBlank { it.optString("title") }
                    .ifBlank { it.optString("name") }
                    .trim()
                    .ifBlank { "Game #${i + 1}" }

                val prefix = when {
                    it.has("Md5") || it.has("Asset") -> "gd"
                    it.has("thumb2") || it.has("name") -> "hg"
                    else -> "gm"
                }
                val rawId = it.optString("Md5")
                    .ifBlank { it.optString("id") }
                    .ifBlank { title }
                val id = slugId(prefix, rawId, i)

                val desc = it.optString("Description")
                    .ifBlank { it.optString("description") }
                    .replace(Regex("<[^>]+>"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(165)

                val assets = it.optJSONArray("Asset")
                var cover = it.optString("coverUrl")
                    .ifBlank { it.optString("thumb2") }
                    .ifBlank { it.optString("thumb3") }
                    .ifBlank { it.optString("thumb") }
                    .ifBlank { it.optString("Thumb") }
                    .ifBlank { it.optString("image") }
                    .trim()
                if (cover.isBlank() && assets != null && assets.length() > 0) {
                    cover = assets.optString(0).trim()
                }

                val cats = it.optJSONArray("Category")
                val catRaw = if (cats != null && cats.length() > 0) {
                    cats.optString(0)
                } else {
                    it.optString("category").ifBlank { it.optString("Category") }
                }
                val w = it.optInt("Width", it.optInt("width", 0))
                val h = it.optInt("Height", it.optInt("height", 0))
                val orient = when {
                    w > h && w > 0 -> "landscape"
                    h > w && h > 0 -> "portrait"
                    else -> "auto"
                }
                outGames.put(JSONObject().apply {
                    put("id", id)
                    put("title", title)
                    put("titleEn", title)
                    put("description", desc)
                    put("descriptionEn", desc)
                    put("category", mapCategoryHe(catRaw))
                    put("version", "1.0.0")
                    put("sizeMb", 0.0)
                    put("orientation", orient)
                    put("coverUrl", cover)
                    put("playUrl", playUrl)
                    put("offlineZipUrl", "")
                    put("featured", false)
                })
                streamOnly.add(id)
            }
            val wrapped = JSONObject().apply {
                put("portalName", "Cloud Partner Feed")
                put("games", outGames)
            }
            return wrapped.toString() to streamOnly
        }

        // Case D: XML Feed (e.g. HTMLGames <games><game><name>...</name><url>...</url><thumb6>...</thumb6></game></games>)
        if (trimmed.startsWith("<")) {
            val outGames = JSONArray()
            val gameBlocks = Regex("<game>([\\s\\S]*?)</game>", RegexOption.IGNORE_CASE).findAll(trimmed)
            fun extractTag(block: String, tag: String): String {
                val m = Regex("<$tag>([\\s\\S]*?)</$tag>", RegexOption.IGNORE_CASE).find(block) ?: return ""
                return m.groupValues[1]
                    .replace("<![CDATA[", "")
                    .replace("]]>", "")
                    .replace("&amp;", "&")
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&quot;", "\"")
                    .replace("&#39;", "'")
                    .trim()
            }
            var idx = 0
            for (match in gameBlocks) {
                val blk = match.groupValues[1]
                val playUrl = extractTag(blk, "url")
                if (!playUrl.startsWith("https://", true) && !playUrl.startsWith("http://", true)) continue
                val title = extractTag(blk, "name").ifBlank { extractTag(blk, "title") }.ifBlank { "Game #${idx + 1}" }
                val id = slugId("hg", title, idx)
                val desc = extractTag(blk, "description")
                    .replace(Regex("<[^>]+>"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(165)
                val cover = extractTag(blk, "thumb6")
                    .ifBlank { extractTag(blk, "thumb5") }
                    .ifBlank { extractTag(blk, "thumb8") }
                    .ifBlank { extractTag(blk, "thumb3") }
                    .ifBlank { extractTag(blk, "thumb2") }
                    .ifBlank { extractTag(blk, "thumb1") }
                val catRaw = extractTag(blk, "category")
                val w = extractTag(blk, "width").toIntOrNull() ?: 0
                val h = extractTag(blk, "height").toIntOrNull() ?: 0
                val orient = when {
                    w > h && w > 0 -> "landscape"
                    h > w && h > 0 -> "portrait"
                    else -> "auto"
                }
                outGames.put(JSONObject().apply {
                    put("id", id)
                    put("title", title)
                    put("titleEn", title)
                    put("description", desc)
                    put("descriptionEn", desc)
                    put("category", mapCategoryHe(catRaw))
                    put("version", "1.0.0")
                    put("sizeMb", 0.0)
                    put("orientation", orient)
                    put("coverUrl", cover)
                    put("playUrl", playUrl)
                    put("offlineZipUrl", "")
                    put("featured", false)
                })
                streamOnly.add(id)
                idx++
            }
            if (outGames.length() > 0) {
                val wrapped = JSONObject().apply {
                    put("portalName", "HTMLGames Cloud")
                    put("games", outGames)
                }
                return wrapped.toString() to streamOnly
            }
        }

        return rawBody to streamOnly
    }

    private const val MAX_FEED_BODY_BYTES = 10 * 1024 * 1024 // 10 MB OOM ceiling per catalog fetch

    private fun isHeapHealthy(): Boolean {
        val rt = Runtime.getRuntime()
        val used = rt.totalMemory() - rt.freeMemory()
        val max = rt.maxMemory().coerceAtLeast(1L)
        return (used.toDouble() / max.toDouble()) < 0.78
    }

    private fun httpGetText(rawUrl: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            val sep = if (rawUrl.contains("?")) "&" else "?"
            conn = (URL("${rawUrl}${sep}_t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 9_000
                readTimeout = 14_000
                setRequestProperty("Accept", "application/json, application/xml, text/xml, text/plain, */*")
                setRequestProperty("Cache-Control", "no-cache")
            }
            if (conn.responseCode !in 200..299) return null
            val baos = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            var total = 0
            conn.inputStream.use { ins ->
                while (true) {
                    val read = ins.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_FEED_BODY_BYTES) break
                    baos.write(buf, 0, read)
                }
            }
            baos.toString("UTF-8")
        } catch (_: OutOfMemoryError) {
            OmniBeatSafeCoverLoader.clearMemoryCache()
            null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun nextPageUrl(currentUrl: String, body: String, nextPageNum: Int): String? {
        val trimmed = body.trim()
        if (trimmed.startsWith("{")) {
            val nextFromJson = runCatching { JSONObject(trimmed).optString("next_url").trim() }.getOrDefault("")
            if (nextFromJson.startsWith("http://", true) || nextFromJson.startsWith("https://", true)) {
                return if (nextFromJson.equals(currentUrl, ignoreCase = true)) null else nextFromJson
            }
        }
        val pageRegex = Regex("([?&]page=)\\d+", RegexOption.IGNORE_CASE)
        if (pageRegex.containsMatchIn(currentUrl)) {
            return pageRegex.replace(currentUrl, "$1$nextPageNum")
        }
        return null
    }

    private fun siblingExternalCatalogUrl(rawUrl: String): String? {
        val clean = rawUrl.trim().substringBefore("?").substringBefore("#")
        if (clean.isBlank()) return null
        val low = clean.lowercase()
        if (isKnownExternalGameUrl(low)) return null
        return when {
            low.endsWith("/external_catalog.json") -> null
            low.endsWith("/catalog.json") -> clean.substring(0, clean.length - "catalog.json".length) + "external_catalog.json"
            low.endsWith(".json") || low.endsWith(".xml") || low.endsWith(".php") -> null
            else -> "${clean.trimEnd('/')}/external_catalog.json"
        }
    }

    suspend fun fetchSiblingExternalCatalog(src: GameSourceSite): ExternalFeedResult = withContext(Dispatchers.IO) {
        try {
            val extUrl = siblingExternalCatalogUrl(src.catalogUrl) ?: return@withContext ExternalFeedResult(emptyList(), emptySet())
            val body = httpGetText(extUrl) ?: return@withContext ExternalFeedResult(emptyList(), emptySet())
            val (normJson, streamOnly) = normalizeExternalFeedToCatalogJson(body, hostOfUrl(extUrl))
            val parsed = runCatching { OmniBeatGamesRepository.parseCatalogJson(normJson, src) }.getOrDefault(emptyList())
            val allExtIds = (streamOnly + parsed.map { it.id }).toSet()
            ExternalFeedResult(parsed, allExtIds)
        } catch (_: Throwable) {
            ExternalFeedResult(emptyList(), emptySet())
        }
    }

    suspend fun fetchSourceNormalized(
        src: GameSourceSite,
        maxPages: Int = 5
    ): ExternalFeedResult = withContext(Dispatchers.IO) {
        val allGames = ArrayList<CloudGameItem>()
        val seenIds = HashSet<String>()
        val allStreamOnly = HashSet<String>()
        val catHost = hostOfUrl(src.catalogUrl)
        var currentUrl: String? = src.catalogUrl
        var pageNum = 1

        try {
            while (currentUrl != null && pageNum <= maxPages && isHeapHealthy()) {
                val body = httpGetText(currentUrl) ?: break
                val (normJson, streamOnly) = normalizeExternalFeedToCatalogJson(body, catHost)
                val parsed = runCatching { OmniBeatGamesRepository.parseCatalogJson(normJson, src) }.getOrDefault(emptyList())
                var addedThisPage = 0
                for (g in parsed) {
                    if (seenIds.add(g.id)) {
                        allGames.add(g)
                        addedThisPage++
                    }
                }
                allStreamOnly.addAll(streamOnly)
                if (addedThisPage == 0) break

                val trimmed = body.trim()
                if (trimmed.startsWith("<")) break
                if (trimmed.startsWith("{") && runCatching { JSONObject(trimmed).optJSONArray("games") != null }.getOrDefault(false)) break

                pageNum++
                currentUrl = nextPageUrl(currentUrl, body, pageNum)
            }
        } catch (_: OutOfMemoryError) {
            OmniBeatSafeCoverLoader.clearMemoryCache()
        } catch (_: Throwable) {
        }
        ExternalFeedResult(allGames, allStreamOnly)
    }

    private fun resolveCandidateCatalogUrls(rawUrl: String): List<String> {
        val clean = rawUrl.trim()
        if (clean.isBlank()) return emptyList()
        val low = clean.lowercase().substringBefore("?")
        if (low.endsWith(".json") || low.endsWith(".xml") || low.endsWith(".php") || clean.contains("?")) {
            return listOf(clean)
        }
        val trimmed = clean.trimEnd('/')
        return listOf("$trimmed/catalog.json", clean)
    }

    suspend fun scanCatalogOfflineSupport(src: GameSourceSite): CatalogOfflineScan = withContext(Dispatchers.IO) {
        val catHost = hostOfUrl(src.catalogUrl)
        for (candidate in resolveCandidateCatalogUrls(src.catalogUrl)) {
            val scan = runCatching {
                val sep = if (candidate.contains("?")) "&" else "?"
                val conn = (URL("${candidate}${sep}_t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8_000
                    readTimeout = 10_000
                    setRequestProperty("Accept", "application/json, application/xml, text/xml, text/plain, */*")
                    setRequestProperty("Cache-Control", "no-cache")
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
                    if (!body.startsWith("{")) return@runCatching null
                    val root = JSONObject(body)
                    val gamesArr = root.optJSONArray("games") ?: return@runCatching null
                    val streamOnly = mutableSetOf<String>()
                    val offlineCapable = mutableSetOf<String>()
                    for (i in 0 until gamesArr.length()) {
                        val g = gamesArr.optJSONObject(i) ?: continue
                        val id = g.optString("id").trim()
                        if (id.isBlank()) continue
                        val zip = g.optString("offlineZipUrl").trim()
                        val playUrl = g.optString("playUrl").trim()
                        val isExtFlag = g.optBoolean("externalFeed", false)
                        val hasExtPrefix = EXTERNAL_ID_PREFIXES.any { id.lowercase().startsWith(it) }
                        val isAbsExtHost = isKnownExternalGameUrl(playUrl) ||
                            isKnownExternalGameUrl(zip) ||
                            (catHost.isNotBlank() &&
                                (playUrl.startsWith("http://", true) || playUrl.startsWith("https://", true)) &&
                                hostOfUrl(playUrl).let { h -> h.isNotBlank() && h != catHost })
                        val hasValidZip = zip.isNotBlank() && zip.lowercase().substringBefore("?").endsWith(".zip")
                        if (!src.isBuiltIn || !hasValidZip || isExtFlag || hasExtPrefix || isAbsExtHost) {
                            streamOnly.add(id)
                        } else {
                            offlineCapable.add(id)
                        }
                    }
                    CatalogOfflineScan(loaded = true, streamOnlyIds = streamOnly, offlineCapableIds = offlineCapable)
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
            if (scan != null) return@withContext scan
        }
        CatalogOfflineScan(loaded = false, streamOnlyIds = emptySet(), offlineCapableIds = emptySet())
    }
}

private enum class GamesHubTab(val labelHe: String, val labelEn: String) {
    ALL("הכל", "All"),
    DOWNLOADABLE("ניתנים להורדה", "Downloadable"),
    STREAM_ONLY("מוזרמים", "Streamed"),
    OFFLINE("הורדו", "Offline"),
    LIKED("אהובים", "Favorites");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

private enum class GamesSortMode(val labelHe: String, val labelEn: String) {
    DEFAULT("ברירת מחדל", "Default"),
    DOWNLOADABLE_FIRST("ניתנים להורדה קודם", "Downloadable First"),
    STREAM_FIRST("מוזרמים קודם", "Streamed First"),
    TITLE_AZ("לפי שם (א-ת)", "A-Z");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun next(): GamesSortMode {
        val all = values()
        return all[(ordinal + 1) % all.size]
    }
}

@Composable
private fun GameCoverImage(
    coverUrl: String,
    accentColor: Color,
    title: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var bmp by remember(coverUrl) { mutableStateOf(OmniBeatSafeCoverLoader.getCached(coverUrl)) }
    LaunchedEffect(coverUrl) {
        if (coverUrl.isNotBlank() && (bmp == null || bmp?.isRecycled == true)) {
            bmp = OmniBeatSafeCoverLoader.loadDownsampled(context, coverUrl)
        }
    }
    val imageBitmap = remember(bmp) {
        val b = bmp
        if (b != null && !b.isRecycled) runCatching { b.asImageBitmap() }.getOrNull() else null
    }
    Box(
        modifier = modifier.background(
            Brush.linearGradient(
                listOf(accentColor.copy(alpha = 0.42f), Color(0xFF141B2E), Color(0xFF0C101C))
            )
        ),
        contentAlignment = Alignment.Center
    ) {
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                Icons.Rounded.SportsEsports,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.34f),
                modifier = Modifier.size(36.dp)
            )
        }
    }
}

// =====================================================================
// 1. OMNIBEAT GAMES HUB SCREEN (Cloud Streaming + Offline Downloads Only)
// =====================================================================
@Composable
fun OmniBeatGamesHubScreen(
    isEn: Boolean = false,
    onBack: () -> Unit,
    onPauseMusicIfPlaying: () -> Unit = {},
    onImmersiveModeChanged: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val hostActivity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val lg = LocalLiquidGlass.current
    val accent = lgAccent()
    val onAccent = lgOnAccent()

    LaunchedEffect(Unit) {
        OmniBeatGamesStore.ensureLoaded(context)
        OmniBeatGamesSecurityPrefs.ensureLoaded(context)
    }

    val sources by OmniBeatGamesStore.sources.collectAsState()
    val activeSourceId by OmniBeatGamesStore.activeSourceId.collectAsState()
    val cloudGames by OmniBeatGamesStore.cloudGames.collectAsState()
    val offlineGames by OmniBeatGamesStore.offlineGames.collectAsState()
    val likedIds by OmniBeatGamesStore.likedGameIds.collectAsState()
    val bestScores by OmniBeatGamesStore.bestScores.collectAsState()
    val activeDownloads by OmniBeatGameDownloadManager.activeDownloads.collectAsState()
    val downloadNotice by OmniBeatGameDownloadManager.lastNotice.collectAsState()
    val secSettings by OmniBeatGamesSecurityPrefs.settings.collectAsState()
    val quarantinedMap by OmniBeatGameAntivirusEngine.quarantined.collectAsState()
    val avOverrides by OmniBeatGameAntivirusEngine.userAllowedOverrides.collectAsState()
    val avThreatLogs by OmniBeatGameAntivirusEngine.threatLogs.collectAsState()
    val avBlockedCount by OmniBeatGameAntivirusEngine.blockedRuntimeCount.collectAsState()
    val avScanStats by OmniBeatGameAntivirusEngine.lastScanStats.collectAsState()
    val avAlert by OmniBeatGameAntivirusEngine.latestAlert.collectAsState()

    val activeSource = remember(sources, activeSourceId) {
        sources.firstOrNull { it.id == activeSourceId } ?: sources.firstOrNull()
    }

    var activeTab by remember { mutableStateOf(GamesHubTab.ALL) }
    var sortMode by remember { mutableStateOf(GamesSortMode.DEFAULT) }
    var selectedCategory by remember { mutableStateOf("הכל") }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var isLoadingCloud by remember { mutableStateOf(false) }
    var cloudError by remember { mutableStateOf<String?>(null) }
    var mergeAllSources by remember { mutableStateOf(true) }
    var mergedExtraGames by remember { mutableStateOf<List<CloudGameItem>>(emptyList()) }
    var streamOnlyGameIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var offlineCapableGameIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var catalogScanLoaded by remember { mutableStateOf(false) }
    var showSourcesDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var refreshJob by remember { mutableStateOf<Job?>(null) }
    var visibleLimit by remember { mutableIntStateOf(80) }
    var selectedPreviewGame by remember { mutableStateOf<CloudGameItem?>(null) }
    var pendingDeleteRecord by remember { mutableStateOf<OfflineGameRecord?>(null) }
    var transientBanner by remember { mutableStateOf<String?>(null) }

    // Active Web Game Player State
    var activeWebGame by remember { mutableStateOf<Pair<CloudGameItem, OfflineGameRecord?>?>(null) }

    LaunchedEffect(activeWebGame == null) {
        if (activeWebGame == null) {
            OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(hostActivity)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { refreshJob?.cancel() }
            OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(hostActivity)
        }
    }

    LaunchedEffect(downloadNotice) {
        val msg = downloadNotice ?: return@LaunchedEffect
        transientBanner = msg
        OmniBeatGameDownloadManager.clearNotice()
    }
    LaunchedEffect(avAlert) {
        val msg = avAlert ?: return@LaunchedEffect
        transientBanner = msg
        OmniBeatGameAntivirusEngine.clearLatestAlert()
    }
    LaunchedEffect(transientBanner) {
        if (transientBanner != null) {
            delay(3_200L)
            transientBanner = null
        }
    }

    fun refreshCloudCatalog(src: GameSourceSite?) {
        if (src == null && sources.isEmpty()) return
        refreshJob?.cancel()
        refreshJob = scope.launch {
            isLoadingCloud = true
            cloudError = null
            try {
                val primary = src ?: sources.firstOrNull()
                var anySuccess = false
                val extraAcc = mutableListOf<CloudGameItem>()
                val streamOnlyAcc = mutableSetOf<String>()
                val offlineCapableAcc = mutableSetOf<String>()
                var anyPrimaryScanLoaded = false

                if (primary != null) {
                    val isOnlineNow = OmniBeatGamesNetwork.isOnline(context)
                    val primaryScanDeferred = if (isOnlineNow) {
                        async { runCatching { OmniBeatMultiCatalogFetcher.scanCatalogOfflineSupport(primary) }.getOrNull() }
                    } else null
                    val siblingExtDeferred = if (isOnlineNow && secSettings.showExternalCatalog) {
                        async { runCatching { OmniBeatMultiCatalogFetcher.fetchSiblingExternalCatalog(primary) }.getOrNull() }
                    } else null
                    val res = runCatching { OmniBeatGamesRepository.fetchCatalog(context, primary) }
                        .getOrElse { Result.failure(it) }
                    if (res.isSuccess) {
                        anySuccess = true
                        primaryScanDeferred?.await()?.let { scan ->
                            if (scan.loaded) {
                                anyPrimaryScanLoaded = true
                                streamOnlyAcc.addAll(scan.streamOnlyIds)
                                offlineCapableAcc.addAll(scan.offlineCapableIds)
                            }
                        }
                        siblingExtDeferred?.await()?.let { extCat ->
                            if (extCat.games.isNotEmpty()) {
                                extraAcc.addAll(extCat.games)
                                streamOnlyAcc.addAll(extCat.streamOnlyIds)
                            }
                        }
                    } else {
                        val ext = runCatching { OmniBeatMultiCatalogFetcher.fetchSourceNormalized(primary) }.getOrNull()
                        if (ext != null && ext.games.isNotEmpty()) {
                            anySuccess = true
                            extraAcc.addAll(ext.games)
                            streamOnlyAcc.addAll(ext.streamOnlyIds)
                            if (!primary.isBuiltIn) {
                                ext.games.forEach { streamOnlyAcc.add(it.id) }
                            }
                        }
                    }
                }

                if (mergeAllSources && sources.size > 1 && OmniBeatGamesNetwork.isOnline(context)) {
                    val others = sources.filter { it.id != primary?.id }
                    val fetched = others.map { otherSrc ->
                        async {
                            otherSrc to runCatching {
                                OmniBeatMultiCatalogFetcher.fetchSourceNormalized(otherSrc)
                            }.getOrDefault(ExternalFeedResult(emptyList(), emptySet()))
                        }
                    }.awaitAll()
                    fetched.forEach { (otherSrc, r) ->
                        if (r.games.isNotEmpty()) {
                            anySuccess = true
                            extraAcc.addAll(r.games)
                            streamOnlyAcc.addAll(r.streamOnlyIds)
                            if (!otherSrc.isBuiltIn) {
                                r.games.forEach { streamOnlyAcc.add(it.id) }
                            }
                        }
                    }
                }

                // Live Fallback: if showExternalCatalog is ON and external_catalog.json is still empty,
                // stream directly from built-in popular feeds so the user NEVER sees 0 streamed games!
                if (secSettings.showExternalCatalog && extraAcc.isEmpty() && OmniBeatGamesNetwork.isOnline(context)) {
                    val fallbackFeeds = POPULAR_CATALOG_PRESETS.map { preset ->
                        GameSourceSite(
                            id = preset.id,
                            name = if (isEn) preset.titleEn else preset.titleHe,
                            catalogUrl = preset.feedUrl,
                            isBuiltIn = false
                        )
                    }
                    val fallbackFetched = fallbackFeeds.map { fbSrc ->
                        async {
                            runCatching {
                                OmniBeatMultiCatalogFetcher.fetchSourceNormalized(fbSrc, maxPages = 2)
                            }.getOrDefault(ExternalFeedResult(emptyList(), emptySet()))
                        }
                    }.awaitAll()
                    fallbackFetched.forEach { r ->
                        if (r.games.isNotEmpty()) {
                            anySuccess = true
                            extraAcc.addAll(r.games)
                            streamOnlyAcc.addAll(r.streamOnlyIds)
                            r.games.forEach { streamOnlyAcc.add(it.id) }
                        }
                    }
                }

                mergedExtraGames = extraAcc
                streamOnlyGameIds = streamOnlyAcc
                offlineCapableGameIds = offlineCapableAcc
                catalogScanLoaded = anyPrimaryScanLoaded
                if (!anySuccess && !OmniBeatGamesNetwork.isOnline(context)) {
                    cloudError = if (isEn) {
                        "Offline mode: only downloaded games can be played without internet."
                    } else {
                        "אין חיבור לאינטרנט — רק משחקים שהורדת לאופליין ניתנים להפעלה כרגע."
                    }
                }
            } catch (_: Throwable) {
                cloudError = if (isEn) "Could not sync some cloud games." else "לא ניתן היה לסנכרן חלק ממשחקי הענן כרגע."
            } finally {
                isLoadingCloud = false
            }
        }
    }

    LaunchedEffect(activeSource?.id, activeSource?.catalogUrl, sources.size, mergeAllSources, secSettings.showExternalCatalog) {
        refreshCloudCatalog(activeSource)
    }

    fun launchGame(game: CloudGameItem, forceOnline: Boolean = false) {
        val offlineRec = if (forceOnline) null else OmniBeatGamesStore.getOfflineRecord(game.id)
        if (offlineRec == null) {
            if (!OmniBeatGamesNetwork.isOnline(context)) {
                selectedPreviewGame = null
                val streamOnly = OmniBeatMultiCatalogFetcher.isExternalStreamOnlyGame(game, sources, streamOnlyGameIds, offlineCapableGameIds, catalogScanLoaded)
                transientBanner = if (streamOnly) {
                    if (isEn) "No internet connection — this external game is online streaming only."
                    else "אין חיבור לאינטרנט — משחק זה זמין בהזרמה חיצונית בלבד."
                } else {
                    if (isEn) "No internet connection — download this game to play offline."
                    else "אין חיבור לאינטרנט — הורד את המשחק לאופליין כדי לשחק ללא רשת."
                }
                return
            }
            if (game.playUrl.isBlank()) {
                selectedPreviewGame = null
                transientBanner = if (isEn) "No stream URL available for this game" else "אין קישור הזרמה זמין למשחק זה"
                return
            }
        }
        if (offlineRec == null && secSettings.antivirusEnabled && game.id !in avOverrides) {
            val report = OmniBeatGameAntivirusEngine.scanGame(game, secSettings.antivirusStrictMode)
            if (report.verdict == AntivirusVerdict.BLOCKED) {
                selectedPreviewGame = null
                val reason = if (isEn) report.reasonsEn.firstOrNull().orEmpty() else report.reasonsHe.firstOrNull().orEmpty()
                OmniBeatGameAntivirusEngine.logThreat(
                    gameTitle = game.displayTitle(isEn),
                    categoryHe = "משחק חשוד נחסם לפני הפעלה",
                    categoryEn = "Suspicious game blocked",
                    detail = reason.ifBlank { game.playUrl },
                    isEn = isEn
                )
                transientBanner = if (isEn) {
                    "Shield blocked launch: $reason"
                } else {
                    "אנטי-וירוס חסם את ההפעלה: $reason"
                }
                return
            }
        }
        selectedPreviewGame = null
        OmniBeatSafeCoverLoader.clearMemoryCache()
        onPauseMusicIfPlaying()
        activeWebGame = game to offlineRec
    }

    BackHandler(enabled = activeWebGame != null || selectedPreviewGame != null || activeTab != GamesHubTab.ALL) {
        when {
            activeWebGame != null -> {
                activeWebGame = null
                OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(hostActivity)
            }
            selectedPreviewGame != null -> selectedPreviewGame = null
            activeTab != GamesHubTab.ALL -> activeTab = GamesHubTab.ALL
        }
    }

    // 1. Fullscreen Cloud / Offline Web Game Player
    val playingWeb = activeWebGame
    LaunchedEffect(playingWeb != null) {
        onImmersiveModeChanged(playingWeb != null)
    }
    if (playingWeb != null) {
        OmniBeatWebGamePlayer(
            game = playingWeb.first,
            offlineRecord = playingWeb.second,
            isEn = isEn,
            secSettings = secSettings,
            onToggleAdBlocker = {
                OmniBeatGamesSecurityPrefs.update(context) { it.copy(adBlockerEnabled = !it.adBlockerEnabled) }
            },
            onCyclePerformanceMode = {
                OmniBeatGamesSecurityPrefs.update(context) { it.copy(performanceMode = it.performanceMode.next()) }
            },
            onClose = {
                activeWebGame = null
                OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(hostActivity)
            }
        )
        return
    }

    // Merge primary server + all extra cloud/partner catalogs + downloaded offline games (deduplicated!)
    val combinedGames = remember(cloudGames, mergedExtraGames, offlineGames) {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<CloudGameItem>()
        for (g in cloudGames) {
            if (!g.isBuiltInNative && seen.add(g.id)) result.add(g)
        }
        for (g in mergedExtraGames) {
            if (!g.isBuiltInNative && seen.add(g.id)) result.add(g)
        }
        for (rec in offlineGames) {
            val g = rec.game
            if (!g.isBuiltInNative && seen.add(g.id)) result.add(g)
        }
        result
    }

    LaunchedEffect(combinedGames, secSettings.antivirusEnabled, secSettings.antivirusStrictMode) {
        if (secSettings.antivirusEnabled && combinedGames.isNotEmpty()) {
            withContext(Dispatchers.Default) {
                OmniBeatGameAntivirusEngine.scanCatalog(combinedGames, secSettings.antivirusStrictMode)
            }
        }
    }

    LaunchedEffect(activeTab, sortMode, selectedCategory, searchQuery) {
        visibleLimit = 80
    }

    val categories = remember(combinedGames) {
        listOf("הכל") + combinedGames.map { it.category }.filter { it.isNotBlank() }.distinct()
    }

    val downloadableIds = remember(combinedGames, sources, streamOnlyGameIds, offlineCapableGameIds, catalogScanLoaded, offlineGames) {
        val offIds = offlineGames.map { it.game.id }.toSet()
        combinedGames
            .filter { g ->
                g.id in offIds || OmniBeatMultiCatalogFetcher.supportsOfflineDownload(
                    game = g,
                    sources = sources,
                    streamOnlyIds = streamOnlyGameIds,
                    offlineCapableIds = offlineCapableGameIds,
                    catalogScanLoaded = catalogScanLoaded
                )
            }
            .map { it.id }
            .toSet()
    }

    val filteredGames = remember(combinedGames, activeTab, sortMode, selectedCategory, searchQuery, offlineGames, likedIds, downloadableIds, isEn) {
        val offlineIds = offlineGames.map { it.game.id }.toSet()
        val q = searchQuery.trim().lowercase()
        val baseList = combinedGames.filter { g ->
            val isDownloadable = g.id in downloadableIds
            val tabOk = when (activeTab) {
                GamesHubTab.ALL -> true
                GamesHubTab.DOWNLOADABLE -> isDownloadable
                GamesHubTab.STREAM_ONLY -> !isDownloadable
                GamesHubTab.OFFLINE -> g.id in offlineIds
                GamesHubTab.LIKED -> g.id in likedIds
            }
            val catOk = selectedCategory == "הכל" || g.category == selectedCategory
            val qOk = q.isBlank() ||
                g.title.lowercase().contains(q) ||
                g.titleEn.lowercase().contains(q) ||
                g.description.lowercase().contains(q) ||
                g.category.lowercase().contains(q)
            tabOk && catOk && qOk
        }
        when (sortMode) {
            GamesSortMode.DEFAULT -> baseList
            GamesSortMode.DOWNLOADABLE_FIRST -> baseList.sortedByDescending { g ->
                when {
                    g.id in offlineIds -> 2
                    g.id in downloadableIds -> 1
                    else -> 0
                }
            }
            GamesSortMode.STREAM_FIRST -> baseList.sortedByDescending { g ->
                if (g.id !in downloadableIds) 1 else 0
            }
            GamesSortMode.TITLE_AZ -> baseList.sortedBy { it.displayTitle(isEn).lowercase() }
        }
    }

    val (fallbackTopPad, fallbackBottomPad) = rememberSafeSystemBarFallbackPadding(hostActivity)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SpotifyBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(top = fallbackTopPad, bottom = fallbackBottomPad)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = {
                        selectedPreviewGame = null
                        showSourcesDialog = false
                        showSettingsDialog = false
                        if (activeTab != GamesHubTab.ALL) activeTab = GamesHubTab.ALL else onBack()
                    }) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = SpotifyWhite)
                    }
                    Column {
                        Text(
                            text = if (isEn) "Games" else "משחקים",
                            color = SpotifyWhite,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1
                        )
                        Text(
                            text = if (mergeAllSources && sources.size > 1) {
                                if (isEn) "Unified Cloud (${sources.size} servers)" else "קטלוג מאוחד (${sources.size} שרתים)"
                            } else {
                                activeSource?.name ?: (if (isEn) "OmniBeat Cloud" else "ענן המשחקים")
                            },
                            color = accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = {
                        showSearchBar = !showSearchBar
                        if (!showSearchBar) searchQuery = ""
                    }) {
                        Icon(
                            if (showSearchBar) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = "Search",
                            tint = if (showSearchBar) accent else SpotifyWhite
                        )
                    }
                    if (activeSource != null) {
                        IconButton(onClick = { refreshCloudCatalog(activeSource) }, enabled = !isLoadingCloud) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = SpotifyWhite)
                        }
                    }
                    IconButton(onClick = { showSourcesDialog = true }) {
                        Icon(Icons.Rounded.Dns, contentDescription = "Games Servers", tint = accent)
                    }
                    Box {
                        IconButton(onClick = { showSettingsDialog = true }) {
                            Icon(
                                Icons.Rounded.Tune,
                                contentDescription = if (isEn) "Games Settings & Antivirus" else "הגדרות משחקים ואנטי-וירוס",
                                tint = if (secSettings.antivirusEnabled && secSettings.adBlockerEnabled) accent else Color(0xFFFFB74D)
                            )
                        }
                        if (avBlockedCount > 0 || quarantinedMap.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 8.dp, end = 8.dp)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFFF5252))
                            )
                        } else if (secSettings.antivirusEnabled) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 8.dp, end = 8.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF34D399))
                            )
                        }
                    }
                }
            }

            // Section Tabs
            val tabs = remember { GamesHubTab.values().toList() }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(tabs, key = { it.name }) { tab ->
                    val sel = activeTab == tab
                    val count = when (tab) {
                        GamesHubTab.ALL -> combinedGames.size
                        GamesHubTab.DOWNLOADABLE -> combinedGames.count { it.id in downloadableIds }
                        GamesHubTab.STREAM_ONLY -> combinedGames.count { it.id !in downloadableIds }
                        GamesHubTab.OFFLINE -> offlineGames.size + activeDownloads.size
                        GamesHubTab.LIKED -> likedIds.count { id -> combinedGames.any { it.id == id } }
                    }
                    val icon = when (tab) {
                        GamesHubTab.ALL -> Icons.Rounded.SportsEsports
                        GamesHubTab.DOWNLOADABLE -> Icons.Rounded.Download
                        GamesHubTab.STREAM_ONLY -> Icons.Rounded.Cloud
                        GamesHubTab.OFFLINE -> Icons.Rounded.DownloadDone
                        GamesHubTab.LIKED -> Icons.Rounded.Favorite
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                else Modifier.background(if (sel) accent else SpotifyCard)
                            )
                            .clickable { activeTab = tab }
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            icon,
                            null,
                            tint = when {
                                sel && !lg.isActive -> onAccent
                                tab == GamesHubTab.LIKED && count > 0 -> Color(0xFFFF4D9E)
                                sel -> accent
                                else -> SpotifySubtle
                            },
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (count > 0) "${tab.label(isEn)} ($count)" else tab.label(isEn),
                            color = if (sel && !lg.isActive) onAccent else SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold
                        )
                    }
                }
            }

            // Search Bar
            AnimatedVisibility(visible = showSearchBar) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(if (isEn) "Search games..." else "חפש משחק לפי שם או ז'אנר...", fontSize = 13.5.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = accent, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, null, tint = SpotifySubtle, modifier = Modifier.size(17.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            // Sort Mode Pill + Category Pills
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item(key = "games_sort_pill") {
                    val sortActive = sortMode != GamesSortMode.DEFAULT
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = sortActive)
                                else Modifier
                                    .background(if (sortActive) accent.copy(alpha = 0.22f) else SpotifyCard)
                                    .border(
                                        1.dp,
                                        if (sortActive) accent else Color.White.copy(alpha = 0.14f),
                                        RoundedCornerShape(50)
                                    )
                            )
                            .clickable { sortMode = sortMode.next() }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Sort,
                            contentDescription = "Sort",
                            tint = if (sortActive) accent else SpotifySubtle,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (isEn) "Sort: ${sortMode.label(true)}" else "מיון: ${sortMode.label(false)}",
                            color = SpotifyWhite,
                            fontSize = 11.5.sp,
                            fontWeight = if (sortActive) FontWeight.ExtraBold else FontWeight.SemiBold
                        )
                    }
                }
                if (categories.size > 1) {
                    items(categories, key = { "gcat_$it" }) { cat ->
                        val sel = selectedCategory == cat
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                    else Modifier.background(if (sel) accent else SpotifyCard)
                                )
                                .clickable { selectedCategory = cat }
                                .padding(horizontal = 13.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (cat == "הכל" && isEn) "All" else cat,
                                color = if (sel && !lg.isActive) onAccent else SpotifyWhite,
                                fontSize = 12.sp,
                                fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // Main Feed
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Connect Website Banner if no cloud site added yet
                if (activeSource == null) {
                    item(key = "connect_site_banner") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp, tintColor = accent, tintStrength = 0.24f)
                                    else Modifier
                                        .background(Brush.linearGradient(listOf(Color(0xFF171E36), Color(0xFF111829))))
                                        .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                                )
                                .clickable { showSourcesDialog = true }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(accent.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Cloud, null, tint = accent, modifier = Modifier.size(22.dp))
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = if (isEn) "Connect Games Cloud" else "חיבור לענן המשחקים",
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.5.sp
                                )
                                Text(
                                    text = if (isEn) "Connect a games server to stream new games or download them offline"
                                    else "חבר שרת משחקים כדי להזרים משחקים חדשים או להוריד אותם לאופליין",
                                    color = SpotifySubtle,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.5.sp
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(accent)
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = if (isEn) "Connect" else "חבר",
                                    color = onAccent,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }

                // Active Offline Downloads Progress Cards
                if (activeDownloads.isNotEmpty()) {
                    items(activeDownloads.values.toList(), key = { "gdl_${it.gameId}" }) { prog ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(SpotifyCard)
                                .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(prog.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        if (prog.progressPct >= 0) "${prog.statusLabel} (${prog.progressPct}%)" else prog.statusLabel,
                                        color = accent,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                IconButton(onClick = { OmniBeatGameDownloadManager.cancelDownload(prog.gameId) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Rounded.Close, "Cancel", tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
                                }
                            }
                            if (prog.progressPct >= 0) {
                                LinearProgressIndicator(
                                    progress = { (prog.progressPct / 100f).coerceIn(0f, 1f) },
                                    color = accent,
                                    trackColor = Color.White.copy(alpha = 0.14f),
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50))
                                )
                            } else {
                                LinearProgressIndicator(
                                    color = accent,
                                    trackColor = Color.White.copy(alpha = 0.14f),
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50))
                                )
                            }
                        }
                    }
                }

                if (isLoadingCloud) {
                    item(key = "cloud_loading") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            Text(
                                if (isEn) "Syncing games..." else "מסנכרן משחקים...",
                                color = SpotifySubtle,
                                fontSize = 12.sp
                            )
                        }
                    }
                } else if (cloudError != null) {
                    item(key = "cloud_err") {
                        Text(
                            text = cloudError.orEmpty(),
                            color = Color(0xFFFFB74D),
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }

                if (filteredGames.isEmpty()) {
                    item(key = "games_empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.SportsEsports, null, tint = SpotifySubtle, modifier = Modifier.size(46.dp))
                            Text(
                                text = when (activeTab) {
                                    GamesHubTab.DOWNLOADABLE -> if (isEn) "No downloadable games available right now." else "אין משחקים הניתנים להורדה בקטגוריה זו."
                                    GamesHubTab.STREAM_ONLY -> if (isEn) "No streamed-only games available right now." else "אין משחקים מוזרמים בלבד בקטגוריה זו."
                                    GamesHubTab.OFFLINE -> if (isEn) "No downloaded offline games yet." else "עדיין לא הורדת משחקים לאופליין."
                                    GamesHubTab.LIKED -> if (isEn) "No favorite games yet." else "עדיין לא סימנת משחקים אהובים."
                                    else -> if (isEn) "No games found yet. Upload games in your admin panel." else "אין עדיין משחקים להצגה. העלה משחקים בפאנל הניהול שלך."
                                },
                                color = SpotifySubtle,
                                fontSize = 13.5.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    val pagedGames = filteredGames.take(visibleLimit)
                    val rows = pagedGames.chunked(2)
                    itemsIndexed(rows, key = { idx, pair -> "grow_${idx}_${pair.first().id}" }) { _, pair ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            pair.forEach { game ->
                                val offRec = offlineGames.firstOrNull { it.game.id == game.id }
                                val isLiked = game.id in likedIds
                                val bestScore = bestScores[game.id] ?: 0
                                val isDownloading = activeDownloads.containsKey(game.id)
                                val hasUpdate = offRec != null && offRec.installedVersion != game.version
                                val isQuarantined = OmniBeatGameAntivirusEngine.isGameQuarantined(game.id, secSettings)
                                GameCatalogCard(
                                    game = game,
                                    isLiked = isLiked,
                                    isOfflineInstalled = offRec != null,
                                    isDownloadable = game.id in downloadableIds,
                                    isQuarantined = isQuarantined,
                                    hasUpdate = hasUpdate,
                                    isDownloading = isDownloading,
                                    bestScore = bestScore,
                                    isEn = isEn,
                                    onToggleLike = { OmniBeatGamesStore.toggleLike(context, game.id) },
                                    onClick = { selectedPreviewGame = game },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    if (filteredGames.size > visibleLimit) {
                        item(key = "load_more_games_$visibleLimit") {
                            LaunchedEffect(visibleLimit, filteredGames.size) {
                                visibleLimit = (visibleLimit + 80).coerceAtMost(filteredGames.size)
                            }
                            val remaining = filteredGames.size - visibleLimit
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                OutlinedButton(
                                    onClick = { visibleLimit = (visibleLimit + 80).coerceAtMost(filteredGames.size) },
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, accent.copy(alpha = 0.55f))
                                ) {
                                    Text(
                                        text = if (isEn) "Load more games ($remaining left)" else "טען עוד משחקים (נותרו $remaining)",
                                        color = SpotifyWhite,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = transientBanner != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 18.dp, vertical = 18.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xEE181B26))
                    .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 11.dp)
            ) {
                Text(
                    text = transientBanner.orEmpty(),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    // Game Detail Bottom Sheet (Play Streaming vs Play Offline vs Download/Update/Delete)
    selectedPreviewGame?.let { game ->
        val offRec = offlineGames.firstOrNull { it.game.id == game.id }
        val dlProg = activeDownloads[game.id]
        val isLiked = game.id in likedIds
        val bestScore = bestScores[game.id] ?: 0
        val hasUpdate = offRec != null && offRec.installedVersion != game.version

        ModalBottomSheet(
            onDismissRequest = { selectedPreviewGame = null },
            containerColor = lgSheetBg(),
            contentColor = SpotifyWhite
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
                    GameCoverImage(
                        coverUrl = game.coverUrl,
                        accentColor = Color(game.accentHex),
                        title = game.displayTitle(isEn),
                        modifier = Modifier
                            .width(126.dp)
                            .height(88.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            text = game.displayTitle(isEn),
                            color = SpotifyWhite,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(accent.copy(alpha = 0.2f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(game.category, color = accent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                            }
                            Text("v${game.version}", color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            val sz = offRec?.sizeLabel ?: game.sizeLabel
                            if (sz.isNotBlank()) {
                                Text("• $sz", color = SpotifySubtle, fontSize = 11.5.sp)
                            }
                        }
                        if (bestScore > 0) {
                            Text(
                                text = if (isEn) "Best Score: $bestScore" else "שיא אישי: $bestScore",
                                color = accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }

                if (game.displayDesc(isEn).isNotBlank()) {
                    Text(
                        text = game.displayDesc(isEn),
                        color = SpotifySubtle,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }

                val quarantineReport = if (OmniBeatGameAntivirusEngine.isGameQuarantined(game.id, secSettings)) quarantinedMap[game.id] else null
                if (quarantineReport != null) {
                    val reasonsJoined = (if (isEn) quarantineReport.reasonsEn else quarantineReport.reasonsHe).joinToString(", ")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x33FF5252))
                            .border(1.dp, Color(0x99FF5252), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.VerifiedUser, null, tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
                        Text(
                            text = if (isEn) {
                                "Blocked by Antivirus: $reasonsJoined"
                            } else {
                                "נחסם ע\"י האנטי-וירוס: $reasonsJoined"
                            },
                            color = Color(0xFFFFCDD2),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Action Buttons Row
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { launchGame(game, forceOnline = false) },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f).height(46.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(21.dp))
                        Spacer(Modifier.width(4.dp))
                        val playLbl = if (offRec != null) {
                            if (isEn) "Play Offline" else "שחק אופליין"
                        } else {
                            if (isEn) "Stream & Play" else "שחק בהזרמה"
                        }
                        Text(playLbl, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                    }

                    val supportsOffline = OmniBeatMultiCatalogFetcher.supportsOfflineDownload(
                        game = game,
                        sources = sources,
                        streamOnlyIds = streamOnlyGameIds,
                        offlineCapableIds = offlineCapableGameIds,
                        catalogScanLoaded = catalogScanLoaded
                    )
                    if (supportsOffline || offRec != null) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(if (offRec != null) accent.copy(alpha = 0.22f) else SpotifyCard)
                                .clickable {
                                    when {
                                        dlProg != null -> OmniBeatGameDownloadManager.cancelDownload(game.id)
                                        hasUpdate -> OmniBeatGameDownloadManager.startOfflineDownload(context, game, isEn)
                                        offRec != null -> pendingDeleteRecord = offRec
                                        else -> OmniBeatGameDownloadManager.startOfflineDownload(context, game, isEn)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                dlProg != null -> CircularProgressIndicator(color = accent, strokeWidth = 2.2.dp, modifier = Modifier.size(22.dp))
                                hasUpdate -> Icon(Icons.Rounded.Refresh, "Update", tint = accent, modifier = Modifier.size(22.dp))
                                offRec != null -> Icon(Icons.Rounded.DownloadDone, "Delete offline", tint = accent, modifier = Modifier.size(22.dp))
                                else -> Icon(Icons.Rounded.Download, "Download offline", tint = SpotifyWhite, modifier = Modifier.size(22.dp))
                            }
                        }
                    }

                    IconButton(
                        onClick = { OmniBeatGamesStore.toggleLike(context, game.id) },
                        modifier = Modifier.size(46.dp).clip(CircleShape).background(SpotifyCard)
                    ) {
                        Icon(
                            if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            "Favorite",
                            tint = if (isLiked) Color(0xFFFF4D9E) else SpotifyWhite
                        )
                    }
                }

                // Secondary controls (Offline status / Update / Stream Online)
                if (offRec != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (hasUpdate) {
                                if (isEn) "Update available (v${offRec.installedVersion} → v${game.version})"
                                else "זמין עדכון חדש (v${offRec.installedVersion} ← v${game.version})"
                            } else {
                                if (isEn) "Saved offline (${offRec.sizeLabel})" else "שמור לאופליין במכשיר (${offRec.sizeLabel})"
                            },
                            color = accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (hasUpdate) {
                                TextButton(onClick = { OmniBeatGameDownloadManager.startOfflineDownload(context, game, isEn) }) {
                                    Text(if (isEn) "Update" else "עדכן", color = accent, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                            if (game.playUrl.isNotBlank()) {
                                TextButton(onClick = { launchGame(game, forceOnline = true) }) {
                                    Text(if (isEn) "Stream" else "הזרם אונליין", color = SpotifySubtle, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                } else if (dlProg == null && OmniBeatMultiCatalogFetcher.supportsOfflineDownload(game, sources, streamOnlyGameIds, offlineCapableGameIds, catalogScanLoaded)) {
                    OutlinedButton(
                        onClick = { OmniBeatGameDownloadManager.startOfflineDownload(context, game, isEn) },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Download, null, tint = accent, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isEn) "Download for Offline Play" else "הורד למכשיר למשחק אופליין",
                            color = SpotifyWhite,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                } else if (dlProg == null && offRec == null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(SpotifyCard)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Cloud, null, tint = accent, modifier = Modifier.size(16.dp))
                        Text(
                            text = if (isEn) "Online streaming only (external cloud game)"
                            else "הזרמה אונליין בלבד (משחק חיצוני — לא זמין להורדה)",
                            color = SpotifySubtle,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }

    // Delete Offline Game Confirmation
    pendingDeleteRecord?.let { rec ->
        AlertDialog(
            onDismissRequest = { pendingDeleteRecord = null },
            containerColor = lgSheetBg(),
            title = {
                Text(
                    if (isEn) "Delete Offline Game?" else "מחיקת משחק מהמכשיר",
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                Text(
                    if (isEn) "Remove offline files for \"${rec.game.displayTitle(true)}\" (${rec.sizeLabel})? You can still stream it online anytime."
                    else "למחוק את הקבצים המקומיים של \"${rec.game.title}\" (${rec.sizeLabel})? תמיד תוכל לשחק בו שוב בהזרמה.",
                    color = SpotifySubtle,
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        OmniBeatGamesStore.deleteOfflineGame(context, rec.game.id)
                        pendingDeleteRecord = null
                        transientBanner = if (isEn) "Offline game deleted" else "המשחק נמחק מהאחסון המקומי"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935), contentColor = Color.White),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(if (isEn) "Delete" else "מחק", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteRecord = null }) {
                    Text(if (isEn) "Cancel" else "ביטול", color = SpotifySubtle)
                }
            }
        )
    }

    // Website Sources Manager Dialog
    if (showSourcesDialog) {
        GamesSourcesManagerDialog(
            sources = sources,
            activeSourceId = activeSourceId,
            mergeAllSources = mergeAllSources,
            isEn = isEn,
            onToggleMergeAll = { mergeAllSources = it },
            onDismiss = { showSourcesDialog = false },
            onSelect = { id ->
                OmniBeatGamesStore.selectSource(context, id)
                showSourcesDialog = false
            },
            onAdd = { name, url ->
                val added = OmniBeatGamesStore.addOrUpdateSource(context, name, url)
                if (added != null) {
                    transientBanner = if (isEn) "Connected to ${added.name}" else "חובר לשרת ${added.name}"
                    true
                } else false
            },
            onRemove = { id -> OmniBeatGamesStore.removeSource(context, id) }
        )
    }

    if (showSettingsDialog) {
        GamesSettingsAndSecurityDialog(
            settings = secSettings,
            scanStats = avScanStats,
            quarantined = quarantinedMap,
            overrides = avOverrides,
            threatLogs = avThreatLogs,
            blockedRuntimeCount = avBlockedCount,
            isEn = isEn,
            onDismiss = { showSettingsDialog = false },
            onToggleAdBlocker = { enabled ->
                OmniBeatGamesSecurityPrefs.update(context) { it.copy(adBlockerEnabled = enabled) }
                transientBanner = if (enabled) {
                    if (isEn) "AdBlocker enabled" else "חוסם הפרסומות הופעל"
                } else {
                    if (isEn) "AdBlocker paused (tap Settings to re-enable)" else "חוסם הפרסומות כובה (ניתן להחזיר מההגדרות)"
                }
            },
            onToggleSkipPreroll = { enabled ->
                OmniBeatGamesSecurityPrefs.update(context) { it.copy(skipPrerollSdk = enabled) }
            },
            onToggleShowExternal = { enabled ->
                OmniBeatGamesSecurityPrefs.update(context) { it.copy(showExternalCatalog = enabled) }
            },
            onToggleAntivirus = { enabled ->
                OmniBeatGamesSecurityPrefs.update(context) { it.copy(antivirusEnabled = enabled) }
            },
            onToggleAntivirusStrict = { enabled ->
                OmniBeatGamesSecurityPrefs.update(context) { it.copy(antivirusStrictMode = enabled) }
            },
            onCyclePerformanceMode = {
                OmniBeatGamesSecurityPrefs.update(context) { it.copy(performanceMode = it.performanceMode.next()) }
            },
            onToggleFpsOverlay = { enabled ->
                OmniBeatGamesSecurityPrefs.update(context) { it.copy(showFpsOverlay = enabled) }
            },
            onRestoreRecommended = {
                OmniBeatGamesSecurityPrefs.restoreRecommended(context)
                transientBanner = if (isEn) "All recommended shields restored" else "כל ההגנות וחוסם הפרסומות הוחזרו למצב מומלץ"
            },
            onScanNow = {
                scope.launch {
                    val (total, blocked) = withContext(Dispatchers.Default) {
                        OmniBeatGameAntivirusEngine.scanCatalog(combinedGames, secSettings.antivirusStrictMode)
                    }
                    transientBanner = if (blocked == 0) {
                        if (isEn) "Scan complete: $total games clean" else "סריקה הושלמה: $total משחקים נקיים וללא איומים"
                    } else {
                        if (isEn) "Scan complete: $blocked suspicious games quarantined" else "סריקה הושלמה: $blocked משחקים חשודים הועברו להסגר"
                    }
                }
            },
            onClearThreatLogs = { OmniBeatGameAntivirusEngine.clearThreatLogs() },
            onToggleOverride = { gid ->
                if (gid in avOverrides) OmniBeatGameAntivirusEngine.reQuarantineGame(gid)
                else OmniBeatGameAntivirusEngine.allowQuarantinedGame(gid)
            }
        )
    }
}

@Composable
private fun GameCatalogCard(
    game: CloudGameItem,
    isLiked: Boolean,
    isOfflineInstalled: Boolean,
    isDownloadable: Boolean,
    isQuarantined: Boolean = false,
    hasUpdate: Boolean,
    isDownloading: Boolean,
    bestScore: Int,
    isEn: Boolean,
    onToggleLike: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    val lg = LocalLiquidGlass.current

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp)
                else Modifier
                    .background(SpotifyCard)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            )
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.42f)
        ) {
            GameCoverImage(
                coverUrl = game.coverUrl,
                accentColor = Color(game.accentHex),
                title = game.displayTitle(isEn),
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        when {
                            isQuarantined -> Color(0xE6D32F2F)
                            hasUpdate -> Color(0xFFFFB74D)
                            isOfflineInstalled -> accent.copy(alpha = 0.92f)
                            isDownloadable -> Color(0xCC1B2B44)
                            else -> Color.Black.copy(alpha = 0.72f)
                        }
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = when {
                        isQuarantined -> if (isEn) "BLOCKED" else "נחסם"
                        hasUpdate -> if (isEn) "UPDATE" else "עדכון"
                        isOfflineInstalled -> if (isEn) "OFFLINE" else "אופליין"
                        isDownloadable -> if (isEn) "DOWNLOAD" else "להורדה"
                        else -> if (isEn) "STREAM" else "הזרמה"
                    },
                    color = when {
                        isQuarantined -> Color.White
                        isOfflineInstalled || hasUpdate -> onAccent
                        isDownloadable -> accent
                        else -> Color.White
                    },
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Black
                )
            }

            if (isDownloading) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.62f))
                    .clickable(onClick = onToggleLike),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    "Favorite",
                    tint = if (isLiked) Color(0xFFFF4D9E) else Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = game.displayTitle(isEn),
                color = SpotifyWhite,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val sub = buildString {
                append(game.category)
                if (bestScore > 0) append(" • ★ $bestScore")
                else if (game.sizeLabel.isNotBlank()) append(" • ${game.sizeLabel}")
            }
            Text(sub, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private data class PopularCatalogPreset(
    val id: String,
    val titleHe: String,
    val titleEn: String,
    val subtitleHe: String,
    val subtitleEn: String,
    val feedUrl: String
)

private val POPULAR_CATALOG_PRESETS = listOf(
    PopularCatalogPreset(
        id = "preset_gamemonetize",
        titleHe = "GameMonetize פופולריים",
        titleEn = "GameMonetize Popular",
        subtitleHe = "משחקי HTML5 חמים לנייד",
        subtitleEn = "Trending mobile HTML5 games",
        feedUrl = "https://gamemonetize.com/feed.php?format=0&num=100&type=html5&page=1"
    ),
    PopularCatalogPreset(
        id = "preset_htmlgames",
        titleHe = "HTMLGames ארקייד ופאזל",
        titleEn = "HTMLGames Arcade & Puzzle",
        subtitleHe = "מאות משחקי חשיבה, קלפים וארקייד",
        subtitleEn = "Classic puzzle, card & arcade hits",
        feedUrl = "https://www.htmlgames.com/rss/games.php"
    ),
    PopularCatalogPreset(
        id = "preset_gamepix",
        titleHe = "GamePix להיטים",
        titleEn = "GamePix Hits",
        subtitleHe = "אקשן, מירוצים וספורט בענן",
        subtitleEn = "Action, racing & sports cloud hits",
        feedUrl = "https://feeds.gamepix.com/v2/json?sid=1&pagination=96&page=1"
    ),
    PopularCatalogPreset(
        id = "preset_gamedist",
        titleHe = "GameDistribution ענק",
        titleEn = "GameDistribution Catalog",
        subtitleHe = "קטלוג גלובלי מותאם לנייד",
        subtitleEn = "Global mobile-ready HTML5 catalog",
        feedUrl = "https://catalog.api.gamedistribution.com/api/v2.0/rss/All/?collection=all&categories=All&tags=All&subType=all&type=all&mobile=1&rewarded=all&amount=100&page=1&format=json"
    )
)

@Composable
private fun GamesSourcesManagerDialog(
    sources: List<GameSourceSite>,
    activeSourceId: String,
    mergeAllSources: Boolean,
    isEn: Boolean,
    onToggleMergeAll: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    onAdd: (String, String) -> Boolean,
    onRemove: (String) -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    var nameInput by remember { mutableStateOf("") }
    var urlInput by remember { mutableStateOf("") }
    var errMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        title = {
            Text(
                if (isEn) "Games Cloud Servers" else "שרתי המשחקים",
                color = SpotifyWhite,
                fontWeight = FontWeight.ExtraBold
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (sources.isNotEmpty()) {
                    sources.forEach { src ->
                        val sel = src.id == activeSourceId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (sel) accent.copy(alpha = 0.18f) else SpotifyCard)
                                .border(1.dp, if (sel) accent else Color.Transparent, RoundedCornerShape(12.dp))
                                .clickable { onSelect(src.id) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(src.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                Text(
                                    text = if (src.isBuiltIn) {
                                        if (isEn) "Official cloud server" else "שרת ענן רשמי • מחובר"
                                    } else {
                                        if (isEn) "Custom cloud server" else "שרת ענן מותאם אישית"
                                    },
                                    color = SpotifySubtle,
                                    fontSize = 10.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!src.isBuiltIn) {
                                IconButton(onClick = { onRemove(src.id) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, "Remove", tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
                                }
                            } else if (sel) {
                                Icon(Icons.Rounded.Check, null, tint = accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    if (sources.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(SpotifyCard)
                                .clickable { onToggleMergeAll(!mergeAllSources) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isEn) "Merge all servers together" else "מיזוג כל השרתים יחד",
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp
                                )
                                Text(
                                    text = if (isEn) "Show games from all connected catalogs at once"
                                    else "הצג משחקים מכל הקטלוגים המחוברים ברשימה אחת",
                                    color = SpotifySubtle,
                                    fontSize = 10.sp
                                )
                            }
                            Switch(
                                checked = mergeAllSources,
                                onCheckedChange = onToggleMergeAll,
                                colors = SwitchDefaults.colors(checkedThumbColor = onAccent, checkedTrackColor = accent)
                            )
                        }
                    }
                    HorizontalDivider(color = SpotifyCard)
                }
                Text(
                    if (isEn) "Popular Cloud Catalogs (1-Tap Connect):"
                    else "קטלוגים פופולריים (חיבור בלחיצה אחת):",
                    color = SpotifyWhite,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    POPULAR_CATALOG_PRESETS.forEach { preset ->
                        val alreadyAdded = sources.any {
                            it.catalogUrl.equals(preset.feedUrl, ignoreCase = true) ||
                                it.name.equals(preset.titleHe, ignoreCase = true) ||
                                it.name.equals(preset.titleEn, ignoreCase = true)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (alreadyAdded) accent.copy(alpha = 0.14f) else SpotifyCard)
                                .border(
                                    1.dp,
                                    if (alreadyAdded) accent.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.08f),
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable(enabled = !alreadyAdded) {
                                    onAdd(if (isEn) preset.titleEn else preset.titleHe, preset.feedUrl)
                                }
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isEn) preset.titleEn else preset.titleHe,
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (isEn) preset.subtitleEn else preset.subtitleHe,
                                    color = SpotifySubtle,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (alreadyAdded) {
                                Icon(Icons.Rounded.Check, null, tint = accent, modifier = Modifier.size(18.dp))
                            } else {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(accent.copy(alpha = 0.22f))
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = if (isEn) "Add" else "הוסף",
                                        color = accent,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = SpotifyCard)
                Text(
                    if (isEn) "Or add a custom server manually:"
                    else "או הוסף שרת מותאם אישית:",
                    color = SpotifyWhite,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    placeholder = { Text(if (isEn) "Site name (optional)" else "שם השרת (אופציונלי)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it; errMsg = null },
                    placeholder = { Text(if (isEn) "Custom server link" else "קישור לשרת מותאם אישית") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errMsg != null) {
                    Text(errMsg.orEmpty(), color = Color(0xFFFF8A80), fontSize = 11.5.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (urlInput.isBlank()) {
                        onDismiss()
                    } else if (onAdd(nameInput, urlInput)) {
                        onDismiss()
                    } else {
                        errMsg = if (isEn) "Please enter a valid link" else "נא להזין קישור תקין"
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                shape = RoundedCornerShape(50)
            ) {
                Text(
                    if (urlInput.isBlank()) (if (isEn) "Close" else "סגור") else (if (isEn) "Connect" else "חבר והפעל"),
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isEn) "Cancel" else "ביטול", color = SpotifySubtle)
            }
        }
    )
}

@Composable
private fun GamesSettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SpotifyCard)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            Text(subtitle, color = SpotifySubtle, fontSize = 10.5.sp, lineHeight = 14.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = onAccent, checkedTrackColor = accent)
        )
    }
}

@Composable
private fun GamesSettingsAndSecurityDialog(
    settings: GamesSecuritySettings,
    scanStats: Pair<Int, Int>,
    quarantined: Map<String, GameSecurityReport>,
    overrides: Set<String>,
    threatLogs: List<AntivirusThreatEvent>,
    blockedRuntimeCount: Int,
    isEn: Boolean,
    onDismiss: () -> Unit,
    onToggleAdBlocker: (Boolean) -> Unit,
    onToggleSkipPreroll: (Boolean) -> Unit,
    onToggleShowExternal: (Boolean) -> Unit,
    onToggleAntivirus: (Boolean) -> Unit,
    onToggleAntivirusStrict: (Boolean) -> Unit,
    onCyclePerformanceMode: () -> Unit,
    onToggleFpsOverlay: (Boolean) -> Unit,
    onRestoreRecommended: () -> Unit,
    onScanNow: () -> Unit,
    onClearThreatLogs: () -> Unit,
    onToggleOverride: (String) -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = if (settings.antivirusEnabled) Color(0xFF34D399) else Color(0xFFFFB74D),
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    if (isEn) "Games Settings & Antivirus" else "הגדרות משחקים ואנטי-וירוס",
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                val activeShieldColor = if (settings.antivirusEnabled) Color(0xFF34D399) else Color(0xFFFFB74D)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(activeShieldColor.copy(alpha = 0.13f))
                        .border(1.dp, activeShieldColor.copy(alpha = 0.50f), RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (settings.antivirusEnabled) {
                                if (isEn) "OmniBeat Shield Active" else "OmniBeat Shield — הגנה פעילה"
                            } else {
                                if (isEn) "Antivirus Shield Paused" else "הגנת אנטי-וירוס מושהית"
                            },
                            color = activeShieldColor,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )
                        Text(
                            text = if (isEn) "Blocked: $blockedRuntimeCount" else "נחסמו: $blockedRuntimeCount",
                            color = SpotifyWhite,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = if (isEn) {
                            "Scanned: ${scanStats.first} • Quarantined: ${quarantined.size} • Real-time APK/script injection & miner guard"
                        } else {
                            "נסרקו: ${scanStats.first} • בהסגר: ${quarantined.size} • חסימת הזרקת קבצים, APK וכורי קריפטו בזמן אמת"
                        },
                        color = SpotifySubtle,
                        fontSize = 10.5.sp,
                        lineHeight = 14.5.sp
                    )
                    Button(
                        onClick = onScanNow,
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.VerifiedUser, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (isEn) "Scan All Games Now" else "סרוק את כל המשחקים עכשיו",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                Text(
                    if (isEn) "GPU & FPS Performance Booster" else "מאיץ ביצועים ו-FPS למשחקים כבדים",
                    color = accent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SpotifyCard)
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .clickable(onClick = onCyclePerformanceMode)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            if (isEn) "3D Graphics Scaling (FPS Boost)" else "מצב גרפיקה ו-FPS (הקש להחלפה)",
                            color = SpotifyWhite,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp
                        )
                        Text(
                            text = settings.performanceMode.label(isEn),
                            color = accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Icon(Icons.Rounded.Speed, null, tint = accent, modifier = Modifier.size(20.dp))
                }
                GamesSettingsToggleRow(
                    title = if (isEn) "Show Live FPS Counter" else "הצג מד FPS חי בזמן משחק",
                    subtitle = if (isEn) "Displays current frame rate in the top corner"
                    else "מציג את קצב הפריימים הנוכחי בפינת המסך",
                    checked = settings.showFpsOverlay,
                    onCheckedChange = onToggleFpsOverlay
                )

                HorizontalDivider(color = SpotifyCard)

                Text(
                    if (isEn) "AdBlocker & Streaming Controls" else "חוסם פרסומות והזרמה חיצונית",
                    color = accent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                GamesSettingsToggleRow(
                    title = if (isEn) "Built-in Ad & Popup Blocker" else "חוסם פרסומות ופופ-אפים מובנה",
                    subtitle = if (isEn) "Block ad networks & redirects. Toggle OFF if a game breaks, or back ON for ad-heavy games."
                    else "חוסם פרסומות והפניות. ניתן לכבות או להחזיר בכל רגע למשחקים מלאי פרסומות.",
                    checked = settings.adBlockerEnabled,
                    onCheckedChange = onToggleAdBlocker
                )
                GamesSettingsToggleRow(
                    title = if (isEn) "Skip Preroll Video Ads (SDK Bypass)" else "דילוג על פרסומות טעינה (Preroll)",
                    subtitle = if (isEn) "Auto-skip video ads before external games start"
                    else "מדלג אוטומטית על פרסומות וידאו לפני תחילת משחקים חיצוניים",
                    checked = settings.skipPrerollSdk,
                    onCheckedChange = onToggleSkipPreroll
                )
                GamesSettingsToggleRow(
                    title = if (isEn) "Show External Streamed Catalog" else "הצג משחקים חיצוניים (external_catalog)",
                    subtitle = if (isEn) "Load separate external_catalog.json alongside your local offline games"
                    else "טוען את הקטלוג החיצוני הנפרד במקביל למשחקים המקומיים שלך",
                    checked = settings.showExternalCatalog,
                    onCheckedChange = onToggleShowExternal
                )

                HorizontalDivider(color = SpotifyCard)

                Text(
                    if (isEn) "Antivirus Engine (File Injection Guard)" else "מנוע אנטי-וירוס והגנת הזרקת קבצים",
                    color = accent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                GamesSettingsToggleRow(
                    title = if (isEn) "Real-Time Antivirus Protection" else "הגנת אנטי-וירוס בזמן אמת",
                    subtitle = if (isEn) "Scans URLs & blocks APK/EXE droppers, drive-by downloads and miners"
                    else "סורק משחקים וחוסם הורדות קבצים סמויות, APK/EXE, וסקריפטים זדוניים",
                    checked = settings.antivirusEnabled,
                    onCheckedChange = onToggleAntivirus
                )
                GamesSettingsToggleRow(
                    title = if (isEn) "Strict Sandbox Mode" else "מצב אבטחה מחמיר (Sandbox)",
                    subtitle = if (isEn) "Also blocks Blob droppers, Service Workers, clipboard hijacks & hidden clickjack iframes"
                    else "חוסם גם הזרקות Blob, Service Workers, חטיפת לוח ופריימים שקופים",
                    checked = settings.antivirusStrictMode,
                    onCheckedChange = onToggleAntivirusStrict
                )

                if (!settings.adBlockerEnabled || !settings.skipPrerollSdk || !settings.antivirusEnabled || !settings.antivirusStrictMode) {
                    OutlinedButton(
                        onClick = onRestoreRecommended,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Refresh, null, tint = accent, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (isEn) "Restore All Shields & AdBlocker" else "החזר את כל ההגנות וחוסם הפרסומות",
                            color = SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (quarantined.isNotEmpty()) {
                    HorizontalDivider(color = SpotifyCard)
                    val qCount = quarantined.size
                    Text(
                        if (isEn) "Quarantined Games ($qCount)" else "משחקים בהסגר ($qCount)",
                        color = Color(0xFFFF8A80),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    quarantined.values.take(6).forEach { rep ->
                        val isOverridden = rep.gameId in overrides
                        val reasonLine = (if (isEn) rep.reasonsEn else rep.reasonsHe).joinToString(" • ")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0x26FF5252))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rep.gameTitle, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    reasonLine,
                                    color = Color(0xFFFFCDD2),
                                    fontSize = 10.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(onClick = { onToggleOverride(rep.gameId) }) {
                                Text(
                                    if (isOverridden) (if (isEn) "Block" else "חסום") else (if (isEn) "Allow" else "אפשר"),
                                    color = if (isOverridden) Color(0xFFFF8A80) else accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                if (threatLogs.isNotEmpty()) {
                    HorizontalDivider(color = SpotifyCard)
                    val tCount = threatLogs.size
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (isEn) "Blocked Threats Log ($tCount)" else "יומן איומים שנחסמו ($tCount)",
                            color = Color(0xFFFFB74D),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        TextButton(onClick = onClearThreatLogs) {
                            Text(if (isEn) "Clear" else "נקה", color = SpotifySubtle, fontSize = 11.sp)
                        }
                    }
                    threatLogs.take(6).forEach { evt ->
                        val catLbl = if (isEn) evt.categoryEn else evt.categoryHe
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(SpotifyCard)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                "[${evt.timeLabel}] $catLbl",
                                color = Color(0xFFFF8A80),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${evt.gameTitle} • ${evt.detail}",
                                color = SpotifySubtle,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                shape = RoundedCornerShape(50)
            ) {
                Text(if (isEn) "Done" else "סגור", fontWeight = FontWeight.Bold)
            }
        }
    )
}

// =====================================================================
// BUILT-IN WEBVIEW AD, POPUP & PREROLL BLOCKER (WITH NON-BREAKING SDK STUBS)
// =====================================================================
private object OmniBeatGameAdBlocker {
    private val BLOCKED_HOST_TOKENS = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "imasdk.googleapis.com",
        "adservice.google.",
        "pagead2.googlesyndication",
        "tpc.googlesyndication",
        "securepubads.g.doubleclick",
        "ads.gamemonetize.",
        "ad.gamedistribution.",
        "ads.gamedistribution.",
        "ads.gamepix.",
        "popads.net",
        "popcash.net",
        "exoclick.com",
        "propellerads.com",
        "adsterra.com",
        "highperformanceformat.com",
        "taboola.com",
        "outbrain.com",
        "mgid.com",
        "criteo.com",
        "criteo.net",
        "pubmatic.com",
        "rubiconproject.com",
        "adnxs.com",
        "openx.net",
        "casalemedia.com",
        "amazon-adsystem.com",
        "moatads.com",
        "adsafeprotected.com",
        "cpmstar.com",
        "adinplay.com",
        "playwire.com",
        "unityads.unity3d.com",
        "applovin.com",
        "vungle.com",
        "ironsrc.com",
        "smartadserver.com",
        "yieldmo.com",
        "33across.com",
        "bidswitch.net",
        "indexww.com",
        "spotxchange.com",
        "springserve.com",
        "teads.tv",
        "sharethrough.com",
        "adroll.com",
        "adform.net",
        "adcolony.com",
        "chartboost.com",
        "inmobi.com",
        "revcontent.com",
        "zedo.com",
        "quantserve.com",
        "scorecardresearch.com",
        "2mdn.net",
        "google-analytics.com",
        "googletagmanager.com"
    )

    private val BLOCKED_PATH_TOKENS = listOf(
        "/pagead/",
        "/vast",
        "/vpaid",
        "/preroll",
        "/midroll",
        "/gamemonetize/ads",
        "/adserver",
        "/popunder",
        "show_ads.js",
        "adsbygoogle.js",
        "gpt.js",
        "ima3.js",
        "prebid.js"
    )

    private val GAMEMONETIZE_SDK_STUB = """
        (function(){
          function fire(n){
            try {
              if (window.SDK_OPTIONS && typeof window.SDK_OPTIONS.onEvent === 'function') {
                window.SDK_OPTIONS.onEvent({ name: n, message: '', status: 'success' });
              }
            } catch(e){}
          }
          var stub = {
            showBanner: function(){ fire('SDK_GAME_START'); return Promise.resolve(); },
            showAd: function(){ fire('SDK_GAME_START'); return Promise.resolve(); },
            triggerEvent: function(){ fire('SDK_GAME_START'); },
            init: function(){ setTimeout(function(){ fire('SDK_READY'); fire('SDK_GAME_START'); }, 30); }
          };
          window.sdk = stub;
          window.GameMonetize = stub;
          setTimeout(function(){ fire('SDK_READY'); fire('SDK_GAME_START'); }, 40);
        })();
    """.trimIndent()

    private val GAMEDISTRIBUTION_SDK_STUB = """
        (function(){
          function fire(n){
            try {
              if (window.GD_OPTIONS && typeof window.GD_OPTIONS.onEvent === 'function') {
                window.GD_OPTIONS.onEvent({ name: n, message: '', status: 'success' });
              }
            } catch(e){}
          }
          var gd = {
            AdType: { Interstitial: 'interstitial', Rewarded: 'rewarded', Display: 'display' },
            showAd: function(){
              setTimeout(function(){ fire('SDK_REWARDED_WATCH_COMPLETE'); fire('SDK_GAME_START'); }, 25);
              return Promise.resolve();
            },
            showBanner: function(){ return Promise.resolve(); },
            preloadAd: function(){ return Promise.resolve(); },
            cancelAd: function(){ return Promise.resolve(); },
            openConsole: function(){}
          };
          window.gdsdk = gd;
          setTimeout(function(){ fire('SDK_READY'); fire('SDK_GAME_START'); }, 35);
        })();
    """.trimIndent()

    private val GAMEPIX_SDK_STUB = """
        (function(){
          window.GamePix = window.GamePix || {
            interstitialAd: function(){ return Promise.resolve({ success: true }); },
            rewardAd: function(){ return Promise.resolve({ success: true }); },
            updateScore: function(){},
            updateLevel: function(){},
            happyMoment: function(){},
            lang: function(){ return 'en'; },
            localStorage: window.localStorage
          };
        })();
    """.trimIndent()

    private val IMA_SDK_STUB = """
        (function(){
          window.google = window.google || {};
          window.google.ima = window.google.ima || {
            AdEvent: { Type: { ALL_ADS_COMPLETED: 'allAdsCompleted', COMPLETE: 'complete', CONTENT_RESUME_REQUESTED: 'contentResumeRequested', LOADED: 'loaded', STARTED: 'started' } },
            AdErrorEvent: { Type: { AD_ERROR: 'adError' } },
            AdsManagerLoadedEvent: { Type: { ADS_MANAGER_LOADED: 'adsManagerLoaded' } },
            ViewMode: { NORMAL: 'normal', FULLSCREEN: 'fullscreen' },
            AdDisplayContainer: function(){ this.initialize = function(){}; this.destroy = function(){}; },
            AdsRequest: function(){},
            AdsRenderingSettings: function(){},
            AdsLoader: function(){
              var listeners = {};
              this.addEventListener = function(t, fn){ listeners[t] = listeners[t] || []; listeners[t].push(fn); };
              this.removeEventListener = function(){};
              this.contentComplete = function(){};
              this.destroy = function(){};
              this.requestAds = function(){
                setTimeout(function(){
                  var arr = listeners['adError'] || [];
                  for (var i = 0; i < arr.length; i++) { try { arr[i]({ getError: function(){ return { getMessage: function(){ return 'blocked'; } }; } }); } catch(e){} }
                }, 15);
              };
            },
            settings: { setVpaidMode: function(){}, setLocale: function(){}, setDisableCustomPlaybackForIOS10Plus: function(){} }
          };
        })();
    """.trimIndent()

    private fun jsResponse(js: String): WebResourceResponse {
        val headers = mapOf(
            "Access-Control-Allow-Origin" to "*",
            "Cache-Control" to "no-store"
        )
        return WebResourceResponse("application/javascript", "utf-8", 200, "OK", headers, ByteArrayInputStream(js.toByteArray(Charsets.UTF_8)))
    }

    private fun emptyBlockedResponse(): WebResourceResponse {
        val headers = mapOf("Access-Control-Allow-Origin" to "*")
        return WebResourceResponse("text/plain", "utf-8", 204, "No Content", headers, ByteArrayInputStream(ByteArray(0)))
    }

    fun isAdUrl(url: String): Boolean {
        val low = url.lowercase()
        val host = runCatching { android.net.Uri.parse(low).host.orEmpty() }.getOrDefault("")
        if (host.isNotEmpty() && BLOCKED_HOST_TOKENS.any { host.contains(it) }) return true
        if (BLOCKED_PATH_TOKENS.any { low.contains(it) }) return true
        return false
    }

    fun interceptAdOrSdk(
        url: String,
        adBlockerEnabled: Boolean = true,
        skipPrerollSdk: Boolean = true
    ): WebResourceResponse? {
        if (!adBlockerEnabled && !skipPrerollSdk) return null
        val low = url.lowercase()
        if (skipPrerollSdk) {
            if ((low.contains("api.gamemonetize.") || low.contains("gamemonetize.com")) && low.contains("sdk") && low.contains(".js")) {
                return jsResponse(GAMEMONETIZE_SDK_STUB)
            }
            if (low.contains("api.gamedistribution.com") && low.contains(".js")) {
                return jsResponse(GAMEDISTRIBUTION_SDK_STUB)
            }
            if (low.contains("gamepix.com") && (low.contains("sdk") || low.contains("integration")) && low.contains(".js")) {
                return jsResponse(GAMEPIX_SDK_STUB)
            }
            if (low.contains("imasdk.googleapis.com") && low.contains(".js")) {
                return jsResponse(IMA_SDK_STUB)
            }
        }
        if (adBlockerEnabled && isAdUrl(low)) {
            return emptyBlockedResponse()
        }
        return null
    }

    fun isExternalRedirectBlocked(targetUrl: String, initialGameHost: String): Boolean {
        val low = targetUrl.lowercase()
        if (!low.startsWith("http://") && !low.startsWith("https://")) return true
        if (isAdUrl(low)) return true
        val targetHost = runCatching { android.net.Uri.parse(low).host.orEmpty() }.getOrDefault("")
        if (targetHost.isBlank()) return true
        if (targetHost.contains("play.google.com") || targetHost.contains("apps.apple.com")) return true
        if (initialGameHost.isBlank()) return false
        val baseInit = initialGameHost.split(".").takeLast(2).joinToString(".")
        val baseTarget = targetHost.split(".").takeLast(2).joinToString(".")
        // Allow staying on same root game domain or known CDN sub-host; block unrelated ad click-through redirects!
        return baseInit != baseTarget &&
            !targetHost.contains("gamemonetize") &&
            !targetHost.contains("gamedistribution") &&
            !targetHost.contains("gamepix") &&
            !targetHost.contains("htmlgames")
    }

    val IN_PAGE_GUARD_JS: String = """
        (function(){
          if (window.__omniAdGuard) return;
          window.__omniAdGuard = true;
          try { window.open = function(){ return null; }; } catch(e){}
          try {
            var st = document.createElement('style');
            st.textContent = [
              '#ima-ad-container, .ima-ad-container, .gm-ad-container, #gm-ad-container,',
              '[id*="google_ads"], [id*="preroll"], [class*="preroll"],',
              '[id*="ad-overlay"], [class*="ad-overlay"], [class*="adBanner"],',
              'iframe[src*="doubleclick"], iframe[src*="googlesyndication"], iframe[src*="gamemonetize.com/ads"] {',
              '  display: none !important; visibility: hidden !important; pointer-events: none !important; opacity: 0 !important;',
              '}'
            ].join('\n');
            (document.head || document.documentElement).appendChild(st);
          } catch(e){}
          function checkSkipNode(node) {
            if (!node || node.nodeType !== 1) return;
            var tag = node.tagName;
            if (tag === 'BUTTON' || tag === 'A' || tag === 'SPAN' || tag === 'DIV') {
              var t = (node.textContent || '').trim().toLowerCase();
              if (t.length <= 12 && (t === 'skip ad' || t === 'skip ads' || t === 'close ad')) {
                try { node.click(); } catch(e){}
              }
            }
          }
          try {
            if (window.MutationObserver && document.documentElement) {
              var adObs = new MutationObserver(function(muts) {
                for (var i = 0; i < muts.length; i++) {
                  var added = muts[i].addedNodes;
                  if (!added) continue;
                  for (var j = 0; j < added.length; j++) {
                    checkSkipNode(added[j]);
                  }
                }
              });
              adObs.observe(document.documentElement, { childList: true, subtree: true });
            }
          } catch(e){}
        })();
    """.trimIndent()
}

// =====================================================================
// 2. FULLSCREEN HARDWARE-ACCELERATED WEB GAME PLAYER (TRUE EDGE-TO-EDGE)
// =====================================================================
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun OmniBeatWebGamePlayer(
    game: CloudGameItem,
    offlineRecord: OfflineGameRecord?,
    isEn: Boolean,
    secSettings: GamesSecuritySettings = GamesSecuritySettings(),
    onToggleAdBlocker: () -> Unit = {},
    onCyclePerformanceMode: () -> Unit = {},
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val localView = LocalView.current
    val dialogWindow = (localView.parent as? DialogWindowProvider)?.window
    val accent = lgAccent()
    val onAccent = lgOnAccent()

    var orientationPref by remember(game.id) { mutableStateOf(game.orientation) }
    var isLoading by remember(game.id) { mutableStateOf(true) }
    var streamOfflineError by remember(game.id) { mutableStateOf(false) }
    var controlsExpanded by remember { mutableStateOf(false) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var rendererCrashed by remember(game.id) { mutableStateOf(false) }
    var shieldToast by remember(game.id) { mutableStateOf<String?>(null) }
    var liveFps by remember(game.id) { mutableIntStateOf(0) }
    val latestSettings by rememberUpdatedState(secSettings)
    val isDisposed = remember(game.id) { AtomicBoolean(false) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val cachedOnline = remember(game.id) { AtomicBoolean(true) }
    val lastOnlineCheckMs = remember(game.id) { AtomicLong(0L) }
    var lastSafeAreaKey by remember(game.id) { mutableStateOf("") }

    fun isOnlineFast(ctx: Context): Boolean {
        val now = System.currentTimeMillis()
        val prev = lastOnlineCheckMs.get()
        if (now - prev > 2_500L && lastOnlineCheckMs.compareAndSet(prev, now)) {
            cachedOnline.set(OmniBeatGamesNetwork.isOnline(ctx))
        }
        return cachedOnline.get()
    }

    fun postUi(block: () -> Unit) {
        if (!isDisposed.get()) {
            mainHandler.post {
                if (!isDisposed.get()) runCatching(block)
            }
        }
    }

    fun safelyDestroyWebView(wv: WebView?) {
        if (wv == null) return
        runCatching {
            wv.stopLoading()
            wv.setDownloadListener(null)
            wv.removeJavascriptInterface("OmniBeatGameBridge")
            wv.webChromeClient = null
            wv.webViewClient = WebViewClient()
            if (offlineRecord == null) wv.clearCache(true)
            wv.loadUrl("about:blank")
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.removeAllViews()
            wv.destroy()
        }
    }

    LaunchedEffect(shieldToast) {
        if (shieldToast != null) {
            delay(3_200L)
            shieldToast = null
        }
    }

    val isThirdPartyExternal = remember(game.id, game.playUrl) {
        OmniBeatMultiCatalogFetcher.isKnownExternalGameUrl(game.playUrl) ||
            listOf("gm_", "hg_", "gpx_", "gd_", "ext_").any { game.id.startsWith(it, ignoreCase = true) }
    }

    val launchUrl = remember(game.id, offlineRecord?.localDirPath, isThirdPartyExternal) {
        if (offlineRecord != null) {
            OmniBeatGameDownloadManager.buildOfflineLaunchUrl(offlineRecord)
        } else if (isThirdPartyExternal) {
            game.playUrl
        } else {
            val sep = if (game.playUrl.contains("?")) "&" else "?"
            "${game.playUrl}${sep}v=${android.net.Uri.encode(game.version)}"
        }
    }

    val noCacheHeaders = remember {
        mapOf(
            "Cache-Control" to "no-store, no-cache, must-revalidate, max-age=0",
            "Pragma" to "no-cache"
        )
    }

    fun hideSystemBarsOn(win: android.view.Window?) {
        if (win == null) return
        if (win === dialogWindow) {
            applyTrueFullscreenDialogWindow(win, localView, hideSystemBars = true)
            return
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                win.attributes = win.attributes.apply {
                    layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    } else {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                win.setDecorFitsSystemWindows(false)
                win.insetsController?.let { ic ->
                    ic.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    ic.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                win.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                        View.SYSTEM_UI_FLAG_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    )
            }
        }
    }

    fun restoreSystemBarsOn(win: android.view.Window?) {
        if (win == null) return
        if (win === dialogWindow) {
            applyTrueFullscreenDialogWindow(win, localView, hideSystemBars = false)
            return
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                win.insetsController?.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            } else {
                @Suppress("DEPRECATION")
                win.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    )
            }
        }
    }

    fun injectSafeAreaCssVars(wv: WebView?) {
        if (wv == null) return
        runCatching {
            val density = wv.resources.displayMetrics.density.coerceAtLeast(1f)
            var topPx = 0
            var bottomPx = 0
            var leftPx = 0
            var rightPx = 0
            val rwi = wv.rootWindowInsets
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                rwi?.displayCutout?.let { dc ->
                    topPx = maxOf(topPx, dc.safeInsetTop)
                    bottomPx = maxOf(bottomPx, dc.safeInsetBottom)
                    leftPx = maxOf(leftPx, dc.safeInsetLeft)
                    rightPx = maxOf(rightPx, dc.safeInsetRight)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && rwi != null) {
                val nav = rwi.getInsets(WindowInsets.Type.navigationBars())
                val st = rwi.getInsets(WindowInsets.Type.statusBars())
                topPx = maxOf(topPx, st.top)
                bottomPx = maxOf(bottomPx, nav.bottom)
                leftPx = maxOf(leftPx, nav.left)
                rightPx = maxOf(rightPx, nav.right)
            }
            val topDp = (topPx / density).toInt().coerceIn(0, 56)
            val bottomDp = (bottomPx / density).toInt().coerceIn(0, 56)
            val leftDp = (leftPx / density).toInt().coerceIn(0, 56)
            val rightDp = (rightPx / density).toInt().coerceIn(0, 56)
            val key = "$topDp:$bottomDp:$leftDp:$rightDp"
            if (key == lastSafeAreaKey) return
            lastSafeAreaKey = key
            val js = """
                (function(){
                  var r = document.documentElement.style;
                  r.setProperty('--app-safe-top', '${topDp}px');
                  r.setProperty('--app-safe-bottom', '${bottomDp}px');
                  r.setProperty('--app-safe-left', '${leftDp}px');
                  r.setProperty('--app-safe-right', '${rightDp}px');
                })();
            """.trimIndent()
            wv.evaluateJavascript(js, null)
        }
    }

    fun exitCleanly() {
        restoreSystemBarsOn(dialogWindow)
        restoreSystemBarsOn(activity?.window)
        OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(activity)
        onClose()
    }

    LaunchedEffect(activity, orientationPref) {
        val act = activity ?: return@LaunchedEffect
        if (!act.isFinishing && !act.isDestroyed) {
            runCatching {
                act.requestedOrientation = when (orientationPref) {
                    GameOrientationPref.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    GameOrientationPref.AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                    GameOrientationPref.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
            }
            hideSystemBarsOn(dialogWindow)
            hideSystemBarsOn(act.window)
        }
    }

    DisposableEffect(dialogWindow, activity) {
        OmniBeatCinemaOrientationGuard.onPlayerEntered()
        val gameWinFlags = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        dialogWindow?.addFlags(gameWinFlags)
        activity?.window?.addFlags(gameWinFlags)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching { dialogWindow?.setSustainedPerformanceMode(true) }
            runCatching { activity?.window?.setSustainedPerformanceMode(true) }
        }
        hideSystemBarsOn(dialogWindow)
        hideSystemBarsOn(activity?.window)
        onDispose {
            isDisposed.set(true)
            dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                runCatching { dialogWindow?.setSustainedPerformanceMode(false) }
                runCatching { activity?.window?.setSustainedPerformanceMode(false) }
            }
            restoreSystemBarsOn(dialogWindow)
            restoreSystemBarsOn(activity?.window)
            runCatching { webViewRef?.onPause() }
            safelyDestroyWebView(webViewRef)
            webViewRef = null
            OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(activity)
        }
    }

    BackHandler {
        exitCleanly()
    }

    // 100% True Fullscreen Container — NO top bar shrinking or clipping the game!
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF080C14))
    ) {
        if (!rendererCrashed) key(game.id, reloadNonce) { AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(android.graphics.Color.parseColor("#080C14"))
                    overScrollMode = View.OVER_SCROLL_NEVER
                    // Force dedicated Hardware GPU Layer & Top-Priority Chromium Renderer for 60-120 FPS WebGL!
                    setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        runCatching { setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false) }
                    }
                    runCatching {
                        onResume()
                        resumeTimers()
                    }
                    setOnApplyWindowInsetsListener { v, insets ->
                        injectSafeAreaCssVars(v as? WebView)
                        insets
                    }
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        mediaPlaybackRequiresUserGesture = false
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        setSupportZoom(false)
                        builtInZoomControls = false
                        displayZoomControls = false
                        textZoom = 100
                        allowFileAccess = false
                        allowContentAccess = false
                        setSupportMultipleWindows(true)
                        javaScriptCanOpenWindowsAutomatically = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            offscreenPreRaster = false
                        }
                        // Allow V8 bytecode, WASM & WebGL texture caching while online (offline streaming is still strictly blocked!)
                        cacheMode = WebSettings.LOAD_DEFAULT
                    }
                    runCatching {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                    }
                    setDownloadListener { dlUrl, _, _, mimeType, _ ->
                        val s = latestSettings
                        if (s.antivirusEnabled) {
                            OmniBeatGameAntivirusEngine.inspectBlockedDownload(
                                gameTitle = game.displayTitle(isEn),
                                url = dlUrl.orEmpty(),
                                mimeType = mimeType,
                                isEn = isEn
                            )
                            postUi {
                                shieldToast = if (isEn) {
                                    "Antivirus blocked file download!"
                                } else {
                                    "אנטי-וירוס חסם ניסיון הורדת קובץ מהמשחק!"
                                }
                            }
                        }
                    }
                    isHapticFeedbackEnabled = true
                    addJavascriptInterface(
                        OmniBeatGameJsBridge(
                            appContext = ctx.applicationContext,
                            hostWebView = this,
                            gameId = game.id,
                            gameTitle = game.displayTitle(isEn),
                            isEn = isEn,
                            onThreatReported = { msg -> postUi { shieldToast = msg } },
                            onFpsReported = { fps -> postUi { liveFps = fps } },
                            onCloseRequested = { postUi { exitCleanly() } }
                        ),
                        "OmniBeatGameBridge"
                    )

                    webChromeClient = object : WebChromeClient() {
                        override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean = false
                        override fun onPermissionRequest(request: PermissionRequest?) {
                            runCatching { request?.deny() }
                        }
                    }

                    val initialGameHost = runCatching {
                        android.net.Uri.parse(launchUrl).host.orEmpty().lowercase()
                    }.getOrDefault("")

                    webViewClient = object : WebViewClient() {
                        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                            safelyDestroyWebView(view)
                            if (webViewRef === view) webViewRef = null
                            OmniBeatSafeCoverLoader.clearMemoryCache()
                            postUi {
                                isLoading = false
                                rendererCrashed = true
                            }
                            return true // Handled gracefully — prevents Android from killing the app!
                        }

                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val u = request?.url?.toString().orEmpty()
                            if (u.startsWith("https://${OmniBeatGameDownloadManager.OFFLINE_VIRTUAL_HOST}/", true)) {
                                return false
                            }
                            if (offlineRecord != null) return true
                            val s = latestSettings
                            if (s.antivirusEnabled) {
                                val avBlocked = OmniBeatGameAntivirusEngine.inspectNetworkRequest(
                                    gameTitle = game.displayTitle(isEn),
                                    url = u,
                                    isMainFrame = request?.isForMainFrame == true,
                                    strict = s.antivirusStrictMode,
                                    isEn = isEn
                                )
                                if (avBlocked != null) {
                                    postUi {
                                        shieldToast = if (isEn) "Shield blocked malicious redirect" else "אנטי-וירוס חסם הפניה זדונית"
                                    }
                                    return true
                                }
                            }
                            if (!OmniBeatGameDownloadManager.isSafeGameUrl(u)) return true
                            if (s.adBlockerEnabled && OmniBeatGameAdBlocker.isAdUrl(u)) return true
                            if (s.adBlockerEnabled && request?.isForMainFrame == true && OmniBeatGameAdBlocker.isExternalRedirectBlocked(u, initialGameHost)) {
                                return true
                            }
                            return false
                        }

                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                            if (isDisposed.get()) return null
                            val u = request?.url?.toString().orEmpty()
                            if (offlineRecord != null) {
                                OmniBeatGameDownloadManager.interceptOfflineRequest(offlineRecord, u)?.let { return it }
                                if (!u.startsWith("data:", true) && !u.startsWith("blob:", true)) {
                                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                }
                            } else if (u.startsWith("http://", true) || u.startsWith("https://", true)) {
                                val s = latestSettings
                                if (s.antivirusEnabled) {
                                    OmniBeatGameAntivirusEngine.inspectNetworkRequest(
                                        gameTitle = game.displayTitle(isEn),
                                        url = u,
                                        isMainFrame = request?.isForMainFrame == true,
                                        strict = s.antivirusStrictMode,
                                        isEn = isEn
                                    )?.let { blockedResp ->
                                        postUi {
                                            shieldToast = if (isEn) "Antivirus blocked malicious file/script!" else "אנטי-וירוס חסם קובץ או סקריפט זדוני!"
                                        }
                                        return blockedResp
                                    }
                                }
                                OmniBeatGameAdBlocker.interceptAdOrSdk(
                                    url = u,
                                    adBlockerEnabled = s.adBlockerEnabled,
                                    skipPrerollSdk = s.skipPrerollSdk
                                )?.let { return it }
                                if (!isOnlineFast(ctx)) {
                                    if (request?.isForMainFrame == true) {
                                        postUi {
                                            isLoading = false
                                            streamOfflineError = true
                                        }
                                    }
                                    return WebResourceResponse("text/plain", "utf-8", 503, "Offline", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                                }
                            }
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?
                        ) {
                            super.onReceivedError(view, request, error)
                            if (offlineRecord == null && request?.isForMainFrame == true) {
                                postUi {
                                    isLoading = false
                                    streamOfflineError = true
                                }
                            }
                        }

                        private fun injectPerformanceBooster(view: WebView?) {
                            if (view == null || isDisposed.get()) return
                            val s = latestSettings
                            runCatching {
                                view.evaluateJavascript(
                                    OmniBeatGamePerformanceBooster.buildBoostJs(s.performanceMode, s.showFpsOverlay),
                                    null
                                )
                            }
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            super.onPageStarted(view, url, favicon)
                            postUi { isLoading = true }
                            injectPerformanceBooster(view)
                        }

                        override fun onPageCommitVisible(view: WebView?, url: String?) {
                            super.onPageCommitVisible(view, url)
                            injectPerformanceBooster(view)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            postUi { isLoading = false }
                            if (isDisposed.get()) return
                            injectPerformanceBooster(view)
                            injectSafeAreaCssVars(view)
                            if (offlineRecord == null) {
                                val s = latestSettings
                                if (s.adBlockerEnabled) {
                                    runCatching { view?.evaluateJavascript(OmniBeatGameAdBlocker.IN_PAGE_GUARD_JS, null) }
                                }
                                if (s.antivirusEnabled) {
                                    runCatching {
                                        view?.evaluateJavascript(
                                            OmniBeatGameAntivirusEngine.buildRuntimeSandboxJs(s.antivirusStrictMode),
                                            null
                                        )
                                    }
                                }
                            }
                        }
                    }

                    tag = "$launchUrl#$reloadNonce"
                    if (offlineRecord == null) {
                        if (OmniBeatGamesNetwork.isOnline(ctx)) {
                            loadUrl(launchUrl)
                        } else {
                            isLoading = false
                            streamOfflineError = true
                        }
                    } else {
                        loadUrl(launchUrl)
                    }
                    webViewRef = this
                }
            },
            update = { wv ->
                val key = "$launchUrl#$reloadNonce"
                if (wv.tag != key) {
                    wv.tag = key
                    if (offlineRecord == null) {
                        if (OmniBeatGamesNetwork.isOnline(context)) {
                            streamOfflineError = false
                            isLoading = true
                            wv.loadUrl(launchUrl)
                        } else {
                            isLoading = false
                            streamOfflineError = true
                        }
                    } else {
                        streamOfflineError = false
                        isLoading = true
                        wv.loadUrl(launchUrl)
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        ) }

        if (rendererCrashed) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF080C14))
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Rounded.VerifiedUser, null, tint = Color(0xFFFFB74D), modifier = Modifier.size(48.dp))
                    Text(
                        text = if (isEn) "Game Engine Restarted Safely" else "מנוע המשחק אותחל בבטחה",
                        color = Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 18.sp
                    )
                    Text(
                        text = if (isEn) "This game used too much graphics memory. The app stayed protected — tap Reload to continue."
                        else "המשחק צרך זיכרון גרפי חריג. האפליקציה נשארה מוגנת ולא קרסה — לחץ טען מחדש כדי להמשיך.",
                        color = SpotifySubtle,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 19.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                rendererCrashed = false
                                isLoading = true
                                reloadNonce++
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(if (isEn) "Reload" else "טען מחדש", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { exitCleanly() },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
                        ) {
                            Text(if (isEn) "Back" else "חזור", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (isLoading && !streamOfflineError && !rendererCrashed) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xEE080C14)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = accent, strokeWidth = 3.dp)
                    Text(
                        text = game.displayTitle(isEn),
                        color = Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 17.sp
                    )
                    Text(
                        text = if (offlineRecord != null) {
                            if (isEn) "Launching offline..." else "מפעיל באופליין..."
                        } else {
                            if (isEn) "Loading game..." else "טוען משחק..."
                        },
                        color = accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (streamOfflineError) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF080C14))
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Rounded.WifiOff, null, tint = Color(0xFFFFB74D), modifier = Modifier.size(48.dp))
                    Text(
                        text = if (isEn) "No Internet Connection" else "אין חיבור לאינטרנט",
                        color = Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 19.sp
                    )
                    Text(
                        text = if (isThirdPartyExternal) {
                            if (isEn) "This external cloud game is available for online streaming only. Connect to the internet to play."
                            else "משחק חיצוני זה זמין בהזרמה אונליין בלבד. התחבר לאינטרנט כדי לשחק."
                        } else {
                            if (isEn) "This streamed game has not been downloaded for offline play. Connect to the internet or download it from the Games menu."
                            else "משחק זה מופעל בהזרמה ולא הורד למכשיר. התחבר לאינטרנט או הורד אותו לאופליין מתפריט המשחקים."
                        },
                        color = SpotifySubtle,
                        fontSize = 13.5.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 19.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                if (OmniBeatGamesNetwork.isOnline(context)) {
                                    streamOfflineError = false
                                    reloadNonce++
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(if (isEn) "Retry" else "נסה שוב", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { exitCleanly() },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
                        ) {
                            Text(if (isEn) "Back" else "חזור", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Ultra-discreet collapsible edge pull-tab (sits in empty mid-edge space, NEVER blocks HUD or cuts screen!)
        if (!streamOfflineError) {
            Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 0.dp)
                    .clip(RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp))
                    .background(Color(0x990A0F1C))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp))
                    .padding(vertical = 4.dp, horizontal = if (controlsExpanded) 6.dp else 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (controlsExpanded) {
                    IconButton(onClick = { exitCleanly() }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.ArrowBack, "Exit", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = {
                            controlsExpanded = false
                            if (offlineRecord == null && !OmniBeatGamesNetwork.isOnline(context)) {
                                streamOfflineError = true
                            } else {
                                streamOfflineError = false
                                reloadNonce++
                            }
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, "Reload", tint = accent, modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = {
                            orientationPref = when (orientationPref) {
                                GameOrientationPref.PORTRAIT -> GameOrientationPref.LANDSCAPE
                                GameOrientationPref.LANDSCAPE -> GameOrientationPref.AUTO
                                GameOrientationPref.AUTO -> GameOrientationPref.PORTRAIT
                            }
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.ScreenRotation, "Rotate", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = {
                            val nextMode = secSettings.performanceMode.next()
                            onCyclePerformanceMode()
                            controlsExpanded = false
                            shieldToast = if (isEn) {
                                "FPS Mode: ${nextMode.label(true)} — reloading..."
                            } else {
                                "מצב ביצועים: ${nextMode.label(false)} — טוען מחדש..."
                            }
                            reloadNonce++
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = "FPS Boost Mode",
                            tint = when (secSettings.performanceMode) {
                                GamePerformanceMode.MAX_FPS -> Color(0xFF34D399)
                                GamePerformanceMode.BALANCED_BOOST -> accent
                                GamePerformanceMode.NATIVE_QUALITY -> Color.White
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (offlineRecord == null) {
                        IconButton(
                            onClick = {
                                val willEnable = !secSettings.adBlockerEnabled
                                onToggleAdBlocker()
                                controlsExpanded = false
                                shieldToast = if (willEnable) {
                                    if (isEn) "AdBlocker ON — reloading..." else "חוסם פרסומות הופעל — טוען מחדש..."
                                } else {
                                    if (isEn) "AdBlocker OFF — reloading..." else "חוסם פרסומות כובה — טוען מחדש..."
                                }
                                reloadNonce++
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (secSettings.adBlockerEnabled) Icons.Rounded.VerifiedUser else Icons.Rounded.LockOpen,
                                contentDescription = "Toggle AdBlocker",
                                tint = if (secSettings.adBlockerEnabled) Color(0xFF34D399) else Color(0xFFFFB74D),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .size(width = 22.dp, height = 36.dp)
                        .clickable { controlsExpanded = !controlsExpanded },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (controlsExpanded) Icons.Rounded.Close else Icons.Rounded.MoreVert,
                        contentDescription = "Controls",
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = shieldToast != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 12.dp, start = 16.dp, end = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xEB151B2B))
                    .border(1.dp, Color(0xFF34D399), RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Icon(Icons.Rounded.VerifiedUser, null, tint = Color(0xFF34D399), modifier = Modifier.size(16.dp))
                Text(
                    text = shieldToast.orEmpty(),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (secSettings.showFpsOverlay && liveFps > 0 && !streamOfflineError && !rendererCrashed) {
            val fpsColor = when {
                liveFps >= 50 -> Color(0xFF34D399)
                liveFps >= 30 -> Color(0xFFFFB74D)
                else -> Color(0xFFFF5252)
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 8.dp, end = 10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xAA080C14))
                    .border(1.dp, fpsColor.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "$liveFps FPS",
                    color = fpsColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black
                )
            }
        }
    }
}

// =====================================================================
// 3. SELF-CONTAINED FULLSCREEN HOST (True Edge-to-Edge OEM-Safe Dialog!)
// =====================================================================
private fun applyTrueFullscreenDialogWindow(
    win: android.view.Window?,
    hostView: View?,
    hideSystemBars: Boolean
) {
    if (win == null) return
    runCatching {
        win.setDimAmount(0f)
        win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        win.setBackgroundDrawable(ColorDrawable(android.graphics.Color.parseColor("#080C14")))
        win.addFlags(
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        )
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            win.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        } else {
            win.clearFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        }

        @Suppress("DEPRECATION")
        run {
            win.statusBarColor = android.graphics.Color.TRANSPARENT
            win.navigationBarColor = android.graphics.Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            win.isStatusBarContrastEnforced = false
            win.isNavigationBarContrastEnforced = false
        }

        val lp = WindowManager.LayoutParams().apply { copyFrom(win.attributes) }
        lp.width = WindowManager.LayoutParams.MATCH_PARENT
        lp.height = WindowManager.LayoutParams.MATCH_PARENT
        lp.gravity = Gravity.FILL
        lp.x = 0
        lp.y = 0
        lp.horizontalMargin = 0f
        lp.verticalMargin = 0f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            lp.fitInsetsTypes = 0
            lp.fitInsetsSides = 0
            lp.setFitInsetsIgnoringVisibility(true)
        }
        runCatching {
            val disp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                win.context.display
            } else {
                @Suppress("DEPRECATION") win.windowManager.defaultDisplay
            }
            if (hideSystemBars && disp != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val bestMode = disp.supportedModes.maxByOrNull { it.refreshRate }
                    if (bestMode != null && bestMode.refreshRate >= 60f) {
                        lp.preferredDisplayModeId = bestMode.modeId
                        lp.preferredRefreshRate = bestMode.refreshRate
                    }
                } else {
                    lp.preferredRefreshRate = disp.refreshRate
                }
            } else {
                lp.preferredRefreshRate = 0f
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    lp.preferredDisplayModeId = 0
                }
            }
        }
        win.attributes = lp
        win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        // Strip any hidden padding injected by OEM Dialog wrappers (MIUI / HyperOS / OneUI)
        var parentView = hostView?.parent
        while (parentView is View) {
            parentView.fitsSystemWindows = false
            parentView.setPadding(0, 0, 0, 0)
            parentView = parentView.parent
        }
        win.decorView.fitsSystemWindows = false
        win.decorView.setPadding(0, 0, 0, 0)
        win.findViewById<View>(android.R.id.content)?.apply {
            fitsSystemWindows = false
            setPadding(0, 0, 0, 0)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            win.setDecorFitsSystemWindows(false)
            win.insetsController?.let { ic ->
                if (hideSystemBars) {
                    ic.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    ic.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else {
                    ic.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    ic.setSystemBarsAppearance(
                        0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                    )
                }
            }
            // Safety net for OEM ROMs that still clip Dialog height above the bottom nav bar:
            win.decorView.post {
                runCatching {
                    if (!win.decorView.isAttachedToWindow) return@runCatching
                    val maxBounds = win.windowManager.maximumWindowMetrics.bounds
                    if (win.decorView.height in 1 until maxBounds.height() ||
                        win.decorView.width in 1 until maxBounds.width()
                    ) {
                        win.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
                        win.setLayout(maxBounds.width(), maxBounds.height())
                        win.decorView.requestLayout()
                    }
                }
            }
        } else {
            @Suppress("DEPRECATION")
            win.decorView.systemUiVisibility = if (hideSystemBars) {
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            } else {
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            }
        }
        win.decorView.requestLayout()
    }
}

@Composable
private fun rememberSafeSystemBarFallbackPadding(activity: Activity?): Pair<Dp, Dp> {
    val dialogView = LocalView.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    var fallback by remember { mutableStateOf(0.dp to 0.dp) }

    fun recompute() {
        runCatching {
            val dlgInsets = dialogView.rootWindowInsets
            val actInsets = activity?.window?.decorView?.rootWindowInsets

            val dlgTopPx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                dlgInsets?.getInsets(WindowInsets.Type.statusBars())?.top ?: 0
            } else {
                @Suppress("DEPRECATION") (dlgInsets?.systemWindowInsetTop ?: 0)
            }
            val dlgBotPx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                dlgInsets?.getInsets(WindowInsets.Type.navigationBars())?.bottom ?: 0
            } else {
                @Suppress("DEPRECATION") (dlgInsets?.systemWindowInsetBottom ?: 0)
            }

            val actTopPx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                actInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top ?: 0
            } else {
                @Suppress("DEPRECATION") (actInsets?.stableInsetTop ?: 0)
            }
            val actBotPx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                actInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())?.bottom ?: 0
            } else {
                @Suppress("DEPRECATION") (actInsets?.stableInsetBottom ?: 0)
            }

            val topFb = if (dlgTopPx == 0 && actTopPx > 0) with(density) { actTopPx.toDp() } else 0.dp
            val botFb = if (dlgBotPx == 0 && actBotPx > 0) with(density) { actBotPx.toDp() } else 0.dp
            if (fallback.first != topFb || fallback.second != botFb) {
                fallback = topFb to botFb
            }
        }
    }

    DisposableEffect(dialogView, activity, density, config.orientation, config.screenHeightDp) {
        recompute()
        dialogView.post { recompute() }
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> recompute() }
        dialogView.addOnLayoutChangeListener(listener)
        onDispose {
            dialogView.removeOnLayoutChangeListener(listener)
        }
    }
    return fallback
}

@Composable
fun OmniBeatGamesHubHost(
    vm: AppViewModel,
    state: UiState,
    hostTag: String = "search"
) {
    val showGamesHub by OmniBeatGamesBridge.showGamesHub.collectAsState()
    if (!showGamesHub) return

    Dialog(
        onDismissRequest = { OmniBeatGamesBridge.close() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        val view = LocalView.current
        val config = LocalConfiguration.current
        val dialogWindow = (view.parent as? DialogWindowProvider)?.window
        var isImmersiveGame by remember { mutableStateOf(false) }

        LaunchedEffect(dialogWindow, isImmersiveGame, config.orientation) {
            applyTrueFullscreenDialogWindow(dialogWindow, view, hideSystemBars = isImmersiveGame)
        }

        DisposableEffect(dialogWindow, view, isImmersiveGame, config.orientation, config.screenWidthDp, config.screenHeightDp) {
            applyTrueFullscreenDialogWindow(dialogWindow, view, hideSystemBars = isImmersiveGame)
            val decor = dialogWindow?.decorView
            val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && dialogWindow != null && decor != null && decor.isAttachedToWindow) {
                    runCatching {
                        val maxBounds = dialogWindow.windowManager.maximumWindowMetrics.bounds
                        if (decor.height in 1 until maxBounds.height() || decor.width in 1 until maxBounds.width()) {
                            dialogWindow.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
                            dialogWindow.setLayout(maxBounds.width(), maxBounds.height())
                        }
                    }
                }
            }
            decor?.addOnLayoutChangeListener(listener)
            onDispose {
                decor?.removeOnLayoutChangeListener(listener)
            }
        }

        OmniBeatGamesHubScreen(
            isEn = state.strings.isEn,
            onBack = { OmniBeatGamesBridge.close() },
            onPauseMusicIfPlaying = {
                if (state.isPlaying) {
                    runCatching { vm.stopAndClearPlayback() }
                }
            },
            onImmersiveModeChanged = { immersive ->
                isImmersiveGame = immersive
            }
        )
    }
}

private class OmniBeatGameJsBridge(
    private val appContext: Context,
    private val hostWebView: WebView,
    private val gameId: String,
    private val gameTitle: String = "",
    private val isEn: Boolean = false,
    private val onThreatReported: (String) -> Unit = {},
    private val onFpsReported: (Int) -> Unit = {},
    private val onCloseRequested: () -> Unit
) {
    @JavascriptInterface
    fun reportFps(fps: Int) {
        val safe = fps.coerceIn(0, 240)
        hostWebView.post { onFpsReported(safe) }
    }
    @JavascriptInterface
    fun reportThreat(category: String, detail: String) {
        val catHe = when (category.uppercase()) {
            "FILE_INJECTION" -> "חסימת הזרקת/הורדת קובץ מהמשחק"
            "BLOB_DROPPER" -> "חסימת הזרקת קובץ Blob זדוני"
            "SERVICE_WORKER_BLOCKED" -> "חסימת התקנת Service Worker זדוני"
            "CLIPBOARD_HIJACK" -> "חסימת ניסיון חטיפת לוח (Clipboard)"
            "CRYPTOMINER" -> "חסימת כורה קריפטו בדפדפן"
            "CLICKJACK_IFRAME" -> "חסימת שכבת Clickjacking שקופה"
            else -> "חסימת פעולה חשודה ($category)"
        }
        val catEn = when (category.uppercase()) {
            "FILE_INJECTION" -> "File injection/download blocked"
            "BLOB_DROPPER" -> "Malicious Blob dropper blocked"
            "SERVICE_WORKER_BLOCKED" -> "Rogue Service Worker blocked"
            "CLIPBOARD_HIJACK" -> "Clipboard hijack blocked"
            "CRYPTOMINER" -> "Browser cryptominer neutralized"
            "CLICKJACK_IFRAME" -> "Hidden clickjack overlay removed"
            else -> "Suspicious action blocked ($category)"
        }
        OmniBeatGameAntivirusEngine.logThreat(
            gameTitle = gameTitle.ifBlank { gameId },
            categoryHe = catHe,
            categoryEn = catEn,
            detail = detail,
            isEn = isEn
        )
        val msg = if (isEn) "Shield: $catEn" else "אנטי-וירוס: $catHe"
        hostWebView.post { onThreatReported(msg) }
    }
    @JavascriptInterface
    fun saveBestScore(score: Int) {
        OmniBeatGamesStore.recordBestScore(appContext, gameId, score)
    }

    @JavascriptInterface
    fun vibrate(durationMs: Double) {
        val rawMs = durationMs.toLong().coerceIn(8L, 260L)
        val vibratedDirect = triggerDirectVibratorIfPermitted(rawMs)
        if (!vibratedDirect) {
            triggerViewHapticFallback(rawMs)
        }
    }

    @JavascriptInterface
    fun closeGame() {
        hostWebView.post { onCloseRequested() }
    }

    private fun triggerDirectVibratorIfPermitted(rawMs: Long): Boolean {
        val hasPerm = appContext.checkSelfPermission(Manifest.permission.VIBRATE) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return false
        return runCatching {
            val vib: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return@runCatching false

            if (!vib.hasVibrator()) return@runCatching false

            // Boost very short game ticks slightly so linear/ERM phone motors produce a crisp feel
            val ms = rawMs.coerceAtLeast(18L)
            val amp = when {
                rawMs >= 32L -> 255
                rawMs >= 20L -> 220
                else -> 180
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_TOUCH)
                    .build()
                vib.vibrate(VibrationEffect.createOneShot(ms, amp), attrs)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(ms, amp))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(ms)
            }
            true
        }.getOrDefault(false)
    }

    // Zero-permission fallback: works even if AndroidManifest.xml does not declare VIBRATE!
    private fun triggerViewHapticFallback(rawMs: Long) {
        hostWebView.post {
            runCatching {
                hostWebView.isHapticFeedbackEnabled = true
                val constant = when {
                    rawMs >= 28L -> HapticFeedbackConstants.LONG_PRESS
                    rawMs >= 16L && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> HapticFeedbackConstants.CONTEXT_CLICK
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP -> HapticFeedbackConstants.CLOCK_TICK
                    else -> HapticFeedbackConstants.VIRTUAL_KEY
                }
                @Suppress("DEPRECATION")
                val flags = HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING or
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
                hostWebView.performHapticFeedback(constant, flags)
            }
        }
    }
}
