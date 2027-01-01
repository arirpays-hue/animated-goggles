@file:kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@file:androidx.annotation.OptIn(UnstableApi::class)

package com.sonify.app

import android.app.Activity
import androidx.activity.compose.BackHandler
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.Build
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import java.lang.ref.WeakReference
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * Spotify-exact Vector Download Icon:
 * - Idle: clean circle ring with sharp downward arrow
 * - Downloading: smooth green filling circular progress arc with inner square indicator
 * - Downloaded: solid lgAccent() circle with crisp black downward arrow
 */
@Composable
fun SpotifyDownloadRingButton(
    isOffline: Boolean,
    isDownloading: Boolean,
    progressPct: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    idleTint: Color = SpotifySubtle
) {
    val targetFrac = when {
        isOffline -> 1f
        isDownloading -> ((progressPct ?: 6).coerceIn(5, 100)) / 100f
        else -> 0f
    }
    val animatedSweep by animateFloatAsState(
        targetValue = targetFrac * 360f,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "dl_ring_sweep"
    )

    val dlAccent = lgAccent()
    val dlOnAccent = lgOnAccent()
    Box(
        modifier = modifier
            .size(size + 12.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f
            val ringStroke = (w * 0.085f).coerceAtLeast(1.5.dp.toPx())

            fun drawSpotifyDownArrow(color: Color, strokeWidth: Float) {
                val topY = h * 0.27f
                val tipY = h * 0.72f
                val headW = w * 0.21f
                val headY = h * 0.51f
                drawLine(
                    color = color,
                    start = Offset(cx, topY),
                    end = Offset(cx, tipY - strokeWidth * 0.25f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round
                )
                val chevron = Path().apply {
                    moveTo(cx - headW, headY)
                    lineTo(cx, tipY)
                    lineTo(cx + headW, headY)
                }
                drawPath(
                    path = chevron,
                    color = color,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            when {
                isOffline -> {
                    drawCircle(color = dlAccent, radius = w / 2f)
                    drawSpotifyDownArrow(dlOnAccent, strokeWidth = (w * 0.105f).coerceAtLeast(1.8.dp.toPx()))
                }
                isDownloading -> {
                    val inset = ringStroke / 2f
                    val arcSize = Size(w - ringStroke, h - ringStroke)
                    drawArc(
                        color = SpotifyWhite.copy(alpha = 0.22f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = ringStroke)
                    )
                    drawArc(
                        color = dlAccent,
                        startAngle = -90f,
                        sweepAngle = animatedSweep.coerceAtLeast(22f),
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = ringStroke, cap = StrokeCap.Round)
                    )
                    val sq = w * 0.28f
                    drawRoundRect(
                        color = dlAccent,
                        topLeft = Offset(cx - sq / 2f, cy - sq / 2f),
                        size = Size(sq, sq),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                    )
                }
                else -> {
                    drawCircle(
                        color = idleTint.copy(alpha = 0.85f),
                        radius = (w - ringStroke) / 2f,
                        style = Stroke(width = ringStroke)
                    )
                    drawSpotifyDownArrow(idleTint, strokeWidth = (w * 0.088f).coerceAtLeast(1.5.dp.toPx()))
                }
            }
        }
    }
}

/**
 * Spotify-exact Podcast Skip ±15 Seconds Circular Button.
 */
@Composable
private fun PodcastSkip15Button(
    isForward: Boolean,
    onClick: () -> Unit,
    tint: Color = SpotifyWhite
) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .lgPress(pressedScale = 0.88f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(32.dp)) {
            val w = size.width
            val h = size.height
            val stroke = 2.1.dp.toPx()
            val inset = stroke + 2.dp.toPx()
            val arcSize = Size(w - inset * 2, h - inset * 2)
            if (isForward) {
                drawArc(
                    color = tint,
                    startAngle = -65f,
                    sweepAngle = 295f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
                val arrow = Path().apply {
                    moveTo(w * 0.62f, h * 0.06f)
                    lineTo(w * 0.77f, h * 0.21f)
                    lineTo(w * 0.57f, h * 0.26f)
                }
                drawPath(arrow, color = tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            } else {
                drawArc(
                    color = tint,
                    startAngle = -115f,
                    sweepAngle = -295f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
                val arrow = Path().apply {
                    moveTo(w * 0.38f, h * 0.06f)
                    lineTo(w * 0.23f, h * 0.21f)
                    lineTo(w * 0.43f, h * 0.26f)
                }
                drawPath(arrow, color = tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        Text(
            text = "15",
            color = tint,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

/**
 * Zero-Teardown Persistent Video Surface Keeper for ExoPlayer clips:
 * - Uses TextureView instead of SurfaceView (never triggers SurfaceHolder destruction on resize/orientation).
 * - Returns `false` in onSurfaceTextureDestroyed so the underlying SurfaceTexture & Surface STAY ALIVE
 *   across Fullscreen <-> Portrait and NowPlaying <-> FloatingMiniPlayer transitions.
 * - Never toggles C.TRACK_TYPE_VIDEO disabled, preventing ExoPlayer track re-selection and audio stutter.
 */
private object PersistentClipSurfaceKeeper {
    private var savedSt: SurfaceTexture? = null
    private var savedSurface: Surface? = null
    private var boundPlayer: WeakReference<Player>? = null
    private var attachedView: WeakReference<TextureView>? = null
    private var isStAttachedToView: Boolean = false
    private var lastTransformView: WeakReference<TextureView>? = null
    private var lastTransformW: Int = -1
    private var lastTransformH: Int = -1
    private var lastTransformRatio: Float = -1f
    private var lastTransformZoom: Boolean = false

    fun applyTransform(tv: TextureView, videoAspectRatio: Float, zoomToFill: Boolean) {
        val wInt = tv.width
        val hInt = tv.height
        if (wInt <= 1 || hInt <= 1) return
        val safeRatio = videoAspectRatio.coerceIn(0.56f, 2.40f)
        // Skip redundant setTransform() calls during 80ms Compose progress ticks (eliminates GPU jitter!)
        if (lastTransformView?.get() === tv &&
            lastTransformW == wInt &&
            lastTransformH == hInt &&
            kotlin.math.abs(lastTransformRatio - safeRatio) < 0.005f &&
            lastTransformZoom == zoomToFill
        ) {
            return
        }
        lastTransformView = WeakReference(tv)
        lastTransformW = wInt
        lastTransformH = hInt
        lastTransformRatio = safeRatio
        lastTransformZoom = zoomToFill

        val vw = wInt.toFloat()
        val vh = hInt.toFloat()
        val viewRatio = vw / vh
        val matrix = Matrix()
        if (zoomToFill) {
            if (safeRatio > viewRatio) {
                val scaleX = safeRatio / viewRatio
                matrix.setScale(scaleX, 1f, vw / 2f, vh / 2f)
            } else {
                val scaleY = viewRatio / safeRatio
                matrix.setScale(1f, scaleY, vw / 2f, vh / 2f)
            }
        } else {
            if (safeRatio > viewRatio) {
                val scaleY = viewRatio / safeRatio
                matrix.setScale(1f, scaleY, vw / 2f, vh / 2f)
            } else {
                val scaleX = safeRatio / viewRatio
                matrix.setScale(scaleX, 1f, vw / 2f, vh / 2f)
            }
        }
        tv.setTransform(matrix)
    }

    fun bindToTextureView(
        tv: TextureView,
        player: Player,
        videoAspectRatio: Float = 16f / 9f,
        zoomToFill: Boolean = false
    ) {
        // Fast O(1) path: if this TextureView is ALREADY bound to the live SurfaceTexture & Player,
        // NEVER re-allocate SurfaceTextureListener or touch player track parameters on every 80ms tick!
        val curSavedSt = savedSt
        val curSavedSurf = savedSurface
        if (attachedView?.get() === tv &&
            boundPlayer?.get() === player &&
            curSavedSt != null &&
            tv.isAvailable &&
            tv.surfaceTexture === curSavedSt &&
            curSavedSurf != null &&
            curSavedSurf.isValid
        ) {
            applyTransform(tv, videoAspectRatio, zoomToFill)
            return
        }

        runCatching {
            if (player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO)) {
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                    .build()
            }
        }

        val existingSt = savedSt
        val isStAlive = existingSt != null &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !existingSt.isReleased)

        if (isStAlive && existingSt != null && !isStAttachedToView && tv.surfaceTexture !== existingSt) {
            val reused = runCatching {
                tv.setSurfaceTexture(existingSt)
                true
            }.getOrDefault(false)
            if (reused) {
                isStAttachedToView = true
                attachedView = WeakReference(tv)
                if (boundPlayer?.get() !== player || savedSurface == null || savedSurface?.isValid == false) {
                    runCatching { savedSurface?.release() }
                    val newSurf = Surface(existingSt)
                    savedSurface = newSurf
                    boundPlayer = WeakReference(player)
                    player.setVideoSurface(newSurf)
                }
            }
        }

        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                val prevSt = savedSt
                val prevAlive = prevSt != null &&
                    (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !prevSt.isReleased)

                if (prevAlive && prevSt != null && prevSt !== st && !isStAttachedToView) {
                    val swapped = runCatching {
                        tv.setSurfaceTexture(prevSt)
                        true
                    }.getOrDefault(false)
                    if (swapped) {
                        isStAttachedToView = true
                        attachedView = WeakReference(tv)
                        if (boundPlayer?.get() !== player || savedSurface == null || savedSurface?.isValid == false) {
                            runCatching { savedSurface?.release() }
                            val s = Surface(prevSt)
                            savedSurface = s
                            boundPlayer = WeakReference(player)
                            player.setVideoSurface(s)
                        }
                        applyTransform(tv, videoAspectRatio, zoomToFill)
                        return
                    }
                }

                if (savedSt !== st) {
                    runCatching { savedSurface?.release() }
                    savedSt = st
                    val s = Surface(st)
                    savedSurface = s
                    boundPlayer = WeakReference(player)
                    player.setVideoSurface(s)
                } else if (boundPlayer?.get() !== player) {
                    val s = savedSurface?.takeIf { it.isValid } ?: Surface(st).also { savedSurface = it }
                    boundPlayer = WeakReference(player)
                    player.setVideoSurface(s)
                }
                isStAttachedToView = true
                attachedView = WeakReference(tv)
                applyTransform(tv, videoAspectRatio, zoomToFill)
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                applyTransform(tv, videoAspectRatio, zoomToFill)
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                if (attachedView?.get() === tv) {
                    attachedView = null
                }
                if (savedSt === st) {
                    // Return false so Android keeps the SurfaceTexture alive across minimize & transitions!
                    isStAttachedToView = false
                    return false
                }
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
        }

        if (tv.isAvailable) {
            tv.surfaceTexture?.let { curSt ->
                if (savedSt !== curSt) {
                    runCatching { savedSurface?.release() }
                    savedSt = curSt
                    val s = Surface(curSt)
                    savedSurface = s
                    boundPlayer = WeakReference(player)
                    player.setVideoSurface(s)
                } else if (boundPlayer?.get() !== player) {
                    val s = savedSurface?.takeIf { it.isValid } ?: Surface(curSt).also { savedSurface = it }
                    boundPlayer = WeakReference(player)
                    player.setVideoSurface(s)
                }
                isStAttachedToView = true
                attachedView = WeakReference(tv)
                applyTransform(tv, videoAspectRatio, zoomToFill)
            }
        }
    }

    fun releaseIfNotVideoMode(player: Player) {
        val surf = savedSurface
        if (surf != null) {
            runCatching { player.clearVideoSurface(surf) }
            runCatching { surf.release() }
        }
        savedSurface = null
        if (!isStAttachedToView) {
            runCatching { savedSt?.release() }
        }
        savedSt = null
        boundPlayer = null
        attachedView = null
        isStAttachedToView = false
        lastTransformView = null
        lastTransformW = -1
        lastTransformH = -1
        lastTransformRatio = -1f
    }
}

/**
 * Heals Android Chromium WebView HTML5 <video> audio stuttering caused by screen rotation
 * (Fullscreen <-> Portrait) or WebView reparenting (NowPlaying <-> MiniPlayer).
 * Re-anchors the WebView media pipeline at the EXACT live timestamp with zero jump to 0:00.
 */
private object WebClipAudioHealer {
    @Volatile var lastHost: String = ""
    @Volatile var lastTrackId: String = ""
    @Volatile private var lastHealAtMs: Long = 0L

    fun reset() {
        lastHost = ""
        lastTrackId = ""
    }

    suspend fun healAfterSurfaceTransition(
        vm: AppViewModel,
        track: Track,
        settleDelayMs: Long = 360L
    ) {
        delay(settleDelayMs)
        val now = System.currentTimeMillis()
        if (now - lastHealAtMs < 450L) return
        val st = vm.uiState.value
        if (!st.isVideoMode || !st.isUsingWebEngine || st.settings.offlineMode || st.samplesFeed != null) return
        if (st.currentTrack?.id != track.id) return
        lastHealAtMs = now
        val livePos = st.positionMs.coerceAtLeast(0L)
        val wasPlaying = st.isPlaying
        val clipId = st.activeVideoClipId?.takeIf { it.isNotBlank() } ?: track.id
        vm.resetPositionStabilizer(track.id, livePos)
        vm.audioEngine.playViaWebEngine(clipId, livePos, track.title, track.artist, objectFitCover = false, autoPlay = wasPlaying)
    }
}

@Composable
fun FloatingMiniPlayer(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier,
    suppressBackgroundVideo: Boolean = false,
    fillContainerDirectly: Boolean = false,
    hideThumbnailForMorph: Boolean = false,
    onThumbnailBoundsMeasured: ((Rect) -> Unit)? = null,
    onExpandDragStart: (() -> Unit)? = null,
    onExpandDragDelta: ((Float) -> Unit)? = null,
    onExpandDragEnd: ((Float) -> Unit)? = null,
    onExpandDragCancel: (() -> Unit)? = null
) {
    val track = state.currentTrack ?: return
    val keepVideoBehindMini = !suppressBackgroundVideo && !state.showNowPlaying && state.isVideoMode && !state.settings.offlineMode && state.samplesFeed == null
    val latestOnExpandStart by rememberUpdatedState(onExpandDragStart)
    val latestOnExpandDelta by rememberUpdatedState(onExpandDragDelta)
    val latestOnExpandEnd by rememberUpdatedState(onExpandDragEnd)
    val latestOnExpandCancel by rememberUpdatedState(onExpandDragCancel)
    LaunchedEffect(state.isVideoMode, state.settings.offlineMode) {
        if (!state.isVideoMode || state.settings.offlineMode) {
            PersistentClipSurfaceKeeper.releaseIfNotVideoMode(vm.audioEngine.player)
            WebClipAudioHealer.reset()
        }
    }
    LaunchedEffect(keepVideoBehindMini, track.id, state.isUsingWebEngine) {
        if (keepVideoBehindMini && state.isUsingWebEngine) {
            val cameFromNowPlaying = WebClipAudioHealer.lastHost == "NOW_PLAYING" && WebClipAudioHealer.lastTrackId == track.id
            WebClipAudioHealer.lastHost = "MINI_PLAYER"
            WebClipAudioHealer.lastTrackId = track.id
            if (cameFromNowPlaying) {
                WebClipAudioHealer.healAfterSurfaceTransition(vm, track, settleDelayMs = 340L)
            }
        }
    }
    val miniCtx = LocalContext.current
    val miniHaptic = LocalHapticFeedback.current
    val smartUx by SonifySmartPrefsStore.prefs.collectAsState()
    val miniUsability by SonifyUsabilityStore.prefs.collectAsState()
    LaunchedEffect(Unit) {
        SonifySmartPrefsStore.ensureLoaded(miniCtx)
        SonifyUsabilityStore.ensureLoaded(miniCtx)
    }
    val isLiked = state.likedTracks.any { it.id == track.id }
    val progress = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val accent by animateColorAsState(Color(state.dynamicAccentColor), animationSpec = tween(480), label = "mini_accent")
    val adaptiveState by vm.audioEngine.adaptiveAudioState.collectAsState()
    val hasExternalOutput = adaptiveState.detectedType != DetectedAudioOutputType.PHONE_SPEAKER
    var dragAccum by remember { mutableFloatStateOf(0f) }

    val likePop by animateFloatAsState(
        targetValue = if (isLiked) 1.08f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "mini_like_pop"
    )

    val lgMini = LocalLiquidGlass.current
    var miniRootPosInRoot by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = modifier.fillMaxWidth()
            .then(
                if (fillContainerDirectly) Modifier
                else if (lgMini.isActive) Modifier.padding(horizontal = 8.dp, vertical = 4.dp).liquidGlassSurface(cornerRadius = 20.dp, tintColor = accent, tintStrength = 0.45f, activeGlow = true)
                else Modifier.padding(horizontal = 8.dp, vertical = 4.dp).clip(RoundedCornerShape(10.dp))
            )
            .onGloballyPositioned { coords ->
                miniRootPosInRoot = coords.positionInRoot()
            }
            .pointerInput(track.id, miniUsability.swipeUpMiniPlayerToExpand) {
                if (miniUsability.swipeUpMiniPlayerToExpand) {
                    var dragStarted = false
                    var vertAccum = 0f
                    var velY = 0f
                    var lastNs = 0L
                    detectVerticalDragGestures(
                        onDragStart = {
                            dragStarted = false
                            vertAccum = 0f
                            velY = 0f
                            lastNs = System.nanoTime()
                        },
                        onVerticalDrag = { change, dragAmount ->
                            vertAccum += dragAmount
                            if (!dragStarted && dragAmount < 0f) {
                                dragStarted = true
                                latestOnExpandStart?.invoke()
                            }
                            if (dragStarted) {
                                change.consume()
                                val now = System.nanoTime()
                                val dt = ((now - lastNs) / 1_000_000_000f).coerceAtLeast(0.004f)
                                lastNs = now
                                velY = velY * 0.45f + (dragAmount / dt) * 0.55f
                                latestOnExpandDelta?.invoke(dragAmount)
                            }
                        },
                        onDragEnd = {
                            if (dragStarted) {
                                dragStarted = false
                                val cb = latestOnExpandEnd
                                if (cb != null) cb(velY)
                                else if (vertAccum < -42f) vm.setShowNowPlaying(true)
                            } else if (vertAccum > 78f) {
                                if (miniUsability.hapticControlsEnabled) {
                                    miniHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                                vm.stopAndClearPlayback()
                            }
                            vertAccum = 0f
                            velY = 0f
                        },
                        onDragCancel = {
                            if (dragStarted) {
                                dragStarted = false
                                latestOnExpandCancel?.invoke()
                            }
                            vertAccum = 0f
                            velY = 0f
                        }
                    )
                }
            }
    ) {
        // Full-size opaque-covered video keeper BEHIND the mini-player card (never 1.dp / alpha 0.01f!)
        // Prevents Chromium tiny-viewport throttling while keeping the UI 100% identical on top.
        if (keepVideoBehindMini) {
            Box(modifier = Modifier.matchParentSize().clipToBounds()) {
                if (state.isUsingWebEngine) {
                    CleanYouTubeWebVideoSurface(
                        track = track,
                        isPlaying = state.isPlaying,
                        isBusy = false,
                        isFullscreen = false,
                        onAttachWebView = { vm.audioEngine.attachWebView(it) },
                        onTogglePlayPause = { vm.togglePlayPause() },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                isOpaque = true
                                PersistentClipSurfaceKeeper.bindToTextureView(this, vm.audioEngine.player, state.videoAspectRatio, false)
                            }
                        },
                        update = { tv ->
                            PersistentClipSurfaceKeeper.bindToTextureView(tv, vm.audioEngine.player, state.videoAspectRatio, false)
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().then(if (fillContainerDirectly || lgMini.isActive) Modifier else Modifier.background(accent))
        ) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier.weight(1f).combinedClickable(
                    onClick = { vm.setShowNowPlaying(true) },
                    onLongClick = {
                        if (miniUsability.hapticControlsEnabled) {
                            miniHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        SonifyQuickOverlaysBridge.openQuickHub()
                    }
                )
                    .pointerInput(track.id) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (dragAccum > 70f) vm.skipPrevious()
                                else if (dragAccum < -70f) vm.skipNext()
                                dragAccum = 0f
                            },
                            onHorizontalDrag = { _, d -> dragAccum += d }
                        )
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtworkImage(
                    track.artworkUrl,
                    null,
                    Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(if (lgMini.isActive) 11.dp else 6.dp))
                        .onGloballyPositioned { coords ->
                            val sz = coords.size
                            if (sz.width > 10 && sz.height > 10) {
                                val pos = coords.positionInRoot()
                                val relX = pos.x - miniRootPosInRoot.x
                                val relY = pos.y - miniRootPosInRoot.y
                                if (relX >= -2f && relY >= -2f) {
                                    onThumbnailBoundsMeasured?.invoke(
                                        Rect(relX, relY, relX + sz.width, relY + sz.height)
                                    )
                                }
                            }
                        }
                        .alpha(if (hideThumbnailForMorph) 0f else 1f),
                    trackId = track.id,
                    targetSizePx = 144
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        track.title,
                        color = SpotifyWhite,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.SansSerif,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (hasExternalOutput || state.jamState.active) {
                            SpotifyConnectIcon(true, lgAccent(), size = 12.dp)
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            text = when {
                                state.jamState.active -> "Jam • ${state.jamState.code}"
                                hasExternalOutput -> adaptiveState.deviceName
                                state.isVideoMode -> "${track.artist} • Video"
                                else -> track.artist
                            },
                            color = if (hasExternalOutput || state.jamState.active) lgAccent() else SpotifyWhite.copy(alpha = 0.78f),
                            fontSize = 11.sp,
                            fontWeight = if (hasExternalOutput || state.jamState.active) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            IconButton(onClick = { vm.setShowDevicesSheet(true) }, modifier = Modifier.size(36.dp)) {
                SpotifyConnectIcon(
                    isConnectedExternal = hasExternalOutput || state.jamState.active,
                    tint = if (hasExternalOutput || state.jamState.active) lgAccent() else SpotifyWhite.copy(alpha = 0.85f),
                    size = 20.dp
                )
            }
            IconButton(onClick = { vm.toggleLike(track) }, modifier = Modifier.size(36.dp).graphicsLayer { scaleX = likePop; scaleY = likePop }) {
                Icon(SonifySmartPrefsStore.likeIconVector(isLiked, smartUx.likeIconStyle), "Save", tint = if (isLiked) lgAccent() else SpotifyWhite, modifier = Modifier.size(22.dp))
            }
            IconButton(onClick = { vm.togglePlayPause() }, modifier = Modifier.size(38.dp)) {
                if (state.isBusyLoading) CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                else Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause", tint = SpotifyWhite, modifier = Modifier.size(28.dp))
            }
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = if (lgMini.isActive) {
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 3.dp).height(2.5.dp).clip(RoundedCornerShape(50))
                } else {
                    Modifier.fillMaxWidth().height(2.5.dp)
                },
                color = if (lgMini.isActive) lgMini.resolvedAccent else SpotifyWhite,
                trackColor = SpotifyWhite.copy(alpha = 0.18f)
            )
        }
        }
    }
}

/**
 * Rock-solid Spotify SeekBar:
 * - Uses rememberUpdatedState so callbacks ALWAYS use the latest track duration (fixes snap-back bug!)
 * - Never resets drag position during 300ms player progress ticks while finger is moving
 */
@Composable
fun SpotifySeekBar(
    progress: Float,
    onScrubChange: (Float) -> Unit,
    onScrubFinished: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(progress.coerceIn(0f, 1f)) }

    val latestOnScrubChange by rememberUpdatedState(onScrubChange)
    val latestOnScrubFinished by rememberUpdatedState(onScrubFinished)
    val displayedVal = if (dragging) dragFraction else progress.coerceIn(0f, 1f)
    val thumbScale by animateFloatAsState(if (dragging) 1.35f else 1f, spring(stiffness = Spring.StiffnessMedium), label = "thumb_scale")

    Box(
        modifier = modifier.fillMaxWidth().height(28.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                    dragFraction = frac
                    latestOnScrubFinished(frac)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { startOffset ->
                        dragging = true
                        val frac = (startOffset.x / widthPx).coerceIn(0f, 1f)
                        dragFraction = frac
                        latestOnScrubChange(frac)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val frac = (change.position.x / widthPx).coerceIn(0f, 1f)
                        dragFraction = frac
                        latestOnScrubChange(frac)
                    },
                    onDragEnd = {
                        val committed = dragFraction
                        dragging = false
                        latestOnScrubFinished(committed)
                    },
                    onDragCancel = {
                        val committed = dragFraction
                        dragging = false
                        latestOnScrubFinished(committed)
                    }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        val lgSeek = LocalLiquidGlass.current
        val seekAccent = lgAccent()
        val seekSec = lgSecondary()
        Box(modifier = Modifier.fillMaxWidth().height(if (lgSeek.isActive) 5.dp else 4.dp).clip(RoundedCornerShape(50)).background(SpotifyWhite.copy(alpha = if (lgSeek.isActive) 0.18f else 0.25f)))
        Box(
            modifier = Modifier
                .fillMaxWidth(displayedVal.coerceIn(0f, 1f))
                .height(if (lgSeek.isActive) 5.dp else 4.dp)
                .clip(RoundedCornerShape(50))
                .then(
                    if (lgSeek.isActive) Modifier.background(Brush.horizontalGradient(listOf(seekAccent, seekSec)))
                    else Modifier.background(if (dragging) lgAccent() else SpotifyWhite)
                )
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val thumbSize = 13.dp
            Box(
                modifier = Modifier
                    .offset(x = (maxWidth - thumbSize) * displayedVal.coerceIn(0f, 1f))
                    .size(thumbSize)
                    .graphicsLayer { scaleX = thumbScale; scaleY = thumbScale }
                    .clip(CircleShape)
                    .background(SpotifyWhite)
            )
        }
    }
}

private sealed class LyricDisplayRow {
    abstract val timeMs: Long
    abstract val keyId: String

    data class TextLine(
        override val timeMs: Long,
        val line: LyricLine,
        val originalIndex: Int
    ) : LyricDisplayRow() {
        override val keyId: String get() = "txt_${originalIndex}_$timeMs"
    }

    data class MelodyRow(
        override val timeMs: Long,
        val breakId: Int
    ) : LyricDisplayRow() {
        override val keyId: String get() = "mel_${breakId}_$timeMs"
    }
}

private fun isInstrumentalMarkerText(text: String): Boolean {
    val t = text.trim().lowercase()
    return t == "♪" || t == "♫" || t == "🎵" || t == "🎶" || t == "..." ||
        t == "[instrumental]" || t == "(instrumental)" || t == "instrumental" ||
        t == "[music]" || t == "(music)" || t == "[מוזיקה]" || t == "מנגינה"
}

private fun buildLyricDisplayRows(
    lyrics: List<LyricLine>,
    isPodcast: Boolean,
    trackDurationMs: Long = 0L
): List<LyricDisplayRow> {
    if (lyrics.isEmpty()) return emptyList()
    val rawSorted = lyrics.sortedBy { it.timeMs }
    // If lyrics arrived with synthetic spacing (3.2/3.4/3.5s) or overflow the live decoded duration,
    // align them directly onto the real progress bar as soon as the song is playing!
    val sorted = if (!isPodcast && trackDurationMs >= 15_000L && rawSorted.size >= 3) {
        val d1 = rawSorted[1].timeMs - rawSorted[0].timeMs
        val d2 = rawSorted[2].timeMs - rawSorted[1].timeMs
        val d3 = if (rawSorted.size > 3) rawSorted[3].timeMs - rawSorted[2].timeMs else -1L
        val isUniformSynthetic = (d1 == d2 && (d1 == 3200L || d1 == 3400L || d1 == 3500L)) && (d3 < 0L || d3 == d1)
        val lastMs = rawSorted.last().timeMs
        when {
            isUniformSynthetic -> {
                val introPad = (trackDurationMs * 0.012).toLong().coerceIn(400L, 2_200L)
                val outroEnd = (trackDurationMs * 0.94).toLong().coerceAtLeast(introPad + 6_000L)
                val span = (outroEnd - introPad).coerceAtLeast(4_000L)
                val weights = rawSorted.map { l ->
                    l.text.length.coerceIn(6, 72).toDouble() +
                        l.text.split(Regex("\\s+")).count { it.isNotBlank() }.coerceIn(1, 18) * 2.5
                }
                val totalW = weights.sum().coerceAtLeast(1.0)
                var acc = 0.0
                rawSorted.mapIndexed { idx, l ->
                    val frac = (acc / totalW).coerceIn(0.0, 1.0)
                    acc += weights[idx]
                    l.copy(timeMs = (introPad + (span * frac).toLong()).coerceIn(0L, outroEnd))
                }
            }
            lastMs > trackDurationMs + 2_500L -> {
                val targetEnd = (trackDurationMs * 0.95).toLong().coerceAtLeast(10_000L)
                val scale = targetEnd.toDouble() / lastMs.toDouble()
                rawSorted.map { l -> l.copy(timeMs = (l.timeMs * scale).toLong().coerceIn(0L, targetEnd)) }
            }
            else -> rawSorted
        }
    } else rawSorted

    if (isPodcast) {
        return sorted.mapIndexed { idx, l -> LyricDisplayRow.TextLine(l.timeMs, l, idx) }
    }
    val out = mutableListOf<LyricDisplayRow>()
    if (sorted.first().timeMs >= 7_500L) {
        out.add(LyricDisplayRow.MelodyRow(timeMs = 0L, breakId = 0))
    }
    sorted.forEachIndexed { idx, line ->
        if (isInstrumentalMarkerText(line.text)) {
            out.add(LyricDisplayRow.MelodyRow(timeMs = line.timeMs, breakId = idx + 1))
        } else {
            out.add(LyricDisplayRow.TextLine(timeMs = line.timeMs, line = line, originalIndex = idx))
            val next = sorted.getOrNull(idx + 1)
            if (next != null && !isInstrumentalMarkerText(next.text) && (next.timeMs - line.timeMs) >= 7500L) {
                out.add(LyricDisplayRow.MelodyRow(timeMs = line.timeMs + 3800L, breakId = idx + 1000))
            }
        }
    }
    return out
}

/**
 * Reliable live-sync lyric scroller:
 * - Always waits until the LazyColumn has actually measured `totalItemsCount > targetIndex`
 *   (fixes lyrics staying stuck on line 0 when loaded/found while the song is ALREADY playing,
 *   or when returning from Video Mode / MiniPlayer, or opening Full-Screen Lyrics mid-song!).
 * - Snaps instantaneously (`scrollToItem`) on initial catch-up or big jumps (>3 rows),
 *   and smoothly glides (`animateScrollBy`, 200ms) during normal line-by-line progression.
 */
private suspend fun syncLyricsListToCurrentLine(
    listState: LazyListState,
    targetIndex: Int,
    topOffsetPx: Int,
    forceInstantSnap: Boolean
) {
    val safeTarget = targetIndex.coerceAtLeast(0)
    if (listState.layoutInfo.totalItemsCount <= safeTarget) {
        val ready = withTimeoutOrNull(1_500L) {
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > safeTarget }
        }
        if (ready == null) return
    }
    val visible = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == safeTarget }
    val farAway = visible == null || kotlin.math.abs(listState.firstVisibleItemIndex - safeTarget) > 3
    if (forceInstantSnap || farAway) {
        listState.scrollToItem(index = safeTarget, scrollOffset = -topOffsetPx)
    } else {
        val delta = ((visible?.offset ?: topOffsetPx) - topOffsetPx).toFloat()
        if (kotlin.math.abs(delta) > 4f) {
            listState.animateScrollBy(
                value = delta,
                animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
            )
        }
    }
}

@Composable
private fun SpotifyMelodyRowItem(
    isCurrent: Boolean,
    isPast: Boolean,
    isPlaying: Boolean,
    isFullScreen: Boolean,
    palette: LyricsContrastPalette,
    onClick: () -> Unit
) {
    val tint by animateColorAsState(
        targetValue = when {
            isCurrent -> palette.activeLine
            isPast -> palette.pastLine
            else -> palette.upcomingLine
        },
        animationSpec = tween(320, easing = FastOutSlowInEasing),
        label = "mel_row_tint"
    )
    val scale by animateFloatAsState(
        targetValue = if (isCurrent) 1.06f else 0.94f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 250f),
        label = "mel_row_scale"
    )
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                transformOrigin = TransformOrigin(if (isRtl) 1f else 0f, 0.5f)
                scaleX = scale
                scaleY = scale
            }
            .clickable(onClick = onClick)
            .padding(vertical = if (isFullScreen) 13.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(Icons.Rounded.MusicNote, "Instrumental", tint = tint, modifier = Modifier.size(if (isFullScreen) 24.dp else 20.dp))
        SpotifyMelodyDots(isPlaying = isCurrent && isPlaying, tint = tint, dotSize = if (isFullScreen) 11.dp else 9.dp)
    }
}

