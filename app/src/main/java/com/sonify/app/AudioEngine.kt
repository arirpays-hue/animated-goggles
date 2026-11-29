@file:androidx.annotation.OptIn(UnstableApi::class)

package com.sonify.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadata as PlatformMediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.Build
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
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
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

    private val adBlockedHosts = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "pagead2.",
        "/api/stats/ads",
        "/pagead/",
        "adservice.google"
    )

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
    @Volatile private var latestWebEqGainsCsv: String = "0,0,0,0,0,0,0,0,0,0"
    @Volatile private var latestWebBassDb: Double = 0.0
    @Volatile private var latestWebClarityDb: Double = 0.0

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

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(): BackgroundAudioWebView {
        webView?.let { return it }
        val wv = BackgroundAudioWebView(context.applicationContext).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            keepAudioAliveInBackground = true
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
                useWideViewPort = true
                loadWithOverviewMode = true
                userAgentString = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            }
            addJavascriptInterface(JsBridge(), "SonifyBridge")
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val u = request?.url?.toString().orEmpty()
                    return !(u.startsWith("https://m.youtube.com") || u.startsWith("https://www.youtube") || u.startsWith("https://com.sonify.app"))
                }

                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val url = request?.url?.toString().orEmpty()
                    if (adBlockedHosts.any { url.contains(it, ignoreCase = true) }) {
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    if (url.contains("googlevideo.com/videoplayback", true) && activeVideoId.isNotBlank()) {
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
                    if (usingMobileFallback || url.orEmpty().contains("m.youtube.com")) {
                        injectMobileCleanChromeCss()
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (usingMobileFallback || url.orEmpty().contains("m.youtube.com")) {
                        injectMobileCleanChromeCss()
                        injectMobileVideoBridgeJs()
                        pushWebDspToJs()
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
     * Re-parents WebView safely across screens (e.g. NowPlaying <-> Equalizer/Settings)
     * without letting Chromium's detach lifecycle pause active music playback.
     */
    fun attachTo(container: FrameLayout) {
        mainHandler.post {
            val wv = ensureWebView()
            wv.keepAudioAliveInBackground = true
            if (wv.parent === container) {
                wv.onResume()
                wv.resumeTimers()
                return@post
            }
            val shouldKeepPlaying = activeMode && (isPlayingNow || userWantsPlayFlag)
            (wv.parent as? ViewGroup)?.removeView(wv)
            container.removeAllViews()
            container.addView(wv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            wv.onResume()
            wv.resumeTimers()
            if (shouldKeepPlaying) {
                val resumeJs = "window.userWantsPlay=true;window.bgProtectUntil=Date.now()+4000;" +
                    "if(typeof sonifyPlay==='function'){sonifyPlay();}" +
                    "else if(ytPlayer&&ytPlayer.playVideo){try{ytPlayer.unMute();ytPlayer.playVideo();}catch(e){}}"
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

    fun updateWebDsp(settings: AppSettings, detected: DetectedAudioOutputType) {
        val gains = DoubleArray(10) { i ->
            if (settings.eqEnabled) settings.eqBands.getOrElse(i) { 0 }.toDouble().coerceIn(-12.0, 12.0) else 0.0
        }
        val effectiveProfile = if (settings.audioOutputProfile == AudioOutputProfileMode.AUTO) {
            when (detected) {
                DetectedAudioOutputType.BLUETOOTH_HEADPHONES -> AudioOutputProfileMode.BLUETOOTH_RICH
                DetectedAudioOutputType.WIRED_HEADPHONES -> AudioOutputProfileMode.WIRED_HIFI
                DetectedAudioOutputType.USB_DAC -> AudioOutputProfileMode.USB_AUDIOPHILE
                DetectedAudioOutputType.CAR_OR_EXTERNAL -> AudioOutputProfileMode.CAR_DYNAMIC
                DetectedAudioOutputType.PHONE_SPEAKER -> AudioOutputProfileMode.SPEAKER_BOOST
            }
        } else settings.audioOutputProfile

        val adaptiveOn = settings.adaptiveAudioEnabled && effectiveProfile != AudioOutputProfileMode.STUDIO_FLAT
        latestWebBassDb = if (adaptiveOn) ((settings.adaptiveBassDepth.coerceIn(0f, 1f) - 0.44f) * 12.0).coerceIn(-6.0, 7.5) else 0.0
        latestWebClarityDb = if (adaptiveOn) ((settings.adaptiveClarity.coerceIn(0f, 1f) - 0.44f) * 10.0).coerceIn(-4.5, 6.5) else 0.0
        latestWebEqGainsCsv = gains.joinToString(",") { String.format(Locale.US, "%.2f", it) }

        if (activeMode && usingMobileFallback) {
            pushWebDspToJs()
        }
    }

    private fun pushWebDspToJs() {
        val gains = latestWebEqGainsCsv
        val bass = String.format(Locale.US, "%.2f", latestWebBassDb)
        val clarity = String.format(Locale.US, "%.2f", latestWebClarityDb)
        evalJs("if(typeof window.sonifyApplyWebEq==='function'){window.sonifyApplyWebEq([$gains], $bass, $clarity);}")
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
                        "else if(ytPlayer&&ytPlayer.playVideo){try{ytPlayer.unMute();ytPlayer.playVideo();}catch(e){}}"
                )
            }
        }
    }

    fun loadVideo(videoId: String, startAtMs: Long, @Suppress("UNUSED_PARAMETER") title: String, @Suppress("UNUSED_PARAMETER") artist: String) {
        val gen = loadGeneration.incrementAndGet()
        activeMode = true
        userWantsPlayFlag = true
        activeVideoId = videoId
        initialStartMs = startAtMs.coerceAtLeast(0L)
        currentPosMs = initialStartMs
        hasActuallyStarted = false
        pendingSeekMs = if (startAtMs > 0L) startAtMs else -1L
        seekLockUntilMs = if (startAtMs > 0L) System.currentTimeMillis() + 2_400L else 0L
        isBufferingNow = true
        val startSec = (startAtMs / 1000.0).coerceAtLeast(0.0)
        mobileStartSec = startSec
        val volPct = (currentVolume * 100).toInt().coerceIn(0, 100)

        mainHandler.post {
            if (loadGeneration.get() != gen || !activeMode) return@post
            val wv = ensureWebView()
            wv.keepAudioAliveInBackground = true
            wv.onResume()
            wv.resumeTimers()

            if (iframePlayerReady && !usingMobileFallback) {
                evalJs(
                    "window.userWantsPlay=true;" +
                        "window.unstartedSince=Date.now();" +
                        "window.fallbackFired=false;" +
                        "window.bgProtectUntil=Date.now()+5000;" +
                        "if(ytPlayer&&ytPlayer.loadVideoById){try{" +
                        "ytPlayer.unMute();" +
                        "ytPlayer.setPlaybackRate($currentRate);" +
                        "ytPlayer.setVolume($volPct);" +
                        "ytPlayer.loadVideoById({videoId:'$videoId',startSeconds:$startSec,suggestedQuality:'hd1080'});" +
                        "if(ytPlayer.setPlaybackQuality){ytPlayer.setPlaybackQuality('hd1080');}" +
                        "setTimeout(function(){if(window.userWantsPlay&&ytPlayer&&ytPlayer.getPlayerState&&ytPlayer.getPlayerState()!==1){try{ytPlayer.unMute();ytPlayer.playVideo();}catch(e){}}},650);" +
                        "}catch(e){}}"
                )
                return@post
            }

            usingMobileFallback = false
            iframePlayerReady = false

            // Exact 100% fit + zero touch / pointer leak + fast 150ms real clock reporting
            val html = """
                <!DOCTYPE html>
                <html><head>
                <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
                <script>
                  try {
                    Object.defineProperty(document, 'hidden', { configurable: true, get: function() { return false; } });
                    Object.defineProperty(document, 'webkitHidden', { configurable: true, get: function() { return false; } });
                    Object.defineProperty(document, 'visibilityState', { configurable: true, get: function() { return 'visible'; } });
                    document.addEventListener('visibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
                    window.addEventListener('pagehide', function(e) { e.stopImmediatePropagation(); }, true);
                    window.addEventListener('blur', function(e) { e.stopImmediatePropagation(); }, true);
                  } catch(err) {}
                </script>
                <style>
                  html, body {
                    margin: 0; padding: 0; width: 100%; height: 100%;
                    background: #000; overflow: hidden; user-select: none;
                    -webkit-user-select: none; touch-action: none;
                  }
                  #cropWrap {
                    position: fixed; inset: 0; width: 100%; height: 100%;
                    overflow: hidden; background: #000; pointer-events: none;
                  }
                  #player, #cropWrap iframe {
                    position: absolute; inset: 0; width: 100%; height: 100%;
                    border: 0; pointer-events: none;
                  }
                </style>
                </head><body>
                <div id="cropWrap"><div id="player"></div></div>
                <script src="https://www.youtube.com/iframe_api"></script>
                <script>
                  var ytPlayer = null;
                  var jsSeekTargetMs = -1;
                  var jsSeekUntil = 0;
                  window.userWantsPlay = true;
                  window.bgProtectUntil = Date.now() + 5000;
                  window.unstartedSince = Date.now();
                  window.fallbackFired = false;

                  function triggerFallbackOnce(code) {
                    if (window.fallbackFired) return;
                    window.fallbackFired = true;
                    try { SonifyBridge.onPlayerError(code); } catch(err){}
                  }

                  function sonifyPlay() {
                    window.userWantsPlay = true;
                    window.bgProtectUntil = Date.now() + 4000;
                    if (ytPlayer && ytPlayer.playVideo) {
                      try { ytPlayer.unMute(); ytPlayer.playVideo(); } catch(e){}
                    }
                  }

                  function sonifyPause() {
                    window.userWantsPlay = false;
                    window.bgProtectUntil = 0;
                    if (ytPlayer && ytPlayer.pauseVideo) {
                      try { ytPlayer.pauseVideo(); } catch(e){}
                    }
                  }

                  function sonifySeek(sec) {
                    if (!ytPlayer || !ytPlayer.seekTo) return;
                    try {
                      var dur = ytPlayer.getDuration ? (ytPlayer.getDuration() || 0) : 0;
                      var safeSec = (dur > 2 && sec >= dur - 0.8) ? Math.max(0, dur - 1.0) : Math.max(0, sec);
                      jsSeekTargetMs = Math.floor(safeSec * 1000);
                      jsSeekUntil = Date.now() + 2200;
                      ytPlayer.seekTo(safeSec, true);
                    } catch(err){}
                  }

                  function requestBestQuality(p) {
                    try {
                      if (p && p.setPlaybackQuality) {
                        p.setPlaybackQuality('hd1080');
                        p.setPlaybackQuality('hd720');
                      }
                    } catch(e){}
                  }

                  function onYouTubeIframeAPIReady() {
                    ytPlayer = new YT.Player('player', {
                      videoId: '$videoId',
                      width: '100%',
                      height: '100%',
                      playerVars: {
                        autoplay: 1,
                        controls: 0,
                        fs: 0,
                        rel: 0,
                        disablekb: 1,
                        iv_load_policy: 3,
                        cc_load_policy: 0,
                        modestbranding: 1,
                        playsinline: 1,
                        showinfo: 0,
                        vq: 'hd1080',
                        start: ${startSec.toInt()}
                      },
                      events: {
                        'onReady': function(e) {
                          try {
                            SonifyBridge.onPlayerReady();
                            e.target.unMute();
                            e.target.setPlaybackRate($currentRate);
                            e.target.setVolume($volPct);
                            requestBestQuality(e.target);
                            if (window.userWantsPlay) e.target.playVideo();
                          } catch(err){}
                        },
                        'onError': function(e) {
                          triggerFallbackOnce(e && e.data ? e.data : 150);
                        },
                        'onStateChange': function(e) {
                          if (e.data === 1) {
                            window.unstartedSince = 0;
                            requestBestQuality(e.target);
                          } else if (e.data === 0) {
                            try { SonifyBridge.onTrackEnded(); } catch(err){}
                          } else if ((e.data === 2 || e.data === 5) && window.userWantsPlay && Date.now() < window.bgProtectUntil) {
                            try { e.target.unMute(); e.target.playVideo(); } catch(err){}
                          }
                        }
                      }
                    });
                  }

                  setInterval(function() {
                    if (!ytPlayer || !ytPlayer.getCurrentTime) {
                      if (window.userWantsPlay && window.unstartedSince > 0 && (Date.now() - window.unstartedSince) > 5000) {
                        triggerFallbackOnce(153);
                      }
                      return;
                    }
                    try {
                      var st = ytPlayer.getPlayerState();
                      if (st === 1) {
                        window.unstartedSince = 0;
                      } else if ((st === -1 || st === 5) && window.userWantsPlay) {
                        if (window.unstartedSince === 0) window.unstartedSince = Date.now();
                        if ((Date.now() - window.unstartedSince) > 4500) {
                          triggerFallbackOnce(153);
                          return;
                        }
                        if (Date.now() < window.bgProtectUntil) {
                          ytPlayer.unMute();
                          ytPlayer.playVideo();
                        }
                      } else if (st === 2 && window.userWantsPlay && Date.now() < window.bgProtectUntil) {
                        ytPlayer.unMute();
                        ytPlayer.playVideo();
                      }
                      var rawPos = Math.floor((ytPlayer.getCurrentTime() || 0) * 1000);
                      var dur = Math.floor((ytPlayer.getDuration() || 0) * 1000);
                      var reportPos = rawPos;
                      if (jsSeekTargetMs >= 0 && Date.now() < jsSeekUntil) {
                        if (Math.abs(rawPos - jsSeekTargetMs) <= 2200) {
                          jsSeekTargetMs = -1;
                        } else {
                          reportPos = jsSeekTargetMs;
                        }
                      }
                      SonifyBridge.onTick(reportPos, dur, st === 1, st === 3 || st === -1);
                    } catch(err){}
                  }, 150);
                </script>
                </body></html>
            """.trimIndent()
            wv.loadDataWithBaseURL("https://com.sonify.app", html, "text/html", "UTF-8", null)
        }
    }

    private fun loadMobileWatchFallback(videoId: String, startAtMs: Long) {
        val gen = loadGeneration.get()
        usingMobileFallback = true
        iframePlayerReady = false
        mobileStartSec = (startAtMs / 1000.0).coerceAtLeast(0.0)

        mainHandler.post {
            if (loadGeneration.get() != gen || !activeMode) return@post
            val wv = ensureWebView()
            wv.keepAudioAliveInBackground = true
            wv.onResume()
            wv.resumeTimers()
            val tParam = if (mobileStartSec >= 2.0) "&t=${mobileStartSec.toInt()}s" else ""
            wv.loadUrl("https://m.youtube.com/watch?v=$videoId$tParam")
        }
    }

    /**
     * Aggressively hides 100% of YouTube mobile webpage UI (controls, titles, pause overlay,
     * endscreen cards, branding, watermarks, topbar) and installs a MutationObserver so YouTube
     * chrome can NEVER reappear during playback or buffering.
     */
    private fun injectMobileCleanChromeCss() {
        val cssJs = """
            (function() {
              var cssText =
                'html, body { background:#000 !important; overflow:hidden !important; margin:0 !important; padding:0 !important; width:100% !important; height:100% !important; pointer-events:none !important; } ' +
                'body > *:not(#player-container-id):not(ytm-app) { display:none !important; } ' +
                'ytm-mobile-topbar-renderer, header, .watch-below-the-player, ytm-watch-metadata, ytm-item-section-renderer, ' +
                '.player-controls-overlay, .player-controls-background, .player-controls-content, .player-controls-top, .player-controls-bottom, ' +
                '.player-controls-middle, .icon-button, .ytp-chrome-top, .ytp-chrome-bottom, .ytp-gradient-top, .ytp-gradient-bottom, ' +
                '.ytp-watermark, .ytp-pause-overlay, .ytp-cued-thumbnail-overlay, .ytp-spinner, .ytp-bezel, .ytp-endscreen-content, ' +
                '.ytp-ce-element, .ytp-cards-teaser, .ytp-suggested-action, .ytp-paid-content-overlay, .ytm-autonav-bar, ' +
                'ytm-pivot-bar-renderer, .mobile-topbar-header, .ytp-unmute, .ytp-large-play-button, .ytp-title, ' +
                '.ytp-youtube-button, .ytp-watch-later-button, .ytp-share-button, .ytp-overflow-button, .ytp-impression-link, ' +
                'ytm-custom-control, .player-size-toggle, .ytm-bottom-sheet-overlay, c3-overlay { ' +
                '  display:none !important; opacity:0 !important; visibility:hidden !important; width:0 !important; height:0 !important; pointer-events:none !important; } ' +
                'video, .html5-main-video { ' +
                '  position:fixed !important; inset:0 !important; top:0 !important; left:0 !important; ' +
                '  width:100vw !important; height:100vh !important; object-fit:contain !important; ' +
                '  background:#000 !important; z-index:2147483647 !important; pointer-events:none !important; visibility:visible !important; opacity:1 !important; }';
              var st = document.getElementById('__sonifyCleanCss');
              if (!st) {
                st = document.createElement('style');
                st.id = '__sonifyCleanCss';
                (document.head || document.documentElement).appendChild(st);
              }
              st.textContent = cssText;
              if (!window.__sonifyCleanObserver && document.documentElement) {
                window.__sonifyCleanObserver = new MutationObserver(function() {
                  var v = document.querySelector('video');
                  if (v) { v.controls = false; v.removeAttribute('controls'); }
                  if (!document.getElementById('__sonifyCleanCss')) {
                    var s2 = document.createElement('style');
                    s2.id = '__sonifyCleanCss';
                    s2.textContent = cssText;
                    (document.head || document.documentElement).appendChild(s2);
                  }
                });
                window.__sonifyCleanObserver.observe(document.documentElement, { childList: true, subtree: true });
              }
            })();
        """.trimIndent()
        evalJs(cssJs)
    }

    private fun injectMobileVideoBridgeJs() {
        val startSec = mobileStartSec
        val rate = currentRate
        val vol = currentVolume.coerceIn(0f, 1f)
        val script = """
            (function() {
              try {
                Object.defineProperty(document, 'hidden', { configurable: true, get: function() { return false; } });
                Object.defineProperty(document, 'webkitHidden', { configurable: true, get: function() { return false; } });
                Object.defineProperty(document, 'visibilityState', { configurable: true, get: function() { return 'visible'; } });
                document.addEventListener('visibilitychange', function(e) { e.stopImmediatePropagation(); }, true);
              } catch(e) {}

              window.userWantsPlay = true;
              window.__sonifyStartSec = $startSec;
              window.__sonifyAppliedStart = false;
              window.__sonifyRate = $rate;
              window.__sonifyVol = $vol;
              window.__sonifyEndedFired = false;
              window.__sonifyLastW = 0;
              window.__sonifyLastH = 0;

              function getVid() { return document.querySelector('video'); }

              function ensureWebEqChain(v) {
                if (!v || v.__sonifyEqReady) return;
                try {
                  var AC = window.AudioContext || window.webkitAudioContext;
                  if (!AC) return;
                  var ctx = new AC();
                  var src = ctx.createMediaElementSource(v);
                  var freqs = [31,62,125,250,500,1000,2000,4000,8000,16000];
                  var filters = freqs.map(function(f, idx) {
                    var bq = ctx.createBiquadFilter();
                    bq.type = idx === 0 ? 'lowshelf' : (idx === 9 ? 'highshelf' : 'peaking');
                    bq.frequency.value = f;
                    bq.Q.value = 1.15;
                    bq.gain.value = 0;
                    return bq;
                  });
                  var bassShelf = ctx.createBiquadFilter();
                  bassShelf.type = 'lowshelf'; bassShelf.frequency.value = 90; bassShelf.gain.value = 0;
                  var clarityPeak = ctx.createBiquadFilter();
                  clarityPeak.type = 'peaking'; clarityPeak.frequency.value = 3000; clarityPeak.Q.value = 1.05; clarityPeak.gain.value = 0;
                  var masterGain = ctx.createGain();
                  masterGain.gain.value = 0.85;

                  src.connect(filters[0]);
                  for (var i = 0; i < filters.length - 1; i++) filters[i].connect(filters[i+1]);
                  filters[filters.length - 1].connect(bassShelf);
                  bassShelf.connect(clarityPeak);
                  clarityPeak.connect(masterGain);
                  masterGain.connect(ctx.destination);

                  v.__sonifyEqReady = true;
                  window.__sonifyAudioCtx = ctx;
                  window.__sonifyEqFilters = filters;
                  window.__sonifyBassShelf = bassShelf;
                  window.__sonifyClarityPeak = clarityPeak;
                  window.__sonifyMasterGain = masterGain;
                } catch(err) {}
              }

              window.sonifyApplyWebEq = function(gainsArr, bassDb, clarityDb) {
                var v = getVid();
                if (v) ensureWebEqChain(v);
                try {
                  if (window.__sonifyAudioCtx && window.__sonifyAudioCtx.state === 'suspended') {
                    window.__sonifyAudioCtx.resume();
                  }
                  var maxBoost = 0;
                  if (window.__sonifyEqFilters && gainsArr) {
                    for (var i = 0; i < window.__sonifyEqFilters.length; i++) {
                      var g = Number(gainsArr[i] || 0);
                      window.__sonifyEqFilters[i].gain.value = g;
                      if (g > maxBoost) maxBoost = g;
                    }
                  }
                  if (window.__sonifyBassShelf) {
                    window.__sonifyBassShelf.gain.value = Number(bassDb || 0);
                    if (bassDb > 0) maxBoost += bassDb * 0.5;
                  }
                  if (window.__sonifyClarityPeak) {
                    window.__sonifyClarityPeak.gain.value = Number(clarityDb || 0);
                    if (clarityDb > 0) maxBoost += clarityDb * 0.35;
                  }
                  if (window.__sonifyMasterGain) {
                    var trimDb = -Math.min(9, maxBoost * 0.5) - 1.5;
                    window.__sonifyMasterGain.gain.value = Math.pow(10, trimDb / 20);
                  }
                } catch(e){}
              };

              window.sonifyPlay = function() {
                window.userWantsPlay = true;
                var v = getVid();
                if (v) {
                  try {
                    if (window.__sonifyAudioCtx && window.__sonifyAudioCtx.state === 'suspended') window.__sonifyAudioCtx.resume();
                    v.muted = false; v.volume = window.__sonifyVol; v.playbackRate = window.__sonifyRate; v.play();
                  } catch(e){}
                }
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
                if (v) { try { v.volume = vol; } catch(e){} }
              };

              if (window.__sonifyMobileTimer) return;
              window.__sonifyMobileTimer = setInterval(function() {
                try {
                  var skipBtn = document.querySelector('.ytp-ad-skip-button, .ytp-skip-ad-button, .ytp-ad-skip-button-modern');
                  if (skipBtn) skipBtn.click();
                  var v = getVid();
                  if (!v) return;
                  v.controls = false;
                  if (v.videoWidth > 0 && v.videoHeight > 0 && (v.videoWidth !== window.__sonifyLastW || v.videoHeight !== window.__sonifyLastH)) {
                    window.__sonifyLastW = v.videoWidth;
                    window.__sonifyLastH = v.videoHeight;
                    SonifyBridge.onVideoSize(v.videoWidth, v.videoHeight);
                  }
                  var isAd = !!document.querySelector('.ad-showing');
                  if (isAd) {
                    v.muted = true;
                    if (isFinite(v.duration) && v.duration > 0) v.currentTime = v.duration;
                    return;
                  }
                  if (!window.__sonifyAppliedStart && window.__sonifyStartSec > 1 && v.readyState >= 1) {
                    window.__sonifyAppliedStart = true;
                    v.currentTime = window.__sonifyStartSec;
                  }
                  if (window.userWantsPlay && v.paused && !v.ended) {
                    v.muted = false;
                    v.volume = window.__sonifyVol;
                    v.playbackRate = window.__sonifyRate;
                    v.play().catch(function(){});
                  }
                  if (v.ended && !window.__sonifyEndedFired) {
                    window.__sonifyEndedFired = true;
                    SonifyBridge.onTrackEnded();
                  } else if (!v.ended) {
                    window.__sonifyEndedFired = false;
                  }
                  var pos = Math.floor((v.currentTime || 0) * 1000);
                  var dur = (isFinite(v.duration) && v.duration > 0) ? Math.floor(v.duration * 1000) : 0;
                  var playing = !v.paused && !v.ended && v.readyState >= 3;
                  var buffering = window.userWantsPlay && !playing && !v.ended;
                  SonifyBridge.onTick(pos, dur, playing, buffering);
                } catch(e){}
              }, 150);
            })();
        """.trimIndent()
        evalJs(script)
    }

    private fun injectPlayerControllerJs() {
        evalJs("if(ytPlayer){try{ytPlayer.setPlaybackRate($currentRate);ytPlayer.setVolume(${(currentVolume * 100).toInt()});}catch(e){}}")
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
            evalJs("if(typeof sonifyPlay==='function'){sonifyPlay();}else if(ytPlayer&&ytPlayer.playVideo){try{ytPlayer.unMute();ytPlayer.playVideo();}catch(e){}}")
        }
    }

    fun pause() {
        userWantsPlayFlag = false
        isPlayingNow = false
        evalJs("if(typeof sonifyPause==='function'){sonifyPause();}else if(ytPlayer&&ytPlayer.pauseVideo){try{ytPlayer.pauseVideo();}catch(e){}}")
    }

    fun stopAndDeactivate() {
        val gen = loadGeneration.incrementAndGet()
        activeMode = false
        userWantsPlayFlag = false
        hasActuallyStarted = false
        isPlayingNow = false
        isBufferingNow = false
        usingMobileFallback = false
        pendingSeekMs = -1L
        seekLockUntilMs = 0L
        mainHandler.post {
            if (loadGeneration.get() != gen) return@post
            webView?.keepAudioAliveInBackground = false
            evalJs(
                "window.userWantsPlay=false;" +
                    "if(typeof sonifyPause==='function'){try{sonifyPause();}catch(e){}}" +
                    "if(ytPlayer){try{ytPlayer.mute();ytPlayer.pauseVideo();ytPlayer.stopVideo();}catch(e){}}" +
                    "var v=document.querySelector&&document.querySelector('video');if(v){try{v.muted=true;v.pause();}catch(e){}}"
            )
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
        evalJs("if(typeof sonifySeek==='function'){sonifySeek($sec);}else if(ytPlayer&&ytPlayer.seekTo){ytPlayer.seekTo($sec,true);}")
    }

    fun setPlaybackRate(rate: Float) {
        currentRate = rate
        evalJs("if(typeof sonifySetRate==='function'){sonifySetRate($rate);}else if(ytPlayer&&ytPlayer.setPlaybackRate){ytPlayer.setPlaybackRate($rate);}")
    }

    fun setVolume(vol: Float) {
        currentVolume = vol.coerceIn(0f, 1f)
        val pct = (currentVolume * 100).toInt()
        evalJs("if(typeof sonifySetVol==='function'){sonifySetVol($currentVolume);}else if(ytPlayer&&ytPlayer.setVolume){ytPlayer.setVolume($pct);}")
    }

    private fun evalJs(script: String) {
        mainHandler.post { runCatching { webView?.evaluateJavascript(script, null) } }
    }

    private inner class JsBridge {
        @JavascriptInterface
        fun onPlayerReady() {
            iframePlayerReady = true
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

    @Volatile private var pendingExoSeekMs: Long = -1L
    @Volatile private var exoSeekLockUntilMs: Long = 0L

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var mediaSession: MediaSession? = null

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var sleepTimerJob: Job? = null
    private var progressJob: Job? = null
    private var fadeInJob: Job? = null
    private var bgRecoveryJob: Job? = null

    var onProgressUpdate: ((pos: Long, dur: Long, playing: Boolean, buffering: Boolean) -> Unit)? = null
    var onPlayingStateChanged: ((playing: Boolean) -> Unit)? = null
    var onVideoSizeChanged: ((width: Int, height: Int) -> Unit)? = null
    var onTrackEnded: (() -> Unit)? = null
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
        initTts()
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
                } else {
                    onTrackEnded?.invoke()
                }
            }
        }

        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (webEngine.isActive()) return
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val effW = (videoSize.width * videoSize.pixelWidthHeightRatio).toInt().coerceAtLeast(1)
                    onVideoSizeChanged?.invoke(effW, videoSize.height)
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId > 0) {
                    adaptiveAudio.attachToSession(audioSessionId, currentSettings)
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
                            player.pause()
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
                        if (player.isPlaying) {
                            hasAudioStartedForCurrentItem = true
                            lastFrozenPosMs = player.currentPosition.coerceAtLeast(0L)
                        }
                        val playingNow = player.isPlaying || player.playWhenReady
                        updateMediaSessionPlayback(playingNow, false, lastFrozenPosMs, force = true)
                    }
                    else -> {}
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (webEngine.isActive()) return
                val now = System.currentTimeMillis()
                if (isPlaying) {
                    hasAudioStartedForCurrentItem = true
                    lastFrozenPosMs = player.currentPosition.coerceAtLeast(0L)
                    desiredPlayGraceUntilMs = 0L
                    acquireLocksIfAllowed()
                    runCatching { mediaSession?.isActive = true }
                } else if (!player.playWhenReady) {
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
                onPlaybackError?.invoke(error.errorCodeName)
            }
        })

        startProgressTicker()
    }

    fun isCurrentlyPlaying(): Boolean {
        val now = System.currentTimeMillis()
        if (desiredPlayState && now < desiredPlayGraceUntilMs) return true
        return if (webEngine.isActive()) {
            webEngine.isPlaying()
        } else {
            player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
        }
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

    private fun buildExoPlayer(profile: AudioBufferProfile): ExoPlayer {
        val minBuf = profile.minMs.coerceIn(20_000, 60_000)
        val maxBuf = profile.maxMs.coerceIn(60_000, 180_000)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ minBuf,
                /* maxBufferMs = */ maxBuf,
                /* bufferForPlaybackMs = */ 200,
                /* bufferForPlaybackAfterRebufferMs = */ 650
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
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
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }
        return ExoPlayer.Builder(context.applicationContext, renderersFactory)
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
                override fun onSkipToNext() { mainHandler.post { onMediaNext?.invoke() } }
                override fun onSkipToPrevious() { mainHandler.post { onMediaPrevious?.invoke() } }
                override fun onSeekTo(pos: Long) {
                    mainHandler.post {
                        onMediaSeekTo?.invoke(pos) ?: seekTo(pos)
                    }
                }
                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    val keyEvent: KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    }
                    if (keyEvent != null && keyEvent.action == KeyEvent.ACTION_DOWN && keyEvent.repeatCount == 0) {
                        when (keyEvent.keyCode) {
                            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                                mainHandler.post { onMediaPlay?.invoke() ?: setPlaying(true) }
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                                mainHandler.post { onMediaPause?.invoke() ?: setPlaying(false) }
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                                mainHandler.post { onMediaPlayPause?.invoke() ?: togglePlayPause() }
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                                mainHandler.post { onMediaNext?.invoke() }
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                                mainHandler.post { onMediaPrevious?.invoke() }
                                return true
                            }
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

    fun updateMediaSessionMetadata(track: Track, artworkBitmap: Bitmap? = null) {
        lastMetaTrack = track
        if (artworkBitmap != null) lastMetaBitmap = artworkBitmap
        else if (MediaPillBridge.currentArtworkUrl != track.artworkUrl) lastMetaBitmap = null
        lastKnownDurationMs = track.durationMs.coerceAtLeast(0L)
        runCatching { mediaSession?.isActive = true }
        pushMediaSessionMetadata(track, lastMetaBitmap, lastKnownDurationMs)
    }

    fun updateMediaSessionArtwork(track: Track, bitmap: Bitmap) {
        if (lastMetaTrack?.id != track.id) return
        lastMetaBitmap = bitmap
        val effectiveDur = if (lastKnownDurationMs > 0L) lastKnownDurationMs else track.durationMs.coerceAtLeast(0L)
        pushMediaSessionMetadata(track, bitmap, effectiveDur)
    }

    private fun pushMediaSessionMetadata(track: Track, artwork: Bitmap?, durationMs: Long) {
        runCatching {
            val builder = PlatformMediaMetadata.Builder()
                .putString(PlatformMediaMetadata.METADATA_KEY_TITLE, track.title)
                .putString(PlatformMediaMetadata.METADATA_KEY_ARTIST, track.artist)
                .putString(PlatformMediaMetadata.METADATA_KEY_ALBUM, track.album.ifBlank { "Sonify" })
                .putLong(PlatformMediaMetadata.METADATA_KEY_DURATION, durationMs.coerceAtLeast(0L))
            if (artwork != null && !artwork.isRecycled) {
                builder.putBitmap(PlatformMediaMetadata.METADATA_KEY_ALBUM_ART, artwork)
                builder.putBitmap(PlatformMediaMetadata.METADATA_KEY_ART, artwork)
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
                PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or
                PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_SEEK_TO
            val stateCode = when {
                isPlaying -> PlaybackState.STATE_PLAYING
                isBuffering -> PlaybackState.STATE_BUFFERING
                else -> PlaybackState.STATE_PAUSED
            }
            val pbState = PlaybackState.Builder()
                .setActions(actions)
                .setState(
                    stateCode,
                    posMs.coerceAtLeast(0L),
                    if (isPlaying && !isBuffering) currentSettings.playbackSpeed else 0f,
                    SystemClock.elapsedRealtime()
                )
                .build()
            mediaSession?.setPlaybackState(pbState)
        }
    }

    fun isComfortablyBuffered(): Boolean {
        if (webEngine.isActive()) return true
        return player.isPlaying &&
            player.playbackState == Player.STATE_READY &&
            (player.bufferedPosition - player.currentPosition) >= 5_000L
    }

    private fun applyCompositeVolume() {
        val target = when {
            isMuted -> 0f
            isDuckingForDj -> (0.24f * sleepFadeMultiplier).coerceIn(0.05f, 1f)
            else -> (sleepFadeMultiplier * crossfadeMultiplier).coerceIn(0f, 1f)
        }
        player.volume = target
        webEngine.setVolume(target)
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

    /**
     * High-precision 120ms progress ticker tightly coupled to real ExoPlayer audio output:
     * - Stays pinned at startPositionMs (e.g. 0:00) until audio genuinely starts playing.
     * - Freezes immediately during slow-network buffering so lyrics NEVER drift ahead of the audio.
     */
    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                if (!webEngine.isActive()) {
                    val pbState = player.playbackState
                    val rawPlaying = player.isPlaying
                    val buffering = pbState == Player.STATE_BUFFERING ||
                        (player.playWhenReady && pbState == Player.STATE_IDLE && player.mediaItemCount > 0)
                    val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                    val now = System.currentTimeMillis()
                    val playing = if (!rawPlaying && desiredPlayState && now < desiredPlayGraceUntilMs) true else rawPlaying

                    if (rawPlaying && pbState == Player.STATE_READY) {
                        hasAudioStartedForCurrentItem = true
                    }

                    val rawPos = player.currentPosition.coerceAtLeast(0L)
                    val pos = when {
                        !hasAudioStartedForCurrentItem -> lastFrozenPosMs
                        pendingExoSeekMs >= 0L && now < exoSeekLockUntilMs -> {
                            if (abs(rawPos - pendingExoSeekMs) <= 2_200L) {
                                pendingExoSeekMs = -1L
                                lastFrozenPosMs = rawPos
                                rawPos
                            } else {
                                pendingExoSeekMs
                            }
                        }
                        buffering || !rawPlaying -> lastFrozenPosMs
                        else -> {
                            pendingExoSeekMs = -1L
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

                    updateMediaSessionPlayback(playing, buffering, pos, force = false)
                    onProgressUpdate?.invoke(pos, dur, playing, buffering)
                }
                delay(120L)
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
        releaseLocks()
        adaptiveAudio.release()
        webEngine.release()
        MediaPillBridge.mediaSessionToken = null
        MediaPillBridge.stop(context)
        runCatching { mediaSession?.isActive = false; mediaSession?.release(); mediaSession = null }
    }

    private fun initTts() {
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                ttsReady = (status == TextToSpeech.SUCCESS)
                if (ttsReady) {
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            mainHandler.post {
                                isDuckingForDj = true
                                applyCompositeVolume()
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            mainHandler.post {
                                isDuckingForDj = false
                                applyCompositeVolume()
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            mainHandler.post {
                                isDuckingForDj = false
                                applyCompositeVolume()
                            }
                        }
                    })
                }
            }
        }
    }

    fun attachWebView(container: FrameLayout) = webEngine.attachTo(container)

    fun getCapturedStreams(videoId: String): List<CapturedMediaStream> = webEngine.getCapturedStreams(videoId)

    fun prewarmNextTrackDiskCache(track: Track, resolved: ResolvedStreams) {
        if (resolved.isOffline || track.source != StreamSource.YOUTUBE) return
        scope.launch(Dispatchers.IO) {
            PlaybackDiskManager.prewarmTrackHeadOnDisk(
                context = context,
                trackId = track.id,
                audioUrl = resolved.audioUrl,
                userAgent = resolved.userAgent,
                cookie = resolved.cookie
            )
        }
    }

    fun playResolved(
        resolved: ResolvedStreams,
        track: Track,
        videoMode: Boolean = false,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true
    ) {
        webEngine.stopAndDeactivate()
        lastWebPlaying = false
        hasAudioStartedForCurrentItem = false
        lastFrozenPosMs = startPositionMs.coerceAtLeast(0L)
        desiredPlayState = autoPlay
        desiredPlayGraceUntilMs = if (autoPlay) System.currentTimeMillis() + 2_200L else 0L
        crossfadeTriggeredForMediaId = ""
        pendingExoSeekMs = if (startPositionMs > 0L) startPositionMs else -1L
        exoSeekLockUntilMs = if (startPositionMs > 0L) System.currentTimeMillis() + 2_000L else 0L
        updateMediaSessionMetadata(track)
        val isLocalUri = resolved.audioUrl.startsWith("file:") || resolved.audioUrl.startsWith("content:")
        val cacheKey = PlaybackDiskManager.cacheKeyFor(track.id, resolved.audioUrl)

        val mediaSourceFactory = if (isLocalUri && !videoMode) {
            DefaultMediaSourceFactory(DefaultDataSource.Factory(context.applicationContext))
        } else {
            val dsFactory = PlaybackDiskManager.buildCacheDataSourceFactory(context, resolved.userAgent, resolved.cookie)
            DefaultMediaSourceFactory(dsFactory)
        }

        val meta = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .build()

        val audioItemBuilder = MediaItem.Builder()
            .setUri(resolved.audioUrl)
            .setMediaId(track.id)
            .setMediaMetadata(meta)
        if (!isLocalUri) audioItemBuilder.setCustomCacheKey(cacheKey)
        val audioItem = audioItemBuilder.build()

        val finalSource = if (videoMode && !resolved.videoOnlyUrl.isNullOrBlank()) {
            val videoItem = MediaItem.Builder()
                .setUri(resolved.videoOnlyUrl)
                .setCustomCacheKey("${cacheKey}_vid")
                .build()
            MergingMediaSource(
                mediaSourceFactory.createMediaSource(videoItem),
                mediaSourceFactory.createMediaSource(audioItem)
            )
        } else if (videoMode && !resolved.videoUrl.isNullOrBlank()) {
            val muxedItem = MediaItem.Builder()
                .setUri(resolved.videoUrl)
                .setMediaId(track.id)
                .setMediaMetadata(meta)
                .build()
            mediaSourceFactory.createMediaSource(muxedItem)
        } else {
            mediaSourceFactory.createMediaSource(audioItem)
        }

        player.setMediaSource(finalSource)
        player.playbackParameters = PlaybackParameters(currentSettings.playbackSpeed)
        if (startPositionMs > 0L) player.seekTo(startPositionMs)
        val cfSec = effectiveCrossfadeSec()
        if (autoPlay && cfSec > 0 && startPositionMs == 0L && !track.isPodcastOrAudiobook) {
            startFadeInIfNeeded((cfSec * 450L).coerceAtMost(2500L))
        } else {
            crossfadeMultiplier = 1f
            applyCompositeVolume()
        }
        player.prepare()
        player.playWhenReady = autoPlay
        if (autoPlay) player.play()
        attachAudioEffects()
        updateMediaSessionPlayback(autoPlay, isBuffering = true, posMs = startPositionMs, force = true)
        if (autoPlay) acquireLocksIfAllowed()
    }

    fun seamlessSwitchVideoMode(resolved: ResolvedStreams, track: Track, toVideo: Boolean, startPositionMs: Long) {
        playResolved(resolved, track, videoMode = toVideo, startPositionMs = startPositionMs, autoPlay = true)
    }

    fun playViaWebEngine(videoId: String, startAtMs: Long, title: String, artist: String) {
        runCatching { player.stop(); player.clearMediaItems() }
        hasAudioStartedForCurrentItem = false
        lastFrozenPosMs = startAtMs.coerceAtLeast(0L)
        desiredPlayState = true
        desiredPlayGraceUntilMs = System.currentTimeMillis() + 3_200L
        lastWebPlaying = true
        crossfadeTriggeredForMediaId = ""
        pendingExoSeekMs = -1L
        crossfadeMultiplier = 1f
        webEngine.setPlaybackRate(currentSettings.playbackSpeed)
        webEngine.updateWebDsp(currentSettings, adaptiveAudio.state.value.detectedType)
        applyCompositeVolume()
        updateMediaSessionPlayback(isPlaying = true, isBuffering = true, posMs = startAtMs, force = true)
        webEngine.loadVideo(videoId, startAtMs, title, artist)
        acquireLocksIfAllowed()
    }

    fun setMuted(muted: Boolean) {
        isMuted = muted
        applyCompositeVolume()
    }

    fun togglePlayPause(onNeedRetry: () -> Unit = {}) {
        setPlaying(!isCurrentlyPlaying(), onNeedRetry)
    }

    fun setPlaying(playing: Boolean, onNeedRetry: () -> Unit = {}) {
        desiredPlayState = playing
        desiredPlayGraceUntilMs = if (playing) System.currentTimeMillis() + 1_800L else 0L

        if (webEngine.isActive()) {
            if (playing) {
                webEngine.play()
                acquireLocksIfAllowed()
            } else {
                webEngine.pause()
                releaseLocks()
            }
            lastWebPlaying = playing
            updateMediaSessionPlayback(playing, false, webEngine.currentPositionMs(), force = true)
            return
        }

        if (playing) {
            runCatching { mediaSession?.isActive = true }
            when {
                player.mediaItemCount == 0 -> {
                    onNeedRetry()
                    return
                }
                player.playbackState == Player.STATE_IDLE -> {
                    player.prepare()
                    player.playWhenReady = true
                    player.play()
                }
                player.playbackState == Player.STATE_ENDED -> {
                    lastFrozenPosMs = 0L
                    player.seekTo(0L)
                    player.playWhenReady = true
                    player.play()
                }
                else -> {
                    player.playWhenReady = true
                    player.play()
                }
            }
            attachAudioEffects()
            acquireLocksIfAllowed()
            updateMediaSessionPlayback(true, false, if (hasAudioStartedForCurrentItem) player.currentPosition.coerceAtLeast(0L) else lastFrozenPosMs, force = true)
        } else {
            player.playWhenReady = false
            player.pause()
            releaseLocks()
            updateMediaSessionPlayback(false, false, if (hasAudioStartedForCurrentItem) player.currentPosition.coerceAtLeast(0L) else lastFrozenPosMs, force = true)
        }
    }

    fun seekTo(ms: Long) {
        val clamped = ms.coerceAtLeast(0L)
        lastFrozenPosMs = clamped
        if (webEngine.isActive()) {
            webEngine.seekTo(clamped)
            updateMediaSessionPlayback(isCurrentlyPlaying(), false, clamped, force = true)
        } else {
            val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            val safeTarget = if (dur > 2_000L && clamped >= dur - 600L) (dur - 800L).coerceAtLeast(0L) else clamped
            lastFrozenPosMs = safeTarget
            pendingExoSeekMs = safeTarget
            exoSeekLockUntilMs = System.currentTimeMillis() + 2_000L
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

    fun applySettings(settings: AppSettings) {
        currentSettings = settings
        player.playbackParameters = PlaybackParameters(settings.playbackSpeed)
        webEngine.setPlaybackRate(settings.playbackSpeed)
        PlaybackDiskManager.setLimitMb(context, settings.playbackDiskLimitMb)
        if (!settings.enableTopMediaPill) {
            MediaPillBridge.stop(context)
        }
        adaptiveAudio.updateSettings(settings)
        webEngine.updateWebDsp(settings, adaptiveAudio.state.value.detectedType)
        attachAudioEffects()
    }

    private fun attachAudioEffects() {
        val sessionId = player.audioSessionId
        adaptiveAudio.attachToSession(if (sessionId == C.AUDIO_SESSION_ID_UNSET) 0 else sessionId, currentSettings)
    }

    fun speakDjAnnouncement(text: String, isEn: Boolean, forceAllow: Boolean = false) {
        if (!forceAllow && !currentSettings.djVoiceEnabled) return
        if (!ttsReady || text.isBlank()) return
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
            setPlaying(false)
            sleepFadeMultiplier = 1f
            applyCompositeVolume()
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
