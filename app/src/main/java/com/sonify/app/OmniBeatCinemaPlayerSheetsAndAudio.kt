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

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Guarantees that exiting any Cinema / Offline / Series player ALWAYS restores
 * app portrait orientation, visible system bars, brightness, and insets cleanly,
 * overriding late WebView fullscreen / player DisposableEffect races.
 */
internal object OmniBeatCinemaOrientationGuard {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val activePlayers = AtomicInteger(0)
    private val pendingRestores = mutableListOf<Runnable>()

    fun onPlayerEntered() {
        activePlayers.incrementAndGet()
        cancelPendingRestores()
    }

    fun onPlayerExited(activity: Activity?) {
        val remaining = activePlayers.decrementAndGet().coerceAtLeast(0)
        if (remaining == 0) {
            activePlayers.set(0)
            schedulePortraitRestore(activity, checkActivePlayers = true)
        }
    }

    fun forceRestoreAppPortrait(activity: Activity?) {
        if (activity == null || activity.isFinishing || activity.isDestroyed) return
        activePlayers.set(0)
        schedulePortraitRestore(activity, checkActivePlayers = false)
    }

    private fun cancelPendingRestores() {
        synchronized(pendingRestores) {
            pendingRestores.forEach { mainHandler.removeCallbacks(it) }
            pendingRestores.clear()
        }
    }

    private fun schedulePortraitRestore(activity: Activity?, checkActivePlayers: Boolean) {
        if (activity == null || activity.isFinishing || activity.isDestroyed) return
        val actRef = java.lang.ref.WeakReference(activity)
        applyPortraitAndSystemUi(activity)
        cancelPendingRestores()

        val delays = longArrayOf(0L, 140L, 350L)
        synchronized(pendingRestores) {
            for (d in delays) {
                val r = Runnable {
                    val act = actRef.get() ?: return@Runnable
                    if (!checkActivePlayers || activePlayers.get() == 0) {
                        applyPortraitAndSystemUi(act)
                    }
                }
                pendingRestores.add(r)
                if (d == 0L) mainHandler.post(r) else mainHandler.postDelayed(r, d)
            }
        }
    }

    private fun applyPortraitAndSystemUi(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        runCatching {
            val win = activity.window ?: return@runCatching
            win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            @Suppress("DEPRECATION")
            win.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)

            val lp = win.attributes
            if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                win.attributes = lp
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                win.insetsController?.let { ic ->
                    ic.show(WindowInsets.Type.systemBars())
                    ic.systemBarsBehavior = WindowInsetsController.BEHAVIOR_DEFAULT
                }
            } else {
                @Suppress("DEPRECATION")
                val decor = win.decorView
                @Suppress("DEPRECATION")
                decor.systemUiVisibility = decor.systemUiVisibility and (
                    android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                        android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        android.view.View.SYSTEM_UI_FLAG_IMMERSIVE or
                        android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    ).inv()
            }

            if (activity.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            win.decorView.requestApplyInsets()
        }
    }
}

internal fun formatCinemaTime(sec: Long): String {
    val s = sec.coerceAtLeast(0L)
    val h = s / 3600L
    val m = (s % 3600L) / 60L
    val rem = s % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, rem) else "%02d:%02d".format(m, rem)
}

internal fun formatEstimatedEndTime(remainingSec: Long, speed: Float): String {
    if (remainingSec <= 15L) return ""
    val effSec = (remainingSec / speed.coerceIn(0.5f, 2.5f)).toLong()
    val cal = java.util.Calendar.getInstance()
    cal.add(java.util.Calendar.SECOND, effSec.coerceAtMost(86_400L).toInt())
    return "%02d:%02d".format(
        cal.get(java.util.Calendar.HOUR_OF_DAY),
        cal.get(java.util.Calendar.MINUTE)
    )
}

private fun isHeadphoneAudioDeviceType(type: Int): Boolean {
    if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
        type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
        type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
        type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
        type == AudioDeviceInfo.TYPE_USB_DEVICE
    ) return true
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && type == AudioDeviceInfo.TYPE_USB_HEADSET) return true
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && type == AudioDeviceInfo.TYPE_HEARING_AID) return true
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
    ) return true
    return false
}

private fun detectConnectedHeadphoneLabel(am: AudioManager?): String? {
    if (am == null) return null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val outputs = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull().orEmpty()
        val hp = outputs.firstOrNull { isHeadphoneAudioDeviceType(it.type) }
        if (hp != null) {
            val rawName = hp.productName?.toString()?.trim().orEmpty()
            return rawName.takeIf { it.isNotBlank() && !it.equals("android", true) } ?: "Headphones"
        }
    }
    @Suppress("DEPRECATION")
    val legacyConnected = runCatching { am.isBluetoothA2dpOn || am.isWiredHeadsetOn || am.isBluetoothScoOn }.getOrDefault(false)
    return if (legacyConnected) "Headphones" else null
}

/**
 * Full Headphone Gestures & Smart Audio Controller (Bluetooth TWS + Wired + USB-C Headsets):
 * - Zero-reflection MediaSession.Callback interception (works cleanly across Android/HyperOS/Samsung & WebViews!)
 * - Periodic MediaSession keepalive heartbeat so Chromium WebView or background music apps cannot steal media buttons
 * - ACTION_AUDIO_BECOMING_NOISY: auto-pause immediately when headphones disconnect
 * - AudioDeviceCallback (API 23+): live headphone connection indicator + optional auto-resume on reconnect
 * - Clean AudioFocus management without self-pausing WebView embeds
 */
