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

// 3. OFFLINE DOWNLOADED MOVIE CINEMA PLAYER (Native VideoView + Saved SRT Subtitles!)
// =====================================================================
@Composable
fun OmniBeatOfflineMoviePlayer(
    record: DownloadedMovieRecord,
    initialResumeSec: Long = 0L,
    isEn: Boolean = false,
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

    LaunchedEffect(activeRecord.videoFilePath, activeRecord.subtitleFilePath, activeRecord.hasHardcodedSubtitles) {
        if (activeRecord.hasHardcodedSubtitles && activeRecord.subtitleFilePath.isBlank()) {
            subtitleTracks = emptyList()
            activeSubIndex = -1
            return@LaunchedEffect
        }
        val loaded = withContext(Dispatchers.IO) {
            if (activeRecord.subtitleFilePath.isNotBlank()) {
                val f = File(activeRecord.subtitleFilePath)
                if (f.exists() && f.length() > 10L) {
                    val cues = MovieSubtitleParser.parse(f.readText(Charsets.UTF_8))
                    if (cues.isNotEmpty()) {
                        return@withContext MovieSubtitleTrack(
                            id = "offline_sub",
                            label = activeRecord.subtitleLabel.ifBlank { if (isEn) "Downloaded Subtitles" else "כתוביות שמורות" },
                            cues = cues,
                            isFromSource = true
                        )
                    }
                }
            }
            if (activeRecord.videoFilePath.isNotBlank()) {
                OmniBeatMp4SubtitleMuxer.extractEmbeddedSubtitles(File(activeRecord.videoFilePath))?.let { embedded ->
                    return@withContext embedded.copy(
                        label = activeRecord.subtitleLabel.ifBlank { embedded.label }
                    )
                }
            }
            null
        }
        if (loaded != null) {
            subtitleTracks = listOf(loaded)
            activeSubIndex = 0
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

    DisposableEffect(Unit) {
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
                            OmniBeatMoviesStore.saveWatchProgress(context, activeRecord.movie, currentPosSec, durationSec, 0)
                        }
                        isPlaying = false
                        OmniBeatDynamicAppIcon.onCinemaPlayerBackgrounded(context)
                        runCatching {
                            if (videoViewRef?.isPlaying == true) {
                                videoViewRef?.pause()
                            }
                        }
                    }
                    Lifecycle.Event.ON_STOP -> {
                        isPlaying = false
                        OmniBeatDynamicAppIcon.onCinemaPlayerStopped(context)
                    }
                    Lifecycle.Event.ON_RESUME -> {
                        onPauseMusicIfPlaying()
                        OmniBeatDynamicAppIcon.onCinemaPlayerResumed(context)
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
            OmniBeatMoviesStore.saveWatchProgress(context, activeRecord.movie, currentPosSec, durationSec, 0)
        }
        runCatching { videoViewRef?.stopPlayback() }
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
                OmniBeatMoviesStore.saveWatchProgress(context, activeRecord.movie, currentPosSec, durationSec, 0)
            }
            runCatching { videoViewRef?.stopPlayback() }
            OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(activity)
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
            else -> exitPlayerCleanly()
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
                                    runCatching { setAudioFocusRequest(0) }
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
                            IconButton(onClick = { exitPlayerCleanly() }) { Icon(Icons.Rounded.ArrowBack, "Back", tint = Color.White) }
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