/**
 * True alpha-mask vertical edge fade using Offscreen compositing + DstIn.
 * Fades scrolling lyric lines smoothly to transparent with ZERO colored overlay seams
 * over translucent Liquid Glass or solid Classic cards!
 */
private fun Modifier.fadingVerticalEdges(
    topFade: Dp = 0.dp,
    bottomFade: Dp = 0.dp
): Modifier = this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithContent {
        drawContent()
        val h = size.height
        if (h <= 2f) return@drawWithContent
        val topFrac = (topFade.toPx() / h).coerceIn(0f, 0.35f)
        val botFrac = (bottomFade.toPx() / h).coerceIn(0f, 0.35f)
        val stops = buildList {
            if (topFrac > 0.001f) {
                add(0f to Color.Transparent)
                add(topFrac to Color.Black)
            } else {
                add(0f to Color.Black)
            }
            if (botFrac > 0.001f) {
                add((1f - botFrac).coerceAtLeast(topFrac) to Color.Black)
                add(1f to Color.Transparent)
            } else {
                add(1f to Color.Black)
            }
        }
        drawRect(
            brush = Brush.verticalGradient(colorStops = stops.toTypedArray()),
            blendMode = BlendMode.DstIn
        )
    }

@Composable
private fun SpotifyAnimatedLyricLine(
    line: LyricLine,
    isCurrent: Boolean,
    isPast: Boolean,
    showTranslation: Boolean,
    fontScale: Float,
    baseFontSp: Float,
    activeFontSp: Float,
    translationFontSp: Float,
    palette: LyricsContrastPalette,
    isPodcastTranscript: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val lineHasRtl = remember(line.text) {
        val rtlCount = line.text.count { it in '\u0590'..'\u06FF' }
        val ltrCount = line.text.count { it in 'A'..'Z' || it in 'a'..'z' || it in '\u00C0'..'\u024F' }
        rtlCount > 0 && rtlCount * 2 >= ltrCount
    }
    val transHasRtl = remember(line.translatedText) {
        val tr = line.translatedText
        if (tr.isNullOrBlank()) lineHasRtl
        else {
            val rtlCount = tr.count { it in '\u0590'..'\u06FF' }
            val ltrCount = tr.count { it in 'A'..'Z' || it in 'a'..'z' || it in '\u00C0'..'\u024F' }
            rtlCount > 0 && rtlCount * 2 >= ltrCount
        }
    }
    val density = LocalDensity.current

    val lineColor by animateColorAsState(
        targetValue = when {
            isCurrent -> palette.activeLine
            isPast -> palette.pastLine
            else -> palette.upcomingLine
        },
        animationSpec = tween(durationMillis = 210, easing = FastOutSlowInEasing),
        label = "sp_lyric_color"
    )
    val lineScale by animateFloatAsState(
        targetValue = if (isCurrent && !isPodcastTranscript) 1.04f else 0.99f,
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 260f),
        label = "sp_lyric_scale"
    )
    val nudgeY by animateFloatAsState(
        targetValue = when {
            isPast -> with(density) { (-2).dp.toPx() }
            isCurrent -> 0f
            else -> with(density) { 3.dp.toPx() }
        },
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 240f),
        label = "sp_lyric_nudge"
    )

    CompositionLocalProvider(LocalLayoutDirection provides if (lineHasRtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    transformOrigin = TransformOrigin(if (lineHasRtl) 1f else 0f, 0.5f)
                    scaleX = lineScale
                    scaleY = lineScale
                    translationY = nudgeY
                }
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(top = if (isPodcastTranscript) 8.dp else 7.dp, bottom = if (isPodcastTranscript) 8.dp else 7.dp, end = 8.dp)
        ) {
            if (isPodcastTranscript) {
                Text(
                    text = formatTime(line.timeMs),
                    color = palette.headerText.copy(alpha = 0.72f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(2.dp))
            }
            Text(
                text = line.text,
                color = lineColor,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.SansSerif,
                letterSpacing = (-0.3).sp,
                lineHeight = ((if (isCurrent) activeFontSp else baseFontSp) * 1.32f * fontScale).sp,
                fontSize = ((if (isCurrent) activeFontSp else baseFontSp) * fontScale).sp,
                style = TextStyle(textDirection = TextDirection.Content),
                modifier = Modifier.fillMaxWidth()
            )
            AnimatedVisibility(
                visible = showTranslation && !line.translatedText.isNullOrBlank(),
                enter = fadeIn(tween(240)) + expandVertically(tween(240)),
                exit = fadeOut(tween(180)) + shrinkVertically(tween(180))
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides if (transHasRtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Text(
                        text = line.translatedText.orEmpty(),
                        color = if (isCurrent) palette.translationActive else palette.translationInactive,
                        fontWeight = FontWeight.Medium,
                        fontFamily = FontFamily.SansSerif,
                        fontSize = (translationFontSp * fontScale).sp,
                        lineHeight = ((translationFontSp * 1.34f) * fontScale).sp,
                        style = TextStyle(textDirection = TextDirection.Content),
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsTranslateErrorBanner(errorMsg: String, str: AppStrings, onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            .clip(RoundedCornerShape(10.dp)).background(Color(0xCC2B1212))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.WarningAmber, null, tint = Color(0xFFFFB74D), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(errorMsg, color = SpotifyWhite, fontSize = 11.5.sp, modifier = Modifier.weight(1f))
        if (errorMsg.contains("API", true) || errorMsg.contains("מפתח")) {
            Text(
                str.t("הגדרות", "Settings"),
                color = lgAccent(),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.clickable(onClick = onOpenSettings).padding(horizontal = 6.dp)
            )
        }
        Icon(Icons.Rounded.Close, "Close", tint = SpotifySubtle, modifier = Modifier.size(16.dp).clickable(onClick = onDismiss))
    }
}

@Composable
private fun ExploreMiniCard(
    title: String,
    artworkUrl: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(148.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(lgCardBg())
            .lgPress(pressedScale = 0.96f, onClick = onClick)
    ) {
        ArtworkImage(artworkUrl, title, Modifier.fillMaxSize(), targetSizePx = 220)
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.45f to Color.Black.copy(alpha = 0.25f),
                    1f to Color.Black.copy(alpha = 0.88f)
                )
            )
        )
        Text(
            text = title,
            color = SpotifyWhite,
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = 15.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(9.dp)
        )
    }
}


private data class SecondaryArtistCardDetails(
    val artistName: String,
    val photoUrl: String = "",
    val subscribers: String = "",
    val bio: String = "",
    val browseId: String = ""
)

private object SecondaryArtistCardFetcher {
    private val cache = ConcurrentHashMap<String, SecondaryArtistCardDetails>()
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun getCached(artistName: String, isEn: Boolean): SecondaryArtistCardDetails? {
        val key = "${artistName.trim().lowercase()}|$isEn"
        return cache[key]
    }

    suspend fun fetch(
        artistName: String,
        isEn: Boolean,
        repo: StreamRepository,
        offlineMode: Boolean
    ): SecondaryArtistCardDetails = withContext(Dispatchers.IO) {
        val clean = artistName.trim()
        val key = "${clean.lowercase()}|$isEn"
        cache[key]?.let { return@withContext it }
        val cachedPhoto = runCatching { repo.getCachedArtistPhotoUrl(clean) }.getOrDefault("")
        if (offlineMode) {
            return@withContext SecondaryArtistCardDetails(artistName = clean, photoUrl = cachedPhoto)
        }

        val (searchHit, fetchedPhoto, wikiResult) = coroutineScope {
            val sJob = async {
                runCatching {
                    val list = repo.searchArtists(clean, maxResults = 3)
                    list.firstOrNull { it.name.equals(clean, ignoreCase = true) }
                        ?: list.firstOrNull { it.name.contains(clean, ignoreCase = true) || clean.contains(it.name, ignoreCase = true) }
                        ?: list.firstOrNull()
                }.getOrNull()
            }
            val pJob = async {
                if (cachedPhoto.isNotBlank()) cachedPhoto
                else runCatching { repo.fetchArtistPhotoUrl(clean) }.getOrDefault("")
            }
            val wJob = async { fetchWikiSummary(clean, preferHe = !isEn) }
            Triple(sJob.await(), pJob.await(), wJob.await())
        }

        val resolvedPhoto = listOf(
            searchHit?.artworkUrl.orEmpty(),
            fetchedPhoto,
            wikiResult?.second.orEmpty()
        ).firstOrNull { it.isNotBlank() }.orEmpty()

        val result = SecondaryArtistCardDetails(
            artistName = clean,
            photoUrl = resolvedPhoto,
            subscribers = searchHit?.subscribers.orEmpty(),
            bio = wikiResult?.first.orEmpty(),
            browseId = searchHit?.browseId.orEmpty()
        )
        if (resolvedPhoto.isNotBlank() || result.bio.isNotBlank() || result.subscribers.isNotBlank()) {
            cache[key] = result
        }
        result
    }

    private fun fetchWikiSummary(artistName: String, preferHe: Boolean): Pair<String, String>? {
        val langs = if (preferHe) listOf("he", "en") else listOf("en", "he")
        for (lang in langs) {
            val hit = queryWikiLang(artistName, lang)
            if (hit != null && hit.first.length >= 28) return hit
        }
        return null
    }

    private fun queryWikiLang(artistName: String, lang: String): Pair<String, String>? {
        return runCatching {
            val encoded = URLEncoder.encode(artistName.replace(" ", "_"), "UTF-8")
            val direct = fetchWikiSummaryByTitle(lang, encoded)
            if (direct != null) return@runCatching direct

            val searchQ = URLEncoder.encode(
                if (lang == "he") "$artistName זמר" else "$artistName singer musician",
                "UTF-8"
            )
            val searchUrl = "https://$lang.wikipedia.org/w/api.php?action=opensearch&search=$searchQ&limit=2&namespace=0&format=json"
            val req = Request.Builder()
                .url(searchUrl)
                .header("User-Agent", "OmniBeat/12.2 (Android)")
                .build()
            val resolvedTitle = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                val arr = org.json.JSONArray(body)
                val titles = arr.optJSONArray(1) ?: return@use null
                titles.optString(0).takeIf { it.isNotBlank() }
            } ?: return@runCatching null

            fetchWikiSummaryByTitle(lang, URLEncoder.encode(resolvedTitle.replace(" ", "_"), "UTF-8"))
        }.getOrNull()
    }

    private fun fetchWikiSummaryByTitle(lang: String, encodedTitle: String): Pair<String, String>? {
        val url = "https://$lang.wikipedia.org/api/rest_v1/page/summary/$encodedTitle"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "OmniBeat/12.2 (Android)")
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val obj = JSONObject(resp.body?.string() ?: return@use null)
            if (obj.optString("type").equals("disambiguation", ignoreCase = true)) return@use null
            val extract = obj.optString("extract").trim()
            if (extract.length < 28) return@use null
            val thumb = obj.optJSONObject("originalimage")?.optString("source")
                ?.takeIf { it.isNotBlank() }
                ?: obj.optJSONObject("thumbnail")?.optString("source").orEmpty()
            extract to thumb
        }
    }
}

private fun isPerformingArtistCreditRole(roles: String): Boolean {
    val r = roles.trim().lowercase()
    if (r.isBlank()) return false
    return r.contains("מבצע") ||
        r.contains("האמן/ית הראשי") ||
        r.contains("אמן ראשי") ||
        r.contains("אמן אורח") ||
        r.contains("זמר") ||
        r.contains("performer") ||
        r.contains("main artist") ||
        r.contains("featured artist") ||
        r.contains("guest artist") ||
        r.contains("vocals") ||
        r.contains("singer")
}

private fun isValidArtistCandidateName(raw: String): Boolean {
    val t = raw.trim()
    if (t.length < 2 || t.length > 48) return false
    val low = t.lowercase()
    val blocked = listOf(
        "unknown", "youtube", "various artists", "official", "video", "audio",
        "lyrics", "lyric", "remix", "version", "live", "edit", "topic",
        "אמן לא ידוע", "אמן", "קליפ רשמי", "מילים"
    )
    return blocked.none { low == it || (it.length >= 5 && low.contains(it)) }
}

private fun cleanExtractedArtistToken(raw: String): String {
    return raw
        .replace(Regex("(?i)\\b(official\\s+video|official\\s+audio|music\\s+video|lyrics|lyric\\s+video|hd|4k|visualizer)\\b"), "")
        .replace(Regex("[\\[\\](){}]"), "")
        .trim()
        .trimEnd('-', '•', '|', ',', '&')
        .trim()
}

private fun splitCollabArtistString(rawArtist: String): List<String> {
    val cleaned = rawArtist.trim()
    if (cleaned.isBlank()) return emptyList()
    val parts = cleaned
        .split(Regex("(?i)\\s*(?:,|\\s+feat\\.?\\s+|\\s+ft\\.?\\s+|\\s+featuring\\s+|\\s+with\\s+|\\s+עם\\s+|\\s+[x×]\\s+|\\s+&\\s+)\\s*"))
        .map { cleanExtractedArtistToken(it) }
        .filter { isValidArtistCandidateName(it) }
        .distinctBy { it.lowercase() }
    return if (parts.isEmpty()) listOf(cleaned) else parts
}

private fun extractFeaturedArtistFromTitle(title: String): String? {
    val patterns = listOf(
        Regex("(?i)[\\(\\[]\\s*(?:feat\\.?|ft\\.?|featuring|with|עם)\\s+([^\\)\\]]+)[\\)\\]]"),
        Regex("(?i)\\s+(?:feat\\.?|ft\\.?|featuring)\\s+([^\\(\\[\\-–|]+)")
    )
    for (p in patterns) {
        val rawGroup = p.find(title)?.groupValues?.getOrNull(1)?.trim() ?: continue
        val candidate = splitCollabArtistString(rawGroup).firstOrNull()
        if (!candidate.isNullOrBlank() && isValidArtistCandidateName(candidate)) {
            return candidate
        }
    }
    return null
}

private fun resolvePerformingArtists(
    track: Track,
    creditsList: List<TrackCreditEntry>
): Pair<String, String?> {
    val splitFromArtist = splitCollabArtistString(track.artist)
    val mainFromCredits = creditsList.firstOrNull { it.isMainArtist && isValidArtistCandidateName(it.name) }?.name?.trim()
    val primary = mainFromCredits
        ?: splitFromArtist.firstOrNull()
        ?: track.artist.trim()

    val secondFromCredits = creditsList.firstOrNull { entry ->
        val name = entry.name.trim()
        isValidArtistCandidateName(name) &&
            !name.equals(primary, ignoreCase = true) &&
            (entry.isMainArtist || isPerformingArtistCreditRole(entry.roles))
    }?.name?.trim()

    val secondFromArtistField = if (secondFromCredits == null) {
        splitFromArtist.firstOrNull { !it.equals(primary, ignoreCase = true) }
    } else null

    val secondFromTitle = if (secondFromCredits == null && secondFromArtistField == null) {
        extractFeaturedArtistFromTitle(track.title)?.takeIf { !it.equals(primary, ignoreCase = true) }
    } else null

    val second = secondFromCredits ?: secondFromArtistField ?: secondFromTitle
    return primary to second
}

