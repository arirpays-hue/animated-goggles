@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

private enum class CinemaPlayerStage {
    EXTRACTING,
    NATIVE_VIDEO,
    CLEAN_EMBED,
    ERROR_OR_LOGIN
}

private const val DRIVE_DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private fun isGoogleDriveEmbedUrl(url: String): Boolean {
    return url.contains("drive.google.com", ignoreCase = true) ||
        url.contains("docs.google.com", ignoreCase = true)
}

private fun needsCloudOrChallengeCookies(url: String): Boolean {
    val low = url.lowercase()
    return isGoogleDriveEmbedUrl(low) ||
        low.contains("dropbox.com") || low.contains("onedrive.live.com") || low.contains("1drv.ms") ||
        low.contains("gofile.io") || low.contains("pixeldrain.com") || low.contains("mediafire.com") ||
        low.contains("ok.ru") || low.contains("vimeo.com") || low.contains("dailymotion.com") ||
        low.contains("vidsrc") || low.contains("vidfast") || low.contains("pstream") ||
        low.contains("autoembed") || low.contains("videasy") || low.contains("vidlink") ||
        low.contains("rivestream") || low.contains("cloudnestra")
}

private fun isMuxedGoogleVideoPlaybackUrl(url: String): Boolean {
    val low = url.lowercase()
    if (!low.contains("googlevideo.com/videoplayback")) return false
    if (low.contains("mime=audio") || low.contains("mime%3daudio")) return false
    // Muxed audio+video progressive MP4 itags on Google Drive / YouTube CDN: 18 (360p), 22 (720p), 37 (1080p), 59 (480p)
    val itagM = Regex("""[?&]itag=(\d+)""", RegexOption.IGNORE_CASE).find(low)
    val itag = itagM?.groupValues?.getOrNull(1).orEmpty()
    return itag == "18" || itag == "22" || itag == "37" || itag == "59"
}

private fun buildCinemaLoadHeaders(targetUrl: String): Map<String, String> {
    if (!isGoogleDriveEmbedUrl(targetUrl)) return emptyMap()
    return mapOf(
        "Sec-CH-UA" to "\"Chromium\";v=\"131\", \"Not_A Brand\";v=\"24\", \"Google Chrome\";v=\"131\"",
        "Sec-CH-UA-Mobile" to "?0",
        "Sec-CH-UA-Platform" to "\"Windows\""
    )
}

private fun applyCinemaWebViewProfile(wv: WebView, targetUrl: String) {
    val isDrive = isGoogleDriveEmbedUrl(targetUrl)
    val allowCrossDomainCookies = needsCloudOrChallengeCookies(targetUrl)
    runCatching {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, allowCrossDomainCookies)
    }
    // Strip Android WebView's `; wv)` token from UA so streaming hosts render like native Chrome.
    // For Google Drive /preview, Desktop Chrome UA (without broken viewport overrides!) makes Drive serve
    // its sleek landscape single-row overlay player instead of the 3-row portrait-only mobile pill UI!
    val cleanMobileUa = DooPlayMoviesRepository.MOBILE_UA.replace("; wv)", ")")
    wv.settings.apply {
        textZoom = 100
        setSupportZoom(false)
        builtInZoomControls = false
        displayZoomControls = false
        val useSmartCache = OmniBeatMoviesStore.currentDisplayPrefs().isSmartWebCacheActive
        cacheMode = if (allowCrossDomainCookies || useSmartCache) WebSettings.LOAD_DEFAULT else WebSettings.LOAD_NO_CACHE
        databaseEnabled = allowCrossDomainCookies
        useWideViewPort = true
        loadWithOverviewMode = true
        userAgentString = if (isDrive) DRIVE_DESKTOP_UA else cleanMobileUa
    }
    wv.setInitialScale(0)
}

private val AD_HOST_KEYWORDS = listOf(
    "doubleclick.net", "googlesyndication", "adservice.google", "googletagmanager", "google-analytics",
    "popads", "popcash", "popunder", "propellerads", "exoclick", "exosrv", "juicyads", "adsterra",
    "hilltopads", "onclickperformance", "onclkds", "clickadu", "galaksion", "monetag", "acscdn.com",
    "trafficjunky", "trafficstars", "mgid.com", "taboola.com", "outbrain.com", "revcontent", "adnxs.com",
    "bet365", "1xbet", "mostbet", "betano", "stake.com", "roobet", "parimatch", "melbet", "linebet",
    "criteo.com", "pubmatic.com", "rubiconproject", "histats.com", "mc.yandex.ru", "syndication.realsrv",
    "realsrv.com", "tsyndicate.com", "a-ads.com", "adskeeper", "adserver", "adspyglass", "admaven",
    "dtscout", "pushground", "richpush", "evadav", "zeropark", "bidvertiser", "bebi.com", "undertone",
    "smartadserver", "openx.net", "casalemedia", "sharethrough", "spotxchange", "springserve",
    "tidio.co", "tawk.to", "crisp.chat", "jivosite.com", "intercom.io", "smartsupp.com",
    "disable-devtool", "devtool-detect", "clarity.ms", "hotjar.com", "amung.us", "whos.amung",
    "plugrush", "chaturbate", "stripchat", "bongacams", "livejasmin", "camsoda", "xhamster", "pornhub"
)

private val ALLOWED_PLAYER_ROOT_HOSTS = listOf(
    "vidsrcme.ru", "vidsrcme.su", "vidsrc-me.su", "vidsrc-embed.ru", "vidsrc-embed.su", "vsrc.su", "vsembed.ru", "vsembed.su",
    "vidsrc.to", "vidsrc.icu", "vidsrc.cc", "vidsrc.pm", "vidsrc.pro", "vidsrc.sh", "vidsrc.me", "vidsrc.xyz", "vidsrc.net", "vidsrc.vip", "vidsrc.in", "vidsrc.su", "vidsrc.win", "vidsrc.stream",
    "pstream.org", "autoembed.cc", "autoembed.co", "cloudnestra.com", "cloudorchestranova.com", "nextgencloudfabric.com",
    "vidfast.pro", "vidfast.vc", "vidfast.in", "vidfast.io", "vidfast.xyz", "vixsrc.to",
    "vidplus.to", "vidora.su", "vidzee.wtf", "vidnest.fun", "nontongo.win", "hnembed.cc",
    "rivestream.org", "embed.su", "2embed.cc", "2embed.skin", "vidrock.ru", "vidrock.net", "cineby.homes",
    "vidlink.pro", "moviesapi.club", "moviesapi.to", "videasy.net", "multiembed.mov", "smashystream.com", "smashy.stream",
    "111movies.com", "vidjoy.pro", "vidbinge.dev", "vidbinge.com",
    "drive.google.com", "docs.google.com", "drive.usercontent.google.com", "youtube.googleapis.com",
    "dropbox.com", "dl.dropboxusercontent.com", "onedrive.live.com", "1drv.ms",
    "pixeldrain.com", "gofile.io", "mediafire.com", "disk.yandex.ru", "disk.yandex.com", "yadi.sk", "archive.org",
    "vimeo.com", "player.vimeo.com", "streamable.com", "ok.ru", "odnoklassniki.ru", "dailymotion.com", "dai.ly", "rumble.com",
    "filemoon.sx", "filemoon.to", "streamwish.to", "voe.sx", "mixdrop.ag", "streamtape.com",
    "challenges.cloudflare.com"
)

private fun isBlockedAdUrl(url: String): Boolean {
    if (OmniBeatSecurityGuard.isBlockedTrackerOrAdUrl(url)) {
        OmniBeatSecurityGuard.recordBlocked()
        return true
    }
    val low = url.lowercase()
    if (AD_HOST_KEYWORDS.any { low.contains(it) }) {
        OmniBeatSecurityGuard.recordBlocked()
        return true
    }
    return false
}

private fun rootDomainOf(url: String): String {
    val host = runCatching { Uri.parse(url).host.orEmpty().lowercase().removePrefix("www.") }.getOrDefault("")
    val parts = host.split('.').filter { it.isNotBlank() }
    return if (parts.size >= 2) parts.takeLast(2).joinToString(".") else host
}

private fun isAllowedMainFrameTarget(targetUrl: String, currentEmbedUrl: String, sourceBaseUrl: String): Boolean {
    if (targetUrl.isBlank() || targetUrl == "about:blank") return false
    if (isBlockedAdUrl(targetUrl)) return false
    if (DooPlayMoviesRepository.isSourceWebsiteUrl(targetUrl, sourceBaseUrl)) return false
    val parsed = runCatching { Uri.parse(targetUrl) }.getOrNull() ?: return false
    val targetHost = parsed.host.orEmpty().lowercase().removePrefix("www.")
    if (targetHost.isBlank()) return false
    val currentRoot = rootDomainOf(currentEmbedUrl)
    if (currentRoot.isNotBlank() && (targetHost == currentRoot || targetHost.endsWith(".$currentRoot"))) {
        return true
    }
    if ((currentEmbedUrl.contains("drive.google.com", true) || currentEmbedUrl.contains("docs.google.com", true)) &&
        (targetHost == "accounts.google.com" || targetHost.endsWith(".googleusercontent.com") || targetHost.endsWith(".googlevideo.com"))
    ) {
        return true
    }
    if (ALLOWED_PLAYER_ROOT_HOSTS.any { allowed -> targetHost == allowed || targetHost.endsWith(".$allowed") }) {
        return true
    }
    // Allow automatic server-side mirror redirects that clearly point to an embed/player path (click-hijacks are already blocked by hasGesture!)
    val path = parsed.path.orEmpty().lowercase()
    return path.contains("/embed/") || path.contains("/v2/embed/") || path.contains("/player/") ||
        path.contains("/e/") || path.contains("/file/d/") || path.contains("/movie/") || path.contains("/tv/")
}

private fun isJunkStreamUrl(url: String): Boolean {
    val low = url.lowercase()
    return listOf(
        "trailer", "preview", "teaser", "sample", "promo", "banner",
        "sprite", "thumb", "logo", "intro", "bumper", "preroll", "midroll"
    ).any { low.contains(it) }
}

private fun isLikelyRealSubtitleUrl(url: String): Boolean {
    val clean = url.trim()
    if (!clean.startsWith("http://", true) && !clean.startsWith("https://", true)) return false
    if (isBlockedAdUrl(clean)) return false
    if (MovieSubtitleParser.isThumbnailOrNonSubtitleUrl(clean)) return false
    val low = clean.lowercase()
    val pathOnly = low.substringBefore('?').substringBefore('#')
    if (pathOnly.endsWith(".js") || pathOnly.endsWith(".css") || pathOnly.endsWith(".png") ||
        pathOnly.endsWith(".jpg") || pathOnly.endsWith(".jpeg") || pathOnly.endsWith(".webp") ||
        pathOnly.endsWith(".svg") || pathOnly.endsWith(".woff2") || pathOnly.endsWith(".mp4") ||
        pathOnly.endsWith(".ts") || pathOnly.endsWith(".m4s") || pathOnly.endsWith(".m3u8")
    ) return false
    if (pathOnly.endsWith(".vtt") || pathOnly.endsWith(".srt") || pathOnly.endsWith(".sub") ||
        pathOnly.endsWith(".ass") || pathOnly.endsWith(".ssa")
    ) return true
    if (low.contains(".vtt") || low.contains(".srt") || low.contains("%2evtt") || low.contains("%2esrt") ||
        low.contains("format=vtt") || low.contains("format=srt")
    ) return true
    return low.contains("wizdom.xyz/api/files/sub") ||
        low.contains("wizdom.xyz/files/sub") ||
        low.contains("opensubtitles") ||
        low.contains("wyzie.ru") ||
        low.contains("sub.wyzie") ||
        low.contains("subdl.com") ||
        low.contains("subsource.net") ||
        low.contains("/subtitles/") ||
        low.contains("/captions/") ||
        low.contains("subtitle=")
}

private fun isSniffableVideoUrl(url: String): Boolean {
    val low = url.lowercase()
    if (isBlockedAdUrl(low) || isJunkStreamUrl(low)) return false
    val path = low.substringBefore("?").substringBefore("#")
    if (path.endsWith(".css") || path.endsWith(".js") || path.endsWith(".svg") || path.endsWith(".woff") ||
        path.endsWith(".woff2") || path.endsWith(".ttf") || path.endsWith(".ico") || path.endsWith(".png") ||
        path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".webp") || path.endsWith(".gif") ||
        path.endsWith(".vtt") || path.endsWith(".srt") || path.endsWith(".json")
    ) return false
    if (path.endsWith(".ts") && !low.contains(".m3u8")) return false
    if (low.contains("googlevideo.com/videoplayback")) return true
    if (low.contains("drive.usercontent.google.com/download")) return true
    if (low.contains("telesco.pe") || low.contains("cdn-telegram.org")) return true
    if (low.contains(".m3u8") || low.contains(".mp4") || low.contains(".webm") || low.contains(".mkv")) return true
    return low.contains("/pl/") || low.contains("master.txt") || low.contains("playlist.txt") ||
        low.contains("index.txt") || low.contains("/hls/") || low.contains("manifest.m3u") ||
        low.contains("/m3u8/") || low.contains("m3u8=") || low.contains("m3u8-proxy") ||
        low.contains("/proxy?url=")
}

private fun isStaticUiOrTrackingUrl(url: String): Boolean {
    val low = url.lowercase()
    if (isBlockedAdUrl(low)) return true
    val path = low.substringBefore("?").substringBefore("#")
    if (path.endsWith(".woff") || path.endsWith(".woff2") || path.endsWith(".ttf") || path.endsWith(".otf") ||
        path.endsWith(".svg") || path.endsWith(".ico") || path.endsWith(".gif") || path.endsWith(".map") ||
        path.endsWith(".vtt") || path.endsWith(".srt") || path.endsWith(".sub")
    ) return true
    val ignoreHosts = listOf(
        "fonts.googleapis.com", "fonts.gstatic.com", "cdnjs.cloudflare.com", "cdn.jsdelivr.net",
        "unpkg.com", "image.tmdb.org", "imdb.com", "gravatar.com", "challenges.cloudflare.com",
        "recaptcha.net", "gstatic.com", "sentry.io", "newrelic.com"
    )
    return ignoreHosts.any { low.contains(it) }
}

private fun isLikelySegmentMediaUrl(url: String): Boolean {
    val low = url.lowercase()
    val path = low.substringBefore("?").substringBefore("#")
    if (path.endsWith(".ts") || path.endsWith(".m4s") || path.endsWith(".m4a") ||
        path.endsWith(".m4v") || path.endsWith(".aac") || path.endsWith(".fmp4") || path.endsWith(".mpd")
    ) return true
    val lastSeg = path.substringAfterLast('/')
    return Regex("""^(?:seg|chunk|frag|part|media)[_-]?\d+""").containsMatchIn(lastSeg)
}

private fun isDirectNativeMp4Url(url: String): Boolean {
    val low = url.lowercase()
    if (isBlockedAdUrl(low) || isJunkStreamUrl(low)) return false
    // Keep HLS (.m3u8) inside Chromium WebView's hardware HLS.js/MSE engine so tokenized/CORS playlists never stall!
    if (low.contains(".m3u8")) return false
    if (low.contains("googlevideo.com/videoplayback")) return true
    val pathOnly = low.substringBefore('?').substringBefore('#')
    return pathOnly.endsWith(".mp4") || pathOnly.endsWith(".webm") || pathOnly.endsWith(".mkv")
}

private fun isSourceWebPageUrl(url: String, sourceBaseUrl: String): Boolean {
    return DooPlayMoviesRepository.isSourceWebsiteUrl(url, sourceBaseUrl)
}

private const val OMNI_WEBVIEW_SECURITY_SHIELD_JS = """
(function() {
    if (window.__omniSecShieldInstalled) return;
    window.__omniSecShieldInstalled = true;
    // 1. Authentic browser fingerprint shim (reduces false-positive bot checks on legitimate streaming hosts)
    try {
        Object.defineProperty(navigator, 'webdriver', { get: function() { return false; }, configurable: true });
    } catch(e) {}
    try {
        if (!navigator.languages || navigator.languages.length === 0) {
            Object.defineProperty(navigator, 'languages', { get: function() { return ['he-IL', 'he', 'en-US', 'en']; }, configurable: true });
        }
    } catch(e) {}
    try {
        if (!window.chrome) { window.chrome = { runtime: {}, app: {} }; }
    } catch(e) {}
    try {
        var __omniHost = (location.hostname || '').toLowerCase();
        if (__omniHost.indexOf('drive.google.com') !== -1 || __omniHost.indexOf('docs.google.com') !== -1) {
            Object.defineProperty(navigator, 'platform', { get: function() { return 'Win32'; }, configurable: true });
            Object.defineProperty(navigator, 'userAgentData', {
                get: function() {
                    return {
                        brands: [
                            { brand: 'Chromium', version: '131' },
                            { brand: 'Google Chrome', version: '131' },
                            { brand: 'Not_A Brand', version: '24' }
                        ],
                        mobile: false,
                        platform: 'Windows',
                        getHighEntropyValues: function() {
                            return Promise.resolve({
                                architecture: 'x86',
                                mobile: false,
                                model: '',
                                platform: 'Windows',
                                platformVersion: '15.0.0',
                                uaFullVersion: '131.0.0.0'
                            });
                        }
                    };
                },
                configurable: true
            });
        }
    } catch(e) {}
    // 2. Neutralize anti-adblock detection flags so streams never show "Disable AdBlock" nags
    try {
        window.canRunAds = true;
        window.isAdBlockActive = false;
        window.adblock = false;
        window.adBlockEnabled = false;
        window.DisableDevtool = function() {};
    } catch(e) {}
    // 3. Block popups & popunders
    try {
        window.open = function() {
            try { if (window.__omniReportAdBlocked) window.__omniReportAdBlocked(); } catch(err) {}
            return null;
        };
    } catch(e) {}
    try {
        window.alert = function() {};
        window.confirm = function() { return false; };
        window.prompt = function() { return null; };
    } catch(e) {}
    try {
        if (navigator && typeof navigator.sendBeacon === 'function') {
            navigator.sendBeacon = function() { return true; };
        }
    } catch(e) {}
    try {
        if (window.Notification) {
            window.Notification.requestPermission = function() { return Promise.resolve('denied'); };
            Object.defineProperty(window.Notification, 'permission', { get: function() { return 'denied'; } });
        }
    } catch(e) {}
    try {
        if (navigator && navigator.serviceWorker) {
            navigator.serviceWorker.register = function() { return Promise.reject(new Error('blocked')); };
            if (typeof navigator.serviceWorker.getRegistrations === 'function') {
                navigator.serviceWorker.getRegistrations().then(function(regs) {
                    for (var i = 0; i < regs.length; i++) { regs[i].unregister(); }
                }).catch(function(){});
            }
        }
    } catch(e) {}
    try {
        if (navigator && navigator.geolocation) {
            navigator.geolocation.getCurrentPosition = function(_, err) { if (err) err({ code: 1, message: 'denied' }); };
            navigator.geolocation.watchPosition = function(_, err) { if (err) err({ code: 1, message: 'denied' }); return -1; };
        }
    } catch(e) {}
    try {
        if (navigator && navigator.clipboard) {
            navigator.clipboard.writeText = function() { return Promise.reject(new Error('blocked')); };
            navigator.clipboard.readText = function() { return Promise.reject(new Error('blocked')); };
        }
    } catch(e) {}
    try {
        window.RTCPeerConnection = undefined;
        window.webkitRTCPeerConnection = undefined;
        window.mozRTCPeerConnection = undefined;
    } catch(e) {}
    try {
        var origAnchorClick = HTMLAnchorElement.prototype.click;
        var badExts = ['.apk', '.xapk', '.apks', '.exe', '.msi', '.sh', '.bat', '.zip', '.rar', '.7z', '.dex', '.jar'];
        HTMLAnchorElement.prototype.click = function() {
            var hasDl = this.hasAttribute && this.hasAttribute('download');
            var href = (this.getAttribute && this.getAttribute('href')) || '';
            var target = ((this.getAttribute && this.getAttribute('target')) || '').toLowerCase();
            var pathLow = href.split('?')[0].split('#')[0].toLowerCase();
            var isBadExt = false;
            for (var i = 0; i < badExts.length; i++) {
                if (pathLow.slice(-badExts[i].length) === badExts[i]) { isBadExt = true; break; }
            }
            if (hasDl || target === '_blank' || isBadExt) {
                return;
            }
            return origAnchorClick.apply(this, arguments);
        };
    } catch(e) {}
})();
"""

