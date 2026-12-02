package com.sonify.app

import android.graphics.Color as AndroidColor
import android.view.View
import android.webkit.WebResourceResponse
import android.widget.FrameLayout
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import java.io.ByteArrayInputStream

/**
 * Dedicated 3-Layer YouTube UI & End-Screen Chrome Shield:
 * Layer 1 (Network): Blocks ads, YouTube captions (/api/timedtext), end-screen cards & annotations.
 * Layer 2 (DOM/CSS): Forces dark canvas, breaks ancestor transforms/containment, hides scrollbars & bleeds <video> edge-to-edge.
 * Layer 3 (Compose + Native LTR FrameLayout): Zero white side bars, zero RTL shift, zero YouTube chrome.
 */
object YouTubeChromeShield {

    private val blockedUrlPatterns = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "pagead2.",
        "/api/stats/ads",
        "/pagead/",
        "adservice.google",
        "/api/timedtext",
        "annotations_invideo",
        "endscreen",
        "iv_load_policy",
        "/youtubei/v1/next",
        "cards_teaser"
    )

    fun shouldBlockRequest(url: String): Boolean {
        if (url.isBlank()) return false
        // Never block actual media playback streams on googlevideo.com
        if (url.contains("googlevideo.com/videoplayback", ignoreCase = true)) return false
        return blockedUrlPatterns.any { url.contains(it, ignoreCase = true) }
    }

    fun emptyBlockedResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    fun buildSetObjectFitJs(cover: Boolean): String {
        val fit = if (cover) "cover" else "contain"
        return """
            (function() {
              window.__sonifyObjectFit = '$fit';
              var v = document.querySelector('video');
              if (v) { v.style.setProperty('object-fit', '$fit', 'important'); }
            })();
        """.trimIndent()
    }

    fun buildCleanupShieldJs(): String =
        "if(window.__sonifyShieldDebounce){clearTimeout(window.__sonifyShieldDebounce);window.__sonifyShieldDebounce=null;}" +
            "if(window.__sonifyShieldPoller){clearInterval(window.__sonifyShieldPoller);window.__sonifyShieldPoller=null;}" +
            "if(window.__sonifyShieldObserver){try{window.__sonifyShieldObserver.disconnect();}catch(e){}window.__sonifyShieldObserver=null;}"

    /**
     * Complete CSS + throttled MutationObserver script injected into m.youtube.com so ONLY the raw <video>
     * frames render full-bleed on a pure #000 dark canvas — zero white right-edge strip, zero chrome, low CPU.
     */
    fun buildCleanChromeCssAndObserverJs(objectFitCover: Boolean = false): String {
        val fit = if (objectFitCover) "cover" else "contain"
        return """
            (function() {
              window.__sonifyObjectFit = '$fit';
              function buildCss() {
                var f = window.__sonifyObjectFit || '$fit';
                return ':root { color-scheme: dark !important; background:#000 !important; background-color:#000 !important; } ' +
                  '*, *::before, *::after { box-sizing:border-box !important; } ' +
                  '::-webkit-scrollbar { display:none !important; width:0 !important; height:0 !important; background:#000 !important; } ' +
                  'html, body, ytm-app, #app, #player-container-id, #player, .player-container, .player-size, ' +
                  '.html5-video-player, .html5-video-container, ytm-watch { ' +
                  '  background:#000 !important; background-color:#000 !important; direction:ltr !important; ' +
                  '  overflow:hidden !important; margin:0 !important; padding:0 !important; border:0 !important; ' +
                  '  width:100vw !important; max-width:none !important; height:100vh !important; max-height:none !important; ' +
                  '  transform:none !important; contain:none !important; filter:none !important; perspective:none !important; ' +
                  '  scrollbar-width:none !important; pointer-events:none !important; } ' +
                  'body > *:not(#player-container-id):not(ytm-app) { display:none !important; } ' +
                  'ytm-mobile-topbar-renderer, header, .watch-below-the-player, ytm-watch-metadata, ytm-item-section-renderer, ' +
                  'ytm-single-column-watch-next-results-renderer, .related-chips-slot-wrapper, ytm-promoted-sparkles-web-renderer, ' +
                  '.player-controls-overlay, .player-controls-background, .player-controls-content, .player-controls-top, ' +
                  '.player-controls-bottom, .player-controls-middle, .icon-button, .ytp-chrome-top, .ytp-chrome-bottom, ' +
                  '.ytp-gradient-top, .ytp-gradient-bottom, .ytp-watermark, .ytp-pause-overlay, .ytp-cued-thumbnail-overlay, ' +
                  '.ytp-spinner, .ytp-bezel, .ytp-bezel-text-wrapper, .ytp-endscreen-content, .ytp-endscreen-previous, .ytp-endscreen-next, ' +
                  '.ytp-ce-element, .ytp-ce-video, .ytp-ce-playlist, .ytp-ce-channel, .ytp-ce-covering-overlay, .ytp-ce-shadow, ' +
                  '.ytp-ce-size-1280, .ytp-ce-size-853, .ytp-ce-size-640, .ytp-cards-teaser, .ytp-cards-button, .ytp-suggested-action, ' +
                  '.ytp-paid-content-overlay, .ytm-autonav-bar, .ytm-autonav-toggle-button-container, .ytm-endscreen-overlay, ' +
                  '.ytp-caption-window-container, .caption-window, .captions-text, .ytp-caption-segment, ' +
                  'ytm-pivot-bar-renderer, .mobile-topbar-header, .ytp-unmute, .ytp-large-play-button, .ytp-title, ' +
                  '.ytp-youtube-button, .ytp-watch-later-button, .ytp-share-button, .ytp-overflow-button, .ytp-impression-link, ' +
                  '.ytp-scroll-min, .ytp-show-cards-title, .branding-img-container, .iv-branding, .annotation, ' +
                  'ytm-custom-control, .player-size-toggle, .ytm-bottom-sheet-overlay, c3-overlay, .c3-material-button-button, ' +
                  '.ytp-autonav-endscreen-upnext-container, .ytp-upnext, .ytm-player-endscreen { ' +
                  '  display:none !important; opacity:0 !important; visibility:hidden !important; width:0 !important; height:0 !important; pointer-events:none !important; } ' +
                  'video, .html5-main-video { ' +
                  '  position:fixed !important; top:-4px !important; left:-4px !important; right:-4px !important; bottom:-4px !important; ' +
                  '  width:calc(100vw + 8px) !important; min-width:calc(100vw + 8px) !important; max-width:none !important; ' +
                  '  height:calc(100vh + 8px) !important; min-height:calc(100vh + 8px) !important; max-height:none !important; ' +
                  '  margin:0 !important; padding:0 !important; border:0 !important; transform:none !important; ' +
                  '  object-fit:' + f + ' !important; background:#000 !important; z-index:2147483647 !important; ' +
                  '  pointer-events:none !important; visibility:visible !important; opacity:1 !important; }';
              }

              function scrubDom() {
                if (window.__sonifyScrubbing) return;
                window.__sonifyScrubbing = true;
                try {
                  if (document.documentElement) {
                    document.documentElement.style.setProperty('background', '#000', 'important');
                    document.documentElement.style.setProperty('background-color', '#000', 'important');
                    document.documentElement.style.setProperty('overflow', 'hidden', 'important');
                    if (document.documentElement.getAttribute('dir') !== 'ltr') document.documentElement.setAttribute('dir', 'ltr');
                    if (document.documentElement.getAttribute('dark') !== 'true') document.documentElement.setAttribute('dark', 'true');
                  }
                  if (document.body) {
                    document.body.style.setProperty('background', '#000', 'important');
                    document.body.style.setProperty('background-color', '#000', 'important');
                    document.body.style.setProperty('overflow', 'hidden', 'important');
                    document.body.style.setProperty('margin', '0', 'important');
                    document.body.style.setProperty('padding', '0', 'important');
                  }

                  var cssText = buildCss();
                  var st = document.getElementById('__sonifyCleanCss');
                  if (!st) {
                    st = document.createElement('style');
                    st.id = '__sonifyCleanCss';
                    (document.head || document.documentElement).appendChild(st);
                  }
                  if (st.textContent !== cssText) st.textContent = cssText;

                  var vids = document.querySelectorAll('video');
                  for (var i = 0; i < vids.length; i++) {
                    var v = vids[i];
                    v.controls = false;
                    v.removeAttribute('controls');
                    v.style.setProperty('position', 'fixed', 'important');
                    v.style.setProperty('left', '-4px', 'important');
                    v.style.setProperty('top', '-4px', 'important');
                    v.style.setProperty('width', 'calc(100vw + 8px)', 'important');
                    v.style.setProperty('height', 'calc(100vh + 8px)', 'important');
                    v.style.setProperty('object-fit', window.__sonifyObjectFit || '$fit', 'important');
                    v.style.setProperty('background', '#000', 'important');
                    if (v.textTracks) {
                      for (var t = 0; t < v.textTracks.length; t++) {
                        try { v.textTracks[t].mode = 'disabled'; } catch(e) {}
                      }
                    }
                  }

                  var trash = document.querySelectorAll(
                    '.ytp-ce-element, .ytp-endscreen-content, .ytp-caption-window-container, .caption-window, ' +
                    '.ytp-pause-overlay, .ytp-cards-teaser, .ytp-watermark, .iv-branding, .ytm-endscreen-overlay, .player-controls-overlay'
                  );
                  for (var j = 0; j < trash.length; j++) {
                    try { trash[j].remove(); } catch(e) {}
                  }
                } finally {
                  window.__sonifyScrubbing = false;
                }
              }

              function scheduleScrub() {
                if (window.__sonifyShieldDebounce) return;
                window.__sonifyShieldDebounce = setTimeout(function() {
                  window.__sonifyShieldDebounce = null;
                  scrubDom();
                }, 140);
              }

              scrubDom();
              if (!window.__sonifyShieldObserver && document.documentElement) {
                window.__sonifyShieldObserver = new MutationObserver(function() { scheduleScrub(); });
                window.__sonifyShieldObserver.observe(document.documentElement, { childList: true, subtree: true });
              }
              if (!window.__sonifyShieldPoller) {
                window.__sonifyShieldPoller = setInterval(scrubDom, 1200);
              }
            })();
        """.trimIndent()
    }
}

