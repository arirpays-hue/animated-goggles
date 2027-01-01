@file:androidx.annotation.OptIn(UnstableApi::class)

package com.sonify.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.LruCache
import android.media.AudioDeviceInfo
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDescription
import android.media.MediaMetadata as PlatformMediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Background-resilient WebView that prevents Android / Xiaomi HyperOS from suspending
 * Chromium audio playback and JS timers when the Activity leaves the foreground.
 */
/**
 * High-Throughput Pooled OkHttp Video DataSource:
 * - Shares a warm HTTP/2 ConnectionPool across ALL HLS segments AND progressive chunks (eliminating
 *   per-segment TLS handshake stalls on 4G+ & Wi-Fi!).
 * - Automatically splits open-ended progressive YouTube `googlevideo.com/videoplayback` streams into
 *   2.5MB `&range=start-end` bursts so every chunk stays inside YouTube's unthrottled speed window.
 * - Transparently retries transient 4G+ socket/5xx hiccups up to 2 times without stalling playback.
 * - Reports exact byte throughput to ExoPlayer's TransferListeners so ABR bandwidth estimation works accurately.
 */
private class YouTubeOkHttpVideoDataSource(
    private val httpClient: OkHttpClient,
    private val userAgent: String,
    private val cookie: String?,
    private val firstChunkBytes: Long = 393_216L,
    private val chunkSizeBytes: Long = 1_572_864L,
    private val maxRetries: Int = 1
) : DataSource {

    private val transferListeners = ArrayList<TransferListener>(2)
    private var activeOriginalSpec: DataSpec? = null
    private var response: Response? = null
    private var inputStream: InputStream? = null
    private var responseHeadersMap: Map<String, List<String>> = emptyMap()
    private var opened: Boolean = false
    private var chunkedMode: Boolean = false
    private var totalClenBytes: Long = -1L
    private var nextBytePos: Long = 0L
    private var remainingTotalBytes: Long = C.LENGTH_UNSET.toLong()
    private var chunksOpenedCount: Int = 0

    override fun addTransferListener(transferListener: TransferListener) {
        if (!transferListeners.contains(transferListener)) {
            transferListeners.add(transferListener)
        }
    }

    private fun executeRequestWithRetry(url: String, orig: DataSpec, rangeHeader: String?): Response {
        var lastError: IOException? = null
        val limit = maxRetries.coerceIn(0, 2)
        for (attempt in 0..limit) {
            try {
                val rb = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Connection", "keep-alive")
                if (!cookie.isNullOrBlank()) rb.header("Cookie", cookie)
                orig.httpRequestHeaders.forEach { (k, v) ->
                    if (!k.equals("Range", true) || rangeHeader == null) {
                        rb.header(k, v)
                    }
                }
                if (rangeHeader != null) rb.header("Range", rangeHeader)
                val resp = httpClient.newCall(rb.build()).execute()
                if (resp.isSuccessful || resp.code == 206) {
                    val ct = resp.header("Content-Type").orEmpty().lowercase()
                    if (ct.contains("text/html") || ct.contains("yt-ump")) {
                        runCatching { resp.close() }
                        throw IOException("Invalid stream content-type: $ct")
                    }
                    return resp
                }
                val code = resp.code
                runCatching { resp.close() }
                // Fail immediately on 403/404/410 so ExoPlayer triggers instant client failover!
                if (code == 403 || code == 404 || code == 410) {
                    throw IOException("HTTP $code for stream")
                }
                if (code in listOf(408, 429, 500, 502, 503, 504) && attempt < limit) {
                    Thread.sleep(100L * (attempt + 1))
                    continue
                }
                throw IOException("HTTP $code for stream")
            } catch (e: IOException) {
                lastError = e
                val msg = e.message.orEmpty()
                if (msg.contains("HTTP 403") || msg.contains("HTTP 404") || msg.contains("Invalid stream")) {
                    throw e
                }
                if (attempt < limit) {
                    runCatching { Thread.sleep(100L * (attempt + 1)) }
                }
            }
        }
        throw lastError ?: IOException("Failed to open stream")
    }

    private fun isAdVideoPlaybackUrl(url: String): Boolean {
        val u = url.lowercase()
        return u.contains("doubleclick.net") ||
            u.contains("googlesyndication.com") ||
            u.contains("googleadservices.com") ||
            u.contains("dai.google.com") ||
            u.contains("/pagead/") ||
            u.contains("adformat=") ||
            u.contains("&oad=") ||
            u.contains("?oad=") ||
            u.contains("ctier=l")
    }

    private fun stripHlsSsaiAds(manifestText: String): String {
        val lines = manifestText.lines()
        val out = StringBuilder(manifestText.length)
        var inAdBreak = false
        var idx = 0
        while (idx < lines.size) {
            val line = lines[idx]
            val trimmed = line.trim()
            val up = trimmed.uppercase()
            if (up.startsWith("#EXT-X-CUE-OUT") ||
                (up.startsWith("#EXT-X-DATERANGE") && (up.contains("SCTE35-OUT") || up.contains("CLASS=\"AD") || up.contains("AD_BREAK")))
            ) {
                inAdBreak = true
                idx++
                continue
            }
            if (up.startsWith("#EXT-X-CUE-IN") ||
                (up.startsWith("#EXT-X-DATERANGE") && up.contains("SCTE35-IN"))
            ) {
                inAdBreak = false
                idx++
                continue
            }
            if (inAdBreak) {
                if (up.startsWith("#EXT-X-ENDLIST")) {
                    inAdBreak = false
                    out.append(line).append('\n')
                }
                idx++
                continue
            }
            if (up.startsWith("#EXTINF")) {
                val nextLine = lines.getOrNull(idx + 1)?.trim().orEmpty()
                if (nextLine.startsWith("http", ignoreCase = true) && isAdVideoPlaybackUrl(nextLine)) {
                    idx += 2
                    continue
                }
            }
            if (trimmed.startsWith("http", ignoreCase = true) && isAdVideoPlaybackUrl(trimmed)) {
                idx++
                continue
            }
            out.append(line).append('\n')
            idx++
        }
        return out.toString()
    }

    override fun open(dataSpec: DataSpec): Long {
        close()
        activeOriginalSpec = dataSpec
        transferListeners.forEach { it.onTransferInitializing(this, dataSpec, true) }

        val rawUrl = dataSpec.uri.toString()
        if (isAdVideoPlaybackUrl(rawUrl)) {
            throw IOException("Blocked YouTube ad stream URL")
        }
        val isGvsProgressive = rawUrl.contains("googlevideo.com/videoplayback", ignoreCase = true) &&
            !rawUrl.contains(".m3u8", ignoreCase = true) &&
            !rawUrl.contains("manifest/hls", ignoreCase = true) &&
            !rawUrl.contains("range=", ignoreCase = true)
        val clen = if (isGvsProgressive) {
            Regex("[?&]clen=(\\d+)").find(rawUrl)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
        } else -1L

        val openEnded = dataSpec.length == C.LENGTH_UNSET.toLong()
        if (isGvsProgressive && clen > 0L && dataSpec.position < clen) {
            if (openEnded) {
                // ALWAYS use native &range=start-end bursts (even for 1-4MB audio!) to bypass YouTube 4G+ Range-header throttling
                chunkedMode = true
                totalClenBytes = clen
                nextBytePos = dataSpec.position.coerceAtLeast(0L)
                remainingTotalBytes = (clen - nextBytePos).coerceAtLeast(0L)
                openNextChunk()
                opened = true
                transferListeners.forEach { it.onTransferStart(this, dataSpec, true) }
                return remainingTotalBytes
            } else {
                // Bounded header / seek-table read (moov / Cues) -> also use native &range= so seeks complete in 1 fast round-trip!
                chunkedMode = false
                val startB = dataSpec.position.coerceAtLeast(0L)
                val endB = minOf(clen - 1L, startB + dataSpec.length - 1L)
                val sep = if (rawUrl.contains("?")) "&" else "?"
                val resp = executeRequestWithRetry("${rawUrl}${sep}range=$startB-$endB", dataSpec, rangeHeader = null)
                response = resp
                responseHeadersMap = resp.headers.toMultimap()
                val body = resp.body ?: throw IOException("Empty bounded video response body")
                inputStream = body.byteStream()
                remainingTotalBytes = (endB - startB + 1L).coerceAtLeast(0L)
                opened = true
                transferListeners.forEach { it.onTransferStart(this, dataSpec, true) }
                return remainingTotalBytes
            }
        }

        chunkedMode = false
        val rangeHeader = if (dataSpec.position > 0L || dataSpec.length != C.LENGTH_UNSET.toLong()) {
            if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                val end = dataSpec.position + dataSpec.length - 1L
                "bytes=${dataSpec.position}-$end"
            } else {
                "bytes=${dataSpec.position}-"
            }
        } else null

        val resp = executeRequestWithRetry(rawUrl, dataSpec, rangeHeader)
        response = resp
        responseHeadersMap = resp.headers.toMultimap()
        val body = resp.body ?: throw IOException("Empty video response body")
        val respCt = resp.header("Content-Type").orEmpty().lowercase()
        val isHlsManifest = rawUrl.contains(".m3u8", true) ||
            rawUrl.contains("manifest/hls", true) ||
            respCt.contains("mpegurl")
        if (isHlsManifest) {
            val rawManifest = body.string()
            runCatching { resp.close() }
            response = null
            val cleanedBytes = stripHlsSsaiAds(rawManifest).toByteArray(Charsets.UTF_8)
            inputStream = ByteArrayInputStream(cleanedBytes)
            remainingTotalBytes = cleanedBytes.size.toLong()
            opened = true
            transferListeners.forEach { it.onTransferStart(this, dataSpec, true) }
            return remainingTotalBytes
        }
        inputStream = body.byteStream()
        val contentLen = body.contentLength()
        remainingTotalBytes = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            contentLen >= 0L -> contentLen
            else -> C.LENGTH_UNSET.toLong()
        }
        opened = true
        transferListeners.forEach { it.onTransferStart(this, dataSpec, true) }
        return remainingTotalBytes
    }

    private fun openNextChunk(): Boolean {
        closeConnectionOnly()
        val orig = activeOriginalSpec ?: return false
        if (remainingTotalBytes <= 0L || nextBytePos >= totalClenBytes) return false
        val activeChunkLen = if (chunksOpenedCount == 0) firstChunkBytes else chunkSizeBytes
        chunksOpenedCount++
        val endByte = minOf(totalClenBytes - 1L, nextBytePos + activeChunkLen - 1L)
        val baseUrl = orig.uri.toString()
        val sep = if (baseUrl.contains("?")) "&" else "?"
        val chunkUrl = "${baseUrl}${sep}range=$nextBytePos-$endByte"
        val resp = executeRequestWithRetry(chunkUrl, orig, rangeHeader = null)
        response = resp
        responseHeadersMap = resp.headers.toMultimap()
        val body = resp.body ?: throw IOException("Empty video chunk body")
        inputStream = body.byteStream()
        return true
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remainingTotalBytes == 0L) return C.RESULT_END_OF_INPUT
        val stream = inputStream ?: return C.RESULT_END_OF_INPUT
        val toRead = if (remainingTotalBytes != C.LENGTH_UNSET.toLong()) {
            minOf(length.toLong(), remainingTotalBytes).toInt()
        } else length

        var bytesRead = try {
            stream.read(buffer, offset, toRead)
        } catch (e: IOException) {
            if (chunkedMode && remainingTotalBytes > 0L && nextBytePos < totalClenBytes && openNextChunk()) {
                inputStream?.read(buffer, offset, toRead) ?: -1
            } else throw e
        }

        if (bytesRead == -1) {
            if (!chunkedMode || remainingTotalBytes <= 0L || nextBytePos >= totalClenBytes) {
                return C.RESULT_END_OF_INPUT
            }
            if (!openNextChunk()) return C.RESULT_END_OF_INPUT
            bytesRead = inputStream?.read(buffer, offset, toRead) ?: -1
            if (bytesRead == -1) return C.RESULT_END_OF_INPUT
        }

        if (chunkedMode) {
            nextBytePos += bytesRead
        }
        if (remainingTotalBytes != C.LENGTH_UNSET.toLong()) {
            remainingTotalBytes = (remainingTotalBytes - bytesRead).coerceAtLeast(0L)
        }
        activeOriginalSpec?.let { spec ->
            transferListeners.forEach { it.onBytesTransferred(this, spec, true, bytesRead) }
        }
        return bytesRead
    }

    override fun getUri(): Uri? = activeOriginalSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = responseHeadersMap

    private fun closeConnectionOnly() {
        runCatching { inputStream?.close() }
        inputStream = null
        runCatching { response?.close() }
        response = null
    }

    override fun close() {
        closeConnectionOnly()
        if (opened) {
            opened = false
            activeOriginalSpec?.let { spec ->
                transferListeners.forEach { it.onTransferEnd(this, spec, true) }
            }
        }
        chunkedMode = false
        chunksOpenedCount = 0
        activeOriginalSpec = null
        totalClenBytes = -1L
        nextBytePos = 0L
        remainingTotalBytes = C.LENGTH_UNSET.toLong()
    }

    class Factory(
        private val httpClient: OkHttpClient,
        private val userAgent: String,
        private val cookie: String?,
        private val firstChunkBytes: Long = 393_216L,
        private val chunkSizeBytes: Long = 1_572_864L,
        private val maxRetries: Int = 1
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            YouTubeOkHttpVideoDataSource(httpClient, userAgent, cookie, firstChunkBytes, chunkSizeBytes, maxRetries)
    }
}

/**
 * Dedicated Resilient OkHttp DataSource for Direct RSS Podcasts, Archive.org Lectures & LibriVox MP3s:
 * - Zero callTimeout so 1-3 hour episodes never cut off mid-stream.
 * - Full cross-protocol redirect support (http <-> https) for Podtrac / Omny / Megaphone / Podbean / Spreaker.
 * - Sends Accept-Encoding: identity so CDNs return exact Content-Length and crisp byte-range seeking.
 * - Safely handles servers that return HTTP 200 instead of 206 on seek by skipping to the requested byte offset.
 */
private class DirectPodcastOkHttpDataSource(
    private val httpClient: OkHttpClient,
    private val userAgent: String,
    private val cookie: String?
) : DataSource {

    private val transferListeners = ArrayList<TransferListener>(2)
    private var activeSpec: DataSpec? = null
    private var response: Response? = null
    private var inputStream: InputStream? = null
    private var responseHeadersMap: Map<String, List<String>> = emptyMap()
    private var opened: Boolean = false
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()

    override fun addTransferListener(transferListener: TransferListener) {
        if (!transferListeners.contains(transferListener)) {
            transferListeners.add(transferListener)
        }
    }

    override fun open(dataSpec: DataSpec): Long {
        close()
        activeSpec = dataSpec
        transferListeners.forEach { it.onTransferInitializing(this, dataSpec, true) }

        val rawUrl = dataSpec.uri.toString()
        val requestedPos = dataSpec.position.coerceAtLeast(0L)
        val requestedLen = dataSpec.length

        val rb = Request.Builder()
            .url(rawUrl)
            .header("User-Agent", userAgent)
            .header("Accept", "audio/*, */*;q=0.8")
            .header("Accept-Encoding", "identity")
            .header("Connection", "keep-alive")
        if (!cookie.isNullOrBlank()) rb.header("Cookie", cookie)
        dataSpec.httpRequestHeaders.forEach { (k, v) ->
            if (!k.equals("Range", true) && !k.equals("Accept-Encoding", true)) {
                rb.header(k, v)
            }
        }
        if (requestedPos > 0L || requestedLen != C.LENGTH_UNSET.toLong()) {
            val rangeVal = if (requestedLen != C.LENGTH_UNSET.toLong()) {
                "bytes=$requestedPos-${requestedPos + requestedLen - 1L}"
            } else {
                "bytes=$requestedPos-"
            }
            rb.header("Range", rangeVal)
        }

        val resp = httpClient.newCall(rb.build()).execute()
        if (!resp.isSuccessful && resp.code != 206) {
            val code = resp.code
            runCatching { resp.close() }
            throw IOException("Podcast HTTP $code")
        }
        val ct = resp.header("Content-Type").orEmpty().lowercase()
        if (ct.contains("text/html") || ct.contains("application/xml") || ct.contains("text/xml")) {
            runCatching { resp.close() }
            throw IOException("Unexpected podcast Content-Type: $ct")
        }

        val body = resp.body ?: run {
            runCatching { resp.close() }
            throw IOException("Empty podcast response body")
        }
        val stream = body.byteStream()

        // If we asked for a seek offset > 0 but the server ignored Range and returned 200 OK from byte 0, skip cleanly
        if (requestedPos > 0L && resp.code == 200) {
            var toSkip = requestedPos
            val skipBuf = ByteArray(16_384)
            while (toSkip > 0L) {
                val read = stream.read(skipBuf, 0, minOf(toSkip, skipBuf.size.toLong()).toInt())
                if (read < 0) break
                toSkip -= read
            }
        }

        response = resp
        responseHeadersMap = resp.headers.toMultimap()
        inputStream = stream

        val bodyLen = body.contentLength()
        bytesRemaining = when {
            requestedLen != C.LENGTH_UNSET.toLong() -> requestedLen
            bodyLen >= 0L && resp.code == 200 && requestedPos > 0L -> (bodyLen - requestedPos).coerceAtLeast(0L)
            bodyLen >= 0L -> bodyLen
            else -> C.LENGTH_UNSET.toLong()
        }
        opened = true
        transferListeners.forEach { it.onTransferStart(this, dataSpec, true) }
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val stream = inputStream ?: return C.RESULT_END_OF_INPUT
        val toRead = if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            minOf(length.toLong(), bytesRemaining).toInt()
        } else length
        val read = stream.read(buffer, offset, toRead)
        if (read == -1) return C.RESULT_END_OF_INPUT
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining = (bytesRemaining - read).coerceAtLeast(0L)
        }
        activeSpec?.let { spec ->
            transferListeners.forEach { it.onBytesTransferred(this, spec, true, read) }
        }
        return read
    }

    override fun getUri(): Uri? = response?.request?.url?.toString()?.let { Uri.parse(it) } ?: activeSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = responseHeadersMap

    override fun close() {
        runCatching { inputStream?.close() }
        inputStream = null
        runCatching { response?.close() }
        response = null
        if (opened) {
            opened = false
            activeSpec?.let { spec ->
                transferListeners.forEach { it.onTransferEnd(this, spec, true) }
            }
        }
        activeSpec = null
        bytesRemaining = C.LENGTH_UNSET.toLong()
    }

    class Factory(
        private val httpClient: OkHttpClient,
        private val userAgent: String,
        private val cookie: String?
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            DirectPodcastOkHttpDataSource(httpClient, userAgent, cookie)
    }
}