private fun buildCleanEmbedBridgeJs(initialResumeSec: Long, sessionToken: Int, bridgeSecret: String, isSeries: Boolean = false): String {
    val safeSecret = bridgeSecret.replace("'", "")
    val isSeriesJs = if (isSeries) "true" else "false"
    return OMNI_WEBVIEW_SECURITY_SHIELD_JS + """
    (function() {
        var SESSION = $sessionToken;
        var SECRET = '$safeSecret';
        var IS_SERIES = $isSeriesJs;
        var lastReportedUrl = window.location.href || '';
        var lastReportedSE = '';
        if (window.__omniCinemaSession === SESSION) return;
        window.__omniCinemaSession = SESSION;
        var resumed = false;
        var reportedSrc = '';
        var reportedError = false;
        var reportedHealthy = false;
        var reportedSubframes = {};
        var reportedPerfUrls = {};
        var firstSeenTime = -1;
        var ticks = 0;
        var pureVideoMode = false;
        var pureVideoFit = 'contain';
        var sentServerSubKeys = {};

        function fmtVttTs(sec) {
            var s = Math.max(0, Number(sec) || 0);
            var h = Math.floor(s / 3600);
            var m = Math.floor((s % 3600) / 60);
            var ss = Math.floor(s % 60);
            var ms = Math.floor((s - Math.floor(s)) * 1000);
            function pad2(n) { return n < 10 ? ('0' + n) : ('' + n); }
            function pad3(n) { return n < 10 ? ('00' + n) : (n < 100 ? ('0' + n) : ('' + n)); }
            return pad2(h) + ':' + pad2(m) + ':' + pad2(ss) + '.' + pad3(ms);
        }

        function guessLangFromUrlOrText(u, txt) {
            var ul = (u || '').toLowerCase();
            if (/[\u0590-\u05FF]/.test((txt || '').slice(0, 1500))) return 'he';
            if (ul.indexOf('/he') !== -1 || ul.indexOf('.he.') !== -1 || ul.indexOf('heb') !== -1 || ul.indexOf('iw') !== -1) return 'he';
            if (ul.indexOf('/en') !== -1 || ul.indexOf('.en.') !== -1 || ul.indexOf('eng') !== -1) return 'en';
            return 'auto';
        }

        function reportRawServerSubText(srcUrl, rawText, explicitLabel, explicitLang, isShowing) {
            try {
                if (!rawText || typeof rawText !== 'string' || rawText.length < 30 || rawText.length > 1500000) return;
                if (!window.OmniCinemaBridge || !window.OmniCinemaBridge.onServerSubtitlePayload) return;
                var head = rawText.replace(/^\uFEFF/, '').trimStart().slice(0, 400);
                var looksVtt = head.indexOf('WEBVTT') === 0 || head.indexOf('-->') !== -1 || rawText.slice(0, 1200).indexOf('-->') !== -1;
                if (!looksVtt) return;
                if (rawText.slice(0, 1800).toLowerCase().indexOf('#xywh=') !== -1) return;
                var lang = explicitLang || guessLangFromUrlOrText(srcUrl, rawText);
                var lbl = explicitLabel || (lang === 'he' ? 'עברית (כתוביות מהשרת)' : 'כתוביות מהשרת');
                var key = (isShowing ? 'S:' : 'H:') + lbl + '|' + lang + '|' + rawText.length;
                if (sentServerSubKeys[key]) return;
                sentServerSubKeys[key] = true;
                window.OmniCinemaBridge.onServerSubtitlePayload(SECRET, SESSION, lbl, lang, !!isShowing, rawText);
            } catch(e) {}
        }

        // Passive read-only sniffer for server subtitle payloads fetched via fetch() or XHR (catches Blob/obfuscated/CORS subs!)
        try {
            if (!window.__omniSubFetchHooked && typeof window.fetch === 'function') {
                window.__omniSubFetchHooked = true;
                var origFetch = window.fetch;
                window.fetch = function(input, init) {
                    var reqUrl = (typeof input === 'string') ? input : ((input && input.url) ? input.url : '');
                    var p = origFetch.apply(this, arguments);
                    try {
                        var low = (reqUrl || '').toLowerCase();
                        var skip = low.indexOf('sprite') !== -1 || low.indexOf('thumb') !== -1 || low.indexOf('storyboard') !== -1 ||
                            low.indexOf('.ts') !== -1 || low.indexOf('.m4s') !== -1 || low.indexOf('.mp4') !== -1 ||
                            low.indexOf('.jpg') !== -1 || low.indexOf('.png') !== -1 || low.indexOf('.webp') !== -1 || low.indexOf('.js') !== -1;
                        if (!skip && p && typeof p.then === 'function') {
                            p.then(function(resp) {
                                try {
                                    if (!resp || !resp.ok) return;
                                    var ct = ((resp.headers && resp.headers.get && resp.headers.get('content-type')) || '').toLowerCase();
                                    var urlHintsSub = low.indexOf('.vtt') !== -1 || low.indexOf('.srt') !== -1 || low.indexOf('subtitle') !== -1 ||
                                        low.indexOf('/sub') !== -1 || low.indexOf('caption') !== -1 || low.indexOf('wizdom') !== -1 || low.indexOf('wyzie') !== -1;
                                    var ctHintsSub = ct.indexOf('vtt') !== -1 || ct.indexOf('subrip') !== -1 || ct.indexOf('srt') !== -1 ||
                                        (ct.indexOf('text/plain') !== -1 && urlHintsSub);
                                    if (urlHintsSub || ctHintsSub) {
                                        resp.clone().text().then(function(t) {
                                            reportRawServerSubText(reqUrl, t, '', '', true);
                                        }).catch(function(){});
                                    }
                                } catch(e) {}
                            }).catch(function(){});
                        }
                    } catch(e) {}
                    return p;
                };
            }
            if (!window.__omniSubXhrHooked && window.XMLHttpRequest) {
                window.__omniSubXhrHooked = true;
                var origOpen = XMLHttpRequest.prototype.open;
                var origSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open = function(m, u) {
                    this.__omniXhrUrl = (typeof u === 'string') ? u : '';
                    return origOpen.apply(this, arguments);
                };
                XMLHttpRequest.prototype.send = function() {
                    try {
                        var xhr = this;
                        var u = (xhr.__omniXhrUrl || '').toLowerCase();
                        var urlHints = u.indexOf('.vtt') !== -1 || u.indexOf('.srt') !== -1 || u.indexOf('subtitle') !== -1 ||
                            u.indexOf('/sub') !== -1 || u.indexOf('caption') !== -1 || u.indexOf('wizdom') !== -1 || u.indexOf('wyzie') !== -1;
                        var skip = u.indexOf('sprite') !== -1 || u.indexOf('thumb') !== -1 || u.indexOf('storyboard') !== -1;
                        if (urlHints && !skip) {
                            xhr.addEventListener('load', function() {
                                try {
                                    if (xhr.status >= 200 && xhr.status < 300 && (!xhr.responseType || xhr.responseType === 'text')) {
                                        reportRawServerSubText(xhr.__omniXhrUrl, xhr.responseText || '', '', '', true);
                                    }
                                } catch(e) {}
                            });
                        }
                    } catch(e) {}
                    return origSend.apply(this, arguments);
                };
            }
        } catch(e) {}

        // 1. Ironclad Anti-Popup & Anti-Ad-Overlay Shield
        try {
            window.open = function() { return null; };
            if (window.top === window) {
                document.addEventListener('click', function(ev) {
                    var el = ev.target;
                    while (el && el !== document.body) {
                        if (el.tagName === 'A') {
                            var href = el.getAttribute('href') || '';
                            var target = (el.getAttribute('target') || '').toLowerCase();
                            if (target === '_blank' || (href.indexOf('http') === 0 && href.indexOf(location.hostname) === -1)) {
                                ev.preventDefault();
                                ev.stopImmediatePropagation();
                                return false;
                            }
                        }
                        el = el.parentElement;
                    }
                }, true);
            }
        } catch(e) {}

        var lastBotState = '';
        window.__omniReportAdBlocked = function() {
            try {
                if (window.OmniCinemaBridge && window.OmniCinemaBridge.onAdBlocked) {
                    window.OmniCinemaBridge.onAdBlocked(SECRET);
                }
            } catch(e) {}
        };

        function injectCosmeticAdShieldCss(doc) {
            if (!doc || doc.getElementById('__omni_adblock_css')) return;
            try {
                var hostLow = (doc.location && doc.location.hostname || '').toLowerCase();
                if (hostLow.indexOf('drive.google.com') !== -1 || hostLow.indexOf('docs.google.com') !== -1 || hostLow.indexOf('cloudflare') !== -1) return;
                var st = doc.createElement('style');
                st.id = '__omni_adblock_css';
                st.textContent =
                    'ins.adsbygoogle, [id*="popunder" i], [class*="popunder" i], [id*="ad-overlay" i], [class*="ad-overlay" i], ' +
                    '[class*="ad-banner" i], [id*="ad-banner" i], [class*="sticky-ad" i], [class*="floating-ad" i], ' +
                    '[class*="adblock-modal" i], [id*="adblock-modal" i], [class*="anti-adblock" i], [id*="anti-adblock" i], ' +
                    '.ima-ad-container, .jw-ad-label, .vjs-ad-overlay, a[target="_blank"][style*="fixed"] ' +
                    '{ display: none !important; visibility: hidden !important; opacity: 0 !important; pointer-events: none !important; }';
                (doc.head || doc.documentElement).appendChild(st);
            } catch(e) {}
        }

        function autoSkipVideoAds() {
            try {
                var docs = collectDocs();
                for (var d = 0; d < docs.length; d++) {
                    var doc = docs[d];
                    // 1. Auto-click standard Skip Ad / Close Ad Overlay buttons
                    var skipSelectors = '.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .jw-skip, .vjs-skip-ad-button, [class*="skip-ad" i], [id*="skip-ad" i], [class*="ad-skip" i], [class*="ad-close" i], [aria-label*="Skip Ad" i]';
                    var skipBtns = doc.querySelectorAll(skipSelectors);
                    for (var s = 0; s < skipBtns.length; s++) {
                        var b = skipBtns[s];
                        var r = b.getBoundingClientRect();
                        if (r.width > 4 && r.height > 4) {
                            try { b.click(); window.__omniReportAdBlocked(); } catch(e) {}
                        }
                    }
                    // 2. Fast-forward & mute short ad <video> elements inside ad containers (VAST / IMA / pre-roll)
                    var adContainers = doc.querySelectorAll('.ima-ad-container, .ad-showing, .vjs-ad-playing, .jw-flag-ads, [class*="preroll" i], [class*="vast-ad" i]');
                    for (var c = 0; c < adContainers.length; c++) {
                        var adVids = adContainers[c].querySelectorAll('video');
                        for (var av = 0; av < adVids.length; av++) {
                            var vAd = adVids[av];
                            if (isFinite(vAd.duration) && vAd.duration > 0 && vAd.duration <= 95 && vAd.currentTime < vAd.duration - 0.3) {
                                try {
                                    vAd.muted = true;
                                    vAd.currentTime = vAd.duration;
                                    window.__omniReportAdBlocked();
                                } catch(e) {}
                            }
                        }
                    }
                }
            } catch(e) {}
        }

        function detectBotChallenge() {
            try {
                var titleLow = (document.title || '').toLowerCase();
                var bodyLow = ((document.body && document.body.innerText) ? document.body.innerText : '').toLowerCase();
                var hasTurnstile = !!document.querySelector('iframe[src*="challenges.cloudflare.com"], iframe[src*="hcaptcha"], iframe[src*="recaptcha"], .cf-turnstile, #cf-turnstile, .g-recaptcha, .h-captcha');
                var isCfAuto = titleLow.indexOf('just a moment') !== -1 ||
                    titleLow.indexOf('attention required') !== -1 ||
                    titleLow.indexOf('ddos-guard') !== -1 ||
                    bodyLow.indexOf('checking your browser') !== -1 ||
                    bodyLow.indexOf('checking if the site connection is secure') !== -1 ||
                    bodyLow.indexOf('please wait while we verify') !== -1;
                var isHumanCheck = hasTurnstile ||
                    bodyLow.indexOf('verify you are human') !== -1 ||
                    bodyLow.indexOf('confirm you are human') !== -1 ||
                    bodyLow.indexOf('complete the security check') !== -1 ||
                    bodyLow.indexOf('i am not a robot') !== -1;
                if (isHumanCheck) return 'interactive';
                if (isCfAuto) return 'auto';
            } catch(e) {}
            return '';
        }

        function scrubAdOverlays() {
            try {
                var hostLow = (location.hostname || '').toLowerCase();
                if (hostLow.indexOf('drive.google.com') !== -1 || hostLow.indexOf('docs.google.com') !== -1 || hostLow.indexOf('googleusercontent.com') !== -1 || hostLow.indexOf('cloudflare') !== -1) {
                    return;
                }
                var docs = collectDocs();
                for (var d = 0; d < docs.length; d++) {
                    injectCosmeticAdShieldCss(docs[d]);
                }
                var removedAny = 0;
                var badEls = document.querySelectorAll('ins.adsbygoogle, [id*="popunder" i], [class*="popunder" i], [id*="ad-overlay" i], [class*="ad-overlay" i], [class*="adblock-modal" i], [id*="adblock-modal" i], [class*="anti-adblock" i], a[target="_blank"][style*="fixed"]');
                for (var i = 0; i < badEls.length; i++) {
                    badEls[i].remove();
                    removedAny++;
                }
                var tinyFrames = document.querySelectorAll('iframe');
                for (var tf = 0; tf < tinyFrames.length; tf++) {
                    var fSrc = (tinyFrames[tf].src || '').toLowerCase();
                    if (fSrc.indexOf('cloudflare') !== -1 || fSrc.indexOf('captcha') !== -1) continue;
                    var tr = tinyFrames[tf].getBoundingClientRect();
                    if ((tr.width > 0 && tr.width <= 3 && tr.height > 0 && tr.height <= 3) || tinyFrames[tf].style.display === 'none') {
                        tinyFrames[tf].remove();
                        removedAny++;
                    }
                }
                // Remove invisible click-trap full-screen overlays covering the player
                var fixeds = document.querySelectorAll('div[style*="fixed"], a[style*="fixed"], div[style*="absolute"]');
                var vw = window.innerWidth || 800;
                var vh = window.innerHeight || 450;
                for (var j = 0; j < fixeds.length; j++) {
                    var node = fixeds[j];
                    if (node.querySelector('video, iframe, button, input, svg')) continue;
                    var cs = window.getComputedStyle(node);
                    var z = parseInt(cs.zIndex || '0', 10);
                    if (z >= 999) {
                        var rect = node.getBoundingClientRect();
                        var txt = (node.innerText || '').trim();
                        var op = parseFloat(cs.opacity || '1');
                        if (rect.width >= vw * 0.65 && rect.height >= vh * 0.65 && (txt.length < 4 || op < 0.08)) {
                            node.style.pointerEvents = 'none';
                            node.style.display = 'none';
                            removedAny++;
                        }
                    }
                }
                if (removedAny > 0) window.__omniReportAdBlocked();
                autoSkipVideoAds();
            } catch(e) {}
        }

        function collectDocs() {
            var docs = [document];
            try {
                var frames = document.querySelectorAll('iframe');
                for (var i = 0; i < frames.length; i++) {
                    try {
                        if (frames[i].contentDocument) docs.push(frames[i].contentDocument);
                    } catch(e) {}
                }
            } catch(e) {}
            return docs;
        }

        function collectVideosFromRoot(root, out) {
            try {
                var vids = root.querySelectorAll('video');
                for (var i = 0; i < vids.length; i++) out.push(vids[i]);
                var nodes = root.querySelectorAll('*');
                for (var s = 0; s < nodes.length && s < 250; s++) {
                    if (nodes[s].shadowRoot) collectVideosFromRoot(nodes[s].shadowRoot, out);
                }
            } catch(e) {}
        }

        function findVideo() {
            var docs = collectDocs();
            var vids = [];
            for (var d = 0; d < docs.length; d++) {
                collectVideosFromRoot(docs[d], vids);
            }
            var best = null;
            for (var i = 0; i < vids.length; i++) {
                var cand = vids[i];
                var score = ((cand.videoWidth || 0) > 0 ? 1000 : 0) + (cand.readyState || 0) * 100 + (isFinite(cand.duration) && cand.duration > 5 ? 500 : 0);
                var bestScore = best ? (((best.videoWidth || 0) > 0 ? 1000 : 0) + (best.readyState || 0) * 100 + (isFinite(best.duration) && best.duration > 5 ? 500 : 0)) : -1;
                if (score >= bestScore) best = cand;
            }
            return best;
        }

        function reportVideoStateImmediate(v) {
            if (!v || !window.OmniCinemaBridge || window.__omniCinemaSession !== SESSION) return;
            try {
                var dur = (isFinite(v.duration) && v.duration > 0) ? v.duration : 0;
                var curT = v.currentTime || 0;
                var rs = v.readyState || 0;
                var vw = v.videoWidth || 0;
                var vh = v.videoHeight || 0;
                var hasFrame = (vw > 0 && vh > 0);
                window.OmniCinemaBridge.onVideoState(
                    SECRET,
                    SESSION,
                    !v.paused && !v.ended,
                    Math.floor(curT),
                    Math.floor(dur),
                    '',
                    hasFrame && rs >= 2,
                    !hasFrame || rs < 3
                );
            } catch(e) {}
        }

        function hookVideoPlayPauseEvents(v) {
            if (!v || v.__omniPlayStateHooked === SESSION) return;
            v.__omniPlayStateHooked = SESSION;
            var onEv = function() { reportVideoStateImmediate(v); };
            try {
                v.addEventListener('play', onEv, true);
                v.addEventListener('playing', onEv, true);
                v.addEventListener('pause', onEv, true);
                v.addEventListener('ended', onEv, true);
            } catch(e) {}
        }

        function hasCrossOriginPlayerFrame() {
            try {
                var frames = document.querySelectorAll('iframe');
                for (var i = 0; i < frames.length; i++) {
                    var r = frames[i].getBoundingClientRect();
                    var fs = (frames[i].src || frames[i].getAttribute('data-src') || '').toLowerCase();
                    if (r.width > 120 && r.height > 80 && fs.indexOf('cloudflare') === -1 && fs.indexOf('challenge') === -1) {
                        try {
                            var _d = frames[i].contentDocument;
                            if (!_d) return true;
                        } catch(e) {
                            return true;
                        }
                    }
                }
            } catch(e) {}
            return false;
        }

        function hasPlayerSurface() {
            var v = findVideo();
            if (v) return true;
            var frames = document.querySelectorAll('iframe');
            for (var i = 0; i < frames.length; i++) {
                var r = frames[i].getBoundingClientRect();
                var fs = (frames[i].src || frames[i].getAttribute('data-src') || '').toLowerCase();
                if (r.width > 120 && r.height > 80 && fs.indexOf('cloudflare') === -1 && fs.indexOf('challenge') === -1) {
                    return true;
                }
            }
            var bodyLen = (document.body && document.body.innerHTML) ? document.body.innerHTML.trim().length : 0;
            var btns = document.querySelectorAll('button, svg, canvas').length;
            return bodyLen > 240 && btns >= 1;
        }

        function detectDeadServerError() {
            var v = findVideo();
            if (v && ((v.readyState || 0) >= 2 || (isFinite(v.duration) && v.duration > 5))) return '';
            var docs = collectDocs();
            var combinedParts = [];
            for (var d = 0; d < docs.length; d++) {
                try {
                    if (docs[d].title) combinedParts.push(docs[d].title);
                    if (docs[d].body) {
                        if (docs[d].body.innerText) combinedParts.push(docs[d].body.innerText);
                        var rawTxt = (docs[d].body.textContent || '').replace(/\s+/g, ' ').trim();
                        if (rawTxt && rawTxt.length < 4000) combinedParts.push(rawTxt);
                    }
                    // Also inspect open shadow roots
                    var allNodes = docs[d].querySelectorAll('*');
                    for (var s = 0; s < allNodes.length && s < 250; s++) {
                        if (allNodes[s].shadowRoot && allNodes[s].shadowRoot.textContent) {
                            combinedParts.push(allNodes[s].shadowRoot.textContent);
                        }
                    }
                } catch(e) {}
            }
            var combined = combinedParts.join(' ').replace(/\s+/g, ' ').toLowerCase();
            var hardErrors = [
                'connection timed out', 'error code 522', 'error code 521', 'error code 520',
                'error code 523', 'error code 524', 'error code 502', 'error code 503', 'error code 504',
                '522: connection timed out', '521: web server is down', '502 bad gateway',
                '504 gateway', 'host error', 'origin is unreachable', 'web server is down',
                'visit cloudflare.com for more information', 'this site can\'t be reached',
                'err_connection_timed_out', 'err_name_not_resolved', 'err_connection_refused',
                'we couldn\'t find this content', 'couldn\'t find this content',
                'could not find this content', 'please check back another time',
                'this content is unavailable', 'this media is unavailable',
                'this movie is not available', 'this video is unavailable',
                'media not found', 'movie not found', 'video not found', 'not found!',
                'no sources found', 'no streams found', 'no servers found', 'source not found',
                'file was deleted', 'content not available', 'not available right now',
                'disable adblock', 'adblocker detected'
            ];
            for (var i = 0; i < hardErrors.length; i++) {
                if (combined.indexOf(hardErrors[i]) !== -1) return hardErrors[i];
            }
            if (!hasPlayerSurface()) {
                var mediaErrors = [
                    '404 not found', 'page not found', 'file not found', '404 error', 'something went wrong', 'error 404', 'error 500'
                ];
                for (var k = 0; k < mediaErrors.length; k++) {
                    if (combined.indexOf(mediaErrors[k]) !== -1) return mediaErrors[k];
                }
            }
            return '';
        }

        window.__omniVideoCtrl = {
            toggle: function() {
                var v = findVideo();
                if (!v) return 'no_video';
                hookVideoPlayPauseEvents(v);
                if (v.paused || v.ended) {
                    try { var pr = v.play(); if (pr && pr.catch) pr.catch(function(){}); } catch(e) {}
                    reportVideoStateImmediate(v);
                    return 'ok_playing';
                } else {
                    v.pause();
                    reportVideoStateImmediate(v);
                    return 'ok_paused';
                }
            },
            play: function() {
                var v = findVideo();
                if (!v) return 'no_video';
                hookVideoPlayPauseEvents(v);
                try { var pr = v.play(); if (pr && pr.catch) pr.catch(function(){}); } catch(e) {}
                reportVideoStateImmediate(v);
                return 'ok_playing';
            },
            pause: function() {
                var v = findVideo();
                if (!v) return 'no_video';
                hookVideoPlayPauseEvents(v);
                v.pause();
                reportVideoStateImmediate(v);
                return 'ok_paused';
            },
            setMuted: function(m) {
                var v = findVideo();
                if (!v) return 'no_video';
                v.muted = !!m;
                return 'ok';
            },
            seekBy: function(d) {
                var v = findVideo();
                if (!v) return 'no_video';
                v.currentTime = Math.max(0, (v.currentTime || 0) + d);
                return 'ok';
            },
            seekTo: function(s) {
                var v = findVideo();
                if (!v) return 'no_video';
                v.currentTime = Math.max(0, s);
                return 'ok';
            },
            setSpeed: function(sp) {
                var v = findVideo();
                if (!v) return 'no_video';
                v.playbackRate = sp;
                return 'ok';
            },
            setFit: function(fit) {
                pureVideoFit = fit || 'contain';
                var v = findVideo();
                if (!v) return 'no_video';
                try {
                    v.style.setProperty('object-fit', pureVideoFit, 'important');
                    v.style.setProperty('width', '100%', 'important');
                    v.style.setProperty('height', '100%', 'important');
                } catch(e) {
                    v.style.objectFit = pureVideoFit; v.style.width = '100%'; v.style.height = '100%';
                }
                if (pureVideoMode) applyPureVideoIsolation();
                return 'ok';
            },
            setPureVideoMode: function(enabled, fit) {
                pureVideoMode = !!enabled;
                if (fit) pureVideoFit = fit;
                applyPureVideoIsolation();
                return 'ok';
            }
        };

        function ensureDriveCleanViewport() {
            try {
                var h = (location.hostname || '').toLowerCase();
                if (h.indexOf('drive.google.com') === -1 && h.indexOf('docs.google.com') === -1) return;
                // Only hide Drive's top-right Pop-out button; NEVER touch viewport meta or html/body layout!
                if (!document.getElementById('__omni_drive_base_css')) {
                    var bst = document.createElement('style');
                    bst.id = '__omni_drive_base_css';
                    bst.textContent =
                        '.ndfHFb-c4YZDc-Wrql6b, [aria-label="Pop-out"], [data-tooltip="Pop-out"], [aria-label*="חלון חדש"]{display:none !important;visibility:hidden !important;pointer-events:none !important;}';
                    (document.head || document.documentElement).appendChild(bst);
                }
            } catch(e) {}
        }

        function clearPureVideoFromDoc(doc) {
            if (!doc) return;
            try {
                var st = doc.getElementById('__omni_pure_video_css');
                if (st) st.remove();
                var marked = doc.querySelectorAll('[data-omni-pure-video], [data-omni-pure-anc], [data-omni-pure-frame]');
                for (var i = 0; i < marked.length; i++) {
                    marked[i].removeAttribute('data-omni-pure-video');
                    marked[i].removeAttribute('data-omni-pure-anc');
                    marked[i].removeAttribute('data-omni-pure-frame');
                }
            } catch(e) {}
        }

        function getParentCrossingShadow(el) {
            if (!el) return null;
            if (el.parentElement) return el.parentElement;
            try {
                var root = el.getRootNode ? el.getRootNode() : null;
                if (root && root.host) return root.host;
            } catch(e) {}
            return null;
        }

        function markAncestorsSafe(el, stopEl) {
            var p = getParentCrossingShadow(el);
            var guard = 0;
            while (p && p !== stopEl && guard < 40) {
                try { p.setAttribute('data-omni-pure-anc', '1'); } catch(e) {}
                p = getParentCrossingShadow(p);
                guard++;
            }
        }

        function injectStyleIntoRoot(root, cssText) {
            if (!root) return;
            try {
                var target = root.head || root;
                var st = root.querySelector ? root.querySelector('#__omni_pure_video_css') : null;
                if (!st) {
                    st = document.createElement('style');
                    st.id = '__omni_pure_video_css';
                    target.appendChild(st);
                }
                if (st.textContent !== cssText) st.textContent = cssText;
            } catch(e) {}
        }

        function applyPureVideoIsolation() {
            ensureDriveCleanViewport();
            var docs = collectDocs();
            if (!pureVideoMode) {
                for (var c = 0; c < docs.length; c++) clearPureVideoFromDoc(docs[c]);
                return;
            }
            var v = findVideo();
            if (!v) return;
            try {
                v.controls = false;
                v.removeAttribute('controls');
                v.style.setProperty('position', 'fixed', 'important');
                v.style.setProperty('inset', '0px', 'important');
                v.style.setProperty('top', '0px', 'important');
                v.style.setProperty('left', '0px', 'important');
                v.style.setProperty('width', '100vw', 'important');
                v.style.setProperty('height', '100vh', 'important');
                v.style.setProperty('max-width', '100vw', 'important');
                v.style.setProperty('max-height', '100vh', 'important');
                v.style.setProperty('object-fit', pureVideoFit || 'contain', 'important');
                v.style.setProperty('background', '#000', 'important');
                v.style.setProperty('opacity', '1', 'important');
                v.style.setProperty('visibility', 'visible', 'important');
                v.style.setProperty('display', 'block', 'important');
                v.style.setProperty('transform', 'none', 'important');
                v.style.setProperty('z-index', '2147483647', 'important');
            } catch(e) {}

            var vDoc = v.ownerDocument || document;
            var vRoot = (v.getRootNode && v.getRootNode() !== vDoc) ? v.getRootNode() : null;
            try {
                v.setAttribute('data-omni-pure-video', '1');
                markAncestorsSafe(v, vDoc.documentElement);
                var pureCss =
                    'html,body{background:#000 !important;margin:0 !important;padding:0 !important;width:100vw !important;height:100vh !important;overflow:hidden !important;}' +
                    '[data-omni-pure-anc="1"]{opacity:1 !important;visibility:visible !important;transform:none !important;filter:none !important;clip-path:none !important;overflow:visible !important;z-index:auto !important;}' +
                    '[role="toolbar"], [role="slider"], .ndfHFb-c4YZDc-Wrql6b, .ytp-chrome-bottom, .ytp-chrome-top, .ytp-gradient-bottom, .ytp-gradient-top, .vjs-control-bar, .vjs-big-play-button {display:none !important;opacity:0 !important;visibility:hidden !important;pointer-events:none !important;}' +
                    'video[data-omni-pure-video="1"]{position:fixed !important;inset:0 !important;top:0 !important;left:0 !important;width:100vw !important;height:100vh !important;max-width:100vw !important;max-height:100vh !important;object-fit:' + (pureVideoFit || 'contain') + ' !important;background:#000 !important;opacity:1 !important;visibility:visible !important;display:block !important;transform:none !important;z-index:2147483647 !important;}';
                injectStyleIntoRoot(vDoc, pureCss);
                if (vRoot) injectStyleIntoRoot(vRoot, pureCss);
            } catch(e) {}

            if (vDoc !== document) {
                try {
                    var frames = document.querySelectorAll('iframe');
                    var hostFrame = null;
                    for (var f = 0; f < frames.length; f++) {
                        try {
                            if (frames[f].contentDocument === vDoc) { hostFrame = frames[f]; break; }
                        } catch(e) {}
                    }
                    if (hostFrame) {
                        hostFrame.setAttribute('data-omni-pure-frame', '1');
                        markAncestorsSafe(hostFrame, document.documentElement);
                        var topCss =
                            'html,body{background:#000 !important;margin:0 !important;padding:0 !important;width:100vw !important;height:100vh !important;overflow:hidden !important;}' +
                            '[data-omni-pure-anc="1"]{opacity:1 !important;visibility:visible !important;transform:none !important;z-index:auto !important;}' +
                            '.ndfHFb-c4YZDc-Wrql6b, [role="toolbar"]{display:none !important;visibility:hidden !important;}' +
                            'iframe[data-omni-pure-frame="1"]{position:fixed !important;inset:0 !important;top:0 !important;left:0 !important;width:100vw !important;height:100vh !important;border:0 !important;margin:0 !important;padding:0 !important;background:#000 !important;opacity:1 !important;visibility:visible !important;z-index:2147483647 !important;}';
                        injectStyleIntoRoot(document, topCss);
                    }
                } catch(e) {}
            }
        }

        ensureDriveCleanViewport();
        scrubAdOverlays();

        // In-Player Next Episode & Season/Episode Switch Detection for TV Series
        if (IS_SERIES && window.OmniCinemaBridge) {
            function reportUrlChange(u) {
                if (!u || typeof u !== 'string') return;
                if (u === lastReportedUrl) return;
                lastReportedUrl = u;
                try {
                    if (window.OmniCinemaBridge.onEpisodeNavigated) {
                        window.OmniCinemaBridge.onEpisodeNavigated(SECRET, SESSION, u);
                    }
                } catch(e) {}
            }
            function reportExplicitSE(s, e) {
                var sn = parseInt(s, 10) || 0;
                var en = parseInt(e, 10) || 0;
                if (sn >= 1 && sn <= 60 && en >= 1 && en <= 999) {
                    var key = sn + ':' + en;
                    if (key !== lastReportedSE) {
                        lastReportedSE = key;
                        try {
                            if (window.OmniCinemaBridge.onEpisodeChanged) {
                                window.OmniCinemaBridge.onEpisodeChanged(SECRET, SESSION, sn, en);
                            }
                        } catch(err) {}
                    }
                }
            }
            // 1. Intercept SPA History API (VidFast, Videasy, VidLink, VidPlus, PStream, VidOra, etc.)
            try {
                if (!window.__omniHistHooked && window.history) {
                    window.__omniHistHooked = true;
                    var origPush = history.pushState;
                    var origReplace = history.replaceState;
                    history.pushState = function() {
                        var ret = origPush.apply(this, arguments);
                        setTimeout(function() { reportUrlChange(window.location.href); }, 50);
                        return ret;
                    };
                    history.replaceState = function() {
                        var ret = origReplace.apply(this, arguments);
                        setTimeout(function() { reportUrlChange(window.location.href); }, 50);
                        return ret;
                    };
                    window.addEventListener('popstate', function() { reportUrlChange(window.location.href); });
                    window.addEventListener('hashchange', function() { reportUrlChange(window.location.href); });
                }
            } catch(e) {}

            // 2. Intercept postMessage events emitted by TV embed players (MEDIA_DATA / PLAYER_EVENT / nextEpisode)
            try {
                if (!window.__omniMsgHooked) {
                    window.__omniMsgHooked = true;
                    window.addEventListener('message', function(ev) {
                        try {
                            var raw = ev && ev.data;
                            var obj = (typeof raw === 'string' && raw.charAt(0) === '{') ? JSON.parse(raw) : raw;
                            if (!obj || typeof obj !== 'object') return;
                            var d = obj.data && typeof obj.data === 'object' ? obj.data : obj;
                            var s = d.season || d.seasonNumber || d.last_season_watched || d.currentSeason || obj.season || 0;
                            var ep = d.episode || d.episodeNumber || d.last_episode_watched || d.currentEpisode || obj.episode || 0;
                            if (s && ep) {
                                reportExplicitSE(s, ep);
                                return;
                            }
                            var evName = ((obj.type || obj.event || d.event || '') + '').toLowerCase();
                            if (evName.indexOf('next') !== -1 && evName.indexOf('ep') !== -1) {
                                if (window.OmniCinemaBridge.onNextEpisodeButtonClicked) {
                                    window.OmniCinemaBridge.onNextEpisodeButtonClicked(SECRET, SESSION, 0, 0);
                                }
                            }
                        } catch(err) {}
                    });
                }
            } catch(e) {}

            // 3. Intercept direct clicks on Next Episode or Episode Selector buttons inside the player DOM
            try {
                if (!window.__omniNextClickHooked) {
                    window.__omniNextClickHooked = true;
                    document.addEventListener('click', function(ev) {
                        try {
                            var el = ev.target;
                            for (var depth = 0; el && depth < 6; depth++, el = el.parentElement) {
                                var tag = (el.tagName || '').toUpperCase();
                                var role = ((el.getAttribute && el.getAttribute('role')) || '').toLowerCase();
                                var cls = ((el.className && typeof el.className === 'string') ? el.className : '').toLowerCase();
                                var idStr = (el.id || '').toLowerCase();
                                var aria = ((el.getAttribute && (el.getAttribute('aria-label') || el.getAttribute('title'))) || '').toLowerCase();
                                var txt = ((el.innerText || el.textContent || '') + '').replace(/\s+/g, ' ').trim();
                                var txtLow = txt.toLowerCase();
                                var dataS = el.getAttribute && (el.getAttribute('data-season') || el.getAttribute('data-s'));
                                var dataE = el.getAttribute && (el.getAttribute('data-episode') || el.getAttribute('data-ep') || el.getAttribute('data-e'));
                                if (dataS && dataE) {
                                    reportExplicitSE(dataS, dataE);
                                    return;
                                }
                                var isInteractive = tag === 'BUTTON' || tag === 'A' || role === 'button' || cls.indexOf('btn') !== -1 || cls.indexOf('ep') !== -1 || cls.indexOf('next') !== -1;
                                if (!isInteractive) continue;
                                var combined = aria + ' ' + cls + ' ' + idStr + ' ' + (txtLow.length <= 45 ? txtLow : '');
                                var isNextBtn = (combined.indexOf('next episode') !== -1) ||
                                    (combined.indexOf('next-episode') !== -1) ||
                                    (combined.indexOf('next_episode') !== -1) ||
                                    (combined.indexOf('nextep') !== -1) ||
                                    (combined.indexOf('הפרק הבא') !== -1) ||
                                    (combined.indexOf('פרק הבא') !== -1) ||
                                    (combined.indexOf('לפרק הבא') !== -1) ||
                                    (txtLow === 'next ep' || txtLow === 'next episode' || txtLow === 'next >' || txtLow === 'הבא');
                                if (isNextBtn) {
                                    var seM = txt.match(/s(\d{1,2})\s*e(\d{1,3})/i) || txt.match(/season\s*(\d{1,2})\D+ep(?:isode)?\s*(\d{1,3})/i);
                                    if (seM) {
                                        window.OmniCinemaBridge.onNextEpisodeButtonClicked(SECRET, SESSION, parseInt(seM[1], 10) || 0, parseInt(seM[2], 10) || 0);
                                    } else {
                                        var epOnlyM = txt.match(/(?:episode|ep\.?|פרק)\s*(\d{1,3})\b/i);
                                        window.OmniCinemaBridge.onNextEpisodeButtonClicked(SECRET, SESSION, 0, epOnlyM ? (parseInt(epOnlyM[1], 10) || 0) : 0);
                                    }
                                    return;
                                }
                                if (txt.length > 0 && txt.length <= 42) {
                                    var pickSE = txt.match(/\bS(\d{1,2})\s*[:.\-]?\s*E(\d{1,3})\b/i);
                                    if (pickSE) {
                                        reportExplicitSE(pickSE[1], pickSE[2]);
                                        return;
                                    }
                                    if (dataE && parseInt(dataE, 10) > 0) {
                                        window.OmniCinemaBridge.onNextEpisodeButtonClicked(SECRET, SESSION, 0, parseInt(dataE, 10));
                                        return;
                                    }
                                }
                            }
                        } catch(err) {}
                    }, true);
                }
            } catch(e) {}
        }

        setInterval(function() {
            if (IS_SERIES && window.OmniCinemaBridge && window.OmniCinemaBridge.onEpisodeNavigated) {
                var curHref = window.location.href || '';
                if (curHref && curHref !== lastReportedUrl) {
                    lastReportedUrl = curHref;
                    try { window.OmniCinemaBridge.onEpisodeNavigated(SECRET, SESSION, curHref); } catch(e) {}
                }
            }
            if (window.__omniCinemaSession !== SESSION) return;
            ticks++;
            ensureDriveCleanViewport();
            scrubAdOverlays();

            var botState = detectBotChallenge();
            if (botState !== lastBotState) {
                lastBotState = botState;
                try {
                    if (window.OmniCinemaBridge && window.OmniCinemaBridge.onBotChallengeState) {
                        window.OmniCinemaBridge.onBotChallengeState(SECRET, SESSION, botState);
                    }
                } catch(e) {}
            }
            if (botState) {
                // Do not treat an active security/bot verification interstitial as a dead server or blank page!
                return;
            }

            if (!reportedError && window.OmniCinemaBridge) {
                var err = detectDeadServerError();
                if (err) {
                    reportedError = true;
                    window.OmniCinemaBridge.onServerError(SECRET, SESSION, err);
                    return;
                }
            }

            // Scan PerformanceResourceTiming for any .m3u8 / .mp4 / proxy stream URLs loaded by top-level player scripts
            if (window.OmniCinemaBridge && window.performance && window.performance.getEntriesByType) {
                try {
                    var resList = window.performance.getEntriesByType('resource');
                    for (var ri = 0; ri < resList.length; ri++) {
                        var rn = resList[ri].name || '';
                        if (!rn || reportedPerfUrls[rn] || rn.indexOf('http') !== 0) continue;
                        var rl = rn.toLowerCase();
                        if (rl.indexOf('.m3u8') !== -1 || rl.indexOf('.mp4') !== -1 || rl.indexOf('/pl/') !== -1 || rl.indexOf('m3u8-proxy') !== -1) {
                            reportedPerfUrls[rn] = true;
                            window.OmniCinemaBridge.onVideoStreamUrl(SECRET, SESSION, rn);
                        }
                    }
                } catch(e) {}
            }

            // Report every cross-origin player iframe URL to Kotlin so OkHttp can inspect it for MEDIA NOT FOUND (bypasses CORS!)
            if (!reportedError && window.OmniCinemaBridge && window.OmniCinemaBridge.onSubframeUrl) {
                try {
                    var iframes = document.querySelectorAll('iframe');
                    for (var fi = 0; fi < iframes.length; fi++) {
                        var fUrl = iframes[fi].src || iframes[fi].getAttribute('data-src') || '';
                        if (fUrl && fUrl.indexOf('http') === 0 && !reportedSubframes[fUrl] &&
                            fUrl.toLowerCase().indexOf('cloudflare') === -1 &&
                            fUrl.toLowerCase().indexOf('challenge') === -1) {
                            reportedSubframes[fUrl] = true;
                            window.OmniCinemaBridge.onSubframeUrl(SECRET, SESSION, fUrl);
                        }
                    }
                } catch(e) {}
            }

            // Lift dark curtain once real player DOM/iframe/video exists
            if (!reportedHealthy && !reportedError && window.OmniCinemaBridge) {
                if (ticks >= 1 && hasPlayerSurface()) {
                    reportedHealthy = true;
                    window.OmniCinemaBridge.onCleanEmbedVerified(SECRET, SESSION, window.location.href || '', hasCrossOriginPlayerFrame());
                } else if (ticks >= 20 && !hasPlayerSurface()) {
                    reportedError = true;
                    window.OmniCinemaBridge.onServerError(SECRET, SESSION, 'blank player page');
                    return;
                }
            } else if (reportedHealthy && !reportedError && window.OmniCinemaBridge && (ticks === 4 || ticks === 8)) {
                if (hasCrossOriginPlayerFrame()) {
                    window.OmniCinemaBridge.onCleanEmbedVerified(SECRET, SESSION, window.location.href || '', true);
                }
            }

            function isThumbOrNonSubUrl(u, kind) {
                var k = (kind || '').toLowerCase();
                if (k && k !== 'subtitles' && k !== 'captions') return true;
                var l = (u || '').toLowerCase();
                if (!l) return true;
                var bad = ['/thumbs/', '/thumbnails/', '/thumb/', '/sprites/', '/sprite/', '/storyboard/', '/storyboards/', '/trickplay/', '/seek/', '/scrub/', 'sprite-', 'thumbs.', 'thumb.', 'thumbnail.', 'thumbnails.', 'storyboard.', 'chapters.', 'metadata.', 'preview.vtt', 'previews.vtt', 'seek.vtt', 'scrub.vtt', 'tiles.vtt', 'mosaic.vtt', 'trickplay.'];
                for (var b = 0; b < bad.length; b++) {
                    if (l.indexOf(bad[b]) !== -1) return true;
                }
                return false;
            }
            function isSpriteCueText(txt) {
                if (!txt) return true;
                var l = txt.toLowerCase();
                if (l.indexOf('#xywh=') !== -1 || l.indexOf('thumbs/sprite') !== -1 || l.indexOf('/sprites/') !== -1 || l.indexOf('storyboard') !== -1) return true;
                var lines = txt.split(/\r?\n/).map(function(x){ return x.trim(); }).filter(function(x){ return x.length > 0; });
                if (lines.length === 0) return true;
                var allImgs = true;
                for (var z = 0; z < lines.length; z++) {
                    if (lines[z].indexOf(' ') !== -1 || !/\.(jpg|jpeg|png|webp|gif|avif|bmp)([?#].*)?$/i.test(lines[z])) {
                        allImgs = false;
                        break;
                    }
                }
                return allImgs;
            }
            var docs = collectDocs();
            for (var d = 0; d < docs.length; d++) {
                var tracks = docs[d].querySelectorAll('track[src]');
                for (var t = 0; t < tracks.length; t++) {
                    var tEl = tracks[t];
                    var tKind = tEl.kind || tEl.getAttribute('kind') || '';
                    var tSrc = tEl.src || tEl.getAttribute('src') || '';
                    if (tSrc && !isThumbOrNonSubUrl(tSrc, tKind) && window.OmniCinemaBridge) {
                        window.OmniCinemaBridge.onSubtitleUrl(SECRET, tSrc);
                    }
                }
            }

            var v = findVideo();
            if (!v || !window.OmniCinemaBridge) return;
            hookVideoPlayPauseEvents(v);
            if (pureVideoMode) applyPureVideoIsolation();
            var curSrc = v.currentSrc || v.src || '';
            if (curSrc && curSrc.indexOf('http') === 0 && curSrc !== reportedSrc) {
                reportedSrc = curSrc;
                window.OmniCinemaBridge.onVideoStreamUrl(SECRET, SESSION, curSrc);
            }
            try {
                v.setAttribute('playsinline', '');
                v.setAttribute('webkit-playsinline', '');
                v.playsInline = true;
            } catch(e) {}
            var dur = (isFinite(v.duration) && v.duration > 0) ? v.duration : 0;
            var curT = v.currentTime || 0;
            var rs = v.readyState || 0;
            var vw = v.videoWidth || 0;
            var vh = v.videoHeight || 0;
            if (firstSeenTime < 0 && (rs >= 1 || dur > 0)) firstSeenTime = curT;
            var progressed = (firstSeenTime >= 0) && (Math.abs(curT - firstSeenTime) > 0.45);
            var hasDecodedFrame = (vw > 0 && vh > 0);
            var isWaitingBuf = !hasDecodedFrame || (rs < 3);
            // STRICT real-video check: require decoded video dimensions (vw>0 & vh>0) AND readyState>=3 (or actual frame progression)!
            var hasPlayableMedia = hasDecodedFrame && ((rs >= 3) || (rs >= 2 && progressed));

            // Gently nudge real <video> element once it has metadata (never click fake ad buttons!)
            if ((dur > 5 || rs >= 2) && v.paused && ticks <= 18) {
                try { var pr = v.play(); if (pr && pr.catch) pr.catch(function(){}); } catch(e) {}
            }

            if (!resumed && hasPlayableMedia && $initialResumeSec > 10 && dur > 30 && curT < 5) {
                resumed = true;
                v.currentTime = $initialResumeSec;
            }
            var cueTxt = '';
            try {
                if (v.textTracks && v.textTracks.length > 0) {
                    var hasExplicitShowing = false;
                    for (var si = 0; si < v.textTracks.length; si++) {
                        var stt = v.textTracks[si];
                        var skind = (stt.kind || '').toLowerCase();
                        if ((skind === 'subtitles' || skind === 'captions') && stt.mode === 'showing') {
                            hasExplicitShowing = true;
                            break;
                        }
                    }
                    var fallbackCue = '';
                    for (var i = 0; i < v.textTracks.length; i++) {
                        var tt = v.textTracks[i];
                        var kind = (tt.kind || '').toLowerCase();
                        // STRICTLY ignore metadata/chapters/descriptions tracks (those carry sprite thumbnails!)
                        if (kind !== 'subtitles' && kind !== 'captions') continue;
                        var isShowingNow = (tt.mode === 'showing');
                        if (!hasExplicitShowing && tt.mode === 'disabled') tt.mode = 'hidden';
                        // Serialize full cue list from the server's active textTrack for single-file embedded download!
                        if (tt.cues && tt.cues.length > 0 && window.OmniCinemaBridge && window.OmniCinemaBridge.onServerSubtitlePayload) {
                            var tLbl = (tt.label || '').trim();
                            var tLng = (tt.language || '').trim().toLowerCase();
                            var dumpKey = (isShowingNow ? 'SHOW:' : 'HID:') + tLbl + '|' + tLng + '|' + tt.cues.length;
                            if (!sentServerSubKeys[dumpKey]) {
                                var vttLines = ['WEBVTT', ''];
                                var validCnt = 0;
                                for (var ci = 0; ci < tt.cues.length; ci++) {
                                    var cueObj = tt.cues[ci];
                                    var cText = (cueObj && cueObj.text) ? ('' + cueObj.text).trim() : '';
                                    if (!cText || isSpriteCueText(cText)) continue;
                                    if (typeof cueObj.startTime === 'number' && typeof cueObj.endTime === 'number' && cueObj.endTime > cueObj.startTime) {
                                        vttLines.push(fmtVttTs(cueObj.startTime) + ' --> ' + fmtVttTs(cueObj.endTime));
                                        vttLines.push(cText);
                                        vttLines.push('');
                                        validCnt++;
                                    }
                                }
                                if (validCnt > 0) {
                                    sentServerSubKeys[dumpKey] = true;
                                    var inferredLang = tLng || guessLangFromUrlOrText('', vttLines.slice(0, 24).join(' '));
                                    var finalLbl = tLbl || (inferredLang === 'he' ? 'עברית (כתוביות מהשרת)' : 'כתוביות מהשרת');
                                    window.OmniCinemaBridge.onServerSubtitlePayload(SECRET, SESSION, finalLbl, inferredLang, isShowingNow, vttLines.join('\n'));
                                }
                            }
                        }
                        if (tt.activeCues && tt.activeCues.length > 0) {
                            var parts = [];
                            for (var c = 0; c < tt.activeCues.length; c++) {
                                var ct = tt.activeCues[c].text || '';
                                if (ct && !isSpriteCueText(ct)) parts.push(ct);
                            }
                            var joined = parts.join('\n').trim();
                            if (joined && !isSpriteCueText(joined)) {
                                var tLang = (tt.language || '').toLowerCase();
                                if (isShowingNow) {
                                    cueTxt = joined;
                                    break;
                                } else if (tLang.indexOf('he') === 0 || tLang.indexOf('iw') === 0) {
                                    cueTxt = joined;
                                } else if (!fallbackCue) {
                                    fallbackCue = joined;
                                }
                            }
                        }
                    }
                    if (!cueTxt) cueTxt = fallbackCue;
                }
            } catch(e) {}
            window.OmniCinemaBridge.onVideoState(
                SECRET,
                SESSION,
                !v.paused,
                Math.floor(curT),
                Math.floor(dur),
                cueTxt,
                hasPlayableMedia,
                isWaitingBuf
            );
        }, 400);
    })();
    """.trimIndent()
}