@Composable
private fun AboutArtistInfoCard(
    artistName: String,
    photoUrl: String,
    subscribers: String?,
    bio: String?,
    playsCount: Int,
    isFollowed: Boolean,
    isOfflineMode: Boolean,
    str: AppStrings,
    onOpenArtistPage: () -> Unit,
    onToggleFollow: () -> Unit,
    onStartRadio: () -> Unit
) {
    var expandBio by remember(artistName) { mutableStateOf(false) }

    val lg = LocalLiquidGlass.current
    Card(
        modifier = Modifier.fillMaxWidth().animateContentSize().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintStrength = 0.22f) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())
    ) {
        Column {
            Box(
                modifier = Modifier.fillMaxWidth().height(205.dp)
                    .lgPress(onClick = onOpenArtistPage)
            ) {
                ArtworkImage(photoUrl, artistName, Modifier.fillMaxSize(), targetSizePx = 420)
                Box(
                    modifier = Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.55f),
                            0.45f to Color.Transparent,
                            1f to lgSurfaceBg()
                        )
                    )
                )
                Text(
                    text = str.t("מידע על האמן או האמנית", "About the artist"),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    modifier = Modifier.align(Alignment.TopStart).padding(16.dp)
                )
            }
            Column(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f).clickable(onClick = onOpenArtistPage)
                    ) {
                        Text(artistName, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(6.dp))
                        SpotifyVerifiedBadge(size = 18.dp)
                    }
                    OutlinedButton(
                        onClick = onToggleFollow,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, if (isFollowed) lgAccent() else SpotifyWhite.copy(alpha = 0.55f)),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text(if (isFollowed) str.following else str.follow, color = if (isFollowed) lgAccent() else SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                subscribers?.takeIf { it.isNotBlank() }?.let { subs ->
                    Spacer(Modifier.height(3.dp))
                    Text(subs, color = SpotifySubtle, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.height(6.dp))
                val bioText = bio?.takeIf { it.isNotBlank() }
                    ?: str.t("לחץ לצפייה באלבומים, שירים אחרונים ודיסקוגרפיה מלאה • $playsCount השמעות אצלך", "Tap for full albums, latest releases & discography • $playsCount plays by you")
                Column(
                    modifier = Modifier.fillMaxWidth().clickable {
                        if (!bio.isNullOrBlank()) expandBio = !expandBio
                        else onOpenArtistPage()
                    }
                ) {
                    Text(
                        text = bioText,
                        color = SpotifySubtle,
                        fontSize = 12.5.sp,
                        lineHeight = 18.5.sp,
                        maxLines = if (expandBio) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    val extraBioLen = bio?.length ?: 0
                    if (extraBioLen > 100) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (expandBio) str.t("הצג פחות", "Show less") else str.t("קרא עוד...", "Read more..."),
                            color = lgAccent(),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                if (!isOfflineMode) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onStartRadio,
                        colors = ButtonDefaults.buttonColors(containerColor = lgCardBg(), contentColor = SpotifyWhite),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Radio, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("${str.startRadio} • $artistName", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
fun NowPlayingScreen(
    state: UiState,
    vm: AppViewModel,
    hideCoverForMorph: Boolean = false,
    transparentBackgroundForMorph: Boolean = false,
    onScrollAtTopChanged: ((Boolean) -> Unit)? = null,
    onCoverBoundsMeasured: ((Rect) -> Unit)? = null,
    onCollapseDragStart: (() -> Unit)? = null,
    onCollapseDragDelta: ((Float) -> Unit)? = null,
    onCollapseDragEnd: ((Float) -> Unit)? = null,
    onCollapseDragCancel: (() -> Unit)? = null
) {
    val track = state.currentTrack ?: return
    val str = state.strings
    val context = LocalContext.current
    val lg = LocalLiquidGlass.current
    val activity = context as? Activity
    val isPodcast = track.isPodcastOrAudiobook
    val extras = state.nowPlayingExtras?.takeIf { it.trackId == track.id }
    val isLiked = state.likedTracks.any { it.id == track.id }
    val isFollowedArtist = state.followedArtists.contains(track.artist)
    val isLocalTrack = track.source == StreamSource.LOCAL
    val isUnknownArtist = track.artist.isBlank() ||
        track.artist.contains("unknown", true) ||
        track.artist == "אמן לא ידוע" ||
        track.artist == "אמן"
    val isOffline = state.offlineTrackIds.contains(track.id)
    val isDownloading = state.downloadingIds.contains(track.id)
    val dlPct = state.downloadProgress[track.id]
    val accent by animateColorAsState(Color(state.dynamicAccentColor), animationSpec = tween(550), label = "now_accent")

    val contrastPalette = remember(state.dynamicAccentColor, isPodcast) {
        computeLyricsContrastPalette(state.dynamicAccentColor, isPodcast = isPodcast)
    }

    val adaptiveState by vm.audioEngine.adaptiveAudioState.collectAsState()
    val hasExternalOutput = adaptiveState.detectedType != DetectedAudioOutputType.PHONE_SPEAKER

    val canvasPulse by rememberInfiniteTransition(label = "canvas_loop").animateFloat(
        initialValue = 1.0f, targetValue = 1.055f,
        animationSpec = infiniteRepeatable(tween(4800), AnimRepeatMode.Reverse), label = "pulse"
    )
    val smartUx by SonifySmartPrefsStore.prefs.collectAsState()
    val turboPolicy by LowEndDeviceTurboBooster.policy.collectAsState()
    val audioLabPrefs by SonifyAudioLabStore.prefs.collectAsState()
    LaunchedEffect(Unit) {
        SonifySmartPrefsStore.ensureLoaded(context)
        LowEndDeviceTurboBooster.ensureLoaded(context)
        SonifyAudioLabStore.ensureLoaded(context)
    }
    val useCanvasMotion = !isPodcast &&
        state.settings.canvasEnabled &&
        !state.settings.dataSaver &&
        !turboPolicy.isLowEndActive &&
        smartUx.performanceMode == PerformanceMotionMode.FULL_60FPS &&
        state.isPlaying &&
        !state.isVideoMode

    // Hardware Accelerometer Shake-to-Skip (zero sensor registration when disabled!)
    ShakeToSkipEffect(
        enabled = audioLabPrefs.shakeToSkipEnabled && state.samplesFeed == null,
        sensitivity = audioLabPrefs.shakeSensitivity,
        onShakeDetected = {
            vm.skipNext()
            vm.notifyStatus(str.t("ניעור זוהה • עובר לשיר הבא", "Shake detected • Skipping next"))
        }
    )

    var isFullscreenVideo by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showFullLyrics by remember { mutableStateOf(false) }
    var showFullScreenCover by remember(track.id) { mutableStateOf(false) }
    var showQueueAddSongsSheet by remember { mutableStateOf(false) }
    var showLyricsCardShare by remember { mutableStateOf(false) }
    var showAllCreditsSheet by remember { mutableStateOf(false) }
    var showPodcastCommentsSheet by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var showQueueTunerSheet by remember { mutableStateOf(false) }
    var showAbLoopSheet by remember { mutableStateOf(false) }
    var showAmbientSheet by remember { mutableStateOf(false) }
    var showKaraokeSheet by remember { mutableStateOf(false) }
    var showSongNotesSheet by remember { mutableStateOf(false) }
    var showAutomixSheet by remember { mutableStateOf(false) }
    var showWorkoutCommuteDeck by remember { mutableStateOf(false) }
    var npLocalEditAction by remember(track.id) { mutableStateOf<LocalAudioEditAction?>(null) }

    val npVis by NowPlayingVisibilityStore.prefs.collectAsState()
    val powerPrefs by SonifyPowerPrefsStore.prefs.collectAsState()
    val usabilityPrefs by SonifyUsabilityStore.prefs.collectAsState()
    var showClipQualitySheet by remember { mutableStateOf(false) }
    var showInlineOffsetBar by remember(track.id) { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        NowPlayingVisibilityStore.ensureLoaded(context)
        SongNotesAndRatingStore.ensureLoaded(context)
        SonifyPowerPrefsStore.ensureLoaded(context)
        SonifyUsabilityStore.ensureLoaded(context)
    }
    val abLoopState by AbLoopManager.state.collectAsState()
    val sleepTracksLeft by SmartSleepByTracksManager.remainingTracks.collectAsState()
    val lyricsProvidersCfg by LyricsProviderPrefsStore.settings.collectAsState()
    val activeLyricsSourceMap by ActiveLyricsSourceStore.sourceByTrack.collectAsState()
    val activeLyricsProvider = activeLyricsSourceMap[track.id]
    val ambientState by AmbientSoundscapeEngine.state.collectAsState()
    val karaokePreset by SingAlongKaraokeStateHolder.activePreset.collectAsState()
    val allSongNotes by SongNotesAndRatingStore.all.collectAsState()
    val trackRatingNote = allSongNotes[track.id]
    val isAbLoopActive = abLoopState.trackId == track.id && abLoopState.isReady
    val isAmbientActive = ambientState.isActive
    val isKaraokeActive = karaokePreset != SingAlongPreset.OFF
    val hasSongRatingOrNote = (trackRatingNote?.rating ?: 0) > 0 || !trackRatingNote?.note.isNullOrBlank()

    // Click-to-expand states for Podcast Bio, Episode Description & Artist Bio
    var expandPodcastBio by remember(track.id) { mutableStateOf(false) }
    var expandEpisodeDesc by remember(track.id) { mutableStateOf(false) }

    LaunchedEffect(state.isVideoMode) {
        if (state.isVideoMode) showFullLyrics = false
    }

    var isScrubbing by remember(track.id) { mutableStateOf(false) }
    var scrubFraction by remember(track.id) { mutableFloatStateOf(0f) }

    var fullscreenResizeZoom by remember { mutableStateOf(false) }
    var showFsControls by remember { mutableStateOf(true) }
    var fsControlsTick by remember { mutableIntStateOf(0) }
    var fsSkipFeedback by remember { mutableStateOf<String?>(null) }

    // Keep screen awake during fullscreen OR inline video clips (when enabled) & manage landscape orientation
    val shouldKeepScreenOn = isFullscreenVideo || usabilityPrefs.keepScreenAwakeNowPlaying || (state.isVideoMode && !state.settings.offlineMode && powerPrefs.keepScreenOnInlineVideo)
    DisposableEffect(isFullscreenVideo, shouldKeepScreenOn) {
        if (shouldKeepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if (isFullscreenVideo) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Release persistent TextureView surface only when switching back to pure audio mode
    LaunchedEffect(state.isVideoMode, state.settings.offlineMode) {
        if (!state.isVideoMode || state.settings.offlineMode) {
            PersistentClipSurfaceKeeper.releaseIfNotVideoMode(vm.audioEngine.player)
            WebClipAudioHealer.reset()
        }
    }

    // Heal WebEngine audio when maximizing back from FloatingMiniPlayer during a video clip
    LaunchedEffect(state.isVideoMode, state.isUsingWebEngine, track.id) {
        if (state.isVideoMode && state.isUsingWebEngine && !state.settings.offlineMode) {
            val returningFromMini = WebClipAudioHealer.lastHost == "MINI_PLAYER" && WebClipAudioHealer.lastTrackId == track.id
            WebClipAudioHealer.lastHost = "NOW_PLAYING"
            WebClipAudioHealer.lastTrackId = track.id
            if (returningFromMini) {
                WebClipAudioHealer.healAfterSurfaceTransition(vm, track, settleDelayMs = 340L)
            }
        }
    }

    // Heal WebEngine audio cleanly after Fullscreen <-> Portrait rotation & resize settle (0 choppy sound!)
    var lastObservedFullscreen by remember(track.id) { mutableStateOf(false) }
    LaunchedEffect(isFullscreenVideo, state.isUsingWebEngine, state.isVideoMode) {
        if (isFullscreenVideo != lastObservedFullscreen) {
            lastObservedFullscreen = isFullscreenVideo
            if (state.isVideoMode && state.isUsingWebEngine && !state.settings.offlineMode) {
                WebClipAudioHealer.healAfterSurfaceTransition(vm, track, settleDelayMs = 400L)
                if (!isFullscreenVideo) {
                    delay(180L)
                    runCatching { vm.audioEngine.webEngine.setVideoObjectFitCover(false) }
                }
            }
        }
    }

    LaunchedEffect(isFullscreenVideo, showFsControls, fsControlsTick, state.isPlaying, isScrubbing) {
        if (isFullscreenVideo && showFsControls && state.isPlaying && !isScrubbing) {
            delay(3600L)
            showFsControls = false
        }
    }

    LaunchedEffect(fsSkipFeedback) {
        if (fsSkipFeedback != null) {
            delay(750L)
            fsSkipFeedback = null
        }
    }

    val scrollState = rememberScrollState()
    val isScrollAtTop by remember { derivedStateOf { scrollState.value == 0 } }
    LaunchedEffect(isScrollAtTop) { onScrollAtTopChanged?.invoke(isScrollAtTop) }
    val streamServerPrefs by VerifiedStreamingServersStore.prefs.collectAsState()
    LaunchedEffect(Unit) { VerifiedStreamingServersStore.ensureLoaded(context) }
    val isLosslessTargetActive = !isPodcast && !state.settings.offlineMode &&
        track.source == StreamSource.YOUTUBE &&
        vm.repo.isLosslessRequested(state.settings, forDownload = false)
    val is320TargetActive = !isPodcast && !state.settings.offlineMode &&
        track.source == StreamSource.YOUTUBE &&
        vm.repo.is320KbpsRequested(state.settings, forDownload = false)
    val is320ActiveStream = state.resolvedStreams?.let {
        it.isLossless ||
            it.codecLabel.contains("FLAC", ignoreCase = true) ||
            it.codecLabel.contains("Lossless", ignoreCase = true) ||
            it.codecLabel.contains("320", ignoreCase = true)
    } == true
    val qualityLabel = when {
        state.isUsingWebEngine -> if (streamServerPrefs.youtubeStreamOnly || streamServerPrefs.friendlyWebViewLabel) "YouTube Stream" else "YouTube WebView"
        state.resolvedStreams != null -> state.resolvedStreams.codecLabel
        state.isResolvingStream && streamServerPrefs.youtubeStreamOnly -> "YouTube Stream..."
        state.isResolvingStream && isLosslessTargetActive -> str.t("מחפש שרת Lossless FLAC...", "Connecting Lossless FLAC...")
        state.isResolvingStream && is320TargetActive -> str.t("מחפש שרת 320kbps...", "Connecting 320kbps...")
        else -> state.settings.streamSource.label(str.isEn).substringBefore(" (")
    }
    val canSwitchVideo = track.source == StreamSource.YOUTUBE && !state.settings.offlineMode && !(isPodcast && state.settings.audioOnlyPodcasts)

    val effectiveLyricDurMs = state.durationMs.takeIf { it > 15_000L } ?: track.durationMs
    val lyricDisplayRows = remember(state.lyrics, isPodcast, effectiveLyricDurMs) {
        buildLyricDisplayRows(state.lyrics, isPodcast, effectiveLyricDurMs)
    }
    val lyricsRevisionKey = remember(track.id, lyricDisplayRows) {
        "${track.id}_${lyricDisplayRows.size}_${lyricDisplayRows.firstOrNull()?.timeMs ?: -1L}_${lyricDisplayRows.lastOrNull()?.timeMs ?: -1L}"
    }
    val realArtistPhoto = extras?.artistPhotoUrl?.takeIf { it.isNotBlank() } ?: track.artworkUrl
    val creditsList = extras?.credits?.takeIf { it.isNotEmpty() }
        ?: listOf(TrackCreditEntry(track.artist, str.t("האמן/ית הראשי/ת", "Main Artist"), isMainArtist = true))
    val (primaryArtistName, secondArtistName) = remember(track.id, track.artist, track.title, creditsList, isPodcast) {
        if (isPodcast) track.artist.trim() to null
        else resolvePerformingArtists(track, creditsList)
    }
    var secondArtistDetails by remember(secondArtistName, str.isEn) {
        mutableStateOf(
            secondArtistName?.let { SecondaryArtistCardFetcher.getCached(it, str.isEn) }
        )
    }
    LaunchedEffect(secondArtistName, str.isEn, state.settings.offlineMode) {
        val sec = secondArtistName
        if (sec != null && !isPodcast && !isLocalTrack && !isUnknownArtist) {
            val fetched = SecondaryArtistCardFetcher.fetch(
                artistName = sec,
                isEn = str.isEn,
                repo = vm.repo,
                offlineMode = state.settings.offlineMode
            )
            secondArtistDetails = fetched
        } else {
            secondArtistDetails = null
        }
    }
    val epComments = state.podcastComments[track.id].orEmpty()

    val isActiveVideoClip = state.isVideoMode && !state.settings.offlineMode && !(isPodcast && state.settings.audioOnlyPodcasts)
    val isInFullscreenNow = isFullscreenVideo && isActiveVideoClip
    LaunchedEffect(isActiveVideoClip) {
        if (!isActiveVideoClip && isFullscreenVideo) isFullscreenVideo = false
    }
    BackHandler(enabled = isInFullscreenNow) {
        isFullscreenVideo = false
    }
    val uiDensity = LocalDensity.current

    // Exact window coordinates so the SINGLE persistent video surface sits pixel-perfectly over the inline
    // frame in portrait mode and expands to fill the entire screen in fullscreen — WITHOUT EVER detaching!
    var videoLayerPosInWindow by remember { mutableStateOf(Offset.Zero) }
    var inlineFramePosInWindow by remember { mutableStateOf(Offset.Zero) }
    var inlineFrameW by remember { mutableIntStateOf(0) }
    var inlineFrameH by remember { mutableIntStateOf(0) }

    var npRootPosInRoot by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords -> npRootPosInRoot = coords.positionInRoot() }
            .then(
                if (transparentBackgroundForMorph && !isInFullscreenNow) Modifier
                else Modifier.background(Color.Black)
            )
            .clipToBounds()
    ) {
        val latestCollapseStart by rememberUpdatedState(onCollapseDragStart)
        val latestCollapseDelta by rememberUpdatedState(onCollapseDragDelta)
        val latestCollapseEnd by rememberUpdatedState(onCollapseDragEnd)
        val latestCollapseCancel by rememberUpdatedState(onCollapseDragCancel)
        val latestIsFullscreen by rememberUpdatedState(isInFullscreenNow)

        var npFingerDown by remember { mutableStateOf(false) }
        var npSheetDragging by remember { mutableStateOf(false) }
        var npLastVelY by remember { mutableFloatStateOf(0f) }
        var npLastDragNs by remember { mutableLongStateOf(0L) }

        val collapseNestedScroll = remember(scrollState) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (npSheetDragging && !latestIsFullscreen) {
                        val now = System.nanoTime()
                        val dt = ((now - npLastDragNs) / 1_000_000_000f).coerceAtLeast(0.004f)
                        npLastDragNs = now
                        npLastVelY = npLastVelY * 0.45f + (available.y / dt) * 0.55f
                        latestCollapseDelta?.invoke(available.y)
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (!latestIsFullscreen && npFingerDown && available.y > 0f && scrollState.value == 0) {
                        if (!npSheetDragging) {
                            npSheetDragging = true
                            npLastVelY = 0f
                            npLastDragNs = System.nanoTime()
                            latestCollapseStart?.invoke()
                        }
                        val now = System.nanoTime()
                        val dt = ((now - npLastDragNs) / 1_000_000_000f).coerceAtLeast(0.004f)
                        npLastDragNs = now
                        npLastVelY = npLastVelY * 0.45f + (available.y / dt) * 0.55f
                        latestCollapseDelta?.invoke(available.y)
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (npSheetDragging) {
                        npSheetDragging = false
                        val finalVel = if (kotlin.math.abs(available.y) > 40f) available.y else npLastVelY
                        latestCollapseEnd?.invoke(finalVel)
                        npLastVelY = 0f
                        return available
                    }
                    return Velocity.Zero
                }
            }
        }

        // LAYER 1: Portrait NowPlayingScreen (NEVER destroyed when entering/exiting fullscreen!)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (isInFullscreenNow) 0f else 1f)
                .then(
                    if (transparentBackgroundForMorph || lg.isActive) Modifier
                    else Modifier.background(
                        if (usabilityPrefs.amoledPureBlackNowPlaying) Brush.verticalGradient(listOf(Color.Black, Color.Black))
                        else Brush.verticalGradient(listOf(if (isPodcast) Color(0xFF1A1412) else accent, Color(0xFF121212), SpotifyBlack))
                    )
                )
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        npFingerDown = true
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            if (ev.changes.none { it.pressed }) break
                        }
                        npFingerDown = false
                        if (npSheetDragging) {
                            npSheetDragging = false
                            latestCollapseEnd?.invoke(npLastVelY)
                            npLastVelY = 0f
                        }
                    }
                }
                .nestedScroll(collapseNestedScroll)
        ) {
            if (lg.isActive && !transparentBackgroundForMorph) {
                LiquidGlassAmbientBackdrop(
                    accentColor = if (isPodcast) Color(0xFF3E261C) else accent,
                    pureBlackOverride = usabilityPrefs.amoledPureBlackNowPlaying
                )
            }
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(scrollState).padding(horizontal = 20.dp, vertical = 6.dp)) {
            // Clean Top Bar without down-arrow or handle pill (direct pull-down still works even when scrolled!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
                    .pointerInput(Unit) {
                        var topDragStarted = false
                        var downAccum = 0f
                        var velY = 0f
                        var lastNs = 0L
                        detectVerticalDragGestures(
                            onDragStart = {
                                topDragStarted = false
                                downAccum = 0f
                                velY = 0f
                                lastNs = System.nanoTime()
                            },
                            onVerticalDrag = { change, dragAmount ->
                                if (latestIsFullscreen) return@detectVerticalDragGestures
                                downAccum += dragAmount
                                if (!topDragStarted && dragAmount > 0f) {
                                    topDragStarted = true
                                    latestCollapseStart?.invoke()
                                }
                                if (topDragStarted) {
                                    change.consume()
                                    val now = System.nanoTime()
                                    val dt = ((now - lastNs) / 1_000_000_000f).coerceAtLeast(0.004f)
                                    lastNs = now
                                    velY = velY * 0.45f + (dragAmount / dt) * 0.55f
                                    latestCollapseDelta?.invoke(dragAmount)
                                }
                            },
                            onDragEnd = {
                                if (topDragStarted) {
                                    topDragStarted = false
                                    val cb = latestCollapseEnd
                                    if (cb != null) cb(velY)
                                    else if (downAccum > 52f) vm.setShowNowPlaying(false)
                                }
                                downAccum = 0f
                                velY = 0f
                            },
                            onDragCancel = {
                                if (topDragStarted) {
                                    topDragStarted = false
                                    latestCollapseCancel?.invoke()
                                }
                                downAccum = 0f
                                velY = 0f
                            }
                        )
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(horizontalAlignment = Alignment.Start, modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = when {
                            isPodcast -> str.t("משמיע מפודקאסט", "PLAYING FROM PODCAST")
                            state.isAiDjActive -> "AI DJ • ${state.activeDjStyleLabel.ifBlank { str.nowPlaying }}"
                            else -> str.nowPlaying.uppercase()
                        },
                        color = SpotifyWhite.copy(alpha = 0.72f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val showQualitySubtitle = isPodcast ||
                        state.settings.offlineMode ||
                        state.isWeakNetworkActive ||
                        streamServerPrefs.showStreamSourceBadgeInPlayer
                    if (showQualitySubtitle) {
                        Text(
                            text = when {
                                isPodcast -> track.artist
                                state.settings.offlineMode -> str.t("אופליין • אודיו מקומי", "OFFLINE • Local Audio")
                                state.isWeakNetworkActive -> "$qualityLabel • ${str.t("הגנת רשת חלשה", "Weak-Net Shield")}"
                                else -> qualityLabel
                            },
                            color = if (!isPodcast && (state.settings.offlineMode || is320ActiveStream || state.resolvedStreams?.isLossless == true || state.resolvedStreams?.codecLabel == "DISK CACHE")) lgAccent() else SpotifyWhite,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!isPodcast) {
                        if (npVis.showSpeedButton) {
                            val isAudioLabModified = kotlin.math.abs(state.settings.playbackSpeed - 1f) > 0.01f ||
                                kotlin.math.abs(audioLabPrefs.pitchSemitones) >= 0.1f ||
                                audioLabPrefs.skipSilenceEnabled
                            IconButton(onClick = { showSpeedSheet = true }) {
                                Text(
                                    formatPlaybackSpeed(state.settings.playbackSpeed),
                                    color = if (isAudioLabModified) lgAccent() else SpotifyWhite,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                        if (npVis.showSleepTimerButton) {
                            val hasSleepActive = state.sleepMinutesLeft != null || state.sleepEndOfTrack || sleepTracksLeft != null
                            val sleepBadgeText = when {
                                state.sleepMinutesLeft != null -> "${state.sleepMinutesLeft}m"
                                sleepTracksLeft != null -> "${sleepTracksLeft}♪"
                                state.sleepEndOfTrack -> "1♪"
                                else -> null
                            }
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .then(if (hasSleepActive) Modifier.background(lgAccent().copy(alpha = 0.16f)) else Modifier)
                                    .clickable { showSleepSheet = true }
                                    .padding(horizontal = if (sleepBadgeText != null) 8.dp else 6.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Bedtime,
                                    str.sleepTimer,
                                    tint = if (hasSleepActive) lgAccent() else SpotifyWhite,
                                    modifier = Modifier.size(20.dp)
                                )
                                if (sleepBadgeText != null) {
                                    Text(sleepBadgeText, color = lgAccent(), fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }
                    IconButton(onClick = { vm.openTrackOptions(track) }) { Icon(Icons.Rounded.MoreVert, "More", tint = SpotifyWhite) }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Cover Art / Video Frame (Full-Bleed Pure Black Canvas + Zero White Side Strips + Zero YouTube UI)
            val targetFrameRatio = when {
                state.isVideoMode -> state.videoAspectRatio.coerceIn(0.75f, 2.40f)
                isPodcast -> 16f / 9f
                else -> 1f
            }
            val animatedFrameRatio by animateFloatAsState(
                targetValue = targetFrameRatio,
                animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                label = "video_frame_ratio"
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(animatedFrameRatio)
                    .onGloballyPositioned { coords ->
                        if (!isInFullscreenNow) {
                            inlineFramePosInWindow = coords.positionInWindow()
                            inlineFrameW = coords.size.width
                            inlineFrameH = coords.size.height
                            if (scrollState.value == 0 && coords.size.width > 120 && coords.size.height > 120) {
                                val pos = coords.positionInRoot()
                                val relX = pos.x - npRootPosInRoot.x
                                val relY = pos.y - npRootPosInRoot.y
                                if (relY >= 0f && relX >= -4f) {
                                    onCoverBoundsMeasured?.invoke(
                                        Rect(relX, relY, relX + coords.size.width, relY + coords.size.height)
                                    )
                                }
                            }
                        }
                    }
                    .alpha(if (hideCoverForMorph && !isActiveVideoClip && scrollState.value == 0) 0f else 1f)
                    .clip(RoundedCornerShape(if (lg.isActive && !isActiveVideoClip) 22.dp else 12.dp))
                    .then(if (lg.isActive && !isActiveVideoClip) Modifier.border(0.9.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(22.dp)) else Modifier)
                    .clipToBounds()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                if (!isActiveVideoClip) {
                    var coverSeekToast by remember(track.id) { mutableStateOf<String?>(null) }
                    var coverHeartBurstLiked by remember(track.id) { mutableStateOf<Boolean?>(null) }
                    var coverSwipeX by remember(track.id) { mutableFloatStateOf(0f) }
                    val animatedCoverSwipeX by animateFloatAsState(
                        targetValue = coverSwipeX,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                        label = "np_cover_swipe_x"
                    )
                    val heartBurstScale by animateFloatAsState(
                        targetValue = if (coverHeartBurstLiked != null) 1.18f else 0.55f,
                        animationSpec = spring(dampingRatio = 0.48f, stiffness = 460f),
                        label = "np_cover_heart_scale"
                    )
                    LaunchedEffect(coverSeekToast) {
                        if (coverSeekToast != null) {
                            delay(650L)
                            coverSeekToast = null
                        }
                    }
                    LaunchedEffect(coverHeartBurstLiked) {
                        if (coverHeartBurstLiked != null) {
                            delay(720L)
                            coverHeartBurstLiked = null
                        }
                    }
                    ArtworkImage(
                        track.artworkUrl, track.title,
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                translationX = animatedCoverSwipeX * 0.45f
                                if (useCanvasMotion) { scaleX = canvasPulse; scaleY = canvasPulse }
                            }
                            .pointerInput(track.id) {
                                detectHorizontalDragGestures(
                                    onHorizontalDrag = { _, dragAmount ->
                                        coverSwipeX = (coverSwipeX + dragAmount).coerceIn(-220f, 220f)
                                    },
                                    onDragEnd = {
                                        val dx = coverSwipeX
                                        coverSwipeX = 0f
                                        if (dx < -95f) vm.skipNext()
                                        else if (dx > 95f) vm.skipPrevious()
                                    },
                                    onDragCancel = { coverSwipeX = 0f }
                                )
                            }
                            .pointerInput(track.id, audioLabPrefs.doubleTapCoverSeekEnabled, audioLabPrefs.customSeekJumpSec, isLiked) {
                                detectTapGestures(
                                    onLongPress = {
                                        showFullScreenCover = true
                                    },
                                    onDoubleTap = { offset ->
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val relX = offset.x / w
                                        when {
                                            // Center third: Double-tap to Like/Unlike with animated heart burst!
                                            relX in 0.30f..0.70f || !audioLabPrefs.doubleTapCoverSeekEnabled -> {
                                                val willBeLiked = !isLiked
                                                vm.toggleLike(track)
                                                coverHeartBurstLiked = willBeLiked
                                            }
                                            relX < 0.30f -> {
                                                val stepSec = audioLabPrefs.customSeekJumpSec.coerceIn(5, 30)
                                                vm.skipByDelta(-stepSec * 1000L)
                                                coverSeekToast = "-${stepSec}s"
                                            }
                                            else -> {
                                                val stepSec = audioLabPrefs.customSeekJumpSec.coerceIn(5, 30)
                                                vm.skipByDelta(stepSec * 1000L)
                                                coverSeekToast = "+${stepSec}s"
                                            }
                                        }
                                    }
                                )
                            },
                        trackId = track.id,
                        targetSizePx = 540
                    )
                    androidx.compose.animation.AnimatedVisibility(
                        visible = coverSeekToast != null,
                        enter = fadeIn(tween(100)),
                        exit = fadeOut(tween(220))
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.78f))
                                .padding(horizontal = 20.dp, vertical = 10.dp)
                        ) {
                            Text(coverSeekToast.orEmpty(), color = lgAccent(), fontWeight = FontWeight.Black, fontSize = 22.sp)
                        }
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = coverHeartBurstLiked != null,
                        enter = fadeIn(tween(90)),
                        exit = fadeOut(tween(260))
                    ) {
                        val likedBurst = coverHeartBurstLiked == true
                        Box(
                            modifier = Modifier
                                .size(92.dp)
                                .graphicsLayer {
                                    scaleX = heartBurstScale
                                    scaleY = heartBurstScale
                                }
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.65f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (likedBurst) Icons.Rounded.Favorite else Icons.Rounded.HeartBroken,
                                contentDescription = null,
                                tint = if (likedBurst) lgAccent() else Color(0xFFFF8A80),
                                modifier = Modifier.size(50.dp)
                            )
                        }
                    }
                    if (canSwitchVideo && npVis.showVideoSwitchChip) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(12.dp)
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 50.dp, tintColor = Color(0xFF0C162A), tintStrength = 0.50f, rimBoost = 1.10f)
                                    else Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.82f))
                                )
                                .lgPress(cornerRadius = 50.dp, enabled = !state.isFindingVideoClip) { vm.toggleVideoClipMode() }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (state.isFindingVideoClip) {
                                CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            } else {
                                Icon(Icons.Rounded.OndemandVideo, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = when {
                                    state.isFindingVideoClip -> str.findingVideo
                                    isPodcast -> str.t("מעבר לווידאו", "Switch to Video")
                                    else -> str.switchToVideo
                                },
                                color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (state.isAiDjActive && !isPodcast) {
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).background(lgAccent().copy(alpha = 0.2f))
                            .clickable { vm.switchAiDjVibe() }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Rounded.GraphicEq, null, tint = lgAccent(), modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.djVibeSwitch, color = lgAccent(), fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1)
                    }
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(lgCardBg())
                            .clickable { vm.setShowDjStudioSheet(true) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) { Icon(Icons.Rounded.Tune, "DJ Studio", tint = SpotifyWhite, modifier = Modifier.size(18.dp)) }
                }
            }

            Spacer(Modifier.height(18.dp))

            // Title + Thumbnail + Spotify Download Ring + Like Button
            val likeScale by animateFloatAsState(if (isLiked) 1.12f else 1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy), label = "like_btn")
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (isPodcast) {
                    ArtworkImage(track.artworkUrl, track.artist, Modifier.size(46.dp), trackId = track.id, targetSizePx = 144)
                    Spacer(Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        track.title,
                        color = SpotifyWhite,
                        fontSize = if (isPodcast) 18.sp else 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.SansSerif,
                        letterSpacing = (-0.4).sp,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee()
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = if (!isUnknownArtist) Modifier.clickable { vm.openArtistPage(track.artist, realArtistPhoto) } else Modifier
                    ) {
                        if (track.isExplicit) {
                            Box(
                                modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(3.dp))
                                    .background(SpotifyWhite.copy(alpha = 0.72f)).padding(horizontal = 4.dp, vertical = 1.dp)
                            ) { Text("E", color = Color.Black, fontSize = 9.sp, fontWeight = FontWeight.Black) }
                        }
                        Text(
                            text = track.artist,
                            color = SpotifyWhite.copy(alpha = 0.76f),
                            fontSize = if (isPodcast) 13.5.sp else 15.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!isPodcast && track.album.isNotBlank() && !track.album.equals(track.title, ignoreCase = true)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .clickable { vm.openAlbumForTrack(track) }
                        ) {
                            Icon(Icons.Rounded.Album, null, tint = SpotifyWhite.copy(alpha = 0.55f), modifier = Modifier.size(12.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = track.album,
                                color = SpotifyWhite.copy(alpha = 0.58f),
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (!isLocalTrack && npVis.showDownloadButton) {
                    SpotifyDownloadRingButton(
                        isOffline = isOffline,
                        isDownloading = isDownloading,
                        progressPct = dlPct,
                        onClick = { vm.downloadOffline(track) },
                        size = 24.dp,
                        idleTint = SpotifyWhite.copy(alpha = 0.85f)
                    )
                }
                IconButton(onClick = { vm.toggleLike(track) }, modifier = Modifier.graphicsLayer { scaleX = likeScale; scaleY = likeScale }) {
                    Icon(SonifySmartPrefsStore.likeIconVector(isLiked, smartUx.likeIconStyle), "Save", tint = if (isLiked) lgAccent() else SpotifyWhite, modifier = Modifier.size(28.dp))
                }
            }

            Spacer(Modifier.height(14.dp))

            // Seek Bar & Transport Controls
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                val duration = state.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)
                val progressFrac = if (isScrubbing) scrubFraction else (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                val shownPos = (progressFrac * duration).toLong()

                SpotifySeekBar(
                    progress = progressFrac,
                    onScrubChange = { frac ->
                        isScrubbing = true
                        scrubFraction = frac
                    },
                    onScrubFinished = { frac ->
                        scrubFraction = frac
                        isScrubbing = false
                        val targetMs = (frac * duration).toLong()
                        vm.seekTo(targetMs)
                    }
                )
                var showRemainingTime by remember { mutableStateOf(false) }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatTime(shownPos), color = SpotifyWhite.copy(alpha = 0.72f), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    val rightTimeText = if (showRemainingTime && duration > 0L) "-${formatTime((duration - shownPos).coerceAtLeast(0L))}" else formatTime(duration)
                    Text(
                        text = rightTimeText,
                        color = SpotifyWhite.copy(alpha = 0.72f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.clickable { showRemainingTime = !showRemainingTime }
                    )
                }

                Spacer(Modifier.height(12.dp))
                val playBtnSize = if (state.settings.carModeOptimized) 78.dp else 66.dp

                if (isPodcast) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Box(
                            modifier = Modifier.size(44.dp).clip(CircleShape).clickable { showSpeedSheet = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                formatPlaybackSpeed(state.settings.playbackSpeed),
                                color = if (kotlin.math.abs(state.settings.playbackSpeed - 1f) > 0.01f || audioLabPrefs.skipSilenceEnabled) lgAccent() else SpotifyWhite,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        PodcastSkip15Button(isForward = false, onClick = { vm.skipByDelta(-15_000L) })
                        if (lg.isActive) {
                            LiquidGlassPlayOrb(
                                icon = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pause",
                                size = playBtnSize,
                                iconSize = 38.dp,
                                isBusy = state.isBusyLoading,
                                onClick = { vm.togglePlayPause() }
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(playBtnSize)
                                    .clip(CircleShape)
                                    .background(SpotifyWhite)
                                    .lgPress(pressedScale = 0.90f) { vm.togglePlayPause() },
                                contentAlignment = Alignment.Center
                            ) {
                                if (state.isBusyLoading) CircularProgressIndicator(color = Color(0xFF0A0D14), strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                                else Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause", tint = Color(0xFF0A0D14), modifier = Modifier.size(38.dp))
                            }
                        }
                        PodcastSkip15Button(isForward = true, onClick = { vm.skipByDelta(15_000L) })
                        IconButton(onClick = { showSleepSheet = true }) {
                            Icon(
                                Icons.Rounded.Timer,
                                str.sleepTimer,
                                tint = if (state.sleepMinutesLeft != null || state.sleepEndOfTrack || sleepTracksLeft != null) lgAccent() else SpotifyWhite,
                                modifier = Modifier.size(25.dp)
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (lg.isActive) {
                                    Modifier
                                        .liquidGlassSurface(cornerRadius = 32.dp, tintStrength = 0.24f)
                                        .padding(horizontal = 10.dp, vertical = 10.dp)
                                } else Modifier
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(onClick = { vm.cycleShuffleMode() }) {
                                Icon(if (state.smartShuffleEnabled) Icons.Rounded.AutoAwesome else Icons.Rounded.Shuffle, str.shuffle, tint = if (state.shuffleEnabled) lgAccent() else SpotifyWhite.copy(alpha = 0.75f), modifier = Modifier.size(24.dp))
                            }
                            if (state.shuffleEnabled) Box(Modifier.size(4.dp).clip(CircleShape).background(lgAccent()))
                        }
                        Box(modifier = Modifier.size(46.dp).lgPress(cornerRadius = 50.dp) { vm.skipPrevious() }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.SkipPrevious, "Previous", tint = SpotifyWhite, modifier = Modifier.size(38.dp))
                        }
                        if (lg.isActive) {
                            LiquidGlassPlayOrb(
                                icon = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pause",
                                size = playBtnSize,
                                iconSize = 38.dp,
                                isBusy = state.isBusyLoading,
                                onClick = { vm.togglePlayPause() }
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(playBtnSize)
                                    .clip(CircleShape)
                                    .background(SpotifyWhite)
                                    .lgPress(pressedScale = 0.90f) { vm.togglePlayPause() },
                                contentAlignment = Alignment.Center
                            ) {
                                if (state.isBusyLoading) CircularProgressIndicator(color = Color(0xFF0A0D14), strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                                else Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause", tint = Color(0xFF0A0D14), modifier = Modifier.size(38.dp))
                            }
                        }
                        Box(modifier = Modifier.size(46.dp).lgPress(cornerRadius = 50.dp) { vm.skipNext() }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.SkipNext, "Next", tint = SpotifyWhite, modifier = Modifier.size(38.dp))
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(onClick = { vm.cycleRepeatMode() }) {
                                Icon(if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Repeat", tint = if (state.repeatMode != RepeatMode.OFF) lgAccent() else SpotifyWhite.copy(alpha = 0.75f), modifier = Modifier.size(24.dp))
                            }
                            if (state.repeatMode != RepeatMode.OFF) Box(Modifier.size(4.dp).clip(CircleShape).background(lgAccent()))
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Devices (with Live Adaptive Audio), QR, Share (Online Only) & Queue Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 50.dp, tintStrength = 0.26f).padding(horizontal = 8.dp, vertical = 4.dp)
                        else Modifier
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(if (hasExternalOutput || state.jamState.active) lgAccent().copy(alpha = 0.14f) else Color.White.copy(alpha = 0.08f))
                        .lgPress { vm.setShowDevicesSheet(true) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SpotifyConnectIcon(
                        isConnectedExternal = hasExternalOutput || state.jamState.active,
                        tint = if (hasExternalOutput || state.jamState.active) lgAccent() else SpotifyWhite.copy(alpha = 0.85f),
                        size = 20.dp
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = if (state.jamState.active) "Jam • ${state.jamState.code}" else adaptiveState.deviceName,
                        color = if (hasExternalOutput || state.jamState.active) lgAccent() else SpotifyWhite.copy(alpha = 0.88f),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 155.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 6.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isPodcast) {
                        IconButton(onClick = { vm.cycleShuffleMode() }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Rounded.Shuffle, str.shuffle, tint = if (state.shuffleEnabled) lgAccent() else SpotifyWhite.copy(alpha = 0.75f), modifier = Modifier.size(21.dp))
                        }
                    }
                    if (isLocalTrack) {
                        IconButton(onClick = { npLocalEditAction = LocalAudioEditAction.RENAME }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Rounded.Edit, str.t("שנה שם קובץ", "Rename File"), tint = lgAccent(), modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { npLocalEditAction = LocalAudioEditAction.DELETE }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Rounded.DeleteOutline, str.t("מחק קובץ", "Delete File"), tint = Color(0xFFFF8A80), modifier = Modifier.size(21.dp))
                        }
                    }
                    if (!isLocalTrack && npVis.showQrButton) {
                        IconButton(onClick = { vm.setShowCodeFor(track.title to SonifyShareLinks.trackUrl(track, state.positionMs)) }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Rounded.QrCode2, "Code", tint = SpotifyWhite.copy(alpha = 0.85f), modifier = Modifier.size(21.dp))
                        }
                    }
                    if (!isLocalTrack && npVis.showShareButton) {
                        IconButton(onClick = {
                            val shareLink = SonifyShareLinks.trackUrl(track, state.positionMs)
                            val shareText = "${track.title} - ${track.artist}\n$shareLink"
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"; putExtra(Intent.EXTRA_TEXT, shareText)
                            }, str.t("שתף", "Share")))
                        }, modifier = Modifier.size(40.dp)) { Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite.copy(alpha = 0.85f), modifier = Modifier.size(21.dp)) }
                    }
                    if (npVis.showAbLoopButton) {
                        IconButton(onClick = { showAbLoopSheet = true }, modifier = Modifier.size(40.dp)) {
                            Icon(
                                Icons.Rounded.RepeatOn,
                                str.t("לופ A-B", "A-B Loop"),
                                tint = if (isAbLoopActive) lgAccent() else SpotifyWhite.copy(alpha = 0.85f),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                    if (npVis.showAmbientButton) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            IconButton(onClick = { showAmbientSheet = true }, modifier = Modifier.size(40.dp)) {
                                Icon(
                                    Icons.Rounded.Spa,
                                    str.t("צלילי רקע", "Soundscapes"),
                                    tint = if (isAmbientActive) lgAccent() else SpotifyWhite.copy(alpha = 0.85f),
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                            if (ambientState.activeLayerCount >= 2) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 4.dp, end = 4.dp)
                                        .size(15.dp)
                                        .clip(CircleShape)
                                        .background(lgAccent()),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "${ambientState.activeLayerCount}",
                                        color = Color.Black,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                            }
                        }
                    }
                    if (!isPodcast && npVis.showKaraokeStudioButton) {
                        IconButton(onClick = { showKaraokeSheet = true }, modifier = Modifier.size(40.dp)) {
                            Icon(
                                Icons.Rounded.Mic,
                                str.t("קריוקי ומיקסר שירה", "Sing-Along & Karaoke"),
                                tint = if (isKaraokeActive) lgAccent() else SpotifyWhite.copy(alpha = 0.85f),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                    if (npVis.showSongNotesButton) {
                        IconButton(onClick = { showSongNotesSheet = true }, modifier = Modifier.size(40.dp)) {
                            Icon(
                                Icons.Rounded.Star,
                                str.t("דירוג והערות", "Rating & Notes"),
                                tint = if (hasSongRatingOrNote) Color(0xFFFFC107) else SpotifyWhite.copy(alpha = 0.85f),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                    if (npVis.showWorkoutCommuteDeckButton) {
                        IconButton(onClick = { showWorkoutCommuteDeck = true }, modifier = Modifier.size(40.dp)) {
                            Icon(
                                Icons.Rounded.DirectionsCar,
                                str.t("מצב נהיגה ואימון מהיר", "Workout & Drive Quick-Deck"),
                                tint = SpotifyWhite.copy(alpha = 0.85f),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                    if (npVis.showAutomixQuickButton) {
                        IconButton(onClick = { showAutomixSheet = true }, modifier = Modifier.size(40.dp)) {
                            Icon(
                                Icons.Rounded.Tune,
                                str.t("מעברים ו-Automix", "Automix Studio"),
                                tint = if (state.settings.crossfadeSeconds > 0 || state.settings.automixEnabled) lgAccent() else SpotifyWhite.copy(alpha = 0.85f),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                    if (npVis.showBookmarksButton) {
                        IconButton(onClick = { showBookmarksSheet = true }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Rounded.BookmarkAdd, str.t("סימניות רגעים", "Moment Bookmarks"), tint = SpotifyWhite.copy(alpha = 0.85f), modifier = Modifier.size(21.dp))
                        }
                    }
                    IconButton(onClick = { showQueueSheet = true }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.QueueMusic, str.queue, tint = SpotifyWhite.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
                    }
                }
            }

            val upNextTrack = remember(state.queue, state.currentIndex) {
                state.queue.getOrNull(state.currentIndex + 1)
            }
            if (upNextTrack != null) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp, tintStrength = 0.18f)
                            else Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.07f))
                        )
                        .clickable { showQueueSheet = true }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkImage(
                        upNextTrack.artworkUrl,
                        upNextTrack.title,
                        Modifier.size(34.dp),
                        trackId = upNextTrack.id,
                        targetSizePx = 110
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = str.t("הבא בתור", "UP NEXT"),
                            color = lgAccent(),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.6.sp
                        )
                        Text(
                            text = "${upNextTrack.title} • ${upNextTrack.artist}",
                            color = SpotifyWhite.copy(alpha = 0.90f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { vm.skipNext() },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Rounded.SkipNext, str.t("עבור להבא", "Play Next Now"), tint = SpotifyWhite.copy(alpha = 0.85f), modifier = Modifier.size(20.dp))
                    }
                }
            }
            if (isPodcast) {
                Spacer(Modifier.height(16.dp))

                // 1. Podcast Comments Card
                Card(
                    modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintStrength = 0.22f) else Modifier).clickable { showPodcastCommentsSheet = true },
                    shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(str.t("הערות", "Comments"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                            Text(
                                str.t("הצגת הכול (${epComments.size})", "Show all (${epComments.size})"),
                                color = lgAccent(), fontWeight = FontWeight.Bold, fontSize = 13.sp
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        val latestComment = epComments.firstOrNull()
                        if (latestComment != null) {
                            Row(verticalAlignment = Alignment.Top) {
                                Box(Modifier.size(34.dp).clip(CircleShape).background(lgCardBg()), contentAlignment = Alignment.Center) {
                                    Text(latestComment.author.firstOrNull()?.uppercase() ?: "O", color = lgAccent(), fontWeight = FontWeight.Black)
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(latestComment.author, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text(latestComment.timeAgo, color = SpotifySubtle, fontSize = 11.sp)
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Text(latestComment.text, color = SpotifyWhite.copy(alpha = 0.9f), fontSize = 13.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (latestComment.timestampSec != null) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            formatTime(latestComment.timestampSec * 1000L),
                                            color = lgAccent(), fontSize = 11.5.sp, fontWeight = FontWeight.Bold,
                                            modifier = Modifier.clickable { vm.seekTo(latestComment.timestampSec * 1000L) }
                                        )
                                    }
                                }
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.ChatBubbleOutline, null, tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(str.t("הוסף הערה או סימניית זמן לפרק הזה...", "Add a comment or timestamp note for this episode..."), color = SpotifySubtle, fontSize = 13.sp)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // 2. Podcast Episode Transcript Card (WCAG Contrast Engine + 1:1 Progress Sync)
                val playbackStarted = state.positionMs > 0L || (state.isPlaying && !state.isBusyLoading)
                val activeRowIdx = remember(lyricDisplayRows, state.positionMs) {
                    lyricDisplayRows.indexOfLast { it.timeMs <= state.positionMs }.coerceAtLeast(0)
                }
                val inlinePodState = rememberLazyListState()
                val density = LocalDensity.current
                val podOffsetPx = remember(density) { with(density) { 42.dp.roundToPx() } }

                var hasSnappedPod by remember(lyricsRevisionKey, state.isLoadingLyrics) { mutableStateOf(false) }
                LaunchedEffect(activeRowIdx, lyricsRevisionKey, state.isLoadingLyrics, playbackStarted) {
                    if (!state.isLoadingLyrics && lyricDisplayRows.isNotEmpty() && activeRowIdx in lyricDisplayRows.indices) {
                        val needSnap = !hasSnappedPod
                        if (playbackStarted || needSnap) {
                            runCatching {
                                syncLyricsListToCurrentLine(
                                    listState = inlinePodState,
                                    targetIndex = if (playbackStarted) activeRowIdx else 0,
                                    topOffsetPx = podOffsetPx,
                                    forceInstantSnap = needSnap
                                )
                                hasSnappedPod = true
                            }
                        }
                    }
                }

                Card(modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp)) else Modifier), shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp), colors = CardDefaults.cardColors(containerColor = contrastPalette.cardBackground.copy(alpha = if (lg.isActive) 0.88f else 1f))) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(str.t("תמלול הפרק", "Episode Transcript"), color = contrastPalette.headerText, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (lyricDisplayRows.isNotEmpty()) {
                                    Box(
                                        modifier = Modifier.size(32.dp).clip(CircleShape).background(contrastPalette.pillBackground)
                                            .clickable {
                                                val snippet = lyricDisplayRows.filterIsInstance<LyricDisplayRow.TextLine>()
                                                    .take(8).joinToString("\n") { "${formatTime(it.timeMs)} ${it.line.text}" }
                                                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "${track.title}\n\n$snippet")
                                                }, "Transcript"))
                                            },
                                        contentAlignment = Alignment.Center
                                    ) { Icon(Icons.Rounded.Share, "Share Transcript", tint = contrastPalette.pillText, modifier = Modifier.size(16.dp)) }
                                    Box(
                                        modifier = Modifier.size(32.dp).clip(CircleShape).background(contrastPalette.pillBackground)
                                            .clickable { showFullLyrics = true },
                                        contentAlignment = Alignment.Center
                                    ) { Icon(Icons.Rounded.OpenInFull, str.fullScreen, tint = contrastPalette.pillText, modifier = Modifier.size(16.dp)) }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        if (state.isLoadingLyrics) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 14.dp)) {
                                SpotifyMelodyDots(isPlaying = true, tint = contrastPalette.activeLine, dotSize = 9.dp)
                                Spacer(Modifier.width(10.dp))
                                Text(str.t("טוען תמלול מסונכרן לפרק...", "Loading synced episode transcript..."), color = contrastPalette.pastLine, fontSize = 13.5.sp)
                            }
                        } else if (lyricDisplayRows.isEmpty()) {
                            Text(str.t("אין תמלול אוטומטי זמין לפרק זה.", "No transcript available for this episode."), color = contrastPalette.pastLine, fontSize = 13.5.sp)
                        } else {
                            Box(modifier = Modifier.fillMaxWidth().height(235.dp)) {
                                LazyColumn(
                                    state = inlinePodState,
                                    userScrollEnabled = false,
                                    contentPadding = PaddingValues(top = 6.dp, bottom = 100.dp),
                                    modifier = Modifier.fillMaxSize().fadingVerticalEdges(topFade = 8.dp, bottomFade = 36.dp)
                                ) {
                                    itemsIndexed(lyricDisplayRows, key = { _, r -> "pt_${r.keyId}" }) { idx, row ->
                                        if (row is LyricDisplayRow.TextLine) {
                                            SpotifyAnimatedLyricLine(
                                                line = row.line,
                                                isCurrent = playbackStarted && idx == activeRowIdx && state.positionMs >= row.timeMs,
                                                isPast = playbackStarted && idx < activeRowIdx,
                                                showTranslation = state.showTranslatedLyrics,
                                                fontScale = state.lyricsFontScale,
                                                baseFontSp = 16.5f,
                                                activeFontSp = 18f,
                                                translationFontSp = 12.5f,
                                                palette = contrastPalette,
                                                isPodcastTranscript = true
                                            ) { vm.seekTo(row.timeMs) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // 3. About the Podcast Card (Tap bio to expand full text, tap header to open show page)
                Card(
                    modifier = Modifier.fillMaxWidth().animateContentSize().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintStrength = 0.22f) else Modifier),
                    shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(str.t("מידע כללי על הפודקאסט", "About the podcast"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { vm.openArtistPage(track.artist, realArtistPhoto) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(realArtistPhoto, track.artist, Modifier.size(56.dp), trackId = track.id, targetSizePx = 160)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(track.artist, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                extras?.artistSubscribers?.takeIf { it.isNotBlank() }?.let { subs ->
                                    Text(subs, color = SpotifySubtle, fontSize = 12.sp)
                                }
                            }
                            OutlinedButton(
                                onClick = { vm.toggleFollowArtist(track.artist) },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, if (isFollowedArtist) lgAccent() else SpotifyWhite.copy(alpha = 0.55f)),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text(if (isFollowedArtist) str.following else str.t("מעקב", "Follow"), color = if (isFollowedArtist) lgAccent() else SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        val showBio = extras?.artistBio?.takeIf { it.isNotBlank() }
                        if (!showBio.isNullOrBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Column(
                                modifier = Modifier.fillMaxWidth().clickable { expandPodcastBio = !expandPodcastBio }
                            ) {
                                Text(
                                    text = showBio,
                                    color = SpotifySubtle,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    maxLines = if (expandPodcastBio) Int.MAX_VALUE else 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (showBio.length > 90) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = if (expandPodcastBio) str.t("הצג פחות", "Show less") else str.t("קרא עוד...", "Read more..."),
                                        color = lgAccent(),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // 4. About the Episode Card (Tap anywhere on card to expand full title & full description)
                Card(
                    modifier = Modifier.fillMaxWidth().animateContentSize().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintStrength = 0.22f) else Modifier).clickable { expandEpisodeDesc = !expandEpisodeDesc },
                    shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(str.t("מידע כללי על הפרק", "About the episode"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                        Spacer(Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = track.title,
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.5.sp,
                                    maxLines = if (expandEpisodeDesc) Int.MAX_VALUE else 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val metaLine = buildList {
                                    extras?.episodePublishDate?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    if (track.durationMs > 0) add(formatTime(track.durationMs))
                                }.joinToString(" • ")
                                if (metaLine.isNotBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    Text(metaLine, color = SpotifySubtle, fontSize = 12.sp)
                                }
                            }
                            IconButton(onClick = { vm.toggleLike(track) }) {
                                Icon(SonifySmartPrefsStore.likeIconVector(isLiked, smartUx.likeIconStyle), "Save", tint = if (isLiked) lgAccent() else SpotifyWhite, modifier = Modifier.size(26.dp))
                            }
                        }
                        val epDesc = extras?.episodeDescription?.takeIf { it.isNotBlank() }
                        if (!epDesc.isNullOrBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = epDesc,
                                color = SpotifySubtle,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                maxLines = if (expandEpisodeDesc) Int.MAX_VALUE else 4,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (epDesc.length > 110 || track.title.length > 55) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = if (expandEpisodeDesc) str.t("הצג פחות", "Show less") else str.t("הצג עוד", "See more"),
                                    color = lgAccent(),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // 5. Explore Related Episodes
                val podRelatedEpisodes = extras?.artistEpisodes.orEmpty()
                if (podRelatedEpisodes.isNotEmpty() && !state.settings.offlineMode) {
                    Spacer(Modifier.height(14.dp))
                    Card(modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintStrength = 0.22f) else Modifier), shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp), colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(str.t("עיון בפרקים שקשורים לנושא", "Explore related episodes"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                            Spacer(Modifier.height(12.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(podRelatedEpisodes, key = { "relp_${it.id}" }) { ep ->
                                    ExploreMiniCard(
                                        title = ep.title,
                                        artworkUrl = ep.artworkUrl,
                                        onClick = { vm.playTrack(ep, podRelatedEpisodes) },
                                        modifier = Modifier.width(134.dp).height(176.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // 1. Synced Lyrics Card with WCAG Contrast Engine + Share Quote Card PNG + 1:1 Progress Sync
                val showLyricsCard = npVis.showLyricsCard && !state.isVideoMode && (!isLocalTrack || state.isLoadingLyrics || lyricDisplayRows.isNotEmpty())
                if (showLyricsCard) {
                    Spacer(Modifier.height(18.dp))
                    val playbackStarted = state.positionMs > 0L || (state.isPlaying && !state.isBusyLoading)
                    val isBluetoothOutput = adaptiveState.detectedType.name.contains("BLUETOOTH", ignoreCase = true)
                    val userLyricsOffsetMs = powerPrefs.trackLyricsOffsets[track.id] ?: powerPrefs.defaultLyricsOffsetMs
                    val syncPosMs = (state.positionMs + userLyricsOffsetMs + if (isBluetoothOutput) -120L else 50L).coerceAtLeast(0L)
                    val activeRowIdx = remember(lyricDisplayRows, syncPosMs) {
                        lyricDisplayRows.indexOfLast { it.timeMs <= syncPosMs }.coerceAtLeast(0)
                    }
                    val inlineLyricsState = rememberLazyListState()
                    val density = LocalDensity.current
                    val inlineTopOffsetPx = remember(density) { with(density) { 46.dp.roundToPx() } }

                    var hasSnappedInline by remember(lyricsRevisionKey, state.isLoadingLyrics) { mutableStateOf(false) }
                    LaunchedEffect(activeRowIdx, lyricsRevisionKey, state.isLoadingLyrics, playbackStarted, powerPrefs.autoSnapMidSongLyrics) {
                        if (!state.isLoadingLyrics && lyricDisplayRows.isNotEmpty() && activeRowIdx in lyricDisplayRows.indices) {
                            val needSnap = !hasSnappedInline && powerPrefs.autoSnapMidSongLyrics
                            if (playbackStarted || needSnap) {
                                runCatching {
                                    syncLyricsListToCurrentLine(
                                        listState = inlineLyricsState,
                                        targetIndex = if (playbackStarted) activeRowIdx else 0,
                                        topOffsetPx = inlineTopOffsetPx,
                                        forceInstantSnap = needSnap
                                    )
                                    hasSnappedInline = true
                                }
                            }
                        }
                    }

                    Card(modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp)) else Modifier), shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp), colors = CardDefaults.cardColors(containerColor = contrastPalette.cardBackground.copy(alpha = if (lg.isActive) 0.88f else 1f))) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = str.syncedLyrics,
                                        color = contrastPalette.headerText,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 15.5.sp,
                                        fontFamily = FontFamily.SansSerif,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (activeLyricsProvider != null && state.lyrics.isNotEmpty() && !state.isLoadingLyrics) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.padding(top = 1.dp)
                                        ) {
                                            Text(
                                                text = activeLyricsProvider.displayName,
                                                color = contrastPalette.headerText.copy(alpha = 0.72f),
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                            if (!state.settings.offlineMode && lyricsProvidersCfg.orderedEnabled().size > 1) {
                                                Text(
                                                    text = str.t("• ספק אחר", "• Switch"),
                                                    color = contrastPalette.activeLine,
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    modifier = Modifier.clickable { vm.tryNextLyricsProvider() }
                                                )
                                            }
                                        }
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(if (powerPrefs.showLyricsOffsetButton) 5.dp else 6.dp)
                                ) {
                                    if (state.lyrics.isNotEmpty()) {
                                        Box(
                                            modifier = Modifier.clip(RoundedCornerShape(50))
                                                .background(if (state.showTranslatedLyrics) contrastPalette.activeLine else contrastPalette.pillBackground)
                                                .clickable { vm.toggleTranslateLyrics() }
                                                .padding(horizontal = if (powerPrefs.showLyricsOffsetButton) 8.dp else 10.dp, vertical = 5.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                if (state.isTranslatingLyrics) {
                                                    CircularProgressIndicator(color = lgAccent(), strokeWidth = 1.8.dp, modifier = Modifier.size(12.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                } else {
                                                    Icon(Icons.Rounded.Translate, null, tint = if (state.showTranslatedLyrics) contrastPalette.cardBackground else contrastPalette.pillText, modifier = Modifier.size(13.dp))
                                                    Spacer(Modifier.width(3.dp))
                                                }
                                                Text(
                                                    text = when {
                                                        state.isTranslatingLyrics -> str.translating
                                                        state.showTranslatedLyrics -> str.showOriginal
                                                        else -> str.translateLyrics
                                                    },
                                                    color = if (state.showTranslatedLyrics) contrastPalette.cardBackground else contrastPalette.pillText,
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                        val btnSz = if (powerPrefs.showLyricsOffsetButton) 28.dp else 30.dp
                                        if (powerPrefs.showLyricsOffsetButton) {
                                            Box(
                                                modifier = Modifier.size(btnSz).clip(CircleShape)
                                                    .background(if (showInlineOffsetBar || userLyricsOffsetMs != 0L) lgAccent().copy(alpha = 0.28f) else contrastPalette.pillBackground)
                                                    .clickable { showInlineOffsetBar = !showInlineOffsetBar },
                                                contentAlignment = Alignment.Center
                                            ) { Icon(Icons.Rounded.Timer, "Sync Offset", tint = contrastPalette.pillText, modifier = Modifier.size(14.dp)) }
                                        }
                                        Box(
                                            modifier = Modifier.size(btnSz).clip(CircleShape).background(contrastPalette.pillBackground)
                                                .clickable { showLyricsCardShare = true },
                                            contentAlignment = Alignment.Center
                                        ) { Icon(Icons.Rounded.Share, "Share Card", tint = contrastPalette.pillText, modifier = Modifier.size(14.dp)) }
                                        Box(
                                            modifier = Modifier.size(btnSz).clip(CircleShape).background(contrastPalette.pillBackground)
                                                .clickable { showFullLyrics = true },
                                            contentAlignment = Alignment.Center
                                        ) { Icon(Icons.Rounded.OpenInFull, str.fullScreen, tint = contrastPalette.pillText, modifier = Modifier.size(14.dp)) }
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            if (powerPrefs.showLyricsOffsetButton && showInlineOffsetBar && state.lyrics.isNotEmpty()) {
                                LyricsQuickOffsetBar(trackId = track.id, palette = contrastPalette, isEn = str.isEn)
                                Spacer(Modifier.height(8.dp))
                            }

                            state.lyricsTranslateError?.let { err ->
                                LyricsTranslateErrorBanner(
                                    errorMsg = err,
                                    str = str,
                                    onOpenSettings = { vm.openAiApiSettings() },
                                    onDismiss = { vm.clearLyricsTranslateError() }
                                )
                            }

                            if (state.isLoadingLyrics) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 16.dp)) {
                                    SpotifyMelodyDots(isPlaying = true, tint = contrastPalette.activeLine, dotSize = 9.dp)
                                    Spacer(Modifier.width(12.dp))
                                    val topProvidersTxt = remember(lyricsProvidersCfg) {
                                        lyricsProvidersCfg.orderedEnabled().take(3).joinToString(", ") { it.displayName }
                                    }
                                    Text(
                                        str.t("מחפש מילים ($topProvidersTxt...)", "Searching lyrics ($topProvidersTxt...)"),
                                        color = contrastPalette.pastLine,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            } else if (lyricDisplayRows.isEmpty()) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        if (state.settings.offlineMode) str.t("אין מילים שמורות באופליין לשיר זה.", "No cached offline lyrics for this track.")
                                        else str.t("לא נמצאו מילים אוטומטית.", "Lyrics not found automatically."),
                                        color = contrastPalette.pastLine, fontSize = 14.sp, fontWeight = FontWeight.Medium
                                    )
                                    if (!state.settings.offlineMode) {
                                        TextButton(onClick = { showFullLyrics = true }) { Text(str.t("חיפוש ידני", "Manual Search"), color = contrastPalette.headerText, fontWeight = FontWeight.Bold) }
                                    }
                                }
                            } else {
                                Box(modifier = Modifier.fillMaxWidth().height(242.dp)) {
                                    LazyColumn(
                                        state = inlineLyricsState,
                                        userScrollEnabled = false,
                                        contentPadding = PaddingValues(top = 10.dp, bottom = 115.dp),
                                        modifier = Modifier.fillMaxSize().fadingVerticalEdges(topFade = 20.dp, bottomFade = 36.dp)
                                    ) {
                                        itemsIndexed(lyricDisplayRows, key = { _, row -> "in_${row.keyId}" }) { idx, row ->
                                            val isCurrent = playbackStarted && idx == activeRowIdx && syncPosMs >= row.timeMs
                                            val isPast = playbackStarted && idx < activeRowIdx
                                            when (row) {
                                                is LyricDisplayRow.MelodyRow -> SpotifyMelodyRowItem(isCurrent, isPast, state.isPlaying, false, contrastPalette) { vm.seekTo(row.timeMs) }
                                                is LyricDisplayRow.TextLine -> {
                                                    val inlineClip = LocalClipboardManager.current
                                                    val inlineHaptic = LocalHapticFeedback.current
                                                    SpotifyAnimatedLyricLine(
                                                        line = row.line,
                                                        isCurrent = isCurrent,
                                                        isPast = isPast,
                                                        showTranslation = state.showTranslatedLyrics,
                                                        fontScale = state.lyricsFontScale,
                                                        baseFontSp = 18.5f,
                                                        activeFontSp = 20.5f,
                                                        translationFontSp = 12.5f,
                                                        palette = contrastPalette,
                                                        onLongClick = {
                                                            inlineHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            val txt = if (state.showTranslatedLyrics && !row.line.translatedText.isNullOrBlank()) {
                                                                "${row.line.text}\n${row.line.translatedText}"
                                                            } else row.line.text
                                                            inlineClip.setText(AnnotatedString(txt))
                                                            vm.notifyStatus(str.t("השורה הועתקה ללוח", "Lyric line copied"))
                                                        }
                                                    ) { vm.seekTo(row.timeMs) }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                // 2. Explore Artist & Vertical Song Samples Feed
                if (npVis.showExploreArtistCard && !state.settings.offlineMode && !isLocalTrack && !isUnknownArtist) {
                    Card(
                        modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintStrength = 0.22f) else Modifier),
                        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
                        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = str.t("מידע נוסף על ${track.artist}", "Explore ${track.artist}"),
                                color = SpotifyWhite,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.sp
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ExploreMiniCard(
                                    title = str.t("שירים של ${track.artist}", "Songs by ${track.artist}"),
                                    artworkUrl = extras?.artistTopTrack?.artworkUrl?.takeIf { it.isNotBlank() } ?: realArtistPhoto,
                                    onClick = { vm.openSamplesFeed("ARTIST_SONGS", track) },
                                    modifier = Modifier.weight(1f)
                                )
                                ExploreMiniCard(
                                    title = str.t("דומה ל-${track.artist}", "Similar to ${track.artist}"),
                                    artworkUrl = extras?.similarArtistTrack?.artworkUrl?.takeIf { it.isNotBlank() } ?: track.artworkUrl,
                                    onClick = { vm.openSamplesFeed("SIMILAR_ARTIST", track) },
                                    modifier = Modifier.weight(1f)
                                )
                                ExploreMiniCard(
                                    title = str.t("דומה ל-${track.title}", "Similar to ${track.title}"),
                                    artworkUrl = extras?.similarSongTrack?.artworkUrl?.takeIf { it.isNotBlank() } ?: track.artworkUrl,
                                    onClick = { vm.openSamplesFeed("SIMILAR_SONG", track) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }

                // 3. About the Artist Card(s) — Shows 2 cards when a song has 2 performing artists (Hidden for local/unknown)
                if (npVis.showAboutArtistCard && !isLocalTrack && !isUnknownArtist) {
                    val primaryFollowed = state.followedArtists.contains(primaryArtistName) || isFollowedArtist
                    val primaryPlays = state.stats.artistPlayCounts[primaryArtistName]
                        ?: state.stats.artistPlayCounts[track.artist]
                        ?: 1
                    AboutArtistInfoCard(
                        artistName = primaryArtistName,
                        photoUrl = realArtistPhoto,
                        subscribers = extras?.artistSubscribers,
                        bio = extras?.artistBio,
                        playsCount = primaryPlays,
                        isFollowed = primaryFollowed,
                        isOfflineMode = state.settings.offlineMode,
                        str = str,
                        onOpenArtistPage = { vm.openArtistPage(primaryArtistName, realArtistPhoto) },
                        onToggleFollow = { vm.toggleFollowArtist(primaryArtistName) },
                        onStartRadio = { vm.startSongOrArtistRadio(track) }
                    )

                    if (!secondArtistName.isNullOrBlank()) {
                        Spacer(Modifier.height(14.dp))
                        val secDetails = secondArtistDetails?.takeIf { it.artistName.equals(secondArtistName, ignoreCase = true) }
                        val secPhoto = secDetails?.photoUrl?.takeIf { it.isNotBlank() }
                            ?: vm.getArtistPortraitFromState(secondArtistName, state).takeIf { it.isNotBlank() }
                            ?: track.artworkUrl
                        val secFollowed = state.followedArtists.contains(secondArtistName)
                        val secPlays = state.stats.artistPlayCounts[secondArtistName] ?: 1
                        AboutArtistInfoCard(
                            artistName = secondArtistName,
                            photoUrl = secPhoto,
                            subscribers = secDetails?.subscribers,
                            bio = secDetails?.bio,
                            playsCount = secPlays,
                            isFollowed = secFollowed,
                            isOfflineMode = state.settings.offlineMode,
                            str = str,
                            onOpenArtistPage = {
                                val bId = secDetails?.browseId.orEmpty()
                                if (bId.isNotBlank()) vm.openArtistPage(secondArtistName, secPhoto, bId)
                                else vm.openArtistPage(secondArtistName, secPhoto)
                            },
                            onToggleFollow = { vm.toggleFollowArtist(secondArtistName) },
                            onStartRadio = { vm.startSongOrArtistRadio(track.copy(artist = secondArtistName)) }
                        )
                    }
                }

                // 4. Live Events Visual Card (Strictly Main Artist ONLY)
                if (npVis.showLiveEventsCard && !state.settings.offlineMode && !isLocalTrack && !isUnknownArtist) {
                    Spacer(Modifier.height(14.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth().lgPress {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode("$primaryArtistName concerts tour tickets")}"))) }
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = lgSurfaceBg())
                    ) {
                        Box(modifier = Modifier.fillMaxWidth().height(200.dp)) {
                            ArtworkImage(realArtistPhoto, primaryArtistName, Modifier.fillMaxSize(), targetSizePx = 420)
                            Box(
                                modifier = Modifier.fillMaxSize().background(
                                    Brush.verticalGradient(
                                        0f to Color.Black.copy(alpha = 0.55f),
                                        0.45f to Color.Black.copy(alpha = 0.18f),
                                        1f to Color.Black.copy(alpha = 0.90f)
                                    )
                                )
                            )
                            Text(
                                text = str.t("אירועים חיים", "Live events"),
                                color = SpotifyWhite,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                modifier = Modifier.align(Alignment.TopStart).padding(16.dp)
                            )
                            Row(
                                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text(primaryArtistName, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(str.t("הופעות וכרטיסים קרובים", "Upcoming concerts & tour dates"), color = SpotifyWhite.copy(alpha = 0.78f), fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode("$primaryArtistName concerts tour tickets")}"))) }
                                    },
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, SpotifyWhite.copy(alpha = 0.8f)),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Text(str.t("איתור כרטיסים", "Find tickets"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // 5. Credits & Live Adaptive Audio Profile Card
                if (npVis.showCreditsCard) {
                Spacer(Modifier.height(14.dp))
                Card(modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintStrength = 0.22f) else Modifier), shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp), colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(str.t("קרדיטים", "Credits"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                            Text(
                                text = str.t("הצגת כל האפשרויות", "Show all"),
                                color = lgAccent(),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { showAllCreditsSheet = true }
                            )
                        }
                        creditsList.take(3).forEach { entry ->
                            val isPerformer = entry.isMainArtist || isPerformingArtistCreditRole(entry.roles)
                            val entryPhoto = if (entry.name.equals(primaryArtistName, ignoreCase = true)) {
                                realArtistPhoto
                            } else {
                                secondArtistDetails?.takeIf { it.artistName.equals(entry.name, ignoreCase = true) }?.photoUrl
                                    ?.takeIf { it.isNotBlank() }
                                    ?: vm.getArtistPortraitFromState(entry.name, state).takeIf { it.isNotBlank() }
                                    ?: track.artworkUrl
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .then(if (isPerformer && !isUnknownArtist && !isLocalTrack) Modifier.clickable { vm.openArtistPage(entry.name, entryPhoto) } else Modifier),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text(entry.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(entry.roles, color = SpotifySubtle, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (isPerformer && !isUnknownArtist && !isLocalTrack) {
                                    val followedThis = state.followedArtists.contains(entry.name)
                                    OutlinedButton(
                                        onClick = { vm.toggleFollowArtist(entry.name) },
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, if (followedThis) lgAccent() else SpotifyWhite.copy(alpha = 0.55f)),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                        modifier = Modifier.height(32.dp)
                                    ) {
                                        Text(if (followedThis) str.following else str.t("מעקב", "Follow"), color = if (followedThis) lgAccent() else SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = lgCardBg())
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            val sizeInfo = if (isOffline) " • ${String.format("%.1f", vm.repo.getOfflineFileSizeMb(track.id))} MB" else ""
                            Text("${str.t("מנוע שמע", "Audio")}: $qualityLabel$sizeInfo", color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(formatPlaybackSpeed(state.settings.playbackSpeed), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(lgCardBg())
                                .clickable { vm.setShowDevicesSheet(true) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Headphones, null, tint = lgAccent(), modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = adaptiveState.badge(str.isEn),
                                    color = SpotifyWhite,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(str.t("כוונן", "Tune"), color = lgAccent(), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }

                }

                // 6. More About Artist (Related Interviews & Podcast Episodes)
                val artistRelatedEpisodes = extras?.artistEpisodes.orEmpty()
                if (npVis.showMoreAboutArtistCard && artistRelatedEpisodes.isNotEmpty() && !state.settings.offlineMode && !isLocalTrack && !isUnknownArtist) {
                    Spacer(Modifier.height(14.dp))
                    Card(modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintStrength = 0.22f) else Modifier), shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp), colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(str.t("עוד מידע על ${track.artist}", "More about ${track.artist}"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                            artistRelatedEpisodes.forEach { ep ->
                                val epLiked = state.likedTracks.any { it.id == ep.id }
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                        .clickable { vm.playTrack(ep, artistRelatedEpisodes) }.padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ArtworkImage(ep.artworkUrl, ep.title, Modifier.size(54.dp), trackId = ep.id, targetSizePx = 160)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(ep.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${str.t("פרק", "Episode")} • ${ep.artist}", color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    IconButton(onClick = { vm.toggleLike(ep) }, modifier = Modifier.size(34.dp)) {
                                        Icon(
                                            if (epLiked) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                                            "Save Episode",
                                            tint = if (epLiked) lgAccent() else SpotifySubtle,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(42.dp))
            }
            if (usabilityPrefs.nightLyricsDimAlpha > 0.01f && !isInFullscreenNow) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Color.Black.copy(alpha = usabilityPrefs.nightLyricsDimAlpha))
                )
            }
        }

        // LAYER 2: Fullscreen Solid Black Backdrop (blocks clicks to portrait UI beneath)
        if (isInFullscreenNow) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            )
        }

        // LAYER 3: SINGLE PERSISTENT VIDEO HOST (NEVER DETACHED when toggling Fullscreen <-> Portrait!)
        // Forced to LayoutDirection.Ltr so Box Alignment.TopStart is ALWAYS absolute (0,0) top-left —
        // eliminating the RTL horizontal shift / left black strip completely!
        val appLayoutDir = LocalLayoutDirection.current
        if (isActiveVideoClip) {
            val clipHostMod = if (isInFullscreenNow) {
                Modifier.fillMaxSize()
            } else {
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().clipToBounds()
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                modifier = clipHostMod.onGloballyPositioned { coords ->
                    videoLayerPosInWindow = coords.positionInWindow()
                }
            ) {
                val relX = (inlineFramePosInWindow.x - videoLayerPosInWindow.x).roundToInt()
                val relY = (inlineFramePosInWindow.y - videoLayerPosInWindow.y).roundToInt()
                val hasInlineBounds = inlineFrameW > 0 && inlineFrameH > 0

                val videoBoxMod = if (isInFullscreenNow) {
                    Modifier.fillMaxSize().background(Color.Black)
                } else if (hasInlineBounds) {
                    with(uiDensity) {
                        Modifier
                            .absoluteOffset { IntOffset(relX, relY) }
                            .size(inlineFrameW.toDp(), inlineFrameH.toDp())
                            .clip(RoundedCornerShape(12.dp))
                            .clipToBounds()
                            .background(Color.Black)
                    }
                } else {
                    Modifier.size(1.dp).alpha(0.01f)
                }

                Box(modifier = videoBoxMod, contentAlignment = Alignment.Center) {
                    if (state.isUsingWebEngine) {
                        val safeFullRatio = state.videoAspectRatio.coerceIn(0.56f, 2.40f)
                        CleanYouTubeWebVideoSurface(
                            track = track,
                            isPlaying = state.isPlaying,
                            isBusy = state.isBusyLoading || state.isFindingVideoClip,
                            isFullscreen = isInFullscreenNow,
                            onAttachWebView = { vm.audioEngine.attachWebView(it) },
                            onTogglePlayPause = { vm.togglePlayPause() },
                            modifier = if (isInFullscreenNow) Modifier.aspectRatio(safeFullRatio) else Modifier.fillMaxSize()
                        )
                    } else {
                        val zoomFill = if (isInFullscreenNow) fullscreenResizeZoom else true
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            AndroidView(
                                factory = { ctx ->
                                    TextureView(ctx).apply {
                                        isOpaque = true
                                        PersistentClipSurfaceKeeper.bindToTextureView(
                                            tv = this,
                                            player = vm.audioEngine.player,
                                            videoAspectRatio = state.videoAspectRatio,
                                            zoomToFill = zoomFill
                                        )
                                    }
                                },
                                update = { tv ->
                                    PersistentClipSurfaceKeeper.bindToTextureView(
                                        tv = tv,
                                        player = vm.audioEngine.player,
                                        videoAspectRatio = state.videoAspectRatio,
                                        zoomToFill = zoomFill
                                    )
                                },
                                modifier = Modifier.fillMaxSize().clipToBounds()
                            )
                        }
                        if (state.isFindingVideoClip || (state.isBusyLoading && !state.isPlaying)) {
                            Box(
                                modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (isInFullscreenNow) 0.45f else 0.72f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!isInFullscreenNow) {
                                    ArtworkImage(track.artworkUrl, track.title, Modifier.fillMaxSize(), trackId = track.id, targetSizePx = 360)
                                    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                                }
                                CircularProgressIndicator(color = lgAccent(), strokeWidth = 3.dp)
                            }
                        }
                    }

                    // Portrait inline controls overlaid cleanly on the video frame (restoring Hebrew/English direction!)
                    if (!isInFullscreenNow && hasInlineBounds) {
                        CompositionLocalProvider(LocalLayoutDirection provides appLayoutDir) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                if (canSwitchVideo) {
                                    Row(
                                        modifier = Modifier.align(Alignment.BottomStart).padding(12.dp)
                                            .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.82f))
                                            .lgPress(enabled = !state.isFindingVideoClip) { vm.toggleVideoClipMode() }
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (state.isFindingVideoClip) {
                                            CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                        } else {
                                            Icon(Icons.Rounded.Headphones, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (state.isFindingVideoClip) str.findingVideo else str.switchToAudio,
                                            color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                if (powerPrefs.showLiveClipBadge) {
                                    LiveClipStreamBadge(
                                        isUsingWebEngine = state.isUsingWebEngine,
                                        codecLabel = state.resolvedStreams?.codecLabel.orEmpty(),
                                        onClick = { showClipQualitySheet = true },
                                        modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { showFsControls = true; fsControlsTick++; isFullscreenVideo = true },
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.78f))
                                ) { Icon(Icons.Rounded.Fullscreen, str.fullScreen, tint = SpotifyWhite, modifier = Modifier.size(20.dp)) }
                            }
                        }
                    }
                }
            }
            }
        }

        // LAYER 4: Fullscreen Normative Video Player HUD (Tap to show/hide, Double-Tap ±10s, Working SeekBar, ±10s & ±15s!)
        if (isInFullscreenNow) {
            val fsDuration = state.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)
            val fsProgressFrac = if (isScrubbing) scrubFraction else (state.positionMs.toFloat() / fsDuration.toFloat()).coerceIn(0f, 1f)
            val fsShownPos = (fsProgressFrac * fsDuration).toLong()

            fun triggerFsSkip(deltaMs: Long) {
                vm.skipByDelta(deltaMs)
                val sec = (deltaMs / 1000L).toInt()
                fsSkipFeedback = if (sec > 0) "+${sec}s" else "${sec}s"
                fsControlsTick++
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                showFsControls = !showFsControls
                                fsControlsTick++
                            },
                            onDoubleTap = { offset ->
                                if (offset.x < size.width / 2f) triggerFsSkip(-10_000L)
                                else triggerFsSkip(10_000L)
                            }
                        )
                    }
            ) {
                // Double-tap / skip feedback badge
                AnimatedVisibility(
                    visible = fsSkipFeedback != null,
                    enter = fadeIn(tween(110)),
                    exit = fadeOut(tween(220)),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.78f))
                            .padding(horizontal = 22.dp, vertical = 12.dp)
                    ) {
                        Text(fsSkipFeedback.orEmpty(), color = lgAccent(), fontWeight = FontWeight.Black, fontSize = 24.sp)
                    }
                }

                AnimatedVisibility(
                    visible = showFsControls,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(220)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.78f),
                                    0.35f to Color.Black.copy(alpha = 0.16f),
                                    0.65f to Color.Black.copy(alpha = 0.16f),
                                    1f to Color.Black.copy(alpha = 0.88f)
                                )
                            )
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        // Top Bar: Title, Switch to Audio, Fit/Zoom, Exit Fullscreen
                        Row(
                            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    track.title,
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.5.sp,
                                    maxLines = 1,
                                    modifier = Modifier.basicMarquee()
                                )
                                Text(
                                    track.artist,
                                    color = SpotifyWhite.copy(alpha = 0.78f),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.Black.copy(alpha = 0.65f))
                                        .clickable {
                                            isFullscreenVideo = false
                                            vm.toggleVideoClipMode()
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Headphones, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(str.switchToAudio, color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }

                                if (powerPrefs.showLiveClipBadge) {
                                    LiveClipStreamBadge(
                                        isUsingWebEngine = state.isUsingWebEngine,
                                        codecLabel = state.resolvedStreams?.codecLabel.orEmpty(),
                                        onClick = { showClipQualitySheet = true; fsControlsTick++ }
                                    )
                                }

                                if (!state.isUsingWebEngine) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(Color.Black.copy(alpha = 0.65f))
                                            .clickable {
                                                fullscreenResizeZoom = !fullscreenResizeZoom
                                                fsControlsTick++
                                            }
                                            .padding(horizontal = 11.dp, vertical = 7.dp)
                                    ) {
                                        Text(
                                            if (fullscreenResizeZoom) str.t("מלא מסך", "Zoom") else str.t("התאם", "Fit"),
                                            color = SpotifyWhite,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = { isFullscreenVideo = false },
                                    modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.68f))
                                ) {
                                    Icon(Icons.Rounded.FullscreenExit, "Exit Fullscreen", tint = SpotifyWhite, modifier = Modifier.size(22.dp))
                                }
                            }
                        }

                        // Center Transport Controls: Prev | -10s | Play/Pause | +10s | Next
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = { vm.skipPrevious(); fsControlsTick++ },
                                    modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))
                                ) {
                                    Icon(Icons.Rounded.SkipPrevious, "Previous", tint = SpotifyWhite, modifier = Modifier.size(30.dp))
                                }

                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.55f))
                                        .clickable { triggerFsSkip(-10_000L) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Replay10, "-10s", tint = SpotifyWhite, modifier = Modifier.size(30.dp))
                                }

                                Box(
                                    modifier = Modifier
                                        .size(66.dp)
                                        .clip(CircleShape)
                                        .background(SpotifyWhite)
                                        .lgPress(pressedScale = 0.90f) {
                                            vm.togglePlayPause()
                                            fsControlsTick++
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (state.isBusyLoading) {
                                        CircularProgressIndicator(color = Color.Black, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                                    } else {
                                        Icon(
                                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = "Play/Pause",
                                            tint = Color.Black,
                                            modifier = Modifier.size(38.dp)
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.55f))
                                        .clickable { triggerFsSkip(10_000L) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Forward10, "+10s", tint = SpotifyWhite, modifier = Modifier.size(30.dp))
                                }

                                IconButton(
                                    onClick = { vm.skipNext(); fsControlsTick++ },
                                    modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))
                                ) {
                                    Icon(Icons.Rounded.SkipNext, "Next", tint = SpotifyWhite, modifier = Modifier.size(30.dp))
                                }
                            }
                        }

                        // Bottom Progress Bar + Quick ±15s Jump Pills
                        Column(
                            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                SpotifySeekBar(
                                    progress = fsProgressFrac,
                                    onScrubChange = { frac ->
                                        isScrubbing = true
                                        scrubFraction = frac
                                        fsControlsTick++
                                    },
                                    onScrubFinished = { frac ->
                                        scrubFraction = frac
                                        isScrubbing = false
                                        val targetMs = (frac * fsDuration).toLong()
                                        vm.seekTo(targetMs)
                                        fsControlsTick++
                                    }
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(formatTime(fsShownPos), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "-15s",
                                            color = SpotifyWhite.copy(alpha = 0.88f),
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(Color.White.copy(alpha = 0.14f))
                                                .clickable { triggerFsSkip(-15_000L) }
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                        Text(
                                            "+15s",
                                            color = SpotifyWhite.copy(alpha = 0.88f),
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(Color.White.copy(alpha = 0.14f))
                                                .clickable { triggerFsSkip(15_000L) }
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                    Text(formatTime(fsDuration), color = SpotifyWhite.copy(alpha = 0.84f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                if (!showFsControls) {
                    IconButton(
                        onClick = { showFsControls = true; fsControlsTick++ },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(10.dp)
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.42f))
                    ) {
                        Icon(Icons.Rounded.FullscreenExit, "Controls", tint = SpotifyWhite.copy(alpha = 0.78f), modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }

    // Podcast Comments Modal Sheet
    if (showPodcastCommentsSheet && isPodcast) {
        var commentInput by remember { mutableStateOf("") }
        var attachTimestamp by remember { mutableStateOf(true) }

        ModalBottomSheet(onDismissRequest = { showPodcastCommentsSheet = false }, containerColor = liquidGlassSheetContainerColor(lg), contentColor = SpotifyWhite) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).imePadding()) {
                Text("${str.t("הערות לפרק", "Episode Comments")} (${epComments.size})", fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(10.dp))

                if (epComments.isEmpty()) {
                    Text(str.t("עדיין אין הערות. כתוב את ההערה הראשונה!", "No comments yet. Write the first note!"), color = SpotifySubtle, fontSize = 13.sp, modifier = Modifier.padding(vertical = 18.dp))
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(epComments, key = { it.id }) { c ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(lgCardBg()).padding(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(Modifier.size(34.dp).clip(CircleShape).background(lgSurfaceBg()), contentAlignment = Alignment.Center) {
                                    Text(c.author.firstOrNull()?.uppercase() ?: "O", color = lgAccent(), fontWeight = FontWeight.Black)
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(c.author, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text(c.timeAgo, color = SpotifySubtle, fontSize = 11.sp)
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Text(c.text, color = SpotifyWhite, fontSize = 13.5.sp)
                                    Spacer(Modifier.height(6.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        if (c.timestampSec != null) {
                                            Text(
                                                "⏱ ${formatTime(c.timestampSec * 1000L)}",
                                                color = lgAccent(), fontSize = 11.5.sp, fontWeight = FontWeight.Bold,
                                                modifier = Modifier.clickable { vm.seekTo(c.timestampSec * 1000L); showPodcastCommentsSheet = false }
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.clickable { vm.likePodcastComment(track.id, c.id) }
                                        ) {
                                            Icon(Icons.Rounded.ThumbUp, null, tint = SpotifySubtle, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("${c.likes}", color = SpotifySubtle, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = attachTimestamp, onCheckedChange = { attachTimestamp = it }, colors = CheckboxDefaults.colors(checkedColor = lgAccent()))
                    Text("${str.t("צרף חותמת זמן", "Attach timestamp")} (${formatTime(state.positionMs)})", color = SpotifySubtle, fontSize = 12.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = commentInput,
                        onValueChange = { commentInput = it },
                        placeholder = { Text(str.t("כתוב הערה לפרק...", "Write a comment...")) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            if (commentInput.isNotBlank()) {
                                vm.addPodcastComment(track.id, commentInput, attachTimestamp)
                                commentInput = ""
                            }
                        },
                        modifier = Modifier.size(46.dp).clip(CircleShape).background(lgAccent())
                    ) { Icon(Icons.Rounded.Send, "Post", tint = Color.Black) }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    // Full Credits & Specs Modal Sheet
    if (showAllCreditsSheet) {
        ModalBottomSheet(onDismissRequest = { showAllCreditsSheet = false }, containerColor = liquidGlassSheetContainerColor(lg), contentColor = SpotifyWhite) {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                Text(str.t("קרדיטים מלאים", "Full Song Credits"), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(4.dp))
                Text(track.title, color = lgAccent(), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                if (track.album.isNotBlank()) Text("${str.t("אלבום", "Album")}: ${track.album}", color = SpotifySubtle, fontSize = 12.sp)
                HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 12.dp))
                creditsList.forEach { c ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(c.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(c.roles, color = SpotifySubtle, fontSize = 12.5.sp)
                        }
                        if (c.isMainArtist && !isUnknownArtist && !isLocalTrack) {
                            TextButton(onClick = { showAllCreditsSheet = false; vm.openArtistPage(c.name, realArtistPhoto) }) {
                                Text(str.t("לפרופיל", "Profile"), color = lgAccent(), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 10.dp))
                Text("${str.t("מקור", "Source")}: ${track.source.label(str.isEn)}", color = SpotifySubtle, fontSize = 12.sp)
                Text("${str.t("איכות פעילה", "Stream")}: $qualityLabel • ${formatPlaybackSpeed(state.settings.playbackSpeed)}", color = SpotifySubtle, fontSize = 12.sp)
                Text("${str.t("פרופיל יצוא שמע", "Output Profile")}: ${adaptiveState.badge(str.isEn)}", color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                if (isOffline) {
                    Text("${str.t("גודל קובץ אופליין", "Offline File Size")}: ${String.format("%.2f", vm.repo.getOfflineFileSizeMb(track.id))} MB", color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showSpeedSheet) {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f, 3.5f)
        ModalBottomSheet(onDismissRequest = { showSpeedSheet = false }, containerColor = liquidGlassSheetContainerColor(lg), contentColor = SpotifyWhite) {
            Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
                Text(str.speedTitle, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                speeds.chunked(5).forEach { row ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { spd ->
                            val sel = kotlin.math.abs(state.settings.playbackSpeed - spd) < 0.01f
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(if (sel) lgAccent() else lgCardBg()).clickable { vm.updateSettings(state.settings.copy(playbackSpeed = spd)) }.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                Text("${spd}x", color = if (sel) Color.Black else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            val next = (((state.settings.playbackSpeed - 0.05f) * 20f).roundToInt() / 20f).coerceIn(0.5f, 3.5f)
                            vm.updateSettings(state.settings.copy(playbackSpeed = next))
                        },
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.weight(0.8f)
                    ) { Text("-0.05x", color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                    Text(
                        text = "${String.format(java.util.Locale.US, "%.2f", state.settings.playbackSpeed)}x",
                        color = lgAccent(),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp
                    )
                    OutlinedButton(
                        onClick = {
                            val next = (((state.settings.playbackSpeed + 0.05f) * 20f).roundToInt() / 20f).coerceIn(0.5f, 3.5f)
                            vm.updateSettings(state.settings.copy(playbackSpeed = next))
                        },
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.weight(0.8f)
                    ) { Text("+0.05x", color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                    OutlinedButton(
                        onClick = {
                            SonifyAudioLabStore.update(context) { it.copy(pitchSemitones = 0f, skipSilenceEnabled = false) }
                            vm.updateSettings(state.settings.copy(playbackSpeed = 1.0f))
                            vm.audioEngine.applyAudioLabNow()
                            vm.notifyStatus(str.t("מהירות ו-Pitch אופסו לרגיל", "Speed & Pitch reset to normal"))
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.55f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) { Text(str.t("אפס", "Reset"), color = lgAccent(), fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                }
                AudioLabQuickControlsSection(state = state, vm = vm)
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    // Smooth 60fps Zero-Jump Drag-Handle Reorderable Queue Sheet + Save Queue as Playlist / Clear Upcoming
    if (showQueueSheet) {
        val density = LocalDensity.current
        val haptic = LocalHapticFeedback.current
        val isRtlLayout = LocalLayoutDirection.current == LayoutDirection.Rtl
        val queueScope = rememberCoroutineScope()
        val queueListState = rememberLazyListState()

        var localQueue by remember { mutableStateOf(state.queue) }
        var localCurrentIndex by remember { mutableIntStateOf(state.currentIndex) }
        var queueOptimisticLockUntilMs by remember { mutableLongStateOf(0L) }
        var dragFromIdx by remember { mutableStateOf<Int?>(null) }
        var dragItemKey by remember { mutableStateOf<Any?>(null) }
        var dragTargetIdx by remember { mutableIntStateOf(-1) }
        var isSettlingDrop by remember { mutableStateOf(false) }

        fun remapIndexAfterMove(idx: Int, from: Int, to: Int): Int = when {
            idx < 0 -> idx
            idx == from -> to
            from < idx && to >= idx -> idx - 1
            from > idx && to <= idx -> idx + 1
            else -> idx
        }

        LaunchedEffect(state.queue, state.currentIndex, dragFromIdx, isSettlingDrop) {
            if (dragFromIdx != null || isSettlingDrop) return@LaunchedEffect
            val nowMs = System.currentTimeMillis()
            val sameOrder = state.queue.size == localQueue.size &&
                state.queue.indices.all { i -> state.queue[i].id == localQueue[i].id }
            if (sameOrder || nowMs >= queueOptimisticLockUntilMs) {
                localQueue = state.queue
                localCurrentIndex = state.currentIndex
                if (sameOrder) queueOptimisticLockUntilMs = 0L
            } else {
                val waitMs = (queueOptimisticLockUntilMs - nowMs).coerceIn(40L, 550L)
                delay(waitMs)
                if (dragFromIdx == null && !isSettlingDrop) {
                    localQueue = state.queue
                    localCurrentIndex = state.currentIndex
                    queueOptimisticLockUntilMs = 0L
                }
            }
        }

        val keyedQueue = remember(localQueue) {
            val counts = HashMap<String, Int>()
            localQueue.map { trk ->
                val occ = counts.getOrDefault(trk.id, 0)
                counts[trk.id] = occ + 1
                "${trk.id}#$occ" to trk
            }
        }
        val latestKeyedQueue by rememberUpdatedState(keyedQueue)
        val latestLocalQueue by rememberUpdatedState(localQueue)

        var dragItemHeightPx by remember { mutableFloatStateOf(with(density) { 58.dp.toPx() }) }
        var dragPointerY by remember { mutableFloatStateOf(0f) }
        var dragGrabOffsetY by remember { mutableFloatStateOf(0f) }
        var listBoxWidthPx by remember { mutableFloatStateOf(1f) }
        var listBoxHeightPx by remember { mutableFloatStateOf(1f) }
        var dragFloatingY by remember { mutableFloatStateOf(0f) }
        val floatingYAnim = remember { Animatable(0f) }
        val floatingScaleAnim = remember { Animatable(1f) }

        val handleZonePx = remember(density) { with(density) { 56.dp.toPx() } }
        val edgeScrollZonePx = remember(density) { with(density) { 58.dp.toPx() } }
        val queueSwipeDismissThresholdPx = remember(density) { with(density) { 84.dp.toPx() } }

        // Guard against external queue size changes during a drag
        LaunchedEffect(keyedQueue.size) {
            val activeFrom = dragFromIdx
            if (activeFrom != null && activeFrom !in keyedQueue.indices) {
                dragFromIdx = null
                dragItemKey = null
                dragTargetIdx = -1
                isSettlingDrop = false
            }
        }

        fun computeQueueTargetIdx(fromIdx: Int, dragTopY: Float): Int {
            val curList = latestKeyedQueue
            if (curList.size <= 1) return 0
            val vpStart = queueListState.layoutInfo.viewportStartOffset
            val visibleItems = queueListState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                val idx = info.index
                if (idx in curList.indices) Triple(idx, (info.offset - vpStart).toFloat(), info.size.toFloat()) else null
            }
            if (visibleItems.isEmpty()) return fromIdx.coerceIn(0, curList.lastIndex)
            val dragBottomY = dragTopY + dragItemHeightPx

            // Moving DOWN: trigger swap once the dragged card's bottom edge crosses a lower neighbor's midpoint
            // (so the last song at the very bottom of the viewport is always reachable!)
            val lastPassedBelow = visibleItems.lastOrNull { (idx, topY, h) ->
                idx > fromIdx && dragBottomY > (topY + h * 0.5f)
            }
            if (lastPassedBelow != null) {
                return lastPassedBelow.first.coerceIn(0, curList.lastIndex)
            }

            // Moving UP: trigger swap once the dragged card's top edge crosses an upper neighbor's midpoint
            val firstPassedAbove = visibleItems.firstOrNull { (idx, topY, h) ->
                idx < fromIdx && dragTopY < (topY + h * 0.5f)
            }
            if (firstPassedAbove != null) {
                return firstPassedAbove.first.coerceIn(0, curList.lastIndex)
            }

            val firstVisIdx = visibleItems.first().first
            val lastVisIdx = visibleItems.last().first
            return when {
                fromIdx < firstVisIdx -> (firstVisIdx - 1).coerceAtLeast(fromIdx)
                fromIdx > lastVisIdx -> (lastVisIdx + 1).coerceAtMost(fromIdx)
                else -> fromIdx
            }.coerceIn(0, curList.lastIndex)
        }

        // Smooth 60fps edge auto-scroll when dragging near top/bottom of a long queue
        LaunchedEffect(dragFromIdx, isSettlingDrop) {
            val fromIdx = dragFromIdx ?: return@LaunchedEffect
            if (isSettlingDrop) return@LaunchedEffect
            while (isActive && dragFromIdx == fromIdx && !isSettlingDrop) {
                val h = listBoxHeightPx
                val py = dragPointerY
                val scrollDelta = when {
                    py < edgeScrollZonePx -> -(((edgeScrollZonePx - py) / edgeScrollZonePx).coerceIn(0.15f, 1f) * 15f)
                    py > (h - edgeScrollZonePx) -> (((py - (h - edgeScrollZonePx)) / edgeScrollZonePx).coerceIn(0.15f, 1f) * 15f)
                    else -> 0f
                }
                if (scrollDelta != 0f) {
                    val consumed = queueListState.scrollBy(scrollDelta)
                    if (consumed != 0f) {
                        val nextTarget = computeQueueTargetIdx(fromIdx, dragFloatingY)
                        if (nextTarget != dragTargetIdx) {
                            dragTargetIdx = nextTarget
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                }
                delay(16L)
            }
        }

        ModalBottomSheet(
            onDismissRequest = {
                dragFromIdx = null
                dragItemKey = null
                dragTargetIdx = -1
                isSettlingDrop = false
                showQueueSheet = false
            },
            containerColor = liquidGlassSheetContainerColor(lg),
            contentColor = SpotifyWhite
        ) {
            var queueTab by remember { mutableIntStateOf(0) } // 0=Up Next, 1=Previously Played
            var showQueueSearch by remember { mutableStateOf(false) }
            var queueSearchQuery by remember { mutableStateOf("") }
            var undoClearedQueue by remember { mutableStateOf<Pair<List<Track>, Int>?>(null) }
            LaunchedEffect(undoClearedQueue) {
                if (undoClearedQueue != null) {
                    delay(6_000L)
                    undoClearedQueue = null
                }
            }
            val remainingQueueMs = remember(localQueue, state.currentIndex, state.positionMs, state.durationMs) {
                if (localQueue.isEmpty()) 0L
                else {
                    val startIdx = state.currentIndex.coerceIn(0, localQueue.lastIndex)
                    val curDur = state.durationMs.coerceAtLeast(localQueue[startIdx].durationMs)
                    val curRem = (curDur - state.positionMs).coerceAtLeast(0L)
                    val afterRem = localQueue.drop(startIdx + 1).sumOf { it.durationMs.coerceAtLeast(0L) }
                    curRem + afterRem
                }
            }
            val remainingQueueText = remember(remainingQueueMs, str.isEn) {
                val totalMin = (remainingQueueMs / 60_000L).coerceAtLeast(0L)
                val hrs = totalMin / 60L
                val mins = totalMin % 60L
                when {
                    remainingQueueMs <= 0L -> ""
                    hrs > 0L -> if (str.isEn) "${hrs}h ${mins}m left" else "נותרו ${hrs} שע׳ ו-${mins} דק׳"
                    mins > 0L -> if (str.isEn) "${mins}m left" else "נותרו ${mins} דק׳"
                    else -> if (str.isEn) "<1m left" else "פחות מדקה"
                }
            }
            val displayedQueueEntries = remember(keyedQueue, queueSearchQuery) {
                val q = queueSearchQuery.trim().lowercase()
                if (q.isBlank()) keyedQueue.mapIndexed { idx, pair -> Triple(idx, pair.first, pair.second) }
                else keyedQueue.mapIndexedNotNull { idx, pair ->
                    val trk = pair.second
                    if (trk.title.lowercase().contains(q) || trk.artist.lowercase().contains(q)) {
                        Triple(idx, pair.first, trk)
                    } else null
                }
            }
            val isQueueFiltered = queueSearchQuery.isNotBlank()

            Column(modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassTopBevel(26.dp) else Modifier).padding(horizontal = 16.dp).imePadding()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (queueTab == 0) "${str.queue} (${localQueue.size})" else str.t("נוגנו קודם", "Previously Played"),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (queueTab == 0 && remainingQueueText.isNotBlank()) {
                            Text(
                                text = remainingQueueText,
                                color = lgAccent(),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    if (lg.isActive) {
                        LiquidGlassSegmentedBar(
                            items = listOf(0, 1),
                            selectedItem = queueTab,
                            labelFor = { if (it == 0) str.t("הבאים בתור", "Up Next") else str.t("נוגנו קודם", "History") },
                            onSelect = { queueTab = it }
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = queueTab == 0,
                                onClick = { queueTab = 0 },
                                label = { Text(str.t("הבאים בתור", "Up Next"), fontSize = 11.sp) }
                            )
                            FilterChip(
                                selected = queueTab == 1,
                                onClick = { queueTab = 1 },
                                label = { Text(str.t("נוגנו קודם", "History"), fontSize = 11.sp) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (queueTab == 1) {
                    QueuePreviouslyPlayedList(state = state, vm = vm, onTrackPlayed = { showQueueSheet = false })
                    Spacer(Modifier.height(16.dp))
                } else {
                Text(
                    if (isQueueFiltered) str.t("מציג ${displayedQueueEntries.size} תוצאות בתור", "Showing ${displayedQueueEntries.size} matches in queue")
                    else str.t("גרור ≡ לסידור • החלק למחיקה", "Drag ≡ to reorder • Swipe to remove"),
                    color = SpotifySubtle,
                    fontSize = 11.sp
                )
                Spacer(Modifier.height(6.dp))
                LazyRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        OutlinedButton(
                            onClick = { showQueueAddSongsSheet = true },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.75f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Add, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("הוסף שירים", "Add Songs"), color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = {
                                showQueueSearch = !showQueueSearch
                                if (!showQueueSearch) queueSearchQuery = ""
                            },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, if (showQueueSearch) lgAccent() else SpotifyCard),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Search, null, tint = if (showQueueSearch) lgAccent() else SpotifyWhite, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("חפש בתור", "Search"), color = if (showQueueSearch) lgAccent() else SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (state.currentIndex in localQueue.indices) {
                        item {
                            OutlinedButton(
                                onClick = {
                                    queueSearchQuery = ""
                                    showQueueSearch = false
                                    queueScope.launch {
                                        runCatching { queueListState.animateScrollToItem(state.currentIndex.coerceIn(0, localQueue.lastIndex)) }
                                    }
                                },
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Rounded.MyLocation, null, tint = lgAccent(), modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(str.t("לשיר הנוכחי", "Current"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = { vm.shuffleUpcomingQueue() },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Shuffle, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("ערבב הבאים", "Shuffle Next"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = { vm.applyEnergyFlowToQueue() },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.7f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Bolt, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("עקומת אנרגיה", "Energy Flow"), color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = { vm.spreadAndDedupeUpcomingQueue() },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Shuffle, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("מניעת רצף אמן", "Spread Artists"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = { vm.saveCurrentQueueAsPlaylist(); showQueueSheet = false },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.PlaylistAdd, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(str.t("שמור כפלייליסט", "Save as Playlist"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = { showQueueSheet = false; showQueueTunerSheet = true },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Tune, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("כוונון חכם", "Tune Queue"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = { vm.reverseUpcomingQueue() },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Sort, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("הפוך סדר", "Reverse"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = {
                                if (localQueue.size > 1) {
                                    undoClearedQueue = localQueue.toList() to localCurrentIndex
                                }
                                vm.clearUpcomingQueue()
                            },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.ClearAll, null, tint = SpotifySubtle, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("נקה", "Clear"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = {
                                showQueueSheet = false
                                vm.stopAndClearPlayback()
                            },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color(0xFFFF6B6B).copy(alpha = 0.55f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Close, null, tint = Color(0xFFFF8A80), modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("עצור נגן", "Stop"), color = Color(0xFFFF8A80), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                UndoActionBanner(
                    visible = undoClearedQueue != null,
                    message = str.t("השירים הבאים בתור נוקו", "Upcoming queue cleared"),
                    undoLabel = str.t("בטל ניקוי", "Undo"),
                    onUndo = {
                        undoClearedQueue?.let { (savedQ, savedIdx) ->
                            undoClearedQueue = null
                            localQueue = savedQ
                            localCurrentIndex = savedIdx
                            vm.restoreQueueSnapshot(savedQ, savedIdx)
                        }
                    },
                    onDismiss = { undoClearedQueue = null },
                    modifier = Modifier.padding(top = 8.dp)
                )
                if (showQueueSearch) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = queueSearchQuery,
                        onValueChange = { queueSearchQuery = it },
                        placeholder = { Text(str.t("חפש שיר או אמן בתור...", "Search track or artist in queue..."), fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = lgAccent(), modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (queueSearchQuery.isNotEmpty()) {
                                IconButton(onClick = { queueSearchQuery = "" }) {
                                    Icon(Icons.Rounded.Close, "Clear", tint = SpotifySubtle, modifier = Modifier.size(17.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Stationary outer Box intercepts drags starting on ≡ handle so coordinate space NEVER shifts
                // and ModalBottomSheet / LazyColumn NEVER fight or jump during reorder!
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .clipToBounds()
                        .onSizeChanged {
                            listBoxWidthPx = it.width.toFloat().coerceAtLeast(1f)
                            listBoxHeightPx = it.height.toFloat().coerceAtLeast(1f)
                        }
                        .pointerInput(isRtlLayout, isQueueFiltered) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                if (isSettlingDrop || isQueueFiltered) return@awaitEachGesture
                                val inHandleX = if (isRtlLayout) {
                                    down.position.x >= (listBoxWidthPx - handleZonePx)
                                } else {
                                    down.position.x <= handleZonePx
                                }
                                if (!inHandleX) return@awaitEachGesture

                                val vpStart = queueListState.layoutInfo.viewportStartOffset
                                val hitInfo = queueListState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                                    val topY = (info.offset - vpStart).toFloat()
                                    down.position.y >= topY && down.position.y <= (topY + info.size)
                                } ?: return@awaitEachGesture
                                val curList = latestKeyedQueue
                                val startIdx = hitInfo.index
                                if (startIdx !in curList.indices) return@awaitEachGesture

                                down.consume()
                                val itemTopY = (hitInfo.offset - vpStart).toFloat()
                                dragItemHeightPx = hitInfo.size.toFloat().coerceAtLeast(1f)
                                dragGrabOffsetY = (down.position.y - itemTopY).coerceIn(0f, dragItemHeightPx)
                                dragPointerY = down.position.y
                                dragFromIdx = startIdx
                                dragItemKey = hitInfo.key
                                dragTargetIdx = startIdx
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                dragFloatingY = itemTopY
                                queueScope.launch {
                                    floatingScaleAnim.animateTo(
                                        1.028f,
                                        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
                                    )
                                }

                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    change.consume()
                                    dragPointerY = change.position.y
                                    val clampedY = (change.position.y - dragGrabOffsetY)
                                        .coerceIn(0f, (listBoxHeightPx - dragItemHeightPx).coerceAtLeast(0f))
                                    dragFloatingY = clampedY

                                    val nextTarget = computeQueueTargetIdx(startIdx, clampedY)
                                    if (nextTarget != dragTargetIdx) {
                                        dragTargetIdx = nextTarget
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }

                                // Smooth settle animation into exact open slot, then 0-frame scroll-locked atomic commit!
                                val finalFrom = dragFromIdx ?: startIdx
                                val finalTo = dragTargetIdx.coerceIn(0, latestKeyedQueue.lastIndex.coerceAtLeast(0))
                                isSettlingDrop = true
                                val vpNow = queueListState.layoutInfo.viewportStartOffset
                                val visNow = queueListState.layoutInfo.visibleItemsInfo
                                val targetSlotInfo = visNow.firstOrNull { it.index == finalTo }
                                val startSettleY = dragFloatingY
                                val destY = when {
                                    targetSlotInfo != null -> (targetSlotInfo.offset - vpNow).toFloat()
                                    visNow.isNotEmpty() -> {
                                        val ref = visNow.minBy { kotlin.math.abs(it.index - finalTo) }
                                        ((ref.offset - vpNow).toFloat() + (finalTo - ref.index) * dragItemHeightPx)
                                            .coerceIn(0f, (listBoxHeightPx - dragItemHeightPx).coerceAtLeast(0f))
                                    }
                                    else -> startSettleY
                                }

                                queueScope.launch {
                                    floatingYAnim.snapTo(startSettleY)
                                    launch {
                                        floatingScaleAnim.animateTo(
                                            1f,
                                            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
                                        )
                                    }
                                    val settleStartMs = System.currentTimeMillis()
                                    floatingYAnim.animateTo(
                                        destY,
                                        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
                                    )
                                    // Ensure neighbor glide springs finish before atomic swap on very short/quick drops
                                    val elapsedSettle = System.currentTimeMillis() - settleStartMs
                                    if (finalFrom != finalTo && elapsedSettle < 90L) {
                                        delay(90L - elapsedSettle)
                                    }
                                    val curQ = latestLocalQueue
                                    val didMove = finalFrom != finalTo && finalFrom in curQ.indices && finalTo in curQ.indices
                                    Snapshot.withMutableSnapshot {
                                        if (didMove) {
                                            val nextQ = curQ.toMutableList()
                                            val moved = nextQ.removeAt(finalFrom)
                                            nextQ.add(finalTo, moved)
                                            localQueue = nextQ
                                            localCurrentIndex = remapIndexAfterMove(localCurrentIndex, finalFrom, finalTo)
                                            queueOptimisticLockUntilMs = System.currentTimeMillis() + 650L
                                        }
                                        dragFromIdx = null
                                        dragItemKey = null
                                        dragTargetIdx = -1
                                        isSettlingDrop = false
                                    }
                                    if (didMove) {
                                        vm.moveQueueItem(finalFrom, finalTo)
                                    }
                                }
                            }
                        }
                ) {
                    LazyColumn(
                        state = queueListState,
                        userScrollEnabled = dragFromIdx == null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (displayedQueueEntries.isEmpty() && isQueueFiltered) {
                            item(key = "q_search_empty") {
                                Text(
                                    text = str.t("לא נמצאו שירים תואמים בתור", "No matching tracks in queue"),
                                    color = SpotifySubtle,
                                    fontSize = 13.sp,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                        itemsIndexed(displayedQueueEntries, key = { listPos, _ -> "qslot_$listPos" }) { _, (idx, itemKey, item) ->
                            val activeFrom = dragFromIdx
                            val activeTo = dragTargetIdx
                            val isDraggedPlaceholder = activeFrom != null && activeFrom == idx
                            val isCurrentQueueTrack = item.id == state.currentTrack?.id && idx == localCurrentIndex

                            // Every neighbor smoothly glides into its new slot while dragging (with zero clipping!)
                            val rawShiftY = when {
                                activeFrom == null || activeTo < 0 || isDraggedPlaceholder -> 0f
                                activeFrom < activeTo && idx in (activeFrom + 1)..activeTo -> -dragItemHeightPx
                                activeFrom > activeTo && idx in activeTo until activeFrom -> dragItemHeightPx
                                else -> 0f
                            }
                            val qShiftYAnim = remember(itemKey) { Animatable(0f) }
                            LaunchedEffect(activeFrom != null, rawShiftY) {
                                if (activeFrom == null) {
                                    qShiftYAnim.snapTo(0f)
                                } else {
                                    qShiftYAnim.animateTo(
                                        targetValue = rawShiftY,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    )
                                }
                            }
                            val appliedShiftY = if (activeFrom != null) qShiftYAnim.value else 0f

                            // Spotify-style horizontal swipe-to-remove for non-playing queue tracks
                            var qSwipeOffsetPx by remember(itemKey) { mutableFloatStateOf(0f) }
                            var qDraggingHoriz by remember(itemKey) { mutableStateOf(false) }
                            var qDismissed by remember(itemKey) { mutableStateOf(false) }
                            val animatedQSwipePx by animateFloatAsState(
                                targetValue = qSwipeOffsetPx,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMedium
                                ),
                                label = "queue_swipe_x"
                            )
                            val displayQSwipePx = if (qDraggingHoriz) qSwipeOffsetPx else animatedQSwipePx
                            val animatedQAlpha by animateFloatAsState(
                                targetValue = if (qDismissed) 0f else 1f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                ),
                                label = "queue_swipe_alpha"
                            )
                            val latestQueueIdx by rememberUpdatedState(idx)
                            LaunchedEffect(qDismissed) {
                                if (qDismissed) {
                                    delay(200L)
                                    val removeAt = latestQueueIdx
                                    val curQ = latestLocalQueue
                                    if (removeAt in curQ.indices && removeAt != localCurrentIndex) {
                                        Snapshot.withMutableSnapshot {
                                            val nextQ = curQ.toMutableList()
                                            nextQ.removeAt(removeAt)
                                            localQueue = nextQ
                                            if (removeAt < localCurrentIndex) localCurrentIndex = (localCurrentIndex - 1).coerceAtLeast(0)
                                            queueOptimisticLockUntilMs = System.currentTimeMillis() + 550L
                                        }
                                        vm.removeFromQueue(removeAt)
                                    }
                                    qDismissed = false
                                    qSwipeOffsetPx = 0f
                                    qDraggingHoriz = false
                                }
                            }

                            val canSwipeQueueRow = !isCurrentQueueTrack && activeFrom == null && !qDismissed
                            val qSwipeMod = if (canSwipeQueueRow) {
                                Modifier.pointerInput(itemKey) {
                                    detectHorizontalDragGestures(
                                        onDragStart = { qDraggingHoriz = true },
                                        onHorizontalDrag = { change, dragAmount ->
                                            change.consume()
                                            val maxDrag = listBoxWidthPx.coerceAtLeast(360f)
                                            qSwipeOffsetPx = (qSwipeOffsetPx + dragAmount).coerceIn(-maxDrag, maxDrag)
                                        },
                                        onDragEnd = {
                                            qDraggingHoriz = false
                                            if (kotlin.math.abs(qSwipeOffsetPx) >= queueSwipeDismissThresholdPx) {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                qDismissed = true
                                                val exitX = listBoxWidthPx.coerceAtLeast(480f) * 1.05f
                                                qSwipeOffsetPx = if (qSwipeOffsetPx >= 0f) exitX else -exitX
                                            } else {
                                                qSwipeOffsetPx = 0f
                                            }
                                        },
                                        onDragCancel = {
                                            qDraggingHoriz = false
                                            qSwipeOffsetPx = 0f
                                        }
                                    )
                                }
                            } else Modifier

                            // Live preview slot number while neighbors glide past
                            val displayNumber = when {
                                activeFrom == null || activeTo < 0 -> idx + 1
                                activeFrom < activeTo && idx in (activeFrom + 1)..activeTo -> idx
                                activeFrom > activeTo && idx in activeTo until activeFrom -> idx + 2
                                else -> idx + 1
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer {
                                        translationY = appliedShiftY
                                        alpha = if (isDraggedPlaceholder) 0f else animatedQAlpha
                                    }
                                    .then(qSwipeMod)
                            ) {
                                if (!isCurrentQueueTrack && (kotlin.math.abs(displayQSwipePx) > 8f || qDismissed)) {
                                    Box(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(0xFF4A1D1D))
                                            .padding(horizontal = 18.dp),
                                        contentAlignment = if (displayQSwipePx >= 0f) Alignment.CenterStart else Alignment.CenterEnd
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                str.t("הסר מהתור", "Remove"),
                                                color = Color(0xFFFF8A80),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .graphicsLayer { translationX = displayQSwipePx }
                                        .then(
                                            if (lg.isActive) {
                                                Modifier
                                                    .padding(vertical = 3.dp)
                                                    .liquidGlassCard(
                                                        cornerRadius = 15.dp,
                                                        tintColor = if (isCurrentQueueTrack) lgAccent() else Color.White,
                                                        tintStrength = if (isCurrentQueueTrack) 0.24f else 0.06f,
                                                        activeGlow = isCurrentQueueTrack
                                                    )
                                                    .lgPress(cornerRadius = 15.dp, enabled = activeFrom == null && !qDismissed) { vm.playTrack(item, localQueue) }
                                                    .padding(vertical = 8.dp, horizontal = 4.dp)
                                            } else {
                                                Modifier
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(lgSurfaceBg())
                                                    .clickable(enabled = activeFrom == null && !qDismissed) { vm.playTrack(item, localQueue) }
                                                    .padding(vertical = 8.dp, horizontal = 4.dp)
                                            }
                                        ),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.DragHandle, "Drag", tint = SpotifySubtle, modifier = Modifier.size(22.dp))
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    Box(Modifier.width(22.dp), contentAlignment = Alignment.Center) {
                                        if (isCurrentQueueTrack) SpotifyPlayingBars(isPlaying = state.isPlaying, color = lgAccent(), size = 14.dp)
                                        else Text("$displayNumber", color = SpotifySubtle, fontSize = 12.sp)
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    ArtworkImage(item.artworkUrl, item.title, Modifier.size(40.dp), trackId = item.id, targetSizePx = 120)
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.title, color = if (isCurrentQueueTrack) lgAccent() else SpotifyWhite, fontWeight = if (isCurrentQueueTrack) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                                        Text(if (item.isSmartInjected) "${item.artist} • Smart Shuffle" else item.artist, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1)
                                    }
                                    if (!isCurrentQueueTrack) {
                                        val canMoveToNext = !isQueueFiltered &&
                                            localCurrentIndex in localQueue.indices &&
                                            idx > localCurrentIndex + 1
                                        if (canMoveToNext) {
                                            IconButton(
                                                onClick = {
                                                    val targetIdx = (localCurrentIndex + 1).coerceIn(0, localQueue.lastIndex)
                                                    if (idx in localQueue.indices && targetIdx != idx) {
                                                        Snapshot.withMutableSnapshot {
                                                            val nextQ = localQueue.toMutableList()
                                                            val moved = nextQ.removeAt(idx)
                                                            nextQ.add(targetIdx, moved)
                                                            localQueue = nextQ
                                                            localCurrentIndex = remapIndexAfterMove(localCurrentIndex, idx, targetIdx)
                                                            queueOptimisticLockUntilMs = System.currentTimeMillis() + 650L
                                                        }
                                                        vm.moveQueueItem(idx, targetIdx)
                                                        vm.notifyStatus(str.t("\"${item.title}\" הוקפץ להיות השיר הבא", "Moved \"${item.title}\" to Play Next"))
                                                    }
                                                },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(Icons.Rounded.KeyboardArrowUp, str.t("השמע הבא", "Move to Play Next"), tint = lgAccent(), modifier = Modifier.size(20.dp))
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                if (activeFrom == null && !qDismissed) {
                                                    qDismissed = true
                                                    val exitX = listBoxWidthPx.coerceAtLeast(480f) * 1.05f
                                                    qSwipeOffsetPx = if (isRtlLayout) -exitX else exitX
                                                }
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(Icons.Rounded.Close, "Remove", tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Elevated Floating Dragged Track Card — follows finger 1:1 with zero jitter & settles smoothly!
                    val activeFrom = dragFromIdx
                    val floatingItem = activeFrom?.let { keyedQueue.getOrNull(it)?.second }
                    if (activeFrom != null && floatingItem != null) {
                        val previewNum = (if (dragTargetIdx >= 0) dragTargetIdx else activeFrom) + 1
                        val isPlayingDragged = activeFrom == localCurrentIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(20f)
                                .graphicsLayer {
                                    translationY = if (isSettlingDrop) floatingYAnim.value else dragFloatingY
                                    scaleX = floatingScaleAnim.value
                                    scaleY = floatingScaleAnim.value
                                    shadowElevation = 18f
                                }
                                .then(if (lg.isActive) Modifier.padding(vertical = 3.dp) else Modifier)
                                .clip(RoundedCornerShape(if (lg.isActive) 15.dp else 10.dp))
                                .background(if (lg.isActive) lgHighlightTint() else Color(0xFF233229))
                                .border(1.dp, lgAccent().copy(alpha = 0.78f), RoundedCornerShape(if (lg.isActive) 15.dp else 10.dp))
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.DragHandle, "Dragging", tint = lgAccent(), modifier = Modifier.size(22.dp))
                            }
                            Spacer(Modifier.width(4.dp))
                            Box(Modifier.width(22.dp), contentAlignment = Alignment.Center) {
                                if (isPlayingDragged) SpotifyPlayingBars(isPlaying = state.isPlaying, color = lgAccent(), size = 14.dp)
                                else Text("$previewNum", color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            Spacer(Modifier.width(6.dp))
                            ArtworkImage(floatingItem.artworkUrl, floatingItem.title, Modifier.size(40.dp), trackId = floatingItem.id, targetSizePx = 120)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(floatingItem.title, color = lgAccent(), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                                Text(if (floatingItem.isSmartInjected) "${floatingItem.artist} • Smart Shuffle" else floatingItem.artist, color = SpotifyWhite.copy(alpha = 0.78f), fontSize = 12.sp, maxLines = 1)
                            }
                            if (!isPlayingDragged) {
                                Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Close, null, tint = SpotifySubtle.copy(alpha = 0.45f), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                }
            }
        }
    }

    if (showSleepSheet) {
        var customSleepMin by remember { mutableIntStateOf((state.sleepMinutesLeft ?: 20).coerceIn(1, 180)) }
        ModalBottomSheet(onDismissRequest = { showSleepSheet = false }, containerColor = liquidGlassSheetContainerColor(lg), contentColor = SpotifyWhite) {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${str.sleepTimer} (Fade-out)", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    if (state.sleepMinutesLeft != null) {
                        Box(
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(lgAccent().copy(alpha = 0.2f))
                                .clickable { vm.setSleepTimer((state.sleepMinutesLeft ?: 0) + 5) }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("+5 ${str.t("דק'", "min")} (${state.sleepMinutesLeft}m)", color = lgAccent(), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    } else if (sleepTracksLeft != null) {
                        Text(str.t("נותרו $sleepTracksLeft שירים", "$sleepTracksLeft songs left"), color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(str.t("עצירה לפי מספר שירים:", "Stop after song count:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 3, 5).forEach { cnt ->
                        val sel = sleepTracksLeft == cnt
                        Box(
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                .background(if (sel) lgAccent() else lgCardBg())
                                .clickable { vm.setSleepAfterSongs(cnt); showSleepSheet = false }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(str.t("$cnt שירים", "$cnt songs"), color = if (sel) Color.Black else SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                listOf(5, 10, 15, 30, 45, 60).forEach { min ->
                    Text("$min ${str.t("דקות", "minutes")}", color = SpotifyWhite, fontSize = 16.sp, modifier = Modifier.fillMaxWidth().clickable { vm.setSleepTimer(min); showSleepSheet = false }.padding(vertical = 9.dp))
                }
                HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 8.dp))
                Text(
                    str.t("זמן מותאם אישית: $customSleepMin דקות", "Custom timer: $customSleepMin minutes"),
                    color = SpotifyWhite,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { customSleepMin = (customSleepMin - 5).coerceAtLeast(1) },
                        shape = CircleShape,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(34.dp)
                    ) { Text("-5", color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    Slider(
                        value = customSleepMin.toFloat(),
                        onValueChange = { customSleepMin = it.toInt().coerceIn(1, 180) },
                        valueRange = 1f..180f,
                        colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent()),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = { customSleepMin = (customSleepMin + 5).coerceAtMost(180) },
                        shape = CircleShape,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(34.dp)
                    ) { Text("+5", color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                }
                Button(
                    onClick = { vm.setSleepTimer(customSleepMin); showSleepSheet = false },
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth().height(40.dp)
                ) {
                    Text(str.t("הפעל טיימר ל-$customSleepMin דקות", "Start ${customSleepMin}m Sleep Timer"), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                }
                Spacer(Modifier.height(6.dp))
                Text(str.t("בסיום הפרק/השיר הנוכחי", "End of current item"), color = lgAccent(), fontSize = 16.sp, modifier = Modifier.fillMaxWidth().clickable { vm.setSleepEndOfTrack(); showSleepSheet = false }.padding(vertical = 9.dp))
                if (state.sleepMinutesLeft != null || state.sleepEndOfTrack || sleepTracksLeft != null) {
                    Text(str.t("בטל טיימר שינה", "Turn off timer"), color = Color(0xFFFF6B6B), fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable { vm.setSleepTimer(0); showSleepSheet = false }.padding(vertical = 9.dp))
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Full-Screen Synced Lyrics / Podcast Transcript Sheet with WCAG Contrast Engine + 1:1 Progress Sync
    if (showFullLyrics && !state.isVideoMode) {
        var manualQuery by remember(track.id) { mutableStateOf("${track.artist} ${track.title}") }
        var showLyricsSearchBar by remember(track.id) { mutableStateOf(false) }
        var lyricsSearchFilter by remember(track.id) { mutableStateOf("") }
        val lyricsClipboard = LocalClipboardManager.current
        val playbackStarted = state.positionMs > 0L || (state.isPlaying && !state.isBusyLoading)
        val isBluetoothOutput = adaptiveState.detectedType.name.contains("BLUETOOTH", ignoreCase = true)
        val userFullOffsetMs = powerPrefs.trackLyricsOffsets[track.id] ?: powerPrefs.defaultLyricsOffsetMs
        val syncPosMs = (state.positionMs + userFullOffsetMs + if (isBluetoothOutput) -120L else 50L).coerceAtLeast(0L)
        val activeRowIdx = remember(lyricDisplayRows, syncPosMs) {
            lyricDisplayRows.indexOfLast { it.timeMs <= syncPosMs }.coerceAtLeast(0)
        }
        val lyricsListState = rememberLazyListState()
        val lyricsScope = rememberCoroutineScope()
        val lyricsHaptic = LocalHapticFeedback.current
        val density = LocalDensity.current
        val fullTopOffsetPx = remember(density) { with(density) { 120.dp.roundToPx() } }
        var hasJumpedInitialFull by remember(lyricsRevisionKey, state.isLoadingLyrics) { mutableStateOf(false) }
        var userPausedLyricsSync by remember(track.id) { mutableStateOf(false) }
        var isProgrammaticLyricScroll by remember(track.id) { mutableStateOf(false) }

        LaunchedEffect(lyricsListState) {
            snapshotFlow { lyricsListState.isScrollInProgress }.collect { scrolling ->
                if (scrolling && !isProgrammaticLyricScroll) {
                    userPausedLyricsSync = true
                }
            }
        }

        LaunchedEffect(activeRowIdx, lyricsRevisionKey, state.isLoadingLyrics, playbackStarted, powerPrefs.autoSnapMidSongLyrics, userPausedLyricsSync) {
            if (!state.isLoadingLyrics && lyricDisplayRows.isNotEmpty() && activeRowIdx in lyricDisplayRows.indices && !userPausedLyricsSync) {
                val needSnap = !hasJumpedInitialFull && powerPrefs.autoSnapMidSongLyrics
                if (playbackStarted || needSnap) {
                    isProgrammaticLyricScroll = true
                    runCatching {
                        syncLyricsListToCurrentLine(
                            listState = lyricsListState,
                            targetIndex = if (playbackStarted) activeRowIdx else 0,
                            topOffsetPx = fullTopOffsetPx,
                            forceInstantSnap = needSnap
                        )
                        hasJumpedInitialFull = true
                    }
                    isProgrammaticLyricScroll = false
                }
            }
        }

        ModalBottomSheet(onDismissRequest = { showFullLyrics = false }, containerColor = contrastPalette.cardBackground, contentColor = contrastPalette.headerText) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp).imePadding()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(track.title, color = contrastPalette.headerText, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(track.artist, color = contrastPalette.pastLine, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            if (!isPodcast && activeLyricsProvider != null && !state.isLoadingLyrics) {
                                Text(
                                    text = "• ${activeLyricsProvider.displayName}",
                                    color = contrastPalette.headerText.copy(alpha = 0.78f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.lyrics.isNotEmpty()) {
                            IconButton(onClick = { showLyricsSearchBar = !showLyricsSearchBar; if (!showLyricsSearchBar) lyricsSearchFilter = "" }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.Search, "Search Lyrics", tint = if (showLyricsSearchBar) lgAccent() else contrastPalette.headerText, modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = {
                                    val fullText = buildString {
                                        append(track.title).append(" — ").append(track.artist).append("\n\n")
                                        state.lyrics.forEach { l -> append(l.text).append('\n') }
                                    }.trim()
                                    lyricsClipboard.setText(AnnotatedString(fullText))
                                    vm.notifyStatus(str.t("כל מילות השיר הועתקו ללוח!", "Full song lyrics copied!"))
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, "Copy Lyrics", tint = contrastPalette.headerText, modifier = Modifier.size(17.dp))
                            }
                            if (!isPodcast && !state.settings.offlineMode && lyricsProvidersCfg.orderedEnabled().size > 1) {
                                IconButton(onClick = { vm.tryNextLyricsProvider() }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.Refresh, str.t("נסה ספק אחר", "Switch Provider"), tint = contrastPalette.headerText, modifier = Modifier.size(18.dp))
                                }
                            }
                            IconButton(onClick = { showFullLyrics = false; showLyricsCardShare = true }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.Share, "Share Card", tint = contrastPalette.headerText, modifier = Modifier.size(18.dp))
                            }
                        }
                        IconButton(onClick = { vm.setLyricsFontScale(state.lyricsFontScale - 0.1f) }, modifier = Modifier.size(32.dp)) { Icon(Icons.Rounded.TextDecrease, "Smaller", tint = contrastPalette.headerText) }
                        IconButton(onClick = { vm.setLyricsFontScale(state.lyricsFontScale + 0.1f) }, modifier = Modifier.size(32.dp)) { Icon(Icons.Rounded.TextIncrease, "Larger", tint = contrastPalette.headerText) }
                    }
                }

                if (state.lyrics.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        item {
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(50))
                                    .background(if (state.showTranslatedLyrics) contrastPalette.activeLine else contrastPalette.pillBackground)
                                    .clickable { vm.toggleTranslateLyrics() }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (state.isTranslatingLyrics) {
                                        CircularProgressIndicator(color = lgAccent(), strokeWidth = 1.8.dp, modifier = Modifier.size(12.dp))
                                        Spacer(Modifier.width(5.dp))
                                    }
                                    Text(
                                        if (state.isTranslatingLyrics) str.translating else if (state.showTranslatedLyrics) str.showOriginal else str.translateLyrics,
                                        color = if (state.showTranslatedLyrics) contrastPalette.cardBackground else contrastPalette.pillText,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        items(LyricsLanguage.entries) { lang ->
                            val sel = state.showTranslatedLyrics && state.settings.lyricsTargetLanguage == lang
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(50))
                                    .background(if (sel) lgAccent() else contrastPalette.pillBackground)
                                    .clickable { vm.toggleTranslateLyrics(forceTargetLang = lang) }
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            ) { Text(lang.label(str.isEn), color = if (sel) Color.Black else contrastPalette.pillText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                if (!isPodcast && state.lyrics.isNotEmpty() && (powerPrefs.showLyricsOffsetButton || userFullOffsetMs != 0L)) {
                    LyricsQuickOffsetBar(trackId = track.id, palette = contrastPalette, isEn = str.isEn)
                    Spacer(Modifier.height(8.dp))
                }

                state.lyricsTranslateError?.let { err ->
                    LyricsTranslateErrorBanner(
                        errorMsg = err,
                        str = str,
                        onOpenSettings = { showFullLyrics = false; vm.openAiApiSettings() },
                        onDismiss = { vm.clearLyricsTranslateError() }
                    )
                }

                if (state.isLoadingLyrics) {
                    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                        SpotifyMelodyDots(isPlaying = true, tint = contrastPalette.activeLine, dotSize = 13.dp)
                    }
                } else if (lyricDisplayRows.isEmpty()) {
                    OutlinedTextField(value = manualQuery, onValueChange = { manualQuery = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { vm.retryLyrics(manualQuery) }, colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()), modifier = Modifier.fillMaxWidth()) {
                        Text(str.t("חפש מילים", "Search Lyrics"), fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(24.dp))
                } else {
                    if (showLyricsSearchBar) {
                        OutlinedTextField(
                            value = lyricsSearchFilter,
                            onValueChange = { lyricsSearchFilter = it },
                            placeholder = { Text(str.t("חפש מילה או שורה בתוך השיר...", "Search word or line inside lyrics..."), fontSize = 13.sp) },
                            singleLine = true,
                            trailingIcon = {
                                if (lyricsSearchFilter.isNotEmpty()) {
                                    IconButton(onClick = { lyricsSearchFilter = "" }) {
                                        Icon(Icons.Rounded.Close, "Clear", tint = contrastPalette.headerText, modifier = Modifier.size(16.dp))
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                        )
                    }
                    val trimmedFilter = lyricsSearchFilter.trim()
                    val filteredFullRows = remember(lyricDisplayRows, trimmedFilter) {
                        if (trimmedFilter.isBlank()) lyricDisplayRows
                        else lyricDisplayRows.filter { row ->
                            row is LyricDisplayRow.TextLine && (
                                row.line.text.contains(trimmedFilter, ignoreCase = true) ||
                                    row.line.translatedText?.contains(trimmedFilter, ignoreCase = true) == true
                                )
                        }
                    }
                    Box(modifier = Modifier.fillMaxWidth().heightIn(max = 540.dp)) {
                        LazyColumn(
                            state = lyricsListState,
                            modifier = Modifier.fillMaxWidth().fadingVerticalEdges(topFade = 22.dp, bottomFade = 42.dp),
                            contentPadding = PaddingValues(top = 18.dp, bottom = 180.dp)
                        ) {
                            itemsIndexed(filteredFullRows, key = { _, row -> "fl_${row.keyId}" }) { idx, row ->
                                val isCurrent = trimmedFilter.isBlank() && playbackStarted && idx == activeRowIdx && syncPosMs >= row.timeMs
                                val isPast = trimmedFilter.isBlank() && playbackStarted && idx < activeRowIdx
                                when (row) {
                                    is LyricDisplayRow.MelodyRow -> SpotifyMelodyRowItem(isCurrent, isPast, state.isPlaying, true, contrastPalette) {
                                        userPausedLyricsSync = false
                                        vm.seekTo(row.timeMs)
                                    }
                                    is LyricDisplayRow.TextLine -> SpotifyAnimatedLyricLine(
                                        line = row.line,
                                        isCurrent = isCurrent,
                                        isPast = isPast,
                                        showTranslation = state.showTranslatedLyrics,
                                        fontScale = state.lyricsFontScale,
                                        baseFontSp = if (isPodcast) 19f else 22f,
                                        activeFontSp = if (isPodcast) 21f else 25.5f,
                                        translationFontSp = 14.5f,
                                        palette = contrastPalette,
                                        isPodcastTranscript = isPodcast,
                                        onLongClick = {
                                            lyricsHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            val lineCopy = if (state.showTranslatedLyrics && !row.line.translatedText.isNullOrBlank()) {
                                                "${row.line.text}\n${row.line.translatedText}"
                                            } else row.line.text
                                            lyricsClipboard.setText(AnnotatedString(lineCopy))
                                            vm.notifyStatus(str.t("השורה הועתקה ללוח", "Lyric line copied"))
                                        }
                                    ) {
                                        userPausedLyricsSync = false
                                        vm.seekTo(row.timeMs)
                                    }
                                }
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = userPausedLyricsSync && trimmedFilter.isBlank() && playbackStarted,
                            enter = fadeIn(tween(180)),
                            exit = fadeOut(tween(160)),
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.78f))
                                    .border(1.dp, lgAccent().copy(alpha = 0.65f), RoundedCornerShape(50))
                                    .clickable {
                                        userPausedLyricsSync = false
                                        lyricsScope.launch {
                                            isProgrammaticLyricScroll = true
                                            runCatching {
                                                syncLyricsListToCurrentLine(
                                                    listState = lyricsListState,
                                                    targetIndex = activeRowIdx,
                                                    topOffsetPx = fullTopOffsetPx,
                                                    forceInstantSnap = true
                                                )
                                            }
                                            isProgrammaticLyricScroll = false
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.MyLocation, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                                Text(
                                    text = str.t("חזור לשורה המתנגנת", "Sync to Playing Line"),
                                    color = SpotifyWhite,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFullScreenCover) {
        FullScreenArtworkDialog(
            track = track,
            str = str,
            onDismiss = { showFullScreenCover = false }
        )
    }

    if (showQueueAddSongsSheet) {
        QueueAddSongsSheet(
            state = state,
            vm = vm,
            onDismiss = { showQueueAddSongsSheet = false }
        )
    }

    if (showLyricsCardShare && state.lyrics.isNotEmpty()) {
        LyricsQuoteCardShareSheet(
            track = track,
            lyrics = state.lyrics,
            accentHex = state.dynamicAccentColor,
            str = str,
            onDismiss = { showLyricsCardShare = false }
        )
    }

    if (showBookmarksSheet) {
        TrackBookmarksSheet(
            track = track,
            currentPosMs = state.positionMs,
            str = str,
            vm = vm,
            onDismiss = { showBookmarksSheet = false }
        )
    }

    if (showQueueTunerSheet) {
        SmartQueueTunerSheet(
            state = state,
            vm = vm,
            onDismiss = { showQueueTunerSheet = false }
        )
    }

    if (showAbLoopSheet) {
        AbLoopStudioSheet(
            track = track,
            positionMs = state.positionMs,
            durationMs = state.durationMs,
            playbackSpeed = state.settings.playbackSpeed,
            str = str,
            vm = vm,
            onDismiss = { showAbLoopSheet = false }
        )
    }

    if (showAmbientSheet) {
        AmbientSoundscapesSheet(
            str = str,
            isOfflineMode = state.settings.offlineMode,
            onDismiss = { showAmbientSheet = false }
        )
    }

    if (showKaraokeSheet) {
        SingAlongKaraokeSheet(
            track = track,
            str = str,
            vm = vm,
            onOpenFullLyrics = { showFullLyrics = true },
            onDismiss = { showKaraokeSheet = false }
        )
    }

    if (showSongNotesSheet) {
        SongNotesAndRatingSheet(
            track = track,
            state = state,
            vm = vm,
            onDismiss = { showSongNotesSheet = false }
        )
    }

    if (showAutomixSheet) {
        AutomixTransitionStudioSheet(
            state = state,
            vm = vm,
            onDismiss = { showAutomixSheet = false }
        )
    }

    if (showClipQualitySheet) {
        ClipStreamQuickSwitchSheet(
            track = track,
            state = state,
            vm = vm,
            onDismiss = { showClipQualitySheet = false }
        )
    }

    if (showWorkoutCommuteDeck) {
        WorkoutCommuteQuickDeckDialog(
            state = state,
            vm = vm,
            onDismiss = { showWorkoutCommuteDeck = false }
        )
    }

    npLocalEditAction?.let { act ->
        LocalAudioTrackFileEditHost(
            track = track,
            action = act,
            vm = vm,
            str = str,
            onDismiss = { npLocalEditAction = null }
        )
    }
}

@Composable
fun DevicesBottomSheet(state: UiState, vm: AppViewModel) {
    val str = state.strings
    val isEn = str.isEn
    val s = state.settings
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val adaptiveState by vm.audioEngine.adaptiveAudioState.collectAsState()
    val deviceUiProfile = rememberDeviceUiProfile()
    val deviceAudioSpec = remember(adaptiveState.detectedType, adaptiveState.deviceName, isEn) {
        DeviceAudioTuningStore.buildUiSpec(adaptiveState.detectedType, adaptiveState.deviceName, isEn)
    }
    val devices = remember(isEn, adaptiveState.deviceName) { vm.audioEngine.getOutputDevices(isEn) }
    var volumeFrac by remember { mutableFloatStateOf(vm.audioEngine.getSystemVolumeFraction()) }
    var joinCodeInput by remember { mutableStateOf("") }
    var showDeepDeviceSliders by remember { mutableStateOf(false) }

    LaunchedEffect(adaptiveState.detectedType, adaptiveState.deviceName) {
        DeviceAudioTuningStore.loadForDevice(context, adaptiveState.detectedType, adaptiveState.deviceName)?.let { saved ->
            if (
                kotlin.math.abs(s.adaptiveBassDepth - saved.bassDepth) > 0.01f ||
                kotlin.math.abs(s.adaptiveClarity - saved.clarity) > 0.01f ||
                kotlin.math.abs(s.adaptiveSpatialWidth - saved.spatialWidth) > 0.01f
            ) {
                vm.updateSettings(
                    s.copy(
                        adaptiveBassDepth = saved.bassDepth.coerceIn(0f, deviceAudioSpec.maxSafeBass),
                        adaptiveClarity = saved.clarity.coerceIn(0f, 1f),
                        adaptiveSpatialWidth = saved.spatialWidth.coerceIn(0f, deviceAudioSpec.maxSafeSpatial)
                    )
                )
            }
        }
    }

    val lgDev = LocalLiquidGlass.current
    ModalBottomSheet(onDismissRequest = { vm.setShowDevicesSheet(false) }, containerColor = liquidGlassSheetContainerColor(lgDev), contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).imePadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SpotifyConnectIcon(isConnectedExternal = true, tint = lgAccent(), size = 24.dp)
                Spacer(Modifier.width(10.dp))
                Text(str.devicesConnect, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.height(14.dp))

            AiMusicEnhanceSettingsCard(state = state, vm = vm)
            Spacer(Modifier.height(12.dp))

            // 1. Live Adaptive Device-Aware Sound Mastering Card
            Card(colors = CardDefaults.cardColors(containerColor = lgCardBg()), shape = RoundedCornerShape(deviceUiProfile.cardCornerDp)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Box(
                                modifier = Modifier.size(38.dp).clip(CircleShape).background(lgAccent().copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = deviceAudioSpec.icon,
                                    contentDescription = null,
                                    tint = lgAccent(),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(str.t("התאמת סאונד למכשיר (מונע צליל שטוח)", "Adaptive Device Sound Mastering"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                                Text(adaptiveState.badge(isEn), color = lgAccent(), fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Switch(
                            checked = s.adaptiveAudioEnabled,
                            onCheckedChange = { vm.updateSettings(s.copy(adaptiveAudioEnabled = it)) },
                            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                        )
                    }

                    if (s.adaptiveAudioEnabled) {
                        Spacer(Modifier.height(10.dp))
                        if (!showDeepDeviceSliders) {
                            OutlinedButton(
                                onClick = { showDeepDeviceSliders = true },
                                shape = RoundedCornerShape(deviceUiProfile.buttonCornerDp),
                                border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.65f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Tune, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(deviceAudioSpec.openTuningButtonLabel, color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(6.dp))
                        } else {
                            Text(deviceAudioSpec.acousticTip, color = SpotifySubtle, fontSize = 11.sp, lineHeight = 15.sp)
                            Spacer(Modifier.height(8.dp))
                            Text(str.t("פרופיל יצוא סאונד (מתעדכן חי):", "Output Sound Profile (Live):"), color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(AudioOutputProfileMode.entries) { mode ->
                                    FilterChip(
                                        selected = s.audioOutputProfile == mode,
                                        onClick = { vm.updateSettings(s.copy(audioOutputProfile = mode)) },
                                        label = { Text(mode.label(isEn).substringBefore(" •"), fontSize = 11.5.sp) }
                                    )
                                }
                            }

                            val clampedBass = s.adaptiveBassDepth.coerceIn(0f, deviceAudioSpec.maxSafeBass)
                            val clampedSpatial = s.adaptiveSpatialWidth.coerceIn(0f, deviceAudioSpec.maxSafeSpatial)

                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(deviceAudioSpec.bassLabel, color = SpotifySubtle, fontSize = 11.5.sp)
                                Text("${(clampedBass * 100).toInt()}%", color = lgAccent(), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Slider(
                                    value = clampedBass,
                                    onValueChange = { nv ->
                                        vm.updateSettings(s.copy(adaptiveBassDepth = nv))
                                        DeviceAudioTuningStore.saveForDevice(context, adaptiveState.detectedType, adaptiveState.deviceName, nv, s.adaptiveClarity, clampedSpatial)
                                    },
                                    valueRange = 0f..deviceAudioSpec.maxSafeBass,
                                    colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent(), inactiveTrackColor = lgSurfaceBg())
                                )
                            }

                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(deviceAudioSpec.clarityLabel, color = SpotifySubtle, fontSize = 11.5.sp)
                                Text("${(s.adaptiveClarity * 100).toInt()}%", color = lgAccent(), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Slider(
                                    value = s.adaptiveClarity,
                                    onValueChange = { nv ->
                                        vm.updateSettings(s.copy(adaptiveClarity = nv))
                                        DeviceAudioTuningStore.saveForDevice(context, adaptiveState.detectedType, adaptiveState.deviceName, clampedBass, nv, clampedSpatial)
                                    },
                                    valueRange = 0f..1f,
                                    colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent(), inactiveTrackColor = lgSurfaceBg())
                                )
                            }

                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(deviceAudioSpec.spatialLabel, color = SpotifySubtle, fontSize = 11.5.sp)
                                Text("${(clampedSpatial * 100).toInt()}%", color = lgAccent(), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Slider(
                                    value = clampedSpatial,
                                    onValueChange = { nv ->
                                        vm.updateSettings(s.copy(adaptiveSpatialWidth = nv))
                                        DeviceAudioTuningStore.saveForDevice(context, adaptiveState.detectedType, adaptiveState.deviceName, clampedBass, s.adaptiveClarity, nv)
                                    },
                                    valueRange = 0f..deviceAudioSpec.maxSafeSpatial,
                                    colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent(), inactiveTrackColor = lgSurfaceBg())
                                )
                            }

                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        DeviceAudioTuningStore.saveForDevice(context, adaptiveState.detectedType, adaptiveState.deviceName, clampedBass, s.adaptiveClarity, clampedSpatial)
                                        showDeepDeviceSliders = false
                                        vm.notifyStatus(deviceAudioSpec.savedToastLabel)
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                                    shape = RoundedCornerShape(deviceUiProfile.buttonCornerDp),
                                    modifier = Modifier.weight(1.45f)
                                ) {
                                    Icon(Icons.Rounded.Check, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(deviceAudioSpec.finishButtonLabel, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val def = DeviceAudioTuningStore.defaultPresetForDevice(adaptiveState.detectedType)
                                        vm.updateSettings(s.copy(adaptiveBassDepth = def.bassDepth, adaptiveClarity = def.clarity, adaptiveSpatialWidth = def.spatialWidth))
                                        DeviceAudioTuningStore.saveForDevice(context, adaptiveState.detectedType, adaptiveState.deviceName, def.bassDepth, def.clarity, def.spatialWidth)
                                        vm.notifyStatus(str.t("אופס לערכי ברירת מחדל של ${deviceAudioSpec.deviceShortName}", "Reset to optimal ${deviceAudioSpec.deviceShortName} preset"))
                                    },
                                    shape = RoundedCornerShape(deviceUiProfile.buttonCornerDp),
                                    border = BorderStroke(1.dp, SpotifySubtle.copy(alpha = 0.45f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                    modifier = Modifier.weight(0.55f)
                                ) {
                                    Text(str.t("אופטימלי", "Auto"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { vm.audioEngine.refreshAdaptiveAudioOutput() },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Refresh, null, tint = lgAccent(), modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("זהה מחדש", "Re-detect"), color = SpotifyWhite, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                vm.setShowDevicesSheet(false)
                                vm.setShowNowPlaying(false)
                                vm.setShowSettings(true)
                                vm.setSettingsSection(SettingsSection.EQUALIZER)
                            },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Equalizer, null, tint = lgAccent(), modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("אקולייזר 10 ערוצים", "10-Band EQ"), color = SpotifyWhite, fontSize = 12.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // 2. Detected Audio Output Devices
            devices.forEach { d ->
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (d.isActive) lgHighlightTint() else lgCardBg())
                        .lgPress { vm.audioEngine.openSystemAudioSettings() }
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.size(42.dp).clip(CircleShape)
                            .background(if (d.isActive) lgAccent().copy(alpha = 0.16f) else lgSurfaceBg()),
                        contentAlignment = Alignment.Center
                    ) {
                        ConnectedDeviceVectorIcon(device = d, tint = if (d.isActive) lgAccent() else SpotifySubtle, size = 26.dp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(d.name, color = if (d.isActive) lgAccent() else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(d.typeLabel(isEn), color = SpotifySubtle, fontSize = 12.sp)
                    }
                    if (d.isActive) SpotifyPlayingBars(isPlaying = state.isPlaying, color = lgAccent(), size = 16.dp)
                }
                Spacer(Modifier.height(8.dp))
            }

            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.VolumeDown, null, tint = SpotifySubtle, modifier = Modifier.size(20.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Slider(
                        value = volumeFrac,
                        onValueChange = { volumeFrac = it; vm.setVolumeFromDevicesSheet(it) },
                        modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                        colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent(), inactiveTrackColor = lgCardBg())
                    )
                }
                Icon(Icons.Rounded.VolumeUp, null, tint = SpotifyWhite, modifier = Modifier.size(20.dp))
            }

            OutlinedButton(onClick = { vm.audioEngine.openSystemAudioSettings() }, shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth()) {
                Text(str.t("החלף אוזניות / Bluetooth בהגדרות", "Switch Bluetooth / Audio Output"), color = SpotifyWhite)
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp), color = lgCardBg())

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("Jam • ${str.t("האזנה משותפת חיה", "Live Shared Listening")}", color = lgAccent(), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                if (state.jamState.active) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (state.jamState.liveConnected) lgAccent() else Color(0xFFFFB74D)))
                        Spacer(Modifier.width(5.dp))
                        Text(state.jamState.syncStatus.ifBlank { str.liveJamConnected }, color = SpotifySubtle, fontSize = 11.sp)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))

            if (state.jamState.active) {
                val smartLink = SonifyShareLinks.jamUrl(state.jamState.code, state.currentTrack, state.positionMs)
                Card(colors = CardDefaults.cardColors(containerColor = lgCardBg()), shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text("${str.t("קוד חדר Jam", "Jam Room Code")}: ${state.jamState.code}", color = lgAccent(), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                                Text("${state.jamState.participants.size} ${str.t("משתתפים", "participants")}: ${state.jamState.participants.joinToString(", ")}", color = SpotifySubtle, fontSize = 12.sp)
                            }
                            IconButton(onClick = { vm.setShowDevicesSheet(false); vm.setShowCodeFor("Jam • ${state.jamState.code}" to smartLink) }) {
                                Icon(Icons.Rounded.QrCode2, "QR", tint = SpotifyWhite)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                clipboard.setText(AnnotatedString(smartLink))
                                vm.notifyStatus(str.t("קישור ה-Jam הועתק!", "Jam link copied!"))
                            }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.ContentCopy, null, tint = SpotifyWhite, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(4.dp)); Text(str.t("העתק קישור", "Copy Link"), color = SpotifyWhite, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "הצטרף לחדר ה-Jam החי שלי ב-OmniBeat! קוד: ${state.jamState.code}\n$smartLink")
                                    }, "Share Jam"))
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Share, null, tint = lgAccent(), modifier = Modifier.size(15.dp)); Spacer(Modifier.width(4.dp)); Text(str.t("שתף הזמנה", "Share Invite"), color = SpotifyWhite, fontSize = 12.sp)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { vm.forceSyncJamNow() },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Sync, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (state.jamState.isHost) str.t("שדר סנכרון לכל המשתתפים עכשיו", "Broadcast Sync to All Now")
                                else str.t("סנכרן עכשיו עם המארח", "Sync Now with Host"),
                                color = SpotifyWhite,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        if (state.jamState.isHost) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(str.t("אורחים יכולים לערוך ניגון ותור", "Guests can control playback & queue"), color = SpotifyWhite, fontSize = 13.sp)
                                Switch(checked = state.jamState.guestsCanControlQueue, onCheckedChange = { vm.toggleJamPermission("queue") }, colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent()))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(str.t("אורחים יכולים לשלוט בווליום", "Guests can control volume"), color = SpotifyWhite, fontSize = 13.sp)
                                Switch(checked = state.jamState.guestsCanControlVolume, onCheckedChange = { vm.toggleJamPermission("volume") }, colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent()))
                            }
                        } else {
                            Text(
                                text = buildList {
                                    add(if (state.jamState.guestsCanControlQueue) str.t("שליטה בניגון: מופעלת", "Playback control: ON") else str.t("שליטה בניגון: מארח בלבד", "Playback control: Host only"))
                                    if (state.jamState.guestsCanControlVolume) add(str.t("סנכרון ווליום: פעיל", "Volume sync: ON"))
                                }.joinToString(" • "),
                                color = SpotifySubtle,
                                fontSize = 11.5.sp
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { vm.endJamSession() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B6B), contentColor = Color.Black), shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth()) {
                            Text(str.endJam, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
                Text(str.t("מאזינים יחד בזמן אמת בלי צורך בחשבון ענן — פתח חדר ושתף קוד או QR.", "Listen together in real time with zero cloud accounts — start a room and share the code or QR."), color = SpotifySubtle, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                Button(onClick = { vm.startJamSession() }, colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()), shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth()) {
                    Text(str.startJam, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = joinCodeInput, onValueChange = { joinCodeInput = it }, placeholder = { Text(str.joinJam) }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(onClick = { vm.joinJamByCode(joinCodeInput); joinCodeInput = "" }, colors = ButtonDefaults.buttonColors(containerColor = lgCardBg())) {
                        Text(str.t("הצטרף", "Join"), color = SpotifyWhite)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

private fun formatPlaybackSpeed(speed: Float): String {
    val rounded = (speed * 100f).roundToInt() / 100f
    return when {
        kotlin.math.abs(rounded - rounded.toInt().toFloat()) < 0.005f -> "${rounded.toInt()}x"
        kotlin.math.abs(rounded * 10f - (rounded * 10f).roundToInt().toFloat()) < 0.05f ->
            String.format(java.util.Locale.US, "%.1fx", rounded)
        else -> String.format(java.util.Locale.US, "%.2fx", rounded)
    }
}
