package com.sonify.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.view.Surface
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.util.LruCache
import android.webkit.CookieManager
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

// =====================================================================
// OMNIBEAT MOVIES — DATA MODELS, BRIDGE, SOURCES, SUBTITLES & DOWNLOADS
// =====================================================================

object OmniBeatMoviesBridge {
    private val _showMoviesHub = MutableStateFlow(false)
    val showMoviesHub: StateFlow<Boolean> = _showMoviesHub.asStateFlow()

    fun open() {
        _showMoviesHub.value = true
    }

    fun close() {
        _showMoviesHub.value = false
    }
}

// =====================================================================
// OMNIBEAT STREAMING SECURITY & ANTI-TRACKING FIREWALL
// Hardens WebViews, blocks malware droppers/APKs/trackers/cryptominers,
// enforces SSRF protection, and validates binary video magic bytes!
// =====================================================================
object OmniBeatSecurityGuard {

    private val secureRandom = SecureRandom()
    @Volatile private var serviceWorkerFirewallInstalled = false

    private val _blockedEventsCount = MutableStateFlow(0)
    val blockedEventsCount: StateFlow<Int> = _blockedEventsCount.asStateFlow()

    fun recordBlocked() {
        _blockedEventsCount.update { it + 1 }
    }

    fun resetSessionStats() {
        _blockedEventsCount.value = 0
    }

    fun generateSecureToken(prefix: String = "t"): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        val sb = StringBuilder(prefix.length + 33)
        sb.append(prefix).append('_')
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4])
            sb.append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }

    private val DANGEROUS_EXTENSIONS = listOf(
        ".apk", ".apks", ".xapk", ".aab", ".dex", ".odex", ".vdex", ".jar",
        ".so", ".elf", ".exe", ".msi", ".msp", ".bat", ".cmd", ".com", ".scr",
        ".pif", ".vbs", ".vbe", ".ps1", ".sh", ".bash", ".dmg", ".pkg", ".deb",
        ".rpm", ".crx", ".xpi", ".hta", ".lnk", ".dll", ".sys", ".zip", ".rar", ".7z"
    )

    private val DANGEROUS_URL_TOKENS = listOf(
        "apk-download", "download-apk", "install-apk", "virus-detected",
        "cleaner-apk", "flash-update", "chrome-update", "android-update",
        "system-warning", "security-alert", "update-player.apk", "codec-setup",
        "vpn-required", "install-extension"
    )

    private val DANGEROUS_MIME_TOKENS = listOf(
        "vnd.android.package-archive", "x-msdownload", "x-dosexec", "x-executable",
        "x-sh", "x-shellscript", "x-bat", "java-archive", "x-mach-binary",
        "x-elf", "x-sharedlib", "application/zip", "x-rar-compressed",
        "x-7z-compressed", "x-debian-package", "x-msi"
    )

    private val TRACKER_AD_MINER_HOSTS = listOf(
        // Ad & popunder networks
        "doubleclick.net", "googlesyndication", "adservice.google", "adnxs.com",
        "popads", "popcash", "popunder", "propellerads", "exoclick", "exosrv",
        "exdynsrv", "magsrv", "juicyads", "adsterra", "hilltopads", "onclickperformance",
        "onclkds", "onclickalgo", "clickadu", "clickaine", "galaksion", "monetag",
        "acscdn.com", "trafficjunky", "trafficstars", "trafficforce", "traffichunt",
        "mgid.com", "taboola.com", "outbrain.com", "revcontent", "criteo.com",
        "pubmatic.com", "rubiconproject", "syndication.realsrv", "realsrv.com",
        "tsyndicate.com", "a-ads.com", "adskeeper", "adserver", "adspyglass",
        "admaven", "ad-maven", "dtscout", "pushground", "richpush", "evadav",
        "zeropark", "bidvertiser", "bebi.com", "undertone", "smartadserver",
        "openx.net", "casalemedia", "sharethrough", "spotxchange", "springserve",
        "adform.net", "adsrvr.org", "adroll.com", "bidswitch.net", "indexww.com",
        "lijit.com", "sovrn.com", "33across.com", "triplelift.com", "teads.tv",
        "alwingulla", "highperformanceformat", "profitablegate", "effectivegatecpm",
        "bidgear", "mellowads", "coinzilla", "bitmedia.io", "cointraffic",
        // Gambling / adult / redirect spam
        "bet365", "1xbet", "mostbet", "betano", "stake.com", "roobet", "parimatch",
        "melbet", "linebet", "plugrush", "chaturbate", "stripchat", "bongacams",
        "livejasmin", "camsoda", "xhamster", "pornhub",
        // Trackers, analytics, session replay & device fingerprinting
        "googletagmanager", "google-analytics", "analytics.google", "histats.com",
        "mc.yandex.ru", "yandex.ru/metrika", "clarity.ms", "hotjar.com", "amung.us",
        "whos.amung", "fullstory.com", "mouseflow.com", "smartlook.com", "logrocket.com",
        "mixpanel.com", "amplitude.com", "segment.io", "segment.com", "heap.io",
        "heapanalytics", "kissmetrics", "matomo.", "piwik.", "statcounter.com",
        "connect.facebook.net", "fbevents", "facebook.com/tr", "tiktok.com/i18n/pixel",
        "snapchat.com/scevent", "bat.bing.com", "scorecardresearch", "quantserve",
        "comscore.com", "bluekai.com", "demdex.net", "krxd.net", "rlcdn.com",
        "tapad.com", "doubleverify", "moatads.com", "fingerprintjs", "fpjs.io",
        "fpcdn.io", "openfpcdn", "appsflyer.com", "adjust.com", "branch.io",
        "kochava.com", "sentry.io", "bugsnag.com", "newrelic.com", "nr-data.net",
        "datadoghq.com", "sharethis.com", "addthis.com",
        // Push notification spam & chat spyware
        "onesignal.com", "pushwoosh", "gravitec.net", "izooto.com", "webpushr",
        "pushnami", "sendpulse", "notix.io", "tidio.co", "tawk.to", "crisp.chat",
        "jivosite.com", "intercom.io", "smartsupp.com",
        // Video ad servers (VAST / VPAID / IMA / pre-roll / mid-roll)
        "imasdk.googleapis.com", "pubads.g.doubleclick.net", "pagead2.googlesyndication.com",
        "ads.stickyadstv.com", "vid.springserve.com", "ads.exosrv.com", "a.magsrv.com",
        "a.realsrv.com", "a.pemsrv.com", "pemsrv.com", "s.pemsrv.com", "a.exdynsrv.com",
        "syndication.exdynsrv.com", "adtng.com", "oclasrv.com", "onclickmax", "onclickrev",
        "onclickads", "popmyads", "directrev", "rtmark.net", "pushame.com", "pushprofit",
        "voluum.com", "zeroredirect", "acint.net", "kadam.net", "clksite.com",
        "liveadexchanger", "mybestclick", "deloton.com", "ero-advertising", "trafficfactory",
        "doublepimp", "bncloudfl", "servebom", "vebadu", "zpush",
        // Anti-adblock scripts, anti-debugger & browser cryptominers
        "blockadblock", "fuckadblock", "detectadblock", "adblock-detector", "adblockdetect",
        "disable-devtool", "devtool-detect", "coinhive", "coin-hive", "cryptoloot",
        "crypto-loot", "jsecoin", "minero.cc", "webminepool", "monerominer",
        "authedmine", "deepminer", "coinimp", "mineralt", "browsermine"
    )

    private val TRACKER_PATH_PATTERNS = listOf(
        "/g/collect", "/j/collect", "/r/collect", "/fbevents.js", "/gtag/js",
        "/gtm.js", "/analytics.js", "/fingerprint.js", "/fp.min.js",
        "/sw.js", "/service-worker.js", "/serviceworker.js", "/push-sw.js",
        "/popunder.js", "/pop.js", "/ads.js", "/adframe.js", "/show_ads.js",
        "/vast.xml", "/vpaid.js", "/preroll.xml", "/clickunder.js",
        "/blockadblock.js", "/fuckadblock.js", "/adblock.js"
    )

    private val ANTI_ADBLOCK_OR_DEVTOOL_TOKENS = listOf(
        "disable-devtool", "devtool-detect", "blockadblock", "fuckadblock",
        "detectadblock", "adblock-detector", "adblockdetect", "/adblock.js", "/ads.js"
    )

    fun isAntiAdblockOrDevtoolUrl(url: String): Boolean {
        val low = url.trim().lowercase()
        return ANTI_ADBLOCK_OR_DEVTOOL_TOKENS.any { low.contains(it) }
    }

    fun isDangerousPayloadUrl(url: String): Boolean {
        val clean = url.trim()
        if (clean.isBlank()) return false
        val low = clean.lowercase()
        val pathNoQuery = low.substringBefore('?').substringBefore('#')
        if (DANGEROUS_EXTENSIONS.any { pathNoQuery.endsWith(it) }) return true
        if (DANGEROUS_URL_TOKENS.any { low.contains(it) }) return true
        return false
    }

    fun isDangerousMimeType(mime: String): Boolean {
        val low = mime.lowercase().trim()
        if (low.isBlank()) return false
        return DANGEROUS_MIME_TOKENS.any { low.contains(it) }
    }

    fun isBlockedTrackerOrAdUrl(url: String): Boolean {
        val clean = url.trim()
        if (clean.isBlank()) return false
        val low = clean.lowercase()
        if (isDangerousPayloadUrl(low)) return true
        if (TRACKER_AD_MINER_HOSTS.any { low.contains(it) }) return true
        val pathNoQuery = low.substringBefore('?').substringBefore('#')
        if (TRACKER_PATH_PATTERNS.any { pathNoQuery.endsWith(it) || low.contains("$it?") }) return true
        return false
    }

    fun isSafePublicHttpUrl(url: String): Boolean {
        val clean = url.trim()
        if (clean.length !in 10..6144) return false
        if (clean.any { it == '\r' || it == '\n' || it == '\u0000' }) return false
        if (!clean.startsWith("http://", true) && !clean.startsWith("https://", true)) return false
        if (isDangerousPayloadUrl(clean)) return false
        val parsed = runCatching { Uri.parse(clean) }.getOrNull() ?: return false
        val host = parsed.host.orEmpty().trim().lowercase().trim('[', ']')
        if (host.isBlank() || !host.contains('.')) return false
        if (isPrivateOrLoopbackHost(host)) return false
        return true
    }

    fun isPrivateOrLoopbackHost(rawHost: String): Boolean {
        val h = rawHost.trim().lowercase().trim('[', ']')
        if (h.isBlank()) return true
        if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") || h.endsWith(".internal")) return true
        if (h == "::1" || h == "::" || h.startsWith("fe80:") || h.startsWith("fc") || h.startsWith("fd") ||
            h.startsWith("::ffff:127.") || h.startsWith("::ffff:10.") || h.startsWith("::ffff:192.168.")
        ) {
            return true
        }
        val ipv4 = h.split('.')
        if (ipv4.size == 4 && ipv4.all { part -> part.toIntOrNull()?.let { it in 0..255 } == true }) {
            val a = ipv4[0].toInt()
            val b = ipv4[1].toInt()
            if (a == 0 || a == 10 || a == 127) return true
            if (a == 169 && b == 254) return true
            if (a == 192 && b == 168) return true
            if (a == 172 && b in 16..31) return true
            if (a == 100 && b in 64..127) return true
        }
        return false
    }

    fun hasDangerousMagicBytes(bytes: ByteArray, length: Int = bytes.size): Boolean {
        val n = minOf(bytes.size, length)
        if (n < 2) return false
        // ZIP / APK / XAPK / JAR
        if (n >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            ((bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()) ||
                (bytes[2] == 0x05.toByte() && bytes[3] == 0x06.toByte()) ||
                (bytes[2] == 0x07.toByte() && bytes[3] == 0x08.toByte()))
        ) return true
        // ELF binary (.so / Linux/Android executable)
        if (n >= 4 && bytes[0] == 0x7F.toByte() && bytes[1] == 'E'.code.toByte() &&
            bytes[2] == 'L'.code.toByte() && bytes[3] == 'F'.code.toByte()
        ) return true
        // Android DEX / ODEX bytecode
        if (n >= 4 && bytes[0] == 'd'.code.toByte() && bytes[1] == 'e'.code.toByte() &&
            (bytes[2] == 'x'.code.toByte() || bytes[2] == 'y'.code.toByte()) && bytes[3] == 0x0A.toByte()
        ) return true
        // Windows PE / EXE / DLL
        if (bytes[0] == 'M'.code.toByte() && bytes[1] == 'Z'.code.toByte()) return true
        // Unix / Android shell script (#!)
        if (bytes[0] == '#'.code.toByte() && bytes[1] == '!'.code.toByte()) return true
        // Java class / Mach-O fat binary
        if (n >= 4 && bytes[0] == 0xCA.toByte() && bytes[1] == 0xFE.toByte() &&
            bytes[2] == 0xBA.toByte() && bytes[3] == 0xBE.toByte()
        ) return true
        // RAR / 7z archives
        if (n >= 4 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'a'.code.toByte() &&
            bytes[2] == 'r'.code.toByte() && bytes[3] == '!'.code.toByte()
        ) return true
        if (n >= 4 && bytes[0] == 0x37.toByte() && bytes[1] == 0x7A.toByte() &&
            bytes[2] == 0xBC.toByte() && bytes[3] == 0xAF.toByte()
        ) return true
        // GZIP stream masquerading as video
        if (bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()) return true
        return false
    }

    fun hasValidVideoMagicBytes(bytes: ByteArray, length: Int = bytes.size): Boolean {
        val n = minOf(bytes.size, length)
        if (n < 12) return false
        if (hasDangerousMagicBytes(bytes, n)) return false
        // MP4 / MOV / M4V / fMP4 ISO-BMFF box at offset 4
        val box4 = String(bytes, 4, 4, Charsets.ISO_8859_1)
        if (box4 == "ftyp" || box4 == "moov" || box4 == "mdat" || box4 == "moof" ||
            box4 == "styp" || box4 == "wide" || box4 == "free"
        ) return true
        // Matroska / WebM EBML header
        if (bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte() &&
            bytes[2] == 0xDF.toByte() && bytes[3] == 0xA3.toByte()
        ) return true
        // OGG / FLV / AVI(RIFF)
        val head4 = String(bytes, 0, 4, Charsets.ISO_8859_1)
        if (head4 == "OggS" || head4 == "RIFF" || head4.startsWith("FLV")) return true
        // MPEG-PS
        if (bytes[0] == 0x00.toByte() && bytes[1] == 0x00.toByte() && bytes[2] == 0x01.toByte() &&
            (bytes[3] == 0xBA.toByte() || bytes[3] == 0xB3.toByte())
        ) return true
        // MPEG-TS sync packets (0x47 spaced by 188 bytes)
        if (n >= 377) {
            val maxOff = minOf(2048, n - 377)
            for (off in 0..maxOff) {
                if (bytes[off] == 0x47.toByte() && bytes[off + 188] == 0x47.toByte() && bytes[off + 376] == 0x47.toByte()) {
                    return true
                }
            }
        }
        return false
    }

    fun verifyDownloadedVideoFileSafe(file: File): Boolean {
        if (!file.exists() || file.length() < 8_192L) return false
        return runCatching {
            val buf = ByteArray(4096)
            val read = FileInputStream(file).use { it.read(buf) }
            if (read < 12) return@runCatching false
            if (hasDangerousMagicBytes(buf, read)) return@runCatching false
            hasValidVideoMagicBytes(buf, read)
        }.getOrDefault(false)
    }

    fun isSafeTelegramExternalUrl(url: String): Boolean {
        val clean = url.trim()
        if (clean.length !in 8..512) return false
        val low = clean.lowercase()
        return low.startsWith("https://t.me/") ||
            low.startsWith("https://telegram.me/") ||
            low.startsWith("https://telegram.dog/") ||
            low.startsWith("tg://resolve?") ||
            low.startsWith("tg://msg?")
    }

    fun isSafeExportExtension(ext: String): Boolean {
        return ext.lowercase().trim() in setOf("mp4", "ts", "webm", "mkv", "srt")
    }

    fun installGlobalServiceWorkerFirewall() {
        if (serviceWorkerFirewallInstalled) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            synchronized(this) {
                if (serviceWorkerFirewallInstalled) return
                runCatching {
                    ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() {
                        override fun shouldInterceptRequest(request: WebResourceRequest?): WebResourceResponse? {
                            val u = request?.url?.toString().orEmpty()
                            if (u.isBlank() || isBlockedTrackerOrAdUrl(u) || !isSafePublicHttpUrl(u)) {
                                recordBlocked()
                                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                            }
                            return super.shouldInterceptRequest(request)
                        }
                    })
                    serviceWorkerFirewallInstalled = true
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    fun hardenWebView(
        webView: WebView,
        allowFirstPartyCookies: Boolean = true,
        allowThirdPartyCookies: Boolean = false,
        strictHttpsOnly: Boolean = false
    ) {
        installGlobalServiceWorkerFirewall()
        runCatching {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(allowFirstPartyCookies)
            cm.setAcceptThirdPartyCookies(webView, allowThirdPartyCookies)
        }
        webView.settings.apply {
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            setGeolocationEnabled(false)
            databaseEnabled = false
            saveFormData = false
            cacheMode = WebSettings.LOAD_NO_CACHE
            mixedContentMode = if (strictHttpsOnly) {
                WebSettings.MIXED_CONTENT_NEVER_ALLOW
            } else {
                WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = true
            }
        }
    }

    fun purgeEphemeralWebViewTraces(webView: WebView?, wipeAllCookies: Boolean = false) {
        runCatching {
            webView?.clearCache(true)
            webView?.clearHistory()
            webView?.clearFormData()
        }
        runCatching {
            WebStorage.getInstance().deleteAllData()
        }
        if (wipeAllCookies) {
            runCatching {
                val cm = CookieManager.getInstance()
                cm.removeAllCookies(null)
                cm.flush()
            }
        }
    }
}

data class MovieSourceSite(
    val id: String,
    val name: String,
    val baseUrl: String,
    val languageTag: String = "HE",
    val isBuiltIn: Boolean = true
)

data class MovieItem(
    val id: String,
    val title: String,
    val originalTitle: String = "",
    val pageUrl: String,
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val year: String = "",
    val rating: String = "",
    val quality: String = "HD",
    val durationLabel: String = "",
    val synopsis: String = "",
    val genres: List<String> = emptyList(),
    val sourceId: String = "dooplay_milly",
    val isSeries: Boolean = false
)

data class MovieServerOption(
    val id: String,
    val label: String,
    val quality: String = "HD",
    val langLabel: String = "עברית",
    val postId: String = "",
    val nume: String = "1",
    val mediaType: String = "movie",
    val embedUrl: String = "",
    val directStreamUrl: String = "",
    val isHeadlessPageExtractor: Boolean = false
)

data class MovieDetailData(
    val movie: MovieItem,
    val synopsis: String = "",
    val durationLabel: String = "",
    val cast: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val servers: List<MovieServerOption> = emptyList(),
    val relatedMovies: List<MovieItem> = emptyList(),
    val detectedSubtitles: List<MovieSubtitleTrack> = emptyList(),
    val requiresSourceLogin: Boolean = false,
    val imdbId: String = "",
    val tmdbId: String = "",
    val originalTitle: String = "",
    val isFallbackWebPageOnly: Boolean = false,
    val seasonNumber: Int = 0,
    val episodeNumber: Int = 0,
    val filteredServersCount: Int = 0
)

enum class CatalogSortMode(val labelHe: String, val labelEn: String) {
    DEFAULT("מומלץ", "Recommended"),
    TOP_RATED("דירוג גבוה", "Top Rated"),
    NEWEST("הכי חדש", "Newest"),
    TITLE_AZ("א-ת", "A-Z");
    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

data class CatalogFilterState(
    val sortMode: CatalogSortMode = CatalogSortMode.DEFAULT,
    val minRating: Double = 0.0,
    val minYear: Int = 0,
    val hdOnly: Boolean = false
) {
    val hasActiveFilters: Boolean
        get() = sortMode != CatalogSortMode.DEFAULT || minRating > 0.0 || minYear > 0 || hdOnly
}

object OmniBeatCatalogFilterEngine {
    private val JUNK_PAGE_SLUGS = listOf(
        "/wp-login", "/login", "/register", "/signup", "/my-account", "/account",
        "/contact", "/dmca", "/privacy", "/terms", "/about", "/faq", "/requests"
    )

    fun isJunkCatalogItem(item: MovieItem): Boolean {
        val title = item.title.trim()
        val urlLow = item.pageUrl.trim().lowercase()
        if (title.length < 2 || urlLow.isBlank()) return true
        if (JUNK_PAGE_SLUGS.any { urlLow.contains(it) }) return true
        val tLow = title.lowercase()
        if (tLow == "home" || tLow == "login" || tLow == "register" || tLow == "התחברות" || tLow == "הרשמה") return true
        return false
    }

    fun applyFiltersAndSort(items: List<MovieItem>, filter: CatalogFilterState): List<MovieItem> {
        val cleaned = items.filterNot { isJunkCatalogItem(it) }
        val filtered = cleaned.filter { item ->
            if (filter.minRating > 0.0) {
                val r = item.rating.replace(",", ".").toDoubleOrNull() ?: 0.0
                if (r < filter.minRating) return@filter false
            }
            if (filter.minYear > 0) {
                val y = item.year.take(4).toIntOrNull() ?: 0
                if (y < filter.minYear) return@filter false
            }
            if (filter.hdOnly) {
                val q = item.quality.uppercase()
                val isCam = q.contains("CAM") || q.contains("TS") || q.contains("HDTS") || q.contains("SCR")
                if (isCam) return@filter false
            }
            true
        }
        return when (filter.sortMode) {
            CatalogSortMode.DEFAULT -> filtered
            CatalogSortMode.TOP_RATED -> filtered.sortedWith(
                compareByDescending<MovieItem> { it.rating.replace(",", ".").toDoubleOrNull() ?: -1.0 }
                    .thenByDescending { it.year.take(4).toIntOrNull() ?: 0 }
            )
            CatalogSortMode.NEWEST -> filtered.sortedWith(
                compareByDescending<MovieItem> { it.year.take(4).toIntOrNull() ?: 0 }
                    .thenByDescending { it.rating.replace(",", ".").toDoubleOrNull() ?: -1.0 }
            )
            CatalogSortMode.TITLE_AZ -> filtered.sortedBy { it.title.lowercase() }
        }
    }

    private val SEARCH_BOILERPLATE_TOKENS = setOf(
        "the", "a", "an", "of", "in", "on", "to", "and", "or", "for", "at", "by", "vs",
        "סרט", "סרטים", "סדרה", "סדרות", "לצפייה", "ישירה", "מתורגם", "בעברית", "בחינם",
        "movies", "movie", "series", "season", "episode", "hd", "4k", "full", "online", "watch",
        "את", "של", "על", "עם", "אל", "מן", "לא", "גם"
    )

    private fun normalizeSearchText(raw: String): String {
        return raw
            .replace(Regex("""[\u0591-\u05C7]"""), "")
            .replace('׳', '\'')
            .replace('״', '"')
            .replace('’', '\'')
            .replace('‘', '\'')
            .replace('–', '-')
            .replace('—', '-')
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .lowercase()
    }

    private fun decodedSlugText(pageUrl: String): String {
        val rawPath = runCatching { Uri.parse(pageUrl).path.orEmpty() }.getOrDefault("")
        if (rawPath.isBlank()) return ""
        val decoded = runCatching { java.net.URLDecoder.decode(rawPath, "UTF-8") }.getOrDefault(rawPath)
        val cleaned = decoded
            .replace("/movies/", " ", true)
            .replace("/tvshows/", " ", true)
            .replace("/series/", " ", true)
            .replace("/sdarot/", " ", true)
            .replace("לצפייה-ישירה", " ")
            .replace("מתורגם-לעברית", " ")
            .replace('-', ' ')
            .replace('_', ' ')
        return normalizeSearchText(cleaned)
    }

    private fun computeSingleQueryTitleScore(
        rawQuery: String,
        rawTitle: String,
        rawOrigTitle: String,
        normTitle: String,
        normOrig: String,
        normSlug: String,
        rawSynopsis: String
    ): Int {
        val cleanQ = rawQuery.trim()
        val normQ = normalizeSearchText(cleanQ)
        if (normQ.length < 2) return 0

        var score = 0
        when {
            normTitle == normQ || (normOrig.isNotBlank() && normOrig == normQ) -> score = 220
            normTitle.startsWith(normQ) || (normOrig.isNotBlank() && normOrig.startsWith(normQ)) -> score = 160
            DooPlayGenreResolver.containsWholeWord(rawTitle, cleanQ) ||
                (rawOrigTitle.isNotBlank() && DooPlayGenreResolver.containsWholeWord(rawOrigTitle, cleanQ)) -> score = 135
            normQ.length >= 3 && (normTitle.contains(normQ) || (normOrig.isNotBlank() && normOrig.contains(normQ))) -> score = 95
            normQ.length >= 3 && normSlug.contains(normQ) -> score = 75
        }

        val allTokens = normQ.split(" ").filter { it.length >= 2 }
        val meaningful = allTokens.filterNot { it in SEARCH_BOILERPLATE_TOKENS }.ifEmpty { allTokens }
        if (meaningful.isNotEmpty()) {
            var tokenHits = 0
            for (tok in meaningful) {
                val wholeHit = DooPlayGenreResolver.containsWholeWord(rawTitle, tok) ||
                    (rawOrigTitle.isNotBlank() && DooPlayGenreResolver.containsWholeWord(rawOrigTitle, tok)) ||
                    DooPlayGenreResolver.containsWholeWord(normSlug, tok)
                val subHit = tok.length >= 3 && (
                    normTitle.contains(tok) ||
                        (normOrig.isNotBlank() && normOrig.contains(tok)) ||
                        normSlug.contains(tok)
                    )
                if (wholeHit || subHit) tokenHits++
            }
            if (meaningful.size == 1) {
                if (tokenHits == 1 && score < 70) score = 70
            } else {
                val ratio = (tokenHits * 100) / meaningful.size
                if (ratio >= 50) {
                    val tokScore = 55 + ((ratio * 65) / 100)
                    if (tokScore > score) score = tokScore
                }
            }
        }

        // Synopsis whole-word phrase fallback ONLY when title/slug didn't match
        if (score == 0 && normQ.length >= 4 && normQ !in SEARCH_BOILERPLATE_TOKENS && rawSynopsis.isNotBlank()) {
            if (DooPlayGenreResolver.containsWholeWord(rawSynopsis, cleanQ)) {
                score = 26
            }
        }
        return score
    }

    fun rankAndFilterSearchResults(
        items: List<MovieItem>,
        query: String,
        isSeriesSearch: Boolean,
        alternateQueries: List<String> = emptyList(),
        strictFilter: Boolean = !isSeriesSearch
    ): List<MovieItem> {
        val cleanQ = query.trim()
        val deduped = items
            .filterNot { isJunkCatalogItem(it) }
            .distinctBy { it.pageUrl.trimEnd('/').lowercase() }
        if (cleanQ.isBlank()) return deduped

        val queryList = (listOf(cleanQ) + alternateQueries)
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinctBy { it.lowercase() }

        val scored = mutableListOf<Pair<MovieItem, Int>>()
        val fallbackUnmatched = mutableListOf<Pair<MovieItem, Int>>()
        for (item in deduped) {
            val uLow = item.pageUrl.lowercase()
            val looksSeriesUrl = uLow.contains("/tvshows/") || uLow.contains("/series/") || uLow.contains("/sdarot")
            val looksMovieUrl = uLow.contains("/movies/") && !looksSeriesUrl

            // Strictly filter out obvious wrong media type (movies during series search & vice versa)
            if (isSeriesSearch && looksMovieUrl && !item.isSeries) continue
            if (!isSeriesSearch && (item.isSeries || looksSeriesUrl)) continue

            val normTitle = normalizeSearchText(item.title)
            val normOrig = normalizeSearchText(item.originalTitle)
            val normSlug = decodedSlugText(item.pageUrl)

            var bestTitleScore = 0
            for (qCand in queryList) {
                val s = computeSingleQueryTitleScore(
                    rawQuery = qCand,
                    rawTitle = item.title,
                    rawOrigTitle = item.originalTitle,
                    normTitle = normTitle,
                    normOrig = normOrig,
                    normSlug = normSlug,
                    rawSynopsis = item.synopsis
                )
                if (s > bestTitleScore) bestTitleScore = s
            }

            val ratingBoost = ((item.rating.replace(",", ".").toDoubleOrNull() ?: 0.0) * 1.2).toInt()
            if (bestTitleScore <= 0) {
                if (!strictFilter) fallbackUnmatched.add(item to ratingBoost)
                continue
            }

            var totalScore = bestTitleScore + ratingBoost
            if (!item.sourceId.startsWith("global_")) totalScore += 18
            if (isSeriesSearch && (item.isSeries || looksSeriesUrl)) totalScore += 12
            if (!isSeriesSearch && looksMovieUrl) totalScore += 10
            scored.add(item to totalScore)
        }

        if (scored.isNotEmpty() || strictFilter) {
            return scored.sortedByDescending { it.second }.map { it.first }
        }
        return fallbackUnmatched.sortedByDescending { it.second }.map { it.first }
    }
}

data class MovieSubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

data class MovieSubtitleTrack(
    val id: String,
    val label: String,
    val language: String = "he",
    val url: String = "",
    val cues: List<MovieSubtitleCue> = emptyList(),
    val isFromSource: Boolean = true
)

data class MovieContinueEntry(
    val movie: MovieItem,
    val positionSec: Long,
    val durationSec: Long,
    val serverIndex: Int = 0,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = if (durationSec > 10L) (positionSec.toFloat() / durationSec.toFloat()).coerceIn(0f, 1f) else 0f
}

data class DownloadedMovieRecord(
    val movie: MovieItem,
    val videoFilePath: String,
    val publicVideoUri: String = "",
    val subtitleFilePath: String = "",
    val publicSubtitleUri: String = "",
    val subtitleLabel: String = "",
    val includesSubtitles: Boolean = false,
    val hasEmbeddedSubtitles: Boolean = false,
    val hasHardcodedSubtitles: Boolean = false,
    val sizeBytes: Long = 0L,
    val downloadedAtMs: Long = System.currentTimeMillis()
) {
    val sizeMbLabel: String
        get() = if (sizeBytes > 0L) "%.1f MB".format(sizeBytes / (1024.0 * 1024.0)) else ""
}

data class MovieDownloadProgress(
    val movieId: String,
    val title: String,
    val progressPct: Int = 0,
    val statusLabel: String = "",
    val includesSubtitles: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L
)

data class CapturedStreamCandidate(
    val url: String,
    val referer: String = "",
    val headers: Map<String, String> = emptyMap(),
    val score: Int = 50,
    val capturedAtMs: Long = System.currentTimeMillis()
)

data class DetectedMovieMedia(
    val streamUrl: String,
    val referer: String = "",
    val headers: Map<String, String> = emptyMap(),
    val subtitleUrls: List<String> = emptyList(),
    val capturedAtMs: Long = System.currentTimeMillis()
)

data class MovieSubtitleStylePrefs(
    val enabled: Boolean = true,
    val fontSizeSp: Float = 18f,
    val textColorArgb: Long = 0xFFFFFFFFL,
    val bgAlpha: Float = 0.58f,
    val bottomPaddingDp: Float = 32f,
    val syncOffsetMs: Long = 0L
)

enum class CinemaLightingPreset(
    val labelHe: String,
    val labelEn: String,
    val warmth: Float,
    val extraDim: Float,
    val contrast: Float,
    val saturation: Float,
    val targetBrightness: Float
) {
    STANDARD("רגיל", "Standard", 0f, 0f, 1.0f, 1.0f, -1f),
    NIGHT_WARM("לילה חמים", "Night Warm", 0.44f, 0.20f, 0.96f, 0.92f, 0.24f),
    AMOLED_DARK("חדר חשוך", "Dark Room", 0.24f, 0.45f, 1.06f, 0.96f, 0.14f),
    CINEMA_VIVID("קולנוע חד", "Cinema Vivid", 0.06f, 0.04f, 1.18f, 1.22f, -1f),
    DAYLIGHT_BOOST("אור יום", "Daylight", 0f, 0f, 1.15f, 1.12f, 0.95f);

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

enum class HeadphoneDoubleTapAction(val labelHe: String, val labelEn: String) {
    SKIP_FORWARD("דילוג קדימה", "Skip Forward"),
    SKIP_30S("דילוג +30s", "Skip +30s"),
    SKIP_INTRO("דלג פתיח (+85s)", "Skip Intro (+85s)"),
    NEXT_SERVER("החלף שרת", "Next Server"),
    NONE("כבוי", "Off");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

enum class HeadphoneTripleTapAction(val labelHe: String, val labelEn: String) {
    SKIP_BACKWARD("חזרה אחורה", "Rewind"),
    REPLAY_15S("חזרה -15s", "Replay -15s"),
    TOGGLE_SUBTITLES("הפעל/כבה כתוביות", "Toggle Subtitles"),
    TOGGLE_MUTE("השתק / שמע", "Mute / Unmute"),
    NONE("כבוי", "Off");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

data class MovieSceneBookmark(
    val id: String,
    val positionSec: Long,
    val label: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

enum class CinemaOrientationMode(val labelHe: String, val labelEn: String) {
    LANDSCAPE("לרוחב", "Landscape"),
    PORTRAIT("לאורך", "Portrait"),
    AUTO_SENSOR("חיישן אוטומטי", "Auto Sensor");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
    fun next(): CinemaOrientationMode = values()[(ordinal + 1) % values().size]
}

data class CinemaDisplayPrefs(
    val preset: CinemaLightingPreset = CinemaLightingPreset.STANDARD,
    val autoNightSchedule: Boolean = false,
    val warmthIntensity: Float = 0f,
    val extraDimAlpha: Float = 0f,
    val contrast: Float = 1.0f,
    val saturation: Float = 1.0f,
    val playerBrightness: Float = -1f,
    val audioBoostPercent: Int = 100,
    val seekStepSec: Long = 10L,
    val skipIntroSec: Long = 85L,
    val defaultPlaybackSpeed: Float = 1.0f,
    val videoMirrorFlip: Boolean = false,
    val orientationMode: CinemaOrientationMode = CinemaOrientationMode.LANDSCAPE,
    val headphoneGesturesEnabled: Boolean = true,
    val pauseOnHeadphoneDisconnect: Boolean = true,
    val resumeOnHeadphoneReconnect: Boolean = false,
    val headphoneDoubleTapAction: HeadphoneDoubleTapAction = HeadphoneDoubleTapAction.SKIP_FORWARD,
    val headphoneTripleTapAction: HeadphoneTripleTapAction = HeadphoneTripleTapAction.SKIP_BACKWARD,
    val holdTo2xEnabled: Boolean = true,
    val horizontalSwipeSeekEnabled: Boolean = true,
    // Movie Data Saver Category — enabled by default for seamless, zero-compromise data savings
    val movieDataSaverEnabled: Boolean = true,
    val dataSaverSkipBgStreamProbing: Boolean = true,
    val dataSaverSmartPrefetch: Boolean = true,
    val dataSaverLiteServerScan: Boolean = true,
    val dataSaverOptimizePosters: Boolean = true,
    val dataSaverSmartQuality: Boolean = true,
    val dataSaverSmartWebCache: Boolean = true
) {
    val isBgProbingDisabled: Boolean
        get() = movieDataSaverEnabled && dataSaverSkipBgStreamProbing
    val isSmartPrefetchActive: Boolean
        get() = movieDataSaverEnabled && dataSaverSmartPrefetch
    val isLiteServerScanActive: Boolean
        get() = movieDataSaverEnabled && dataSaverLiteServerScan
    val isPosterOptimizationActive: Boolean
        get() = movieDataSaverEnabled && dataSaverOptimizePosters
    val isSmartQualityActive: Boolean
        get() = movieDataSaverEnabled && dataSaverSmartQuality
    val isSmartWebCacheActive: Boolean
        get() = movieDataSaverEnabled && dataSaverSmartWebCache

    val activeDataSaverOptionsCount: Int
        get() = if (!movieDataSaverEnabled) 0 else listOf(
            dataSaverSkipBgStreamProbing,
            dataSaverSmartPrefetch,
            dataSaverLiteServerScan,
            dataSaverOptimizePosters,
            dataSaverSmartWebCache,
            dataSaverSmartQuality
        ).count { it }

    val isNormalMovieNetworkMode: Boolean
        get() = activeDataSaverOptionsCount == 0

    fun withAllMovieDataSaverOff(): CinemaDisplayPrefs = copy(
        movieDataSaverEnabled = false,
        dataSaverSkipBgStreamProbing = false,
        dataSaverSmartPrefetch = false,
        dataSaverLiteServerScan = false,
        dataSaverOptimizePosters = false,
        dataSaverSmartWebCache = false,
        dataSaverSmartQuality = false
    )

    fun withAllMovieDataSaverOn(): CinemaDisplayPrefs = copy(
        movieDataSaverEnabled = true,
        dataSaverSkipBgStreamProbing = true,
        dataSaverSmartPrefetch = true,
        dataSaverLiteServerScan = true,
        dataSaverOptimizePosters = true,
        dataSaverSmartWebCache = true,
        dataSaverSmartQuality = true
    )
    fun isNightHoursNow(): Boolean {
        val hr = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return hr >= 21 || hr < 6
    }

    fun effectiveWarmth(): Float =
        if (autoNightSchedule && isNightHoursNow() && warmthIntensity < 0.34f && preset == CinemaLightingPreset.STANDARD) 0.38f
        else warmthIntensity.coerceIn(0f, 0.85f)

    fun effectiveExtraDim(): Float =
        if (autoNightSchedule && isNightHoursNow() && extraDimAlpha < 0.14f && preset == CinemaLightingPreset.STANDARD) 0.18f
        else extraDimAlpha.coerceIn(0f, 0.72f)

    fun hasActiveDisplayAdjustments(): Boolean =
        effectiveWarmth() > 0.01f ||
            effectiveExtraDim() > 0.01f ||
            kotlin.math.abs(contrast - 1.0f) > 0.02f ||
            kotlin.math.abs(saturation - 1.0f) > 0.02f ||
            playerBrightness >= 0f ||
            audioBoostPercent > 100 ||
            autoNightSchedule ||
            videoMirrorFlip
}

data class MovieGenreOption(
    val key: String,
    val labelHe: String,
    val labelEn: String,
    val slugCandidates: List<String>,
    val searchFallback: String
) {
    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

val OmniBeatMovieGenres: List<MovieGenreOption> = listOf(
    MovieGenreOption("all", "הכל", "All", emptyList(), ""),
    MovieGenreOption("action", "אקשן", "Action", listOf("פעולה", "אקשן", "action", "סרטי-פעולה", "סרטי-אקשן"), ""),
    MovieGenreOption("comedy", "קומדיה", "Comedy", listOf("קומדיה", "קומדיות", "comedy", "סרטי-קומדיה"), ""),
    MovieGenreOption("drama", "דרמה", "Drama", listOf("דרמה", "דרמות", "drama", "סרטי-דרמה"), ""),
    MovieGenreOption("scifi", "מדע בדיוני", "Sci-Fi", listOf("מדע-בדיוני", "מדע-בדיוני-ופנטזיה", "science-fiction", "sci-fi", "סרטי-מדע-בדיוני"), ""),
    MovieGenreOption("thriller", "מתח", "Thriller", listOf("מתח", "מסתורין", "מותחן", "thriller", "mystery", "סרטי-מתח"), ""),
    MovieGenreOption("horror", "אימה", "Horror", listOf("אימה", "horror", "סרטי-אימה"), ""),
    MovieGenreOption("animation", "אנימציה", "Animation", listOf("אנימציה", "מצוירים", "animation", "סרטי-אנימציה"), ""),
    MovieGenreOption("family", "משפחה", "Family", listOf("משפחה", "ילדים", "ילדים-ומשפחה", "family", "סרטי-משפחה"), ""),
    MovieGenreOption("crime", "פשע", "Crime", listOf("פשע", "crime", "סרטי-פשע"), ""),
    MovieGenreOption("adventure", "הרפתקאות", "Adventure", listOf("הרפתקאות", "adventure", "סרטי-הרפתקאות"), ""),
    MovieGenreOption("israeli", "ישראלי", "Israeli", listOf("ישראלי", "ישראליים", "סרטים-ישראלים", "סרטים-ישראליים", "israeli"), "")
)

// =====================================================================
// STRICT TAXONOMY & WHOLE-WORD MATCHING ENGINE (Shared by Movies & Series)
// Eliminates false-positive substring matches like "אימה" -> "אימהות"
// and discovers real WordPress / DooPlay genre archive URLs & REST IDs.
// =====================================================================
internal data class DiscoveredGenreTerm(
    val id: Int,
    val name: String,
    val slug: String,
    val link: String
)

internal object DooPlayGenreResolver {
    private val siteTermsCache = ConcurrentHashMap<String, List<DiscoveredGenreTerm>>()

    val GENRE_AND_MOOD_WORDS: Set<String> = setOf(
        "אימה", "קומדיה", "קומדיות", "אקשן", "פעולה", "מתח", "מותחן", "מסתורין",
        "דרמה", "דרמות", "פשע", "אנימציה", "אנימה", "מצויר", "מצוירים", "משפחה",
        "ילדים", "הרפתקאות", "הרפתקה", "ישראלי", "ישראלים", "ישראלית", "ישראליות",
        "מדע", "בדיוני", "מדב", "מד״ב", "פנטזיה", "רומנטי", "רומנטיקה", "אהבה",
        "מצחיק", "מצחיקה", "מפחיד", "מפחידה", "מקפיץ", "מרגש", "מרגשת", "עמוק",
        "עמוקה", "אפל", "אפלה", "לילה", "קליל", "קלילה", "זורם", "זורמת", "עצוב",
        "עצובה", "מלחמה", "סיטקום", "בינג", "בינג׳", "טוויסט", "טוויסטים", "אדרנלין",
        "horror", "comedy", "action", "thriller", "mystery", "drama", "crime",
        "animation", "anime", "family", "adventure", "israeli", "scifi", "sci-fi",
        "fantasy", "romance", "romantic", "scary", "creepy", "funny", "dark",
        "emotional", "chill", "light", "twist", "adrenaline", "binge", "sitcom"
    )

    private fun isHebrewWord(word: String): Boolean = word.any { it in '\u0590'..'\u05FF' }

    /**
     * Whole-word boundary match (Hebrew-prefix aware, STRICTLY suffix-blocked!).
     * Example: "אימה" matches "אימה", "האימה", "סרטי אימה", "באימה" —
     * and NEVER matches "האימהות הטובות" or "אימהות"!
     */
    fun containsWholeWord(text: String, keyword: String): Boolean {
        val cleanText = text.trim()
        val cleanKw = keyword.trim()
        if (cleanText.isBlank() || cleanKw.isBlank()) return false
        val escaped = Regex.escape(cleanKw)
        val pattern = if (isHebrewWord(cleanKw)) {
            Regex("""(?<![\p{L}\p{N}])(?:[הובלמכש])?$escaped(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
        } else {
            Regex("""(?<![\p{L}\p{N}])$escaped(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
        }
        return pattern.containsMatchIn(cleanText)
    }

    /**
     * Strict title verification so AI search resolution NEVER accepts an unrelated title
     * just because a short substring overlapped or search returned unrelated items.
     */
    fun isStrictTitleMatch(candidateTitle: String, candidateOriginalTitle: String, query: String): Boolean {
        val qClean = query.trim()
        if (qClean.length < 2) return false
        val qNorm = normKey(qClean)
        val tNorm = normKey(candidateTitle)
        val oNorm = normKey(candidateOriginalTitle)
        if (qNorm.isBlank()) return false

        // 1. Exact normalized match
        if (tNorm == qNorm || (oNorm.isNotBlank() && oNorm == qNorm)) return true

        // 2. Short queries (<= 3 chars, e.g. "It" / "זה") require strict whole-word equality, never substring
        if (qNorm.length <= 3) {
            return candidateTitle.trim().equals(qClean, ignoreCase = true) ||
                candidateOriginalTitle.trim().equals(qClean, ignoreCase = true)
        }

        // 3. Whole-word phrase containment (query inside title or title inside query) with length-ratio guard
        val tWordContains = containsWholeWord(candidateTitle, qClean)
        val oWordContains = candidateOriginalTitle.isNotBlank() && containsWholeWord(candidateOriginalTitle, qClean)
        if (tWordContains || oWordContains) {
            val matchedLen = if (tWordContains) tNorm.length else oNorm.length
            // Prevent a generic 4-char word matching a completely different 40-char title
            if (qNorm.length >= 6 || qNorm.length * 3 >= matchedLen) return true
        }

        // 4. Token-level whole-word overlap (>= 65% of query tokens matched as whole words)
        val qTokens = tokenize(qClean)
        if (qTokens.size >= 2) {
            val tHits = qTokens.count { tok -> containsWholeWord(candidateTitle, tok) }
            val oHits = if (candidateOriginalTitle.isNotBlank()) qTokens.count { tok -> containsWholeWord(candidateOriginalTitle, tok) } else 0
            val bestHits = maxOf(tHits, oHits)
            if (bestHits * 100 >= qTokens.size * 65) return true
        }
        return false
    }

    fun itemGenresMatch(item: MovieItem, genreKey: String): Boolean {
        if (genreKey.isBlank() || genreKey == "all" || item.genres.isEmpty()) return false
        val genreText = item.genres.joinToString(" | ")
        val keywords = aliasesForGenreKey(genreKey)
        return keywords.any { kw -> containsWholeWord(genreText, kw) }
    }

    fun aliasesForGenreKey(genreKey: String): List<String> = when (genreKey.lowercase()) {
        "action" -> listOf("action", "אקשן", "פעולה", "action-adventure", "פעולה והרפתקאות", "אקשן והרפתקאות")
        "comedy" -> listOf("comedy", "קומדיה", "קומדיות")
        "drama" -> listOf("drama", "דרמה", "דרמות")
        "scifi" -> listOf("science-fiction", "science fiction", "sci-fi", "sci-fi-fantasy", "מדע בדיוני", "מדע-בדיוני", "פנטזיה", "fantasy", "מדב")
        "thriller" -> listOf("thriller", "mystery", "מתח", "מותחן", "מסתורין", "מתח ומסתורין")
        "horror" -> listOf("horror", "אימה")
        "animation" -> listOf("animation", "אנימציה", "אנימה", "anime", "מצוירים")
        "family" -> listOf("family", "משפחה", "ילדים")
        "crime" -> listOf("crime", "פשע")
        "adventure" -> listOf("adventure", "הרפתקאות", "action-adventure")
        "israeli" -> listOf("israeli", "ישראלי", "ישראלים", "ישראליות", "ישראל")
        else -> listOf(genreKey)
    }

    fun discoverSiteGenreTerms(baseUrl: String): List<DiscoveredGenreTerm> {
        val base = baseUrl.trimEnd('/')
        siteTermsCache[base]?.let { return it }

        val collected = mutableListOf<DiscoveredGenreTerm>()

        // 1. WordPress REST taxonomy endpoints (DooPlay registers /wp-json/wp/v2/genres)
        val restEndpoints = listOf(
            "$base/wp-json/wp/v2/genres?per_page=100",
            "$base/wp-json/wp/v2/categories?per_page=100"
        )
        for (ep in restEndpoints) {
            val raw = DooPlayMoviesRepository.httpGet(ep, referer = "$base/") ?: continue
            val trimmed = raw.trim()
            if (!trimmed.startsWith("[")) continue
            runCatching {
                val arr = JSONArray(trimmed)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optInt("id", 0)
                    val count = o.optInt("count", 1)
                    if (count <= 0) continue
                    val name = DooPlayMoviesRepository.decodeHtml(o.optString("name")).trim()
                    val slug = decodeSlug(o.optString("slug").trim())
                    val link = DooPlayMoviesRepository.resolveUrl(o.optString("link").trim(), base)
                    if ((name.isNotBlank() || slug.isNotBlank()) && link.startsWith("http", true)) {
                        collected.add(DiscoveredGenreTerm(id = id, name = name, slug = slug, link = link))
                    }
                }
            }
        }

        // 2. Always also scrape real genre links from site navigation / sidebar HTML (handles sites with disabled/partial REST)
        if (collected.size < 5) {
            val pagesToScan = listOf("$base/", "$base/movies/", "$base/tv/", "$base/tvshows/")
            for (pageUrl in pagesToScan) {
                val html = DooPlayMoviesRepository.httpGet(pageUrl, referer = "$base/") ?: continue
                val linkRe = Regex(
                    """<a[^>]+href=["']([^"']*/(?:genre|genres|category|dt_genre)/([^/"'#?]+)/?[^"']*)["'][^>]*>([\s\S]*?)</a>""",
                    RegexOption.IGNORE_CASE
                )
                for (m in linkRe.findAll(html)) {
                    val absLink = DooPlayMoviesRepository.resolveUrl(DooPlayMoviesRepository.decodeHtml(m.groupValues[1]), base)
                    val slug = decodeSlug(m.groupValues[2])
                    val label = DooPlayMoviesRepository.decodeHtml(DooPlayMoviesRepository.stripTags(m.groupValues[3]))
                        .replace(Regex("""\s*\(\d+\)\s*$"""), "")
                        .replace(Regex("""\s+\d+\s*$"""), "")
                        .trim()
                    if (absLink.startsWith("http", true) && (label.isNotBlank() || slug.isNotBlank())) {
                        collected.add(DiscoveredGenreTerm(id = 0, name = label, slug = slug, link = absLink))
                    }
                }
                if (collected.size >= 6) break
            }
        }

        val deduped = collected.distinctBy { it.link.trimEnd('/').lowercase() }
        if (deduped.isNotEmpty()) {
            siteTermsCache[base] = deduped
        }
        return deduped
    }

    fun resolveMatchingTerms(baseUrl: String, genre: MovieGenreOption): List<DiscoveredGenreTerm> {
        if (genre.key == "all") return emptyList()
        val allTerms = discoverSiteGenreTerms(baseUrl)
        if (allTerms.isEmpty()) return emptyList()

        val targets = (genre.slugCandidates + listOf(genre.labelHe, genre.labelEn) + aliasesForGenreKey(genre.key))
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .distinct()

        return allTerms.mapNotNull { term ->
            val slugLow = term.slug.lowercase().trim()
            val nameLow = term.name.lowercase().trim()
            val slugWords = slugLow.replace('-', ' ').replace('_', ' ')
            var score = 0
            for (t in targets) {
                val tSpace = t.replace('-', ' ').replace('_', ' ')
                when {
                    slugLow == t || nameLow == t || slugWords == tSpace -> score = maxOf(score, 100)
                    containsWholeWord(nameLow, tSpace) || containsWholeWord(slugWords, tSpace) -> score = maxOf(score, 65)
                }
            }
            if (score > 0) term to score else null
        }.sortedByDescending { it.second }.map { it.first }
    }

    private fun decodeSlug(raw: String): String = runCatching {
        java.net.URLDecoder.decode(raw, "UTF-8")
    }.getOrDefault(raw)

    private fun tokenize(raw: String): List<String> = raw
        .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
        .split(Regex("\\s+"))
        .map { it.trim() }
        .filter { it.length >= 2 }

    private fun normKey(raw: String): String = raw.lowercase()
        .replace(Regex("""[^\p{L}\p{N}]"""), "")
        .trim()
}

// =====================================================================
// LIVE DETECTED STREAM CACHE (Shared between Cinema Player & Downloader)
// =====================================================================
object OmniBeatDetectedStreamCache {
    private val map = ConcurrentHashMap<String, DetectedMovieMedia>()
    private val candidatesMap = ConcurrentHashMap<String, MutableList<CapturedStreamCandidate>>()
    private val observedMap = ConcurrentHashMap<String, MutableList<CapturedStreamCandidate>>()
    private val verifiedManifestMap = ConcurrentHashMap<String, String>()

    private fun keyFor(pageUrl: String): String = pageUrl.trim().trimEnd('/').lowercase()

    private fun scoreStreamUrl(url: String): Int {
        val low = url.lowercase()
        val path = low.substringBefore("?").substringBefore("#")
        return when {
            low.contains("drive.usercontent.google.com/download") -> 98
            low.contains("googlevideo.com/videoplayback") -> 96
            low.contains("telesco.pe") || low.contains("cdn-telegram.org") -> 94
            path.endsWith(".mp4") || path.endsWith(".mkv") || path.endsWith(".webm") -> 92
            (path.endsWith(".m3u8") || low.contains(".m3u8?") || low.contains("m3u8-proxy")) &&
                (low.contains("master") || low.contains("index") || low.contains("playlist")) -> 91
            path.endsWith(".m3u8") || low.contains(".m3u8?") || low.contains("m3u8") -> 86
            low.contains("/pl/") || low.contains("master.txt") || low.contains("playlist.txt") ||
                low.contains("index.txt") || low.contains("/hls/") || low.contains("manifest") ||
                low.contains("/proxy?") || low.contains("/stream/") || low.contains("/file2/") -> 74
            else -> 55
        }
    }

    private fun isJunkUrl(url: String): Boolean {
        val low = url.lowercase()
        val pathNoQuery = low.substringBefore("?").substringBefore("#")
        val shortSegs = pathNoQuery.split('/').filter { it.length in 1..28 }
        val hardJunk = listOf(
            "trailer", "teaser", "preroll", "midroll", "doubleclick",
            "favicon", "analytics", "google-analytics", "beacon", "pixel", "metrics",
            "sprite", "storyboard", "trickplay", "thumbnails"
        )
        if (hardJunk.any { pathNoQuery.contains(it) }) return true
        val segJunk = listOf("preview", "sample", "promo", "banner", "thumb", "logo", "intro", "bumper")
        return shortSegs.any { seg -> segJunk.any { kw -> seg == kw || seg.startsWith("$kw.") || seg.startsWith("$kw-") || seg.endsWith("-$kw") } }
    }

    private fun normalizeHeaders(requestHeaders: Map<String, String>, referer: String): LinkedHashMap<String, String> {
        val normalizedHeaders = LinkedHashMap<String, String>()
        val skipKeys = setOf(
            "host", "content-length", "connection", "range", "accept-encoding",
            "if-none-match", "if-modified-since", "cache-control", "pragma",
            "upgrade-insecure-requests", "sec-fetch-site", "sec-fetch-mode", "sec-fetch-dest", "sec-fetch-user"
        )
        requestHeaders.forEach { (hk, hv) ->
            val kLow = hk.trim().lowercase()
            if (kLow.isNotBlank() && hv.isNotBlank() && kLow !in skipKeys && !kLow.startsWith("sec-ch-")) {
                normalizedHeaders[hk.trim()] = hv.trim()
            }
        }
        val effectiveReferer = referer.ifBlank {
            normalizedHeaders.keys.firstOrNull { it.equals("Referer", true) }?.let { normalizedHeaders[it] }.orEmpty()
        }
        if (effectiveReferer.isNotBlank() && normalizedHeaders.keys.none { it.equals("Referer", true) }) {
            normalizedHeaders["Referer"] = effectiveReferer
        }
        if (effectiveReferer.isNotBlank() && normalizedHeaders.keys.none { it.equals("Origin", true) }) {
            runCatching { Uri.parse(effectiveReferer) }.getOrNull()?.let { u ->
                if (!u.scheme.isNullOrBlank() && !u.authority.isNullOrBlank()) {
                    normalizedHeaders["Origin"] = "${u.scheme}://${u.authority}"
                }
            }
        }
        return normalizedHeaders
    }

    fun recordStream(
        pageUrl: String,
        streamUrl: String,
        referer: String,
        requestHeaders: Map<String, String> = emptyMap(),
        scoreBoost: Int = 0
    ) {
        val k = keyFor(pageUrl)
        val cleanStream = streamUrl.trim()
        if (k.isBlank() || cleanStream.isBlank()) return
        if (cleanStream.startsWith("http://127.0.0.1:", true) || cleanStream.startsWith("http://localhost:", true)) return
        if (isJunkUrl(cleanStream)) return

        val normalizedHeaders = normalizeHeaders(requestHeaders, referer)
        val effectiveReferer = normalizedHeaders.keys.firstOrNull { it.equals("Referer", true) }?.let { normalizedHeaders[it] }.orEmpty()
        val score = (scoreStreamUrl(cleanStream) + scoreBoost).coerceAtMost(120)
        val list = candidatesMap.getOrPut(k) { mutableListOf() }
        synchronized(list) {
            list.removeAll { it.url.equals(cleanStream, ignoreCase = true) }
            list.add(
                CapturedStreamCandidate(
                    url = cleanStream,
                    referer = effectiveReferer,
                    headers = normalizedHeaders,
                    score = score,
                    capturedAtMs = System.currentTimeMillis()
                )
            )
            list.sortWith(compareByDescending<CapturedStreamCandidate> { it.score }.thenByDescending { it.capturedAtMs })
            while (list.size > 20) list.removeAt(list.lastIndex)
        }

        val top = synchronized(list) { list.firstOrNull() }
        val existing = map[k]
        map[k] = DetectedMovieMedia(
            streamUrl = top?.url ?: cleanStream,
            referer = top?.referer?.ifBlank { existing?.referer ?: pageUrl } ?: effectiveReferer,
            headers = top?.headers ?: normalizedHeaders,
            subtitleUrls = existing?.subtitleUrls.orEmpty(),
            capturedAtMs = System.currentTimeMillis()
        )
    }

    fun recordVerifiedManifest(
        pageUrl: String,
        streamUrl: String,
        referer: String,
        headers: Map<String, String>,
        manifestText: String
    ) {
        val clean = streamUrl.trim()
        if (clean.isBlank()) return
        if (manifestText.contains("#EXTM3U", ignoreCase = true) && manifestText.length <= 768_000) {
            verifiedManifestMap[clean] = manifestText
            if (verifiedManifestMap.size > 20) {
                verifiedManifestMap.keys.firstOrNull()?.let { verifiedManifestMap.remove(it) }
            }
        }
        recordStream(pageUrl, clean, referer, headers, scoreBoost = 25)
    }

    fun getCachedManifest(streamUrl: String): String = verifiedManifestMap[streamUrl.trim()].orEmpty()

    fun recordObservedUrl(
        pageUrl: String,
        url: String,
        referer: String,
        requestHeaders: Map<String, String> = emptyMap()
    ) {
        val k = keyFor(pageUrl)
        val cleanUrl = url.trim()
        if (k.isBlank() || !cleanUrl.startsWith("http", true)) return
        if (cleanUrl.startsWith("http://127.0.0.1:", true) || cleanUrl.startsWith("http://localhost:", true)) return
        if (isJunkUrl(cleanUrl)) return

        val normalizedHeaders = normalizeHeaders(requestHeaders, referer)
        val effectiveReferer = normalizedHeaders.keys.firstOrNull { it.equals("Referer", true) }?.let { normalizedHeaders[it] }.orEmpty()
        val score = scoreStreamUrl(cleanUrl)
        val list = observedMap.getOrPut(k) { mutableListOf() }
        synchronized(list) {
            list.removeAll { it.url.equals(cleanUrl, ignoreCase = true) }
            list.add(
                0,
                CapturedStreamCandidate(
                    url = cleanUrl,
                    referer = effectiveReferer,
                    headers = normalizedHeaders,
                    score = score,
                    capturedAtMs = System.currentTimeMillis()
                )
            )
            while (list.size > 40) list.removeAt(list.lastIndex)
        }
    }

    fun getCandidates(pageUrl: String): List<CapturedStreamCandidate> {
        val list = candidatesMap[keyFor(pageUrl)] ?: return emptyList()
        return synchronized(list) { list.toList() }
    }

    fun getObservedCandidates(pageUrl: String): List<CapturedStreamCandidate> {
        val list = observedMap[keyFor(pageUrl)] ?: return emptyList()
        return synchronized(list) {
            list.sortedWith(compareByDescending<CapturedStreamCandidate> { it.score }.thenByDescending { it.capturedAtMs })
        }
    }

    fun recordSubtitle(pageUrl: String, subUrl: String) {
        val k = keyFor(pageUrl)
        val cleanSub = subUrl.trim()
        if (k.isBlank() || cleanSub.isBlank()) return
        if (MovieSubtitleParser.isThumbnailOrNonSubtitleUrl(cleanSub)) return
        val existing = map[k]
        val mergedSubs = ((existing?.subtitleUrls.orEmpty()) + cleanSub).distinct()
        map[k] = DetectedMovieMedia(
            streamUrl = existing?.streamUrl.orEmpty(),
            referer = existing?.referer ?: pageUrl,
            headers = existing?.headers.orEmpty(),
            subtitleUrls = mergedSubs,
            capturedAtMs = System.currentTimeMillis()
        )
    }

    private val capturedSubTracksMap = ConcurrentHashMap<String, MutableList<Pair<Boolean, MovieSubtitleTrack>>>()

    fun recordCapturedSubtitleTrack(
        pageUrl: String,
        track: MovieSubtitleTrack,
        isOnScreenShowing: Boolean = false
    ) {
        val k = keyFor(pageUrl)
        if (k.isBlank() || track.cues.isEmpty()) return
        val list = capturedSubTracksMap.getOrPut(k) { mutableListOf() }
        synchronized(list) {
            list.removeAll { (_, existing) ->
                (track.url.isNotBlank() && existing.url.equals(track.url, true)) ||
                    (existing.label.equals(track.label, true) && existing.language.equals(track.language, true))
            }
            if (isOnScreenShowing) {
                for (i in list.indices) {
                    if (list[i].first) list[i] = false to list[i].second
                }
                list.add(0, true to track)
            } else {
                list.add(false to track)
            }
            list.sortWith(compareByDescending<Pair<Boolean, MovieSubtitleTrack>> { it.first }.thenByDescending { it.second.cues.size })
            while (list.size > 10) list.removeAt(list.lastIndex)
        }
    }

    fun getCapturedSubtitleTracks(pageUrl: String): List<MovieSubtitleTrack> {
        val list = capturedSubTracksMap[keyFor(pageUrl)] ?: return emptyList()
        return synchronized(list) { list.map { it.second } }
    }

    fun getOnScreenSubtitleTrack(pageUrl: String): MovieSubtitleTrack? {
        val list = capturedSubTracksMap[keyFor(pageUrl)] ?: return null
        return synchronized(list) {
            list.firstOrNull { it.first }?.second ?: list.firstOrNull()?.second
        }
    }

    fun get(pageUrl: String): DetectedMovieMedia? = map[keyFor(pageUrl)]
}

// =====================================================================
// PURE-KOTLIN ISO-BMFF MP4 TIMED-TEXT (tx3g / mov_text) SUBTITLE MUXER & READER
// Losslessly embeds subtitles into a SINGLE standard .mp4 file with zero re-encoding
// and zero mdat byte-offset shifts (compatible with OmniBeat, VLC, MX Player, Kodi, etc.)
// =====================================================================
object OmniBeatMp4SubtitleMuxer {

    private data class Mp4BoxRef(
        val offset: Long,
        val size: Long,
        val headerSize: Int,
        val type: String
    )

    private fun readTopBoxes(raf: RandomAccessFile, start: Long, end: Long): List<Mp4BoxRef> {
        val out = mutableListOf<Mp4BoxRef>()
        var pos = start
        val hdr = ByteArray(16)
        while (pos + 8L <= end) {
            raf.seek(pos)
            val r = raf.read(hdr, 0, 8)
            if (r < 8) break
            var sz = u32(hdr, 0)
            val type = String(hdr, 4, 4, Charsets.ISO_8859_1)
            var hSize = 8
            if (sz == 1L) {
                if (pos + 16L > end) break
                raf.readFully(hdr, 8, 8)
                sz = i64(hdr, 8)
                hSize = 16
            } else if (sz == 0L) {
                sz = end - pos
            }
            if (sz < hSize || pos + sz > end) break
            out.add(Mp4BoxRef(pos, sz, hSize, type))
            pos += sz
        }
        return out
    }

    private fun readMemoryBoxes(data: ByteArray, start: Int = 0, end: Int = data.size): List<Mp4BoxRef> {
        val out = mutableListOf<Mp4BoxRef>()
        var pos = start
        while (pos + 8 <= end) {
            var sz = u32(data, pos)
            val type = String(data, pos + 4, 4, Charsets.ISO_8859_1)
            var hSize = 8
            if (sz == 1L) {
                if (pos + 16 > end) break
                sz = i64(data, pos + 8)
                hSize = 16
            } else if (sz == 0L) {
                sz = (end - pos).toLong()
            }
            if (sz < hSize || pos + sz > end.toLong()) break
            out.add(Mp4BoxRef(pos.toLong(), sz, hSize, type))
            pos += sz.toInt()
        }
        return out
    }

    private fun u16(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    private fun u32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFFL) shl 24) or
            ((b[off + 1].toLong() and 0xFFL) shl 16) or
            ((b[off + 2].toLong() and 0xFFL) shl 8) or
            (b[off + 3].toLong() and 0xFFL)

    private fun i64(b: ByteArray, off: Int): Long =
        (u32(b, off) shl 32) or u32(b, off + 4)

    private fun writeU16(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeU32(out: ByteArrayOutputStream, v: Long) {
        out.write(((v ushr 24) and 0xFFL).toInt())
        out.write(((v ushr 16) and 0xFFL).toInt())
        out.write(((v ushr 8) and 0xFFL).toInt())
        out.write((v and 0xFFL).toInt())
    }

    private fun writeU64(out: ByteArrayOutputStream, v: Long) {
        writeU32(out, (v ushr 32) and 0xFFFFFFFFL)
        writeU32(out, v and 0xFFFFFFFFL)
    }

    private fun makeBox(type: String, payload: ByteArray): ByteArray {
        val total = 8L + payload.size.toLong()
        val out = ByteArrayOutputStream(payload.size + 16)
        if (total <= 0xFFFFFFFFL) {
            writeU32(out, total)
            out.write(type.toByteArray(Charsets.ISO_8859_1), 0, 4)
        } else {
            writeU32(out, 1L)
            out.write(type.toByteArray(Charsets.ISO_8859_1), 0, 4)
            writeU64(out, 16L + payload.size.toLong())
        }
        out.write(payload)
        return out.toByteArray()
    }

    private fun packIso639(lang: String): Int {
        val low = lang.trim().lowercase()
        val code3 = when {
            low == "he" || low == "heb" || low == "iw" || low.startsWith("he-") || low.contains("hebrew") || low.contains("עברית") -> "heb"
            low == "en" || low == "eng" || low.startsWith("en-") || low.contains("english") -> "eng"
            low == "ar" || low == "ara" || low.startsWith("ar-") || low.contains("arab") -> "ara"
            low == "ru" || low == "rus" || low.startsWith("ru-") -> "rus"
            low == "es" || low == "spa" || low.startsWith("es-") -> "spa"
            low == "fr" || low == "fra" || low == "fre" || low.startsWith("fr-") -> "fra"
            low.length == 3 && low.all { it in 'a'..'z' } -> low
            else -> "und"
        }
        return (((code3[0].code - 0x60) and 0x1F) shl 10) or
            (((code3[1].code - 0x60) and 0x1F) shl 5) or
            ((code3[2].code - 0x60) and 0x1F)
    }

    private fun unpackIso639(packed: Int): String {
        val c1 = ((packed ushr 10) and 0x1F) + 0x60
        val c2 = ((packed ushr 5) and 0x1F) + 0x60
        val c3 = (packed and 0x1F) + 0x60
        if (c1 !in 'a'.code..'z'.code || c2 !in 'a'.code..'z'.code || c3 !in 'a'.code..'z'.code) return "und"
        return "${c1.toChar()}${c2.toChar()}${c3.toChar()}"
    }

    private fun normalizeCuesForTx3g(rawCues: List<MovieSubtitleCue>): List<MovieSubtitleCue> {
        val clean = rawCues
            .filter { it.endMs > it.startMs && it.text.isNotBlank() && !MovieSubtitleParser.isThumbnailSpriteCueText(it.text) }
            .map { it.copy(startMs = it.startMs.coerceAtLeast(0L), endMs = it.endMs.coerceAtLeast(it.startMs + 100L)) }
            .sortedBy { it.startMs }
        if (clean.isEmpty()) return emptyList()

        val merged = mutableListOf<MovieSubtitleCue>()
        for (cue in clean) {
            val prev = merged.lastOrNull()
            if (prev == null) {
                merged.add(cue)
            } else if (cue.startMs <= prev.startMs + 90L) {
                val combinedText = if (prev.text.contains(cue.text)) prev.text else "${prev.text}\n${cue.text}"
                merged[merged.lastIndex] = prev.copy(
                    endMs = maxOf(prev.endMs, cue.endMs),
                    text = combinedText
                )
            } else if (cue.startMs < prev.endMs) {
                merged[merged.lastIndex] = prev.copy(endMs = cue.startMs)
                if (cue.endMs > cue.startMs) merged.add(cue)
            } else {
                merged.add(cue)
            }
        }
        return merged.filter { it.endMs > it.startMs }
    }

    fun embedSubtitlesIntoMp4(
        inputMp4: File,
        outputMp4: File,
        cues: List<MovieSubtitleCue>,
        language: String = "he",
        trackLabel: String = "עברית"
    ): Boolean {
        if (!inputMp4.exists() || inputMp4.length() < 4_096L) return false
        val normCues = normalizeCuesForTx3g(cues)
        if (normCues.isEmpty()) return false

        return runCatching {
            RandomAccessFile(inputMp4, "r").use { raf ->
                val fileLen = raf.length()
                val topBoxes = readTopBoxes(raf, 0L, fileLen)
                val hasFtyp = topBoxes.any { it.type == "ftyp" }
                val moovRef = topBoxes.firstOrNull { it.type == "moov" } ?: return@use false
                if (!hasFtyp || moovRef.size > 32L * 1024L * 1024L) return@use false

                val moovPayloadLen = (moovRef.size - moovRef.headerSize).toInt()
                val moovPayload = ByteArray(moovPayloadLen)
                raf.seek(moovRef.offset + moovRef.headerSize)
                raf.readFully(moovPayload)

                val moovChildren = readMemoryBoxes(moovPayload)
                val mvhdRef = moovChildren.firstOrNull { it.type == "mvhd" } ?: return@use false
                val mvhdPayload = moovPayload.copyOfRange(
                    mvhdRef.offset.toInt() + mvhdRef.headerSize,
                    (mvhdRef.offset + mvhdRef.size).toInt()
                )
                if (mvhdPayload.size < 96) return@use false
                val mvhdVersion = mvhdPayload[0].toInt() and 0xFF
                val movieTimescale = if (mvhdVersion == 1) u32(mvhdPayload, 20) else u32(mvhdPayload, 12)
                val safeMovieTs = movieTimescale.coerceAtLeast(1L)
                var maxTrackId = u32(mvhdPayload, mvhdPayload.size - 4).toInt().coerceAtLeast(1)

                var videoWidth = 1280
                var videoHeight = 720
                for (child in moovChildren) {
                    if (child.type != "trak") continue
                    val tpStart = child.offset.toInt() + child.headerSize
                    val tpEnd = (child.offset + child.size).toInt()
                    val tChildren = readMemoryBoxes(moovPayload, tpStart, tpEnd)
                    val tkhd = tChildren.firstOrNull { it.type == "tkhd" } ?: continue
                    val tkStart = tkhd.offset.toInt() + tkhd.headerSize
                    val tkEnd = (tkhd.offset + tkhd.size).toInt()
                    val tkLen = tkEnd - tkStart
                    if (tkLen >= 84) {
                        val tkVer = moovPayload[tkStart].toInt() and 0xFF
                        val tid = u32(moovPayload, tkStart + if (tkVer == 1) 20 else 12).toInt()
                        if (tid >= maxTrackId) maxTrackId = tid + 1
                        val w = (u32(moovPayload, tkEnd - 8) ushr 16).toInt()
                        val h = (u32(moovPayload, tkEnd - 4) ushr 16).toInt()
                        if (w in 160..32000 && h in 120..32000) {
                            videoWidth = w
                            videoHeight = h
                        }
                    }
                }

                val subTrackId = maxTrackId.coerceAtLeast(2)
                val nextIdVal = (subTrackId + 1).toLong()
                mvhdPayload[mvhdPayload.size - 4] = ((nextIdVal ushr 24) and 0xFFL).toByte()
                mvhdPayload[mvhdPayload.size - 3] = ((nextIdVal ushr 16) and 0xFFL).toByte()
                mvhdPayload[mvhdPayload.size - 2] = ((nextIdVal ushr 8) and 0xFFL).toByte()
                mvhdPayload[mvhdPayload.size - 1] = (nextIdVal and 0xFFL).toByte()

                val subPayloadOut = ByteArrayOutputStream(normCues.size * 48)
                val sampleSizes = ArrayList<Int>(normCues.size * 2 + 2)
                val sampleDurations = ArrayList<Long>(normCues.size * 2 + 2)
                var cursorMs = 0L
                for (cue in normCues) {
                    if (cue.startMs > cursorMs) {
                        val gap = cue.startMs - cursorMs
                        subPayloadOut.write(0)
                        subPayloadOut.write(0)
                        sampleSizes.add(2)
                        sampleDurations.add(gap)
                        cursorMs = cue.startMs
                    }
                    var utf = cue.text.toByteArray(Charsets.UTF_8)
                    if (utf.size > 32_000) utf = utf.copyOf(32_000)
                    writeU16(subPayloadOut, utf.size)
                    subPayloadOut.write(utf)
                    sampleSizes.add(2 + utf.size)
                    val dur = (cue.endMs - cursorMs).coerceAtLeast(1L)
                    sampleDurations.add(dur)
                    cursorMs += dur
                }
                subPayloadOut.write(0)
                subPayloadOut.write(0)
                sampleSizes.add(2)
                sampleDurations.add(500L)
                val totalSubMs = cursorMs + 500L
                val subPayloadBytes = subPayloadOut.toByteArray()

                val moovIsLast = (moovRef.offset + moovRef.size == fileLen)
                var currentOutPos = 0L
                BufferedOutputStream(FileOutputStream(outputMp4), 256 * 1024).use { out ->
                    val copyBuf = ByteArray(256 * 1024)
                    for (b in topBoxes) {
                        if (b.type == "moov") {
                            if (!moovIsLast) {
                                if (b.size <= 0xFFFFFFFFL) {
                                    val freeHdr = ByteArrayOutputStream(8)
                                    writeU32(freeHdr, b.size)
                                    freeHdr.write("free".toByteArray(Charsets.ISO_8859_1))
                                    out.write(freeHdr.toByteArray())
                                    writeZeroPadding(out, b.size - 8L)
                                } else {
                                    val freeHdr = ByteArrayOutputStream(16)
                                    writeU32(freeHdr, 1L)
                                    freeHdr.write("free".toByteArray(Charsets.ISO_8859_1))
                                    writeU64(freeHdr, b.size)
                                    out.write(freeHdr.toByteArray())
                                    writeZeroPadding(out, b.size - 16L)
                                }
                                currentOutPos += b.size
                            }
                            continue
                        }
                        raf.seek(b.offset)
                        var remaining = b.size
                        while (remaining > 0L) {
                            val toRead = minOf(remaining, copyBuf.size.toLong()).toInt()
                            val n = raf.read(copyBuf, 0, toRead)
                            if (n <= 0) return@use false
                            out.write(copyBuf, 0, n)
                            remaining -= n.toLong()
                            currentOutPos += n.toLong()
                        }
                    }

                    val subMdatHeaderSize = if (8L + subPayloadBytes.size.toLong() <= 0xFFFFFFFFL) 8L else 16L
                    val subDataOffset = currentOutPos + subMdatHeaderSize
                    val subMdatBox = makeBox("mdat", subPayloadBytes)
                    out.write(subMdatBox)
                    currentOutPos += subMdatBox.size.toLong()

                    val subTrakBox = buildTx3gSubtitleTrak(
                        trackId = subTrackId,
                        movieTimescale = safeMovieTs,
                        totalSubMs = totalSubMs,
                        videoWidth = videoWidth,
                        videoHeight = videoHeight,
                        language = language,
                        trackLabel = trackLabel.ifBlank { if (language.startsWith("he", true)) "Hebrew" else "Subtitles" },
                        sampleSizes = sampleSizes,
                        sampleDurations = sampleDurations,
                        chunkOffset = subDataOffset
                    )

                    val newMoovInner = ByteArrayOutputStream(moovPayload.size + subTrakBox.size + 64)
                    for (child in moovChildren) {
                        if (child.type == "mvhd") {
                            newMoovInner.write(makeBox("mvhd", mvhdPayload))
                        } else {
                            newMoovInner.write(moovPayload, child.offset.toInt(), child.size.toInt())
                        }
                    }
                    newMoovInner.write(subTrakBox)
                    val newMoovBox = makeBox("moov", newMoovInner.toByteArray())
                    out.write(newMoovBox)
                    out.flush()
                }
                outputMp4.exists() && outputMp4.length() >= inputMp4.length()
            }
        }.getOrDefault(false)
    }

    private fun writeZeroPadding(out: OutputStream, count: Long) {
        val zeros = ByteArray(32 * 1024)
        var rem = count
        while (rem > 0L) {
            val chunk = minOf(rem, zeros.size.toLong()).toInt()
            out.write(zeros, 0, chunk)
            rem -= chunk.toLong()
        }
    }

    private fun buildTx3gSubtitleTrak(
        trackId: Int,
        movieTimescale: Long,
        totalSubMs: Long,
        videoWidth: Int,
        videoHeight: Int,
        language: String,
        trackLabel: String,
        sampleSizes: List<Int>,
        sampleDurations: List<Long>,
        chunkOffset: Long
    ): ByteArray {
        val durInMovieTs = ((totalSubMs * movieTimescale) / 1000L).coerceIn(1L, 0xFFFFFFFFL)

        val tkhdOut = ByteArrayOutputStream(84)
        writeU32(tkhdOut, 0x00000003L)
        writeU32(tkhdOut, 0L)
        writeU32(tkhdOut, 0L)
        writeU32(tkhdOut, trackId.toLong())
        writeU32(tkhdOut, 0L)
        writeU32(tkhdOut, durInMovieTs)
        writeU32(tkhdOut, 0L); writeU32(tkhdOut, 0L)
        writeU16(tkhdOut, 0xFFFF)
        writeU16(tkhdOut, 0)
        writeU16(tkhdOut, 0)
        writeU16(tkhdOut, 0)
        writeU32(tkhdOut, 0x00010000L); writeU32(tkhdOut, 0L); writeU32(tkhdOut, 0L)
        writeU32(tkhdOut, 0L); writeU32(tkhdOut, 0x00010000L); writeU32(tkhdOut, 0L)
        writeU32(tkhdOut, 0L); writeU32(tkhdOut, 0L); writeU32(tkhdOut, 0x40000000L)
        writeU32(tkhdOut, (videoWidth.toLong() and 0xFFFFL) shl 16)
        writeU32(tkhdOut, (videoHeight.toLong() and 0xFFFFL) shl 16)
        val tkhdBox = makeBox("tkhd", tkhdOut.toByteArray())

        val mdhdOut = ByteArrayOutputStream(24)
        writeU32(mdhdOut, 0L)
        writeU32(mdhdOut, 0L)
        writeU32(mdhdOut, 0L)
        writeU32(mdhdOut, 1000L)
        writeU32(mdhdOut, totalSubMs.coerceIn(1L, 0xFFFFFFFFL))
        writeU16(mdhdOut, packIso639(language))
        writeU16(mdhdOut, 0)
        val mdhdBox = makeBox("mdhd", mdhdOut.toByteArray())

        val hdlrOut = ByteArrayOutputStream(64)
        writeU32(hdlrOut, 0L)
        writeU32(hdlrOut, 0L)
        hdlrOut.write("sbtl".toByteArray(Charsets.ISO_8859_1))
        repeat(12) { hdlrOut.write(0) }
        val safeLabel = trackLabel.replace("\u0000", "").take(64).toByteArray(Charsets.UTF_8)
        hdlrOut.write(safeLabel)
        hdlrOut.write(0)
        val hdlrBox = makeBox("hdlr", hdlrOut.toByteArray())

        val nmhdBox = makeBox("nmhd", ByteArray(4))

        val urlBox = makeBox("url ", byteArrayOf(0, 0, 0, 1))
        val drefOut = ByteArrayOutputStream(24)
        writeU32(drefOut, 0L)
        writeU32(drefOut, 1L)
        drefOut.write(urlBox)
        val dinfBox = makeBox("dinf", makeBox("dref", drefOut.toByteArray()))

        val ftabOut = ByteArrayOutputStream(16)
        writeU16(ftabOut, 1)
        writeU16(ftabOut, 1)
        ftabOut.write(5)
        ftabOut.write("Serif".toByteArray(Charsets.ISO_8859_1))
        val ftabBox = makeBox("ftab", ftabOut.toByteArray())

        val tx3gOut = ByteArrayOutputStream(64)
        repeat(6) { tx3gOut.write(0) }
        writeU16(tx3gOut, 1)
        writeU32(tx3gOut, 0L)
        tx3gOut.write(1)
        tx3gOut.write(0xFF)
        tx3gOut.write(byteArrayOf(0x00, 0x00, 0x00, 0x80.toByte()))
        writeU16(tx3gOut, 0)
        writeU16(tx3gOut, 0)
        writeU16(tx3gOut, videoHeight.coerceIn(120, 32000))
        writeU16(tx3gOut, videoWidth.coerceIn(160, 32000))
        writeU16(tx3gOut, 0)
        writeU16(tx3gOut, 0)
        writeU16(tx3gOut, 1)
        tx3gOut.write(0)
        tx3gOut.write(18)
        tx3gOut.write(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()))
        tx3gOut.write(ftabBox)
        val tx3gBox = makeBox("tx3g", tx3gOut.toByteArray())

        val stsdOut = ByteArrayOutputStream(tx3gBox.size + 8)
        writeU32(stsdOut, 0L)
        writeU32(stsdOut, 1L)
        stsdOut.write(tx3gBox)
        val stsdBox = makeBox("stsd", stsdOut.toByteArray())

        val rle = ArrayList<Pair<Int, Long>>()
        for (d in sampleDurations) {
            val safeD = d.coerceIn(1L, 0xFFFFFFFFL)
            if (rle.isNotEmpty() && rle.last().second == safeD) {
                val last = rle.last()
                rle[rle.lastIndex] = (last.first + 1) to safeD
            } else {
                rle.add(1 to safeD)
            }
        }
        val sttsOut = ByteArrayOutputStream(8 + rle.size * 8)
        writeU32(sttsOut, 0L)
        writeU32(sttsOut, rle.size.toLong())
        for ((cnt, delta) in rle) {
            writeU32(sttsOut, cnt.toLong())
            writeU32(sttsOut, delta)
        }
        val sttsBox = makeBox("stts", sttsOut.toByteArray())

        val stscOut = ByteArrayOutputStream(20)
        writeU32(stscOut, 0L)
        writeU32(stscOut, 1L)
        writeU32(stscOut, 1L)
        writeU32(stscOut, sampleSizes.size.toLong())
        writeU32(stscOut, 1L)
        val stscBox = makeBox("stsc", stscOut.toByteArray())

        val stszOut = ByteArrayOutputStream(12 + sampleSizes.size * 4)
        writeU32(stszOut, 0L)
        writeU32(stszOut, 0L)
        writeU32(stszOut, sampleSizes.size.toLong())
        for (sz in sampleSizes) writeU32(stszOut, sz.toLong())
        val stszBox = makeBox("stsz", stszOut.toByteArray())

        val co64Out = ByteArrayOutputStream(16)
        writeU32(co64Out, 0L)
        writeU32(co64Out, 1L)
        writeU64(co64Out, chunkOffset)
        val co64Box = makeBox("co64", co64Out.toByteArray())

        val stblInner = ByteArrayOutputStream()
        stblInner.write(stsdBox)
        stblInner.write(sttsBox)
        stblInner.write(stscBox)
        stblInner.write(stszBox)
        stblInner.write(co64Box)
        val stblBox = makeBox("stbl", stblInner.toByteArray())

        val minfInner = ByteArrayOutputStream()
        minfInner.write(nmhdBox)
        minfInner.write(dinfBox)
        minfInner.write(stblBox)
        val minfBox = makeBox("minf", minfInner.toByteArray())

        val mdiaInner = ByteArrayOutputStream()
        mdiaInner.write(mdhdBox)
        mdiaInner.write(hdlrBox)
        mdiaInner.write(minfBox)
        val mdiaBox = makeBox("mdia", mdiaInner.toByteArray())

        val trakInner = ByteArrayOutputStream()
        trakInner.write(tkhdBox)
        trakInner.write(mdiaBox)
        return makeBox("trak", trakInner.toByteArray())
    }

    fun extractEmbeddedSubtitles(mp4File: File): MovieSubtitleTrack? {
        if (!mp4File.exists() || mp4File.length() < 128L) return null
        return runCatching {
            RandomAccessFile(mp4File, "r").use { raf ->
                val fileLen = raf.length()
                val topBoxes = readTopBoxes(raf, 0L, fileLen)
                val moovRef = topBoxes.firstOrNull { it.type == "moov" } ?: return@use null
                if (moovRef.size > 32L * 1024L * 1024L) return@use null

                val moovPayload = ByteArray((moovRef.size - moovRef.headerSize).toInt())
                raf.seek(moovRef.offset + moovRef.headerSize)
                raf.readFully(moovPayload)

                val moovChildren = readMemoryBoxes(moovPayload)
                for (child in moovChildren) {
                    if (child.type != "trak") continue
                    val tChildren = readMemoryBoxes(moovPayload, child.offset.toInt() + child.headerSize, (child.offset + child.size).toInt())
                    val mdia = tChildren.firstOrNull { it.type == "mdia" } ?: continue
                    val mChildren = readMemoryBoxes(moovPayload, mdia.offset.toInt() + mdia.headerSize, (mdia.offset + mdia.size).toInt())
                    val hdlr = mChildren.firstOrNull { it.type == "hdlr" } ?: continue
                    val hpStart = hdlr.offset.toInt() + hdlr.headerSize
                    val hpEnd = (hdlr.offset + hdlr.size).toInt()
                    if (hpEnd - hpStart < 24) continue
                    val handlerType = String(moovPayload, hpStart + 8, 4, Charsets.ISO_8859_1)
                    if (handlerType != "sbtl" && handlerType != "text") continue

                    val rawLabelBytes = moovPayload.copyOfRange(hpStart + 24, hpEnd)
                    val zeroIdx = rawLabelBytes.indexOf(0.toByte()).let { if (it >= 0) it else rawLabelBytes.size }
                    val trackName = String(rawLabelBytes, 0, zeroIdx, Charsets.UTF_8).trim()

                    val mdhd = mChildren.firstOrNull { it.type == "mdhd" } ?: continue
                    val mdStart = mdhd.offset.toInt() + mdhd.headerSize
                    val mdVer = moovPayload[mdStart].toInt() and 0xFF
                    val timescale = (if (mdVer == 1) u32(moovPayload, mdStart + 20) else u32(moovPayload, mdStart + 12)).coerceAtLeast(1L)
                    val langPacked = u16(moovPayload, mdStart + if (mdVer == 1) 32 else 20)
                    val lang3 = unpackIso639(langPacked)
                    val lang2 = when (lang3) {
                        "heb" -> "he"
                        "eng" -> "en"
                        "ara" -> "ar"
                        else -> lang3
                    }

                    val minf = mChildren.firstOrNull { it.type == "minf" } ?: continue
                    val minfChildren = readMemoryBoxes(moovPayload, minf.offset.toInt() + minf.headerSize, (minf.offset + minf.size).toInt())
                    val stbl = minfChildren.firstOrNull { it.type == "stbl" } ?: continue
                    val sChildren = readMemoryBoxes(moovPayload, stbl.offset.toInt() + stbl.headerSize, (stbl.offset + stbl.size).toInt())

                    val sttsRef = sChildren.firstOrNull { it.type == "stts" } ?: continue
                    val stscRef = sChildren.firstOrNull { it.type == "stsc" } ?: continue
                    val stszRef = sChildren.firstOrNull { it.type == "stsz" } ?: continue
                    val co64Ref = sChildren.firstOrNull { it.type == "co64" }
                    val stcoRef = sChildren.firstOrNull { it.type == "stco" }
                    if (co64Ref == null && stcoRef == null) continue

                    val sttsStart = sttsRef.offset.toInt() + sttsRef.headerSize
                    val sttsCount = u32(moovPayload, sttsStart + 4).toInt().coerceAtMost(500_000)
                    val durations = ArrayList<Long>()
                    var p = sttsStart + 8
                    for (i in 0 until sttsCount) {
                        val sc = u32(moovPayload, p).toInt().coerceAtMost(200_000)
                        val sd = u32(moovPayload, p + 4)
                        p += 8
                        repeat(sc) { durations.add(sd) }
                    }

                    val stszStart = stszRef.offset.toInt() + stszRef.headerSize
                    val constSize = u32(moovPayload, stszStart + 4).toInt()
                    val sampleCount = u32(moovPayload, stszStart + 8).toInt().coerceAtMost(durations.size)
                    val sizes = IntArray(sampleCount)
                    if (constSize > 0) {
                        sizes.fill(constSize)
                    } else {
                        var sp = stszStart + 12
                        for (i in 0 until sampleCount) {
                            sizes[i] = u32(moovPayload, sp).toInt()
                            sp += 4
                        }
                    }

                    val chunkOffsets = if (co64Ref != null) {
                        val cs = co64Ref.offset.toInt() + co64Ref.headerSize
                        val cnt = u32(moovPayload, cs + 4).toInt()
                        LongArray(cnt) { idx -> i64(moovPayload, cs + 8 + idx * 8) }
                    } else {
                        val cs = stcoRef!!.offset.toInt() + stcoRef.headerSize
                        val cnt = u32(moovPayload, cs + 4).toInt()
                        LongArray(cnt) { idx -> u32(moovPayload, cs + 8 + idx * 4) }
                    }
                    if (chunkOffsets.isEmpty()) continue

                    val stscStart = stscRef.offset.toInt() + stscRef.headerSize
                    val stscCount = u32(moovPayload, stscStart + 4).toInt()
                    val stscRuns = Array(stscCount) { idx ->
                        val base = stscStart + 8 + idx * 12
                        u32(moovPayload, base).toInt() to u32(moovPayload, base + 4).toInt()
                    }

                    val cues = ArrayList<MovieSubtitleCue>()
                    var sampleIdx = 0
                    var timeTicks = 0L
                    for (chunkIdx in chunkOffsets.indices) {
                        if (sampleIdx >= sampleCount) break
                        val chunkNum1 = chunkIdx + 1
                        var samplesInChunk = 1
                        for (run in stscRuns) {
                            if (run.first <= chunkNum1) samplesInChunk = run.second else break
                        }
                        var fileCursor = chunkOffsets[chunkIdx]
                        for (s in 0 until samplesInChunk) {
                            if (sampleIdx >= sampleCount) break
                            val sz = sizes[sampleIdx]
                            val durTicks = durations[sampleIdx]
                            if (sz in 3..65_536 && fileCursor >= 0L && fileCursor + sz <= fileLen) {
                                val raw = ByteArray(sz)
                                raf.seek(fileCursor)
                                raf.readFully(raw)
                                val txtLen = u16(raw, 0)
                                if (txtLen > 0 && 2 + txtLen <= raw.size) {
                                    val txt = String(raw, 2, txtLen, Charsets.UTF_8).trim()
                                    if (txt.isNotBlank() && !MovieSubtitleParser.isThumbnailSpriteCueText(txt)) {
                                        val startMs = (timeTicks * 1000L) / timescale
                                        val endMs = ((timeTicks + durTicks) * 1000L) / timescale
                                        if (endMs > startMs) {
                                            cues.add(MovieSubtitleCue(startMs, endMs, txt))
                                        }
                                    }
                                }
                            }
                            fileCursor += sz.toLong()
                            timeTicks += durTicks
                            sampleIdx++
                        }
                    }

                    if (cues.isNotEmpty()) {
                        val finalLabel = trackName.ifBlank { if (lang2 == "he") "עברית (מוטמע בקובץ)" else "Embedded Subtitles" }
                        return@use MovieSubtitleTrack(
                            id = "embedded_tx3g_${mp4File.name.hashCode()}",
                            label = finalLabel,
                            language = lang2,
                            cues = cues,
                            isFromSource = true
                        )
                    }
                }
                null
            }
        }.getOrNull()
    }
}

// =====================================================================
// HARDWARE-ACCELERATED SUBTITLE BURN-IN ENGINE (HARDSUB)
// MediaExtractor -> Hardware MediaCodec Decoder -> OpenGL ES 2.0 SurfaceTexture
// + Alpha-Blended Hebrew RTL StaticLayout Subtitle Texture -> Hardware H.264 Encoder
// -> MediaMuxer (with 100% lossless interleaved audio passthrough!)
// Subtitles become PERMANENT video pixels visible in Gallery, WhatsApp, TV & every player!
// =====================================================================
object OmniBeatMp4SubtitleBurner {

    private const val EGL_RECORDABLE_ANDROID = 0x3142

    private const val VIDEO_VERTEX_SHADER = """
        uniform mat4 uSTMatrix;
        attribute vec4 aPosition;
        attribute vec4 aTextureCoord;
        varying vec2 vTextureCoord;
        void main() {
            gl_Position = aPosition;
            vTextureCoord = (uSTMatrix * aTextureCoord).xy;
        }
    """

    private const val VIDEO_FRAGMENT_SHADER = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTextureCoord;
        uniform samplerExternalOES sTexture;
        void main() {
            gl_FragColor = texture2D(sTexture, vTextureCoord);
        }
    """

    private const val SUB_VERTEX_SHADER = """
        attribute vec4 aPosition;
        attribute vec2 aTexCoord;
        varying vec2 vTexCoord;
        void main() {
            gl_Position = aPosition;
            vTexCoord = aTexCoord;
        }
    """

    private const val SUB_FRAGMENT_SHADER = """
        precision mediump float;
        varying vec2 vTexCoord;
        uniform sampler2D sSubTexture;
        void main() {
            gl_FragColor = texture2D(sSubTexture, vTexCoord);
        }
    """

    suspend fun burnSubtitlesIntoMp4(
        inputMp4: File,
        outputMp4: File,
        cues: List<MovieSubtitleCue>,
        subStyle: MovieSubtitleStylePrefs = MovieSubtitleStylePrefs(),
        isCancelledCheck: () -> Boolean = { false },
        onProgressPct: (Int) -> Unit = {}
    ): Boolean = withContext(Dispatchers.IO) {
        if (!inputMp4.exists() || inputMp4.length() < 8_192L || cues.isEmpty()) return@withContext false
        val cleanCues = cues
            .filter { it.endMs > it.startMs && it.text.isNotBlank() && !MovieSubtitleParser.isThumbnailSpriteCueText(it.text) }
            .sortedBy { it.startMs }
        if (cleanCues.isEmpty()) return@withContext false

        val cancelFlag = AtomicBoolean(false)
        val resultFlag = AtomicBoolean(false)
        val doneFlag = AtomicBoolean(false)

        val worker = Thread({
            try {
                // Attempt 1: Native resolution (up to 1080p, even-aligned)
                var ok = runBurnSync(
                    inputMp4 = inputMp4,
                    outputMp4 = outputMp4,
                    cues = cleanCues,
                    subStyle = subStyle,
                    maxLongEdge = 1920,
                    alignTo16 = false,
                    cancelFlag = cancelFlag,
                    onProgressPct = onProgressPct
                )
                // Attempt 2: 720p 16-byte aligned fallback for strict hardware encoders
                if (!ok && !cancelFlag.get()) {
                    runCatching { if (outputMp4.exists()) outputMp4.delete() }
                    ok = runBurnSync(
                        inputMp4 = inputMp4,
                        outputMp4 = outputMp4,
                        cues = cleanCues,
                        subStyle = subStyle,
                        maxLongEdge = 1280,
                        alignTo16 = true,
                        cancelFlag = cancelFlag,
                        onProgressPct = onProgressPct
                    )
                }
                resultFlag.set(ok && !cancelFlag.get() && outputMp4.exists() && outputMp4.length() > 16_384L)
            } catch (_: Throwable) {
                runCatching { if (outputMp4.exists()) outputMp4.delete() }
                resultFlag.set(false)
            } finally {
                doneFlag.set(true)
            }
        }, "OmniHardsubBurner")
        worker.start()

        try {
            while (!doneFlag.get()) {
                if (!isActive || isCancelledCheck()) {
                    cancelFlag.set(true)
                    worker.join(3_000L)
                    runCatching { if (outputMp4.exists()) outputMp4.delete() }
                    throw CancellationException()
                }
                delay(120L)
            }
            worker.join(2_000L)
            resultFlag.get()
        } catch (ce: CancellationException) {
            cancelFlag.set(true)
            runCatching { worker.join(2_000L) }
            runCatching { if (outputMp4.exists()) outputMp4.delete() }
            throw ce
        }
    }

    private fun runBurnSync(
        inputMp4: File,
        outputMp4: File,
        cues: List<MovieSubtitleCue>,
        subStyle: MovieSubtitleStylePrefs,
        maxLongEdge: Int,
        alignTo16: Boolean,
        cancelFlag: AtomicBoolean,
        onProgressPct: (Int) -> Unit
    ): Boolean {
        val videoExtractor = MediaExtractor()
        var audioExtractor: MediaExtractor? = null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        var encoderInputSurface: Surface? = null
        var decoderOutputSurface: Surface? = null
        var surfaceTexture: SurfaceTexture? = null
        var cbThread: HandlerThread? = null
        var subBitmap: Bitmap? = null

        var videoProg = 0
        var subProg = 0
        val texIds = IntArray(2)

        return try {
            videoExtractor.setDataSource(inputMp4.absolutePath)
            var videoTrackIdx = -1
            var audioTrackIdx = -1
            var videoFormat: MediaFormat? = null
            var audioFormat: MediaFormat? = null

            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
                if (videoTrackIdx < 0 && mime.startsWith("video/")) {
                    videoTrackIdx = i
                    videoFormat = fmt
                } else if (audioTrackIdx < 0 && (mime.startsWith("audio/mp4a") || mime == "audio/mpeg" || mime == "audio/ac3" || mime == "audio/eac3")) {
                    audioTrackIdx = i
                    audioFormat = fmt
                }
            }
            if (videoTrackIdx < 0 || videoFormat == null) return false

            val videoMime = videoFormat.getString(MediaFormat.KEY_MIME) ?: return false
            val rawW = if (videoFormat.containsKey("crop-right") && videoFormat.containsKey("crop-left")) {
                videoFormat.getInteger("crop-right") - videoFormat.getInteger("crop-left") + 1
            } else {
                videoFormat.getInteger(MediaFormat.KEY_WIDTH)
            }.coerceAtLeast(160)
            val rawH = if (videoFormat.containsKey("crop-bottom") && videoFormat.containsKey("crop-top")) {
                videoFormat.getInteger("crop-bottom") - videoFormat.getInteger("crop-top") + 1
            } else {
                videoFormat.getInteger(MediaFormat.KEY_HEIGHT)
            }.coerceAtLeast(120)

            val rotation = if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                runCatching { videoFormat.getInteger(MediaFormat.KEY_ROTATION) }.getOrDefault(0)
            } else 0

            val durationUs = if (videoFormat.containsKey(MediaFormat.KEY_DURATION)) {
                runCatching { videoFormat.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
            } else 0L

            val srcFps = runCatching {
                if (videoFormat.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    try {
                        videoFormat.getInteger(MediaFormat.KEY_FRAME_RATE)
                    } catch (_: Throwable) {
                        videoFormat.getFloat(MediaFormat.KEY_FRAME_RATE).toInt()
                    }
                } else 30
            }.getOrDefault(30).coerceIn(24, 60)

            val align = if (alignTo16) 16 else 2
            var encW = rawW
            var encH = rawH
            val longEdge = maxOf(encW, encH)
            if (longEdge > maxLongEdge) {
                val ratio = maxLongEdge.toDouble() / longEdge.toDouble()
                encW = (encW * ratio).toInt()
                encH = (encH * ratio).toInt()
            }
            encW = ((encW / align) * align).coerceAtLeast(160)
            encH = ((encH / align) * align).coerceAtLeast(120)

            val pixelArea = encW.toLong() * encH.toLong()
            val targetBitrate = when {
                pixelArea >= 1920L * 960L -> 4_200_000
                pixelArea >= 1280L * 640L -> 2_600_000
                else -> 1_600_000
            }

            // 1. Configure Hardware H.264 Encoder (Surface input)
            val encFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, targetBitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, srcFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }
            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder = enc
            enc.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val encSurface = enc.createInputSurface()
            encoderInputSurface = encSurface
            enc.start()

            // 2. Setup EGL14 Context bound to encoder's Surface on this thread
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false
            val versions = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, versions, 0, versions, 1)) return false

            val attribList = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] <= 0) {
                return false
            }
            val eglConfig = configs[0] ?: return false
            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) return false

            val surfAttribs = intArrayOf(EGL14.EGL_NONE)
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, encSurface, surfAttribs, 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) return false
            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false

            // 3. Compile OpenGL ES 2.0 Shaders (Video External OES + 2D Subtitle Overlay)
            videoProg = createGlProgram(VIDEO_VERTEX_SHADER, VIDEO_FRAGMENT_SHADER)
            subProg = createGlProgram(SUB_VERTEX_SHADER, SUB_FRAGMENT_SHADER)
            if (videoProg == 0 || subProg == 0) return false

            GLES20.glGenTextures(2, texIds, 0)
            val videoTexId = texIds[0]
            val subTexId = texIds[1]

            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, subTexId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            val subBandH = (encH * 0.36f).toInt().coerceIn(80, encH)
            val bmp = Bitmap.createBitmap(encW, subBandH, Bitmap.Config.ARGB_8888)
            subBitmap = bmp
            val subCanvas = Canvas(bmp)

            // Video quad: X, Y, U, V (standard bottom-up for SurfaceTexture stMatrix)
            val videoQuadBuf = createFloatBuffer(
                floatArrayOf(
                    -1f, -1f, 0f, 0f,
                    1f, -1f, 1f, 0f,
                    -1f, 1f, 0f, 1f,
                    1f, 1f, 1f, 1f
                )
            )
            // Subtitle bottom-band quad: X, Y, U, V (Bitmap row 0 = top -> v=0 at bandTopNdc, v=1 at y=-1)
            val bandTopNdc = -1f + (2f * subBandH.toFloat() / encH.toFloat())
            val subQuadBuf = createFloatBuffer(
                floatArrayOf(
                    -1f, -1f, 0f, 1f,
                    1f, -1f, 1f, 1f,
                    -1f, bandTopNdc, 0f, 0f,
                    1f, bandTopNdc, 1f, 0f
                )
            )

            val aVidPos = GLES20.glGetAttribLocation(videoProg, "aPosition")
            val aVidTex = GLES20.glGetAttribLocation(videoProg, "aTextureCoord")
            val uVidStMat = GLES20.glGetUniformLocation(videoProg, "uSTMatrix")
            val uVidSampler = GLES20.glGetUniformLocation(videoProg, "sTexture")

            val aSubPos = GLES20.glGetAttribLocation(subProg, "aPosition")
            val aSubTex = GLES20.glGetAttribLocation(subProg, "aTexCoord")
            val uSubSampler = GLES20.glGetUniformLocation(subProg, "sSubTexture")

            // 4. Create SurfaceTexture + callback HandlerThread using ReentrantLock/Condition
            val ht = HandlerThread("OmniSubBurnFrameCb").apply { start() }
            cbThread = ht
            val cbHandler = Handler(ht.looper)
            val frameLock = ReentrantLock()
            val frameCondition = frameLock.newCondition()
            var frameAvailable = false

            val st = SurfaceTexture(videoTexId)
            surfaceTexture = st
            st.setOnFrameAvailableListener({
                frameLock.withLock {
                    frameAvailable = true
                    frameCondition.signalAll()
                }
            }, cbHandler)
            val decSurf = Surface(st)
            decoderOutputSurface = decSurf

            // 5. Configure Hardware Video Decoder
            videoExtractor.selectTrack(videoTrackIdx)
            val dec = MediaCodec.createDecoderByType(videoMime)
            decoder = dec
            dec.configure(videoFormat, decSurf, null, 0)
            dec.start()

            // 6. Prepare MediaMuxer + optional lossless audio extractor
            if (outputMp4.exists()) outputMp4.delete()
            val mx = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mx
            if (rotation != 0) runCatching { mx.setOrientationHint(rotation) }

            var muxAudioTrack = -1
            var muxVideoTrack = -1
            var audioDone = true
            var audioBuf: ByteBuffer? = null
            val audioBufInfo = MediaCodec.BufferInfo()
            var firstAudioPtsUs = -1L
            var lastWrittenAudioPtsUs = -1L

            if (audioTrackIdx >= 0 && audioFormat != null) {
                val addedAud = runCatching { mx.addTrack(audioFormat) }.getOrNull()
                if (addedAud != null && addedAud >= 0) {
                    muxAudioTrack = addedAud
                    val aEx = MediaExtractor()
                    aEx.setDataSource(inputMp4.absolutePath)
                    aEx.selectTrack(audioTrackIdx)
                    audioExtractor = aEx
                    audioBuf = ByteBuffer.allocateDirect(512 * 1024)
                    audioDone = false
                }
            }

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            val stMatrix = FloatArray(16)

            var extractorDone = false
            var decoderDone = false
            var encoderDone = false
            var eosWaitTries = 0
            var firstVideoPtsUs = -1L
            var lastSentVideoPtsUs = -1L
            var lastWrittenVideoPtsUs = -1L
            var lastRenderedCue = "\u0000__INIT__"
            var hasActiveSubTexture = false
            var framesRendered = 0L
            var lastProgressMs = 0L
            var lastReportedPct = -1

            fun pumpAudioUpTo(limitVideoPtsUs: Long) {
                val aEx = audioExtractor ?: return
                val aBuf = audioBuf ?: return
                if (!muxerStarted || muxAudioTrack < 0 || audioDone) return
                while (!audioDone) {
                    val sampleTrack = aEx.sampleTrackIndex
                    if (sampleTrack < 0) {
                        audioDone = true
                        break
                    }
                    val rawAudPts = aEx.sampleTime
                    if (rawAudPts < 0L) {
                        audioDone = true
                        break
                    }
                    if (firstAudioPtsUs < 0L) firstAudioPtsUs = rawAudPts
                    val base = if (firstVideoPtsUs >= 0L) firstVideoPtsUs else firstAudioPtsUs
                    var normAudPts = (rawAudPts - base).coerceAtLeast(0L)
                    if (limitVideoPtsUs != Long.MAX_VALUE && normAudPts > limitVideoPtsUs) break

                    aBuf.clear()
                    val sz = aEx.readSampleData(aBuf, 0)
                    if (sz < 0) {
                        audioDone = true
                        break
                    }
                    if (sz > 0) {
                        if (lastWrittenAudioPtsUs >= 0L && normAudPts <= lastWrittenAudioPtsUs) {
                            normAudPts = lastWrittenAudioPtsUs + 1L
                        }
                        audioBufInfo.offset = 0
                        audioBufInfo.size = sz
                        audioBufInfo.presentationTimeUs = normAudPts
                        audioBufInfo.flags = if ((aEx.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                        runCatching { mx.writeSampleData(muxAudioTrack, aBuf, audioBufInfo) }
                        lastWrittenAudioPtsUs = normAudPts
                    }
                    aEx.advance()
                }
            }

            fun drainEncoder(waitForEos: Boolean) {
                val timeoutUs = if (waitForEos) 10_000L else 0L
                while (true) {
                    val encOutIdx = enc.dequeueOutputBuffer(encInfo, timeoutUs)
                    when {
                        encOutIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (waitForEos && ++eosWaitTries > 300) {
                                encoderDone = true
                            }
                            break
                        }
                        encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                muxVideoTrack = mx.addTrack(enc.outputFormat)
                                mx.start()
                                muxerStarted = true
                            }
                        }
                        encOutIdx >= 0 -> {
                            eosWaitTries = 0
                            val encodedData = enc.getOutputBuffer(encOutIdx)
                            if (encodedData != null && encInfo.size > 0 &&
                                (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                                muxerStarted && muxVideoTrack >= 0
                            ) {
                                encodedData.position(encInfo.offset)
                                encodedData.limit(encInfo.offset + encInfo.size)
                                var pts = encInfo.presentationTimeUs.coerceAtLeast(0L)
                                if (lastWrittenVideoPtsUs >= 0L && pts <= lastWrittenVideoPtsUs) {
                                    pts = lastWrittenVideoPtsUs + 1L
                                    encInfo.presentationTimeUs = pts
                                }
                                mx.writeSampleData(muxVideoTrack, encodedData, encInfo)
                                lastWrittenVideoPtsUs = pts
                                pumpAudioUpTo(pts + 200_000L)
                            }
                            val isEos = (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            enc.releaseOutputBuffer(encOutIdx, false)
                            if (isEos) {
                                encoderDone = true
                                break
                            }
                        }
                    }
                }
            }

            GLES20.glViewport(0, 0, encW, encH)

            // 7. Main Hardware Decode -> OpenGL Subtitle Composite -> Hardware Encode Loop
            while (!encoderDone) {
                if (cancelFlag.get()) return false

                if (!extractorDone) {
                    val inIdx = dec.dequeueInputBuffer(2_000L)
                    if (inIdx >= 0) {
                        val inBuf = dec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sz = videoExtractor.readSampleData(inBuf, 0)
                            if (sz < 0) {
                                dec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                extractorDone = true
                            } else {
                                val pts = videoExtractor.sampleTime.coerceAtLeast(0L)
                                dec.queueInputBuffer(inIdx, 0, sz, pts, 0)
                                videoExtractor.advance()
                            }
                        }
                    }
                }

                drainEncoder(waitForEos = false)

                if (!decoderDone) {
                    val outIdx = dec.dequeueOutputBuffer(decInfo, 5_000L)
                    if (outIdx >= 0) {
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val doRender = decInfo.size > 0 && (decInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        if (doRender) {
                            frameLock.withLock { frameAvailable = false }
                            dec.releaseOutputBuffer(outIdx, true)

                            val deadlineMs = System.currentTimeMillis() + 2_500L
                            val gotFrame = frameLock.withLock {
                                while (!frameAvailable && !cancelFlag.get()) {
                                    val rem = deadlineMs - System.currentTimeMillis()
                                    if (rem <= 0L) break
                                    runCatching { frameCondition.await(rem, TimeUnit.MILLISECONDS) }
                                }
                                val ok = frameAvailable
                                frameAvailable = false
                                ok
                            }

                            if (gotFrame && !cancelFlag.get()) {
                                st.updateTexImage()
                                st.getTransformMatrix(stMatrix)

                                val rawPtsUs = decInfo.presentationTimeUs.coerceAtLeast(0L)
                                if (firstVideoPtsUs < 0L) firstVideoPtsUs = rawPtsUs
                                var normPtsUs = (rawPtsUs - firstVideoPtsUs).coerceAtLeast(0L)
                                if (lastSentVideoPtsUs >= 0L && normPtsUs <= lastSentVideoPtsUs) {
                                    normPtsUs = lastSentVideoPtsUs + 1_000L
                                }
                                lastSentVideoPtsUs = normPtsUs

                                val cueText = MovieSubtitleParser.activeCueAt(cues, normPtsUs / 1000L, subStyle.syncOffsetMs)
                                if (cueText != lastRenderedCue) {
                                    lastRenderedCue = cueText
                                    if (cueText.isNotBlank()) {
                                        drawSubtitleBitmap(bmp, subCanvas, cueText, encH, subStyle)
                                        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, subTexId)
                                        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                                        hasActiveSubTexture = true
                                    } else {
                                        hasActiveSubTexture = false
                                    }
                                }

                                // Pass 1: Draw decoded hardware video frame
                                GLES20.glDisable(GLES20.GL_BLEND)
                                GLES20.glUseProgram(videoProg)
                                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexId)
                                GLES20.glUniform1i(uVidSampler, 0)
                                GLES20.glUniformMatrix4fv(uVidStMat, 1, false, stMatrix, 0)
                                videoQuadBuf.position(0)
                                GLES20.glEnableVertexAttribArray(aVidPos)
                                GLES20.glVertexAttribPointer(aVidPos, 2, GLES20.GL_FLOAT, false, 16, videoQuadBuf)
                                videoQuadBuf.position(2)
                                GLES20.glEnableVertexAttribArray(aVidTex)
                                GLES20.glVertexAttribPointer(aVidTex, 2, GLES20.GL_FLOAT, false, 16, videoQuadBuf)
                                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                                // Pass 2: Alpha-blend Hebrew/English subtitle band directly onto video pixels
                                if (hasActiveSubTexture) {
                                    GLES20.glEnable(GLES20.GL_BLEND)
                                    GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                                    GLES20.glUseProgram(subProg)
                                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, subTexId)
                                    GLES20.glUniform1i(uSubSampler, 0)
                                    subQuadBuf.position(0)
                                    GLES20.glEnableVertexAttribArray(aSubPos)
                                    GLES20.glVertexAttribPointer(aSubPos, 2, GLES20.GL_FLOAT, false, 16, subQuadBuf)
                                    subQuadBuf.position(2)
                                    GLES20.glEnableVertexAttribArray(aSubTex)
                                    GLES20.glVertexAttribPointer(aSubTex, 2, GLES20.GL_FLOAT, false, 16, subQuadBuf)
                                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                                    GLES20.glDisable(GLES20.GL_BLEND)
                                }

                                EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, normPtsUs * 1000L)
                                EGL14.eglSwapBuffers(eglDisplay, eglSurface)
                                framesRendered++

                                val nowMs = System.currentTimeMillis()
                                if (durationUs > 0L && nowMs - lastProgressMs >= 420L) {
                                    lastProgressMs = nowMs
                                    val pct = ((normPtsUs * 100L) / durationUs).toInt().coerceIn(1, 99)
                                    if (pct != lastReportedPct) {
                                        lastReportedPct = pct
                                        onProgressPct(pct)
                                    }
                                }
                            }
                        } else {
                            dec.releaseOutputBuffer(outIdx, false)
                        }
                        if (isEos) {
                            decoderDone = true
                            enc.signalEndOfInputStream()
                        }
                    }
                } else {
                    drainEncoder(waitForEos = true)
                }
            }

            pumpAudioUpTo(Long.MAX_VALUE)

            if (muxerStarted) {
                mx.stop()
                muxerStarted = false
            }
            onProgressPct(100)
            framesRendered > 10L && outputMp4.exists() && outputMp4.length() > 16_384L
        } catch (_: Throwable) {
            runCatching { if (outputMp4.exists()) outputMp4.delete() }
            false
        } finally {
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor?.release() }
            runCatching { decoderOutputSurface?.release() }
            runCatching { surfaceTexture?.release() }
            runCatching { cbThread?.quitSafely() }
            runCatching {
                if (videoProg != 0) GLES20.glDeleteProgram(videoProg)
                if (subProg != 0) GLES20.glDeleteProgram(subProg)
                GLES20.glDeleteTextures(2, texIds, 0)
            }
            runCatching {
                if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                    if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                    EGL14.eglTerminate(eglDisplay)
                }
            }
            runCatching { encoderInputSurface?.release() }
            runCatching { subBitmap?.recycle() }
        }
    }

    private fun drawSubtitleBitmap(
        bitmap: Bitmap,
        canvas: Canvas,
        text: String,
        videoHeight: Int,
        subStyle: MovieSubtitleStylePrefs
    ) {
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val cleanText = text.trim()
        if (cleanText.isBlank()) return

        val width = bitmap.width
        val height = bitmap.height
        val sizeScale = (subStyle.fontSizeSp / 18f).coerceIn(0.75f, 1.50f)
        val fontSizePx = (videoHeight * 0.048f * sizeScale).coerceIn(18f, 92f)
        val maxTextWidth = (width * 0.86f).toInt().coerceAtLeast(120)

        val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = subStyle.textColorArgb.toInt()
            textSize = fontSizePx
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setShadowLayer(fontSizePx * 0.08f, 0f, fontSizePx * 0.05f, Color.argb(215, 0, 0, 0))
        }
        val strokePaint = TextPaint(fillPaint).apply {
            style = Paint.Style.STROKE
            strokeWidth = (fontSizePx * 0.11f).coerceIn(2.5f, 9f)
            strokeJoin = Paint.Join.ROUND
            color = Color.argb(235, 0, 0, 0)
            clearShadowLayer()
        }

        val layoutFill = buildStaticLayout(cleanText, fillPaint, maxTextWidth)
        val layoutStroke = buildStaticLayout(cleanText, strokePaint, maxTextWidth)

        var maxLineW = 0f
        for (lineIdx in 0 until layoutFill.lineCount) {
            val lw = layoutFill.getLineWidth(lineIdx)
            if (lw > maxLineW) maxLineW = lw
        }
        val textHeight = layoutFill.height.toFloat()
        val padH = (fontSizePx * 0.55f).coerceIn(10f, 36f)
        val padV = (fontSizePx * 0.28f).coerceIn(6f, 22f)
        val bottomMargin = (videoHeight * 0.042f).coerceIn(14f, height * 0.24f)

        val boxTop = (height - bottomMargin - textHeight - padV * 2f).coerceAtLeast(4f)
        val boxBottom = (boxTop + textHeight + padV * 2f).coerceAtMost(height - 2f)
        val boxWidth = (maxLineW + padH * 2f).coerceAtMost(width - 16f)
        val boxLeft = (width - boxWidth) / 2f
        val boxRight = boxLeft + boxWidth

        val bgAlphaInt = (subStyle.bgAlpha.coerceIn(0.45f, 0.88f) * 255f).toInt()
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(bgAlphaInt, 8, 10, 16)
            style = Paint.Style.FILL
        }
        val cornerR = (fontSizePx * 0.34f).coerceIn(8f, 24f)
        canvas.drawRoundRect(RectF(boxLeft, boxTop, boxRight, boxBottom), cornerR, cornerR, bgPaint)

        val tx = (width - maxTextWidth) / 2f
        val ty = boxTop + padV
        canvas.save()
        canvas.translate(tx, ty)
        layoutStroke.draw(canvas)
        layoutFill.draw(canvas)
        canvas.restore()
    }

    @Suppress("DEPRECATION")
    private fun buildStaticLayout(text: String, paint: TextPaint, maxWidth: Int): StaticLayout {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            StaticLayout.Builder.obtain(text, 0, text.length, paint, maxWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0f, 1.15f)
                .setIncludePad(false)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .build()
        } else {
            StaticLayout(text, paint, maxWidth, Layout.Alignment.ALIGN_CENTER, 1.15f, 0f, false)
        }
    }

    private fun createFloatBuffer(coords: FloatArray): FloatBuffer {
        return ByteBuffer.allocateDirect(coords.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(coords)
                position(0)
            }
    }

    private fun loadShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        if (shader == 0) return 0
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    private fun createGlProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vShader = loadShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        if (vShader == 0) return 0
        val fShader = loadShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        if (fShader == 0) {
            GLES20.glDeleteShader(vShader)
            return 0
        }
        val prog = GLES20.glCreateProgram()
        if (prog == 0) return 0
        GLES20.glAttachShader(prog, vShader)
        GLES20.glAttachShader(prog, fShader)
        GLES20.glLinkProgram(prog)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
        GLES20.glDeleteShader(vShader)
        GLES20.glDeleteShader(fShader)
        if (linkStatus[0] != GLES20.GL_TRUE) {
            GLES20.glDeleteProgram(prog)
            return 0
        }
        return prog
    }
}

// =====================================================================
// SUBTITLE STREAMING PARSER & SRT EXPORTER (WebVTT + SRT)
// =====================================================================
object MovieSubtitleParser {

    private val NON_SUBTITLE_PATH_TOKENS = listOf(
        "/thumbs/", "/thumbnails/", "/thumb/", "/sprites/", "/sprite/",
        "/storyboard/", "/storyboards/", "/trickplay/", "/seek/", "/scrub/",
        "sprite-", "sprites-", "thumbs.", "thumb.", "thumbnail.", "thumbnails.",
        "storyboard.", "storyboards.", "trickplay.", "mosaic.", "tiles.",
        "chapters.", "chapter.", "metadata.", "markers.", "preview.vtt",
        "previews.vtt", "seek.vtt", "scrub.vtt", "bif.vtt", "frames.vtt",
        "cuepoints", "timeline.vtt"
    )

    private val SPRITE_IMAGE_EXT_REGEX = Regex(
        """\.(?:jpg|jpeg|png|webp|gif|avif|bmp)(?:[?#].*)?$""",
        RegexOption.IGNORE_CASE
    )

    fun isThumbnailOrNonSubtitleUrl(url: String): Boolean {
        val clean = url.trim().lowercase()
        if (clean.isBlank()) return true
        val pathPart = clean.substringBefore('?').substringBefore('#')
        if (NON_SUBTITLE_PATH_TOKENS.any { pathPart.contains(it) || clean.contains(it) }) {
            // Allow genuine subtitle API endpoints unless their filename explicitly says sprite/thumb
            val isKnownSubApi = clean.contains("wizdom.xyz") ||
                clean.contains("opensubtitles") ||
                clean.contains("baby-beamup.club") ||
                clean.contains("yifysubtitles") ||
                clean.contains("yts-subs") ||
                clean.contains("podnapisi.net") ||
                clean.contains("subsource.net") ||
                clean.contains("gestdown.info") ||
                clean.contains("subhero.onrender.com") ||
                clean.contains("stremio.homes")
            if (!isKnownSubApi || pathPart.contains("sprite") || pathPart.contains("thumb") || pathPart.contains("storyboard")) {
                return true
            }
        }
        return false
    }

    fun isThumbnailSpriteCueText(rawText: String): Boolean {
        val t = rawText.trim()
        if (t.isBlank()) return true
        val low = t.lowercase()
        if (low.contains("#xywh=")) return true
        if (low.contains("thumbs/sprite") || low.contains("/sprites/") || low.contains("storyboard")) return true
        // Single-line or multi-line pure image filename/URL (e.g. sprite-001.jpg or https://.../tile_1.webp)
        val nonBlankLines = t.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (nonBlankLines.isNotEmpty() && nonBlankLines.all { line ->
                !line.contains(' ') && SPRITE_IMAGE_EXT_REGEX.containsMatchIn(line)
            }
        ) {
            return true
        }
        return false
    }

    fun isHtmlOrJsonPayload(rawContent: String): Boolean {
        val head = rawContent.trimStart().take(240).lowercase()
        return head.startsWith("<!doctype") ||
            head.startsWith("<html") ||
            head.startsWith("<head") ||
            head.startsWith("<script") ||
            head.startsWith("{\"error") ||
            head.startsWith("{\"statuscode") ||
            head.startsWith("{\"message")
    }

    fun parse(rawContent: String): List<MovieSubtitleCue> {
        val cleaned = rawContent
            .replace("\uFEFF", "")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()
        if (cleaned.isBlank() || isHtmlOrJsonPayload(cleaned)) return emptyList()

        val blocks = cleaned.split(Regex("\n\\s*\n+"))
        val cues = ArrayList<MovieSubtitleCue>(blocks.size)
        val timeRegex = Regex(
            """(\d{1,2}:)?(\d{1,2}):(\d{2})[.,](\d{2,3})\s*-->\s*(\d{1,2}:)?(\d{1,2}):(\d{2})[.,](\d{2,3})"""
        )
        var skippedSpriteCues = 0

        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            val firstUpper = lines.first().uppercase()
            if (firstUpper.startsWith("WEBVTT") || firstUpper.startsWith("NOTE") || firstUpper.startsWith("STYLE") || firstUpper.startsWith("REGION")) {
                continue
            }
            val timeLineIdx = lines.indexOfFirst { it.contains("-->") }
            if (timeLineIdx < 0) continue

            val m = timeRegex.find(lines[timeLineIdx]) ?: continue
            val startMs = toMillis(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
            val endMs = toMillis(m.groupValues[5], m.groupValues[6], m.groupValues[7], m.groupValues[8])
            if (endMs <= startMs) continue

            val rawDialogue = lines.drop(timeLineIdx + 1)
            if (rawDialogue.isEmpty()) continue
            if (rawDialogue.all { isThumbnailSpriteCueText(it) }) {
                skippedSpriteCues++
                continue
            }

            val textLines = rawDialogue
                .filterNot { isThumbnailSpriteCueText(it) }
                .map { cleanCueText(it) }
                .filter { it.isNotBlank() && !isThumbnailSpriteCueText(it) }
            if (textLines.isEmpty()) continue

            cues.add(MovieSubtitleCue(startMs = startMs, endMs = endMs, text = textLines.joinToString("\n")))
        }

        // If the file consisted heavily of thumbnail sprite cues, reject the entire file
        if (skippedSpriteCues > 0 && skippedSpriteCues * 2 >= (cues.size + skippedSpriteCues)) {
            return emptyList()
        }
        return cues.sortedBy { it.startMs }
    }

    fun formatToSrt(cues: List<MovieSubtitleCue>): String {
        if (cues.isEmpty()) return ""
        val sb = StringBuilder(cues.size * 64)
        cues.forEachIndexed { idx, cue ->
            sb.append(idx + 1).append('\n')
            sb.append(formatSrtTimestamp(cue.startMs))
                .append(" --> ")
                .append(formatSrtTimestamp(cue.endMs))
                .append('\n')
            sb.append(cue.text).append("\n\n")
        }
        return sb.toString()
    }

    private fun formatSrtTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val minutes = (safe % 3_600_000L) / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return "%02d:%02d:%02d,%03d".format(hours, minutes, seconds, millis)
    }

    private fun toMillis(hRaw: String, mRaw: String, sRaw: String, msRaw: String): Long {
        val h = hRaw.trimEnd(':').toLongOrNull() ?: 0L
        val m = mRaw.toLongOrNull() ?: 0L
        val s = sRaw.toLongOrNull() ?: 0L
        val ms = when (msRaw.length) {
            1 -> (msRaw.toLongOrNull() ?: 0L) * 100L
            2 -> (msRaw.toLongOrNull() ?: 0L) * 10L
            else -> (msRaw.take(3).toLongOrNull() ?: 0L)
        }
        return ((h * 3600L) + (m * 60L) + s) * 1000L + ms
    }

    private fun cleanCueText(raw: String): String {
        return raw
            .replace("\\N", "\n")
            .replace("\\n", "\n")
            .replace("\\h", " ")
            .replace(Regex("<[^>]+>"), "")
            .replace(Regex("""\{\\[^}]+\}"""), "")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .trim()
    }

    fun activeCueAt(cues: List<MovieSubtitleCue>, positionMs: Long, offsetMs: Long): String {
        if (cues.isEmpty()) return ""
        val target = positionMs - offsetMs
        var lo = 0
        var hi = cues.lastIndex
        var candidate = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= target) {
                candidate = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (candidate < 0) return ""
        val active = mutableListOf<String>()
        var idx = candidate
        while (idx >= 0 && idx >= candidate - 2) {
            val c = cues[idx]
            if (target in c.startMs..c.endMs) {
                active.add(0, c.text)
            }
            idx--
        }
        return active.joinToString("\n")
    }
}

// =====================================================================
// PERSISTENT LIKED MOVIES, DOWNLOADS, WATCHLIST, CONTINUE WATCHING & SOURCES
// =====================================================================
object OmniBeatMoviesStore {
    private const val PREF_NAME = "omnibeat_movies_hub_v1"

    val defaultSources: List<MovieSourceSite> = listOf(
        MovieSourceSite(
            id = "dooplay_milly",
            name = "שרת מובנה (עברית)",
            baseUrl = "https://dooplay.milly-style.co.il",
            languageTag = "HE",
            isBuiltIn = true
        )
    )

    private val _sources = MutableStateFlow(defaultSources)
    val sources: StateFlow<List<MovieSourceSite>> = _sources.asStateFlow()

    private val _activeSourceId = MutableStateFlow(defaultSources.first().id)
    val activeSourceId: StateFlow<String> = _activeSourceId.asStateFlow()

    private val _likedMovies = MutableStateFlow<List<MovieItem>>(emptyList())
    val likedMovies: StateFlow<List<MovieItem>> = _likedMovies.asStateFlow()

    private val _watchlist = MutableStateFlow<List<MovieItem>>(emptyList())
    val watchlist: StateFlow<List<MovieItem>> = _watchlist.asStateFlow()

    private val _downloadedMovies = MutableStateFlow<List<DownloadedMovieRecord>>(emptyList())
    val downloadedMovies: StateFlow<List<DownloadedMovieRecord>> = _downloadedMovies.asStateFlow()

    private val _continueWatching = MutableStateFlow<List<MovieContinueEntry>>(emptyList())
    val continueWatching: StateFlow<List<MovieContinueEntry>> = _continueWatching.asStateFlow()

    private val _subtitleStyle = MutableStateFlow(MovieSubtitleStylePrefs())
    val subtitleStyle: StateFlow<MovieSubtitleStylePrefs> = _subtitleStyle.asStateFlow()

    private val _displayPrefs = MutableStateFlow(CinemaDisplayPrefs())
    val displayPrefs: StateFlow<CinemaDisplayPrefs> = _displayPrefs.asStateFlow()

    private val _sceneBookmarks = MutableStateFlow<Map<String, List<MovieSceneBookmark>>>(emptyMap())
    val sceneBookmarks: StateFlow<Map<String, List<MovieSceneBookmark>>> = _sceneBookmarks.asStateFlow()

    @Volatile private var loaded = false

    fun activeSource(): MovieSourceSite {
        val id = _activeSourceId.value
        return _sources.value.firstOrNull { it.id == id } ?: defaultSources.first()
    }

    fun currentDisplayPrefs(): CinemaDisplayPrefs = _displayPrefs.value

    fun ensureLoaded(context: Context) {
        DooPlayMoviesRepository.initPosterDiskCache(context.applicationContext)
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            runCatching {
                val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                val customSourcesRaw = p.getString("custom_sources", "[]").orEmpty()
                val customSources = decodeSources(customSourcesRaw)
                _sources.value = (defaultSources + customSources).distinctBy { it.baseUrl.trimEnd('/').lowercase() }
                val savedSrcId = p.getString("active_source_id", defaultSources.first().id).orEmpty()
                if (_sources.value.any { it.id == savedSrcId }) {
                    _activeSourceId.value = savedSrcId
                }
                val rawLiked = decodeMovies(p.getString("liked_movies_json", "[]").orEmpty())
                val cleanLiked = rawLiked.filterNot { isSeriesOrEpisodeItem(it) }
                _likedMovies.value = cleanLiked
                if (cleanLiked.size != rawLiked.size) {
                    p.edit().putString("liked_movies_json", encodeMovies(cleanLiked)).apply()
                }
                val rawWatchlist = decodeMovies(p.getString("watchlist_json", "[]").orEmpty())
                val cleanWatchlist = rawWatchlist.filterNot { isSeriesOrEpisodeItem(it) }
                _watchlist.value = cleanWatchlist
                if (cleanWatchlist.size != rawWatchlist.size) {
                    p.edit().putString("watchlist_json", encodeMovies(cleanWatchlist)).apply()
                }
                val decodedDownloads = decodeDownloads(p.getString("downloaded_movies_json", "[]").orEmpty())
                    .filter { rec ->
                        rec.videoFilePath.isNotBlank() && File(rec.videoFilePath).let { it.exists() && it.length() > 1024L }
                    }
                _downloadedMovies.value = decodedDownloads
                if (!OmniBeatMovieDownloadManager.hasActiveDownloads()) {
                    val moviesDir = File(
                        context.applicationContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
                            ?: context.applicationContext.filesDir,
                        "omnibeat_offline_movies"
                    )
                    moviesDir.listFiles()?.forEach { f ->
                        val n = f.name.lowercase()
                        if (n.endsWith(".download.part") || n.endsWith(".remux.mp4") || n.endsWith("_seekfix.mp4")) {
                            runCatching { f.delete() }
                        }
                    }
                }
                val rawContinue = decodeContinue(p.getString("continue_json", "[]").orEmpty())
                val cleanContinue = rawContinue.filterNot { isSeriesOrEpisodeItem(it.movie) }
                _continueWatching.value = cleanContinue
                if (cleanContinue.size != rawContinue.size) {
                    p.edit().putString("continue_json", encodeContinue(cleanContinue)).apply()
                }
                _subtitleStyle.value = MovieSubtitleStylePrefs(
                    enabled = p.getBoolean("sub_enabled", true),
                    fontSizeSp = p.getFloat("sub_size", 18f).coerceIn(13f, 32f),
                    textColorArgb = p.getLong("sub_color", 0xFFFFFFFFL),
                    bgAlpha = p.getFloat("sub_bg_alpha", 0.58f).coerceIn(0f, 0.92f),
                    bottomPaddingDp = p.getFloat("sub_bottom_dp", 32f).coerceIn(8f, 96f),
                    syncOffsetMs = p.getLong("sub_offset_ms", 0L).coerceIn(-15_000L, 15_000L)
                )
                val savedPresetName = p.getString("disp_preset", CinemaLightingPreset.STANDARD.name).orEmpty()
                val parsedPreset = runCatching { CinemaLightingPreset.valueOf(savedPresetName) }
                    .getOrDefault(CinemaLightingPreset.STANDARD)
                val parsedDoubleTap = runCatching {
                    HeadphoneDoubleTapAction.valueOf(
                        p.getString("disp_hp_double", HeadphoneDoubleTapAction.SKIP_FORWARD.name).orEmpty()
                    )
                }.getOrDefault(HeadphoneDoubleTapAction.SKIP_FORWARD)
                val parsedTripleTap = runCatching {
                    HeadphoneTripleTapAction.valueOf(
                        p.getString("disp_hp_triple", HeadphoneTripleTapAction.SKIP_BACKWARD.name).orEmpty()
                    )
                }.getOrDefault(HeadphoneTripleTapAction.SKIP_BACKWARD)
                val parsedOrient = runCatching {
                    CinemaOrientationMode.valueOf(
                        p.getString("disp_orient_mode", CinemaOrientationMode.LANDSCAPE.name).orEmpty()
                    )
                }.getOrDefault(CinemaOrientationMode.LANDSCAPE)
                _displayPrefs.value = CinemaDisplayPrefs(
                    preset = parsedPreset,
                    autoNightSchedule = p.getBoolean("disp_auto_night", false),
                    warmthIntensity = p.getFloat("disp_warmth", 0f).coerceIn(0f, 0.85f),
                    extraDimAlpha = p.getFloat("disp_extra_dim", 0f).coerceIn(0f, 0.72f),
                    contrast = p.getFloat("disp_contrast", 1.0f).coerceIn(0.70f, 1.45f),
                    saturation = p.getFloat("disp_saturation", 1.0f).coerceIn(0.50f, 1.55f),
                    playerBrightness = p.getFloat("disp_brightness", -1f),
                    audioBoostPercent = p.getInt("disp_audio_boost", 100).coerceIn(100, 200),
                    seekStepSec = p.getLong("disp_seek_step", 10L).coerceIn(5L, 30L),
                    skipIntroSec = p.getLong("disp_skip_intro", 85L).coerceIn(30L, 180L),
                    defaultPlaybackSpeed = p.getFloat("disp_def_speed", 1.0f).coerceIn(0.5f, 2.0f),
                    videoMirrorFlip = p.getBoolean("disp_mirror_flip", false),
                    orientationMode = parsedOrient,
                    headphoneGesturesEnabled = p.getBoolean("disp_hp_enabled", true),
                    pauseOnHeadphoneDisconnect = p.getBoolean("disp_hp_pause_disc", true),
                    resumeOnHeadphoneReconnect = p.getBoolean("disp_hp_resume_reconn", false),
                    headphoneDoubleTapAction = parsedDoubleTap,
                    headphoneTripleTapAction = parsedTripleTap,
                    holdTo2xEnabled = p.getBoolean("disp_hold_2x", true),
                    horizontalSwipeSeekEnabled = p.getBoolean("disp_horiz_seek", true),
                    movieDataSaverEnabled = p.getBoolean("disp_ds_master", true),
                    dataSaverSkipBgStreamProbing = p.getBoolean("disp_ds_skip_bg_probe", true),
                    dataSaverSmartPrefetch = p.getBoolean("disp_ds_smart_prefetch", true),
                    dataSaverLiteServerScan = p.getBoolean("disp_ds_lite_srv_scan", true),
                    dataSaverOptimizePosters = p.getBoolean("disp_ds_opt_posters", true),
                    dataSaverSmartQuality = p.getBoolean("disp_ds_smart_quality", true),
                    dataSaverSmartWebCache = p.getBoolean("disp_ds_smart_web_cache", true)
                )
                _sceneBookmarks.value = decodeSceneBookmarks(p.getString("scene_bookmarks_json", "{}").orEmpty())
            }
            loaded = true
        }
    }

    fun selectSource(context: Context, sourceId: String) {
        ensureLoaded(context)
        if (_sources.value.any { it.id == sourceId }) {
            _activeSourceId.value = sourceId
            context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit().putString("active_source_id", sourceId).apply()
        }
    }

    fun addCustomSource(context: Context, name: String, rawUrl: String): MovieSourceSite? {
        ensureLoaded(context)
        var cleanUrl = rawUrl.trim()
        if (cleanUrl.isBlank()) return null
        if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
            cleanUrl = "https://$cleanUrl"
        }
        cleanUrl = cleanUrl.trimEnd('/')
        val host = runCatching { Uri.parse(cleanUrl).host.orEmpty() }.getOrDefault("")
        if (host.isBlank() || !host.contains(".")) return null

        val cleanName = name.trim().ifBlank { host.removePrefix("www.") }
        val newSrc = MovieSourceSite(
            id = "custom_${host.lowercase().replace(Regex("[^a-z0-9]"), "_")}",
            name = cleanName,
            baseUrl = cleanUrl,
            languageTag = "CUSTOM",
            isBuiltIn = false
        )
        val merged = (_sources.value.filterNot { it.baseUrl.equals(cleanUrl, true) } + newSrc)
        _sources.value = merged
        _activeSourceId.value = newSrc.id
        persistCustomSources(context, merged.filterNot { it.isBuiltIn }, newSrc.id)
        return newSrc
    }

    fun removeCustomSource(context: Context, sourceId: String) {
        ensureLoaded(context)
        val target = _sources.value.firstOrNull { it.id == sourceId } ?: return
        if (target.isBuiltIn) return
        val next = _sources.value.filterNot { it.id == sourceId }
        _sources.value = next
        if (_activeSourceId.value == sourceId) {
            _activeSourceId.value = next.first().id
        }
        persistCustomSources(context, next.filterNot { it.isBuiltIn }, _activeSourceId.value)
    }

    fun toggleLikedMovie(context: Context, movie: MovieItem): Boolean {
        ensureLoaded(context)
        val cur = _likedMovies.value
        val exists = cur.any { it.id == movie.id || it.pageUrl == movie.pageUrl }
        val next = if (exists) {
            cur.filterNot { it.id == movie.id || it.pageUrl == movie.pageUrl }
        } else {
            (listOf(movie) + cur).take(120)
        }
        _likedMovies.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("liked_movies_json", encodeMovies(next)).apply()
        return !exists
    }

    fun isMovieLiked(movie: MovieItem): Boolean {
        return _likedMovies.value.any { it.id == movie.id || it.pageUrl == movie.pageUrl }
    }

    fun toggleWatchlist(context: Context, movie: MovieItem): Boolean {
        ensureLoaded(context)
        val cur = _watchlist.value
        val exists = cur.any { it.id == movie.id || it.pageUrl == movie.pageUrl }
        val next = if (exists) {
            cur.filterNot { it.id == movie.id || it.pageUrl == movie.pageUrl }
        } else {
            (listOf(movie) + cur).take(80)
        }
        _watchlist.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("watchlist_json", encodeMovies(next)).apply()
        return !exists
    }

    fun isInWatchlist(movie: MovieItem): Boolean {
        return _watchlist.value.any { it.id == movie.id || it.pageUrl == movie.pageUrl }
    }

    fun saveDownloadedMovie(context: Context, record: DownloadedMovieRecord) {
        ensureLoaded(context)
        val next = (listOf(record) + _downloadedMovies.value.filterNot {
            it.movie.id == record.movie.id || it.movie.pageUrl == record.movie.pageUrl
        }).take(60)
        _downloadedMovies.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("downloaded_movies_json", encodeDownloads(next)).apply()
    }

    fun getDownloadedMovie(movie: MovieItem): DownloadedMovieRecord? {
        return _downloadedMovies.value.firstOrNull {
            it.movie.id == movie.id || it.movie.pageUrl == movie.pageUrl
        }
    }

    fun deleteDownloadedMovie(context: Context, movie: MovieItem): Boolean {
        ensureLoaded(context)
        val target = getDownloadedMovie(movie) ?: return false
        val appCtx = context.applicationContext
        runCatching {
            if (target.videoFilePath.isNotBlank()) File(target.videoFilePath).delete()
        }
        runCatching {
            if (target.subtitleFilePath.isNotBlank()) File(target.subtitleFilePath).delete()
        }
        runCatching {
            if (target.publicVideoUri.isNotBlank()) {
                appCtx.contentResolver.delete(Uri.parse(target.publicVideoUri), null, null)
            }
        }
        runCatching {
            if (target.publicSubtitleUri.isNotBlank()) {
                appCtx.contentResolver.delete(Uri.parse(target.publicSubtitleUri), null, null)
            }
        }
        val next = _downloadedMovies.value.filterNot {
            it.movie.id == movie.id || it.movie.pageUrl == movie.pageUrl
        }
        _downloadedMovies.value = next
        appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("downloaded_movies_json", encodeDownloads(next)).apply()
        return true
    }

    fun isSeriesOrEpisodeItem(movie: MovieItem): Boolean {
        if (movie.isSeries) return true
        val src = movie.sourceId.lowercase()
        if (src.contains("series") || src.contains("_tv")) return true
        val idLow = movie.id.lowercase()
        if (Regex("""_s\d+e\d+$""").containsMatchIn(idLow)) return true
        val u = movie.pageUrl.lowercase()
        if (u.contains("/sdarot") || u.contains("/tvshows/") || u.contains("/series/") ||
            u.contains("/episodes/") || u.contains("/seasons/")
        ) return true
        if (movie.title.contains("עונה ") && movie.title.contains("פרק ")) return true
        return false
    }

    fun saveWatchProgress(
        context: Context,
        movie: MovieItem,
        positionSec: Long,
        durationSec: Long,
        serverIndex: Int = 0,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0
    ) {
        if (isSeriesOrEpisodeItem(movie)) {
            OmniBeatSeriesStore.updateActiveEpisodeProgress(
                context = context,
                episodeMovie = movie,
                positionSec = positionSec,
                durationSec = durationSec,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber
            )
            return
        }
        ensureLoaded(context)
        val entry = MovieContinueEntry(
            movie = movie.copy(isSeries = false),
            positionSec = positionSec.coerceAtLeast(0L),
            durationSec = durationSec.coerceAtLeast(0L),
            serverIndex = serverIndex,
            updatedAtMs = System.currentTimeMillis()
        )
        val next = (listOf(entry) + _continueWatching.value.filterNot {
            it.movie.id == movie.id || it.movie.pageUrl == movie.pageUrl || isSeriesOrEpisodeItem(it.movie)
        }).take(25)
        _continueWatching.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("continue_json", encodeContinue(next)).apply()
    }

    fun removeContinueEntry(context: Context, movieId: String) {
        ensureLoaded(context)
        val next = _continueWatching.value.filterNot { it.movie.id == movieId }
        _continueWatching.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("continue_json", encodeContinue(next)).apply()
    }

    fun updateSubtitleStyle(context: Context, transform: (MovieSubtitleStylePrefs) -> MovieSubtitleStylePrefs) {
        ensureLoaded(context)
        val next = transform(_subtitleStyle.value)
        _subtitleStyle.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("sub_enabled", next.enabled)
            .putFloat("sub_size", next.fontSizeSp)
            .putLong("sub_color", next.textColorArgb)
            .putFloat("sub_bg_alpha", next.bgAlpha)
            .putFloat("sub_bottom_dp", next.bottomPaddingDp)
            .putLong("sub_offset_ms", next.syncOffsetMs)
            .apply()
    }

    fun updateDisplayPrefs(context: Context, transform: (CinemaDisplayPrefs) -> CinemaDisplayPrefs) {
        ensureLoaded(context)
        val raw = transform(_displayPrefs.value)
        val next = raw.copy(
            warmthIntensity = raw.warmthIntensity.coerceIn(0f, 0.85f),
            extraDimAlpha = raw.extraDimAlpha.coerceIn(0f, 0.72f),
            contrast = raw.contrast.coerceIn(0.70f, 1.45f),
            saturation = raw.saturation.coerceIn(0.50f, 1.55f),
            playerBrightness = if (raw.playerBrightness < 0f) -1f else raw.playerBrightness.coerceIn(0.05f, 1.0f),
            audioBoostPercent = raw.audioBoostPercent.coerceIn(100, 200),
            seekStepSec = raw.seekStepSec.coerceIn(5L, 30L),
            skipIntroSec = raw.skipIntroSec.coerceIn(30L, 180L),
            defaultPlaybackSpeed = raw.defaultPlaybackSpeed.coerceIn(0.5f, 2.0f)
        )
        _displayPrefs.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("disp_preset", next.preset.name)
            .putBoolean("disp_auto_night", next.autoNightSchedule)
            .putFloat("disp_warmth", next.warmthIntensity)
            .putFloat("disp_extra_dim", next.extraDimAlpha)
            .putFloat("disp_contrast", next.contrast)
            .putFloat("disp_saturation", next.saturation)
            .putFloat("disp_brightness", next.playerBrightness)
            .putInt("disp_audio_boost", next.audioBoostPercent)
            .putLong("disp_seek_step", next.seekStepSec)
            .putLong("disp_skip_intro", next.skipIntroSec)
            .putFloat("disp_def_speed", next.defaultPlaybackSpeed)
            .putBoolean("disp_mirror_flip", next.videoMirrorFlip)
            .putString("disp_orient_mode", next.orientationMode.name)
            .putBoolean("disp_hp_enabled", next.headphoneGesturesEnabled)
            .putBoolean("disp_hp_pause_disc", next.pauseOnHeadphoneDisconnect)
            .putBoolean("disp_hp_resume_reconn", next.resumeOnHeadphoneReconnect)
            .putString("disp_hp_double", next.headphoneDoubleTapAction.name)
            .putString("disp_hp_triple", next.headphoneTripleTapAction.name)
            .putBoolean("disp_hold_2x", next.holdTo2xEnabled)
            .putBoolean("disp_horiz_seek", next.horizontalSwipeSeekEnabled)
            .putBoolean("disp_ds_master", next.movieDataSaverEnabled)
            .putBoolean("disp_ds_skip_bg_probe", next.dataSaverSkipBgStreamProbing)
            .putBoolean("disp_ds_smart_prefetch", next.dataSaverSmartPrefetch)
            .putBoolean("disp_ds_lite_srv_scan", next.dataSaverLiteServerScan)
            .putBoolean("disp_ds_opt_posters", next.dataSaverOptimizePosters)
            .putBoolean("disp_ds_smart_quality", next.dataSaverSmartQuality)
            .putBoolean("disp_ds_smart_web_cache", next.dataSaverSmartWebCache)
            .apply()
    }

    fun addSceneBookmark(context: Context, movieKey: String, positionSec: Long, label: String = ""): MovieSceneBookmark {
        ensureLoaded(context)
        val cleanKey = movieKey.trim().trimEnd('/').lowercase()
        val safeSec = positionSec.coerceAtLeast(0L)
        val curMap = _sceneBookmarks.value.toMutableMap()
        val existing = curMap[cleanKey].orEmpty()
        val bm = MovieSceneBookmark(
            id = "bm_${System.currentTimeMillis()}_$safeSec",
            positionSec = safeSec,
            label = label.trim()
        )
        val updatedList = (existing.filterNot { kotlin.math.abs(it.positionSec - safeSec) <= 2L } + bm)
            .sortedBy { it.positionSec }
            .takeLast(20)
        curMap[cleanKey] = updatedList
        _sceneBookmarks.value = curMap
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("scene_bookmarks_json", encodeSceneBookmarks(curMap)).apply()
        return bm
    }

    fun removeSceneBookmark(context: Context, movieKey: String, bookmarkId: String) {
        ensureLoaded(context)
        val cleanKey = movieKey.trim().trimEnd('/').lowercase()
        val curMap = _sceneBookmarks.value.toMutableMap()
        val nextList = curMap[cleanKey].orEmpty().filterNot { it.id == bookmarkId }
        if (nextList.isEmpty()) curMap.remove(cleanKey) else curMap[cleanKey] = nextList
        _sceneBookmarks.value = curMap
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("scene_bookmarks_json", encodeSceneBookmarks(curMap)).apply()
    }

    private fun encodeSceneBookmarks(map: Map<String, List<MovieSceneBookmark>>): String {
        val root = JSONObject()
        map.entries.take(40).forEach { (k, list) ->
            val arr = JSONArray()
            list.forEach { bm ->
                arr.put(JSONObject().apply {
                    put("id", bm.id)
                    put("pos", bm.positionSec)
                    put("lbl", bm.label)
                    put("ts", bm.createdAtMs)
                })
            }
            root.put(k, arr)
        }
        return root.toString()
    }

    private fun decodeSceneBookmarks(raw: String): Map<String, List<MovieSceneBookmark>> = runCatching {
        val root = JSONObject(raw)
        val out = LinkedHashMap<String, List<MovieSceneBookmark>>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val arr = root.optJSONArray(k) ?: continue
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    val pos = o.optLong("pos", -1L)
                    if (id.isNotBlank() && pos >= 0L) {
                        add(MovieSceneBookmark(id, pos, o.optString("lbl"), o.optLong("ts", 0L)))
                    }
                }
            }
            if (list.isNotEmpty()) out[k] = list.sortedBy { it.positionSec }
        }
        out
    }.getOrDefault(emptyMap())

    fun applyLightingPreset(context: Context, preset: CinemaLightingPreset) {
        updateDisplayPrefs(context) { cur ->
            cur.copy(
                preset = preset,
                warmthIntensity = preset.warmth,
                extraDimAlpha = preset.extraDim,
                contrast = preset.contrast,
                saturation = preset.saturation,
                playerBrightness = preset.targetBrightness
            )
        }
    }

    private fun persistCustomSources(context: Context, custom: List<MovieSourceSite>, activeId: String) {
        val arr = JSONArray()
        custom.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("baseUrl", s.baseUrl)
                put("lang", s.languageTag)
            })
        }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("custom_sources", arr.toString())
            .putString("active_source_id", activeId)
            .apply()
    }

    private fun decodeSources(raw: String): List<MovieSourceSite> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("baseUrl").trim()
                if (url.isNotBlank()) {
                    add(MovieSourceSite(o.optString("id"), o.optString("name"), url, o.optString("lang", "CUSTOM"), false))
                }
            }
        }
    }.getOrDefault(emptyList())

    private fun encodeMovie(m: MovieItem): JSONObject = JSONObject().apply {
        put("id", m.id)
        put("title", m.title)
        put("originalTitle", m.originalTitle)
        put("pageUrl", m.pageUrl)
        put("posterUrl", m.posterUrl)
        put("backdropUrl", m.backdropUrl)
        put("year", m.year)
        put("rating", m.rating)
        put("quality", m.quality)
        put("durationLabel", m.durationLabel)
        put("synopsis", m.synopsis)
        put("sourceId", m.sourceId)
        put("isSeries", m.isSeries)
        put("genres", JSONArray(m.genres))
    }

    private fun decodeMovie(o: JSONObject): MovieItem? {
        val page = o.optString("pageUrl").trim()
        val title = o.optString("title").trim()
        if (page.isBlank() || title.isBlank()) return null
        val gArr = o.optJSONArray("genres")
        val genres = buildList {
            if (gArr != null) {
                for (i in 0 until gArr.length()) {
                    val v = gArr.optString(i).trim()
                    if (v.isNotBlank()) add(v)
                }
            }
        }
        return MovieItem(
            id = o.optString("id").ifBlank { page.hashCode().toString() },
            title = title,
            originalTitle = o.optString("originalTitle"),
            pageUrl = page,
            posterUrl = o.optString("posterUrl"),
            backdropUrl = o.optString("backdropUrl"),
            year = o.optString("year"),
            rating = o.optString("rating"),
            quality = o.optString("quality", "HD"),
            durationLabel = o.optString("durationLabel"),
            synopsis = o.optString("synopsis"),
            genres = genres,
            sourceId = o.optString("sourceId", "dooplay_milly"),
            isSeries = o.optBoolean("isSeries", false)
        )
    }

    private fun encodeMovies(list: List<MovieItem>): String {
        val arr = JSONArray()
        list.forEach { arr.put(encodeMovie(it)) }
        return arr.toString()
    }

    private fun decodeMovies(raw: String): List<MovieItem> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { decodeMovie(it)?.let { m -> add(m) } }
            }
        }
    }.getOrDefault(emptyList())

    private fun encodeDownloads(list: List<DownloadedMovieRecord>): String {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(JSONObject().apply {
                put("movie", encodeMovie(r.movie))
                put("videoPath", r.videoFilePath)
                put("publicVideoUri", r.publicVideoUri)
                put("subPath", r.subtitleFilePath)
                put("publicSubUri", r.publicSubtitleUri)
                put("subLabel", r.subtitleLabel)
                put("withSubs", r.includesSubtitles)
                put("embeddedSubs", r.hasEmbeddedSubtitles)
                put("hardcodedSubs", r.hasHardcodedSubtitles)
                put("sizeBytes", r.sizeBytes)
                put("ts", r.downloadedAtMs)
            })
        }
        return arr.toString()
    }

    private fun decodeDownloads(raw: String): List<DownloadedMovieRecord> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val m = o.optJSONObject("movie")?.let { decodeMovie(it) } ?: continue
                add(
                    DownloadedMovieRecord(
                        movie = m,
                        videoFilePath = o.optString("videoPath"),
                        publicVideoUri = o.optString("publicVideoUri"),
                        subtitleFilePath = o.optString("subPath"),
                        publicSubtitleUri = o.optString("publicSubUri"),
                        subtitleLabel = o.optString("subLabel"),
                        includesSubtitles = o.optBoolean("withSubs", false),
                        hasEmbeddedSubtitles = o.optBoolean("embeddedSubs", false),
                        hasHardcodedSubtitles = o.optBoolean("hardcodedSubs", false),
                        sizeBytes = o.optLong("sizeBytes", 0L),
                        downloadedAtMs = o.optLong("ts", 0L)
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun encodeContinue(list: List<MovieContinueEntry>): String {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(JSONObject().apply {
                put("movie", encodeMovie(e.movie))
                put("pos", e.positionSec)
                put("dur", e.durationSec)
                put("srv", e.serverIndex)
                put("ts", e.updatedAtMs)
            })
        }
        return arr.toString()
    }

    private fun decodeContinue(raw: String): List<MovieContinueEntry> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val m = o.optJSONObject("movie")?.let { decodeMovie(it) } ?: continue
                add(MovieContinueEntry(m, o.optLong("pos", 0L), o.optLong("dur", 0L), o.optInt("srv", 0), o.optLong("ts", 0L)))
            }
        }
    }.getOrDefault(emptyList())
}

// =====================================================================
// MULTI-SOURCE PUBLIC SUBTITLE STREAMING ENGINE (10 Keyless Sources + Manual Search + Hebrew Auto-Translate)
// Sources: Wizdom API, Wizdom Stremio v2, OpenSubtitles v3, OpenSubtitles REST,
//          YIFY Subtitles (yifysubtitles.ch / yts-subs.com), Podnapisi, SubSource API,
//          Gestdown (Addic7ed TV API), SubHero Stremio, OpenSubtitles Stremio Mirror.
// =====================================================================
object OmniBeatSubtitleSourcesEngine {

    private val subHttp: OkHttpClient by lazy {
        val disp = Dispatcher().apply {
            maxRequests = 40
            maxRequestsPerHost = 8
        }
        OkHttpClient.Builder()
            .dispatcher(disp)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(11, TimeUnit.SECONDS)
            .callTimeout(14, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectionPool(ConnectionPool(16, 90, TimeUnit.SECONDS))
            .build()
    }

    private val parsedCache = ConcurrentHashMap<String, List<MovieSubtitleCue>>()
    private val failedUrlTimestamps = ConcurrentHashMap<String, Long>()
    private const val FAILED_COOLDOWN_MS = 3 * 60 * 1000L

    fun isRecentlyFailed(url: String): Boolean {
        val ts = failedUrlTimestamps[url.trim()] ?: return false
        if (System.currentTimeMillis() - ts > FAILED_COOLDOWN_MS) {
            failedUrlTimestamps.remove(url.trim())
            return false
        }
        return true
    }

    suspend fun searchPublicSubtitles(
        imdbId: String,
        tmdbId: String,
        originalTitle: String = "",
        hebrewTitle: String = "",
        isSeries: Boolean = false,
        seasonNumber: Int = 1,
        episodeNumber: Int = 1
    ): List<MovieSubtitleTrack> = withContext(Dispatchers.IO) {
        val cleanImdb = imdbId.trim().takeIf { it.startsWith("tt") }.orEmpty()
        val cleanTmdb = tmdbId.trim().takeIf { it.all { ch -> ch.isDigit() } && it.length >= 2 }.orEmpty()
        val bestTitle = originalTitle.trim().ifBlank { hebrewTitle.trim() }
        if (cleanImdb.isBlank() && cleanTmdb.isBlank() && bestTitle.length < 2) return@withContext emptyList()

        val collected = coroutineScope {
            val jobs = listOf(
                async { if (cleanImdb.isNotBlank()) fetchFromWizdom(cleanImdb, isSeries, seasonNumber, episodeNumber) else emptyList() },
                async { if (cleanImdb.isNotBlank()) fetchFromWizdomStremioAddon(cleanImdb, isSeries, seasonNumber, episodeNumber) else emptyList() },
                async { if (cleanImdb.isNotBlank()) fetchFromOpenSubtitlesV3(cleanImdb, isSeries, seasonNumber, episodeNumber) else emptyList() },
                async { if (cleanImdb.isNotBlank()) fetchFromOpenSubtitlesRest(cleanImdb, "heb", isSeries, seasonNumber, episodeNumber) else emptyList() },
                async { if (cleanImdb.isNotBlank()) fetchFromOpenSubtitlesRest(cleanImdb, "eng", isSeries, seasonNumber, episodeNumber) else emptyList() },
                async { if (cleanImdb.isNotBlank() && !isSeries) fetchFromYifySubtitles(cleanImdb) else emptyList() },
                async { if (bestTitle.length >= 2) fetchFromPodnapisi(bestTitle, isSeries, seasonNumber, episodeNumber) else emptyList() },
                async { if (bestTitle.length >= 2 || cleanImdb.isNotBlank()) fetchFromSubSource(bestTitle, cleanImdb, isSeries, seasonNumber) else emptyList() },
                async { if (isSeries && bestTitle.length >= 2) fetchFromGestdown(bestTitle, seasonNumber, episodeNumber) else emptyList() },
                async { if (cleanImdb.isNotBlank()) fetchFromSubHeroStremio(cleanImdb, isSeries, seasonNumber, episodeNumber) else emptyList() },
                async { if (cleanImdb.isNotBlank()) fetchFromOpenSubtitlesMirrorStremio(cleanImdb, isSeries, seasonNumber, episodeNumber) else emptyList() }
            )
            jobs.awaitAll().flatten()
        }

        finalizeSubtitleResults(collected)
    }

    /**
     * Manual subtitle search by free-text title (for rare movies/series or alternate spellings).
     */
    suspend fun searchSubtitlesByQuery(
        query: String,
        isSeries: Boolean = false,
        seasonNumber: Int = 1,
        episodeNumber: Int = 1
    ): List<MovieSubtitleTrack> = withContext(Dispatchers.IO) {
        val cleanQ = query.trim()
        if (cleanQ.length < 2) return@withContext emptyList()

        val collected = coroutineScope {
            val jobs = listOf(
                async { fetchFromPodnapisi(cleanQ, isSeries, seasonNumber, episodeNumber) },
                async { fetchFromSubSource(cleanQ, "", isSeries, seasonNumber) },
                async { fetchFromOpenSubtitlesRestByQuery(cleanQ, "heb", isSeries, seasonNumber, episodeNumber) },
                async { fetchFromOpenSubtitlesRestByQuery(cleanQ, "eng", isSeries, seasonNumber, episodeNumber) },
                async { if (isSeries) fetchFromGestdown(cleanQ, seasonNumber, episodeNumber) else emptyList() }
            )
            jobs.awaitAll().flatten()
        }
        finalizeSubtitleResults(collected)
    }

    private fun finalizeSubtitleResults(collected: List<MovieSubtitleTrack>): List<MovieSubtitleTrack> {
        val unique = collected
            .filter {
                (it.url.startsWith("http", ignoreCase = true) || it.url.startsWith("subsource://", ignoreCase = true)) &&
                    (it.url.startsWith("subsource://", true) || !MovieSubtitleParser.isThumbnailOrNonSubtitleUrl(it.url)) &&
                    !isRecentlyFailed(it.url)
            }
            .distinctBy { it.url.trim().lowercase() }

        val hebrewTracks = unique.filter { isHebrewLang(it.language) }.take(20)
        val englishTracks = unique.filter { isEnglishLang(it.language) }.take(8)
        return (hebrewTracks + englishTracks).take(26)
    }

    suspend fun downloadAndParseSubtitle(
        url: String,
        label: String = "כתוביות אונליין",
        language: String = "he",
        referer: String = "",
        extraHeaders: Map<String, String> = emptyMap()
    ): MovieSubtitleTrack? = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return@withContext null

        parsedCache[cleanUrl]?.takeIf { it.isNotEmpty() }?.let { cachedCues ->
            return@withContext MovieSubtitleTrack(
                id = "sub_${cleanUrl.hashCode()}",
                label = label,
                language = language,
                url = cleanUrl,
                cues = cachedCues,
                isFromSource = true
            )
        }

        if (isRecentlyFailed(cleanUrl)) return@withContext null

        // Resolve lazy SubSource download token on demand
        val resolvedTargetUrl = if (cleanUrl.startsWith("subsource://", ignoreCase = true)) {
            resolveSubSourceDownloadUrl(cleanUrl) ?: run {
                failedUrlTimestamps[cleanUrl] = System.currentTimeMillis()
                return@withContext null
            }
        } else {
            if (MovieSubtitleParser.isThumbnailOrNonSubtitleUrl(cleanUrl)) {
                failedUrlTimestamps[cleanUrl] = System.currentTimeMillis()
                return@withContext null
            }
            cleanUrl
        }

        val candidateUrls = buildList {
            add(resolvedTargetUrl)
            if (resolvedTargetUrl.contains("wizdom.xyz/api/files/sub/", ignoreCase = true)) {
                add(resolvedTargetUrl.replace("/api/files/sub/", "/files/sub/", ignoreCase = true))
            } else if (resolvedTargetUrl.contains("wizdom.xyz/files/sub/", ignoreCase = true)) {
                add(resolvedTargetUrl.replace("/files/sub/", "/api/files/sub/", ignoreCase = true))
            }
            if (resolvedTargetUrl.contains("opensubtitles.org", ignoreCase = true) && resolvedTargetUrl.endsWith(".gz", ignoreCase = true)) {
                add(resolvedTargetUrl.removeSuffix(".gz"))
            }
        }.distinct()

        for (u in candidateUrls) {
            val effRef = when {
                u.contains("yifysubtitles", true) -> "https://yifysubtitles.ch/"
                u.contains("yts-subs", true) -> "https://yts-subs.com/"
                u.contains("podnapisi.net", true) -> "https://www.podnapisi.net/"
                u.contains("subsource.net", true) -> "https://subsource.net/"
                u.contains("gestdown.info", true) -> "https://api.gestdown.info/"
                else -> referer
            }
            val bytes = httpGetBytes(u, referer = effRef, extraHeaders = extraHeaders)
                ?: (if (extraHeaders.isNotEmpty()) httpGetBytes(u, referer = effRef) else null)
                ?: continue
            val text = decodeSubtitlePayload(bytes)
            if (text.isBlank() || MovieSubtitleParser.isHtmlOrJsonPayload(text)) continue
            val cues = MovieSubtitleParser.parse(text)
            if (cues.isNotEmpty()) {
                parsedCache[cleanUrl] = cues
                failedUrlTimestamps.remove(cleanUrl)
                return@withContext MovieSubtitleTrack(
                    id = "sub_${cleanUrl.hashCode()}",
                    label = label,
                    language = language,
                    url = cleanUrl,
                    cues = cues,
                    isFromSource = true
                )
            }
        }

        failedUrlTimestamps[cleanUrl] = System.currentTimeMillis()
        null
    }

    /**
     * Translates any loaded subtitle track (e.g. English) into natural Hebrew on the fly,
     * preserving exact timestamps for every single cue!
     */
    suspend fun translateTrackToHebrew(
        track: MovieSubtitleTrack,
        onProgressPct: (Int) -> Unit = {}
    ): MovieSubtitleTrack? = withContext(Dispatchers.IO) {
        val srcCues = track.cues
        if (srcCues.isEmpty()) return@withContext null

        val batchSize = 24
        val batches = srcCues.chunked(batchSize)
        val totalBatches = batches.size
        val doneBatches = AtomicInteger(0)
        val sep = "\n@@@\n"

        val translatedCues = coroutineScope {
            batches.chunked(4).flatMap { wave ->
                wave.map { batch ->
                    async(Dispatchers.IO) {
                        val joined = batch.joinToString(sep) { it.text.replace("\n", " | ") }
                        val translated = translateBatchToHebrew(joined)
                        val parts = translated?.split(Regex("""\s*@@@\s*"""))
                        val pct = ((doneBatches.incrementAndGet() * 100) / totalBatches).coerceIn(1, 99)
                        onProgressPct(pct)
                        if (parts != null && parts.size == batch.size) {
                            batch.mapIndexed { i, cue ->
                                cue.copy(text = parts[i].replace(" | ", "\n").trim().ifBlank { cue.text })
                            }
                        } else {
                            // Fallback per-line when separator count differs slightly
                            val lines = translated?.lines()?.map { it.trim() }?.filter { it.isNotBlank() && it != "@@@" }.orEmpty()
                            if (lines.size == batch.size) {
                                batch.mapIndexed { i, cue -> cue.copy(text = lines[i].replace(" | ", "\n")) }
                            } else {
                                batch
                            }
                        }
                    }
                }.awaitAll().flatten()
            }
        }

        onProgressPct(100)
        val hebrewCount = translatedCues.count { c -> c.text.any { it in '\u0590'..'\u05FF' } }
        if (hebrewCount == 0) return@withContext null

        MovieSubtitleTrack(
            id = "tr_he_${track.id}_${System.currentTimeMillis()}",
            label = "עברית (מתורגם אוטומטית) • ${track.label.substringAfter("• ").take(24)}",
            language = "he",
            url = "",
            cues = translatedCues,
            isFromSource = false
        )
    }

    private fun translateBatchToHebrew(text: String): String? {
        if (text.isBlank()) return null
        return runCatching {
            val enc = URLEncoder.encode(text, "UTF-8")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=iw&dt=t&q=$enc"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DooPlayMoviesRepository.MOBILE_UA)
                .header("Accept", "application/json")
                .build()
            subHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val raw = resp.body?.string().orEmpty()
                val root = JSONArray(raw)
                val segs = root.optJSONArray(0) ?: return@use null
                val sb = StringBuilder()
                for (i in 0 until segs.length()) {
                    val seg = segs.optJSONArray(i) ?: continue
                    val piece = seg.optString(0)
                    if (piece.isNotEmpty() && piece != "null") sb.append(piece)
                }
                sb.toString().takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    private fun fetchFromWizdom(
        imdbId: String,
        isSeries: Boolean = false,
        seasonNumber: Int = 1,
        episodeNumber: Int = 1
    ): List<MovieSubtitleTrack> {
        val sNum = seasonNumber.coerceAtLeast(1)
        val eNum = episodeNumber.coerceAtLeast(1)
        val endpoints = if (isSeries) {
            listOf(
                "https://wizdom.xyz/api/search?action=by_id&imdb=$imdbId&season=$sNum&episode=$eNum",
                "https://wizdom.xyz/api/releases/$imdbId"
            )
        } else {
            listOf(
                "https://wizdom.xyz/api/releases/$imdbId",
                "https://wizdom.xyz/api/search?action=by_id&imdb=$imdbId"
            )
        }
        for (ep in endpoints) {
            val raw = httpGetString(ep, referer = "https://wizdom.xyz/") ?: continue
            val trimmed = raw.trim()
            if (!trimmed.startsWith("[") && !trimmed.startsWith("{")) continue
            val parsed = runCatching {
                val arr = if (trimmed.startsWith("[")) {
                    JSONArray(trimmed)
                } else {
                    val obj = JSONObject(trimmed)
                    obj.optJSONArray("subs") ?: obj.optJSONArray("results") ?: obj.optJSONArray("data") ?: JSONArray()
                }
                buildList {
                    for (i in 0 until arr.length().coerceAtMost(8)) {
                        val o = arr.optJSONObject(i) ?: continue
                        val subId = o.optString("id").ifBlank { o.optInt("id", 0).takeIf { it > 0 }?.toString().orEmpty() }.trim()
                        if (subId.isBlank() || subId == "0") continue
                        val rel = o.optString("versioname")
                            .ifBlank { o.optString("version") }
                            .ifBlank { o.optString("release") }
                            .trim()
                            .take(36)
                        val lbl = if (rel.isNotBlank()) "עברית • Wizdom ($rel)" else "עברית • Wizdom #${i + 1}"
                        add(
                            MovieSubtitleTrack(
                                id = "wizdom_$subId",
                                label = lbl,
                                language = "he",
                                url = "https://wizdom.xyz/api/files/sub/$subId",
                                isFromSource = true
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    private fun fetchFromWizdomStremioAddon(imdbId: String, isSeries: Boolean, seasonNumber: Int = 1, episodeNumber: Int = 1): List<MovieSubtitleTrack> {
        val sNum = seasonNumber.coerceAtLeast(1)
        val eNum = episodeNumber.coerceAtLeast(1)
        val ep = if (isSeries) {
            "https://4b139a4b7f94-wizdom-stremio-v2.baby-beamup.club/subtitles/series/$imdbId:$sNum:$eNum.json"
        } else {
            "https://4b139a4b7f94-wizdom-stremio-v2.baby-beamup.club/subtitles/movie/$imdbId.json"
        }
        val raw = httpGetString(ep) ?: return emptyList()
        return runCatching {
            val arr = JSONObject(raw).optJSONArray("subtitles") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length().coerceAtMost(6)) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.optString("url").trim()
                    if (!u.startsWith("http", ignoreCase = true)) continue
                    val rel = o.optString("title").ifBlank { o.optString("id") }.trim().take(32)
                    val lbl = if (rel.isNotBlank() && !rel.startsWith("http")) "עברית • Wizdom ($rel)" else "עברית • Wizdom #${i + 1}"
                    add(
                        MovieSubtitleTrack(
                            id = "wizdom_st_${o.optString("id").ifBlank { i.toString() }}",
                            label = lbl,
                            language = "he",
                            url = u,
                            isFromSource = true
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchFromOpenSubtitlesRest(
        imdbId: String,
        subLang3: String,
        isSeries: Boolean = false,
        seasonNumber: Int = 1,
        episodeNumber: Int = 1
    ): List<MovieSubtitleTrack> {
        val numId = imdbId.removePrefix("tt").trimStart('0').ifBlank { return emptyList() }
        val ep = if (isSeries) {
            "https://rest.opensubtitles.org/search/episode-${episodeNumber.coerceAtLeast(1)}/imdbid-$numId/season-${seasonNumber.coerceAtLeast(1)}/sublanguageid-$subLang3"
        } else {
            "https://rest.opensubtitles.org/search/imdbid-$numId/sublanguageid-$subLang3"
        }
        return parseOpenSubtitlesRestEndpoint(ep, subLang3)
    }

    private fun fetchFromOpenSubtitlesRestByQuery(
        query: String,
        subLang3: String,
        isSeries: Boolean,
        seasonNumber: Int,
        episodeNumber: Int
    ): List<MovieSubtitleTrack> {
        val enc = URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
        val ep = if (isSeries) {
            "https://rest.opensubtitles.org/search/episode-${episodeNumber.coerceAtLeast(1)}/query-$enc/season-${seasonNumber.coerceAtLeast(1)}/sublanguageid-$subLang3"
        } else {
            "https://rest.opensubtitles.org/search/query-$enc/sublanguageid-$subLang3"
        }
        return parseOpenSubtitlesRestEndpoint(ep, subLang3)
    }

    private fun parseOpenSubtitlesRestEndpoint(ep: String, subLang3: String): List<MovieSubtitleTrack> {
        val raw = httpGetString(
            ep,
            extraHeaders = mapOf(
                "X-User-Agent" to "TemporaryUserAgent",
                "User-Agent" to "TemporaryUserAgent"
            )
        ) ?: return emptyList()
        val trimmed = raw.trim()
        if (!trimmed.startsWith("[")) return emptyList()
        return runCatching {
            val arr = JSONArray(trimmed)
            val lang2 = if (subLang3 == "heb") "he" else "en"
            val langTitle = if (subLang3 == "heb") "עברית" else "English"
            val candidates = mutableListOf<Pair<Int, MovieSubtitleTrack>>()
            for (i in 0 until arr.length().coerceAtMost(24)) {
                val o = arr.optJSONObject(i) ?: continue
                val fmt = o.optString("SubFormat").lowercase()
                if (fmt.isNotBlank() && fmt != "srt" && fmt != "vtt" && fmt != "webvtt") continue
                val dl = o.optString("SubDownloadLink").trim()
                if (!dl.startsWith("http", ignoreCase = true)) continue
                val count = o.optString("SubDownloadsCnt").toIntOrNull() ?: o.optInt("SubDownloadsCnt", 0)
                val rel = o.optString("MovieReleaseName").trim().take(32)
                val lbl = if (rel.isNotBlank()) "$langTitle • OpenSubtitles ($rel)" else "$langTitle • OpenSubtitles #${i + 1}"
                candidates.add(
                    count to MovieSubtitleTrack(
                        id = "osrest_${subLang3}_${o.optString("IDSubtitleFile").ifBlank { i.toString() }}",
                        label = lbl,
                        language = lang2,
                        url = dl,
                        isFromSource = true
                    )
                )
            }
            candidates.sortedByDescending { it.first }.map { it.second }.take(5)
        }.getOrDefault(emptyList())
    }

    private fun fetchFromOpenSubtitlesV3(imdbId: String, isSeries: Boolean, seasonNumber: Int = 1, episodeNumber: Int = 1): List<MovieSubtitleTrack> {
        val sNum = seasonNumber.coerceAtLeast(1)
        val eNum = episodeNumber.coerceAtLeast(1)
        val ep = if (isSeries) {
            "https://opensubtitles-v3.strem.io/subtitles/series/$imdbId:$sNum:$eNum.json"
        } else {
            "https://opensubtitles-v3.strem.io/subtitles/movie/$imdbId.json"
        }
        return parseStremioSubtitlesJson(ep, "OpenSubtitles v3", "osv3")
    }

    private fun fetchFromSubHeroStremio(imdbId: String, isSeries: Boolean, seasonNumber: Int = 1, episodeNumber: Int = 1): List<MovieSubtitleTrack> {
        val sNum = seasonNumber.coerceAtLeast(1)
        val eNum = episodeNumber.coerceAtLeast(1)
        val ep = if (isSeries) {
            "https://subhero.onrender.com/subtitles/series/$imdbId:$sNum:$eNum.json"
        } else {
            "https://subhero.onrender.com/subtitles/movie/$imdbId.json"
        }
        return parseStremioSubtitlesJson(ep, "SubHero", "subhero")
    }

    private fun fetchFromOpenSubtitlesMirrorStremio(imdbId: String, isSeries: Boolean, seasonNumber: Int = 1, episodeNumber: Int = 1): List<MovieSubtitleTrack> {
        val sNum = seasonNumber.coerceAtLeast(1)
        val eNum = episodeNumber.coerceAtLeast(1)
        val ep = if (isSeries) {
            "https://opensubtitles.stremio.homes/subtitles/series/$imdbId:$sNum:$eNum.json"
        } else {
            "https://opensubtitles.stremio.homes/subtitles/movie/$imdbId.json"
        }
        return parseStremioSubtitlesJson(ep, "OpenSubtitles Pro", "ospro")
    }

    private fun parseStremioSubtitlesJson(endpointUrl: String, sourceTag: String, idPrefix: String): List<MovieSubtitleTrack> {
        val raw = httpGetString(endpointUrl) ?: return emptyList()
        return runCatching {
            val arr = JSONObject(raw).optJSONArray("subtitles") ?: return@runCatching emptyList()
            val heOut = mutableListOf<MovieSubtitleTrack>()
            val enOut = mutableListOf<MovieSubtitleTrack>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val u = o.optString("url").trim()
                if (!u.startsWith("http", ignoreCase = true)) continue
                val rawLang = o.optString("lang").lowercase().trim()
                when {
                    isHebrewLang(rawLang) && heOut.size < 5 -> {
                        heOut.add(
                            MovieSubtitleTrack(
                                id = "${idPrefix}_he_${o.optString("id").ifBlank { i.toString() }}",
                                label = "עברית • $sourceTag #${heOut.size + 1}",
                                language = "he",
                                url = u,
                                isFromSource = true
                            )
                        )
                    }
                    isEnglishLang(rawLang) && enOut.size < 3 -> {
                        enOut.add(
                            MovieSubtitleTrack(
                                id = "${idPrefix}_en_${o.optString("id").ifBlank { i.toString() }}",
                                label = "English • $sourceTag #${enOut.size + 1}",
                                language = "en",
                                url = u,
                                isFromSource = true
                            )
                        )
                    }
                }
            }
            heOut + enOut
        }.getOrDefault(emptyList())
    }

    /**
     * YIFY Subtitles (yifysubtitles.ch / yts-subs.com) — massive keyless Hebrew & English movie archive.
     */
    private fun fetchFromYifySubtitles(imdbId: String): List<MovieSubtitleTrack> {
        val hosts = listOf("https://yifysubtitles.ch", "https://yts-subs.com")
        for (base in hosts) {
            val html = httpGetString("$base/movie-imdb/$imdbId", referer = "$base/") ?: continue
            if (!html.contains("sub-lang", true) && !html.contains("/subtitles/", true)) continue
            val heOut = mutableListOf<Pair<Int, MovieSubtitleTrack>>()
            val enOut = mutableListOf<Pair<Int, MovieSubtitleTrack>>()
            val rowRegex = Regex("""<tr[^>]*>([\s\S]*?)</tr>""", RegexOption.IGNORE_CASE)
            for (m in rowRegex.findAll(html)) {
                val row = m.groupValues[1]
                val langM = Regex("""class=["'][^"']*sub-lang[^"']*["'][^>]*>([^<]+)<""", RegexOption.IGNORE_CASE).find(row) ?: continue
                val langRaw = langM.groupValues[1].trim().lowercase()
                val isHe = isHebrewLang(langRaw)
                val isEn = isEnglishLang(langRaw)
                if (!isHe && !isEn) continue

                val hrefM = Regex("""href=["'](/subtitles/([^"']+))["']""", RegexOption.IGNORE_CASE).find(row) ?: continue
                val slug = hrefM.groupValues[2].trim().trim('/')
                if (slug.isBlank()) continue
                val zipUrl = "$base/subtitle/$slug.zip"
                val rating = Regex("""class=["'][^"']*label[^"']*["'][^>]*>\s*(-?\d+)\s*<""", RegexOption.IGNORE_CASE)
                    .find(row)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                val release = Regex("""<span[^>]*class=["'][^"']*text-muted[^"']*["'][^>]*>[\s\S]*?</span>\s*([^<]{3,48})""", RegexOption.IGNORE_CASE)
                    .find(row)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val langTitle = if (isHe) "עברית" else "English"
                val lbl = if (release.isNotBlank()) "$langTitle • YIFY ($release)" else "$langTitle • YIFY"
                val trk = MovieSubtitleTrack(
                    id = "yify_${slug.hashCode()}",
                    label = lbl,
                    language = if (isHe) "he" else "en",
                    url = zipUrl,
                    isFromSource = true
                )
                if (isHe) heOut.add(rating to trk) else enOut.add(rating to trk)
            }
            val merged = heOut.sortedByDescending { it.first }.map { it.second }.take(5) +
                enOut.sortedByDescending { it.first }.map { it.second }.take(3)
            if (merged.isNotEmpty()) return merged
        }
        return emptyList()
    }

    /**
     * Podnapisi.net — huge keyless Hebrew & English archive for both movies and TV series.
     */
    private fun fetchFromPodnapisi(
        titleQuery: String,
        isSeries: Boolean,
        seasonNumber: Int,
        episodeNumber: Int
    ): List<MovieSubtitleTrack> {
        val clean = titleQuery.trim()
        if (clean.length < 2) return emptyList()
        val enc = URLEncoder.encode(clean, "UTF-8")
        val out = mutableListOf<MovieSubtitleTrack>()
        val langs = listOf("he" to "עברית", "en" to "English")
        for ((langCode, langLabel) in langs) {
            val ep = buildString {
                append("https://www.podnapisi.net/subtitles/search/?keywords=").append(enc)
                append("&language=").append(langCode)
                if (isSeries) {
                    append("&seasons=").append(seasonNumber.coerceAtLeast(1))
                    append("&episodes=").append(episodeNumber.coerceAtLeast(1))
                }
            }
            val html = httpGetString(ep, referer = "https://www.podnapisi.net/") ?: continue
            val dlRegex = Regex("""href=["'](/subtitles/[^"']+/download)["']""", RegexOption.IGNORE_CASE)
            var count = 0
            for (m in dlRegex.findAll(html)) {
                val relPath = m.groupValues[1].trim()
                val dlUrl = "https://www.podnapisi.net$relPath"
                if (out.any { it.url.equals(dlUrl, true) }) continue
                count++
                out.add(
                    MovieSubtitleTrack(
                        id = "podnapisi_${langCode}_${relPath.hashCode()}",
                        label = "$langLabel • Podnapisi #$count",
                        language = langCode,
                        url = dlUrl,
                        isFromSource = true
                    )
                )
                if ((langCode == "he" && count >= 5) || (langCode == "en" && count >= 2)) break
            }
        }
        return out
    }

    /**
     * SubSource.net public API — rich modern Hebrew & English library (lazy-resolves download token).
     */
    private fun fetchFromSubSource(
        titleQuery: String,
        imdbId: String,
        isSeries: Boolean,
        seasonNumber: Int
    ): List<MovieSubtitleTrack> {
        val searchKey = imdbId.ifBlank { titleQuery.trim() }
        if (searchKey.length < 2) return emptyList()
        val searchRaw = httpPostJson("https://api.subsource.net/api/searchMovie", JSONObject().apply {
            put("query", searchKey)
        }.toString()) ?: return emptyList()

        val linkName = runCatching {
            val found = JSONObject(searchRaw).optJSONArray("found") ?: return@runCatching ""
            val wantedType = if (isSeries) "tvseries" else "movie"
            var fallback = ""
            for (i in 0 until found.length().coerceAtMost(8)) {
                val o = found.optJSONObject(i) ?: continue
                val ln = o.optString("linkName").trim()
                if (ln.isBlank()) continue
                if (fallback.isBlank()) fallback = ln
                if (o.optString("type").equals(wantedType, ignoreCase = true)) return@runCatching ln
            }
            fallback
        }.getOrDefault("")
        if (linkName.isBlank()) return emptyList()

        val movieBody = JSONObject().apply {
            put("movieName", linkName)
            put("langs", JSONArray(listOf("hebrew", "english")))
            if (isSeries && seasonNumber > 0) put("season", "season-$seasonNumber")
        }.toString()
        val subsRaw = httpPostJson("https://api.subsource.net/api/getMovie", movieBody) ?: return emptyList()

        return runCatching {
            val subs = JSONObject(subsRaw).optJSONArray("subs") ?: return@runCatching emptyList()
            val heOut = mutableListOf<MovieSubtitleTrack>()
            val enOut = mutableListOf<MovieSubtitleTrack>()
            for (i in 0 until subs.length().coerceAtMost(40)) {
                val o = subs.optJSONObject(i) ?: continue
                val subId = o.optString("subId").ifBlank { o.optInt("subId", 0).takeIf { it > 0 }?.toString().orEmpty() }.trim()
                if (subId.isBlank()) continue
                val langRaw = o.optString("lang").lowercase().trim()
                val rel = o.optString("releaseName").trim().take(32)
                when {
                    isHebrewLang(langRaw) && heOut.size < 5 -> {
                        val lbl = if (rel.isNotBlank()) "עברית • SubSource ($rel)" else "עברית • SubSource #${heOut.size + 1}"
                        heOut.add(
                            MovieSubtitleTrack(
                                id = "subsrc_he_$subId",
                                label = lbl,
                                language = "he",
                                url = "subsource://$linkName/hebrew/$subId",
                                isFromSource = true
                            )
                        )
                    }
                    isEnglishLang(langRaw) && enOut.size < 3 -> {
                        val lbl = if (rel.isNotBlank()) "English • SubSource ($rel)" else "English • SubSource #${enOut.size + 1}"
                        enOut.add(
                            MovieSubtitleTrack(
                                id = "subsrc_en_$subId",
                                label = lbl,
                                language = "en",
                                url = "subsource://$linkName/english/$subId",
                                isFromSource = true
                            )
                        )
                    }
                }
            }
            heOut + enOut
        }.getOrDefault(emptyList())
    }

    private fun resolveSubSourceDownloadUrl(schemeUrl: String): String? {
        val parts = schemeUrl.removePrefix("subsource://").split("/")
        if (parts.size < 3) return null
        val movieName = parts[0]
        val lang = parts[1]
        val subId = parts[2]
        val raw = httpPostJson("https://api.subsource.net/api/getSub", JSONObject().apply {
            put("movie", movieName)
            put("lang", lang)
            put("id", subId)
        }.toString()) ?: return null
        return runCatching {
            val token = JSONObject(raw).optJSONObject("sub")?.optString("downloadToken")?.trim().orEmpty()
            if (token.isNotBlank()) "https://api.subsource.net/api/downloadSub/$token" else null
        }.getOrNull()
    }

    /**
     * Gestdown (Addic7ed official keyless REST API) — specialized for TV series episodes!
     */
    private fun fetchFromGestdown(
        seriesTitle: String,
        seasonNumber: Int,
        episodeNumber: Int
    ): List<MovieSubtitleTrack> {
        val clean = seriesTitle.trim()
        if (clean.length < 2) return emptyList()
        val enc = URLEncoder.encode(clean, "UTF-8").replace("+", "%20")
        val searchRaw = httpGetString("https://api.gestdown.info/shows/search/$enc") ?: return emptyList()
        val showId = runCatching {
            JSONObject(searchRaw).optJSONArray("shows")?.optJSONObject(0)?.optString("id")?.trim().orEmpty()
        }.getOrDefault("")
        if (showId.isBlank()) return emptyList()

        val sNum = seasonNumber.coerceAtLeast(1)
        val eNum = episodeNumber.coerceAtLeast(1)
        val out = mutableListOf<MovieSubtitleTrack>()
        for ((apiLang, pair) in listOf("heb" to ("he" to "עברית"), "eng" to ("en" to "English"))) {
            val raw = httpGetString("https://api.gestdown.info/subtitles/get/$showId/$sNum/$eNum/$apiLang") ?: continue
            runCatching {
                val arr = JSONObject(raw).optJSONArray("matchingSubtitles") ?: return@runCatching
                var added = 0
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val dlPath = o.optString("downloadUri").trim()
                    if (dlPath.isBlank()) continue
                    val fullUrl = if (dlPath.startsWith("http", true)) dlPath else "https://api.gestdown.info$dlPath"
                    val ver = o.optString("version").trim().take(28)
                    val lbl = if (ver.isNotBlank()) "${pair.second} • Addic7ed ($ver)" else "${pair.second} • Addic7ed #${added + 1}"
                    out.add(
                        MovieSubtitleTrack(
                            id = "gest_${apiLang}_${o.optString("subtitleId").ifBlank { i.toString() }}",
                            label = lbl,
                            language = pair.first,
                            url = fullUrl,
                            isFromSource = true
                        )
                    )
                    added++
                    if ((pair.first == "he" && added >= 4) || (pair.first == "en" && added >= 2)) break
                }
            }
        }
        return out
    }

    fun decodeSubtitlePayload(rawBytes: ByteArray): String {
        if (rawBytes.size < 8) return ""
        val payloadBytes = when {
            rawBytes[0] == 0x50.toByte() && rawBytes[1] == 0x4B.toByte() -> extractSubtitleFromZip(rawBytes) ?: return ""
            rawBytes[0] == 0x1F.toByte() && rawBytes[1] == 0x8B.toByte() -> gunzipBytes(rawBytes) ?: return ""
            else -> rawBytes
        }
        return decodeTextWithHebrewDetection(payloadBytes)
    }

    private fun extractSubtitleFromZip(zipBytes: ByteArray): ByteArray? = runCatching {
        var bestEntryBytes: ByteArray? = null
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val nameLow = entry.name.lowercase()
                if (!entry.isDirectory && (nameLow.endsWith(".srt") || nameLow.endsWith(".vtt") || nameLow.endsWith(".sub"))) {
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val r = zis.read(buf)
                        if (r <= 0) break
                        out.write(buf, 0, r)
                    }
                    val candidate = out.toByteArray()
                    if (bestEntryBytes == null || candidate.size > bestEntryBytes!!.size) {
                        bestEntryBytes = candidate
                    }
                }
                entry = zis.nextEntry
            }
        }
        bestEntryBytes
    }.getOrNull()

    private fun gunzipBytes(gzBytes: ByteArray): ByteArray? = runCatching {
        GZIPInputStream(ByteArrayInputStream(gzBytes)).use { gis ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val r = gis.read(buf)
                if (r <= 0) break
                out.write(buf, 0, r)
            }
            out.toByteArray()
        }
    }.getOrNull()

    private fun decodeTextWithHebrewDetection(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        val utf8 = String(bytes, Charsets.UTF_8)
        if (utf8.contains('\uFFFD')) {
            return runCatching { String(bytes, Charset.forName("windows-1255")) }.getOrDefault(utf8)
        }
        return utf8
    }

    private fun httpPostJson(url: String, jsonBody: String): String? {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", DooPlayMoviesRepository.MOBILE_UA)
                .header("Accept", "application/json, text/plain, */*")
                .header("Origin", "https://subsource.net")
                .header("Referer", "https://subsource.net/")
                .build()
            subHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    private fun httpGetString(url: String, referer: String = "", extraHeaders: Map<String, String> = emptyMap()): String? {
        return runCatching {
            val rb = Request.Builder()
                .url(url)
                .header("User-Agent", extraHeaders["User-Agent"] ?: DooPlayMoviesRepository.MOBILE_UA)
                .header("Accept", "application/json, text/html, text/plain, */*")
            if (referer.isNotBlank()) rb.header("Referer", referer)
            extraHeaders.forEach { (k, v) -> if (!k.equals("User-Agent", true)) rb.header(k, v) }
            subHttp.newCall(rb.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    private fun httpGetBytes(
        url: String,
        referer: String = "",
        extraHeaders: Map<String, String> = emptyMap()
    ): ByteArray? {
        return runCatching {
            val rb = Request.Builder()
                .url(url)
                .header("User-Agent", if (url.contains("opensubtitles.org", true)) "TemporaryUserAgent" else DooPlayMoviesRepository.MOBILE_UA)
                .header("Accept", "*/*")
            if (url.contains("opensubtitles.org", true)) {
                rb.header("X-User-Agent", "TemporaryUserAgent")
            }
            val skipKeys = setOf("host", "content-length", "connection", "accept-encoding", "range")
            var hasRef = false
            var hasCookie = false
            extraHeaders.forEach { (k, v) ->
                val kl = k.trim().lowercase()
                if (kl.isNotBlank() && v.isNotBlank() && kl !in skipKeys && !kl.startsWith("sec-ch-")) {
                    rb.header(k.trim(), v.trim())
                    if (kl == "referer") hasRef = true
                    if (kl == "cookie") hasCookie = true
                }
            }
            if (!hasRef && referer.isNotBlank()) rb.header("Referer", referer)
            if (!hasCookie) {
                val c = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull().orEmpty()
                if (c.isNotBlank()) rb.header("Cookie", c)
            }
            subHttp.newCall(rb.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.bytes()
            }
        }.getOrNull()
    }

    private fun isHebrewLang(lang: String): Boolean {
        val l = lang.lowercase().trim()
        return l == "he" || l == "heb" || l == "iw" || l.startsWith("he-") || l.contains("hebrew") || l.contains("עברית")
    }

    private fun isEnglishLang(lang: String): Boolean {
        val l = lang.lowercase().trim()
        return l == "en" || l == "eng" || l.startsWith("en-") || l.contains("english")
    }
}

// =====================================================================
// TURBO MULTI-THREADED MOVIE & SUBTITLES DOWNLOAD MANAGER
// (16-Worker Parallel Sliding-Window HLS + 8-Chunk Parallel Range MP4 + Speed Meter)
// =====================================================================
object OmniBeatMovieDownloadManager {

    private val dlScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeTokens = ConcurrentHashMap<String, Long>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()
    private val tempPartFiles = ConcurrentHashMap<String, File>()
    private val tokenGen = AtomicLong(1L)

    private val _activeDownloads = MutableStateFlow<Map<String, MovieDownloadProgress>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, MovieDownloadProgress>> = _activeDownloads.asStateFlow()

    private val _lastNotice = MutableStateFlow<String?>(null)
    val lastNotice: StateFlow<String?> = _lastNotice.asStateFlow()

    fun clearNotice() {
        _lastNotice.value = null
    }

    private val dlHttp: OkHttpClient by lazy {
        val disp = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 24
        }
        OkHttpClient.Builder()
            .dispatcher(disp)
            .connectionPool(ConnectionPool(24, 2, TimeUnit.MINUTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val probeHttp: OkHttpClient by lazy {
        val disp = Dispatcher().apply {
            maxRequests = 24
            maxRequestsPerHost = 10
        }
        OkHttpClient.Builder()
            .dispatcher(disp)
            .connectionPool(ConnectionPool(16, 1, TimeUnit.MINUTES))
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(7, TimeUnit.SECONDS)
            .callTimeout(9, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private data class ProbedStream(
        val url: String,
        val isHls: Boolean,
        val headers: Map<String, String>,
        val initialManifest: String = "",
        val contentType: String = "",
        val knownSize: Long = -1L
    )

    private fun isCancelled(movieId: String, token: Long): Boolean {
        return cancelledIds.contains(movieId) || activeTokens[movieId] != token
    }

    private fun cancelOkHttpCallsFor(movieId: String) {
        runCatching {
            dlHttp.dispatcher.queuedCalls().forEach { call ->
                if (call.request().tag() == movieId) call.cancel()
            }
            dlHttp.dispatcher.runningCalls().forEach { call ->
                if (call.request().tag() == movieId) call.cancel()
            }
        }
        runCatching {
            probeHttp.dispatcher.queuedCalls().forEach { call ->
                if (call.request().tag() == movieId) call.cancel()
            }
            probeHttp.dispatcher.runningCalls().forEach { call ->
                if (call.request().tag() == movieId) call.cancel()
            }
        }
    }

    private data class HlsDownloadResult(
        val bytesWritten: Long,
        val isFmp4: Boolean,
        val expectedDurationSec: Double,
        val hlsSubtitlePlaylistUrl: String = "",
        val hlsSubtitleLabel: String = "",
        val hlsSubtitleLang: String = "he"
    )

    fun hasActiveDownloads(): Boolean = activeJobs.isNotEmpty() || _activeDownloads.value.isNotEmpty()

    fun isDownloading(movieId: String): Boolean = _activeDownloads.value.containsKey(movieId)

    fun cancelDownload(movieId: String) {
        cancelledIds.add(movieId)
        activeTokens.remove(movieId)
        activeJobs.remove(movieId)?.cancel()
        _activeDownloads.update { it - movieId }
        cancelOkHttpCallsFor(movieId)
        tempPartFiles.remove(movieId)?.let { partFile ->
            dlScope.launch { runCatching { if (partFile.exists()) partFile.delete() } }
        }
    }

    /**
     * Lightweight background sniffer called from WebView's shouldInterceptRequest for obfuscated
     * CORS/fetch URLs. Detects #EXTM3U manifests or full direct videos regardless of URL extension
     * and caches the verified stream immediately for one-tap downloading.
     */
    suspend fun probeAndCacheIfMedia(
        pageUrl: String,
        candidateUrl: String,
        referer: String,
        requestHeaders: Map<String, String>
    ): Boolean = withContext(Dispatchers.IO) {
        val probed = probeStreamCandidate(candidateUrl, referer, requestHeaders, allowJsonUnwrap = true, quickProbe = true, pageUrlForSubCapture = pageUrl)
            ?: return@withContext false
        if (probed.isHls) {
            OmniBeatDetectedStreamCache.recordVerifiedManifest(
                pageUrl = pageUrl,
                streamUrl = probed.url,
                referer = referer,
                headers = probed.headers,
                manifestText = probed.initialManifest
            )
            true
        } else {
            OmniBeatDetectedStreamCache.recordStream(
                pageUrl = pageUrl,
                streamUrl = probed.url,
                referer = referer,
                requestHeaders = probed.headers,
                scoreBoost = 20
            )
            true
        }
    }

    fun startMovieDownload(
        context: Context,
        detail: MovieDetailData,
        source: MovieSourceSite,
        serverIndex: Int = 0,
        includeSubtitles: Boolean = true,
        embedSubtitlesInSingleFile: Boolean = false,
        preferredSubtitleTrack: MovieSubtitleTrack? = null,
        subtitleStyle: MovieSubtitleStylePrefs = OmniBeatMoviesStore.subtitleStyle.value,
        explicitStreamUrl: String = "",
        explicitReferer: String = "",
        playerAlreadyActive: Boolean = false,
        isEn: Boolean = false
    ) {
        val appCtx = context.applicationContext
        val movie = detail.movie
        if (activeJobs.containsKey(movie.id) && !cancelledIds.contains(movie.id)) {
            _lastNotice.value = if (isEn) "Download already in progress..." else "ההורדה כבר פעילה ברקע..."
            return
        }

        val dlToken = tokenGen.incrementAndGet()
        cancelledIds.remove(movie.id)
        activeTokens[movie.id] = dlToken

        val job = dlScope.launch {
            var tempVideoRef: File? = null
            try {
                updateProgress(
                    MovieDownloadProgress(
                        movieId = movie.id,
                        title = movie.title,
                        progressPct = -1,
                        statusLabel = if (isEn) "Starting download..." else "מתחיל הורדה...",
                        includesSubtitles = includeSubtitles
                    ),
                    dlToken
                )

                val cached = OmniBeatDetectedStreamCache.get(movie.pageUrl)
                val candidateSubUrls = mutableListOf<String>()
                cached?.subtitleUrls?.let { candidateSubUrls.addAll(it) }
                detail.detectedSubtitles.mapNotNull { it.url.takeIf { u -> u.isNotBlank() } }.forEach {
                    if (it !in candidateSubUrls) candidateSubUrls.add(it)
                }

                // 1. High-confidence captured stream candidates
                val candidates = mutableListOf<CapturedStreamCandidate>()
                if (explicitStreamUrl.isNotBlank() && !explicitStreamUrl.startsWith("http://127.0.0.1:", true)) {
                    candidates.add(
                        CapturedStreamCandidate(
                            url = explicitStreamUrl.trim(),
                            referer = explicitReferer.ifBlank { movie.pageUrl },
                            headers = buildDownloadHeaders(explicitReferer.ifBlank { movie.pageUrl }, explicitStreamUrl.trim()),
                            score = 120
                        )
                    )
                }
                OmniBeatDetectedStreamCache.getCandidates(movie.pageUrl).forEach { cand ->
                    if (candidates.none { it.url.equals(cand.url, true) }) candidates.add(cand)
                }
                if (cached != null && cached.streamUrl.isNotBlank() && candidates.none { it.url.equals(cached.streamUrl, true) }) {
                    candidates.add(
                        CapturedStreamCandidate(
                            url = cached.streamUrl,
                            referer = cached.referer.ifBlank { movie.pageUrl },
                            headers = cached.headers.ifEmpty { buildDownloadHeaders(cached.referer.ifBlank { movie.pageUrl }, cached.streamUrl) },
                            score = 80
                        )
                    )
                }

                val observed = OmniBeatDetectedStreamCache.getObservedCandidates(movie.pageUrl)
                    .filter { obs -> candidates.none { it.url.equals(obs.url, true) } }
                val hadObservedTraffic = playerAlreadyActive || candidates.isNotEmpty() || observed.isNotEmpty()

                var verified: ProbedStream? = null
                for (cand in candidates.take(12)) {
                    if (!isActive || isCancelled(movie.id, dlToken)) throw CancellationException()
                    verified = probeStreamCandidate(cand.url, cand.referer, cand.headers, allowJsonUnwrap = true, quickProbe = false, callTag = movie.id)
                    if (verified != null) break
                    val cachedMan = OmniBeatDetectedStreamCache.getCachedManifest(cand.url)
                    if (cachedMan.contains("#EXTM3U", ignoreCase = true)) {
                        verified = ProbedStream(
                            url = cand.url,
                            isHls = true,
                            headers = cand.headers.ifEmpty { buildDownloadHeaders(cand.referer, cand.url) },
                            initialManifest = cachedMan,
                            contentType = "application/vnd.apple.mpegurl"
                        )
                        break
                    }
                }

                // 2. Parallel batch probe of ALL observed WebView XHR/CORS URLs
                if (verified == null && observed.isNotEmpty()) {
                    val batches = observed.take(24).chunked(6)
                    for (batch in batches) {
                        if (!isActive || isCancelled(movie.id, dlToken)) throw CancellationException()
                        val probedList = coroutineScope {
                            batch.map { cand ->
                                async(Dispatchers.IO) {
                                    if (!isActive || isCancelled(movie.id, dlToken)) return@async null
                                    probeStreamCandidate(cand.url, cand.referer, cand.headers, allowJsonUnwrap = true, quickProbe = true, callTag = movie.id)
                                }
                            }.awaitAll().filterNotNull()
                        }
                        if (probedList.isNotEmpty()) {
                            verified = probedList.firstOrNull { it.isHls } ?: probedList.first()
                            break
                        }
                    }
                }

                // 3. Server list fallback
                if (verified == null) {
                    val orderedServers = buildList {
                        detail.servers.getOrNull(serverIndex)?.let { add(it) }
                        detail.servers.forEachIndexed { i, s -> if (i != serverIndex) add(s) }
                    }
                    for (srv in orderedServers.take(5)) {
                        if (!isActive || isCancelled(movie.id, dlToken)) throw CancellationException()
                        val rawUrl = DooPlayMoviesRepository.resolveServerOptionUrl(source, srv, movie.pageUrl)
                        if (rawUrl.isBlank()) continue

                        val plan = runCatching {
                            OmniBeatAdaptiveStreamRouter.resolveOptimalPlan(
                                rawUrl = rawUrl,
                                referer = movie.pageUrl,
                                sourceBaseUrl = source.baseUrl,
                                isHeadlessHint = srv.isHeadlessPageExtractor
                            )
                        }.getOrNull()

                        if (plan != null && !plan.isUnavailable) {
                            plan.detectedSubtitles.forEach { if (it !in candidateSubUrls) candidateSubUrls.add(it) }
                            val realUpstream = if (plan.playableUrl.startsWith("http://127.0.0.1:", true)) {
                                OmniBeatLocalStreamProxy.resolveOriginalUrl(plan.playableUrl).ifBlank { plan.originalUrl }
                            } else {
                                plan.playableUrl
                            }
                            if (realUpstream.startsWith("http", true)) {
                                val probeHdrs = plan.headers.ifEmpty { buildDownloadHeaders(plan.referer.ifBlank { movie.pageUrl }, realUpstream) }
                                verified = probeStreamCandidate(realUpstream, plan.referer.ifBlank { movie.pageUrl }, probeHdrs, allowJsonUnwrap = true, quickProbe = false, callTag = movie.id)
                                if (verified != null) break
                            }
                        }

                        val extracted = DooPlayMoviesRepository.extractDirectMediaFromEmbed(rawUrl, movie.pageUrl)
                        if (extracted != null) {
                            extracted.subtitleUrls.forEach { if (it !in candidateSubUrls) candidateSubUrls.add(it) }
                            if (extracted.streamUrl.isNotBlank()) {
                                val ref = extracted.referer.ifBlank { rawUrl }
                                verified = probeStreamCandidate(extracted.streamUrl, ref, buildDownloadHeaders(ref, extracted.streamUrl), allowJsonUnwrap = true, quickProbe = false, callTag = movie.id)
                                if (verified != null) break
                            }
                        }
                    }
                }

                if (!isActive || isCancelled(movie.id, dlToken)) throw CancellationException()

                if (verified == null) {
                    _lastNotice.value = if (hadObservedTraffic) {
                        if (isEn) {
                            "This server blocks direct downloads. Switch server (e.g. PStream / VidFast / AutoEmbed) and tap Download."
                        } else {
                            "שרת זה חוסם הורדה ישירה. החלף שרת (למשל PStream / VidFast / AutoEmbed) ולחץ שוב הורדה."
                        }
                    } else {
                        if (isEn) {
                            "Start playing the movie first, then tap Download."
                        } else {
                            "הפעל את הסרט בנגן ואז לחץ על הורדה."
                        }
                    }
                    return@launch
                }

                val workingUrl = verified.url
                val workingHeaders = verified.headers
                val workingReferer = workingHeaders.keys.firstOrNull { it.equals("Referer", true) }?.let { workingHeaders[it] }.orEmpty()
                    .ifBlank { movie.pageUrl }
                if (verified.isHls) {
                    OmniBeatDetectedStreamCache.recordVerifiedManifest(movie.pageUrl, workingUrl, workingReferer, workingHeaders, verified.initialManifest)
                } else {
                    OmniBeatDetectedStreamCache.recordStream(movie.pageUrl, workingUrl, workingReferer, workingHeaders, scoreBoost = 20)
                }

                val moviesDir = File(appCtx.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: appCtx.filesDir, "omnibeat_offline_movies")
                    .apply { if (!exists()) mkdirs() }
                val safeBaseName = sanitizeFileName(movie.title.ifBlank { "OmniBeat_Movie" })
                val filePrefix = "${safeBaseName}_${Integer.toHexString(movie.id.hashCode())}"

                val hlsUsesFmp4 = verified.isHls && verified.initialManifest.contains("#EXT-X-MAP:", ignoreCase = true)
                var ext = when {
                    verified.isHls && hlsUsesFmp4 -> "mp4"
                    verified.isHls -> "ts"
                    verified.contentType.contains("webm", true) || workingUrl.contains(".webm", true) -> "webm"
                    verified.contentType.contains("matroska", true) || workingUrl.contains(".mkv", true) -> "mkv"
                    else -> "mp4"
                }

                val tempVideo = File(moviesDir, "$filePrefix.download.part")
                if (tempVideo.exists()) tempVideo.delete()
                tempVideoRef = tempVideo
                tempPartFiles[movie.id] = tempVideo

                val dlOutcome = if (verified.isHls) {
                    downloadHlsStreamTurbo(
                        m3u8Url = workingUrl,
                        initialManifest = verified.initialManifest,
                        headers = workingHeaders,
                        outFile = tempVideo,
                        movieId = movie.id,
                        token = dlToken,
                        title = movie.title,
                        includeSubtitles = includeSubtitles,
                        isEn = isEn
                    )
                } else {
                    val bytes = downloadDirectVideoTurbo(
                        url = workingUrl,
                        headers = workingHeaders,
                        outFile = tempVideo,
                        movieId = movie.id,
                        token = dlToken,
                        title = movie.title,
                        includeSubtitles = includeSubtitles,
                        isEn = isEn
                    )
                    HlsDownloadResult(bytesWritten = bytes, isFmp4 = false, expectedDurationSec = 0.0)
                }

                if (!isActive || isCancelled(movie.id, dlToken)) throw CancellationException()

                var downloadedBytes = dlOutcome.bytesWritten
                val resolvedFmp4 = dlOutcome.isFmp4
                val expectedDurationSec = dlOutcome.expectedDurationSec
                if (verified.isHls && resolvedFmp4) ext = "mp4"

                if (downloadedBytes <= 8_192L || !tempVideo.exists()) {
                    tempVideo.delete()
                    _lastNotice.value = if (isEn) "Download failed on this server. Try switching server." else "ההורדה נכשלה בשרת זה. נסה להחליף שרת."
                    return@launch
                }

                // Remux raw HLS (.ts / fragmented .mp4 / non-MP4 when embedding single-file subtitles) into a standard seekable MP4
                // with a full moov/stss keyframe index so seeking works instantaneously!
                var sourceReadyFile = tempVideo
                val needMp4ForSingleFileEmbed = includeSubtitles && embedSubtitlesInSingleFile && !ext.equals("mp4", ignoreCase = true)
                if (verified.isHls || ext.equals("ts", ignoreCase = true) || needMp4ForSingleFileEmbed || needsSeekIndexRepair(tempVideo)) {
                    if (!isActive || isCancelled(movie.id, dlToken)) throw CancellationException()
                    updateProgress(
                        MovieDownloadProgress(
                            movieId = movie.id,
                            title = movie.title,
                            progressPct = 96,
                            statusLabel = if (isEn) "Building seekable MP4..." else "מכין קובץ MP4 לדילוג מהיר...",
                            includesSubtitles = includeSubtitles,
                            downloadedBytes = downloadedBytes,
                            totalBytes = downloadedBytes
                        ),
                        dlToken
                    )
                    val remuxedFile = File(moviesDir, "$filePrefix.remux.mp4")
                    if (remuxedFile.exists()) remuxedFile.delete()
                    val remuxOk = remuxToSeekableMp4(
                        inputFile = tempVideo,
                        outputFile = remuxedFile,
                        movieId = movie.id,
                        token = dlToken
                    )
                    if (!isActive || isCancelled(movie.id, dlToken)) {
                        runCatching { remuxedFile.delete() }
                        throw CancellationException()
                    }
                    if (remuxOk && remuxedFile.exists() && remuxedFile.length() > 8_192L) {
                        runCatching { tempVideo.delete() }
                        sourceReadyFile = remuxedFile
                        tempVideoRef = remuxedFile
                        tempPartFiles[movie.id] = remuxedFile
                        downloadedBytes = remuxedFile.length()
                        ext = "mp4"
                    } else {
                        runCatching { remuxedFile.delete() }
                    }
                }

                if (!OmniBeatSecurityGuard.isSafeExportExtension(ext) ||
                    !OmniBeatSecurityGuard.verifyDownloadedVideoFileSafe(sourceReadyFile)
                ) {
                    OmniBeatSecurityGuard.recordBlocked()
                    runCatching { sourceReadyFile.delete() }
                    runCatching { tempVideo.delete() }
                    _lastNotice.value = if (isEn) {
                        "Blocked unsafe or corrupted file from server."
                    } else {
                        "קובץ לא בטוח או פגום מהשרת נחסם ונמחק אוטומטית."
                    }
                    return@launch
                }

                if (expectedDurationSec >= 60.0) {
                    val actualDurationSec = readActualVideoDurationSec(sourceReadyFile)
                    if (actualDurationSec > 0.0 && actualDurationSec < expectedDurationSec * 0.90) {
                        runCatching { sourceReadyFile.delete() }
                        runCatching { tempVideo.delete() }
                        _lastNotice.value = if (isEn) {
                            "Download interrupted before completion. Partial file discarded."
                        } else {
                            "ההורדה נקטעה לפני הסיום. הקובץ החלקי נמחק ולא נשמר."
                        }
                        return@launch
                    }
                }

                var finalSubPath = ""
                var finalSubLabel = ""
                var savedSubCues = false
                var embeddedIntoSingleFile = false
                var hardcodedSubtitles = false
                if (includeSubtitles) {
                    if (!isActive || isCancelled(movie.id, dlToken)) throw CancellationException()
                    updateProgress(
                        MovieDownloadProgress(
                            movieId = movie.id,
                            title = movie.title,
                            progressPct = 97,
                            statusLabel = if (embedSubtitlesInSingleFile) {
                                if (isEn) "Preparing subtitles to burn into video..." else "מכין כתוביות לצריבה בתוך הסרט..."
                            } else {
                                if (isEn) "Saving subtitles..." else "שומר כתוביות..."
                            },
                            includesSubtitles = true,
                            downloadedBytes = downloadedBytes,
                            totalBytes = downloadedBytes
                        ),
                        dlToken
                    )
                    val resolvedTrack = resolveSubtitleTrackForDownload(
                        detail = detail,
                        preferredTrack = preferredSubtitleTrack,
                        candidateSubUrls = candidateSubUrls,
                        hlsSubPlaylistUrl = dlOutcome.hlsSubtitlePlaylistUrl,
                        hlsSubLabel = dlOutcome.hlsSubtitleLabel,
                        hlsSubLang = dlOutcome.hlsSubtitleLang,
                        streamHeaders = workingHeaders,
                        referer = workingReferer,
                        movieId = movie.id,
                        token = dlToken
                    )
                    if (resolvedTrack != null && resolvedTrack.cues.isNotEmpty()) {
                        if (embedSubtitlesInSingleFile) {
                            // Step 1: TRUE Hardware-Accelerated Hardsub Burn-In onto video frames (works in EVERY gallery & player!)
                            val burnedMp4 = File(moviesDir, "$filePrefix.hardsub.mp4")
                            if (burnedMp4.exists()) burnedMp4.delete()
                            updateProgress(
                                MovieDownloadProgress(
                                    movieId = movie.id,
                                    title = movie.title,
                                    progressPct = 1,
                                    statusLabel = if (isEn) "Burning subtitles into video • 1%" else "צורב כתוביות לתוך הסרט • 1%",
                                    includesSubtitles = true,
                                    downloadedBytes = downloadedBytes,
                                    totalBytes = downloadedBytes
                                ),
                                dlToken
                            )
                            val burnOk = OmniBeatMp4SubtitleBurner.burnSubtitlesIntoMp4(
                                inputMp4 = sourceReadyFile,
                                outputMp4 = burnedMp4,
                                cues = resolvedTrack.cues,
                                subStyle = subtitleStyle,
                                isCancelledCheck = { isCancelled(movie.id, dlToken) },
                                onProgressPct = { pct ->
                                    updateProgress(
                                        MovieDownloadProgress(
                                            movieId = movie.id,
                                            title = movie.title,
                                            progressPct = pct.coerceIn(1, 99),
                                            statusLabel = if (isEn) "Burning subtitles into video • $pct%" else "צורב כתוביות לתוך הסרט • $pct%",
                                            includesSubtitles = true,
                                            downloadedBytes = downloadedBytes,
                                            totalBytes = downloadedBytes
                                        ),
                                        dlToken
                                    )
                                }
                            )
                            if (!isActive || isCancelled(movie.id, dlToken)) {
                                runCatching { burnedMp4.delete() }
                                throw CancellationException()
                            }
                            if (burnOk && burnedMp4.exists() && OmniBeatSecurityGuard.verifyDownloadedVideoFileSafe(burnedMp4)) {
                                runCatching { sourceReadyFile.delete() }
                                sourceReadyFile = burnedMp4
                                tempVideoRef = burnedMp4
                                tempPartFiles[movie.id] = burnedMp4
                                downloadedBytes = burnedMp4.length()
                                ext = "mp4"
                                finalSubLabel = resolvedTrack.label
                                savedSubCues = true
                                embeddedIntoSingleFile = true
                                hardcodedSubtitles = true
                            } else {
                                runCatching { burnedMp4.delete() }
                                if (ext.equals("mp4", ignoreCase = true)) {
                                    val embeddedMp4 = File(moviesDir, "$filePrefix.embedded.mp4")
                                    if (embeddedMp4.exists()) embeddedMp4.delete()
                                    val embedOk = OmniBeatMp4SubtitleMuxer.embedSubtitlesIntoMp4(
                                        inputMp4 = sourceReadyFile,
                                        outputMp4 = embeddedMp4,
                                        cues = resolvedTrack.cues,
                                        language = resolvedTrack.language.ifBlank { "he" },
                                        trackLabel = resolvedTrack.label.ifBlank { if (isEn) "Subtitles" else "עברית" }
                                    )
                                    if (embedOk && embeddedMp4.exists() && OmniBeatSecurityGuard.verifyDownloadedVideoFileSafe(embeddedMp4)) {
                                        runCatching { sourceReadyFile.delete() }
                                        sourceReadyFile = embeddedMp4
                                        tempVideoRef = embeddedMp4
                                        tempPartFiles[movie.id] = embeddedMp4
                                        downloadedBytes = embeddedMp4.length()
                                        finalSubLabel = resolvedTrack.label
                                        savedSubCues = true
                                        embeddedIntoSingleFile = true
                                    } else {
                                        runCatching { embeddedMp4.delete() }
                                    }
                                }
                            }
                        }
                        if (!embeddedIntoSingleFile) {
                            val srtText = MovieSubtitleParser.formatToSrt(resolvedTrack.cues)
                            if (srtText.isNotBlank()) {
                                val subFile = File(moviesDir, "$filePrefix.srt")
                                subFile.writeText(srtText, Charsets.UTF_8)
                                finalSubPath = subFile.absolutePath
                                finalSubLabel = resolvedTrack.label
                                savedSubCues = true
                            }
                        }
                    }
                }

                if (!isActive || isCancelled(movie.id, dlToken)) throw CancellationException()

                val finalVideo = File(moviesDir, "$filePrefix.$ext")
                if (finalVideo.exists()) finalVideo.delete()
                if (!sourceReadyFile.renameTo(finalVideo)) {
                    sourceReadyFile.copyTo(finalVideo, overwrite = true)
                    sourceReadyFile.delete()
                }
                tempPartFiles.remove(movie.id)
                tempVideoRef = null

                updateProgress(
                    MovieDownloadProgress(
                        movieId = movie.id,
                        title = movie.title,
                        progressPct = 99,
                        statusLabel = if (isEn) "Saving to Downloads..." else "שומר לתיקיית ההורדות...",
                        includesSubtitles = savedSubCues,
                        downloadedBytes = downloadedBytes,
                        totalBytes = downloadedBytes
                    ),
                    dlToken
                )
                val mime = when (ext) {
                    "webm" -> "video/webm"
                    "mkv" -> "video/x-matroska"
                    "ts" -> "video/mp2t"
                    else -> "video/mp4"
                }
                val publicVideoUri = exportFileToDeviceDownloads(appCtx, finalVideo, "$safeBaseName.$ext", mime)
                val publicSubUri = if (savedSubCues && !embeddedIntoSingleFile && finalSubPath.isNotBlank()) {
                    exportFileToDeviceDownloads(appCtx, File(finalSubPath), "$safeBaseName.srt", "application/x-subrip")
                } else ""

                OmniBeatMoviesStore.saveDownloadedMovie(
                    appCtx,
                    DownloadedMovieRecord(
                        movie = movie,
                        videoFilePath = finalVideo.absolutePath,
                        publicVideoUri = publicVideoUri,
                        subtitleFilePath = finalSubPath,
                        publicSubtitleUri = publicSubUri,
                        subtitleLabel = finalSubLabel,
                        includesSubtitles = savedSubCues,
                        hasEmbeddedSubtitles = embeddedIntoSingleFile,
                        hasHardcodedSubtitles = hardcodedSubtitles,
                        sizeBytes = finalVideo.length(),
                        downloadedAtMs = System.currentTimeMillis()
                    )
                )

                _lastNotice.value = when {
                    hardcodedSubtitles -> if (isEn) {
                        "Downloaded \"${movie.title}\" in one MP4 with burned-in subtitles!"
                    } else {
                        "\"${movie.title}\" הורד בקובץ MP4 אחד עם כתוביות צרובות בסרט!"
                    }
                    embeddedIntoSingleFile -> if (isEn) {
                        "Downloaded \"${movie.title}\" in one MP4 with subtitle track!"
                    } else {
                        "\"${movie.title}\" הורד בקובץ MP4 אחד עם רצועת כתוביות פנימית!"
                    }
                    embedSubtitlesInSingleFile && !savedSubCues -> if (isEn) {
                        "No subtitles found to embed — \"${movie.title}\" saved without subtitles."
                    } else {
                        "לא נמצאו כתוביות להטמעה — \"${movie.title}\" נשמר ללא כתוביות."
                    }
                    includeSubtitles && savedSubCues -> if (isEn) {
                        "Downloaded \"${movie.title}\" + subtitles!"
                    } else {
                        "\"${movie.title}\" הורד בהצלחה כולל כתוביות!"
                    }
                    else -> if (isEn) "Downloaded \"${movie.title}\"!" else "\"${movie.title}\" הורד בהצלחה למכשיר!"
                }
            } catch (_: CancellationException) {
                runCatching { tempVideoRef?.delete() }
                _lastNotice.value = if (isEn) "Download cancelled" else "ההורדה בוטלה"
            } catch (_: Throwable) {
                runCatching { tempVideoRef?.delete() }
                if (isCancelled(movie.id, dlToken)) {
                    _lastNotice.value = if (isEn) "Download cancelled" else "ההורדה בוטלה"
                } else {
                    _lastNotice.value = if (isEn) "Download failed. Try another server." else "שגיאה בהורדה. נסה שרת אחר."
                }
            } finally {
                tempPartFiles.remove(movie.id)
                if (activeTokens[movie.id] == dlToken) {
                    activeTokens.remove(movie.id)
                    activeJobs.remove(movie.id)
                    _activeDownloads.update { it - movie.id }
                }
                if (!hasActiveDownloads()) {
                    OmniBeatDynamicAppIcon.flushPendingIfBackground(appCtx)
                }
            }
        }
        activeJobs[movie.id] = job
    }

    private fun buildDownloadHeaders(referer: String, url: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        out["User-Agent"] = DooPlayMoviesRepository.MOBILE_UA
        if (referer.isNotBlank()) {
            out["Referer"] = referer
            runCatching { Uri.parse(referer) }.getOrNull()?.let { u ->
                if (!u.scheme.isNullOrBlank() && !u.authority.isNullOrBlank()) {
                    out["Origin"] = "${u.scheme}://${u.authority}"
                }
            }
        }
        val cookieForUrl = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull().orEmpty()
        val cookieForRef = if (cookieForUrl.isBlank() && referer.isNotBlank()) {
            runCatching { CookieManager.getInstance().getCookie(referer) }.getOrNull().orEmpty()
        } else ""
        val effCookie = cookieForUrl.ifBlank { cookieForRef }
        if (effCookie.isNotBlank()) out["Cookie"] = effCookie
        return out
    }

    private fun applyDownloadHeaders(rb: Request.Builder, headers: Map<String, String>, url: String) {
        var hasUa = false
        var hasCookie = false
        var refererVal = ""
        headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                rb.header(k, v)
                if (k.equals("User-Agent", true)) hasUa = true
                if (k.equals("Cookie", true)) hasCookie = true
                if (k.equals("Referer", true)) refererVal = v
            }
        }
        if (!hasUa) rb.header("User-Agent", DooPlayMoviesRepository.MOBILE_UA)
        if (!hasCookie) {
            val cUrl = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull().orEmpty()
            val cRef = if (cUrl.isBlank() && refererVal.isNotBlank()) {
                runCatching { CookieManager.getInstance().getCookie(refererVal) }.getOrNull().orEmpty()
            } else ""
            val eff = cUrl.ifBlank { cRef }
            if (eff.isNotBlank()) rb.header("Cookie", eff)
        }
    }

    private fun looksLikeSingleSegmentUrl(url: String): Boolean {
        val low = url.lowercase()
        val path = low.substringBefore("?").substringBefore("#")
        if (path.endsWith(".ts") || path.endsWith(".m4s") || path.endsWith(".aac") || path.endsWith(".fmp4")) return true
        val lastSeg = path.substringAfterLast('/')
        return Regex("""^(?:seg|chunk|frag|part|media)[_-]?\d+""").containsMatchIn(lastSeg)
    }

    private fun probeStreamCandidate(
        url: String,
        referer: String,
        capturedHeaders: Map<String, String>,
        allowJsonUnwrap: Boolean = true,
        quickProbe: Boolean = false,
        callTag: String = "",
        pageUrlForSubCapture: String = ""
    ): ProbedStream? {
        if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(url)) return null
        if (OmniBeatSecurityGuard.isBlockedTrackerOrAdUrl(url)) return null
        if (looksLikeSingleSegmentUrl(url)) return null

        val client = if (quickProbe) probeHttp else dlHttp
        val baseHdrs = if (capturedHeaders.isNotEmpty()) LinkedHashMap(capturedHeaders) else LinkedHashMap(buildDownloadHeaders(referer, url))
        val noOriginHdrs = LinkedHashMap<String, String>().apply {
            baseHdrs.forEach { (k, v) -> if (!k.equals("Origin", true)) put(k, v) }
        }
        val cleanHdrs = mapOf("User-Agent" to DooPlayMoviesRepository.MOBILE_UA)
        val headerProfiles = if (quickProbe) listOf(baseHdrs, cleanHdrs) else listOf(baseHdrs, noOriginHdrs, cleanHdrs)

        val lowUrl = url.lowercase()
        val pathOnly = lowUrl.substringBefore("?").substringBefore("#")
        val dataSaverOn = OmniBeatMoviesStore.currentDisplayPrefs().isBgProbingDisabled
        val preferRange = dataSaverOn || pathOnly.endsWith(".mp4") || pathOnly.endsWith(".mkv") || pathOnly.endsWith(".webm") ||
            pathOnly.endsWith(".mov") || lowUrl.contains("videoplayback") || lowUrl.contains("export=download")

        for (hdrs in headerProfiles) {
            if (callTag.isNotBlank() && cancelledIds.contains(callTag)) return null
            val rangeAttempts = if (preferRange) listOf(true, false) else listOf(false)
            for (useRange in rangeAttempts) {
                if (callTag.isNotBlank() && cancelledIds.contains(callTag)) return null
                val res = runCatching {
                    val rb = Request.Builder().url(url)
                    if (callTag.isNotBlank()) rb.tag(callTag)
                    if (useRange) rb.header("Range", "bytes=0-8191")
                    applyDownloadHeaders(rb, hdrs, url)
                    client.newCall(rb.build()).execute().use { resp ->
                        if (!resp.isSuccessful && resp.code != 206) return@use null
                        val finalUrl = resp.request.url.toString()
                        val ct = resp.header("Content-Type").orEmpty().lowercase()
                        val cl = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                        val cr = resp.header("Content-Range").orEmpty()
                        val totalFromCr = cr.substringAfter("/", "").trim().toLongOrNull() ?: -1L
                        val bodyStream = resp.body?.byteStream() ?: return@use null
                        val peekBuf = ByteArray(16_384)
                        var totalRead = 0
                        while (totalRead < peekBuf.size) {
                            val r = bodyStream.read(peekBuf, totalRead, peekBuf.size - totalRead)
                            if (r <= 0) break
                            totalRead += r
                        }
                        val peekRaw = if (totalRead > 0) String(peekBuf, 0, totalRead, Charsets.UTF_8) else ""
                        val peekText = peekRaw.replace("\uFEFF", "").trimStart()

                        if (peekText.startsWith("#EXTM3U", ignoreCase = true) ||
                            peekText.contains("#EXT-X-STREAM-INF", ignoreCase = true) ||
                            peekText.contains("#EXTINF:", ignoreCase = true) ||
                            ct.contains("mpegurl") || ct.contains("vnd.apple.mpegurl")
                        ) {
                            val fullManifest = if (!useRange && totalRead < peekBuf.size && peekText.contains("#EXTM3U", true)) {
                                peekRaw.replace("\uFEFF", "")
                            } else {
                                fetchTextWithHeaders(finalUrl, hdrs, callTag)?.replace("\uFEFF", "").orEmpty()
                            }
                            if (fullManifest.contains("#EXTM3U", ignoreCase = true) || fullManifest.contains("#EXTINF:", ignoreCase = true)) {
                                return@use ProbedStream(
                                    url = finalUrl,
                                    isHls = true,
                                    headers = hdrs,
                                    initialManifest = fullManifest,
                                    contentType = ct
                                )
                            }
                            return@use null
                        }

                        if (allowJsonUnwrap && (ct.contains("json") || peekText.startsWith("{") || peekText.startsWith("["))) {
                            val normalizedJson = peekRaw.replace("\\/", "/")
                            val embeddedStream = Regex("""https?://[^\s"'<>\\]+(?:\.m3u8|\.mp4|/pl/|m3u8-proxy)[^\s"'<>\\]*""", RegexOption.IGNORE_CASE)
                                .find(normalizedJson)?.value
                            if (!embeddedStream.isNullOrBlank() && !embeddedStream.equals(url, true)) {
                                val unwrapped = probeStreamCandidate(embeddedStream, finalUrl, hdrs, allowJsonUnwrap = false, quickProbe = true, callTag = callTag)
                                if (unwrapped != null) return@use unwrapped
                            }
                            return@use null
                        }

                        if (OmniBeatSecurityGuard.isDangerousMimeType(ct) ||
                            OmniBeatSecurityGuard.isDangerousPayloadUrl(finalUrl) ||
                            OmniBeatSecurityGuard.hasDangerousMagicBytes(peekBuf, totalRead)
                        ) {
                            OmniBeatSecurityGuard.recordBlocked()
                            return@use null
                        }

                        val looksLikeSubPayload = ct.contains("text/vtt") || ct.contains("subrip") ||
                            peekText.startsWith("WEBVTT", ignoreCase = true) ||
                            (peekText.take(600).contains("-->") && !peekText.take(1500).contains("#xywh=", ignoreCase = true))
                        if (looksLikeSubPayload && pageUrlForSubCapture.isNotBlank() && !MovieSubtitleParser.isThumbnailOrNonSubtitleUrl(finalUrl)) {
                            val fullSubText = if (!useRange && totalRead < peekBuf.size) peekRaw else fetchTextWithHeaders(finalUrl, hdrs, callTag).orEmpty()
                            val parsedCues = MovieSubtitleParser.parse(fullSubText)
                            if (parsedCues.isNotEmpty()) {
                                val isHe = parsedCues.take(8).any { c -> c.text.any { ch -> ch in '\u0590'..'\u05FF' } } ||
                                    finalUrl.contains("/he", true) || finalUrl.contains("heb", true) || finalUrl.contains("lang=he", true)
                                OmniBeatDetectedStreamCache.recordCapturedSubtitleTrack(
                                    pageUrl = pageUrlForSubCapture,
                                    track = MovieSubtitleTrack(
                                        id = "probe_sub_${finalUrl.hashCode()}",
                                        label = if (isHe) "עברית • כתוביות מהשרת" else "כתוביות מהשרת",
                                        language = if (isHe) "he" else "auto",
                                        url = finalUrl,
                                        cues = parsedCues,
                                        isFromSource = true
                                    ),
                                    isOnScreenShowing = true
                                )
                            }
                            return@use null
                        }

                        val lowPeek = peekText.take(400).lowercase()
                        if (ct.contains("text/html") || ct.contains("javascript") || ct.contains("text/css") ||
                            ct.contains("image/") || ct.contains("font/") || ct.contains("text/vtt") ||
                            lowPeek.startsWith("<!doctype") || lowPeek.startsWith("<html") ||
                            lowPeek.startsWith("<?php") || lowPeek.startsWith("<script")
                        ) {
                            return@use null
                        }

                        val knownSize = maxOf(totalFromCr, cl)
                        val isExplicitFullVideoUrl = pathOnly.endsWith(".mp4") || pathOnly.endsWith(".mkv") ||
                            pathOnly.endsWith(".webm") || pathOnly.endsWith(".mov") ||
                            lowUrl.contains("videoplayback") || lowUrl.contains("drive.usercontent.google.com/download") ||
                            lowUrl.contains("telesco.pe") || lowUrl.contains("cdn-telegram.org")
                        val hasVideoSignature = OmniBeatSecurityGuard.hasValidVideoMagicBytes(peekBuf, totalRead)
                        val isVideoBinary = hasVideoSignature && (
                            ct.startsWith("video/") ||
                                ct.contains("matroska") ||
                                ((ct.contains("octet-stream") || ct.contains("binary")) && (isExplicitFullVideoUrl || knownSize >= 4_000_000L))
                            )
                        val sizeOk = if (isExplicitFullVideoUrl) {
                            (knownSize < 0L || knownSize > 256_000L)
                        } else {
                            knownSize >= 4_000_000L
                        }
                        if (isVideoBinary && sizeOk) {
                            return@use ProbedStream(
                                url = finalUrl,
                                isHls = false,
                                headers = hdrs,
                                contentType = ct,
                                knownSize = knownSize
                            )
                        }
                        null
                    }
                }.getOrNull()
                if (res != null) return res
            }
        }
        return null
    }

    private suspend fun resolveSubtitleTrackForDownload(
        detail: MovieDetailData,
        preferredTrack: MovieSubtitleTrack?,
        candidateSubUrls: List<String>,
        hlsSubPlaylistUrl: String = "",
        hlsSubLabel: String = "",
        hlsSubLang: String = "he",
        streamHeaders: Map<String, String> = emptyMap(),
        referer: String,
        movieId: String = "",
        token: Long = -1L
    ): MovieSubtitleTrack? {
        if (preferredTrack != null && preferredTrack.cues.isNotEmpty()) {
            return preferredTrack
        }
        OmniBeatDetectedStreamCache.getOnScreenSubtitleTrack(detail.movie.pageUrl)
            ?.takeIf { it.cues.isNotEmpty() }
            ?.let { return it }

        if (hlsSubPlaylistUrl.isNotBlank()) {
            val hlsTrack = fetchHlsSubtitleTrack(
                subPlaylistUrl = hlsSubPlaylistUrl,
                headers = streamHeaders,
                label = hlsSubLabel.ifBlank { "כתוביות מהשרת (HLS)" },
                language = hlsSubLang.ifBlank { "he" },
                movieId = movieId,
                token = token
            )
            if (hlsTrack != null && hlsTrack.cues.isNotEmpty()) return hlsTrack
        }

        val orderedUrls = buildList {
            preferredTrack?.url?.takeIf { it.isNotBlank() }?.let { add(it) }
            candidateSubUrls.filter { it.contains("he", true) || it.contains("heb", true) || it.contains("iw", true) }.forEach {
                if (it !in this) add(it)
            }
            candidateSubUrls.forEach { if (it !in this) add(it) }
        }
        for (u in orderedUrls) {
            val loaded = DooPlayMoviesRepository.fetchSubtitleTrack(u, referer = referer)
            if (loaded != null && loaded.cues.isNotEmpty()) return loaded
        }

        val publicTracks = OmniBeatSubtitleSourcesEngine.searchPublicSubtitles(
            imdbId = detail.imdbId,
            tmdbId = detail.tmdbId,
            originalTitle = detail.originalTitle.ifBlank { detail.movie.originalTitle },
            hebrewTitle = detail.movie.title,
            isSeries = detail.movie.isSeries,
            seasonNumber = detail.seasonNumber.coerceAtLeast(1),
            episodeNumber = detail.episodeNumber.coerceAtLeast(1)
        )
        for (trk in publicTracks.take(5)) {
            val loaded = OmniBeatSubtitleSourcesEngine.downloadAndParseSubtitle(trk.url, trk.label, trk.language)
            if (loaded != null && loaded.cues.isNotEmpty()) return loaded
        }
        return null
    }

    private suspend fun fetchHlsSubtitleTrack(
        subPlaylistUrl: String,
        headers: Map<String, String>,
        label: String,
        language: String,
        movieId: String,
        token: Long
    ): MovieSubtitleTrack? = withContext(Dispatchers.IO) {
        val rawText = fetchTextWithHeaders(subPlaylistUrl, headers, movieId) ?: return@withContext null
        val trimmed = rawText.replace("\uFEFF", "").trim()
        if (trimmed.isBlank()) return@withContext null
        if (!trimmed.startsWith("#EXTM3U", ignoreCase = true)) {
            val cues = MovieSubtitleParser.parse(trimmed)
            return@withContext if (cues.isNotEmpty()) {
                MovieSubtitleTrack(id = "hls_sub_${subPlaylistUrl.hashCode()}", label = label, language = language, url = subPlaylistUrl, cues = cues, isFromSource = true)
            } else null
        }
        val segUrls = trimmed.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { resolveRelativeUrl(it, subPlaylistUrl) }
            .take(400)
        if (segUrls.isEmpty()) return@withContext null
        val allCues = mutableListOf<MovieSubtitleCue>()
        for (batch in segUrls.chunked(8)) {
            if (movieId.isNotBlank() && token > 0L && isCancelled(movieId, token)) throw CancellationException()
            val parsedBatch = coroutineScope {
                batch.map { su ->
                    async(Dispatchers.IO) {
                        val txt = fetchTextWithHeaders(su, headers, movieId).orEmpty()
                        if (txt.isNotBlank()) MovieSubtitleParser.parse(txt) else emptyList()
                    }
                }.awaitAll().flatten()
            }
            allCues.addAll(parsedBatch)
        }
        val deduped = allCues
            .distinctBy { "${it.startMs}_${it.endMs}_${it.text}" }
            .sortedBy { it.startMs }
        if (deduped.isEmpty()) null else MovieSubtitleTrack(
            id = "hls_sub_${subPlaylistUrl.hashCode()}",
            label = label,
            language = language,
            url = subPlaylistUrl,
            cues = deduped,
            isFromSource = true
        )
    }

    private suspend fun downloadDirectVideoTurbo(
        url: String,
        headers: Map<String, String>,
        outFile: File,
        movieId: String,
        token: Long,
        title: String,
        includeSubtitles: Boolean,
        isEn: Boolean
    ): Long = withContext(Dispatchers.IO) {
        if (!isActive || isCancelled(movieId, token)) throw CancellationException()
        val probe = probeRangeSupport(url, headers, movieId)
        val totalLen = probe.first
        val supportsRange = probe.second

        if (supportsRange && totalLen >= 4L * 1024L * 1024L) {
            val workerCount = if (totalLen >= 32L * 1024L * 1024L) 8 else 4
            val ok = try {
                RandomAccessFile(outFile, "rw").use { it.setLength(totalLen) }
                val totalCopied = AtomicLong(0L)
                val startMs = System.currentTimeMillis()
                val lastUiMs = AtomicLong(0L)
                val chunkSize = (totalLen + workerCount - 1L) / workerCount

                val results = coroutineScope {
                    (0 until workerCount).map { idx ->
                        val rangeStart = idx * chunkSize
                        val rangeEnd = ((idx + 1) * chunkSize - 1L).coerceAtMost(totalLen - 1L)
                        async(Dispatchers.IO) {
                            if (rangeStart > rangeEnd) return@async true
                            downloadByteRangeWithRetries(
                                url = url,
                                headers = headers,
                                outFile = outFile,
                                startByte = rangeStart,
                                endByte = rangeEnd,
                                totalCopied = totalCopied,
                                totalLen = totalLen,
                                startMs = startMs,
                                lastUiMs = lastUiMs,
                                movieId = movieId,
                                token = token,
                                title = title,
                                includeSubtitles = includeSubtitles,
                                isEn = isEn
                            )
                        }
                    }.awaitAll()
                }
                results.all { it }
            } catch (ce: CancellationException) {
                runCatching { outFile.delete() }
                throw ce
            } catch (_: Throwable) {
                if (isCancelled(movieId, token)) {
                    runCatching { outFile.delete() }
                    throw CancellationException()
                }
                false
            }

            if (!isActive || isCancelled(movieId, token)) {
                runCatching { outFile.delete() }
                throw CancellationException()
            }
            if (ok && outFile.exists() && outFile.length() == totalLen) {
                return@withContext totalLen
            }
            outFile.delete()
        }

        if (!isActive || isCancelled(movieId, token)) throw CancellationException()

        val rb = Request.Builder().url(url).tag(movieId)
        applyDownloadHeaders(rb, headers, url)
        dlHttp.newCall(rb.build()).execute().use { resp ->
            if (!resp.isSuccessful) return@use 0L
            val body = resp.body ?: return@use 0L
            val total = body.contentLength()
            var copied = 0L
            val startMs = System.currentTimeMillis()
            var lastUiMs = 0L
            val buf = ByteArray(128 * 1024)
            body.byteStream().use { input ->
                BufferedOutputStream(FileOutputStream(outFile), 256 * 1024).use { output ->
                    while (isActive && !isCancelled(movieId, token)) {
                        val read = input.read(buf)
                        if (read == -1) break
                        if (isCancelled(movieId, token)) throw CancellationException()
                        output.write(buf, 0, read)
                        copied += read
                        val now = System.currentTimeMillis()
                        if (now - lastUiMs >= 300L) {
                            lastUiMs = now
                            emitDownloadProgress(movieId, token, title, copied, total, startMs, includeSubtitles, isEn)
                        }
                    }
                    if (!isActive || isCancelled(movieId, token)) throw CancellationException()
                    output.flush()
                }
            }
            if (total > 0L && copied < (total * 99L) / 100L) {
                runCatching { outFile.delete() }
                return@use 0L
            }
            copied
        }
    }

    private fun probeRangeSupport(url: String, headers: Map<String, String>, movieId: String): Pair<Long, Boolean> {
        return runCatching {
            val rb = Request.Builder().url(url).tag(movieId).header("Range", "bytes=0-0")
            applyDownloadHeaders(rb, headers, url)
            dlHttp.newCall(rb.build()).execute().use { resp ->
                if (resp.code == 206) {
                    val cr = resp.header("Content-Range").orEmpty()
                    val total = cr.substringAfter("/", "").trim().toLongOrNull() ?: 0L
                    if (total > 0L) return@use (total to true)
                }
                val cl = resp.header("Content-Length")?.toLongOrNull() ?: 0L
                val acceptRanges = resp.header("Accept-Ranges").orEmpty().contains("bytes", ignoreCase = true)
                cl to (acceptRanges && cl > 0L)
            }
        }.getOrDefault(0L to false)
    }

    private suspend fun downloadByteRangeWithRetries(
        url: String,
        headers: Map<String, String>,
        outFile: File,
        startByte: Long,
        endByte: Long,
        totalCopied: AtomicLong,
        totalLen: Long,
        startMs: Long,
        lastUiMs: AtomicLong,
        movieId: String,
        token: Long,
        title: String,
        includeSubtitles: Boolean,
        isEn: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        var cursor = startByte
        var attempt = 0
        val buf = ByteArray(128 * 1024)
        while (cursor <= endByte && attempt < 4 && isActive && !isCancelled(movieId, token)) {
            attempt++
            val success = try {
                val rb = Request.Builder().url(url).tag(movieId).header("Range", "bytes=$cursor-$endByte")
                applyDownloadHeaders(rb, headers, url)
                dlHttp.newCall(rb.build()).execute().use { resp ->
                    if (resp.code != 206 && !(cursor == 0L && resp.isSuccessful)) return@use false
                    val body = resp.body ?: return@use false
                    RandomAccessFile(outFile, "rw").use { raf ->
                        raf.seek(cursor)
                        body.byteStream().use { input ->
                            while (isActive && !isCancelled(movieId, token) && cursor <= endByte) {
                                val r = input.read(buf)
                                if (r == -1) break
                                if (isCancelled(movieId, token)) throw CancellationException()
                                val toWrite = minOf(r.toLong(), endByte - cursor + 1L).toInt()
                                raf.write(buf, 0, toWrite)
                                cursor += toWrite
                                val agg = totalCopied.addAndGet(toWrite.toLong())
                                val now = System.currentTimeMillis()
                                val prev = lastUiMs.get()
                                if (now - prev >= 280L && lastUiMs.compareAndSet(prev, now)) {
                                    emitDownloadProgress(movieId, token, title, agg, totalLen, startMs, includeSubtitles, isEn)
                                }
                            }
                        }
                    }
                    cursor > endByte
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (isCancelled(movieId, token)) throw CancellationException()
                false
            }
            if (isCancelled(movieId, token)) throw CancellationException()
            if (success) return@withContext true
            delay(250L * attempt)
        }
        if (isCancelled(movieId, token)) throw CancellationException()
        cursor > endByte
    }

    private suspend fun downloadHlsStreamTurbo(
        m3u8Url: String,
        initialManifest: String,
        headers: Map<String, String>,
        outFile: File,
        movieId: String,
        token: Long,
        title: String,
        includeSubtitles: Boolean,
        isEn: Boolean
    ): HlsDownloadResult = withContext(Dispatchers.IO) {
        if (!isActive || isCancelled(movieId, token)) throw CancellationException()
        var playlistUrl = m3u8Url
        var manifest = initialManifest.ifBlank {
            fetchTextWithHeaders(playlistUrl, headers, movieId)
                ?: return@withContext HlsDownloadResult(0L, false, 0.0)
        }

        var hlsSubPlaylistUrl = ""
        var hlsSubLabel = ""
        var hlsSubLang = "he"
        if (manifest.contains("#EXT-X-STREAM-INF", ignoreCase = true)) {
            pickBestHlsSubtitleTrack(manifest, playlistUrl)?.let { (u, lbl, lng) ->
                hlsSubPlaylistUrl = u
                hlsSubLabel = lbl
                hlsSubLang = lng
            }
            val bestVariant = pickBestHlsVariant(manifest, playlistUrl)
            if (bestVariant != null) {
                if (!isActive || isCancelled(movieId, token)) throw CancellationException()
                playlistUrl = bestVariant
                manifest = fetchTextWithHeaders(playlistUrl, headers, movieId)
                    ?: return@withContext HlsDownloadResult(0L, false, 0.0)
            }
        }

        var initMapUrl = ""
        var aesKeyBytes: ByteArray? = null
        var explicitIv: ByteArray? = null
        var mediaSeq = 0L
        var expectedDurationSec = 0.0

        val segmentUrls = mutableListOf<String>()
        for (rawLine in manifest.lines()) {
            val ln = rawLine.trim()
            if (ln.isBlank()) continue
            when {
                ln.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val durVal = ln.substringAfter(":").substringBefore(",").trim().toDoubleOrNull()
                    if (durVal != null && durVal > 0.0) expectedDurationSec += durVal
                }
                ln.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true) -> {
                    mediaSeq = ln.substringAfter(":").trim().toLongOrNull() ?: 0L
                }
                ln.startsWith("#EXT-X-MAP:", ignoreCase = true) -> {
                    val uriM = Regex("""URI=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(ln)
                    if (uriM != null) initMapUrl = resolveRelativeUrl(uriM.groupValues[1], playlistUrl)
                }
                ln.startsWith("#EXT-X-KEY:", ignoreCase = true) -> {
                    if (ln.contains("METHOD=AES-128", ignoreCase = true)) {
                        val uriM = Regex("""URI=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(ln)
                        if (uriM != null) {
                            val keyUrl = resolveRelativeUrl(uriM.groupValues[1], playlistUrl)
                            aesKeyBytes = fetchBytesWithRetry(keyUrl, headers, movieId, token, retries = 3)
                        }
                        val ivM = Regex("""IV=0x([0-9A-Fa-f]{1,32})""").find(ln)
                        if (ivM != null) {
                            explicitIv = hexTo16Bytes(ivM.groupValues[1])
                        }
                    }
                }
                !ln.startsWith("#") -> {
                    segmentUrls.add(resolveRelativeUrl(ln, playlistUrl))
                }
            }
        }

        if (segmentUrls.isEmpty()) return@withContext HlsDownloadResult(0L, false, 0.0)

        val isFmp4 = initMapUrl.isNotBlank()
        val totalSegs = segmentUrls.size
        val maxAllowedFailed = if (totalSegs < 25) 0 else minOf(3, maxOf(1, totalSegs / 100))
        val workerCount = minOf(16, totalSegs)
        val maxWindowAhead = 24
        val readyMap = ConcurrentHashMap<Int, ByteArray>()
        val nextClaimIdx = AtomicInteger(0)
        val nextWriteIdx = AtomicInteger(0)
        val completedSegs = AtomicInteger(0)
        val succeededSegs = AtomicInteger(0)
        val failedSegs = AtomicInteger(0)
        val consecutiveFailed = AtomicInteger(0)
        val totalCopied = AtomicLong(0L)
        val startMs = System.currentTimeMillis()

        val writeLock = Any()
        var lastUiMs = 0L

        BufferedOutputStream(FileOutputStream(outFile), 256 * 1024).use { output ->
            if (initMapUrl.isNotBlank()) {
                val mapBytes = fetchBytesWithRetry(initMapUrl, headers, movieId, token, retries = 3)
                    ?: throw java.io.IOException("Failed to fetch HLS init segment")
                output.write(mapBytes)
                totalCopied.addAndGet(mapBytes.size.toLong())
            }

            coroutineScope {
                val workers = (0 until workerCount).map {
                    async(Dispatchers.IO) {
                        while (isActive && !isCancelled(movieId, token)) {
                            val idx = nextClaimIdx.getAndIncrement()
                            if (idx >= totalSegs) break

                            while (isActive && !isCancelled(movieId, token) && idx - nextWriteIdx.get() >= maxWindowAhead) {
                                delay(25L)
                            }
                            if (!isActive || isCancelled(movieId, token)) throw CancellationException()

                            val segUrl = segmentUrls[idx]
                            var segData = if (OmniBeatSecurityGuard.isSafePublicHttpUrl(segUrl)) {
                                fetchBytesWithRetry(segUrl, headers, movieId, token, retries = 3) ?: ByteArray(0)
                            } else {
                                OmniBeatSecurityGuard.recordBlocked()
                                ByteArray(0)
                            }
                            if (!isActive || isCancelled(movieId, token)) throw CancellationException()
                            if (segData.isNotEmpty() && OmniBeatSecurityGuard.hasDangerousMagicBytes(segData, segData.size)) {
                                OmniBeatSecurityGuard.recordBlocked()
                                segData = ByteArray(0)
                            }

                            if (segData.isEmpty()) {
                                val consec = consecutiveFailed.incrementAndGet()
                                val totalFails = failedSegs.incrementAndGet()
                                if (consec >= 4 || totalFails > maxAllowedFailed) {
                                    throw java.io.IOException("HLS download interrupted ($totalFails/$totalSegs segments failed)")
                                }
                            } else {
                                consecutiveFailed.set(0)
                                succeededSegs.incrementAndGet()
                            }

                            val key = aesKeyBytes
                            if (key != null && key.size == 16 && segData.isNotEmpty()) {
                                val iv = explicitIv ?: sequenceToIvBytes(mediaSeq + idx.toLong())
                                segData = decryptAes128Cbc(segData, key, iv)
                            }
                            if (!isFmp4 && segData.size > 376) {
                                segData = stripFakeMpegTsPrefix(segData)
                            }
                            readyMap[idx] = segData
                            val doneCount = completedSegs.incrementAndGet()
                            val bytesSoFar = totalCopied.addAndGet(segData.size.toLong())

                            synchronized(writeLock) {
                                if (isCancelled(movieId, token)) throw CancellationException()
                                while (true) {
                                    val wIdx = nextWriteIdx.get()
                                    val chunk = readyMap.remove(wIdx) ?: break
                                    if (chunk.isNotEmpty()) output.write(chunk)
                                    nextWriteIdx.incrementAndGet()
                                }
                                val now = System.currentTimeMillis()
                                if (now - lastUiMs >= 260L || doneCount == totalSegs) {
                                    lastUiMs = now
                                    val pct = ((doneCount * 96) / totalSegs).coerceIn(1, 96)
                                    val mb = "%.1f MB".format(bytesSoFar / (1024.0 * 1024.0))
                                    val speedStr = formatSpeedMbps(bytesSoFar, startMs)
                                    val metricsLtr = "\u200E$pct% • $mb$speedStr\u200E"
                                    updateProgress(
                                        MovieDownloadProgress(
                                            movieId = movieId,
                                            title = title,
                                            progressPct = pct,
                                            statusLabel = if (isEn) "Downloading $metricsLtr" else "מוריד $metricsLtr",
                                            includesSubtitles = includeSubtitles,
                                            downloadedBytes = bytesSoFar,
                                            totalBytes = 0L
                                        ),
                                        token
                                    )
                                }
                            }
                        }
                    }
                }
                workers.awaitAll()
            }

            if (!isActive || isCancelled(movieId, token)) throw CancellationException()
            if (succeededSegs.get() < totalSegs - maxAllowedFailed) {
                throw java.io.IOException("Incomplete HLS stream (${succeededSegs.get()}/$totalSegs)")
            }

            synchronized(writeLock) {
                while (true) {
                    val wIdx = nextWriteIdx.get()
                    val chunk = readyMap.remove(wIdx) ?: break
                    if (chunk.isNotEmpty()) output.write(chunk)
                    nextWriteIdx.incrementAndGet()
                }
            }
            if (nextWriteIdx.get() < totalSegs) {
                throw java.io.IOException("Incomplete HLS write (${nextWriteIdx.get()}/$totalSegs)")
            }
            output.flush()
        }
        HlsDownloadResult(
            bytesWritten = totalCopied.get(),
            isFmp4 = isFmp4,
            expectedDurationSec = expectedDurationSec,
            hlsSubtitlePlaylistUrl = hlsSubPlaylistUrl,
            hlsSubtitleLabel = hlsSubLabel,
            hlsSubtitleLang = hlsSubLang
        )
    }

    private fun stripFakeMpegTsPrefix(data: ByteArray): ByteArray {
        if (data[0] == 0x47.toByte() && data[188] == 0x47.toByte()) return data
        val limit = minOf(2048, data.size - 377)
        for (offset in 1..limit) {
            if (data[offset] == 0x47.toByte() && data[offset + 188] == 0x47.toByte() && data[offset + 376] == 0x47.toByte()) {
                return data.copyOfRange(offset, data.size)
            }
        }
        return data
    }

    private suspend fun fetchBytesWithRetry(
        url: String,
        headers: Map<String, String>,
        movieId: String,
        token: Long,
        retries: Int = 3
    ): ByteArray? {
        for (attempt in 1..retries) {
            if (isCancelled(movieId, token)) throw CancellationException()
            val res = try {
                val rb = Request.Builder().url(url).tag(movieId)
                applyDownloadHeaders(rb, headers, url)
                dlHttp.newCall(rb.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    resp.body?.bytes()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (isCancelled(movieId, token)) throw CancellationException()
                null
            }
            if (isCancelled(movieId, token)) throw CancellationException()
            if (res != null && res.isNotEmpty()) return res
            if (attempt < retries) delay(180L * attempt)
        }
        return null
    }

    private fun decryptAes128Cbc(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        return runCatching {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            cipher.doFinal(data)
        }.getOrDefault(data)
    }

    private fun hexTo16Bytes(hex: String): ByteArray {
        val padded = hex.padStart(32, '0').takeLast(32)
        val out = ByteArray(16)
        for (i in 0 until 16) {
            out[i] = padded.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    private fun sequenceToIvBytes(seq: Long): ByteArray {
        val out = ByteArray(16)
        var v = seq
        for (i in 15 downTo 8) {
            out[i] = (v and 0xFFL).toByte()
            v = v ushr 8
        }
        return out
    }

    private fun emitDownloadProgress(
        movieId: String,
        token: Long,
        title: String,
        copied: Long,
        total: Long,
        startMs: Long,
        includeSubtitles: Boolean,
        isEn: Boolean
    ) {
        if (isCancelled(movieId, token)) return
        val pct = if (total > 0L) ((copied * 96L) / total).toInt().coerceIn(1, 96) else -1
        val mb = "%.1f MB".format(copied / (1024.0 * 1024.0))
        val speedStr = formatSpeedMbps(copied, startMs)
        val metricsLtr = if (total > 0L) "\u200E$pct% • $mb$speedStr\u200E" else "\u200E$mb$speedStr\u200E"
        updateProgress(
            MovieDownloadProgress(
                movieId = movieId,
                title = title,
                progressPct = pct,
                statusLabel = if (isEn) "Downloading $metricsLtr" else "מוריד $metricsLtr",
                includesSubtitles = includeSubtitles,
                downloadedBytes = copied,
                totalBytes = total.coerceAtLeast(0L)
            ),
            token
        )
    }

    private fun formatSpeedMbps(bytes: Long, startMs: Long): String {
        val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000.0).coerceAtLeast(0.4)
        val mbPerSec = (bytes / (1024.0 * 1024.0)) / elapsedSec
        return if (mbPerSec >= 0.05) " • %.1f MB/s".format(mbPerSec) else ""
    }

    private fun pickBestHlsVariant(masterText: String, baseUrl: String): String? {
        val lines = masterText.lines().map { it.trim() }
        val variants = mutableListOf<Pair<Long, String>>()
        for (i in lines.indices) {
            val ln = lines[i]
            if (ln.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                val bw = Regex("""BANDWIDTH=(\d+)""").find(ln)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                val nextUrl = lines.getOrNull(i + 1)?.takeIf { it.isNotBlank() && !it.startsWith("#") } ?: continue
                variants.add(bw to resolveRelativeUrl(nextUrl, baseUrl))
            }
        }
        if (variants.isEmpty()) return null
        if (OmniBeatMoviesStore.currentDisplayPrefs().isSmartQualityActive) {
            // Crisp mobile HD cap (~3.0 Mbps -> sharp 720p/efficient 1080p, avoids bloated 10-25 Mbps 4K variants)
            val balanced = variants.filter { it.first in 1L..3_000_000L }.maxByOrNull { it.first }
            if (balanced != null) return balanced.second
            return variants.minByOrNull { if (it.first > 0L) it.first else Long.MAX_VALUE }?.second
        }
        return variants.maxByOrNull { it.first }?.second
    }

    private fun pickBestHlsSubtitleTrack(masterText: String, baseUrl: String): Triple<String, String, String>? {
        val candidates = mutableListOf<Pair<Int, Triple<String, String, String>>>()
        for (rawLine in masterText.lines()) {
            val ln = rawLine.trim()
            if (!ln.startsWith("#EXT-X-MEDIA:", ignoreCase = true)) continue
            if (!ln.contains("TYPE=SUBTITLES", ignoreCase = true)) continue
            val uri = Regex("""URI=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(ln)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (uri.isBlank()) continue
            val absUri = resolveRelativeUrl(uri, baseUrl)
            val name = Regex("""NAME=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(ln)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val lang = Regex("""LANGUAGE=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(ln)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val isDefault = ln.contains("DEFAULT=YES", ignoreCase = true)
            val isAuto = ln.contains("AUTOSELECT=YES", ignoreCase = true)
            val isHe = lang.equals("he", true) || lang.equals("heb", true) || lang.equals("iw", true) ||
                name.contains("hebrew", true) || name.contains("עברית")
            var score = 10
            if (isHe) score += 100
            if (isDefault) score += 40
            if (isAuto) score += 15
            val label = name.ifBlank { if (isHe) "עברית (מהשרת)" else "כתוביות מהשרת" }
            val normLang = if (isHe) "he" else lang.ifBlank { "auto" }
            candidates.add(score to Triple(absUri, label, normLang))
        }
        return candidates.maxByOrNull { it.first }?.second
    }

    private fun fetchTextWithHeaders(url: String, headers: Map<String, String>, callTag: String = ""): String? {
        return runCatching {
            val rb = Request.Builder().url(url)
            if (callTag.isNotBlank()) rb.tag(callTag)
            applyDownloadHeaders(rb, headers, url)
            dlHttp.newCall(rb.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    private fun resolveRelativeUrl(candidate: String, baseUrl: String): String {
        val c = candidate.trim()
        if (c.startsWith("http://", true) || c.startsWith("https://", true)) return c
        if (c.startsWith("//")) return "https:$c"
        val parsed = runCatching { Uri.parse(baseUrl) }.getOrNull() ?: return c
        val origin = "${parsed.scheme ?: "https"}://${parsed.authority.orEmpty()}"
        if (c.startsWith("/")) return "$origin$c"
        val pathDir = baseUrl.substringBefore("?").substringBeforeLast("/", origin)
        return "$pathDir/$c"
    }

    private fun exportFileToDeviceDownloads(
        context: Context,
        srcFile: File,
        displayName: String,
        mimeType: String
    ): String {
        if (!srcFile.exists() || srcFile.length() <= 0L) return ""
        val safeName = displayName
            .replace("\u0000", "")
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace("..", "")
            .trim()
        val fileExt = safeName.substringAfterLast('.', "").lowercase()
        if (!OmniBeatSecurityGuard.isSafeExportExtension(fileExt)) return ""
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/OmniBeat Movies")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching ""
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(srcFile).use { inp -> inp.copyTo(out, 128 * 1024) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri.toString()
            } else {
                @Suppress("DEPRECATION")
                val dlDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "OmniBeat Movies")
                    .apply { if (!exists()) mkdirs() }
                val dst = File(dlDir, safeName)
                srcFile.copyTo(dst, overwrite = true)
                Uri.fromFile(dst).toString()
            }
        }.getOrDefault("")
    }

    private fun sanitizeFileName(raw: String): String {
        return raw
            .replace("\u0000", "")
            .replace("..", "")
            .replace(Regex("""[\\/:*?"<>|]+"""), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trimStart('.')
            .take(54)
            .ifBlank { "OmniBeat_Movie" }
    }

    private fun looksLikeDirectVideoUrl(url: String): Boolean {
        val low = url.lowercase()
        return low.contains(".mp4") || low.contains(".m3u8") || low.contains(".webm") || low.contains(".mkv")
    }

    /**
     * Fast (~5ms) check that detects raw .ts files OR fragmented/unindexed .mp4 files
     * whose seek table snaps back to 00:00 when skipping ahead.
     */
    private fun readActualVideoDurationSec(file: File): Double {
        if (!file.exists() || file.length() < 8_192L) return 0.0
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            var maxUs = 0L
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                    val d = runCatching { fmt.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
                    if (d > maxUs) maxUs = d
                }
            }
            maxUs / 1_000_000.0
        } catch (_: Throwable) {
            0.0
        } finally {
            runCatching { extractor.release() }
        }
    }

    fun needsSeekIndexRepair(file: File): Boolean {
        if (!file.exists() || file.length() < 32_768L) return false
        if (file.name.endsWith(".ts", ignoreCase = true)) return true
        if (!file.name.endsWith(".mp4", ignoreCase = true) && !file.name.endsWith(".part", ignoreCase = true)) return false
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            var videoTrack = -1
            var durationUs = 0L
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    videoTrack = i
                    if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                        durationUs = fmt.getLong(MediaFormat.KEY_DURATION)
                    }
                    break
                }
            }
            if (videoTrack < 0 || durationUs <= 20_000_000L) return false
            extractor.selectTrack(videoTrack)
            val probeTargetUs = minOf(durationUs / 3L, 45_000_000L).coerceAtLeast(15_000_000L)
            extractor.seekTo(probeTargetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val landedUs = extractor.sampleTime
            // If seeking to 15-45s lands back near 00:00, the container lacks a usable seek index!
            landedUs < 2_000_000L
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    /**
     * Automatically upgrades an already-downloaded unseekable .ts or fragmented .mp4 record
     * into a properly indexed standard .mp4 (one-time lossless remux, zero quality loss).
     */
    suspend fun ensureSeekableOfflineRecord(
        context: Context,
        record: DownloadedMovieRecord,
        onProgressPct: (Int) -> Unit = {}
    ): DownloadedMovieRecord = withContext(Dispatchers.IO) {
        val srcFile = File(record.videoFilePath)
        if (!srcFile.exists() || !needsSeekIndexRepair(srcFile)) return@withContext record

        val parentDir = srcFile.parentFile ?: return@withContext record
        val baseNameNoExt = srcFile.nameWithoutExtension
        val tempRemux = File(parentDir, "${baseNameNoExt}_seekfix.mp4")
        if (tempRemux.exists()) tempRemux.delete()

        val existingEmbeddedSub = if (record.hasEmbeddedSubtitles && !record.hasHardcodedSubtitles) {
            OmniBeatMp4SubtitleMuxer.extractEmbeddedSubtitles(srcFile)
        } else null
        val ok = remuxToSeekableMp4(
            inputFile = srcFile,
            outputFile = tempRemux,
            onProgressPct = onProgressPct
        )
        if (ok && existingEmbeddedSub != null && existingEmbeddedSub.cues.isNotEmpty()) {
            val reEmbedded = File(parentDir, "${baseNameNoExt}_seekfix_sub.mp4")
            if (OmniBeatMp4SubtitleMuxer.embedSubtitlesIntoMp4(tempRemux, reEmbedded, existingEmbeddedSub.cues, existingEmbeddedSub.language, existingEmbeddedSub.label)) {
                runCatching { tempRemux.delete() }
                runCatching { reEmbedded.renameTo(tempRemux) }
            } else {
                runCatching { reEmbedded.delete() }
            }
        }
        if (!ok || !tempRemux.exists() || tempRemux.length() <= 16_384L) {
            runCatching { tempRemux.delete() }
            return@withContext record
        }

        val targetMp4 = File(parentDir, "$baseNameNoExt.mp4")
        if (srcFile.absolutePath.equals(targetMp4.absolutePath, ignoreCase = true)) {
            runCatching { srcFile.delete() }
        } else {
            runCatching { if (targetMp4.exists()) targetMp4.delete() }
        }
        if (!tempRemux.renameTo(targetMp4)) {
            runCatching { tempRemux.copyTo(targetMp4, overwrite = true) }
            runCatching { tempRemux.delete() }
        }
        if (!srcFile.absolutePath.equals(targetMp4.absolutePath, ignoreCase = true)) {
            runCatching { srcFile.delete() }
        }

        // Replace broken public Downloads copy with the clean seekable MP4
        val appCtx = context.applicationContext
        runCatching {
            if (record.publicVideoUri.isNotBlank()) {
                appCtx.contentResolver.delete(Uri.parse(record.publicVideoUri), null, null)
            }
        }
        val safeBaseName = sanitizeFileName(record.movie.title.ifBlank { "OmniBeat_Movie" })
        val newPublicUri = exportFileToDeviceDownloads(appCtx, targetMp4, "$safeBaseName.mp4", "video/mp4")

        val updated = record.copy(
            videoFilePath = targetMp4.absolutePath,
            publicVideoUri = newPublicUri.ifBlank { record.publicVideoUri },
            sizeBytes = targetMp4.length()
        )
        OmniBeatMoviesStore.saveDownloadedMovie(appCtx, updated)
        updated
    }

    /**
     * Lossless bitstream remuxer (MediaExtractor -> MediaMuxer):
     * Converts raw MPEG-TS (.ts) or fragmented fMP4 into a standard flat MP4 container
     * with a complete moov/stss keyframe seek table and normalized monotonic timestamps.
     */
    private fun remuxToSeekableMp4(
        inputFile: File,
        outputFile: File,
        movieId: String = "",
        token: Long = -1L,
        onProgressPct: ((Int) -> Unit)? = null
    ): Boolean {
        if (!inputFile.exists() || inputFile.length() < 8_192L) return false
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            extractor.setDataSource(inputFile.absolutePath)
            val trackCount = extractor.trackCount
            if (trackCount <= 0) return false

            val mx = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mx

            val srcToMuxTrack = HashMap<Int, Int>()
            val isVideoTrack = HashMap<Int, Boolean>()
            var videoTracksAdded = 0
            var maxDurationUs = 0L
            var maxInputBufSize = 2 * 1024 * 1024

            for (i in 0 until trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
                val isVid = mime == "video/avc" || mime == "video/hevc" || mime == "video/mp4v-es" ||
                    mime == "video/av01" || mime == "video/3gpp"
                val isAud = mime.startsWith("audio/mp4a") || mime == "audio/mpeg" ||
                    mime == "audio/ac3" || mime == "audio/eac3"
                if (!isVid && !isAud) continue

                val muxIdx = runCatching { mx.addTrack(format) }.getOrNull() ?: continue
                extractor.selectTrack(i)
                srcToMuxTrack[i] = muxIdx
                isVideoTrack[i] = isVid
                if (isVid) videoTracksAdded++

                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    val d = runCatching { format.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
                    if (d > maxDurationUs) maxDurationUs = d
                }
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    val sz = runCatching { format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(0)
                    if (sz > maxInputBufSize) maxInputBufSize = sz
                }
            }

            if (videoTracksAdded == 0 || srcToMuxTrack.isEmpty()) return false

            mx.start()
            muxerStarted = true

            val bufferCapacity = maxInputBufSize.coerceIn(2 * 1024 * 1024, 6 * 1024 * 1024)
            val byteBuf = ByteBuffer.allocateDirect(bufferCapacity)
            val bufferInfo = MediaCodec.BufferInfo()

            var globalBasePtsUs = -1L
            val maxRawPtsByTrack = HashMap<Int, Long>()
            val shiftByTrack = HashMap<Int, Long>()
            val maxWrittenByTrack = HashMap<Int, Long>()
            val lastWrittenByTrack = HashMap<Int, Long>()

            var sampleCounter = 0L
            var lastReportedPct = -1

            while (true) {
                if ((sampleCounter and 255L) == 0L && movieId.isNotBlank() && token > 0L && isCancelled(movieId, token)) {
                    return false
                }
                val srcTrack = extractor.sampleTrackIndex
                if (srcTrack < 0) break
                val muxTrack = srcToMuxTrack[srcTrack]
                if (muxTrack == null) {
                    extractor.advance()
                    continue
                }

                byteBuf.clear()
                val sampleSize = extractor.readSampleData(byteBuf, 0)
                if (sampleSize < 0) break
                val rawPts = extractor.sampleTime
                if (sampleSize == 0 || rawPts < 0L) {
                    extractor.advance()
                    continue
                }

                if (globalBasePtsUs < 0L) globalBasePtsUs = rawPts

                val isVid = isVideoTrack[srcTrack] == true
                val defaultStepUs = if (isVid) 33_333L else 21_333L
                val prevMaxRaw = maxRawPtsByTrack[srcTrack]
                var shift = shiftByTrack[srcTrack] ?: 0L
                val prevMaxWritten = maxWrittenByTrack[srcTrack] ?: -1L
                val prevLastWritten = lastWrittenByTrack[srcTrack] ?: -1L

                // Handle real HLS segment PTS resets (>2s backwards) or massive gaps (>30s forward)
                // while preserving normal H.264/HEVC B-frame presentation ordering!
                if (prevMaxRaw != null && prevMaxWritten >= 0L) {
                    if (rawPts < prevMaxRaw - 2_000_000L || rawPts > prevMaxRaw + 30_000_000L) {
                        val targetNext = prevMaxWritten + defaultStepUs
                        shift = targetNext - (rawPts - globalBasePtsUs)
                        shiftByTrack[srcTrack] = shift
                        maxRawPtsByTrack[srcTrack] = rawPts
                    } else if (rawPts > prevMaxRaw) {
                        maxRawPtsByTrack[srcTrack] = rawPts
                    }
                } else {
                    maxRawPtsByTrack[srcTrack] = rawPts
                }

                var normPts = (rawPts - globalBasePtsUs) + shift
                if (normPts < 0L) normPts = if (prevMaxWritten >= 0L) prevMaxWritten + 1_000L else 0L
                if (!isVid && prevLastWritten >= 0L && normPts <= prevLastWritten) {
                    normPts = prevLastWritten + 1L
                }

                val extFlags = extractor.sampleFlags
                var muxFlags = 0
                if ((extFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    muxFlags = muxFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    (extFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0
                ) {
                    muxFlags = muxFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                }

                bufferInfo.offset = 0
                bufferInfo.size = sampleSize
                bufferInfo.presentationTimeUs = normPts
                bufferInfo.flags = muxFlags

                try {
                    mx.writeSampleData(muxTrack, byteBuf, bufferInfo)
                } catch (_: IllegalArgumentException) {
                    val safePts = (prevMaxWritten.coerceAtLeast(0L)) + 1_000L
                    bufferInfo.presentationTimeUs = safePts
                    normPts = safePts
                    runCatching { mx.writeSampleData(muxTrack, byteBuf, bufferInfo) }
                }

                lastWrittenByTrack[srcTrack] = normPts
                if (normPts > prevMaxWritten) maxWrittenByTrack[srcTrack] = normPts

                sampleCounter++
                if (onProgressPct != null && maxDurationUs > 0L && (sampleCounter and 1023L) == 0L) {
                    val pct = ((normPts * 100L) / maxDurationUs).toInt().coerceIn(1, 99)
                    if (pct != lastReportedPct) {
                        lastReportedPct = pct
                        onProgressPct(pct)
                    }
                }

                extractor.advance()
            }

            mx.stop()
            muxerStarted = false
            mx.release()
            muxer = null
            extractor.release()

            val minExpectedBytes = maxOf(16_384L, inputFile.length() / 4L)
            outputFile.exists() && outputFile.length() >= minExpectedBytes && !needsSeekIndexRepair(outputFile)
        } catch (_: Throwable) {
            runCatching { outputFile.delete() }
            false
        } finally {
            runCatching {
                if (muxerStarted) muxer?.stop()
            }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun updateProgress(p: MovieDownloadProgress, token: Long) {
        if (isCancelled(p.movieId, token)) return
        _activeDownloads.update { it + (p.movieId to p) }
    }
}

// =====================================================================
// ADVANCED IRRELEVANT SERVER FILTERING, HEALTH PROBING & DIVERSITY ENGINE
// - Pre-filters irrelevant/login-gated/trailer/ad/shortener/source-site servers
// - Deep parallel probing (~3.5s budget) with redirect-relevance check,
//   2-hop nested iframe/meta-refresh inspection, DMCA/geo-block/captcha/parked detection
// - Backend-family diversity interleaving + exponential host circuit-breaker
// - Clean sequential relabeling so only verified working servers appear
// =====================================================================
data class ServerFilterResult(
    val servers: List<MovieServerOption>,
    val totalChecked: Int = servers.size,
    val filteredOutCount: Int = 0
)

object OmniBeatServerHealthEngine {
    private data class CachedHealth(
        val alive: Boolean,
        val latencyMs: Long,
        val checkedAtMs: Long,
        val hardDead: Boolean = false,
        val reason: String = ""
    )

    private const val CACHE_TTL_MS = 10 * 60 * 1000L
    private const val HOST_PENALTY_TTL_MS = 5 * 60 * 1000L
    private const val CIRCUIT_BREAKER_FAILS = 3

    private val urlCache = ConcurrentHashMap<String, CachedHealth>()
    private val hostFails = ConcurrentHashMap<String, Pair<Int, Long>>()
    private val hostWins = ConcurrentHashMap<String, Int>()

    private val fastHttp: OkHttpClient by lazy {
        val disp = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 8
        }
        OkHttpClient.Builder()
            .dispatcher(disp)
            .connectionPool(ConnectionPool(20, 60, TimeUnit.SECONDS))
            .connectTimeout(2_400, TimeUnit.MILLISECONDS)
            .readTimeout(2_800, TimeUnit.MILLISECONDS)
            .callTimeout(3_600, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val IRRELEVANT_HOST_KEYWORDS = listOf(
        "youtube.com", "youtu.be", "vimeo.com", "dailymotion.com", "tiktok.com",
        "facebook.com", "instagram.com", "twitter.com", "x.com", "reddit.com",
        "bit.ly", "tinyurl.com", "adf.ly", "ouo.io", "ouo.press", "shrinkme",
        "bc.vc", "clk.sh", "linkvertise", "sub2unlock", "exe.io", "fc.lc",
        "shorte.st", "cuty.io", "gplinks", "droplink", "adfly", "popads",
        "sedoparking", "bodis.com", "hugedomains", "dan.com", "afternic",
        "godaddy.com", "namecheap.com", "cloudflare.com/5xx", "gravatar.com"
    )

    private val IRRELEVANT_LABEL_OR_URL_TOKENS = listOf(
        "trailer", "teaser", "promo", "טריילר", "פרומו",
        "wp-login", "/login", "/register", "/signup", "הרשמה", "התחברות",
        "paywall", "subscribe", "vip-only", "premium-only", "buy-now"
    )

    private val IRRELEVANT_REDIRECT_PATHS = setOf(
        "", "/", "/home", "/index", "/index.html", "/index.php",
        "/404", "/404.html", "/not-found", "/error", "/login", "/register",
        "/signup", "/dmca", "/suspended", "/blocked", "/maintenance", "/coming-soon"
    )

    private val DEAD_SIGNATURES = listOf(
        "media not found", "movie not found", "video not found", "not found!",
        "episode not found", "season not found", "show not found", "series not found",
        "this media is unavailable", "this content is unavailable", "this movie is not available",
        "this video is unavailable", "this video does not exist", "we couldn't find this content",
        "couldn't find this content", "could not find this content", "no sources found",
        "no streams found", "no servers found", "no video found", "source not found",
        "file was deleted", "file has been removed", "file not found", "video removed",
        "video has been deleted", "content not available", "currently unavailable",
        "coming soon", "not released yet", "invalid imdb", "invalid tmdb", "invalid id",
        "broken link", "stream offline", "server offline", "deleted due to",
        "dmca", "copyright infringement", "copyright claim", "taken down",
        "unavailable in your country", "not available in your region", "geo-blocked",
        "access denied", "404 not found", "error 404", "page not found",
        "error code 522", "error code 521", "error code 520", "error code 523", "error code 524",
        "502 bad gateway", "503 service", "504 gateway", "origin is unreachable",
        "web server is down", "connection timed out", "account suspended",
        "domain is parked", "domain for sale", "buy this domain", "this domain has expired",
        "login required", "sign in to watch", "create a free account", "register to watch",
        "please login", "לצפייה בסרט יש להתחבר", "יש להתחבר כדי לצפות"
    )

    private val HEBREW_SUB_EMBED_HOSTS = listOf(
        "vidsrcme.ru", "vidsrc-embed.ru", "vidsrc-embed.su", "vidsrc.to", "vidsrc.cc", "vidsrc.xyz",
        "vidsrc.vip", "vidsrc.su", "vidsrc.pm", "vidsrc.pro", "pstream.org", "vidfast.pro",
        "vidlink.pro", "vidplus.to", "vidora.su", "vidzee.wtf", "vidnest.fun", "autoembed.co",
        "videasy.net", "rivestream.org", "vixsrc.to", "111movies.com", "vidjoy.pro", "vidrock.net",
        "nontongo.win", "moviesapi.to"
    )

    private fun hostOf(url: String): String =
        runCatching { Uri.parse(url).host.orEmpty().lowercase().removePrefix("www.") }.getOrDefault("")

    private fun backendFamilyOf(host: String, srv: MovieServerOption): String {
        if (srv.id.startsWith("gdrive_") || host.contains("drive.google.com")) return "gdrive"
        if (srv.id.startsWith("tg_") || host.contains("t.me") || host.contains("telesco.pe")) return "telegram"
        if (srv.directStreamUrl.isNotBlank()) return "direct_${host.substringBefore('.')}"
        return when {
            host.contains("vidsrcme") || host.contains("vidsrc-embed") || host.contains("vidsrc.xyz") || host.contains("vsrc.su") -> "vidsrc_ru"
            host.contains("vidsrc.to") || host.contains("vidsrc.pm") || host.contains("vidsrc.pro") -> "vidsrc_to"
            host.contains("vidsrc.cc") || host.contains("vidsrc.vip") || host.contains("vidsrc.su") -> "vidsrc_cc"
            host.contains("pstream") -> "pstream"
            host.contains("vidfast") -> "vidfast"
            host.contains("vidplus") -> "vidplus"
            host.contains("vidora") -> "vidora"
            host.contains("vidzee") -> "vidzee"
            host.contains("vidnest") -> "vidnest"
            host.contains("videasy") -> "videasy"
            host.contains("vidlink") -> "vidlink"
            host.contains("autoembed") -> "autoembed"
            host.contains("rivestream") -> "rivestream"
            host.contains("vixsrc") -> "vixsrc"
            host.contains("111movies") -> "111movies"
            host.contains("vidjoy") -> "vidjoy"
            host.contains("smashy") -> "smashy"
            host.contains("vidrock") -> "vidrock"
            host.contains("nontongo") -> "nontongo"
            host.contains("hnembed") -> "hnembed"
            host.contains("multiembed") -> "multiembed"
            host.contains("2embed") -> "2embed"
            host.contains("moviesapi") -> "moviesapi"
            else -> host.ifBlank { "other" }
        }
    }

    private fun canonicalServerKey(srv: MovieServerOption): String {
        val raw = srv.directStreamUrl.ifBlank { srv.embedUrl }.trim()
        val parsed = runCatching { Uri.parse(raw) }.getOrNull() ?: return raw.lowercase()
        val host = parsed.host.orEmpty().lowercase().removePrefix("www.")
        val path = parsed.path.orEmpty().trimEnd('/').lowercase()
        val keptParams = listOf("id", "type", "season", "episode", "s", "e", "video_id", "tmdb")
            .mapNotNull { k -> parsed.getQueryParameter(k)?.let { "$k=$it" } }
            .joinToString("&")
        return "$host$path?$keptParams"
    }

    fun isIrrelevantOrJunkServer(srv: MovieServerOption, sourceBaseUrl: String): Boolean {
        val target = srv.directStreamUrl.ifBlank { srv.embedUrl }.trim()
        if (target.isBlank()) return true
        if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(target)) return true
        if (OmniBeatSecurityGuard.isBlockedTrackerOrAdUrl(target)) return true
        if (srv.isHeadlessPageExtractor) {
            val lowTarget = target.lowercase()
            return IRRELEVANT_LABEL_OR_URL_TOKENS.any { lowTarget.contains(it) }
        }
        if (sourceBaseUrl.isNotBlank() && DooPlayMoviesRepository.isSourceWebsiteUrl(target, sourceBaseUrl)) return true

        val lowUrl = target.lowercase()
        val lowLabel = srv.label.lowercase()
        val host = hostOf(target)
        if (host.isBlank()) return true
        if (IRRELEVANT_HOST_KEYWORDS.any { host == it || host.endsWith(".$it") || lowUrl.contains(it) }) return true
        if (IRRELEVANT_LABEL_OR_URL_TOKENS.any { lowUrl.contains(it) || lowLabel.contains(it) }) return true

        val pathNoQuery = lowUrl.substringBefore('?').substringBefore('#')
        val badStaticExts = listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".svg", ".css", ".js", ".pdf", ".txt")
        if (badStaticExts.any { pathNoQuery.endsWith(it) }) return true

        return false
    }

    private fun isHebrewSourceServer(srv: MovieServerOption): Boolean {
        return srv.langLabel.contains("עברית") ||
            srv.label.contains("עברית") ||
            srv.langLabel.contains("Google Drive", true) ||
            srv.langLabel.contains("טלגרם") ||
            srv.id.startsWith("gdrive_") ||
            srv.id.startsWith("dp_") ||
            srv.id.startsWith("iframe_") ||
            srv.id.startsWith("ep_iframe_") ||
            srv.id.startsWith("tg_") ||
            srv.id.startsWith("direct_stream_")
    }

    private fun serverSubtitleTierScore(srv: MovieServerOption, host: String): Int {
        if (isHebrewSourceServer(srv)) {
            return if (srv.directStreamUrl.isNotBlank()) 4_400 else 4_100
        }
        val isBackup = srv.langLabel.contains("גיבוי")
        val hasBuiltInHebrewSubs = HEBREW_SUB_EMBED_HOSTS.any { h -> host == h || host.endsWith(".$h") }
        return when {
            hasBuiltInHebrewSubs && !isBackup -> 3_200
            hasBuiltInHebrewSubs -> 2_650
            !isBackup -> 2_250
            else -> 1_450
        }
    }

    fun reportPlaybackFailure(url: String) {
        val clean = url.trim()
        if (clean.isBlank()) return
        urlCache[clean] = CachedHealth(alive = false, latencyMs = 9_999L, checkedAtMs = System.currentTimeMillis(), hardDead = true, reason = "playback_failed")
        val h = hostOf(clean)
        if (h.isNotBlank()) {
            val prev = hostFails[h]?.first ?: 0
            hostFails[h] = (prev + 1).coerceAtMost(10) to System.currentTimeMillis()
        }
    }

    fun reportPlaybackSuccess(url: String) {
        val clean = url.trim()
        if (clean.isBlank()) return
        val prev = urlCache[clean]
        urlCache[clean] = CachedHealth(alive = true, latencyMs = prev?.latencyMs ?: 320L, checkedAtMs = System.currentTimeMillis())
        val h = hostOf(clean)
        if (h.isNotBlank()) {
            hostFails.remove(h)
            hostWins[h] = ((hostWins[h] ?: 0) + 1).coerceAtMost(25)
        }
    }

    fun clearHealthCache() {
        urlCache.clear()
        hostFails.clear()
    }

    fun getCachedLatencyMs(url: String): Long {
        val c = urlCache[url.trim()] ?: return 0L
        return if (c.alive && c.latencyMs in 1L..8_999L) c.latencyMs else 0L
    }

    private fun isCircuitBreakerTripped(host: String): Boolean {
        val entry = hostFails[host] ?: return false
        if (System.currentTimeMillis() - entry.second > HOST_PENALTY_TTL_MS) {
            hostFails.remove(host)
            return false
        }
        return entry.first >= CIRCUIT_BREAKER_FAILS
    }

    private fun hostPenaltyScore(host: String): Int {
        val entry = hostFails[host] ?: return 0
        if (System.currentTimeMillis() - entry.second > HOST_PENALTY_TTL_MS) {
            hostFails.remove(host)
            return 0
        }
        return when (entry.first) {
            1 -> 180
            2 -> 460
            else -> 1_100
        }
    }

    private fun cleanRelabelServers(servers: List<MovieServerOption>): List<MovieServerOption> {
        var directIdx = 0
        return servers.map { srv ->
            val m = Regex("""^שרת ישיר\s+\d+\s*(.+)$""").find(srv.label.trim())
            if (m != null) {
                directIdx++
                srv.copy(label = "שרת ישיר $directIdx ${m.groupValues[1].trim()}")
            } else {
                srv
            }
        }
    }

    suspend fun filterAndRankServers(
        servers: List<MovieServerOption>,
        referer: String,
        sourceBaseUrl: String
    ): List<MovieServerOption> = filterAndRankServersDetailed(servers, referer, sourceBaseUrl).servers

    suspend fun filterAndRankServersDetailed(
        servers: List<MovieServerOption>,
        referer: String,
        sourceBaseUrl: String,
        forceFullScan: Boolean = false
    ): ServerFilterResult = withContext(Dispatchers.IO) {
        val totalInput = servers.size
        if (servers.isEmpty()) return@withContext ServerFilterResult(emptyList(), 0, 0)

        // Stage 1: Static irrelevance pre-filter & canonical deduplication
        val validAll = servers
            .filterNot { isIrrelevantOrJunkServer(it, sourceBaseUrl) }
            .distinctBy { canonicalServerKey(it) }

        val headlessServers = validAll.filter { it.isHeadlessPageExtractor }
        val preFiltered = validAll.filterNot { it.isHeadlessPageExtractor }

        if (preFiltered.isEmpty()) {
            return@withContext ServerFilterResult(
                servers = headlessServers,
                totalChecked = totalInput,
                filteredOutCount = (totalInput - headlessServers.size).coerceAtLeast(0)
            )
        }

        val liteScan = !forceFullScan && OmniBeatMoviesStore.currentDisplayPrefs().isLiteServerScanActive
        val serversToProbe = if (liteScan && preFiltered.size > 10) preFiltered.take(10) else preFiltered
        val unprobedBackups = if (liteScan && preFiltered.size > 10) preFiltered.drop(10) else emptyList()
        val probeHops = if (liteScan) 1 else 2

        // Stage 2: Parallel health & relevance probing (lite mode probes top 10 and keeps all backups selectable!)
        val probed = coroutineScope {
            serversToProbe.mapIndexed { origIdx, srv ->
                async(Dispatchers.IO) {
                    val target = srv.directStreamUrl.ifBlank { srv.embedUrl }
                    val host = hostOf(target)
                    if (isCircuitBreakerTripped(host) && !isHebrewSourceServer(srv)) {
                        return@async Triple(
                            srv,
                            CachedHealth(false, 9_999L, System.currentTimeMillis(), hardDead = false, reason = "circuit_breaker"),
                            origIdx
                        )
                    }
                    val health = probeServerUrl(
                        url = target,
                        isDirectStream = srv.directStreamUrl.isNotBlank(),
                        referer = referer,
                        hopsLeft = probeHops
                    )
                    Triple(srv, health, origIdx)
                }
            }.awaitAll()
        }

        // Stage 3: Score surviving servers & apply backend-family diversity interleaving
        val aliveScored = probed
            .filter { (srv, h, _) ->
                h.alive || (!h.hardDead && isHebrewSourceServer(srv))
            }
            .map { (srv, h, origIdx) ->
                val target = srv.directStreamUrl.ifBlank { srv.embedUrl }
                val host = hostOf(target)
                val tierScore = serverSubtitleTierScore(srv, host)
                val orderScore = (26 - origIdx.coerceAtMost(26)) * 18
                val latencyPenalty = if (h.alive) (h.latencyMs / 95L).toInt().coerceAtMost(42) else 65
                val failPenalty = hostPenaltyScore(host)
                val winBonus = ((hostWins[host] ?: 0) * 24).coerceAtMost(140)
                val fastBonus = if (h.alive && h.latencyMs in 1L..750L) 60 else 0
                val totalScore = tierScore + orderScore + fastBonus - latencyPenalty - failPenalty + winBonus
                Triple(srv, backendFamilyOf(host, srv), totalScore)
            }
            .sortedByDescending { it.third }

        // Interleave by distinct backend family so top servers are always independent providers!
        val diversified = mutableListOf<MovieServerOption>()
        val usedByFamily = HashMap<String, Int>()
        val remaining = aliveScored.toMutableList()
        while (remaining.isNotEmpty()) {
            var bestPickIdx = 0
            var bestEffective = Int.MIN_VALUE
            for (i in remaining.indices) {
                val (_, fam, baseScore) = remaining[i]
                val famCount = usedByFamily[fam] ?: 0
                val effective = baseScore - (famCount * 950)
                if (effective > bestEffective) {
                    bestEffective = effective
                    bestPickIdx = i
                }
            }
            val picked = remaining.removeAt(bestPickIdx)
            diversified.add(picked.first)
            usedByFamily[picked.second] = (usedByFamily[picked.second] ?: 0) + 1
        }

        // Safety fallback ONLY if every single host timed out temporarily (never restore hardDead/irrelevant ones)
        val finalList = if (diversified.isNotEmpty()) {
            diversified
        } else {
            probed.filterNot { it.second.hardDead }.map { it.first }.take(4)
                .ifEmpty { preFiltered.take(2) }
        }

        val cleanedDirect = cleanRelabelServers(finalList + unprobedBackups)
        val keepHeadlessFirst = headlessServers.isNotEmpty() && servers.firstOrNull()?.isHeadlessPageExtractor == true
        val mergedList = if (keepHeadlessFirst) headlessServers + cleanedDirect else cleanedDirect + headlessServers
        ServerFilterResult(
            servers = mergedList,
            totalChecked = totalInput,
            filteredOutCount = (totalInput - mergedList.size).coerceAtLeast(0)
        )
    }

    private fun isIrrelevantRedirectTarget(originalUrl: String, finalUrl: String): Boolean {
        if (finalUrl.isBlank() || finalUrl.equals(originalUrl, ignoreCase = true)) return false
        if (OmniBeatSecurityGuard.isBlockedTrackerOrAdUrl(finalUrl)) return true
        val finalHost = hostOf(finalUrl)
        if (IRRELEVANT_HOST_KEYWORDS.any { finalHost == it || finalHost.endsWith(".$it") }) return true

        val origParsed = runCatching { Uri.parse(originalUrl) }.getOrNull() ?: return false
        val finalParsed = runCatching { Uri.parse(finalUrl) }.getOrNull() ?: return false
        val origPath = origParsed.path.orEmpty().trimEnd('/').lowercase()
        val finalPath = finalParsed.path.orEmpty().trimEnd('/').lowercase()

        // If a deep embed URL like /embed/movie/12345 was redirected to a bare homepage or /404 or /login, it's dead/irrelevant!
        if (origPath.length > 6 && finalPath in IRRELEVANT_REDIRECT_PATHS && finalParsed.query.isNullOrBlank()) {
            return true
        }
        return false
    }

    private fun probeServerUrl(
        url: String,
        isDirectStream: Boolean,
        referer: String,
        hopsLeft: Int = 2
    ): CachedHealth {
        val now = System.currentTimeMillis()
        urlCache[url]?.let { cached ->
            if (now - cached.checkedAtMs < CACHE_TTL_MS) return cached
        }
        val t0 = System.currentTimeMillis()
        val res = runCatching {
            val rb = Request.Builder()
                .url(url)
                .header("User-Agent", DooPlayMoviesRepository.MOBILE_UA)
                .header("Accept", if (isDirectStream) "*/*" else "text/html,application/xhtml+xml,*/*;q=0.8")
            if (isDirectStream) rb.header("Range", "bytes=0-1023")
            if (referer.isNotBlank()) rb.header("Referer", referer)
            runCatching { CookieManager.getInstance().getCookie(url) }
                .getOrNull()?.takeIf { it.isNotBlank() }?.let { rb.header("Cookie", it) }

            fastHttp.newCall(rb.build()).execute().use { resp ->
                val lat = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                val code = resp.code
                val finalUrl = resp.request.url.toString()

                if (isIrrelevantRedirectTarget(url, finalUrl)) {
                    return@use CachedHealth(alive = false, latencyMs = lat, checkedAtMs = now, hardDead = true, reason = "irrelevant_redirect")
                }
                if (code == 401 || code == 402 || code == 404 || code == 410 || code == 451 || code in 500..599) {
                    return@use CachedHealth(alive = false, latencyMs = lat, checkedAtMs = now, hardDead = true, reason = "http_$code")
                }
                if (code == 403 || code == 429) {
                    val errBody = runCatching { resp.body?.string().orEmpty().take(12_000).lowercase() }.getOrDefault("")
                    val explicitDead = DEAD_SIGNATURES.any { errBody.contains(it) }
                    return@use CachedHealth(alive = !explicitDead, latencyMs = lat + 320L, checkedAtMs = now, hardDead = explicitDead, reason = if (explicitDead) "dead_403" else "bot_guard")
                }
                if (!resp.isSuccessful && code != 206) {
                    return@use CachedHealth(alive = false, latencyMs = lat, checkedAtMs = now, hardDead = false, reason = "http_$code")
                }

                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (isDirectStream) {
                    val isErrorHtml = ct.contains("text/html") && !url.contains("drive.google.com", true)
                    return@use CachedHealth(alive = !isErrorHtml, latencyMs = lat, checkedAtMs = now, hardDead = isErrorHtml, reason = if (isErrorHtml) "html_not_video" else "ok_direct")
                }

                if (!ct.contains("html") && !ct.contains("text/plain") && !ct.contains("json")) {
                    val badMime = ct.startsWith("image/") || ct.contains("text/css") || ct.contains("font/")
                    return@use CachedHealth(alive = !badMime, latencyMs = lat, checkedAtMs = now, hardDead = badMime)
                }

                val bodyCap = if (OmniBeatMoviesStore.currentDisplayPrefs().isLiteServerScanActive) 24_000 else 48_000
                val body = resp.body?.string().orEmpty().take(bodyCap)
                if (body.length < 48) {
                    return@use CachedHealth(alive = false, latencyMs = lat, checkedAtMs = now, hardDead = true, reason = "empty_body")
                }

                // Reject bare stub pages with no player, iframe, or script
                val hasPlayerElement = body.contains("<video", true) ||
                    body.contains("<iframe", true) ||
                    body.contains("<script", true) ||
                    body.contains("#EXTM3U", true)
                if (!hasPlayerElement && body.length < 800) {
                    return@use CachedHealth(alive = false, latencyMs = lat, checkedAtMs = now, hardDead = true, reason = "no_player_dom")
                }

                val visibleText = body
                    .replace(Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("""<style[\s\S]*?</style>""", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("""<[^>]+>"""), " ")
                    .replace(Regex("""\s+"""), " ")
                    .trim()
                    .lowercase()

                if (DEAD_SIGNATURES.any { visibleText.contains(it) }) {
                    return@use CachedHealth(alive = false, latencyMs = lat, checkedAtMs = now, hardDead = true, reason = "dead_signature")
                }

                // Follow meta-refresh redirects or inner player iframe hops (up to 2 hops)
                if (hopsLeft > 0) {
                    val metaRefresh = Regex(
                        """<meta[^>]+http-equiv=["']?refresh["']?[^>]+content=["'][^"']*url=([^"';\s>]+)""",
                        RegexOption.IGNORE_CASE
                    ).find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                    if (metaRefresh.isNotBlank()) {
                        val absMeta = DooPlayMoviesRepository.resolveUrl(metaRefresh, finalUrl)
                        if (isIrrelevantRedirectTarget(url, absMeta)) {
                            return@use CachedHealth(alive = false, latencyMs = lat, checkedAtMs = now, hardDead = true, reason = "meta_irrelevant")
                        }
                    }

                    val iframeM = Regex("""<iframe[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(body)
                    val rawInner = iframeM?.groupValues?.getOrNull(1)?.trim().orEmpty()
                    if (rawInner.isNotBlank() && !rawInner.startsWith("about:", true) && !rawInner.startsWith("javascript:", true)) {
                        val absInner = DooPlayMoviesRepository.resolveUrl(rawInner, finalUrl)
                        if (absInner.startsWith("http", true) &&
                            !OmniBeatSecurityGuard.isBlockedTrackerOrAdUrl(absInner) &&
                            !absInner.contains("cloudflare", true) &&
                            !absInner.contains("challenge", true)
                        ) {
                            val innerRes = probeServerUrl(absInner, false, finalUrl, hopsLeft - 1)
                            if (!innerRes.alive && innerRes.hardDead) {
                                return@use CachedHealth(alive = false, latencyMs = lat + innerRes.latencyMs, checkedAtMs = now, hardDead = true, reason = "dead_inner_${innerRes.reason}")
                            }
                        }
                    }
                }
                CachedHealth(alive = true, latencyMs = lat, checkedAtMs = now, reason = "ok")
            }
        }.getOrElse {
            CachedHealth(alive = false, latencyMs = 9_999L, checkedAtMs = now, hardDead = false, reason = "timeout")
        }

        urlCache[url] = res
        return res
    }
}

// =====================================================================
// DOOPLAY / WORDPRESS STREAMING SCRAPER, API RESOLVER & POSTER CACHE
// =====================================================================
object DooPlayMoviesRepository {

    const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(16, TimeUnit.SECONDS)
            .callTimeout(22, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val posterCache = LruCache<String, Bitmap>(96)
    @Volatile private var posterDiskCacheDir: File? = null

    fun initPosterDiskCache(context: Context) {
        if (posterDiskCacheDir != null) return
        runCatching {
            val dir = File(context.applicationContext.cacheDir, "omnibeat_poster_cache")
            if (!dir.exists()) dir.mkdirs()
            posterDiskCacheDir = dir
        }
    }

    fun getPosterDiskCacheSizeMb(): Double {
        val dir = posterDiskCacheDir ?: return 0.0
        val totalBytes = runCatching { dir.listFiles()?.sumOf { it.length() } ?: 0L }.getOrDefault(0L)
        return totalBytes / (1024.0 * 1024.0)
    }

    fun clearPosterDiskCache() {
        posterCache.evictAll()
        runCatching {
            posterDiskCacheDir?.listFiles()?.forEach { it.delete() }
        }
    }

    private fun optimizePosterUrlIfDataSaver(rawUrl: String): String {
        if (!OmniBeatMoviesStore.currentDisplayPrefs().isPosterOptimizationActive) return rawUrl
        if (rawUrl.contains("image.tmdb.org/t/p/", ignoreCase = true)) {
            return rawUrl.replace(
                Regex("""(image\.tmdb\.org/t/p/)(?:original|w1280|w780|w500)(/)""", RegexOption.IGNORE_CASE),
                "$1w342$2"
            )
        }
        return rawUrl
    }

    private fun decodePosterBytes(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        val maxDim = maxOf(opts.outWidth, opts.outHeight)
        val sample = when {
            maxDim > 1400 -> 4
            maxDim > 720 -> 2
            else -> 1
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }

    private fun prunePosterDiskCacheIfNeeded(dir: File) {
        runCatching {
            val files = dir.listFiles() ?: return
            if (files.size <= 180) return
            files.sortedBy { it.lastModified() }.take(files.size - 140).forEach { it.delete() }
        }
    }

    suspend fun loadPosterBitmap(url: String, referer: String = ""): Bitmap? {
        val clean = url.trim()
        if (clean.isBlank()) return null
        posterCache.get(clean)?.takeIf { !it.isRecycled }?.let { return it }
        val fetchUrl = optimizePosterUrlIfDataSaver(clean)
        val diskKey = Integer.toHexString(clean.hashCode()) + "_" + clean.length
        return withContext(Dispatchers.IO) {
            val cacheDir = posterDiskCacheDir
            val diskFile = cacheDir?.let { File(it, "$diskKey.img") }
            if (diskFile != null && diskFile.exists() && diskFile.length() > 128L) {
                val cachedBmp = runCatching {
                    val bytes = diskFile.readBytes()
                    decodePosterBytes(bytes)
                }.getOrNull()
                if (cachedBmp != null) {
                    runCatching { diskFile.setLastModified(System.currentTimeMillis()) }
                    posterCache.put(clean, cachedBmp)
                    return@withContext cachedBmp
                }
            }
            runCatching {
                val rb = Request.Builder()
                    .url(fetchUrl)
                    .header("User-Agent", MOBILE_UA)
                    .header("Accept", "image/webp,image/avif,image/*,*/*;q=0.8")
                if (referer.isNotBlank()) rb.header("Referer", referer)
                http.newCall(rb.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    val bmp = decodePosterBytes(bytes)
                    if (bmp != null) {
                        posterCache.put(clean, bmp)
                        if (diskFile != null && bytes.size <= 900_000) {
                            runCatching {
                                diskFile.writeBytes(bytes)
                                prunePosterDiskCacheIfNeeded(cacheDir)
                            }
                        }
                    }
                    bmp
                }
            }.getOrNull()
        }
    }

    private fun unpackDeanEdwardsPackers(html: String): String {
        val sb = StringBuilder()
        val packerRe = Regex(
            """eval\(function\(p,a,c,k,e,[dr]\)\{[\s\S]{10,400}?\}\('((?:\\.|[^'\\])*)'\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*'((?:\\.|[^'\\])*)'\.split\('\|'\)""",
            RegexOption.IGNORE_CASE
        )
        for (m in packerRe.findAll(html)) {
            runCatching {
                val payload = m.groupValues[1]
                    .replace("\\'", "'")
                    .replace("\\\"", "\"")
                    .replace("\\\\", "\\")
                val radix = m.groupValues[2].toIntOrNull()?.coerceIn(2, 62) ?: 36
                val symtab = m.groupValues[4].split('|')
                val wordRe = Regex("""\b[0-9a-zA-Z]+\b""")
                val unpacked = wordRe.replace(payload) { w ->
                    val idx = decodeBaseRadix(w.value, radix)
                    if (idx in symtab.indices && symtab[idx].isNotEmpty()) symtab[idx] else w.value
                }
                sb.append('\n').append(unpacked)
            }
        }
        return sb.toString()
    }

    private fun decodeBaseRadix(token: String, radix: Int): Int {
        var result = 0
        for (ch in token) {
            val digit = when (ch) {
                in '0'..'9' -> ch - '0'
                in 'a'..'z' -> 10 + (ch - 'a')
                in 'A'..'Z' -> 36 + (ch - 'A')
                else -> return -1
            }
            if (digit >= radix) return -1
            result = result * radix + digit
        }
        return result
    }

    private fun isCleanExtractedVideoUrl(url: String): Boolean {
        val clean = url.trim()
        if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(clean)) return false
        if (OmniBeatSecurityGuard.isBlockedTrackerOrAdUrl(clean)) return false
        val low = clean.lowercase()
        val junk = listOf("trailer", "preview", "teaser", "sample", "promo", "banner", "sprite", "thumb", "logo", "intro", "preroll", "midroll", "vast")
        return junk.none { low.contains(it) }
    }

    suspend fun extractDirectMediaFromEmbed(embedUrl: String, referer: String): DetectedMovieMedia? =
        withContext(Dispatchers.IO) {
            val html = httpGet(embedUrl, referer = referer) ?: return@withContext null
            val parsedBase = runCatching {
                val u = Uri.parse(embedUrl)
                "${u.scheme ?: "https"}://${u.authority.orEmpty()}"
            }.getOrDefault("")
            val unpackedJs = unpackDeanEdwardsPackers(html)
            val combined = (html + "\n" + unpackedJs)
                .replace("\\/", "/")
                .replace("\\u0026", "&")
                .replace("&amp;", "&")

            val candidates = mutableListOf<String>()

            // 1. OpenGraph og:video & Twitter player stream meta tags
            val metaRe = Regex(
                """<meta[^>]+(?:property|name)=["'](?:og:video(?::secure_url|:url)?|twitter:player:stream)["'][^>]+content=["']([^"']+)["']""",
                RegexOption.IGNORE_CASE
            )
            for (m in metaRe.findAll(combined)) {
                val u = resolveUrl(m.groupValues[1], parsedBase)
                if (isCleanExtractedVideoUrl(u)) candidates.add(u)
            }

            // 2. HTML5 <video src> & <source src> tags
            val tagSrcRe = Regex("""<(?:video|source)\b[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            for (m in tagSrcRe.findAll(combined)) {
                val u = resolveUrl(m.groupValues[1], parsedBase)
                if (isCleanExtractedVideoUrl(u)) candidates.add(u)
            }

            // 3. JSON-LD contentUrl & JS player config keys (file / hls / src / stream / url)
            val jsonKeyRe = Regex(
                """["'](?:contentUrl|hlsManifestUrl|file|hls|video_url|stream_url|play_url)["']\s*[:=]\s*["'](https?://[^"'\s<>\\]+)["']""",
                RegexOption.IGNORE_CASE
            )
            for (m in jsonKeyRe.findAll(combined)) {
                val u = m.groupValues[1].trim()
                if (isCleanExtractedVideoUrl(u) && (u.contains(".m3u8", true) || u.contains(".mp4", true) || u.contains(".webm", true) || u.contains(".mkv", true) || u.contains("/hls/", true) || u.contains("videoplayback", true))) {
                    candidates.add(u)
                }
            }

            // 4. Raw .m3u8 / .mp4 / .webm / .mkv URLs in HTML & unpacked Dean Edwards JS
            val directRe = Regex("""https?://[^\s"'<>\\]+\.(?:m3u8|mp4|webm|mkv)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
            for (m in directRe.findAll(combined)) {
                val u = m.value.trim()
                if (isCleanExtractedVideoUrl(u)) candidates.add(u)
            }

            // 5. Base64-encoded http(s):// stream URLs ("aHR0c...") common on embed hosters
            val b64Re = Regex("""["'](aHR0c[A-Za-z0-9+/=_-]{24,420})["']""")
            for (m in b64Re.findAll(combined).take(12)) {
                val decoded = runCatching {
                    String(Base64.decode(m.groupValues[1], Base64.DEFAULT), Charsets.UTF_8).trim()
                }.getOrDefault("")
                if (isCleanExtractedVideoUrl(decoded) &&
                    (decoded.contains(".m3u8", true) || decoded.contains(".mp4", true) || decoded.contains(".webm", true) || decoded.contains(".mkv", true))
                ) {
                    candidates.add(decoded)
                }
            }

            val deduped = candidates.distinct()
            val bestStream = deduped.firstOrNull { it.contains(".m3u8", true) && (it.contains("master", true) || it.contains("index", true)) }
                ?: deduped.firstOrNull { it.contains(".mp4", true) }
                ?: deduped.firstOrNull { it.contains(".m3u8", true) }
                ?: deduped.firstOrNull().orEmpty()

            val subUrls = extractSubtitleUrlsFromHtml(combined, parsedBase).map { it.url }.distinct()

            if (bestStream.isBlank() && subUrls.isEmpty()) return@withContext null
            DetectedMovieMedia(
                streamUrl = bestStream,
                referer = embedUrl,
                subtitleUrls = subUrls
            )
        }

    suspend fun fetchCatalog(
        source: MovieSourceSite,
        genre: MovieGenreOption = OmniBeatMovieGenres.first(),
        page: Int = 1
    ): List<MovieItem> = withContext(Dispatchers.IO) {
        val base = source.baseUrl.trimEnd('/')
        val results = mutableListOf<MovieItem>()

        if (genre.key == "all") {
            val urlsToTry = if (page <= 1) {
                listOf("$base/movies/", "$base/")
            } else {
                listOf("$base/movies/page/$page/", "$base/page/$page/")
            }
            for (u in urlsToTry) {
                val html = httpGet(u, referer = "$base/") ?: continue
                val parsed = parseDooPlayMovieCards(html, base, source.id, mainArchiveOnly = true)
                    .ifEmpty { parseDooPlayMovieCards(html, base, source.id, mainArchiveOnly = false) }
                if (parsed.isNotEmpty()) {
                    results.addAll(parsed)
                    if (results.size >= 14) break
                }
            }
            if (results.size < 6) {
                val restUrls = listOf(
                    "$base/wp-json/wp/v2/movies?per_page=20&page=$page&_embed",
                    "$base/wp-json/wp/v2/posts?per_page=20&page=$page&_embed"
                )
                for (ru in restUrls) {
                    val jsonStr = httpGet(ru, referer = "$base/") ?: continue
                    val fromRest = parseWpRestMovies(jsonStr, base, source.id)
                    if (fromRest.isNotEmpty()) {
                        results.addAll(fromRest)
                        break
                    }
                }
            }
            return@withContext results.distinctBy { it.pageUrl.trimEnd('/').lowercase() }
        }

        // GENRE-SPECIFIC FETCH: ONLY use real taxonomy archives & WP REST taxonomy IDs —
        // NEVER fall back to `/?s=אימה` (title search causes "האימהות הטובות" to match "אימה"!)
        val matchedTerms = DooPlayGenreResolver.resolveMatchingTerms(base, genre)

        val archiveUrls = buildList {
            for (term in matchedTerms) {
                val cleanLink = term.link.trimEnd('/')
                if (page <= 1) add("$cleanLink/")
                else add("$cleanLink/page/$page/")
            }
            for (slug in genre.slugCandidates) {
                val enc = URLEncoder.encode(slug, "UTF-8")
                if (page <= 1) {
                    add("$base/genre/$enc/")
                    add("$base/genres/$enc/")
                    add("$base/category/$enc/")
                } else {
                    add("$base/genre/$enc/page/$page/")
                    add("$base/genres/$enc/page/$page/")
                }
            }
        }.distinct()

        for (u in archiveUrls) {
            val (finalUrl, html) = httpGetWithFinalUrl(u, referer = "$base/") ?: continue
            if (!isTaxonomyArchiveUrl(finalUrl, base)) continue
            val parsed = parseDooPlayMovieCards(html, base, source.id, mainArchiveOnly = true)
                .map { m -> if (m.genres.isEmpty()) m.copy(genres = listOf(genre.labelHe)) else m }
            if (parsed.isNotEmpty()) {
                results.addAll(parsed)
                if (results.size >= 14) break
            }
        }

        // WP REST API strictly verified so unfiltered responses are NEVER accepted
        if (results.size < 6) {
            val termIds = matchedTerms.map { it.id }.filter { it > 0 }.distinct()
            for (tid in termIds) {
                val restUrls = listOf(
                    "$base/wp-json/wp/v2/movies?genres=$tid&per_page=20&page=$page&_embed",
                    "$base/wp-json/wp/v2/posts?categories=$tid&per_page=20&page=$page&_embed"
                )
                for (ru in restUrls) {
                    val jsonStr = httpGet(ru, referer = "$base/") ?: continue
                    val fromRest = parseWpRestMovies(jsonStr, base, source.id, requiredTermId = tid)
                        .map { m -> if (m.genres.isEmpty()) m.copy(genres = listOf(genre.labelHe)) else m }
                    if (fromRest.isNotEmpty()) {
                        results.addAll(fromRest)
                        break
                    }
                }
                if (results.size >= 14) break
            }
        }

        // Verified curated titles fallback (ONLY on page 1 if site genuinely has no archive for this genre!)
        if (results.isEmpty() && page <= 1) {
            val matchingMood = OmniBeatMovieMoods.firstOrNull { genre.key == it.genreKeys.firstOrNull() }
                ?: OmniBeatMovieMoods.firstOrNull { genre.key in it.genreKeys }
            if (matchingMood != null) {
                val curatedResolved = coroutineScope {
                    matchingMood.curatedTitles.take(10).map { (heT, enT) ->
                        async(Dispatchers.IO) {
                            val s1 = searchMovies(source, heT)
                            val hit1 = s1.firstOrNull { DooPlayGenreResolver.isStrictTitleMatch(it.title, it.originalTitle, heT) }
                            if (hit1 != null) return@async hit1.copy(genres = (hit1.genres + genre.labelHe).distinct())
                            val s2 = searchMovies(source, enT)
                            s2.firstOrNull { DooPlayGenreResolver.isStrictTitleMatch(it.title, it.originalTitle, enT) }
                                ?.copy(genres = listOf(genre.labelHe))
                        }
                    }.awaitAll().filterNotNull()
                }
                results.addAll(curatedResolved)
            }
        }

        results.distinctBy { it.pageUrl.trimEnd('/').lowercase() }
    }

    private val dooPlayNonceCache = ConcurrentHashMap<String, Pair<String, Long>>()

    private fun fetchDooPlaySearchNonce(base: String): String {
        val cleanBase = base.trimEnd('/')
        val now = System.currentTimeMillis()
        dooPlayNonceCache[cleanBase]?.let { (cached, ts) ->
            if (now - ts < 20 * 60 * 1000L) return cached
        }
        val html = httpGet("$cleanBase/", referer = "$cleanBase/") ?: return ""
        val patterns = listOf(
            Regex("""dtGonza\s*=\s*\{[\s\S]{0,1600}?["']nonce["']\s*:\s*["']([a-zA-Z0-9_-]{6,32})["']"""),
            Regex("""dtAjax\s*=\s*\{[\s\S]{0,1600}?["']nonce["']\s*:\s*["']([a-zA-Z0-9_-]{6,32})["']"""),
            Regex("""["']nonce["']\s*:\s*["']([a-f0-9]{8,20})["']""")
        )
        var found = ""
        for (p in patterns) {
            val m = p.find(html)
            if (m != null) {
                found = m.groupValues[1].trim()
                break
            }
        }
        dooPlayNonceCache[cleanBase] = found to now
        return found
    }

    internal fun resolveAlternateSearchQueries(query: String, isSeries: Boolean): List<String> {
        val clean = query.trim()
        if (clean.length < 2) return emptyList()
        val hasHebrew = clean.any { it in '\u0590'..'\u05FF' }
        val srcLang = if (hasHebrew) "he" else "en"
        val targetLang = if (hasHebrew) "en" else "he"
        val out = mutableListOf<String>()
        runCatching {
            val enc = URLEncoder.encode(clean, "UTF-8")
            val searchRaw = httpGet("https://www.wikidata.org/w/api.php?action=wbsearchentities&search=$enc&language=$srcLang&format=json&limit=6")
                ?: return@runCatching
            val arr = JSONObject(searchRaw).optJSONArray("search") ?: return@runCatching
            val qIds = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val desc = o.optString("description").lowercase()
                val qid = o.optString("id").trim()
                if (!qid.startsWith("Q")) continue
                val looksMedia = desc.contains("סרט") || desc.contains("film") || desc.contains("movie") ||
                    desc.contains("סדרה") || desc.contains("series") || desc.contains("television") ||
                    desc.contains("anime") || desc.contains("אנימה") || desc.contains("character") || desc.contains("franchise")
                if (looksMedia || qIds.isEmpty()) qIds.add(qid)
                if (qIds.size >= 4) break
            }
            if (qIds.isEmpty()) return@runCatching
            val entRaw = httpGet("https://www.wikidata.org/w/api.php?action=wbgetentities&ids=${qIds.joinToString("|")}&props=labels&languages=$targetLang&format=json")
                ?: return@runCatching
            val entities = JSONObject(entRaw).optJSONObject("entities") ?: return@runCatching
            for (qid in qIds) {
                val lbl = entities.optJSONObject(qid)
                    ?.optJSONObject("labels")
                    ?.optJSONObject(targetLang)
                    ?.optString("value")
                    ?.replace(Regex("""\s*\([^)]{2,30}\)\s*$"""), "")
                    ?.trim()
                    .orEmpty()
                if (lbl.length >= 2 && !lbl.equals(clean, ignoreCase = true) && out.none { it.equals(lbl, true) }) {
                    out.add(lbl)
                }
            }
        }
        return out.take(3)
    }

    private fun parseWpCoreSearchJson(raw: String, base: String, sourceId: String, isSeriesSearch: Boolean): List<MovieItem> = runCatching {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("[")) return@runCatching emptyList()
        val arr = JSONArray(trimmed)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = decodeHtml(stripTags(o.optString("title"))).trim()
                val url = resolveUrl(o.optString("url"), base)
                val subtype = o.optString("subtype").lowercase()
                if (title.length < 2 || url.isBlank()) continue
                if (subtype == "page" || subtype == "attachment") continue
                val isSer = subtype.contains("tv") || subtype.contains("series") ||
                    url.contains("/tvshows/", true) || url.contains("/series/", true) || url.contains("/sdarot", true)
                add(
                    MovieItem(
                        id = "${sourceId}_wps_${o.optLong("id", url.hashCode().toLong())}",
                        title = cleanMovieTitle(title),
                        originalTitle = extractEnglishSlugFromUrl(url),
                        pageUrl = url,
                        sourceId = sourceId,
                        isSeries = isSer || (isSeriesSearch && !url.contains("/movies/", true))
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    private suspend fun searchSiteEndpointsForQuery(
        source: MovieSourceSite,
        query: String,
        isSeriesSearch: Boolean
    ): List<MovieItem> = coroutineScope {
        val cleanQ = query.trim()
        if (cleanQ.length < 2) return@coroutineScope emptyList()
        val base = source.baseUrl.trimEnd('/')
        val enc = URLEncoder.encode(cleanQ, "UTF-8")

        val dooJsonJob = async(Dispatchers.IO) {
            val nonce = fetchDooPlaySearchNonce(base)
            val urls = buildList {
                if (nonce.isNotBlank()) add("$base/wp-json/dooplay/search/?keyword=$enc&nonce=$nonce")
                add("$base/wp-json/dooplay/search/?keyword=$enc")
            }
            for (u in urls) {
                val raw = httpGet(u, referer = "$base/") ?: continue
                val parsed = parseDooPlayJsonSearch(raw, base, source.id)
                if (parsed.isNotEmpty()) return@async parsed
            }
            emptyList()
        }

        val htmlSearchJob = async(Dispatchers.IO) {
            val (finalUrl, html) = httpGetWithFinalUrl("$base/?s=$enc", referer = "$base/") ?: return@async emptyList()
            val cleanFinal = finalUrl.trim().trimEnd('/').lowercase()
            if (cleanFinal == base.lowercase() && !finalUrl.contains("s=", ignoreCase = true)) {
                return@async emptyList()
            }
            parseDooPlaySearchHtml(html, base, source.id)
        }

        val wpTypeRestJob = async(Dispatchers.IO) {
            val postType = if (isSeriesSearch) "tvshows" else "movies"
            val raw = httpGet("$base/wp-json/wp/v2/$postType?search=$enc&per_page=20&_embed", referer = "$base/")
                ?: return@async emptyList()
            parseWpRestMovies(raw, base, source.id)
        }

        val wpCoreSearchJob = async(Dispatchers.IO) {
            val raw = httpGet("$base/wp-json/wp/v2/search?search=$enc&per_page=20&type=post", referer = "$base/")
                ?: return@async emptyList()
            parseWpCoreSearchJson(raw, base, source.id, isSeriesSearch)
        }

        val wpPostsJob = async(Dispatchers.IO) {
            val raw = httpGet("$base/wp-json/wp/v2/posts?search=$enc&per_page=15&_embed", referer = "$base/")
                ?: return@async emptyList()
            parseWpRestMovies(raw, base, source.id)
        }

        val all = dooJsonJob.await() + htmlSearchJob.await() + wpTypeRestJob.await() + wpCoreSearchJob.await() + wpPostsJob.await()
        all.groupBy { it.pageUrl.trimEnd('/').lowercase() }.values.map { group ->
            group.firstOrNull { it.posterUrl.isNotBlank() } ?: group.first()
        }
    }

    internal suspend fun searchGlobalCatalog(
        query: String,
        alternateQueries: List<String>,
        isSeries: Boolean
    ): List<MovieItem> = coroutineScope {
        val searchTerms = (alternateQueries.filter { q -> q.any { it in 'A'..'Z' || it in 'a'..'z' } } + listOf(query))
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinctBy { it.lowercase() }
            .take(2)
        if (searchTerms.isEmpty()) return@coroutineScope emptyList()

        val type = if (isSeries) "series" else "movie"
        val srcId = if (isSeries) "global_series_imdb" else "global_movies_imdb"

        val jobs = searchTerms.flatMap { term ->
            listOf(
                async(Dispatchers.IO) {
                    val enc = URLEncoder.encode(term, "UTF-8").replace("+", "%20")
                    val raw = httpGet("https://v3-cinemeta.strem.io/catalog/$type/top/search=$enc.json") ?: return@async emptyList()
                    runCatching {
                        val arr = JSONObject(raw).optJSONArray("metas") ?: return@runCatching emptyList()
                        buildList {
                            for (i in 0 until arr.length().coerceAtMost(14)) {
                                val o = arr.optJSONObject(i) ?: continue
                                val imdb = o.optString("imdb_id").ifBlank { o.optString("id") }.trim()
                                val name = o.optString("name").trim()
                                if (!imdb.startsWith("tt") || name.length < 2) continue
                                val poster = o.optString("poster").trim()
                                val bg = o.optString("background").trim().ifBlank { poster }
                                val year = Regex("""\b(19\d{2}|20[0-3]\d)\b""").find(o.optString("releaseInfo"))?.groupValues?.getOrNull(1).orEmpty()
                                val rating = o.optString("imdbRating").trim()
                                val desc = o.optString("description").trim()
                                val gArr = o.optJSONArray("genres")
                                val genres = buildList {
                                    if (gArr != null) {
                                        for (gi in 0 until gArr.length()) {
                                            gArr.optString(gi).trim().takeIf { it.isNotBlank() }?.let { add(it) }
                                        }
                                    }
                                }
                                add(
                                    MovieItem(
                                        id = "${srcId}_$imdb",
                                        title = name,
                                        originalTitle = name,
                                        pageUrl = "https://www.imdb.com/title/$imdb/",
                                        posterUrl = poster,
                                        backdropUrl = bg,
                                        year = year,
                                        rating = rating,
                                        quality = "HD",
                                        synopsis = desc.take(360),
                                        genres = genres,
                                        sourceId = srcId,
                                        isSeries = isSeries
                                    )
                                )
                            }
                        }
                    }.getOrDefault(emptyList())
                },
                async(Dispatchers.IO) {
                    val firstChar = term.lowercase().firstOrNull { it in 'a'..'z' || it in '0'..'9' } ?: return@async emptyList()
                    val enc = URLEncoder.encode(term, "UTF-8").replace("+", "%20")
                    val raw = httpGet("https://v3.sg.media-imdb.com/suggestion/$firstChar/$enc.json") ?: return@async emptyList()
                    runCatching {
                        val arr = JSONObject(raw).optJSONArray("d") ?: return@runCatching emptyList()
                        buildList {
                            for (i in 0 until arr.length().coerceAtMost(10)) {
                                val o = arr.optJSONObject(i) ?: continue
                                val imdb = o.optString("id").trim()
                                val name = o.optString("l").trim()
                                if (!imdb.startsWith("tt") || name.length < 2) continue
                                val qid = o.optString("qid").lowercase()
                                val isTvItem = qid.contains("tv") && !qid.contains("tvmovie")
                                val isMovieItem = qid.contains("movie") || qid == "feature" || qid == "short" || qid.isBlank()
                                if (isSeries && !isTvItem) continue
                                if (!isSeries && !isMovieItem) continue
                                val poster = o.optJSONObject("i")?.optString("imageUrl").orEmpty()
                                val yr = o.optInt("y", 0).takeIf { it > 1900 }?.toString().orEmpty()
                                add(
                                    MovieItem(
                                        id = "${srcId}_$imdb",
                                        title = name,
                                        originalTitle = name,
                                        pageUrl = "https://www.imdb.com/title/$imdb/",
                                        posterUrl = poster,
                                        backdropUrl = poster,
                                        year = yr,
                                        quality = "HD",
                                        sourceId = srcId,
                                        isSeries = isSeries
                                    )
                                )
                            }
                        }
                    }.getOrDefault(emptyList())
                }
            )
        }

        val merged = jobs.awaitAll().flatten()
            .groupBy { it.pageUrl.trimEnd('/').lowercase() }
            .values
            .map { grp -> grp.firstOrNull { it.posterUrl.isNotBlank() && it.synopsis.isNotBlank() } ?: grp.firstOrNull { it.posterUrl.isNotBlank() } ?: grp.first() }

        OmniBeatCatalogFilterEngine.rankAndFilterSearchResults(
            items = merged,
            query = query,
            isSeriesSearch = isSeries,
            alternateQueries = alternateQueries,
            strictFilter = true
        )
    }

    suspend fun searchMovies(source: MovieSourceSite, query: String): List<MovieItem> = withContext(Dispatchers.IO) {
        val cleanQ = query.trim()
        if (cleanQ.isBlank()) return@withContext emptyList()

        val (primarySiteRaw, altQueries) = coroutineScope {
            val siteDeferred = async(Dispatchers.IO) { searchSiteEndpointsForQuery(source, cleanQ, isSeriesSearch = false) }
            val altDeferred = async(Dispatchers.IO) { resolveAlternateSearchQueries(cleanQ, isSeries = false) }
            siteDeferred.await() to altDeferred.await()
        }

        val collected = primarySiteRaw.toMutableList()
        val initialFiltered = OmniBeatCatalogFilterEngine.rankAndFilterSearchResults(
            items = collected,
            query = cleanQ,
            isSeriesSearch = false,
            alternateQueries = altQueries,
            strictFilter = true
        )

        if (initialFiltered.size < 3 && altQueries.isNotEmpty()) {
            val altSiteRaw = searchSiteEndpointsForQuery(source, altQueries.first(), isSeriesSearch = false)
            collected.addAll(altSiteRaw)
        }

        val siteMatched = OmniBeatCatalogFilterEngine.rankAndFilterSearchResults(
            items = collected,
            query = cleanQ,
            isSeriesSearch = false,
            alternateQueries = altQueries,
            strictFilter = true
        )

        if (siteMatched.size >= 3) {
            siteMatched
        } else {
            val globalHits = searchGlobalCatalog(cleanQ, altQueries, isSeries = false)
            (siteMatched + globalHits).distinctBy { it.title.trim().lowercase() + "|" + it.year }
        }
    }

    fun isSourceWebsiteUrl(url: String, sourceBaseUrl: String): Boolean {
        val clean = url.trim()
        if (clean.isBlank()) return false
        val low = clean.lowercase()
        if (low.contains(".mp4") || low.contains(".m3u8") || low.contains(".webm") || low.contains(".mkv")) {
            return false
        }
        val uHost = runCatching { Uri.parse(clean).host.orEmpty().removePrefix("www.").lowercase() }.getOrDefault("")
        val sHost = runCatching { Uri.parse(sourceBaseUrl).host.orEmpty().removePrefix("www.").lowercase() }.getOrDefault("")
        if (uHost.isBlank() || sHost.isBlank()) return false
        return uHost == sHost || uHost.endsWith(".$sHost")
    }

    fun isValidExternalPlayerUrl(url: String, sourceBaseUrl: String): Boolean {
        val clean = url.trim()
        if (!clean.startsWith("http://", true) && !clean.startsWith("https://", true)) return false
        if (isSourceWebsiteUrl(clean, sourceBaseUrl)) return false
        val low = clean.lowercase()
        val blocked = listOf(
            "youtube.com", "youtu.be", "facebook.com", "instagram.com", "twitter.com", "x.com",
            "doubleclick.net", "googlesyndication", "googletagmanager", "google-analytics",
            "recaptcha", "hcaptcha", "challenges.cloudflare", "tidio.co", "tawk.to",
            "crisp.chat", "jivosite", "intercom.io", "smartsupp", "gravatar.com",
            "wp.com", "w.org", "wordpress.org"
        )
        if (blocked.any { low.contains(it) }) return false
        return true
    }

    suspend fun fetchMovieDetails(movie: MovieItem, source: MovieSourceSite): MovieDetailData = withContext(Dispatchers.IO) {
        val base = source.baseUrl.trimEnd('/')
        val isGlobalImdbItem = movie.sourceId.startsWith("global_") ||
            movie.pageUrl.contains("imdb.com/title/tt", ignoreCase = true)
        if (isGlobalImdbItem) {
            val directImdb = extractImdbId(movie.pageUrl).ifBlank {
                Regex("""(tt\d{7,9})""").find(movie.id)?.groupValues?.getOrNull(1).orEmpty()
            }
            val (imdbId, tmdbId) = resolveMediaIdsBest(
                originalTitle = movie.originalTitle.ifBlank { movie.title },
                hebrewTitle = movie.title,
                year = movie.year,
                isSeries = movie.isSeries,
                existingImdb = directImdb,
                existingTmdb = ""
            )
            var syn = movie.synopsis
            var dur = movie.durationLabel
            var rating = movie.rating
            var year = movie.year
            var poster = movie.posterUrl
            var backdrop = movie.backdropUrl.ifBlank { movie.posterUrl }
            var genres = movie.genres
            var cast = emptyList<String>()
            if (imdbId.startsWith("tt")) {
                val cType = if (movie.isSeries) "series" else "movie"
                httpGet("https://v3-cinemeta.strem.io/meta/$cType/$imdbId.json")?.let { rawMeta ->
                    runCatching {
                        val meta = JSONObject(rawMeta).optJSONObject("meta") ?: return@runCatching
                        if (syn.isBlank()) syn = meta.optString("description").trim()
                        if (dur.isBlank()) dur = meta.optString("runtime").trim()
                        if (rating.isBlank()) rating = meta.optString("imdbRating").trim()
                        if (year.isBlank()) year = Regex("""\b(19\d{2}|20[0-3]\d)\b""").find(meta.optString("releaseInfo"))?.groupValues?.getOrNull(1).orEmpty()
                        if (poster.isBlank()) poster = meta.optString("poster").trim()
                        val bg = meta.optString("background").trim()
                        if (bg.isNotBlank()) backdrop = bg
                        val gArr = meta.optJSONArray("genres")
                        if (genres.isEmpty() && gArr != null) {
                            genres = buildList { for (i in 0 until gArr.length()) gArr.optString(i).trim().takeIf { it.isNotBlank() }?.let { add(it) } }
                        }
                        val cArr = meta.optJSONArray("cast")
                        if (cArr != null) {
                            cast = buildList { for (i in 0 until cArr.length().coerceAtMost(8)) cArr.optString(i).trim().takeIf { it.isNotBlank() }?.let { add(it) } }
                        }
                    }
                }
            }
            val directEmbeds = buildDirectEmbedServers(imdbId = imdbId, tmdbId = tmdbId, isSeries = movie.isSeries)
            val filterRes = OmniBeatServerHealthEngine.filterAndRankServersDetailed(
                servers = directEmbeds,
                referer = movie.pageUrl,
                sourceBaseUrl = base
            )
            val enriched = movie.copy(
                posterUrl = poster,
                backdropUrl = backdrop,
                year = year,
                rating = rating,
                durationLabel = dur,
                synopsis = syn,
                genres = genres
            )
            return@withContext MovieDetailData(
                movie = enriched,
                synopsis = syn,
                durationLabel = dur,
                cast = cast,
                genres = genres,
                servers = filterRes.servers,
                imdbId = imdbId,
                tmdbId = tmdbId,
                originalTitle = movie.originalTitle.ifBlank { movie.title },
                requiresSourceLogin = false,
                isFallbackWebPageOnly = false,
                filteredServersCount = filterRes.filteredOutCount
            )
        }
        val html = httpGet(movie.pageUrl, referer = "$base/")
        if (html == null) {
            val (fallbackImdb, fallbackTmdb) = resolveMediaIdsBest(
                originalTitle = movie.originalTitle,
                hebrewTitle = movie.title,
                year = movie.year,
                isSeries = movie.isSeries,
                existingImdb = "",
                existingTmdb = ""
            )
            val fallbackEmbeds = buildDirectEmbedServers(fallbackImdb, fallbackTmdb, movie.isSeries)
            val fallbackCandidates = if (fallbackEmbeds.isNotEmpty()) {
                fallbackEmbeds
            } else {
                listOf(
                    MovieServerOption(
                        id = "headless_dooplay_extractor",
                        label = "שרת מקור / Google Drive (עברית)",
                        quality = movie.quality.ifBlank { "HD" },
                        langLabel = "עברית",
                        embedUrl = movie.pageUrl,
                        isHeadlessPageExtractor = true
                    )
                )
            }
            val filterRes = OmniBeatServerHealthEngine.filterAndRankServersDetailed(
                servers = fallbackCandidates,
                referer = movie.pageUrl,
                sourceBaseUrl = base
            )
            return@withContext MovieDetailData(
                movie = movie,
                synopsis = movie.synopsis,
                genres = movie.genres,
                servers = filterRes.servers,
                imdbId = fallbackImdb,
                tmdbId = fallbackTmdb,
                requiresSourceLogin = false,
                isFallbackWebPageOnly = filterRes.servers.isEmpty(),
                filteredServersCount = filterRes.filteredOutCount
            )
        }

        val synopsis = extractSynopsis(html).ifBlank { movie.synopsis }
        val duration = extractDuration(html).ifBlank { movie.durationLabel }
        val rating = extractRating(html).ifBlank { movie.rating }
        val year = extractYear(html).ifBlank { sanitizeReleaseYear(movie.year) }
        val originalTitle = extractOriginalTitle(html).ifBlank { movie.originalTitle }.ifBlank { extractEnglishSlugFromUrl(movie.pageUrl) }
        val backdrop = extractBackdrop(html, base).ifBlank { movie.backdropUrl.ifBlank { movie.posterUrl } }
        val poster = extractPoster(html, base).ifBlank { movie.posterUrl }
        val genres = extractGenres(html).ifEmpty { movie.genres }
        val cast = extractCast(html)
        val related = parseDooPlayMovieCards(html, base, source.id)
            .filterNot { it.pageUrl.equals(movie.pageUrl, ignoreCase = true) }
            .take(10)

        var imdbId = extractImdbId(html)
        var tmdbId = extractTmdbId(html)

        // 1. Direct .mp4/.m3u8 streams & Google Drive file links embedded directly in HTML
        val resolvedServers = mutableListOf<MovieServerOption>()
        val directFound = extractDirectDriveAndStreamLinks(html, base)
        directFound.forEach { srv ->
            if (resolvedServers.none {
                    it.directStreamUrl.equals(srv.directStreamUrl, true) &&
                        it.embedUrl.equals(srv.embedUrl, true)
                }
            ) {
                resolvedServers.add(srv)
            }
        }

        // 2. Standard DooPlay server options — ONLY accept verified external player URLs (NEVER the DooPlay website!)
        val rawServers = extractDooPlayServerOptions(html, base)
        for ((idx, srv) in rawServers.withIndex()) {
            if (srv.directStreamUrl.isNotBlank()) {
                resolvedServers.add(srv)
            } else if (srv.embedUrl.isNotBlank() && isValidExternalPlayerUrl(srv.embedUrl, base)) {
                resolvedServers.add(srv)
            } else if (srv.postId.isNotBlank() && idx < 4) {
                val resolvedUrl = resolveDooPlayEmbedUrl(base, srv, movie.pageUrl)
                if (resolvedUrl.isNotBlank() && isValidExternalPlayerUrl(resolvedUrl, base)) {
                    resolvedServers.add(srv.copy(embedUrl = resolvedUrl))
                }
            }
        }

        // 3. Inline external player iframes (strictly filtered — NEVER DooPlay itself!)
        val inlineIframes = extractInlineIframes(html, base)
        inlineIframes.forEachIndexed { idx, iframeUrl ->
            if (isValidExternalPlayerUrl(iframeUrl, base) && resolvedServers.none { it.embedUrl.equals(iframeUrl, true) }) {
                resolvedServers.add(
                    MovieServerOption(
                        id = "iframe_$idx",
                        label = "שרת מקור ${resolvedServers.size + 1} (עברית)",
                        quality = movie.quality.ifBlank { "HD" },
                        langLabel = "עברית",
                        embedUrl = iframeUrl
                    )
                )
            }
        }

        val hasDirectHebrewSource = resolvedServers.isNotEmpty()

        // 4. Resolve BOTH IMDb ID & TMDb ID reliably (so TMDb-only servers like VidLink/Videasy always get real TMDb IDs!)
        if (imdbId.isBlank() || tmdbId.isBlank()) {
            val (resolvedImdb, resolvedTmdb) = resolveMediaIdsBest(
                originalTitle = originalTitle,
                hebrewTitle = movie.title,
                year = year,
                isSeries = movie.isSeries,
                existingImdb = imdbId,
                existingTmdb = tmdbId
            )
            if (imdbId.isBlank()) imdbId = resolvedImdb
            if (tmdbId.isBlank()) tmdbId = resolvedTmdb
        }

        // 5. Add clean fullscreen Direct HD Embed Servers (ZERO DooPlay website, pure black fullscreen video player!)
        val directEmbeds = buildDirectEmbedServers(imdbId = imdbId, tmdbId = tmdbId, isSeries = movie.isSeries)
        directEmbeds.forEach { srv ->
            if (resolvedServers.none { it.embedUrl.equals(srv.embedUrl, true) }) {
                resolvedServers.add(srv)
            }
        }

        // 6. Keep source-site offscreen Drive/direct extractor active whenever the page is NOT behind a login wall
        val pageHasLoginWall = hasPageLoginWall(html)
        val hasVisibleDriveBlock = html.contains("מחפש קישורים ב") ||
            html.contains("drive.google.com/file/d/", true) ||
            html.contains("drive.usercontent.google.com", true)
        val hasSourcePlayerShell = hasVisibleDriveBlock ||
            html.contains("dooplay_player_option", true) ||
            html.contains("<video", true)
        if (!hasDirectHebrewSource && !pageHasLoginWall && (hasSourcePlayerShell || resolvedServers.isEmpty())) {
            val headlessOpt = MovieServerOption(
                id = "headless_dooplay_extractor",
                label = "שרת מקור / Google Drive (עברית)",
                quality = movie.quality.ifBlank { "HD" },
                langLabel = "עברית",
                embedUrl = movie.pageUrl,
                isHeadlessPageExtractor = true
            )
            if (hasVisibleDriveBlock) {
                resolvedServers.add(0, headlessOpt)
            } else {
                resolvedServers.add(headlessOpt)
            }
        }

        val inlineSubs = extractSubtitleUrlsFromHtml(html, base)

        val enrichedMovie = movie.copy(
            originalTitle = originalTitle,
            posterUrl = poster,
            backdropUrl = backdrop,
            year = year,
            rating = rating,
            durationLabel = duration,
            synopsis = synopsis,
            genres = genres
        )

        val filterRes = OmniBeatServerHealthEngine.filterAndRankServersDetailed(
            servers = resolvedServers,
            referer = movie.pageUrl,
            sourceBaseUrl = base
        )

        MovieDetailData(
            movie = enrichedMovie,
            synopsis = synopsis,
            durationLabel = duration,
            cast = cast,
            genres = genres,
            servers = filterRes.servers,
            relatedMovies = related,
            detectedSubtitles = inlineSubs,
            requiresSourceLogin = false,
            imdbId = imdbId,
            tmdbId = tmdbId,
            originalTitle = originalTitle,
            isFallbackWebPageOnly = directEmbeds.isEmpty() && !hasDirectHebrewSource,
            filteredServersCount = filterRes.filteredOutCount
        )
    }

    suspend fun resolveServerOptionUrl(
        source: MovieSourceSite,
        server: MovieServerOption,
        moviePageUrl: String
    ): String = withContext(Dispatchers.IO) {
        val base = source.baseUrl.trimEnd('/')
        if (server.directStreamUrl.isNotBlank()) return@withContext server.directStreamUrl
        if (server.id.startsWith("custom_srv_") || server.id.startsWith("tv_csrv_")) {
            return@withContext server.embedUrl.ifBlank { moviePageUrl }
        }
        if (server.isHeadlessPageExtractor) return@withContext server.embedUrl.ifBlank { moviePageUrl }
        if (server.embedUrl.isNotBlank() && isValidExternalPlayerUrl(server.embedUrl, base)) {
            return@withContext server.embedUrl
        }
        if (server.postId.isNotBlank()) {
            val resolved = resolveDooPlayEmbedUrl(base, server, moviePageUrl)
            if (resolved.isNotBlank() && isValidExternalPlayerUrl(resolved, base)) {
                return@withContext resolved
            }
        }
        ""
    }

    suspend fun fetchSubtitleTrack(url: String, label: String = "כתוביות מהמקור", referer: String = ""): MovieSubtitleTrack? {
        val guessedLang = if (url.contains("he", true) || url.contains("heb", true) || url.contains("iw", true) || label.contains("עברית")) "he" else "en"
        return OmniBeatSubtitleSourcesEngine.downloadAndParseSubtitle(
            url = url,
            label = label,
            language = guessedLang,
            referer = referer
        )
    }

    internal fun resolveDooPlayEmbedUrl(base: String, srv: MovieServerOption, referer: String): String {
        val restUrl = "$base/wp-json/dooplayer/v2/${srv.postId}/${srv.mediaType}/${srv.nume}"
        httpGet(restUrl, referer = referer)?.let { jsonStr ->
            val extracted = extractEmbedUrlFromJsonOrHtml(jsonStr, base)
            if (extracted.isNotBlank() && isValidExternalPlayerUrl(extracted, base)) return extracted
        }

        runCatching {
            val form = FormBody.Builder()
                .add("action", "doo_player_ajax")
                .add("post", srv.postId)
                .add("nume", srv.nume)
                .add("type", srv.mediaType)
                .build()
            val ajaxUrl = "$base/wp-admin/admin-ajax.php"
            val cookieStr = runCatching { CookieManager.getInstance().getCookie(ajaxUrl) }.getOrNull().orEmpty()
            val req = Request.Builder()
                .url(ajaxUrl)
                .post(form)
                .header("User-Agent", MOBILE_UA)
                .header("Referer", referer)
                .header("X-Requested-With", "XMLHttpRequest")
                .apply { if (cookieStr.isNotBlank()) header("Cookie", cookieStr) }
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val extracted = extractEmbedUrlFromJsonOrHtml(body, base)
                    if (extracted.isNotBlank() && isValidExternalPlayerUrl(extracted, base)) return extracted
                }
            }
        }
        return ""
    }

    private fun extractEmbedUrlFromJsonOrHtml(raw: String, base: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        runCatching {
            val obj = JSONObject(trimmed)
            val embed = obj.optString("embed_url").trim()
            if (embed.startsWith("http", true) || embed.startsWith("//")) {
                val u = resolveUrl(embed, base)
                if (isValidExternalPlayerUrl(u, base)) return u
            }
            if (embed.contains("<iframe", true)) {
                val m = Regex("""src=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(embed)
                if (m != null) {
                    val u = resolveUrl(m.groupValues[1], base)
                    if (isValidExternalPlayerUrl(u, base)) return u
                }
            }
        }
        val m = Regex("""<iframe[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(trimmed)
        if (m != null) {
            val u = resolveUrl(m.groupValues[1], base)
            if (isValidExternalPlayerUrl(u, base)) return u
        }
        for (urlM in Regex("""https?://[^\s"'<>]+""").findAll(trimmed)) {
            val u = urlM.value.replace("\\/", "/")
            if (isValidExternalPlayerUrl(u, base)) return u
        }
        return ""
    }

    internal fun httpGet(url: String, referer: String = ""): String? {
        return httpGetWithFinalUrl(url, referer)?.second
    }

    internal fun httpGetWithFinalUrl(url: String, referer: String = ""): Pair<String, String>? {
        return runCatching {
            val cookieStr = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull().orEmpty()
            val rb = Request.Builder()
                .url(url)
                .header("User-Agent", MOBILE_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "he-IL,he;q=0.9,en-US;q=0.8,en;q=0.7")
            if (referer.isNotBlank()) rb.header("Referer", referer)
            if (cookieStr.isNotBlank()) rb.header("Cookie", cookieStr)
            http.newCall(rb.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                resp.request.url.toString() to body
            }
        }.getOrNull()
    }

    internal fun isTaxonomyArchiveUrl(finalUrl: String, base: String): Boolean {
        val cleanFinal = finalUrl.trim().trimEnd('/').lowercase()
        val cleanBase = base.trim().trimEnd('/').lowercase()
        if (cleanFinal == cleanBase || cleanFinal == "$cleanBase/movies" || cleanFinal == "$cleanBase/tv" || cleanFinal == "$cleanBase/tvshows") {
            return false
        }
        return cleanFinal.contains("/genre/") ||
            cleanFinal.contains("/genres/") ||
            cleanFinal.contains("/category/") ||
            cleanFinal.contains("/dt_genre/") ||
            cleanFinal.contains("genre=") ||
            cleanFinal.contains("cat=")
    }

    private fun extractMainArchiveHtml(html: String): String {
        // Strip <aside>, <footer>, <nav>, and DooPlay sidebar/widget containers so random sidebar cards
        // (e.g. w_item_a / w_item_b / "סדרות אקראיות") NEVER contaminate genre archives or search pages!
        var scope = html
        val archiveStart = Regex("""<div[^>]*id=["']archive-content["'][^>]*>""", RegexOption.IGNORE_CASE).find(scope)
            ?: Regex("""<div[^>]*class=["'][^"']*\b(?:content\s+(?:normal|right|left)|search-page)\b[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE).find(scope)
        if (archiveStart != null) {
            scope = scope.substring(archiveStart.range.first)
        }
        val cutMarkers = listOf(
            Regex("""<div[^>]*class=["'][^"']*\bsidebar\b[^"']*["']""", RegexOption.IGNORE_CASE),
            Regex("""<aside\b""", RegexOption.IGNORE_CASE),
            Regex("""<footer\b""", RegexOption.IGNORE_CASE)
        )
        var cutIdx = scope.length
        for (re in cutMarkers) {
            val hit = re.find(scope)
            if (hit != null && hit.range.first in 1 until cutIdx) {
                cutIdx = hit.range.first
            }
        }
        scope = scope.substring(0, cutIdx)
        scope = scope
            .replace(Regex("""<aside\b[\s\S]*?</aside>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<footer\b[\s\S]*?</footer>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<nav\b[\s\S]*?</nav>""", RegexOption.IGNORE_CASE), " ")
        return scope
    }

    internal fun parseDooPlayMovieCards(
        html: String,
        base: String,
        sourceId: String,
        mainArchiveOnly: Boolean = false
    ): List<MovieItem> {
        val targetHtml = if (mainArchiveOnly) extractMainArchiveHtml(html) else html
        if (mainArchiveOnly) {
            val lowTarget = targetHtml.lowercase()
            if (lowTarget.contains("no results to show") ||
                lowTarget.contains("nothing found") ||
                lowTarget.contains("לא נמצאו תוצאות") ||
                lowTarget.contains("לא נמצא דבר") ||
                lowTarget.contains("העמוד לא נמצא")
            ) {
                return emptyList()
            }
        }

        val out = mutableListOf<MovieItem>()
        val articleRegex = Regex("""<article\b([^>]*)>([\s\S]*?)</article>""", RegexOption.IGNORE_CASE)
        for (m in articleRegex.findAll(targetHtml)) {
            val openAttrs = m.groupValues[1].lowercase()
            if (mainArchiveOnly) {
                // Reject DooPlay sidebar/widget/carousel articles (w_item_a, w_item_b, w_item_c, widget, slider)
                if (openAttrs.contains("w_item") || openAttrs.contains("widget") || openAttrs.contains("slider")) continue
            }
            val block = m.value
            val linkM = Regex("""<a[^>]+href=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(block) ?: continue
            val href = resolveUrl(linkM.groupValues[1], base)
            if (href.isBlank() || href == "$base/" || href.contains("/genre/") || href.contains("/tag/")) continue

            val title = extractCardTitle(block)
            if (title.length < 2) continue

            val img = extractFirstImageSrc(block, base)
            val year = extractCardYear(block)
            val rating = Regex("""class=["'][^"']*rating[^"']*["'][^>]*>[\s\S]*?(\d\.\d)""").find(block)?.groupValues?.getOrNull(1).orEmpty()
            val quality = Regex("""class=["'][^"']*quality[^"']*["'][^>]*>([^<]{1,14})<""").find(block)?.groupValues?.getOrNull(1)?.trim()
                ?.ifBlank { "HD" } ?: "HD"
            val isSeries = block.contains("tvshows", true) || href.contains("/tvshows/", true) || href.contains("/series/", true)

            out.add(
                MovieItem(
                    id = "${sourceId}_${href.hashCode()}",
                    title = cleanMovieTitle(title),
                    pageUrl = href,
                    posterUrl = img,
                    backdropUrl = img,
                    year = year,
                    rating = rating,
                    quality = decodeHtml(quality),
                    sourceId = sourceId,
                    isSeries = isSeries
                )
            )
        }
        return out
    }

    internal fun parseDooPlaySearchHtml(html: String, base: String, sourceId: String): List<MovieItem> {
        val searchScope = run {
            val spMatch = Regex("""<div[^>]*class=["'][^"']*\bsearch-page\b[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE).find(html)
            val sliced = if (spMatch != null) html.substring(spMatch.range.first) else extractMainArchiveHtml(html)
            val cutMarkers = listOf(
                Regex("""<div[^>]*class=["'][^"']*\bsidebar\b[^"']*["']""", RegexOption.IGNORE_CASE),
                Regex("""<aside\b""", RegexOption.IGNORE_CASE),
                Regex("""<footer\b""", RegexOption.IGNORE_CASE)
            )
            var cutIdx = sliced.length
            for (re in cutMarkers) {
                val hit = re.find(sliced)
                if (hit != null && hit.range.first in 1 until cutIdx) cutIdx = hit.range.first
            }
            sliced.substring(0, cutIdx)
        }
        val lowScope = searchScope.lowercase()
        if (lowScope.contains("no results to show") ||
            lowScope.contains("nothing found") ||
            lowScope.contains("לא נמצאו תוצאות") ||
            lowScope.contains("לא נמצא דבר")
        ) {
            return emptyList()
        }

        val out = mutableListOf<MovieItem>()
        val resRegex = Regex("""<div[^>]*class=["'][^"']*result-item[^"']*["'][^>]*>([\s\S]*?)</article>""", RegexOption.IGNORE_CASE)
        for (m in resRegex.findAll(searchScope)) {
            val block = m.value
            val linkM = Regex("""<a[^>]+href=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(block) ?: continue
            val href = resolveUrl(linkM.groupValues[1], base)
            val title = extractCardTitle(block)
            if (title.length < 2) continue
            val img = extractFirstImageSrc(block, base)
            val year = extractCardYear(block)
            val rating = Regex("""class=["']rating["'][^>]*>[^0-9]*(\d\.\d)""").find(block)?.groupValues?.getOrNull(1).orEmpty()
            val syn = Regex("""<div[^>]*class=["']contenido["'][^>]*>([\s\S]*?)</div>""").find(block)?.groupValues?.getOrNull(1)
                ?.let { stripTags(it) }.orEmpty()
            val isSeries = block.contains("tvshows", true) ||
                block.contains("class=\"tvshows\"", true) ||
                href.contains("/tvshows/", true) ||
                href.contains("/series/", true) ||
                href.contains("/sdarot", true)

            out.add(
                MovieItem(
                    id = "${sourceId}_${href.hashCode()}",
                    title = cleanMovieTitle(title),
                    originalTitle = extractEnglishSlugFromUrl(href),
                    pageUrl = href,
                    posterUrl = img,
                    backdropUrl = img,
                    year = year,
                    rating = rating,
                    synopsis = syn,
                    sourceId = sourceId,
                    isSeries = isSeries
                )
            )
        }
        if (out.isEmpty() && searchScope.contains("search-page", ignoreCase = true)) {
            out.addAll(parseDooPlayMovieCards(searchScope, base, sourceId, mainArchiveOnly = false))
        }
        return out
    }

    internal fun parseDooPlayJsonSearch(raw: String, base: String, sourceId: String): List<MovieItem> = runCatching {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return@runCatching emptyList()
        val root = JSONObject(trimmed)
        if (root.has("error") && root.length() <= 3) return@runCatching emptyList()
        val out = mutableListOf<MovieItem>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val o = root.optJSONObject(k) ?: continue
            val title = decodeHtml(o.optString("title")).trim()
            val url = resolveUrl(o.optString("url"), base)
            if (title.isBlank() || url.isBlank()) continue
            val img = resolveUrl(o.optString("img"), base)
            val extra = o.optJSONObject("extra")
            val year = sanitizeReleaseYear(extra?.optString("date").orEmpty())
            val rating = extra?.optString("imdb").orEmpty()
            val isSeries = url.contains("/tvshows/", true) || url.contains("/series/", true) || url.contains("/sdarot", true)
            out.add(
                MovieItem(
                    id = "${sourceId}_$k",
                    title = cleanMovieTitle(title),
                    originalTitle = extractEnglishSlugFromUrl(url),
                    pageUrl = url,
                    posterUrl = img,
                    backdropUrl = img,
                    year = year,
                    rating = rating,
                    sourceId = sourceId,
                    isSeries = isSeries
                )
            )
        }
        out
    }.getOrDefault(emptyList())

    internal fun parseWpRestMovies(raw: String, base: String, sourceId: String, requiredTermId: Int = 0): List<MovieItem> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (requiredTermId > 0) {
                    val hasTerm = listOf("genres", "categories", "dt_genre").any { key ->
                        val tArr = o.optJSONArray(key)
                        if (tArr != null) {
                            (0 until tArr.length()).any { idx -> tArr.optInt(idx, -1) == requiredTermId }
                        } else false
                    }
                    if (!hasTerm) continue
                }
                val link = resolveUrl(o.optString("link"), base)
                val title = decodeHtml(stripTags(o.optJSONObject("title")?.optString("rendered").orEmpty())).trim()
                if (title.isBlank() || link.isBlank()) continue
                val excerpt = decodeHtml(stripTags(o.optJSONObject("excerpt")?.optString("rendered").orEmpty())).trim()
                val dateYear = extractWpRestReleaseYear(o, title, link)
                val featured = o.optJSONObject("_embedded")
                    ?.optJSONArray("wp:featuredmedia")
                    ?.optJSONObject(0)
                    ?.optString("source_url")
                    .orEmpty()
                val poster = resolveUrl(featured, base)
                val wpType = o.optString("type").lowercase()
                val isSer = wpType.contains("tv") || wpType.contains("series") ||
                    link.contains("/tvshows/", true) || link.contains("/series/", true) || link.contains("/sdarot", true)
                add(
                    MovieItem(
                        id = "${sourceId}_wp_${o.optLong("id", link.hashCode().toLong())}",
                        title = cleanMovieTitle(title),
                        originalTitle = extractEnglishSlugFromUrl(link),
                        pageUrl = link,
                        posterUrl = poster,
                        backdropUrl = poster,
                        year = dateYear,
                        synopsis = excerpt.take(280),
                        sourceId = sourceId,
                        isSeries = isSer
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    internal fun extractOriginalTitle(html: String): String {
        val patterns = listOf(
            Regex("""שם מקורי[\s\S]{0,180}?(?:class=["'][^"']*valor[^"']*["'][^>]*>|<td[^>]*>|<span[^>]*>|<p[^>]*>)\s*([^<]{1,100})<""", RegexOption.IGNORE_CASE),
            Regex("""צפו בסרט\s+([A-Za-z0-9][A-Za-z0-9\s:'\-!&.,]{1,80}?)\s+(?:בחינם|לצפייה|מתורגם|עם|באיכות)"""),
            Regex("""כתוביות בעברית לסרט\s+([A-Za-z0-9][A-Za-z0-9\s:'\-!&.,]{1,80}?)\s+להורדה"""),
            Regex("""Original\s+title[\s\S]{0,180}?(?:class=["'][^"']*valor[^"']*["'][^>]*>|<td[^>]*>|<span[^>]*>)\s*([^<]{1,100})<""", RegexOption.IGNORE_CASE),
            Regex("""שם מקורי\s*[:\-–]?\s*([A-Za-z0-9][A-Za-z0-9\s:'\-!&.,]{1,80})"""),
            Regex("""<span[^>]*class=["']valor["'][^>]*>\s*([A-Za-z][A-Za-z0-9\s:'\-!&.,]{1,80})\s*</span>""")
        )
        for (p in patterns) {
            for (m in p.findAll(html)) {
                val clean = decodeHtml(stripTags(m.groupValues[1])).replace(Regex("\\s+"), " ").trim()
                if (clean.length !in 2..90) continue
                if (clean.contains("לצפייה") || clean.contains("הצבעות") || clean.contains("TMDb", true) || clean.contains("IMDb", true)) continue
                if (clean.matches(Regex("""^[\d.\s/\-:]+$"""))) continue
                if (clean.any { it in 'A'..'Z' || it in 'a'..'z' }) return clean
            }
        }
        return ""
    }

    internal fun extractImdbId(html: String): String {
        val m = Regex("""imdb\.com/title/(tt\d{7,9})""", RegexOption.IGNORE_CASE).find(html)
            ?: Regex("""["'](tt\d{7,9})["']""").find(html)
        return m?.groupValues?.getOrNull(1).orEmpty()
    }

    internal fun extractTmdbId(html: String): String {
        val patterns = listOf(
            Regex("""themoviedb\.org/(?:movie|tv)/(\d{2,9})""", RegexOption.IGNORE_CASE),
            Regex("""data-tmdb=["'](\d{2,9})["']""", RegexOption.IGNORE_CASE),
            Regex("""["']tmdb_?id["']\s*[:=]\s*["']?(\d{2,9})["']?""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val m = p.find(html)
            if (m != null) return m.groupValues[1]
        }
        return ""
    }

    internal fun hasPageLoginWall(html: String): Boolean {
        return html.contains("לצפייה בסרט יש להתחבר") ||
            html.contains("יש להתחבר כדי לצפות") ||
            html.contains("must be logged in", ignoreCase = true) ||
            html.contains("class=\"login_box\"", ignoreCase = true) ||
            html.contains("class='login_box'", ignoreCase = true)
    }

    internal fun extractDirectDriveAndStreamLinks(html: String, base: String): List<MovieServerOption> {
        val out = mutableListOf<MovieServerOption>()
        val normalized = html.replace("\\/", "/")

        val drivePatterns = listOf(
            Regex("""https?://drive\.google\.com/file/d/([A-Za-z0-9_-]{18,64})""", RegexOption.IGNORE_CASE),
            Regex("""https?://drive\.google\.com/(?:uc|open)\?[^"'<>\s]*\bid=([A-Za-z0-9_-]{18,64})""", RegexOption.IGNORE_CASE),
            Regex("""https?://drive\.usercontent\.google\.com/download\?[^"'<>\s]*\bid=([A-Za-z0-9_-]{18,64})""", RegexOption.IGNORE_CASE)
        )
        var driveIdx = 0
        for (re in drivePatterns) {
            for (m in re.findAll(normalized)) {
                val fileId = m.groupValues[1]
                val previewUrl = "https://drive.google.com/file/d/$fileId/preview"
                if (out.none { it.embedUrl.equals(previewUrl, true) }) {
                    driveIdx++
                    out.add(
                        MovieServerOption(
                            id = "gdrive_$fileId",
                            label = "Google Drive $driveIdx (עברית)",
                            quality = "HD",
                            langLabel = "Google Drive",
                            embedUrl = previewUrl
                        )
                    )
                }
            }
        }

        // Also detect Telegram video/post links (t.me/channel/123, telesco.pe, cdn-telegram.org)
        val tgPostRegex = Regex("""https?://(?:t\.me|telegram\.me|telegram\.dog)/([A-Za-z0-9_]{3,64})/(\d{1,12})""", RegexOption.IGNORE_CASE)
        for ((idx, m) in tgPostRegex.findAll(normalized).withIndex()) {
            val tgUrl = m.value
            if (out.none { it.embedUrl.equals(tgUrl, true) }) {
                out.add(
                    MovieServerOption(
                        id = "tg_post_${idx}_${m.groupValues[2]}",
                        label = "Telegram ${idx + 1} (עברית)",
                        quality = "HD",
                        langLabel = "טלגרם",
                        embedUrl = tgUrl
                    )
                )
            }
            if (idx >= 3) break
        }
        val tgCdnRegex = Regex("""https?://[^\s"'<>\\]*(?:telesco\.pe|cdn-telegram\.org)[^\s"'<>\\]*""", RegexOption.IGNORE_CASE)
        for ((idx, m) in tgCdnRegex.findAll(normalized).withIndex()) {
            val u = m.value
            if (u.contains(".jpg", true) || u.contains(".png", true) || u.contains(".webp", true)) continue
            if (out.none { it.directStreamUrl.equals(u, true) }) {
                out.add(
                    MovieServerOption(
                        id = "tg_cdn_$idx",
                        label = "Telegram CDN ${idx + 1} (HD)",
                        quality = "HD",
                        langLabel = "טלגרם ישיר",
                        directStreamUrl = u
                    )
                )
            }
            if (idx >= 2) break
        }

        val streamRegex = Regex("""https?://[^\s"'<>\\]+\.(?:mp4|m3u8|webm|mkv)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
        for ((idx, m) in streamRegex.findAll(normalized).withIndex()) {
            val u = m.value
            val low = u.lowercase()
            if (listOf("trailer", "preview", "teaser", "sample", "promo", "banner", "sprite", "thumb", "logo", "intro", "loop", "bumper", "preroll", "midroll", "ads", "doubleclick").any { low.contains(it) }) continue
            if (out.none { it.directStreamUrl.equals(u, true) }) {
                out.add(
                    MovieServerOption(
                        id = "direct_stream_$idx",
                        label = "זרם וידאו ישיר ${idx + 1} (HD)",
                        quality = "HD",
                        langLabel = "נגן טבעי",
                        directStreamUrl = u
                    )
                )
            }
            if (out.size >= 4) break
        }
        return out
    }

    internal fun extractEnglishSlugFromUrl(pageUrl: String): String {
        val seg = runCatching { Uri.parse(pageUrl).pathSegments.lastOrNull().orEmpty() }.getOrDefault("")
        if (seg.isBlank()) return ""
        val decoded = runCatching { java.net.URLDecoder.decode(seg, "UTF-8") }.getOrDefault(seg)
        val cleaned = decoded
            .replace(Regex("""-(19\d{2}|20[0-3]\d)$"""), "")
            .replace('-', ' ')
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
        val latinCount = cleaned.count { it in 'A'..'Z' || it in 'a'..'z' }
        val hebCount = cleaned.count { it in '\u0590'..'\u05FF' }
        return if (latinCount >= 3 && hebCount == 0) cleaned else ""
    }

    internal fun resolveMediaIdsBest(
        originalTitle: String,
        hebrewTitle: String,
        year: String,
        isSeries: Boolean,
        existingImdb: String,
        existingTmdb: String
    ): Pair<String, String> {
        var imdb = existingImdb
        var tmdb = existingTmdb
        val englishCandidate = originalTitle.takeIf { it.any { ch -> ch in 'A'..'Z' || ch in 'a'..'z' } }.orEmpty()

        // 1. IMDb public suggestion API (fast & year-aware, try with and without year)
        if (imdb.isBlank() && englishCandidate.isNotBlank()) {
            imdb = resolveImdbIdQuick(englishCandidate, year)
            if (imdb.isBlank() && year.isNotBlank()) {
                imdb = resolveImdbIdQuick("$englishCandidate $year", year)
            }
        }

        // 2. Cinemeta Stremio public JSON catalog (very accurate IMDb lookup for recent 2024-2026 films!)
        if (imdb.isBlank() && englishCandidate.isNotBlank()) {
            imdb = resolveImdbViaCinemeta(englishCandidate, year, isSeries)
        }

        // 3. Exact IMDb -> TMDb conversion via Wikidata P345 statement search (100% exact match!)
        if (imdb.isNotBlank() && tmdb.isBlank()) {
            tmdb = resolveTmdbFromImdbViaWikidata(imdb, isSeries)
        }

        // 4. TMDb public search fallback (with full browser headers)
        if (tmdb.isBlank()) {
            if (englishCandidate.isNotBlank()) {
                tmdb = resolveTmdbIdPublicSearch(englishCandidate, year, isSeries)
            }
            if (tmdb.isBlank() && hebrewTitle.isNotBlank()) {
                tmdb = resolveTmdbIdPublicSearch(hebrewTitle, year, isSeries)
            }
        }

        // 5. Wikidata entity search (English then Hebrew — returns BOTH P345=IMDb & P4947/P4983=TMDb!)
        if (imdb.isBlank() || tmdb.isBlank()) {
            val wd = if (englishCandidate.isNotBlank()) {
                resolveIdsViaWikidata(englishCandidate, "en", year, isSeries)
            } else {
                "" to ""
            }
            if (imdb.isBlank()) imdb = wd.first
            if (tmdb.isBlank()) tmdb = wd.second
        }
        if (imdb.isBlank() || tmdb.isBlank()) {
            val wdHe = resolveIdsViaWikidata(hebrewTitle, "he", year, isSeries)
            if (imdb.isBlank()) imdb = wdHe.first
            if (tmdb.isBlank()) tmdb = wdHe.second
        }
        // Final cross-conversion if Wikidata gave imdbId but not tmdbId
        if (imdb.isNotBlank() && tmdb.isBlank()) {
            tmdb = resolveTmdbFromImdbViaWikidata(imdb, isSeries)
        }
        if (imdb.isBlank() && englishCandidate.isBlank()) {
            imdb = resolveImdbIdQuick(hebrewTitle, year)
        }
        return imdb to tmdb
    }

    private fun resolveImdbViaCinemeta(queryTitle: String, year: String, isSeries: Boolean): String {
        val clean = queryTitle.trim()
        if (clean.length < 2) return ""
        val type = if (isSeries) "series" else "movie"
        val enc = URLEncoder.encode(clean, "UTF-8").replace("+", "%20")
        val raw = httpGet("https://v3-cinemeta.strem.io/catalog/$type/top/search=$enc.json") ?: return ""
        return runCatching {
            val arr = JSONObject(raw).optJSONArray("metas") ?: return@runCatching ""
            var fallback = ""
            for (i in 0 until arr.length().coerceAtMost(10)) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("imdb_id").ifBlank { o.optString("id") }.trim()
                if (!id.startsWith("tt")) continue
                if (fallback.isBlank()) fallback = id
                val rel = o.optString("releaseInfo")
                if (year.isNotBlank() && rel.contains(year)) return@runCatching id
            }
            fallback
        }.getOrDefault("")
    }

    private fun resolveTmdbFromImdbViaWikidata(imdbId: String, isSeries: Boolean): String {
        if (!imdbId.startsWith("tt")) return ""
        val encQuery = URLEncoder.encode("haswbstatement:P345=$imdbId", "UTF-8")
        val searchRaw = httpGet("https://www.wikidata.org/w/api.php?action=query&list=search&srsearch=$encQuery&format=json&srlimit=3")
            ?: return ""
        return runCatching {
            val arr = JSONObject(searchRaw).optJSONObject("query")?.optJSONArray("search") ?: return@runCatching ""
            val qIds = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val qid = arr.optJSONObject(i)?.optString("title")?.trim().orEmpty()
                if (qid.startsWith("Q")) qIds.add(qid)
            }
            if (qIds.isEmpty()) return@runCatching ""
            val entRaw = httpGet("https://www.wikidata.org/w/api.php?action=wbgetentities&ids=${qIds.joinToString("|")}&props=claims&format=json")
                ?: return@runCatching ""
            val entities = JSONObject(entRaw).optJSONObject("entities") ?: return@runCatching ""
            val prop = if (isSeries) "P4983" else "P4947"
            for (qid in qIds) {
                val pVal = entities.optJSONObject(qid)
                    ?.optJSONObject("claims")
                    ?.optJSONArray(prop)
                    ?.optJSONObject(0)?.optJSONObject("mainsnak")?.optJSONObject("datavalue")
                    ?.optString("value")?.trim().orEmpty()
                if (pVal.all { it.isDigit() } && pVal.length >= 2) return@runCatching pVal
            }
            ""
        }.getOrDefault("")
    }

    private fun resolveTmdbIdPublicSearch(queryTitle: String, year: String, isSeries: Boolean): String {
        val clean = queryTitle.trim()
        if (clean.length < 2) return ""
        val media = if (isSeries) "tv" else "movie"
        val enc = URLEncoder.encode(clean, "UTF-8")
        val html = httpGet("https://www.themoviedb.org/search/$media?query=$enc", referer = "https://www.themoviedb.org/") ?: return ""
        val cardRegex = Regex("""href=["']/$media/(\d{2,9})(?:-[^"']*)?["']""", RegexOption.IGNORE_CASE)
        var firstId = ""
        for (m in cardRegex.findAll(html)) {
            val id = m.groupValues[1]
            if (firstId.isBlank()) firstId = id
            if (year.isNotBlank()) {
                val windowEnd = (m.range.last + 480).coerceAtMost(html.length)
                val snippet = html.substring(m.range.first, windowEnd)
                if (snippet.contains(year)) return id
            } else {
                return id
            }
        }
        return firstId
    }

    private fun resolveImdbIdQuick(queryTitle: String, year: String): String {
        val clean = queryTitle.trim()
        if (clean.length < 2) return ""
        val firstChar = clean.lowercase().firstOrNull { it in 'a'..'z' || it in '0'..'9' } ?: 'x'
        val enc = URLEncoder.encode(clean, "UTF-8").replace("+", "%20")
        val raw = httpGet("https://v3.sg.media-imdb.com/suggestion/$firstChar/$enc.json") ?: return ""
        return runCatching {
            val arr = JSONObject(raw).optJSONArray("d") ?: return@runCatching ""
            var fallbackId = ""
            for (i in 0 until arr.length().coerceAtMost(10)) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                if (!id.startsWith("tt")) continue
                val qid = o.optString("qid").lowercase()
                val isTitle = qid.isBlank() || qid.contains("movie") || qid.contains("tv") || qid.contains("short") || qid.contains("video")
                if (!isTitle) continue
                if (fallbackId.isBlank()) fallbackId = id
                val y = o.optInt("y", 0).toString()
                if (year.isNotBlank() && (y == year || (year.toIntOrNull() != null && kotlin.math.abs((y.toIntOrNull() ?: 0) - year.toInt()) <= 1))) {
                    return@runCatching id
                }
            }
            fallbackId
        }.getOrDefault("")
    }

    private fun resolveIdsViaWikidata(title: String, lang: String, year: String, isSeries: Boolean): Pair<String, String> {
        val clean = title.trim()
        if (clean.length < 2) return "" to ""
        val enc = URLEncoder.encode(clean, "UTF-8")
        val searchRaw = httpGet("https://www.wikidata.org/w/api.php?action=wbsearchentities&search=$enc&language=$lang&format=json&limit=8")
            ?: return "" to ""
        return runCatching {
            val arr = JSONObject(searchRaw).optJSONArray("search") ?: return@runCatching ("" to "")
            val scored = mutableListOf<Pair<Int, String>>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val desc = o.optString("description").lowercase()
                val qid = o.optString("id").trim()
                if (!qid.startsWith("Q")) continue
                var score = 0
                if (desc.contains("סרט") || desc.contains("film") || desc.contains("movie") || desc.contains("סדרה") || desc.contains("television")) score += 10
                if (year.isNotBlank() && desc.contains(year)) score += 20
                scored.add(score to qid)
            }
            val qIds = scored.sortedByDescending { it.first }.map { it.second }.take(6)
            if (qIds.isEmpty()) return@runCatching ("" to "")
            val entRaw = httpGet("https://www.wikidata.org/w/api.php?action=wbgetentities&ids=${qIds.joinToString("|")}&props=claims&format=json")
                ?: return@runCatching ("" to "")
            val entities = JSONObject(entRaw).optJSONObject("entities") ?: return@runCatching ("" to "")
            val tmdbProp = if (isSeries) "P4983" else "P4947"
            var foundImdb = ""
            var foundTmdb = ""
            for (qid in qIds) {
                val claims = entities.optJSONObject(qid)?.optJSONObject("claims") ?: continue
                val p345 = claims.optJSONArray("P345")
                    ?.optJSONObject(0)?.optJSONObject("mainsnak")?.optJSONObject("datavalue")
                    ?.optString("value")?.trim().orEmpty()
                val pTmdb = claims.optJSONArray(tmdbProp)
                    ?.optJSONObject(0)?.optJSONObject("mainsnak")?.optJSONObject("datavalue")
                    ?.optString("value")?.trim().orEmpty()
                if (p345.startsWith("tt") && pTmdb.all { it.isDigit() } && pTmdb.length >= 2) {
                    return@runCatching (p345 to pTmdb)
                }
                if (foundImdb.isBlank() && p345.startsWith("tt")) foundImdb = p345
                if (foundTmdb.isBlank() && pTmdb.all { it.isDigit() } && pTmdb.length >= 2) foundTmdb = pTmdb
            }
            foundImdb to foundTmdb
        }.getOrDefault("" to "")
    }

    private fun buildDirectEmbedServers(imdbId: String, tmdbId: String, isSeries: Boolean): List<MovieServerOption> {
        val out = mutableListOf<MovieServerOption>()
        val media = if (isSeries) "tv" else "movie"
        val bestAnyId = tmdbId.ifBlank { imdbId }
        val bestImdbFirst = imdbId.ifBlank { tmdbId }
        if (bestAnyId.isBlank()) return out

        fun addSrv(id: String, name: String, url: String, langLabel: String = "נגן ישיר") {
            if (url.isNotBlank() && out.none { it.embedUrl.equals(url, ignoreCase = true) }) {
                out.add(
                    MovieServerOption(
                        id = id,
                        label = "שרת ישיר ${out.size + 1} ($name)",
                        quality = "HD",
                        langLabel = langLabel,
                        embedUrl = url
                    )
                )
            }
        }

        // Diverse top-tier independent backends — OmniBeatServerHealthEngine probes all concurrently
        // and keeps only the fastest, verified, relevant servers.
        addSrv(
            "direct_vidsrcme_$bestImdbFirst",
            "VidSrc ME",
            "https://vidsrcme.ru/embed/$media/$bestImdbFirst?ds_lang=he"
        )
        if (tmdbId.isNotBlank()) {
            addSrv(
                "direct_pstream_$tmdbId",
                "PStream HD",
                if (isSeries) "https://iframe.pstream.org/embed/tmdb-tv-$tmdbId/1/1"
                else "https://iframe.pstream.org/embed/tmdb-movie-$tmdbId"
            )
            addSrv(
                "direct_vidfast_$tmdbId",
                "VidFast Pro",
                if (isSeries) "https://vidfast.pro/tv/$tmdbId/1/1?autoPlay=true"
                else "https://vidfast.pro/movie/$tmdbId?autoPlay=true"
            )
            addSrv(
                "direct_vidplus_$tmdbId",
                "VidPlus Pro",
                if (isSeries) "https://player.vidplus.to/embed/tv/$tmdbId/1/1?autoplay=true"
                else "https://player.vidplus.to/embed/movie/$tmdbId?autoplay=true"
            )
            addSrv(
                "direct_videasy_$tmdbId",
                "Videasy HD",
                if (isSeries) "https://player.videasy.net/tv/$tmdbId/1/1"
                else "https://player.videasy.net/movie/$tmdbId"
            )
            addSrv(
                "direct_vidlink_$tmdbId",
                "VidLink Pro",
                if (isSeries) "https://vidlink.pro/tv/$tmdbId/1/1"
                else "https://vidlink.pro/movie/$tmdbId"
            )
            addSrv(
                "direct_vidora_$tmdbId",
                "VidOra HD",
                if (isSeries) "https://vidora.su/tv/$tmdbId/1/1?autoplay=true"
                else "https://vidora.su/movie/$tmdbId?autoplay=true"
            )
            addSrv(
                "direct_vidzee_$tmdbId",
                "VidZee 4K",
                if (isSeries) "https://player.vidzee.wtf/embed/tv/$tmdbId/1/1"
                else "https://player.vidzee.wtf/embed/movie/$tmdbId"
            )
            addSrv(
                "direct_vidnest_$tmdbId",
                "VidNest HD",
                if (isSeries) "https://vidnest.fun/tv/$tmdbId/1/1"
                else "https://vidnest.fun/movie/$tmdbId"
            )
            addSrv(
                "direct_rivestream_$tmdbId",
                "RiveStream",
                if (isSeries) "https://rivestream.org/embed?type=tv&id=$tmdbId&season=1&episode=1"
                else "https://rivestream.org/embed?type=movie&id=$tmdbId"
            )
            addSrv(
                "direct_vixsrc_$tmdbId",
                "VixSrc HD",
                if (isSeries) "https://vixsrc.to/tv/$tmdbId/1/1"
                else "https://vixsrc.to/movie/$tmdbId"
            )
            addSrv(
                "direct_111movies_$tmdbId",
                "111Movies HD",
                if (isSeries) "https://111movies.com/tv/$tmdbId/1/1"
                else "https://111movies.com/movie/$tmdbId"
            )
            addSrv(
                "direct_vidsrccc_$tmdbId",
                "VidSrc CC",
                if (isSeries) "https://vidsrc.cc/v2/embed/tv/$tmdbId/1/1"
                else "https://vidsrc.cc/v2/embed/movie/$tmdbId"
            )
            addSrv(
                "direct_vidsrcsu_$tmdbId",
                "VidSrc SU",
                if (isSeries) "https://vidsrc.su/embed/tv/$tmdbId/1/1"
                else "https://vidsrc.su/embed/movie/$tmdbId"
            )
            addSrv(
                "direct_vidjoy_$tmdbId",
                "VidJoy Pro",
                if (isSeries) "https://vidjoy.pro/embed/tv/$tmdbId/1/1"
                else "https://vidjoy.pro/embed/movie/$tmdbId"
            )
            addSrv(
                "direct_vidrock_$tmdbId",
                "VidRock HD",
                if (isSeries) "https://vidrock.net/tv/$tmdbId/1/1"
                else "https://vidrock.net/movie/$tmdbId"
            )
            addSrv(
                "direct_autoembedco_$tmdbId",
                "AutoEmbed CO",
                if (isSeries) "https://autoembed.co/tv/tmdb/$tmdbId-1-1"
                else "https://autoembed.co/movie/tmdb/$tmdbId"
            )
            addSrv(
                "direct_smashy_live_$tmdbId",
                "SmashyStream",
                if (isSeries) "https://embed.smashystream.com/playere.php?tmdb=$tmdbId&season=1&episode=1"
                else "https://embed.smashystream.com/playere.php?tmdb=$tmdbId"
            )
        }
        addSrv(
            "direct_vidsrc_to_$bestAnyId",
            "VidSrc TO",
            "https://vidsrc.to/embed/$media/$bestAnyId"
        )
        addSrv(
            "direct_vidsrc_pm_$bestAnyId",
            "VidSrc PM",
            "https://vidsrc.pm/embed/$media/$bestAnyId"
        )
        addSrv(
            "direct_vidsrc_pro_$bestAnyId",
            "VidSrc Pro",
            "https://vidsrc.pro/embed/$media/$bestAnyId"
        )
        addSrv(
            "direct_nontongo_$bestAnyId",
            "NontonGo HD",
            "https://www.nontongo.win/embed/$media/$bestAnyId"
        )
        val multiEmbedUrl = buildString {
            append("https://multiembed.mov/directstream.php?video_id=").append(bestImdbFirst)
            if (!bestImdbFirst.startsWith("tt")) append("&tmdb=1")
            if (isSeries) append("&s=1&e=1")
        }
        addSrv("direct_multiembed_$bestImdbFirst", "MultiEmbed", multiEmbedUrl, "גיבוי")
        addSrv(
            "direct_2embed_$bestImdbFirst",
            "2Embed HD",
            if (isSeries) "https://www.2embed.cc/embedtv/$bestImdbFirst&s=1&e=1"
            else "https://www.2embed.cc/embed/$bestImdbFirst",
            "גיבוי"
        )
        addSrv(
            "direct_2embedskin_$bestImdbFirst",
            "2Embed Skin",
            if (isSeries) "https://www.2embed.skin/embedtv/$bestImdbFirst&s=1&e=1"
            else "https://www.2embed.skin/embed/$bestImdbFirst",
            "גיבוי"
        )
        if (tmdbId.isNotBlank()) {
            addSrv(
                "direct_vidsrcvip_$tmdbId",
                "VidSrc VIP",
                if (isSeries) "https://vidsrc.vip/embed/tv/$tmdbId/1/1"
                else "https://vidsrc.vip/embed/movie/$tmdbId",
                "גיבוי"
            )
            addSrv(
                "direct_moviesapito_$tmdbId",
                "MoviesAPI TO",
                if (isSeries) "https://moviesapi.to/tv/$tmdbId-1-1"
                else "https://moviesapi.to/movie/$tmdbId",
                "גיבוי"
            )
        }
        addSrv(
            "direct_hnembed_$bestImdbFirst",
            "HnEmbed",
            "https://hnembed.cc/embed/$media/$bestImdbFirst",
            "גיבוי"
        )
        addSrv(
            "direct_vidsrc_xyz_$bestImdbFirst",
            "VidSrc XYZ",
            "https://vidsrc.xyz/embed/$media/$bestImdbFirst",
            "גיבוי"
        )
        addSrv(
            "direct_vidsrc_embed_$bestImdbFirst",
            "VidSrc Embed",
            "https://vidsrc-embed.ru/embed/$media/$bestImdbFirst?ds_lang=he",
            "גיבוי"
        )
        addSrv(
            "direct_vidsrc_embedsu_$bestImdbFirst",
            "VidSrc Embed SU",
            "https://vidsrc-embed.su/embed/$media/$bestImdbFirst?ds_lang=he",
            "גיבוי"
        )
        return out
    }

    internal fun extractDooPlayServerOptions(html: String, base: String): List<MovieServerOption> {
        val out = mutableListOf<MovieServerOption>()
        val tagRegex = Regex("""<(?:li|div|a)\b[^>]*class=["'][^"']*dooplay_player_option[^"']*["'][^>]*>([\s\S]*?)</(?:li|div|a)>""", RegexOption.IGNORE_CASE)
        for ((idx, m) in tagRegex.findAll(html).withIndex()) {
            val full = m.value
            val postId = Regex("""data-post=["']([^"']+)["']""").find(full)?.groupValues?.getOrNull(1).orEmpty()
            val nume = Regex("""data-nume=["']([^"']+)["']""").find(full)?.groupValues?.getOrNull(1).orEmpty()
            val mediaType = Regex("""data-type=["']([^"']+)["']""").find(full)?.groupValues?.getOrNull(1).orEmpty().ifBlank { "movie" }
            if (postId.isBlank() || nume.isBlank()) continue
            if (nume.equals("trailer", ignoreCase = true)) continue

            val titleSpan = Regex("""<span[^>]*class=["']title["'][^>]*>([\s\S]*?)</span>""").find(full)?.groupValues?.getOrNull(1)
                ?.let { decodeHtml(stripTags(it)).trim() }.orEmpty()
            val serverSpan = Regex("""<span[^>]*class=["']server["'][^>]*>([\s\S]*?)</span>""").find(full)?.groupValues?.getOrNull(1)
                ?.let { decodeHtml(stripTags(it)).trim() }.orEmpty()
            val label = listOf(titleSpan, serverSpan).filter { it.isNotBlank() }.joinToString(" • ")
                .ifBlank { "שרת מקור ${idx + 1}" }

            out.add(
                MovieServerOption(
                    id = "dp_${postId}_$nume",
                    label = label,
                    quality = "HD",
                    langLabel = "עברית",
                    postId = postId,
                    nume = nume,
                    mediaType = mediaType
                )
            )
        }
        return out
    }

    internal fun extractInlineIframes(html: String, base: String): List<String> {
        val out = mutableListOf<String>()
        val regex = Regex("""<iframe[^>]+(?:data-litespeed-src|data-lazy-src|data-src|src)=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        for (m in regex.findAll(html)) {
            val raw = m.groupValues[1].trim()
            if (raw.isBlank() || raw.startsWith("about:", true) || raw.startsWith("javascript:", true)) continue
            val u = resolveUrl(raw, base)
            if (isValidExternalPlayerUrl(u, base)) {
                out.add(u)
            }
        }
        return out.distinct().take(6)
    }

    internal fun extractSubtitleUrlsFromHtml(html: String, base: String): List<MovieSubtitleTrack> {
        val found = mutableListOf<MovieSubtitleTrack>()
        val trackRegex = Regex("""<track[^>]+src=["']([^"']+\.(?:vtt|srt)[^"']*)["'][^>]*>""", RegexOption.IGNORE_CASE)
        for ((idx, m) in trackRegex.findAll(html).withIndex()) {
            val tag = m.value
            val kind = Regex("""kind=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(tag)
                ?.groupValues?.getOrNull(1)?.lowercase().orEmpty()
            if (kind.isNotBlank() && kind != "subtitles" && kind != "captions") continue
            val u = resolveUrl(m.groupValues[1], base)
            if (MovieSubtitleParser.isThumbnailOrNonSubtitleUrl(u)) continue
            val lbl = Regex("""label=["']([^"']+)["']""").find(tag)?.groupValues?.getOrNull(1)
                ?.let { decodeHtml(it) } ?: "כתוביות ${idx + 1}"
            val lang = Regex("""srclang=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(tag)
                ?.groupValues?.getOrNull(1)?.lowercase()
                ?: if (lbl.contains("עברית") || u.contains("he", true) || u.contains("heb", true)) "he" else "auto"
            found.add(MovieSubtitleTrack(id = "html_sub_$idx", label = lbl, language = lang, url = u, isFromSource = true))
        }
        val rawSubRegex = Regex("""https?://[^\s"'<>]+\.(?:vtt|srt)(?:\?[^\s"'<>]*)?""", RegexOption.IGNORE_CASE)
        for (m in rawSubRegex.findAll(html)) {
            val u = m.value.replace("\\/", "/")
            if (MovieSubtitleParser.isThumbnailOrNonSubtitleUrl(u)) continue
            if (found.none { it.url == u }) {
                val lang = if (u.contains("/he", true) || u.contains(".he.", true) || u.contains("heb", true)) "he" else "auto"
                found.add(MovieSubtitleTrack(id = "raw_sub_${u.hashCode()}", label = if (lang == "he") "עברית (מהמקור)" else "כתוביות מהמקור", language = lang, url = u, isFromSource = true))
            }
        }
        return found.take(6)
    }

    private fun extractCardTitle(block: String): String {
        val patterns = listOf(
            Regex("""<h[23][^>]*>\s*<a[^>]*>([\s\S]*?)</a>\s*</h[23]>""", RegexOption.IGNORE_CASE),
            Regex("""<div[^>]*class=["']title["'][^>]*>\s*<a[^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE),
            Regex("""<img[^>]+alt=["']([^"']{2,120})["']""", RegexOption.IGNORE_CASE),
            Regex("""<a[^>]+title=["']([^"']{2,120})["']""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val m = p.find(block)
            if (m != null) {
                val txt = decodeHtml(stripTags(m.groupValues[1])).trim()
                if (txt.length >= 2) return txt
            }
        }
        return ""
    }

    private fun extractFirstImageSrc(block: String, base: String): String {
        val patterns = listOf(
            Regex("""data-lazy-src=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""data-src=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""<img[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val m = p.find(block) ?: continue
            val raw = m.groupValues[1].trim()
            if (raw.isNotBlank() && !raw.startsWith("data:image", true)) {
                return resolveUrl(raw, base)
            }
        }
        return ""
    }

    internal fun extractSynopsis(html: String): String {
        val patterns = listOf(
            Regex("""<div[^>]*class=["'][^"']*wp-content[^"']*["'][^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE),
            Regex("""<meta[^>]+(?:name|property)=["'](?:og:description|description)["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val m = p.find(html) ?: continue
            val clean = decodeHtml(stripTags(m.groupValues[1])).replace(Regex("\\s+"), " ").trim()
            if (clean.length >= 20) return clean.take(650)
        }
        return ""
    }

    internal fun extractDuration(html: String): String {
        val m = Regex("""class=["']runtime["'][^>]*>([^<]{2,24})<""", RegexOption.IGNORE_CASE).find(html)
        return m?.groupValues?.getOrNull(1)?.let { decodeHtml(it).trim() }.orEmpty()
    }

    internal fun extractRating(html: String): String {
        val m = Regex("""(?:itemprop=["']ratingValue["']|class=["']dt_rating_vgs["'])[^>]*>(\d(?:\.\d)?)<""", RegexOption.IGNORE_CASE).find(html)
        return m?.groupValues?.getOrNull(1).orEmpty()
    }

    internal fun sanitizeReleaseYear(raw: String): String {
        val clean = raw.trim()
        if (clean.isBlank()) return ""
        val maxValidYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + 1
        val matches = Regex("""(?<!\d)(19\d{2}|20[0-2]\d)(?!\d)""").findAll(clean)
        for (m in matches) {
            val y = m.groupValues[1].toIntOrNull() ?: continue
            if (y in 1900..maxValidYear) return y.toString()
        }
        return ""
    }

    internal fun extractCardYear(block: String): String {
        // 1. Explicit year/date elements or DooPlay /release/YYYY/ taxonomy link (never raw img width/post-id!)
        val explicitPatterns = listOf(
            Regex("""<[^>]+(?:class=["'][^"']*\b(?:year|wdate|date)\b[^"']*["']|itemprop=["'](?:dateCreated|datePublished)["'])[^>]*>([\s\S]{1,64}?)</""", RegexOption.IGNORE_CASE),
            Regex("""href=["'][^"']*/release/(19\d{2}|20[0-2]\d)/?["']""", RegexOption.IGNORE_CASE)
        )
        for (p in explicitPatterns) {
            for (m in p.findAll(block)) {
                val yr = sanitizeReleaseYear(decodeHtml(stripTags(m.groupValues[1])))
                if (yr.isNotBlank()) return yr
            }
        }

        // 2. Standard DooPlay card footer: <div class="data ..."><h3><a>Title</a></h3><span>2020</span></div>
        val dataDivMatch = Regex(
            """<div[^>]*class=["'][^"']*\bdata\b[^"']*["'][^>]*>([\s\S]*?)</div>""",
            RegexOption.IGNORE_CASE
        ).find(block)
        if (dataDivMatch != null) {
            val dataBody = dataDivMatch.groupValues[1]
                .replace(Regex("""<h[1-6][^>]*>[\s\S]*?</h[1-6]>""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""<a\b[^>]*>[\s\S]*?</a>""", RegexOption.IGNORE_CASE), " ")
            for (sp in Regex("""<span[^>]*>([\s\S]{1,64}?)</span>""", RegexOption.IGNORE_CASE).findAll(dataBody)) {
                val yr = sanitizeReleaseYear(decodeHtml(stripTags(sp.groupValues[1])))
                if (yr.isNotBlank()) return yr
            }
            val yrFromData = sanitizeReleaseYear(decodeHtml(stripTags(dataBody)))
            if (yrFromData.isNotBlank()) return yrFromData
        }

        // 3. DooPlay hover metadata block: <div class="metadata"><span>6.2</span><span>2020</span>...</div>
        val metaDivMatch = Regex(
            """<div[^>]*class=["'][^"']*\bmeta(?:data)?\b[^"']*["'][^>]*>([\s\S]*?)</div>""",
            RegexOption.IGNORE_CASE
        ).find(block)
        if (metaDivMatch != null) {
            val metaBody = metaDivMatch.groupValues[1]
            for (sp in Regex("""<span[^>]*>([\s\S]{1,48}?)</span>""", RegexOption.IGNORE_CASE).findAll(metaBody)) {
                val txt = decodeHtml(stripTags(sp.groupValues[1])).trim()
                if (txt.contains("min", ignoreCase = true) || txt.contains("דק")) continue
                val yr = sanitizeReleaseYear(txt)
                if (yr.isNotBlank()) return yr
            }
        }

        // 4. Last-resort visible text ONLY (after stripping poster/tags/headings/links so HTML attrs like width="2000" or post-2000 can NEVER match)
        val visibleOnly = block
            .replace(Regex("""<div[^>]*class=["'][^"']*\b(?:poster|image|rating|mepo|quality)\b[^"']*["'][^>]*>[\s\S]*?</div>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<h[1-6][^>]*>[\s\S]*?</h[1-6]>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<a\b[^>]*>[\s\S]*?</a>""", RegexOption.IGNORE_CASE), " ")
            .let { decodeHtml(stripTags(it)) }
            .replace(Regex("""\b\d{3,4}p\b""", RegexOption.IGNORE_CASE), " ")
        return sanitizeReleaseYear(visibleOnly)
    }

    private fun extractWpRestReleaseYear(o: JSONObject, title: String, link: String): String {
        val meta = o.optJSONObject("meta")
        val acf = o.optJSONObject("acf")
        val candidates = listOf(
            o.optString("release_date"),
            o.optString("first_air_date"),
            o.optString("year"),
            meta?.optString("release_date").orEmpty(),
            meta?.optString("dt_release_date").orEmpty(),
            meta?.optString("first_air_date").orEmpty(),
            meta?.optString("year").orEmpty(),
            acf?.optString("release_date").orEmpty(),
            acf?.optString("year").orEmpty()
        )
        for (c in candidates) {
            val yr = sanitizeReleaseYear(c)
            if (yr.isNotBlank()) return yr
        }
        val titleParen = Regex("""\((19\d{2}|20[0-2]\d)\)""").find(title)?.groupValues?.getOrNull(1).orEmpty()
        if (titleParen.isNotBlank()) return sanitizeReleaseYear(titleParen)
        val slugYear = Regex("""-(19\d{2}|20[0-2]\d)/?$""").find(link)?.groupValues?.getOrNull(1).orEmpty()
        if (slugYear.isNotBlank()) return sanitizeReleaseYear(slugYear)
        return ""
    }

    internal fun extractYear(html: String): String {
        // 1. Official DooPlay movie header (<div class="sheader">...<span class="date" itemprop="dateCreated">...)
        val headerStart = Regex("""<div[^>]*class=["'][^"']*\bsheader\b[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE).find(html)
        if (headerStart != null) {
            val headerSlice = html.substring(headerStart.range.first, minOf(html.length, headerStart.range.first + 2800))
            val headerPatterns = listOf(
                Regex("""(?:class=["'][^"']*\bdate\b[^"']*["']|itemprop=["']dateCreated["'])[^>]*>([\s\S]{1,64}?)</""", RegexOption.IGNORE_CASE),
                Regex("""href=["'][^"']*/release/(19\d{2}|20[0-2]\d)/?["']""", RegexOption.IGNORE_CASE)
            )
            for (p in headerPatterns) {
                val m = p.find(headerSlice) ?: continue
                val yr = sanitizeReleaseYear(decodeHtml(stripTags(m.groupValues[1])))
                if (yr.isNotBlank()) return yr
            }
        }

        // 2. DooPlay /release/YYYY/ taxonomy link anywhere in main info
        val relM = Regex("""href=["'][^"']*/release/(19\d{2}|20[0-2]\d)/?["']""", RegexOption.IGNORE_CASE).find(html)
        if (relM != null) {
            val yr = sanitizeReleaseYear(relM.groupValues[1])
            if (yr.isNotBlank()) return yr
        }

        // 3. DooPlay custom info fields (Hebrew & English release date rows)
        val customFieldRe = Regex(
            """(?:תאריך יציאה|שנת יציאה|Release date|First air date)[\s\S]{0,180}?class=["'][^"']*valor[^"']*["'][^>]*>([\s\S]{1,64}?)</""",
            RegexOption.IGNORE_CASE
        )
        customFieldRe.find(html)?.let { m ->
            val yr = sanitizeReleaseYear(decodeHtml(stripTags(m.groupValues[1])))
            if (yr.isNotBlank()) return yr
        }

        // 4. Fallback to first <span class="date"> with a valid release year
        for (m in Regex("""<span[^>]*class=["'][^"']*\bdate\b[^"']*["'][^>]*>([\s\S]{1,64}?)</span>""", RegexOption.IGNORE_CASE).findAll(html)) {
            val yr = sanitizeReleaseYear(decodeHtml(stripTags(m.groupValues[1])))
            if (yr.isNotBlank()) return yr
        }
        return ""
    }

    internal fun extractBackdrop(html: String, base: String): String {
        val m = Regex("""<meta[^>]+property=["']og:image["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(html)
        return m?.groupValues?.getOrNull(1)?.let { resolveUrl(it, base) }.orEmpty()
    }

    internal fun extractPoster(html: String, base: String): String {
        val posterBlock = Regex("""<div[^>]*class=["']poster["'][^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE).find(html)?.value.orEmpty()
        return if (posterBlock.isNotBlank()) extractFirstImageSrc(posterBlock, base) else ""
    }

    internal fun extractGenres(html: String): List<String> {
        val block = Regex("""<div[^>]*class=["']sgeneros["'][^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE).find(html)?.value.orEmpty()
        if (block.isBlank()) return emptyList()
        return Regex("""<a[^>]*>([^<]+)</a>""").findAll(block)
            .map { decodeHtml(it.groupValues[1]).trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(5)
            .toList()
    }

    internal fun extractCast(html: String): List<String> {
        val names = Regex("""itemprop=["']name["'][^>]*>([^<]{2,40})<""").findAll(html)
            .map { decodeHtml(it.groupValues[1]).trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(8)
            .toList()
        return names
    }

    private fun cleanMovieTitle(raw: String): String {
        return raw
            .replace(Regex("""\s*לצפייה ישירה.*$"""), "")
            .replace(Regex("""\s*\|\s*מתורגם לעברית.*$"""), "")
            .replace(Regex("""\s*-\s*צפייה ישירה.*$"""), "")
            .trim()
            .ifBlank { raw.trim() }
    }

    internal fun resolveUrl(raw: String, base: String): String {
        val u = raw.trim().replace("\\/", "/")
        val cleanBase = base.trimEnd('/')
        return when {
            u.isBlank() -> ""
            u.startsWith("http://", true) || u.startsWith("https://", true) -> u
            u.startsWith("//") -> "https:$u"
            u.startsWith("/") -> {
                val parsed = runCatching { Uri.parse(cleanBase) }.getOrNull()
                val origin = if (parsed != null && !parsed.scheme.isNullOrBlank() && !parsed.authority.isNullOrBlank()) {
                    "${parsed.scheme}://${parsed.authority}"
                } else cleanBase
                "$origin$u"
            }
            else -> "$cleanBase/$u"
        }
    }

    internal fun stripTags(s: String): String = s.replace(Regex("<[^>]+>"), " ")

    internal fun decodeHtml(s: String): String {
        return s
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#8211;", "–")
            .replace("&#8217;", "'")
            .replace("&#8220;", "\"")
            .replace("&#8221;", "\"")
            .replace("&#038;", "&")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }
}


// =====================================================================
// ADAPTIVE STREAM SOURCE INTELLIGENCE & LOCAL TURBO STREAMING PROXY
// Detects source origin (Google Drive, Telegram, Direct MP4/MKV, HLS, Embed, Website)
// and tailors the fastest, most reliable streaming transport automatically!
// =====================================================================

enum class MovieStreamOrigin(val labelHe: String, val labelEn: String, val shortTag: String) {
    GOOGLE_DRIVE("Google Drive", "Google Drive", "Drive"),
    CLOUD_STORAGE("אחסון ענן", "Cloud Storage", "Cloud"),
    VIDEO_PLATFORM("פלטפורמת וידאו", "Video Platform", "Video"),
    TELEGRAM("טלגרם", "Telegram", "Telegram"),
    DIRECT_VIDEO("וידאו ישיר", "Direct Video", "MP4/MKV"),
    HLS_ADAPTIVE("הזרמת HLS", "HLS Stream", "HLS"),
    EMBED_PLAYER("נגן Embed", "Embed Player", "Embed"),
    WEBSITE_PAGE("אתר אינטרנט", "Website", "אתר"),
    LOCAL_OFFLINE("קובץ מקומי", "Local File", "אופליין");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

enum class MovieStreamTransport(val labelHe: String, val labelEn: String) {
    TURBO_PROXY_NATIVE("נגן טבעי HD", "Native HD"),
    HLS_PROXY_NATIVE("הזרמת HLS", "HLS Stream"),
    HARDENED_WEBVIEW("נגן ישיר", "Direct Player"),
    HEADLESS_EXTRACTOR("טעינה אוטומטית", "Auto Load"),
    TELEGRAM_EXTERNAL_APP("טלגרם (פתיחה באפליקציה)", "Telegram App Handoff");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

enum class StreamEngineOverride(val labelHe: String, val labelEn: String) {
    AUTO("אוטומטי (חכם)", "Auto (Smart)"),
    FORCE_TURBO_NATIVE("טורבו טבעי", "Turbo Native"),
    FORCE_WEBVIEW("דפדפן נקי", "Clean WebView");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

data class AdaptiveStreamPlan(
    val origin: MovieStreamOrigin,
    val transport: MovieStreamTransport,
    val originalUrl: String,
    val playableUrl: String,
    val fallbackEmbedUrl: String = "",
    val referer: String = "",
    val headers: Map<String, String> = emptyMap(),
    val strategyLabelHe: String = "",
    val strategyLabelEn: String = "",
    val probeLatencyMs: Long = 0L,
    val detectedSubtitles: List<String> = emptyList(),
    val canOpenExternally: Boolean = false,
    val isUnavailable: Boolean = false,
    val unavailableReason: String = ""
) {
    fun summaryBadge(isEn: Boolean): String {
        val strat = if (isEn) strategyLabelEn.ifBlank { transport.labelEn } else strategyLabelHe.ifBlank { transport.labelHe }
        val lat = if (probeLatencyMs in 1L..9_999L) " • ${probeLatencyMs}ms" else ""
        return "${origin.label(isEn)} • $strat$lat"
    }
}

object OmniBeatLocalStreamProxy {
    private data class ProxyEntry(
        val targetUrl: String,
        val headers: Map<String, String>,
        val isHls: Boolean,
        val createdAtMs: Long = System.currentTimeMillis()
    )

    private data class CachedHeadChunk(
        val bytes: ByteArray,
        val totalLength: Long,
        val contentType: String
    )

    private val streamMap = ConcurrentHashMap<String, ProxyEntry>()
    private val headCache = LruCache<String, CachedHeadChunk>(8)
    private val hlsSegmentCache = LruCache<String, ByteArray>(18)
    private val hlsInflight = ConcurrentHashMap<String, Boolean>()
    private val executor = Executors.newCachedThreadPool { r ->
        Thread(r, "OmniStreamProxy").apply { isDaemon = true }
    }
    private val prefetchExecutor = Executors.newFixedThreadPool(4) { r ->
        Thread(r, "OmniHlsPrefetch").apply { isDaemon = true }
    }

    private val proxyHttp: OkHttpClient by lazy {
        val disp = Dispatcher().apply {
            maxRequests = 48
            maxRequestsPerHost = 16
        }
        OkHttpClient.Builder()
            .dispatcher(disp)
            .connectionPool(ConnectionPool(20, 2, TimeUnit.MINUTES))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var boundPort: Int = -1
    private val tokenSeq = AtomicInteger(100)

    private fun ensureStarted(): Int {
        if (boundPort > 0 && serverSocket?.isClosed == false) return boundPort
        synchronized(this) {
            if (boundPort > 0 && serverSocket?.isClosed == false) return boundPort
            val ss = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
            serverSocket = ss
            boundPort = ss.localPort
            val acceptThread = Thread({
                while (!ss.isClosed) {
                    val client = runCatching { ss.accept() }.getOrNull() ?: break
                    executor.execute { handleClient(client) }
                }
            }, "OmniProxyAccept")
            acceptThread.isDaemon = true
            acceptThread.start()
            return boundPort
        }
    }

    fun registerDirectStream(url: String, headers: Map<String, String>): String {
        if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(url)) return ""
        val port = ensureStarted()
        pruneOldStreams()
        val token = OmniBeatSecurityGuard.generateSecureToken("d${tokenSeq.incrementAndGet()}")
        streamMap[token] = ProxyEntry(targetUrl = url, headers = headers, isHls = false)
        val isGoogleCdn = url.contains("drive.usercontent.google.com", true) ||
            url.contains("drive.google.com", true) ||
            url.contains("googlevideo.com", true)
        val smartPrefetch = OmniBeatMoviesStore.currentDisplayPrefs().isSmartPrefetchActive
        if (!isGoogleCdn && !smartPrefetch) {
            prefetchExecutor.execute { warmHeadChunk(token, url, headers) }
        }
        return "http://127.0.0.1:$port/stream/$token"
    }

    fun registerHlsStream(m3u8Url: String, headers: Map<String, String>): String {
        if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(m3u8Url)) return ""
        val port = ensureStarted()
        pruneOldStreams()
        val token = OmniBeatSecurityGuard.generateSecureToken("h${tokenSeq.incrementAndGet()}")
        streamMap[token] = ProxyEntry(targetUrl = m3u8Url, headers = headers, isHls = true)
        return "http://127.0.0.1:$port/hls/$token/index.m3u8"
    }

    fun resolveOriginalUrl(localProxyUrl: String): String {
        val path = runCatching { Uri.parse(localProxyUrl).path.orEmpty() }.getOrDefault("")
        val token = when {
            path.startsWith("/stream/") -> path.removePrefix("/stream/").substringBefore("/")
            path.startsWith("/hls/") -> path.removePrefix("/hls/").substringBefore("/")
            else -> ""
        }
        return if (token.isNotBlank()) streamMap[token]?.targetUrl.orEmpty() else ""
    }

    private fun pruneOldStreams() {
        if (streamMap.size <= 24) return
        val cutoff = System.currentTimeMillis() - 30 * 60 * 1000L
        val it = streamMap.iterator()
        while (it.hasNext()) {
            val item = it.next()
            if (item.value.createdAtMs < cutoff) it.remove()
        }
    }

    private fun warmHeadChunk(token: String, url: String, headers: Map<String, String>) {
        if (headCache.get(token) != null) return
        runCatching {
            val rb = Request.Builder()
                .url(url)
                .header("Range", "bytes=0-1310719")
            applyHeaders(rb, headers, url)
            proxyHttp.newCall(rb.build()).execute().use { resp ->
                if (resp.code == 206) {
                    val cr = resp.header("Content-Range").orEmpty()
                    val totalLen = cr.substringAfter("/", "").trim().toLongOrNull() ?: -1L
                    val ct = resp.header("Content-Type").orEmpty().ifBlank { "video/mp4" }
                    if (totalLen > 0L && !ct.contains("text/html", ignoreCase = true)) {
                        val bytes = resp.body?.bytes() ?: return
                        if (bytes.isNotEmpty() && bytes.size <= 1_400_000) {
                            headCache.put(token, CachedHeadChunk(bytes, totalLen, ct))
                        }
                    }
                }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            runCatching {
                sock.soTimeout = 25_000
                val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.ISO_8859_1))
                val reqLine = reader.readLine() ?: return
                val parts = reqLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val rawPath = parts[1]
                var rangeHeader = ""
                var isBrowserCrossOrigin = false
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Range:", ignoreCase = true)) {
                        rangeHeader = line.substringAfter(":").trim()
                    } else if (line.startsWith("Sec-Fetch-Site:", ignoreCase = true)) {
                        val v = line.substringAfter(":").trim().lowercase()
                        if (v == "cross-site") isBrowserCrossOrigin = true
                    } else if (line.startsWith("Sec-Fetch-Mode:", ignoreCase = true)) {
                        val v = line.substringAfter(":").trim().lowercase()
                        if (v == "cors" || v == "navigate") isBrowserCrossOrigin = true
                    }
                }
                val out = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)
                // Only local MediaPlayer / VideoView (GET/HEAD, never browser cross-site requests) may access the proxy!
                if ((method != "GET" && method != "HEAD") || isBrowserCrossOrigin) {
                    sendSimpleError(out, 403, "Forbidden")
                    out.flush()
                    return
                }
                when {
                    rawPath.startsWith("/stream/") -> {
                        val token = rawPath.removePrefix("/stream/").substringBefore("?").substringBefore("/")
                        val entry = streamMap[token] ?: run {
                            sendSimpleError(out, 404, "Not Found")
                            return
                        }
                        serveDirectStream(out, method, token, entry, rangeHeader)
                    }
                    rawPath.startsWith("/hls/") -> {
                        val after = rawPath.removePrefix("/hls/")
                        val token = after.substringBefore("/")
                        val entry = streamMap[token] ?: run {
                            sendSimpleError(out, 404, "Not Found")
                            return
                        }
                        val encodedTarget = extractQueryParam(rawPath, "u")
                        val playlistUrl = if (encodedTarget.isNotBlank()) decodeB64Url(encodedTarget) else entry.targetUrl
                        if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(playlistUrl) || OmniBeatSecurityGuard.isBlockedTrackerOrAdUrl(playlistUrl)) {
                            OmniBeatSecurityGuard.recordBlocked()
                            sendSimpleError(out, 403, "Blocked")
                            return
                        }
                        serveHlsPlaylist(out, token, entry, playlistUrl)
                    }
                    rawPath.startsWith("/hlsseg/") -> {
                        val token = rawPath.removePrefix("/hlsseg/").substringBefore("?")
                        val entry = streamMap[token] ?: run {
                            sendSimpleError(out, 404, "Not Found")
                            return
                        }
                        val segUrl = decodeB64Url(extractQueryParam(rawPath, "u"))
                        val nextEncoded = extractQueryParam(rawPath, "n")
                        if (segUrl.isBlank() || !OmniBeatSecurityGuard.isSafePublicHttpUrl(segUrl) || OmniBeatSecurityGuard.isBlockedTrackerOrAdUrl(segUrl)) {
                            OmniBeatSecurityGuard.recordBlocked()
                            sendSimpleError(out, 403, "Blocked")
                            return
                        }
                        serveHlsSegment(out, entry, segUrl, nextEncoded)
                    }
                    else -> sendSimpleError(out, 404, "Not Found")
                }
                out.flush()
            }
        }
    }

    private fun serveDirectStream(
        out: OutputStream,
        method: String,
        token: String,
        entry: ProxyEntry,
        rangeHeader: String
    ) {
        val cachedHead = headCache.get(token)
        if (method == "GET" && cachedHead != null && cachedHead.totalLength > 0L && rangeHeader.startsWith("bytes=")) {
            val rng = rangeHeader.removePrefix("bytes=").trim()
            val startStr = rng.substringBefore("-", "").trim()
            val endStr = rng.substringAfter("-", "").trim()
            val startB = startStr.toLongOrNull()
            val endB = endStr.toLongOrNull()
            if (startB != null && endB != null && startB >= 0L && endB < cachedHead.bytes.size.toLong() && endB >= startB) {
                val len = (endB - startB + 1L).toInt()
                val header = buildString {
                    append("HTTP/1.1 206 Partial Content\r\n")
                    append("Content-Type: ").append(cachedHead.contentType).append("\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    append("Content-Length: ").append(len).append("\r\n")
                    append("Content-Range: bytes ").append(startB).append("-").append(endB).append("/").append(cachedHead.totalLength).append("\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(header.toByteArray(Charsets.ISO_8859_1))
                out.write(cachedHead.bytes, startB.toInt(), len)
                return
            }
        }

        val rb = Request.Builder().url(entry.targetUrl)
        if (method == "HEAD") rb.head() else rb.get()
        if (rangeHeader.isNotBlank()) rb.header("Range", rangeHeader)
        applyHeaders(rb, entry.headers, entry.targetUrl)

        proxyHttp.newCall(rb.build()).execute().use { resp ->
            val statusCode = resp.code
            val statusText = resp.message.ifBlank { if (statusCode == 206) "Partial Content" else "OK" }
            val ct = resp.header("Content-Type").orEmpty().ifBlank { "video/mp4" }
            val cl = resp.header("Content-Length")
            val cr = resp.header("Content-Range")
            val ar = resp.header("Accept-Ranges").orEmpty().ifBlank { "bytes" }

            val hdr = buildString {
                append("HTTP/1.1 ").append(statusCode).append(" ").append(statusText).append("\r\n")
                append("Content-Type: ").append(ct).append("\r\n")
                append("Accept-Ranges: ").append(ar).append("\r\n")
                if (!cl.isNullOrBlank()) append("Content-Length: ").append(cl).append("\r\n")
                if (!cr.isNullOrBlank()) append("Content-Range: ").append(cr).append("\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(hdr.toByteArray(Charsets.ISO_8859_1))
            if (method == "HEAD") return

            val body = resp.body ?: return
            val buf = ByteArray(128 * 1024)
            body.byteStream().use { inp ->
                while (true) {
                    val r = inp.read(buf)
                    if (r == -1) break
                    out.write(buf, 0, r)
                }
            }
        }
    }

    private fun serveHlsPlaylist(
        out: OutputStream,
        token: String,
        entry: ProxyEntry,
        playlistUrl: String
    ) {
        val rb = Request.Builder().url(playlistUrl)
        applyHeaders(rb, entry.headers, playlistUrl)
        val rawText = proxyHttp.newCall(rb.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                sendSimpleError(out, resp.code, "Upstream Error")
                return
            }
            resp.body?.string().orEmpty()
        }
        val port = boundPort
        val lines = rawText.lines()
        val isMaster = rawText.contains("#EXT-X-STREAM-INF", ignoreCase = true)

        val segList = mutableListOf<String>()
        if (!isMaster) {
            for (ln in lines) {
                val t = ln.trim()
                if (t.isNotBlank() && !t.startsWith("#")) {
                    segList.add(resolveAbsoluteUrl(t, playlistUrl))
                }
            }
        }

        val rewritten = StringBuilder(rawText.length + 512)
        var segIdx = 0
        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            when {
                trimmed.startsWith("#EXT-X-KEY:", true) || trimmed.startsWith("#EXT-X-MAP:", true) || trimmed.startsWith("#EXT-X-MEDIA:", true) -> {
                    val uriRegex = Regex("""URI=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    val replaced = uriRegex.replace(rawLine) { m ->
                        val abs = resolveAbsoluteUrl(m.groupValues[1], playlistUrl)
                        val isPl = abs.contains(".m3u8", true)
                        val endpoint = if (isPl) "hls/$token/sub.m3u8?u=${encodeB64Url(abs)}" else "hlsseg/$token?u=${encodeB64Url(abs)}"
                        "URI=\"http://127.0.0.1:$port/$endpoint\""
                    }
                    rewritten.append(replaced).append('\n')
                }
                trimmed.isNotBlank() && !trimmed.startsWith("#") -> {
                    val abs = resolveAbsoluteUrl(trimmed, playlistUrl)
                    if (isMaster || abs.contains(".m3u8", true)) {
                        rewritten.append("http://127.0.0.1:$port/hls/$token/variant.m3u8?u=${encodeB64Url(abs)}").append('\n')
                    } else {
                        val prefetchDepth = if (OmniBeatMoviesStore.currentDisplayPrefs().isSmartPrefetchActive) 1 else 3
                        val nextUrls = buildList {
                            for (step in 1..prefetchDepth) {
                                segList.getOrNull(segIdx + step)?.let { add(encodeB64Url(it)) }
                            }
                        }.joinToString(",")
                        segIdx++
                        val nParam = if (nextUrls.isNotBlank()) "&n=$nextUrls" else ""
                        rewritten.append("http://127.0.0.1:$port/hlsseg/$token?u=${encodeB64Url(abs)}$nParam").append('\n')
                    }
                }
                else -> rewritten.append(rawLine).append('\n')
            }
        }

        if (!isMaster && segList.isNotEmpty()) {
            val initDepth = if (OmniBeatMoviesStore.currentDisplayPrefs().isSmartPrefetchActive) 1 else 3
            segList.take(initDepth).forEach { sUrl -> scheduleHlsPrefetch(sUrl, entry.headers) }
        }

        val payload = rewritten.toString().toByteArray(Charsets.UTF_8)
        val hdr = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/vnd.apple.mpegurl\r\n")
            append("Content-Length: ").append(payload.size).append("\r\n")
            append("Cache-Control: no-cache\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(hdr.toByteArray(Charsets.ISO_8859_1))
        out.write(payload)
    }

    private fun serveHlsSegment(
        out: OutputStream,
        entry: ProxyEntry,
        segUrl: String,
        nextEncodedCsv: String
    ) {
        if (nextEncodedCsv.isNotBlank()) {
            nextEncodedCsv.split(",").forEach { b64 ->
                val nu = decodeB64Url(b64)
                if (nu.isNotBlank() && OmniBeatSecurityGuard.isSafePublicHttpUrl(nu) && !OmniBeatSecurityGuard.isBlockedTrackerOrAdUrl(nu)) {
                    scheduleHlsPrefetch(nu, entry.headers)
                }
            }
        }

        val cached = hlsSegmentCache.get(segUrl)
        if (cached != null) {
            writeBinaryResponse(out, cached, guessSegmentMime(segUrl))
            return
        }

        val bytes = fetchSegmentWithRetry(segUrl, entry.headers)
        if (bytes == null) {
            sendSimpleError(out, 502, "Segment Fetch Failed")
            return
        }
        if (bytes.size <= 3_500_000) {
            hlsSegmentCache.put(segUrl, bytes)
        }
        writeBinaryResponse(out, bytes, guessSegmentMime(segUrl))
    }

    private fun scheduleHlsPrefetch(segUrl: String, headers: Map<String, String>) {
        if (hlsSegmentCache.get(segUrl) != null) return
        if (hlsInflight.putIfAbsent(segUrl, true) != null) return
        prefetchExecutor.execute {
            try {
                val bytes = fetchSegmentWithRetry(segUrl, headers, retries = 2)
                if (bytes != null && bytes.size <= 3_500_000) {
                    hlsSegmentCache.put(segUrl, bytes)
                }
            } finally {
                hlsInflight.remove(segUrl)
            }
        }
    }

    private fun fetchSegmentWithRetry(url: String, headers: Map<String, String>, retries: Int = 3): ByteArray? {
        for (attempt in 1..retries) {
            val res = runCatching {
                val rb = Request.Builder().url(url)
                applyHeaders(rb, headers, url)
                proxyHttp.newCall(rb.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    resp.body?.bytes()
                }
            }.getOrNull()
            if (res != null && res.isNotEmpty()) return res
        }
        return null
    }

    private fun writeBinaryResponse(out: OutputStream, bytes: ByteArray, mime: String) {
        val hdr = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: ").append(mime).append("\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(hdr.toByteArray(Charsets.ISO_8859_1))
        out.write(bytes)
    }

    private fun sendSimpleError(out: OutputStream, code: Int, msg: String) {
        val hdr = "HTTP/1.1 $code $msg\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
        out.write(hdr.toByteArray(Charsets.ISO_8859_1))
    }

    private fun applyHeaders(rb: Request.Builder, headers: Map<String, String>, url: String) {
        var hasUa = false
        var hasCookie = false
        headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                rb.header(k, v)
                if (k.equals("User-Agent", true)) hasUa = true
                if (k.equals("Cookie", true)) hasCookie = true
            }
        }
        if (!hasUa) rb.header("User-Agent", DooPlayMoviesRepository.MOBILE_UA)
        if (!hasCookie) {
            runCatching { CookieManager.getInstance().getCookie(url) }
                .getOrNull()?.takeIf { it.isNotBlank() }?.let { rb.header("Cookie", it) }
        }
    }

    private fun guessSegmentMime(url: String): String {
        val low = url.lowercase().substringBefore("?")
        return when {
            low.endsWith(".m4s") || low.endsWith(".mp4") -> "video/mp4"
            low.endsWith(".key") -> "application/octet-stream"
            low.endsWith(".vtt") -> "text/vtt"
            else -> "video/mp2t"
        }
    }

    private fun extractQueryParam(rawPath: String, key: String): String {
        val q = rawPath.substringAfter("?", "")
        if (q.isBlank()) return ""
        return q.split("&")
            .firstOrNull { it.startsWith("$key=") }
            ?.substringAfter("=")
            .orEmpty()
    }

    private fun encodeB64Url(s: String): String =
        Base64.encodeToString(s.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun decodeB64Url(s: String): String = runCatching {
        if (s.isBlank()) "" else String(Base64.decode(s, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8)
    }.getOrDefault("")

    private fun resolveAbsoluteUrl(candidate: String, baseUrl: String): String {
        val c = candidate.trim()
        if (c.startsWith("http://", true) || c.startsWith("https://", true)) return c
        if (c.startsWith("//")) return "https:$c"
        val parsed = runCatching { Uri.parse(baseUrl) }.getOrNull() ?: return c
        val origin = "${parsed.scheme ?: "https"}://${parsed.authority.orEmpty()}"
        if (c.startsWith("/")) return "$origin$c"
        val pathDir = baseUrl.substringBefore("?").substringBeforeLast("/", origin)
        return "$pathDir/$c"
    }
}

object OmniBeatAdaptiveStreamRouter {

    private val routerHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectionPool(ConnectionPool(16, 90, TimeUnit.SECONDS))
            .build()
    }

    private val KNOWN_EMBED_HOST_TOKENS = listOf(
        "vidsrc", "vsrc.su", "vsembed", "pstream.org", "autoembed", "vidfast", "vidlink",
        "vidplus.to", "vidora.su", "vidzee.wtf", "vidnest.fun", "nontongo.win", "hnembed.cc",
        "cloudnestra", "cloudorchestranova", "rivestream", "2embed", "vixsrc",
        "videasy.net", "111movies.com", "vidjoy.pro", "smashystream",
        "multiembed.mov", "moviesapi.to", "vidrock", "cineby", "vidbinge",
        "filemoon", "streamwish", "dood", "voe.sx", "mixdrop", "streamtape", "upstream", "ok.ru"
    )

    private val JS_ONLY_EMBED_HOSTS = listOf(
        "vidsrc", "vsrc.su", "vsembed", "pstream.org", "autoembed", "vidfast", "vidlink",
        "vidplus.to", "vidora.su", "vidzee.wtf", "vidnest.fun", "nontongo.win", "hnembed.cc",
        "cloudnestra", "cloudorchestranova", "rivestream", "2embed", "vixsrc",
        "moviesapi.to", "videasy.net", "111movies.com", "vidjoy.pro", "smashystream",
        "multiembed.mov", "vidrock", "cineby"
    )

    private val DEAD_MEDIA_SIGNATURES = listOf(
        "media not found", "movie not found", "video not found", "not found!",
        "episode not found", "season not found", "this media is unavailable",
        "this content is unavailable", "this movie is not available",
        "this video is unavailable", "we couldn't find this content", "couldn't find this content",
        "could not find this content", "no sources found", "no streams found",
        "no servers found", "no video found", "source not found", "file was deleted",
        "file has been removed", "content not available", "coming soon", "not released yet",
        "dmca", "copyright infringement", "unavailable in your country", "geo-blocked",
        "domain is parked", "account suspended", "404 not found", "error 404", "page not found", "file not found"
    )

    private val preflightHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectionPool(ConnectionPool(12, 60, TimeUnit.SECONDS))
            .build()
    }

    suspend fun isSubframeDeadMedia(url: String, referer: String = ""): String? = withContext(Dispatchers.IO) {
        probeEmbedDeadReason(url, referer, maxHops = 1)
    }

    private fun probeEmbedDeadReason(url: String, referer: String, maxHops: Int = 1): String? {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
        return runCatching {
            val rb = Request.Builder()
                .url(url)
                .header("User-Agent", DooPlayMoviesRepository.MOBILE_UA)
                .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
            if (referer.isNotBlank()) rb.header("Referer", referer)
            runCatching { CookieManager.getInstance().getCookie(url) }
                .getOrNull()?.takeIf { it.isNotBlank() }?.let { rb.header("Cookie", it) }

            preflightHttp.newCall(rb.build()).execute().use { resp ->
                if (resp.code == 404 || resp.code == 410 || resp.code >= 500) {
                    return@use "HTTP ${resp.code}"
                }
                if (!resp.isSuccessful) return@use null
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (!ct.contains("html") && !ct.contains("text/plain") && !ct.contains("json")) return@use null
                val body = resp.body?.string().orEmpty().take(48_000)
                if (body.isBlank()) return@use null
                val strippedText = body
                    .replace(Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("""<style[\s\S]*?</style>""", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("""<[^>]+>"""), " ")
                    .replace(Regex("""\s+"""), " ")
                    .trim()
                    .lowercase()

                // Never falsely mark an active Cloudflare/DDoS-Guard browser verification challenge as dead media!
                if (strippedText.contains("just a moment") ||
                    strippedText.contains("checking your browser") ||
                    strippedText.contains("verify you are human") ||
                    body.contains("cf-turnstile", ignoreCase = true) ||
                    body.contains("challenges.cloudflare.com", ignoreCase = true) ||
                    body.contains("ddos-guard", ignoreCase = true)
                ) {
                    return@use null
                }

                for (sig in DEAD_MEDIA_SIGNATURES) {
                    if (strippedText.contains(sig)) return@use sig.uppercase()
                }

                // Follow 1 inner player iframe hop (e.g. vidsrcme.ru -> cloudnestra.com/rcp/...)
                if (maxHops > 0) {
                    val iframeM = Regex("""<iframe[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(body)
                    val rawInner = iframeM?.groupValues?.getOrNull(1)?.trim().orEmpty()
                    if (rawInner.isNotBlank() && !rawInner.startsWith("about:", true) && !rawInner.startsWith("javascript:", true)) {
                        val absInner = when {
                            rawInner.startsWith("http://", true) || rawInner.startsWith("https://", true) -> rawInner
                            rawInner.startsWith("//") -> "https:$rawInner"
                            rawInner.startsWith("/") -> {
                                val u = Uri.parse(resp.request.url.toString())
                                "${u.scheme ?: "https"}://${u.authority.orEmpty()}$rawInner"
                            }
                            else -> ""
                        }
                        if (absInner.startsWith("http", true) && !absInner.contains("cloudflare", true) && !absInner.contains("challenge", true)) {
                            return@use probeEmbedDeadReason(absInner, resp.request.url.toString(), maxHops = maxHops - 1)
                        }
                    }
                }
                null
            }
        }.getOrNull()
    }

    private val CLOUD_STORAGE_HOSTS = listOf(
        "dropbox.com", "dl.dropboxusercontent.com", "1drv.ms", "onedrive.live.com",
        "pixeldrain.com", "gofile.io", "mediafire.com", "disk.yandex.ru",
        "disk.yandex.com", "yadi.sk", "archive.org"
    )

    private val VIDEO_PLATFORM_HOSTS = listOf(
        "vimeo.com", "player.vimeo.com", "streamable.com", "ok.ru", "odnoklassniki.ru",
        "dailymotion.com", "dai.ly", "rumble.com"
    )

    fun classifyOrigin(
        url: String,
        sourceBaseUrl: String = "",
        isHeadlessHint: Boolean = false
    ): MovieStreamOrigin {
        val clean = url.trim()
        if (clean.isBlank()) return MovieStreamOrigin.WEBSITE_PAGE
        val low = clean.lowercase()
        val pathOnly = low.substringBefore("?").substringBefore("#")

        if (low.startsWith("file://") || low.startsWith("content://") || low.startsWith("/storage/") || low.startsWith("/data/")) {
            return MovieStreamOrigin.LOCAL_OFFLINE
        }
        if (low.contains("drive.google.com") || low.contains("drive.usercontent.google.com") ||
            low.contains("docs.google.com/file") || low.contains("googlevideo.com/videoplayback")
        ) {
            return MovieStreamOrigin.GOOGLE_DRIVE
        }
        if (CLOUD_STORAGE_HOSTS.any { low.contains(it) }) {
            return MovieStreamOrigin.CLOUD_STORAGE
        }
        if (VIDEO_PLATFORM_HOSTS.any { low.contains(it) }) {
            return MovieStreamOrigin.VIDEO_PLATFORM
        }
        if (low.startsWith("tg://") || low.contains("://t.me/") || low.contains("://telegram.me/") ||
            low.contains("://telegram.dog/") || low.contains("telesco.pe") || low.contains("cdn-telegram.org") ||
            low.contains("telegram.org")
        ) {
            return MovieStreamOrigin.TELEGRAM
        }
        if (pathOnly.endsWith(".m3u8") || pathOnly.endsWith(".mpd") || low.contains(".m3u8?") || low.contains("playlist.m3u")) {
            return MovieStreamOrigin.HLS_ADAPTIVE
        }
        if (pathOnly.endsWith(".mp4") || pathOnly.endsWith(".mkv") || pathOnly.endsWith(".webm") ||
            pathOnly.endsWith(".mov") || pathOnly.endsWith(".m4v") || low.contains("mime=video")
        ) {
            return MovieStreamOrigin.DIRECT_VIDEO
        }
        if (isHeadlessHint || (sourceBaseUrl.isNotBlank() && DooPlayMoviesRepository.isSourceWebsiteUrl(clean, sourceBaseUrl))) {
            return MovieStreamOrigin.WEBSITE_PAGE
        }
        if (KNOWN_EMBED_HOST_TOKENS.any { low.contains(it) } ||
            pathOnly.contains("/embed/") || pathOnly.contains("/player/") || pathOnly.contains("/e/")
        ) {
            return MovieStreamOrigin.EMBED_PLAYER
        }
        return MovieStreamOrigin.WEBSITE_PAGE
    }

    fun previewStrategyLabel(origin: MovieStreamOrigin, isEn: Boolean): String = when (origin) {
        MovieStreamOrigin.GOOGLE_DRIVE -> if (isEn) "Direct HD" else "הזרמה ישירה"
        MovieStreamOrigin.CLOUD_STORAGE -> if (isEn) "Cloud Direct HD" else "הזרמת ענן ישירה"
        MovieStreamOrigin.VIDEO_PLATFORM -> if (isEn) "Platform HD" else "הזרמת פלטפורמה HD"
        MovieStreamOrigin.TELEGRAM -> if (isEn) "Direct HD" else "הזרמה ישירה"
        MovieStreamOrigin.DIRECT_VIDEO -> if (isEn) "Native HD" else "נגן טבעי HD"
        MovieStreamOrigin.HLS_ADAPTIVE -> if (isEn) "Fast HLS" else "הזרמת HLS"
        MovieStreamOrigin.EMBED_PLAYER -> if (isEn) "Direct Player" else "נגן ישיר"
        MovieStreamOrigin.WEBSITE_PAGE -> if (isEn) "Universal Extractor" else "חילוץ אוטומטי"
        MovieStreamOrigin.LOCAL_OFFLINE -> if (isEn) "Native Offline Player" else "נגן מקומי ישיר"
    }

    fun extractGoogleDriveFileId(url: String): String {
        val patterns = listOf(
            Regex("""/file/d/([A-Za-z0-9_-]{18,64})""", RegexOption.IGNORE_CASE),
            Regex("""[?&]id=([A-Za-z0-9_-]{18,64})""", RegexOption.IGNORE_CASE),
            Regex("""/d/([A-Za-z0-9_-]{18,64})""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val m = p.find(url)
            if (m != null) return m.groupValues[1]
        }
        return ""
    }

    fun extractGoogleDriveResourceKey(url: String): String {
        return Regex("""[?&]resourcekey=([A-Za-z0-9_-]{4,64})""", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.getOrNull(1).orEmpty()
    }

    suspend fun resolveOptimalPlan(
        rawUrl: String,
        referer: String = "",
        sourceBaseUrl: String = "",
        overrideMode: StreamEngineOverride = StreamEngineOverride.AUTO,
        isHeadlessHint: Boolean = false,
        depth: Int = 0
    ): AdaptiveStreamPlan = withContext(Dispatchers.IO) {
        val cleanUrl = rawUrl.trim()
        val origin = classifyOrigin(cleanUrl, sourceBaseUrl, isHeadlessHint)
        val t0 = System.currentTimeMillis()

        when (origin) {
            MovieStreamOrigin.LOCAL_OFFLINE -> {
                AdaptiveStreamPlan(
                    origin = origin,
                    transport = MovieStreamTransport.TURBO_PROXY_NATIVE,
                    originalUrl = cleanUrl,
                    playableUrl = cleanUrl,
                    strategyLabelHe = "נגן טבעי מקומי",
                    strategyLabelEn = "Native Local Player",
                    probeLatencyMs = 0L
                )
            }

            MovieStreamOrigin.GOOGLE_DRIVE -> resolveGoogleDrivePlan(cleanUrl, referer, overrideMode, t0)

            MovieStreamOrigin.CLOUD_STORAGE -> resolveCloudStoragePlan(cleanUrl, referer, overrideMode, t0)

            MovieStreamOrigin.VIDEO_PLATFORM -> resolveVideoPlatformPlan(cleanUrl, referer, overrideMode, t0)

            MovieStreamOrigin.TELEGRAM -> resolveTelegramPlan(cleanUrl, referer, t0)

            MovieStreamOrigin.DIRECT_VIDEO -> resolveDirectVideoPlan(cleanUrl, referer, overrideMode, t0)

            MovieStreamOrigin.HLS_ADAPTIVE -> resolveHlsPlan(cleanUrl, referer, overrideMode, t0)

            MovieStreamOrigin.EMBED_PLAYER -> resolveEmbedPlan(cleanUrl, referer, overrideMode, t0)

            MovieStreamOrigin.WEBSITE_PAGE -> resolveWebsitePlan(cleanUrl, referer, sourceBaseUrl, overrideMode, isHeadlessHint, depth, t0)
        }
    }

    private fun resolveGoogleDrivePlan(
        url: String,
        referer: String,
        overrideMode: StreamEngineOverride,
        t0: Long
    ): AdaptiveStreamPlan {
        val fileId = extractGoogleDriveFileId(url)
        val resourceKey = extractGoogleDriveResourceKey(url)
        val previewFallback = if (fileId.isNotBlank()) {
            if (resourceKey.isNotBlank()) {
                "https://drive.google.com/file/d/$fileId/preview?resourcekey=${URLEncoder.encode(resourceKey, "UTF-8")}"
            } else {
                "https://drive.google.com/file/d/$fileId/preview"
            }
        } else url

        if (url.contains("googlevideo.com/videoplayback", true) && overrideMode != StreamEngineOverride.FORCE_WEBVIEW) {
            val hdrs = buildHeaders(referer.ifBlank { "https://drive.google.com/" }, url)
            val proxied = OmniBeatLocalStreamProxy.registerDirectStream(url, hdrs)
            return AdaptiveStreamPlan(
                origin = MovieStreamOrigin.GOOGLE_DRIVE,
                transport = MovieStreamTransport.TURBO_PROXY_NATIVE,
                originalUrl = url,
                playableUrl = proxied,
                fallbackEmbedUrl = previewFallback,
                referer = "https://drive.google.com/",
                headers = hdrs,
                strategyLabelHe = "הזרמה ישירה HD",
                strategyLabelEn = "Direct HD",
                probeLatencyMs = System.currentTimeMillis() - t0
            )
        }

        if (fileId.isNotBlank() && overrideMode != StreamEngineOverride.FORCE_WEBVIEW) {
            // Tier 1: Direct original file stream (with session CookieJar + virus-scan form bypass)
            val directResolved = resolveGoogleDriveDirectDownloadUrl(fileId, resourceKey)
            if (directResolved != null) {
                val (directUrl, hdrs) = directResolved
                val proxied = OmniBeatLocalStreamProxy.registerDirectStream(directUrl, hdrs)
                if (proxied.isNotBlank()) {
                    return AdaptiveStreamPlan(
                        origin = MovieStreamOrigin.GOOGLE_DRIVE,
                        transport = MovieStreamTransport.TURBO_PROXY_NATIVE,
                        originalUrl = url,
                        playableUrl = proxied,
                        fallbackEmbedUrl = previewFallback,
                        referer = "https://drive.google.com/",
                        headers = hdrs,
                        strategyLabelHe = "הזרמה ישירה HD",
                        strategyLabelEn = "Direct HD",
                        probeLatencyMs = System.currentTimeMillis() - t0
                    )
                }
            }

            // Tier 2: Google Drive transcoded MP4 stream (works even when direct download quota is exceeded!)
            val transcodedResolved = resolveGoogleDriveVideoInfoStream(fileId, resourceKey)
            if (transcodedResolved != null) {
                val (streamUrl, hdrs, qLabel) = transcodedResolved
                val proxied = OmniBeatLocalStreamProxy.registerDirectStream(streamUrl, hdrs)
                if (proxied.isNotBlank()) {
                    return AdaptiveStreamPlan(
                        origin = MovieStreamOrigin.GOOGLE_DRIVE,
                        transport = MovieStreamTransport.TURBO_PROXY_NATIVE,
                        originalUrl = url,
                        playableUrl = proxied,
                        fallbackEmbedUrl = previewFallback,
                        referer = "https://drive.google.com/",
                        headers = hdrs,
                        strategyLabelHe = "Google Drive $qLabel",
                        strategyLabelEn = "Google Drive $qLabel",
                        probeLatencyMs = System.currentTimeMillis() - t0
                    )
                }
            }
        }

        // Tier 3: Hardened WebView Preview (with 3rd-party cookies enabled for Google Drive)
        return AdaptiveStreamPlan(
            origin = MovieStreamOrigin.GOOGLE_DRIVE,
            transport = MovieStreamTransport.HARDENED_WEBVIEW,
            originalUrl = url,
            playableUrl = previewFallback,
            fallbackEmbedUrl = previewFallback,
            referer = "https://drive.google.com/",
            strategyLabelHe = "Google Drive",
            strategyLabelEn = "Google Drive",
            probeLatencyMs = System.currentTimeMillis() - t0
        )
    }

    private fun extractHtmlHiddenInputValue(html: String, fieldName: String): String {
        val inputTags = Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(html)
        val nameRe = Regex("""\bname=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val valRe = Regex("""\bvalue=["']([^"']*)["']""", RegexOption.IGNORE_CASE)
        for (tag in inputTags) {
            val raw = tag.value
            val nm = nameRe.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (nm.equals(fieldName, ignoreCase = true)) {
                return valRe.find(raw)?.groupValues?.getOrNull(1).orEmpty()
            }
        }
        return ""
    }

    private fun newInMemoryCookieSession(): Pair<OkHttpClient, () -> String> {
        val jarMap = LinkedHashMap<String, Cookie>()
        val jar = object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                synchronized(jarMap) {
                    cookies.forEach { c -> jarMap["${c.domain}|${c.name}"] = c }
                }
            }
            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                val now = System.currentTimeMillis()
                synchronized(jarMap) {
                    return jarMap.values.filter { it.expiresAt >= now && it.matches(url) }
                }
            }
        }
        val client = routerHttp.newBuilder().cookieJar(jar).build()
        val exportHeader: () -> String = {
            synchronized(jarMap) {
                jarMap.values.distinctBy { it.name }.joinToString("; ") { "${it.name}=${it.value}" }
            }
        }
        return client to exportHeader
    }

    private fun readFirstBytes(body: okhttp3.ResponseBody?, maxBytes: Int = 4096): ByteArray {
        val inp = body?.byteStream() ?: return ByteArray(0)
        val buf = ByteArray(maxBytes)
        var total = 0
        runCatching {
            while (total < maxBytes) {
                val r = inp.read(buf, total, maxBytes - total)
                if (r <= 0) break
                total += r
            }
        }
        return if (total == maxBytes) buf else buf.copyOf(total)
    }

    private fun extractDriveDownloadFormAction(html: String): String {
        val formTags = Regex("""<form\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(html)
        val actionRe = Regex("""\baction=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        for (tag in formTags) {
            val raw = tag.value
            if (raw.contains("download", ignoreCase = true)) {
                val act = actionRe.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                if (act.startsWith("http", ignoreCase = true)) return act
            }
        }
        return "https://drive.usercontent.google.com/download"
    }

    private fun buildCleanDriveHeaders(url: String, extraCookie: String = ""): LinkedHashMap<String, String> {
        val map = LinkedHashMap<String, String>()
        map["User-Agent"] = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        map["Accept"] = "*/*"
        map["Accept-Language"] = "he-IL,he;q=0.9,en-US;q=0.8,en;q=0.7"
        map["Referer"] = "https://drive.google.com/"
        val cmCookie = runCatching {
            val c1 = CookieManager.getInstance().getCookie(url).orEmpty()
            val c2 = CookieManager.getInstance().getCookie("https://drive.google.com/").orEmpty()
            listOf(c1, c2, extraCookie).filter { it.isNotBlank() }.distinct().joinToString("; ")
        }.getOrDefault(extraCookie)
        if (cmCookie.isNotBlank()) map["Cookie"] = cmCookie
        return map
    }

    private fun extractAllHiddenFormInputs(html: String): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        val inputTags = Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(html)
        val typeRe = Regex("""\btype=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val nameRe = Regex("""\bname=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val valRe = Regex("""\bvalue=["']([^"']*)["']""", RegexOption.IGNORE_CASE)
        for (tag in inputTags) {
            val raw = tag.value
            val tp = typeRe.find(raw)?.groupValues?.getOrNull(1)?.lowercase().orEmpty()
            if (tp.isNotBlank() && tp != "hidden") continue
            val nm = nameRe.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (nm.isBlank()) continue
            val vl = valRe.find(raw)?.groupValues?.getOrNull(1).orEmpty()
            out[nm] = vl
        }
        return out
    }

    private fun isNativeMp4PlayableBytes(bytes: ByteArray, contentType: String, contentDisp: String): Boolean {
        val ct = contentType.lowercase()
        val disp = contentDisp.lowercase()
        // Android VideoView often renders black screen on MKV/AVI/TS — only send genuine MP4/M4V/WebM to native VideoView!
        if (ct.contains("matroska") || ct.contains("x-msvideo") || disp.contains(".mkv") || disp.contains(".avi")) {
            return false
        }
        if (bytes.size >= 12) {
            if (OmniBeatSecurityGuard.hasDangerousMagicBytes(bytes, bytes.size)) return false
            val box4 = String(bytes, 4, 4, Charsets.ISO_8859_1)
            if (box4 == "ftyp" || box4 == "moov" || box4 == "mdat" || box4 == "wide" || box4 == "free") return true
            if (ct.contains("webm") && bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte()) return true
        }
        return ct == "video/mp4" || ct == "video/webm" || disp.contains(".mp4") || disp.contains(".m4v")
    }

    private fun verifyPlayableDriveStreamUrl(url: String, headers: Map<String, String>): Boolean {
        return runCatching {
            val rb = Request.Builder().url(url).header("Range", "bytes=0-2047")
            headers.forEach { (k, v) -> rb.header(k, v) }
            routerHttp.newCall(rb.build()).execute().use { resp ->
                if (resp.code != 200 && resp.code != 206) return@use false
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (ct.contains("text/html") || ct.contains("json") || ct.contains("text/plain")) return@use false
                val head = readFirstBytes(resp.body, 2048)
                isNativeMp4PlayableBytes(head, ct, resp.header("Content-Disposition").orEmpty())
            }
        }.getOrDefault(false)
    }

    private fun resolveGoogleDriveDirectDownloadUrl(
        fileId: String,
        resourceKey: String = ""
    ): Pair<String, Map<String, String>>? {
        val rkParam = if (resourceKey.isNotBlank()) "&resourcekey=${URLEncoder.encode(resourceKey, "UTF-8")}" else ""
        val candidates = listOf(
            "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t$rkParam",
            "https://drive.google.com/uc?export=download&confirm=t&id=$fileId$rkParam"
        )
        for (cand in candidates) {
            val res = runCatching {
                val (sessionHttp, exportCookies) = newInMemoryCookieSession()
                val baseHdrs = buildCleanDriveHeaders(cand)
                val rb = Request.Builder().url(cand).header("Range", "bytes=0-4095")
                baseHdrs.forEach { (k, v) -> rb.header(k, v) }
                sessionHttp.newCall(rb.build()).execute().use { resp ->
                    val ct = resp.header("Content-Type").orEmpty().lowercase()
                    val disp = resp.header("Content-Disposition").orEmpty().lowercase()
                    val finalUrl = resp.request.url.toString()
                    val supportsRange = resp.code == 206 || resp.header("Accept-Ranges").orEmpty().contains("bytes", true)
                    val looksBinaryVideo = ct.startsWith("video/") || ct.contains("octet-stream") ||
                        (disp.contains("attachment") && !ct.contains("text/html"))
                    if (resp.isSuccessful && supportsRange && looksBinaryVideo) {
                        val headBytes = readFirstBytes(resp.body, 4096)
                        if (isNativeMp4PlayableBytes(headBytes, ct, disp)) {
                            val finalHdrs = buildCleanDriveHeaders(finalUrl, exportCookies())
                            return@use (finalUrl to finalHdrs)
                        }
                    }
                    if (resp.isSuccessful && ct.contains("text/html")) {
                        val html = String(readFirstBytes(resp.body, 80_000), Charsets.UTF_8)
                        val hiddenInputs = extractAllHiddenFormInputs(html)
                        val formAction = extractDriveDownloadFormAction(html)
                        if (hiddenInputs.isNotEmpty()) {
                            hiddenInputs.putIfAbsent("id", fileId)
                            hiddenInputs.putIfAbsent("export", "download")
                            if (hiddenInputs["confirm"].isNullOrBlank()) hiddenInputs["confirm"] = "t"
                            if (resourceKey.isNotBlank()) hiddenInputs.putIfAbsent("resourcekey", resourceKey)
                            val confirmedUrl = buildString {
                                append(formAction).append("?")
                                append(
                                    hiddenInputs.entries.joinToString("&") { (k, v) ->
                                        "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
                                    }
                                )
                            }
                            val vHdrs = buildCleanDriveHeaders(confirmedUrl, exportCookies())
                            val vReq = Request.Builder().url(confirmedUrl).header("Range", "bytes=0-4095").apply {
                                vHdrs.forEach { (k, v) -> header(k, v) }
                            }.build()
                            sessionHttp.newCall(vReq).execute().use { vResp ->
                                val vCt = vResp.header("Content-Type").orEmpty().lowercase()
                                val vDisp = vResp.header("Content-Disposition").orEmpty().lowercase()
                                val vSupportsRange = vResp.code == 206 || vResp.header("Accept-Ranges").orEmpty().contains("bytes", true)
                                val vLooksBin = vCt.startsWith("video/") || vCt.contains("octet-stream") ||
                                    (vDisp.contains("attachment") && !vCt.contains("text/html"))
                                if (vResp.isSuccessful && vSupportsRange && vLooksBin) {
                                    val vBytes = readFirstBytes(vResp.body, 4096)
                                    if (isNativeMp4PlayableBytes(vBytes, vCt, vDisp)) {
                                        val finalTarget = vResp.request.url.toString()
                                        val finalHdrs = buildCleanDriveHeaders(finalTarget, exportCookies())
                                        return@use (finalTarget to finalHdrs)
                                    }
                                }
                            }
                        }
                    }
                    null
                }
            }.getOrNull()
            if (res != null) return res
        }
        return null
    }

    private fun driveQualityRankMap(): Map<String, Pair<Int, String>> {
        return if (OmniBeatMoviesStore.currentDisplayPrefs().isSmartQualityActive) {
            // Crisp mobile 720p first (~55% less mobile data than 1080p while looking sharp on phone screens)
            mapOf("22" to (4 to "720p"), "37" to (3 to "1080p"), "59" to (2 to "480p"), "18" to (1 to "360p"))
        } else {
            mapOf("37" to (4 to "1080p"), "22" to (3 to "720p"), "59" to (2 to "480p"), "18" to (1 to "360p"))
        }
    }

    private fun pickBestDriveMuxedStream(rawStreamMap: String): Pair<String, String>? {
        val qualityRank = driveQualityRankMap()
        var bestUrl = ""
        var bestRank = -1
        var bestLabel = "HD"

        rawStreamMap.split(",").forEach { entry ->
            val pipeIdx = entry.indexOf('|')
            val (itag, streamUrl) = if (pipeIdx > 0) {
                entry.substring(0, pipeIdx).trim() to entry.substring(pipeIdx + 1).trim()
            } else {
                val sub = entry.split("&").associate { p ->
                    p.substringBefore("=") to runCatching { java.net.URLDecoder.decode(p.substringAfter("=", ""), "UTF-8") }.getOrDefault("")
                }
                sub["itag"].orEmpty() to sub["url"].orEmpty()
            }
            if (streamUrl.startsWith("http", true)) {
                val rankPair = qualityRank[itag]
                if (rankPair != null && rankPair.first > bestRank) {
                    bestRank = rankPair.first
                    bestUrl = streamUrl
                    bestLabel = rankPair.second
                }
            }
        }
        return if (bestUrl.isNotBlank()) (bestUrl to bestLabel) else null
    }

    private fun resolveGoogleDriveVideoInfoStream(
        fileId: String,
        resourceKey: String = ""
    ): Triple<String, Map<String, String>, String>? {
        val rkParam = if (resourceKey.isNotBlank()) "&resourcekey=${URLEncoder.encode(resourceKey, "UTF-8")}" else ""
        val previewUrl = if (resourceKey.isNotBlank()) {
            "https://drive.google.com/file/d/$fileId/preview?resourcekey=${URLEncoder.encode(resourceKey, "UTF-8")}"
        } else {
            "https://drive.google.com/file/d/$fileId/preview"
        }

        // Strategy A: Parse Drive /preview HTML directly for embedded fmt_stream_map / googlevideo muxed URLs + DRIVE_STREAM cookie
        runCatching {
            val (sessionHttp, exportCookies) = newInMemoryCookieSession()
            val hdrs = buildCleanDriveHeaders(previewUrl)
            val req = Request.Builder().url(previewUrl).apply {
                hdrs.forEach { (k, v) -> header(k, v) }
            }.build()
            sessionHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val rawHtml = resp.body?.string().orEmpty()
                if (rawHtml.isBlank()) return@use null
                val unescaped = rawHtml
                    .replace("\\u003d", "=")
                    .replace("\\u0026", "&")
                    .replace("\\u0025", "%")
                    .replace("\\/", "/")
                val fmtMatch = Regex("""["']fmt_stream_map["']\s*[,:]\s*["']([^"']{30,})["']""").find(unescaped)
                var bestPair = fmtMatch?.groupValues?.getOrNull(1)?.let { pickBestDriveMuxedStream(it) }
                if (bestPair == null) {
                    val gvRe = Regex("""https://[a-zA-Z0-9._-]*googlevideo\.com/videoplayback\?[^"'\s\\<>]+""")
                    val qualityRank = driveQualityRankMap()
                    var topUrl = ""
                    var topRank = -1
                    var topLbl = "HD"
                    for (m in gvRe.findAll(unescaped)) {
                        val u = m.value
                        if (u.contains("mime=audio", true) || u.contains("mime%3daudio", true)) continue
                        val itag = Regex("""[?&]itag=(\d+)""").find(u)?.groupValues?.getOrNull(1).orEmpty()
                        val rp = qualityRank[itag] ?: continue
                        if (rp.first > topRank) {
                            topRank = rp.first
                            topUrl = u
                            topLbl = rp.second
                        }
                    }
                    if (topUrl.isNotBlank()) bestPair = topUrl to topLbl
                }
                if (bestPair != null) {
                    val cookies = exportCookies()
                    val streamHdrs = buildCleanDriveHeaders(bestPair.first, cookies)
                    if (verifyPlayableDriveStreamUrl(bestPair.first, streamHdrs)) {
                        return@use Triple(bestPair.first, streamHdrs as Map<String, String>, bestPair.second)
                    }
                }
                null
            }
        }.getOrNull()?.let { return it }

        // Strategy B: Legacy get_video_info endpoints
        val endpoints = listOf(
            "https://drive.google.com/get_video_info?docid=$fileId$rkParam",
            "https://docs.google.com/get_video_info?docid=$fileId$rkParam"
        )
        for (ep in endpoints) {
            val found = runCatching {
                val (sessionHttp, exportCookies) = newInMemoryCookieSession()
                val hdrs = buildCleanDriveHeaders(ep)
                val req = Request.Builder().url(ep).apply {
                    hdrs.forEach { (k, v) -> header(k, v) }
                }.build()
                sessionHttp.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string().orEmpty()
                    if (body.isBlank() || !body.contains("status=ok", ignoreCase = true)) return@use null
                    val params = body.split("&").associate { pair ->
                        val k = pair.substringBefore("=")
                        val v = runCatching { java.net.URLDecoder.decode(pair.substringAfter("=", ""), "UTF-8") }.getOrDefault("")
                        k to v
                    }
                    val streamMap = params["fmt_stream_map"].orEmpty()
                        .ifBlank { params["url_encoded_fmt_stream_map"].orEmpty() }
                    if (streamMap.isBlank()) return@use null
                    val bestPair = pickBestDriveMuxedStream(streamMap) ?: return@use null
                    val streamHdrs = buildCleanDriveHeaders(bestPair.first, exportCookies())
                    if (!verifyPlayableDriveStreamUrl(bestPair.first, streamHdrs)) return@use null
                    Triple(bestPair.first, streamHdrs as Map<String, String>, bestPair.second)
                }
            }.getOrNull()
            if (found != null) return found
        }
        return null
    }

    private fun resolveCloudStoragePlan(
        url: String,
        referer: String,
        overrideMode: StreamEngineOverride,
        t0: Long
    ): AdaptiveStreamPlan {
        val low = url.lowercase()
        val hostLabel = runCatching { Uri.parse(url).host.orEmpty().removePrefix("www.") }.getOrDefault("Cloud")

        fun nativeCloudPlan(directUrl: String, hdrs: Map<String, String>, labelHe: String, labelEn: String): AdaptiveStreamPlan {
            val proxied = OmniBeatLocalStreamProxy.registerDirectStream(directUrl, hdrs)
            return if (proxied.isNotBlank()) {
                AdaptiveStreamPlan(
                    origin = MovieStreamOrigin.CLOUD_STORAGE,
                    transport = MovieStreamTransport.TURBO_PROXY_NATIVE,
                    originalUrl = url,
                    playableUrl = proxied,
                    fallbackEmbedUrl = url,
                    referer = hdrs["Referer"] ?: url,
                    headers = hdrs,
                    strategyLabelHe = labelHe,
                    strategyLabelEn = labelEn,
                    probeLatencyMs = System.currentTimeMillis() - t0
                )
            } else {
                AdaptiveStreamPlan(
                    origin = MovieStreamOrigin.CLOUD_STORAGE,
                    transport = MovieStreamTransport.HARDENED_WEBVIEW,
                    originalUrl = url,
                    playableUrl = url,
                    fallbackEmbedUrl = url,
                    referer = referer,
                    strategyLabelHe = hostLabel,
                    strategyLabelEn = hostLabel,
                    probeLatencyMs = System.currentTimeMillis() - t0
                )
            }
        }

        if (overrideMode != StreamEngineOverride.FORCE_WEBVIEW) {
            // 1. Dropbox -> raw=1 / dl=1 direct stream
            if (low.contains("dropbox.com") || low.contains("dl.dropboxusercontent.com")) {
                val direct = when {
                    low.contains("dl.dropboxusercontent.com") -> url
                    url.contains("dl=0", true) -> url.replace("dl=0", "raw=1", true)
                    url.contains("dl=1", true) -> url.replace("dl=1", "raw=1", true)
                    url.contains("?") -> "$url&raw=1"
                    else -> "$url?raw=1"
                }
                val hdrs = buildHeaders("https://www.dropbox.com/", direct)
                return nativeCloudPlan(direct, hdrs, "Dropbox ישיר HD", "Dropbox Direct HD")
            }

            // 2. Pixeldrain -> /api/file/{id}
            if (low.contains("pixeldrain.com")) {
                val idM = Regex("""pixeldrain\.com/(?:u|api/file)/([A-Za-z0-9_-]{4,24})""", RegexOption.IGNORE_CASE).find(url)
                val fileId = idM?.groupValues?.getOrNull(1).orEmpty()
                if (fileId.isNotBlank()) {
                    val apiUrl = "https://pixeldrain.com/api/file/$fileId"
                    val hdrs = buildHeaders("https://pixeldrain.com/", apiUrl)
                    return nativeCloudPlan(apiUrl, hdrs, "Pixeldrain ישיר HD", "Pixeldrain Direct HD")
                }
            }

            // 3. OneDrive / 1drv.ms -> official Microsoft OneDrive Shares API direct stream
            if (low.contains("1drv.ms") || low.contains("onedrive.live.com")) {
                val shareApiUrl = runCatching {
                    val b64 = Base64.encodeToString(url.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
                    "https://api.onedrive.com/v1.0/shares/u!$b64/root/content"
                }.getOrDefault("")
                if (shareApiUrl.isNotBlank()) {
                    val ct = probeContentType(shareApiUrl, "https://onedrive.live.com/")
                    if (ct.startsWith("video/") || ct.contains("octet-stream") || ct.contains("matroska")) {
                        val hdrs = buildHeaders("https://onedrive.live.com/", shareApiUrl)
                        return nativeCloudPlan(shareApiUrl, hdrs, "OneDrive ישיר HD", "OneDrive Direct HD")
                    }
                }
            }

            // 4. GoFile -> Guest Account Token + Contents API
            if (low.contains("gofile.io/d/")) {
                val contentId = Regex("""gofile\.io/d/([A-Za-z0-9_-]{4,24})""", RegexOption.IGNORE_CASE)
                    .find(url)?.groupValues?.getOrNull(1).orEmpty()
                if (contentId.isNotBlank()) {
                    val resolved = resolveGoFileDirectStream(contentId)
                    if (resolved != null) {
                        return nativeCloudPlan(resolved.first, resolved.second, "GoFile ישיר HD", "GoFile Direct HD")
                    }
                }
            }

            // 5. MediaFire -> Direct download link extraction
            if (low.contains("mediafire.com")) {
                val direct = runCatching {
                    val req = Request.Builder().url(url).apply {
                        buildHeaders("https://www.mediafire.com/", url).forEach { (k, v) -> header(k, v) }
                    }.build()
                    routerHttp.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use ""
                        val html = resp.body?.string().orEmpty().take(120_000)
                        Regex("""href=["'](https?://download\d+\.mediafire\.com/[^"']+)["']""", RegexOption.IGNORE_CASE)
                            .find(html)?.groupValues?.getOrNull(1).orEmpty()
                    }
                }.getOrDefault("")
                if (direct.startsWith("http", true)) {
                    val hdrs = buildHeaders(url, direct)
                    return nativeCloudPlan(direct, hdrs, "MediaFire ישיר HD", "MediaFire Direct HD")
                }
            }

            // 6. Yandex Disk -> Public API direct href
            if (low.contains("disk.yandex.") || low.contains("yadi.sk")) {
                val direct = runCatching {
                    val ep = "https://cloud-api.yandex.net/v1/disk/public/resources/download?public_key=${URLEncoder.encode(url, "UTF-8")}"
                    val req = Request.Builder().url(ep).header("User-Agent", DooPlayMoviesRepository.MOBILE_UA).build()
                    routerHttp.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use ""
                        JSONObject(resp.body?.string().orEmpty()).optString("href").trim()
                    }
                }.getOrDefault("")
                if (direct.startsWith("http", true)) {
                    val hdrs = buildHeaders("https://disk.yandex.com/", direct)
                    return nativeCloudPlan(direct, hdrs, "Yandex Disk HD", "Yandex Disk HD")
                }
            }

            // 7. Internet Archive -> Metadata API -> Highest-quality MP4/MKV/WebM
            if (low.contains("archive.org/details/") || low.contains("archive.org/embed/")) {
                val itemId = Regex("""archive\.org/(?:details|embed)/([^/?#]+)""", RegexOption.IGNORE_CASE)
                    .find(url)?.groupValues?.getOrNull(1).orEmpty()
                if (itemId.isNotBlank()) {
                    val direct = resolveArchiveOrgDirectVideo(itemId)
                    if (direct.isNotBlank()) {
                        val hdrs = buildHeaders("https://archive.org/", direct)
                        return nativeCloudPlan(direct, hdrs, "Archive.org HD", "Archive.org HD")
                    }
                }
            }
        }

        return AdaptiveStreamPlan(
            origin = MovieStreamOrigin.CLOUD_STORAGE,
            transport = MovieStreamTransport.HARDENED_WEBVIEW,
            originalUrl = url,
            playableUrl = url,
            fallbackEmbedUrl = url,
            referer = referer,
            strategyLabelHe = hostLabel,
            strategyLabelEn = hostLabel,
            probeLatencyMs = System.currentTimeMillis() - t0
        )
    }

    private fun resolveGoFileDirectStream(contentId: String): Pair<String, Map<String, String>>? {
        return runCatching {
            val accReq = Request.Builder()
                .url("https://api.gofile.io/accounts")
                .post("{}".toRequestBody("application/json".toMediaType()))
                .header("User-Agent", DooPlayMoviesRepository.MOBILE_UA)
                .build()
            val token = routerHttp.newCall(accReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                JSONObject(resp.body?.string().orEmpty()).optJSONObject("data")?.optString("token").orEmpty()
            }
            if (token.isBlank()) return@runCatching null

            val listReq = Request.Builder()
                .url("https://api.gofile.io/contents/$contentId?wt=4fd6sg89d7s6")
                .header("Authorization", "Bearer $token")
                .header("User-Agent", DooPlayMoviesRepository.MOBILE_UA)
                .build()
            routerHttp.newCall(listReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val children = JSONObject(resp.body?.string().orEmpty())
                    .optJSONObject("data")
                    ?.optJSONObject("children") ?: return@use null
                var bestLink = ""
                var bestSize = -1L
                val keys = children.keys()
                while (keys.hasNext()) {
                    val obj = children.optJSONObject(keys.next()) ?: continue
                    val nameLow = obj.optString("name").lowercase()
                    val link = obj.optString("link").trim()
                    val size = obj.optLong("size", 0L)
                    val isVideo = nameLow.endsWith(".mp4") || nameLow.endsWith(".mkv") || nameLow.endsWith(".webm") || nameLow.endsWith(".mov") ||
                        obj.optString("mimetype").startsWith("video/", true)
                    if (isVideo && link.startsWith("http", true) && size >= bestSize) {
                        bestSize = size
                        bestLink = link
                    }
                }
                if (bestLink.isBlank()) return@use null
                val hdrs = LinkedHashMap(buildHeaders("https://gofile.io/", bestLink))
                hdrs["Cookie"] = "accountToken=$token"
                bestLink to (hdrs as Map<String, String>)
            }
        }.getOrNull()
    }

    private fun resolveArchiveOrgDirectVideo(itemId: String): String {
        return runCatching {
            val req = Request.Builder()
                .url("https://archive.org/metadata/$itemId")
                .header("User-Agent", DooPlayMoviesRepository.MOBILE_UA)
                .build()
            routerHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                val files = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files") ?: return@use ""
                var bestName = ""
                var bestSize = -1L
                for (i in 0 until files.length()) {
                    val f = files.optJSONObject(i) ?: continue
                    val name = f.optString("name").trim()
                    val low = name.lowercase()
                    val isVid = low.endsWith(".mp4") || low.endsWith(".mkv") || low.endsWith(".webm")
                    if (!isVid || low.contains(".ia.mp4")) continue
                    val sz = f.optString("size").toLongOrNull() ?: f.optLong("size", 0L)
                    if (sz > bestSize) {
                        bestSize = sz
                        bestName = name
                    }
                }
                if (bestName.isBlank()) return@use ""
                val encodedPath = bestName.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
                "https://archive.org/download/$itemId/$encodedPath"
            }
        }.getOrDefault("")
    }

    private fun resolveVideoPlatformPlan(
        url: String,
        referer: String,
        overrideMode: StreamEngineOverride,
        t0: Long
    ): AdaptiveStreamPlan {
        val low = url.lowercase()
        val hostLabel = runCatching { Uri.parse(url).host.orEmpty().removePrefix("www.") }.getOrDefault("Video")
        var fallbackEmbed = url

        if (overrideMode != StreamEngineOverride.FORCE_WEBVIEW) {
            // 1. Vimeo -> player config JSON (progressive MP4 or HLS)
            if (low.contains("vimeo.com")) {
                val vidId = Regex("""vimeo\.com/(?:video/|channels/[^/]+/|groups/[^/]+/videos/)?(\d{6,12})""", RegexOption.IGNORE_CASE)
                    .find(url)?.groupValues?.getOrNull(1).orEmpty()
                if (vidId.isNotBlank()) {
                    fallbackEmbed = "https://player.vimeo.com/video/$vidId"
                    val vimeoRes = runCatching {
                        val cfgReq = Request.Builder()
                            .url("https://player.vimeo.com/video/$vidId/config")
                            .header("User-Agent", DooPlayMoviesRepository.MOBILE_UA)
                            .header("Referer", "https://vimeo.com/")
                            .build()
                        routerHttp.newCall(cfgReq).execute().use { resp ->
                            if (!resp.isSuccessful) return@use null
                            val files = JSONObject(resp.body?.string().orEmpty())
                                .optJSONObject("request")
                                ?.optJSONObject("files") ?: return@use null
                            val prog = files.optJSONArray("progressive")
                            var bestMp4 = ""
                            var bestW = -1
                            if (prog != null) {
                                for (i in 0 until prog.length()) {
                                    val o = prog.optJSONObject(i) ?: continue
                                    val u = o.optString("url").trim()
                                    val w = o.optInt("width", 0)
                                    if (u.startsWith("http", true) && w > bestW) {
                                        bestW = w
                                        bestMp4 = u
                                    }
                                }
                            }
                            if (bestMp4.isNotBlank()) return@use (bestMp4 to false)
                            val hlsCdns = files.optJSONObject("hls")?.optJSONObject("cdns")
                            if (hlsCdns != null && hlsCdns.keys().hasNext()) {
                                val firstCdn = hlsCdns.optJSONObject(hlsCdns.keys().next())
                                val hlsUrl = firstCdn?.optString("url").orEmpty()
                                if (hlsUrl.startsWith("http", true)) return@use (hlsUrl to true)
                            }
                            null
                        }
                    }.getOrNull()
                    if (vimeoRes != null) {
                        val hdrs = buildHeaders("https://vimeo.com/", vimeoRes.first)
                        val proxied = if (vimeoRes.second) {
                            OmniBeatLocalStreamProxy.registerHlsStream(vimeoRes.first, hdrs)
                        } else {
                            OmniBeatLocalStreamProxy.registerDirectStream(vimeoRes.first, hdrs)
                        }
                        if (proxied.isNotBlank()) {
                            return AdaptiveStreamPlan(
                                origin = MovieStreamOrigin.VIDEO_PLATFORM,
                                transport = if (vimeoRes.second) MovieStreamTransport.HLS_PROXY_NATIVE else MovieStreamTransport.TURBO_PROXY_NATIVE,
                                originalUrl = url,
                                playableUrl = proxied,
                                fallbackEmbedUrl = fallbackEmbed,
                                referer = "https://vimeo.com/",
                                headers = hdrs,
                                strategyLabelHe = "Vimeo ישיר HD",
                                strategyLabelEn = "Vimeo Direct HD",
                                probeLatencyMs = System.currentTimeMillis() - t0
                            )
                        }
                    }
                }
            }

            // 2. Streamable -> public JSON API
            if (low.contains("streamable.com")) {
                val code = Regex("""streamable\.com/(?:e/|o/)?([A-Za-z0-9]{4,16})""", RegexOption.IGNORE_CASE)
                    .find(url)?.groupValues?.getOrNull(1).orEmpty()
                if (code.isNotBlank()) {
                    fallbackEmbed = "https://streamable.com/e/$code"
                    val mp4 = runCatching {
                        val req = Request.Builder().url("https://api.streamable.com/videos/$code")
                            .header("User-Agent", DooPlayMoviesRepository.MOBILE_UA).build()
                        routerHttp.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use ""
                            val files = JSONObject(resp.body?.string().orEmpty()).optJSONObject("files")
                            val raw = files?.optJSONObject("mp4")?.optString("url").orEmpty()
                                .ifBlank { files?.optJSONObject("mp4-mobile")?.optString("url").orEmpty() }
                            if (raw.startsWith("//")) "https:$raw" else raw
                        }
                    }.getOrDefault("")
                    if (mp4.startsWith("http", true)) {
                        val hdrs = buildHeaders("https://streamable.com/", mp4)
                        val proxied = OmniBeatLocalStreamProxy.registerDirectStream(mp4, hdrs)
                        if (proxied.isNotBlank()) {
                            return AdaptiveStreamPlan(
                                origin = MovieStreamOrigin.VIDEO_PLATFORM,
                                transport = MovieStreamTransport.TURBO_PROXY_NATIVE,
                                originalUrl = url,
                                playableUrl = proxied,
                                fallbackEmbedUrl = fallbackEmbed,
                                referer = "https://streamable.com/",
                                headers = hdrs,
                                strategyLabelHe = "Streamable HD",
                                strategyLabelEn = "Streamable HD",
                                probeLatencyMs = System.currentTimeMillis() - t0
                            )
                        }
                    }
                }
            }

            // 3. OK.ru -> data-options HLS/MP4 extraction + clean videoembed fallback
            if (low.contains("ok.ru") || low.contains("odnoklassniki.ru")) {
                val vidId = Regex("""(?:video|videoembed)/(\d{6,16})""", RegexOption.IGNORE_CASE)
                    .find(url)?.groupValues?.getOrNull(1).orEmpty()
                if (vidId.isNotBlank()) {
                    fallbackEmbed = "https://ok.ru/videoembed/$vidId"
                    val okStream = runCatching {
                        val req = Request.Builder().url(fallbackEmbed).apply {
                            buildHeaders("https://ok.ru/", fallbackEmbed).forEach { (k, v) -> header(k, v) }
                        }.build()
                        routerHttp.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use null
                            val html = resp.body?.string().orEmpty()
                            val optRaw = Regex("""data-options=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                                .find(html)?.groupValues?.getOrNull(1).orEmpty()
                                .replace("&quot;", "\"").replace("&amp;", "&")
                            if (optRaw.isBlank()) return@use null
                            val metaStr = JSONObject(optRaw).optJSONObject("flashvars")?.optString("metadata").orEmpty()
                            if (metaStr.isBlank()) return@use null
                            val meta = JSONObject(metaStr)
                            val hls = meta.optString("hlsManifestUrl").trim()
                            if (hls.startsWith("http", true)) return@use (hls to true)
                            val vids = meta.optJSONArray("videos")
                            var bestMp4 = ""
                            if (vids != null && vids.length() > 0) {
                                bestMp4 = vids.optJSONObject(vids.length() - 1)?.optString("url").orEmpty()
                            }
                            if (bestMp4.startsWith("http", true)) bestMp4 to false else null
                        }
                    }.getOrNull()
                    if (okStream != null) {
                        val hdrs = buildHeaders("https://ok.ru/", okStream.first)
                        val proxied = if (okStream.second) {
                            OmniBeatLocalStreamProxy.registerHlsStream(okStream.first, hdrs)
                        } else {
                            OmniBeatLocalStreamProxy.registerDirectStream(okStream.first, hdrs)
                        }
                        if (proxied.isNotBlank()) {
                            return AdaptiveStreamPlan(
                                origin = MovieStreamOrigin.VIDEO_PLATFORM,
                                transport = if (okStream.second) MovieStreamTransport.HLS_PROXY_NATIVE else MovieStreamTransport.TURBO_PROXY_NATIVE,
                                originalUrl = url,
                                playableUrl = proxied,
                                fallbackEmbedUrl = fallbackEmbed,
                                referer = "https://ok.ru/",
                                headers = hdrs,
                                strategyLabelHe = "OK.ru HD",
                                strategyLabelEn = "OK.ru HD",
                                probeLatencyMs = System.currentTimeMillis() - t0
                            )
                        }
                    }
                }
            }

            // 4. Dailymotion -> metadata HLS manifest
            if (low.contains("dailymotion.com") || low.contains("dai.ly")) {
                val vidId = Regex("""(?:dailymotion\.com/(?:video|embed/video)/|dai\.ly/)([A-Za-z0-9]{5,14})""", RegexOption.IGNORE_CASE)
                    .find(url)?.groupValues?.getOrNull(1).orEmpty()
                if (vidId.isNotBlank()) {
                    fallbackEmbed = "https://www.dailymotion.com/embed/video/$vidId"
                    val hls = runCatching {
                        val req = Request.Builder()
                            .url("https://www.dailymotion.com/player/metadata/video/$vidId")
                            .header("User-Agent", DooPlayMoviesRepository.MOBILE_UA)
                            .build()
                        routerHttp.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use ""
                            val quals = JSONObject(resp.body?.string().orEmpty()).optJSONObject("qualities")
                            quals?.optJSONArray("auto")?.optJSONObject(0)?.optString("url").orEmpty()
                        }
                    }.getOrDefault("")
                    if (hls.startsWith("http", true)) {
                        val hdrs = buildHeaders("https://www.dailymotion.com/", hls)
                        val proxied = OmniBeatLocalStreamProxy.registerHlsStream(hls, hdrs)
                        if (proxied.isNotBlank()) {
                            return AdaptiveStreamPlan(
                                origin = MovieStreamOrigin.VIDEO_PLATFORM,
                                transport = MovieStreamTransport.HLS_PROXY_NATIVE,
                                originalUrl = url,
                                playableUrl = proxied,
                                fallbackEmbedUrl = fallbackEmbed,
                                referer = "https://www.dailymotion.com/",
                                headers = hdrs,
                                strategyLabelHe = "Dailymotion HLS",
                                strategyLabelEn = "Dailymotion HLS",
                                probeLatencyMs = System.currentTimeMillis() - t0
                            )
                        }
                    }
                }
            }

            // 5. Rumble -> embedJS/u3 MP4/HLS API
            if (low.contains("rumble.com")) {
                val rumbleStream = runCatching {
                    val pageReq = Request.Builder().url(url).apply {
                        buildHeaders("https://rumble.com/", url).forEach { (k, v) -> header(k, v) }
                    }.build()
                    val embedId = routerHttp.newCall(pageReq).execute().use { resp ->
                        if (!resp.isSuccessful) return@use ""
                        val html = resp.body?.string().orEmpty()
                        Regex("""rumble\.com/embed/([a-z0-9]+)/""", RegexOption.IGNORE_CASE)
                            .find(html)?.groupValues?.getOrNull(1).orEmpty()
                    }
                    if (embedId.isBlank()) return@runCatching null
                    fallbackEmbed = "https://rumble.com/embed/$embedId/"
                    val apiReq = Request.Builder()
                        .url("https://rumble.com/embedJS/u3/?request=video&ver=2&v=$embedId")
                        .header("User-Agent", DooPlayMoviesRepository.MOBILE_UA)
                        .build()
                    routerHttp.newCall(apiReq).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val ua = JSONObject(resp.body?.string().orEmpty()).optJSONObject("ua") ?: return@use null
                        val mp4Obj = ua.optJSONObject("mp4")
                        var bestUrl = ""
                        var bestQ = -1
                        if (mp4Obj != null) {
                            val keys = mp4Obj.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val q = k.toIntOrNull() ?: 0
                                val u = mp4Obj.optJSONObject(k)?.optString("url").orEmpty()
                                if (u.startsWith("http", true) && q >= bestQ) {
                                    bestQ = q
                                    bestUrl = u
                                }
                            }
                        }
                        if (bestUrl.isNotBlank()) return@use (bestUrl to false)
                        val hlsUrl = ua.optJSONObject("hls")?.optJSONObject("auto")?.optString("url").orEmpty()
                        if (hlsUrl.startsWith("http", true)) hlsUrl to true else null
                    }
                }.getOrNull()
                if (rumbleStream != null) {
                    val hdrs = buildHeaders("https://rumble.com/", rumbleStream.first)
                    val proxied = if (rumbleStream.second) {
                        OmniBeatLocalStreamProxy.registerHlsStream(rumbleStream.first, hdrs)
                    } else {
                        OmniBeatLocalStreamProxy.registerDirectStream(rumbleStream.first, hdrs)
                    }
                    if (proxied.isNotBlank()) {
                        return AdaptiveStreamPlan(
                            origin = MovieStreamOrigin.VIDEO_PLATFORM,
                            transport = if (rumbleStream.second) MovieStreamTransport.HLS_PROXY_NATIVE else MovieStreamTransport.TURBO_PROXY_NATIVE,
                            originalUrl = url,
                            playableUrl = proxied,
                            fallbackEmbedUrl = fallbackEmbed,
                            referer = "https://rumble.com/",
                            headers = hdrs,
                            strategyLabelHe = "Rumble HD",
                            strategyLabelEn = "Rumble HD",
                            probeLatencyMs = System.currentTimeMillis() - t0
                        )
                    }
                }
            }
        }

        return AdaptiveStreamPlan(
            origin = MovieStreamOrigin.VIDEO_PLATFORM,
            transport = MovieStreamTransport.HARDENED_WEBVIEW,
            originalUrl = url,
            playableUrl = fallbackEmbed,
            fallbackEmbedUrl = fallbackEmbed,
            referer = referer,
            strategyLabelHe = hostLabel,
            strategyLabelEn = hostLabel,
            probeLatencyMs = System.currentTimeMillis() - t0
        )
    }

    private fun resolveTelegramPlan(
        url: String,
        referer: String,
        t0: Long
    ): AdaptiveStreamPlan {
        val low = url.lowercase()

        if (low.contains("telesco.pe") || low.contains("cdn-telegram.org")) {
            val hdrs = buildHeaders("https://t.me/", url)
            val proxied = OmniBeatLocalStreamProxy.registerDirectStream(url, hdrs)
            return AdaptiveStreamPlan(
                origin = MovieStreamOrigin.TELEGRAM,
                transport = MovieStreamTransport.TURBO_PROXY_NATIVE,
                originalUrl = url,
                playableUrl = proxied,
                referer = "https://t.me/",
                headers = hdrs,
                strategyLabelHe = "הזרמה ישירה HD",
                strategyLabelEn = "Direct HD",
                probeLatencyMs = System.currentTimeMillis() - t0,
                canOpenExternally = true
            )
        }

        val postM = Regex("""https?://(?:t\.me|telegram\.me|telegram\.dog)/(?:s/)?([A-Za-z0-9_]{3,64})/(\d{1,12})""", RegexOption.IGNORE_CASE).find(url)
        if (postM != null && !postM.groupValues[1].equals("c", ignoreCase = true)) {
            val channel = postM.groupValues[1]
            val postId = postM.groupValues[2]
            val embedPageUrl = "https://t.me/$channel/$postId?embed=1&mode=tme"
            val previewPages = listOf(embedPageUrl, "https://t.me/s/$channel/$postId")
            var extractedVideoUrl = ""
            for (pageU in previewPages) {
                extractedVideoUrl = runCatching {
                    val req = Request.Builder()
                        .url(pageU)
                        .header("User-Agent", DooPlayMoviesRepository.MOBILE_UA)
                        .header("Referer", "https://t.me/")
                        .header("Accept-Language", "en-US,en;q=0.9,he;q=0.8")
                        .build()
                    routerHttp.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use ""
                        val html = resp.body?.string().orEmpty()
                        val vMatch = Regex("""<video[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(html)
                            ?: Regex("""<source[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(html)
                            ?: Regex("""https?://[^\s"'<>]+(?:telesco\.pe|cdn-telegram\.org)[^\s"'<>]+\.mp4(?:\?[^\s"'<>]*)?""", RegexOption.IGNORE_CASE).find(html)
                        vMatch?.groupValues?.getOrNull(1)?.ifBlank { vMatch.value } ?: vMatch?.value.orEmpty()
                    }
                }.getOrDefault("").replace("&amp;", "&").trim()
                if (extractedVideoUrl.startsWith("http", true)) break
            }

            if (extractedVideoUrl.startsWith("http", true)) {
                val hdrs = buildHeaders("https://t.me/", extractedVideoUrl)
                val proxied = OmniBeatLocalStreamProxy.registerDirectStream(extractedVideoUrl, hdrs)
                return AdaptiveStreamPlan(
                    origin = MovieStreamOrigin.TELEGRAM,
                    transport = MovieStreamTransport.TURBO_PROXY_NATIVE,
                    originalUrl = url,
                    playableUrl = proxied,
                    fallbackEmbedUrl = embedPageUrl,
                    referer = "https://t.me/",
                    headers = hdrs,
                    strategyLabelHe = "הזרמה ישירה HD",
                    strategyLabelEn = "Direct HD",
                    probeLatencyMs = System.currentTimeMillis() - t0,
                    canOpenExternally = true
                )
            }
        }

        if (url.startsWith("http", true)) {
            val probeCt = probeContentType(url, referer)
            if (probeCt.startsWith("video/") || probeCt.contains("octet-stream") || probeCt.contains("matroska")) {
                val hdrs = buildHeaders(referer, url)
                val proxied = OmniBeatLocalStreamProxy.registerDirectStream(url, hdrs)
                return AdaptiveStreamPlan(
                    origin = MovieStreamOrigin.TELEGRAM,
                    transport = MovieStreamTransport.TURBO_PROXY_NATIVE,
                    originalUrl = url,
                    playableUrl = proxied,
                    referer = referer,
                    headers = hdrs,
                    strategyLabelHe = "הזרמה ישירה HD",
                    strategyLabelEn = "Direct HD",
                    probeLatencyMs = System.currentTimeMillis() - t0,
                    canOpenExternally = true
                )
            }
        }

        return AdaptiveStreamPlan(
            origin = MovieStreamOrigin.TELEGRAM,
            transport = MovieStreamTransport.TELEGRAM_EXTERNAL_APP,
            originalUrl = url,
            playableUrl = url,
            referer = "https://t.me/",
            strategyLabelHe = "קובץ טלגרם פרטי/כבד — פתיחה בטלגרם",
            strategyLabelEn = "Private/Large Telegram File — Open App",
            probeLatencyMs = System.currentTimeMillis() - t0,
            canOpenExternally = true
        )
    }

    private fun resolveDirectVideoPlan(
        url: String,
        referer: String,
        overrideMode: StreamEngineOverride,
        t0: Long
    ): AdaptiveStreamPlan {
        val hdrs = buildHeaders(referer, url)
        if (overrideMode == StreamEngineOverride.FORCE_WEBVIEW) {
            return AdaptiveStreamPlan(
                origin = MovieStreamOrigin.DIRECT_VIDEO,
                transport = MovieStreamTransport.HARDENED_WEBVIEW,
                originalUrl = url,
                playableUrl = url,
                referer = referer,
                headers = hdrs,
                strategyLabelHe = "Chromium (בחירה ידנית)",
                strategyLabelEn = "Chromium (Manual)",
                probeLatencyMs = System.currentTimeMillis() - t0
            )
        }
        val proxied = OmniBeatLocalStreamProxy.registerDirectStream(url, hdrs)
        return AdaptiveStreamPlan(
            origin = MovieStreamOrigin.DIRECT_VIDEO,
            transport = MovieStreamTransport.TURBO_PROXY_NATIVE,
            originalUrl = url,
            playableUrl = proxied,
            fallbackEmbedUrl = "",
            referer = referer,
            headers = hdrs,
            strategyLabelHe = "נגן טבעי HD",
            strategyLabelEn = "Native HD",
            probeLatencyMs = System.currentTimeMillis() - t0
        )
    }

    private fun resolveHlsPlan(
        url: String,
        referer: String,
        overrideMode: StreamEngineOverride,
        t0: Long
    ): AdaptiveStreamPlan {
        val hdrs = buildHeaders(referer, url)
        if (overrideMode == StreamEngineOverride.FORCE_WEBVIEW) {
            return AdaptiveStreamPlan(
                origin = MovieStreamOrigin.HLS_ADAPTIVE,
                transport = MovieStreamTransport.HARDENED_WEBVIEW,
                originalUrl = url,
                playableUrl = url,
                referer = referer,
                headers = hdrs,
                strategyLabelHe = "HLS במנוע Chromium",
                strategyLabelEn = "HLS in Chromium",
                probeLatencyMs = System.currentTimeMillis() - t0
            )
        }

        val manifestProbe = runCatching {
            val rb = Request.Builder().url(url)
            hdrs.forEach { (k, v) -> rb.header(k, v) }
            routerHttp.newCall(rb.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                resp.body?.string().orEmpty().take(12_000)
            }
        }.getOrDefault("")

        val canProxyNative = manifestProbe.contains("#EXTM3U", true) &&
            !manifestProbe.contains("METHOD=SAMPLE-AES", true)

        return if (canProxyNative || overrideMode == StreamEngineOverride.FORCE_TURBO_NATIVE) {
            val proxiedHls = OmniBeatLocalStreamProxy.registerHlsStream(url, hdrs)
            AdaptiveStreamPlan(
                origin = MovieStreamOrigin.HLS_ADAPTIVE,
                transport = MovieStreamTransport.HLS_PROXY_NATIVE,
                originalUrl = url,
                playableUrl = proxiedHls,
                fallbackEmbedUrl = url,
                referer = referer,
                headers = hdrs,
                strategyLabelHe = "HLS מהיר",
                strategyLabelEn = "Fast HLS",
                probeLatencyMs = System.currentTimeMillis() - t0
            )
        } else {
            AdaptiveStreamPlan(
                origin = MovieStreamOrigin.HLS_ADAPTIVE,
                transport = MovieStreamTransport.HARDENED_WEBVIEW,
                originalUrl = url,
                playableUrl = url,
                fallbackEmbedUrl = url,
                referer = referer,
                headers = hdrs,
                strategyLabelHe = "HLS ישיר",
                strategyLabelEn = "Direct HLS",
                probeLatencyMs = System.currentTimeMillis() - t0
            )
        }
    }

    private suspend fun resolveEmbedPlan(
        url: String,
        referer: String,
        overrideMode: StreamEngineOverride,
        t0: Long
    ): AdaptiveStreamPlan {
        val low = url.lowercase()
        val isComplexJsSpa = JS_ONLY_EMBED_HOSTS.any { low.contains(it) }

        if ((!isComplexJsSpa && overrideMode != StreamEngineOverride.FORCE_WEBVIEW) ||
            overrideMode == StreamEngineOverride.FORCE_TURBO_NATIVE
        ) {
            val extracted = DooPlayMoviesRepository.extractDirectMediaFromEmbed(url, referer.ifBlank { url })
            if (extracted != null && extracted.streamUrl.isNotBlank()) {
                val streamUrl = extracted.streamUrl
                val hdrs = buildHeaders(extracted.referer.ifBlank { url }, streamUrl)
                if (streamUrl.contains(".m3u8", true)) {
                    val proxied = OmniBeatLocalStreamProxy.registerHlsStream(streamUrl, hdrs)
                    return AdaptiveStreamPlan(
                        origin = MovieStreamOrigin.HLS_ADAPTIVE,
                        transport = MovieStreamTransport.HLS_PROXY_NATIVE,
                        originalUrl = url,
                        playableUrl = proxied,
                        fallbackEmbedUrl = url,
                        referer = extracted.referer.ifBlank { url },
                        headers = hdrs,
                        strategyLabelHe = "HLS מהיר",
                        strategyLabelEn = "Fast HLS",
                        probeLatencyMs = System.currentTimeMillis() - t0,
                        detectedSubtitles = extracted.subtitleUrls
                    )
                } else {
                    val proxied = OmniBeatLocalStreamProxy.registerDirectStream(streamUrl, hdrs)
                    return AdaptiveStreamPlan(
                        origin = MovieStreamOrigin.DIRECT_VIDEO,
                        transport = MovieStreamTransport.TURBO_PROXY_NATIVE,
                        originalUrl = url,
                        playableUrl = proxied,
                        fallbackEmbedUrl = url,
                        referer = extracted.referer.ifBlank { url },
                        headers = hdrs,
                        strategyLabelHe = "נגן טבעי HD",
                        strategyLabelEn = "Native HD",
                        probeLatencyMs = System.currentTimeMillis() - t0,
                        detectedSubtitles = extracted.subtitleUrls
                    )
                }
            }
        }

        val hostTag = runCatching { Uri.parse(url).host.orEmpty().removePrefix("www.") }.getOrDefault("Embed")
        val deadReason = probeEmbedDeadReason(url, referer.ifBlank { url }, maxHops = 1)
        if (deadReason != null) {
            return AdaptiveStreamPlan(
                origin = MovieStreamOrigin.EMBED_PLAYER,
                transport = MovieStreamTransport.HARDENED_WEBVIEW,
                originalUrl = url,
                playableUrl = url,
                fallbackEmbedUrl = url,
                referer = referer,
                strategyLabelHe = "$hostTag",
                strategyLabelEn = "$hostTag",
                probeLatencyMs = System.currentTimeMillis() - t0,
                isUnavailable = true,
                unavailableReason = deadReason
            )
        }
        return AdaptiveStreamPlan(
            origin = MovieStreamOrigin.EMBED_PLAYER,
            transport = MovieStreamTransport.HARDENED_WEBVIEW,
            originalUrl = url,
            playableUrl = url,
            fallbackEmbedUrl = url,
            referer = referer,
            strategyLabelHe = "$hostTag",
            strategyLabelEn = "$hostTag",
            probeLatencyMs = System.currentTimeMillis() - t0
        )
    }

    private suspend fun resolveWebsitePlan(
        url: String,
        referer: String,
        sourceBaseUrl: String,
        overrideMode: StreamEngineOverride,
        isHeadlessHint: Boolean,
        depth: Int,
        t0: Long
    ): AdaptiveStreamPlan {
        if (depth == 0 && !isHeadlessHint && url.startsWith("http", true)) {
            val probeCt = probeContentType(url, referer)
            if (probeCt.startsWith("video/") || probeCt.contains("octet-stream") || probeCt.contains("matroska")) {
                return resolveDirectVideoPlan(url, referer, overrideMode, t0)
            }
            if (probeCt.contains("mpegurl") || probeCt.contains("m3u8")) {
                return resolveHlsPlan(url, referer, overrideMode, t0)
            }
            val extracted = DooPlayMoviesRepository.extractDirectMediaFromEmbed(url, referer.ifBlank { url })
            if (extracted != null && extracted.streamUrl.isNotBlank()) {
                return resolveOptimalPlan(
                    rawUrl = extracted.streamUrl,
                    referer = url,
                    sourceBaseUrl = sourceBaseUrl,
                    overrideMode = overrideMode,
                    isHeadlessHint = false,
                    depth = depth + 1
                ).copy(detectedSubtitles = extracted.subtitleUrls)
            }
        }

        val isSourceSitePage = isHeadlessHint || (sourceBaseUrl.isNotBlank() && DooPlayMoviesRepository.isSourceWebsiteUrl(url, sourceBaseUrl))
        val targetTransport = if (isSourceSitePage) MovieStreamTransport.HEADLESS_EXTRACTOR else MovieStreamTransport.HARDENED_WEBVIEW
        return AdaptiveStreamPlan(
            origin = MovieStreamOrigin.WEBSITE_PAGE,
            transport = targetTransport,
            originalUrl = url,
            playableUrl = url,
            fallbackEmbedUrl = if (targetTransport == MovieStreamTransport.HARDENED_WEBVIEW) url else "",
            referer = referer.ifBlank { sourceBaseUrl },
            strategyLabelHe = if (isSourceSitePage) "הזרמה אוטומטית" else "נגן דפדפן ישיר",
            strategyLabelEn = if (isSourceSitePage) "Auto Stream" else "Direct Web Player",
            probeLatencyMs = System.currentTimeMillis() - t0
        )
    }

    private fun probeContentType(url: String, referer: String): String {
        return runCatching {
            val rb = Request.Builder().url(url).header("Range", "bytes=0-1")
            buildHeaders(referer, url).forEach { (k, v) -> rb.header(k, v) }
            routerHttp.newCall(rb.build()).execute().use { resp ->
                if (!resp.isSuccessful) "" else resp.header("Content-Type").orEmpty().lowercase()
            }
        }.getOrDefault("")
    }

    private fun buildHeaders(referer: String, url: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        map["User-Agent"] = DooPlayMoviesRepository.MOBILE_UA
        map["Accept"] = "*/*"
        map["Accept-Language"] = "he-IL,he;q=0.9,en-US;q=0.8,en;q=0.7"
        map["Sec-CH-UA"] = "\"Chromium\";v=\"131\", \"Not_A Brand\";v=\"24\", \"Google Chrome\";v=\"131\""
        map["Sec-CH-UA-Mobile"] = "?1"
        map["Sec-CH-UA-Platform"] = "\"Android\""
        if (referer.isNotBlank()) {
            map["Referer"] = referer
            runCatching {
                val u = Uri.parse(referer)
                if (!u.scheme.isNullOrBlank() && !u.authority.isNullOrBlank()) {
                    map["Origin"] = "${u.scheme}://${u.authority}"
                }
            }
        }
        runCatching { CookieManager.getInstance().getCookie(url) }
            .getOrNull()?.takeIf { it.isNotBlank() }?.let { map["Cookie"] = it }
        return map
    }
}


// =====================================================================
// OMNIBEAT AI MOVIE CONCIERGE (Mood Presets + Free-Text Chat + Live Catalog Resolution)
// =====================================================================

data class MovieMoodPreset(
    val key: String,
    val labelHe: String,
    val labelEn: String,
    val subtitleHe: String,
    val subtitleEn: String,
    val promptHe: String,
    val promptEn: String,
    val genreKeys: List<String>,
    val seedKeywords: List<String>,
    val curatedTitles: List<Pair<String, String>>
) {
    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
    fun subtitle(isEn: Boolean): String = if (isEn) subtitleEn else subtitleHe
    fun prompt(isEn: Boolean): String = if (isEn) promptEn else promptHe
}

data class AiMoviePick(
    val title: String,
    val reason: String,
    val vibeTag: String = "",
    val searchQuery: String = "",
    val movie: MovieItem? = null,
    val matchScore: Int = 0
)

data class AiMovieChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val moodKey: String = "",
    val picks: List<AiMoviePick> = emptyList(),
    val usedCloudAi: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

internal data class AiQueryIntent(
    val wantedGenres: List<String> = emptyList(),
    val excludedGenres: Set<String> = emptySet(),
    val minYear: Int = 0,
    val maxYear: Int = 0,
    val wantsHighRating: Boolean = false,
    val likeTitle: String = "",
    val specificTokens: List<String> = emptyList()
)

internal object OmniBeatAiQueryAnalyzer {
    private val STOP_WORDS = setOf(
        "בא", "לי", "סרט", "סרטים", "סדרה", "סדרות", "משהו", "רוצה", "תמליץ", "תביא",
        "הצעות", "לפי", "מצב", "רוח", "עם", "על", "של", "או", "גם", "בלי", "ללא", "לא",
        "מאוד", "הכי", "טוב", "טובה", "טובים", "טובות", "לערב", "עכשיו", "כמו", "בסגנון",
        "עוד", "אחרים", "חדש", "חדשים", "חדשה", "ישן", "קלאסי", "דירוג", "גבוה", "יותר",
        "תן", "רק", "מעולה", "במיוחד", "הזה", "ומעלה", "תמצא", "חפש", "באלי", "צפייה",
        "want", "movie", "movies", "series", "show", "shows", "something", "good", "like",
        "with", "without", "no", "not", "for", "me", "recommend", "watch", "tonight", "more",
        "similar", "better", "rated", "new", "recent", "classic"
    )

    private val GENRE_WORD_MAP: List<Pair<String, List<String>>> = listOf(
        "israeli" to listOf("ישראלי", "ישראלים", "ישראלית", "ישראליות", "israel", "israeli"),
        "scifi" to listOf("סייברפאנק", "חלל", "עתיד", "עתידני", "מדב", "מד״ב", "מדע בדיוני", "פנטזיה", "חייזרים", "רובוטים", "scifi", "sci-fi", "fantasy", "cyberpunk", "space"),
        "action" to listOf("אקשן", "פעולה", "קרב", "קרבות", "מרדף", "מרדפים", "יריות", "גיבורי על", "action", "fight", "superhero"),
        "comedy" to listOf("מצחיק", "מצחיקה", "קומדיה", "קומדיות", "סיטקום", "קליל", "קלילה", "צחוק", "comedy", "funny", "sitcom"),
        "thriller" to listOf("מתח", "מותחן", "טוויסט", "טוויסטים", "תעלומה", "בלש", "חקירה", "מסתורין", "פסיכולוגי", "thriller", "twist", "mystery", "detective"),
        "horror" to listOf("אימה", "מפחיד", "מפחידה", "רוחות", "שדים", "זומבי", "זומבים", "מקפיץ", "horror", "scary", "creepy", "zombie"),
        "crime" to listOf("פשע", "מאפיה", "שוד", "גנגסטרים", "קרטל", "crime", "heist", "mafia"),
        "animation" to listOf("אנימציה", "אנימה", "מצויר", "מצוירים", "animation", "anime"),
        "family" to listOf("משפחה", "ילדים", "family", "kids"),
        "drama" to listOf("דרמה", "דרמות", "מרגש", "מרגשת", "עצוב", "עמוק", "ביוגרפיה", "רומנטי", "drama", "emotional", "romance"),
        "adventure" to listOf("הרפתקאות", "הרפתקה", "מסע", "adventure", "quest")
    )

    fun analyze(userMessage: String, validGenreKeys: Set<String>): AiQueryIntent {
        val msg = userMessage.trim()
        if (msg.isBlank()) return AiQueryIntent()
        val low = msg.lowercase()

        // 1. Detect excluded genres ("בלי אימה", "ללא קומדיה", "לא מפחיד", "without horror", "no comedy")
        val excluded = mutableSetOf<String>()
        val negClauses = Regex(
            """(?:בלי|ללא|לא|פחות|without|no|not|except|skip)\s+([\p{L}\p{N}\s-]{2,26})""",
            RegexOption.IGNORE_CASE
        ).findAll(msg).map { it.groupValues[1] }.toList()

        for ((gKey, words) in GENRE_WORD_MAP) {
            if (gKey !in validGenreKeys) continue
            if (negClauses.any { clause -> words.any { w -> DooPlayGenreResolver.containsWholeWord(clause, w) } }) {
                excluded.add(gKey)
            }
        }

        // 2. Detect wanted genres (excluding negated ones)
        val wanted = mutableListOf<String>()
        for ((gKey, words) in GENRE_WORD_MAP) {
            if (gKey !in validGenreKeys || gKey in excluded) continue
            if (words.any { w -> DooPlayGenreResolver.containsWholeWord(msg, w) }) {
                wanted.add(gKey)
            }
        }

        // 3. Era / Year preferences
        val explicitYear = Regex("""\b(19[7-9]\d|20[0-2]\d)\b""").find(msg)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        var minYear = 0
        var maxYear = 0
        when {
            explicitYear >= 2015 -> minYear = explicitYear
            DooPlayGenreResolver.containsWholeWord(msg, "חדש") ||
                DooPlayGenreResolver.containsWholeWord(msg, "חדשים") ||
                DooPlayGenreResolver.containsWholeWord(msg, "חדשה") ||
                low.contains("recent") || low.contains("latest") || low.contains("2023+") -> minYear = 2022
            DooPlayGenreResolver.containsWholeWord(msg, "קלאסי") ||
                DooPlayGenreResolver.containsWholeWord(msg, "קלאסיקה") ||
                low.contains("classic") || low.contains("90s") || low.contains("שנות ה-90") || low.contains("שנות ה90") -> maxYear = 2005
        }

        // 4. High rating / masterpiece intent
        val wantsHighRating = low.contains("דירוג גבוה") || low.contains("יצירת מופת") ||
            low.contains("הכי טוב") || low.contains("איכותי") || low.contains("top rated") ||
            low.contains("masterpiece") || low.contains("high rating") || low.contains("imdb")

        // 5. "Similar to X" extraction
        val likeMatch = Regex(
            """(?:כמו|בסגנון|דומה ל|דומים ל|similar to|like)\s+([\p{L}\p{N}'":\-\s]{2,36})""",
            RegexOption.IGNORE_CASE
        ).find(msg)
        val likeTitle = likeMatch?.groupValues?.getOrNull(1)
            ?.split(Regex("""(?:,|\.|\s+אבל|\s+בלי|\s+עם|\s+רק|\s+but|\s+without|\s+with)"""))
            ?.firstOrNull()
            ?.trim()
            ?.takeIf { cand ->
                cand.length >= 2 && cand.lowercase() !in DooPlayGenreResolver.GENRE_AND_MOOD_WORDS
            }
            .orEmpty()

        // 6. Specific content tokens
        val tokens = msg
            .replace(Regex("""[^\p{L}\p{N}\s'-]"""), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 }
            .filterNot { tok ->
                val l = tok.lowercase()
                l in STOP_WORDS || l in DooPlayGenreResolver.GENRE_AND_MOOD_WORDS
            }
            .distinct()

        return AiQueryIntent(
            wantedGenres = wanted.distinct(),
            excludedGenres = excluded,
            minYear = minYear,
            maxYear = maxYear,
            wantsHighRating = wantsHighRating,
            likeTitle = likeTitle,
            specificTokens = tokens
        )
    }

    fun inferTasteProfileGenres(
        liked: List<MovieItem>,
        watchlist: List<MovieItem>,
        validGenreKeys: Set<String>
    ): List<String> {
        val counts = HashMap<String, Int>()
        (liked + liked + watchlist).forEach { item ->
            for (gKey in validGenreKeys) {
                if (gKey != "all" && DooPlayGenreResolver.itemGenresMatch(item, gKey)) {
                    counts[gKey] = (counts[gKey] ?: 0) + 1
                }
            }
        }
        return counts.entries.sortedByDescending { it.value }.map { it.key }.take(3)
    }

    fun violatesExclusion(item: MovieItem, excludedGenres: Set<String>): Boolean {
        if (excludedGenres.isEmpty()) return false
        return excludedGenres.any { gk -> DooPlayGenreResolver.itemGenresMatch(item, gk) }
    }

    fun queryPollinationsWithFailover(
        http: OkHttpClient,
        messagesArr: JSONArray,
        temperature: Double = 0.68
    ): String? {
        val models = listOf("openai", "openai-fast", "mistral")
        for (modelName in models) {
            val bodyObj = JSONObject().apply {
                put("model", modelName)
                put("messages", messagesArr)
                put("temperature", temperature)
                put("jsonMode", true)
            }
            val res = runCatching {
                val req = Request.Builder()
                    .url("https://text.pollinations.ai/openai")
                    .post(bodyObj.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .header("User-Agent", DooPlayMoviesRepository.MOBILE_UA)
                    .header("Accept", "application/json, text/plain")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    resp.body?.string()?.takeIf { it.contains("{") }
                }
            }.getOrNull()
            if (!res.isNullOrBlank()) return res
        }
        return null
    }
}

val OmniBeatMovieMoods: List<MovieMoodPreset> = listOf(
    MovieMoodPreset(
        key = "adrenaline",
        labelHe = "אדרנלין ואקשן",
        labelEn = "Adrenaline",
        subtitleHe = "קצב מהיר, מרדפים וקרבות",
        subtitleEn = "Fast-paced action & chases",
        promptHe = "בא לי סרט אקשן סוחף עם אדרנלין גבוה, קרבות מעולים וקצב שלא עוצר לרגע.",
        promptEn = "I want a high-adrenaline action movie with great fights and nonstop pace.",
        genreKeys = listOf("action", "adventure", "crime"),
        seedKeywords = listOf("אקשן", "פעולה", "קרב", "מרדף", "מלחמה", "יריות", "אדרנלין", "פיצוצים", "action", "fight", "chase", "war", "john wick", "batman", "mad max"),
        curatedTitles = listOf(
            "ג'ון וויק" to "John Wick",
            "האביר האפל" to "The Dark Knight",
            "מקס הזועם" to "Mad Max",
            "אהבה בשחקים: מאווריק" to "Top Gun: Maverick",
            "גלדיאטור" to "Gladiator",
            "משימה בלתי אפשרית" to "Mission Impossible",
            "רכבת הקליע" to "Bullet Train",
            "אף אחד" to "Nobody",
            "חילוץ" to "Extraction",
            "הבאטמן" to "The Batman"
        )
    ),
    MovieMoodPreset(
        key = "laugh",
        labelHe = "צחוק וקליל",
        labelEn = "Laugh & Chill",
        subtitleHe = "קומדיה זורמת להורדת הלחץ",
        subtitleEn = "Fun comedy to unwind",
        promptHe = "בא לי משהו מצחיק, קליל וזורם שיעשה לי מצב רוח טוב בלי להכביד על הראש.",
        promptEn = "I want a funny, light, feel-good comedy to relax and laugh.",
        genreKeys = listOf("comedy", "family", "animation"),
        seedKeywords = listOf("מצחיק", "קומדיה", "קליל", "צחוק", "זורם", "כיף", "להירגע", "משעמם", "funny", "comedy", "laugh", "chill", "light", "relax"),
        curatedTitles = listOf(
            "דדפול" to "Deadpool",
            "בדרך לחתונה עוצרים בווגאס" to "The Hangover",
            "סופרבאד" to "Superbad",
            "21 ג'אמפ סטריט" to "21 Jump Street",
            "לילה מטורף" to "Game Night",
            "שרק" to "Shrek",
            "הכפיל" to "The Fall Guy",
            "חופשי על הבר" to "Free Guy",
            "טד" to "Ted",
            "רעם טרופי" to "Tropic Thunder"
        )
    ),
    MovieMoodPreset(
        key = "twist",
        labelHe = "מתח וטוויסט",
        labelEn = "Plot Twist",
        subtitleHe = "מותחן חכם שמפתיע בסוף",
        subtitleEn = "Smart thriller with twists",
        promptHe = "בא לי מותחן חכם ומרתק שמחזיק אותי דרוך וזורק טוויסט מפתיע.",
        promptEn = "Give me a smart, gripping thriller with a mind-blowing plot twist.",
        genreKeys = listOf("thriller", "crime", "drama"),
        seedKeywords = listOf("מתח", "מותחן", "טוויסט", "מפתיע", "תעלומה", "בלש", "חקירה", "פסיכולוגי", "חכם", "thriller", "twist", "mystery", "detective", "mind", "inception", "shutter"),
        curatedTitles = listOf(
            "התחלה" to "Inception",
            "שאטר איילנד" to "Shutter Island",
            "שבעה חטאים" to "Se7en",
            "רצח כתוב היטב" to "Knives Out",
            "האסירים" to "Prisoners",
            "נעלמת" to "Gone Girl",
            "יוקרה" to "The Prestige",
            "ממנטו" to "Memento",
            "אורח בלתי נראה" to "The Invisible Guest",
            "החשוד המיידי" to "The Usual Suspects"
        )
    ),
    MovieMoodPreset(
        key = "dark_night",
        labelHe = "לילה אפל",
        labelEn = "Late Night Horror",
        subtitleHe = "אימה, מסתורין ואווירה אפלה",
        subtitleEn = "Horror & dark suspense",
        promptHe = "בא לי סרט אימה או מותחן אפל ומקפיץ שמתאים לצפייה בלילה.",
        promptEn = "Recommend a creepy horror or dark suspense movie for late night.",
        genreKeys = listOf("horror", "thriller"),
        seedKeywords = listOf("אימה", "מפחיד", "לילה", "אפל", "רוחות", "שדים", "זומבים", "מקפיץ", "horror", "scary", "creepy", "dark", "night", "zombie"),
        curatedTitles = listOf(
            "לזמן את הרוע" to "The Conjuring",
            "מקום שקט" to "A Quiet Place",
            "תברח" to "Get Out",
            "הרוע שבפנים" to "Insidious",
            "הנוסע השמיני" to "Alien",
            "צעקה" to "Scream",
            "סמייל" to "Smile",
            "הניצוץ" to "The Shining",
            "אנאבל" to "Annabelle",
            "תורשתי" to "Hereditary",
            "דבר אליי" to "Talk to Me",
            "ברברי" to "Barbarian"
        )
    ),
    MovieMoodPreset(
        key = "scifi",
        labelHe = "מד״ב ועתידני",
        labelEn = "Sci-Fi & Future",
        subtitleHe = "חלל, סייברפאנק ועולמות חדשים",
        subtitleEn = "Space, cyberpunk & future",
        promptHe = "בא לי סרט מדע בדיוני מרהיב עם עולם עתידני, טכנולוגיה, חלל או סייברפאנק.",
        promptEn = "I want an immersive sci-fi movie with space, cyberpunk, or futuristic worlds.",
        genreKeys = listOf("scifi", "adventure", "action"),
        seedKeywords = listOf("מדע בדיוני", "מדב", "מד״ב", "חלל", "עתיד", "עתידני", "סייברפאנק", "רובוט", "חייזרים", "דיסטופיה", "scifi", "sci-fi", "cyberpunk", "space", "future", "matrix", "dune", "interstellar"),
        curatedTitles = listOf(
            "בין כוכבים" to "Interstellar",
            "חולית" to "Dune",
            "מטריקס" to "The Matrix",
            "בלייד ראנר 2049" to "Blade Runner 2049",
            "קצה המחר" to "Edge of Tomorrow",
            "המפגש" to "Arrival",
            "להציל את מארק וואטני" to "The Martian",
            "היוצר" to "The Creator",
            "אקס מכינה" to "Ex Machina",
            "אווטאר" to "Avatar"
        )
    ),
    MovieMoodPreset(
        key = "emotional",
        labelHe = "מרגש ועמוק",
        labelEn = "Emotional",
        subtitleHe = "דרמה חזקה שנשארת איתך",
        subtitleEn = "Moving drama with depth",
        promptHe = "בא לי דרמה מרגשת, אנושית וחזקה עם סיפור שנשאר בראש גם אחרי הסיום.",
        promptEn = "I want an emotional, powerful drama with a story that stays with me.",
        genreKeys = listOf("drama", "israeli"),
        seedKeywords = listOf("מרגש", "עמוק", "דרמה", "לבכות", "עצוב", "השראה", "אמיתי", "ביוגרפיה", "ישראלי", "אהבה", "רומנטי", "emotional", "drama", "deep", "sad", "inspiring", "romance"),
        curatedTitles = listOf(
            "חומות של תקווה" to "The Shawshank Redemption",
            "פורסט גאמפ" to "Forrest Gump",
            "אופנהיימר" to "Oppenheimer",
            "מחוברים לחיים" to "The Intouchables",
            "המרדף לאושר" to "The Pursuit of Happyness",
            "אפס ביחסי אנוש" to "Zero Motivation",
            "וויפלאש" to "Whiplash",
            "הספר הירוק" to "Green Book",
            "סיפורו של ויל האנטינג" to "Good Will Hunting",
            "גרין מייל" to "The Green Mile"
        )
    ),
    MovieMoodPreset(
        key = "friends",
        labelHe = "חברים ומשפחה",
        labelEn = "Friends & Family",
        subtitleHe = "כיף לכולם, אנימציה והרפתקה",
        subtitleEn = "Crowd-pleasers & adventure",
        promptHe = "בא לי סרט הרפתקאות, אנימציה או כיף קבוצתי שמתאים לצפייה עם חברים או משפחה.",
        promptEn = "Give me a fun adventure, animation, or crowd-pleasing movie for friends or family.",
        genreKeys = listOf("animation", "family", "adventure"),
        seedKeywords = listOf(
            "חברים", "משפחה", "אנימציה", "מצויר", "מצוירים", "הרפתקה", "הרפתקאות", "ילדים", "קבוצתי",
            "מיניונים", "המיניונים", "גנוב על הירח", "דיסני", "פיקסאר", "דרימוורקס", "דרדסים", "פוקימון", "מריו", "סוניק",
            "friends", "family", "animation", "adventure", "spider", "minions", "despicable", "pixar", "disney", "dreamworks", "mario", "sonic"
        ),
        curatedTitles = listOf(
            "המיניונים" to "Minions",
            "גנוב על הירח" to "Despicable Me",
            "ספיידרמן: ממד העכביש" to "Spider-Man: Into the Spider-Verse",
            "הקול בראש" to "Inside Out",
            "שומרי הגלקסיה" to "Guardians of the Galaxy",
            "שודדי הקאריביים" to "Pirates of the Caribbean",
            "קונג פו פנדה" to "Kung Fu Panda",
            "משפחת סופר על" to "The Incredibles",
            "הרובוט הפראי" to "The Wild Robot",
            "קוקו" to "Coco",
            "החתול של שרק" to "Puss in Boots",
            "ג'ומנג'י" to "Jumanji"
        )
    ),
    MovieMoodPreset(
        key = "surprise",
        labelHe = "הפתע אותי",
        labelEn = "Surprise Me",
        subtitleHe = "בחירה מפתיעה ואיכותית של ה-AI",
        subtitleEn = "Top-rated wildcard picks",
        promptHe = "תפתיע אותי עם הסרטים הכי טובים ומפתיעים שיש כרגע בקטלוג עם דירוג גבוה.",
        promptEn = "Surprise me with top-rated, standout movies available right now.",
        genreKeys = listOf("action", "thriller", "scifi", "comedy"),
        seedKeywords = listOf("הפתעה", "הפתע", "לא יודע", "תבחר", "הכי טוב", "מומלץ", "איכותי", "surprise", "random", "best", "top"),
        curatedTitles = listOf(
            "פרזיטים" to "Parasite",
            "הזאב מוול סטריט" to "The Wolf of Wall Street",
            "מועדון קרב" to "Fight Club",
            "ג'אנגו ללא מעצורים" to "Django Unchained",
            "ג'וקר" to "Joker",
            "הנוקמים" to "Avengers",
            "ממזרים חסרי כבוד" to "Inglourious Basterds",
            "בייבי דרייבר" to "Baby Driver",
            "כל דבר בכל מקום בבת אחת" to "Everything Everywhere All at Once",
            "החבר'ה הטובים" to "Goodfellas"
        )
    )
)

object OmniBeatAiMovieEngine {

    private val aiHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(14, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private data class RawAiPick(
        val title: String,
        val searchQuery: String,
        val altSearchQuery: String,
        val reason: String,
        val vibeTag: String,
        val matchScore: Int = 88,
        val resolvedMovie: MovieItem? = null
    )

    private data class AiPlanResponse(
        val reply: String,
        val genreKeys: List<String>,
        val excludedGenres: Set<String>,
        val picks: List<RawAiPick>,
        val usedCloudAi: Boolean,
        val hasDirectQueryMatches: Boolean = false
    )

    suspend fun recommendMovies(
        source: MovieSourceSite,
        mood: MovieMoodPreset?,
        userMessage: String,
        history: List<AiMovieChatMessage>,
        catalogMovies: List<MovieItem>,
        likedMovies: List<MovieItem>,
        watchlist: List<MovieItem>,
        isEn: Boolean
    ): AiMovieChatMessage = withContext(Dispatchers.IO) {
        val cleanMsg = userMessage.trim()
        val validGenreKeys = OmniBeatMovieGenres.map { it.key }.toSet()
        val intent = OmniBeatAiQueryAnalyzer.analyze(cleanMsg, validGenreKeys)
        val tasteGenres = OmniBeatAiQueryAnalyzer.inferTasteProfileGenres(likedMovies, watchlist, validGenreKeys)

        val effectivePrompt = when {
            cleanMsg.isNotBlank() && mood != null ->
                if (isEn) "[Mood: ${mood.labelEn}] $cleanMsg" else "[מצב רוח: ${mood.labelHe}] $cleanMsg"
            cleanMsg.isNotBlank() -> cleanMsg
            mood != null -> mood.prompt(isEn)
            else -> OmniBeatMovieMoods.last().prompt(isEn)
        }

        val previouslyShownUrls = history
            .flatMap { it.picks }
            .mapNotNull { it.movie?.pageUrl?.trimEnd('/')?.lowercase() }
            .toSet()
        val previouslyShownTitles = history
            .flatMap { it.picks }
            .map { normalizeTitleKey(it.title) }
            .filter { it.isNotBlank() }
            .toSet()

        val cloudPlan = queryCloudMovieAi(
            effectivePrompt = effectivePrompt,
            mood = mood,
            intent = intent,
            tasteGenres = tasteGenres,
            history = history,
            catalogMovies = catalogMovies,
            likedMovies = likedMovies,
            watchlist = watchlist,
            isEn = isEn
        )

        val plan = cloudPlan ?: buildLocalSmartPlan(
            source = source,
            mood = mood,
            userMessage = cleanMsg,
            intent = intent,
            tasteGenres = tasteGenres,
            catalogMovies = catalogMovies,
            previouslyShownUrls = previouslyShownUrls,
            previouslyShownTitles = previouslyShownTitles,
            isEn = isEn
        )

        val resolvedPicks = resolveAiPicksToCatalog(
            source = source,
            plan = plan,
            intent = intent,
            catalogMovies = catalogMovies,
            previouslyShownUrls = previouslyShownUrls,
            previouslyShownTitles = previouslyShownTitles,
            isEn = isEn
        )

        AiMovieChatMessage(
            id = "ai_${System.currentTimeMillis()}_${effectivePrompt.hashCode()}",
            isUser = false,
            text = plan.reply,
            moodKey = mood?.key.orEmpty(),
            picks = resolvedPicks,
            usedCloudAi = plan.usedCloudAi
        )
    }

    private fun queryCloudMovieAi(
        effectivePrompt: String,
        mood: MovieMoodPreset?,
        intent: AiQueryIntent,
        tasteGenres: List<String>,
        history: List<AiMovieChatMessage>,
        catalogMovies: List<MovieItem>,
        likedMovies: List<MovieItem>,
        watchlist: List<MovieItem>,
        isEn: Boolean
    ): AiPlanResponse? {
        val langRule = if (isEn) {
            "Respond in natural, concise English."
        } else {
            "Respond in natural, friendly Israeli Hebrew (עברית טבעית וזורמת)."
        }

        val catalogPreview = catalogMovies
            .filterNot { OmniBeatAiQueryAnalyzer.violatesExclusion(it, intent.excludedGenres) }
            .take(40)
            .joinToString(" | ") { m ->
                val y = if (m.year.isNotBlank()) " (${m.year})" else ""
                val r = if (m.rating.isNotBlank()) " ★${m.rating}" else ""
                val g = if (m.genres.isNotEmpty()) " [${m.genres.take(2).joinToString(",")}]" else ""
                "${m.title}$y$r$g"
            }

        val likedPreview = likedMovies.take(8).joinToString(", ") { it.title }
        val savedPreview = watchlist.take(6).joinToString(", ") { it.title }
        val validGenreList = OmniBeatMovieGenres.filter { it.key != "all" }.joinToString(", ") { it.key }

        val systemPrompt = buildString {
            append("You are OmniBeat's expert AI Movie Concierge inside a cinema streaming app. ")
            append(langRule).append(" ")
            append("Do NOT use emojis anywhere. ")
            append("Recommend 5 specific, genuine, real movies that accurately match the user's exact request, mood, era, and constraints. ")
            append("Never repeat titles already recommended earlier in this conversation. ")
            append("CRITICAL RULE: NEVER recommend a movie just because its title contains a word resembling a genre. ")
            append("Only pick from the loaded catalog sample if those movies GENUINELY match the user's criteria — never force unrelated titles. ")
            if (intent.excludedGenres.isNotEmpty()) {
                append("STRICT EXCLUSION — DO NOT recommend any movie from these genres: ")
                    .append(intent.excludedGenres.joinToString(", ")).append(". ")
            }
            if (intent.minYear > 0) append("Prefer movies released in ${intent.minYear} or later. ")
            if (intent.maxYear > 0) append("Prefer classic movies released in ${intent.maxYear} or earlier. ")
            if (intent.wantsHighRating) append("Prioritize critically acclaimed high-rated movies (IMDb 7.5+). ")
            if (intent.likeTitle.isNotBlank()) {
                append("The user specifically wants movies similar in tone/style/themes to: '${intent.likeTitle}' (do NOT just return '${intent.likeTitle}' itself unless helpful). ")
            }
            append("Return ONLY valid raw JSON (no markdown fences, no extra text) in this exact schema: ")
            append("""{"reply":"short 1-2 sentence tailored response","genres":["genre_key"],"picks":[{"title":"Display Title","searchQuery":"exact Hebrew or primary title","altSearchQuery":"exact English title","reason":"specific 1-line reason tailored to request","vibeTag":"2-3 word vibe","matchScore":94}]}""")
            append("\nValid genre keys: ").append(validGenreList)
            if (tasteGenres.isNotEmpty()) append("\nUser taste affinity: ").append(tasteGenres.joinToString(", "))
            if (likedPreview.isNotBlank()) append("\nUser liked movies: ").append(likedPreview)
            if (savedPreview.isNotBlank()) append("\nUser watchlist: ").append(savedPreview)
            if (catalogPreview.isNotBlank()) append("\nCurrently loaded catalog sample: ").append(catalogPreview)
        }

        val messagesArr = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", systemPrompt)
            })
            history.takeLast(6).forEach { msg ->
                val content = if (msg.isUser) {
                    msg.text
                } else {
                    val titles = msg.picks.joinToString(", ") { it.title }
                    if (titles.isNotBlank()) "${msg.text} [Recommended: $titles]" else msg.text
                }
                put(JSONObject().apply {
                    put("role", if (msg.isUser) "user" else "assistant")
                    put("content", content.take(450))
                })
            }
            put(JSONObject().apply {
                put("role", "user")
                put("content", effectivePrompt.take(500))
            })
        }

        val rawResponse = OmniBeatAiQueryAnalyzer.queryPollinationsWithFailover(aiHttp, messagesArr, temperature = 0.68)
            ?: return null

        return parseCloudAiPlan(rawResponse, mood, intent, isEn)
    }

    private fun parseCloudAiPlan(
        rawResponse: String,
        mood: MovieMoodPreset?,
        intent: AiQueryIntent,
        isEn: Boolean
    ): AiPlanResponse? {
        val textContent = runCatching {
            val trimmed = rawResponse.trim()
            if (trimmed.startsWith("{")) {
                val root = JSONObject(trimmed)
                val choices = root.optJSONArray("choices")
                if (choices != null && choices.length() > 0) {
                    choices.optJSONObject(0)
                        ?.optJSONObject("message")
                        ?.optString("content")
                        .orEmpty()
                } else {
                    trimmed
                }
            } else {
                trimmed
            }
        }.getOrDefault(rawResponse)

        val cleaned = textContent
            .replace(Regex("""```json\s*""", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        val firstBrace = cleaned.indexOf('{')
        val lastBrace = cleaned.lastIndexOf('}')
        if (firstBrace < 0 || lastBrace <= firstBrace) return null
        val jsonSlice = cleaned.substring(firstBrace, lastBrace + 1)

        return runCatching {
            val obj = JSONObject(jsonSlice)
            val reply = obj.optString("reply").trim()
                .replace(Regex("""[\uD83C-\uDBFF\uDC00-\uDFFF]+"""), "")
                .trim()
            val validGenreKeys = OmniBeatMovieGenres.map { it.key }.toSet()
            val genres = mutableListOf<String>()
            val gArr = obj.optJSONArray("genres")
            if (gArr != null) {
                for (i in 0 until gArr.length()) {
                    val gk = gArr.optString(i).trim().lowercase()
                    if (gk in validGenreKeys && gk != "all" && gk !in intent.excludedGenres) genres.add(gk)
                }
            }
            if (genres.isEmpty()) {
                genres.addAll(intent.wantedGenres.filterNot { it in intent.excludedGenres })
            }
            if (genres.isEmpty() && mood != null) {
                genres.addAll(mood.genreKeys.filterNot { it in intent.excludedGenres })
            }

            val picks = mutableListOf<RawAiPick>()
            val pArr = obj.optJSONArray("picks")
            if (pArr != null) {
                for (i in 0 until pArr.length().coerceAtMost(6)) {
                    val p = pArr.optJSONObject(i) ?: continue
                    val title = p.optString("title").trim()
                    if (title.length < 2) continue
                    val sq = p.optString("searchQuery").trim().ifBlank { title }
                    val alt = p.optString("altSearchQuery").trim()
                    val reason = p.optString("reason").trim()
                        .replace(Regex("""[\uD83C-\uDBFF\uDC00-\uDFFF]+"""), "")
                        .trim()
                    val vibe = p.optString("vibeTag").trim()
                        .replace(Regex("""[\uD83C-\uDBFF\uDC00-\uDFFF]+"""), "")
                        .trim()
                    val score = p.optInt("matchScore", 92 - (i * 2)).coerceIn(72, 99)
                    picks.add(RawAiPick(title = title, searchQuery = sq, altSearchQuery = alt, reason = reason, vibeTag = vibe, matchScore = score))
                }
            }
            if (reply.isBlank() && picks.isEmpty()) return@runCatching null
            val finalReply = reply.ifBlank {
                if (isEn) "Here are tailored movie picks matching your vibe:"
                else "הנה כמה סרטים שבחרתי בדיוק בשביל המצב רוח שלך:"
            }
            AiPlanResponse(
                reply = finalReply,
                genreKeys = genres.distinct().take(2),
                excludedGenres = intent.excludedGenres,
                picks = picks,
                usedCloudAi = true
            )
        }.getOrNull()
    }

    private suspend fun buildLocalSmartPlan(
        source: MovieSourceSite,
        mood: MovieMoodPreset?,
        userMessage: String,
        intent: AiQueryIntent,
        tasteGenres: List<String>,
        catalogMovies: List<MovieItem>,
        previouslyShownUrls: Set<String>,
        previouslyShownTitles: Set<String>,
        isEn: Boolean
    ): AiPlanResponse {
        val validGenreKeys = OmniBeatMovieGenres.map { it.key }.toSet()

        // 1. Live catalog search when the user mentions a specific movie, franchise, character or topic (e.g. "סרט מיניונים")
        val directQuery = when {
            intent.likeTitle.isNotBlank() -> intent.likeTitle.trim()
            intent.specificTokens.isNotEmpty() -> intent.specificTokens.joinToString(" ").trim()
            else -> ""
        }

        val liveSpecificMatches: List<MovieItem> = if (directQuery.length >= 2) {
            val rawHits = mutableListOf<MovieItem>()
            rawHits.addAll(
                runCatching { DooPlayMoviesRepository.searchMovies(source, directQuery) }.getOrDefault(emptyList())
            )
            // Handle Hebrew definite article prefix ("המיניונים" <-> "מיניונים")
            if (rawHits.size < 2 && directQuery.startsWith("ה") && directQuery.length >= 4 && !directQuery.contains(" ")) {
                rawHits.addAll(
                    runCatching { DooPlayMoviesRepository.searchMovies(source, directQuery.removePrefix("ה")) }.getOrDefault(emptyList())
                )
            }
            // If multi-word phrase returned nothing, try the strongest individual content token
            if (rawHits.isEmpty() && intent.specificTokens.size >= 2) {
                val mainToken = intent.specificTokens.maxByOrNull { it.length }.orEmpty()
                if (mainToken.length >= 3) {
                    rawHits.addAll(
                        runCatching { DooPlayMoviesRepository.searchMovies(source, mainToken) }.getOrDefault(emptyList())
                    )
                }
            }
            rawHits
                .distinctBy { it.pageUrl.trimEnd('/').lowercase() }
                .filter { it.pageUrl.trimEnd('/').lowercase() !in previouslyShownUrls }
                .filterNot { normalizeTitleKey(it.title) in previouslyShownTitles }
                .filterNot { OmniBeatAiQueryAnalyzer.violatesExclusion(it, intent.excludedGenres) }
                .let { list ->
                    when {
                        intent.minYear > 0 -> list.sortedByDescending { it.year.take(4).toIntOrNull() ?: 0 }
                        intent.wantsHighRating -> list.sortedByDescending { it.rating.replace(",", ".").toDoubleOrNull() ?: 0.0 }
                        else -> list
                    }
                }
        } else emptyList()

        val liveMatchGenres = if (liveSpecificMatches.isNotEmpty()) {
            OmniBeatAiQueryAnalyzer.inferTasteProfileGenres(
                liked = liveSpecificMatches.take(5),
                watchlist = emptyList(),
                validGenreKeys = validGenreKeys
            ).filterNot { it in intent.excludedGenres }
        } else emptyList()

        val inferredMood = mood ?: OmniBeatMovieMoods
            .filter { preset -> preset.genreKeys.firstOrNull() !in intent.excludedGenres }
            .map { preset ->
                val hits = preset.seedKeywords.count { kw -> DooPlayGenreResolver.containsWholeWord(userMessage, kw) }
                preset to hits
            }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first

        val detectedGenres = mutableListOf<String>()
        detectedGenres.addAll(intent.wantedGenres.filterNot { it in intent.excludedGenres })
        if (detectedGenres.isEmpty() && liveMatchGenres.isNotEmpty()) {
            detectedGenres.addAll(liveMatchGenres)
        }
        if (detectedGenres.isEmpty() && inferredMood != null) {
            detectedGenres.addAll(inferredMood.genreKeys.filterNot { it in intent.excludedGenres })
        }
        if (detectedGenres.isEmpty() && liveSpecificMatches.isEmpty() && tasteGenres.isNotEmpty()) {
            detectedGenres.addAll(tasteGenres.filterNot { it in intent.excludedGenres })
        }
        if (detectedGenres.isEmpty() && liveSpecificMatches.isEmpty()) {
            detectedGenres.addAll(listOf("action", "thriller").filterNot { it in intent.excludedGenres })
        }

        val activePreset = inferredMood ?: OmniBeatMovieMoods.firstOrNull {
            it.genreKeys.any { gk -> gk in detectedGenres }
        } ?: OmniBeatMovieMoods.first()

        val picks = mutableListOf<RawAiPick>()
        val hasDirectMatches = liveSpecificMatches.isNotEmpty()

        // Priority 1: Direct playable matches found for the user's exact request!
        liveSpecificMatches.take(5).forEachIndexed { idx, m ->
            val genreTag = m.genres.firstOrNull()?.takeIf { it.isNotBlank() }
                ?: directQuery.take(22)
            picks.add(
                RawAiPick(
                    title = m.title,
                    searchQuery = m.title,
                    altSearchQuery = m.originalTitle,
                    reason = if (isEn) {
                        "Direct match for \"$directQuery\"${if (m.rating.isNotBlank()) " • Rated ${m.rating}" else ""}."
                    } else {
                        "התאמה ישירה לבקשה שלך (\"$directQuery\")${if (m.rating.isNotBlank()) " • דירוג ${m.rating}" else ""}."
                    },
                    vibeTag = genreTag,
                    matchScore = (98 - idx * 2).coerceIn(86, 98),
                    resolvedMovie = m
                )
            )
        }

        // Priority 2: Matching loaded catalog items (only if we still need more picks and have genuine genre/token signal)
        if (picks.size < 5) {
            val pickedUrls = picks.mapNotNull { it.resolvedMovie?.pageUrl?.trimEnd('/')?.lowercase() }.toSet()
            val scoredCatalog = catalogMovies
                .filter { it.pageUrl.trimEnd('/').lowercase() !in previouslyShownUrls }
                .filter { it.pageUrl.trimEnd('/').lowercase() !in pickedUrls }
                .filterNot { normalizeTitleKey(it.title) in previouslyShownTitles }
                .filterNot { OmniBeatAiQueryAnalyzer.violatesExclusion(it, intent.excludedGenres) }
                .map { m ->
                    var score = 0
                    var hasGenuineMatch = false
                    if (detectedGenres.any { gk -> DooPlayGenreResolver.itemGenresMatch(m, gk) }) {
                        score += 36
                        hasGenuineMatch = true
                    }
                    if (!hasDirectMatches && tasteGenres.any { gk -> gk !in intent.excludedGenres && DooPlayGenreResolver.itemGenresMatch(m, gk) }) {
                        score += 10
                    }
                    intent.specificTokens.forEach { tok ->
                        if (DooPlayGenreResolver.containsWholeWord(m.title, tok) ||
                            DooPlayGenreResolver.containsWholeWord(m.originalTitle, tok) ||
                            DooPlayGenreResolver.containsWholeWord(m.synopsis, tok)
                        ) {
                            score += 40
                            hasGenuineMatch = true
                        }
                    }
                    if (hasGenuineMatch) {
                        val ratingNum = m.rating.replace(",", ".").toDoubleOrNull() ?: 0.0
                        score += (ratingNum * (if (intent.wantsHighRating) 4.0 else 2.2)).toInt()
                        val yearNum = m.year.take(4).toIntOrNull() ?: 0
                        if (intent.minYear > 0 && yearNum >= intent.minYear) score += 18
                        if (intent.maxYear > 0 && yearNum in 1900..intent.maxYear) score += 18
                    }
                    m to (if (hasGenuineMatch) score else 0)
                }
                .filter { it.second >= 28 }
                .sortedByDescending { it.second }

            val slotsFromCatalog = if (hasDirectMatches) (4 - picks.size).coerceAtLeast(0) else 2
            scoredCatalog.take(slotsFromCatalog).forEachIndexed { idx, (m, _) ->
                if (picks.none { normalizeTitleKey(it.title) == normalizeTitleKey(m.title) }) {
                    picks.add(
                        RawAiPick(
                            title = m.title,
                            searchQuery = m.title,
                            altSearchQuery = m.originalTitle,
                            reason = if (isEn) {
                                "Available now and fits your criteria${if (m.rating.isNotBlank()) " (rated ${m.rating})" else ""}."
                            } else {
                                "זמין לצפייה מיידית ומתאים בדיוק למה שביקשת${if (m.rating.isNotBlank()) " (דירוג ${m.rating})" else ""}."
                            },
                            vibeTag = m.genres.firstOrNull()?.takeIf { it.isNotBlank() } ?: activePreset.label(isEn),
                            matchScore = (92 - idx * 3).coerceIn(80, 95),
                            resolvedMovie = m
                        )
                    )
                }
            }
        }

        // Priority 3: Curated mood titles ONLY if we didn't already satisfy the user's specific query with direct matches
        val allowCuratedFill = !hasDirectMatches || (picks.size < 3 && (liveMatchGenres.isNotEmpty() || inferredMood != null || intent.wantedGenres.isNotEmpty()))
        if (allowCuratedFill && picks.size < 5) {
            val needed = (5 - picks.size).coerceAtLeast(1)
            activePreset.curatedTitles
                .filterNot { (he, en) -> normalizeTitleKey(he) in previouslyShownTitles || normalizeTitleKey(en) in previouslyShownTitles }
                .shuffled()
                .take(needed + 1)
                .forEachIndexed { idx, (heTitle, enTitle) ->
                    if (picks.size < 6 && picks.none { it.title.equals(heTitle, true) || it.altSearchQuery.equals(enTitle, true) }) {
                        picks.add(
                            RawAiPick(
                                title = if (isEn) enTitle else heTitle,
                                searchQuery = if (isEn) enTitle else heTitle,
                                altSearchQuery = if (isEn) heTitle else enTitle,
                                reason = if (isEn) {
                                    "Standout ${activePreset.labelEn.lowercase()} pick — ${activePreset.subtitleEn.lowercase()}."
                                } else {
                                    "בחירה מדויקת לאווירת ${activePreset.labelHe} — ${activePreset.subtitleHe}."
                                },
                                vibeTag = activePreset.label(isEn),
                                matchScore = (90 - idx * 2).coerceIn(78, 93)
                            )
                        )
                    }
                }
        }

        val reply = when {
            hasDirectMatches && directQuery.isNotBlank() -> if (isEn) {
                "Found movies matching \"$directQuery\". Tap any pick to watch:"
            } else {
                "מצאתי סרטים שמתאימים בדיוק ל-\"$directQuery\". לחץ על כל סרט לצפייה מיידית:"
            }
            directQuery.isNotBlank() && inferredMood == null && intent.wantedGenres.isEmpty() -> if (isEn) {
                "Couldn't find an exact match for \"$directQuery\" right now — here are popular alternatives:"
            } else {
                "לא מצאתי התאמה ישירה ל-\"$directQuery\" בקטלוג כרגע, אז אספתי לך המלצות חלופיות טובות:"
            }
            intent.likeTitle.isNotBlank() -> if (isEn) {
                "Picked movies in the spirit of \"${intent.likeTitle}\". Tap any pick to watch:"
            } else {
                "אספתי לך סרטים בסגנון של \"${intent.likeTitle}\". לחץ על כל סרט לצפייה מיידית:"
            }
            userMessage.isNotBlank() && inferredMood != null -> if (isEn) {
                "Got your vibe (${inferredMood.labelEn}). Here are tailored picks matched to your request:"
            } else {
                "קלטתי את הכיוון שלך (${inferredMood.labelHe}). אספתי לך סרטים שמתאימים בדיוק למה שתיארת:"
            }
            inferredMood != null -> if (isEn) {
                "Setting the mood for ${inferredMood.labelEn} — ${inferredMood.subtitleEn.lowercase()}. Tap any movie below to watch:"
            } else {
                "הולכים על ${inferredMood.labelHe} — ${inferredMood.subtitleHe}. לחץ על כל סרט למטה לצפייה מיידית:"
            }
            else -> if (isEn) {
                "Here are standout movies tailored to what you wrote:"
            } else {
                "הנה ההמלצות הכי מתאימות למה שכתבת:"
            }
        }

        return AiPlanResponse(
            reply = reply,
            genreKeys = detectedGenres.distinct().take(2),
            excludedGenres = intent.excludedGenres,
            picks = picks.take(6),
            usedCloudAi = false,
            hasDirectQueryMatches = hasDirectMatches
        )
    }

    private suspend fun resolveAiPicksToCatalog(
        source: MovieSourceSite,
        plan: AiPlanResponse,
        intent: AiQueryIntent,
        catalogMovies: List<MovieItem>,
        previouslyShownUrls: Set<String>,
        previouslyShownTitles: Set<String>,
        isEn: Boolean
    ): List<AiMoviePick> = coroutineScope {
        val usedUrls = HashSet<String>(previouslyShownUrls)

        val resolvedFromPicks = plan.picks.take(6).map { raw ->
            async(Dispatchers.IO) {
                if (raw.resolvedMovie != null) {
                    return@async AiMoviePick(
                        title = raw.resolvedMovie.title,
                        reason = raw.reason.ifBlank {
                            if (isEn) "Matched to your request" else "התאמה ישירה לבקשה שלך"
                        },
                        vibeTag = raw.vibeTag,
                        searchQuery = raw.searchQuery,
                        movie = raw.resolvedMovie,
                        matchScore = raw.matchScore
                    )
                }
                val localMatch = findBestCatalogMatch(catalogMovies, raw.searchQuery, raw.altSearchQuery, usedUrls)
                    ?.takeUnless { OmniBeatAiQueryAnalyzer.violatesExclusion(it, plan.excludedGenres) }
                if (localMatch != null) {
                    return@async AiMoviePick(
                        title = localMatch.title,
                        reason = raw.reason.ifBlank {
                            if (isEn) "Matched to your mood" else "מתאים למצב הרוח שבחרת"
                        },
                        vibeTag = raw.vibeTag,
                        searchQuery = raw.searchQuery,
                        movie = localMatch,
                        matchScore = raw.matchScore
                    )
                }

                val qPrimary = raw.searchQuery.replace(Regex("""\s*\(\d{4}\)\s*$"""), "").trim()
                val qAlt = raw.altSearchQuery.replace(Regex("""\s*\(\d{4}\)\s*$"""), "").trim()

                val searchedPrimary = if (qPrimary.isNotBlank()) {
                    DooPlayMoviesRepository.searchMovies(source, qPrimary)
                } else emptyList()
                val matchPrimary = findBestCatalogMatch(searchedPrimary, qPrimary, qAlt, usedUrls)
                    ?.takeUnless { OmniBeatAiQueryAnalyzer.violatesExclusion(it, plan.excludedGenres) }

                val finalMovie = matchPrimary ?: if (qAlt.isNotBlank() && !qAlt.equals(qPrimary, true)) {
                    val searchedAlt = DooPlayMoviesRepository.searchMovies(source, qAlt)
                    findBestCatalogMatch(searchedAlt, qAlt, qPrimary, usedUrls)
                        ?.takeUnless { OmniBeatAiQueryAnalyzer.violatesExclusion(it, plan.excludedGenres) }
                } else null

                AiMoviePick(
                    title = finalMovie?.title ?: raw.title,
                    reason = raw.reason.ifBlank {
                        if (isEn) "Recommended for this mood" else "המלצה מותאמת למצב הרוח"
                    },
                    vibeTag = raw.vibeTag,
                    searchQuery = qPrimary.ifBlank { raw.title },
                    movie = finalMovie,
                    matchScore = raw.matchScore
                )
            }
        }.awaitAll()

        val deduped = mutableListOf<AiMoviePick>()
        val seenTitles = HashSet<String>(previouslyShownTitles)
        for (p in resolvedFromPicks) {
            val urlKey = p.movie?.pageUrl?.trimEnd('/')?.lowercase()
            val titleKey = normalizeTitleKey(p.title)
            if (urlKey != null && !usedUrls.add(urlKey)) continue
            if (titleKey.isNotBlank() && !seenTitles.add(titleKey)) continue
            deduped.add(p)
        }

        // Supplement with verified genre archive picks (skip unrelated genre padding if direct matches were already found with no extra genre!)
        val playableCount = deduped.count { it.movie != null }
        val shouldSupplement = playableCount < 4 && !(plan.hasDirectQueryMatches && playableCount >= 2 && plan.genreKeys.isEmpty())
        if (shouldSupplement) {
            val targetGenres = plan.genreKeys
                .filterNot { it in plan.excludedGenres }
                .mapNotNull { gk -> OmniBeatMovieGenres.firstOrNull { it.key == gk } }
                .ifEmpty { if (plan.hasDirectQueryMatches) emptyList() else listOf(OmniBeatMovieGenres.first()) }

            for (g in targetGenres.take(2)) {
                val genreCatalog = DooPlayMoviesRepository.fetchCatalog(source, g, page = 1)
                    .filterNot { OmniBeatAiQueryAnalyzer.violatesExclusion(it, plan.excludedGenres) }
                    .let { list ->
                        if (intent.minYear > 0) list.sortedByDescending { it.year.take(4).toIntOrNull() ?: 0 }
                        else if (intent.wantsHighRating) list.sortedByDescending { it.rating.replace(",", ".").toDoubleOrNull() ?: 0.0 }
                        else list.shuffled()
                    }
                for (m in genreCatalog) {
                    val uKey = m.pageUrl.trimEnd('/').lowercase()
                    val tKey = normalizeTitleKey(m.title)
                    if (uKey in usedUrls || tKey in seenTitles) continue
                    usedUrls.add(uKey)
                    seenTitles.add(tKey)
                    deduped.add(
                        AiMoviePick(
                            title = m.title,
                            reason = if (isEn) {
                                "Available now in ${g.labelEn}${if (m.rating.isNotBlank()) " • Rated ${m.rating}" else ""}"
                            } else {
                                "זמין לצפייה מיידית בקטגוריית ${g.labelHe}${if (m.rating.isNotBlank()) " • דירוג ${m.rating}" else ""}"
                            },
                            vibeTag = g.label(isEn),
                            searchQuery = m.title,
                            movie = m,
                            matchScore = 86
                        )
                    )
                    if (deduped.count { it.movie != null } >= 5) break
                }
                if (deduped.count { it.movie != null } >= 5) break
            }
        }

        (deduped.filter { it.movie != null }.sortedByDescending { it.matchScore }.take(6) +
            deduped.filter { it.movie == null }.take(2))
    }

    private fun findBestCatalogMatch(
        candidates: List<MovieItem>,
        q1: String,
        q2: String,
        excludedUrls: Set<String>
    ): MovieItem? {
        val eligible = candidates.filter { it.pageUrl.trimEnd('/').lowercase() !in excludedUrls }
        if (eligible.isEmpty()) return null

        val k1 = normalizeTitleKey(q1)
        val k2 = normalizeTitleKey(q2)
        if (k1.isBlank() && k2.isBlank()) return null

        eligible.firstOrNull { m ->
            val mt = normalizeTitleKey(m.title)
            val mo = normalizeTitleKey(m.originalTitle)
            (k1.isNotBlank() && (mt == k1 || mo == k1)) || (k2.isNotBlank() && (mt == k2 || mo == k2))
        }?.let { return it }

        eligible.firstOrNull { m ->
            (q1.isNotBlank() && DooPlayGenreResolver.isStrictTitleMatch(m.title, m.originalTitle, q1)) ||
                (q2.isNotBlank() && DooPlayGenreResolver.isStrictTitleMatch(m.title, m.originalTitle, q2))
        }?.let { return it }

        return null
    }

    private fun normalizeTitleKey(raw: String): String {
        return raw.lowercase()
            .replace(Regex("""[^\p{L}\p{N}]"""), "")
            .trim()
    }
}