@Composable
internal fun CinemaHeadphoneMediaSessionEffect(
    title: String,
    isPlaying: Boolean,
    currentPosSec: Long,
    durationSec: Long,
    playbackSpeed: Float,
    displayPrefs: CinemaDisplayPrefs,
    isEn: Boolean,
    isWebViewStage: Boolean = false,
    hasDirectVideoState: Boolean = true,
    isMuted: Boolean = false,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onNextServer: (() -> Unit)?,
    onToggleSubtitles: () -> Unit,
    onToggleMute: () -> Unit,
    onHeadphoneHudMessage: (String, ImageVector) -> Unit,
    onConnectedHeadphoneChanged: (String?) -> Unit
) {
    val context = LocalContext.current
    val hostActivity = remember(context) { context.findActivity() }
    val appCtx = remember(context) { context.applicationContext }
    var isHostResumed by remember { mutableStateOf(true) }

    val latestTitle by rememberUpdatedState(title)
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestPosSec by rememberUpdatedState(currentPosSec)
    val latestDurSec by rememberUpdatedState(durationSec)
    val latestSpeed by rememberUpdatedState(playbackSpeed)
    val latestPrefs by rememberUpdatedState(displayPrefs)
    val latestIsEn by rememberUpdatedState(isEn)
    val latestIsWebViewStage by rememberUpdatedState(isWebViewStage)
    val latestHasDirectVideoState by rememberUpdatedState(hasDirectVideoState)
    val latestIsMuted by rememberUpdatedState(isMuted)
    val latestOnPlay by rememberUpdatedState(onPlay)
    val latestOnPause by rememberUpdatedState(onPause)
    val latestOnToggle by rememberUpdatedState(onTogglePlayPause)
    val latestOnSeekBy by rememberUpdatedState(onSeekBy)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    val latestOnNextServer by rememberUpdatedState(onNextServer)
    val latestOnToggleSubs by rememberUpdatedState(onToggleSubtitles)
    val latestOnToggleMute by rememberUpdatedState(onToggleMute)
    val latestOnHud by rememberUpdatedState(onHeadphoneHudMessage)
    val latestOnDeviceChanged by rememberUpdatedState(onConnectedHeadphoneChanged)

    val mediaSessionRef = remember { mutableStateOf<MediaSession?>(null) }

    fun executeDoubleTapAction() {
        val prefs = latestPrefs
        if (!prefs.headphoneGesturesEnabled) return
        val en = latestIsEn
        when (prefs.headphoneDoubleTapAction) {
            HeadphoneDoubleTapAction.SKIP_FORWARD -> {
                latestOnSeekBy(prefs.seekStepSec)
                latestOnHud(if (en) "Headset • +${prefs.seekStepSec}s" else "אוזניות • +${prefs.seekStepSec}s", Icons.Rounded.FastForward)
            }
            HeadphoneDoubleTapAction.SKIP_30S -> {
                latestOnSeekBy(30L)
                latestOnHud(if (en) "Headset • +30s" else "אוזניות • +30s", Icons.Rounded.FastForward)
            }
            HeadphoneDoubleTapAction.SKIP_INTRO -> {
                val introSec = prefs.skipIntroSec
                latestOnSeekBy(introSec)
                latestOnHud(if (en) "Headset • Skip Intro (+${introSec}s)" else "אוזניות • דילוג פתיח (+${introSec}s)", Icons.Rounded.SkipNext)
            }
            HeadphoneDoubleTapAction.NEXT_SERVER -> {
                val switcher = latestOnNextServer
                if (switcher != null) {
                    switcher()
                    latestOnHud(if (en) "Headset • Switching Server" else "אוזניות • מחליף שרת", Icons.Rounded.Dns)
                } else {
                    latestOnSeekBy(prefs.seekStepSec)
                    latestOnHud(if (en) "Headset • +${prefs.seekStepSec}s" else "אוזניות • +${prefs.seekStepSec}s", Icons.Rounded.FastForward)
                }
            }
            HeadphoneDoubleTapAction.NONE -> Unit
        }
    }

    fun executeTripleTapAction() {
        val prefs = latestPrefs
        if (!prefs.headphoneGesturesEnabled) return
        val en = latestIsEn
        when (prefs.headphoneTripleTapAction) {
            HeadphoneTripleTapAction.SKIP_BACKWARD -> {
                latestOnSeekBy(-prefs.seekStepSec)
                latestOnHud(if (en) "Headset • -${prefs.seekStepSec}s" else "אוזניות • -${prefs.seekStepSec}s", Icons.Rounded.FastRewind)
            }
            HeadphoneTripleTapAction.REPLAY_15S -> {
                latestOnSeekBy(-15L)
                latestOnHud(if (en) "Headset • -15s" else "אוזניות • -15s", Icons.Rounded.FastRewind)
            }
            HeadphoneTripleTapAction.TOGGLE_SUBTITLES -> {
                latestOnToggleSubs()
                latestOnHud(if (en) "Headset • Subtitles Toggled" else "אוזניות • כתוביות הוחלפו", Icons.Rounded.Subtitles)
            }
            HeadphoneTripleTapAction.TOGGLE_MUTE -> {
                latestOnToggleMute()
                latestOnHud(if (en) "Headset • Mute Toggled" else "אוזניות • השתקת שמע", Icons.Rounded.VolumeOff)
            }
            HeadphoneTripleTapAction.NONE -> Unit
        }
    }

    fun buildPlaybackState(playing: Boolean, posSec: Long, speed: Float): PlaybackState {
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_FAST_FORWARD or
            PlaybackState.ACTION_REWIND or
            PlaybackState.ACTION_SEEK_TO
        val stateCode = if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        return PlaybackState.Builder()
            .setActions(actions)
            .setState(stateCode, (posSec * 1000L).coerceAtLeast(0L), if (playing) speed else 0f)
            .build()
    }

    fun isLivePlaybackActive(am: AudioManager?): Boolean {
        return when {
            !latestIsWebViewStage || latestHasDirectVideoState -> latestIsPlaying
            !latestIsMuted && am != null -> runCatching { am.isMusicActive }.getOrDefault(latestIsPlaying)
            else -> latestIsPlaying
        }
    }

    // 1. MediaSession + Live-State-Reconciled Multi-Click Headset Handler + AudioFocus
    DisposableEffect(appCtx) {
        OmniBeatCinemaOrientationGuard.onPlayerEntered()
        val mainHandler = Handler(Looper.getMainLooper())
        val audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        var pendingClickCount = 0
        var lastHandledKeyCode = -1
        var lastHandledKeyAtMs = 0L

        fun performReconciledPlayPause(requestedPlay: Boolean?) {
            val currentlyPlaying = isLivePlaybackActive(audioManager)
            val shouldPlay = when (requestedPlay) {
                // Single-tap toggle: always invert the TRUE live playback state
                null -> !currentlyPlaying
                // Bluetooth AVRCP sends PAUSE if MediaSession had stale STATE_PLAYING after a manual pause inside the server;
                // if the movie is ALREADY paused, treat that single tap as Play immediately so 1 tap always works!
                false -> !currentlyPlaying && latestIsWebViewStage && isHostResumed
                // Symmetrically, if AVRCP sends PLAY while movie is ALREADY playing (manual resume inside server), pause it!
                true -> !(currentlyPlaying && latestIsWebViewStage && isHostResumed)
            }
            if (shouldPlay) {
                latestOnPlay()
                latestOnHud(if (latestIsEn) "Headset • Play" else "אוזניות • ניגון", Icons.Rounded.Headphones)
            } else {
                latestOnPause()
                latestOnHud(if (latestIsEn) "Headset • Paused" else "אוזניות • הושהה", Icons.Rounded.Headphones)
            }
        }

        val flushClicksRunnable = Runnable {
            val count = pendingClickCount
            pendingClickCount = 0
            if (!latestPrefs.headphoneGesturesEnabled) return@Runnable
            when {
                count == 1 -> performReconciledPlayPause(requestedPlay = null)
                count == 2 -> executeDoubleTapAction()
                count >= 3 -> executeTripleTapAction()
            }
        }

        fun handleHeadphoneKeyEvent(keyEvent: KeyEvent): Boolean {
            if (!latestPrefs.headphoneGesturesEnabled) return false
            val code = keyEvent.keyCode
            val isSupportedMediaKey = code == KeyEvent.KEYCODE_HEADSETHOOK ||
                code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
                code == KeyEvent.KEYCODE_MEDIA_PLAY ||
                code == KeyEvent.KEYCODE_MEDIA_PAUSE ||
                code == KeyEvent.KEYCODE_MEDIA_STOP ||
                code == KeyEvent.KEYCODE_MEDIA_NEXT ||
                code == KeyEvent.KEYCODE_MEDIA_PREVIOUS ||
                code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ||
                code == KeyEvent.KEYCODE_MEDIA_REWIND
            if (!isSupportedMediaKey) return false
            if (keyEvent.action != KeyEvent.ACTION_DOWN || keyEvent.repeatCount != 0) {
                return true
            }
            // Deduplicate rapid duplicate key press callbacks
            val now = System.currentTimeMillis()
            if (code == lastHandledKeyCode && (now - lastHandledKeyAtMs) < 110L) {
                return true
            }
            lastHandledKeyCode = code
            lastHandledKeyAtMs = now

            when (code) {
                KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    pendingClickCount++
                    mainHandler.removeCallbacks(flushClicksRunnable)
                    if (pendingClickCount >= 3) {
                        mainHandler.post(flushClicksRunnable)
                    } else {
                        mainHandler.postDelayed(flushClicksRunnable, 360L)
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    mainHandler.post { performReconciledPlayPause(requestedPlay = true) }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    mainHandler.post { performReconciledPlayPause(requestedPlay = false) }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_STOP -> {
                    mainHandler.post {
                        latestOnPause()
                        latestOnHud(if (latestIsEn) "Headset • Paused" else "אוזניות • הושהה", Icons.Rounded.Headphones)
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    mainHandler.post { executeDoubleTapAction() }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    mainHandler.post { executeTripleTapAction() }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    mainHandler.post {
                        val step = latestPrefs.seekStepSec
                        latestOnSeekBy(step)
                        latestOnHud(if (latestIsEn) "Headset • +${step}s" else "אוזניות • +${step}s", Icons.Rounded.FastForward)
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    mainHandler.post {
                        val step = latestPrefs.seekStepSec
                        latestOnSeekBy(-step)
                        latestOnHud(if (latestIsEn) "Headset • -${step}s" else "אוזניות • -${step}s", Icons.Rounded.FastRewind)
                    }
                    return true
                }
            }
            return false
        }

        // Zero-reflection MediaSession + AudioFocus controller
        var pausedByTransientFocus = false
        val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
            // In WebView stage, Chromium requests audio focus inside the same process when <video> starts;
            // never self-pause the embed on that internal focus handoff!
            if (latestIsWebViewStage) return@OnAudioFocusChangeListener
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> {
                    pausedByTransientFocus = false
                    if (latestIsPlaying) latestOnPause()
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    if (latestIsPlaying) {
                        pausedByTransientFocus = true
                        latestOnPause()
                    }
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    if (pausedByTransientFocus && !latestIsPlaying) {
                        pausedByTransientFocus = false
                        latestOnPlay()
                    }
                }
            }
        }
        var focusReqObj: AudioFocusRequest? = null
        if (audioManager != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(focusListener, mainHandler)
                    .build()
                focusReqObj = req
                runCatching { audioManager.requestAudioFocus(req) }
            } else {
                @Suppress("DEPRECATION")
                runCatching {
                    audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
                }
            }
        }

        val session = runCatching {
            MediaSession(appCtx, "OmniBeatCinemaPlayer").apply {
                @Suppress("DEPRECATION")
                setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
                setCallback(object : MediaSession.Callback() {
                    override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                        if (!latestPrefs.headphoneGesturesEnabled) return super.onMediaButtonEvent(mediaButtonIntent)
                        val keyEvent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                        } ?: return super.onMediaButtonEvent(mediaButtonIntent)

                        if (handleHeadphoneKeyEvent(keyEvent)) return true
                        return super.onMediaButtonEvent(mediaButtonIntent)
                    }

                    override fun onPlay() {
                        if (!latestPrefs.headphoneGesturesEnabled) return
                        mainHandler.post { performReconciledPlayPause(requestedPlay = true) }
                    }

                    override fun onPause() {
                        if (!latestPrefs.headphoneGesturesEnabled) return
                        mainHandler.post { performReconciledPlayPause(requestedPlay = false) }
                    }

                    override fun onSkipToNext() {
                        mainHandler.post { executeDoubleTapAction() }
                    }

                    override fun onSkipToPrevious() {
                        mainHandler.post { executeTripleTapAction() }
                    }

                    override fun onFastForward() {
                        if (!latestPrefs.headphoneGesturesEnabled) return
                        mainHandler.post {
                            val step = latestPrefs.seekStepSec
                            latestOnSeekBy(step)
                            latestOnHud(if (latestIsEn) "Headset • +${step}s" else "אוזניות • +${step}s", Icons.Rounded.FastForward)
                        }
                    }

                    override fun onRewind() {
                        if (!latestPrefs.headphoneGesturesEnabled) return
                        mainHandler.post {
                            val step = latestPrefs.seekStepSec
                            latestOnSeekBy(-step)
                            latestOnHud(if (latestIsEn) "Headset • -${step}s" else "אוזניות • -${step}s", Icons.Rounded.FastRewind)
                        }
                    }

                    override fun onSeekTo(pos: Long) {
                        if (!latestPrefs.headphoneGesturesEnabled) return
                        mainHandler.post { latestOnSeekTo((pos / 1000L).coerceAtLeast(0L)) }
                    }
                }, mainHandler)
                setPlaybackState(buildPlaybackState(isLivePlaybackActive(audioManager), latestPosSec, latestSpeed))
                isActive = true
            }
        }.getOrNull()
        mediaSessionRef.value = session

        // 2. Auto-Pause on Headphone Disconnect + Live AudioDeviceCallback
        var pausedByDisconnectAtMs = 0L
        val noisyReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                    latestOnDeviceChanged(detectConnectedHeadphoneLabel(audioManager))
                    if (latestPrefs.pauseOnHeadphoneDisconnect && (latestIsPlaying || latestIsWebViewStage)) {
                        pausedByDisconnectAtMs = System.currentTimeMillis()
                        latestOnPause()
                        latestOnHud(
                            if (latestIsEn) "Headphones disconnected • Paused" else "האוזניות נותקו • הושהה אוטומטית",
                            Icons.Rounded.Headphones
                        )
                    }
                }
            }
        }
        val noisyFilter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(noisyReceiver, noisyFilter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                appCtx.registerReceiver(noisyReceiver, noisyFilter)
            }
        }

        var audioDeviceCb: AudioDeviceCallback? = null
        if (audioManager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            latestOnDeviceChanged(detectConnectedHeadphoneLabel(audioManager))
            val cb = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    val hpAdded = addedDevices?.firstOrNull { isHeadphoneAudioDeviceType(it.type) }
                    val activeLabel = detectConnectedHeadphoneLabel(audioManager)
                    latestOnDeviceChanged(activeLabel)
                    if (hpAdded != null) {
                        val elapsed = System.currentTimeMillis() - pausedByDisconnectAtMs
                        if (latestPrefs.resumeOnHeadphoneReconnect && !latestIsPlaying && pausedByDisconnectAtMs > 0L && elapsed < 5 * 60 * 1000L) {
                            pausedByDisconnectAtMs = 0L
                            latestOnPlay()
                            latestOnHud(
                                if (latestIsEn) "Headphones reconnected • Resumed" else "אוזניות התחברו • ממשיך ניגון",
                                Icons.Rounded.Headphones
                            )
                        } else if (activeLabel != null) {
                            latestOnHud(
                                if (latestIsEn) "Connected: $activeLabel" else "אוזניות מחוברות: $activeLabel",
                                Icons.Rounded.Headphones
                            )
                        }
                    }
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    val hpRemoved = removedDevices?.any { isHeadphoneAudioDeviceType(it.type) } == true
                    val remaining = detectConnectedHeadphoneLabel(audioManager)
                    latestOnDeviceChanged(remaining)
                    if (hpRemoved && remaining == null && latestPrefs.pauseOnHeadphoneDisconnect && (latestIsPlaying || latestIsWebViewStage)) {
                        pausedByDisconnectAtMs = System.currentTimeMillis()
                        latestOnPause()
                        latestOnHud(
                            if (latestIsEn) "Headphones disconnected • Paused" else "האוזניות נותקו • הושהה אוטומטית",
                            Icons.Rounded.Headphones
                        )
                    }
                }
            }
            audioDeviceCb = cb
            runCatching { audioManager.registerAudioDeviceCallback(cb, mainHandler) }
        }

        onDispose {
            mainHandler.removeCallbacks(flushClicksRunnable)
            runCatching { appCtx.unregisterReceiver(noisyReceiver) }
            if (audioManager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && audioDeviceCb != null) {
                runCatching { audioManager.unregisterAudioDeviceCallback(audioDeviceCb) }
            }
            if (audioManager != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusReqObj != null) {
                    runCatching { audioManager.abandonAudioFocusRequest(focusReqObj) }
                } else {
                    @Suppress("DEPRECATION")
                    runCatching { audioManager.abandonAudioFocus(focusListener) }
                }
            }
            runCatching {
                session?.isActive = false
                session?.release()
            }
            mediaSessionRef.value = null
            latestOnDeviceChanged(null)
            OmniBeatCinemaOrientationGuard.onPlayerExited(hostActivity)
        }
    }

    // Keep MediaSession metadata & playback state synchronized for Bluetooth/OS controls
    LaunchedEffect(mediaSessionRef.value, title, durationSec) {
        val sess = mediaSessionRef.value ?: return@LaunchedEffect
        runCatching {
            val meta = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "OmniBeat Cinema")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, (durationSec * 1000L).coerceAtLeast(0L))
                .build()
            sess.setMetadata(meta)
        }
    }

    // Deactivate Cinema MediaSession immediately when leaving the app so OS/HyperOS never shows stale active playback!
    DisposableEffect(hostActivity, mediaSessionRef.value) {
        val owner = hostActivity as? LifecycleOwner
        if (owner == null) {
            onDispose {}
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                        isHostResumed = false
                        mediaSessionRef.value?.let { sess ->
                            runCatching {
                                sess.setPlaybackState(buildPlaybackState(false, latestPosSec, 0f))
                                sess.isActive = false
                            }
                        }
                    }
                    Lifecycle.Event.ON_RESUME -> {
                        isHostResumed = true
                        val resumeAm = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                        mediaSessionRef.value?.let { sess ->
                            runCatching {
                                sess.isActive = true
                                sess.setPlaybackState(buildPlaybackState(isLivePlaybackActive(resumeAm), latestPosSec, latestSpeed))
                            }
                        }
                    }
                    else -> Unit
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        }
    }

    LaunchedEffect(mediaSessionRef.value, isHostResumed, isPlaying, playbackSpeed, currentPosSec / 3L, displayPrefs.headphoneGesturesEnabled) {
        val sess = mediaSessionRef.value ?: return@LaunchedEffect
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        runCatching {
            if (!isHostResumed) {
                sess.setPlaybackState(buildPlaybackState(false, currentPosSec, 0f))
                sess.isActive = false
            } else {
                if (!sess.isActive) sess.isActive = true
                sess.setPlaybackState(buildPlaybackState(isLivePlaybackActive(am), currentPosSec, playbackSpeed))
            }
        }
    }

    // Keepalive heartbeat (ONLY while app is in foreground): prevents Chromium WebView from stealing headphone AVRCP buttons
    LaunchedEffect(mediaSessionRef.value, isHostResumed, displayPrefs.headphoneGesturesEnabled) {
        if (!isHostResumed) return@LaunchedEffect
        val sess = mediaSessionRef.value ?: return@LaunchedEffect
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        while (isHostResumed && displayPrefs.headphoneGesturesEnabled) {
            delay(2_500L)
            if (!isHostResumed) break
            runCatching {
                if (!sess.isActive) sess.isActive = true
                sess.setPlaybackState(buildPlaybackState(isLivePlaybackActive(am), latestPosSec, latestSpeed))
                latestOnDeviceChanged(detectConnectedHeadphoneLabel(am))
            }
        }
    }
}