/**
 * Clean Compose surface for WebView video fallback with zero visible YouTube UI chrome or white side edges.
 * Supports both Now Playing (16:9 / clean contain) and Full-Screen Vertical Song Samples (cover).
 */
@Composable
fun CleanYouTubeWebVideoSurface(
    track: Track,
    isPlaying: Boolean,
    isBusy: Boolean,
    isFullscreen: Boolean,
    onAttachWebView: (FrameLayout) -> Unit,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") fillScreen: Boolean = false,
    showOverlayIndicators: Boolean = true
) {
    var hasRevealedOnce by remember(track.id) { mutableStateOf(false) }

    LaunchedEffect(track.id, isPlaying, isBusy) {
        if (isPlaying && !isBusy) {
            if (!hasRevealedOnce) delay(650L)
            hasRevealedOnce = true
        }
    }

    val hideVideoNow = !hasRevealedOnce || (isBusy && !isPlaying)
    val veilAlpha by animateFloatAsState(
        targetValue = if (hideVideoNow) 1f else 0f,
        animationSpec = tween(durationMillis = if (hideVideoNow) 120 else 280),
        label = "yt_shield_veil"
    )

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = modifier
                .clipToBounds()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        layoutDirection = View.LAYOUT_DIRECTION_LTR
                        setBackgroundColor(AndroidColor.BLACK)
                        clipChildren = true
                        clipToPadding = true
                        isHorizontalScrollBarEnabled = false
                        isVerticalScrollBarEnabled = false
                        overScrollMode = View.OVER_SCROLL_NEVER
                    }.also(onAttachWebView)
                },
                update = { frame ->
                    if (frame.layoutDirection != View.LAYOUT_DIRECTION_LTR) {
                        frame.layoutDirection = View.LAYOUT_DIRECTION_LTR
                    }
                    // Only re-attach when this container doesn't currently hold the WebView (avoids 12x/sec redundant posts!)
                    if (frame.childCount == 0) {
                        onAttachWebView(frame)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            // Smooth artwork veil ONLY until first clean playback frame arrives (zero flicker!)
            if (veilAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(veilAlpha)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    ArtworkImage(track.artworkUrl, track.title, Modifier.fillMaxSize(), trackId = track.id, targetSizePx = 360)
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.44f)))
                    if (showOverlayIndicators && isBusy) {
                        CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 3.dp)
                    }
                }
            }

            // Clean pause indicator directly over the paused inline video frame (skipped in fullscreen where Layer 4 HUD owns controls)
            if (showOverlayIndicators && !isFullscreen && hasRevealedOnce && !isPlaying && !isBusy) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.28f)),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.72f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = "Play",
                            tint = SpotifyWhite,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }

            // Transparent touch interceptor blocks all clicks from ever reaching YouTube's player UI
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onTogglePlayPause
                    )
            )
        }
    }
}
