package com.sonify.app

import android.net.Uri
import android.os.Build
import android.webkit.CookieManager
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.security.SecureRandom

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
        // רשתות פרסום ופופ-אנדר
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
        // הימורים / הפניות ספאם
        "bet365", "1xbet", "mostbet", "betano", "stake.com", "roobet", "parimatch",
        "melbet", "linebet", "plugrush", "chaturbate", "stripchat", "bongacams",
        "livejasmin", "camsoda", "xhamster", "pornhub",
        // קבצי מעקב, אנליטיקס, הקלטת מסך וטביעת אצבע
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
        // ספאם התראות Push וצ'אטים
        "onesignal.com", "pushwoosh", "gravitec.net", "izooto.com", "webpushr",
        "pushnami", "sendpulse", "notix.io", "tidio.co", "tawk.to", "crisp.chat",
        "jivosite.com", "intercom.io", "smartsupp.com",
        // כורי קריפטו וסקריפטים חוסמי דיבאג
        "disable-devtool", "devtool-detect", "coinhive", "coin-hive", "cryptoloot",
        "crypto-loot", "jsecoin", "minero.cc", "webminepool", "monerominer",
        "authedmine", "deepminer", "coinimp", "mineralt", "browsermine"
    )

    private val TRACKER_PATH_PATTERNS = listOf(
        "/g/collect", "/j/collect", "/r/collect", "/fbevents.js", "/gtag/js",
        "/gtm.js", "/analytics.js", "/fingerprint.js", "/fp.min.js",
        "/sw.js", "/service-worker.js", "/serviceworker.js", "/push-sw.js"
    )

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
        return low.isNotBlank() && DANGEROUS_MIME_TOKENS.any { low.contains(it) }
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
        if (clean.length !in 10..2048) return false
        if (clean.any { it == '\r' || it == '\n' || it == '\u0000' }) return false
        if (!clean.startsWith("http://", true) && !clean.startsWith("https://", true)) return false
        if (isDangerousPayloadUrl(clean)) return false
        val parsed = runCatching { Uri.parse(clean) }.getOrNull() ?: return false
        val host = parsed.host.orEmpty().trim().lowercase().trim('[', ']')
        if (host.isBlank() || !host.contains('.')) return false
        return !isPrivateOrLoopbackHost(host)
    }

    fun isPrivateOrLoopbackHost(rawHost: String): Boolean {
        val h = rawHost.trim().lowercase().trim('[', ']')
        if (h.isBlank()) return true
        if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") || h.endsWith(".internal")) return true
        if (h == "::1" || h == "::" || h.startsWith("fe80:") || h.startsWith("fc") || h.startsWith("fd") ||
            h.startsWith("::ffff:127.") || h.startsWith("::ffff:10.") || h.startsWith("::ffff:192.168.")
        ) return true
        val ipv4 = h.split('.')
        if (ipv4.size == 4 && ipv4.all { p -> p.toIntOrNull()?.let { it in 0..255 } == true }) {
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
        // ELF binary (.so / executable)
        if (n >= 4 && bytes[0] == 0x7F.toByte() && bytes[1] == 'E'.code.toByte() &&
            bytes[2] == 'L'.code.toByte() && bytes[3] == 'F'.code.toByte()
        ) return true
        // Android DEX / ODEX
        if (n >= 4 && bytes[0] == 'd'.code.toByte() && bytes[1] == 'e'.code.toByte() &&
            (bytes[2] == 'x'.code.toByte() || bytes[2] == 'y'.code.toByte()) && bytes[3] == 0x0A.toByte()
        ) return true
        // Windows PE / EXE / DLL
        if (bytes[0] == 'M'.code.toByte() && bytes[1] == 'Z'.code.toByte()) return true
        // Shell script (#!)
        if (bytes[0] == '#'.code.toByte() && bytes[1] == '!'.code.toByte()) return true
        // Java class / Mach-O
        if (n >= 4 && bytes[0] == 0xCA.toByte() && bytes[1] == 0xFE.toByte() &&
            bytes[2] == 0xBA.toByte() && bytes[3] == 0xBE.toByte()
        ) return true
        // RAR / 7z / GZIP masquerading as video
        if (n >= 4 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'a'.code.toByte() &&
            bytes[2] == 'r'.code.toByte() && bytes[3] == '!'.code.toByte()
        ) return true
        if (n >= 4 && bytes[0] == 0x37.toByte() && bytes[1] == 0x7A.toByte() &&
            bytes[2] == 0xBC.toByte() && bytes[3] == 0xAF.toByte()
        ) return true
        if (bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()) return true
        return false
    }

    fun hasValidVideoMagicBytes(bytes: ByteArray, length: Int = bytes.size): Boolean {
        val n = minOf(bytes.size, length)
        if (n < 12 || hasDangerousMagicBytes(bytes, n)) return false
        val box4 = String(bytes, 4, 4, Charsets.ISO_8859_1)
        if (box4 == "ftyp" || box4 == "moov" || box4 == "mdat" || box4 == "moof" ||
            box4 == "styp" || box4 == "wide" || box4 == "free"
        ) return true
        if (bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte() &&
            bytes[2] == 0xDF.toByte() && bytes[3] == 0xA3.toByte()
        ) return true
        val head4 = String(bytes, 0, 4, Charsets.ISO_8859_1)
        if (head4 == "OggS" || head4 == "RIFF" || head4.startsWith("FLV")) return true
        if (bytes[0] == 0x00.toByte() && bytes[1] == 0x00.toByte() && bytes[2] == 0x01.toByte() &&
            (bytes[3] == 0xBA.toByte() || bytes[3] == 0xB3.toByte())
        ) return true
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
            read >= 12 && !hasDangerousMagicBytes(buf, read) && hasValidVideoMagicBytes(buf, read)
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