internal enum class CinemaAspectMode(val labelHe: String, val labelEn: String, val cssFit: String, val scale: Float) {
    FIT("התאמה", "Fit", "contain", 1.0f),
    FILL("מילוי מסך", "Fill", "cover", 1.0f),
    STRETCH("מתיחה", "Stretch", "fill", 1.0f),
    ZOOM("זום 115%", "Zoom 115%", "cover", 1.15f);
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

@Composable
internal fun CinemaLightingAndDimOverlay(displayPrefs: CinemaDisplayPrefs) {
    val warmth = displayPrefs.effectiveWarmth()
    val extraDim = displayPrefs.effectiveExtraDim()
    if (warmth > 0.01f) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFFFF8C24).copy(alpha = (warmth * 0.56f).coerceIn(0f, 0.52f)))
        )
    }
    if (extraDim > 0.01f) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = extraDim.coerceIn(0f, 0.72f)))
        )
    }
    if (displayPrefs.preset == CinemaLightingPreset.CINEMA_VIVID) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        0.68f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.24f)
                    )
                )
        )
    }
}

@Composable
internal fun MovieSubtitlesSheet(
    subtitleTracks: List<MovieSubtitleTrack>,
    activeSubIndex: Int,
    subStyle: MovieSubtitleStylePrefs,
    showUrlInput: Boolean,
    isSearchingOnlineSubs: Boolean = false,
    isLoadingActiveSub: Boolean = false,
    failedSubUrls: Set<String> = emptySet(),
    isTranslatingSub: Boolean = false,
    translateSubPct: Int = 0,
    onSearchOnlineSubs: (() -> Unit)? = null,
    onManualSearchSubs: ((String) -> Unit)? = null,
    onTranslateActiveToHebrew: (() -> Unit)? = null,
    isEn: Boolean,
    onDismiss: () -> Unit,
    onSelectTrack: (Int) -> Unit,
    onLoadLocalClick: () -> Unit,
    onLoadUrl: (String) -> Unit,
    onUpdateStyle: ((MovieSubtitleStylePrefs) -> MovieSubtitleStylePrefs) -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    var customSubUrl by remember { mutableStateOf("") }
    var manualSubQuery by remember { mutableStateOf("") }
    val activeTrack = subtitleTracks.getOrNull(activeSubIndex)
    val canTranslateActive = onTranslateActiveToHebrew != null &&
        activeTrack != null &&
        activeTrack.cues.isNotEmpty() &&
        !activeTrack.language.equals("he", ignoreCase = true) &&
        !activeTrack.label.contains("עברית")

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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(if (isEn) "Subtitles & Sync" else "כתוביות וסנכרון", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                    Text(
                        if (isEn) "10 sources: Wizdom, OpenSubtitles, YIFY, Podnapisi, SubSource, Addic7ed, SubHero"
                        else "10 מקורות: Wizdom, OpenSubtitles, YIFY, Podnapisi, SubSource, Addic7ed, SubHero",
                        color = SpotifySubtle,
                        fontSize = 10.5.sp,
                        maxLines = 2
                    )
                }
                Switch(
                    checked = subStyle.enabled,
                    onCheckedChange = { en -> onUpdateStyle { it.copy(enabled = en) } }
                )
            }

            if (isSearchingOnlineSubs) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                    Text(
                        if (isEn) "Searching 10 subtitle providers..."
                        else "סורק 10 מקורות כתוביות (Wizdom, YIFY, Podnapisi, SubSource, OpenSubtitles)...",
                        color = accent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (canTranslateActive || isTranslatingSub) {
                Button(
                    onClick = { onTranslateActiveToHebrew?.invoke() },
                    enabled = !isTranslatingSub,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isTranslatingSub) {
                        CircularProgressIndicator(color = onAccent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (isEn) "Translating to Hebrew ($translateSubPct%)..." else "מתרגם לעברית ($translateSubPct%)...",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )
                    } else {
                        Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (isEn) "Translate Active Subtitles to Hebrew" else "תרגם רצועת כתוביות זו לעברית עכשיו",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            if (onManualSearchSubs != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = manualSubQuery,
                        onValueChange = { manualSubQuery = it },
                        placeholder = {
                            Text(
                                if (isEn) "Search subtitles by title..." else "חפש כתוביות לפי שם סרט / סדרה...",
                                fontSize = 12.5.sp
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = accent, modifier = Modifier.size(17.dp)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (manualSubQuery.trim().length >= 2) {
                                onManualSearchSubs(manualSubQuery.trim())
                            }
                        },
                        enabled = !isSearchingOnlineSubs && manualSubQuery.trim().length >= 2,
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text(if (isEn) "Find" else "חפש", fontWeight = FontWeight.Bold) }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (subtitleTracks.isEmpty()) {
                        if (isEn) "No subtitle tracks yet. Tap Search Online or load a file."
                        else "לא נמצאו עדיין רצועות כתוביות. לחץ חפש אונליין או טען קובץ."
                    } else {
                        if (isEn) "Subtitle Tracks (${subtitleTracks.size}):" else "רצועות כתוביות זמינות (${subtitleTracks.size}):"
                    },
                    color = SpotifySubtle,
                    fontSize = 12.5.sp,
                    modifier = Modifier.weight(1f)
                )
                if (onSearchOnlineSubs != null) {
                    TextButton(
                        onClick = onSearchOnlineSubs,
                        enabled = !isSearchingOnlineSubs,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, null, tint = accent, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (isEn) "Refresh All" else "סרוק מחדש",
                            color = accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            subtitleTracks.forEachIndexed { idx, trk ->
                val sel = activeSubIndex == idx
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (sel) accent.copy(alpha = 0.2f) else SpotifyCard)
                        .clickable { onSelectTrack(idx) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            trk.label,
                            color = SpotifyWhite,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val isFailed = trk.url.isNotBlank() && trk.url in failedSubUrls
                        val meta = when {
                            trk.cues.isNotEmpty() -> if (isEn) "Ready • ${trk.cues.size} lines" else "מוכן • ${trk.cues.size} שורות"
                            isFailed -> if (isEn) "Unavailable — try another track" else "לא זמין — בחר רצועה אחרת"
                            sel && isLoadingActiveSub -> if (isEn) "Loading subtitles..." else "טוען כתוביות..."
                            else -> if (isEn) "Tap to stream" else "לחץ להזרמה"
                        }
                        Text(
                            meta,
                            color = when {
                                isFailed -> Color(0xFFFF8A80)
                                sel -> accent
                                else -> SpotifySubtle
                            },
                            fontSize = 11.sp
                        )
                    }
                    val isFailedIcon = trk.url.isNotBlank() && trk.url in failedSubUrls
                    if (sel) {
                        when {
                            trk.cues.isNotEmpty() -> Icon(Icons.Rounded.Check, null, tint = accent, modifier = Modifier.size(18.dp))
                            isFailedIcon -> Icon(Icons.Rounded.ErrorOutline, null, tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
                            isLoadingActiveSub -> CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            else -> Icon(Icons.Rounded.CloudDownload, null, tint = SpotifySubtle, modifier = Modifier.size(16.dp))
                        }
                    } else {
                        Icon(
                            if (isFailedIcon) Icons.Rounded.ErrorOutline else Icons.Rounded.CloudDownload,
                            null,
                            tint = if (isFailedIcon) Color(0xFFFF8A80) else SpotifySubtle,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = onLoadLocalClick,
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.UploadFile, null, tint = accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (isEn) "Load SRT/VTT File" else "טען קובץ כתוביות (SRT / VTT)", color = SpotifyWhite, fontSize = 12.sp)
            }

            if (showUrlInput) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = customSubUrl,
                        onValueChange = { customSubUrl = it },
                        placeholder = { Text(if (isEn) "Paste .vtt / .srt URL..." else "הדבק קישור לכתוביות (.vtt / .srt)...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (customSubUrl.isNotBlank()) {
                                onLoadUrl(customSubUrl)
                                customSubUrl = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text(if (isEn) "Load" else "טען", fontWeight = FontWeight.Bold) }
                }
            }

            HorizontalDivider(color = SpotifyCard)

            val offsetSec = subStyle.syncOffsetMs / 1000f
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (isEn) "Timing Sync" else "סנכרון תזמון כתוביות", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                Text("${if (offsetSec >= 0) "+" else ""}%.2fs".format(offsetSec), color = accent, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { onUpdateStyle { it.copy(syncOffsetMs = (it.syncOffsetMs - 250L).coerceAtLeast(-15_000L)) } },
                    modifier = Modifier.weight(1f)
                ) { Text("-0.25s", color = SpotifyWhite) }
                OutlinedButton(
                    onClick = { onUpdateStyle { it.copy(syncOffsetMs = 0L) } },
                    modifier = Modifier.weight(0.8f)
                ) { Text(if (isEn) "Reset" else "איפוס", color = SpotifySubtle) }
                OutlinedButton(
                    onClick = { onUpdateStyle { it.copy(syncOffsetMs = (it.syncOffsetMs + 250L).coerceAtMost(15_000L)) } },
                    modifier = Modifier.weight(1f)
                ) { Text("+0.25s", color = SpotifyWhite) }
            }

            Text("${if (isEn) "Text Size" else "גודל כתוביות"}: ${subStyle.fontSizeSp.toInt()}sp", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Slider(
                value = subStyle.fontSizeSp,
                onValueChange = { sz -> onUpdateStyle { it.copy(fontSizeSp = sz) } },
                valueRange = 14f..30f,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
            )

            Text("${if (isEn) "Background Opacity" else "שקיפות רקע כתוביות"}: ${(subStyle.bgAlpha * 100).toInt()}%", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Slider(
                value = subStyle.bgAlpha,
                onValueChange = { a -> onUpdateStyle { it.copy(bgAlpha = a) } },
                valueRange = 0f..0.90f,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
            )

            Text("${if (isEn) "Vertical Position" else "גובה כתוביות במסך"}: ${subStyle.bottomPaddingDp.toInt()}dp", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Slider(
                value = subStyle.bottomPaddingDp,
                onValueChange = { bp -> onUpdateStyle { it.copy(bottomPaddingDp = bp) } },
                valueRange = 10f..92f,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
            )

            val colorChoices = listOf(0xFFFFFFFFL, 0xFFFFEB3BL, 0xFF56E2FFL, 0xFFFF9ECBL)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (isEn) "Color:" else "צבע:", color = SpotifySubtle, fontSize = 13.sp)
                colorChoices.forEach { argb ->
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(
                                if (subStyle.textColorArgb == argb) 2.5.dp else 1.dp,
                                if (subStyle.textColorArgb == argb) accent else Color.White.copy(alpha = 0.35f),
                                CircleShape
                            )
                            .clickable { onUpdateStyle { it.copy(textColorArgb = argb) } }
                    )
                }
            }
        }
    }
}

@Composable
internal fun MovieHeadphoneControlSheet(
    displayPrefs: CinemaDisplayPrefs,
    connectedHeadphoneName: String?,
    isEn: Boolean,
    onUpdateDisplayPrefs: ((CinemaDisplayPrefs) -> CinemaDisplayPrefs) -> Unit,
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
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Icon(
                        Icons.Rounded.Headphones,
                        null,
                        tint = if (connectedHeadphoneName != null) Color(0xFF4ADE80) else accent,
                        modifier = Modifier.size(24.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (isEn) "Headphone Controls" else "שליטה באוזניות",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (connectedHeadphoneName != null) {
                                if (isEn) "Connected: $connectedHeadphoneName" else "מחובר: $connectedHeadphoneName"
                            } else {
                                if (isEn) "Bluetooth TWS, wired & USB-C headsets" else "תומך באוזניות Bluetooth, חוטיות ו-USB-C"
                            },
                            color = if (connectedHeadphoneName != null) Color(0xFF4ADE80) else SpotifySubtle,
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Switch(
                    checked = displayPrefs.headphoneGesturesEnabled,
                    onCheckedChange = { en -> onUpdateDisplayPrefs { it.copy(headphoneGesturesEnabled = en) } }
                )
            }

            if (displayPrefs.headphoneGesturesEnabled) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(SpotifyCard)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        if (isEn) "1x Tap: Play / Pause" else "לחיצה 1: ניגון / השהיה",
                        color = accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        if (isEn) "Double-Tap / Next Button:" else "לחיצה כפולה / כפתור הבא:",
                        color = SpotifyWhite,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val doubleActions = remember { HeadphoneDoubleTapAction.values().toList() }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(doubleActions, key = { "hps2_${it.name}" }) { act ->
                            FilterChip(
                                selected = displayPrefs.headphoneDoubleTapAction == act,
                                onClick = { onUpdateDisplayPrefs { it.copy(headphoneDoubleTapAction = act) } },
                                label = { Text(act.label(isEn), fontSize = 12.sp) }
                            )
                        }
                    }

                    Text(
                        if (isEn) "Triple-Tap / Previous Button:" else "לחיצה משולשת / כפתור קודם:",
                        color = SpotifyWhite,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val tripleActions = remember { HeadphoneTripleTapAction.values().toList() }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(tripleActions, key = { "hps3_${it.name}" }) { act ->
                            FilterChip(
                                selected = displayPrefs.headphoneTripleTapAction == act,
                                onClick = { onUpdateDisplayPrefs { it.copy(headphoneTripleTapAction = act) } },
                                label = { Text(act.label(isEn), fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SpotifyCard)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            if (isEn) "Auto-Pause on Disconnect" else "השהה אוטומטית בניתוק אוזניות",
                            color = SpotifyWhite,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (isEn) "Prevents sound from blasting through speakers" else "מונע מהשמע להתנגן ברמקול כשהאוזניות מתנתקות",
                            color = SpotifySubtle,
                            fontSize = 11.sp
                        )
                    }
                    Switch(
                        checked = displayPrefs.pauseOnHeadphoneDisconnect,
                        onCheckedChange = { on -> onUpdateDisplayPrefs { it.copy(pauseOnHeadphoneDisconnect = on) } }
                    )
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            if (isEn) "Auto-Resume on Reconnect" else "המשך ניגון אוטומטית בחיבור חוזר",
                            color = SpotifyWhite,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (isEn) "Resumes playback when headphones reconnect" else "ממשיך אוטומטית מהמקום שבו הושהה",
                            color = SpotifySubtle,
                            fontSize = 11.sp
                        )
                    }
                    Switch(
                        checked = displayPrefs.resumeOnHeadphoneReconnect,
                        onCheckedChange = { on -> onUpdateDisplayPrefs { it.copy(resumeOnHeadphoneReconnect = on) } }
                    )
                }
            }
        }
    }
}