class BackgroundAudioWebView(context: Context) : WebView(context) {
    @Volatile var keepAudioAliveInBackground: Boolean = false

    override fun onWindowVisibilityChanged(visibility: Int) {
        if (keepAudioAliveInBackground && visibility != View.VISIBLE) {
            super.onWindowVisibilityChanged(View.VISIBLE)
        } else {
            super.onWindowVisibilityChanged(visibility)
        }
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        if (keepAudioAliveInBackground && visibility != View.VISIBLE) {
            super.onVisibilityChanged(changedView, View.VISIBLE)
        } else {
            super.onVisibilityChanged(changedView, visibility)
        }
    }
}

class WebYouTubeEngine(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val capturedMap = ConcurrentHashMap<String, MutableList<CapturedMediaStream>>()
    private val loadGeneration = AtomicInteger(0)

    @Volatile private var webView: BackgroundAudioWebView? = null
    @Volatile private var activeVideoId: String = ""
    @Volatile private var currentPosMs: Long = 0L
    @Volatile private var currentDurMs: Long = 0L
    @Volatile private var initialStartMs: Long = 0L
    @Volatile private var hasActuallyStarted: Boolean = false
    @Volatile private var isPlayingNow: Boolean = false
    @Volatile private var userWantsPlayFlag: Boolean = false
    @Volatile private var isBufferingNow: Boolean = false
    @Volatile private var currentRate: Float = 1.0f
    @Volatile private var currentVolume: Float = 1.0f
    @Volatile private var activeMode: Boolean = false
    @Volatile private var iframePlayerReady: Boolean = false
    @Volatile private var usingMobileFallback: Boolean = false
    @Volatile private var mobileStartSec: Double = 0.0
    @Volatile private var objectFitCover: Boolean = false
    @Volatile private var audioOnlyFastWebMode: Boolean = false
    @Volatile private var iframeShellLoaded: Boolean = false
    @Volatile private var pendingIframeVideoId: String? = null
    @Volatile private var pendingIframeStartSec: Double = 0.0
    @Volatile private var pendingIframeAutoPlay: Boolean = true

    @Volatile private var pendingSeekMs: Long = -1L
    @Volatile private var seekLockUntilMs: Long = 0L

    var onStateChanged: ((posMs: Long, durMs: Long, playing: Boolean, buffering: Boolean) -> Unit)? = null
    var onVideoSizeChanged: ((width: Int, height: Int) -> Unit)? = null
    var onEnded: (() -> Unit)? = null

    fun isActive(): Boolean = activeMode
    fun isPlaying(): Boolean = activeMode && isPlayingNow
    fun currentPositionMs(): Long = currentPosMs
    fun currentDurationMs(): Long = currentDurMs

    fun getCapturedStreams(videoId: String): List<CapturedMediaStream> =
        capturedMap[videoId]?.toList().orEmpty()

    fun setVideoObjectFitCover(cover: Boolean) {
        objectFitCover = cover
        if (activeMode) {
            evalJs(YouTubeChromeShield.buildSetObjectFitJs(cover))
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(): BackgroundAudioWebView {
        webView?.let { return it }
        val wv = BackgroundAudioWebView(context.applicationContext).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setBackgroundColor(android.graphics.Color.BLACK)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
            overScrollMode = View.OVER_SCROLL_NEVER
            keepAudioAliveInBackground = true
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
                useWideViewPort = false
                loadWithOverviewMode = false
                userAgentString = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            }
            runCatching {
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                cm.setAcceptThirdPartyCookies(this, true)
                cm.setCookie("https://www.youtube.com", "SOCS=CAESHAgBEhJnd3NfMjAyNTAxMDEtMF9SQzIaAmhlIAEaBgiA_LyaBg; domain=.youtube.com; path=/; Secure")
                cm.setCookie("https://m.youtube.com", "SOCS=CAESHAgBEhJnd3NfMjAyNTAxMDEtMF9SQzIaAmhlIAEaBgiA_LyaBg; domain=.youtube.com; path=/; Secure")
                cm.setCookie("https://www.youtube.com", "CONSENT=YES+cb.20250101-00-p0.he+FX+999; domain=.youtube.com; path=/; Secure")
                cm.setCookie("https://m.youtube.com", "CONSENT=YES+cb.20250101-00-p0.he+FX+999; domain=.youtube.com; path=/; Secure")
            }
            addJavascriptInterface(JsBridge(), "SonifyBridge")
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val u = request?.url?.toString().orEmpty()
                    return !(u.startsWith("https://m.youtube.com") ||
                        u.startsWith("https://www.youtube") ||
                        u.startsWith("https://music.youtube.com") ||
                        u.startsWith("https://youtu.be") ||
                        u.startsWith("https://consent.youtube.com") ||
                        u.startsWith("https://consent.google.com") ||
                        u.startsWith("https://com.sonify.app"))
                }

                private fun isExplicitAdRequest(rawUrl: String): Boolean {
                    val u = rawUrl.lowercase()
                    return u.contains("doubleclick.net") ||
                        u.contains("googlesyndication.com") ||
                        u.contains("googleadservices.com") ||
                        u.contains("imasdk.googleapis.com") ||
                        u.contains("dai.google.com") ||
                        u.contains("/pagead/") ||
                        u.contains("/api/stats/ads") ||
                        u.contains("/get_midroll_info") ||
                        u.contains("/youtubei/v1/player/ad_break") ||
                        u.contains("/ptracking") ||
                        u.contains("adunit=") ||
                        u.contains("ad_tag=") ||
                        (u.contains("googlevideo.com/videoplayback") && (
                            u.contains("adformat=") ||
                                u.contains("&oad=") ||
                                u.contains("?oad=") ||
                                u.contains("ctier=l")
                            ))
                }

                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val url = request?.url?.toString().orEmpty()
                    if (isExplicitAdRequest(url)) {
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    if (usingMobileFallback && YouTubeChromeShield.shouldBlockRequest(url)) {
                        return if (url.contains("/youtubei/v1/next", true)) {
                            WebResourceResponse("application/json", "utf-8", ByteArrayInputStream("{}".toByteArray()))
                        } else {
                            YouTubeChromeShield.emptyBlockedResponse()
                        }
                    }
                    // Ultra-fast audio-only YouTube Stream mode: strip thumbnails, avatars, fonts & telemetry so page boots 3x faster!
                    if (audioOnlyFastWebMode) {
                        val low = url.lowercase()
                        if (low.contains("i.ytimg.com/") ||
                            low.contains("yt3.ggpht.com/") ||
                            low.contains("yt3.googleusercontent.com/") ||
                            low.contains("fonts.gstatic.com/") ||
                            low.contains("fonts.googleapis.com/") ||
                            low.contains("/youtubei/v1/log_event") ||
                            low.contains("/api/stats/qoe") ||
                            low.contains("/api/stats/atr") ||
                            low.contains("/youtubei/v1/guide")
                        ) {
                            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        }
                    }
                    if (url.contains("googlevideo.com/videoplayback", true) && activeVideoId.isNotBlank() && !isExplicitAdRequest(url)) {
                        val isAudio = url.contains("mime=audio", true) || url.contains("mime%3Daudio", true)
                        if (isAudio) {
                            val ua = request?.requestHeaders?.get("User-Agent") ?: settings.userAgentString
                            val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
                            val list = capturedMap.getOrPut(activeVideoId) { mutableListOf() }
                            synchronized(list) {
                                if (list.none { it.url == url }) {
                                    list.add(0, CapturedMediaStream(activeVideoId, url, ua, cookie, request?.requestHeaders.orEmpty(), true))
                                    if (list.size > 4) list.removeAt(list.lastIndex)
                                }
                            }
                        }
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageCommitVisible(view: WebView?, url: String?) {
                    super.onPageCommitVisible(view, url)
                    val u = url.orEmpty()
                    if (usingMobileFallback || u.contains("m.youtube.com")) {
                        injectMobileAdShieldJs()
                        injectMobileCleanChromeCss()
                        if (activeMode) {
                            val commitGen = loadGeneration.get()
                            mainHandler.postDelayed({
                                if (activeMode && usingMobileFallback && loadGeneration.get() == commitGen) {
                                    injectMobileVideoBridgeJs()
                                }
                            }, 400L)
                        }
                    } else if (u.contains("consent.youtube.com") || u.contains("consent.google.com")) {
                        evalJs("(function(){var btns=document.querySelectorAll('button,input[type=submit]');for(var i=0;i<btns.length;i++){var t=(btns[i].innerText||btns[i].value||'').toLowerCase();if(t.indexOf('accept')!==-1||t.indexOf('agree')!==-1||t.indexOf('אישור')!==-1||t.indexOf('מסכים')!==-1){btns[i].click();break;}}})();")
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (!activeMode) return
                    val u = url.orEmpty()
                    if (usingMobileFallback || u.contains("m.youtube.com")) {
                        injectMobileCleanChromeCss()
                        injectMobileVideoBridgeJs()
                    } else {
                        injectPlayerControllerJs()
                    }
                }
            }
        }
        webView = wv
        return wv
    }

    /**
     * Re-parents WebView safely across screens (e.g. NowPlaying <-> Samples <-> Settings)
     * with negative edge-bleed margins inside a clipped LTR black FrameLayout so zero white
     * scrollbar or viewport strip can ever appear along any edge.
     */
    fun attachTo(container: FrameLayout) {
        mainHandler.post {
            val wv = ensureWebView()
            wv.keepAudioAliveInBackground = true
            wv.layoutDirection = View.LAYOUT_DIRECTION_LTR
            wv.setBackgroundColor(android.graphics.Color.BLACK)
            container.layoutDirection = View.LAYOUT_DIRECTION_LTR
            container.setBackgroundColor(android.graphics.Color.BLACK)
            container.clipChildren = true
            container.clipToPadding = true

            val bleedPx = (6f * container.resources.displayMetrics.density).toInt().coerceAtLeast(10)
            val bleedParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply {
                setMargins(-bleedPx, -bleedPx, -bleedPx, -bleedPx)
            }

            if (wv.parent === container) {
                wv.layoutParams = bleedParams
                wv.onResume()
                wv.resumeTimers()
                return@post
            }
            val shouldKeepPlaying = activeMode && userWantsPlayFlag
            (wv.parent as? ViewGroup)?.removeView(wv)
            container.removeAllViews()
            container.addView(wv, bleedParams)
            wv.onResume()
            wv.resumeTimers()
            if (shouldKeepPlaying) {
                val resumeJs = "window.userWantsPlay=true;window.bgProtectUntil=Date.now()+4000;" +
                    "if(typeof sonifyPlay==='function'){sonifyPlay();}" +
                    "else if(typeof ytPlayer!=='undefined'&&ytPlayer&&ytPlayer.playVideo){try{ytPlayer.unMute();ytPlayer.playVideo();}catch(e){}}"
                evalJs(resumeJs)
                mainHandler.postDelayed({
                    if (activeMode && userWantsPlayFlag) evalJs(resumeJs)
                }, 140L)
                mainHandler.postDelayed({
                    if (activeMode && userWantsPlayFlag) evalJs(resumeJs)
                }, 380L)
            }
        }
    }

    /**
     * Kept for API compatibility; intentionally does NOT attach WebAudio createMediaElementSource()
     * on cross-origin YouTube <video> elements so Chromium NEVER silences WebView playback!
     */
    fun updateWebDsp(@Suppress("UNUSED_PARAMETER") settings: AppSettings, @Suppress("UNUSED_PARAMETER") detected: DetectedAudioOutputType) {
        // Native ExoPlayer handles 10-band DSP; WebView audio remains direct & unmuted at full clarity.
    }

    fun ensureBackgroundAlive(resumePlaybackIfPlaying: Boolean = false) {
        if (!activeMode) return
        mainHandler.post {
            val wv = webView ?: return@post
            wv.keepAudioAliveInBackground = true
            runCatching {
                wv.onResume()
                wv.resumeTimers()
            }
            if (resumePlaybackIfPlaying) {
                userWantsPlayFlag = true
                evalJs(
                    "window.userWantsPlay=true;" +
                        "window.bgProtectUntil=Date.now()+4500;" +
                        "if(typeof sonifyPlay==='function'){sonifyPlay();}" +
                        "else if(typeof ytPlayer!=='undefined'&&ytPlayer&&ytPlayer.playVideo){try{ytPlayer.unMute();ytPlayer.playVideo();}catch(e){}}"
                )
            }
        }
    }

    private fun buildInstantIframeShellHtml(): String = """
        <!DOCTYPE html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width,initial-scale=1.0,maximum-scale=1.0,user-scalable=no">
          <style>
            html,body,#player{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden;}
          </style>
        </head>
        <body>
          <div id="player"></div>
          <script>
            try {
              Object.defineProperty(document,'hidden',{configurable:true,get:function(){return false;}});
              Object.defineProperty(document,'webkitHidden',{configurable:true,get:function(){return false;}});
              Object.defineProperty(document,'visibilityState',{configurable:true,get:function(){return 'visible';}});
              document.hasFocus = function(){ return true; };
              document.addEventListener('visibilitychange',function(e){e.stopImmediatePropagation();},true);
            } catch(e){}
            window.ytPlayer = null;
            window.__sonifyIframeReady = false;
            window.__sonifyPendingCmd = null;
            window.userWantsPlay = false;
            window.__sonifyRate = 1.0;
            window.__sonifyVol = 1.0;
            window.__sonifyEndedFired = false;

            window.sonifyIframeLoad = function(vid, startSec, autoPlay, rate, vol) {
              window.userWantsPlay = !!autoPlay;
              window.__sonifyRate = rate || 1.0;
              window.__sonifyVol = (typeof vol === 'number') ? vol : 1.0;
              window.__sonifyEndedFired = false;
              if (!window.__sonifyIframeReady || !window.ytPlayer) {
                window.__sonifyPendingCmd = { vid: vid, startSec: startSec || 0, autoPlay: !!autoPlay };
                return;
              }
              try {
                if (autoPlay) {
                  window.ytPlayer.loadVideoById({ videoId: vid, startSeconds: startSec || 0, suggestedQuality: 'small' });
                  window.ytPlayer.unMute();
                  window.ytPlayer.setVolume(Math.round(window.__sonifyVol * 100));
                  window.ytPlayer.setPlaybackRate(window.__sonifyRate);
                  window.ytPlayer.playVideo();
                } else {
                  window.ytPlayer.cueVideoById({ videoId: vid, startSeconds: startSec || 0 });
                }
              } catch(e) {
                SonifyBridge.onPlayerError(999);
              }
            };

            window.sonifyPlay = function() {
              window.userWantsPlay = true;
              if (window.ytPlayer && window.ytPlayer.playVideo) {
                try {
                  window.ytPlayer.unMute();
                  window.ytPlayer.setVolume(Math.round((window.__sonifyVol || 1) * 100));
                  window.ytPlayer.playVideo();
                } catch(e){}
              }
            };
            window.sonifyPause = function() {
              window.userWantsPlay = false;
              if (window.ytPlayer && window.ytPlayer.pauseVideo) {
                try { window.ytPlayer.pauseVideo(); } catch(e){}
              }
            };
            window.sonifySeek = function(sec) {
              if (window.ytPlayer && window.ytPlayer.seekTo) {
                try { window.ytPlayer.seekTo(Math.max(0, sec), true); } catch(e){}
              }
            };
            window.sonifySetRate = function(r) {
              window.__sonifyRate = r;
              if (window.ytPlayer && window.ytPlayer.setPlaybackRate) {
                try { window.ytPlayer.setPlaybackRate(r); } catch(e){}
              }
            };
            window.sonifySetVol = function(v) {
              window.__sonifyVol = v;
              if (window.ytPlayer && window.ytPlayer.setVolume) {
                try {
                  if (v <= 0.001) window.ytPlayer.mute();
                  else { window.ytPlayer.unMute(); window.ytPlayer.setVolume(Math.round(v * 100)); }
                } catch(e){}
              }
            };

            function startIframeTicker() {
              if (window.__sonifyIframeTick) clearInterval(window.__sonifyIframeTick);
              window.__sonifyIframeTick = setInterval(function() {
                try {
                  if (!window.ytPlayer || typeof window.ytPlayer.getPlayerState !== 'function') return;
                  var st = window.ytPlayer.getPlayerState();
                  var pos = Math.floor((window.ytPlayer.getCurrentTime() || 0) * 1000);
                  var dur = Math.floor((window.ytPlayer.getDuration() || 0) * 1000);
                  var playing = (st === 1);
                  var buffering = (st === 3) || (window.userWantsPlay && st !== 1 && st !== 0 && st !== 2);
                  if (window.userWantsPlay && (st === 2 || st === 5 || st === -1)) {
                    try { window.ytPlayer.unMute(); window.ytPlayer.playVideo(); } catch(e){}
                  }
                  if (st === 0 && !window.__sonifyEndedFired) {
                    window.__sonifyEndedFired = true;
                    SonifyBridge.onTrackEnded();
                  } else if (st !== 0) {
                    window.__sonifyEndedFired = false;
                  }
                  SonifyBridge.onTick(pos, dur, playing, buffering);
                } catch(e){}
              }, 200);
            }

            function onYouTubeIframeAPIReady() {
              try {
                window.ytPlayer = new YT.Player('player', {
                  width: '100%',
                  height: '100%',
                  playerVars: {
                    autoplay: 1,
                    controls: 0,
                    disablekb: 1,
                    fs: 0,
                    modestbranding: 1,
                    playsinline: 1,
                    rel: 0,
                    origin: 'https://www.youtube.com'
                  },
                  events: {
                    onReady: function() {
                      window.__sonifyIframeReady = true;
                      SonifyBridge.onPlayerReady();
                      startIframeTicker();
                      if (window.__sonifyPendingCmd) {
                        var cmd = window.__sonifyPendingCmd;
                        window.__sonifyPendingCmd = null;
                        window.sonifyIframeLoad(cmd.vid, cmd.startSec, cmd.autoPlay, window.__sonifyRate, window.__sonifyVol);
                      }
                    },
                    onStateChange: function(ev) {
                      if (ev && ev.data === 0 && !window.__sonifyEndedFired) {
                        window.__sonifyEndedFired = true;
                        SonifyBridge.onTrackEnded();
                      }
                    },
                    onError: function(ev) {
                      SonifyBridge.onPlayerError(ev ? (ev.data || 150) : 150);
                    }
                  }
                });
              } catch(e) {
                SonifyBridge.onPlayerError(998);
              }
            }
          </script>
          <script src="https://www.youtube.com/iframe_api" async></script>
        </body>
        </html>
    """.trimIndent()

    /**
     * Pre-boots the ultra-lightweight official YouTube IFrame API shell in idle mode (0 audio/video downloaded!).
     * Once booted, EVERY song switches via `ytPlayer.loadVideoById()` in <1ms with ZERO page reload!
     */
    fun prewarmForInstantStream() {
        if (activeMode || iframeShellLoaded) return
        mainHandler.post {
            if (activeMode || iframeShellLoaded) return@post
            audioOnlyFastWebMode = true
            usingMobileFallback = false
            iframeShellLoaded = true
            val wv = ensureWebView()
            wv.keepAudioAliveInBackground = true
            if (wv.parent == null && (wv.width <= 0 || wv.height <= 0)) {
                runCatching {
                    val wSpec = View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY)
                    val hSpec = View.MeasureSpec.makeMeasureSpec(202, View.MeasureSpec.EXACTLY)
                    wv.measure(wSpec, hSpec)
                    wv.layout(0, 0, 360, 202)
                }
            }
            wv.onResume()
            wv.resumeTimers()
            wv.loadDataWithBaseURL("https://www.youtube.com", buildInstantIframeShellHtml(), "text/html", "UTF-8", null)
        }
    }

    fun setAudioOnlyFastMode(enabled: Boolean) {
        audioOnlyFastWebMode = enabled
    }

    fun loadVideo(
        videoId: String,
        startAtMs: Long,
        @Suppress("UNUSED_PARAMETER") title: String,
        @Suppress("UNUSED_PARAMETER") artist: String,
        autoPlay: Boolean = true,
        audioOnlyFast: Boolean = false
    ) {
        val gen = loadGeneration.incrementAndGet()
        activeMode = true
        audioOnlyFastWebMode = audioOnlyFast
        userWantsPlayFlag = autoPlay
        activeVideoId = videoId
        initialStartMs = startAtMs.coerceAtLeast(0L)
        currentPosMs = initialStartMs
        hasActuallyStarted = false
        pendingSeekMs = if (startAtMs > 0L) startAtMs else -1L
        seekLockUntilMs = if (startAtMs > 0L) System.currentTimeMillis() + 2_400L else 0L
        isBufferingNow = autoPlay
        val startSec = (startAtMs / 1000.0).coerceAtLeast(0.0)
        mobileStartSec = startSec

        if (audioOnlyFast) {
            loadViaInstantIframePlayer(videoId, startAtMs, gen)
        } else {
            loadMobileWatchFallback(videoId, startAtMs)
        }
    }

    private fun loadViaInstantIframePlayer(videoId: String, startAtMs: Long, gen: Int) {
        val safeVid = videoId.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        val startSec = (startAtMs / 1000.0).coerceAtLeast(0.0)
        val wantPlay = userWantsPlayFlag
        val rate = currentRate
        val vol = currentVolume.coerceIn(0f, 1f)
        usingMobileFallback = false
        pendingIframeVideoId = safeVid
        pendingIframeStartSec = startSec
        pendingIframeAutoPlay = wantPlay

        mainHandler.post {
            if (loadGeneration.get() != gen || !activeMode) return@post
            val wv = ensureWebView()
            wv.keepAudioAliveInBackground = true
            wv.setBackgroundColor(android.graphics.Color.BLACK)
            if (wv.parent == null && (wv.width <= 0 || wv.height <= 0)) {
                runCatching {
                    val wSpec = View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY)
                    val hSpec = View.MeasureSpec.makeMeasureSpec(202, View.MeasureSpec.EXACTLY)
                    wv.measure(wSpec, hSpec)
                    wv.layout(0, 0, 360, 202)
                }
            }
            wv.onResume()
            wv.resumeTimers()

            if (iframePlayerReady && iframeShellLoaded) {
                // Sub-millisecond official YouTube IFrame API switch (<1ms JS dispatch, ZERO page reload!)
                pendingIframeVideoId = null
                wv.evaluateJavascript("if(typeof sonifyIframeLoad==='function'){sonifyIframeLoad('$safeVid',$startSec,${if (wantPlay) "true" else "false"},$rate,$vol);}", null)
            } else {
                if (!iframeShellLoaded) {
                    iframeShellLoaded = true
                    wv.loadDataWithBaseURL("https://www.youtube.com", buildInstantIframeShellHtml(), "text/html", "UTF-8", null)
                }
                // If IFrame shell doesn't become ready within 1.8s, fall back cleanly to m.youtube.com!
                mainHandler.postDelayed({
                    if (activeMode && loadGeneration.get() == gen && !iframePlayerReady && !usingMobileFallback) {
                        iframeShellLoaded = false
                        loadMobileWatchFallback(safeVid, startAtMs)
                    }
                }, 1_800L)
            }
        }
    }

    private fun loadMobileWatchFallback(videoId: String, startAtMs: Long) {
        val gen = loadGeneration.get()
        usingMobileFallback = true
        iframePlayerReady = false
        iframeShellLoaded = false
        pendingIframeVideoId = null
        mobileStartSec = (startAtMs / 1000.0).coerceAtLeast(0.0)
        val safeVid = videoId.filter { it.isLetterOrDigit() || it == '_' || it == '-' }

        mainHandler.post {
            if (loadGeneration.get() != gen || !activeMode) return@post
            val wv = ensureWebView()
            wv.keepAudioAliveInBackground = true
            wv.setBackgroundColor(android.graphics.Color.BLACK)
            if (wv.parent == null && (wv.width <= 0 || wv.height <= 0)) {
                runCatching {
                    val wSpec = View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY)
                    val hSpec = View.MeasureSpec.makeMeasureSpec(202, View.MeasureSpec.EXACTLY)
                    wv.measure(wSpec, hSpec)
                    wv.layout(0, 0, 360, 202)
                }
            }
            wv.onResume()
            wv.resumeTimers()
            val tParam = if (mobileStartSec >= 2.0) "&t=${mobileStartSec.toInt()}s" else ""
            wv.loadUrl("https://m.youtube.com/watch?v=$safeVid$tParam")
            mainHandler.postDelayed({
                if (activeMode && usingMobileFallback && loadGeneration.get() == gen) {
                    injectMobileCleanChromeCss()
                    injectMobileVideoBridgeJs()
                }
            }, 1_100L)
            mainHandler.postDelayed({
                if (activeMode && usingMobileFallback && loadGeneration.get() == gen && !hasActuallyStarted) {
                    injectMobileVideoBridgeJs()
                }
            }, 2_400L)
        }
    }

    private fun injectMobileAdShieldJs() {
        val shield = """
            (function() {
              if (window.__sonifyAdShieldInstalled) return;
              window.__sonifyAdShieldInstalled = true;
              function stripAdKeys(obj) {
                if (!obj || typeof obj !== 'object') return obj;
                try {
                  delete obj.adPlacements;
                  delete obj.playerAds;
                  delete obj.adSlots;
                  delete obj.adBreakHeartbeatParams;
                  if (obj.playerResponse && typeof obj.playerResponse === 'object') {
                    delete obj.playerResponse.adPlacements;
                    delete obj.playerResponse.playerAds;
                    delete obj.playerResponse.adSlots;
                  }
                } catch(e) {}
                return obj;
              }
              try {
                if (window.ytInitialPlayerResponse) stripAdKeys(window.ytInitialPlayerResponse);
              } catch(e) {}
              try {
                var origFetch = window.fetch;
                if (origFetch) {
                  window.fetch = function(input, init) {
                    var u = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
                    if (u && (u.indexOf('/ad_break') !== -1 || u.indexOf('/pagead/') !== -1 || u.indexOf('doubleclick.net') !== -1 || u.indexOf('get_midroll_info') !== -1)) {
                      return Promise.resolve(new Response('{}', { status: 200, headers: { 'Content-Type': 'application/json' } }));
                    }
                    return origFetch.apply(this, arguments).then(function(resp) {
                      if (u && (u.indexOf('/youtubei/v1/player') !== -1 || u.indexOf('/youtubei/v1/next') !== -1)) {
                        try {
                          var cloned = resp.clone();
                          return cloned.text().then(function(txt) {
                            try {
                              var j = JSON.parse(txt);
                              stripAdKeys(j);
                              return new Response(JSON.stringify(j), { status: resp.status, statusText: resp.statusText, headers: resp.headers });
                            } catch(e2) { return resp; }
                          });
                        } catch(e1) { return resp; }
                      }
                      return resp;
                    });
                  };
                }
              } catch(e) {}
            })();
        """.trimIndent()
        evalJs(shield)
    }

    private fun injectMobileCleanChromeCss() {
        evalJs(YouTubeChromeShield.buildCleanChromeCssAndObserverJs(objectFitCover))
    }

    private fun injectMobileVideoBridgeJs() {
        val startSec = mobileStartSec
        val rate = currentRate
        val vol = currentVolume.coerceIn(0f, 1f)
        val gen = loadGeneration.get()
        val script = """
            (function() {
              try {
                Object.defineProperty(document, 'hidden', { configurable: true, get: function() { return false; } });
                Object.defineProperty(document, 'webkitHidden', { configurable: true, get: function() { return false; } });
                Object.defineProperty(document, 'visibilityState', { configurable: true, get: function() { return 'visible'; } });
                document.hasFocus = function() { return true; };
                document.addEventListener('visibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
              } catch(e) {}

              window.__sonifyGen = $gen;
              window.userWantsPlay = ${if (userWantsPlayFlag) "true" else "false"};
              window.__sonifyStartSec = $startSec;
              window.__sonifyAppliedStart = false;
              window.__sonifyRate = $rate;
              window.__sonifyVol = $vol;
              window.__sonifyEndedFired = false;
              window.__sonifyLastW = 0;
              window.__sonifyLastH = 0;
              window.__sonifyLastPos = -1;
              window.__sonifyLastTickSig = '';
              window.__sonifyLastClickTry = 0;
              window.__sonifyKickUnmuteAt = 0;

              function getVid() { return document.querySelector('video'); }

              function dismissOverlaysAndKickstart() {
                var now = Date.now();
                if (now - (window.__sonifyLastClickTry || 0) < 750) return;
                window.__sonifyLastClickTry = now;
                try {
                  var mp = document.getElementById('movie_player');
                  if (mp) {
                    try { if (typeof mp.unMute === 'function') mp.unMute(); } catch(e){}
                    try { if (typeof mp.setVolume === 'function') mp.setVolume(Math.round((window.__sonifyVol || 1) * 100)); } catch(e){}
                    try { if (typeof mp.playVideo === 'function') mp.playVideo(); } catch(e){}
                  }
                  var playBtns = document.querySelectorAll(
                    '.ytp-large-play-button, button.ytp-large-play-button, .player-control-play-pause-icon, ' +
                    'button[aria-label="Play"], button[aria-label="Play video"], button[aria-label*="הפעל"], ' +
                    '.ytp-unmute, button.ytp-unmute, .ytm-autonav-cancel-button'
                  );
                  for (var i = 0; i < playBtns.length; i++) {
                    var b = playBtns[i];
                    if (b && b.offsetParent !== null) { try { b.click(); } catch(e){} }
                  }
                } catch(e){}
              }

              function forceUnmuteAndPlay(v) {
                if (!v) {
                  dismissOverlaysAndKickstart();
                  return;
                }
                try {
                  v.playbackRate = window.__sonifyRate;
                  var wantAudible = (window.__sonifyVol > 0.01);
                  if (wantAudible && Date.now() >= (window.__sonifyKickUnmuteAt || 0)) {
                    v.muted = false;
                    v.removeAttribute('muted');
                    v.volume = window.__sonifyVol;
                  }
                  var unmuteBtn = document.querySelector('.ytp-unmute, .ytp-mute-button[aria-label*="Unmute"], .ytp-mute-button[title*="Unmute"]');
                  if (unmuteBtn && v.muted && wantAudible) { try { unmuteBtn.click(); } catch(e){} }
                  if (v.paused && !v.ended) {
                    dismissOverlaysAndKickstart();
                    var p = v.play();
                    if (p && p.catch) {
                      p.catch(function() {
                        try {
                          v.muted = true;
                          window.__sonifyKickUnmuteAt = Date.now() + 140;
                          var p2 = v.play();
                          if (p2 && p2.then) {
                            p2.then(function() {
                              setTimeout(function() {
                                try {
                                  if (window.userWantsPlay && window.__sonifyVol > 0.01) {
                                    v.muted = false;
                                    v.removeAttribute('muted');
                                    v.volume = window.__sonifyVol;
                                  }
                                } catch(e2){}
                              }, 150);
                            }).catch(function(){});
                          }
                        } catch(e1){}
                      });
                    }
                  }
                } catch(e){}
              }

              window.sonifyPlay = function() {
                window.userWantsPlay = true;
                forceUnmuteAndPlay(getVid());
              };
              window.sonifyPause = function() {
                window.userWantsPlay = false;
                var v = getVid();
                if (v) { try { v.pause(); } catch(e){} }
              };
              window.sonifySeek = function(sec) {
                var v = getVid();
                if (v) {
                  try {
                    var d = (isFinite(v.duration) && v.duration > 2) ? v.duration : 0;
                    v.currentTime = (d > 2 && sec >= d - 0.8) ? Math.max(0, d - 1.0) : Math.max(0, sec);
                  } catch(e){}
                }
              };
              window.sonifySetRate = function(r) {
                window.__sonifyRate = r;
                var v = getVid();
                if (v) { try { v.playbackRate = r; } catch(e){} }
              };
              window.sonifySetVol = function(vol) {
                window.__sonifyVol = vol;
                var v = getVid();
                if (v) { try { v.volume = vol; v.muted = (vol <= 0.001); } catch(e){} }
              };

              function detectAndNukeAd(v) {
                try {
                  var skipBtns = document.querySelectorAll('.ytp-ad-skip-button, .ytp-skip-ad-button, .ytp-ad-skip-button-modern, .ytp-ad-skip-button-slot button, button[class*="skip-ad"]');
                  for (var i = 0; i < skipBtns.length; i++) { try { skipBtns[i].click(); } catch(e){} }
                  var isAd = !!document.querySelector('.ad-showing, .ad-interrupting, .ytp-ad-player-overlay, .ytp-ad-preview-container, .ytp-ad-survey, .ytp-ad-module .ytp-ad-text');
                  if (!isAd && v && v.src && (v.src.indexOf('adformat=') !== -1 || v.src.indexOf('oad=') !== -1)) isAd = true;
                  if (isAd && v) {
                    window.__sonifyWasInAd = true;
                    v.muted = true;
                    v.volume = 0;
                    try { v.playbackRate = 16; } catch(e){}
                    if (isFinite(v.duration) && v.duration > 0 && v.currentTime < v.duration - 0.15) {
                      v.currentTime = v.duration;
                    }
                    return true;
                  }
                  if (window.__sonifyWasInAd && v) {
                    window.__sonifyWasInAd = false;
                    try { v.playbackRate = window.__sonifyRate; } catch(e){}
                    if (window.userWantsPlay && window.__sonifyVol > 0.01) {
                      v.muted = false;
                      v.volume = window.__sonifyVol;
                    }
                  }
                } catch(e){}
                return false;
              }
              try {
                if (window.__sonifyAdObs) window.__sonifyAdObs.disconnect();
                window.__sonifyAdObs = new MutationObserver(function() { detectAndNukeAd(getVid()); });
                if (document.body) window.__sonifyAdObs.observe(document.body, { attributes: true, childList: true, subtree: true, attributeFilter: ['class'] });
              } catch(e){}

              if (window.__sonifyMobileTimer) clearInterval(window.__sonifyMobileTimer);
              window.__sonifyMobileTimer = setInterval(function() {
                try {
                  var v = getVid();
                  if (!v) {
                    if (window.userWantsPlay) dismissOverlaysAndKickstart();
                    return;
                  }
                  v.controls = false;
                  if (v.videoWidth > 0 && v.videoHeight > 0 && (v.videoWidth !== window.__sonifyLastW || v.videoHeight !== window.__sonifyLastH)) {
                    window.__sonifyLastW = v.videoWidth;
                    window.__sonifyLastH = v.videoHeight;
                    SonifyBridge.onVideoSize(v.videoWidth, v.videoHeight);
                  }
                  if (detectAndNukeAd(v)) return;
                  if (!window.__sonifyAppliedStart && window.__sonifyStartSec > 1 && v.readyState >= 1) {
                    window.__sonifyAppliedStart = true;
                    v.currentTime = window.__sonifyStartSec;
                  }
                  if (window.userWantsPlay) {
                    if (v.muted && window.__sonifyVol > 0.01 && Date.now() >= (window.__sonifyKickUnmuteAt || 0)) {
                      v.muted = false;
                      v.removeAttribute('muted');
                      v.volume = window.__sonifyVol;
                    }
                    if (v.paused && !v.ended) {
                      forceUnmuteAndPlay(v);
                    }
                  } else if (!v.paused) {
                    try { v.pause(); } catch(e) {}
                  }
                  if (v.ended && !window.__sonifyEndedFired) {
                    window.__sonifyEndedFired = true;
                    SonifyBridge.onTrackEnded();
                  } else if (!v.ended) {
                    window.__sonifyEndedFired = false;
                  }
                  var pos = Math.floor((v.currentTime || 0) * 1000);
                  var dur = (isFinite(v.duration) && v.duration > 0) ? Math.floor(v.duration * 1000) : 0;
                  var audibleOk = (window.__sonifyVol <= 0.01) || !v.muted;
                  var advancing = (window.__sonifyLastPos >= 0 && pos > window.__sonifyLastPos);
                  window.__sonifyLastPos = pos;
                  var playing = !v.paused && !v.ended && v.readyState >= 2 && (advancing || pos > 60 || window.__sonifyStartSec > 0);
                  var buffering = window.userWantsPlay && !playing && !v.ended;
                  var sig = pos + '|' + dur + '|' + (playing ? 1 : 0) + '|' + (buffering ? 1 : 0);
                  if (playing || buffering || sig !== window.__sonifyLastTickSig) {
                    window.__sonifyLastTickSig = sig;
                    SonifyBridge.onTick(pos, dur, playing, buffering);
                  }
                } catch(e){}
              }, 200);
            })();
        """.trimIndent()
        evalJs(script)
    }

    private fun injectPlayerControllerJs() {
        evalJs("if(typeof ytPlayer!=='undefined'&&ytPlayer){try{ytPlayer.setPlaybackRate($currentRate);ytPlayer.setVolume(${(currentVolume * 100).toInt()});}catch(e){}}")
    }

    fun play() {
        if (!activeMode) return
        userWantsPlayFlag = true
        mainHandler.post {
            webView?.let { wv ->
                wv.keepAudioAliveInBackground = true
                runCatching {
                    wv.onResume()
                    wv.resumeTimers()
                }
            }
            evalJs("if(typeof sonifyPlay==='function'){sonifyPlay();}else if(typeof ytPlayer!=='undefined'&&ytPlayer&&ytPlayer.playVideo){try{ytPlayer.unMute();ytPlayer.playVideo();}catch(e){}}")
        }
    }

    fun pause() {
        userWantsPlayFlag = false
        isPlayingNow = false
        isBufferingNow = false
        evalJs(
            "window.userWantsPlay=false;" +
                "if(typeof sonifyPause==='function'){try{sonifyPause();}catch(e){}}" +
                "if(typeof ytPlayer!=='undefined'&&ytPlayer&&ytPlayer.pauseVideo){try{ytPlayer.pauseVideo();}catch(e){}}" +
                "var vids=document.querySelectorAll&&document.querySelectorAll('video');if(vids){for(var i=0;i<vids.length;i++){try{vids[i].pause();}catch(e){}}}"
        )
    }

    fun pauseForFastWebSwitch() {
        userWantsPlayFlag = false
        isPlayingNow = false
        evalJs(
            "window.userWantsPlay=false;" +
                "if(typeof sonifyPause==='function'){try{sonifyPause();}catch(e){}}" +
                "else if(typeof ytPlayer!=='undefined'&&ytPlayer&&ytPlayer.pauseVideo){try{ytPlayer.pauseVideo();}catch(e){}}"
        )
    }

    fun stopAndDeactivate() {
        if (!activeMode && webView == null) return
        val wasActive = activeMode
        val gen = loadGeneration.incrementAndGet()
        activeMode = false
        userWantsPlayFlag = false
        hasActuallyStarted = false
        isPlayingNow = false
        isBufferingNow = false
        usingMobileFallback = false
        pendingSeekMs = -1L
        seekLockUntilMs = 0L
        if (!wasActive) return
        mainHandler.post {
            if (loadGeneration.get() != gen) return@post
            webView?.let { wv ->
                wv.keepAudioAliveInBackground = false
                runCatching { wv.stopLoading() }
                evalJs(
                    "window.userWantsPlay=false;" +
                        "if(window.__sonifyMobileTimer){clearInterval(window.__sonifyMobileTimer);window.__sonifyMobileTimer=null;}" +
                        YouTubeChromeShield.buildCleanupShieldJs() +
                        "if(typeof sonifyPause==='function'){try{sonifyPause();}catch(e){}}" +
                        "if(typeof ytPlayer!=='undefined'&&ytPlayer){try{ytPlayer.mute();ytPlayer.pauseVideo();ytPlayer.stopVideo();}catch(e){}}" +
                        "var vids=document.querySelectorAll&&document.querySelectorAll('video');if(vids){for(var i=0;i<vids.length;i++){try{vids[i].muted=true;vids[i].pause();}catch(e){}}}"
                )
            }
        }
    }

    fun seekTo(ms: Long) {
        val dur = currentDurMs
        val safeMs = if (dur > 2_000L && ms >= dur - 800L) (dur - 1_000L).coerceAtLeast(0L) else ms.coerceAtLeast(0L)
        currentPosMs = safeMs
        initialStartMs = safeMs
        pendingSeekMs = safeMs
        seekLockUntilMs = System.currentTimeMillis() + 2_200L
        val sec = safeMs / 1000.0
        evalJs("if(typeof sonifySeek==='function'){sonifySeek($sec);}else if(typeof ytPlayer!=='undefined'&&ytPlayer&&ytPlayer.seekTo){ytPlayer.seekTo($sec,true);}")
    }

    fun setPlaybackRate(rate: Float) {
        currentRate = rate
        evalJs("if(typeof sonifySetRate==='function'){sonifySetRate($rate);}else if(typeof ytPlayer!=='undefined'&&ytPlayer&&ytPlayer.setPlaybackRate){ytPlayer.setPlaybackRate($rate);}")
    }

    fun setVolume(vol: Float) {
        currentVolume = vol.coerceIn(0f, 1f)
        val pct = (currentVolume * 100).toInt()
        evalJs("if(typeof sonifySetVol==='function'){sonifySetVol($currentVolume);}else if(typeof ytPlayer!=='undefined'&&ytPlayer&&ytPlayer.setVolume){ytPlayer.setVolume($pct);}")
    }

    private fun evalJs(script: String) {
        mainHandler.post { runCatching { webView?.evaluateJavascript(script, null) } }
    }

    private inner class JsBridge {
        @JavascriptInterface
        fun onPlayerReady() {
            iframePlayerReady = true
            val pVid = pendingIframeVideoId
            if (activeMode && !usingMobileFallback && !pVid.isNullOrBlank()) {
                val pSec = pendingIframeStartSec
                val pAuto = pendingIframeAutoPlay
                pendingIframeVideoId = null
                evalJs("if(typeof sonifyIframeLoad==='function'){sonifyIframeLoad('$pVid',$pSec,${if (pAuto) "true" else "false"},$currentRate,${currentVolume.coerceIn(0f, 1f)});}")
            }
        }

        @JavascriptInterface
        fun onVideoSize(w: Int, h: Int) {
            if (!activeMode || w <= 0 || h <= 0) return
            mainHandler.post { onVideoSizeChanged?.invoke(w, h) }
        }

        @JavascriptInterface
        fun onPlayerError(@Suppress("UNUSED_PARAMETER") errCode: Int) {
            if (!activeMode) return
            val vid = activeVideoId
            val pos = currentPosMs
            if (vid.isNotBlank() && !usingMobileFallback) {
                // Major-label songs with embed blocked (101/150) immediately fall back to m.youtube.com!
                loadMobileWatchFallback(vid, pos)
            }
        }

        @JavascriptInterface
        fun onTick(pos: Long, dur: Long, playing: Boolean, buffering: Boolean) {
            if (!activeMode) return
            if (playing && !buffering) {
                hasActuallyStarted = true
            }
            val now = System.currentTimeMillis()
            val reportedPos = when {
                !hasActuallyStarted -> initialStartMs
                pendingSeekMs >= 0L && now < seekLockUntilMs -> {
                    if (abs(pos - pendingSeekMs) <= 2_200L) {
                        pendingSeekMs = -1L
                        pos
                    } else {
                        pendingSeekMs
                    }
                }
                buffering -> currentPosMs
                else -> {
                    pendingSeekMs = -1L
                    pos
                }
            }
            currentPosMs = reportedPos
            if (dur > 0L) currentDurMs = dur
            isPlayingNow = playing
            isBufferingNow = buffering
            mainHandler.post { onStateChanged?.invoke(reportedPos, currentDurMs, playing, buffering) }
        }

        @JavascriptInterface
        fun onTrackEnded() {
            if (!activeMode) return
            mainHandler.post { onEnded?.invoke() }
        }
    }

    fun release() {
        stopAndDeactivate()
        iframePlayerReady = false
        usingMobileFallback = false
        mainHandler.post {
            runCatching {
                webView?.loadUrl("about:blank")
                (webView?.parent as? ViewGroup)?.removeView(webView)
                webView?.destroy()
                webView = null
            }
        }
    }
}

class AudioEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    val webEngine = WebYouTubeEngine(context)
    val dspProcessor = SonifyRealTimeDspProcessor()
    val adaptiveAudio = AdaptiveAudioOutputEngine(context, dspProcessor)
    val adaptiveAudioState: StateFlow<AdaptiveAudioState> = adaptiveAudio.state

    @Volatile private var currentSettings: AppSettings = AppSettings()
    @Volatile private var sleepEndOfTrack: Boolean = false
    @Volatile private var isMuted: Boolean = false
    @Volatile private var isDuckingForDj: Boolean = false
    @Volatile private var sleepFadeMultiplier: Float = 1f
    @Volatile private var crossfadeMultiplier: Float = 1f
    @Volatile private var pauseFadeMultiplier: Float = 1f
    @Volatile private var isFadingOutToPause: Boolean = false
    @Volatile private var crossfadeTriggeredForMediaId: String = ""
    @Volatile private var lastSessionStatePushMs: Long = 0L
    @Volatile private var lastMetaTrack: Track? = null
    @Volatile private var lastMetaBitmap: Bitmap? = null
    @Volatile private var lastKnownDurationMs: Long = 0L
    @Volatile private var lastWebPlaying: Boolean = false

    // Strict playback-start gate: lyrics & progress bar NEVER start counting before audio truly starts
    @Volatile private var hasAudioStartedForCurrentItem: Boolean = false
    @Volatile private var lastFrozenPosMs: Long = 0L

    @Volatile private var desiredPlayState: Boolean = false
    @Volatile private var desiredPlayGraceUntilMs: Long = 0L
    @Volatile private var userPausedAtMs: Long = 0L
    @Volatile private var currentTrackIsPodcastOrBook: Boolean = false
    @Volatile private var isInternalResetting: Boolean = false
    @Volatile private var lastMediaToggleEventMs: Long = 0L

    @Volatile private var pendingExoSeekMs: Long = -1L
    @Volatile private var exoSeekOriginPosMs: Long = -1L
    @Volatile private var exoSeekLockUntilMs: Long = 0L
    @Volatile private var activeExpectedMediaId: String = ""

    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    @Volatile private var ttsInitializing = false
    @Volatile private var pendingTtsAnnouncement: Pair<String, Boolean>? = null
    private var mediaSession: MediaSession? = null
    private var webAudioFocusRequest: AudioFocusRequest? = null
    private val webAudioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (!webEngine.isActive()) return@OnAudioFocusChangeListener
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                mainHandler.post { setPlaying(false) }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                mainHandler.post {
                    if (webEngine.isPlaying()) webEngine.pause()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                mainHandler.post { webEngine.setVolume(0.25f) }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                mainHandler.post {
                    applyCompositeVolume()
                    if (desiredPlayState && webEngine.isActive()) webEngine.play()
                }
            }
        }
    }

    private fun requestWebAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = webAudioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        PlatformAudioAttributes.Builder()
                            .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                            .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAcceptsDelayedFocusGain(true)
                    .setOnAudioFocusChangeListener(webAudioFocusListener, mainHandler)
                    .build()
                    .also { webAudioFocusRequest = it }
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    webAudioFocusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                )
            }
        }
    }

    private fun abandonWebAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                webAudioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(webAudioFocusListener)
            }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var sleepTimerJob: Job? = null
    private var progressJob: Job? = null
    private var fadeInJob: Job? = null
    private var pauseFadeJob: Job? = null
    private var bgRecoveryJob: Job? = null
    private var prewarmDiskJob: Job? = null
    private var resumeWatchdogJob: Job? = null

    private val localMediaSourceFactory: DefaultMediaSourceFactory by lazy {
        DefaultMediaSourceFactory(DefaultDataSource.Factory(context.applicationContext))
    }
    @Volatile private var cachedRemoteFactoryKey: String = ""
    @Volatile private var cachedRemoteMediaSourceFactory: DefaultMediaSourceFactory? = null
    // Dedicated Fast-Fail HTTP/1.1 Audio Client:
    // Each 384KB/1.5MB burst gets an independent clean TCP socket (no HTTP/2 HoL blocking on 4G+)
    // and fails in 3.5-5s max instead of hanging 20s on a dead googlevideo edge node!
    private val audioStreamHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(16, 4, TimeUnit.MINUTES))
            .connectTimeout(8000, TimeUnit.MILLISECONDS)
            .readTimeout(16000, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
    private val podcastStreamHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
    private val videoHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(10, 5, TimeUnit.MINUTES))
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(11, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
    @Volatile private var cachedDirectAudioFactoryKey: String = ""
    @Volatile private var cachedDirectAudioMediaSourceFactory: DefaultMediaSourceFactory? = null
    @Volatile private var cachedDirectPodcastFactoryKey: String = ""
    @Volatile private var cachedDirectPodcastMediaSourceFactory: DefaultMediaSourceFactory? = null
    @Volatile private var cachedDirectVideoFactoryKey: String = ""
    @Volatile private var cachedDirectVideoMediaSourceFactory: DefaultMediaSourceFactory? = null
    @Volatile private var lastWasVideoMode: Boolean = false
    @Volatile private var lastDiskLimitMb: Int = -1
    @Volatile private var lastAttachedAudioSessionId: Int = -1

    var onProgressUpdate: ((pos: Long, dur: Long, playing: Boolean, buffering: Boolean) -> Unit)? = null
    var onPlayingStateChanged: ((playing: Boolean) -> Unit)? = null
    var onVideoSizeChanged: ((width: Int, height: Int) -> Unit)? = null
    var onFirstVideoFrameRendered: (() -> Unit)? = null
    var onTrackEnded: (() -> Unit)? = null
    var onSleepEndOfTrackTriggered: (() -> Unit)? = null
    var onPlaybackError: ((code: String) -> Unit)? = null
    var onMediaPlay: (() -> Unit)? = null
    var onMediaPause: (() -> Unit)? = null
    var onMediaPlayPause: (() -> Unit)? = null
    var onMediaNext: (() -> Unit)? = null
    var onMediaPrevious: (() -> Unit)? = null
    var onMediaSeekTo: ((Long) -> Unit)? = null

    val player: ExoPlayer = buildExoPlayer(readSavedBufferProfile())

    init {
        initLocks()
        initMediaSession()
        attachAudioEffects()

        webEngine.onVideoSizeChanged = { w, h ->
            if (webEngine.isActive()) onVideoSizeChanged?.invoke(w, h)
        }

        webEngine.onStateChanged = { pos, dur, playing, buffering ->
            if (webEngine.isActive()) {
                if (dur > 0L && dur != lastKnownDurationMs) {
                    lastKnownDurationMs = dur
                    lastMetaTrack?.let { pushMediaSessionMetadata(it, lastMetaBitmap, dur) }
                }
                val now = System.currentTimeMillis()
                val effectivePlaying = if (!playing && desiredPlayState && now < desiredPlayGraceUntilMs) true else playing
                if (playing && !buffering) {
                    desiredPlayGraceUntilMs = 0L
                    hasAudioStartedForCurrentItem = true
                    lastFrozenPosMs = pos
                }

                val changed = (effectivePlaying != lastWebPlaying)
                if (changed) {
                    lastWebPlaying = effectivePlaying
                    if (effectivePlaying) acquireLocksIfAllowed() else releaseLocks()
                    onPlayingStateChanged?.invoke(effectivePlaying)
                }
                val reportPos = if (!hasAudioStartedForCurrentItem || buffering) lastFrozenPosMs else pos
                updateMediaSessionPlayback(effectivePlaying, buffering, reportPos, force = changed)
                onProgressUpdate?.invoke(reportPos, dur, effectivePlaying, buffering)
            }
        }
        webEngine.onEnded = {
            if (webEngine.isActive()) {
                desiredPlayState = false
                desiredPlayGraceUntilMs = 0L
                if (sleepEndOfTrack) {
                    sleepEndOfTrack = false
                    webEngine.pause()
                    releaseLocks()
                    onPlayingStateChanged?.invoke(false)
                    onSleepEndOfTrackTriggered?.invoke()
                } else {
                    onTrackEnded?.invoke()
                }
            }
        }

        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                if (!webEngine.isActive()) {
                    onFirstVideoFrameRendered?.invoke()
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (webEngine.isActive()) return
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val effW = (videoSize.width * videoSize.pixelWidthHeightRatio).toInt().coerceAtLeast(1)
                    onVideoSizeChanged?.invoke(effW, videoSize.height)
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId > 0) {
                    lastAttachedAudioSessionId = audioSessionId
                    adaptiveAudio.attachToSession(audioSessionId, currentSettings)
                    SonifyHardwareDspExtraEngine.attachToSession(context, audioSessionId)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (webEngine.isActive()) return
                when (playbackState) {
                    Player.STATE_ENDED -> {
                        pendingExoSeekMs = -1L
                        desiredPlayState = false
                        desiredPlayGraceUntilMs = 0L
                        if (sleepEndOfTrack) {
                            sleepEndOfTrack = false
                            player.playWhenReady = false
                            player.pause()
                            crossfadeMultiplier = 1f
                            applyCompositeVolume()
                            releaseLocks()
                            onPlayingStateChanged?.invoke(false)
                            onSleepEndOfTrackTriggered?.invoke()
                        } else {
                            onTrackEnded?.invoke()
                        }
                    }
                    Player.STATE_READY -> {
                        attachAudioEffects()
                        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                        if (dur > 0L && dur != lastKnownDurationMs) {
                            lastKnownDurationMs = dur
                            lastMetaTrack?.let { pushMediaSessionMetadata(it, lastMetaBitmap, dur) }
                        }
                        val curMid = player.currentMediaItem?.mediaId.orEmpty()
                        if (player.isPlaying && (activeExpectedMediaId.isBlank() || curMid == activeExpectedMediaId)) {
                            hasAudioStartedForCurrentItem = true
                            lastFrozenPosMs = player.currentPosition.coerceAtLeast(0L)
                            resumeWatchdogJob?.cancel()
                            if (curMid.isNotBlank()) PlaybackDiskManager.markTrackWarmedInMem(curMid)
                        }
                        val realPlaying = player.isPlaying && !isFadingOutToPause
                        val waitingPlay = !realPlaying && player.playWhenReady && !isFadingOutToPause
                        updateMediaSessionPlayback(realPlaying, waitingPlay, lastFrozenPosMs, force = true)
                    }
                    else -> {}
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (webEngine.isActive() || isInternalResetting) return
                val now = System.currentTimeMillis()
                // Guard against OEM / Bluetooth / AudioFocus glitches that unexpectedly restart playback right after user pressed Pause!
                if (isPlaying && !desiredPlayState && !isFadingOutToPause && userPausedAtMs > 0L) {
                    runCatching {
                        player.playWhenReady = false
                        player.pause()
                    }
                    updateMediaSessionPlayback(false, false, lastFrozenPosMs, force = true)
                    onPlayingStateChanged?.invoke(false)
                    return
                }
                val curMid = player.currentMediaItem?.mediaId.orEmpty()
                if (isPlaying && (activeExpectedMediaId.isBlank() || curMid == activeExpectedMediaId)) {
                    hasAudioStartedForCurrentItem = true
                    lastFrozenPosMs = player.currentPosition.coerceAtLeast(0L)
                    desiredPlayGraceUntilMs = 0L
                    resumeWatchdogJob?.cancel()
                    if (curMid.isNotBlank()) PlaybackDiskManager.markTrackWarmedInMem(curMid)
                    acquireLocksIfAllowed()
                    runCatching { mediaSession?.isActive = true }
                } else if (!player.playWhenReady && !isInternalResetting) {
                    desiredPlayState = false
                    desiredPlayGraceUntilMs = 0L
                    releaseLocks()
                } else if (now < desiredPlayGraceUntilMs) {
                    return
                }
                val effectivePlaying = isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
                updateMediaSessionPlayback(
                    effectivePlaying,
                    player.playbackState == Player.STATE_BUFFERING,
                    if (hasAudioStartedForCurrentItem) player.currentPosition.coerceAtLeast(0L) else lastFrozenPosMs,
                    force = true
                )
                onPlayingStateChanged?.invoke(effectivePlaying)
            }

            override fun onPlayerError(error: PlaybackException) {
                if (webEngine.isActive()) return
                pendingExoSeekMs = -1L
                desiredPlayGraceUntilMs = 0L
                desiredPlayState = false
                resumeWatchdogJob?.cancel()
                onPlaybackError?.invoke(error.errorCodeName)
            }
        })

        startProgressTicker()
    }

    /**
     * Immediately halts BOTH ExoPlayer and WebYouTubeEngine (zero lingering audio leak when exiting samples or switching modes).
     */
    fun stopImmediately() {
        prewarmDiskJob?.cancel()
        prewarmDiskJob = null
        resumeWatchdogJob?.cancel()
        resumeWatchdogJob = null
        fadeInJob?.cancel()
        pauseFadeJob?.cancel()
        pauseFadeJob = null
        isFadingOutToPause = false
        pauseFadeMultiplier = 1f
        crossfadeMultiplier = 1f
        desiredPlayState = false
        userPausedAtMs = System.currentTimeMillis()
        desiredPlayGraceUntilMs = 0L
        lastWebPlaying = false
        if (webEngine.isActive()) {
            webEngine.stopAndDeactivate()
            abandonWebAudioFocus()
        }
        runCatching {
            player.playWhenReady = false
            player.pause()
            player.stop()
            player.clearMediaItems()
        }
        releaseLocks()
    }

    /**
     * Zero-teardown audio silence during cold Audio -> Audio track switches:
     * immediately mutes/pauses the old song WITHOUT destroying AudioTrack/decoder or releasing WifiLock!
     */
    fun pauseForTrackSwitch() {
        prewarmDiskJob?.cancel()
        prewarmDiskJob = null
        resumeWatchdogJob?.cancel()
        resumeWatchdogJob = null
        fadeInJob?.cancel()
        isInternalResetting = true
        try {
            runCatching {
                player.playWhenReady = false
                player.pause()
            }
        } finally {
            isInternalResetting = false
        }
    }

    /**
     * Immediately anchors MediaSession & internal playback state to the incoming track BEFORE
     * async stream resolution begins — eliminates stale previous-track timestamps (00:10 -> 00:00),
     * Play/Pause icon flicker on HyperIsland, and premature desiredPlayState resets on skip!
     */
    fun prepareForTrackSwitch(track: Track, startPositionMs: Long, autoPlay: Boolean) {
        activeExpectedMediaId = track.id
        currentTrackIsPodcastOrBook = track.isPodcastOrAudiobook
        hasAudioStartedForCurrentItem = false
        val cleanPos = startPositionMs.coerceAtLeast(0L)
        lastFrozenPosMs = cleanPos
        pendingExoSeekMs = if (cleanPos > 0L) cleanPos else -1L
        exoSeekOriginPosMs = -1L
        exoSeekLockUntilMs = if (cleanPos > 0L) System.currentTimeMillis() + 1_600L else 0L
        desiredPlayState = autoPlay
        userPausedAtMs = if (autoPlay) 0L else System.currentTimeMillis()
        desiredPlayGraceUntilMs = if (autoPlay) System.currentTimeMillis() + 5_000L else 0L
        crossfadeTriggeredForMediaId = ""
        updateMediaSessionMetadata(track)
        updateMediaSessionPlayback(isPlaying = autoPlay, isBuffering = autoPlay, posMs = cleanPos, force = true)
    }

    fun isPlaybackDesired(): Boolean = desiredPlayState

    fun hasFatalPlaybackErrorOrIdle(): Boolean {
        if (webEngine.isActive()) return false
        return player.playerError != null ||
            player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_IDLE
    }

    /**
     * Strictly true ONLY when audio frames are genuinely rendering & advancing (never true during
     * STATE_BUFFERING, audio-focus suppression, or grace windows). Used by Stall Watchdogs & MediaSession speed!
     */
    fun isActuallyPlaying(): Boolean {
        if (isFadingOutToPause) return false
        return if (webEngine.isActive()) {
            webEngine.isPlaying()
        } else {
            player.isPlaying && player.playbackState == Player.STATE_READY
        }
    }

    fun isCurrentlyPlaying(): Boolean {
        if (isFadingOutToPause) return false
        val now = System.currentTimeMillis()
        if (desiredPlayState && now < desiredPlayGraceUntilMs) return true
        return if (webEngine.isActive()) {
            webEngine.isPlaying()
        } else {
            player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
        }
    }

    /**
     * Returns the TRUE decoded duration reported by ExoPlayer/WebEngine ONLY after the expected
     * track is actually loaded & ready (returns 0L while still resolving or showing old track).
     */
    fun getExactDecodedDurationMs(expectedTrackId: String): Long {
        if (webEngine.isActive()) {
            return webEngine.currentDurationMs().takeIf { it > 15_000L } ?: 0L
        }
        val curMid = player.currentMediaItem?.mediaId.orEmpty()
        if (expectedTrackId.isNotBlank() && curMid != expectedTrackId) return 0L
        if (player.playbackState != Player.STATE_READY) return 0L
        val d = player.duration
        return if (d != C.TIME_UNSET && d > 15_000L) d else 0L
    }

    fun onAppBackgrounded() {
        val playing = isCurrentlyPlaying()
        if (webEngine.isActive()) {
            webEngine.ensureBackgroundAlive(resumePlaybackIfPlaying = playing)
        }
        if (playing) {
            desiredPlayState = true
            desiredPlayGraceUntilMs = System.currentTimeMillis() + 2_200L
            acquireLocksIfAllowed()
            scheduleBackgroundSurvivalCheck()
        }
        forceRefreshMediaSessionState(playingOverride = playing)
    }

    private fun scheduleBackgroundSurvivalCheck() {
        bgRecoveryJob?.cancel()
        bgRecoveryJob = scope.launch {
            delay(480L)
            if (!desiredPlayState) return@launch
            if (webEngine.isActive()) {
                webEngine.ensureBackgroundAlive(resumePlaybackIfPlaying = true)
            } else if (player.mediaItemCount > 0 && !player.isPlaying && player.playbackState != Player.STATE_ENDED) {
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                player.playWhenReady = true
                player.play()
            }
            forceRefreshMediaSessionState(playingOverride = true)
        }
    }

    fun onAppForegrounded() {
        bgRecoveryJob?.cancel()
        adaptiveAudio.refreshDetectedDeviceAndApply()
        if (webEngine.isActive()) {
            webEngine.ensureBackgroundAlive(resumePlaybackIfPlaying = false)
        }
        forceRefreshMediaSessionState(playingOverride = isCurrentlyPlaying())
    }

    fun refreshAdaptiveAudioOutput() {
        attachAudioEffects()
        adaptiveAudio.refreshDetectedDeviceAndApply()
        webEngine.updateWebDsp(currentSettings, adaptiveAudio.state.value.detectedType)
    }

    private fun readSavedBufferProfile(): AudioBufferProfile {
        val raw = context.applicationContext
            .getSharedPreferences("sonify_prefs", Context.MODE_PRIVATE)
            .getString("buffer_profile", AudioBufferProfile.HIGH_STABILITY.name)
        return runCatching { AudioBufferProfile.valueOf(raw ?: AudioBufferProfile.HIGH_STABILITY.name) }
            .getOrDefault(AudioBufferProfile.HIGH_STABILITY)
    }

    /**
     * Single zero-reflection DefaultLoadControl (100% R8-safe across all Media3 versions):
     * - Fast 850ms initial playback start (audio is only ~16KB -> instant start!)
     * - Generous 2,400ms rebuffer runway & 30s–90s buffer window so HD video clips stay butter-smooth!
     */
    private fun buildExoPlayer(profile: AudioBufferProfile): ExoPlayer {
        val minBuf = profile.minMs.coerceIn(18_000, 28_000)
        val minAllowedMaxBuf = minBuf + 16_000
        val maxBuf = profile.maxMs.coerceIn(minAllowedMaxBuf, maxOf(minAllowedMaxBuf, 60_000))
        val loadControl = DefaultLoadControl.Builder()
            .setAllocator(DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
            .setBufferDurationsMs(
                /* minBufferMs = */ minBuf,
                /* maxBufferMs = */ maxBuf,
                /* bufferForPlaybackMs = */ 450,
                /* bufferForPlaybackAfterRebufferMs = */ 1_800
            )
            .setBackBuffer(12_000, true)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val trackSelector = DefaultTrackSelector(
            context.applicationContext,
            AdaptiveTrackSelection.Factory(
                /* minDurationForQualityIncreaseMs = */ 20_000,
                /* maxDurationForQualityDecreaseMs = */ 15_000,
                /* minDurationToRetainAfterDiscardMs = */ 25_000,
                /* bandwidthFraction = */ 0.72f
            )
        )
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val renderersFactory = object : DefaultRenderersFactory(context.applicationContext) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(dspProcessor))
                    // Disable float PCM output to prevent raspy Bluetooth A2DP clipping with custom DSP
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }.setEnableDecoderFallback(true)
        return ExoPlayer.Builder(context.applicationContext, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

    private fun initMediaSession() {
        runCatching {
            val session = MediaSession(context.applicationContext, "SonifyMediaSession")
            session.setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    mainHandler.post {
                        runCatching { session.isActive = true }
                        onMediaPlay?.invoke() ?: setPlaying(true)
                    }
                }
                override fun onPause() {
                    mainHandler.post {
                        onMediaPause?.invoke() ?: setPlaying(false)
                    }
                }
                override fun onStop() {
                    mainHandler.post {
                        onMediaPause?.invoke() ?: setPlaying(false)
                    }
                }
                override fun onSkipToNext() { mainHandler.post { onMediaNext?.invoke() } }
                override fun onSkipToPrevious() { mainHandler.post { onMediaPrevious?.invoke() } }
                override fun onSeekTo(pos: Long) {
                    mainHandler.post {
                        onMediaSeekTo?.invoke(pos) ?: seekTo(pos)
                    }
                }
                override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
                    if (!mediaId.isNullOrBlank()) {
                        SonifyCarRuntimeBridge.handlePlayFromMediaId(context, mediaId)
                    }
                }
                override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                    SonifyCarRuntimeBridge.handlePlayFromSearch(context, query)
                }
                override fun onSkipToQueueItem(id: Long) {
                    SonifyCarRuntimeBridge.handleSkipToQueueItem(id)
                }
                override fun onCustomAction(action: String, extras: Bundle?) {
                    SonifyCarRuntimeBridge.handleCustomAction(context, action)
                }
                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    val keyEvent: KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    }
                    if (keyEvent != null) {
                        val isHandledCode = keyEvent.keyCode in setOf(
                            KeyEvent.KEYCODE_MEDIA_PLAY,
                            KeyEvent.KEYCODE_MEDIA_PAUSE,
                            KeyEvent.KEYCODE_MEDIA_STOP,
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                            KeyEvent.KEYCODE_HEADSETHOOK,
                            KeyEvent.KEYCODE_MEDIA_NEXT,
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS
                        )
                        if (isHandledCode) {
                            // Consume BOTH ACTION_DOWN & ACTION_UP so Android/OEM super.onMediaButtonEvent NEVER re-fires Play on ACTION_UP!
                            if (keyEvent.action == KeyEvent.ACTION_DOWN && keyEvent.repeatCount == 0) {
                                when (keyEvent.keyCode) {
                                    KeyEvent.KEYCODE_MEDIA_PLAY -> {
                                        mainHandler.post { onMediaPlay?.invoke() ?: setPlaying(true) }
                                    }
                                    KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> {
                                        mainHandler.post { onMediaPause?.invoke() ?: setPlaying(false) }
                                    }
                                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                                        val nowMs = SystemClock.elapsedRealtime()
                                        if (nowMs - lastMediaToggleEventMs >= 200L) {
                                            lastMediaToggleEventMs = nowMs
                                            mainHandler.post { onMediaPlayPause?.invoke() ?: togglePlayPause() }
                                        }
                                    }
                                    KeyEvent.KEYCODE_MEDIA_NEXT -> {
                                        mainHandler.post { onMediaNext?.invoke() }
                                    }
                                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                                        mainHandler.post { onMediaPrevious?.invoke() }
                                    }
                                }
                            }
                            return true
                        }
                    }
                    return super.onMediaButtonEvent(mediaButtonIntent)
                }
            })
            session.isActive = true
            mediaSession = session
            MediaPillBridge.mediaSessionToken = session.sessionToken
        }
    }

    fun getMediaSessionToken(): MediaSession.Token? = mediaSession?.sessionToken

    fun updateMediaSessionQueue(tracks: List<Track>, queueTitle: String = "Up Next") {
        val prefs = SonifyAndroidAutoStore.ensureLoaded(context)
        if (!prefs.showQueueInCar && !prefs.bluetoothAvrcpEnhanced) {
            runCatching { mediaSession?.setQueue(emptyList()) }
            return
        }
        runCatching {
            val items = tracks.take(40).mapIndexed { idx, t ->
                val descBuilder = MediaDescription.Builder()
                    .setMediaId(t.id)
                    .setTitle(t.title)
                    .setSubtitle(t.artist)
                if (t.artworkUrl.startsWith("http")) {
                    descBuilder.setIconUri(Uri.parse(t.artworkUrl))
                }
                MediaSession.QueueItem(descBuilder.build(), idx.toLong())
            }
            mediaSession?.setQueueTitle(queueTitle)
            mediaSession?.setQueue(items)
        }
    }

    private val mediaArtCache = LruCache<String, Bitmap>(20)

    private val fallbackMediaArtBitmap: Bitmap by lazy {
        val sz = 160
        val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF181B24.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(0f, 0f, sz.toFloat(), sz.toFloat()), 22f, 22f, bgPaint)
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x33FFFFFF
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(RectF(2f, 2f, sz - 2f, sz - 2f), 20f, 20f, ringPaint)
        val fg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xDDF0F4FF.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawCircle(sz * 0.42f, sz * 0.65f, sz * 0.11f, fg)
        canvas.drawRoundRect(RectF(sz * 0.49f, sz * 0.27f, sz * 0.56f, sz * 0.66f), 4f, 4f, fg)
        canvas.drawRoundRect(RectF(sz * 0.49f, sz * 0.27f, sz * 0.69f, sz * 0.35f), 4f, 4f, fg)
        bmp
    }

    fun getCachedMediaArtwork(url: String, trackId: String = ""): Bitmap? {
        if (url.isNotBlank()) {
            mediaArtCache.get(url)?.takeIf { !it.isRecycled }?.let { return it }
        }
        return WidgetActionBridge.getCachedArtworkBitmap(context, url, trackId)?.also { bmp ->
            if (url.isNotBlank() && !bmp.isRecycled) mediaArtCache.put(url, bmp)
        }
    }

    fun updateMediaSessionMetadata(track: Track, artworkBitmap: Bitmap? = null) {
        currentTrackIsPodcastOrBook = track.isPodcastOrAudiobook
        lastMetaTrack = track
        val resolvedBmp = when {
            artworkBitmap != null && !artworkBitmap.isRecycled -> {
                if (track.artworkUrl.isNotBlank()) mediaArtCache.put(track.artworkUrl, artworkBitmap)
                artworkBitmap
            }
            else -> getCachedMediaArtwork(track.artworkUrl, track.id)
        }
        // NEVER leave lastMetaBitmap null on track switch: fallback placeholder prevents HyperIsland
        // from ever displaying the dynamic white Pause/Play app launcher icon as album artwork!
        lastMetaBitmap = resolvedBmp ?: fallbackMediaArtBitmap
        lastKnownDurationMs = track.durationMs.coerceAtLeast(0L)
        runCatching { mediaSession?.isActive = true }
        pushMediaSessionMetadata(track, lastMetaBitmap, lastKnownDurationMs)
    }

    fun updateMediaSessionArtwork(track: Track, bitmap: Bitmap) {
        if (bitmap.isRecycled) return
        if (track.artworkUrl.isNotBlank()) {
            mediaArtCache.put(track.artworkUrl, bitmap)
        }
        if (lastMetaTrack?.id != track.id) return
        lastMetaBitmap = bitmap
        val effectiveDur = if (lastKnownDurationMs > 0L) lastKnownDurationMs else track.durationMs.coerceAtLeast(0L)
        pushMediaSessionMetadata(track, bitmap, effectiveDur)
    }

    private fun pushMediaSessionMetadata(track: Track, artwork: Bitmap?, durationMs: Long) {
        runCatching {
            val safeArtwork = artwork?.takeIf { !it.isRecycled } ?: fallbackMediaArtBitmap
            val builder = PlatformMediaMetadata.Builder()
                .putString(PlatformMediaMetadata.METADATA_KEY_TITLE, track.title)
                .putString(PlatformMediaMetadata.METADATA_KEY_ARTIST, track.artist)
                .putString(PlatformMediaMetadata.METADATA_KEY_ALBUM, track.album.ifBlank { "OmniBeat" })
                .putLong(PlatformMediaMetadata.METADATA_KEY_DURATION, durationMs.coerceAtLeast(0L))
                .putBitmap(PlatformMediaMetadata.METADATA_KEY_ALBUM_ART, safeArtwork)
                .putBitmap(PlatformMediaMetadata.METADATA_KEY_ART, safeArtwork)
            if (track.artworkUrl.startsWith("http")) {
                builder.putString(PlatformMediaMetadata.METADATA_KEY_ALBUM_ART_URI, track.artworkUrl)
                builder.putString(PlatformMediaMetadata.METADATA_KEY_ART_URI, track.artworkUrl)
            }
            mediaSession?.setMetadata(builder.build())
        }
    }

    fun forceRefreshMediaSessionState(playingOverride: Boolean? = null) {
        val pos = if (webEngine.isActive()) webEngine.currentPositionMs() else if (hasAudioStartedForCurrentItem) player.currentPosition.coerceAtLeast(0L) else lastFrozenPosMs
        val playing = playingOverride ?: isCurrentlyPlaying()
        val buffering = if (webEngine.isActive()) false else (!playing && player.playbackState == Player.STATE_BUFFERING)
        runCatching { mediaSession?.isActive = true }
        updateMediaSessionPlayback(playing, buffering, pos, force = true)
    }

    private fun updateMediaSessionPlayback(isPlaying: Boolean, isBuffering: Boolean, posMs: Long, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSessionStatePushMs < 900L && isPlaying) return
        lastSessionStatePushMs = now
        runCatching {
            if (isPlaying || lastMetaTrack != null) mediaSession?.isActive = true
            val actions = PlaybackState.ACTION_PLAY or
                PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_STOP or
                PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or
                PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_SEEK_TO or
                PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or
                PlaybackState.ACTION_PLAY_FROM_SEARCH or
                PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM
            val actuallyAdvancing = isPlaying && !isBuffering && isActuallyPlaying()
            // On Xiaomi HyperOS / Android 14+, STATE_BUFFERING renders Play (▶) instead of Pause (||),
            // causing constant icon flicker during skips & brief rebuffers. Reporting STATE_PLAYING with
            // speed = 0f keeps the Pause button rock-solid AND freezes the timer cleanly until audio starts!
            val keepPlayingVisual = isPlaying || (isBuffering && desiredPlayState)
            val stateCode = if (keepPlayingVisual) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
            val pbBuilder = PlaybackState.Builder()
                .setActions(actions)
                .setState(
                    stateCode,
                    posMs.coerceAtLeast(0L),
                    if (actuallyAdvancing) currentSettings.playbackSpeed else 0f,
                    SystemClock.elapsedRealtime()
                )
            val aaPrefs = SonifyAndroidAutoStore.ensureLoaded(context)
            if (aaPrefs.enableCustomActionsInPlayer && CompanionAppsBridge.isTrueAndroidAutoConnected(context)) {
                val liveSt = SonifyCarRuntimeBridge.getLiveViewModel()?.uiState?.value
                val isEn = liveSt?.strings?.isEn ?: false
                val isCurLiked = liveSt?.let { st -> lastMetaTrack?.id?.let { id -> st.likedTracks.any { it.id == id } } } == true
                val slots = listOf(aaPrefs.customActionSlot1, aaPrefs.customActionSlot2, aaPrefs.customActionSlot3)
                    .filter { it != CarCustomPlayerAction.NONE }
                    .distinct()
                slots.forEach { slot ->
                    val iconRes = when (slot) {
                        CarCustomPlayerAction.LIKE -> if (isCurLiked) android.R.drawable.btn_star_big_on else android.R.drawable.btn_star_big_off
                        CarCustomPlayerAction.SHUFFLE -> android.R.drawable.ic_menu_sort_by_size
                        CarCustomPlayerAction.REPEAT -> android.R.drawable.ic_menu_rotate
                        CarCustomPlayerAction.REWIND_15 -> android.R.drawable.ic_media_rew
                        CarCustomPlayerAction.FORWARD_30 -> android.R.drawable.ic_media_ff
                        CarCustomPlayerAction.START_RADIO -> android.R.drawable.ic_menu_compass
                        CarCustomPlayerAction.CYCLE_CAR_EQ -> android.R.drawable.ic_menu_preferences
                        CarCustomPlayerAction.NONE -> android.R.drawable.ic_media_play
                    }
                    pbBuilder.addCustomAction(
                        PlaybackState.CustomAction.Builder(slot.actionId, slot.label(isEn), iconRes).build()
                    )
                }
            }
            mediaSession?.setPlaybackState(pbBuilder.build())
        }
    }

    fun getCurrentBufferedPositionMs(): Long {
        if (webEngine.isActive()) return webEngine.currentPositionMs()
        return runCatching { player.bufferedPosition.coerceAtLeast(0L) }.getOrDefault(0L)
    }

    fun getBufferedAheadMs(): Long {
        if (webEngine.isActive()) return if (webEngine.isPlaying()) 8_000L else 0L
        return runCatching {
            (player.bufferedPosition - player.currentPosition).coerceAtLeast(0L)
        }.getOrDefault(0L)
    }

    fun isComfortablyBuffered(): Boolean {
        if (webEngine.isActive()) return true
        return player.isPlaying &&
            player.playbackState == Player.STATE_READY &&
            (player.bufferedPosition - player.currentPosition) >= 5_000L
    }

    private fun applyCompositeVolume() {
        // Gentle headroom ceiling prevents raspy clipping when EQ / AI Sound Mastering boosts loud tracks
        val dspHeadroom = if (currentSettings.eqEnabled || currentSettings.adaptiveAudioEnabled) 0.90f else 1.0f
        val baseTarget = when {
            isMuted -> 0f
            isDuckingForDj -> (0.24f * sleepFadeMultiplier * pauseFadeMultiplier).coerceIn(0.04f, 1f)
            else -> (sleepFadeMultiplier * crossfadeMultiplier * pauseFadeMultiplier).coerceIn(0f, 1f)
        }
        player.volume = (baseTarget * dspHeadroom).coerceIn(0f, 1f)
        webEngine.setVolume(baseTarget)
    }

    private fun startFadeInIfNeeded(fadeMs: Long) {
        fadeInJob?.cancel()
        if (fadeMs <= 0L) {
            crossfadeMultiplier = 1f
            applyCompositeVolume()
            return
        }
        fadeInJob = scope.launch {
            val steps = 16
            val stepDelay = (fadeMs / steps).coerceAtLeast(35L)
            for (i in 1..steps) {
                crossfadeMultiplier = (i.toFloat() / steps.toFloat()).coerceIn(0.08f, 1f)
                applyCompositeVolume()
                delay(stepDelay)
            }
            crossfadeMultiplier = 1f
            applyCompositeVolume()
        }
    }

    private fun effectiveCrossfadeSec(): Int {
        val s = currentSettings
        return when {
            s.crossfadeSeconds > 0 -> s.crossfadeSeconds.coerceIn(1, 12)
            s.automixEnabled -> 4
            else -> 0
        }
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            var lastEmittedPos = Long.MIN_VALUE
            var lastEmittedDur = Long.MIN_VALUE
            var lastEmittedPlaying = false
            var lastEmittedBuffering = false

            while (isActive) {
                var activeLoop = false
                if (!webEngine.isActive()) {
                    val pbState = player.playbackState
                    val rawPlaying = player.isPlaying && !isFadingOutToPause
                    val now = System.currentTimeMillis()
                    val inGraceWait = !rawPlaying && desiredPlayState && now < desiredPlayGraceUntilMs
                    val buffering = !isFadingOutToPause && player.playerError == null && (pbState == Player.STATE_BUFFERING ||
                        (player.playWhenReady && pbState == Player.STATE_IDLE && player.mediaItemCount > 0 && desiredPlayState) ||
                        inGraceWait)
                    val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                    val playing = if (isFadingOutToPause) false else if (inGraceWait) true else rawPlaying
                    activeLoop = rawPlaying || buffering || playing

                    val currentMid = player.currentMediaItem?.mediaId.orEmpty()
                    val isExpectedTrackLoaded = activeExpectedMediaId.isBlank() || currentMid == activeExpectedMediaId
                    if (rawPlaying && pbState == Player.STATE_READY && isExpectedTrackLoaded) {
                        hasAudioStartedForCurrentItem = true
                    }

                    val rawPos = player.currentPosition.coerceAtLeast(0L)
                    val pos = when {
                        !isExpectedTrackLoaded || !hasAudioStartedForCurrentItem -> lastFrozenPosMs
                        pendingExoSeekMs >= 0L && now < exoSeekLockUntilMs -> {
                            val arrivedAtTarget = abs(rawPos - pendingExoSeekMs) <= 450L &&
                                (exoSeekOriginPosMs < 0L || abs(pendingExoSeekMs - exoSeekOriginPosMs) <= 450L || abs(rawPos - exoSeekOriginPosMs) > 250L)
                            if (arrivedAtTarget) {
                                pendingExoSeekMs = -1L
                                exoSeekOriginPosMs = -1L
                                lastFrozenPosMs = rawPos
                                rawPos
                            } else {
                                pendingExoSeekMs
                            }
                        }
                        buffering || !rawPlaying -> lastFrozenPosMs
                        else -> {
                            pendingExoSeekMs = -1L
                            exoSeekOriginPosMs = -1L
                            lastFrozenPosMs = rawPos
                            rawPos
                        }
                    }

                    val cfSec = effectiveCrossfadeSec()
                    val mediaId = player.currentMediaItem?.mediaId.orEmpty()
                    if (rawPlaying && !buffering && pendingExoSeekMs < 0L && cfSec > 0 && dur > 30_000L && !sleepEndOfTrack) {
                        val remainingMs = dur - pos
                        val cfMs = cfSec * 1000L
                        if (remainingMs in 1L..cfMs) {
                            crossfadeMultiplier = (remainingMs.toFloat() / cfMs.toFloat()).coerceIn(0.06f, 1f)
                            applyCompositeVolume()
                            if (remainingMs <= 450L && mediaId.isNotBlank() && crossfadeTriggeredForMediaId != mediaId) {
                                crossfadeTriggeredForMediaId = mediaId
                                onTrackEnded?.invoke()
                            }
                        } else if (fadeInJob?.isActive != true && crossfadeMultiplier < 0.99f) {
                            crossfadeMultiplier = 1f
                            applyCompositeVolume()
                        }
                    }

                    val stateChanged = pos != lastEmittedPos ||
                        dur != lastEmittedDur ||
                        playing != lastEmittedPlaying ||
                        buffering != lastEmittedBuffering

                    if (activeLoop || stateChanged) {
                        lastEmittedPos = pos
                        lastEmittedDur = dur
                        lastEmittedPlaying = playing
                        lastEmittedBuffering = buffering
                        updateMediaSessionPlayback(playing, buffering, pos, force = false)
                        onProgressUpdate?.invoke(pos, dur, playing, buffering)
                    }
                }
                delay(if (activeLoop) LowEndDeviceTurboBooster.currentPolicy().progressTickIntervalMs else 450L)
            }
        }
    }

    private fun initLocks() {
        wakeLock = runCatching {
            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sonify::AudioWakeLock")
                ?.apply { setReferenceCounted(false) }
        }.getOrNull()
        wifiLock = runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            else @Suppress("DEPRECATION") WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wm?.createWifiLock(mode, "Sonify::AudioWifiLock")?.apply { setReferenceCounted(false) }
        }.getOrNull()
    }

    private fun acquireLocksIfAllowed() {
        if (!currentSettings.keepWakeLockAudio) return
        runCatching {
            if (wakeLock?.isHeld == false) wakeLock?.acquire(180L * 60L * 1000L)
            if (wifiLock?.isHeld == false) wifiLock?.acquire()
        }
    }

    fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
    }

    fun releaseSession() {
        bgRecoveryJob?.cancel()
        prewarmDiskJob?.cancel()
        prewarmDiskJob = null
        resumeWatchdogJob?.cancel()
        resumeWatchdogJob = null
        fadeInJob?.cancel()
        pauseFadeJob?.cancel()
        pauseFadeJob = null
        isFadingOutToPause = false
        sleepTimerJob?.cancel()
        progressJob?.cancel()
        releaseLocks()
        adaptiveAudio.release()
        SonifyHardwareDspExtraEngine.release()
        webEngine.release()
        runCatching { player.release() }
        runCatching { tts?.stop(); tts?.shutdown(); tts = null; ttsReady = false; ttsInitializing = false }
        MediaPillBridge.mediaSessionToken = null
        MediaPillBridge.stop(context)
        runCatching { mediaSession?.isActive = false; mediaSession?.release(); mediaSession = null }
    }

    private fun ensureTtsInitialized() {
        if (ttsReady || ttsInitializing) return
        ttsInitializing = true
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                ttsInitializing = false
                ttsReady = (status == TextToSpeech.SUCCESS)
                if (ttsReady) {
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            mainHandler.post {
                                isDuckingForDj = true
                                AmbientSoundscapeEngine.onDjDuckingChanged(true)
                                applyCompositeVolume()
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            mainHandler.post {
                                isDuckingForDj = false
                                AmbientSoundscapeEngine.onDjDuckingChanged(false)
                                applyCompositeVolume()
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            mainHandler.post {
                                isDuckingForDj = false
                                AmbientSoundscapeEngine.onDjDuckingChanged(false)
                                applyCompositeVolume()
                            }
                        }
                    })
                    val pending = pendingTtsAnnouncement
                    pendingTtsAnnouncement = null
                    if (pending != null) {
                        speakDjAnnouncement(pending.first, pending.second, forceAllow = true)
                    }
                }
            }
        }.onFailure {
            ttsInitializing = false
        }
    }

    fun attachWebView(container: FrameLayout) = webEngine.attachTo(container)

    fun getCapturedStreams(videoId: String): List<CapturedMediaStream> = webEngine.getCapturedStreams(videoId)

    fun prewarmNextTrackDiskCache(track: Track, resolved: ResolvedStreams) {
        if (resolved.isOffline || track.source != StreamSource.YOUTUBE) return
        prewarmDiskJob?.cancel()
        prewarmDiskJob = scope.launch(Dispatchers.IO) {
            PlaybackDiskManager.prewarmTrackHeadOnDisk(
                context = context,
                trackId = track.id,
                audioUrl = resolved.audioUrl,
                userAgent = resolved.userAgent,
                cookie = resolved.cookie
            )
        }
    }

    private fun getOrCreateRemoteMediaSourceFactory(userAgent: String, cookie: String?): DefaultMediaSourceFactory {
        val key = "$userAgent|${cookie.orEmpty()}"
        val existing = cachedRemoteMediaSourceFactory
        if (existing != null && cachedRemoteFactoryKey == key) return existing
        val dsFactory = PlaybackDiskManager.buildCacheDataSourceFactory(context, userAgent, cookie)
        val created = DefaultMediaSourceFactory(dsFactory)
        cachedRemoteFactoryKey = key
        cachedRemoteMediaSourceFactory = created
        return created
    }

    /**
     * Direct RAM-streaming HTTP DataSource factory for Video Clips so multi-megabyte MP4 video frames
     * and clip audio NEVER contend on PlaybackDiskManager's SimpleCache disk locks!
     */
    private fun getOrCreateDirectAudioMediaSourceFactory(userAgent: String, cookie: String?): DefaultMediaSourceFactory {
        val key = "$userAgent|${cookie.orEmpty()}"
        val existing = cachedDirectAudioMediaSourceFactory
        if (existing != null && cachedDirectAudioFactoryKey == key) return existing
        val fastUpstream = YouTubeOkHttpVideoDataSource.Factory(
            httpClient = audioStreamHttpClient,
            userAgent = userAgent,
            cookie = cookie,
            firstChunkBytes = 524_288L,
            chunkSizeBytes = 1_572_864L,
            maxRetries = 2
        )
        // Fail immediately on HTTP 403/410 so PlaybackController switches to a healthy server in <200ms
        // instead of stalling 10+ seconds retrying a PO-token-blocked chunk!
        val fastFailPolicy = object : DefaultLoadErrorHandlingPolicy(3) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val msg = loadErrorInfo.exception.message.orEmpty()
                if (msg.contains("HTTP 403") || msg.contains("HTTP 404") || msg.contains("HTTP 410") || msg.contains("Invalid stream")) {
                    return C.TIME_UNSET
                }
                return super.getRetryDelayMsFor(loadErrorInfo)
            }
        }
        // Wrap fast chunked upstream inside SimpleCache so prewarmed micro-heads play in ~1ms from local disk
        // with ZERO duplicate network downloads!
        val cachedFactory = PlaybackDiskManager.wrapWithDiskCache(context, fastUpstream)
        val created = DefaultMediaSourceFactory(cachedFactory)
            .setLoadErrorHandlingPolicy(fastFailPolicy)
        cachedDirectAudioFactoryKey = key
        cachedDirectAudioMediaSourceFactory = created
        return created
    }

    private fun getOrCreateDirectPodcastMediaSourceFactory(userAgent: String, cookie: String?): DefaultMediaSourceFactory {
        val key = "$userAgent|${cookie.orEmpty()}"
        val existing = cachedDirectPodcastMediaSourceFactory
        if (existing != null && cachedDirectPodcastFactoryKey == key) return existing
        val extractors = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
        val created = DefaultMediaSourceFactory(
            DirectPodcastOkHttpDataSource.Factory(
                httpClient = podcastStreamHttpClient,
                userAgent = userAgent,
                cookie = cookie
            ),
            extractors
        ).setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(3))
        cachedDirectPodcastFactoryKey = key
        cachedDirectPodcastMediaSourceFactory = created
        return created
    }

    private fun getOrCreateDirectVideoMediaSourceFactory(userAgent: String, cookie: String?): DefaultMediaSourceFactory {
        val key = "$userAgent|${cookie.orEmpty()}"
        val existing = cachedDirectVideoMediaSourceFactory
        if (existing != null && cachedDirectVideoFactoryKey == key) return existing
        val created = DefaultMediaSourceFactory(
            YouTubeOkHttpVideoDataSource.Factory(
                httpClient = videoHttpClient,
                userAgent = userAgent,
                cookie = cookie,
                firstChunkBytes = 524_288L,
                chunkSizeBytes = 1_572_864L,
                maxRetries = 2
            )
        ).setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(3))
        cachedDirectVideoFactoryKey = key
        cachedDirectVideoMediaSourceFactory = created
        return created
    }

    private fun applyVideoTrackConstraints(videoMode: Boolean, maxVideoHeight: Int) {
        runCatching {
            val builder = player.trackSelectionParameters.buildUpon()
            if (videoMode) {
                val safeH = maxVideoHeight.coerceIn(360, 720)
                val safeW = when {
                    safeH <= 360 -> 640
                    safeH <= 480 -> 854
                    else -> 1280
                }
                val powerPrefs = SonifyPowerPrefsStore.ensureLoaded(context)
                builder
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                    .setMaxVideoSize(safeW, safeH)
                if (powerPrefs.preferHardwareH264_30fps) {
                    builder
                        .setMaxVideoFrameRate(32)
                        .setPreferredVideoMimeType("video/avc")
                } else {
                    builder.setMaxVideoFrameRate(Int.MAX_VALUE)
                }
            } else {
                builder
                    .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                    .setMaxVideoFrameRate(Int.MAX_VALUE)
            }
            player.trackSelectionParameters = builder.build()
        }
    }

    fun playResolved(
        resolved: ResolvedStreams,
        track: Track,
        videoMode: Boolean = false,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true,
        maxVideoHeight: Int = 720
    ) {
        prewarmDiskJob?.cancel()
        prewarmDiskJob = null
        resumeWatchdogJob?.cancel()
        resumeWatchdogJob = null
        fadeInJob?.cancel()
        if (webEngine.isActive()) {
            webEngine.stopAndDeactivate()
            abandonWebAudioFocus()
        }
        // Cleanly reset decoder & A/V sync clock when transitioning between Audio-Only <-> Video Clip mode
        // (Audio -> Audio stays zero-teardown for instant track switching!)
        if (videoMode != lastWasVideoMode) {
            isInternalResetting = true
            try {
                runCatching {
                    player.playWhenReady = false
                    player.stop()
                    player.clearMediaItems()
                }
            } finally {
                isInternalResetting = false
            }
        }
        lastWasVideoMode = videoMode
        activeExpectedMediaId = track.id
        currentTrackIsPodcastOrBook = track.isPodcastOrAudiobook
        lastWebPlaying = false
        hasAudioStartedForCurrentItem = false
        lastFrozenPosMs = startPositionMs.coerceAtLeast(0L)
        desiredPlayState = autoPlay
        userPausedAtMs = if (autoPlay) 0L else System.currentTimeMillis()
        desiredPlayGraceUntilMs = if (autoPlay) System.currentTimeMillis() + 2_200L else 0L
        crossfadeTriggeredForMediaId = ""
        pendingExoSeekMs = if (startPositionMs > 0L) startPositionMs else -1L
        exoSeekOriginPosMs = -1L
        exoSeekLockUntilMs = if (startPositionMs > 0L) System.currentTimeMillis() + 1_400L else 0L
        updateMediaSessionMetadata(track)
        val isLocalUri = resolved.audioUrl.startsWith("file:") || resolved.audioUrl.startsWith("content:")
        val baseCacheKey = PlaybackDiskManager.cacheKeyFor(track.id, resolved.audioUrl)

        val meta = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .build()

        val finalSource = if (videoMode) {
            // Priority 1: Unified ABR HLS (.m3u8) plays 5s unthrottled segments with automatic 4G+/Wi-Fi
            // quality scaling & zero A/V drift!
            // Priority 2: Chunked 1.5MB range-burst MergingMediaSource bypasses YouTube progressive throttling!
            val directFactory = getOrCreateDirectVideoMediaSourceFactory(resolved.userAgent, resolved.cookie)
            val isHlsVideo = !resolved.videoUrl.isNullOrBlank() &&
                (resolved.videoUrl.contains(".m3u8", true) || resolved.videoUrl.contains("manifest/hls", true))
            if (isHlsVideo) {
                val hlsItem = MediaItem.Builder()
                    .setUri(resolved.videoUrl)
                    .setMediaId(track.id)
                    .setMediaMetadata(meta)
                    .build()
                directFactory.createMediaSource(hlsItem)
            } else if (!resolved.videoOnlyUrl.isNullOrBlank()) {
                val videoItem = MediaItem.Builder()
                    .setUri(resolved.videoOnlyUrl)
                    .build()
                val clipAudioItem = MediaItem.Builder()
                    .setUri(resolved.audioUrl)
                    .setMediaId(track.id)
                    .setMediaMetadata(meta)
                    .build()
                MergingMediaSource(
                    /* adjustPeriodTimeOffsets = */ true,
                    /* clipDurations = */ true,
                    directFactory.createMediaSource(videoItem),
                    directFactory.createMediaSource(clipAudioItem)
                )
            } else if (!resolved.videoUrl.isNullOrBlank()) {
                val muxedItem = MediaItem.Builder()
                    .setUri(resolved.videoUrl)
                    .setMediaId(track.id)
                    .setMediaMetadata(meta)
                    .build()
                directFactory.createMediaSource(muxedItem)
            } else {
                val clipAudioItem = MediaItem.Builder()
                    .setUri(resolved.audioUrl)
                    .setMediaId(track.id)
                    .setMediaMetadata(meta)
                    .build()
                directFactory.createMediaSource(clipAudioItem)
            }
        } else {
            if (!isLocalUri) {
                InnerTubeTurboStreamEngine.cancelAllBackgroundWork()
            }
            val isHighBitrateOrDirectExternal = !isLocalUri && !resolved.audioUrl.contains("googlevideo.com/videoplayback", ignoreCase = true) && (
                resolved.isLossless ||
                resolved.codecLabel.contains("FLAC", ignoreCase = true) ||
                resolved.codecLabel.contains("Lossless", ignoreCase = true) ||
                resolved.codecLabel.contains("Hi-Res", ignoreCase = true) ||
                resolved.codecLabel.contains("320kbps", ignoreCase = true) ||
                resolved.codecLabel.contains("Cobalt", ignoreCase = true) ||
                resolved.codecLabel.contains("Qobuz", ignoreCase = true) ||
                resolved.codecLabel.contains("Audius", ignoreCase = true) ||
                resolved.codecLabel.contains("Saavn", ignoreCase = true) ||
                resolved.audioUrl.contains("saavncdn.com", ignoreCase = true) ||
                resolved.audioUrl.contains("jiosaavn.com", ignoreCase = true) ||
                resolved.audioUrl.contains("audius.co", ignoreCase = true) ||
                resolved.audioUrl.contains("archive.org", ignoreCase = true) ||
                SonifyEducationalHub.isDirectEducationalTrack(track) ||
                resolved.codecLabel.contains("RSS", ignoreCase = true) ||
                resolved.codecLabel.contains("Archive", ignoreCase = true) ||
                resolved.codecLabel.contains("LibriVox", ignoreCase = true)
            )
            val isDirectPodcastAudio = isHighBitrateOrDirectExternal
            val isDirectFastAudio = !isLocalUri && !isDirectPodcastAudio && (
                (resolved.audioUrl.contains("googlevideo.com/videoplayback", ignoreCase = true) &&
                    !resolved.audioUrl.contains(".m3u8", ignoreCase = true)) ||
                resolved.audioUrl.contains("dzcdn.net", ignoreCase = true) ||
                resolved.audioUrl.contains("itunes.apple.com", ignoreCase = true) ||
                resolved.audioUrl.contains("mzstatic.com", ignoreCase = true) ||
                resolved.audioUrl.contains("piped", ignoreCase = true) ||
                resolved.codecLabel.contains("CDN", ignoreCase = true) ||
                resolved.codecLabel.contains("Piped", ignoreCase = true) ||
                resolved.codecLabel.contains("InnerTube", ignoreCase = true)
            )
            val mediaSourceFactory = when {
                isLocalUri -> localMediaSourceFactory
                isDirectPodcastAudio -> getOrCreateDirectPodcastMediaSourceFactory(resolved.userAgent, resolved.cookie)
                isDirectFastAudio -> getOrCreateDirectAudioMediaSourceFactory(resolved.userAgent, resolved.cookie)
                else -> getOrCreateRemoteMediaSourceFactory(resolved.userAgent, resolved.cookie)
            }
            val audioItemBuilder = MediaItem.Builder()
                .setUri(resolved.audioUrl)
                .setMediaId(track.id)
                .setMediaMetadata(meta)
            if (!isLocalUri && !isDirectPodcastAudio) audioItemBuilder.setCustomCacheKey(baseCacheKey)
            mediaSourceFactory.createMediaSource(audioItemBuilder.build())
        }

        applyVideoTrackConstraints(videoMode, maxVideoHeight)
        // Replace MediaSource atomically without tearing down AudioTrack/decoder (saves 100-350ms per switch!)
        player.setMediaSource(finalSource, /* startPositionMs = */ startPositionMs.coerceAtLeast(0L))
        pauseFadeJob?.cancel()
        pauseFadeJob = null
        isFadingOutToPause = false
        pauseFadeMultiplier = 1f
        applyAudioLabNow()
        val cfSec = effectiveCrossfadeSec()
        if (autoPlay && cfSec > 0 && startPositionMs == 0L && !track.isPodcastOrAudiobook) {
            startFadeInIfNeeded((cfSec * 450L).coerceAtMost(2500L))
        } else {
            crossfadeMultiplier = 1f
            applyCompositeVolume()
        }
        player.playWhenReady = autoPlay
        player.prepare()
        attachAudioEffects()
        updateMediaSessionPlayback(autoPlay, isBuffering = autoPlay && !isLocalUri, posMs = startPositionMs, force = true)
        if (autoPlay) acquireLocksIfAllowed()
    }

    fun seamlessSwitchVideoMode(resolved: ResolvedStreams, track: Track, toVideo: Boolean, startPositionMs: Long) {
        playResolved(resolved, track, videoMode = toVideo, startPositionMs = startPositionMs, autoPlay = true)
    }

    fun playViaWebEngine(videoId: String, startAtMs: Long, title: String, artist: String, objectFitCover: Boolean = false, autoPlay: Boolean = true, audioOnlyFast: Boolean = false) {
        prewarmDiskJob?.cancel()
        prewarmDiskJob = null
        resumeWatchdogJob?.cancel()
        resumeWatchdogJob = null
        bgRecoveryJob?.cancel()
        runCatching {
            player.playWhenReady = false
            player.pause()
            player.stop()
            player.clearMediaItems()
        }
        hasAudioStartedForCurrentItem = false
        lastFrozenPosMs = startAtMs.coerceAtLeast(0L)
        desiredPlayState = autoPlay
        userPausedAtMs = if (autoPlay) 0L else System.currentTimeMillis()
        desiredPlayGraceUntilMs = if (autoPlay) System.currentTimeMillis() + 3_200L else 0L
        lastWebPlaying = autoPlay
        crossfadeTriggeredForMediaId = ""
        pendingExoSeekMs = -1L
        crossfadeMultiplier = 1f
        webEngine.setVideoObjectFitCover(objectFitCover)
        webEngine.setPlaybackRate(currentSettings.playbackSpeed)
        applyCompositeVolume()
        if (autoPlay) requestWebAudioFocus() else abandonWebAudioFocus()
        updateMediaSessionPlayback(isPlaying = autoPlay, isBuffering = autoPlay, posMs = startAtMs, force = true)
        webEngine.loadVideo(videoId, startAtMs, title, artist, autoPlay = autoPlay, audioOnlyFast = audioOnlyFast)
        if (autoPlay) acquireLocksIfAllowed() else releaseLocks()
    }

    fun setMuted(muted: Boolean) {
        isMuted = muted
        applyCompositeVolume()
    }

    fun togglePlayPause(onNeedRetry: () -> Unit = {}) {
        setPlaying(!isCurrentlyPlaying(), onNeedRetry)
    }

    fun setPlaying(playing: Boolean, onNeedRetry: () -> Unit = {}) {
        val pausedDurationMs = if (playing && userPausedAtMs > 0L) (System.currentTimeMillis() - userPausedAtMs) else 0L
        val smartRewindMs = if (pausedDurationMs >= 10_000L) {
            SonifyUsabilityStore.computeResumeRewindMs(context, currentTrackIsPodcastOrBook)
        } else 0L
        desiredPlayState = playing
        userPausedAtMs = if (playing) 0L else System.currentTimeMillis()
        desiredPlayGraceUntilMs = if (playing) System.currentTimeMillis() + 1_800L else 0L
        bgRecoveryJob?.cancel()
        resumeWatchdogJob?.cancel()
        if (!playing) fadeInJob?.cancel()
        pauseFadeJob?.cancel()
        pauseFadeJob = null
        isFadingOutToPause = false

        if (webEngine.isActive()) {
            pauseFadeMultiplier = 1f
            applyCompositeVolume()
            if (playing) {
                if (smartRewindMs > 0L) {
                    val curWebPos = webEngine.currentPositionMs()
                    if (curWebPos > 2_000L) {
                        webEngine.seekTo((curWebPos - smartRewindMs).coerceAtLeast(0L))
                    }
                }
                requestWebAudioFocus()
                webEngine.play()
                acquireLocksIfAllowed()
            } else {
                webEngine.pause()
                abandonWebAudioFocus()
                releaseLocks()
            }
            lastWebPlaying = playing
            updateMediaSessionPlayback(playing, false, webEngine.currentPositionMs(), force = true)
            return
        }

        val useSmoothFade = SonifyAudioLabStore.ensureLoaded(context).smoothPauseFadeEnabled
        if (playing) {
            runCatching { mediaSession?.isActive = true }
            when {
                player.mediaItemCount == 0 || player.playerError != null || player.playbackState == Player.STATE_IDLE -> {
                    // Dead/errored/idle player (e.g. expired stream or background network drop) -> resolve fresh stream at current position!
                    onNeedRetry()
                    return
                }
                player.playbackState == Player.STATE_ENDED -> {
                    lastFrozenPosMs = 0L
                    player.seekTo(0L)
                    player.playWhenReady = true
                    player.play()
                }
                else -> {
                    if (smartRewindMs > 0L && player.currentPosition > 2_000L) {
                        val rewound = (player.currentPosition - smartRewindMs).coerceAtLeast(0L)
                        lastFrozenPosMs = rewound
                        player.seekTo(rewound)
                    }
                    // If ExoPlayer was suppressed (e.g. lost transient AudioFocus), reset playWhenReady so it re-acquires focus cleanly
                    if (player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                        player.playWhenReady = false
                    }
                    player.playWhenReady = true
                    player.play()
                }
            }
            if (fadeInJob?.isActive != true) {
                crossfadeMultiplier = 1f
            }
            if (useSmoothFade) {
                pauseFadeMultiplier = 0.15f
                applyCompositeVolume()
                pauseFadeJob = scope.launch {
                    val steps = 6
                    for (i in 1..steps) {
                        pauseFadeMultiplier = (0.15f + (0.85f * i / steps)).coerceIn(0.15f, 1f)
                        applyCompositeVolume()
                        delay(24L)
                    }
                    pauseFadeMultiplier = 1f
                    applyCompositeVolume()
                }
            } else {
                pauseFadeMultiplier = 1f
                applyCompositeVolume()
            }
            attachAudioEffects()
            acquireLocksIfAllowed()
            val livePosSnap = if (hasAudioStartedForCurrentItem) player.currentPosition.coerceAtLeast(0L) else lastFrozenPosMs
            updateMediaSessionPlayback(player.isPlaying, !player.isPlaying, livePosSnap, force = true)
            // Resume-Health Watchdog: if an already-loaded track's stream expired while paused (e.g. tapped widget later),
            // auto-recover by calling onNeedRetry() after 1.8s so music NEVER gets stuck frozen at 00:10!
            resumeWatchdogJob?.cancel()
            resumeWatchdogJob = scope.launch {
                val startPosCheck = player.currentPosition.coerceAtLeast(0L)
                val startBufCheck = player.bufferedPosition.coerceAtLeast(0L)
                delay(2_600L)
                val bufferProgressed = player.bufferedPosition > startBufCheck + 1_500L
                if (desiredPlayState && !webEngine.isActive() && !player.isPlaying && !bufferProgressed) {
                    onNeedRetry()
                } else if (desiredPlayState && !webEngine.isActive() && player.isPlaying &&
                    abs(player.currentPosition - startPosCheck) < 120L &&
                    player.playbackState != Player.STATE_READY &&
                    !bufferProgressed
                ) {
                    onNeedRetry()
                }
            }
        } else {
            val posSnap = if (hasAudioStartedForCurrentItem) player.currentPosition.coerceAtLeast(0L) else lastFrozenPosMs
            if (useSmoothFade && player.isPlaying) {
                isFadingOutToPause = true
                pauseFadeJob = scope.launch {
                    try {
                        for (step in 4 downTo 1) {
                            if (desiredPlayState) break
                            pauseFadeMultiplier = (step / 5f).coerceIn(0.08f, 1f)
                            applyCompositeVolume()
                            delay(24L)
                        }
                    } finally {
                        // Guarantee ExoPlayer is ALWAYS paused if user still wants Pause, even if coroutine was cancelled mid-fade!
                        if (!desiredPlayState) {
                            runCatching {
                                player.playWhenReady = false
                                player.pause()
                            }
                            releaseLocks()
                        }
                        isFadingOutToPause = false
                        pauseFadeMultiplier = 1f
                        applyCompositeVolume()
                    }
                }
            } else {
                player.playWhenReady = false
                player.pause()
                pauseFadeMultiplier = 1f
                applyCompositeVolume()
                releaseLocks()
            }
            updateMediaSessionPlayback(false, false, posSnap, force = true)
        }
    }

    fun seekTo(ms: Long) {
        val clamped = ms.coerceAtLeast(0L)
        lastFrozenPosMs = clamped
        if (isFadingOutToPause) {
            pauseFadeJob?.cancel()
            pauseFadeJob = null
            isFadingOutToPause = false
            if (!desiredPlayState) {
                runCatching {
                    player.playWhenReady = false
                    player.pause()
                }
            }
            pauseFadeMultiplier = 1f
            applyCompositeVolume()
        }
        if (webEngine.isActive()) {
            webEngine.seekTo(clamped)
            updateMediaSessionPlayback(isCurrentlyPlaying(), false, clamped, force = true)
        } else {
            val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            val safeTarget = if (dur > 2_000L && clamped >= dur - 600L) (dur - 800L).coerceAtLeast(0L) else clamped
            exoSeekOriginPosMs = player.currentPosition.coerceAtLeast(0L)
            lastFrozenPosMs = safeTarget
            pendingExoSeekMs = safeTarget
            exoSeekLockUntilMs = System.currentTimeMillis() + 900L
            player.seekTo(safeTarget)
            updateMediaSessionPlayback(isCurrentlyPlaying(), false, safeTarget, force = true)
        }
    }

    fun skipByDelta(deltaMs: Long) {
        val cur = if (webEngine.isActive()) webEngine.currentPositionMs() else if (hasAudioStartedForCurrentItem) player.currentPosition else lastFrozenPosMs
        val dur = if (webEngine.isActive()) {
            webEngine.currentDurationMs().takeIf { it > 0L } ?: Long.MAX_VALUE
        } else {
            player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: Long.MAX_VALUE
        }
        val target = (cur + deltaMs).coerceIn(0L, dur)
        seekTo(target)
    }

    fun applyAudioLabNow() {
        val lab = SonifyAudioLabStore.ensureLoaded(context)
        val spd = currentSettings.playbackSpeed.coerceIn(0.5f, 3.5f)
        val pitch = lab.pitchMultiplier
        runCatching {
            player.setHandleAudioBecomingNoisy(lab.pauseOnHeadsetDisconnectToSpeaker)
        }
        runCatching {
            val allowSkipSilence = lab.skipSilenceEnabled && !lastWasVideoMode
            if (player.skipSilenceEnabled != allowSkipSilence) {
                player.skipSilenceEnabled = allowSkipSilence
            }
            val cur = player.playbackParameters
            if (kotlin.math.abs(cur.speed - spd) > 0.005f || kotlin.math.abs(cur.pitch - pitch) > 0.005f) {
                player.playbackParameters = PlaybackParameters(spd, pitch)
            }
        }
    }

    fun applySpeakerSafeVolumeCapIfNeeded(maxPct: Int): Boolean {
        val curFrac = getSystemVolumeFraction()
        val capFrac = (maxPct.coerceIn(20, 80)) / 100f
        if (curFrac > capFrac + 0.04f) {
            setSystemVolumeFraction(capFrac)
            return true
        }
        return false
    }

    fun applySettings(settings: AppSettings) {
        currentSettings = settings
        applyAudioLabNow()
        if (webEngine.isActive()) {
            webEngine.setPlaybackRate(settings.playbackSpeed)
        }
        if (settings.playbackDiskLimitMb != lastDiskLimitMb) {
            lastDiskLimitMb = settings.playbackDiskLimitMb
            PlaybackDiskManager.setLimitMb(context, settings.playbackDiskLimitMb)
        }
        if (!settings.enableTopMediaPill) {
            MediaPillBridge.stop(context)
        }
        adaptiveAudio.updateSettings(settings)
        SonifyHardwareDspExtraEngine.applyCurrentPrefs(context)
        val curSessionId = player.audioSessionId.let { if (it == C.AUDIO_SESSION_ID_UNSET) 0 else it }
        if (curSessionId != lastAttachedAudioSessionId) {
            attachAudioEffects()
        }
        applyCompositeVolume()
    }

    private fun attachAudioEffects() {
        val rawId = player.audioSessionId
        val sessionId = if (rawId == C.AUDIO_SESSION_ID_UNSET) 0 else rawId
        if (sessionId == lastAttachedAudioSessionId && sessionId > 0) return
        lastAttachedAudioSessionId = sessionId
        adaptiveAudio.attachToSession(sessionId, currentSettings)
        SonifyHardwareDspExtraEngine.attachToSession(context, sessionId)
    }

    fun speakDjAnnouncement(text: String, isEn: Boolean, forceAllow: Boolean = false) {
        if (!forceAllow && !currentSettings.djVoiceEnabled) return
        if (text.isBlank()) return
        if (!ttsReady) {
            pendingTtsAnnouncement = text to isEn
            ensureTtsInitialized()
            return
        }
        mainHandler.post {
            runCatching {
                tts?.language = if (isEn) Locale.US else Locale("he", "IL")
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "sonify_dj_${System.currentTimeMillis()}")
            }
        }
    }

    fun startSleepTimer(minutes: Int, onTick: (Int?) -> Unit) {
        sleepTimerJob?.cancel()
        sleepEndOfTrack = false
        sleepFadeMultiplier = 1f
        applyCompositeVolume()
        if (minutes <= 0) {
            onTick(null)
            return
        }
        sleepTimerJob = scope.launch {
            var remainingSec = minutes * 60
            while (remainingSec > 0 && isActive) {
                onTick((remainingSec + 59) / 60)
                if (remainingSec <= 6) {
                    sleepFadeMultiplier = (remainingSec / 6f).coerceIn(0.05f, 1f)
                    applyCompositeVolume()
                }
                delay(1000L)
                remainingSec--
            }
            // Synchronously pause BEFORE restoring sleepFadeMultiplier so volume NEVER spikes back up!
            pauseFadeJob?.cancel()
            pauseFadeJob = null
            isFadingOutToPause = false
            desiredPlayState = false
            desiredPlayGraceUntilMs = 0L
            if (webEngine.isActive()) {
                webEngine.pause()
                lastWebPlaying = false
            } else {
                player.playWhenReady = false
                player.pause()
            }
            releaseLocks()
            sleepFadeMultiplier = 1f
            pauseFadeMultiplier = 1f
            crossfadeMultiplier = 1f
            applyCompositeVolume()
            val snapPos = if (webEngine.isActive()) webEngine.currentPositionMs() else lastFrozenPosMs
            updateMediaSessionPlayback(false, false, snapPos, force = true)
            AmbientSoundscapeEngine.onMainSleepTimerFinished()
            onPlayingStateChanged?.invoke(false)
            onTick(null)
        }
    }

    fun setSleepEndOfTrack(enabled: Boolean) {
        sleepTimerJob?.cancel()
        sleepEndOfTrack = enabled
        sleepFadeMultiplier = 1f
        applyCompositeVolume()
    }

    fun getSystemVolumeFraction(): Float {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (cur.toFloat() / max.toFloat()).coerceIn(0f, 1f)
    }

    fun setSystemVolumeFraction(fraction: Float) {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = (fraction.coerceIn(0f, 1f) * max).toInt()
        runCatching { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
    }

    fun getOutputDevices(isEn: Boolean): List<AudioOutputItem> {
        val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val list = mutableListOf<AudioOutputItem>()
        var hasExternal = false
        devices.forEach { d ->
            val type = d.type
            val (he, en, lossless) = when (type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET -> Triple("אוזניות Bluetooth", "Bluetooth Audio", false)
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> Triple("אוזניות חוטיות", "Wired Headphones", true)
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> Triple("USB DAC / אודיו", "USB Audio / DAC", true)
                else -> return@forEach
            }
            hasExternal = true
            val name = d.productName?.toString()?.takeIf { it.isNotBlank() } ?: if (isEn) en else he
            if (list.none { it.name == name }) {
                list.add(AudioOutputItem(d.id, name, he, en, lossless, true))
            }
        }
        list.add(
            AudioOutputItem(
                id = 0,
                name = if (isEn) "This Phone" else "מכשיר זה",
                typeLabelHe = "רמקול מובנה",
                typeLabelEn = "Built-in Speaker",
                isLosslessCapable = false,
                isActive = !hasExternal
            )
        )
        return list
    }

    fun openSystemAudioSettings() {
        runCatching {
            val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
            context.startActivity(intent)
        }
    }
}
