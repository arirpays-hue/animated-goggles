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
import android.view.Window
import android.view.WindowInsets
import java.lang.reflect.Proxy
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

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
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
 * - Dual interception: MediaSession.Callback + Foreground Activity Window.Callback (works even on HyperOS/Samsung & cross-origin WebViews!)
 * - Periodic MediaSession keepalive heartbeat so Chromium WebView or background music apps cannot steal media buttons
 * - ACTION_AUDIO_BECOMING_NOISY: auto-pause immediately when headphones disconnect
 * - AudioDeviceCallback (API 23+): live headphone connection indicator + optional auto-resume on reconnect
 * - Clean AudioFocus management without self-pausing WebView embeds
 */
@Composable
private fun CinemaHeadphoneMediaSessionEffect(
    title: String,
    isPlaying: Boolean,
    currentPosSec: Long,
    durationSec: Long,
    playbackSpeed: Float,
    displayPrefs: CinemaDisplayPrefs,
    isEn: Boolean,
    isWebViewStage: Boolean = false,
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
    val activity = remember(context) { context.findActivity() }
    val appCtx = remember(context) { context.applicationContext }

    val latestTitle by rememberUpdatedState(title)
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestPosSec by rememberUpdatedState(currentPosSec)
    val latestDurSec by rememberUpdatedState(durationSec)
    val latestSpeed by rememberUpdatedState(playbackSpeed)
    val latestPrefs by rememberUpdatedState(displayPrefs)
    val latestIsEn by rememberUpdatedState(isEn)
    val latestIsWebViewStage by rememberUpdatedState(isWebViewStage)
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

    // 1. MediaSession + Foreground Window KeyEvent Interceptor + Multi-Click Headset Handler + AudioFocus
    DisposableEffect(appCtx, activity) {
        val mainHandler = Handler(Looper.getMainLooper())
        var pendingClickCount = 0
        var lastHandledKeyCode = -1
        var lastHandledKeyAtMs = 0L

        val flushClicksRunnable = Runnable {
            val count = pendingClickCount
            pendingClickCount = 0
            if (!latestPrefs.headphoneGesturesEnabled) return@Runnable
            when {
                count == 1 -> {
                    latestOnToggle()
                    latestOnHud(
                        if (latestIsEn) "Headset • Play / Pause" else "אוזניות • ניגון / השהיה",
                        Icons.Rounded.Headphones
                    )
                }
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
            // Deduplicate if both Window.Callback and MediaSession receive the exact same key press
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
                    mainHandler.post {
                        latestOnPlay()
                        latestOnHud(if (latestIsEn) "Headset • Play" else "אוזניות • ניגון", Icons.Rounded.Headphones)
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> {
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

        // Foreground Window.Callback proxy catches headphone media keys even when Chromium WebView is focused!
        val hostWindow = activity?.window
        val origWindowCallback = hostWindow?.callback
        if (hostWindow != null && origWindowCallback != null) {
            runCatching {
                val proxyCb = Proxy.newProxyInstance(
                    Window.Callback::class.java.classLoader,
                    arrayOf(Window.Callback::class.java)
                ) { _, method, args ->
                    if (method.name == "dispatchKeyEvent" && args != null && args.size == 1 && args[0] is KeyEvent) {
                        val ke = args[0] as KeyEvent
                        if (handleHeadphoneKeyEvent(ke)) return@newProxyInstance true
                    }
                    if (args != null) method.invoke(origWindowCallback, *args) else method.invoke(origWindowCallback)
                } as Window.Callback
                hostWindow.callback = proxyCb
            }
        }

        val audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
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
                        mainHandler.post {
                            latestOnPlay()
                            latestOnHud(if (latestIsEn) "Headset • Play" else "אוזניות • ניגון", Icons.Rounded.Headphones)
                        }
                    }

                    override fun onPause() {
                        if (!latestPrefs.headphoneGesturesEnabled) return
                        mainHandler.post {
                            latestOnPause()
                            latestOnHud(if (latestIsEn) "Headset • Paused" else "אוזניות • הושהה", Icons.Rounded.Headphones)
                        }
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
                setPlaybackState(buildPlaybackState(true, latestPosSec, latestSpeed))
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
            if (hostWindow != null && origWindowCallback != null) {
                runCatching { hostWindow.callback = origWindowCallback }
            }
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

    LaunchedEffect(mediaSessionRef.value, isPlaying, playbackSpeed, currentPosSec / 3L, displayPrefs.headphoneGesturesEnabled) {
        val sess = mediaSessionRef.value ?: return@LaunchedEffect
        runCatching {
            if (!sess.isActive) sess.isActive = true
            sess.setPlaybackState(buildPlaybackState(isPlaying, currentPosSec, playbackSpeed))
        }
    }

    // Keepalive heartbeat: prevents Chromium WebView or background music sessions from stealing headphone AVRCP buttons
    LaunchedEffect(mediaSessionRef.value, displayPrefs.headphoneGesturesEnabled, isWebViewStage) {
        val sess = mediaSessionRef.value ?: return@LaunchedEffect
        val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        while (displayPrefs.headphoneGesturesEnabled) {
            delay(2_500L)
            runCatching {
                if (!sess.isActive) sess.isActive = true
                val activePlay = latestIsPlaying || latestIsWebViewStage
                sess.setPlaybackState(buildPlaybackState(activePlay, latestPosSec, latestSpeed))
                latestOnDeviceChanged(detectConnectedHeadphoneLabel(am))
            }
        }
    }
}

private enum class MoviesHubSection(val labelHe: String, val labelEn: String) {
    DISCOVER("הצעות", "Discover"),
    LIKED("אהובים", "Liked"),
    DOWNLOADS("הורדות", "Downloads"),
    WATCHLIST("שמורים", "Saved");
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

@Composable
internal fun MoviePosterImage(
    url: String,
    referer: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    var bmp by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        if (url.isNotBlank()) {
            bmp = DooPlayMoviesRepository.loadPosterBitmap(url, referer = referer)
        }
    }
    Box(
        modifier = modifier.background(
            Brush.linearGradient(
                listOf(Color(0xFF1F1630), Color(0xFF131B32), Color(0xFF1A1025))
            )
        ),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bmp
        if (loaded != null && !loaded.isRecycled) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                Icons.Rounded.Movie,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.24f),
                modifier = Modifier.size(34.dp)
            )
        }
    }
}

// =====================================================================
// 1. OMNIBEAT MOVIES HUB SCREEN (Discover + Liked + Downloads + Watchlist)
// =====================================================================
@Composable
fun OmniBeatMoviesHubScreen(
    isEn: Boolean = false,
    onBack: () -> Unit,
    onPauseMusicIfPlaying: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lg = LocalLiquidGlass.current
    val accent = lgAccent()
    val onAccent = lgOnAccent()

    LaunchedEffect(Unit) {
        OmniBeatMoviesStore.ensureLoaded(context)
    }

    val sources by OmniBeatMoviesStore.sources.collectAsState()
    val activeSourceId by OmniBeatMoviesStore.activeSourceId.collectAsState()
    val likedMovies by OmniBeatMoviesStore.likedMovies.collectAsState()
    val watchlist by OmniBeatMoviesStore.watchlist.collectAsState()
    val allDownloadedMovies by OmniBeatMoviesStore.downloadedMovies.collectAsState()
    val downloadedMovies = remember(allDownloadedMovies) {
        allDownloadedMovies.filterNot { OmniBeatMoviesStore.isSeriesOrEpisodeItem(it.movie) }
    }
    val rawContinueWatching by OmniBeatMoviesStore.continueWatching.collectAsState()
    val continueWatching = remember(rawContinueWatching) {
        rawContinueWatching.filterNot { OmniBeatMoviesStore.isSeriesOrEpisodeItem(it.movie) }
    }
    val activeDownloads by OmniBeatMovieDownloadManager.activeDownloads.collectAsState()
    val downloadNotice by OmniBeatMovieDownloadManager.lastNotice.collectAsState()

    val activeSource = remember(sources, activeSourceId) {
        sources.firstOrNull { it.id == activeSourceId } ?: OmniBeatMoviesStore.defaultSources.first()
    }

    var activeSection by remember { mutableStateOf(MoviesHubSection.DISCOVER) }
    var selectedGenre by remember { mutableStateOf(OmniBeatMovieGenres.first()) }
    var catalogMovies by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var currentPage by remember { mutableIntStateOf(1) }
    var isLoadingCatalog by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }

    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }
    var showSourcesDialog by remember { mutableStateOf(false) }
    var showDirectLinkDialog by remember { mutableStateOf(false) }
    var catalogFilter by remember { mutableStateOf(CatalogFilterState()) }
    var showAiRecommender by remember { mutableStateOf(false) }
    var aiSelectedMood by remember { mutableStateOf<MovieMoodPreset?>(null) }
    var aiMessages by remember { mutableStateOf<List<AiMovieChatMessage>>(emptyList()) }
    var aiIsThinking by remember { mutableStateOf(false) }

    var previewMovie by remember { mutableStateOf<MovieItem?>(null) }
    var previewDetail by remember { mutableStateOf<MovieDetailData?>(null) }
    var isLoadingDetail by remember { mutableStateOf(false) }

    var downloadOptionTarget by remember { mutableStateOf<Pair<MovieDetailData, Int>?>(null) }
    var pendingDeleteDownload by remember { mutableStateOf<DownloadedMovieRecord?>(null) }
    var transientBanner by remember { mutableStateOf<String?>(null) }

    var activePlayerData by remember { mutableStateOf<MovieDetailData?>(null) }
    var activePlayerServerIdx by remember { mutableIntStateOf(0) }
    var activePlayerResumeSec by remember { mutableLongStateOf(0L) }
    var activeOfflineRecord by remember { mutableStateOf<DownloadedMovieRecord?>(null) }
    var activeOfflineResumeSec by remember { mutableLongStateOf(0L) }

    LaunchedEffect(downloadNotice) {
        val msg = downloadNotice ?: return@LaunchedEffect
        transientBanner = msg
        OmniBeatMovieDownloadManager.clearNotice()
    }
    LaunchedEffect(transientBanner) {
        if (transientBanner != null) {
            delay(3_200L)
            transientBanner = null
        }
    }

    fun loadInitialCatalog(source: MovieSourceSite, genre: MovieGenreOption) {
        scope.launch {
            isLoadingCatalog = true
            loadError = null
            currentPage = 1
            val list = DooPlayMoviesRepository.fetchCatalog(source, genre, page = 1)
            catalogMovies = list
            isLoadingCatalog = false
            if (list.isEmpty()) {
                loadError = if (isEn) {
                    "Could not reach ${source.name}. Check your connection or switch source."
                } else {
                    "לא הצלחנו לטעון סרטים מ-${source.name}. בדוק חיבור או נסה רענון / החלפת מקור."
                }
            }
        }
    }

    LaunchedEffect(activeSource.id, selectedGenre.key) {
        if (activeSection == MoviesHubSection.DISCOVER) {
            loadInitialCatalog(activeSource, selectedGenre)
        }
    }

    fun openMovieDetails(movie: MovieItem) {
        previewMovie = movie
        previewDetail = null
        isLoadingDetail = true
        scope.launch {
            val detail = DooPlayMoviesRepository.fetchMovieDetails(movie, activeSource)
            if (previewMovie?.pageUrl == movie.pageUrl) {
                previewDetail = detail
                isLoadingDetail = false
            }
        }
    }

    fun launchCinemaPlayer(detail: MovieDetailData, serverIndex: Int = 0, resumeSec: Long = 0L) {
        onPauseMusicIfPlaying()
        previewMovie = null
        activePlayerServerIdx = serverIndex.coerceIn(0, (detail.servers.size - 1).coerceAtLeast(0))
        activePlayerResumeSec = resumeSec.coerceAtLeast(0L)
        activePlayerData = detail
    }

    fun launchOfflinePlayer(record: DownloadedMovieRecord) {
        onPauseMusicIfPlaying()
        previewMovie = null
        val savedPos = continueWatching.firstOrNull {
            it.movie.id == record.movie.id || it.movie.pageUrl == record.movie.pageUrl
        }?.positionSec ?: 0L
        activeOfflineResumeSec = savedPos
        activeOfflineRecord = record
    }

    fun runSearch() {
        val q = searchQuery.trim()
        if (q.isBlank()) return
        scope.launch {
            activeSection = MoviesHubSection.DISCOVER
            isSearching = true
            hasSearched = true
            searchResults = DooPlayMoviesRepository.searchMovies(activeSource, q)
            isSearching = false
        }
    }

    fun askAiForMovies(mood: MovieMoodPreset?, promptText: String) {
        if (aiIsThinking) return
        val trimmed = promptText.trim()
        val activeMood = mood ?: aiSelectedMood
        if (trimmed.isBlank() && activeMood == null) return
        val displayUserText = when {
            trimmed.isNotBlank() -> trimmed
            activeMood != null -> activeMood.prompt(isEn)
            else -> ""
        }
        val historySnapshot = aiMessages
        val userMsg = AiMovieChatMessage(
            id = "usr_${System.currentTimeMillis()}",
            isUser = true,
            text = displayUserText,
            moodKey = activeMood?.key.orEmpty()
        )
        aiMessages = historySnapshot + userMsg
        aiIsThinking = true
        scope.launch {
            val replyMsg = OmniBeatAiMovieEngine.recommendMovies(
                source = activeSource,
                mood = activeMood,
                userMessage = trimmed,
                history = historySnapshot,
                catalogMovies = catalogMovies,
                likedMovies = likedMovies,
                watchlist = watchlist,
                isEn = isEn
            )
            aiMessages = aiMessages + replyMsg
            aiIsThinking = false
        }
    }

    BackHandler(enabled = showAiRecommender || activeOfflineRecord != null || activePlayerData != null || previewMovie != null || activeSection != MoviesHubSection.DISCOVER) {
        when {
            showAiRecommender -> showAiRecommender = false
            activeOfflineRecord != null -> activeOfflineRecord = null
            activePlayerData != null -> activePlayerData = null
            previewMovie != null -> previewMovie = null
            activeSection != MoviesHubSection.DISCOVER -> activeSection = MoviesHubSection.DISCOVER
        }
    }

    val playingOffline = activeOfflineRecord
    if (playingOffline != null) {
        OmniBeatOfflineMoviePlayer(
            record = playingOffline,
            initialResumeSec = activeOfflineResumeSec,
            isEn = isEn,
            onClose = { activeOfflineRecord = null }
        )
        return
    }

    val playingDetail = activePlayerData
    if (playingDetail != null) {
        OmniBeatMovieCinemaPlayer(
            detail = playingDetail,
            source = activeSource,
            initialServerIndex = activePlayerServerIdx,
            initialResumeSec = activePlayerResumeSec,
            isEn = isEn,
            onClose = { activePlayerData = null }
        )
        return
    }

    val rawDisplayedMovies = when {
        activeSection == MoviesHubSection.LIKED -> likedMovies
        activeSection == MoviesHubSection.WATCHLIST -> watchlist
        showSearchBar && hasSearched -> searchResults
        else -> catalogMovies
    }
    val displayedMovies = remember(rawDisplayedMovies, catalogFilter) {
        OmniBeatCatalogFilterEngine.applyFiltersAndSort(rawDisplayedMovies, catalogFilter)
    }
    val heroMovie = remember(displayedMovies, activeSection, hasSearched, catalogFilter) {
        if (activeSection == MoviesHubSection.DISCOVER && !hasSearched && !catalogFilter.hasActiveFilters) {
            displayedMovies.firstOrNull()
        } else null
    }
    val gridMovies = remember(displayedMovies, heroMovie) {
        if (heroMovie != null && displayedMovies.size > 1) displayedMovies.drop(1) else displayedMovies
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SpotifyBlack)
            .statusBarsPadding()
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
                        if (activeSection != MoviesHubSection.DISCOVER) activeSection = MoviesHubSection.DISCOVER else onBack()
                    }) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = SpotifyWhite)
                    }
                    Column {
                        Text(
                            text = when (activeSection) {
                                MoviesHubSection.DISCOVER -> if (isEn) "Movies" else "סרטים"
                                MoviesHubSection.LIKED -> if (isEn) "Liked Movies" else "סרטים אהובים"
                                MoviesHubSection.DOWNLOADS -> if (isEn) "Downloaded Movies" else "סרטים שהורדו"
                                MoviesHubSection.WATCHLIST -> if (isEn) "My Watchlist" else "הרשימה שלי"
                            },
                            color = SpotifyWhite,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1
                        )
                        Text(
                            text = if (activeSource.isBuiltIn) {
                                if (isEn) "Built-in Server (HE)" else "שרת מובנה (עברית)"
                            } else activeSource.name,
                            color = accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(accent.copy(alpha = 0.28f), Color(0xFF8B5CF6).copy(alpha = 0.28f))
                                )
                            )
                            .border(1.dp, accent.copy(alpha = 0.72f), RoundedCornerShape(50))
                            .clickable { showAiRecommender = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = if (isEn) "AI Recommendations" else "הצעות AI",
                            tint = accent,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "AI",
                            color = SpotifyWhite,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    IconButton(onClick = {
                        showSearchBar = !showSearchBar
                        if (!showSearchBar) {
                            searchQuery = ""
                            hasSearched = false
                            searchResults = emptyList()
                        }
                    }) {
                        Icon(
                            if (showSearchBar) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = "Search",
                            tint = if (showSearchBar) accent else SpotifyWhite
                        )
                    }
                    IconButton(onClick = { showDirectLinkDialog = true }) {
                        Icon(
                            Icons.Rounded.Link,
                            contentDescription = if (isEn) "Stream Link" else "הזרם קישור ישיר",
                            tint = accent
                        )
                    }
                    IconButton(onClick = { showSourcesDialog = true }) {
                        Icon(Icons.Rounded.Dns, contentDescription = "Sources", tint = SpotifyWhite)
                    }
                }
            }

            // 4-Section Switcher Bar (Discover | Liked | Downloads | Watchlist)
            val sectionTabs = remember { MoviesHubSection.values().toList() }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(sectionTabs, key = { it.name }) { sec ->
                    val sel = activeSection == sec
                    val badgeCount = when (sec) {
                        MoviesHubSection.LIKED -> likedMovies.size
                        MoviesHubSection.DOWNLOADS -> downloadedMovies.size + activeDownloads.size
                        MoviesHubSection.WATCHLIST -> watchlist.size
                        MoviesHubSection.DISCOVER -> 0
                    }
                    val icon = when (sec) {
                        MoviesHubSection.DISCOVER -> Icons.Rounded.Explore
                        MoviesHubSection.LIKED -> Icons.Rounded.Favorite
                        MoviesHubSection.DOWNLOADS -> Icons.Rounded.DownloadDone
                        MoviesHubSection.WATCHLIST -> Icons.Rounded.Bookmark
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                else Modifier.background(if (sel) accent else SpotifyCard)
                            )
                            .clickable {
                                activeSection = sec
                                if (sec != MoviesHubSection.DISCOVER) {
                                    hasSearched = false
                                }
                            }
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            icon,
                            null,
                            tint = when {
                                sel && !lg.isActive -> onAccent
                                sec == MoviesHubSection.LIKED && likedMovies.isNotEmpty() -> Color(0xFFFF4D9E)
                                sel -> accent
                                else -> SpotifySubtle
                            },
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (badgeCount > 0) "${sec.label(isEn)} ($badgeCount)" else sec.label(isEn),
                            color = if (sel && !lg.isActive) onAccent else SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold
                        )
                    }
                }
            }

            // Expandable Movie Search Bar
            AnimatedVisibility(visible = showSearchBar) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = {
                            Text(
                                if (isEn) "Search movies by title..." else "חפש סרט לפי שם...",
                                fontSize = 13.5.sp
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = accent, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = {
                                    searchQuery = ""
                                    hasSearched = false
                                    searchResults = emptyList()
                                }) {
                                    Icon(Icons.Rounded.Close, null, tint = SpotifySubtle, modifier = Modifier.size(17.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { runSearch() },
                        enabled = searchQuery.isNotBlank() && !isSearching,
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
                    ) {
                        Text(if (isEn) "Go" else "חפש", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Genre Filter Chips (Discover only)
            if (activeSection == MoviesHubSection.DISCOVER && !hasSearched) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(OmniBeatMovieGenres, key = { it.key }) { g ->
                        val selected = selectedGenre.key == g.key
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassPill(selected = selected)
                                    else Modifier.background(if (selected) accent else SpotifyCard)
                                )
                                .clickable { selectedGenre = g }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = g.label(isEn),
                                color = if (selected && !lg.isActive) onAccent else SpotifyWhite,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            if (activeSection != MoviesHubSection.DOWNLOADS) {
                OmniBeatCatalogFilterBar(
                    filter = catalogFilter,
                    isEn = isEn,
                    onFilterChange = { catalogFilter = it }
                )
            }

            // Main Scrollable Feed
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 115.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (activeDownloads.isNotEmpty()) {
                    items(activeDownloads.values.toList(), key = { "actdl_${it.movieId}" }) { prog ->
                        ActiveMovieDownloadCard(
                            progress = prog,
                            isEn = isEn,
                            onCancel = { OmniBeatMovieDownloadManager.cancelDownload(prog.movieId) }
                        )
                    }
                }

                // DOWNLOADED MOVIES DEDICATED TAB
                if (activeSection == MoviesHubSection.DOWNLOADS) {
                    if (downloadedMovies.isEmpty() && activeDownloads.isEmpty()) {
                        item(key = "dl_empty") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(36.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.DownloadForOffline, null, tint = SpotifySubtle, modifier = Modifier.size(46.dp))
                                Text(
                                    if (isEn) "No downloaded movies yet." else "עדיין לא הורדת סרטים למכשיר.",
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    if (isEn) "Open any movie and tap Download to save it with or without subtitles for offline viewing."
                                    else "פתח כל סרט ולחץ על הורדה כדי לשמור אותו למכשיר עם או בלי כתוביות לצפייה ללא אינטרנט.",
                                    color = SpotifySubtle,
                                    fontSize = 12.5.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else if (downloadedMovies.isNotEmpty()) {
                        item(key = "dl_hdr") {
                            val totalMb = downloadedMovies.sumOf { it.sizeBytes } / (1024.0 * 1024.0)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    if (isEn) "Downloaded on Device (${downloadedMovies.size})" else "הורדות במכשיר (${downloadedMovies.size})",
                                    color = SpotifyWhite,
                                    fontSize = 16.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    "%.1f MB".format(totalMb),
                                    color = accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        item(key = "dl_hint") {
                            Text(
                                text = if (isEn) "Tap a movie to watch offline • Tap the download icon to delete" else "לחץ על סרט לצפייה באופליין • לחץ על סמל ההורדה כדי למחוק",
                                color = SpotifySubtle,
                                fontSize = 11.5.sp,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                        items(downloadedMovies, key = { "dlrec_${it.movie.id}" }) { rec ->
                            DownloadedMovieRowCard(
                                record = rec,
                                referer = activeSource.baseUrl,
                                isLiked = likedMovies.any { it.pageUrl == rec.movie.pageUrl },
                                isEn = isEn,
                                onPlayOffline = { launchOfflinePlayer(rec) },
                                onToggleLike = { OmniBeatMoviesStore.toggleLikedMovie(context, rec.movie) },
                                onDownloadIconDeleteClick = { pendingDeleteDownload = rec }
                            )
                        }
                    }
                } else {
                    if (activeSection == MoviesHubSection.DISCOVER && !hasSearched) {
                        item(key = "ai_mood_entry_banner") {
                            AiMovieMoodEntryCard(
                                isEn = isEn,
                                onOpenAiChat = { showAiRecommender = true },
                                onQuickMoodSelect = { chosenMood ->
                                    aiSelectedMood = chosenMood
                                    showAiRecommender = true
                                    askAiForMovies(chosenMood, "")
                                }
                            )
                        }
                    }

                    if (heroMovie != null && !isLoadingCatalog) {
                        item(key = "hero_${heroMovie.id}") {
                            MovieHeroCard(
                                movie = heroMovie,
                                referer = activeSource.baseUrl,
                                isLiked = likedMovies.any { it.pageUrl == heroMovie.pageUrl },
                                isSaved = watchlist.any { it.pageUrl == heroMovie.pageUrl },
                                isEn = isEn,
                                onWatchClick = { openMovieDetails(heroMovie) },
                                onToggleLike = { OmniBeatMoviesStore.toggleLikedMovie(context, heroMovie) },
                                onToggleSave = { OmniBeatMoviesStore.toggleWatchlist(context, heroMovie) }
                            )
                        }
                    }

                    if (activeSection == MoviesHubSection.DISCOVER && !hasSearched && continueWatching.isNotEmpty()) {
                        item(key = "continue_watching_section") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = if (isEn) "Continue Watching" else "המשך צפייה",
                                    color = SpotifyWhite,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(continueWatching, key = { "cw_${it.movie.id}" }) { entry ->
                                        ContinueWatchingMovieCard(
                                            entry = entry,
                                            referer = activeSource.baseUrl,
                                            onClick = {
                                                val localRec = OmniBeatMoviesStore.getDownloadedMovie(entry.movie)
                                                if (localRec != null) {
                                                    launchOfflinePlayer(localRec)
                                                } else {
                                                    scope.launch {
                                                        val detail = DooPlayMoviesRepository.fetchMovieDetails(entry.movie, activeSource)
                                                        launchCinemaPlayer(detail, entry.serverIndex, entry.positionSec)
                                                    }
                                                }
                                            },
                                            onRemove = { OmniBeatMoviesStore.removeContinueEntry(context, entry.movie.id) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if ((isLoadingCatalog && activeSection == MoviesHubSection.DISCOVER) || isSearching) {
                        item(key = "loading_state") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(color = accent, strokeWidth = 3.dp)
                                Text(
                                    text = if (isSearching) {
                                        if (isEn) "Searching movies..." else "מחפש סרטים במקור..."
                                    } else {
                                        if (isEn) "Loading cinema catalog..." else "טוען הצעות סרטים..."
                                    },
                                    color = SpotifySubtle,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    } else if (loadError != null && displayedMovies.isEmpty() && activeSection == MoviesHubSection.DISCOVER) {
                        item(key = "error_state") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Rounded.WifiOff, null, tint = SpotifySubtle, modifier = Modifier.size(40.dp))
                                Text(loadError.orEmpty(), color = SpotifySubtle, fontSize = 13.sp, textAlign = TextAlign.Center)
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = { loadInitialCatalog(activeSource, selectedGenre) },
                                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (isEn) "Retry" else "נסה שוב", fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = { showSourcesDialog = true },
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(if (isEn) "Sources" else "החלף מקור", color = SpotifyWhite)
                                    }
                                }
                            }
                        }
                    } else if (displayedMovies.isEmpty()) {
                        item(key = "empty_state") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(36.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    when (activeSection) {
                                        MoviesHubSection.LIKED -> Icons.Rounded.FavoriteBorder
                                        MoviesHubSection.WATCHLIST -> Icons.Rounded.BookmarkBorder
                                        else -> Icons.Rounded.Movie
                                    },
                                    null,
                                    tint = SpotifySubtle,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = when (activeSection) {
                                        MoviesHubSection.LIKED -> if (isEn) "No liked movies yet. Tap the heart on any movie!" else "עדיין לא סימנת סרטים אהובים. לחץ על הלב בכל סרט!"
                                        MoviesHubSection.WATCHLIST -> if (isEn) "Your watchlist is empty." else "עדיין לא שמרת סרטים לרשימה."
                                        else -> if (isEn) "No matching movies found." else "לא נמצאו סרטים תואמים."
                                    },
                                    color = SpotifySubtle,
                                    fontSize = 13.5.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        item(key = "grid_title") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when {
                                        activeSection == MoviesHubSection.LIKED -> if (isEn) "Liked Movies (${gridMovies.size})" else "סרטים אהובים (${gridMovies.size})"
                                        activeSection == MoviesHubSection.WATCHLIST -> if (isEn) "Saved Movies (${gridMovies.size})" else "סרטים שמורים (${gridMovies.size})"
                                        hasSearched -> if (isEn) "Search Results (${gridMovies.size})" else "תוצאות חיפוש (${gridMovies.size})"
                                        selectedGenre.key == "all" -> if (isEn) "Recommended & New" else "הצעות וחדש בקולנוע"
                                        else -> selectedGenre.label(isEn)
                                    },
                                    color = SpotifyWhite,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                if (activeSection == MoviesHubSection.DISCOVER && !hasSearched) {
                                    IconButton(
                                        onClick = { loadInitialCatalog(activeSource, selectedGenre) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.Refresh, "Refresh", tint = accent, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }

                        val rows = gridMovies.chunked(2)
                        itemsIndexed(rows, key = { idx, pair -> "row_${idx}_${pair.first().id}" }) { _, pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                pair.forEach { movie ->
                                    val isLiked = likedMovies.any { it.pageUrl == movie.pageUrl }
                                    val dlRec = downloadedMovies.firstOrNull { it.movie.pageUrl == movie.pageUrl }
                                    MovieGridCard(
                                        movie = movie,
                                        referer = activeSource.baseUrl,
                                        isLiked = isLiked,
                                        isDownloaded = dlRec != null,
                                        onToggleLike = { OmniBeatMoviesStore.toggleLikedMovie(context, movie) },
                                        onDownloadBadgeClick = { if (dlRec != null) pendingDeleteDownload = dlRec },
                                        onClick = { openMovieDetails(movie) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }

                        if (activeSection == MoviesHubSection.DISCOVER && !hasSearched) {
                            item(key = "load_more_btn") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            if (!isLoadingMore) {
                                                scope.launch {
                                                    isLoadingMore = true
                                                    val nextPage = currentPage + 1
                                                    val more = DooPlayMoviesRepository.fetchCatalog(activeSource, selectedGenre, page = nextPage)
                                                    if (more.isNotEmpty()) {
                                                        currentPage = nextPage
                                                        catalogMovies = (catalogMovies + more).distinctBy { it.pageUrl.trimEnd('/').lowercase() }
                                                    }
                                                    isLoadingMore = false
                                                }
                                            }
                                        },
                                        enabled = !isLoadingMore,
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        if (isLoadingMore) {
                                            CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(8.dp))
                                        }
                                        Text(
                                            text = if (isLoadingMore) {
                                                if (isEn) "Loading more..." else "טוען סרטים נוספים..."
                                            } else {
                                                if (isEn) "Load More Movies" else "טען עוד סרטים"
                                            },
                                            color = SpotifyWhite,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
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
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 22.dp)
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

    val selectedPreview = previewMovie
    if (selectedPreview != null) {
        val currentMovie = previewDetail?.movie ?: selectedPreview
        val dlRecord = downloadedMovies.firstOrNull { it.movie.pageUrl == selectedPreview.pageUrl }
        val activeDlProg = activeDownloads[selectedPreview.id]
        MovieDetailBottomSheet(
            movie = currentMovie,
            detail = previewDetail,
            isLoading = isLoadingDetail,
            referer = activeSource.baseUrl,
            isBuiltInSource = activeSource.isBuiltIn,
            isLiked = likedMovies.any { it.pageUrl == selectedPreview.pageUrl },
            isSaved = watchlist.any { it.pageUrl == selectedPreview.pageUrl },
            downloadedRecord = dlRecord,
            downloadProgress = activeDlProg,
            isEn = isEn,
            onDismiss = { previewMovie = null },
            onToggleLike = { OmniBeatMoviesStore.toggleLikedMovie(context, currentMovie) },
            onToggleSave = { OmniBeatMoviesStore.toggleWatchlist(context, currentMovie) },
            onSelectRelated = { rel -> openMovieDetails(rel) },
            onPlayOffline = { if (dlRecord != null) launchOfflinePlayer(dlRecord) },
            onDownloadClick = { srvIdx ->
                when {
                    dlRecord != null -> pendingDeleteDownload = dlRecord
                    activeDlProg != null -> OmniBeatMovieDownloadManager.cancelDownload(selectedPreview.id)
                    else -> {
                        val readyDetail = previewDetail ?: MovieDetailData(
                            movie = currentMovie,
                            servers = listOf(MovieServerOption("direct", "נגן המקור", currentMovie.quality, "עברית", embedUrl = currentMovie.pageUrl))
                        )
                        downloadOptionTarget = readyDetail to srvIdx
                    }
                }
            },
            onPlayServer = { serverIdx ->
                // If details are still loading, pass servers = emptyList() so Cinema Player resolves
                // all servers behind its dark Cinema splash screen instead of ever opening the webpage!
                val readyDetail = previewDetail ?: MovieDetailData(
                    movie = selectedPreview,
                    servers = emptyList()
                )
                val savedPos = continueWatching.firstOrNull { it.movie.pageUrl == selectedPreview.pageUrl }?.positionSec ?: 0L
                launchCinemaPlayer(readyDetail, serverIndex = serverIdx, resumeSec = savedPos)
            }
        )
    }

    downloadOptionTarget?.let { (targetDetail, srvIdx) ->
        MovieDownloadOptionsDialog(
            movieTitle = targetDetail.movie.title,
            isEn = isEn,
            onDismiss = { downloadOptionTarget = null },
            onDownloadWithSubtitles = {
                downloadOptionTarget = null
                OmniBeatMovieDownloadManager.startMovieDownload(
                    context = context,
                    detail = targetDetail,
                    source = activeSource,
                    serverIndex = srvIdx,
                    includeSubtitles = true,
                    isEn = isEn
                )
            },
            onDownloadVideoOnly = {
                downloadOptionTarget = null
                OmniBeatMovieDownloadManager.startMovieDownload(
                    context = context,
                    detail = targetDetail,
                    source = activeSource,
                    serverIndex = srvIdx,
                    includeSubtitles = false,
                    isEn = isEn
                )
            }
        )
    }

    pendingDeleteDownload?.let { rec ->
        AlertDialog(
            onDismissRequest = { pendingDeleteDownload = null },
            containerColor = lgSheetBg(),
            title = {
                Text(
                    if (isEn) "Delete Downloaded Movie?" else "מחיקת סרט שהורד",
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                val subNote = if (rec.includesSubtitles) {
                    if (isEn) " and its subtitles" else " ואת קובץ הכתוביות שלו"
                } else ""
                Text(
                    if (isEn) "Delete \"${rec.movie.title}\"$subNote (${rec.sizeMbLabel}) from your device?"
                    else "למחוק את \"${rec.movie.title}\"$subNote (${rec.sizeMbLabel}) מהמכשיר?",
                    color = SpotifySubtle,
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        OmniBeatMoviesStore.deleteDownloadedMovie(context, rec.movie)
                        pendingDeleteDownload = null
                        transientBanner = if (isEn) "Deleted from device" else "הסרט נמחק מהמכשיר"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935), contentColor = Color.White),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(if (isEn) "Delete" else "מחק", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteDownload = null }) {
                    Text(if (isEn) "Cancel" else "ביטול", color = SpotifySubtle)
                }
            }
        )
    }

    if (showSourcesDialog) {
        MovieSourcesManagerDialog(
            sources = sources,
            activeSourceId = activeSourceId,
            isEn = isEn,
            onDismiss = { showSourcesDialog = false },
            onSelect = { id ->
                OmniBeatMoviesStore.selectSource(context, id)
                showSourcesDialog = false
            },
            onAdd = { name, url ->
                OmniBeatMoviesStore.addCustomSource(context, name, url) != null
            },
            onRemove = { id ->
                OmniBeatMoviesStore.removeCustomSource(context, id)
            }
        )
    }

    if (showDirectLinkDialog) {
        DirectLinkStreamDialog(
            isEn = isEn,
            onDismiss = { showDirectLinkDialog = false },
            onLaunchLink = { rawUrl, customTitle ->
                showDirectLinkDialog = false
                val cleanUrl = rawUrl.trim()
                val detected = OmniBeatAdaptiveStreamRouter.classifyOrigin(cleanUrl)
                val finalTitle = customTitle.trim().ifBlank {
                    when (detected) {
                        MovieStreamOrigin.GOOGLE_DRIVE -> if (isEn) "Google Drive Movie" else "סרט מ-Google Drive"
                        MovieStreamOrigin.TELEGRAM -> if (isEn) "Telegram Stream" else "הזרמה מטלגרם"
                        MovieStreamOrigin.HLS_ADAPTIVE -> if (isEn) "HLS Stream" else "הזרמת HLS ישירה"
                        MovieStreamOrigin.DIRECT_VIDEO -> if (isEn) "Direct HD Video" else "וידאו ישיר HD"
                        MovieStreamOrigin.EMBED_PLAYER -> if (isEn) "Direct Embed Stream" else "נגן הזרמה ישיר"
                        else -> if (isEn) "Web Movie Stream" else "הזרמה מאתר"
                    }
                }
                val item = MovieItem(
                    id = "custom_link_${cleanUrl.hashCode()}",
                    title = finalTitle,
                    pageUrl = cleanUrl,
                    quality = "HD",
                    sourceId = "custom_direct_link"
                )
                val srv = MovieServerOption(
                    id = "custom_srv_${cleanUrl.hashCode()}",
                    label = "${detected.label(isEn)} (${OmniBeatAdaptiveStreamRouter.previewStrategyLabel(detected, isEn)})",
                    quality = "HD",
                    langLabel = detected.shortTag,
                    embedUrl = if (detected != MovieStreamOrigin.DIRECT_VIDEO) cleanUrl else "",
                    directStreamUrl = if (detected == MovieStreamOrigin.DIRECT_VIDEO) cleanUrl else "",
                    isHeadlessPageExtractor = (detected == MovieStreamOrigin.WEBSITE_PAGE)
                )
                launchCinemaPlayer(
                    detail = MovieDetailData(movie = item, servers = listOf(srv)),
                    serverIndex = 0,
                    resumeSec = 0L
                )
            }
        )
    }

    if (showAiRecommender) {
        OmniBeatAiMovieRecommenderOverlay(
            messages = aiMessages,
            selectedMood = aiSelectedMood,
            isThinking = aiIsThinking,
            referer = activeSource.baseUrl,
            isEn = isEn,
            onSelectMood = { m -> aiSelectedMood = if (aiSelectedMood?.key == m.key) null else m },
            onQuickMoodAsk = { m ->
                aiSelectedMood = m
                askAiForMovies(m, "")
            },
            onSendPrompt = { text -> askAiForMovies(aiSelectedMood, text) },
            onResetChat = {
                aiMessages = emptyList()
                aiSelectedMood = null
            },
            onSelectMovie = { pickedMovie ->
                showAiRecommender = false
                openMovieDetails(pickedMovie)
            },
            onSearchTitleInSource = { queryTitle ->
                showAiRecommender = false
                showSearchBar = true
                searchQuery = queryTitle
                runSearch()
            },
            onClose = { showAiRecommender = false }
        )
    }

}

@Composable
internal fun MovieDownloadOptionsDialog(
    movieTitle: String,
    isEn: Boolean,
    onDismiss: () -> Unit,
    onDownloadWithSubtitles: () -> Unit,
    onDownloadVideoOnly: () -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        title = {
            Text(
                if (isEn) "Download to Device" else "הורדת סרט למכשיר",
                color = SpotifyWhite,
                fontWeight = FontWeight.ExtraBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    movieTitle,
                    color = accent,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (isEn) "Saved to Downloads/OmniBeat Movies and available offline inside OmniBeat."
                    else "יישמר בתיקיית ההורדות במכשיר (Downloads/OmniBeat Movies) וגם ברשימת ההורדות לצפייה אופליין.",
                    color = SpotifySubtle,
                    fontSize = 12.sp
                )
                Button(
                    onClick = onDownloadWithSubtitles,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Rounded.Subtitles, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (isEn) "Download Movie + Subtitles" else "הורד סרט כולל כתוביות",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp
                    )
                }
                OutlinedButton(
                    onClick = onDownloadVideoOnly,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SpotifyWhite.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Icon(Icons.Rounded.Download, null, tint = SpotifyWhite, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (isEn) "Download Movie Only" else "הורד סרט בלבד",
                        color = SpotifyWhite,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isEn) "Cancel" else "ביטול", color = SpotifySubtle)
            }
        }
    )
}

@Composable
internal fun DirectLinkStreamDialog(
    isEn: Boolean,
    onDismiss: () -> Unit,
    onLaunchLink: (String, String) -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    var linkInput by remember { mutableStateOf("") }
    var titleInput by remember { mutableStateOf("") }
    var errMsg by remember { mutableStateOf<String?>(null) }

    val trimmed = linkInput.trim()
    val detectedOrigin = remember(trimmed) {
        if (trimmed.length >= 6) OmniBeatAdaptiveStreamRouter.classifyOrigin(trimmed) else null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Bolt, null, tint = accent, modifier = Modifier.size(22.dp))
                Text(
                    if (isEn) "Smart Stream Any Link" else "הזרמה חכמה מכל קישור",
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (isEn) "Paste a Google Drive, Telegram, MP4, HLS (.m3u8), or movie link."
                    else "הדבק קישור מ-Google Drive, טלגרם, MP4, HLS או אתר סרטים.",
                    color = SpotifySubtle,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                OutlinedTextField(
                    value = linkInput,
                    onValueChange = { linkInput = it; errMsg = null },
                    placeholder = { Text("https://drive.google.com/... / https://t.me/... / .m3u8 / .mp4") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    placeholder = { Text(if (isEn) "Movie title (optional)" else "שם הסרט (אופציונלי)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (detectedOrigin != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(accent.copy(alpha = 0.16f))
                            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            when (detectedOrigin) {
                                MovieStreamOrigin.GOOGLE_DRIVE -> Icons.Rounded.Cloud
                                MovieStreamOrigin.TELEGRAM -> Icons.Rounded.Send
                                MovieStreamOrigin.HLS_ADAPTIVE, MovieStreamOrigin.DIRECT_VIDEO -> Icons.Rounded.Bolt
                                MovieStreamOrigin.WEBSITE_PAGE -> Icons.Rounded.Language
                                else -> Icons.Rounded.PlayArrow
                            },
                            null,
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${if (isEn) "Detected" else "מקור שזוהה"}: ${detectedOrigin.label(isEn)}",
                                color = SpotifyWhite,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = OmniBeatAdaptiveStreamRouter.previewStrategyLabel(detectedOrigin, isEn),
                                color = accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                if (errMsg != null) {
                    Text(errMsg.orEmpty(), color = Color(0xFFFF8A80), fontSize = 11.5.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val u = linkInput.trim()
                    if (u.startsWith("http://", true) || u.startsWith("https://", true) || u.startsWith("tg://", true)) {
                        onLaunchLink(u, titleInput)
                    } else {
                        errMsg = if (isEn) "Enter a valid http/https/tg link" else "הזן קישור תקין המתחיל ב-http/https/tg"
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                shape = RoundedCornerShape(50)
            ) {
                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (isEn) "Stream Now" else "הפעל הזרמה", fontWeight = FontWeight.ExtraBold)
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
internal fun ActiveMovieDownloadCard(
    progress: MovieDownloadProgress,
    isEn: Boolean,
    onCancel: () -> Unit
) {
    val accent = lgAccent()
    val lg = LocalLiquidGlass.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp, tintColor = accent, tintStrength = 0.24f) else Modifier.background(SpotifyCard))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(progress.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val subTag = if (progress.includesSubtitles) (if (isEn) " • +Subtitles" else " • כולל כתוביות") else ""
                Text("${progress.statusLabel}$subTag", color = accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            }
            IconButton(onClick = onCancel, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Close, "Cancel Download", tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
            }
        }
        if (progress.progressPct >= 0) {
            LinearProgressIndicator(
                progress = { (progress.progressPct / 100f).coerceIn(0f, 1f) },
                color = accent,
                trackColor = Color.White.copy(alpha = 0.16f),
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50))
            )
        } else {
            LinearProgressIndicator(
                color = accent,
                trackColor = Color.White.copy(alpha = 0.16f),
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50))
            )
        }
    }
}

@Composable
internal fun DownloadedMovieRowCard(
    record: DownloadedMovieRecord,
    referer: String,
    isLiked: Boolean,
    isEn: Boolean,
    onPlayOffline: () -> Unit,
    onToggleLike: () -> Unit,
    onDownloadIconDeleteClick: () -> Unit
) {
    val accent = lgAccent()
    val lg = LocalLiquidGlass.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp) else Modifier.background(SpotifyCard))
            .clickable(onClick = onPlayOffline)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(modifier = Modifier.width(66.dp).height(94.dp).clip(RoundedCornerShape(10.dp))) {
            MoviePosterImage(
                url = record.movie.posterUrl,
                referer = referer,
                contentDescription = record.movie.title,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                record.movie.title,
                color = SpotifyWhite,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (record.sizeMbLabel.isNotBlank()) {
                    Text(record.sizeMbLabel, color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
                if (record.movie.year.isNotBlank()) {
                    Text("• ${record.movie.year}", color = SpotifySubtle, fontSize = 11.5.sp)
                }
            }
            if (record.includesSubtitles) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.2f))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Rounded.Subtitles, null, tint = accent, modifier = Modifier.size(12.dp))
                    Text(
                        if (isEn) "Includes Subtitles" else "כולל כתוביות",
                        color = accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IconButton(
                onClick = onDownloadIconDeleteClick,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.18f))
            ) {
                Icon(
                    Icons.Rounded.DownloadDone,
                    contentDescription = if (isEn) "Delete download" else "מחק הורדה",
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onToggleLike, modifier = Modifier.size(34.dp)) {
                Icon(
                    if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = "Like",
                    tint = if (isLiked) Color(0xFFFF4D9E) else SpotifySubtle,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
private fun MovieHeroCard(
    movie: MovieItem,
    referer: String,
    isLiked: Boolean,
    isSaved: Boolean,
    isEn: Boolean,
    onWatchClick: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleSave: () -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(230.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onWatchClick)
    ) {
        MoviePosterImage(
            url = movie.backdropUrl.ifBlank { movie.posterUrl },
            referer = referer,
            contentDescription = movie.title,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.12f),
                        0.45f to Color.Black.copy(alpha = 0.45f),
                        1f to Color.Black.copy(alpha = 0.92f)
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(movie.quality.ifBlank { "HD" }, color = onAccent, fontSize = 10.sp, fontWeight = FontWeight.Black)
                }
                if (movie.year.isNotBlank()) {
                    Text(movie.year, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                if (movie.rating.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFCA28), modifier = Modifier.size(14.dp))
                        Text(movie.rating, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Text(
                text = movie.title,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onWatchClick,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                    modifier = Modifier.height(38.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isEn) "Watch Now" else "צפה עכשיו", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                }
                IconButton(
                    onClick = onToggleLike,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                ) {
                    Icon(
                        if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        "Like",
                        tint = if (isLiked) Color(0xFFFF4D9E) else Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = onToggleSave,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                ) {
                    Icon(
                        if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        "Save",
                        tint = if (isSaved) accent else Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ContinueWatchingMovieCard(
    entry: MovieContinueEntry,
    referer: String,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    val accent = lgAccent()
    val lg = LocalLiquidGlass.current
    Column(
        modifier = Modifier
            .width(156.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp) else Modifier.background(SpotifyCard))
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(92.dp)) {
            MoviePosterImage(
                url = entry.movie.backdropUrl.ifBlank { entry.movie.posterUrl },
                referer = referer,
                contentDescription = entry.movie.title,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.62f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f))
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(13.dp))
            }
            LinearProgressIndicator(
                progress = { entry.progressFraction.coerceAtLeast(0.05f) },
                color = accent,
                trackColor = Color.White.copy(alpha = 0.25f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp)
            )
        }
        Column(modifier = Modifier.padding(9.dp)) {
            Text(entry.movie.title, color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                formatCinemaTime(entry.positionSec),
                color = SpotifySubtle,
                fontSize = 11.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MovieGridCard(
    movie: MovieItem,
    referer: String,
    isLiked: Boolean,
    isDownloaded: Boolean,
    onToggleLike: () -> Unit,
    onDownloadBadgeClick: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = lgAccent()
    val lg = LocalLiquidGlass.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp) else Modifier.background(SpotifyCard))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.69f)
        ) {
            MoviePosterImage(
                url = movie.posterUrl,
                referer = referer,
                contentDescription = movie.title,
                modifier = Modifier.fillMaxSize()
            )
            if (movie.rating.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFCA28), modifier = Modifier.size(12.dp))
                    Text(movie.rating, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (movie.quality.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.88f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(movie.quality.take(8), color = lgOnAccent(), fontSize = 9.5.sp, fontWeight = FontWeight.Black)
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.62f))
                    .clickable(onClick = onToggleLike),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    "Like",
                    tint = if (isLiked) Color(0xFFFF4D9E) else Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
            if (isDownloaded) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.90f))
                        .clickable(onClick = onDownloadBadgeClick),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.DownloadDone, "Downloaded", tint = lgOnAccent(), modifier = Modifier.size(15.dp))
                }
            }
        }
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = movie.title,
                color = SpotifyWhite,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 16.5.sp
            )
            if (movie.year.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(movie.year, color = SpotifySubtle, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun MovieDetailBottomSheet(
    movie: MovieItem,
    detail: MovieDetailData?,
    isLoading: Boolean,
    referer: String,
    isBuiltInSource: Boolean = true,
    isLiked: Boolean,
    isSaved: Boolean,
    downloadedRecord: DownloadedMovieRecord?,
    downloadProgress: MovieDownloadProgress?,
    isEn: Boolean,
    onDismiss: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleSave: () -> Unit,
    onSelectRelated: (MovieItem) -> Unit,
    onPlayOffline: () -> Unit,
    onDownloadClick: (Int) -> Unit,
    onPlayServer: (Int) -> Unit
) {
    val context = LocalContext.current
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    var selectedServerIdx by remember(movie.pageUrl) { mutableIntStateOf(0) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
                MoviePosterImage(
                    url = movie.posterUrl,
                    referer = referer,
                    contentDescription = movie.title,
                    modifier = Modifier
                        .width(108.dp)
                        .height(156.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(movie.title, color = SpotifyWhite, fontSize = 18.5.sp, fontWeight = FontWeight.Black, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (movie.year.isNotBlank()) {
                            Text(movie.year, color = SpotifySubtle, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (movie.rating.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFCA28), modifier = Modifier.size(14.dp))
                                Text(movie.rating, color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        val dur = detail?.durationLabel?.ifBlank { movie.durationLabel }.orEmpty()
                        if (dur.isNotBlank()) {
                            Text(dur, color = SpotifySubtle, fontSize = 12.sp)
                        }
                    }
                    val genres = detail?.genres?.ifEmpty { movie.genres }.orEmpty()
                    if (genres.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(genres) { g ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(SpotifyCard)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(g, color = SpotifySubtle, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { if (downloadedRecord != null) onPlayOffline() else onPlayServer(selectedServerIdx) },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (downloadedRecord != null) (if (isEn) "Play Offline" else "נגן מאופליין")
                        else (if (isEn) "Stream" else "נגן סרט"),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp
                    )
                }
                IconButton(
                    onClick = onToggleLike,
                    modifier = Modifier.size(46.dp).clip(CircleShape).background(SpotifyCard)
                ) {
                    Icon(
                        if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        "Like",
                        tint = if (isLiked) Color(0xFFFF4D9E) else SpotifyWhite
                    )
                }
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(if (downloadedRecord != null) accent.copy(alpha = 0.22f) else SpotifyCard)
                        .clickable { onDownloadClick(selectedServerIdx) },
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        downloadProgress != null -> {
                            CircularProgressIndicator(
                                color = accent,
                                strokeWidth = 2.2.dp,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        downloadedRecord != null -> {
                            Icon(Icons.Rounded.DownloadDone, "Delete download", tint = accent, modifier = Modifier.size(22.dp))
                        }
                        else -> {
                            Icon(Icons.Rounded.Download, "Download", tint = SpotifyWhite, modifier = Modifier.size(22.dp))
                        }
                    }
                }
                IconButton(
                    onClick = onToggleSave,
                    modifier = Modifier.size(46.dp).clip(CircleShape).background(SpotifyCard)
                ) {
                    Icon(
                        if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        "Watchlist",
                        tint = if (isSaved) accent else SpotifyWhite
                    )
                }
                IconButton(
                    onClick = {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            val sharePayload = if (isBuiltInSource && DooPlayMoviesRepository.isSourceWebsiteUrl(movie.pageUrl, referer)) {
                                "${movie.title} • OmniBeat"
                            } else {
                                "${movie.title}\n${movie.pageUrl}"
                            }
                            putExtra(Intent.EXTRA_TEXT, sharePayload)
                        }, movie.title))
                    },
                    modifier = Modifier.size(46.dp).clip(CircleShape).background(SpotifyCard)
                ) {
                    Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite)
                }
            }

            if (downloadedRecord != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val subLabel = if (downloadedRecord.includesSubtitles) (if (isEn) " • Includes Subtitles" else " • כולל כתוביות") else ""
                    Text(
                        if (isEn) "Downloaded (${downloadedRecord.sizeMbLabel})$subLabel"
                        else "הורד למכשיר (${downloadedRecord.sizeMbLabel})$subLabel",
                        color = accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = { onPlayServer(selectedServerIdx) }) {
                        Text(if (isEn) "Stream Online" else "הזרם אונליין", color = SpotifySubtle, fontSize = 12.sp)
                    }
                }
            }

            if (isLoading) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Text(
                        if (isEn) "Filtering & verifying best servers..." else "מסנן שרתים לא תקינים ומאתר הזרמה מהירה...",
                        color = SpotifySubtle,
                        fontSize = 12.5.sp
                    )
                }
            } else if (detail != null && detail.servers.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (isEn) "Verified Servers (${detail.servers.size})" else "שרתים מאומתים (${detail.servers.size})",
                        color = SpotifyWhite,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp
                    )
                    if (detail.filteredServersCount > 0) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF13241B))
                                .border(1.dp, Color(0xFF2ED573).copy(alpha = 0.45f), RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, null, tint = Color(0xFF2ED573), modifier = Modifier.size(12.dp))
                            Text(
                                text = if (isEn) "Filtered ${detail.filteredServersCount} dead" else "סוננו ${detail.filteredServersCount} לא רלוונטיים",
                                color = Color(0xFF8BE9B2),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(detail.servers) { idx, srv ->
                        FilterChip(
                            selected = selectedServerIdx == idx,
                            onClick = { selectedServerIdx = idx },
                            leadingIcon = { Icon(Icons.Rounded.Dns, null, modifier = Modifier.size(15.dp)) },
                            label = { Text(srv.label, fontSize = 12.sp, maxLines = 1) }
                        )
                    }
                }
            }

            val syn = detail?.synopsis?.ifBlank { movie.synopsis }.orEmpty()
            if (syn.isNotBlank()) {
                Text(if (isEn) "Overview" else "תקציר", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(syn, color = SpotifySubtle, fontSize = 13.sp, lineHeight = 19.sp)
            }

            if (detail != null && detail.relatedMovies.isNotEmpty()) {
                Text(if (isEn) "More Like This" else "סרטים דומים", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(detail.relatedMovies, key = { "rel_${it.id}" }) { rel ->
                        Column(
                            modifier = Modifier
                                .width(104.dp)
                                .clickable { onSelectRelated(rel) }
                        ) {
                            MoviePosterImage(
                                url = rel.posterUrl,
                                referer = referer,
                                contentDescription = rel.title,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(148.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(rel.title, color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MovieSourcesManagerDialog(
    sources: List<MovieSourceSite>,
    activeSourceId: String,
    isEn: Boolean,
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
                if (isEn) "Streaming Sources" else "מקורות הזרמת סרטים",
                color = SpotifyWhite,
                fontWeight = FontWeight.ExtraBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            Text(
                                text = if (src.isBuiltIn) {
                                    if (isEn) "Built-in Server (HE)" else "שרת מובנה (עברית)"
                                } else src.name,
                                color = SpotifyWhite,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            )
                            Text(
                                text = if (src.isBuiltIn) {
                                    if (isEn) "Default built-in streaming source" else "מקור ברירת מחדל מובנה"
                                } else src.baseUrl,
                                color = SpotifySubtle,
                                fontSize = 11.sp,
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
                HorizontalDivider(color = SpotifyCard)
                Text(
                    if (isEn) "Add Custom Streaming Source:" else "הוסף מקור הזרמה נוסף:",
                    color = SpotifyWhite,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    placeholder = { Text(if (isEn) "Site name (optional)" else "שם המקור (אופציונלי)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it; errMsg = null },
                    placeholder = { Text("https://...") },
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
                        errMsg = if (isEn) "Invalid URL" else "כתובת אתר לא תקינה"
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                shape = RoundedCornerShape(50)
            ) {
                Text(if (urlInput.isBlank()) (if (isEn) "Close" else "סגור") else (if (isEn) "Add & Switch" else "הוסף והפעל"), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isEn) "Cancel" else "ביטול", color = SpotifySubtle)
            }
        }
    )
}

// =====================================================================
// 2. IRONCLAD ZERO-WEBSITE CINEMA PLAYER (Detached Off-Tree Extractor + Hard Domain Firewall + Native VideoView)
// =====================================================================

private enum class CinemaAspectMode(val labelHe: String, val labelEn: String, val cssFit: String, val scale: Float) {
    FIT("התאמה", "Fit", "contain", 1.0f),
    FILL("מילוי מסך", "Fill", "cover", 1.0f),
    STRETCH("מתיחה", "Stretch", "fill", 1.0f),
    ZOOM("זום 115%", "Zoom 115%", "cover", 1.15f);
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

private enum class CinemaPlayerStage {
    EXTRACTING,
    NATIVE_VIDEO,
    CLEAN_EMBED,
    ERROR_OR_LOGIN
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
    "drive.google.com", "docs.google.com"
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
    val pathOnly = clean.lowercase().substringBefore('?').substringBefore('#')
    return pathOnly.endsWith(".vtt") || pathOnly.endsWith(".srt") || pathOnly.endsWith(".sub") ||
        clean.contains("wizdom.xyz/api/files/sub", true) ||
        clean.contains("wizdom.xyz/files/sub", true) ||
        clean.contains("opensubtitles", true)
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
    try { window.open = function() { return null; }; } catch(e) {}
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

        function scrubAdOverlays() {
            try {
                var badEls = document.querySelectorAll('ins.adsbygoogle, [id*="popunder" i], [class*="popunder" i], [id*="ad-overlay" i], [class*="ad-overlay" i], a[target="_blank"][style*="fixed"]');
                for (var i = 0; i < badEls.length; i++) {
                    badEls[i].remove();
                }
                var tinyFrames = document.querySelectorAll('iframe');
                for (var tf = 0; tf < tinyFrames.length; tf++) {
                    var tr = tinyFrames[tf].getBoundingClientRect();
                    if ((tr.width > 0 && tr.width <= 3 && tr.height > 0 && tr.height <= 3) || tinyFrames[tf].style.display === 'none') {
                        tinyFrames[tf].remove();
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
                    if (z >= 9999) {
                        var rect = node.getBoundingClientRect();
                        var txt = (node.innerText || '').trim();
                        if (rect.width >= vw * 0.7 && rect.height >= vh * 0.7 && txt.length < 4) {
                            node.style.pointerEvents = 'none';
                            node.style.display = 'none';
                        }
                    }
                }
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

        function findVideo() {
            var docs = collectDocs();
            var best = null;
            for (var d = 0; d < docs.length; d++) {
                var vids = docs[d].querySelectorAll('video');
                for (var i = 0; i < vids.length; i++) {
                    var cand = vids[i];
                    var score = ((cand.videoWidth || 0) > 0 ? 1000 : 0) + (cand.readyState || 0) * 100 + (isFinite(cand.duration) && cand.duration > 5 ? 500 : 0);
                    var bestScore = best ? (((best.videoWidth || 0) > 0 ? 1000 : 0) + (best.readyState || 0) * 100 + (isFinite(best.duration) && best.duration > 5 ? 500 : 0)) : -1;
                    if (score >= bestScore) best = cand;
                }
            }
            return best;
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
                if (v.paused) {
                    try { var pr = v.play(); if (pr && pr.catch) pr.catch(function(){}); } catch(e) {}
                } else {
                    v.pause();
                }
                return 'ok';
            },
            play: function() {
                var v = findVideo();
                if (!v) return 'no_video';
                try { var pr = v.play(); if (pr && pr.catch) pr.catch(function(){}); } catch(e) {}
                return 'ok';
            },
            pause: function() {
                var v = findVideo();
                if (!v) return 'no_video';
                v.pause();
                return 'ok';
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
                var v = findVideo();
                if (!v) return 'no_video';
                v.style.objectFit = fit; v.style.width = '100%'; v.style.height = '100%';
                return 'ok';
            }
        };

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
                                        var epOnlyM = txt.match(/(?:episode|ep\.?|פרק)\s*(\d{1,3}) /i);
                                        window.OmniCinemaBridge.onNextEpisodeButtonClicked(SECRET, SESSION, 0, epOnlyM ? (parseInt(epOnlyM[1], 10) || 0) : 0);
                                    }
                                    return;
                                }
                                if (txt.length > 0 && txt.length <= 42) {
                                    var pickSE = txt.match(/ S(\d{1,2})\s*[:.\-]?\s*E(\d{1,3}) /i);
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
            scrubAdOverlays();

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
                    var fallbackCue = '';
                    for (var i = 0; i < v.textTracks.length; i++) {
                        var tt = v.textTracks[i];
                        var kind = (tt.kind || '').toLowerCase();
                        // STRICTLY ignore metadata/chapters/descriptions tracks (those carry sprite thumbnails!)
                        if (kind !== 'subtitles' && kind !== 'captions') continue;
                        if (tt.mode === 'disabled') tt.mode = 'hidden';
                        if (tt.activeCues && tt.activeCues.length > 0) {
                            var parts = [];
                            for (var c = 0; c < tt.activeCues.length; c++) {
                                var ct = tt.activeCues[c].text || '';
                                if (ct && !isSpriteCueText(ct)) parts.push(ct);
                            }
                            var joined = parts.join('\n').trim();
                            if (joined && !isSpriteCueText(joined)) {
                                var tLang = (tt.language || '').toLowerCase();
                                if (tLang.indexOf('he') === 0 || tLang.indexOf('iw') === 0) {
                                    cueTxt = joined;
                                    break;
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
                        runCatching { webViewRef?.onPause() }
                        if (stage == CinemaPlayerStage.NATIVE_VIDEO) {
                            runCatching {
                                if (nativeVideoViewRef?.isPlaying == true) {
                                    nativeVideoViewRef?.pause()
                                    isPlaying = false
                                }
                            }
                        }
                    }
                    Lifecycle.Event.ON_RESUME -> {
                        runCatching { webViewRef?.onResume() }
                    }
                    else -> Unit
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        }
    }

    DisposableEffect(activity, orientationMode) {
        val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        activity?.requestedOrientation = when (orientationMode) {
            CinemaOrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            CinemaOrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            CinemaOrientationMode.AUTO_SENSOR -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            activity?.window?.attributes = activity?.window?.attributes?.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity?.window?.insetsController?.let { ic ->
                ic.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                ic.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            activity?.window?.decorView?.systemUiVisibility = (
                android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                    android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = prevOrientation
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                activity?.window?.insetsController?.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            }
            if (currentPosSec > 5L) {
                OmniBeatMoviesStore.saveWatchProgress(context, activeMovie, currentPosSec, durationSec, serverIdx, trackedSeasonNum, trackedEpisodeNum)
            }
            runCatching { nativeVideoViewRef?.stopPlayback() }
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
                if (stage == CinemaPlayerStage.EXTRACTING && serverIdx == watchedIdx && embedSessionToken == watchedSession && activeEmbedUrl.isNotBlank()) {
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
    // If VideoView fails to prepare or renders 0 frames at 00:00 for 6.5s, fall back to CLEAN_EMBED or switch server!
    LaunchedEffect(stage, nativeVideoUrl, nativeHasPrepared, nativeHasRenderedVideo, serverIdx, reloadNonce) {
        if (stage == CinemaPlayerStage.NATIVE_VIDEO && nativeVideoUrl.isNotBlank() && !nativeHasRenderedVideo) {
            val watchedUrl = nativeVideoUrl
            val watchedIdx = serverIdx
            delay(6_500L)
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
            val js = """(function(){try{var st=document.getElementById('__omni_pic_flt');if(!st){st=document.createElement('style');st.id='__omni_pic_flt';(document.head||document.documentElement).appendChild(st);}st.textContent='video,iframe{filter:$filterCss !important;}';}catch(e){}})();"""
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

    fun playOnly() {
        if (stage == CinemaPlayerStage.NATIVE_VIDEO) {
            val vv = nativeVideoViewRef ?: return
            if (!nativeHasPrepared) return
            runCatching {
                if (!vv.isPlaying) vv.start()
                isPlaying = true
            }
        } else {
            execJsWithWebKeyFallback("window.__omniVideoCtrl ? window.__omniVideoCtrl.play() : 'no_video'", KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_SPACE)
            isPlaying = true
        }
    }

    fun pauseOnly() {
        if (stage == CinemaPlayerStage.NATIVE_VIDEO) {
            val vv = nativeVideoViewRef ?: return
            if (!nativeHasPrepared) return
            runCatching {
                if (vv.isPlaying) vv.pause()
                isPlaying = false
                if (currentPosSec > 5L) OmniBeatMoviesStore.saveWatchProgress(context, activeMovie, currentPosSec, durationSec, serverIdx, trackedSeasonNum, trackedEpisodeNum)
            }
        } else {
            execJsWithWebKeyFallback("window.__omniVideoCtrl ? window.__omniVideoCtrl.pause() : 'no_video'", KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_SPACE)
            isPlaying = false
            if (currentPosSec > 5L) {
                OmniBeatMoviesStore.saveWatchProgress(context, activeMovie, currentPosSec, durationSec, serverIdx, trackedSeasonNum, trackedEpisodeNum)
            }
        }
    }

    fun togglePlayPause() {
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
        } else {
            execJsWithWebKeyFallback("window.__omniVideoCtrl ? window.__omniVideoCtrl.toggle() : 'no_video'", KeyEvent.KEYCODE_SPACE)
            isPlaying = !isPlaying
            if (!isPlaying && currentPosSec > 5L) {
                OmniBeatMoviesStore.saveWatchProgress(context, activeMovie, currentPosSec, durationSec, serverIdx, trackedSeasonNum, trackedEpisodeNum)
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

    fun ingestSniffedSubtitleUrl(url: String) {
        val clean = url.trim()
        if (!isLikelyRealSubtitleUrl(clean) || clean in failedSubUrls) return
        OmniBeatDetectedStreamCache.recordSubtitle(activeMovie.pageUrl, clean)
        scope.launch {
            if (subtitleTracks.any { it.url.equals(clean, true) }) return@launch
            val isHe = clean.contains("/he", true) || clean.contains(".he.", true) || clean.contains("heb", true) || clean.contains("iw", true)
            val loaded = OmniBeatSubtitleSourcesEngine.downloadAndParseSubtitle(
                url = clean,
                label = if (isHe) "עברית (מהמקור)" else "כתוביות מהמקור #${subtitleTracks.size + 1}",
                language = if (isHe) "he" else "auto",
                referer = activeEmbedUrl.ifBlank { activeMovie.pageUrl }
            )
            if (loaded != null && loaded.cues.isNotEmpty()) {
                val merged = (subtitleTracks + loaded).distinctBy { it.url.trim().lowercase().ifBlank { it.id } }
                subtitleTracks = merged
                val cur = merged.getOrNull(activeSubIndex)
                val curIsHe = cur != null && (cur.language.equals("he", true) || cur.label.contains("עברית")) && cur.cues.isNotEmpty()
                if (!userManuallySelectedSub && (activeSubIndex < 0 || (!curIsHe && isHe))) {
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
            else -> onClose()
        }
    }

    val useFullCinemaHud = !isCleanScreen && (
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
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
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
                                    if (u.contains("disable-devtool", true) || u.contains("devtool-detect", true)) {
                                        val noopJs = "window.DisableDevtool=function(){};".toByteArray(Charsets.UTF_8)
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
                                if (isLikelyRealSubtitleUrl(u)) {
                                    view?.post { ingestSniffedSubtitleUrl(u) }
                                } else if (isSniffableVideoUrl(u) || hasRangeHdr || fetchDest == "video" || fetchDest == "audio") {
                                    OmniBeatDetectedStreamCache.recordStream(latestMoviePageUrl, u, ref, reqHdrs)
                                    view?.post {
                                        hasSniffedAnyMedia = true
                                        showStallSwitchHint = false
                                    }
                                    if (isGetMethod && !isLikelySegmentMediaUrl(u) && bgProbedUrls.putIfAbsent(u, true) == null && bgProbeCount.incrementAndGet() <= 24) {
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
                                        if (isNotJsOrImg && bgProbedUrls.putIfAbsent(u, true) == null && bgProbeCount.incrementAndGet() <= 24) {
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
                                val isPlayerSubframeErr = request?.isForMainFrame == false &&
                                    !isAssetExt &&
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
                        val loadKey = "$safeExternalEmbedUrl#$reloadNonce#$embedSessionToken"
                        tag = loadKey
                        if (safeExternalEmbedUrl.isNotBlank()) {
                            loadUrl(safeExternalEmbedUrl)
                        }
                        webViewRef = this
                    }
                },
                update = { wv ->
                    val loadKey = "$safeExternalEmbedUrl#$reloadNonce#$embedSessionToken"
                    if (wv.tag != loadKey) {
                        wv.tag = loadKey
                        wv.stopLoading()
                        if (safeExternalEmbedUrl.isNotBlank()) {
                            wv.loadUrl(safeExternalEmbedUrl)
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
                                    runCatching { setAudioFocusRequest(AudioManager.AUDIOFOCUS_NONE) }
                                }
                                layoutParams = FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    android.view.Gravity.CENTER
                                )
                                val headers = mutableMapOf(
                                    "User-Agent" to DooPlayMoviesRepository.MOBILE_UA
                                )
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

        // ------------------------------------------------------------------
        // LAYER D: OPAQUE DARK CINEMA SPLASH DURING EXTRACTION / CONNECTION
        // ------------------------------------------------------------------
        if (stage == CinemaPlayerStage.EXTRACTING) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF07080D))
            ) {
                if (activeMovie.backdropUrl.isNotBlank() || activeMovie.posterUrl.isNotBlank()) {
                    MoviePosterImage(
                        url = activeMovie.backdropUrl.ifBlank { activeMovie.posterUrl },
                        referer = source.baseUrl,
                        contentDescription = activeMovie.title,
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
                        if (resolvedDetail.servers.size > 1) {
                            OutlinedButton(
                                onClick = { showServersSheet = true },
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
                        text = activeMovie.title,
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = extractorStatusText,
                        color = accent,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )

                    val curSrvLabel = resolvedDetail.servers.getOrNull(serverIdx)?.label.orEmpty()
                    if (curSrvLabel.isNotBlank()) {
                        Text(
                            text = curSrvLabel,
                            color = Color.White.copy(alpha = 0.62f),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        // ------------------------------------------------------------------
        // LAYER E: CLEAN DARK RECOVERY / LOGIN OVERLAY (Never Dumps Raw Website!)
        // ------------------------------------------------------------------
        if (stage == CinemaPlayerStage.ERROR_OR_LOGIN) {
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
                    Icon(
                        Icons.Rounded.Movie,
                        null,
                        tint = accent,
                        modifier = Modifier.size(38.dp)
                    )
                    Text(
                        text = activeMovie.title,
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
                        if (resolvedDetail.servers.size > 1) {
                            Button(
                                onClick = { showServersSheet = true },
                                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                                shape = RoundedCornerShape(50)
                            ) {
                                Icon(Icons.Rounded.Dns, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (isEn) "Switch Server" else "החלף שרת", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                userPickedServerManually = false
                                triedServers = emptySet()
                                reloadNonce++
                            },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.4f))
                        ) {
                            Text(if (isEn) "Retry" else "נסה שוב", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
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
                    .padding(bottom = (if (controlsVisible) subStyle.bottomPaddingDp + 64f else subStyle.bottomPaddingDp).dp)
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

        // Compact floating top bar when interacting directly with CLEAN_EMBED (hidden completely in Clean Screen mode!)
        if (!isCleanScreen && stage == CinemaPlayerStage.CLEAN_EMBED && (!hasActiveEmbedVideo || interactiveSourceMode)) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .padding(start = 14.dp, end = 14.dp, top = if (isLandscape) 12.dp else 10.dp, bottom = 6.dp),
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
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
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
                            .clickable { showHeadphoneSheet = true }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(
                                Icons.Rounded.Headphones,
                                "Headphones",
                                tint = if (connectedHeadphoneName != null) Color(0xFF4ADE80) else if (displayPrefs.headphoneGesturesEnabled) accent else Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (isEn) "Headset" else "אוזניות",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    if (resolvedDetail.servers.size > 1) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.62f))
                                .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(50))
                                .clickable { showServersSheet = true }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Rounded.Dns, null, tint = accent, modifier = Modifier.size(14.dp))
                                Text(if (isEn) "Servers (${resolvedDetail.servers.size})" else "שרתים (${resolvedDetail.servers.size})", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.62f))
                                .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(50))
                                .clickable {
                                    userPickedServerManually = true
                                    val nextIdx = (serverIdx + 1) % resolvedDetail.servers.size
                                    triedServers = triedServers - nextIdx
                                    serverIdx = nextIdx
                                    reloadNonce++
                                }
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
                            .background(if (activeDlProg != null) Color(0xCC2A1418) else if (downloadedRec != null) accent.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.62f))
                            .border(1.dp, if (activeDlProg != null) Color(0xFFFF6E6E) else accent.copy(alpha = 0.72f), RoundedCornerShape(50))
                            .clickable {
                                when {
                                    downloadedRec != null -> showDeleteDownloadDialog = true
                                    activeDlProg != null -> {
                                        OmniBeatMovieDownloadManager.cancelDownload(activeMovie.id)
                                        cinemaBannerText = if (isEn) "Download cancelled" else "ההורדה בוטלה"
                                    }
                                    else -> showDownloadChoiceDialog = true
                                }
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (activeDlProg != null) {
                                CircularProgressIndicator(
                                    color = accent,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(12.dp)
                                )
                            } else {
                                Icon(
                                    if (downloadedRec != null) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                    null,
                                    tint = accent,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            val dlLabel = when {
                                activeDlProg != null && activeDlProg.progressPct >= 0 -> "${activeDlProg.progressPct}%"
                                activeDlProg != null -> if (isEn) "Cancel" else "בטל"
                                downloadedRec != null -> if (isEn) "Saved" else "הורד"
                                else -> if (isEn) "Download" else "הורדה"
                            }
                            Text(dlLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            if (activeDlProg != null) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = if (isEn) "Cancel download" else "בטל הורדה",
                                    tint = Color(0xFFFF8A80),
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (displayPrefs.hasActiveDisplayAdjustments()) accent.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.62f))
                            .border(1.dp, if (displayPrefs.hasActiveDisplayAdjustments()) accent else Color.White.copy(alpha = 0.28f), RoundedCornerShape(50))
                            .clickable { showToolsSheet = true }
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
                            .background(if (subStyle.enabled && subtitleTracks.isNotEmpty()) accent.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.62f))
                            .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(50))
                            .clickable { showSubtitlesSheet = true }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Rounded.Subtitles, null, tint = accent, modifier = Modifier.size(14.dp))
                            Text(if (subtitleTracks.isNotEmpty()) "${subtitleTracks.size}" else (if (isEn) "CC" else "כתוביות"), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (hasActiveEmbedVideo) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.62f))
                                .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(50))
                                .clickable { interactiveSourceMode = false; controlsVisible = true }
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
                            .clickable {
                                isCleanScreen = true
                                controlsVisible = false
                                showStallSwitchHint = false
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Rounded.VisibilityOff, null, tint = Color.White, modifier = Modifier.size(14.dp))
                            Text(if (isEn) "Clean" else "מסך נקי", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.62f))
                            .clickable {
                            val nextO = orientationMode.next()
                            orientationMode = nextO
                            OmniBeatMoviesStore.updateDisplayPrefs(context) { it.copy(orientationMode = nextO) }
                            gestureHudIcon = Icons.Rounded.ScreenRotation
                            gestureHudLabel = nextO.label(isEn)
                        },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.ScreenRotation, "Rotate", tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                }
            }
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
                            IconButton(onClick = onClose) {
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
        MovieDownloadOptionsDialog(
            movieTitle = activeMovie.title,
            isEn = isEn,
            onDismiss = {
                showDownloadChoiceDialog = false
                explicitDownloadUrl = ""
                explicitDownloadReferer = ""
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
                    preferredSubtitleTrack = activeSubTrack,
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
        ModalBottomSheet(
            onDismissRequest = { showServersSheet = false },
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
                            if (isEn) "Switch Server (${resolvedDetail.servers.size})" else "החלפת שרת (${resolvedDetail.servers.size})",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        if (resolvedDetail.filteredServersCount > 0) {
                            Text(
                                text = if (isEn) "${resolvedDetail.filteredServersCount} dead/slow filtered" else "סוננו ${resolvedDetail.filteredServersCount} שרתים לא תקינים",
                                color = Color(0xFF8BE9B2),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    TextButton(
                        enabled = !isRescanningServers,
                        onClick = {
                            scope.launch {
                                isRescanningServers = true
                                OmniBeatServerHealthEngine.clearHealthCache()
                                val refreshed = OmniBeatServerHealthEngine.filterAndRankServersDetailed(
                                    servers = resolvedDetail.servers,
                                    referer = activeMovie.pageUrl,
                                    sourceBaseUrl = source.baseUrl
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
                        }
                    ) {
                        if (isRescanningServers) {
                            CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                        } else {
                            Icon(Icons.Rounded.Refresh, null, tint = accent, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(if (isEn) "Rescan" else "סרוק מחדש", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                resolvedDetail.servers.forEachIndexed { idx, srv ->
                    val sel = idx == serverIdx
                    val srvUrlPreview = srv.directStreamUrl.ifBlank { srv.embedUrl }
                    val latencyMs = OmniBeatServerHealthEngine.getCachedLatencyMs(srvUrlPreview)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (sel) accent.copy(alpha = 0.22f) else SpotifyCard)
                            .clickable {
                                userPickedServerManually = true
                                triedServers = triedServers - idx
                                serverIdx = idx
                                reloadNonce++
                                showServersSheet = false
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val srvOrigin = OmniBeatAdaptiveStreamRouter.classifyOrigin(srvUrlPreview, source.baseUrl, srv.isHeadlessPageExtractor)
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

// 3. OFFLINE DOWNLOADED MOVIE CINEMA PLAYER (Native VideoView + Saved SRT Subtitles!)
// =====================================================================
@Composable
fun OmniBeatOfflineMoviePlayer(
    record: DownloadedMovieRecord,
    initialResumeSec: Long = 0L,
    isEn: Boolean = false,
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

    var activeRecord by remember(record.videoFilePath) { mutableStateOf(record) }
    var isCheckingOrRepairing by remember(record.videoFilePath) { mutableStateOf(true) }
    var isRepairingSeekIndex by remember(record.videoFilePath) { mutableStateOf(false) }
    var repairPct by remember(record.videoFilePath) { mutableIntStateOf(0) }

    val isLiked = likedMovies.any { it.pageUrl == activeRecord.movie.pageUrl }

    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }
    var hasPrepared by remember(activeRecord.videoFilePath) { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(true) }
    var currentPosSec by remember { mutableLongStateOf(initialResumeSec) }
    var durationSec by remember { mutableLongStateOf(0L) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPosSec by remember { mutableLongStateOf(initialResumeSec) }
    var seekGraceUntilMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember(record.videoFilePath) { mutableFloatStateOf(displayPrefs.defaultPlaybackSpeed) }
    var aspectMode by remember { mutableStateOf(CinemaAspectMode.FIT) }
    var orientationMode by remember { mutableStateOf(displayPrefs.orientationMode) }
    val isLandscape = orientationMode != CinemaOrientationMode.PORTRAIT
    var isLocked by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var isCleanScreen by remember(record.videoFilePath) { mutableStateOf(false) }
    var isTranslatingSub by remember { mutableStateOf(false) }
    var translateSubPct by remember { mutableIntStateOf(0) }
    var sleepRemainingMin by remember { mutableIntStateOf(0) }

    var subtitleTracks by remember { mutableStateOf<List<MovieSubtitleTrack>>(emptyList()) }
    var activeSubIndex by remember { mutableIntStateOf(-1) }
    var showSubtitlesSheet by remember { mutableStateOf(false) }
    var showToolsSheet by remember { mutableStateOf(false) }
    var showHeadphoneSheet by remember { mutableStateOf(false) }
    var gestureHudLabel by remember { mutableStateOf<String?>(null) }
    var gestureHudIcon by remember { mutableStateOf<ImageVector>(Icons.Rounded.VolumeUp) }
    var seekFeedbackText by remember { mutableStateOf<String?>(null) }
    var connectedHeadphoneName by remember { mutableStateOf<String?>(null) }
    var isMuted by remember(record.videoFilePath) { mutableStateOf(false) }
    var isHold2xActive by remember { mutableStateOf(false) }
    var preHoldSpeed by remember { mutableFloatStateOf(1.0f) }
    var loopPointASec by remember(record.videoFilePath) { mutableLongStateOf(-1L) }
    var loopPointBSec by remember(record.videoFilePath) { mutableLongStateOf(-1L) }
    val movieBookmarkKey = remember(activeRecord.movie.pageUrl) { activeRecord.movie.pageUrl.trim().trimEnd('/').lowercase() }
    val movieBookmarks = allSceneBookmarks[movieBookmarkKey].orEmpty()

    // One-time automatic lossless seek-index repair for previously downloaded .ts / fragmented .mp4 files
    LaunchedEffect(record.videoFilePath) {
        isCheckingOrRepairing = true
        isRepairingSeekIndex = false
        repairPct = 0
        val needsFix = withContext(Dispatchers.IO) {
            OmniBeatMovieDownloadManager.needsSeekIndexRepair(File(record.videoFilePath))
        }
        if (needsFix) {
            isRepairingSeekIndex = true
            val fixed = OmniBeatMovieDownloadManager.ensureSeekableOfflineRecord(
                context = context,
                record = record,
                onProgressPct = { pct -> repairPct = pct }
            )
            activeRecord = fixed
            isRepairingSeekIndex = false
        } else {
            activeRecord = record
        }
        isCheckingOrRepairing = false
    }

    LaunchedEffect(activeRecord.subtitleFilePath) {
        if (activeRecord.subtitleFilePath.isNotBlank()) {
            val loaded = withContext(Dispatchers.IO) {
                val f = File(activeRecord.subtitleFilePath)
                if (f.exists() && f.length() > 10L) {
                    val cues = MovieSubtitleParser.parse(f.readText(Charsets.UTF_8))
                    if (cues.isNotEmpty()) {
                        MovieSubtitleTrack(
                            id = "offline_sub",
                            label = activeRecord.subtitleLabel.ifBlank { if (isEn) "Downloaded Subtitles" else "כתוביות שמורות" },
                            cues = cues,
                            isFromSource = true
                        )
                    } else null
                } else null
            }
            if (loaded != null) {
                subtitleTracks = listOf(loaded)
                activeSubIndex = 0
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

    DisposableEffect(activity) {
        val owner = activity as? LifecycleOwner
        if (owner == null) {
            onDispose {}
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> {
                        if (currentPosSec > 5L) {
                            OmniBeatMoviesStore.saveWatchProgress(context, activeRecord.movie, currentPosSec, durationSec, 0)
                        }
                        runCatching {
                            if (videoViewRef?.isPlaying == true) {
                                videoViewRef?.pause()
                                isPlaying = false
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

    DisposableEffect(activity, orientationMode) {
        val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        activity?.requestedOrientation = when (orientationMode) {
            CinemaOrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            CinemaOrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            CinemaOrientationMode.AUTO_SENSOR -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            activity?.window?.attributes = activity?.window?.attributes?.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity?.window?.insetsController?.let { ic ->
                ic.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                ic.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = prevOrientation
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                activity?.window?.insetsController?.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            }
            if (currentPosSec > 5L) {
                OmniBeatMoviesStore.saveWatchProgress(context, activeRecord.movie, currentPosSec, durationSec, 0)
            }
            runCatching { videoViewRef?.stopPlayback() }
        }
    }

    LaunchedEffect(videoViewRef, hasPrepared) {
        while (true) {
            val vv = videoViewRef
            if (vv != null && hasPrepared) {
                runCatching {
                    val pos = (vv.currentPosition / 1000L).coerceAtLeast(0L)
                    val dur = (vv.duration / 1000L).coerceAtLeast(0L)
                    if (!isScrubbing && System.currentTimeMillis() >= seekGraceUntilMs) {
                        currentPosSec = pos
                    }
                    if (dur > 0L) durationSec = dur
                    isPlaying = vv.isPlaying
                }
            }
            delay(250L)
        }
    }

    LaunchedEffect(controlsVisible, isPlaying, isLocked, isScrubbing) {
        if (controlsVisible && isPlaying && !isLocked && !isScrubbing) {
            delay(4_500L)
            controlsVisible = false
        }
    }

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

    DisposableEffect(mediaPlayerRef, displayPrefs.audioBoostPercent, hasPrepared) {
        var enhancer: LoudnessEnhancer? = null
        val mp = mediaPlayerRef
        if (hasPrepared && mp != null && displayPrefs.audioBoostPercent > 100) {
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
                runCatching { videoViewRef?.pause() }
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

    fun playOnly() {
        val vv = videoViewRef ?: return
        if (!hasPrepared) return
        runCatching {
            if (!vv.isPlaying) vv.start()
            isPlaying = true
        }
    }

    fun pauseOnly() {
        val vv = videoViewRef ?: return
        if (!hasPrepared) return
        runCatching {
            if (vv.isPlaying) vv.pause()
            isPlaying = false
            if (currentPosSec > 5L) OmniBeatMoviesStore.saveWatchProgress(context, activeRecord.movie, currentPosSec, durationSec, 0)
        }
    }

    fun togglePlayPause() {
        val vv = videoViewRef ?: return
        if (!hasPrepared) return
        runCatching {
            if (vv.isPlaying) {
                vv.pause()
                isPlaying = false
                if (currentPosSec > 5L) OmniBeatMoviesStore.saveWatchProgress(context, activeRecord.movie, currentPosSec, durationSec, 0)
            } else {
                vv.start()
                isPlaying = true
            }
        }
    }

    fun toggleMute() {
        val nextMuted = !isMuted
        isMuted = nextMuted
        val vol = if (nextMuted) 0f else 1f
        runCatching { mediaPlayerRef?.setVolume(vol, vol) }
        gestureHudIcon = if (nextMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp
        gestureHudLabel = if (nextMuted) (if (isEn) "Muted" else "מושתק") else (if (isEn) "Unmuted" else "שמע פעיל")
    }

    fun cycleAbLoop() {
        when {
            loopPointASec < 0L -> {
                loopPointASec = currentPosSec
                loopPointBSec = -1L
                gestureHudIcon = Icons.Rounded.Repeat
                gestureHudLabel = "A: ${formatCinemaTime(currentPosSec)}"
            }
            loopPointBSec < 0L -> {
                if (currentPosSec > loopPointASec + 2L) {
                    loopPointBSec = currentPosSec
                    gestureHudIcon = Icons.Rounded.Repeat
                    gestureHudLabel = "A-B: ${formatCinemaTime(loopPointASec)}-${formatCinemaTime(loopPointBSec)}"
                } else {
                    loopPointASec = -1L
                }
            }
            else -> {
                loopPointASec = -1L
                loopPointBSec = -1L
                gestureHudIcon = Icons.Rounded.Repeat
                gestureHudLabel = if (isEn) "Loop Off" else "לופ כבוי"
            }
        }
    }

    fun bookmarkCurrentScene() {
        val pos = currentPosSec.coerceAtLeast(0L)
        OmniBeatMoviesStore.addSceneBookmark(
            context = context,
            movieKey = activeRecord.movie.pageUrl,
            positionSec = pos,
            label = if (isEn) "Scene ${formatCinemaTime(pos)}" else "סצנה ${formatCinemaTime(pos)}"
        )
        gestureHudIcon = Icons.Rounded.BookmarkAdd
        gestureHudLabel = if (isEn) "Saved ${formatCinemaTime(pos)}" else "נשמרה סצנה ${formatCinemaTime(pos)}"
    }

    fun performAccurateSeek(targetMs: Long) {
        val vv = videoViewRef ?: return
        if (!hasPrepared) return
        val maxMs = if (durationSec > 0L) (durationSec * 1000L) else Long.MAX_VALUE
        val clampedMs = targetMs.coerceIn(0L, maxMs)
        seekGraceUntilMs = System.currentTimeMillis() + 1_200L
        currentPosSec = clampedMs / 1000L
        val mp = mediaPlayerRef
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mp != null) {
            runCatching { mp.seekTo(clampedMs, MediaPlayer.SEEK_CLOSEST) }
                .onFailure { runCatching { vv.seekTo(clampedMs.toInt()) } }
        } else {
            runCatching { vv.seekTo(clampedMs.toInt()) }
        }
    }

    fun seekBy(deltaSec: Long) {
        val vv = videoViewRef ?: return
        if (!hasPrepared) return
        val baseMs = if (System.currentTimeMillis() < seekGraceUntilMs) {
            currentPosSec * 1000L
        } else {
            vv.currentPosition.toLong()
        }
        performAccurateSeek(baseMs + (deltaSec * 1000L))
        seekFeedbackText = if (deltaSec > 0) "+${deltaSec}s" else "${deltaSec}s"
    }

    fun seekToSec(sec: Long) {
        performAccurateSeek(sec.coerceAtLeast(0L) * 1000L)
    }

    fun applySpeed(speed: Float) {
        playbackSpeed = speed
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val vv = videoViewRef
                val wasPlaying = vv?.isPlaying ?: isPlaying
                mediaPlayerRef?.let { mp ->
                    mp.playbackParams = mp.playbackParams.setSpeed(speed)
                    if (!wasPlaying && vv?.isPlaying == true) vv.pause()
                }
            }
        }
    }

    val displayedSubtitle = remember(subtitleTracks, activeSubIndex, currentPosSec, subStyle.enabled, subStyle.syncOffsetMs) {
        if (!subStyle.enabled) ""
        else subtitleTracks.getOrNull(activeSubIndex)?.let { trk ->
            MovieSubtitleParser.activeCueAt(trk.cues, currentPosSec * 1000L, subStyle.syncOffsetMs)
                .takeUnless { MovieSubtitleParser.isThumbnailSpriteCueText(it) }
        }.orEmpty()
    }

    LaunchedEffect(isLocked) {
        if (isLocked && isHold2xActive) {
            isHold2xActive = false
            applySpeed(preHoldSpeed)
        }
    }

    LaunchedEffect(currentPosSec, loopPointASec, loopPointBSec, isPlaying) {
        if (isPlaying && loopPointASec >= 0L && loopPointBSec > loopPointASec + 1L && currentPosSec >= loopPointBSec) {
            seekToSec(loopPointASec)
        }
    }

    LaunchedEffect(isPlaying, activeRecord.movie.pageUrl) {
        while (isPlaying) {
            delay(15_000L)
            if (currentPosSec > 5L) {
                OmniBeatMoviesStore.saveWatchProgress(context, activeRecord.movie, currentPosSec, durationSec, 0)
            }
        }
    }

    CinemaHeadphoneMediaSessionEffect(
        title = activeRecord.movie.title,
        isPlaying = isPlaying,
        currentPosSec = currentPosSec,
        durationSec = durationSec,
        playbackSpeed = playbackSpeed,
        displayPrefs = displayPrefs,
        isEn = isEn,
        onPlay = { playOnly() },
        onPause = { pauseOnly() },
        onTogglePlayPause = { togglePlayPause() },
        onSeekBy = { d -> seekBy(d) },
        onSeekTo = { s -> seekToSec(s) },
        onNextServer = null,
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
            else -> onClose()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (!isCheckingOrRepairing) {
            key(activeRecord.videoFilePath) {
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            setBackgroundColor(android.graphics.Color.BLACK)
                            val vv = VideoView(ctx).apply {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    runCatching { setAudioFocusRequest(AudioManager.AUDIOFOCUS_NONE) }
                                }
                                layoutParams = FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    android.view.Gravity.CENTER
                                )
                                setVideoPath(activeRecord.videoFilePath)
                                setOnPreparedListener { mp ->
                                    mediaPlayerRef = mp
                                    hasPrepared = true
                                    durationSec = (mp.duration / 1000L).coerceAtLeast(0L)
                                    mp.setOnSeekCompleteListener {
                                        seekGraceUntilMs = System.currentTimeMillis() + 250L
                                        val actualSec = runCatching { (mp.currentPosition / 1000L).coerceAtLeast(0L) }.getOrDefault(currentPosSec)
                                        if (!isScrubbing) currentPosSec = actualSec
                                    }
                                    if (initialResumeSec > 5L && durationSec > 30L && initialResumeSec < durationSec - 10L) {
                                        seekGraceUntilMs = System.currentTimeMillis() + 1_200L
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                            runCatching { mp.seekTo(initialResumeSec * 1000L, MediaPlayer.SEEK_CLOSEST) }
                                                .onFailure { this@apply.seekTo((initialResumeSec * 1000L).toInt()) }
                                        } else {
                                            this@apply.seekTo((initialResumeSec * 1000L).toInt())
                                        }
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
                            }
                            addView(vv)
                            videoViewRef = vv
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

        if (isCheckingOrRepairing) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(color = accent, strokeWidth = 3.2.dp, modifier = Modifier.size(44.dp))
                Text(
                    text = activeRecord.movie.title,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (isRepairingSeekIndex) {
                    val pctTxt = if (repairPct > 0) " ($repairPct%)" else ""
                    Text(
                        text = if (isEn) "Optimizing file for fast seeking$pctTxt..." else "מכין קובץ לדילוג מהיר (פעם אחת)$pctTxt...",
                        color = accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        CinemaLightingAndDimOverlay(displayPrefs = displayPrefs)

        var offHorizAccumPx by remember { mutableFloatStateOf(0f) }
        var offHorizDeltaSec by remember { mutableLongStateOf(0L) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(isLocked, isCleanScreen, displayPrefs.holdTo2xEnabled, displayPrefs.seekStepSec) {
                    detectTapGestures(
                        onTap = { if (!isCleanScreen) controlsVisible = !controlsVisible },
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
                            offHorizAccumPx = 0f
                            offHorizDeltaSec = 0L
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            if (isLocked || !displayPrefs.horizontalSwipeSeekEnabled) return@detectHorizontalDragGestures
                            offHorizAccumPx += dragAmount
                            val delta = (offHorizAccumPx / 12f).toLong()
                            offHorizDeltaSec = delta
                            if (kotlin.math.abs(delta) >= 2L) {
                                val maxSec = if (durationSec > 0L) durationSec else Long.MAX_VALUE
                                val target = (currentPosSec + delta).coerceIn(0L, maxSec)
                                gestureHudIcon = if (delta > 0L) Icons.Rounded.FastForward else Icons.Rounded.FastRewind
                                val sign = if (delta > 0L) "+" else ""
                                gestureHudLabel = "${sign}${delta}s • ${formatCinemaTime(target)}"
                            }
                        },
                        onDragEnd = {
                            if (!isLocked && displayPrefs.horizontalSwipeSeekEnabled && kotlin.math.abs(offHorizDeltaSec) >= 2L) {
                                seekBy(offHorizDeltaSec)
                            }
                            offHorizAccumPx = 0f
                            offHorizDeltaSec = 0L
                        },
                        onDragCancel = {
                            offHorizAccumPx = 0f
                            offHorizDeltaSec = 0L
                        }
                    )
                }
                .pointerInput(isLocked) {
                    detectVerticalDragGestures { change, dragAmount ->
                        if (isLocked) return@detectVerticalDragGestures
                        if (change.position.x < size.width / 2f) {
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

        if (displayedSubtitle.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp)
                    .padding(bottom = (if (controlsVisible && !isCleanScreen) subStyle.bottomPaddingDp + 64f else subStyle.bottomPaddingDp).dp)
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

        if (isCleanScreen) {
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
        AnimatedVisibility(visible = !isCleanScreen && controlsVisible && !isCheckingOrRepairing, enter = fadeIn(), exit = fadeOut()) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.42f))) {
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
                            .padding(start = 14.dp, end = 14.dp, top = if (isLandscape) 14.dp else 10.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            IconButton(onClick = onClose) { Icon(Icons.Rounded.ArrowBack, "Back", tint = Color.White) }
                            Column {
                                Text(activeRecord.movie.title, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (isEn) "Offline • ${activeRecord.sizeMbLabel}" else "צפייה אופליין • ${activeRecord.sizeMbLabel}",
                                    color = accent,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
                            if (!OmniBeatMoviesStore.isSeriesOrEpisodeItem(activeRecord.movie)) {
                                IconButton(onClick = { OmniBeatMoviesStore.toggleLikedMovie(context, activeRecord.movie) }) {
                                    Icon(
                                        if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        "Like",
                                        tint = if (isLiked) Color(0xFFFF4D9E) else Color.White
                                    )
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
                        IconButton(onClick = { togglePlayPause() }, modifier = Modifier.size(66.dp).clip(CircleShape).background(accent)) {
                            Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause", tint = onAccent, modifier = Modifier.size(38.dp))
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
                            val displaySec = (if (isScrubbing) scrubPosSec else currentPosSec).coerceIn(0L, durationSec)
                            val remainingSec = (durationSec - displaySec).coerceAtLeast(0L)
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
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(formatCinemaTime(displaySec), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    Slider(
                                        value = displaySec.toFloat(),
                                        onValueChange = { nextVal ->
                                            isScrubbing = true
                                            scrubPosSec = nextVal.toLong()
                                        },
                                        onValueChangeFinished = {
                                            val target = scrubPosSec
                                            isScrubbing = false
                                            seekToSec(target)
                                        },
                                        valueRange = 0f..durationSec.toFloat(),
                                        colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(formatCinemaTime(durationSec), color = Color.White.copy(alpha = 0.8f), fontSize = 11.5.sp)
                                }
                            }
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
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
                                    active = subStyle.enabled && subtitleTracks.isNotEmpty(),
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
                                CinemaToolChip(
                                    icon = Icons.Rounded.Speed,
                                    label = "${playbackSpeed}x",
                                    active = playbackSpeed != 1.0f,
                                    onClick = {
                                        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                                        applySpeed(speeds[(speeds.indexOf(playbackSpeed) + 1) % speeds.size])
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
                                        aspectMode = modes[(aspectMode.ordinal + 1) % modes.size]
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
    }

    if (showSubtitlesSheet) {
        MovieSubtitlesSheet(
            subtitleTracks = subtitleTracks,
            activeSubIndex = activeSubIndex,
            subStyle = subStyle,
            showUrlInput = false,
            isTranslatingSub = isTranslatingSub,
            translateSubPct = translateSubPct,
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
                            activeSubIndex = 0
                            OmniBeatMoviesStore.updateSubtitleStyle(context) { it.copy(enabled = true) }
                        }
                        isTranslatingSub = false
                    }
                }
            },
            isEn = isEn,
            onDismiss = { showSubtitlesSheet = false },
            onSelectTrack = { idx ->
                activeSubIndex = idx
                OmniBeatMoviesStore.updateSubtitleStyle(context) { it.copy(enabled = true) }
            },
            onLoadLocalClick = { localSubPicker.launch(arrayOf("*/*")) },
            onLoadUrl = {},
            onUpdateStyle = { transform -> OmniBeatMoviesStore.updateSubtitleStyle(context, transform) }
        )
    }

    if (showToolsSheet) {
        MovieProToolsSheet(
            displayPrefs = displayPrefs,
            sleepRemainingMin = sleepRemainingMin,
            showReload = false,
            connectedHeadphoneName = connectedHeadphoneName,
            sceneBookmarks = movieBookmarks,
            onAddBookmarkHere = { bookmarkCurrentScene() },
            onJumpToBookmark = { sec ->
                seekToSec(sec)
                showToolsSheet = false
            },
            onDeleteBookmark = { bmId ->
                OmniBeatMoviesStore.removeSceneBookmark(context, activeRecord.movie.pageUrl, bmId)
            },
            isEn = isEn,
            onApplyPreset = { preset -> OmniBeatMoviesStore.applyLightingPreset(context, preset) },
            onUpdateDisplayPrefs = { transform -> OmniBeatMoviesStore.updateDisplayPrefs(context, transform) },
            onSelectSleep = { sleepRemainingMin = it },
            onReload = {},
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
private fun CinemaLightingAndDimOverlay(displayPrefs: CinemaDisplayPrefs) {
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
private fun MovieSubtitlesSheet(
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
private fun MovieHeadphoneControlSheet(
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(
                        Icons.Rounded.Headphones,
                        null,
                        tint = if (connectedHeadphoneName != null) Color(0xFF4ADE80) else accent,
                        modifier = Modifier.size(24.dp)
                    )
                    Column {
                        Text(
                            if (isEn) "Headphone Controls" else "שליטה באוזניות",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = if (connectedHeadphoneName != null) {
                                if (isEn) "Connected: $connectedHeadphoneName" else "מחובר: $connectedHeadphoneName"
                            } else {
                                if (isEn) "Bluetooth TWS, wired & USB-C headsets" else "תומך באוזניות Bluetooth, חוטיות ו-USB-C"
                            },
                            color = if (connectedHeadphoneName != null) Color(0xFF4ADE80) else SpotifySubtle,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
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
private fun MovieProToolsSheet(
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
                Text(if (isEn) "Night Lighting & Cinema Tools" else "התאמת תאורה ללילה וכלים מתקדמים", fontSize = 17.5.sp, fontWeight = FontWeight.ExtraBold)
                if (displayPrefs.hasActiveDisplayAdjustments()) {
                    TextButton(
                        onClick = { onApplyPreset(CinemaLightingPreset.STANDARD); onUpdateDisplayPrefs { it.copy(autoNightSchedule = false, audioBoostPercent = 100, videoMirrorFlip = false) } },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(if (isEn) "Reset" else "איפוס", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Headphones, null, tint = accent, modifier = Modifier.size(20.dp))
                        Column {
                            Text(
                                if (isEn) "Headphone Gestures & Smart Audio" else "מחוות אוזניות ושמע חכם",
                                color = SpotifyWhite,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.5.sp
                            )
                            Text(
                                text = if (connectedHeadphoneName != null) {
                                    if (isEn) "Connected: $connectedHeadphoneName" else "מחובר: $connectedHeadphoneName"
                                } else {
                                    if (isEn) "Supports Bluetooth TWS & wired headsets" else "תומך באוזניות Bluetooth ואוזניות חוטיות"
                                },
                                color = if (connectedHeadphoneName != null) Color(0xFF4ADE80) else SpotifySubtle,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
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
                            fontSize = 13.5.sp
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
private fun CinemaToolChip(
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
// 4. SMART CATALOG FILTER & SORT BAR (Shared by Movies & Series Hubs)
// =====================================================================
@Composable
internal fun OmniBeatCatalogFilterBar(
    filter: CatalogFilterState,
    isEn: Boolean,
    onFilterChange: (CatalogFilterState) -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    val lg = LocalLiquidGlass.current

    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 1. Sort Mode Cycle Chip
        item(key = "flt_sort") {
            val active = filter.sortMode != CatalogSortMode.DEFAULT
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .then(
                        if (lg.isActive) Modifier.liquidGlassPill(selected = active)
                        else Modifier
                            .background(if (active) accent.copy(alpha = 0.24f) else SpotifyCard)
                            .border(1.dp, if (active) accent else Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
                    )
                    .clickable {
                        val modes = CatalogSortMode.values()
                        val next = modes[(filter.sortMode.ordinal + 1) % modes.size]
                        onFilterChange(filter.copy(sortMode = next))
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Rounded.Sort, null, tint = if (active) accent else SpotifySubtle, modifier = Modifier.size(14.dp))
                Text(
                    text = "${if (isEn) "Sort" else "מיון"}: ${filter.sortMode.label(isEn)}",
                    color = SpotifyWhite,
                    fontSize = 11.5.sp,
                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold
                )
            }
        }

        // 2. Min Rating 7+
        item(key = "flt_rating") {
            val active = filter.minRating >= 7.0
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (active) accent else SpotifyCard)
                    .border(1.dp, if (active) accent else Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
                    .clickable {
                        onFilterChange(filter.copy(minRating = if (active) 0.0 else 7.0))
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    Icons.Rounded.Star,
                    null,
                    tint = if (active) onAccent else Color(0xFFFFCA28),
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = "7.0+",
                    color = if (active) onAccent else SpotifyWhite,
                    fontSize = 11.5.sp,
                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold
                )
            }
        }

        // 3. Recent Releases (2023+)
        item(key = "flt_year") {
            val active = filter.minYear >= 2023
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (active) accent else SpotifyCard)
                    .border(1.dp, if (active) accent else Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
                    .clickable {
                        onFilterChange(filter.copy(minYear = if (active) 0 else 2023))
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "2023+",
                    color = if (active) onAccent else SpotifyWhite,
                    fontSize = 11.5.sp,
                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold
                )
            }
        }

        // 4. HD Only (Filter out CAM / TS)
        item(key = "flt_hd") {
            val active = filter.hdOnly
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (active) accent else SpotifyCard)
                    .border(1.dp, if (active) accent else Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
                    .clickable {
                        onFilterChange(filter.copy(hdOnly = !active))
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp)
            ) {
                Text(
                    text = if (isEn) "HD Only" else "HD בלבד",
                    color = if (active) onAccent else SpotifyWhite,
                    fontSize = 11.5.sp,
                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold
                )
            }
        }

        // 5. Reset Button (visible only when a filter is active)
        if (filter.hasActiveFilters) {
            item(key = "flt_reset") {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x33FF6E6E))
                        .border(1.dp, Color(0x88FF6E6E), RoundedCornerShape(50))
                        .clickable { onFilterChange(CatalogFilterState()) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(Icons.Rounded.Close, null, tint = Color(0xFFFF8A80), modifier = Modifier.size(13.dp))
                    Text(
                        text = if (isEn) "Reset" else "איפוס",
                        color = Color(0xFFFF8A80),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}


// =====================================================================
// 5. AI MOVIE MOOD CONCIERGE (Quick Mood Entry Card + Full Chat Overlay)
// =====================================================================

internal fun iconForMovieMood(key: String): ImageVector = when (key) {
    "adrenaline" -> Icons.Rounded.LocalFireDepartment
    "laugh" -> Icons.Rounded.SentimentVerySatisfied
    "twist" -> Icons.Rounded.Psychology
    "dark_night" -> Icons.Rounded.NightsStay
    "scifi" -> Icons.Rounded.RocketLaunch
    "emotional" -> Icons.Rounded.Favorite
    "friends" -> Icons.Rounded.Groups
    else -> Icons.Rounded.Shuffle
}

@Composable
private fun AiMovieMoodEntryCard(
    isEn: Boolean,
    onOpenAiChat: () -> Unit,
    onQuickMoodSelect: (MovieMoodPreset) -> Unit
) {
    val accent = lgAccent()
    val lg = LocalLiquidGlass.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(18.dp))
            .then(
                if (lg.isActive) {
                    Modifier.liquidGlassCard(cornerRadius = 18.dp, tintColor = accent, tintStrength = 0.24f)
                } else {
                    Modifier
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF1A1530), Color(0xFF111B2E), Color(0xFF171326))
                            )
                        )
                        .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(18.dp))
                }
            )
            .clickable(onClick = onOpenAiChat)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(listOf(accent, Color(0xFF8B5CF6)))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Column {
                    Text(
                        text = if (isEn) "AI Movie Picks by Mood" else "הצעות סרטים מה-AI לפי מצב רוח",
                        color = SpotifyWhite,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isEn) "Pick a vibe or chat freely with AI" else "בחר מצב רוח או כתוב ל-AI בדיוק מה בא לך לראות",
                        color = SpotifySubtle,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(accent.copy(alpha = 0.20f))
                    .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = if (isEn) "Ask AI" else "כתוב ל-AI",
                    color = accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            items(OmniBeatMovieMoods.take(6), key = { "qmood_${it.key}" }) { mood ->
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                        .clickable { onQuickMoodSelect(mood) }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        iconForMovieMood(mood.key),
                        null,
                        tint = accent,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = mood.label(isEn),
                        color = SpotifyWhite,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun OmniBeatAiMovieRecommenderOverlay(
    messages: List<AiMovieChatMessage>,
    selectedMood: MovieMoodPreset?,
    isThinking: Boolean,
    referer: String,
    isEn: Boolean,
    onSelectMood: (MovieMoodPreset) -> Unit,
    onQuickMoodAsk: (MovieMoodPreset) -> Unit,
    onSendPrompt: (String) -> Unit,
    onResetChat: () -> Unit,
    onSelectMovie: (MovieItem) -> Unit,
    onSearchTitleInSource: (String) -> Unit,
    onClose: () -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    val lg = LocalLiquidGlass.current
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, isThinking) {
        val total = messages.size + (if (isThinking) 1 else 0)
        if (total > 0) {
            runCatching { listState.animateScrollToItem(total - 1) }
        }
    }

    val examplePrompts = remember(isEn) {
        if (isEn) {
            listOf(
                "Futuristic cyberpunk action like Blade Runner or Matrix",
                "Smart psychological thriller with an insane plot twist",
                "Light, genuinely funny movie to unwind tonight",
                "Fast-paced heist or crime movie with high ratings"
            )
        } else {
            listOf(
                "סרט אקשן עתידני בסגנון סייברפאנק או מטריקס",
                "מותחן פסיכולוגי חכם עם טוויסט מטורף בסוף",
                "קומדיה קלילה ומצחיקה באמת להירגע בערב",
                "סרט פשע או שוד קצבי עם דירוג גבוה"
            )
        }
    }

    fun submitInput() {
        val txt = inputText.trim()
        if (txt.isBlank() && selectedMood == null) return
        if (isThinking) return
        inputText = ""
        onSendPrompt(txt)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SpotifyBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xFF171326), SpotifyBlack))
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.ArrowBack, "Back", tint = SpotifyWhite)
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(accent, Color(0xFF8B5CF6)))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = if (isEn) "AI Movie Concierge" else "הצעות סרטים AI",
                            color = SpotifyWhite,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1
                        )
                        Text(
                            text = if (isEn) "Choose a mood or write what you want" else "בחר מצב רוח או כתוב בחופשיות מה בא לך",
                            color = accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (messages.isNotEmpty()) {
                    IconButton(onClick = onResetChat, enabled = !isThinking) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = if (isEn) "New Chat" else "שיחה חדשה",
                            tint = SpotifySubtle
                        )
                    }
                }
            }

            // Always-accessible Mood Selector Row
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(OmniBeatMovieMoods, key = { "aimood_${it.key}" }) { mood ->
                    val isSel = selectedMood?.key == mood.key
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = isSel)
                                else Modifier
                                    .background(if (isSel) accent else SpotifyCard)
                                    .border(
                                        1.dp,
                                        if (isSel) accent else Color.White.copy(alpha = 0.10f),
                                        RoundedCornerShape(50)
                                    )
                            )
                            .clickable(enabled = !isThinking) {
                                if (inputText.isNotBlank()) {
                                    onSelectMood(mood)
                                } else {
                                    onQuickMoodAsk(mood)
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            iconForMovieMood(mood.key),
                            null,
                            tint = if (isSel && !lg.isActive) onAccent else accent,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = mood.label(isEn),
                            color = if (isSel && !lg.isActive) onAccent else SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = if (isSel) FontWeight.ExtraBold else FontWeight.SemiBold
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            // Main Chat / Suggestions Area
            if (messages.isEmpty() && !isThinking) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF1A1530), Color(0xFF121A2C))
                                )
                            )
                            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = accent, modifier = Modifier.size(20.dp))
                            Text(
                                text = if (isEn) "What are you in the mood for?" else "על מה אתה חם היום?",
                                color = SpotifyWhite,
                                fontSize = 16.5.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                        Text(
                            text = if (isEn) {
                                "Tap any mood above for instant playable picks, or write to the AI in your own words — describe a vibe, genre, era, or a movie you loved."
                            } else {
                                "לחץ על מצב רוח למעלה להצעות מיידיות לצפייה, או כתוב ל-AI במילים שלך — תאר אווירה, סגנון, אורך, או סרט שאהבת ותקבל המלצות מותאמות."
                            },
                            color = SpotifySubtle,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                    }

                    Text(
                        text = if (isEn) "Try asking the AI:" else "רעיונות שאפשר לכתוב ל-AI:",
                        color = SpotifyWhite,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )

                    examplePrompts.forEach { sample ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(SpotifyCard)
                                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                                .clickable { onSendPrompt(sample) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = sample,
                                color = SpotifyWhite,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f).padding(end = 10.dp)
                            )
                            Icon(Icons.Rounded.Send, null, tint = accent, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(messages, key = { it.id }) { msg ->
                        if (msg.isUser) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Column(
                                    modifier = Modifier
                                        .widthIn(max = 290.dp)
                                        .clip(
                                            RoundedCornerShape(
                                                topStart = 18.dp,
                                                topEnd = 18.dp,
                                                bottomStart = 18.dp,
                                                bottomEnd = 6.dp
                                            )
                                        )
                                        .background(
                                            Brush.linearGradient(
                                                listOf(accent.copy(alpha = 0.90f), Color(0xFF7C4DFF).copy(alpha = 0.88f))
                                            )
                                        )
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    val moodObj = OmniBeatMovieMoods.firstOrNull { it.key == msg.moodKey }
                                    if (moodObj != null) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(iconForMovieMood(moodObj.key), null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(12.dp))
                                            Text(
                                                text = moodObj.label(isEn),
                                                color = Color.White.copy(alpha = 0.9f),
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    Text(
                                        text = msg.text,
                                        color = Color.White,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        lineHeight = 18.5.sp
                                    )
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color(0xFF171A26))
                                        .border(1.dp, accent.copy(alpha = 0.30f), RoundedCornerShape(16.dp))
                                        .padding(13.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(accent.copy(alpha = 0.20f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.AutoAwesome, null, tint = accent, modifier = Modifier.size(15.dp))
                                    }
                                    Text(
                                        text = msg.text,
                                        color = SpotifyWhite,
                                        fontSize = 13.5.sp,
                                        lineHeight = 19.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                if (msg.picks.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                        msg.picks.forEach { pick ->
                                            AiRecommendedMovieCard(
                                                pick = pick,
                                                referer = referer,
                                                isEn = isEn,
                                                onOpenMovie = { pick.movie?.let(onSelectMovie) },
                                                onSearchTitle = { onSearchTitleInSource(pick.searchQuery.ifBlank { pick.title }) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isThinking) {
                        item(key = "ai_thinking_indicator") {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xFF171A26))
                                    .border(1.dp, accent.copy(alpha = 0.38f), RoundedCornerShape(16.dp))
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(color = accent, strokeWidth = 2.2.dp, modifier = Modifier.size(18.dp))
                                Text(
                                    text = if (isEn) "AI is finding movies for your mood..." else "ה-AI בוחר סרטים שמתאימים בדיוק למצב הרוח שלך...",
                                    color = accent,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Quick AI Refinement Chips (shown once conversation starts)
            if (messages.isNotEmpty() && !isThinking) {
                val quickRefinements = remember(isEn) {
                    if (isEn) {
                        listOf(
                            "More like these" to "Give me 5 more different movies like these",
                            "2023+ Only" to "Only recent movies from 2023 or newer",
                            "Top Rated" to "Only top-rated masterpieces (IMDb 7.5+)",
                            "No Horror" to "Something great without horror"
                        )
                    } else {
                        listOf(
                            "עוד הצעות" to "תן לי עוד 5 סרטים אחרים בסגנון הזה",
                            "חדשים (2023+)" to "רק סרטים חדשים מ-2023 ומעלה",
                            "דירוג גבוה" to "רק סרטים עם דירוג גבוה במיוחד",
                            "בלי אימה" to "תמליץ על משהו מעולה בלי אימה"
                        )
                    }
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    items(quickRefinements, key = { it.first }) { (lbl, prompt) ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(accent.copy(alpha = 0.14f))
                                .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(50))
                                .clickable { onSendPrompt(prompt) }
                                .padding(horizontal = 11.dp, vertical = 5.dp)
                        ) {
                            Text(lbl, color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Bottom Chat Composer Bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF11131B))
                    .border(1.dp, Color.White.copy(alpha = 0.08f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                if (selectedMood != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(accent.copy(alpha = 0.16f))
                            .border(1.dp, accent.copy(alpha = 0.50f), RoundedCornerShape(50))
                            .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(iconForMovieMood(selectedMood.key), null, tint = accent, modifier = Modifier.size(13.dp))
                        Text(
                            text = "${if (isEn) "Mood" else "מצב רוח"}: ${selectedMood.label(isEn)}",
                            color = SpotifyWhite,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Clear mood",
                            tint = SpotifySubtle,
                            modifier = Modifier
                                .size(15.dp)
                                .clickable { onSelectMood(selectedMood) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = {
                            Text(
                                text = if (isEn) "Write to AI what you want to watch..." else "כתוב ל-AI מה בא לך לראות...",
                                fontSize = 13.sp
                            )
                        },
                        maxLines = 3,
                        shape = RoundedCornerShape(22.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submitInput() }),
                        modifier = Modifier.weight(1f)
                    )
                    val canSend = !isThinking && (inputText.isNotBlank() || selectedMood != null)
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(if (canSend) accent else SpotifyCard)
                            .clickable(enabled = canSend) { submitInput() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Send,
                            contentDescription = if (isEn) "Send" else "שלח",
                            tint = if (canSend) onAccent else SpotifySubtle,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AiRecommendedMovieCard(
    pick: AiMoviePick,
    referer: String,
    isEn: Boolean,
    onOpenMovie: () -> Unit,
    onSearchTitle: () -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    val movie = pick.movie
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(SpotifyCard)
            .border(
                1.dp,
                if (movie != null) accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.10f),
                RoundedCornerShape(16.dp)
            )
            .clickable { if (movie != null) onOpenMovie() else onSearchTitle() }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (movie != null) {
            Box(modifier = Modifier.width(62.dp).height(88.dp).clip(RoundedCornerShape(10.dp))) {
                MoviePosterImage(
                    url = movie.posterUrl,
                    referer = referer,
                    contentDescription = movie.title,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .width(62.dp)
                    .height(88.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF1B1F30)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Movie, null, tint = accent.copy(alpha = 0.7f), modifier = Modifier.size(26.dp))
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (pick.matchScore >= 70) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF163022))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            "${pick.matchScore}%",
                            color = Color(0xFF4ADE80),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                    }
                }
                if (pick.vibeTag.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(accent.copy(alpha = 0.18f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(pick.vibeTag, color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
                if (movie != null && movie.rating.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFCA28), modifier = Modifier.size(12.dp))
                        Text(movie.rating, color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (movie != null && movie.year.isNotBlank()) {
                    Text(movie.year, color = SpotifySubtle, fontSize = 11.sp)
                }
            }
            Text(
                text = pick.title,
                color = SpotifyWhite,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (pick.reason.isNotBlank()) {
                Text(
                    text = pick.reason,
                    color = SpotifySubtle,
                    fontSize = 11.5.sp,
                    lineHeight = 15.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(if (movie != null) accent else Color.White.copy(alpha = 0.12f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (movie != null) (if (isEn) "Watch" else "צפה") else (if (isEn) "Search" else "חפש"),
                color = if (movie != null) onAccent else SpotifyWhite,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}