@Composable
internal fun MovieProToolsSheet(
    displayPrefs: CinemaDisplayPrefs,
    sleepRemainingMin: Int,
    showReload: Boolean,
    connectedHeadphoneName: String? = null,
    sceneBookmarks: List<MovieSceneBookmark> = emptyList(),
    onAddBookmarkHere: (() -> Unit)? = null,
    onJumpToBookmark: ((Long) -> Unit)? = null,
    onDeleteBookmark: ((String) -> Unit)? = null,
    activePlan: AdaptiveStreamPlan? = null,
    engineOverride: StreamEngineOverride = StreamEngineOverride.AUTO,
    blockedThreatsCount: Int = -1,
    onPurgeWebData: (() -> Unit)? = null,
    onSelectEngineOverride: ((StreamEngineOverride) -> Unit)? = null,
    isEn: Boolean,
    onApplyPreset: (CinemaLightingPreset) -> Unit,
    onUpdateDisplayPrefs: ((CinemaDisplayPrefs) -> CinemaDisplayPrefs) -> Unit,
    onSelectSleep: (Int) -> Unit,
    onReload: () -> Unit,
    onDismiss: () -> Unit
) {
    val accent = lgAccent()
    val presets = remember { CinemaLightingPreset.values().toList() }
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
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEn) "Night Lighting & Cinema Tools" else "התאמת תאורה ללילה וכלים מתקדמים",
                    fontSize = 17.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                if (displayPrefs.hasActiveDisplayAdjustments()) {
                    TextButton(
                        onClick = { onApplyPreset(CinemaLightingPreset.STANDARD); onUpdateDisplayPrefs { it.copy(autoNightSchedule = false, audioBoostPercent = 100, videoMirrorFlip = false) } },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(if (isEn) "Reset" else "איפוס", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // 0. Smart Movie Data Saver Category (enabled by default, zero feature loss!)
            MovieDataSaverSettingsCategory(
                displayPrefs = displayPrefs,
                isEn = isEn,
                onUpdateDisplayPrefs = onUpdateDisplayPrefs
            )

            // 1. Lighting & Viewing Presets
            Text(
                if (isEn) "Lighting & Viewing Presets" else "מצבי תאורה וצפייה מהירים",
                color = SpotifyWhite,
                fontWeight = FontWeight.Bold,
                fontSize = 13.5.sp
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(presets, key = { it.name }) { preset ->
                    val sel = displayPrefs.preset == preset
                    FilterChip(
                        selected = sel,
                        onClick = { onApplyPreset(preset) },
                        leadingIcon = {
                            Icon(
                                when (preset) {
                                    CinemaLightingPreset.NIGHT_WARM -> Icons.Rounded.Bedtime
                                    CinemaLightingPreset.AMOLED_DARK -> Icons.Rounded.NightsStay
                                    CinemaLightingPreset.CINEMA_VIVID -> Icons.Rounded.AutoAwesome
                                    CinemaLightingPreset.DAYLIGHT_BOOST -> Icons.Rounded.Brightness6
                                    else -> Icons.Rounded.Visibility
                                },
                                null,
                                tint = if (sel) accent else SpotifySubtle,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(preset.label(isEn), fontSize = 12.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) }
                    )
                }
            }

            // 2. Auto Night Lighting Schedule (21:00 - 06:00)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SpotifyCard)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Icon(Icons.Rounded.Bedtime, null, tint = Color(0xFFFFB74D), modifier = Modifier.size(20.dp))
                    Column {
                        Text(
                            if (isEn) "Auto Night Comfort (21:00–06:00)" else "התאמת תאורה אוטומטית בלילה (21:00–06:00)",
                            color = SpotifyWhite,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (isEn) "Automatically softens blue light & screen glare at night"
                            else "מפעיל סינון אור כחול ועמעום רך אוטומטית בשעות הלילה",
                            color = SpotifySubtle,
                            fontSize = 11.sp
                        )
                    }
                }
                Switch(
                    checked = displayPrefs.autoNightSchedule,
                    onCheckedChange = { on -> onUpdateDisplayPrefs { it.copy(autoNightSchedule = on) } }
                )
            }

            // 3. Fine-Grained Night Lighting & Screen Dimmer Controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SpotifyCard)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (isEn) "Blue-Light Warmth Filter" else "חמימות / סינון אור כחול", color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("${(displayPrefs.effectiveWarmth() * 100).toInt()}%", color = Color(0xFFFFB74D), fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
                }
                Slider(
                    value = displayPrefs.warmthIntensity,
                    onValueChange = { v -> onUpdateDisplayPrefs { it.copy(warmthIntensity = v) } },
                    valueRange = 0f..0.85f,
                    colors = SliderDefaults.colors(thumbColor = Color(0xFFFFB74D), activeTrackColor = Color(0xFFFFB74D))
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (isEn) "Extra Screen Dim (Below Min)" else "עמעום עמוק (מתחת למינימום)", color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("${(displayPrefs.effectiveExtraDim() * 100).toInt()}%", color = accent, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
                }
                Slider(
                    value = displayPrefs.extraDimAlpha,
                    onValueChange = { v -> onUpdateDisplayPrefs { it.copy(extraDimAlpha = v) } },
                    valueRange = 0f..0.72f,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Player Brightness" else "בהירות מסך ייעודית לנגן", color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    val brLbl = if (displayPrefs.playerBrightness < 0f) {
                        if (isEn) "System" else "אוטומטי (מערכת)"
                    } else "${(displayPrefs.playerBrightness * 100).toInt()}%"
                    Text(brLbl, color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = if (displayPrefs.playerBrightness < 0f) 0.5f else displayPrefs.playerBrightness,
                    onValueChange = { v -> onUpdateDisplayPrefs { it.copy(playerBrightness = v) } },
                    valueRange = 0.05f..1.0f,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                )
            }

            // 4. Picture Enhancement (Contrast & Saturation) + Audio Dialogue Boost
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SpotifyCard)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (isEn) "Contrast" else "ניגודיות (קונטרסט)", color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("${(displayPrefs.contrast * 100).toInt()}%", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = displayPrefs.contrast,
                    onValueChange = { v -> onUpdateDisplayPrefs { it.copy(contrast = v) } },
                    valueRange = 0.70f..1.45f,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (isEn) "Color Saturation" else "רוויית צבעים", color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("${(displayPrefs.saturation * 100).toInt()}%", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = displayPrefs.saturation,
                    onValueChange = { v -> onUpdateDisplayPrefs { it.copy(saturation = v) } },
                    valueRange = 0.50f..1.55f,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(Icons.Rounded.VolumeUp, null, tint = accent, modifier = Modifier.size(16.dp))
                        Text(if (isEn) "Audio & Dialogue Boost" else "בוסטר עוצמת שמע ודיאלוגים", color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("${displayPrefs.audioBoostPercent}%", color = accent, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
                }
                Slider(
                    value = displayPrefs.audioBoostPercent.toFloat(),
                    onValueChange = { v -> onUpdateDisplayPrefs { it.copy(audioBoostPercent = v.toInt()) } },
                    valueRange = 100f..200f,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                )
            }

            // 4B. Headphone Gestures & Smart Audio Controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SpotifyCard)
                    .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Headphones, null, tint = accent, modifier = Modifier.size(20.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (isEn) "Headphone Gestures & Smart Audio" else "מחוות אוזניות ושמע חכם",
                                color = SpotifyWhite,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (connectedHeadphoneName != null) {
                                    if (isEn) "Connected: $connectedHeadphoneName" else "מחובר: $connectedHeadphoneName"
                                } else {
                                    if (isEn) "Supports Bluetooth TWS & wired headsets" else "תומך באוזניות Bluetooth ואוזניות חוטיות"
                                },
                                color = if (connectedHeadphoneName != null) Color(0xFF4ADE80) else SpotifySubtle,
                                fontSize = 11.sp,
                                lineHeight = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Switch(
                        checked = displayPrefs.headphoneGesturesEnabled,
                        onCheckedChange = { en -> onUpdateDisplayPrefs { it.copy(headphoneGesturesEnabled = en) } }
                    )
                }

                if (displayPrefs.headphoneGesturesEnabled) {
                    Text(
                        if (isEn) "1x Tap: Play/Pause • Double-Tap / Next Button:" else "לחיצה 1: ניגון/השהיה • לחיצה כפולה / הבא:",
                        color = SpotifySubtle,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val doubleActions = remember { HeadphoneDoubleTapAction.values().toList() }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        items(doubleActions, key = { "hp2_${it.name}" }) { act ->
                            FilterChip(
                                selected = displayPrefs.headphoneDoubleTapAction == act,
                                onClick = { onUpdateDisplayPrefs { it.copy(headphoneDoubleTapAction = act) } },
                                label = { Text(act.label(isEn), fontSize = 11.5.sp) }
                            )
                        }
                    }

                    Text(
                        if (isEn) "Triple-Tap / Previous Button:" else "לחיצה משולשת / קודם:",
                        color = SpotifySubtle,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val tripleActions = remember { HeadphoneTripleTapAction.values().toList() }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        items(tripleActions, key = { "hp3_${it.name}" }) { act ->
                            FilterChip(
                                selected = displayPrefs.headphoneTripleTapAction == act,
                                onClick = { onUpdateDisplayPrefs { it.copy(headphoneTripleTapAction = act) } },
                                label = { Text(act.label(isEn), fontSize = 11.5.sp) }
                            )
                        }
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            if (isEn) "Auto-Pause on Disconnect" else "השהה אוטומטית בניתוק אוזניות",
                            color = SpotifyWhite,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (isEn) "Prevents sound from blasting through speakers" else "מונע מהשמע להתנגן ברמקול כשהאוזניות מתנתקות",
                            color = SpotifySubtle,
                            fontSize = 10.5.sp
                        )
                    }
                    Switch(
                        checked = displayPrefs.pauseOnHeadphoneDisconnect,
                        onCheckedChange = { on -> onUpdateDisplayPrefs { it.copy(pauseOnHeadphoneDisconnect = on) } }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            if (isEn) "Auto-Resume on Reconnect" else "המשך ניגון אוטומטית בחיבור חוזר",
                            color = SpotifyWhite,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (isEn) "Resumes playback when headphones reconnect" else "ממשיך אוטומטית מהמקום שבו הושהה",
                            color = SpotifySubtle,
                            fontSize = 10.5.sp
                        )
                    }
                    Switch(
                        checked = displayPrefs.resumeOnHeadphoneReconnect,
                        onCheckedChange = { on -> onUpdateDisplayPrefs { it.copy(resumeOnHeadphoneReconnect = on) } }
                    )
                }
            }

            // 4C. Screen Touch Gestures (Hold-for-2x & Horizontal Swipe-Seek)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SpotifyCard)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    if (isEn) "Touch Gestures" else "מחוות מגע בנגן",
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.5.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(if (isEn) "Hold Screen for 2.0x Speed" else "לחיצה ארוכה על המסך למהירות 2.0x", color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        Text(if (isEn) "Release to return to normal speed" else "שחרור האצבע מחזיר למהירות הרגילה", color = SpotifySubtle, fontSize = 10.5.sp)
                    }
                    Switch(
                        checked = displayPrefs.holdTo2xEnabled,
                        onCheckedChange = { on -> onUpdateDisplayPrefs { it.copy(holdTo2xEnabled = on) } }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(if (isEn) "Horizontal Swipe to Seek" else "החלקה ימינה/שמאלה לדילוג זמן", color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        Text(if (isEn) "Drag sideways to scrub smoothly" else "גרירה אופקית על הווידאו להרצה מדויקת", color = SpotifySubtle, fontSize = 10.5.sp)
                    }
                    Switch(
                        checked = displayPrefs.horizontalSwipeSeekEnabled,
                        onCheckedChange = { on -> onUpdateDisplayPrefs { it.copy(horizontalSwipeSeekEnabled = on) } }
                    )
                }
            }

            // 4D. Saved Scene Bookmarks
            if (onAddBookmarkHere != null || sceneBookmarks.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(SpotifyCard)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (isEn) "Scene Bookmarks (${sceneBookmarks.size})" else "סימניות סצנות (${sceneBookmarks.size})",
                            color = SpotifyWhite,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        if (onAddBookmarkHere != null) {
                            TextButton(
                                onClick = onAddBookmarkHere,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Rounded.BookmarkAdd, null, tint = accent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (isEn) "Save Now" else "שמור עכשיו", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    if (sceneBookmarks.isEmpty()) {
                        Text(
                            if (isEn) "No saved scenes yet. Tap Save Now to bookmark this moment."
                            else "אין עדיין סימניות לסרט זה. לחץ שמור עכשיו כדי לשמור את הרגע הנוכחי.",
                            color = SpotifySubtle,
                            fontSize = 11.5.sp
                        )
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(sceneBookmarks, key = { it.id }) { bm ->
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(accent.copy(alpha = 0.18f))
                                        .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(50))
                                        .clickable { onJumpToBookmark?.invoke(bm.positionSec) }
                                        .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, null, tint = accent, modifier = Modifier.size(14.dp))
                                    Text(
                                        formatCinemaTime(bm.positionSec),
                                        color = SpotifyWhite,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    if (onDeleteBookmark != null) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Delete bookmark",
                                            tint = Color(0xFFFF8A80),
                                            modifier = Modifier
                                                .size(15.dp)
                                                .clickable { onDeleteBookmark(bm.id) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Custom Quick-Seek Step, Skip Intro, Default Speed, Orientation & Mirror Flip
            Text(if (isEn) "Double-Tap & Skip Step" else "קפיצת זמן בדילוג מהיר", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(5L, 10L, 15L, 30L)) { sec ->
                    FilterChip(
                        selected = displayPrefs.seekStepSec == sec,
                        onClick = { onUpdateDisplayPrefs { it.copy(seekStepSec = sec) } },
                        label = { Text("${sec}s", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    )
                }
            }

            Text(if (isEn) "Skip Intro Duration" else "אורך דילוג פתיח", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(60L, 85L, 90L, 120L)) { sec ->
                    FilterChip(
                        selected = displayPrefs.skipIntroSec == sec,
                        onClick = { onUpdateDisplayPrefs { it.copy(skipIntroSec = sec) } },
                        label = { Text("+${sec}s", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    )
                }
            }

            Text(if (isEn) "Default Playback Speed" else "מהירות ניגון ברירת מחדל", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(0.75f, 1.0f, 1.25f, 1.5f)) { sp ->
                    FilterChip(
                        selected = kotlin.math.abs(displayPrefs.defaultPlaybackSpeed - sp) < 0.01f,
                        onClick = { onUpdateDisplayPrefs { it.copy(defaultPlaybackSpeed = sp) } },
                        label = { Text("${sp}x", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    )
                }
            }

            Text(if (isEn) "Screen Orientation" else "כיוון מסך", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            val orientModes = remember { CinemaOrientationMode.values().toList() }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(orientModes, key = { "ori_${it.name}" }) { om ->
                    FilterChip(
                        selected = displayPrefs.orientationMode == om,
                        onClick = { onUpdateDisplayPrefs { it.copy(orientationMode = om) } },
                        label = { Text(om.label(isEn), fontSize = 12.sp) }
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SpotifyCard)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(if (isEn) "Horizontal Mirror Flip" else "היפוך תמונה אופקי (מראה)", color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    Text(if (isEn) "Flip video horizontally for projection/mirroring" else "הופך את הווידאו לרוחב לצפייה במראה או הקרנה", color = SpotifySubtle, fontSize = 10.5.sp)
                }
                Switch(
                    checked = displayPrefs.videoMirrorFlip,
                    onCheckedChange = { on -> onUpdateDisplayPrefs { it.copy(videoMirrorFlip = on) } }
                )
            }

            Text(if (isEn) "Sleep Timer" else "טיימר כיבוי אוטומטי", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(0, 15, 30, 45, 60, 90, 120)) { mins ->
                    FilterChip(
                        selected = sleepRemainingMin == mins,
                        onClick = { onSelectSleep(mins) },
                        label = { Text(if (mins == 0) (if (isEn) "Off" else "כבוי") else "${mins}m", fontSize = 12.sp) }
                    )
                }
            }

            if (activePlan != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Bolt, null, tint = accent, modifier = Modifier.size(18.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${if (isEn) "Active Source" else "מקור מזוהה"}: ${activePlan.origin.label(isEn)}",
                            color = SpotifyWhite,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            activePlan.summaryBadge(isEn),
                            color = accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (onSelectEngineOverride != null) {
                Text(
                    if (isEn) "Streaming Engine Mode" else "מצב מנוע הזרמה",
                    color = SpotifyWhite,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp
                )
                val modes = remember { StreamEngineOverride.values().toList() }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(modes, key = { it.name }) { mode ->
                        FilterChip(
                            selected = engineOverride == mode,
                            onClick = { onSelectEngineOverride(mode) },
                            label = { Text(mode.label(isEn), fontSize = 12.sp) }
                        )
                    }
                }
            }

            if (blockedThreatsCount >= 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF13221A))
                        .border(1.dp, Color(0xFF2ED573).copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.VerifiedUser, null, tint = Color(0xFF2ED573), modifier = Modifier.size(18.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (isEn) "Anti-Malware & Tracker Shield Active" else "חומת אבטחה ומניעת מעקב פעילה",
                            color = SpotifyWhite,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            if (isEn) "Blocked $blockedThreatsCount trackers / ads / threats • Sandbox isolated"
                            else "נחסמו $blockedThreatsCount מעקבים / פרסומות / איומים • ארגז חול מבודד",
                            color = Color(0xFF8BE9B2),
                            fontSize = 11.sp
                        )
                    }
                }
            }

            if (onPurgeWebData != null) {
                OutlinedButton(
                    onClick = onPurgeWebData,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFF2ED573), modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isEn) "Clear Browser Cache & Trackers" else "נקה מטמון ונתוני מעקב עכשיו", color = SpotifyWhite, fontWeight = FontWeight.Bold)
                }
            }

            if (showReload) {
                OutlinedButton(
                    onClick = onReload,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Refresh, null, tint = accent, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isEn) "Reload Stream" else "רענן את השרת הנוכחי", color = SpotifyWhite, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
internal fun CinemaToolChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val accent = lgAccent()
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) accent.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.60f))
            .border(1.dp, if (active) accent else Color.White.copy(alpha = 0.24f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, null, tint = if (active) accent else Color.White, modifier = Modifier.size(16.dp))
        Text(label, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

// =====================================================================
// SMART MOVIE DATA SAVER SETTINGS CATEGORY & HUB SETTINGS SHEET
// Reusable in Main Settings (SettingsScreen), Movies Hub, Series Hub & Cinema Player!
// Enabled by default without removing any feature; every single option can be
// switched off individually or reverted to Normal Mode in 1 tap.
// =====================================================================
@Composable
fun MovieDataSaverSettingsCategory(
    isEn: Boolean = false,
    expandedByDefault: Boolean = false,
    onStatusMessage: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { OmniBeatMoviesStore.ensureLoaded(context) }
    val displayPrefs by OmniBeatMoviesStore.displayPrefs.collectAsState()
    MovieDataSaverSettingsCategory(
        displayPrefs = displayPrefs,
        isEn = isEn,
        expandedByDefault = expandedByDefault,
        onStatusMessage = onStatusMessage,
        onUpdateDisplayPrefs = { transform -> OmniBeatMoviesStore.updateDisplayPrefs(context, transform) }
    )
}

@Composable
fun MovieDataSaverSettingsCategory(
    displayPrefs: CinemaDisplayPrefs,
    isEn: Boolean,
    expandedByDefault: Boolean = false,
    onStatusMessage: ((String) -> Unit)? = null,
    onUpdateDisplayPrefs: ((CinemaDisplayPrefs) -> CinemaDisplayPrefs) -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    val saverGreen = Color(0xFF2ED573)
    var showDetails by remember(expandedByDefault) { mutableStateOf(expandedByDefault) }
    var cacheSizeMb by remember { mutableDoubleStateOf(DooPlayMoviesRepository.getPosterDiskCacheSizeMb()) }

    val activeSubCount = displayPrefs.activeDataSaverOptionsCount
    val isNormalMode = displayPrefs.isNormalMovieNetworkMode

    fun updateSingleOption(
        enableOption: Boolean,
        setField: (CinemaDisplayPrefs, Boolean) -> CinemaDisplayPrefs
    ) {
        onUpdateDisplayPrefs { cur ->
            val base = if (!cur.movieDataSaverEnabled && enableOption) {
                // Turning on a single option while in Normal Mode enables ONLY that option
                cur.withAllMovieDataSaverOff().copy(movieDataSaverEnabled = true)
            } else {
                cur
            }
            val updated = setField(base, enableOption)
            val remainingOn = listOf(
                updated.dataSaverSkipBgStreamProbing,
                updated.dataSaverSmartPrefetch,
                updated.dataSaverLiteServerScan,
                updated.dataSaverOptimizePosters,
                updated.dataSaverSmartWebCache,
                updated.dataSaverSmartQuality
            ).any { it }
            updated.copy(movieDataSaverEnabled = remainingOn)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(SpotifyCard)
            .border(
                1.dp,
                if (!isNormalMode) saverGreen.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.14f),
                RoundedCornerShape(16.dp)
            )
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (!isNormalMode) saverGreen.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = if (!isNormalMode) saverGreen else SpotifySubtle,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (isEn) "Movie Data Saver" else "חיסכון בנתונים בסרטים",
                            color = SpotifyWhite,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            lineHeight = 17.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (!isNormalMode) saverGreen.copy(alpha = 0.18f)
                                    else Color.White.copy(alpha = 0.10f)
                                )
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = when {
                                    isNormalMode -> if (isEn) "Normal" else "מצב רגיל"
                                    activeSubCount == 6 -> if (isEn) "Active 6/6" else "פעיל 6/6"
                                    else -> if (isEn) "Custom $activeSubCount/6" else "מותאם $activeSubCount/6"
                                },
                                color = if (!isNormalMode) Color(0xFF8BE9B2) else SpotifySubtle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    Text(
                        text = if (isNormalMode) {
                            if (isEn) "Normal Mode active — all movie streaming, preloading & quality limits are off"
                            else "מצב רגיל פעיל — כל אפשרויות החיסכון כבויות (ללא הגבלות נתונים בסרטים)"
                        } else {
                            if (isEn) "Cuts hidden background data & double-buffering while feeling identical to Normal Mode"
                            else "מונע תעבורה כפולה ובזבוז נתונים ברקע — מרגיש זהה למצב הרגיל ובלי למחוק אף תכונה"
                        },
                        color = SpotifySubtle,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
            }
            Switch(
                checked = !isNormalMode,
                onCheckedChange = { on ->
                    if (on) {
                        onUpdateDisplayPrefs { it.withAllMovieDataSaverOn() }
                        onStatusMessage?.invoke(if (isEn) "Movie Data Saver enabled (6/6)" else "חיסכון בנתונים בסרטים הופעל (6/6)")
                    } else {
                        onUpdateDisplayPrefs { it.withAllMovieDataSaverOff() }
                        onStatusMessage?.invoke(if (isEn) "Returned to Normal Mode for movies" else "הוחזר למצב רגיל בסרטים (ללא חיסכון)")
                    }
                }
            )
        }

        // Quick 1-Tap Mode Switcher Bar: Return to Normal Mode / Restore Recommended Saver
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!isNormalMode) {
                OutlinedButton(
                    onClick = {
                        onUpdateDisplayPrefs { it.withAllMovieDataSaverOff() }
                        onStatusMessage?.invoke(if (isEn) "Returned to Normal Mode" else "כל אפשרויות החיסכון כובו — חזרת למצב הרגיל")
                    },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).height(36.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, null, tint = SpotifyWhite, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (isEn) "Return to Normal Mode" else "החזר למצב הרגיל",
                        color = SpotifyWhite,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (activeSubCount < 6) {
                Button(
                    onClick = {
                        onUpdateDisplayPrefs { it.withAllMovieDataSaverOn() }
                        onStatusMessage?.invoke(if (isEn) "Recommended Movie Data Saver restored (6/6)" else "הופעלו מחדש כל 6 אפשרויות החיסכון המומלצות")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).height(36.dp)
                ) {
                    Icon(Icons.Rounded.Bolt, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isEn) "Enable All (6/6)" else "הפעל הכל (מומלץ)",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (!expandedByDefault) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.05f))
                    .clickable { showDetails = !showDetails }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEn) {
                        if (showDetails) "Hide individual saving options" else "Control each saving option individually ($activeSubCount/6)"
                    } else {
                        if (showDetails) "הסתר שליטה בכל אפשרות בנפרד" else "שלוט בכל אחת מאפשרויות החיסכון בנפרד ($activeSubCount/6)"
                    },
                    color = accent,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 6.dp)
                )
                Icon(
                    if (showDetails) Icons.Rounded.Close else Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        AnimatedVisibility(visible = expandedByDefault || showDetails) {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                DataSaverToggleRow(
                    title = if (isEn) "Stop Duplicate Background Probing" else "מניעת סריקת זרמים כפולה ברקע",
                    subtitleOn = if (isEn) "Saves stream links with 0 extra bytes; Download still works instantly on tap"
                    else "חיסכון פעיל: שומר קישורי הורדה באפס נתונים נוספים (ההורדה פועלת כרגיל בלחיצה)",
                    subtitleOff = if (isEn) "Normal Mode: probes stream links in background during playback"
                    else "מצב רגיל: סורק כתובות זרם ברקע בזמן הצפייה",
                    checked = displayPrefs.isBgProbingDisabled,
                    isEn = isEn,
                    onCheckedChange = { on ->
                        updateSingleOption(on) { p, v -> p.copy(dataSaverSkipBgStreamProbing = v) }
                    }
                )
                DataSaverToggleRow(
                    title = if (isEn) "Smart Buffer & Prefetch" else "טעינה מקדימה חכמה",
                    subtitleOn = if (isEn) "Preloads 1 segment ahead instead of 3 — smooth playback, less waste on seeks"
                    else "חיסכון פעיל: טוען מקטע 1 קדימה במקום 3 — ניגון חלק בלי בזבוז בדילוגים",
                    subtitleOff = if (isEn) "Normal Mode: aggressive 3-segment HLS prefetch + 1.3MB head preload"
                    else "מצב רגיל: טעינה מקדימה מלאה של 3 מקטעי HLS ו-1.3MB מראש",
                    checked = displayPrefs.isSmartPrefetchActive,
                    isEn = isEn,
                    onCheckedChange = { on ->
                        updateSingleOption(on) { p, v -> p.copy(dataSaverSmartPrefetch = v) }
                    }
                )
                DataSaverToggleRow(
                    title = if (isEn) "Lightweight Server Health Check" else "סריקת שרתים חסכונית",
                    subtitleOn = if (isEn) "Probes top 10 servers first; all backup servers remain available anytime"
                    else "חיסכון פעיל: בודק את 10 השרתים הראשיים תחילה ומשאיר את כל השאר זמינים לבחירה",
                    subtitleOff = if (isEn) "Normal Mode: probes every available server in parallel on movie open"
                    else "מצב רגיל: סורק את כל השרתים במקביל בכל פתיחת סרט",
                    checked = displayPrefs.isLiteServerScanActive,
                    isEn = isEn,
                    onCheckedChange = { on ->
                        updateSingleOption(on) { p, v -> p.copy(dataSaverLiteServerScan = v) }
                    }
                )
                DataSaverToggleRow(
                    title = if (isEn) "Smart Poster Sizing & Cache" else "מטמון ואופטימיזציית פוסטרים",
                    subtitleOn = if (isEn) "Crisp phone-sized posters cached locally so they aren't re-downloaded"
                    else "חיסכון פעיל: פוסטרים חדים בגודל מותאם + מטמון מקומי למניעת הורדה חוזרת",
                    subtitleOff = if (isEn) "Normal Mode: downloads full original-resolution posters"
                    else "מצב רגיל: מוריד פוסטרים ברזולוציה המקורית המלאה",
                    checked = displayPrefs.isPosterOptimizationActive,
                    isEn = isEn,
                    onCheckedChange = { on ->
                        updateSingleOption(on) { p, v -> p.copy(dataSaverOptimizePosters = v) }
                    }
                )
                DataSaverToggleRow(
                    title = if (isEn) "Reuse Web Player Cache" else "מטמון נגן חכם \u2066(WebView)\u2069",
                    subtitleOn = if (isEn) "Reuses static player scripts instead of re-downloading them every movie"
                    else "חיסכון פעיל: שומר קובצי נגן סטטיים במקום להוריד מחדש בכל סרט או פרק",
                    subtitleOff = if (isEn) "Normal Mode: reloads player scripts fresh on every launch (LOAD_NO_CACHE)"
                    else "מצב רגיל: טוען מחדש את סקריפטי הנגן בכל פתיחה (ללא מטמון)",
                    checked = displayPrefs.isSmartWebCacheActive,
                    isEn = isEn,
                    onCheckedChange = { on ->
                        updateSingleOption(on) { p, v -> p.copy(dataSaverSmartWebCache = v) }
                    }
                )
                DataSaverToggleRow(
                    title = if (isEn) "Balanced HD Quality (720p)" else "איכות HD מאוזנת \u2066(720p)\u2069",
                    subtitleOn = if (isEn) "Prefers crisp 720p/efficient HD on Drive & HLS downloads instead of huge 4K files"
                    else "חיסכון פעיל: מעדיף HD חד וחסכוני (720p) ב-Drive ובהורדות HLS",
                    subtitleOff = if (isEn) "Normal Mode: always prefers maximum available quality (1080p / 4K)"
                    else "מצב רגיל: מעדיף תמיד את האיכות הגבוהה ביותר הזמינה (1080p / 4K)",
                    checked = displayPrefs.isSmartQualityActive,
                    isEn = isEn,
                    onCheckedChange = { on ->
                        updateSingleOption(on) { p, v -> p.copy(dataSaverSmartQuality = v) }
                    }
                )

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isEn) {
                            "Poster cache: %.1f MB".format(cacheSizeMb)
                        } else {
                            "מטמון פוסטרים מקומי: %.1f MB".format(cacheSizeMb)
                        },
                        color = SpotifySubtle,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    TextButton(
                        onClick = {
                            DooPlayMoviesRepository.clearPosterDiskCache()
                            cacheSizeMb = 0.0
                            onStatusMessage?.invoke(if (isEn) "Poster cache cleared" else "מטמון הפוסטרים נוקה")
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, null, tint = accent, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (isEn) "Clear" else "נקה מטמון",
                            color = accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DataSaverToggleRow(
    title: String,
    subtitleOn: String,
    subtitleOff: String,
    checked: Boolean,
    isEn: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = if (checked) 0.03f else 0.015f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = title,
                    color = SpotifyWhite,
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (checked) Color(0xFF2ED573).copy(alpha = 0.16f) else Color.White.copy(alpha = 0.09f))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (checked) (if (isEn) "Saver" else "חיסכון") else (if (isEn) "Normal" else "רגיל"),
                        color = if (checked) Color(0xFF8BE9B2) else SpotifySubtle,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            Text(
                text = if (checked) subtitleOn else subtitleOff,
                color = SpotifySubtle,
                fontSize = 10.5.sp,
                lineHeight = 14.5.sp
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun MoviesHubSettingsSheet(
    displayPrefs: CinemaDisplayPrefs,
    isEn: Boolean,
    onApplyPreset: (CinemaLightingPreset) -> Unit,
    onUpdateDisplayPrefs: ((CinemaDisplayPrefs) -> CinemaDisplayPrefs) -> Unit,
    onDismiss: () -> Unit
) {
    val accent = lgAccent()
    val presets = remember { CinemaLightingPreset.values().toList() }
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
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Icon(Icons.Rounded.Tune, null, tint = accent, modifier = Modifier.size(21.dp))
                    Text(
                        text = if (isEn) "Movies & Series Settings" else "הגדרות סרטים וסדרות",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Close", tint = SpotifySubtle)
                }
            }

            // Dedicated Movie Data Saver Category (ON by default, all individual toggles visible!)
            MovieDataSaverSettingsCategory(
                displayPrefs = displayPrefs,
                isEn = isEn,
                expandedByDefault = true,
                onUpdateDisplayPrefs = onUpdateDisplayPrefs
            )

            // Quick Playback & Display Defaults (all existing features preserved!)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SpotifyCard)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (isEn) "Viewing & Playback Defaults" else "ברירות מחדל לנגן ולצפייה",
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.5.sp
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(presets, key = { "hub_p_${it.name}" }) { preset ->
                        FilterChip(
                            selected = displayPrefs.preset == preset,
                            onClick = { onApplyPreset(preset) },
                            label = { Text(preset.label(isEn), fontSize = 12.sp) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            if (isEn) "Auto Night Comfort (21:00–06:00)" else "תאורת לילה אוטומטית (21:00–06:00)",
                            color = SpotifyWhite,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (isEn) "Softens blue light automatically at night" else "מפעיל סינון אור כחול רך בשעות הלילה",
                            color = SpotifySubtle,
                            fontSize = 10.5.sp
                        )
                    }
                    Switch(
                        checked = displayPrefs.autoNightSchedule,
                        onCheckedChange = { on -> onUpdateDisplayPrefs { it.copy(autoNightSchedule = on) } }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            if (isEn) "Headphone Gestures" else "שליטה במחוות אוזניות",
                            color = SpotifyWhite,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (isEn) "Play/Pause, skip & auto-pause on disconnect" else "ניגון/השהיה, דילוג והשהיה אוטומטית בניתוק",
                            color = SpotifySubtle,
                            fontSize = 10.5.sp
                        )
                    }
                    Switch(
                        checked = displayPrefs.headphoneGesturesEnabled,
                        onCheckedChange = { on -> onUpdateDisplayPrefs { it.copy(headphoneGesturesEnabled = on) } }
                    )
                }
            }
        }
    }
}