private fun buildOffscreenExtractorJs(sourceHost: String): String {
    val safeHost = sourceHost.replace("'", "").lowercase()
    return """
    (function() {
        if (window.__omniOffscreenRunning) return;
        window.__omniOffscreenRunning = true;
        var srcHost = '$safeHost';
        var done = false;
        var clickedOpt = false;
        var lastStatus = '';

        function isExternalPlayerUrl(u) {
            if (!u || u.indexOf('http') !== 0) return false;
            var l = u.toLowerCase();
            if (srcHost && l.indexOf(srcHost) !== -1 && l.indexOf('.mp4') === -1 && l.indexOf('.m3u8') === -1) return false;
            var bad = ['youtube.com', 'youtu.be', 'facebook.com', 'recaptcha', 'doubleclick', 'googlesyndication', 'googletagmanager', 'tidio', 'tawk.to', 'crisp.chat', 'jivosite', 'intercom', 'smartsupp', 'cloudflare'];
            for (var i = 0; i < bad.length; i++) {
                if (l.indexOf(bad[i]) !== -1) return false;
            }
            return true;
        }

        function tick() {
            if (done || !window.OmniOffscreenBridge) return;
            var bodyTxt = (document.body && document.body.innerText) ? document.body.innerText : '';

            if (bodyTxt.indexOf('מחפש קישורים') !== -1) {
                var mNum = bodyTxt.match(/מחפש קישורים[^\n]{0,40}\s+(\d{1,2})\b/);
                var msg = mNum ? ('מחפש קישור Google Drive (' + mNum[1] + ')...') : 'מחפש קישורי Google Drive...';
                if (msg !== lastStatus) {
                    lastStatus = msg;
                    window.OmniOffscreenBridge.onStatus(msg);
                }
            }

            if (!clickedOpt) {
                var opt = document.querySelector('.dooplay_player_option:not([data-nume="trailer"])');
                if (opt) {
                    clickedOpt = true;
                    try { opt.click(); } catch(e) {}
                }
            }

            // 1. Direct <video> src
            var vids = document.querySelectorAll('video, video source');
            for (var v = 0; v < vids.length; v++) {
                var vs = vids[v].currentSrc || vids[v].src || vids[v].getAttribute('src') || '';
                if (vs && vs.indexOf('http') === 0 && (vs.indexOf('.mp4') !== -1 || vs.indexOf('.m3u8') !== -1 || vs.indexOf('googlevideo.com') !== -1)) {
                    done = true;
                    window.OmniOffscreenBridge.onDirectStreamFound(vs);
                    return;
                }
            }

            // 2. External player <iframe> (NEVER sourceHost!)
            var frames = document.querySelectorAll('#dooplay_player_response iframe, iframe.metaframe, .pframe iframe, .playex iframe, iframe[src*="drive.google.com"], iframe[src*="embed"], iframe[src*="player"], iframe');
            for (var i = 0; i < frames.length; i++) {
                var fr = frames[i];
                var fSrc = fr.src || fr.getAttribute('data-src') || fr.getAttribute('data-lazy-src') || '';
                if (isExternalPlayerUrl(fSrc)) {
                    done = true;
                    window.OmniOffscreenBridge.onExternalEmbedFound(fSrc);
                    return;
                }
            }

            // 3. Google Drive or direct media links injected after countdown
            var links = document.querySelectorAll('a[href*="drive.google.com/file/d/"], a[href*="t.me/"], a[href*="telegram.me/"], a[href*="telesco.pe"], a[href*=".mp4"], a[href*=".m3u8"]');
            for (var k = 0; k < links.length; k++) {
                var h = links[k].href || '';
                var gm = h.match(/drive\.google\.com\/file\/d\/([A-Za-z0-9_-]{18,64})/i);
                if (gm) {
                    done = true;
                    window.OmniOffscreenBridge.onExternalEmbedFound('https://drive.google.com/file/d/' + gm[1] + '/preview');
                    return;
                }
                if (h.indexOf('t.me/') !== -1 || h.indexOf('telegram.me/') !== -1 || h.indexOf('telesco.pe') !== -1) {
                    done = true;
                    window.OmniOffscreenBridge.onExternalEmbedFound(h);
                    return;
                }
                if (h.indexOf('.mp4') !== -1 || h.indexOf('.m3u8') !== -1) {
                    done = true;
                    window.OmniOffscreenBridge.onDirectStreamFound(h);
                    return;
                }
            }

            // 4. Detect login wall when no Drive finder countdown is active
            if (bodyTxt.indexOf('מחפש קישורים') === -1 &&
                (bodyTxt.indexOf('לצפייה בסרט יש להתחבר') !== -1 || bodyTxt.indexOf('יש להתחבר כדי לצפות') !== -1)) {
                done = true;
                window.OmniOffscreenBridge.onLoginWall();
            }
        }

        setInterval(tick, 350);
    })();
    """.trimIndent()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun OmniBeatMovieCinemaPlayer(
    detail: MovieDetailData,
    source: MovieSourceSite,
    initialServerIndex: Int = 0,
    initialResumeSec: Long = 0L,
    isEn: Boolean = false,
    seriesSeasons: List<SeriesSeason> = emptyList(),
    onEpisodeChanged: ((Int, Int) -> Unit)? = null,
    onRequestSourceLogin: () -> Unit = {},
    onPauseMusicIfPlaying: () -> Unit = {},
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val accent = lgAccent()
    val onAccent = lgOnAccent()

    val subStyle by OmniBeatMoviesStore.subtitleStyle.collectAsState()
    val displayPrefs by OmniBeatMoviesStore.displayPrefs.collectAsState()
    val likedMovies by OmniBeatMoviesStore.likedMovies.collectAsState()
    val allSceneBookmarks by OmniBeatMoviesStore.sceneBookmarks.collectAsState()
    val downloadedMovies by OmniBeatMoviesStore.downloadedMovies.collectAsState()
    val activeDownloads by OmniBeatMovieDownloadManager.activeDownloads.collectAsState()
    val cinemaDownloadNotice by OmniBeatMovieDownloadManager.lastNotice.collectAsState()
    var cinemaBannerText by remember { mutableStateOf<String?>(null) }
    var explicitDownloadUrl by remember(detail.movie.pageUrl) { mutableStateOf("") }
    var explicitDownloadReferer by remember(detail.movie.pageUrl) { mutableStateOf("") }

    LaunchedEffect(cinemaDownloadNotice) {
        val msg = cinemaDownloadNotice ?: return@LaunchedEffect
        cinemaBannerText = msg
        OmniBeatMovieDownloadManager.clearNotice()
    }
    LaunchedEffect(cinemaBannerText) {
        if (cinemaBannerText != null) {
            delay(3_400L)
            cinemaBannerText = null
        }
    }

    var resolvedDetail by remember(detail.movie.pageUrl) { mutableStateOf(detail) }
    var isFetchingDetails by remember(detail.movie.pageUrl) { mutableStateOf(detail.servers.isEmpty()) }

    val activeMovie = resolvedDetail.movie
    val isLiked = likedMovies.any { it.pageUrl == activeMovie.pageUrl }
    val downloadedRec = downloadedMovies.firstOrNull { it.movie.pageUrl == activeMovie.pageUrl }
    val activeDlProg = activeDownloads[activeMovie.id]

    var serverIdx by remember(detail.movie.pageUrl) {
        mutableIntStateOf(initialServerIndex.coerceIn(0, (detail.servers.size - 1).coerceAtLeast(0)))
    }
    var triedServers by remember(detail.movie.pageUrl) { mutableStateOf(setOf<Int>()) }

    var stage by remember { mutableStateOf(CinemaPlayerStage.EXTRACTING) }
    var extractorStatusText by remember {
        mutableStateOf(if (isEn) "Loading..." else "טוען סרט...")
    }
    var errorMessage by remember { mutableStateOf("") }
    var activeStreamPlan by remember { mutableStateOf<AdaptiveStreamPlan?>(null) }
    var streamEngineOverride by remember(detail.movie.pageUrl) { mutableStateOf(StreamEngineOverride.AUTO) }
    var externalOpenUrl by remember { mutableStateOf("") }

    // VISIBLE player URL: STRICTLY FORBIDDEN from ever holding a source website URL!
    var activeEmbedUrl by remember { mutableStateOf("") }
    var lastVerifiedEmbedUrl by remember { mutableStateOf("") }
    var mainFrameErrorHit by remember { mutableStateOf(false) }
    var pageFinishedForServer by remember { mutableStateOf(false) }
    var lastAutoAdvancedServer by remember { mutableIntStateOf(-1) }
    var embedSessionToken by remember { mutableIntStateOf(1) }
    var bridgeSecret by remember(detail.movie.pageUrl) { mutableStateOf(OmniBeatSecurityGuard.generateSecureToken("br")) }
    val blockedThreatsCount by OmniBeatSecurityGuard.blockedEventsCount.collectAsState()
    LaunchedEffect(detail.movie.pageUrl) {
        OmniBeatSecurityGuard.resetSessionStats()
        OmniBeatSecurityGuard.installGlobalServiceWorkerFirewall()
    }
    // DETACHED off-tree extractor URL: runs in a separate WebView that is NEVER attached to UI!
    var offscreenExtractPageUrl by remember { mutableStateOf("") }

    var nativeVideoUrl by remember { mutableStateOf("") }
    var nativeVideoReferer by remember { mutableStateOf("") }
    var nativeFailedForServer by remember { mutableStateOf(false) }
    var nativeHasPrepared by remember { mutableStateOf(false) }
    var nativeHasRenderedVideo by remember { mutableStateOf(false) }
    var isNativeBuffering by remember { mutableStateOf(false) }
    var seekGraceUntilMs by remember { mutableLongStateOf(0L) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    var isPlaying by remember { mutableStateOf(true) }
    var lastLocalPlaybackCmdAtMs by remember(detail.movie.pageUrl) { mutableLongStateOf(0L) }
    var currentPosSec by remember { mutableLongStateOf(initialResumeSec) }
    var durationSec by remember { mutableLongStateOf(0L) }
    var hasActiveEmbedVideo by remember { mutableStateOf(false) }
    var hasCrossOriginIframe by remember { mutableStateOf(false) }
    var hasSniffedAnyMedia by remember { mutableStateOf(false) }
    var isEmbedBuffering by remember { mutableStateOf(false) }
    var showStallSwitchHint by remember { mutableStateOf(false) }
    var stallHintDismissed by remember { mutableStateOf(false) }
    var pageFinishedAtMs by remember { mutableLongStateOf(0L) }
    val postLoadFetchCount = remember(detail.movie.pageUrl) { AtomicInteger(0) }
    val bgProbeCount = remember(detail.movie.pageUrl) { AtomicInteger(0) }
    val bgProbedUrls = remember(detail.movie.pageUrl) { ConcurrentHashMap<String, Boolean>() }
    var userPickedServerManually by remember(detail.movie.pageUrl) { mutableStateOf(false) }
    val webSessionRef = remember(detail.movie.pageUrl) { AtomicInteger(1) }
    var playbackSpeed by remember(detail.movie.pageUrl) { mutableFloatStateOf(displayPrefs.defaultPlaybackSpeed) }
    var aspectMode by remember { mutableStateOf(CinemaAspectMode.FIT) }
    var orientationMode by remember { mutableStateOf(displayPrefs.orientationMode) }
    val isLandscape = orientationMode != CinemaOrientationMode.PORTRAIT
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPosSec by remember { mutableLongStateOf(initialResumeSec) }
    var trackedSeasonNum by remember(detail.movie.pageUrl) { mutableIntStateOf(detail.seasonNumber) }
    var trackedEpisodeNum by remember(detail.movie.pageUrl) { mutableIntStateOf(detail.episodeNumber) }
    var lastEpisodeSwitchAtMs by remember(detail.movie.pageUrl) { mutableLongStateOf(0L) }
    var isRescanningServers by remember { mutableStateOf(false) }
    var isLocked by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var isCleanScreen by remember(detail.movie.pageUrl) { mutableStateOf(false) }
    var interactiveSourceMode by remember { mutableStateOf(false) }
    var botChallengeState by remember(detail.movie.pageUrl) { mutableStateOf("") }
    var isTranslatingSub by remember { mutableStateOf(false) }
    var translateSubPct by remember { mutableIntStateOf(0) }
    var sleepRemainingMin by remember { mutableIntStateOf(0) }

    val cleanInitialSubs = remember(detail.movie.pageUrl) {
        detail.detectedSubtitles.filter { !MovieSubtitleParser.isThumbnailOrNonSubtitleUrl(it.url) }
    }
    var subtitleTracks by remember(detail.movie.pageUrl) { mutableStateOf(cleanInitialSubs) }
    var activeSubIndex by remember(detail.movie.pageUrl) {
        mutableIntStateOf(if (cleanInitialSubs.isNotEmpty()) 0 else -1)
    }
    var liveDomSubCue by remember { mutableStateOf("") }
    var activeServerOnScreenSubTrack by remember(detail.movie.pageUrl) { mutableStateOf<MovieSubtitleTrack?>(null) }
    var isSearchingPublicSubs by remember(detail.movie.pageUrl) { mutableStateOf(false) }
    var isLoadingActiveSub by remember(detail.movie.pageUrl) { mutableStateOf(false) }
    var userManuallySelectedSub by remember(detail.movie.pageUrl) { mutableStateOf(false) }
    var failedSubUrls by remember(detail.movie.pageUrl) { mutableStateOf(setOf<String>()) }
    var publicSubsNonce by remember(detail.movie.pageUrl) { mutableIntStateOf(0) }

    var showSubtitlesSheet by remember { mutableStateOf(false) }
    var showServersSheet by remember { mutableStateOf(false) }
    var showToolsSheet by remember { mutableStateOf(false) }
    var showHeadphoneSheet by remember { mutableStateOf(false) }
    var showDownloadChoiceDialog by remember { mutableStateOf(false) }
    var showDeleteDownloadDialog by remember { mutableStateOf(false) }

    var gestureHudLabel by remember { mutableStateOf<String?>(null) }
    var gestureHudIcon by remember { mutableStateOf<ImageVector>(Icons.Rounded.VolumeUp) }
    var seekFeedbackText by remember { mutableStateOf<String?>(null) }
    var connectedHeadphoneName by remember { mutableStateOf<String?>(null) }
    var isMuted by remember(detail.movie.pageUrl) { mutableStateOf(false) }
    var isHold2xActive by remember { mutableStateOf(false) }
    var preHoldSpeed by remember { mutableFloatStateOf(1.0f) }
    var loopPointASec by remember(detail.movie.pageUrl) { mutableLongStateOf(-1L) }
    var loopPointBSec by remember(detail.movie.pageUrl) { mutableLongStateOf(-1L) }
    val movieBookmarkKey = remember(activeMovie.pageUrl) { activeMovie.pageUrl.trim().trimEnd('/').lowercase() }
    val movieBookmarks = allSceneBookmarks[movieBookmarkKey].orEmpty()

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var nativeVideoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var nativeMediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }

    LaunchedEffect(detail.movie.pageUrl) {
        if (resolvedDetail.servers.isEmpty()) {
            isFetchingDetails = true
            stage = CinemaPlayerStage.EXTRACTING
            extractorStatusText = if (isEn) "Loading..." else "טוען סרט..."
            val fetched = DooPlayMoviesRepository.fetchMovieDetails(detail.movie, source)
            resolvedDetail = fetched
            val validFetchedSubs = fetched.detectedSubtitles.filter { !MovieSubtitleParser.isThumbnailOrNonSubtitleUrl(it.url) }
            if (validFetchedSubs.isNotEmpty()) {
                val merged = (subtitleTracks + validFetchedSubs).distinctBy { it.url.trim().lowercase().ifBlank { it.id } }
                subtitleTracks = merged
                if (activeSubIndex < 0) {
                    val heIdx = merged.indexOfFirst { it.language.equals("he", true) || it.label.contains("עברית") }
                    activeSubIndex = if (heIdx >= 0) heIdx else 0
                }
            }
            serverIdx = initialServerIndex.coerceIn(0, (fetched.servers.size - 1).coerceAtLeast(0))
            isFetchingDetails = false
        }
    }

    fun tryAutoAdvanceServer(
        reasonHe: String,
        reasonEn: String,
        dueToLogin: Boolean = false,
        fromServerIdx: Int = serverIdx
    ) {
        if (fromServerIdx != serverIdx || lastAutoAdvancedServer == fromServerIdx) return
        lastAutoAdvancedServer = fromServerIdx
        resolvedDetail.servers.getOrNull(fromServerIdx)?.let { failedSrv ->
            val failedUrl = failedSrv.directStreamUrl.ifBlank { failedSrv.embedUrl }
            if (failedUrl.isNotBlank()) OmniBeatServerHealthEngine.reportPlaybackFailure(failedUrl)
        }
        offscreenExtractPageUrl = ""
        activeEmbedUrl = ""
        lastVerifiedEmbedUrl = ""
        liveDomSubCue = ""
        nativeHasPrepared = false
        nativeHasRenderedVideo = false
        seekGraceUntilMs = 0L
        stage = CinemaPlayerStage.EXTRACTING
        val nextTried = triedServers + fromServerIdx
        triedServers = nextTried
        val servers = resolvedDetail.servers
        val n = servers.size
        // Step FORWARD cyclically from (fromServerIdx + 1) so switching servers NEVER jumps back to Server 1/2!
        val forwardOrder = if (n > 0) (1 until n).map { step -> (fromServerIdx + step) % n } else emptyList()
        val nextDirectIdx = forwardOrder.firstOrNull { idx ->
            idx !in nextTried && !servers[idx].isHeadlessPageExtractor
        }
        val nextAnyIdx = nextDirectIdx ?: forwardOrder.firstOrNull { idx -> idx !in nextTried }
        if (nextAnyIdx != null) {
            extractorStatusText = if (isEn) {
                "Switching to ${servers[nextAnyIdx].label}..."
            } else {
                "עובר אוטומטית אל ${servers[nextAnyIdx].label}..."
            }
            serverIdx = nextAnyIdx
        } else {
            errorMessage = if (isEn) reasonEn else reasonHe
            stage = CinemaPlayerStage.ERROR_OR_LOGIN
        }
    }

    fun handleInPlayerEpisodeSwitch(newSeason: Int, newEpisode: Int, isButtonFallback: Boolean = false) {
        if (!OmniBeatMoviesStore.isSeriesOrEpisodeItem(activeMovie)) return
        val safeS = newSeason.coerceAtLeast(1)
        val safeE = newEpisode.coerceAtLeast(1)
        if (safeS == trackedSeasonNum && safeE == trackedEpisodeNum) return
        val now = System.currentTimeMillis()
        if (isButtonFallback && (now - lastEpisodeSwitchAtMs) < 3_200L) return
        lastEpisodeSwitchAtMs = now
        trackedSeasonNum = safeS
        trackedEpisodeNum = safeE

        val baseSeriesTitle = activeMovie.title.substringBefore(" • עונה ").trim()
        val baseSeriesId = activeMovie.id.replace(Regex("""_s\d+e\d+$""", RegexOption.IGNORE_CASE), "")
        val matchedEp = seriesSeasons.firstOrNull { it.seasonNumber == safeS }
            ?.episodes?.firstOrNull { it.episodeNumber == safeE }
        val epTitleDisplay = matchedEp?.title?.takeIf { it.isNotBlank() } ?: "עונה $safeS • פרק $safeE"
        val updatedMovie = activeMovie.copy(
            id = if (baseSeriesId.isNotBlank()) "${baseSeriesId}_s${safeS}e${safeE}" else activeMovie.id,
            title = if (baseSeriesTitle.isNotBlank()) "$baseSeriesTitle • עונה $safeS פרק $safeE" else activeMovie.title,
            pageUrl = matchedEp?.pageUrl?.takeIf { it.isNotBlank() } ?: activeMovie.pageUrl
        )
        resolvedDetail = resolvedDetail.copy(
            movie = updatedMovie,
            seasonNumber = safeS,
            episodeNumber = safeE
        )
        currentPosSec = 0L
        durationSec = 0L
        loopPointASec = -1L
        loopPointBSec = -1L

        // Immediately persist as the LAST WATCHED episode in SeriesStore!
        OmniBeatSeriesStore.updateActiveEpisodeSelection(
            context = context,
            episodeMovie = updatedMovie,
            newSeason = safeS,
            newEpisode = safeE,
            episodeTitle = epTitleDisplay,
            episodePageUrl = matchedEp?.pageUrl.orEmpty(),
            positionSec = 0L,
            durationSec = 0L
        )
        onEpisodeChanged?.invoke(safeS, safeE)

        // Refresh subtitles automatically for the new episode
        subtitleTracks = emptyList()
        activeSubIndex = -1
        failedSubUrls = emptySet()
        userManuallySelectedSub = false
        liveDomSubCue = ""
        publicSubsNonce++

        cinemaBannerText = if (isEn) "Next Episode • S${safeS} E${safeE}" else "עבר לפרק הבא • עונה $safeS פרק $safeE"
    }

    fun applyAdaptivePlan(plan: AdaptiveStreamPlan, fallbackPageUrl: String) {
        if (plan.isUnavailable) {
            tryAutoAdvanceServer(
                reasonHe = "הסרט לא נמצא בשרת זה (${plan.unavailableReason}). עובר אוטומטית לשרת הבא...",
                reasonEn = "Media not found on this server (${plan.unavailableReason}). Switching..."
            )
            return
        }
        activeStreamPlan = plan
        externalOpenUrl = if (plan.canOpenExternally) plan.originalUrl else ""
        plan.detectedSubtitles.forEach { subU ->
            if (!MovieSubtitleParser.isThumbnailOrNonSubtitleUrl(subU)) {
                OmniBeatDetectedStreamCache.recordSubtitle(activeMovie.pageUrl, subU)
            }
        }
        when (plan.transport) {
            MovieStreamTransport.TURBO_PROXY_NATIVE, MovieStreamTransport.HLS_PROXY_NATIVE -> {
                offscreenExtractPageUrl = ""
                val safeNativeUrl = plan.playableUrl.trim()
                val safeFallbackEmbed = plan.fallbackEmbedUrl.takeIf { it.isNotBlank() && !isSourceWebPageUrl(it, source.baseUrl) }.orEmpty()
                if (safeNativeUrl.isBlank()) {
                    if (safeFallbackEmbed.isNotBlank()) {
                        nativeVideoUrl = ""
                        activeEmbedUrl = safeFallbackEmbed
                    } else {
                        tryAutoAdvanceServer(
                            reasonHe = "קישור הווידאו בשרת זה נחסם או ריק. עובר לשרת הבא...",
                            reasonEn = "Stream URL unavailable on this server. Switching..."
                        )
                    }
                    return
                }
                nativeHasPrepared = false
                nativeHasRenderedVideo = false
                isNativeBuffering = true
                liveDomSubCue = ""
                nativeVideoUrl = safeNativeUrl
                nativeVideoReferer = plan.referer.ifBlank { fallbackPageUrl }
                activeEmbedUrl = safeFallbackEmbed
                OmniBeatDetectedStreamCache.recordStream(activeMovie.pageUrl, plan.originalUrl, plan.referer.ifBlank { fallbackPageUrl })
                stage = CinemaPlayerStage.NATIVE_VIDEO
            }
            MovieStreamTransport.HARDENED_WEBVIEW -> {
                offscreenExtractPageUrl = ""
                nativeVideoUrl = ""
                extractorStatusText = plan.summaryBadge(isEn)
                activeEmbedUrl = plan.playableUrl
            }
            MovieStreamTransport.HEADLESS_EXTRACTOR -> {
                extractorStatusText = if (isEn) "Loading movie..." else "טוען סרט..."
                offscreenExtractPageUrl = plan.playableUrl.ifBlank { fallbackPageUrl }
            }
            MovieStreamTransport.TELEGRAM_EXTERNAL_APP -> {
                offscreenExtractPageUrl = ""
                activeEmbedUrl = ""
                nativeVideoUrl = ""
                externalOpenUrl = plan.originalUrl
                errorMessage = if (isEn) {
                    "This Telegram file is private or exceeds Telegram's web embed limit. Tap below to open directly in Telegram or switch server."
                } else {
                    "קובץ הטלגרם הזה פרטי או גדול מדי להזרמה בדפדפן. אפשר לפתוח אותו ישירות באפליקציית טלגרם בלחיצה אחת או להחליף שרת."
                }
                stage = CinemaPlayerStage.ERROR_OR_LOGIN
            }
        }
    }

    val localSubPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val raw = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull().orEmpty()
                val cues = MovieSubtitleParser.parse(raw)
                if (cues.isNotEmpty()) {
                    val track = MovieSubtitleTrack(
                        id = "local_${System.currentTimeMillis()}",
                        label = if (isEn) "Local Subtitles (${cues.size})" else "כתוביות מהמכשיר (${cues.size})",
                        language = "local",
                        cues = cues,
                        isFromSource = false
                    )
                    withContext(Dispatchers.Main) {
                        subtitleTracks = subtitleTracks + track
                        activeSubIndex = subtitleTracks.lastIndex
                        OmniBeatMoviesStore.updateSubtitleStyle(context) { it.copy(enabled = true) }
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        // Activate dedicated Cinema Video launcher icon while movie/episode player is open
        onPauseMusicIfPlaying()
        OmniBeatDynamicAppIcon.onCinemaPlayerEntered(context)
        onDispose {
            OmniBeatDynamicAppIcon.onCinemaPlayerClosed(context)
        }
    }

    DisposableEffect(activity) {
        val owner = activity as? LifecycleOwner
        if (owner == null) {
            onDispose {}
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> {
                        if (currentPosSec > 5L) {
                            OmniBeatMoviesStore.saveWatchProgress(context, activeMovie, currentPosSec, durationSec, serverIdx, trackedSeasonNum, trackedEpisodeNum)
                        }
                        isPlaying = false
                        OmniBeatDynamicAppIcon.onCinemaPlayerBackgrounded(context)
                        runCatching {
                            webViewRef?.evaluateJavascript("window.__omniVideoCtrl && window.__omniVideoCtrl.pause();", null)
                            webViewRef?.onPause()
                        }
                        if (stage == CinemaPlayerStage.NATIVE_VIDEO) {
                            runCatching {
                                if (nativeVideoViewRef?.isPlaying == true) {
                                    nativeVideoViewRef?.pause()
                                }
                            }
                        }
                    }
                    Lifecycle.Event.ON_STOP -> {
                        isPlaying = false
                        OmniBeatDynamicAppIcon.onCinemaPlayerStopped(context)
                    }
                    Lifecycle.Event.ON_RESUME -> {
                        // Returning to an open movie (even after playing music from the Home-Screen Widget):
                        // pause background music & re-arm the Cinema icon guard!
                        onPauseMusicIfPlaying()
                        OmniBeatDynamicAppIcon.onCinemaPlayerResumed(context)
                        runCatching { webViewRef?.onResume() }
                    }
                    else -> Unit
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        }
    }

    fun exitPlayerCleanly() {
        if (currentPosSec > 5L) {
            OmniBeatMoviesStore.saveWatchProgress(context, activeMovie, currentPosSec, durationSec, serverIdx, trackedSeasonNum, trackedEpisodeNum)
        }
        runCatching { nativeVideoViewRef?.stopPlayback() }
        OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(activity)
        onClose()
    }

    LaunchedEffect(activity, orientationMode) {
        val act = activity ?: return@LaunchedEffect
        act.requestedOrientation = when (orientationMode) {
            CinemaOrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            CinemaOrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            CinemaOrientationMode.AUTO_SENSOR -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            act.window?.insetsController?.let { ic ->
                ic.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                ic.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
    }

    DisposableEffect(activity) {
        val win = activity?.window
        val prevCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            win?.attributes?.layoutInDisplayCutoutMode ?: WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        } else 0
        win?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && win != null) {
            win.attributes = win.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            win?.insetsController?.let { ic ->
                ic.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                ic.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            win?.decorView?.systemUiVisibility = (
                android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                    android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && win != null) {
                runCatching {
                    win.attributes = win.attributes.apply {
                        layoutInDisplayCutoutMode = prevCutoutMode
                    }
                }
            }
            if (currentPosSec > 5L) {
                OmniBeatMoviesStore.saveWatchProgress(context, activeMovie, currentPosSec, durationSec, serverIdx, trackedSeasonNum, trackedEpisodeNum)
            }
            runCatching { nativeVideoViewRef?.stopPlayback() }
            OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(activity)
        }
    }

    // ------------------------------------------------------------------
    // DETACHED OFF-TREE BACKGROUND EXTRACTOR (0px, NEVER attached to UI!)
    // Runs ONLY when a server is flagged isHeadlessPageExtractor = true.
    // Physically impossible for the DooPlay webpage to EVER appear on screen!
    // ------------------------------------------------------------------
    DisposableEffect(offscreenExtractPageUrl, reloadNonce) {
        val targetUrl = offscreenExtractPageUrl
        if (targetUrl.isBlank()) {
            onDispose {}
        } else {
            val srcHost = runCatching { Uri.parse(source.baseUrl).host.orEmpty().removePrefix("www.") }.getOrDefault("")
            val extractorJs = buildOffscreenExtractorJs(srcHost)
            val bgWebView = runCatching {
                WebView(context).apply {
                    OmniBeatSecurityGuard.hardenWebView(
                        webView = this,
                        allowFirstPartyCookies = true,
                        allowThirdPartyCookies = false,
                        strictHttpsOnly = false
                    )
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        mediaPlaybackRequiresUserGesture = true
                        userAgentString = DooPlayMoviesRepository.MOBILE_UA
                        setSupportMultipleWindows(true)
                        javaScriptCanOpenWindowsAutomatically = false
                    }
                    setDownloadListener { _, _, _, _, _ ->
                        OmniBeatSecurityGuard.recordBlocked()
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
                            OmniBeatSecurityGuard.recordBlocked()
                            return false
                        }
                        override fun onPermissionRequest(request: PermissionRequest?) {
                            OmniBeatSecurityGuard.recordBlocked()
                            runCatching { request?.deny() }
                        }
                        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
                            OmniBeatSecurityGuard.recordBlocked()
                            callback?.invoke(origin, false, false)
                        }
                        override fun onShowFileChooser(webView: WebView?, filePathCallback: ValueCallback<Array<Uri>>?, fileChooserParams: FileChooserParams?): Boolean {
                            OmniBeatSecurityGuard.recordBlocked()
                            return false
                        }
                        override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean { result?.cancel(); return true }
                        override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean { result?.cancel(); return true }
                        override fun onJsPrompt(view: WebView?, url: String?, message: String?, defaultValue: String?, result: JsPromptResult?): Boolean { result?.cancel(); return true }
                    }
                    addJavascriptInterface(object {
                        @JavascriptInterface
                        fun onStatus(msg: String) {
                            val safeMsg = msg.take(120).trim()
                            post {
                                if (stage == CinemaPlayerStage.EXTRACTING && safeMsg.isNotBlank()) {
                                    extractorStatusText = safeMsg
                                }
                            }
                        }

                        @JavascriptInterface
                        fun onDirectStreamFound(streamUrl: String) {
                            val clean = streamUrl.trim()
                            if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(clean) || isBlockedAdUrl(clean)) return
                            post {
                                if (isSniffableVideoUrl(clean)) {
                                    OmniBeatDetectedStreamCache.recordStream(activeMovie.pageUrl, clean, targetUrl)
                                }
                                offscreenExtractPageUrl = ""
                                scope.launch {
                                    val plan = OmniBeatAdaptiveStreamRouter.resolveOptimalPlan(
                                        rawUrl = clean,
                                        referer = targetUrl,
                                        sourceBaseUrl = source.baseUrl,
                                        overrideMode = streamEngineOverride
                                    )
                                    applyAdaptivePlan(plan, targetUrl)
                                }
                            }
                        }

                        @JavascriptInterface
                        fun onExternalEmbedFound(embedUrl: String) {
                            val clean = embedUrl.trim()
                            if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(clean) || isBlockedAdUrl(clean)) return
                            post {
                                if (DooPlayMoviesRepository.isValidExternalPlayerUrl(clean, source.baseUrl) ||
                                    OmniBeatSecurityGuard.isSafeTelegramExternalUrl(clean)
                                ) {
                                    offscreenExtractPageUrl = ""
                                    extractorStatusText = if (isEn) "Loading movie..." else "טוען סרט..."
                                    scope.launch {
                                        val plan = OmniBeatAdaptiveStreamRouter.resolveOptimalPlan(
                                            rawUrl = clean,
                                            referer = targetUrl,
                                            sourceBaseUrl = source.baseUrl,
                                            overrideMode = streamEngineOverride
                                        )
                                        applyAdaptivePlan(plan, targetUrl)
                                    }
                                }
                            }
                        }

                        @JavascriptInterface
                        fun onLoginWall() {
                            post {
                                if (offscreenExtractPageUrl == targetUrl && stage == CinemaPlayerStage.EXTRACTING) {
                                    tryAutoAdvanceServer(
                                        reasonHe = "השרת אינו זמין ישירות. עובר לשרת ישיר אחר...",
                                        reasonEn = "Source server unavailable directly. Switching server..."
                                    )
                                }
                            }
                        }
                    }, "OmniOffscreenBridge")

                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val u = request?.url?.toString().orEmpty()
                            if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(u) || isBlockedAdUrl(u)) return true
                            if (request?.isForMainFrame == true && !DooPlayMoviesRepository.isSourceWebsiteUrl(u, source.baseUrl)) {
                                return true
                            }
                            return false
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            super.onPageStarted(view, url, favicon)
                            view?.evaluateJavascript(OMNI_WEBVIEW_SECURITY_SHIELD_JS, null)
                        }

                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                            val u = request?.url?.toString().orEmpty()
                            if (u.isBlank()) return null
                            if (isBlockedAdUrl(u)) {
                                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                            }
                            if (isSniffableVideoUrl(u)) {
                                val reqHdrs = request?.requestHeaders.orEmpty()
                                val ref = reqHdrs["Referer"].orEmpty().ifBlank { targetUrl }
                                OmniBeatDetectedStreamCache.recordStream(activeMovie.pageUrl, u, ref, reqHdrs)
                                // Only promote direct standalone MP4/WebM/MKV (NEVER HLS .m3u8 playlists!)
                                if (isDirectNativeMp4Url(u)) {
                                    view?.post {
                                        offscreenExtractPageUrl = ""
                                        durationSec = 0L
                                        currentPosSec = initialResumeSec
                                        nativeHasPrepared = false
                                        nativeHasRenderedVideo = false
                                        liveDomSubCue = ""
                                        nativeVideoUrl = u
                                        nativeVideoReferer = ref
                                        stage = CinemaPlayerStage.NATIVE_VIDEO
                                    }
                                }
                            }
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            view?.evaluateJavascript(extractorJs, null)
                        }

                        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                            view?.post { offscreenExtractPageUrl = "" }
                            return true
                        }
                    }
                    loadUrl(targetUrl, mapOf("Referer" to "${source.baseUrl.trimEnd('/')}/"))
                }
            }.getOrNull()

            onDispose {
                runCatching {
                    bgWebView?.apply {
                        loadUrl("about:blank")
                        stopLoading()
                        OmniBeatSecurityGuard.purgeEphemeralWebViewTraces(this, wipeAllCookies = false)
                        destroy()
                    }
                }
            }
        }
    }

    // Resolve selected server -> Adaptive Smart Router (Drive / Telegram / MP4 / HLS / Embed / Website)
    LaunchedEffect(isFetchingDetails, serverIdx, reloadNonce, streamEngineOverride) {
        if (isFetchingDetails) return@LaunchedEffect
        val srv = resolvedDetail.servers.getOrNull(serverIdx)
        if (srv == null) {
            errorMessage = if (isEn) "No streaming server available for this movie." else "לא נמצא שרת הזרמה זמין לסרט זה."
            stage = CinemaPlayerStage.ERROR_OR_LOGIN
            return@LaunchedEffect
        }

        stage = CinemaPlayerStage.EXTRACTING
        errorMessage = ""
        activeStreamPlan = null
        externalOpenUrl = ""
        hasActiveEmbedVideo = false
        hasCrossOriginIframe = false
        hasSniffedAnyMedia = false
        isEmbedBuffering = false
        showStallSwitchHint = false
        stallHintDismissed = false
        pageFinishedAtMs = 0L
        postLoadFetchCount.set(0)
        bgProbeCount.set(0)
        bgProbedUrls.clear()
        activeEmbedUrl = ""
        lastVerifiedEmbedUrl = ""
        mainFrameErrorHit = false
        pageFinishedForServer = false
        botChallengeState = ""
        lastAutoAdvancedServer = -1
        val nextSession = webSessionRef.incrementAndGet()
        embedSessionToken = nextSession
        bridgeSecret = OmniBeatSecurityGuard.generateSecureToken("br")
        webViewRef?.let { wv ->
            wv.stopLoading()
            wv.loadUrl("about:blank")
        }
        offscreenExtractPageUrl = ""
        nativeVideoUrl = ""
        nativeVideoReferer = ""
        nativeFailedForServer = false
        nativeHasPrepared = false
        nativeHasRenderedVideo = false
        isNativeBuffering = false
        durationSec = 0L
        seekGraceUntilMs = 0L
        liveDomSubCue = ""

        val rawCandidateUrl = if (srv.isHeadlessPageExtractor) {
            srv.embedUrl.ifBlank { activeMovie.pageUrl }
        } else {
            extractorStatusText = if (isEn) "Connecting to ${srv.label}..." else "מתחבר אל ${srv.label}..."
            DooPlayMoviesRepository.resolveServerOptionUrl(source, srv, activeMovie.pageUrl)
        }

        if (rawCandidateUrl.isBlank()) {
            tryAutoAdvanceServer(
                reasonHe = "שרת זה לא החזיר קישור וידאו זמין.",
                reasonEn = "This server did not return an available video link."
            )
            return@LaunchedEffect
        }

        extractorStatusText = if (isEn) "Loading..." else "טוען סרט..."

        val optimalPlan = OmniBeatAdaptiveStreamRouter.resolveOptimalPlan(
            rawUrl = rawCandidateUrl,
            referer = activeMovie.pageUrl,
            sourceBaseUrl = source.baseUrl,
            overrideMode = streamEngineOverride,
            isHeadlessHint = srv.isHeadlessPageExtractor
        )
        applyAdaptivePlan(optimalPlan, activeMovie.pageUrl)
    }

    // Watchdog: offscreen extractor timeout (10s) or external embed load timeout (11s)
    // Also guarantees lifting the dark EXTRACTING curtain once onPageFinished succeeds!
    LaunchedEffect(stage, serverIdx, offscreenExtractPageUrl, activeEmbedUrl, pageFinishedForServer, reloadNonce) {
        if (stage != CinemaPlayerStage.EXTRACTING || isFetchingDetails) return@LaunchedEffect
        val watchedIdx = serverIdx
        val watchedSession = embedSessionToken
        if (offscreenExtractPageUrl.isNotBlank()) {
            delay(10_000L)
            if (stage == CinemaPlayerStage.EXTRACTING && serverIdx == watchedIdx && embedSessionToken == watchedSession && offscreenExtractPageUrl.isNotBlank()) {
                tryAutoAdvanceServer(
                    reasonHe = "לא נמצא קישור וידאו ישיר בשרת זה. עובר לשרת הבא...",
                    reasonEn = "No direct video link found on this server. Switching...",
                    fromServerIdx = watchedIdx
                )
            }
        } else if (activeEmbedUrl.isNotBlank() && !isSourceWebPageUrl(activeEmbedUrl, source.baseUrl)) {
            if (pageFinishedForServer && !mainFrameErrorHit) {
                // Guaranteed curtain lift: never leave the user trapped behind EXTRACTING after the embed page finished loading!
                delay(1_400L)
                if (stage == CinemaPlayerStage.EXTRACTING && serverIdx == watchedIdx && embedSessionToken == watchedSession && !mainFrameErrorHit) {
                    lastVerifiedEmbedUrl = activeEmbedUrl
                    stage = CinemaPlayerStage.CLEAN_EMBED
                }
            } else {
                delay(11_000L)
                if (stage == CinemaPlayerStage.EXTRACTING && serverIdx == watchedIdx && embedSessionToken == watchedSession && activeEmbedUrl.isNotBlank() && botChallengeState.isBlank()) {
                    tryAutoAdvanceServer(
                        reasonHe = "השרת לא הגיב בזמן. עובר אוטומטית לשרת הבא...",
                        reasonEn = "Server timed out. Switching automatically...",
                        fromServerIdx = watchedIdx
                    )
                }
            }
        }
    }

    // Stall detector & auto-recovery:
    // Checks AudioManager.isMusicActive + sniffed media chunks so the pill NEVER appears while a movie is playing,
    // auto-hides after 9s, and can always be dismissed with its X button.
    LaunchedEffect(stage, hasActiveEmbedVideo, hasCrossOriginIframe, hasSniffedAnyMedia, isEmbedBuffering, stallHintDismissed, currentPosSec, serverIdx, reloadNonce) {
        val isStalledState = stage == CinemaPlayerStage.CLEAN_EMBED &&
            !stallHintDismissed &&
            ((!hasActiveEmbedVideo && !hasSniffedAnyMedia) || (!hasCrossOriginIframe && isEmbedBuffering))
        if (!isStalledState) {
            showStallSwitchHint = false
            return@LaunchedEffect
        }
        val watchedIdx = serverIdx
        val watchedSession = embedSessionToken
        val watchedPos = currentPosSec
        delay(7_500L)
        val audioActive = runCatching {
            (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.isMusicActive == true
        }.getOrDefault(false)
        if (audioActive) {
            hasSniffedAnyMedia = true
            showStallSwitchHint = false
            return@LaunchedEffect
        }
        if (!isCleanScreen &&
            stage == CinemaPlayerStage.CLEAN_EMBED &&
            !stallHintDismissed &&
            serverIdx == watchedIdx &&
            embedSessionToken == watchedSession &&
            ((!hasActiveEmbedVideo && !hasSniffedAnyMedia) || (!hasCrossOriginIframe && isEmbedBuffering && currentPosSec == watchedPos))
        ) {
            showStallSwitchHint = true
            if (hasActiveEmbedVideo) controlsVisible = true
        }
        if (userPickedServerManually || hasCrossOriginIframe) return@LaunchedEffect
        delay(7_000L)
        val audioActiveLater = runCatching {
            (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.isMusicActive == true
        }.getOrDefault(false)
        if (audioActiveLater) {
            hasSniffedAnyMedia = true
            showStallSwitchHint = false
            return@LaunchedEffect
        }
        if (stage == CinemaPlayerStage.CLEAN_EMBED &&
            !stallHintDismissed &&
            !hasCrossOriginIframe &&
            !interactiveSourceMode &&
            serverIdx == watchedIdx &&
            embedSessionToken == watchedSession &&
            (!hasActiveEmbedVideo || (isEmbedBuffering && currentPosSec == watchedPos))
        ) {
            val hasUntriedServer = resolvedDetail.servers.indices.any { idx ->
                idx != watchedIdx && idx !in triedServers && !resolvedDetail.servers[idx].isHeadlessPageExtractor
            }
            if (hasUntriedServer) {
                tryAutoAdvanceServer(
                    reasonHe = "השרת לא מגיב. עובר אוטומטית לשרת הבא...",
                    reasonEn = "Server not responding. Switching automatically...",
                    fromServerIdx = watchedIdx
                )
            }
        }
    }

    // Real-time OS AudioPlayback sync for cross-origin server embeds (where JS cannot read <video> inside iframe):
    // Immediately detects when the user manually pauses or resumes inside the server player so `isPlaying` & `MediaSession` stay 100% accurate!
    DisposableEffect(stage, hasActiveEmbedVideo, isMuted) {
        if (stage != CinemaPlayerStage.CLEAN_EMBED || hasActiveEmbedVideo || isMuted) {
            onDispose {}
        } else {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val mainHandler = Handler(Looper.getMainLooper())
            var pendingPauseRunnable: Runnable? = null

            fun syncFromSystemAudio(audioActive: Boolean) {
                if (System.currentTimeMillis() - lastLocalPlaybackCmdAtMs < 1_400L) return
                pendingPauseRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingPauseRunnable = null
                if (audioActive) {
                    isPlaying = true
                } else {
                    val r = Runnable {
                        if (stage == CinemaPlayerStage.CLEAN_EMBED && !hasActiveEmbedVideo && !isMuted) {
                            if (System.currentTimeMillis() - lastLocalPlaybackCmdAtMs >= 1_400L) {
                                val stillSilent = runCatching { am?.isMusicActive == true }.getOrDefault(false).not()
                                if (stillSilent) isPlaying = false
                            }
                        }
                    }
                    pendingPauseRunnable = r
                    mainHandler.postDelayed(r, 420L)
                }
            }

            var playbackCb: AudioManager.AudioPlaybackCallback? = null
            if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val cb = object : AudioManager.AudioPlaybackCallback() {
                    override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                        val activeNow = runCatching { am.isMusicActive }.getOrDefault(false) ||
                            configs?.any { it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA } == true
                        syncFromSystemAudio(activeNow)
                    }
                }
                playbackCb = cb
                runCatching { am.registerAudioPlaybackCallback(cb, mainHandler) }
            }

            onDispose {
                pendingPauseRunnable?.let { mainHandler.removeCallbacks(it) }
                if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && playbackCb != null) {
                    runCatching { am.unregisterAudioPlaybackCallback(playbackCb) }
                }
            }
        }
    }

    LaunchedEffect(stage, hasActiveEmbedVideo, isMuted) {
        if (stage != CinemaPlayerStage.CLEAN_EMBED || hasActiveEmbedVideo || isMuted) return@LaunchedEffect
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return@LaunchedEffect
        var silentStreak = 0
        while (stage == CinemaPlayerStage.CLEAN_EMBED && !hasActiveEmbedVideo && !isMuted) {
            delay(350L)
            if (System.currentTimeMillis() - lastLocalPlaybackCmdAtMs < 1_400L) {
                silentStreak = 0
                continue
            }
            val activeAudio = runCatching { am.isMusicActive }.getOrDefault(false)
            if (activeAudio) {
                silentStreak = 0
                if (!isPlaying) isPlaying = true
            } else {
                silentStreak++
                if (silentStreak >= 2 && isPlaying) {
                    isPlaying = false
                }
            }
        }
    }

    // Auto-dismiss stall pill as soon as audio starts playing OR after 9 seconds max
    LaunchedEffect(showStallSwitchHint, stage) {
        if (!showStallSwitchHint || stage != CinemaPlayerStage.CLEAN_EMBED) return@LaunchedEffect
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        for (tick in 0 until 9) {
            delay(1_000L)
            if (hasActiveEmbedVideo || hasSniffedAnyMedia || runCatching { am?.isMusicActive == true }.getOrDefault(false)) {
                hasSniffedAnyMedia = true
                showStallSwitchHint = false
                return@LaunchedEffect
            }
        }
        showStallSwitchHint = false
        stallHintDismissed = true
    }

    LaunchedEffect(stage, nativeVideoViewRef, nativeHasPrepared) {
        while (stage == CinemaPlayerStage.NATIVE_VIDEO) {
            val vv = nativeVideoViewRef
            if (vv != null && nativeHasPrepared) {
                runCatching {
                    val pos = (vv.currentPosition / 1000L).coerceAtLeast(0L)
                    val dur = (vv.duration / 1000L).coerceAtLeast(0L)
                    // Avoid snapping the slider back to 00:00 during async seek
                    if (System.currentTimeMillis() >= seekGraceUntilMs) {
                        currentPosSec = pos
                    }
                    if (dur > 0L) durationSec = dur
                    isPlaying = vv.isPlaying
                }
            }
            delay(300L)
        }
    }

    // Native VideoView black-screen / stall watchdog:
    // Give large Google Drive MP4/MKV files 15s to fetch moov & decode first frame before falling back to WebView!
    LaunchedEffect(stage, nativeVideoUrl, nativeHasPrepared, nativeHasRenderedVideo, serverIdx, reloadNonce) {
        if (stage == CinemaPlayerStage.NATIVE_VIDEO && nativeVideoUrl.isNotBlank() && !nativeHasRenderedVideo) {
            val watchedUrl = nativeVideoUrl
            val watchedIdx = serverIdx
            val watchdogMs = if (activeStreamPlan?.origin == MovieStreamOrigin.GOOGLE_DRIVE) 15_000L else 7_500L
            delay(watchdogMs)
            if (stage == CinemaPlayerStage.NATIVE_VIDEO &&
                nativeVideoUrl == watchedUrl &&
                serverIdx == watchedIdx &&
                (!nativeHasPrepared || (!nativeHasRenderedVideo && currentPosSec == 0L))
            ) {
                nativeFailedForServer = true
                isNativeBuffering = false
                if (activeEmbedUrl.isNotBlank() && !isSourceWebPageUrl(activeEmbedUrl, source.baseUrl)) {
                    lastVerifiedEmbedUrl = activeEmbedUrl
                    nativeVideoUrl = ""
                    stage = CinemaPlayerStage.CLEAN_EMBED
                } else {
                    tryAutoAdvanceServer(
                        reasonHe = "הנגן הטבעי לא הצליח להציג תמונה משרת זה. עובר לשרת הבא...",
                        reasonEn = "Native player stalled on this server. Switching server...",
                        fromServerIdx = watchedIdx
                    )
                }
            }
        }
    }

    // Automatically stream subtitles from verified keyless sources (Wizdom API, Wizdom Stremio, OpenSubtitles v3 & REST)
    LaunchedEffect(resolvedDetail.movie.pageUrl, resolvedDetail.imdbId, resolvedDetail.tmdbId, trackedSeasonNum, trackedEpisodeNum, isFetchingDetails, publicSubsNonce) {
        if (isFetchingDetails) return@LaunchedEffect
        val imdb = resolvedDetail.imdbId
        val tmdb = resolvedDetail.tmdbId
        if (imdb.isBlank() && tmdb.isBlank()) return@LaunchedEffect
        isSearchingPublicSubs = true
        val found = OmniBeatSubtitleSourcesEngine.searchPublicSubtitles(
            imdbId = imdb,
            tmdbId = tmdb,
            originalTitle = resolvedDetail.originalTitle.ifBlank { resolvedDetail.movie.originalTitle },
            hebrewTitle = resolvedDetail.movie.title,
            isSeries = resolvedDetail.movie.isSeries,
            seasonNumber = trackedSeasonNum.coerceAtLeast(1),
            episodeNumber = trackedEpisodeNum.coerceAtLeast(1)
        ).filter { it.url !in failedSubUrls && !MovieSubtitleParser.isThumbnailOrNonSubtitleUrl(it.url) }
        if (found.isNotEmpty()) {
            val merged = (subtitleTracks + found)
                .filterNot { MovieSubtitleParser.isThumbnailOrNonSubtitleUrl(it.url) }
                .distinctBy { it.url.trim().lowercase().ifBlank { it.id } }
            subtitleTracks = merged
            val cur = merged.getOrNull(activeSubIndex)
            val curIsHebrew = cur != null && (cur.language.equals("he", true) || cur.label.contains("עברית")) && cur.url !in failedSubUrls
            val firstHebrewIdx = merged.indexOfFirst {
                (it.language.equals("he", true) || it.label.contains("עברית")) && it.url !in failedSubUrls
            }
            if (!userManuallySelectedSub && (activeSubIndex < 0 || cur == null || cur.url in failedSubUrls || (!curIsHebrew && firstHebrewIdx >= 0))) {
                activeSubIndex = if (firstHebrewIdx >= 0) firstHebrewIdx else merged.indexOfFirst { it.url !in failedSubUrls }
            }
        }
        isSearchingPublicSubs = false
    }

    // Download & parse selected subtitle track with automatic failover to next valid track on error!
    LaunchedEffect(activeSubIndex, subtitleTracks, failedSubUrls) {
        val idx = activeSubIndex
        val trk = subtitleTracks.getOrNull(idx) ?: run {
            isLoadingActiveSub = false
            return@LaunchedEffect
        }
        if (trk.cues.isNotEmpty()) {
            isLoadingActiveSub = false
            return@LaunchedEffect
        }
        if (trk.url.isBlank() || trk.url in failedSubUrls) {
            isLoadingActiveSub = false
            return@LaunchedEffect
        }
        isLoadingActiveSub = true
        val loaded = OmniBeatSubtitleSourcesEngine.downloadAndParseSubtitle(
            url = trk.url,
            label = trk.label,
            language = trk.language,
            referer = activeEmbedUrl.ifBlank { activeMovie.pageUrl }
        )
        if (loaded != null && loaded.cues.isNotEmpty()) {
            subtitleTracks = subtitleTracks.toMutableList().also { list ->
                if (idx in list.indices && list[idx].url == trk.url) list[idx] = loaded
            }
            isLoadingActiveSub = false
        } else {
            val updatedFailed = failedSubUrls + trk.url
            failedSubUrls = updatedFailed
            isLoadingActiveSub = false
            if (!userManuallySelectedSub) {
                // Auto-advance to next untried Hebrew track, then any untried track
                val nextHe = subtitleTracks.indices.firstOrNull { i ->
                    val cand = subtitleTracks[i]
                    cand.url.isNotBlank() && cand.url !in updatedFailed &&
                        (cand.language.equals("he", true) || cand.label.contains("עברית"))
                }
                val nextAny = nextHe ?: subtitleTracks.indices.firstOrNull { i ->
                    val cand = subtitleTracks[i]
                    cand.cues.isNotEmpty() || (cand.url.isNotBlank() && cand.url !in updatedFailed)
                }
                activeSubIndex = nextAny ?: -1
            }
        }
    }

    LaunchedEffect(controlsVisible, isPlaying, isLocked, isScrubbing, interactiveSourceMode, stage, isEmbedBuffering, currentPosSec) {
        val hudActive = (stage == CinemaPlayerStage.NATIVE_VIDEO) ||
            (stage == CinemaPlayerStage.CLEAN_EMBED && hasActiveEmbedVideo && !interactiveSourceMode)
        val actuallyPlaying = isPlaying && !isEmbedBuffering && !(stage == CinemaPlayerStage.CLEAN_EMBED && currentPosSec == 0L)
        if (hudActive && controlsVisible && actuallyPlaying && !isLocked && !isScrubbing) {
            delay(4_500L)
            controlsVisible = false
        }
    }

    // Apply dedicated player brightness (restores system brightness cleanly on exit)
    DisposableEffect(activity, displayPrefs.playerBrightness) {
        val win = activity?.window
        val prevB = win?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (win != null && displayPrefs.playerBrightness >= 0f) {
            runCatching {
                val lp = win.attributes
                lp.screenBrightness = displayPrefs.playerBrightness.coerceIn(0.05f, 1.0f)
                win.attributes = lp
            }
        }
        onDispose {
            if (win != null && displayPrefs.playerBrightness >= 0f) {
                runCatching {
                    val lp = win.attributes
                    lp.screenBrightness = prevB
                    win.attributes = lp
                }
            }
        }
    }

    // On Google Drive WebView embeds, keep Drive's native desktop player untouched (no CSS takeover or duplicate HUD!)
    LaunchedEffect(webViewRef, stage, activeEmbedUrl, aspectMode, pageFinishedForServer) {
        val wv = webViewRef ?: return@LaunchedEffect
        val isDrive = isGoogleDriveEmbedUrl(activeEmbedUrl)
        if (isDrive && (stage == CinemaPlayerStage.CLEAN_EMBED || pageFinishedForServer)) {
            wv.post {
                wv.evaluateJavascript(
                    "window.__omniVideoCtrl && window.__omniVideoCtrl.setPureVideoMode(false, '${aspectMode.cssFit}');",
                    null
                )
            }
        }
    }

    // Apply live WebView CSS picture adjustments (contrast & saturation) for embed players
    LaunchedEffect(webViewRef, stage, displayPrefs.contrast, displayPrefs.saturation, pageFinishedForServer) {
        val wv = webViewRef ?: return@LaunchedEffect
        if (stage == CinemaPlayerStage.CLEAN_EMBED || pageFinishedForServer) {
            val c = "%.2f".format(java.util.Locale.US, displayPrefs.contrast)
            val s = "%.2f".format(java.util.Locale.US, displayPrefs.saturation)
            val filterCss = if (kotlin.math.abs(displayPrefs.contrast - 1f) < 0.02f && kotlin.math.abs(displayPrefs.saturation - 1f) < 0.02f) {
                "none"
            } else {
                "contrast($c) saturate($s)"
            }
            val js = if (filterCss == "none") {
                """(function(){try{var st=document.getElementById('__omni_pic_flt');if(st)st.remove();}catch(e){}})();"""
            } else {
                """(function(){try{var st=document.getElementById('__omni_pic_flt');if(!st){st=document.createElement('style');st.id='__omni_pic_flt';(document.head||document.documentElement).appendChild(st);}st.textContent='video{filter:$filterCss !important;}';}catch(e){}})();"""
            }
            wv.post { wv.evaluateJavascript(js, null) }
        }
    }

    // Apply LoudnessEnhancer dialogue / audio boost on native playback
    DisposableEffect(nativeMediaPlayerRef, displayPrefs.audioBoostPercent, stage) {
        var enhancer: LoudnessEnhancer? = null
        val mp = nativeMediaPlayerRef
        if (stage == CinemaPlayerStage.NATIVE_VIDEO && mp != null && displayPrefs.audioBoostPercent > 100) {
            runCatching {
                val gainMb = ((displayPrefs.audioBoostPercent - 100) * 14).coerceIn(0, 1500)
                enhancer = LoudnessEnhancer(mp.audioSessionId).apply {
                    setTargetGain(gainMb)
                    enabled = true
                }
            }
        }
        onDispose {
            runCatching { enhancer?.enabled = false; enhancer?.release() }
        }
    }

    LaunchedEffect(sleepRemainingMin) {
        if (sleepRemainingMin > 0) {
            delay(60_000L)
            val next = sleepRemainingMin - 1
            sleepRemainingMin = next
            if (next == 0) {
                if (stage == CinemaPlayerStage.NATIVE_VIDEO) {
                    runCatching { nativeVideoViewRef?.pause() }
                } else {
                    webViewRef?.evaluateJavascript("window.__omniVideoCtrl && window.__omniVideoCtrl.pause();", null)
                }
                isPlaying = false
            }
        }
    }

    LaunchedEffect(gestureHudLabel) {
        if (gestureHudLabel != null) { delay(1_100L); gestureHudLabel = null }
    }
    LaunchedEffect(seekFeedbackText) {
        if (seekFeedbackText != null) { delay(900L); seekFeedbackText = null }
    }

    fun execJs(js: String) {
        webViewRef?.post { webViewRef?.evaluateJavascript(js, null) }
    }

    fun dispatchWebViewKeyFallback(keyCode: Int) {
        val wv = webViewRef ?: return
        wv.post {
            runCatching {
                if (!wv.hasFocus()) wv.requestFocus()
                wv.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
                wv.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            }
        }
    }

    fun execJsWithWebKeyFallback(jsExpr: String, fallbackKeyCode: Int, secondaryKeyCode: Int = -1) {
        val wv = webViewRef ?: return
        wv.post {
            wv.evaluateJavascript("(function(){try{return $jsExpr;}catch(e){return 'no_video';}})()") { res ->
                val ok = res != null && res.contains("ok")
                if (!ok) {
                    dispatchWebViewKeyFallback(fallbackKeyCode)
                    if (secondaryKeyCode > 0) dispatchWebViewKeyFallback(secondaryKeyCode)
                }
            }
        }
    }

    fun execWebPlayPauseVerified(wantPlay: Boolean) {
        val wv = webViewRef ?: return
        val cmdAtMs = System.currentTimeMillis()
        lastLocalPlaybackCmdAtMs = cmdAtMs
        val jsMethod = if (wantPlay) "play()" else "pause()"
        val mediaKey = if (wantPlay) KeyEvent.KEYCODE_MEDIA_PLAY else KeyEvent.KEYCODE_MEDIA_PAUSE
        val verifyDelayMs = if (wantPlay) 420L else 260L
        wv.post {
            wv.evaluateJavascript("(function(){try{return window.__omniVideoCtrl ? window.__omniVideoCtrl.$jsMethod : 'no_video';}catch(e){return 'no_video';}})()") { res ->
                val ok = res != null && res.contains("ok")
                if (ok) {
                    isPlaying = wantPlay
                } else {
                    // Cross-origin iframe fallback: try dedicated media key FIRST, and ONLY send SPACE if audio state didn't change!
                    // Prevents double-toggling (play -> pause) on embeds that handle both media keys and Spacebar.
                    dispatchWebViewKeyFallback(mediaKey)
                    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    if (!isMuted && am != null) {
                        wv.postDelayed({
                            if (lastLocalPlaybackCmdAtMs != cmdAtMs || stage != CinemaPlayerStage.CLEAN_EMBED || hasActiveEmbedVideo) return@postDelayed
                            val nowActive = runCatching { am.isMusicActive }.getOrDefault(wantPlay)
                            if (nowActive != wantPlay) {
                                dispatchWebViewKeyFallback(KeyEvent.KEYCODE_SPACE)
                            }
                        }, verifyDelayMs)
                    } else {
                        dispatchWebViewKeyFallback(KeyEvent.KEYCODE_SPACE)
                    }
                }
            }
        }
    }

    fun playOnly() {
        lastLocalPlaybackCmdAtMs = System.currentTimeMillis()
        if (stage == CinemaPlayerStage.NATIVE_VIDEO) {
            val vv = nativeVideoViewRef ?: return
            if (!nativeHasPrepared) return
            runCatching {
                if (!vv.isPlaying) vv.start()
                isPlaying = true
            }
        } else {
            isPlaying = true
            execWebPlayPauseVerified(wantPlay = true)
        }
    }

    fun pauseOnly() {
        lastLocalPlaybackCmdAtMs = System.currentTimeMillis()
        if (stage == CinemaPlayerStage.NATIVE_VIDEO) {
            val vv = nativeVideoViewRef ?: return
            if (!nativeHasPrepared) return
            runCatching {
                if (vv.isPlaying) vv.pause()
                isPlaying = false
                if (currentPosSec > 5L) OmniBeatMoviesStore.saveWatchProgress(context, activeMovie, currentPosSec, durationSec, serverIdx, trackedSeasonNum, trackedEpisodeNum)
            }
        } else {
            isPlaying = false
            execWebPlayPauseVerified(wantPlay = false)
            if (currentPosSec > 5L) {
                OmniBeatMoviesStore.saveWatchProgress(context, activeMovie, currentPosSec, durationSec, serverIdx, trackedSeasonNum, trackedEpisodeNum)
            }
        }
    }

    fun togglePlayPause() {
        lastLocalPlaybackCmdAtMs = System.currentTimeMillis()
        if (stage == CinemaPlayerStage.NATIVE_VIDEO) {
            val vv = nativeVideoViewRef ?: return
            if (!nativeHasPrepared) return
            runCatching {
                if (vv.isPlaying) {
                    vv.pause()
                    isPlaying = false
                    if (currentPosSec > 5L) OmniBeatMoviesStore.saveWatchProgress(context, activeMovie, currentPosSec, durationSec, serverIdx, trackedSeasonNum, trackedEpisodeNum)
                } else {
                    vv.start()
                    isPlaying = true
                }
            }
        } else if (!hasActiveEmbedVideo && !isMuted) {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val currentlyActive = runCatching { am?.isMusicActive == true }.getOrDefault(isPlaying)
            if (currentlyActive) pauseOnly() else playOnly()
        } else {
            val wv = webViewRef ?: return
            wv.post {
                wv.evaluateJavascript("(function(){try{return window.__omniVideoCtrl ? window.__omniVideoCtrl.toggle() : 'no_video';}catch(e){return 'no_video';}})()") { res ->
                    when {
                        res != null && res.contains("ok_playing") -> isPlaying = true
                        res != null && res.contains("ok_paused") -> {
                            isPlaying = false
                            if (currentPosSec > 5L) {
                                OmniBeatMoviesStore.saveWatchProgress(context, activeMovie, currentPosSec, durationSec, serverIdx, trackedSeasonNum, trackedEpisodeNum)
                            }
                        }
                        else -> {
                            dispatchWebViewKeyFallback(KeyEvent.KEYCODE_SPACE)
                            isPlaying = !isPlaying
                            if (!isPlaying && currentPosSec > 5L) {
                                OmniBeatMoviesStore.saveWatchProgress(context, activeMovie, currentPosSec, durationSec, serverIdx, trackedSeasonNum, trackedEpisodeNum)
                            }
                        }
                    }
                }
            }
        }
    }

    fun toggleMute() {
        val nextMuted = !isMuted
        isMuted = nextMuted
        if (stage == CinemaPlayerStage.NATIVE_VIDEO) {
            val vol = if (nextMuted) 0f else 1f
            runCatching { nativeMediaPlayerRef?.setVolume(vol, vol) }
        } else {
            execJs("window.__omniVideoCtrl && window.__omniVideoCtrl.setMuted($nextMuted);")
        }
        gestureHudIcon = if (nextMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp
        gestureHudLabel = if (nextMuted) (if (isEn) "Muted" else "מושתק") else (if (isEn) "Unmuted" else "שמע פעיל")
    }

    fun cycleAbLoop() {
        when {
            loopPointASec < 0L -> {
                loopPointASec = currentPosSec
                loopPointBSec = -1L
                cinemaBannerText = if (isEn) "Loop Point A set (${formatCinemaTime(currentPosSec)})" else "נקודת לופ A נשמרה (${formatCinemaTime(currentPosSec)})"
            }
            loopPointBSec < 0L -> {
                if (currentPosSec > loopPointASec + 2L) {
                    loopPointBSec = currentPosSec
                    cinemaBannerText = if (isEn) {
                        "A-B Loop Active (${formatCinemaTime(loopPointASec)} - ${formatCinemaTime(loopPointBSec)})"
                    } else {
                        "לופ A-B פעיל (${formatCinemaTime(loopPointASec)} - ${formatCinemaTime(loopPointBSec)})"
                    }
                } else {
                    loopPointASec = -1L
                    cinemaBannerText = if (isEn) "Loop cancelled (B must be after A)" else "הלופ בוטל (יש לבחור נקודה B אחרי A)"
                }
            }
            else -> {
                loopPointASec = -1L
                loopPointBSec = -1L
                cinemaBannerText = if (isEn) "A-B Loop Cleared" else "לופ A-B בוטל"
            }
        }
    }

    fun bookmarkCurrentScene() {
        val pos = currentPosSec.coerceAtLeast(0L)
        OmniBeatMoviesStore.addSceneBookmark(
            context = context,
            movieKey = activeMovie.pageUrl,
            positionSec = pos,
            label = if (isEn) "Scene ${formatCinemaTime(pos)}" else "סצנה ${formatCinemaTime(pos)}"
        )
        cinemaBannerText = if (isEn) "Bookmarked at ${formatCinemaTime(pos)}" else "סימניית סצנה נשמרה ב-${formatCinemaTime(pos)}"
    }

    fun seekBy(deltaSec: Long) {
        if (stage == CinemaPlayerStage.NATIVE_VIDEO) {
            val vv = nativeVideoViewRef ?: return
            if (!nativeHasPrepared) return
            val baseMs = if (System.currentTimeMillis() < seekGraceUntilMs) currentPosSec * 1000L else vv.currentPosition.toLong()
            val maxMs = if (durationSec > 0L) durationSec * 1000L else Long.MAX_VALUE
            val nextMs = (baseMs + (deltaSec * 1000L)).coerceIn(0L, maxMs)
            seekGraceUntilMs = System.currentTimeMillis() + 1_500L
            val mp = nativeMediaPlayerRef
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mp != null) {
                runCatching { mp.seekTo(nextMs, MediaPlayer.SEEK_CLOSEST) }.onFailure { runCatching { vv.seekTo(nextMs.toInt()) } }
            } else {
                runCatching { vv.seekTo(nextMs.toInt()) }
            }
            currentPosSec = (nextMs / 1000L)
        } else {
            val keyFallback = if (deltaSec >= 0L) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
            execJsWithWebKeyFallback("window.__omniVideoCtrl ? window.__omniVideoCtrl.seekBy($deltaSec) : 'no_video'", keyFallback)
            currentPosSec = (currentPosSec + deltaSec).coerceAtLeast(0L)
        }
        seekFeedbackText = if (deltaSec > 0) "+${deltaSec}s" else "${deltaSec}s"
    }

    fun seekTo(targetSec: Long) {
        val maxSec = if (durationSec > 0L) durationSec else Long.MAX_VALUE
        val safeSec = targetSec.coerceIn(0L, maxSec)
        if (stage == CinemaPlayerStage.NATIVE_VIDEO) {
            val vv = nativeVideoViewRef ?: return
            if (!nativeHasPrepared) return
            val targetMs = safeSec * 1000L
            seekGraceUntilMs = System.currentTimeMillis() + 1_500L
            val mp = nativeMediaPlayerRef
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mp != null) {
                runCatching { mp.seekTo(targetMs, MediaPlayer.SEEK_CLOSEST) }.onFailure { runCatching { vv.seekTo(targetMs.toInt()) } }
            } else {
                runCatching { vv.seekTo(targetMs.toInt()) }
            }
            currentPosSec = safeSec
        } else {
            execJs("window.__omniVideoCtrl && window.__omniVideoCtrl.seekTo($safeSec);")
            currentPosSec = safeSec
        }
    }

    fun applySpeed(speed: Float) {
        playbackSpeed = speed
        if (stage == CinemaPlayerStage.NATIVE_VIDEO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                runCatching {
                    val vv = nativeVideoViewRef
                    val wasPlaying = vv?.isPlaying ?: isPlaying
                    nativeMediaPlayerRef?.let { mp ->
                        mp.playbackParams = mp.playbackParams.setSpeed(speed)
                        if (!wasPlaying && vv?.isPlaying == true) vv.pause()
                    }
                }
            }
        } else {
            execJs("window.__omniVideoCtrl && window.__omniVideoCtrl.setSpeed($speed);")
        }
    }

    fun applyAspect(mode: CinemaAspectMode) {
        aspectMode = mode
        if (stage != CinemaPlayerStage.NATIVE_VIDEO) {
            execJs("window.__omniVideoCtrl && window.__omniVideoCtrl.setFit('${mode.cssFit}');")
        }
    }

    fun ingestSniffedSubtitleUrl(
        url: String,
        reqHeaders: Map<String, String> = emptyMap(),
        isLiveServerFetch: Boolean = false
    ) {
        val clean = url.trim()
        if (!isLikelyRealSubtitleUrl(clean) || clean in failedSubUrls) return
        OmniBeatDetectedStreamCache.recordSubtitle(activeMovie.pageUrl, clean)
        scope.launch {
            val existing = subtitleTracks.firstOrNull { it.url.equals(clean, true) && it.cues.isNotEmpty() }
            if (existing != null) {
                if (isLiveServerFetch) {
                    OmniBeatDetectedStreamCache.recordCapturedSubtitleTrack(activeMovie.pageUrl, existing, isOnScreenShowing = true)
                    activeServerOnScreenSubTrack = existing
                }
                return@launch
            }
            val refFromHdrs = reqHeaders.keys.firstOrNull { it.equals("Referer", true) }?.let { reqHeaders[it] }.orEmpty()
            val effRef = refFromHdrs.ifBlank { activeEmbedUrl.ifBlank { activeMovie.pageUrl } }
            val urlHeHint = clean.contains("/he", true) || clean.contains(".he.", true) ||
                clean.contains("heb", true) || clean.contains("iw", true) || clean.contains("lang=he", true)
            val loaded = OmniBeatSubtitleSourcesEngine.downloadAndParseSubtitle(
                url = clean,
                label = if (urlHeHint) "עברית • כתוביות מהשרת" else "כתוביות מהשרת #${subtitleTracks.size + 1}",
                language = if (urlHeHint) "he" else "auto",
                referer = effRef,
                extraHeaders = reqHeaders
            )
            if (loaded != null && loaded.cues.isNotEmpty()) {
                val hasHebrewText = loaded.cues.take(10).any { c -> c.text.any { ch -> ch in '\u0590'..'\u05FF' } }
                val finalTrack = if (hasHebrewText && loaded.language != "he") {
                    loaded.copy(language = "he", label = "עברית • כתוביות מהשרת")
                } else loaded
                OmniBeatDetectedStreamCache.recordCapturedSubtitleTrack(
                    pageUrl = activeMovie.pageUrl,
                    track = finalTrack,
                    isOnScreenShowing = isLiveServerFetch || activeServerOnScreenSubTrack == null
                )
                if (isLiveServerFetch || activeServerOnScreenSubTrack == null) {
                    activeServerOnScreenSubTrack = finalTrack
                }
                val merged = (listOf(finalTrack) + subtitleTracks.filterNot { it.url.equals(clean, true) })
                    .distinctBy { it.url.trim().lowercase().ifBlank { it.id } }
                subtitleTracks = merged
                val cur = merged.getOrNull(activeSubIndex)
                val curIsHe = cur != null && (cur.language.equals("he", true) || cur.label.contains("עברית")) && cur.cues.isNotEmpty()
                if (!userManuallySelectedSub && (activeSubIndex < 0 || isLiveServerFetch || (!curIsHe && (urlHeHint || hasHebrewText)))) {
                    activeSubIndex = merged.indexOfFirst { it.url.equals(clean, true) }
                }
            }
        }
    }

    val activeLoadedTrack = subtitleTracks.getOrNull(activeSubIndex)
    val hasLoadedParsedTrack = activeLoadedTrack != null && activeLoadedTrack.cues.isNotEmpty()
    val parsedSubText = remember(subtitleTracks, activeSubIndex, currentPosSec, subStyle.syncOffsetMs) {
        val trk = subtitleTracks.getOrNull(activeSubIndex)
        if (trk != null && trk.cues.isNotEmpty()) {
            MovieSubtitleParser.activeCueAt(trk.cues, currentPosSec * 1000L, subStyle.syncOffsetMs)
        } else ""
    }
    val safeDomCue = liveDomSubCue.takeUnless { MovieSubtitleParser.isThumbnailSpriteCueText(it) }.orEmpty()
    // When a real external/parsed subtitle track is loaded, show ONLY that track so foreign/sprite DOM cues never bleed into pauses!
    val displayedSubtitle = if (subStyle.enabled) {
        if (hasLoadedParsedTrack) parsedSubText else safeDomCue
    } else ""

    val isSeriesMedia = OmniBeatMoviesStore.isSeriesOrEpisodeItem(activeMovie)
    val cleanEmbedBridgeJs = remember(initialResumeSec, embedSessionToken, bridgeSecret, isSeriesMedia) {
        buildCleanEmbedBridgeJs(initialResumeSec, embedSessionToken, bridgeSecret, isSeries = isSeriesMedia)
    }

    // Prevent stuck 2.0x hold speed if screen is locked or server/stage changes mid-press
    LaunchedEffect(isLocked, serverIdx, stage) {
        if (isHold2xActive) {
            isHold2xActive = false
            applySpeed(preHoldSpeed)
        }
    }

    // A-B Scene Loop enforcement
    LaunchedEffect(currentPosSec, loopPointASec, loopPointBSec, isPlaying) {
        if (isPlaying && loopPointASec >= 0L && loopPointBSec > loopPointASec + 1L && currentPosSec >= loopPointBSec) {
            seekTo(loopPointASec)
        }
    }

    // Periodic progress auto-save heartbeat every 15s
    LaunchedEffect(isPlaying, activeMovie.pageUrl, trackedSeasonNum, trackedEpisodeNum) {
        while (isPlaying) {
            delay(15_000L)
            if (currentPosSec > 5L) {
                OmniBeatMoviesStore.saveWatchProgress(context, activeMovie, currentPosSec, durationSec, serverIdx, trackedSeasonNum, trackedEpisodeNum)
            }
        }
    }

    CinemaHeadphoneMediaSessionEffect(
        title = activeMovie.title,
        isPlaying = isPlaying,
        currentPosSec = currentPosSec,
        durationSec = durationSec,
        playbackSpeed = playbackSpeed,
        displayPrefs = displayPrefs,
        isEn = isEn,
        isWebViewStage = (stage != CinemaPlayerStage.NATIVE_VIDEO),
        hasDirectVideoState = (stage == CinemaPlayerStage.NATIVE_VIDEO || hasActiveEmbedVideo),
        isMuted = isMuted,
        onPlay = { playOnly() },
        onPause = { pauseOnly() },
        onTogglePlayPause = { togglePlayPause() },
        onSeekBy = { d -> seekBy(d) },
        onSeekTo = { s -> seekTo(s) },
        onNextServer = if (resolvedDetail.servers.size > 1) {
            {
                userPickedServerManually = true
                val nextIdx = (serverIdx + 1) % resolvedDetail.servers.size
                triedServers = triedServers - nextIdx
                serverIdx = nextIdx
                reloadNonce++
            }
        } else null,
        onToggleSubtitles = { OmniBeatMoviesStore.updateSubtitleStyle(context) { it.copy(enabled = !it.enabled) } },
        onToggleMute = { toggleMute() },
        onHeadphoneHudMessage = { msg, icon ->
            gestureHudIcon = icon
            gestureHudLabel = msg
        },
        onConnectedHeadphoneChanged = { dev -> connectedHeadphoneName = dev }
    )

    BackHandler {
        when {
            isCleanScreen -> isCleanScreen = false
            isLocked -> controlsVisible = true
            else -> exitPlayerCleanly()
        }
    }

    val isDriveWebEmbed = stage == CinemaPlayerStage.CLEAN_EMBED && isGoogleDriveEmbedUrl(activeEmbedUrl)
    val useFullCinemaHud = !isCleanScreen && !isDriveWebEmbed && (
        (stage == CinemaPlayerStage.NATIVE_VIDEO) ||
            (stage == CinemaPlayerStage.CLEAN_EMBED && hasActiveEmbedVideo && !interactiveSourceMode)
        )

    // HARD DOMAIN FIREWALL: Visible WebView NEVER mounts or shows any source website URL!
    val safeExternalEmbedUrl = activeEmbedUrl.takeIf { it.isNotBlank() && !isSourceWebPageUrl(it, source.baseUrl) }.orEmpty()

    // Live references so WebViewClient & JavascriptInterface NEVER read stale server/session closures!
    val latestSafeEmbedUrl by rememberUpdatedState(safeExternalEmbedUrl)
    val latestBridgeJs by rememberUpdatedState(cleanEmbedBridgeJs)
    val latestSessionToken by rememberUpdatedState(embedSessionToken)
    val latestBridgeSecret by rememberUpdatedState(bridgeSecret)
    val latestMoviePageUrl by rememberUpdatedState(activeMovie.pageUrl)
    val latestIsSeries by rememberUpdatedState(isSeriesMedia)
    val latestTrackedSeason by rememberUpdatedState(trackedSeasonNum)
    val latestTrackedEpisode by rememberUpdatedState(trackedEpisodeNum)
    val latestSeriesSeasons by rememberUpdatedState(seriesSeasons)

    // SPA hydration guard: re-inject bridge JS cleanly after 1.5s & 3.5s in case an embed SPA hydrates after onPageFinished
    LaunchedEffect(safeExternalEmbedUrl, embedSessionToken, reloadNonce) {
        if (safeExternalEmbedUrl.isNotBlank() && stage != CinemaPlayerStage.NATIVE_VIDEO) {
            delay(1_500L)
            if (safeExternalEmbedUrl == latestSafeEmbedUrl && stage != CinemaPlayerStage.NATIVE_VIDEO) {
                webViewRef?.evaluateJavascript(latestBridgeJs, null)
            }
            delay(2_000L)
            if (safeExternalEmbedUrl == latestSafeEmbedUrl && stage != CinemaPlayerStage.NATIVE_VIDEO && !hasActiveEmbedVideo) {
                webViewRef?.evaluateJavascript(latestBridgeJs, null)
            }
        }
    }


    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // ------------------------------------------------------------------
        // LAYER A: PERSISTENT SINGLE EXTERNAL PLAYER EMBED (Zero Zombie WebViews + Zero-Ad Popup Firewall)
        // ------------------------------------------------------------------
        if (stage != CinemaPlayerStage.ERROR_OR_LOGIN && stage != CinemaPlayerStage.NATIVE_VIDEO) {
            val scaleMod = if (aspectMode != CinemaAspectMode.FIT || displayPrefs.videoMirrorFlip) {
                Modifier.graphicsLayer {
                    scaleX = aspectMode.scale * (if (displayPrefs.videoMirrorFlip) -1f else 1f)
                    scaleY = aspectMode.scale
                }
            } else {
                Modifier
            }
            AndroidView(
                factory = { ctx ->
                    val container = FrameLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.BLACK)
                    }
                    var customFullscreenView: android.view.View? = null
                    var customViewCallback: WebChromeClient.CustomViewCallback? = null
                    val wv = WebView(ctx).apply {
                        layoutParams = FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.BLACK)
                        // Use LAYER_TYPE_NONE (default hardware-accelerated window) so <video> surfaces never render black on Android/HyperOS!
                        setLayerType(android.view.View.LAYER_TYPE_NONE, null)
                        OmniBeatSecurityGuard.hardenWebView(
                            webView = this,
                            allowFirstPartyCookies = true,
                            allowThirdPartyCookies = false,
                            strictHttpsOnly = false
                        )
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            userAgentString = DooPlayMoviesRepository.MOBILE_UA
                            // Enable multiple windows + reject onCreateWindow() so target="_blank" & window.open() ads are dropped silently
                            setSupportMultipleWindows(true)
                            javaScriptCanOpenWindowsAutomatically = false
                        }
                        addJavascriptInterface(object {
                            @JavascriptInterface
                            fun onVideoState(secret: String, session: Int, playing: Boolean, posSec: Long, durSec: Long, cueText: String, hasPlayableMedia: Boolean, isBuffering: Boolean) {
                                if (secret != latestBridgeSecret) return
                                val safeCue = cueText.take(400)
                                post {
                                    if (session != latestSessionToken || stage == CinemaPlayerStage.NATIVE_VIDEO) return@post
                                    isEmbedBuffering = isBuffering
                                    if (hasPlayableMedia) {
                                        if (!hasActiveEmbedVideo) {
                                            resolvedDetail.servers.getOrNull(serverIdx)?.let { okSrv ->
                                                val okUrl = okSrv.directStreamUrl.ifBlank { okSrv.embedUrl }
                                                if (okUrl.isNotBlank()) OmniBeatServerHealthEngine.reportPlaybackSuccess(okUrl)
                                            }
                                        }
                                        hasActiveEmbedVideo = true
                                        showStallSwitchHint = false
                                    }
                                    isPlaying = playing
                                    currentPosSec = posSec.coerceAtLeast(0L)
                                    if (durSec > 0L) durationSec = durSec
                                    val cleanCue = safeCue.replace(Regex("<[^>]+>"), "").trim()
                                    liveDomSubCue = if (MovieSubtitleParser.isThumbnailSpriteCueText(cleanCue)) "" else cleanCue
                                    val curEmbed = latestSafeEmbedUrl
                                    if (stage == CinemaPlayerStage.EXTRACTING && curEmbed.isNotBlank()) {
                                        lastVerifiedEmbedUrl = curEmbed
                                        stage = CinemaPlayerStage.CLEAN_EMBED
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onSubtitleUrl(secret: String, url: String) {
                                if (secret != latestBridgeSecret) return
                                val clean = url.trim()
                                if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(clean) || isBlockedAdUrl(clean)) return
                                post { ingestSniffedSubtitleUrl(clean) }
                            }

                            @JavascriptInterface
                            fun onServerSubtitlePayload(
                                secret: String,
                                session: Int,
                                label: String,
                                lang: String,
                                isShowing: Boolean,
                                rawPayload: String
                            ) {
                                if (secret != latestBridgeSecret) return
                                if (rawPayload.length !in 20..1_500_000) return
                                val pUrl = latestMoviePageUrl
                                scope.launch(Dispatchers.IO) {
                                    val cues = MovieSubtitleParser.parse(rawPayload)
                                    if (cues.isEmpty()) return@launch
                                    val cleanLang = lang.trim().lowercase().ifBlank {
                                        if (cues.take(8).any { c -> c.text.any { ch -> ch in '\u0590'..'\u05FF' } }) "he" else "auto"
                                    }
                                    val cleanLabel = label.trim().take(48).ifBlank {
                                        if (cleanLang == "he") "עברית • כתוביות מהשרת" else "כתוביות מהשרת"
                                    }
                                    val track = MovieSubtitleTrack(
                                        id = "srv_screen_${cleanLang}_${cleanLabel.hashCode()}",
                                        label = if (isShowing && !cleanLabel.contains("מהשרת")) "$cleanLabel • מהשרת" else cleanLabel,
                                        language = cleanLang,
                                        url = "",
                                        cues = cues,
                                        isFromSource = true
                                    )
                                    OmniBeatDetectedStreamCache.recordCapturedSubtitleTrack(pUrl, track, isOnScreenShowing = isShowing)
                                    withContext(Dispatchers.Main) {
                                        if (session != latestSessionToken) return@withContext
                                        val cur = activeServerOnScreenSubTrack
                                        if (isShowing || cur == null || track.cues.size > cur.cues.size) {
                                            activeServerOnScreenSubTrack = track
                                        }
                                        val updatedList = (listOf(track) + subtitleTracks.filterNot { it.id == track.id })
                                        subtitleTracks = updatedList
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onVideoStreamUrl(secret: String, session: Int, url: String) {
                                if (secret != latestBridgeSecret) return
                                val clean = url.trim()
                                if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(clean) || isBlockedAdUrl(clean)) return
                                post {
                                    if (session != latestSessionToken) return@post
                                    val ref = latestSafeEmbedUrl.ifBlank { activeMovie.pageUrl }
                                    if (isSniffableVideoUrl(clean)) {
                                        OmniBeatDetectedStreamCache.recordStream(latestMoviePageUrl, clean, ref)
                                        hasSniffedAnyMedia = true
                                        showStallSwitchHint = false
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onCleanEmbedVerified(secret: String, session: Int, verifiedUrl: String, hasCrossOriginFrame: Boolean) {
                                if (secret != latestBridgeSecret) return
                                post {
                                    if (session != webSessionRef.get() || mainFrameErrorHit || stage == CinemaPlayerStage.NATIVE_VIDEO) return@post
                                    if (hasCrossOriginFrame) hasCrossOriginIframe = true
                                    val clean = verifiedUrl.trim().take(2048).ifBlank { latestSafeEmbedUrl }
                                    if (clean.isNotBlank() && clean != "about:blank" && !isSourceWebPageUrl(clean, source.baseUrl)) {
                                        if (stage == CinemaPlayerStage.EXTRACTING) {
                                            lastVerifiedEmbedUrl = clean
                                            stage = CinemaPlayerStage.CLEAN_EMBED
                                        }
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onSubframeUrl(secret: String, session: Int, iframeUrl: String) {
                                if (secret != latestBridgeSecret) return
                                val cleanFrame = iframeUrl.trim()
                                if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(cleanFrame) || isBlockedAdUrl(cleanFrame)) return
                                val ref = latestSafeEmbedUrl.ifBlank { activeMovie.pageUrl }
                                scope.launch {
                                    val deadReason = OmniBeatAdaptiveStreamRouter.isSubframeDeadMedia(cleanFrame, ref)
                                    if (deadReason != null && session == webSessionRef.get() && !hasActiveEmbedVideo && !hasSniffedAnyMedia && stage != CinemaPlayerStage.NATIVE_VIDEO) {
                                        withContext(Dispatchers.Main) {
                                            if (session == webSessionRef.get() && !hasActiveEmbedVideo && !hasSniffedAnyMedia && stage != CinemaPlayerStage.NATIVE_VIDEO) {
                                                mainFrameErrorHit = true
                                                webViewRef?.loadUrl("about:blank")
                                                tryAutoAdvanceServer(
                                                    reasonHe = "הסרט לא זמין בשרת זה ($deadReason). עובר אוטומטית לשרת הבא...",
                                                    reasonEn = "Media unavailable on this server ($deadReason). Switching..."
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onEpisodeNavigated(secret: String, session: Int, newUrl: String) {
                                if (secret != latestBridgeSecret) return
                                val cleanUrl = newUrl.trim()
                                post {
                                    if (session != latestSessionToken || !latestIsSeries) return@post
                                    OmniBeatEpisodeSwitchDetector.extractSeasonEpisodeFromUrl(cleanUrl)?.let { (s, e) ->
                                        handleInPlayerEpisodeSwitch(s, e, isButtonFallback = false)
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onEpisodeChanged(secret: String, session: Int, season: Int, episode: Int) {
                                if (secret != latestBridgeSecret) return
                                post {
                                    if (session != latestSessionToken || !latestIsSeries) return@post
                                    handleInPlayerEpisodeSwitch(season, episode, isButtonFallback = false)
                                }
                            }

                            @JavascriptInterface
                            fun onNextEpisodeButtonClicked(secret: String, session: Int, explicitSeason: Int, explicitEpisode: Int) {
                                if (secret != latestBridgeSecret) return
                                post {
                                    if (session != latestSessionToken || !latestIsSeries) return@post
                                    val (targetS, targetE) = when {
                                        explicitSeason > 0 && explicitEpisode > 0 -> explicitSeason to explicitEpisode
                                        explicitEpisode > 0 -> latestTrackedSeason.coerceAtLeast(1) to explicitEpisode
                                        else -> OmniBeatEpisodeSwitchDetector.computeNextEpisode(
                                            currentSeason = latestTrackedSeason,
                                            currentEpisode = latestTrackedEpisode,
                                            seasons = latestSeriesSeasons
                                        )
                                    }
                                    handleInPlayerEpisodeSwitch(targetS, targetE, isButtonFallback = true)
                                }
                            }

                            @JavascriptInterface
                            fun onAdBlocked(secret: String) {
                                if (secret != latestBridgeSecret) return
                                OmniBeatSecurityGuard.recordBlocked()
                            }

                            @JavascriptInterface
                            fun onBotChallengeState(secret: String, session: Int, challengeType: String) {
                                if (secret != latestBridgeSecret) return
                                val cleanType = challengeType.trim().lowercase()
                                post {
                                    if (session != webSessionRef.get() || stage == CinemaPlayerStage.NATIVE_VIDEO) return@post
                                    botChallengeState = cleanType
                                    when (cleanType) {
                                        "auto" -> {
                                            extractorStatusText = if (isEn) "Verifying server connection..." else "מאמת חיבור מול השרת..."
                                        }
                                        "interactive" -> {
                                            // Surface the verification checkbox cleanly so user can tap once if required
                                            if (stage == CinemaPlayerStage.EXTRACTING && latestSafeEmbedUrl.isNotBlank()) {
                                                lastVerifiedEmbedUrl = latestSafeEmbedUrl
                                                stage = CinemaPlayerStage.CLEAN_EMBED
                                            }
                                            interactiveSourceMode = true
                                        }
                                        "" -> {
                                            if (interactiveSourceMode && hasActiveEmbedVideo) {
                                                interactiveSourceMode = false
                                            }
                                        }
                                    }
                                }
                            }

                            @JavascriptInterface
                            fun onServerError(secret: String, session: Int, reason: String) {
                                if (secret != latestBridgeSecret) return
                                val safeReason = reason.take(80).trim()
                                post {
                                    if (session != webSessionRef.get() || stage == CinemaPlayerStage.NATIVE_VIDEO) return@post
                                    mainFrameErrorHit = true
                                    loadUrl("about:blank")
                                    tryAutoAdvanceServer(
                                        reasonHe = "השרת אינו זמין כרגע ($safeReason). עובר אוטומטית לשרת הבא...",
                                        reasonEn = "Server unavailable ($safeReason). Switching automatically..."
                                    )
                                }
                            }
                        }, "OmniCinemaBridge")

                        webChromeClient = object : WebChromeClient() {
                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: Message?
                            ): Boolean {
                                OmniBeatSecurityGuard.recordBlocked()
                                return false
                            }

                            override fun onPermissionRequest(request: PermissionRequest?) {
                                val res = request?.resources ?: return
                                if (res.contains(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)) {
                                    runCatching { request.grant(arrayOf(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)) }
                                } else {
                                    OmniBeatSecurityGuard.recordBlocked()
                                    runCatching { request.deny() }
                                }
                            }

                            override fun onGeolocationPermissionsShowPrompt(
                                origin: String?,
                                callback: GeolocationPermissions.Callback?
                            ) {
                                OmniBeatSecurityGuard.recordBlocked()
                                callback?.invoke(origin, false, false)
                            }

                            override fun onShowFileChooser(
                                webView: WebView?,
                                filePathCallback: ValueCallback<Array<Uri>>?,
                                fileChooserParams: FileChooserParams?
                            ): Boolean {
                                OmniBeatSecurityGuard.recordBlocked()
                                return false
                            }

                            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                                OmniBeatSecurityGuard.recordBlocked()
                                result?.cancel()
                                return true
                            }

                            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                                OmniBeatSecurityGuard.recordBlocked()
                                result?.cancel()
                                return true
                            }

                            override fun onJsPrompt(view: WebView?, url: String?, message: String?, defaultValue: String?, result: JsPromptResult?): Boolean {
                                OmniBeatSecurityGuard.recordBlocked()
                                result?.cancel()
                                return true
                            }

                            override fun onJsBeforeUnload(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                                result?.confirm()
                                return true
                            }

                            override fun onShowCustomView(view: android.view.View?, callback: CustomViewCallback?) {
                                if (view == null) {
                                    callback?.onCustomViewHidden()
                                    return
                                }
                                customFullscreenView?.let { prev ->
                                    runCatching { container.removeView(prev) }
                                    runCatching { customViewCallback?.onCustomViewHidden() }
                                }
                                customFullscreenView = view
                                customViewCallback = callback
                                view.setBackgroundColor(android.graphics.Color.BLACK)
                                container.addView(
                                    view,
                                    FrameLayout.LayoutParams(
                                        FrameLayout.LayoutParams.MATCH_PARENT,
                                        FrameLayout.LayoutParams.MATCH_PARENT
                                    )
                                )
                            }

                            override fun onHideCustomView() {
                                customFullscreenView?.let { prev ->
                                    runCatching { container.removeView(prev) }
                                }
                                customFullscreenView = null
                                runCatching { customViewCallback?.onCustomViewHidden() }
                                customViewCallback = null
                            }

                            override fun getDefaultVideoPoster(): Bitmap {
                                return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                if (!url.isNullOrBlank() && url != "about:blank") {
                                    view?.evaluateJavascript(OMNI_WEBVIEW_SECURITY_SHIELD_JS, null)
                                }
                            }

                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val u = request?.url?.toString().orEmpty()
                                if (u.isBlank()) return false
                                if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(u)) {
                                    OmniBeatSecurityGuard.recordBlocked()
                                    return true
                                }
                                if (isBlockedAdUrl(u)) return true
                                if (request?.isForMainFrame == true) {
                                    val sameEmbedRoot = rootDomainOf(u).isNotBlank() && rootDomainOf(u) == rootDomainOf(latestSafeEmbedUrl)
                                    val parsedEpNav = if (latestIsSeries) OmniBeatEpisodeSwitchDetector.extractSeasonEpisodeFromUrl(u) else null
                                    if (request.hasGesture()) {
                                        // Allow clicked in-player Next Episode / Season navigation on the SAME embed root domain!
                                        if (latestIsSeries && sameEmbedRoot && parsedEpNav != null &&
                                            (parsedEpNav.first != latestTrackedSeason || parsedEpNav.second != latestTrackedEpisode)
                                        ) {
                                            view?.post { handleInPlayerEpisodeSwitch(parsedEpNav.first, parsedEpNav.second, isButtonFallback = false) }
                                            return false
                                        }
                                        if (isSniffableVideoUrl(u) || u.contains("export=download", true) || u.contains("download=", true)) {
                                            val ref = request.requestHeaders?.get("Referer").orEmpty().ifBlank { latestSafeEmbedUrl.ifBlank { activeMovie.pageUrl } }
                                            OmniBeatDetectedStreamCache.recordStream(activeMovie.pageUrl, u, ref, request.requestHeaders.orEmpty())
                                            view?.post {
                                                explicitDownloadUrl = u
                                                explicitDownloadReferer = ref
                                                showDownloadChoiceDialog = true
                                            }
                                        }
                                        return true
                                    }
                                    // BLOCK any main-frame navigation to unknown / non-player / DooPlay domains!
                                    if (!isAllowedMainFrameTarget(u, latestSafeEmbedUrl, source.baseUrl)) {
                                        return true
                                    }
                                    if (latestIsSeries && parsedEpNav != null &&
                                        (parsedEpNav.first != latestTrackedSeason || parsedEpNav.second != latestTrackedEpisode)
                                    ) {
                                        view?.post { handleInPlayerEpisodeSwitch(parsedEpNav.first, parsedEpNav.second, isButtonFallback = false) }
                                    }
                                }
                                return false
                            }

                            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                val u = request?.url?.toString().orEmpty()
                                if (u.isBlank()) return null
                                if (u.startsWith("file://", true) || u.startsWith("content://", true) ||
                                    ((u.startsWith("http://", true) || u.startsWith("https://", true)) && !OmniBeatSecurityGuard.isSafePublicHttpUrl(u))
                                ) {
                                    OmniBeatSecurityGuard.recordBlocked()
                                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                }
                                if (isBlockedAdUrl(u)) {
                                    if (OmniBeatSecurityGuard.isAntiAdblockOrDevtoolUrl(u)) {
                                        val noopJs = "window.canRunAds=true;window.isAdBlockActive=false;window.adblock=false;window.adBlockEnabled=false;window.DisableDevtool=function(){};".toByteArray(Charsets.UTF_8)
                                        return WebResourceResponse("application/javascript", "utf-8", ByteArrayInputStream(noopJs))
                                    }
                                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                }
                                val reqHdrs = request?.requestHeaders.orEmpty()
                                val ref = reqHdrs.keys.firstOrNull { it.equals("Referer", true) }?.let { reqHdrs[it] }.orEmpty()
                                    .ifBlank { latestSafeEmbedUrl.ifBlank { latestMoviePageUrl } }
                                val hasRangeHdr = reqHdrs.keys.any { it.equals("Range", true) }
                                val fetchDest = reqHdrs.keys.firstOrNull { it.equals("Sec-Fetch-Dest", true) }?.let { reqHdrs[it] }.orEmpty().lowercase()
                                val fetchMode = reqHdrs.keys.firstOrNull { it.equals("Sec-Fetch-Mode", true) }?.let { reqHdrs[it] }.orEmpty().lowercase()
                                val acceptHdr = reqHdrs.keys.firstOrNull { it.equals("Accept", true) }?.let { reqHdrs[it] }.orEmpty().lowercase()
                                val isGetMethod = request?.method.isNullOrBlank() || request?.method.equals("GET", ignoreCase = true)

                                // Detect Next-Episode API / cross-origin iframe loads even when top URL stays unchanged!
                                if (latestIsSeries && isGetMethod && !isStaticUiOrTrackingUrl(u) && !isLikelyRealSubtitleUrl(u)) {
                                    val reqHost = runCatching { Uri.parse(u).host.orEmpty().lowercase().removePrefix("www.") }.getOrDefault("")
                                    val isPlayerDomain = (rootDomainOf(u).isNotBlank() && rootDomainOf(u) == rootDomainOf(latestSafeEmbedUrl)) ||
                                        ALLOWED_PLAYER_ROOT_HOSTS.any { h -> reqHost == h || reqHost.endsWith(".$h") }
                                    if (isPlayerDomain && (pageFinishedAtMs > 0L && (System.currentTimeMillis() - pageFinishedAtMs) > 2_000L)) {
                                        OmniBeatEpisodeSwitchDetector.extractSeasonEpisodeFromUrl(u)?.let { (detS, detE) ->
                                            val curS = latestTrackedSeason
                                            val curE = latestTrackedEpisode
                                            if ((detS != curS || detE != curE) && (detS > 0 && detE > 0)) {
                                                val isReasonableJump = (detS == curS && detE in (curE + 1)..(curE + 3)) ||
                                                    (detS == curS + 1 && detE == 1) ||
                                                    (request?.isForMainFrame == true)
                                                if (isReasonableJump) {
                                                    view?.post { handleInPlayerEpisodeSwitch(detS, detE, isButtonFallback = false) }
                                                }
                                            }
                                        }
                                    }
                                }
                                if (isLikelyRealSubtitleUrl(u) || fetchDest == "track" || acceptHdr.contains("text/vtt")) {
                                    val liveFetch = pageFinishedAtMs > 0L && (System.currentTimeMillis() - pageFinishedAtMs) > 1_200L
                                    view?.post { ingestSniffedSubtitleUrl(u, reqHeaders = reqHdrs, isLiveServerFetch = liveFetch) }
                                } else if (isSniffableVideoUrl(u) || hasRangeHdr || fetchDest == "video" || fetchDest == "audio") {
                                    OmniBeatDetectedStreamCache.recordStream(latestMoviePageUrl, u, ref, reqHdrs)
                                    view?.post {
                                        hasSniffedAnyMedia = true
                                        showStallSwitchHint = false
                                    }
                                    if (!OmniBeatMoviesStore.currentDisplayPrefs().isBgProbingDisabled &&
                                        isGetMethod && !isLikelySegmentMediaUrl(u) && bgProbedUrls.putIfAbsent(u, true) == null && bgProbeCount.incrementAndGet() <= 24
                                    ) {
                                        val pUrl = latestMoviePageUrl
                                        scope.launch {
                                            OmniBeatMovieDownloadManager.probeAndCacheIfMedia(pUrl, u, ref, reqHdrs)
                                        }
                                    }
                                } else if (isLikelySegmentMediaUrl(u)) {
                                    view?.post {
                                        hasSniffedAnyMedia = true
                                        showStallSwitchHint = false
                                    }
                                } else if (request?.isForMainFrame == false && isGetMethod && !isStaticUiOrTrackingUrl(u)) {
                                    // Detect disguised HLS/MSE segments arriving periodically after page load
                                    val finishedAt = pageFinishedAtMs
                                    if (finishedAt > 0L && (System.currentTimeMillis() - finishedAt) > 2_500L) {
                                        if (postLoadFetchCount.incrementAndGet() >= 3) {
                                            view?.post {
                                                hasSniffedAnyMedia = true
                                                showStallSwitchHint = false
                                            }
                                        }
                                    }
                                    // Capture obfuscated CORS/fetch/proxy URLs (even extensionless or disguised!) for Download
                                    val pathNoQ = u.lowercase().substringBefore("?").substringBefore("#")
                                    val isLikelyCorsOrApi = fetchMode == "cors" || fetchDest == "empty" ||
                                        acceptHdr.contains("*/*") || acceptHdr.contains("mpegurl") || acceptHdr.contains("video") ||
                                        (!pathNoQ.endsWith(".js") && !pathNoQ.endsWith(".css") && !pathNoQ.endsWith(".png") &&
                                            !pathNoQ.endsWith(".jpg") && !pathNoQ.endsWith(".jpeg") && !pathNoQ.endsWith(".webp"))
                                    if (isLikelyCorsOrApi) {
                                        OmniBeatDetectedStreamCache.recordObservedUrl(latestMoviePageUrl, u, ref, reqHdrs)
                                        val isNotJsOrImg = !pathNoQ.endsWith(".js") && !pathNoQ.endsWith(".png") && !pathNoQ.endsWith(".jpg") &&
                                            !pathNoQ.endsWith(".jpeg") && !pathNoQ.endsWith(".webp")
                                        if (!OmniBeatMoviesStore.currentDisplayPrefs().isBgProbingDisabled &&
                                            isNotJsOrImg && bgProbedUrls.putIfAbsent(u, true) == null && bgProbeCount.incrementAndGet() <= 24
                                        ) {
                                            val pUrl = latestMoviePageUrl
                                            scope.launch {
                                                val foundMedia = OmniBeatMovieDownloadManager.probeAndCacheIfMedia(pUrl, u, ref, reqHdrs)
                                                if (foundMedia) {
                                                    withContext(Dispatchers.Main) {
                                                        hasSniffedAnyMedia = true
                                                        showStallSwitchHint = false
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                errorResponse: WebResourceResponse?
                            ) {
                                super.onReceivedHttpError(view, request, errorResponse)
                                val code = errorResponse?.statusCode ?: 0
                                val reqUrl = request?.url?.toString().orEmpty()
                                val capturedSession = webSessionRef.get()
                                val lowReq = reqUrl.lowercase()
                                val pathReq = lowReq.substringBefore("?").substringBefore("#")
                                val isAssetExt = pathReq.endsWith(".vtt") || pathReq.endsWith(".srt") || pathReq.endsWith(".jpg") ||
                                    pathReq.endsWith(".jpeg") || pathReq.endsWith(".png") || pathReq.endsWith(".webp") ||
                                    pathReq.endsWith(".ico") || pathReq.endsWith(".svg") || pathReq.endsWith(".css") ||
                                    pathReq.endsWith(".js") || pathReq.endsWith(".map") || pathReq.endsWith(".woff2")
                                val isGoogleDriveSubReq = lowReq.contains("drive.google.com") ||
                                    lowReq.contains("docs.google.com") ||
                                    lowReq.contains("googleusercontent.com") ||
                                    lowReq.contains("google.com/")
                                val isPlayerSubframeErr = request?.isForMainFrame == false &&
                                    !isAssetExt &&
                                    !isGoogleDriveSubReq &&
                                    (code == 404 || code == 410) &&
                                    (lowReq.contains("/rcp/") || lowReq.contains("/prorcp/") || lowReq.contains("/embed/") ||
                                        lowReq.contains("/sources") || lowReq.contains("/media/") ||
                                        ALLOWED_PLAYER_ROOT_HOSTS.any { lowReq.contains(it) })

                                if ((request?.isForMainFrame == true && reqUrl != "about:blank" &&
                                        (code == 403 || code == 404 || code == 410 || code >= 500)) ||
                                    isPlayerSubframeErr
                                ) {
                                    view?.post {
                                        if (capturedSession != webSessionRef.get() || latestSafeEmbedUrl.isBlank()) return@post
                                        if (isPlayerSubframeErr && (hasActiveEmbedVideo || hasSniffedAnyMedia)) return@post
                                        if (stage != CinemaPlayerStage.NATIVE_VIDEO) {
                                            mainFrameErrorHit = true
                                            view.loadUrl("about:blank")
                                            tryAutoAdvanceServer(
                                                reasonHe = "הסרט לא נמצא בשרת זה ($code). עובר אוטומטית לשרת הבא...",
                                                reasonEn = "Media not found on this server ($code). Switching..."
                                            )
                                        }
                                    }
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                super.onReceivedError(view, request, error)
                                val reqUrl = request?.url?.toString().orEmpty()
                                val capturedSession = webSessionRef.get()
                                if (request?.isForMainFrame == true && reqUrl != "about:blank") {
                                    view?.post {
                                        if (capturedSession != webSessionRef.get() || latestSafeEmbedUrl.isBlank()) return@post
                                        if (stage != CinemaPlayerStage.NATIVE_VIDEO) {
                                            mainFrameErrorHit = true
                                            view.loadUrl("about:blank")
                                            tryAutoAdvanceServer(
                                                reasonHe = "שגיאת חיבור לשרת. עובר אוטומטית לשרת הבא...",
                                                reasonEn = "Server connection failed. Switching automatically..."
                                            )
                                        }
                                    }
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                val loadedUrl = url.orEmpty()
                                val capturedSession = webSessionRef.get()
                                if (loadedUrl.isBlank() || loadedUrl == "about:blank") return
                                if (capturedSession != webSessionRef.get() || latestSafeEmbedUrl.isBlank()) return
                                if (!isAllowedMainFrameTarget(loadedUrl, latestSafeEmbedUrl, source.baseUrl)) {
                                    view?.loadUrl("about:blank")
                                    tryAutoAdvanceServer(
                                        reasonHe = "השרת הפנה לדף חיצוני במקום לווידאו. עובר לשרת הבא...",
                                        reasonEn = "Server redirected externally. Switching server..."
                                    )
                                    return
                                }
                                if (mainFrameErrorHit) return
                                pageFinishedForServer = true
                                if (pageFinishedAtMs == 0L) pageFinishedAtMs = System.currentTimeMillis()
                                if (latestIsSeries) {
                                    OmniBeatEpisodeSwitchDetector.extractSeasonEpisodeFromUrl(loadedUrl)?.let { (detS, detE) ->
                                        if (detS != latestTrackedSeason || detE != latestTrackedEpisode) {
                                            view?.post { handleInPlayerEpisodeSwitch(detS, detE, isButtonFallback = false) }
                                        }
                                    }
                                }
                                view?.evaluateJavascript(latestBridgeJs, null)
                                if (isMuted) view?.evaluateJavascript("window.__omniVideoCtrl && window.__omniVideoCtrl.setMuted(true);", null)
                                if (playbackSpeed != 1.0f) view?.evaluateJavascript("window.__omniVideoCtrl && window.__omniVideoCtrl.setSpeed($playbackSpeed);", null)
                            }

                            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                view?.post {
                                    if (stage != CinemaPlayerStage.NATIVE_VIDEO) {
                                        reloadNonce++
                                    }
                                }
                                return true
                            }
                        }
                        setDownloadListener { dlUrl, _, _, mimeType, _ ->
                            val cleanDl = dlUrl.orEmpty().trim()
                            val safeMime = mimeType.orEmpty().lowercase()
                            if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(cleanDl) ||
                                OmniBeatSecurityGuard.isBlockedTrackerOrAdUrl(cleanDl) ||
                                OmniBeatSecurityGuard.isDangerousMimeType(safeMime) ||
                                (!isSniffableVideoUrl(cleanDl) && !safeMime.startsWith("video/"))
                            ) {
                                OmniBeatSecurityGuard.recordBlocked()
                                return@setDownloadListener
                            }
                            val ref = latestSafeEmbedUrl.ifBlank { activeMovie.pageUrl }
                            OmniBeatDetectedStreamCache.recordStream(activeMovie.pageUrl, cleanDl, ref)
                            post {
                                explicitDownloadUrl = cleanDl
                                explicitDownloadReferer = ref
                                showDownloadChoiceDialog = true
                            }
                        }
                        applyCinemaWebViewProfile(this, safeExternalEmbedUrl)
                        val loadKey = "$safeExternalEmbedUrl#$reloadNonce#$embedSessionToken"
                        tag = loadKey
                        if (safeExternalEmbedUrl.isNotBlank()) {
                            val hdrs = buildCinemaLoadHeaders(safeExternalEmbedUrl)
                            if (hdrs.isNotEmpty()) loadUrl(safeExternalEmbedUrl, hdrs) else loadUrl(safeExternalEmbedUrl)
                        }
                        webViewRef = this
                    }
                    container.addView(wv)
                    container
                },
                update = { container ->
                    val wv = (container.getChildAt(0) as? WebView) ?: webViewRef ?: return@AndroidView
                    val loadKey = "$safeExternalEmbedUrl#$reloadNonce#$embedSessionToken"
                    if (wv.tag != loadKey) {
                        wv.tag = loadKey
                        wv.stopLoading()
                        applyCinemaWebViewProfile(wv, safeExternalEmbedUrl)
                        if (safeExternalEmbedUrl.isNotBlank()) {
                            val hdrs = buildCinemaLoadHeaders(safeExternalEmbedUrl)
                            if (hdrs.isNotEmpty()) wv.loadUrl(safeExternalEmbedUrl, hdrs) else wv.loadUrl(safeExternalEmbedUrl)
                        } else {
                            wv.loadUrl("about:blank")
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .then(scaleMod)
            )
        }

        DisposableEffect(Unit) {
            onDispose {
                webViewRef?.apply {
                    loadUrl("about:blank")
                    stopLoading()
                    OmniBeatSecurityGuard.purgeEphemeralWebViewTraces(this, wipeAllCookies = false)
                    destroy()
                }
                webViewRef = null
            }
        }

        // ------------------------------------------------------------------
        // LAYER B: 100% NATIVE ANDROID VIDEO PLAYER (Zero Browser Chrome!)
        // ------------------------------------------------------------------
        if (stage == CinemaPlayerStage.NATIVE_VIDEO && nativeVideoUrl.isNotBlank()) {
            key(nativeVideoUrl) {
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            setBackgroundColor(android.graphics.Color.BLACK)
                            val vv = VideoView(ctx).apply {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    runCatching { setAudioFocusRequest(0) }
                                }
                                layoutParams = FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    android.view.Gravity.CENTER
                                )
                                val isLocalProxy = nativeVideoUrl.startsWith("http://127.0.0.1:", ignoreCase = true) ||
                                    nativeVideoUrl.startsWith("http://localhost:", ignoreCase = true)
                                val headers = mutableMapOf(
                                    "User-Agent" to DooPlayMoviesRepository.MOBILE_UA
                                )
                                if (!isLocalProxy) {
                                    if (nativeVideoReferer.isNotBlank()) {
                                        headers["Referer"] = nativeVideoReferer
                                        runCatching {
                                            val refUri = Uri.parse(nativeVideoReferer)
                                            if (!refUri.scheme.isNullOrBlank() && !refUri.authority.isNullOrBlank()) {
                                                headers["Origin"] = "${refUri.scheme}://${refUri.authority}"
                                            }
                                        }
                                    }
                                    runCatching { CookieManager.getInstance().getCookie(nativeVideoUrl) }
                                        .getOrNull()?.takeIf { it.isNotBlank() }?.let { headers["Cookie"] = it }
                                }

                                setOnPreparedListener { mp ->
                                    nativeMediaPlayerRef = mp
                                    nativeHasPrepared = true
                                    resolvedDetail.servers.getOrNull(serverIdx)?.let { okSrv ->
                                        val okUrl = okSrv.directStreamUrl.ifBlank { okSrv.embedUrl }
                                        if (okUrl.isNotBlank()) OmniBeatServerHealthEngine.reportPlaybackSuccess(okUrl)
                                    }
                                    isNativeBuffering = false
                                    durationSec = (mp.duration / 1000L).coerceAtLeast(0L)
                                    if (initialResumeSec > 5L && durationSec > 30L && initialResumeSec < durationSec - 10L) {
                                        seekGraceUntilMs = System.currentTimeMillis() + 1_500L
                                        this@apply.seekTo((initialResumeSec * 1000L).toInt())
                                    }
                                    if (isMuted) {
                                        runCatching { mp.setVolume(0f, 0f) }
                                    }
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && playbackSpeed != 1.0f) {
                                        runCatching { mp.playbackParams = mp.playbackParams.setSpeed(playbackSpeed) }
                                    }
                                    this@apply.start()
                                    isPlaying = true
                                }
                                setOnInfoListener { _, what, _ ->
                                    when (what) {
                                        MediaPlayer.MEDIA_INFO_BUFFERING_START -> isNativeBuffering = true
                                        MediaPlayer.MEDIA_INFO_BUFFERING_END -> isNativeBuffering = false
                                        MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> {
                                            nativeHasRenderedVideo = true
                                            isNativeBuffering = false
                                        }
                                    }
                                    false
                                }
                                setOnErrorListener { _, _, _ ->
                                    nativeFailedForServer = true
                                    nativeHasPrepared = false
                                    nativeHasRenderedVideo = false
                                    isNativeBuffering = false
                                    if (safeExternalEmbedUrl.isNotBlank()) {
                                        lastVerifiedEmbedUrl = safeExternalEmbedUrl
                                        pageFinishedForServer = false
                                        nativeVideoUrl = ""
                                        stage = CinemaPlayerStage.CLEAN_EMBED
                                    } else {
                                        tryAutoAdvanceServer(
                                            reasonHe = "פורמט הווידאו בשרת זה לא נתמך. נסה שרת אחר.",
                                            reasonEn = "Video format unsupported on this server. Try another server."
                                        )
                                    }
                                    true
                                }
                                isNativeBuffering = true
                                setVideoURI(Uri.parse(nativeVideoUrl), headers)
                            }
                            addView(vv)
                            nativeVideoViewRef = vv
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val sc = when (aspectMode) {
                                CinemaAspectMode.FIT -> 1.0f
                                CinemaAspectMode.FILL -> 1.18f
                                CinemaAspectMode.STRETCH -> 1.08f
                                CinemaAspectMode.ZOOM -> 1.28f
                            }
                            scaleX = sc * (if (displayPrefs.videoMirrorFlip) -1f else 1f)
                            scaleY = sc
                        }
                )
            }
        }

        CinemaLightingAndDimOverlay(displayPrefs = displayPrefs)

        // ------------------------------------------------------------------
        // LAYER C: GESTURE OVERLAY (Tap, Double-Tap, Hold-for-2x, Vertical Volume/Brightness, Horizontal Swipe-Seek)
        // ------------------------------------------------------------------
        if (useFullCinemaHud) {
            var horizDragAccumPx by remember { mutableFloatStateOf(0f) }
            var horizSeekDeltaSec by remember { mutableLongStateOf(0L) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isLocked, displayPrefs.holdTo2xEnabled, displayPrefs.seekStepSec) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = { offset ->
                                if (!isLocked) {
                                    if (offset.x < size.width / 2f) seekBy(-displayPrefs.seekStepSec) else seekBy(displayPrefs.seekStepSec)
                                }
                            },
                            onLongPress = {
                                if (!isLocked && displayPrefs.holdTo2xEnabled && !isHold2xActive) {
                                    preHoldSpeed = playbackSpeed
                                    isHold2xActive = true
                                    applySpeed(2.0f)
                                }
                            },
                            onPress = {
                                tryAwaitRelease()
                                if (isHold2xActive) {
                                    isHold2xActive = false
                                    applySpeed(preHoldSpeed)
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked, displayPrefs.horizontalSwipeSeekEnabled, durationSec) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                horizDragAccumPx = 0f
                                horizSeekDeltaSec = 0L
                            },
                            onHorizontalDrag = { _, dragAmount ->
                                if (isLocked || !displayPrefs.horizontalSwipeSeekEnabled) return@detectHorizontalDragGestures
                                horizDragAccumPx += dragAmount
                                val delta = (horizDragAccumPx / 12f).toLong()
                                horizSeekDeltaSec = delta
                                if (kotlin.math.abs(delta) >= 2L) {
                                    val maxSec = if (durationSec > 0L) durationSec else Long.MAX_VALUE
                                    val target = (currentPosSec + delta).coerceIn(0L, maxSec)
                                    gestureHudIcon = if (delta > 0L) Icons.Rounded.FastForward else Icons.Rounded.FastRewind
                                    val sign = if (delta > 0L) "+" else ""
                                    gestureHudLabel = "${sign}${delta}s • ${formatCinemaTime(target)}"
                                }
                            },
                            onDragEnd = {
                                if (!isLocked && displayPrefs.horizontalSwipeSeekEnabled && kotlin.math.abs(horizSeekDeltaSec) >= 2L) {
                                    seekBy(horizSeekDeltaSec)
                                }
                                horizDragAccumPx = 0f
                                horizSeekDeltaSec = 0L
                            },
                            onDragCancel = {
                                horizDragAccumPx = 0f
                                horizSeekDeltaSec = 0L
                            }
                        )
                    }
                    .pointerInput(isLocked) {
                        detectVerticalDragGestures { change, dragAmount ->
                            if (isLocked) return@detectVerticalDragGestures
                            val isLeftHalf = change.position.x < size.width / 2f
                            if (isLeftHalf) {
                                activity?.window?.let { win ->
                                    val lp = win.attributes
                                    val cur = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
                                    val next = (cur - (dragAmount / 650f)).coerceIn(0.05f, 1.0f)
                                    lp.screenBrightness = next
                                    win.attributes = lp
                                    gestureHudIcon = Icons.Rounded.Brightness6
                                    gestureHudLabel = "${(next * 100).toInt()}%"
                                }
                            } else {
                                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                                if (am != null) {
                                    val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                    val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    val step = if (dragAmount < -18f) 1 else if (dragAmount > 18f) -1 else 0
                                    if (step != 0) {
                                        val nextVol = (curVol + step).coerceIn(0, maxVol)
                                        am.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                        gestureHudIcon = Icons.Rounded.VolumeUp
                                        gestureHudLabel = "${(nextVol * 100 / maxVol)}%"
                                    }
                                }
                            }
                        }
                    }
            )
        }

        if (stage == CinemaPlayerStage.EXTRACTING) {
            CinemaExtractingSplashOverlay(
                movie = activeMovie,
                referer = source.baseUrl,
                statusText = extractorStatusText,
                currentServerLabel = resolvedDetail.servers.getOrNull(serverIdx)?.label.orEmpty(),
                hasMultipleServers = resolvedDetail.servers.size > 1,
                isEn = isEn,
                onClose = { exitPlayerCleanly() },
                onOpenServers = { showServersSheet = true },
                onRotate = {
                    val nextO = orientationMode.next()
                    orientationMode = nextO
                    OmniBeatMoviesStore.updateDisplayPrefs(context) { it.copy(orientationMode = nextO) }
                    gestureHudIcon = Icons.Rounded.ScreenRotation
                    gestureHudLabel = nextO.label(isEn)
                }
            )
        }

        if (stage == CinemaPlayerStage.ERROR_OR_LOGIN) {
            CinemaErrorRecoveryOverlay(
                title = activeMovie.title,
                errorMessage = errorMessage,
                externalOpenUrl = externalOpenUrl,
                hasMultipleServers = resolvedDetail.servers.size > 1,
                isEn = isEn,
                onClose = { exitPlayerCleanly() },
                onOpenServers = { showServersSheet = true },
                onRetry = {
                    userPickedServerManually = false
                    triedServers = emptySet()
                    reloadNonce++
                }
            )
        }

        // Subtitle overlay (BiDi-aware TextDirection.Content so English punctuation never flips in Hebrew UI!)
        val showSubsNow = displayedSubtitle.isNotBlank() && (
            (stage == CinemaPlayerStage.NATIVE_VIDEO && nativeHasPrepared) ||
                (stage == CinemaPlayerStage.CLEAN_EMBED && hasActiveEmbedVideo)
            )
        if (showSubsNow) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp)
                    .padding(bottom = (if (controlsVisible || isDriveWebEmbed) subStyle.bottomPaddingDp + 64f else subStyle.bottomPaddingDp).dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = subStyle.bgAlpha))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = displayedSubtitle,
                    color = Color(subStyle.textColorArgb),
                    fontSize = subStyle.fontSizeSp.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    style = TextStyle(textDirection = TextDirection.Content),
                    lineHeight = (subStyle.fontSizeSp * 1.28f).sp
                )
            }
        }

        if (stage == CinemaPlayerStage.NATIVE_VIDEO && isNativeBuffering) {
            CircularProgressIndicator(
                color = accent,
                strokeWidth = 3.dp,
                modifier = Modifier.align(Alignment.Center).size(38.dp)
            )
        }

        gestureHudLabel?.let { lbl ->
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.74f))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(gestureHudIcon, null, tint = accent, modifier = Modifier.size(22.dp))
                Text(lbl, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
        if (isHold2xActive) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 18.dp)
                    .clip(RoundedCornerShape(50))
                    .background(accent)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(Icons.Rounded.FastForward, null, tint = onAccent, modifier = Modifier.size(16.dp))
                Text("2.0x", color = onAccent, fontSize = 13.sp, fontWeight = FontWeight.Black)
            }
        }
        seekFeedbackText?.let { txt ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 64.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text(txt, color = accent, fontSize = 14.sp, fontWeight = FontWeight.Black)
            }
        }

        if (!isCleanScreen && stage == CinemaPlayerStage.CLEAN_EMBED && (isDriveWebEmbed || !hasActiveEmbedVideo || interactiveSourceMode)) {
            CinemaCleanEmbedTopBar(
                isLandscape = isLandscape,
                isEn = isEn,
                connectedHeadphoneName = connectedHeadphoneName,
                displayPrefs = displayPrefs,
                serverCount = resolvedDetail.servers.size,
                activeDlProg = activeDlProg,
                isDownloaded = downloadedRec != null,
                subStyleEnabled = subStyle.enabled,
                subtitleCount = subtitleTracks.size,
                hasActiveEmbedVideo = hasActiveEmbedVideo && !isDriveWebEmbed,
                onClose = { exitPlayerCleanly() },
                onOpenHeadphones = { showHeadphoneSheet = true },
                onOpenServers = { showServersSheet = true },
                onNextServer = {
                    userPickedServerManually = true
                    val nextIdx = (serverIdx + 1) % resolvedDetail.servers.size
                    triedServers = triedServers - nextIdx
                    serverIdx = nextIdx
                    reloadNonce++
                },
                onDownloadTap = {
                    when {
                        downloadedRec != null -> showDeleteDownloadDialog = true
                        activeDlProg != null -> {
                            OmniBeatMovieDownloadManager.cancelDownload(activeMovie.id)
                            cinemaBannerText = if (isEn) "Download cancelled" else "ההורדה בוטלה"
                        }
                        else -> showDownloadChoiceDialog = true
                    }
                },
                onOpenTools = { showToolsSheet = true },
                onOpenSubtitles = { showSubtitlesSheet = true },
                onShowHud = { interactiveSourceMode = false; controlsVisible = true },
                onCleanScreen = {
                    isCleanScreen = true
                    controlsVisible = false
                    showStallSwitchHint = false
                },
                onRotate = {
                    val nextO = orientationMode.next()
                    orientationMode = nextO
                    OmniBeatMoviesStore.updateDisplayPrefs(context) { it.copy(orientationMode = nextO) }
                    gestureHudIcon = Icons.Rounded.ScreenRotation
                    gestureHudLabel = nextO.label(isEn)
                }
            )
        }

        // Dismissible Stall Recovery Pill (never appears while playing, auto-hides after 9s, and has an X close button)
        if (stage == CinemaPlayerStage.CLEAN_EMBED &&
            !stallHintDismissed &&
            ((!hasActiveEmbedVideo && !hasSniffedAnyMedia) || (!hasCrossOriginIframe && isEmbedBuffering)) &&
            showStallSwitchHint &&
            resolvedDetail.servers.size > 1
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp, start = 16.dp, end = 16.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xE6141822))
                    .border(1.dp, accent.copy(alpha = 0.75f), RoundedCornerShape(50))
                    .padding(start = 14.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (isEn) "Not playing?" else "לא נטען או לא זמין?",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(accent)
                        .clickable {
                            showStallSwitchHint = false
                            stallHintDismissed = true
                            userPickedServerManually = false
                            triedServers = triedServers + serverIdx
                            val nextIdx = (serverIdx + 1) % resolvedDetail.servers.size
                            serverIdx = nextIdx
                            reloadNonce++
                        }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (isEn) "Next Server" else "עבור לשרת הבא",
                        color = onAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .clickable {
                            showStallSwitchHint = false
                            stallHintDismissed = true
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Close, "Dismiss", tint = Color.White, modifier = Modifier.size(15.dp))
                }
            }
        }

        // Full OmniBeat Cinema HUD
        AnimatedVisibility(
            visible = useFullCinemaHud && controlsVisible,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
            ) {
                if (isLocked) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 24.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.78f))
                            .border(1.dp, accent, RoundedCornerShape(50))
                            .clickable { isLocked = false }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Lock, null, tint = accent, modifier = Modifier.size(20.dp))
                            Text(if (isEn) "Unlock Screen" else "שחרר נעילה", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .displayCutoutPadding()
                            .padding(start = 14.dp, end = 14.dp, top = if (isLandscape) 26.dp else 10.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            IconButton(onClick = { exitPlayerCleanly() }) {
                                Icon(Icons.Rounded.ArrowBack, "Back", tint = Color.White)
                            }
                            Column {
                                Text(
                                    activeMovie.title,
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val engineBadge = activeStreamPlan?.summaryBadge(isEn) ?: if (stage == CinemaPlayerStage.NATIVE_VIDEO) {
                                    if (isEn) "Native HD" else "נגן טבעי HD"
                                } else {
                                    resolvedDetail.servers.getOrNull(serverIdx)?.label.orEmpty()
                                }
                                Text(
                                    listOf(engineBadge, if (sleepRemainingMin > 0) "${sleepRemainingMin}m" else "")
                                        .filter { it.isNotBlank() }
                                        .joinToString(" • "),
                                    color = accent,
                                    fontSize = 11.5.sp,
                                    maxLines = 1
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (connectedHeadphoneName != null) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(accent.copy(alpha = 0.22f))
                                        .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(50))
                                        .clickable { showHeadphoneSheet = true }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Rounded.Headphones, null, tint = Color(0xFF4ADE80), modifier = Modifier.size(14.dp))
                                    Text(
                                        text = if (displayPrefs.headphoneGesturesEnabled) (if (isEn) "Gestures" else "מחוות") else (if (isEn) "Off" else "כבוי"),
                                        color = Color.White,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            if (!OmniBeatMoviesStore.isSeriesOrEpisodeItem(activeMovie)) {
                                IconButton(onClick = { OmniBeatMoviesStore.toggleLikedMovie(context, activeMovie) }) {
                                    Icon(
                                        if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        "Like",
                                        tint = if (isLiked) Color(0xFFFF4D9E) else Color.White
                                    )
                                }
                            }
                            if (stage == CinemaPlayerStage.CLEAN_EMBED) {
                                OutlinedButton(
                                    onClick = { interactiveSourceMode = true; controlsVisible = false },
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Icon(Icons.Rounded.TouchApp, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isEn) "Player Touch" else "מגע בנגן", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (resolvedDetail.servers.size > 1) {
                                IconButton(onClick = { showServersSheet = true }) {
                                    Icon(Icons.Rounded.Dns, "Servers", tint = Color.White)
                                }
                            }
                            IconButton(onClick = {
                                val nextO = orientationMode.next()
                                orientationMode = nextO
                                OmniBeatMoviesStore.updateDisplayPrefs(context) { it.copy(orientationMode = nextO) }
                                gestureHudIcon = Icons.Rounded.ScreenRotation
                                gestureHudLabel = nextO.label(isEn)
                            }) {
                                Icon(Icons.Rounded.ScreenRotation, "Rotate", tint = Color.White)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(34.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.52f))
                                .clickable { seekBy(-displayPrefs.seekStepSec) },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Rounded.FastRewind, "-${displayPrefs.seekStepSec}s", tint = Color.White, modifier = Modifier.size(22.dp))
                                Text("-${displayPrefs.seekStepSec}s", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                        IconButton(
                            onClick = { togglePlayPause() },
                            modifier = Modifier.size(66.dp).clip(CircleShape).background(accent)
                        ) {
                            Icon(
                                if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                "Play/Pause",
                                tint = onAccent,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.52f))
                                .clickable { seekBy(displayPrefs.seekStepSec) },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Rounded.FastForward, "+${displayPrefs.seekStepSec}s", tint = Color.White, modifier = Modifier.size(22.dp))
                                Text("+${displayPrefs.seekStepSec}s", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (durationSec > 0L) {
                            val shownPosSec = (if (isScrubbing) scrubPosSec else currentPosSec).coerceIn(0L, durationSec)
                            val remainingSec = (durationSec - shownPosSec).coerceAtLeast(0L)
                            val endClock = formatEstimatedEndTime(remainingSec, playbackSpeed)
                            if (endClock.isNotBlank() || loopPointASec >= 0L) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (loopPointASec >= 0L && loopPointBSec > loopPointASec) {
                                            "A-B: ${formatCinemaTime(loopPointASec)} – ${formatCinemaTime(loopPointBSec)}"
                                        } else if (loopPointASec >= 0L) {
                                            "A: ${formatCinemaTime(loopPointASec)}…"
                                        } else "",
                                        color = accent,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (endClock.isNotBlank()) {
                                        Text(
                                            text = if (isEn) "-${formatCinemaTime(remainingSec)} • Ends $endClock"
                                            else "נותרו ${formatCinemaTime(remainingSec)} • מסתיים ב-$endClock",
                                            color = Color.White.copy(alpha = 0.72f),
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(formatCinemaTime(shownPosSec), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    Slider(
                                        value = shownPosSec.toFloat(),
                                        onValueChange = { nextVal ->
                                            isScrubbing = true
                                            scrubPosSec = nextVal.toLong()
                                        },
                                        onValueChangeFinished = {
                                            val target = scrubPosSec
                                            isScrubbing = false
                                            seekTo(target)
                                        },
                                        valueRange = 0f..durationSec.toFloat(),
                                        colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(formatCinemaTime(durationSec), color = Color.White.copy(alpha = 0.8f), fontSize = 11.5.sp)
                                }
                            }
                        }

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            item {
                                CinemaToolChip(
                                    icon = Icons.Rounded.SkipNext,
                                    label = if (isEn) "Skip +${displayPrefs.skipIntroSec}s" else "דלג פתיח (+${displayPrefs.skipIntroSec}s)",
                                    active = false,
                                    onClick = { seekBy(displayPrefs.skipIntroSec) }
                                )
                            }
                            item {
                                CinemaToolChip(
                                    icon = Icons.Rounded.Subtitles,
                                    label = if (isEn) "Subtitles (${subtitleTracks.size})" else "כתוביות (${subtitleTracks.size})",
                                    active = subStyle.enabled && (subtitleTracks.isNotEmpty() || liveDomSubCue.isNotBlank()),
                                    onClick = { showSubtitlesSheet = true }
                                )
                            }
                            item {
                                CinemaToolChip(
                                    icon = if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                                    label = if (isMuted) (if (isEn) "Muted" else "מושתק") else (if (isEn) "Mute" else "השתקה"),
                                    active = isMuted,
                                    onClick = { toggleMute() }
                                )
                            }
                            item {
                                val loopLbl = when {
                                    loopPointASec < 0L -> if (isEn) "A-B Loop" else "לופ A-B"
                                    loopPointBSec < 0L -> if (isEn) "Set B" else "קבע B"
                                    else -> if (isEn) "Loop On" else "לופ פעיל"
                                }
                                CinemaToolChip(
                                    icon = Icons.Rounded.Repeat,
                                    label = loopLbl,
                                    active = loopPointASec >= 0L,
                                    onClick = { cycleAbLoop() }
                                )
                            }
                            item {
                                CinemaToolChip(
                                    icon = Icons.Rounded.BookmarkAdd,
                                    label = if (movieBookmarks.isNotEmpty()) {
                                        if (isEn) "Bookmark (${movieBookmarks.size})" else "סצנה (${movieBookmarks.size})"
                                    } else {
                                        if (isEn) "Bookmark" else "שמור סצנה"
                                    },
                                    active = movieBookmarks.isNotEmpty(),
                                    onClick = { bookmarkCurrentScene() }
                                )
                            }
                            item {
                                val dlLbl = when {
                                    activeDlProg != null -> if (activeDlProg.progressPct >= 0) "${if (isEn) "Cancel" else "בטל"} (${activeDlProg.progressPct}%)" else (if (isEn) "Cancel Download" else "בטל הורדה")
                                    downloadedRec != null -> if (isEn) "Downloaded" else "הורד"
                                    else -> if (isEn) "Download" else "הורדה"
                                }
                                CinemaToolChip(
                                    icon = when {
                                        activeDlProg != null -> Icons.Rounded.Close
                                        downloadedRec != null -> Icons.Rounded.DownloadDone
                                        else -> Icons.Rounded.Download
                                    },
                                    label = dlLbl,
                                    active = downloadedRec != null || activeDlProg != null,
                                    onClick = {
                                        when {
                                            downloadedRec != null -> showDeleteDownloadDialog = true
                                            activeDlProg != null -> {
                                                OmniBeatMovieDownloadManager.cancelDownload(activeMovie.id)
                                                cinemaBannerText = if (isEn) "Download cancelled" else "ההורדה בוטלה"
                                            }
                                            else -> showDownloadChoiceDialog = true
                                        }
                                    }
                                )
                            }
                            item {
                                CinemaToolChip(
                                    icon = Icons.Rounded.VisibilityOff,
                                    label = if (isEn) "Clean Screen" else "מסך נקי",
                                    active = false,
                                    onClick = {
                                        isCleanScreen = true
                                        controlsVisible = false
                                        showStallSwitchHint = false
                                    }
                                )
                            }
                            item {
                                CinemaToolChip(
                                    icon = Icons.Rounded.Speed,
                                    label = "${playbackSpeed}x",
                                    active = playbackSpeed != 1.0f,
                                    onClick = {
                                        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                                        val next = speeds[(speeds.indexOf(playbackSpeed) + 1) % speeds.size]
                                        applySpeed(next)
                                    }
                                )
                            }
                            item {
                                CinemaToolChip(
                                    icon = Icons.Rounded.AspectRatio,
                                    label = aspectMode.label(isEn),
                                    active = aspectMode != CinemaAspectMode.FIT,
                                    onClick = {
                                        val modes = CinemaAspectMode.values()
                                        applyAspect(modes[(aspectMode.ordinal + 1) % modes.size])
                                    }
                                )
                            }
                            item {
                                CinemaToolChip(
                                    icon = Icons.Rounded.LockOpen,
                                    label = if (isEn) "Lock" else "נעילה",
                                    active = false,
                                    onClick = { isLocked = true }
                                )
                            }
                            item {
                                CinemaToolChip(
                                    icon = Icons.Rounded.Headphones,
                                    label = if (isEn) "Headphones" else "שליטה באוזניות",
                                    active = displayPrefs.headphoneGesturesEnabled || connectedHeadphoneName != null,
                                    onClick = { showHeadphoneSheet = true }
                                )
                            }
                            item {
                                CinemaToolChip(
                                    icon = Icons.Rounded.Tune,
                                    label = if (isEn) "Pro Tools" else "כלים מתקדמים",
                                    active = displayPrefs.hasActiveDisplayAdjustments() || sleepRemainingMin > 0,
                                    onClick = { showToolsSheet = true }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Ultra-subtle single corner tap target to exit Clean Screen mode (never blocks video)
        if (isCleanScreen && (stage == CinemaPlayerStage.CLEAN_EMBED || stage == CinemaPlayerStage.NATIVE_VIDEO)) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .padding(start = 10.dp, top = 10.dp)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.28f))
                    .clickable {
                        isCleanScreen = false
                        controlsVisible = true
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Visibility,
                    contentDescription = if (isEn) "Show controls" else "הצג כפתורים",
                    tint = Color.White.copy(alpha = 0.52f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        AnimatedVisibility(
            visible = !isCleanScreen && stage == CinemaPlayerStage.CLEAN_EMBED && botChallengeState == "interactive",
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 18.dp, start = 18.dp, end = 18.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xEE141824))
                    .border(1.dp, accent.copy(alpha = 0.78f), RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.VerifiedUser, null, tint = accent, modifier = Modifier.size(16.dp))
                Text(
                    text = if (isEn) "One-tap server check — tap the box to resume"
                    else "אימות שרת חד-פעמי — סמן את התיבה והסרט ימשיך אוטומטית",
                    color = Color.White,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        AnimatedVisibility(
            visible = !isCleanScreen && cinemaBannerText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 74.dp, start = 20.dp, end = 20.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xEE151822))
                    .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 15.dp, vertical = 9.dp)
            ) {
                Text(
                    text = cinemaBannerText.orEmpty(),
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    if (showDownloadChoiceDialog) {
        val activeSubTrack = subtitleTracks.getOrNull(activeSubIndex)
        val omniOverlayIsRendering = subStyle.enabled && hasLoadedParsedTrack && (
            (stage == CinemaPlayerStage.NATIVE_VIDEO && nativeHasPrepared) ||
                (stage == CinemaPlayerStage.CLEAN_EMBED && hasActiveEmbedVideo)
            )
        val cachedServerSub = OmniBeatDetectedStreamCache.getOnScreenSubtitleTrack(activeMovie.pageUrl)
        val onScreenSubTrack = when {
            !omniOverlayIsRendering && activeServerOnScreenSubTrack != null && activeServerOnScreenSubTrack!!.cues.isNotEmpty() -> activeServerOnScreenSubTrack
            !omniOverlayIsRendering && cachedServerSub != null && cachedServerSub.cues.isNotEmpty() -> cachedServerSub
            omniOverlayIsRendering -> activeSubTrack
            activeServerOnScreenSubTrack != null && activeServerOnScreenSubTrack!!.cues.isNotEmpty() -> activeServerOnScreenSubTrack
            cachedServerSub != null && cachedServerSub.cues.isNotEmpty() -> cachedServerSub
            else -> activeSubTrack
        }
        MovieDownloadOptionsDialog(
            movieTitle = activeMovie.title,
            isEn = isEn,
            onScreenSubtitleLabel = onScreenSubTrack?.label.orEmpty(),
            onDismiss = {
                showDownloadChoiceDialog = false
                explicitDownloadUrl = ""
                explicitDownloadReferer = ""
            },
            onDownloadEmbeddedSingleFile = {
                val dlUrl = explicitDownloadUrl
                val dlRef = explicitDownloadReferer.ifBlank { activeEmbedUrl.ifBlank { activeMovie.pageUrl } }
                showDownloadChoiceDialog = false
                explicitDownloadUrl = ""
                explicitDownloadReferer = ""
                cinemaBannerText = if (isEn) "Downloading & burning subtitles into one MP4 file..." else "מוריד וצורב כתוביות כחלק מהסרט בקובץ MP4 אחד..."
                OmniBeatMovieDownloadManager.startMovieDownload(
                    context = context,
                    detail = resolvedDetail,
                    source = source,
                    serverIndex = serverIdx,
                    includeSubtitles = true,
                    embedSubtitlesInSingleFile = true,
                    preferredSubtitleTrack = onScreenSubTrack,
                    subtitleStyle = subStyle,
                    explicitStreamUrl = dlUrl,
                    explicitReferer = dlRef,
                    playerAlreadyActive = (stage == CinemaPlayerStage.CLEAN_EMBED || stage == CinemaPlayerStage.NATIVE_VIDEO),
                    isEn = isEn
                )
            },
            onDownloadWithSubtitles = {
                val dlUrl = explicitDownloadUrl
                val dlRef = explicitDownloadReferer.ifBlank { activeEmbedUrl.ifBlank { activeMovie.pageUrl } }
                showDownloadChoiceDialog = false
                explicitDownloadUrl = ""
                explicitDownloadReferer = ""
                cinemaBannerText = if (isEn) "Starting download..." else "מתחיל הורדה למכשיר..."
                OmniBeatMovieDownloadManager.startMovieDownload(
                    context = context,
                    detail = resolvedDetail,
                    source = source,
                    serverIndex = serverIdx,
                    includeSubtitles = true,
                    embedSubtitlesInSingleFile = false,
                    preferredSubtitleTrack = onScreenSubTrack,
                    explicitStreamUrl = dlUrl,
                    explicitReferer = dlRef,
                    playerAlreadyActive = (stage == CinemaPlayerStage.CLEAN_EMBED || stage == CinemaPlayerStage.NATIVE_VIDEO),
                    isEn = isEn
                )
            },
            onDownloadVideoOnly = {
                val dlUrl = explicitDownloadUrl
                val dlRef = explicitDownloadReferer.ifBlank { activeEmbedUrl.ifBlank { activeMovie.pageUrl } }
                showDownloadChoiceDialog = false
                explicitDownloadUrl = ""
                explicitDownloadReferer = ""
                cinemaBannerText = if (isEn) "Starting download..." else "מתחיל הורדה למכשיר..."
                OmniBeatMovieDownloadManager.startMovieDownload(
                    context = context,
                    detail = resolvedDetail,
                    source = source,
                    serverIndex = serverIdx,
                    includeSubtitles = false,
                    explicitStreamUrl = dlUrl,
                    explicitReferer = dlRef,
                    playerAlreadyActive = (stage == CinemaPlayerStage.CLEAN_EMBED || stage == CinemaPlayerStage.NATIVE_VIDEO),
                    isEn = isEn
                )
            }
        )
    }

    if (showDeleteDownloadDialog && downloadedRec != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDownloadDialog = false },
            containerColor = lgSheetBg(),
            title = { Text(if (isEn) "Delete Downloaded Movie?" else "מחיקת סרט שהורד", color = SpotifyWhite, fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    if (isEn) "Remove \"${activeMovie.title}\" (${downloadedRec.sizeMbLabel}) from your device?"
                    else "למחוק את \"${activeMovie.title}\" (${downloadedRec.sizeMbLabel}) מהמכשיר?",
                    color = SpotifySubtle
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        OmniBeatMoviesStore.deleteDownloadedMovie(context, activeMovie)
                        showDeleteDownloadDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935), contentColor = Color.White),
                    shape = RoundedCornerShape(50)
                ) { Text(if (isEn) "Delete" else "מחק", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDownloadDialog = false }) {
                    Text(if (isEn) "Cancel" else "ביטול", color = SpotifySubtle)
                }
            }
        )
    }

    if (showSubtitlesSheet) {
        MovieSubtitlesSheet(
            subtitleTracks = subtitleTracks,
            activeSubIndex = activeSubIndex,
            subStyle = subStyle,
            showUrlInput = true,
            isSearchingOnlineSubs = isSearchingPublicSubs,
            isLoadingActiveSub = isLoadingActiveSub,
            failedSubUrls = failedSubUrls,
            isTranslatingSub = isTranslatingSub,
            translateSubPct = translateSubPct,
            onSearchOnlineSubs = {
                failedSubUrls = emptySet()
                userManuallySelectedSub = false
                publicSubsNonce++
            },
            onManualSearchSubs = { manualQuery ->
                scope.launch {
                    isSearchingPublicSubs = true
                    val found = OmniBeatSubtitleSourcesEngine.searchSubtitlesByQuery(
                        query = manualQuery,
                        isSeries = resolvedDetail.movie.isSeries,
                        seasonNumber = resolvedDetail.seasonNumber.coerceAtLeast(1),
                        episodeNumber = resolvedDetail.episodeNumber.coerceAtLeast(1)
                    )
                    if (found.isNotEmpty()) {
                        val merged = (found + subtitleTracks)
                            .distinctBy { it.url.trim().lowercase().ifBlank { it.id } }
                        subtitleTracks = merged
                        val heIdx = merged.indexOfFirst { it.language.equals("he", true) || it.label.contains("עברית") }
                        if (heIdx >= 0) {
                            userManuallySelectedSub = true
                            activeSubIndex = heIdx
                        }
                    } else {
                        cinemaBannerText = if (isEn) "No subtitles found for \"$manualQuery\"" else "לא נמצאו כתוביות עבור \"$manualQuery\""
                    }
                    isSearchingPublicSubs = false
                }
            },
            onTranslateActiveToHebrew = {
                val srcTrack = subtitleTracks.getOrNull(activeSubIndex)
                if (srcTrack != null && srcTrack.cues.isNotEmpty() && !isTranslatingSub) {
                    scope.launch {
                        isTranslatingSub = true
                        translateSubPct = 5
                        val heTrack = OmniBeatSubtitleSourcesEngine.translateTrackToHebrew(srcTrack) { pct ->
                            translateSubPct = pct
                        }
                        if (heTrack != null) {
                            subtitleTracks = listOf(heTrack) + subtitleTracks
                            userManuallySelectedSub = true
                            activeSubIndex = 0
                            OmniBeatMoviesStore.updateSubtitleStyle(context) { it.copy(enabled = true) }
                            cinemaBannerText = if (isEn) "Subtitles translated to Hebrew!" else "הכתוביות תורגמו לעברית בהצלחה!"
                        } else {
                            cinemaBannerText = if (isEn) "Translation failed. Check connection." else "תרגום הכתוביות נכשל. בדוק חיבור לאינטרנט."
                        }
                        isTranslatingSub = false
                    }
                }
            },
            isEn = isEn,
            onDismiss = { showSubtitlesSheet = false },
            onSelectTrack = { idx ->
                userManuallySelectedSub = true
                activeSubIndex = idx
                OmniBeatMoviesStore.updateSubtitleStyle(context) { it.copy(enabled = true) }
            },
            onLoadLocalClick = { localSubPicker.launch(arrayOf("*/*")) },
            onLoadUrl = { u -> ingestSniffedSubtitleUrl(u) },
            onUpdateStyle = { transform -> OmniBeatMoviesStore.updateSubtitleStyle(context, transform) }
        )
    }

    if (showServersSheet) {
        CinemaSwitchServersSheet(
            servers = resolvedDetail.servers,
            selectedIdx = serverIdx,
            filteredServersCount = resolvedDetail.filteredServersCount,
            sourceBaseUrl = source.baseUrl,
            isRescanning = isRescanningServers,
            isEn = isEn,
            onRescan = {
                scope.launch {
                    isRescanningServers = true
                    OmniBeatServerHealthEngine.clearHealthCache()
                    val refreshed = OmniBeatServerHealthEngine.filterAndRankServersDetailed(
                        servers = resolvedDetail.servers,
                        referer = activeMovie.pageUrl,
                        sourceBaseUrl = source.baseUrl,
                        forceFullScan = true
                    )
                    if (refreshed.servers.isNotEmpty()) {
                        resolvedDetail = resolvedDetail.copy(
                            servers = refreshed.servers,
                            filteredServersCount = refreshed.filteredOutCount
                        )
                        serverIdx = serverIdx.coerceIn(0, refreshed.servers.lastIndex)
                    }
                    isRescanningServers = false
                }
            },
            onSelectServer = { idx ->
                userPickedServerManually = true
                triedServers = triedServers - idx
                serverIdx = idx
                reloadNonce++
                showServersSheet = false
            },
            onDismiss = { showServersSheet = false }
        )
    }

    if (showToolsSheet) {
        MovieProToolsSheet(
            displayPrefs = displayPrefs,
            sleepRemainingMin = sleepRemainingMin,
            showReload = true,
            connectedHeadphoneName = connectedHeadphoneName,
            sceneBookmarks = movieBookmarks,
            onAddBookmarkHere = { bookmarkCurrentScene() },
            onJumpToBookmark = { sec ->
                seekTo(sec)
                showToolsSheet = false
            },
            onDeleteBookmark = { bmId ->
                OmniBeatMoviesStore.removeSceneBookmark(context, activeMovie.pageUrl, bmId)
            },
            activePlan = activeStreamPlan,
            engineOverride = streamEngineOverride,
            blockedThreatsCount = blockedThreatsCount,
            onPurgeWebData = {
                OmniBeatSecurityGuard.purgeEphemeralWebViewTraces(webViewRef, wipeAllCookies = false)
                cinemaBannerText = if (isEn) "Browser cache & tracker storage cleared" else "נתוני מעקב ומטמון הדפדפן נוקו לחלוטין"
                showToolsSheet = false
            },
            onSelectEngineOverride = { nextMode ->
                streamEngineOverride = nextMode
                triedServers = emptySet()
                reloadNonce++
                showToolsSheet = false
            },
            isEn = isEn,
            onApplyPreset = { preset -> OmniBeatMoviesStore.applyLightingPreset(context, preset) },
            onUpdateDisplayPrefs = { transform -> OmniBeatMoviesStore.updateDisplayPrefs(context, transform) },
            onSelectSleep = { sleepRemainingMin = it },
            onReload = {
                triedServers = emptySet()
                reloadNonce++
                showToolsSheet = false
            },
            onDismiss = { showToolsSheet = false }
        )
    }

    if (showHeadphoneSheet) {
        MovieHeadphoneControlSheet(
            displayPrefs = displayPrefs,
            connectedHeadphoneName = connectedHeadphoneName,
            isEn = isEn,
            onUpdateDisplayPrefs = { transform -> OmniBeatMoviesStore.updateDisplayPrefs(context, transform) },
            onDismiss = { showHeadphoneSheet = false }
        )
    }
}

@Composable
private fun CinemaExtractingSplashOverlay(
    movie: MovieItem,
    referer: String,
    statusText: String,
    currentServerLabel: String,
    hasMultipleServers: Boolean,
    isEn: Boolean,
    onClose: () -> Unit,
    onOpenServers: () -> Unit,
    onRotate: () -> Unit
) {
    val accent = lgAccent()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF07080D))
    ) {
        if (movie.backdropUrl.isNotBlank() || movie.posterUrl.isNotBlank()) {
            MoviePosterImage(
                url = movie.backdropUrl.ifBlank { movie.posterUrl },
                referer = referer,
                contentDescription = movie.title,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0.24f }
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xCC07080D), Color(0xAA07080D), Color(0xEE07080D))
                    )
                )
        )
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.ArrowBack, "Back", tint = Color.White)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (hasMultipleServers) {
                    OutlinedButton(
                        onClick = onOpenServers,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Rounded.Dns, null, tint = accent, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(if (isEn) "Switch Server" else "החלף שרת", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                IconButton(onClick = onRotate) {
                    Icon(Icons.Rounded.ScreenRotation, "Rotate", tint = Color.White)
                }
            }
        }
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(
                color = accent,
                strokeWidth = 3.5.dp,
                modifier = Modifier.size(46.dp)
            )
            Text(
                text = movie.title,
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = statusText,
                color = accent,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            if (currentServerLabel.isNotBlank()) {
                Text(
                    text = currentServerLabel,
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun CinemaErrorRecoveryOverlay(
    title: String,
    errorMessage: String,
    externalOpenUrl: String,
    hasMultipleServers: Boolean,
    isEn: Boolean,
    onClose: () -> Unit,
    onOpenServers: () -> Unit,
    onRetry: () -> Unit
) {
    val context = LocalContext.current
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090A10))
    ) {
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(12.dp)
        ) {
            Icon(Icons.Rounded.ArrowBack, "Back", tint = Color.White)
        }
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 28.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF151822))
                .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Rounded.Movie, null, tint = accent, modifier = Modifier.size(38.dp))
            Text(
                text = title,
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
            Text(
                text = errorMessage.ifBlank {
                    if (isEn) "Could not extract a clean video stream from this server."
                    else "לא הצלחנו לחלץ זרם וידאו נקי משרת זה."
                },
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (externalOpenUrl.isNotBlank()) {
                    Button(
                        onClick = {
                            if (OmniBeatSecurityGuard.isSafeTelegramExternalUrl(externalOpenUrl)) {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(externalOpenUrl)))
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2AABEE), contentColor = Color.White),
                        shape = RoundedCornerShape(50)
                    ) {
                        Icon(Icons.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isEn) "Open in Telegram" else "פתח בטלגרם", fontWeight = FontWeight.ExtraBold)
                    }
                }
                if (hasMultipleServers) {
                    Button(
                        onClick = onOpenServers,
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(50)
                    ) {
                        Icon(Icons.Rounded.Dns, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isEn) "Switch Server" else "החלף שרת", fontWeight = FontWeight.ExtraBold)
                    }
                }
                OutlinedButton(
                    onClick = onRetry,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.4f))
                ) {
                    Text(if (isEn) "Retry" else "נסה שוב", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun BoxScope.CinemaCleanEmbedTopBar(
    isLandscape: Boolean,
    isEn: Boolean,
    connectedHeadphoneName: String?,
    displayPrefs: CinemaDisplayPrefs,
    serverCount: Int,
    activeDlProg: MovieDownloadProgress?,
    isDownloaded: Boolean,
    subStyleEnabled: Boolean,
    subtitleCount: Int,
    hasActiveEmbedVideo: Boolean,
    onClose: () -> Unit,
    onOpenHeadphones: () -> Unit,
    onOpenServers: () -> Unit,
    onNextServer: () -> Unit,
    onDownloadTap: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenSubtitles: () -> Unit,
    onShowHud: () -> Unit,
    onCleanScreen: () -> Unit,
    onRotate: () -> Unit
) {
    val accent = lgAccent()
    Row(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .statusBarsPadding()
            .displayCutoutPadding()
            .padding(start = 16.dp, end = 16.dp, top = if (isLandscape) 18.dp else 10.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.ArrowBack, "Back", tint = Color.White, modifier = Modifier.size(19.dp))
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (connectedHeadphoneName != null && displayPrefs.headphoneGesturesEnabled) accent.copy(alpha = 0.28f)
                        else Color.Black.copy(alpha = 0.62f)
                    )
                    .border(
                        1.dp,
                        if (connectedHeadphoneName != null) Color(0xFF4ADE80).copy(alpha = 0.8f)
                        else if (displayPrefs.headphoneGesturesEnabled) accent.copy(alpha = 0.55f)
                        else Color.White.copy(alpha = 0.28f),
                        RoundedCornerShape(50)
                    )
                    .clickable(onClick = onOpenHeadphones)
                    .padding(horizontal = 9.dp, vertical = 5.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        Icons.Rounded.Headphones,
                        "Headphones",
                        tint = if (connectedHeadphoneName != null) Color(0xFF4ADE80) else if (displayPrefs.headphoneGesturesEnabled) accent else Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(if (isEn) "Headset" else "אוזניות", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (serverCount > 1) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(50))
                        .clickable(onClick = onOpenServers)
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.Dns, null, tint = accent, modifier = Modifier.size(14.dp))
                        Text(if (isEn) "Servers ($serverCount)" else "שרתים ($serverCount)", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(50))
                        .clickable(onClick = onNextServer)
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Icons.Rounded.SkipNext, null, tint = accent, modifier = Modifier.size(14.dp))
                        Text(if (isEn) "Next" else "הבא", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (activeDlProg != null) Color(0xCC2A1418) else if (isDownloaded) accent.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.62f))
                    .border(1.dp, if (activeDlProg != null) Color(0xFFFF6E6E) else accent.copy(alpha = 0.72f), RoundedCornerShape(50))
                    .clickable(onClick = onDownloadTap)
                    .padding(horizontal = 9.dp, vertical = 5.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (activeDlProg != null) {
                        CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(12.dp))
                    } else {
                        Icon(if (isDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download, null, tint = accent, modifier = Modifier.size(14.dp))
                    }
                    val dlLabel = when {
                        activeDlProg != null && activeDlProg.progressPct >= 0 -> "${activeDlProg.progressPct}%"
                        activeDlProg != null -> if (isEn) "Cancel" else "בטל"
                        isDownloaded -> if (isEn) "Saved" else "הורד"
                        else -> if (isEn) "Download" else "הורדה"
                    }
                    Text(dlLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    if (activeDlProg != null) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cancel", tint = Color(0xFFFF8A80), modifier = Modifier.size(13.dp))
                    }
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (displayPrefs.hasActiveDisplayAdjustments()) accent.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.62f))
                    .border(1.dp, if (displayPrefs.hasActiveDisplayAdjustments()) accent else Color.White.copy(alpha = 0.28f), RoundedCornerShape(50))
                    .clickable(onClick = onOpenTools)
                    .padding(horizontal = 9.dp, vertical = 5.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.Bedtime, null, tint = if (displayPrefs.hasActiveDisplayAdjustments()) accent else Color.White, modifier = Modifier.size(14.dp))
                    Text(if (isEn) "Night/Display" else "לילה ותצוגה", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (subStyleEnabled && subtitleCount > 0) accent.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.62f))
                    .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(50))
                    .clickable(onClick = onOpenSubtitles)
                    .padding(horizontal = 9.dp, vertical = 5.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.Subtitles, null, tint = accent, modifier = Modifier.size(14.dp))
                    Text(if (subtitleCount > 0) "$subtitleCount" else (if (isEn) "CC" else "כתוביות"), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (hasActiveEmbedVideo) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(50))
                        .clickable(onClick = onShowHud)
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.Tune, null, tint = accent, modifier = Modifier.size(14.dp))
                        Text(if (isEn) "HUD" else "כלי נגן", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(50))
                    .clickable(onClick = onCleanScreen)
                    .padding(horizontal = 9.dp, vertical = 5.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.VisibilityOff, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Text(if (isEn) "Clean" else "מסך נקי", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable(onClick = onRotate),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.ScreenRotation, "Rotate", tint = Color.White, modifier = Modifier.size(17.dp))
        }
    }
}

