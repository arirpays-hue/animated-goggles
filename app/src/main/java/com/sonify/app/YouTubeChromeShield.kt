package com.sonify.app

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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import java.io.ByteArrayInputStream

/**
 * Dedicated 3-Layer YouTube UI & End-Screen Chrome Shield:
 * Layer 1 (Network): Blocks ads, YouTube captions (/api/timedtext), end-screen cards & annotations.
 * Layer 2 (DOM/CSS): Strips 100% of YouTube controls, titles, watermarks, endscreen cards & disables textTracks.
 * Layer 3 (Compose): Clean full-bleed video surface with zero YouTube overlays or pause chrome.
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
        "/api/timedtext",           // Blocks YouTube embedded captions ("WHEN I SEE YOU AGAIN")
        "annotations_invideo",      // Blocks end-screen cards & subscribe bubbles
        "endscreen",                // Blocks YouTube end-screen modules
        "iv_load_policy",
        "/youtubei/v1/next",        // Blocks related-video shelf & endscreen suggestions on watch page
        "cards_teaser"
    )

    fun shouldBlockRequest(url: String): Boolean {
        if (url.isBlank()) return false
        return blockedUrlPatterns.any { url.contains(it, ignoreCase = true) }
    }

    fun emptyBlockedResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    /**
     * Complete CSS + MutationObserver script injected into m.youtube.com so ONLY the raw <video>
     * frames render — zero controls, zero titles, zero end-screen cards, zero captions, zero watermarks.
     */
    fun buildCleanChromeCssAndObserverJs(): String = """
        (function() {
          var cssText =
            'html, body { background:#000 !important; overflow:hidden !important; margin:0 !important; padding:0 !important; width:100% !important; height:100% !important; pointer-events:none !important; } ' +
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
            '  position:fixed !important; inset:0 !important; top:0 !important; left:0 !important; ' +
            '  width:100vw !important; height:100vh !important; object-fit:contain !important; ' +
            '  background:#000 !important; z-index:2147483647 !important; pointer-events:none !important; visibility:visible !important; opacity:1 !important; }';

          function scrubDom() {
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
          }

          scrubDom();
          if (!window.__sonifyShieldObserver && document.documentElement) {
            window.__sonifyShieldObserver = new MutationObserver(function() { scrubDom(); });
            window.__sonifyShieldObserver.observe(document.documentElement, { childList: true, subtree: true });
          }
          if (!window.__sonifyShieldPoller) {
            window.__sonifyShieldPoller = setInterval(scrubDom, 450);
          }
        })();
    """.trimIndent()
}

/**
 * Clean Compose surface for WebView video fallback with zero visible YouTube UI chrome.
 * Automatically covers buffering, paused states, and initial handoff with smooth album art veil.
 */
@Composable
fun CleanYouTubeWebVideoSurface(
    track: Track,
    isPlaying: Boolean,
    isBusy: Boolean,
    isFullscreen: Boolean,
    onAttachWebView: (FrameLayout) -> Unit,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier
) {
    var readyToReveal by remember(track.id) { mutableStateOf(false) }

    LaunchedEffect(track.id, isPlaying, isBusy) {
        if (isPlaying && !isBusy) {
            delay(1100L)
            readyToReveal = true
        } else {
            readyToReveal = false
        }
    }

    val hideVideoNow = !readyToReveal || !isPlaying || isBusy
    val veilAlpha by animateFloatAsState(
        targetValue = if (hideVideoNow) 1f else 0f,
        animationSpec = tween(durationMillis = if (hideVideoNow) 0 else 260),
        label = "yt_shield_veil"
    )

    Box(
        modifier = modifier
            .clipToBounds()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            factory = { ctx -> FrameLayout(ctx).also(onAttachWebView) },
            update = { onAttachWebView(it) },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // Slight 1.03x overscan trims any 1px browser edge artifacts cleanly
                    scaleX = 1.03f
                    scaleY = 1.03f
                }
        )

        if (veilAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(veilAlpha)
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                ArtworkImage(track.artworkUrl, track.title, Modifier.fillMaxSize())
                Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.44f)))
                if (isBusy) {
                    CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 3.dp)
                } else if (!isPlaying) {
                    Box(
                        modifier = Modifier
                            .size(if (isFullscreen) 68.dp else 56.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.72f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = "Play",
                            tint = SpotifyWhite,
                            modifier = Modifier.size(if (isFullscreen) 40.dp else 34.dp)
                        )
                    }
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