@Composable
private fun CinemaSwitchServersSheet(
    servers: List<MovieServerOption>,
    selectedIdx: Int,
    filteredServersCount: Int,
    sourceBaseUrl: String,
    isRescanning: Boolean,
    isEn: Boolean,
    onRescan: () -> Unit,
    onSelectServer: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val accent = lgAccent()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        if (isEn) "Switch Server (${servers.size})" else "החלפת שרת (${servers.size})",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    if (filteredServersCount > 0) {
                        Text(
                            text = if (isEn) "$filteredServersCount dead/slow filtered" else "סוננו $filteredServersCount שרתים לא תקינים",
                            color = Color(0xFF8BE9B2),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                TextButton(enabled = !isRescanning, onClick = onRescan) {
                    if (isRescanning) {
                        CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    } else {
                        Icon(Icons.Rounded.Refresh, null, tint = accent, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(if (isEn) "Rescan" else "סרוק מחדש", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            servers.forEachIndexed { idx, srv ->
                val sel = idx == selectedIdx
                val srvUrlPreview = srv.directStreamUrl.ifBlank { srv.embedUrl }
                val latencyMs = OmniBeatServerHealthEngine.getCachedLatencyMs(srvUrlPreview)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (sel) accent.copy(alpha = 0.22f) else SpotifyCard)
                        .clickable { onSelectServer(idx) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val srvOrigin = OmniBeatAdaptiveStreamRouter.classifyOrigin(srvUrlPreview, sourceBaseUrl, srv.isHeadlessPageExtractor)
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(srv.label, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val latTag = if (latencyMs > 0L) " • ${latencyMs}ms" else ""
                        Text(
                            "${srvOrigin.shortTag} • ${OmniBeatAdaptiveStreamRouter.previewStrategyLabel(srvOrigin, isEn)}$latTag",
                            color = if (sel) accent else SpotifySubtle,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (sel) Icon(Icons.Rounded.Check, null, tint = accent)
                }
            }
        }
    }
}
