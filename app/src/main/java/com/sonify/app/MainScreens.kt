@file:kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.sonify.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private val liveSuggestClient = OkHttpClient.Builder()
    .connectTimeout(3, TimeUnit.SECONDS)
    .readTimeout(4, TimeUnit.SECONDS)
    .callTimeout(5, TimeUnit.SECONDS)
    .build()

private suspend fun fetchLiveYouTubeSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
    if (query.isBlank()) return@withContext emptyList()
    runCatching {
        val enc = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&hl=he&q=$enc"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            .build()
        liveSuggestClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use emptyList()
            val arr = JSONArray(resp.body?.string() ?: return@use emptyList())
            val suggestions = arr.optJSONArray(1) ?: return@use emptyList()
            buildList {
                for (i in 0 until suggestions.length().coerceAtMost(6)) {
                    val s = suggestions.optString(i).trim()
                    if (s.isNotBlank()) add(s)
                }
            }
        }
    }.getOrDefault(emptyList())
}

private data class HomeQuickTileData(
    val title: String,
    val artworkUrl: String = "",
    val trackId: String = "",
    val playlistObj: Playlist? = null,
    val progressFraction: Float? = null,
    val progressLabel: String = "",
    val onTap: () -> Unit
)

/**
 * Audio-First Resilient Artwork Loader:
 * - Caps downloaded image dimensions to targetSizePx so thumbnails NEVER compete with audio streaming bandwidth.
 * - Automatically falls back across 4 URL tiers (preferred -> raw -> hqdefault -> mqdefault) so missing thumbnails never stay blank.
 */
@Composable
fun ArtworkImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    trackId: String = "",
    targetSizePx: Int = 280
) {
    WorkoutPlayerGlobalAutoHost()
    ComedyClubGlobalAutoHost()
    MemesHubGlobalAutoHost()
    val context = LocalContext.current
    val offlineArtVer by OfflineArtworkStore.version.collectAsState()
    val turboPolicy by LowEndDeviceTurboBooster.policy.collectAsState()
    val effectiveSizePx = targetSizePx.coerceAtMost(turboPolicy.maxArtworkSizePx).coerceIn(96, 720)
    val candidates = remember(url, trackId, effectiveSizePx, offlineArtVer, turboPolicy.preferLightYoutubeThumbs) {
        val raw = url.trim().let {
            when {
                it.startsWith("//") -> "https:$it"
                it.startsWith("http://") -> it.replaceFirst("http://", "https://")
                else -> it
            }
        }
        val ytIdFromUrl = Regex("/vi/([A-Za-z0-9_-]{11})/").find(raw)?.groupValues?.get(1).orEmpty()
        val resolvedYtId = trackId.takeIf { it.length == 11 } ?: ytIdFromUrl
        val offlineLookupId = trackId.ifBlank { resolvedYtId }
        val localSavedArtUri = if (offlineLookupId.isNotBlank()) {
            OfflineArtworkStore.getLocalArtworkUri(context, offlineLookupId)
        } else null

        buildList {
            if (!localSavedArtUri.isNullOrBlank()) {
                add(localSavedArtUri)
            }
            if (raw.isNotBlank()) {
                val preferred = if (effectiveSizePx <= 200 || turboPolicy.preferLightYoutubeThumbs) {
                    raw.replace("/maxresdefault.jpg", "/hqdefault.jpg")
                        .replace(Regex("=w\\d+-h\\d+"), "=w${effectiveSizePx}-h${effectiveSizePx}")
                        .replace(Regex("=s\\d+"), "=s${effectiveSizePx}")
                } else {
                    upgradeArtworkUrlGlobal(raw)
                }
                add(preferred)
                if (raw != preferred) add(raw)
                if (preferred.contains("/maxresdefault.jpg")) {
                    add(preferred.replace("/maxresdefault.jpg", "/hqdefault.jpg"))
                }
            }
            if (resolvedYtId.length == 11) {
                add("https://i.ytimg.com/vi/$resolvedYtId/hqdefault.jpg")
                add("https://i.ytimg.com/vi/$resolvedYtId/mqdefault.jpg")
            }
        }.distinct().filter { it.isNotBlank() }
    }

    var attemptIdx by remember(url, trackId, offlineArtVer) { mutableIntStateOf(0) }
    val activeUrl = candidates.getOrNull(attemptIdx).orEmpty()

    if (activeUrl.isBlank()) {
        Box(modifier = modifier.clip(RoundedCornerShape(8.dp)).background(lgCardBg()), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MusicNote, contentDescription, tint = SpotifySubtle, modifier = Modifier.size(26.dp))
        }
        return
    }

    SubcomposeAsyncImage(
        model = ImageRequest.Builder(context)
            .data(activeUrl)
            .size(effectiveSizePx)
            .apply {
                if (turboPolicy.useRgb565Bitmaps) bitmapConfig(android.graphics.Bitmap.Config.RGB_565)
                if (turboPolicy.disableImageCrossfade) crossfade(false) else crossfade(140)
            }
            .build(),
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier.clip(RoundedCornerShape(8.dp)),
        loading = { Box(Modifier.fillMaxSize().background(lgCardBg())) },
        error = {
            if (attemptIdx + 1 < candidates.size) {
                LaunchedEffect(activeUrl) { attemptIdx++ }
                Box(Modifier.fillMaxSize().background(lgCardBg()))
            } else {
                Box(Modifier.fillMaxSize().background(lgCardBg()), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.MusicNote, null, tint = SpotifySubtle)
                }
            }
        }
    )
}

/**
 * Unified Playlist Cover Art supporting all Settings cover modes:
 * - Clean Spotify-exact vector icon covers for built-in virtual playlists (Liked, Offline, Local)
 * - CLASSIC (old style via AiPlaylistCoverArt)
 * - SPOTIFY_CLEAN (crisp full photo + Spotify accent bar)
 * - ARTIST_CUTOUT (artist cutout + graphic studio background)
 * - ORIGINAL_ART (raw artwork only)
 * Plus user-saved Studio/AI covers, COLLAGE, MINIMAL, and clean 56dp Compact Tiles.
 */
@Composable
fun ArtistPortraitCircle(
    artistName: String,
    portraitUrl: String,
    size: Dp = 84.dp,
    targetSizePx: Int = 220
) {
    val cleanUrl = portraitUrl.trim()
    if (cleanUrl.isNotBlank()) {
        ArtworkImage(
            url = cleanUrl,
            contentDescription = artistName,
            modifier = Modifier.size(size).clip(CircleShape),
            targetSizePx = targetSizePx
        )
    } else {
        Box(
            modifier = Modifier.size(size).clip(CircleShape).background(lgCardBg()),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Person,
                contentDescription = artistName,
                tint = SpotifySubtle.copy(alpha = 0.72f),
                modifier = Modifier.size(size * 0.44f)
            )
        }
    }
}

@Composable
fun EnhancedPlaylistCoverArt(
    playlist: Playlist,
    useAiCovers: Boolean = true,
    modifier: Modifier = Modifier,
    isCompactTile: Boolean = false,
    coverRefreshKey: Int = 0,
    settings: AppSettings? = null
) {
    val cornerRadius = if (isCompactTile) 6.dp else 10.dp
    when (playlist.id) {
        "virtual_liked" -> {
            Box(
                modifier = modifier
                    .clip(RoundedCornerShape(cornerRadius))
                    .background(Brush.linearGradient(listOf(Color(0xFF450AF5), Color(0xFF8E8EE5)))),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = playlist.name,
                    tint = Color.White,
                    modifier = Modifier.fillMaxSize(0.45f)
                )
            }
            return
        }
        "virtual_offline", "offline_backup" -> {
            Box(
                modifier = modifier
                    .clip(RoundedCornerShape(cornerRadius))
                    .background(Brush.linearGradient(listOf(omniBeatGlassGradientStop(Color(0xFF007A5E), isEnd = false), omniBeatGlassGradientStop(Color(0xFF004D40), isEnd = true)))),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DownloadDone,
                    contentDescription = playlist.name,
                    tint = Color.White,
                    modifier = Modifier.fillMaxSize(0.45f)
                )
            }
            return
        }
        "virtual_local" -> {
            Box(
                modifier = modifier
                    .clip(RoundedCornerShape(cornerRadius))
                    .background(Brush.linearGradient(listOf(Color(0xFF1E3264), Color(0xFF0F1B3D)))),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = playlist.name,
                    tint = Color.White,
                    modifier = Modifier.fillMaxSize(0.45f)
                )
            }
            return
        }
    }

    if (ProSavedPlaylistCoverImage(playlistId = playlist.id, modifier = modifier, cornerRadiusDp = if (isCompactTile) 6 else 10)) {
        return
    }

    if (playlist.hasRenderedCoverFile || isCompactTile) {
        SmartPlaylistArtwork(
            playlist = playlist,
            modifier = modifier,
            isCompactTile = isCompactTile,
            coverRefreshKey = coverRefreshKey,
            useAutoSpotifyCovers = useAiCovers,
            settings = settings
        )
        return
    }

    val mode = playlist.coverMode.uppercase()
    when {
        mode == "COLLAGE" && playlist.tracks.map { it.artworkUrl }.filter { it.isNotBlank() }.distinct().size >= 2 -> {
            val arts = remember(playlist.tracks) {
                val u = playlist.tracks.map { it.artworkUrl }.filter { it.isNotBlank() }.distinct()
                List(4) { i -> u[i % u.size] }
            }
            Column(modifier = modifier.clip(RoundedCornerShape(10.dp)).background(lgCardBg())) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    ArtworkImage(arts[0], null, Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(0.dp)), targetSizePx = 180)
                    ArtworkImage(arts[1], null, Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(0.dp)), targetSizePx = 180)
                }
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    ArtworkImage(arts[2], null, Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(0.dp)), targetSizePx = 180)
                    ArtworkImage(arts[3], null, Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(0.dp)), targetSizePx = 180)
                }
            }
        }

        mode == "MINIMAL" -> {
            val baseColor = Color(playlist.customCoverBgHex ?: 0xFF1DB954)
            Box(
                modifier = modifier.clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(listOf(baseColor, Color(0xFF141414)))),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(10.dp)) {
                    if (playlist.customCoverSticker.isNotBlank()) {
                        Text(playlist.customCoverSticker, fontSize = 30.sp)
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        text = playlist.customCoverText.ifBlank { playlist.name },
                        color = Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        else -> SmartPlaylistArtwork(
            playlist = playlist,
            modifier = modifier,
            isCompactTile = false,
            coverRefreshKey = coverRefreshKey,
            useAutoSpotifyCovers = useAiCovers,
            settings = settings
        )
    }
}

@Composable
fun PlaylistCoverBox(
    playlist: Playlist,
    modifier: Modifier = Modifier,
    useAiCovers: Boolean = true,
    coverRefreshKey: Int = 0,
    settings: AppSettings? = null
) {
    EnhancedPlaylistCoverArt(
        playlist = playlist,
        useAiCovers = useAiCovers,
        modifier = modifier,
        coverRefreshKey = coverRefreshKey,
        settings = settings
    )
}

@Composable
fun TrackRowItem(
    track: Track,
    isOffline: Boolean,
    isDownloading: Boolean,
    downloadPct: Int?,
    containerColor: Color = Color.Transparent,
    isPlayingCurrent: Boolean = false,
    isAudioPlaying: Boolean = false,
    indexNumber: Int? = null,
    isUnavailable: Boolean = false,
    showDownloadButton: Boolean = track.source != StreamSource.LOCAL,
    isEditOrderMode: Boolean = false,
    dragHandleModifier: Modifier = Modifier,
    isBeingDragged: Boolean = false,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onKeepSmartClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    onDownloadClick: () -> Unit,
    onMoreClick: () -> Unit,
    isLiked: Boolean = false,
    onLikeClick: (() -> Unit)? = null,
    onSwipeQueue: (() -> Unit)? = null,
    onSwipeSnooze: (() -> Unit)? = null,
    isInQueue: Boolean = false,
    onSwipeRemoveFromQueue: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val uxPrefs by SonifySmartPrefsStore.prefs.collectAsState()
    val playedEpisodeIds by PlayedEpisodesStore.playedIds.collectAsState()
    LaunchedEffect(Unit) {
        SonifySmartPrefsStore.ensureLoaded(context)
        PlayedEpisodesStore.ensureLoaded(context)
    }
    val isEpisodePlayed = track.isPodcastOrAudiobook && (track.id in playedEpisodeIds)

    val isLocal = track.source == StreamSource.LOCAL
    val swipeEnabled = !isEditOrderMode &&
        (uxPrefs.swipeRightAction != TrackSwipeAction.NONE || uxPrefs.swipeLeftAction != TrackSwipeAction.NONE) &&
        (onLikeClick != null || onSwipeQueue != null || onSwipeSnooze != null)

    val rowHaptic = LocalHapticFeedback.current
    val isRtlLayout = LocalLayoutDirection.current == LayoutDirection.Rtl

    var rawSwipePx by remember(track.id) { mutableFloatStateOf(0f) }
    var isSwipingHoriz by remember(track.id) { mutableStateOf(false) }
    var holdRemoveArmed by remember(track.id) { mutableStateOf(false) }
    val animatedSwipePx by animateFloatAsState(targetValue = rawSwipePx, label = "track_row_swipe")
    val displaySwipePx = if (isSwipingHoriz) rawSwipePx else animatedSwipePx

    val density = LocalDensity.current
    val swipeTriggerPx = remember(density) { with(density) { 64.dp.toPx() } }
    val swipeMaxPx = remember(density) { with(density) { 104.dp.toPx() } }

    val latestOnSwipeQueue by rememberUpdatedState(onSwipeQueue)
    val latestOnRemoveFromQueue by rememberUpdatedState(onSwipeRemoveFromQueue)
    val latestIsInQueue by rememberUpdatedState(isInQueue)
    val latestIsLiked by rememberUpdatedState(isLiked)
    val latestOnLikeClick by rememberUpdatedState(onLikeClick)
    val latestOnDownloadClick by rememberUpdatedState(onDownloadClick)
    val latestOnSwipeSnooze by rememberUpdatedState(onSwipeSnooze)

    val activeHoldRemoveDir = when {
        isSwipingHoriz && rawSwipePx >= swipeTriggerPx && (
            (uxPrefs.swipeRightAction == TrackSwipeAction.ADD_TO_QUEUE && isInQueue && onSwipeRemoveFromQueue != null) ||
                (uxPrefs.swipeRightAction == TrackSwipeAction.TOGGLE_LIKE && isLiked && onLikeClick != null)
            ) -> 1
        isSwipingHoriz && rawSwipePx <= -swipeTriggerPx && (
            (uxPrefs.swipeLeftAction == TrackSwipeAction.ADD_TO_QUEUE && isInQueue && onSwipeRemoveFromQueue != null) ||
                (uxPrefs.swipeLeftAction == TrackSwipeAction.TOGGLE_LIKE && isLiked && onLikeClick != null)
            ) -> -1
        else -> 0
    }

    LaunchedEffect(activeHoldRemoveDir, track.id) {
        if (activeHoldRemoveDir == 0) {
            holdRemoveArmed = false
            return@LaunchedEffect
        }
        delay(650L)
        holdRemoveArmed = true
        rowHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun executeSwipeAction(action: TrackSwipeAction, removeInstead: Boolean = false) {
        when (action) {
            TrackSwipeAction.NONE -> Unit
            TrackSwipeAction.ADD_TO_QUEUE -> {
                if (removeInstead && latestIsInQueue && latestOnRemoveFromQueue != null) {
                    latestOnRemoveFromQueue?.invoke()
                } else {
                    latestOnSwipeQueue?.invoke()
                }
            }
            TrackSwipeAction.TOGGLE_LIKE -> {
                // Quick swipe ONLY adds to Liked Songs (never alternates back and forth!);
                // Removing an already-liked song requires holding the swipe open until red "Remove" arms.
                if (!latestIsLiked) {
                    latestOnLikeClick?.invoke()
                } else if (removeInstead) {
                    latestOnLikeClick?.invoke()
                }
            }
            TrackSwipeAction.DOWNLOAD_OFFLINE -> if (!isLocal) latestOnDownloadClick()
            TrackSwipeAction.SNOOZE_30D -> latestOnSwipeSnooze?.invoke()
        }
    }

    val swipeMod = if (swipeEnabled) {
        Modifier.pointerInput(track.id, uxPrefs.swipeRightAction, uxPrefs.swipeLeftAction) {
            detectHorizontalDragGestures(
                onDragStart = {
                    isSwipingHoriz = true
                    holdRemoveArmed = false
                },
                onHorizontalDrag = { _, dragAmount ->
                    rawSwipePx = (rawSwipePx + dragAmount).coerceIn(-swipeMaxPx, swipeMaxPx)
                },
                onDragEnd = {
                    val committed = rawSwipePx
                    val shouldRemove = holdRemoveArmed
                    isSwipingHoriz = false
                    holdRemoveArmed = false
                    rawSwipePx = 0f
                    if (committed >= swipeTriggerPx) {
                        executeSwipeAction(uxPrefs.swipeRightAction, removeInstead = shouldRemove)
                    } else if (committed <= -swipeTriggerPx) {
                        executeSwipeAction(uxPrefs.swipeLeftAction, removeInstead = shouldRemove)
                    }
                },
                onDragCancel = {
                    isSwipingHoriz = false
                    holdRemoveArmed = false
                    rawSwipePx = 0f
                }
            )
        }
    } else Modifier

    Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))) {
        if (swipeEnabled && kotlin.math.abs(displaySwipePx) > 8f) {
            val activeAction = if (displaySwipePx > 0f) uxPrefs.swipeRightAction else uxPrefs.swipeLeftAction
            if (activeAction != TrackSwipeAction.NONE) {
                val isQueueRemoveVisual = activeAction == TrackSwipeAction.ADD_TO_QUEUE && holdRemoveArmed
                val isLikeRemoveVisual = activeAction == TrackSwipeAction.TOGGLE_LIKE && isLiked && holdRemoveArmed
                val isAlreadyLikedSafe = activeAction == TrackSwipeAction.TOGGLE_LIKE && isLiked && !holdRemoveArmed
                val isDestructive = activeAction == TrackSwipeAction.SNOOZE_30D || isQueueRemoveVisual || isLikeRemoveVisual
                val revealOnLeftEdge = displaySwipePx > 0f
                val revealAlign = if (isRtlLayout) {
                    if (revealOnLeftEdge) Alignment.CenterEnd else Alignment.CenterStart
                } else {
                    if (revealOnLeftEdge) Alignment.CenterStart else Alignment.CenterEnd
                }
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            if (isDestructive) Color(0xFF5A1E24)
                            else lgHighlightTint()
                        )
                        .padding(horizontal = 16.dp),
                    contentAlignment = revealAlign
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                isQueueRemoveVisual || isLikeRemoveVisual -> Icons.Rounded.RemoveCircleOutline
                                isAlreadyLikedSafe -> Icons.Rounded.Check
                                else -> activeAction.icon
                            },
                            contentDescription = null,
                            tint = if (isDestructive) Color(0xFFFF8A80) else lgAccent(),
                            modifier = Modifier.size(22.dp)
                        )
                        when {
                            activeAction == TrackSwipeAction.ADD_TO_QUEUE && isInQueue -> {
                                Text(
                                    text = if (isQueueRemoveVisual) {
                                        if (isRtlLayout) "הסר" else "Remove"
                                    } else {
                                        "+1"
                                    },
                                    color = if (isQueueRemoveVisual) Color(0xFFFF8A80) else lgAccent(),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1
                                )
                            }
                            activeAction == TrackSwipeAction.TOGGLE_LIKE && isLiked -> {
                                Text(
                                    text = if (isLikeRemoveVisual) {
                                        if (isRtlLayout) "הסר" else "Remove"
                                    } else {
                                        if (isRtlLayout) "באהובים ✓" else "Liked ✓"
                                    },
                                    color = if (isLikeRemoveVisual) Color(0xFFFF8A80) else lgAccent(),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

    val lgRow = LocalLiquidGlass.current
    val rowOnLongClick: (() -> Unit)? = if (!isEditOrderMode) {
        {
            rowHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onMoreClick()
        }
    } else null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(swipeMod)
            .graphicsLayer { translationX = displaySwipePx }
            .then(
                if (lgRow.isActive) {
                    Modifier
                        .padding(vertical = 3.dp)
                        .liquidGlassCard(
                            cornerRadius = 16.dp,
                            tintColor = if (isPlayingCurrent) lgAccent() else Color.White,
                            tintStrength = if (isPlayingCurrent) 0.26f else 0.06f,
                            activeGlow = isPlayingCurrent
                        )
                        .alpha(if (isUnavailable) 0.42f else 1f)
                        .clip(RoundedCornerShape(16.dp))
                        .combinedClickable(onClick = onClick, onLongClick = rowOnLongClick)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isBeingDragged) lgCardBg() else containerColor)
                        .alpha(if (isUnavailable) 0.42f else 1f)
                        .combinedClickable(onClick = onClick, onLongClick = rowOnLongClick)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                }
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isEditOrderMode) {
            Box(
                modifier = dragHandleModifier.size(38.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.DragHandle,
                    contentDescription = "Drag",
                    tint = if (isBeingDragged) lgAccent() else SpotifySubtle,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(4.dp))
        } else if (indexNumber != null) {
            Box(modifier = Modifier.width(26.dp), contentAlignment = Alignment.Center) {
                if (isPlayingCurrent) {
                    SpotifyPlayingBars(isPlaying = isAudioPlaying, color = lgAccent(), size = 14.dp)
                } else {
                    Text("$indexNumber", color = SpotifySubtle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.width(6.dp))
        }

        Box(modifier = Modifier.size(50.dp)) {
            ArtworkImage(track.artworkUrl, track.title, Modifier.fillMaxSize(), trackId = track.id, targetSizePx = 160)
            if (isPlayingCurrent && indexNumber == null) {
                Box(
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    SpotifyPlayingBars(isPlaying = isAudioPlaying, color = lgAccent(), size = 16.dp)
                }
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (track.isSmartInjected) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = lgAccent(), modifier = Modifier.size(13.dp).padding(end = 4.dp))
                }
                Text(
                    text = track.title,
                    color = if (isPlayingCurrent) lgAccent() else SpotifyWhite,
                    fontSize = 14.5.sp,
                    fontWeight = if (isPlayingCurrent) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isOffline && !isLocal) {
                    Box(
                        modifier = Modifier.padding(end = 5.dp).size(13.dp).clip(CircleShape).background(lgAccent()),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.ArrowDownward, null, tint = Color.Black, modifier = Modifier.size(9.dp))
                    }
                }
                if (track.isExplicit) {
                    Box(
                        modifier = Modifier.padding(end = 5.dp).clip(RoundedCornerShape(3.dp))
                            .background(SpotifySubtle.copy(alpha = 0.8f)).padding(horizontal = 3.5.dp, vertical = 0.5.dp)
                    ) { Text("E", color = Color.Black, fontSize = 8.5.sp, fontWeight = FontWeight.Black) }
                }
                if (isEpisodePlayed) {
                    Row(
                        modifier = Modifier
                            .padding(end = 5.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(lgAccent().copy(alpha = 0.20f))
                            .padding(horizontal = 4.5.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Check, null, tint = lgAccent(), modifier = Modifier.size(10.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(
                            text = if (LocalLayoutDirection.current == LayoutDirection.Ltr) "Played" else "נשמע",
                            color = lgAccent(),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
                val durStr = if (track.durationMs > 0) " • ${formatTrackDuration(track.durationMs)}" else ""
                Text(
                    text = "${track.artist}$durStr",
                    color = if (isEpisodePlayed) SpotifyMuted else SpotifySubtle,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isEditOrderMode) {
            if (onRemoveFromPlaylist != null) {
                IconButton(onClick = onRemoveFromPlaylist, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, "Remove", tint = Color(0xFFFF6B6B), modifier = Modifier.size(20.dp))
                }
            }
        } else {
            if (track.isSmartInjected && onKeepSmartClick != null) {
                Box(
                    modifier = Modifier.padding(end = 4.dp).clip(RoundedCornerShape(50))
                        .background(lgAccent().copy(alpha = 0.18f))
                        .clickable { onKeepSmartClick() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text("+ שמור", color = lgAccent(), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (uxPrefs.showDirectLikeOnRows && onLikeClick != null) {
                IconButton(onClick = onLikeClick, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = SonifySmartPrefsStore.likeIconVector(isLiked, uxPrefs.likeIconStyle),
                        contentDescription = "Like",
                        tint = if (isLiked) lgAccent() else SpotifySubtle,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            if (showDownloadButton && !isLocal) {
                SpotifyDownloadRingButton(
                    isOffline = isOffline,
                    isDownloading = isDownloading,
                    progressPct = downloadPct,
                    onClick = onDownloadClick,
                    size = 21.dp,
                    idleTint = SpotifySubtle
                )
            }

            IconButton(onClick = onMoreClick, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.MoreVert, "More", tint = SpotifySubtle, modifier = Modifier.size(19.dp))
            }
        }
    }
    }
}

private fun formatTrackDuration(ms: Long): String {
    val sec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(sec / 60, sec % 60)
}

// =====================================================================
// 1. INFINITE AI HOME SCREEN (Persistent Podcast Progress Bar + Community Taste + Recent Artists)
// =====================================================================
@Composable
fun HomeScreen(state: UiState, vm: AppViewModel) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val scrollTopEvent by TabScrollToTopBus.events.collectAsState()
    LaunchedEffect(scrollTopEvent) {
        if (scrollTopEvent?.first == MainTab.HOME) {
            runCatching { listState.animateScrollToItem(0) }
        }
    }
    var showAudioAuraSheet by remember { mutableStateOf(false) }
    var showWhatsNewBellSheet by remember { mutableStateOf(false) }

    val smartAutoMixes = remember(state.recentTracks, state.likedTracks, state.stats.trackPlayCounts, isEn) {
        listOfNotNull(
            SmartAutoPlaylistsEngine.buildOnRepeatPlaylist(state, isEn),
            SmartAutoPlaylistsEngine.buildRepeatRewindPlaylist(context, state, isEn)
        )
    }

    val combinedMadeForYou = remember(smartAutoMixes, state.homeMixPlaylists, state.homeFilter) {
        val autoPart = if (state.homeFilter == HomeFilter.PODCASTS || state.homeFilter == HomeFilter.AUDIOBOOKS) emptyList() else smartAutoMixes
        (autoPart + state.homeMixPlaylists).distinctBy { it.id }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 4 && lastVisible >= total - 3
        }
    }
    LaunchedEffect(shouldLoadMore, state.isLoadingHome, state.infiniteSections.size) {
        if (shouldLoadMore && state.settings.infiniteAiHome && !state.settings.offlineMode) {
            vm.loadMoreHomeContent()
        }
    }

    val nonEmptyInfiniteSections = remember(state.infiniteSections) {
        state.infiniteSections.filter {
            it.playlists.isNotEmpty() || it.remotePlaylists.isNotEmpty() || it.tracks.isNotEmpty()
        }
    }

    // Auto pre-stream top visible Home songs in background so tapping any recommended song starts in ~0ms!
    LaunchedEffect(state.trendingSongs, state.communityTasteTracks, state.settings.offlineMode, state.settings.dataSaver) {
        if (!state.settings.offlineMode && !state.settings.dataSaver && state.settings.streamSource == StreamSource.YOUTUBE) {
            val homeCandidates = (state.trendingSongs.take(6) + state.communityTasteTracks.take(4))
                .filter { it.source == StreamSource.YOUTUBE && it.id.length == 11 }
                .map { it.id }
                .distinct()
            if (homeCandidates.isNotEmpty()) {
                delay(450L)
                val prefKbps = vm.repo.effectiveQuality(state.settings, forDownload = false).kbps.coerceIn(48, 320)
                InnerTubeTurboStreamEngine.prewarmBrowseTracks(
                    context = context,
                    videoIds = homeCandidates,
                    preferredKbps = prefKbps,
                    offlineIds = state.offlineTrackIds,
                    maxTracks = 8,
                    dataSaver = state.settings.dataSaver
                )
            }
        }
    }

    val lg = LocalLiquidGlass.current
    Box(modifier = Modifier.fillMaxSize().background(if (lg.isActive) Color(0xFF06080D) else SpotifyBlack)) {
        if (lg.isActive) {
            LiquidGlassAmbientBackdrop(accentColor = Color(state.dynamicAccentColor))
        }
    SonifyPullToRefreshContainer(
        isRefreshing = state.isLoadingHome,
        onRefresh = { vm.refreshHomeContent(forceRefresh = true) },
        isEn = isEn,
        modifier = Modifier.fillMaxSize()
    ) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(bottom = 165.dp)
    ) {
        item(key = "home_header") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val uiAccent = lgAccent()
                val uiSecondary = lgSecondary()
                val onUiAccent = lgOnAccent()
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .then(
                            if (lg.isActive) {
                                Modifier
                                    .background(Brush.linearGradient(listOf(uiAccent, uiSecondary)))
                                    .border(1.dp, Color.White.copy(alpha = 0.52f), CircleShape)
                            } else {
                                Modifier.background(lgAccent())
                            }
                        )
                        .lgPress(cornerRadius = 50.dp, pressedScale = 0.90f) { vm.setShowStatsSheet(true) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        state.settings.jamUserDisplayName.firstOrNull()?.uppercase() ?: "O",
                        color = if (lg.isActive) Color.White else onUiAccent, fontWeight = FontWeight.Black, fontSize = 15.sp
                    )
                }
                Spacer(Modifier.width(10.dp))
                if (lg.isActive) {
                    LiquidGlassSegmentedBar(
                        items = HomeFilter.entries.toList(),
                        selectedItem = state.homeFilter,
                        labelFor = { it.label(isEn) },
                        onSelect = { vm.setHomeFilter(it) },
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                } else {
                    LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(HomeFilter.entries) { filter ->
                            val sel = state.homeFilter == filter
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(50))
                                    .background(if (sel) lgAccent() else lgCardBg())
                                    .lgPress { vm.setHomeFilter(filter) }
                                    .padding(horizontal = 14.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    filter.label(isEn),
                                    color = if (sel) Color.Black else SpotifyWhite,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.then(
                        if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 50.dp, tintStrength = 0.28f).padding(horizontal = 4.dp, vertical = 2.dp)
                        else Modifier
                    ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showAudioAuraSheet = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.AutoAwesome, "Audio Aura", tint = if (lg.isActive) lg.resolvedAccent else lgAccent(), modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = { showWhatsNewBellSheet = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.NotificationsNone, str.t("מה חדש", "What's New"), tint = SpotifyWhite, modifier = Modifier.size(21.dp))
                    }
                    IconButton(onClick = { vm.setShowHistorySheet(true) }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.History, str.listeningHistory, tint = SpotifyWhite, modifier = Modifier.size(21.dp))
                    }
                    Box(contentAlignment = Alignment.TopEnd) {
                        val totalUnreadChat = state.unreadChatCounts.values.sum()
                        IconButton(onClick = { vm.setShowMessagesSheet(true) }, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Rounded.ChatBubbleOutline,
                                str.messagesAndFriends,
                                tint = if (totalUnreadChat > 0) lgAccent() else SpotifyWhite,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        if (totalUnreadChat > 0) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 2.dp, end = 2.dp)
                                    .size(15.dp)
                                    .clip(CircleShape)
                                    .background(lgAccent()),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (totalUnreadChat > 9) "9+" else "$totalUnreadChat",
                                    color = Color.Black,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                        }
                    }
                    IconButton(onClick = { vm.setShowSettings(true) }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Settings, str.settings, tint = SpotifyWhite, modifier = Modifier.size(21.dp))
                    }
                }
            }
        }

        if (state.settings.offlineMode) {
            item(key = "home_offline_banner") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .then(if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 18.dp, tintColor = lgAccent(), tintStrength = 0.45f, activeGlow = true) else Modifier),
                    shape = RoundedCornerShape(if (lg.isActive) 18.dp else 12.dp),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgHighlightTint())
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.CloudOff, null, tint = lgAccent(), modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(str.t("מצב אופליין פעיל", "Offline Mode Active"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(str.t("מציג רק שירים שהורדו וקבצי מכשיר • קליפים חסומים", "Downloaded & local audio only • videos disabled"), color = SpotifySubtle, fontSize = 11.5.sp)
                            }
                        }
                        TextButton(onClick = { vm.updateSettings(state.settings.copy(offlineMode = false)) }) {
                            Text(str.t("חזור לאונליין", "Go Online"), color = lgAccent(), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        item(key = "home_time_greeting") {
            val greeting = remember(isEn, state.settings.jamUserDisplayName) {
                val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                val base = when (hour) {
                    in 5..11 -> if (isEn) "Good morning" else "בוקר טוב"
                    in 12..16 -> if (isEn) "Good afternoon" else "צהריים טובים"
                    in 17..20 -> if (isEn) "Good evening" else "ערב טוב"
                    else -> if (isEn) "Good night" else "לילה טוב"
                }
                val cleanName = state.settings.jamUserDisplayName.trim()
                if (cleanName.isNotBlank() && !cleanName.equals("OmniBeat", ignoreCase = true) && !cleanName.equals("User", ignoreCase = true)) {
                    "$base, $cleanName"
                } else base
            }
            Text(
                text = greeting,
                color = SpotifyWhite,
                fontSize = 23.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 2.dp, bottom = 8.dp)
            )
        }

        // Top 2-Column Quick Access Grid: Liked Songs + Recent Podcasts (Persistent Green Progress Bar ONLY on Podcasts!) + Recent Playlists & Mixes
        item(key = "quick_grid") {
            val quickTiles = buildList {
                add(
                    HomeQuickTileData(
                        title = str.likedSongs,
                        artworkUrl = state.likedTracks.firstOrNull()?.artworkUrl ?: "",
                        playlistObj = Playlist("virtual_liked", str.likedSongs, "OmniBeat", customCoverBgHex = 0xFF503750, aiStyleTag = "LIKED"),
                        onTap = { vm.openLikedSongsPlaylist() }
                    )
                )

                val addedPlaylistIds = mutableSetOf("virtual_liked")
                val addedTrackIds = mutableSetOf<String>()

                // Recently played Podcast episodes appear with persistent Spotify-style green progress bar
                state.recentTracks
                    .filter { it.isPodcast }
                    .take(2)
                    .forEach { pod ->
                        if (size >= 8) return@forEach
                        addedTrackIds.add(pod.id)
                        val isCurrentPod = state.currentTrack?.id == pod.id
                        val effDur = if (isCurrentPod) state.durationMs.coerceAtLeast(pod.durationMs) else pod.durationMs
                        val savedPosMs = if (isCurrentPod) state.positionMs else (state.podcastProgressMap[pod.id] ?: 0L)
                        val podProgress = if (effDur > 0L && savedPosMs > 0L) {
                            (savedPosMs.toFloat() / effDur.toFloat()).coerceIn(0.04f, 1f)
                        } else null
                        add(
                            HomeQuickTileData(
                                title = pod.title,
                                artworkUrl = pod.artworkUrl,
                                trackId = pod.id,
                                progressFraction = podProgress,
                                onTap = {
                                    vm.playTrack(
                                        pod,
                                        state.recentTracks.filter { it.isPodcast },
                                        startAtMs = savedPosMs
                                    )
                                }
                            )
                        )
                    }

                state.recentPlaylists.forEach { entry ->
                    if (size >= 8) return@forEach
                    if (entry.playlistId in addedPlaylistIds) return@forEach
                    addedPlaylistIds.add(entry.playlistId)
                    val matchedPl = state.playlists.firstOrNull { it.id == entry.playlistId }
                        ?: state.homeMixPlaylists.firstOrNull { it.id == entry.playlistId }
                    val isPodcastPl = matchedPl?.isPodcastPlaylist == true ||
                        entry.playlistId.startsWith("pod_") ||
                        entry.creator.equals("Podcasts", true) ||
                        entry.name.contains("פודקאסט") ||
                        entry.name.contains("podcast", true)
                    add(
                        HomeQuickTileData(
                            title = entry.name,
                            artworkUrl = entry.coverUrl,
                            playlistObj = matchedPl,
                            progressFraction = if (isPodcastPl && entry.totalTracks > 0) entry.progressFraction else null,
                            progressLabel = if (isPodcastPl && entry.totalTracks > 0) "${entry.listenedTrackIds.size.coerceAtLeast(1)}/${entry.totalTracks}" else "",
                            onTap = { vm.openRecentPlaylistEntry(entry) }
                        )
                    )
                }

                if (size < 8 && state.offlineTrackIds.isNotEmpty() && "virtual_offline" !in addedPlaylistIds) {
                    addedPlaylistIds.add("virtual_offline")
                    add(
                        HomeQuickTileData(
                            title = str.offlineDownloads,
                            playlistObj = Playlist("virtual_offline", str.offlineDownloads, "OmniBeat", customCoverBgHex = 0xFF007A5E, aiStyleTag = "OFFLINE"),
                            onTap = { vm.openOfflineDownloadsPlaylist() }
                        )
                    )
                }
                if (size < 8 && state.localAudioTracks.isNotEmpty() && "virtual_local" !in addedPlaylistIds) {
                    addedPlaylistIds.add("virtual_local")
                    add(
                        HomeQuickTileData(
                            title = str.t("קבצי המכשיר", "Device Audio"),
                            artworkUrl = state.localAudioTracks.firstOrNull()?.artworkUrl ?: "",
                            playlistObj = Playlist("virtual_local", str.t("קבצי המכשיר", "Device Audio"), "Device", customCoverBgHex = 0xFF1E3264, aiStyleTag = "LOCAL"),
                            onTap = { vm.openLocalFilesPlaylist() }
                        )
                    )
                }
                state.homeMixPlaylists.forEach { pl ->
                    if (size >= 8) return@forEach
                    if (pl.id !in addedPlaylistIds) {
                        addedPlaylistIds.add(pl.id)
                        add(HomeQuickTileData(title = pl.name, artworkUrl = pl.coverUrl, playlistObj = pl, onTap = { vm.openPlaylist(pl) }))
                    }
                }
                if (!state.settings.offlineMode) {
                    state.recentTracks.forEach { trk ->
                        if (size >= 8) return@forEach
                        if (trk.id in addedTrackIds) return@forEach
                        addedTrackIds.add(trk.id)
                        add(HomeQuickTileData(title = trk.title, artworkUrl = trk.artworkUrl, trackId = trk.id, onTap = { vm.playTrack(trk, state.recentTracks) }))
                    }
                }
            }.take(8)

            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                quickTiles.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        pair.forEach { tile ->
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(if (lg.isActive) 62.dp else 58.dp)
                                    .then(
                                        if (lg.isActive) {
                                            Modifier
                                                .liquidGlassCard(cornerRadius = 18.dp)
                                                .lgPress(cornerRadius = 18.dp, pressedScale = 0.95f, onClick = tile.onTap)
                                                .padding(start = 5.dp, end = 4.dp)
                                        } else {
                                            Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(lgCardBg())
                                                .lgPress(pressedScale = 0.96f, onClick = tile.onTap)
                                        }
                                    ),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val tileArtMod = if (lg.isActive) {
                                    Modifier.size(50.dp).clip(RoundedCornerShape(13.dp))
                                } else {
                                    Modifier.size(58.dp)
                                }
                                if (tile.playlistObj != null) {
                                    EnhancedPlaylistCoverArt(
                                        playlist = tile.playlistObj,
                                        useAiCovers = state.settings.aiUniqueCovers,
                                        modifier = tileArtMod,
                                        isCompactTile = true,
                                        coverRefreshKey = state.coverRefreshKey,
                                        settings = state.settings
                                    )
                                } else {
                                    ArtworkImage(tile.artworkUrl, tile.title, tileArtMod, trackId = tile.trackId, targetSizePx = 160)
                                }
                                Column(
                                    modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalArrangement = if (tile.progressFraction != null) Arrangement.SpaceBetween else Arrangement.Center
                                ) {
                                    Text(
                                        text = tile.title,
                                        color = SpotifyWhite,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        lineHeight = 14.sp,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    tile.progressFraction?.let { prog ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            LinearProgressIndicator(
                                                progress = { prog },
                                                modifier = Modifier.weight(1f).height(3.5.dp).clip(RoundedCornerShape(50)),
                                                color = lgAccent(),
                                                trackColor = Color.White.copy(alpha = 0.16f)
                                            )
                                            if (tile.progressLabel.isNotBlank()) {
                                                Text(
                                                    text = tile.progressLabel,
                                                    color = SpotifySubtle,
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        item(key = "daylist_dj") {
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                state.daylistPlaylist?.let { dl ->
                    Card(
                        onClick = { vm.openPlaylist(dl) },
                        modifier = Modifier
                            .weight(1.35f)
                            .height(92.dp)
                            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp, tintStrength = 0.22f) else Modifier),
                        shape = RoundedCornerShape(if (lg.isActive) 18.dp else 12.dp),
                        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())
                    ) {
                        Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            EnhancedPlaylistCoverArt(
                                playlist = dl,
                                useAiCovers = state.settings.aiUniqueCovers,
                                modifier = Modifier.size(92.dp),
                                isCompactTile = true,
                                coverRefreshKey = state.coverRefreshKey,
                                settings = state.settings
                            )
                            Column(modifier = Modifier.padding(10.dp).weight(1f)) {
                                Text("DAYLIST", color = if (lg.isActive) lg.resolvedAccent else lgAccent(), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                                Text(dl.name, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                Card(
                    onClick = { vm.startAiDj() },
                    modifier = Modifier
                        .weight(1f)
                        .height(92.dp)
                        .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp, tintColor = Color(0xFF16354A), tintStrength = 0.45f, activeGlow = true) else Modifier),
                    shape = RoundedCornerShape(if (lg.isActive) 18.dp else 12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent)
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize()
                            .background(
                                if (lg.isActive) {
                                    Brush.linearGradient(
                                        listOf(
                                            lg.resolvedAccent.copy(alpha = 0.42f),
                                            Color(0xFF2855B8).copy(alpha = 0.55f),
                                            Color(0xFF162038).copy(alpha = 0.72f)
                                        )
                                    )
                                } else {
                                    Brush.linearGradient(listOf(omniBeatGlassGradientStop(Color(0xFF1DB954), isEnd = false), Color(0xFF0D47A1)))
                                }
                            )
                            .padding(12.dp)
                    ) {
                        Column(modifier = Modifier.align(Alignment.BottomStart)) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.height(4.dp))
                            Text("AI DJ", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                            Text(str.t("בחר סגנון וקול", "Pick Style & Voice"), color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // Community Taste Engine from YouTube Music ("אנשים בטעם שלך אהבו")
        if (state.communityTasteTracks.isNotEmpty() && !state.settings.offlineMode && state.homeFilter != HomeFilter.PODCASTS && state.homeFilter != HomeFilter.AUDIOBOOKS) {
            item(key = "home_community_taste") {
                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = str.t("אנשים בטעם שלך אהבו", "People With Your Taste Loved"),
                            color = SpotifyWhite,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = str.t("נשלף מקהילת YouTube Music לפי ההאזנות שלך", "Curated from YouTube Music listeners like you"),
                            color = SpotifySubtle,
                            fontSize = 11.5.sp
                        )
                    }
                    TextButton(onClick = { vm.playTrack(state.communityTasteTracks.first(), state.communityTasteTracks) }) {
                        Text(str.t("הפעל הכל", "Play All"), color = if (lg.isActive) lg.resolvedAccent else lgAccent(), fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(state.communityTasteTracks.filter { state.settings.allowExplicit || !it.isExplicit }.take(14), key = { "comm_${it.id}" }) { trk ->
                        Column(
                            modifier = Modifier
                                .width(if (lg.isActive) 148.dp else 136.dp)
                                .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier)
                                .lgPress(cornerRadius = 20.dp) {
                                    vm.playTrack(trk, state.communityTasteTracks)
                                }
                                .then(if (lg.isActive) Modifier.padding(8.dp) else Modifier)
                        ) {
                            Box(modifier = Modifier.size(if (lg.isActive) 132.dp else 136.dp).then(if (lg.isActive) Modifier.clip(RoundedCornerShape(14.dp)) else Modifier)) {
                                ArtworkImage(trk.artworkUrl, trk.title, Modifier.fillMaxSize(), trackId = trk.id, targetSizePx = 240)
                                if (state.currentTrack?.id == trk.id) {
                                    Box(
                                        modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).size(28.dp)
                                            .clip(CircleShape).background(lgAccent()),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        SpotifyPlayingBars(isPlaying = state.isPlaying, color = lgOnAccent(), size = 14.dp)
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(trk.title, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(trk.artist, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        // Community Taste Playlists from YouTube Music ("פלייליסטים שאנשים בטעם שלך אהבו")
        if (state.communityTastePlaylists.isNotEmpty() && !state.settings.offlineMode && state.homeFilter != HomeFilter.PODCASTS && state.homeFilter != HomeFilter.AUDIOBOOKS) {
            item(key = "home_community_playlists") {
                Spacer(Modifier.height(20.dp))
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(
                        text = str.t("פלייליסטים שאנשים בטעם שלך אהבו", "Playlists Listeners Like You Loved"),
                        color = SpotifyWhite,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = str.t("פלייליסטים מ-YouTube Music שנבחרו ע״י AI לפי הטעם שלך", "AI-ranked YouTube Music community playlists for your taste"),
                        color = SpotifySubtle,
                        fontSize = 11.5.sp
                    )
                }
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(state.communityTastePlaylists, key = { "commpl_${it.id}" }) { rp ->
                        Column(
                            modifier = Modifier
                                .width(if (lg.isActive) 156.dp else 148.dp)
                                .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier)
                                .lgPress(cornerRadius = 20.dp) { vm.openRemotePlaylist(rp) }
                                .then(if (lg.isActive) Modifier.padding(8.dp) else Modifier)
                        ) {
                            ArtworkImage(rp.artworkUrl, rp.title, Modifier.size(if (lg.isActive) 140.dp else 148.dp).then(if (lg.isActive) Modifier.clip(RoundedCornerShape(14.dp)) else Modifier), targetSizePx = 260)
                            Spacer(Modifier.height(6.dp))
                            Text(rp.title, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(rp.subtitle, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        if (state.settings.showRecentlyPlayedArtists && state.homeFilter != HomeFilter.PODCASTS && state.homeFilter != HomeFilter.AUDIOBOOKS) {
            item(key = "recent_artists_shelf") {
                val recentArtists = remember(state.recentTracks) {
                    state.recentTracks
                        .filter {
                            !it.isPodcastOrAudiobook &&
                                it.source != StreamSource.LOCAL &&
                                it.artist.isNotBlank() &&
                                !it.artist.equals("YouTube", true) &&
                                !it.artist.contains("unknown", true) &&
                                it.artist != "אמן לא ידוע" &&
                                it.artist != "אמן"
                        }
                        .distinctBy { it.artist.lowercase().trim() }
                        .take(10)
                }
                val recentArtistNames = remember(recentArtists) { recentArtists.map { it.artist } }
                LaunchedEffect(recentArtistNames) {
                    if (recentArtistNames.isNotEmpty()) vm.prefetchArtistPhotos(recentArtistNames)
                }
                if (recentArtists.isNotEmpty()) {
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = str.t("אמנים שהושמעו לאחרונה", "Recently Played Artists"),
                        color = SpotifyWhite,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(recentArtists, key = { "ra_${it.artist}" }) { trk ->
                            val realPhotoUrl = vm.getArtistPortraitFromState(trk.artist, state)
                            Column(
                                modifier = Modifier.width(88.dp).lgPress { vm.openArtistPage(trk.artist, realPhotoUrl) },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                ArtistPortraitCircle(
                                    artistName = trk.artist,
                                    portraitUrl = realPhotoUrl,
                                    size = 84.dp,
                                    targetSizePx = 220
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = trk.artist,
                                    color = SpotifyWhite,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        if (state.isLoadingHome) {
            item(key = "home_loading") {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    SpotifyMelodyDots(isPlaying = true, tint = lgAccent(), dotSize = 11.dp)
                }
            }
        }

        if (combinedMadeForYou.isNotEmpty()) {
            item(key = "made_for_you") {
                Spacer(Modifier.height(20.dp))
                Text(str.madeForYou, color = SpotifyWhite, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(10.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(combinedMadeForYou, key = { it.id }) { pl ->
                        Column(
                            modifier = Modifier
                                .width(if (lg.isActive) 158.dp else 148.dp)
                                .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier)
                                .lgPress(cornerRadius = 20.dp) { vm.openPlaylist(pl) }
                                .then(if (lg.isActive) Modifier.padding(8.dp) else Modifier)
                        ) {
                            EnhancedPlaylistCoverArt(
                                playlist = pl,
                                useAiCovers = state.settings.aiUniqueCovers,
                                modifier = Modifier.size(if (lg.isActive) 142.dp else 148.dp).then(if (lg.isActive) Modifier.clip(RoundedCornerShape(14.dp)) else Modifier),
                                coverRefreshKey = state.coverRefreshKey,
                                settings = state.settings
                            )
                            Spacer(Modifier.height(7.dp))
                            Text(pl.name, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(pl.countLabel(str), color = SpotifySubtle, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        if (state.readyYoutubePlaylists.isNotEmpty() && state.settings.showYoutubePlaylistsHome && !state.settings.offlineMode) {
            item(key = "yt_ready_playlists") {
                Spacer(Modifier.height(22.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(str.readyYtPlaylists, color = SpotifyWhite, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                    Text("YouTube Music", color = lgAccent(), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(state.readyYoutubePlaylists, key = { it.id }) { rp ->
                        Column(
                            modifier = Modifier
                                .width(if (lg.isActive) 156.dp else 146.dp)
                                .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier)
                                .lgPress(cornerRadius = 20.dp) { vm.openRemotePlaylist(rp) }
                                .then(if (lg.isActive) Modifier.padding(8.dp) else Modifier)
                        ) {
                            ArtworkImage(rp.artworkUrl, rp.title, Modifier.size(if (lg.isActive) 140.dp else 146.dp).then(if (lg.isActive) Modifier.clip(RoundedCornerShape(14.dp)) else Modifier), targetSizePx = 260)
                            Spacer(Modifier.height(7.dp))
                            Text(rp.title, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(rp.subtitle, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        if (state.trendingSongs.isNotEmpty()) {
            item(key = "rec_header") {
                Spacer(Modifier.height(22.dp))
                val recTitle = when {
                    state.settings.offlineMode -> str.t("זמין להאזנה באופליין", "Available Offline")
                    state.homeFilter == HomeFilter.AUDIOBOOKS -> str.topAudiobooks
                    state.homeFilter == HomeFilter.PODCASTS -> str.topPodcasts
                    else -> str.recommendedSongs
                }
                Text(recTitle, color = SpotifyWhite, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(8.dp))
            }
            items(state.trendingSongs.filter { state.settings.allowExplicit || !it.isExplicit }.take(12), key = { "tr_${it.id}" }) { track ->
                Box(modifier = Modifier.padding(horizontal = 10.dp)) {
                    TrackRowItem(
                        track = track,
                        isOffline = track.id in state.offlineTrackIds,
                        isDownloading = track.id in state.downloadingIds,
                        downloadPct = state.downloadProgress[track.id],
                        isPlayingCurrent = state.currentTrack?.id == track.id,
                        isAudioPlaying = state.isPlaying,
                        onClick = { vm.playTrack(track, state.trendingSongs) },
                        onDownloadClick = { vm.downloadOffline(track) },
                        onMoreClick = { vm.openTrackOptions(track) },
                        isLiked = state.likedTracks.any { it.id == track.id },
                        onLikeClick = { vm.toggleLike(track) },
                        onSwipeQueue = { vm.addTrackToQueueAllowDuplicate(track) },
                        onSwipeSnooze = { vm.toggleSnoozeTrack(track) },
                        isInQueue = state.queue.indices.any { qi -> qi != state.currentIndex && state.queue[qi].id == track.id },
                        onSwipeRemoveFromQueue = { vm.removeTrackFromQueueBySwipe(track) }
                    )
                }
            }
        }

        items(nonEmptyInfiniteSections, key = { it.id }) { section ->
            Column(modifier = Modifier.fillMaxWidth().padding(top = 22.dp)) {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(section.title, color = SpotifyWhite, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                    if (section.subtitle.isNotBlank()) {
                        Text(section.subtitle, color = SpotifySubtle, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))

                if (section.playlists.isNotEmpty()) {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(section.playlists, key = { it.id }) { pl ->
                            Column(modifier = Modifier.width(148.dp).lgPress { vm.openPlaylist(pl) }) {
                                EnhancedPlaylistCoverArt(
                                    playlist = pl,
                                    useAiCovers = state.settings.aiUniqueCovers,
                                    modifier = Modifier.size(148.dp),
                                    coverRefreshKey = state.coverRefreshKey,
                                    settings = state.settings
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(pl.name, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(pl.countLabel(str), color = SpotifySubtle, fontSize = 11.sp)
                            }
                        }
                    }
                }

                if (section.remotePlaylists.isNotEmpty()) {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(section.remotePlaylists, key = { it.id }) { rp ->
                            Column(modifier = Modifier.width(146.dp).lgPress { vm.openRemotePlaylist(rp) }) {
                                ArtworkImage(rp.artworkUrl, rp.title, Modifier.size(146.dp), targetSizePx = 260)
                                Spacer(Modifier.height(6.dp))
                                Text(rp.title, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(rp.subtitle, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                if (section.tracks.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    section.tracks.filter { state.settings.allowExplicit || !it.isExplicit }.take(4).forEach { trk ->
                        Box(modifier = Modifier.padding(horizontal = 10.dp)) {
                            TrackRowItem(
                                track = trk,
                                isOffline = trk.id in state.offlineTrackIds,
                                isDownloading = trk.id in state.downloadingIds,
                                downloadPct = state.downloadProgress[trk.id],
                                isPlayingCurrent = state.currentTrack?.id == trk.id,
                                isAudioPlaying = state.isPlaying,
                                onClick = { vm.playTrack(trk, section.tracks) },
                                onDownloadClick = { vm.downloadOffline(trk) },
                                onMoreClick = { vm.openTrackOptions(trk) },
                                isLiked = state.likedTracks.any { it.id == trk.id },
                                onLikeClick = { vm.toggleLike(trk) },
                                onSwipeQueue = { vm.addTrackToQueueAllowDuplicate(trk) },
                                onSwipeSnooze = { vm.toggleSnoozeTrack(trk) },
                                isInQueue = state.queue.indices.any { qi -> qi != state.currentIndex && state.queue[qi].id == trk.id },
                                onSwipeRemoveFromQueue = { vm.removeTrackFromQueueBySwipe(trk) }
                            )
                        }
                    }
                }
            }
        }

        if (!state.settings.offlineMode) {
            item(key = "infinite_footer") {
                val homeCacheUi by HomeFeedCacheManager.state.collectAsState()
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp, horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (state.settings.infiniteAiHome) {
                        if (state.isLoadingMoreHome) {
                            SpotifyMelodyDots(isPlaying = true, tint = lgAccent(), dotSize = 9.dp)
                            Text(str.infiniteFeedLoading, color = SpotifySubtle, fontSize = 12.sp)
                        } else {
                            OutlinedButton(
                                onClick = { vm.loadMoreHomeContent() },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, lgCardBg())
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(str.t("טען עוד המלצות AI", "Load more AI picks"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    if (homeCacheUi.prefs.cacheEnabled) {
                        val updatedTxt = HomeFeedCacheManager.formatRelativeLastUpdated(homeCacheUi.lastSavedAtMs, isEn)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(lgCardBg().copy(alpha = 0.72f))
                                .clickable(enabled = !state.isLoadingHome) {
                                    vm.refreshHomeContent(forceRefresh = true)
                                    vm.notifyStatus(str.t("מרענן את המסך הראשי...", "Refreshing Home Screen..."))
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, null, tint = lgAccent(), modifier = Modifier.size(14.dp))
                            Text(
                                text = str.t("נשמר $updatedTxt • לחץ לרענון", "Saved $updatedTxt • Tap to refresh"),
                                color = SpotifySubtle,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
    }
    }

    if (showAudioAuraSheet) {
        AudioAuraAndCapsuleSheet(
            state = state,
            vm = vm,
            onDismiss = { showAudioAuraSheet = false }
        )
    }

    if (showWhatsNewBellSheet) {
        WhatsNewBellSheet(
            state = state,
            vm = vm,
            onDismiss = { showWhatsNewBellSheet = false }
        )
    }

    StreamedPodcastPlayerHost(vm = vm, state = state, hostTag = "home")
    WorkoutPlayerHost(vm = vm, state = state, hostTag = "home")
    ComedyClubHost(vm = vm, state = state, hostTag = "home")
    MemesHubHost(vm = vm, state = state, hostTag = "home")
    SonifyCoolLabHost(vm = vm, state = state, hostTag = "home")
}

// =====================================================================
// 2. SEARCH SCREEN (Live Type-Ahead + Symmetrical 6-Card Top Grid + #Hashtag Discovery)
// =====================================================================
@Composable
fun SearchScreen(state: UiState, vm: AppViewModel) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val customAiCategories by CustomCategoriesStore.categories.collectAsState()
    LaunchedEffect(Unit) { CustomCategoriesStore.ensureLoaded(context) }
    var showCreateCustomCategory by remember { mutableStateOf(false) }
    val voiceSearchLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotBlank()) {
                focusManager.clearFocus()
                vm.onSearchQueryChange(spoken)
                vm.performSearch(spoken)
            }
        }
    }

    var liveSuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var instantTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var instantArtists by remember { mutableStateOf<List<SearchArtistResult>>(emptyList()) }
    var offlineDidYouMean by remember { mutableStateOf<List<DidYouMeanSuggestion>>(emptyList()) }
    var offlineKeyboardFix by remember { mutableStateOf<String?>(null) }
    var isFetchingLive by remember { mutableStateOf(false) }
    var searchQuickFilter by remember { mutableStateOf("ALL") }

    val offlinePlayablePool = remember(state.likedTracks, state.recentTracks, state.playlists, state.localAudioTracks, state.offlineTrackIds) {
        (state.likedTracks + state.recentTracks + state.playlists.flatMap { it.tracks } + state.localAudioTracks)
            .distinctBy { it.id }
            .filter { it.id in state.offlineTrackIds || it.source == StreamSource.LOCAL }
    }

    val displayedResults = remember(state.searchResults, state.localAudioTracks, searchQuickFilter, state.searchQuery, isEn, state.settings.allowExplicit) {
        val raw = if (searchQuickFilter == "LOCAL") {
            OfflineSmartSearchEngine.searchOfflineTracksSmart(state.searchQuery, state.localAudioTracks, isEn).results
        } else state.searchResults
        if (state.settings.allowExplicit) raw else raw.filterNot { it.isExplicit }
    }

    LaunchedEffect(state.searchQuery, state.hasSearched, state.settings.offlineMode, state.searchMode, offlinePlayablePool) {
        val q = state.searchQuery.trim()
        if (q.isEmpty() || state.hasSearched) {
            if (q.isEmpty()) {
                liveSuggestions = emptyList()
                instantTracks = emptyList()
                instantArtists = emptyList()
                offlineDidYouMean = emptyList()
                offlineKeyboardFix = null
            }
            isFetchingLive = false
            return@LaunchedEffect
        }
        if (state.settings.offlineMode) {
            val smart = OfflineSmartSearchEngine.searchOfflineTracksSmart(q, offlinePlayablePool, isEn)
            instantTracks = smart.results.take(12)
            instantArtists = emptyList()
            liveSuggestions = emptyList()
            offlineDidYouMean = smart.didYouMean
            offlineKeyboardFix = smart.keyboardFixedQuery
            isFetchingLive = false
            return@LaunchedEffect
        }

        isFetchingLive = true
        delay(120)
        val (sugs, trks, arts) = coroutineScope {
            val sJob1 = async { InnerTubeTurboStreamEngine.fetchFastSearchSuggestions(q) }
            val sJob2 = async { fetchLiveYouTubeSuggestions(q) }
            val tJob = async {
                runCatching {
                    vm.repo.searchTracks(
                        query = q,
                        settings = state.settings,
                        podcastsOnly = state.searchMode == SearchMode.PODCASTS,
                        audiobooksOnly = state.searchMode == SearchMode.AUDIOBOOKS,
                        maxResults = 6
                    )
                }.getOrDefault(emptyList())
            }
            val aJob = async {
                if (state.searchMode == SearchMode.SONGS) runCatching { vm.repo.searchArtists(q, maxResults = 3) }.getOrDefault(emptyList())
                else emptyList()
            }
            val mergedSugs = (sJob1.await() + sJob2.await()).distinctBy { it.lowercase() }.take(7)
            Triple(mergedSugs, tJob.await(), aJob.await())
        }
        if (state.searchQuery.trim() == q && !state.hasSearched) {
            liveSuggestions = sugs
            instantTracks = trks
            instantArtists = arts
            isFetchingLive = false
            // Auto pre-stream live search suggestion songs via InnerTube Turbo for instant 0ms play!
            if (trks.isNotEmpty() && !state.settings.dataSaver && state.settings.streamSource == StreamSource.YOUTUBE) {
                val prefKbps = vm.repo.effectiveQuality(state.settings, forDownload = false).kbps.coerceIn(48, 320)
                InnerTubeTurboStreamEngine.prewarmBrowseTracks(
                    context = context,
                    videoIds = trks.map { it.id },
                    preferredKbps = prefKbps,
                    offlineIds = state.offlineTrackIds,
                    maxTracks = 6,
                    dataSaver = state.settings.dataSaver
                )
            }
        }
    }

    // Auto pre-stream full search results as soon as they load!
    LaunchedEffect(state.searchResults, state.hasSearched, state.settings.offlineMode, state.settings.dataSaver) {
        if (state.hasSearched && state.searchResults.isNotEmpty() && !state.settings.offlineMode &&
            !state.settings.dataSaver && state.settings.streamSource == StreamSource.YOUTUBE
        ) {
            val prefKbps = vm.repo.effectiveQuality(state.settings, forDownload = false).kbps.coerceIn(48, 320)
            InnerTubeTurboStreamEngine.prewarmBrowseTracks(
                context = context,
                videoIds = state.searchResults.map { it.id },
                preferredKbps = prefKbps,
                offlineIds = state.offlineTrackIds,
                maxTracks = 10,
                dataSaver = state.settings.dataSaver
            )
        }
    }

    val searchListState = rememberLazyListState()
    val searchScrollTopEvent by TabScrollToTopBus.events.collectAsState()
    LaunchedEffect(searchScrollTopEvent) {
        if (searchScrollTopEvent?.first == MainTab.SEARCH) {
            runCatching { searchListState.animateScrollToItem(0) }
        }
    }
    val lg = LocalLiquidGlass.current
    Box(modifier = Modifier.fillMaxSize().background(if (lg.isActive) Color(0xFF06080D) else SpotifyBlack)) {
        if (lg.isActive) {
            LiquidGlassAmbientBackdrop(accentColor = Color(state.dynamicAccentColor))
        }
    LazyColumn(
        state = searchListState,
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(bottom = 165.dp)
    ) {
        item(key = "search_top") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(str.search, color = SpotifyWhite, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = { vm.setShowCodeFor(str.t("סריקת קוד OmniBeat", "Scan OmniBeat Code") to "") }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.QrCodeScanner, "Scan QR", tint = SpotifyWhite, modifier = Modifier.size(22.dp))
                    }
                    Box(
                        modifier = Modifier
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = false)
                                else Modifier.clip(RoundedCornerShape(50)).background(lgCardBg())
                            )
                            .clickable { vm.setShowSettings(true); vm.setSettingsSection(SettingsSection.STREAM_QUALITY) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            if (state.settings.offlineMode) str.t("אופליין", "Offline") else state.settings.streamSource.label(isEn).substringBefore(" ("),
                            color = if (lg.isActive) lg.resolvedAccent else lgAccent(), fontSize = 11.sp, fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        item(key = "search_bar") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .then(
                            if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 50.dp, tintColor = Color(0xFF222836), tintStrength = 0.40f, rimBoost = 1.15f)
                            else Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFFF2F2F2))
                        )
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Search, null, tint = if (lg.isActive) SpotifyWhite else Color(0xFF181818), modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (state.searchQuery.isEmpty()) {
                            Text(
                                if (state.settings.offlineMode) str.t("חפש בהורדות ובקבצי המכשיר...", "Search offline & device audio...") else str.searchPlaceholder,
                                color = if (lg.isActive) SpotifyWhite.copy(alpha = 0.62f) else Color(0xFF5A5A5A), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = state.searchQuery,
                            onValueChange = { vm.onSearchQueryChange(it) },
                            singleLine = true,
                            textStyle = TextStyle(color = if (lg.isActive) SpotifyWhite else Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                            cursorBrush = SolidColor(lgAccent()),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus(); vm.performSearch() }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { vm.onSearchQueryChange(""); liveSuggestions = emptyList(); instantTracks = emptyList(); instantArtists = emptyList() }, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Rounded.Close, "Clear", tint = if (lg.isActive) SpotifyWhite.copy(alpha = 0.8f) else Color(0xFF333333), modifier = Modifier.size(18.dp))
                        }
                    } else {
                        IconButton(
                            onClick = {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (isEn) "en-US" else "he-IL")
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, str.t("אמור שם שיר, אמן או פודקאסט...", "Say a song, artist or podcast..."))
                                }
                                runCatching { voiceSearchLauncher.launch(intent) }.onFailure {
                                    vm.notifyStatus(str.t("חיפוש קולי אינו זמין במכשיר זה", "Voice search is not available on this device"))
                                }
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Mic,
                                contentDescription = str.t("חיפוש קולי", "Voice Search"),
                                tint = if (lg.isActive) lgAccent() else Color(0xFF282828),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                if (lg.isActive) {
                    Box(
                        modifier = Modifier
                            .height(48.dp)
                            .liquidGlassPill(selected = true)
                            .liquidGlassClickable(cornerRadius = 50.dp) { focusManager.clearFocus(); vm.performSearch() }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(str.go, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                    }
                } else {
                    Button(
                        onClick = { focusManager.clearFocus(); vm.performSearch() },
                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        modifier = Modifier.height(48.dp)
                    ) { Text(str.go, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp) }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        item(key = "search_modes") {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!state.settings.offlineMode) {
                    items(SearchMode.entries) { mode ->
                        val sel = searchQuickFilter == "ALL" && state.searchMode == mode
                        Box(
                            modifier = Modifier
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                    else Modifier.clip(RoundedCornerShape(50)).background(if (sel) lgAccent() else lgCardBg())
                                )
                                .liquidGlassClickable(cornerRadius = 50.dp) {
                                    searchQuickFilter = "ALL"
                                    vm.setSearchMode(mode, triggerSearch = state.hasSearched)
                                }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Text(mode.label(isEn), color = if (sel && !lg.isActive) Color.Black else SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item(key = "qf_clips") {
                        val sel = searchQuickFilter == "CLIPS"
                        Box(
                            modifier = Modifier
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                    else Modifier.clip(RoundedCornerShape(50)).background(if (sel) lgAccent() else lgCardBg())
                                )
                                .liquidGlassClickable(cornerRadius = 50.dp) {
                                    searchQuickFilter = if (sel) "ALL" else "CLIPS"
                                    val baseQ = state.searchQuery.trim()
                                    if (baseQ.isNotBlank() && searchQuickFilter == "CLIPS") {
                                        val clipQ = if (baseQ.contains("video", true) || baseQ.contains("קליפ")) baseQ else "$baseQ official video"
                                        vm.performSearch(clipQ, modeOverride = SearchMode.SONGS)
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Text(str.t("קליפים והופעות", "Clips & Live"), color = if (sel && !lg.isActive) Color.Black else SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item(key = "qf_lyrics") {
                        val sel = searchQuickFilter == "LYRICS"
                        Box(
                            modifier = Modifier
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                    else Modifier.clip(RoundedCornerShape(50)).background(if (sel) lgAccent() else lgCardBg())
                                )
                                .liquidGlassClickable(cornerRadius = 50.dp) {
                                    searchQuickFilter = if (sel) "ALL" else "LYRICS"
                                    val baseQ = state.searchQuery.trim()
                                    if (baseQ.isNotBlank() && searchQuickFilter == "LYRICS") {
                                        val lyrQ = if (baseQ.contains("lyrics", true) || baseQ.contains("מילים")) baseQ else "$baseQ lyrics"
                                        vm.performSearch(lyrQ, modeOverride = SearchMode.SONGS)
                                    } else if (searchQuickFilter == "LYRICS") {
                                        vm.notifyStatus(str.t("הקלד שורה משיר שאתה זוכר ולחץ חפש", "Type a lyric line you remember and tap Go"))
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Text(str.t("לפי מילים", "By Lyrics"), color = if (sel && !lg.isActive) Color.Black else SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                item(key = "qf_local") {
                    val sel = searchQuickFilter == "LOCAL"
                    Box(
                        modifier = Modifier
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                else Modifier.clip(RoundedCornerShape(50)).background(if (sel) lgAccent() else lgCardBg())
                            )
                            .liquidGlassClickable(cornerRadius = 50.dp) {
                                searchQuickFilter = if (sel) "ALL" else "LOCAL"
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(str.t("אודיו מקומי (${state.localAudioTracks.size})", "Local Audio (${state.localAudioTracks.size})"), color = if (sel && !lg.isActive) Color.Black else SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        if (state.searchQuery.isNotBlank() && !state.hasSearched) {
            if (isCoinTossSearchQuery(state.searchQuery)) {
                item(key = "live_coin_toss_hero") {
                    CoinTossSearchCard(state = state, vm = vm)
                }
            } else if (isRouletteSearchQuery(state.searchQuery)) {
                item(key = "live_roulette_hero") {
                    SurpriseRouletteSearchCard(state = state, vm = vm)
                }
            } else if (isMusicGamesSearchQuery(state.searchQuery)) {
                item(key = "live_music_games_hero") {
                    SearchGamesDiscoveryCard(state = state, vm = vm)
                }
            }
            if (isFetchingLive && liveSuggestions.isEmpty() && instantTracks.isEmpty() && instantArtists.isEmpty()) {
                item(key = "live_loading") {
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(str.t("מחפש אמנים, הצעות ושירים...", "Finding artists, suggestions & songs..."), color = SpotifySubtle, fontSize = 13.sp)
                    }
                }
            }

            if (instantArtists.isNotEmpty()) {
                items(instantArtists, key = { "lart_${it.name}_${it.browseId}" }) { art ->
                    SearchArtistRow(artist = art, str = str) {
                        focusManager.clearFocus()
                        vm.openArtistPage(art.name, art.artworkUrl, art.browseId)
                    }
                }
            }

            if (liveSuggestions.isNotEmpty()) {
                items(liveSuggestions, key = { "sug_$it" }) { suggestion ->
                    val qTrim = state.searchQuery.trim()
                    val annotated = remember(suggestion, qTrim) {
                        buildAnnotatedString {
                            val idx = suggestion.indexOf(qTrim, ignoreCase = true)
                            if (idx >= 0) {
                                append(suggestion.substring(0, idx))
                                withStyle(SpanStyle(color = SpotifyWhite, fontWeight = FontWeight.ExtraBold)) { append(suggestion.substring(idx, idx + qTrim.length)) }
                                withStyle(SpanStyle(color = SpotifySubtle, fontWeight = FontWeight.Medium)) { append(suggestion.substring(idx + qTrim.length)) }
                            } else {
                                withStyle(SpanStyle(color = SpotifyWhite, fontWeight = FontWeight.Medium)) { append(suggestion) }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { focusManager.clearFocus(); vm.performSearch(suggestion) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Search, null, tint = SpotifySubtle, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(annotated, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        IconButton(onClick = { vm.onSearchQueryChange(suggestion) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.NorthWest, "Fill", tint = SpotifyMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            if (instantTracks.isNotEmpty()) {
                item(key = "live_songs_header") {
                    Text(str.t("תוצאות תואמות עכשיו", "Instant Matches"), color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
                items(instantTracks.filter { state.settings.allowExplicit || !it.isExplicit }, key = { "live_${it.id}" }) { track ->
                    Box(modifier = Modifier.padding(horizontal = 8.dp)) {
                        TrackRowItem(
                            track = track,
                            isOffline = track.id in state.offlineTrackIds,
                            isDownloading = track.id in state.downloadingIds,
                            downloadPct = state.downloadProgress[track.id],
                            isPlayingCurrent = state.currentTrack?.id == track.id,
                            isAudioPlaying = state.isPlaying,
                            onClick = { focusManager.clearFocus(); vm.playTrack(track, instantTracks) },
                            onDownloadClick = { vm.downloadOffline(track) },
                            onMoreClick = { vm.openTrackOptions(track) },
                            isLiked = state.likedTracks.any { it.id == track.id },
                            onLikeClick = { vm.toggleLike(track) },
                            onSwipeQueue = { vm.addTrackToQueueAllowDuplicate(track) },
                            onSwipeSnooze = { vm.toggleSnoozeTrack(track) },
                            isInQueue = state.queue.indices.any { qi -> qi != state.currentIndex && state.queue[qi].id == track.id },
                            onSwipeRemoveFromQueue = { vm.removeTrackFromQueueBySwipe(track) }
                        )
                    }
                }
            }

            if (state.settings.offlineMode && instantTracks.isEmpty() && state.searchQuery.trim().length >= 2) {
                item(key = "live_offline_dym") {
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        DidYouMeanOfflineScreen(
                            query = state.searchQuery.trim(),
                            suggestions = offlineDidYouMean,
                            keyboardFixedQuery = offlineKeyboardFix,
                            quickFallbackTopics = if (isEn) listOf("Pop", "Rock", "Chill", "Workout") else listOf("פופ", "מזרחית", "ראפ", "שקט", "אימון"),
                            isEn = isEn,
                            emptyHeadlineHe = "לא נמצאו שירים תואמים באופליין",
                            emptyHeadlineEn = "No matching offline songs",
                            onSelectSuggestion = { sug -> vm.onSearchQueryChange(sug) },
                            onClearQuery = { vm.onSearchQueryChange("") }
                        )
                    }
                }
            } else if (state.settings.offlineMode && offlineDidYouMean.isNotEmpty() && instantTracks.isNotEmpty()) {
                item(key = "live_offline_dym_strip") {
                    DidYouMeanInlineStrip(
                        suggestions = offlineDidYouMean,
                        isEn = isEn,
                        onSelectSuggestion = { sug -> vm.onSearchQueryChange(sug) },
                        modifier = Modifier.padding(horizontal = 14.dp)
                    )
                }
            }

            item(key = "see_all_live") {
                TextButton(onClick = { focusManager.clearFocus(); vm.performSearch() }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text(str.t("הצג את כל התוצאות והאמנים עבור \"${state.searchQuery.trim()}\"", "See all results & artists for \"${state.searchQuery.trim()}\""), color = lgAccent(), fontWeight = FontWeight.Bold)
                }
            }
        } else if (state.hasSearched) {
            if (isCoinTossSearchQuery(state.searchQuery)) {
                item(key = "searched_coin_toss_hero") {
                    CoinTossSearchCard(state = state, vm = vm)
                }
            } else if (isRouletteSearchQuery(state.searchQuery)) {
                item(key = "searched_roulette_hero") {
                    SurpriseRouletteSearchCard(state = state, vm = vm)
                }
            } else if (isMusicGamesSearchQuery(state.searchQuery)) {
                item(key = "searched_music_games_hero") {
                    SearchGamesDiscoveryCard(state = state, vm = vm)
                }
            }
            if (state.isSearching) {
                item(key = "searching_loader") {
                    Box(Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) {
                        SpotifyMelodyDots(isPlaying = true, tint = lgAccent(), dotSize = 11.dp)
                    }
                }
            } else if (state.searchMode == SearchMode.PLAYLISTS && !state.settings.offlineMode) {
                if (state.searchPlaylists.isEmpty()) {
                    item { Text(str.t("לא נמצאו פלייליסטים לחיפוש זה.", "No playlists found."), color = SpotifySubtle, modifier = Modifier.padding(20.dp)) }
                } else {
                    items(state.searchPlaylists, key = { "pl_${it.id}" }) { rp ->
                        Row(
                            modifier = Modifier.fillMaxWidth().lgPress(pressedScale = 0.98f) { vm.openRemotePlaylist(rp) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(rp.artworkUrl, rp.title, Modifier.size(58.dp), targetSizePx = 160)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rp.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(rp.subtitle, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(if (isEn) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft, null, tint = SpotifyMuted)
                        }
                    }
                }
            } else {
                if (searchQuickFilter != "LOCAL" && (state.searchArtists.isNotEmpty() || displayedResults.isNotEmpty())) {
                    item(key = "search_top_result_hero") {
                        val topTrk = displayedResults.firstOrNull()
                        SearchTopResultCard(
                            query = state.searchQuery,
                            topArtist = state.searchArtists.firstOrNull(),
                            topTrack = topTrk,
                            allTracks = displayedResults,
                            isPlayingCurrentTrack = topTrk != null && state.currentTrack?.id == topTrk.id,
                            isAudioPlaying = state.isPlaying,
                            str = str,
                            onOpenArtist = { art -> vm.openArtistPage(art.name, art.artworkUrl, art.browseId) },
                            onPlayTrack = { trk, pool -> vm.playTrack(trk, pool) },
                            onTrackOptions = { trk -> vm.openTrackOptions(trk) }
                        )
                    }
                }
                if (state.searchArtists.isNotEmpty()) {
                    item(key = "search_artists_hdr") {
                        Text(str.t("אמנים", "Artists"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                    }
                    items(state.searchArtists.take(4), key = { "sart_${it.name}_${it.browseId}" }) { art ->
                        SearchArtistRow(artist = art, str = str) {
                            vm.openArtistPage(art.name, art.artworkUrl, art.browseId)
                        }
                    }
                    item(key = "search_artists_div") { Spacer(Modifier.height(6.dp)) }
                }

                if (state.searchMode == SearchMode.SONGS && state.searchPlaylists.isNotEmpty() && !state.settings.offlineMode) {
                    item(key = "search_yt_pls_shelf") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(str.t("פלייליסטים תואמים מיוטיוב", "Matching YouTube Playlists"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(str.t("הכל", "See all"), color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { vm.setSearchMode(SearchMode.PLAYLISTS, triggerSearch = true) })
                        }
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(state.searchPlaylists.take(8), key = { "srp_${it.id}" }) { rp ->
                                Column(modifier = Modifier.width(126.dp).lgPress { vm.openRemotePlaylist(rp) }) {
                                    ArtworkImage(rp.artworkUrl, rp.title, Modifier.size(126.dp), targetSizePx = 240)
                                    Spacer(Modifier.height(5.dp))
                                    Text(rp.title, color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }

                if (displayedResults.isEmpty() && (searchQuickFilter == "LOCAL" || state.searchArtists.isEmpty())) {
                    item(key = "search_dym_empty") {
                        val poolForDym = if (searchQuickFilter == "LOCAL") state.localAudioTracks else offlinePlayablePool
                        val dymOutcome = remember(state.searchQuery, poolForDym, isEn) {
                            OfflineSmartSearchEngine.searchOfflineTracksSmart(state.searchQuery, poolForDym, isEn)
                        }
                        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                            DidYouMeanOfflineScreen(
                                query = state.searchQuery.trim(),
                                suggestions = dymOutcome.didYouMean,
                                keyboardFixedQuery = dymOutcome.keyboardFixedQuery,
                                quickFallbackTopics = if (isEn) listOf("Pop", "Hip-Hop", "Chill", "Workout", "Podcasts") else listOf("פופ", "מזרחית", "ראפ", "שקט", "אימון", "פודקאסט"),
                                isEn = isEn,
                                emptyHeadlineHe = if (state.settings.offlineMode || searchQuickFilter == "LOCAL") "לא נמצאו שירים אופליין תואמים" else "לא נמצאו תוצאות מדויקות",
                                emptyHeadlineEn = if (state.settings.offlineMode || searchQuickFilter == "LOCAL") "No matching offline songs" else "No exact results found",
                                onSelectSuggestion = { sug -> vm.performSearch(sug) },
                                onClearQuery = { vm.onSearchQueryChange("") }
                            )
                        }
                    }
                } else if (displayedResults.isNotEmpty()) {
                    item(key = "search_songs_hdr") {
                        Text(str.t("שירים", "Songs"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    }
                    items(displayedResults, key = { "res_${it.id}" }) { track ->
                        Box(modifier = Modifier.padding(horizontal = 8.dp)) {
                            TrackRowItem(
                                track = track,
                                isOffline = track.id in state.offlineTrackIds,
                                isDownloading = track.id in state.downloadingIds,
                                downloadPct = state.downloadProgress[track.id],
                                isPlayingCurrent = state.currentTrack?.id == track.id,
                                isAudioPlaying = state.isPlaying,
                                onClick = { vm.playTrack(track, displayedResults) },
                                onDownloadClick = { vm.downloadOffline(track) },
                                onMoreClick = { vm.openTrackOptions(track) },
                                isLiked = state.likedTracks.any { it.id == track.id },
                                onLikeClick = { vm.toggleLike(track) },
                                onSwipeQueue = { vm.addTrackToQueueAllowDuplicate(track) },
                                onSwipeSnooze = { vm.toggleSnoozeTrack(track) },
                                isInQueue = state.queue.indices.any { qi -> qi != state.currentIndex && state.queue[qi].id == track.id },
                                onSwipeRemoveFromQueue = { vm.removeTrackFromQueueBySwipe(track) }
                            )
                        }
                    }
                }
            }
        } else {
            if (state.searchHistory.isNotEmpty()) {
                item(key = "recent_searches") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(str.t("חיפושים אחרונים", "Recent Searches"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(
                            str.t("נקה הכל", "Clear All"),
                            color = SpotifySubtle,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { vm.clearSearchHistory() }.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.searchHistory, key = { "hist_$it" }) { h ->
                            Row(
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(lgCardBg())
                                    .clickable { vm.performSearch(h) }.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(h, color = SpotifyWhite, fontSize = 12.sp)
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.Rounded.Close, "Delete", tint = SpotifySubtle, modifier = Modifier.size(14.dp).clickable { vm.removeSearchHistoryItem(h) })
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }

            if (state.settings.offlineMode) {
                item(key = "offline_search_hint") {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = lgSurfaceBg())
                    ) {
                        Column(modifier = Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.CloudOff, null, tint = lgAccent(), modifier = Modifier.size(34.dp))
                            Spacer(Modifier.height(8.dp))
                            Text(str.t("חיפוש במצב אופליין", "Offline Search"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Spacer(Modifier.height(4.dp))
                            Text(str.t("הקלד שם שיר או אמן לחיפוש מהיר בתוך ההורדות וקבצי המכשיר שלך.", "Type a song or artist to search your offline downloads and device audio."), color = SpotifySubtle, fontSize = 12.5.sp, textAlign = TextAlign.Center)
                        }
                    }
                }
            } else {
                // Top 6 Primary Spotify-Style Category Hubs (Each with its own unique visual design!)
                val topFeatured = vm.browseCategories.take(6)
                items(topFeatured.chunked(2), key = { pair -> "topcat_${pair.first().titleEn}" }) { rowPair ->
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowPair.forEach { cat ->
                            DesignedCategoryCard(
                                category = cat,
                                isEn = isEn,
                                onClick = { vm.openCategoryHub(cat) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (rowPair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }

                // User-Created Custom AI Category Hubs + "+ Add Custom AI Category" Creator Button
                item(key = "search_custom_ai_header") {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = str.t("הקטגוריות שלי (AI)", "My Custom AI Categories"),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp
                        )
                        val addCatAccent = if (lg.isActive) lg.resolvedAccent else lgAccent()
                        Row(
                            modifier = Modifier
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassPill(selected = true)
                                    else Modifier.clip(RoundedCornerShape(50)).background(lgAccent().copy(alpha = 0.18f))
                                )
                                .liquidGlassClickable(cornerRadius = 50.dp) { showCreateCustomCategory = true }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Add, null, tint = if (lg.isActive) Color.White else addCatAccent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("הוסף קטגוריית AI", "New AI Category"), color = if (lg.isActive) Color.White else addCatAccent, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }

                if (customAiCategories.isNotEmpty()) {
                    items(customAiCategories.chunked(2), key = { pair -> "custcat_${pair.first().id}" }) { rowPair ->
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            rowPair.forEach { spec ->
                                val browseCat = spec.toBrowseCategory()
                                DesignedCategoryCard(
                                    category = browseCat,
                                    isEn = isEn,
                                    onClick = { vm.openCategoryHub(browseCat) },
                                    customIconKey = spec.iconKey,
                                    isCustomAiCategory = true,
                                    onDeleteCustom = { CustomCategoriesStore.delete(context, spec.id) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (rowPair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                } else {
                    item(key = "search_custom_ai_cta") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(lgSurfaceBg())
                                .clickable { showCreateCustomCategory = true }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier.size(38.dp).clip(CircleShape).background(lgAccent().copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Rounded.AutoAwesome, null, tint = lgAccent(), modifier = Modifier.size(20.dp)) }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(str.t("צור מסך קטגוריה משלך עם AI", "Design Your Own AI Category Hub"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(str.t("תאר ל-AI בדיוק אילו אמנים, אווירה ומדפים לכלול", "Tell the AI exact artists, mood & shelves to include"), color = SpotifySubtle, fontSize = 11.5.sp)
                            }
                            Icon(Icons.Rounded.AddCircleOutline, null, tint = lgAccent(), modifier = Modifier.size(22.dp))
                        }
                    }
                }

                // "רוצים לגלות משהו חדש?" Dynamic Unexplored Genres Samples Shelf (Refreshes every 6h!)
                item(key = "search_discover_tags") {
                    UnexploredGenresDiscoveryShelf(state = state, vm = vm)
                }

                // All Remaining Categories with Unique Per-Category Visual Design (including dedicated Movies & Series Hubs)
                val moviesCategoryCard = BrowseCategory(
                    title = "סרטים",
                    titleEn = "Movies",
                    query = "movies",
                    colorHex = 0xFFD81B60L,
                    group = "תוכן וגילוי",
                    groupEn = "Content & Discovery"
                )
                val seriesCategoryCard = BrowseCategory(
                    title = "סדרות",
                    titleEn = "Series",
                    query = "series",
                    colorHex = 0xFF00A896L,
                    group = "תוכן וגילוי",
                    groupEn = "Content & Discovery"
                )
                val gamesCategoryCard = BrowseCategory(
                    title = "משחקים",
                    titleEn = "Games",
                    query = "games",
                    colorHex = 0xFF6366F1L,
                    group = "תוכן וגילוי",
                    groupEn = "Content & Discovery"
                )
                val baseRemaining = vm.browseCategories.drop(6)
                val remaining = baseRemaining.toMutableList().apply {
                    val hasMovies = any { it.titleEn.equals("Movies", ignoreCase = true) || it.title == "סרטים" }
                    val hasSeries = any { it.titleEn.equals("Series", ignoreCase = true) || it.title == "סדרות" }
                    val hasGames = any { it.titleEn.equals("Games", ignoreCase = true) || it.title == "משחקים" }
                    if (!hasMovies) {
                        val insertIdx = indexOfLast {
                            it.group == "תוכן וגילוי" || it.groupEn.equals("Content & Discovery", ignoreCase = true)
                        }
                        if (insertIdx >= 0) add(insertIdx + 1, moviesCategoryCard)
                        else add(0, moviesCategoryCard)
                    }
                    if (!hasSeries) {
                        val moviesIdx = indexOfFirst { it.titleEn.equals("Movies", ignoreCase = true) || it.title == "סרטים" }
                        if (moviesIdx >= 0) {
                            add(moviesIdx + 1, seriesCategoryCard)
                        } else {
                            val insertIdx = indexOfLast {
                                it.group == "תוכן וגילוי" || it.groupEn.equals("Content & Discovery", ignoreCase = true)
                            }
                            if (insertIdx >= 0) add(insertIdx + 1, seriesCategoryCard)
                            else add(0, seriesCategoryCard)
                        }
                    }
                    if (!hasGames) {
                        val seriesIdx = indexOfFirst { it.titleEn.equals("Series", ignoreCase = true) || it.title == "סדרות" }
                        if (seriesIdx >= 0) {
                            add(seriesIdx + 1, gamesCategoryCard)
                        } else {
                            val insertIdx = indexOfLast {
                                it.group == "תוכן וגילוי" || it.groupEn.equals("Content & Discovery", ignoreCase = true)
                            }
                            if (insertIdx >= 0) add(insertIdx + 1, gamesCategoryCard)
                            else add(0, gamesCategoryCard)
                        }
                    }
                }
                val grouped = remaining.groupBy { it.displayGroup(isEn) }
                grouped.forEach { (groupTitle, categories) ->
                    item(key = "grp_$groupTitle") {
                        Text(groupTitle, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                    }
                    items(categories.chunked(2), key = { pair -> "cat_${pair.joinToString("_") { it.titleEn }}" }) { rowPair ->
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            rowPair.forEach { cat ->
                                val isMoviesCat = cat.titleEn.equals("Movies", ignoreCase = true) || cat.title == "סרטים"
                                val isSeriesCat = cat.titleEn.equals("Series", ignoreCase = true) || cat.title == "סדרות"
                                val isGamesCat = cat.titleEn.equals("Games", ignoreCase = true) || cat.title == "משחקים"
                                when {
                                    isSeriesCat -> SeriesCategoryCard(
                                        title = if (isEn) "Series" else "סדרות",
                                        onClick = { OmniBeatSeriesBridge.open() },
                                        modifier = Modifier.weight(1f)
                                    )
                                    isGamesCat -> GamesCategoryCard(
                                        title = if (isEn) "Games" else "משחקים",
                                        onClick = { OmniBeatGamesBridge.open() },
                                        modifier = Modifier.weight(1f)
                                    )
                                    else -> DesignedCategoryCard(
                                        category = cat,
                                        isEn = isEn,
                                        onClick = {
                                            if (isMoviesCat) OmniBeatMoviesBridge.open()
                                            else vm.openCategoryHub(cat)
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            if (rowPair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
    }

    if (showCreateCustomCategory) {
        CreateCustomCategorySheet(
            state = state,
            vm = vm,
            onCreatedAndOpen = { createdSpec ->
                showCreateCustomCategory = false
                vm.openCategoryHub(createdSpec.toBrowseCategory())
            },
            onDismiss = { showCreateCustomCategory = false }
        )
    }

    StreamedPodcastPlayerHost(vm = vm, state = state, hostTag = "search")
    WorkoutPlayerHost(vm = vm, state = state, hostTag = "search")
    ComedyClubHost(vm = vm, state = state, hostTag = "search")
    MemesHubHost(vm = vm, state = state, hostTag = "search")
    SonifyCoolLabHost(vm = vm, state = state, hostTag = "search")
    OmniBeatGamesHubHost(vm = vm, state = state, hostTag = "search")
}

@Composable
private fun SearchArtistRow(artist: SearchArtistResult, str: AppStrings, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtworkImage(artist.artworkUrl, artist.name, Modifier.size(52.dp).clip(CircleShape), targetSizePx = 160)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(artist.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(5.dp))
                SpotifyVerifiedBadge(size = 15.dp)
            }
            val sub = if (artist.subscribers.isNotBlank()) "${str.t("אמן", "Artist")} • ${artist.subscribers}" else str.t("אמן", "Artist")
            Text(sub, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(if (str.isEn) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft, null, tint = SpotifyMuted)
    }
}

// =====================================================================
// 3. SPOTIFY-STYLE FULL ARTIST PAGE (With Click-to-Expand About Bio!)
// =====================================================================
@Composable
fun ArtistPageScreen(artist: ArtistPageState, state: UiState, vm: AppViewModel) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    var fallbackProfile by remember(artist.artistName) { mutableStateOf<ArtistProfileDetails?>(null) }
    var fallbackTracks by remember(artist.artistName) { mutableStateOf<List<Track>>(emptyList()) }
    var loadTimedOut by remember(artist.artistName) { mutableStateOf(false) }
    var retryNonce by remember(artist.artistName) { mutableIntStateOf(0) }

    val latestState by rememberUpdatedState(state)
    val latestArtist by rememberUpdatedState(artist)

    // Progressive rescue watchdog: prevents artist pages from ever getting stuck on loading dots
    LaunchedEffect(artist.artistName, retryNonce) {
        loadTimedOut = false
        val targetName = artist.artistName.trim()
        if (targetName.isBlank()) {
            loadTimedOut = true
            return@LaunchedEffect
        }
        // Give the ViewModel's primary artist loader a brief head start
        delay(2_400L)
        val curTracksNow = latestState.openedArtistProfile?.topTracks.orEmpty().ifEmpty { latestArtist.tracks }
        if (curTracksNow.isEmpty() && fallbackTracks.isEmpty()) {
            val quickSearch = withTimeoutOrNull(6_500L) {
                runCatching { vm.repo.searchArtistTracks(targetName, latestState.settings) }.getOrDefault(emptyList())
            }.orEmpty()
            if (quickSearch.isNotEmpty()) {
                fallbackTracks = quickSearch
            }
            if (latestState.openedArtistProfile == null) {
                val quickProfile = withTimeoutOrNull(7_500L) {
                    runCatching { vm.repo.fetchFullArtistProfile(targetName, latestState.settings) }.getOrNull()
                }
                if (quickProfile != null) {
                    fallbackProfile = quickProfile
                    if (quickProfile.topTracks.isNotEmpty()) {
                        fallbackTracks = quickProfile.topTracks
                    }
                }
            }
            // Final local library fallback if network returned nothing
            val stillEmpty = latestState.openedArtistProfile?.topTracks.orEmpty().isEmpty() &&
                latestArtist.tracks.isEmpty() &&
                fallbackTracks.isEmpty()
            if (stillEmpty) {
                val localMatches = (latestState.likedTracks + latestState.recentTracks + latestState.trendingSongs + latestState.localAudioTracks)
                    .distinctBy { it.id }
                    .filter { trk ->
                        trk.artist.contains(targetName, ignoreCase = true) ||
                            trk.title.contains(targetName, ignoreCase = true)
                    }
                if (localMatches.isNotEmpty()) {
                    fallbackTracks = localMatches
                } else {
                    loadTimedOut = true
                }
            }
        } else if (latestArtist.isLoading && curTracksNow.isEmpty()) {
            delay(5_000L)
            if (latestState.openedArtistProfile?.topTracks.orEmpty().isEmpty() &&
                latestArtist.tracks.isEmpty() &&
                fallbackTracks.isEmpty()
            ) {
                loadTimedOut = true
            }
        }
    }

    val profile = state.openedArtistProfile?.takeIf {
        it.topTracks.isNotEmpty() || it.albums.isNotEmpty() || it.singles.isNotEmpty() || it.bio.isNotBlank()
    } ?: fallbackProfile ?: state.openedArtistProfile
    val displayName = profile?.artistName?.takeIf { it.isNotBlank() } ?: artist.artistName
    val bannerUrl = profile?.bannerUrl?.takeIf { it.isNotBlank() }
        ?: artist.artworkUrl.takeIf { it.isNotBlank() }
        ?: fallbackTracks.firstOrNull()?.artworkUrl.orEmpty()
    val rawArtistTracks = profile?.topTracks?.takeIf { it.isNotEmpty() }
        ?: artist.tracks.takeIf { it.isNotEmpty() }
        ?: fallbackTracks
    val tracks = remember(rawArtistTracks, state.settings.allowExplicit) {
        if (state.settings.allowExplicit) rawArtistTracks else rawArtistTracks.filterNot { it.isExplicit }
    }
    val isFollowed = state.followedArtists.contains(displayName) || state.followedArtists.contains(artist.artistName)
    var showAllPopular by remember(displayName) { mutableStateOf(false) }
    var expandArtistBio by remember(displayName) { mutableStateOf(false) }
    var showArtistSearch by remember(displayName) { mutableStateOf(false) }
    var artistFilterQuery by remember(displayName) { mutableStateOf("") }

    // Auto pre-stream top artist tracks via InnerTube Turbo for instant 0ms start!
    LaunchedEffect(displayName, tracks, state.settings.offlineMode, state.settings.dataSaver) {
        if (tracks.isNotEmpty() && !state.settings.offlineMode && !state.settings.dataSaver &&
            state.settings.streamSource == StreamSource.YOUTUBE
        ) {
            val prefKbps = vm.repo.effectiveQuality(state.settings, forDownload = false).kbps.coerceIn(48, 320)
            InnerTubeTurboStreamEngine.prewarmBrowseTracks(
                context = context,
                videoIds = tracks.map { it.id },
                preferredKbps = prefKbps,
                offlineIds = state.offlineTrackIds,
                maxTracks = 8,
                dataSaver = state.settings.dataSaver
            )
        }
    }

    val likedByThisArtist = remember(state.likedTracks, displayName, artist.artistName) {
        state.likedTracks.filter { trk ->
            trk.artist.contains(displayName, ignoreCase = true) ||
                trk.artist.contains(artist.artistName, ignoreCase = true)
        }
    }

    val lg = LocalLiquidGlass.current
    Box(modifier = Modifier.fillMaxSize().background(if (lg.isActive) Color(0xFF06080D) else SpotifyBlack)) {
        if (lg.isActive) {
            LiquidGlassAmbientBackdrop(accentColor = Color(state.dynamicAccentColor))
        }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 165.dp)
    ) {
        item(key = "artist_hero") {
            Box(modifier = Modifier.fillMaxWidth().height(300.dp)) {
                ArtworkImage(bannerUrl, displayName, Modifier.fillMaxSize().clip(RoundedCornerShape(0.dp)), targetSizePx = 720)
                Box(
                    modifier = Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.45f),
                            0.45f to Color.Transparent,
                            0.85f to SpotifyBlack.copy(alpha = 0.85f),
                            1f to SpotifyBlack
                        )
                    )
                )
                IconButton(
                    onClick = { vm.closeArtistPage() },
                    modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(10.dp)
                        .clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                ) {
                    Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, str.back, tint = SpotifyWhite)
                }

                Column(modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 18.dp, vertical = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SpotifyVerifiedBadge(size = 18.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(str.t("אמן מאומת", "Verified Artist"), color = SpotifyWhite.copy(alpha = 0.92f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(displayName, color = SpotifyWhite, fontSize = 34.sp, fontWeight = FontWeight.Black, lineHeight = 38.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    profile?.subscribersLabel?.takeIf { it.isNotBlank() }?.let { subs ->
                        Spacer(Modifier.height(4.dp))
                        Text(subs, color = SpotifySubtle, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        item(key = "artist_actions") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { vm.toggleFollowArtist(displayName) },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.2.dp, if (isFollowed) lgAccent() else SpotifyWhite.copy(alpha = 0.65f)),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Text(if (isFollowed) str.following else str.follow, color = if (isFollowed) lgAccent() else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                    if (!state.settings.offlineMode) {
                        IconButton(
                            onClick = {
                                val seed = tracks.firstOrNull() ?: Track(
                                    id = "art_rad_${displayName.hashCode()}",
                                    title = displayName,
                                    artist = displayName,
                                    artworkUrl = bannerUrl
                                )
                                vm.startSongOrArtistRadio(seed)
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Rounded.Radio, str.startRadio, tint = lgAccent())
                        }
                    }
                    IconButton(
                        onClick = {
                            val shareText = "$displayName • OmniBeat\nsonify://artist/${Uri.encode(displayName)}"
                            runCatching {
                                context.startActivity(
                                    Intent.createChooser(
                                        Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, shareText)
                                        },
                                        str.t("שתף אמן", "Share Artist")
                                    )
                                )
                            }
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Rounded.Share, str.t("שתף אמן", "Share Artist"), tint = SpotifySubtle)
                    }
                    IconButton(onClick = { showArtistSearch = !showArtistSearch; if (!showArtistSearch) artistFilterQuery = "" }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Search, str.t("חפש אצל האמן", "Search Artist"), tint = if (showArtistSearch) lgAccent() else SpotifySubtle)
                    }
                    IconButton(
                        onClick = {
                            if (tracks.isNotEmpty()) {
                                vm.enqueuePlaylist(Playlist(id = "art_q_$displayName", name = displayName, tracks = tracks), playNext = false)
                            }
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Rounded.QueueMusic, str.t("הוסף הכל לתור", "Add Top Songs to Queue"), tint = SpotifySubtle)
                    }
                    IconButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode("$displayName concerts tickets")}"))) } }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Event, str.concerts, tint = SpotifySubtle)
                    }
                    val blockedArtistsSet by BlockedArtistsStore.blockedArtists.collectAsState()
                    LaunchedEffect(Unit) { BlockedArtistsStore.ensureLoaded(context) }
                    val isBlockedArt = remember(blockedArtistsSet, displayName) { BlockedArtistsStore.isArtistBlocked(displayName) }
                    val isExcludedArt = state.excludedArtistsFromTaste.any { it.equals(displayName, ignoreCase = true) }
                    IconButton(
                        onClick = { vm.toggleBlockArtist(displayName) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Rounded.DoNotDisturbAlt,
                            str.t("אל תנגן את האמן הזה", "Don't play this artist"),
                            tint = if (isBlockedArt) Color(0xFFFF5252) else SpotifySubtle
                        )
                    }
                    IconButton(
                        onClick = { vm.toggleExcludeArtistFromTaste(displayName) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Block,
                            str.t("החרג אמן מהמלצות", "Don't recommend artist"),
                            tint = if (isExcludedArt) Color(0xFFFFB74D) else SpotifySubtle
                        )
                    }
                    IconButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode("$displayName official merch")}"))) } }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.ShoppingBag, str.merch, tint = SpotifySubtle)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IconButton(onClick = { if (tracks.isNotEmpty()) vm.playTrack(tracks.random(), tracks.shuffled()) }) {
                        Icon(Icons.Rounded.Shuffle, str.shuffle, tint = if (state.shuffleEnabled) lgAccent() else SpotifySubtle, modifier = Modifier.size(26.dp))
                    }
                    LiquidGlassPlayOrb(
                        icon = Icons.Rounded.PlayArrow,
                        contentDescription = str.playAll,
                        size = 56.dp,
                        iconSize = 34.dp,
                        onClick = { if (tracks.isNotEmpty()) vm.playTrack(tracks.first(), tracks) }
                    )
                }
            }
        }

        if (artist.isLoading && tracks.isEmpty() && !loadTimedOut) {
            item(key = "artist_loading") {
                Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    SpotifyMelodyDots(isPlaying = true, tint = lgAccent(), dotSize = 11.dp)
                }
            }
        } else if (tracks.isEmpty()) {
            item(key = "artist_empty_retry") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.WifiOff, null, tint = SpotifyMuted, modifier = Modifier.size(34.dp))
                    Text(
                        text = str.t("לא הצלחנו לטעון שירים עבור $displayName", "Couldn't load songs for $displayName"),
                        color = SpotifyWhite,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = {
                            loadTimedOut = false
                            fallbackTracks = emptyList()
                            fallbackProfile = null
                            retryNonce++
                            vm.openArtistPage(displayName, bannerUrl, profile?.browseId.orEmpty())
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                        shape = RoundedCornerShape(50)
                    ) {
                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.t("נסה לטעון שוב", "Try Again"), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        profile?.latestRelease?.let { latest ->
            item(key = "artist_latest") {
                Spacer(Modifier.height(10.dp))
                Text(str.t("יצא לאחרונה", "Latest Release"), color = SpotifyWhite, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 18.dp))
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)
                        .clip(RoundedCornerShape(12.dp)).background(lgSurfaceBg())
                        .lgPress { vm.openArtistRelease(latest, displayName) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkImage(latest.artworkUrl, latest.title, Modifier.size(72.dp), targetSizePx = 180)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Box(Modifier.clip(RoundedCornerShape(4.dp)).background(lgAccent()).padding(horizontal = 6.dp, vertical = 2.dp)) {
                            Text(str.t("חדש", "NEW"), color = Color.Black, fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(latest.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(latest.subtitle, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1)
                    }
                    Icon(if (isEn) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft, null, tint = SpotifySubtle)
                }
            }
        }

        if (showArtistSearch) {
            item(key = "artist_inline_search") {
                OutlinedTextField(
                    value = artistFilterQuery,
                    onValueChange = { artistFilterQuery = it },
                    placeholder = { Text(str.t("חפש שירים של $displayName...", "Filter songs by $displayName..."), fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = lgAccent(), modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (artistFilterQuery.isNotEmpty()) {
                            IconButton(onClick = { artistFilterQuery = "" }) {
                                Icon(Icons.Rounded.Close, "Clear", tint = SpotifySubtle, modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)
                )
            }
        }

        val filteredArtistTracks = if (artistFilterQuery.isBlank()) tracks
        else tracks.filter { it.title.contains(artistFilterQuery.trim(), true) || it.album.contains(artistFilterQuery.trim(), true) }

        if (likedByThisArtist.isNotEmpty() && artistFilterQuery.isBlank()) {
            item(key = "artist_liked_songs_card") {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                        .then(
                            if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp, tintColor = lgAccent(), tintStrength = 0.20f)
                            else Modifier.clip(RoundedCornerShape(12.dp)).background(lgSurfaceBg())
                        )
                        .lgPress(cornerRadius = 16.dp) {
                            vm.openPlaylist(
                                Playlist(
                                    id = "art_liked_${displayName.hashCode()}",
                                    name = str.t("שירים שאהבת • $displayName", "Liked Songs • $displayName"),
                                    creator = displayName,
                                    coverUrl = bannerUrl.ifBlank { likedByThisArtist.first().artworkUrl },
                                    tracks = likedByThisArtist,
                                    isRemote = true
                                )
                            )
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(46.dp)) {
                        ArtistPortraitCircle(
                            artistName = displayName,
                            portraitUrl = bannerUrl.ifBlank { likedByThisArtist.first().artworkUrl },
                            size = 44.dp,
                            targetSizePx = 140
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(lgAccent()),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Favorite, null, tint = lgOnAccent(), modifier = Modifier.size(12.dp))
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = str.t("שירים שאהבת", "Liked Songs"),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.5.sp
                        )
                        Text(
                            text = str.t(
                                "אהבת ${likedByThisArtist.size} שירים של $displayName",
                                "You've liked ${likedByThisArtist.size} songs by $displayName"
                            ),
                            color = SpotifySubtle,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(if (isEn) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft, null, tint = SpotifySubtle)
                }
            }
        }

        if (filteredArtistTracks.isNotEmpty()) {
            item(key = "artist_pop_hdr") {
                Spacer(Modifier.height(20.dp))
                Text(str.t("פופולרי", "Popular"), color = SpotifyWhite, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 18.dp))
                Spacer(Modifier.height(6.dp))
            }
            val shownTracks = if (showAllPopular || artistFilterQuery.isNotBlank()) filteredArtistTracks else filteredArtistTracks.take(5)
            itemsIndexed(shownTracks, key = { _, t -> "ap_${t.id}" }) { idx, track ->
                Box(modifier = Modifier.padding(horizontal = 10.dp)) {
                    TrackRowItem(
                        track = track,
                        isOffline = track.id in state.offlineTrackIds,
                        isDownloading = track.id in state.downloadingIds,
                        downloadPct = state.downloadProgress[track.id],
                        isPlayingCurrent = state.currentTrack?.id == track.id,
                        isAudioPlaying = state.isPlaying,
                        indexNumber = idx + 1,
                        onClick = { vm.playTrack(track, tracks) },
                        onDownloadClick = { vm.downloadOffline(track) },
                        onMoreClick = { vm.openTrackOptions(track) },
                        isLiked = state.likedTracks.any { it.id == track.id },
                        onLikeClick = { vm.toggleLike(track) },
                        onSwipeQueue = { vm.addTrackToQueueAllowDuplicate(track) },
                        onSwipeSnooze = { vm.toggleSnoozeTrack(track) },
                        isInQueue = state.queue.indices.any { qi -> qi != state.currentIndex && state.queue[qi].id == track.id },
                        onSwipeRemoveFromQueue = { vm.removeTrackFromQueueBySwipe(track) }
                    )
                }
            }
            if (tracks.size > 5) {
                item(key = "artist_pop_more") {
                    TextButton(onClick = { showAllPopular = !showAllPopular }, modifier = Modifier.padding(horizontal = 14.dp)) {
                        Text(if (showAllPopular) str.t("הצג פחות", "Show less") else str.t("הצג עוד (${tracks.size})", "See more (${tracks.size})"), color = SpotifySubtle, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        val artistAlbums = profile?.albums.orEmpty()
        if (artistAlbums.isNotEmpty()) {
            item(key = "artist_albums") {
                Spacer(Modifier.height(16.dp))
                Text(str.t("אלבומים", "Albums"), color = SpotifyWhite, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 18.dp))
                Spacer(Modifier.height(10.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(artistAlbums, key = { "alb_${it.id}" }) { alb ->
                        Column(modifier = Modifier.width(142.dp).lgPress { vm.openArtistRelease(alb, displayName) }) {
                            ArtworkImage(alb.artworkUrl, alb.title, Modifier.size(142.dp), targetSizePx = 260)
                            Spacer(Modifier.height(6.dp))
                            Text(alb.title, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(alb.subtitle, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        val artistSingles = profile?.singles.orEmpty()
        if (artistSingles.isNotEmpty()) {
            item(key = "artist_singles") {
                Spacer(Modifier.height(20.dp))
                Text(str.t("סינגלים ו-EP", "Singles & EPs"), color = SpotifyWhite, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 18.dp))
                Spacer(Modifier.height(10.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(artistSingles, key = { "sng_${it.id}" }) { sng ->
                        Column(modifier = Modifier.width(136.dp).lgPress { vm.openArtistRelease(sng, displayName) }) {
                            ArtworkImage(sng.artworkUrl, sng.title, Modifier.size(136.dp), targetSizePx = 240)
                            Spacer(Modifier.height(6.dp))
                            Text(sng.title, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(sng.subtitle, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        val artistFeatPls = profile?.featuredPlaylists.orEmpty()
        if (artistFeatPls.isNotEmpty()) {
            item(key = "artist_feat_pls") {
                Spacer(Modifier.height(20.dp))
                Text(str.t("מופיע בפלייליסטים", "Featuring $displayName"), color = SpotifyWhite, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 18.dp))
                Spacer(Modifier.height(10.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(artistFeatPls, key = { "afp_${it.id}" }) { rp ->
                        Column(modifier = Modifier.width(136.dp).lgPress { vm.openRemotePlaylist(rp) }) {
                            ArtworkImage(rp.artworkUrl, rp.title, Modifier.size(136.dp), targetSizePx = 240)
                            Spacer(Modifier.height(6.dp))
                            Text(rp.title, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(rp.subtitle, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        val artistSimilar = profile?.similarArtists.orEmpty()
        if (artistSimilar.isNotEmpty()) {
            item(key = "artist_similar") {
                Spacer(Modifier.height(22.dp))
                Text(str.t("מעריצים אוהבים גם", "Fans also like"), color = SpotifyWhite, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 18.dp))
                Spacer(Modifier.height(10.dp))
                val simNames = remember(artistSimilar) { artistSimilar.map { it.name } }
                LaunchedEffect(simNames) {
                    if (simNames.isNotEmpty()) vm.prefetchArtistPhotos(simNames)
                }
                LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(artistSimilar, key = { "sim_${it.name}" }) { sa ->
                        val resolvedSimPhoto = vm.getArtistPortraitFromState(sa.name, state).ifBlank { sa.artworkUrl }
                        Column(
                            modifier = Modifier.width(106.dp).lgPress { vm.openArtistPage(sa.name, resolvedSimPhoto, sa.browseId) },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            ArtistPortraitCircle(
                                artistName = sa.name,
                                portraitUrl = resolvedSimPhoto,
                                size = 100.dp,
                                targetSizePx = 220
                            )
                            Spacer(Modifier.height(7.dp))
                            Text(sa.name, color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        val artistBioText = profile?.bio.orEmpty()
        if (artistBioText.isNotBlank()) {
            item(key = "artist_bio") {
                Spacer(Modifier.height(22.dp))
                Text(str.t("אודות", "About"), color = SpotifyWhite, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 18.dp))
                Spacer(Modifier.height(10.dp))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                        .animateContentSize()
                        .clickable { expandArtistBio = !expandArtistBio },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = lgSurfaceBg())
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = artistBioText,
                            color = SpotifySubtle,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            maxLines = if (expandArtistBio) Int.MAX_VALUE else 5,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (artistBioText.length > 140) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (expandArtistBio) str.t("הצג פחות", "Show less") else str.t("קרא עוד...", "Read more..."),
                                color = lgAccent(),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
    }

    StreamedPodcastPlayerHost(vm = vm, state = state, hostTag = "artist")
    WorkoutPlayerHost(vm = vm, state = state, hostTag = "artist")
    ComedyClubHost(vm = vm, state = state, hostTag = "artist")
    MemesHubHost(vm = vm, state = state, hostTag = "artist")
    SonifyCoolLabHost(vm = vm, state = state, hostTag = "artist")
}

// =====================================================================
// 4. PLAYLIST / LIKED SONGS / ALBUM / LOCAL DETAIL SCREEN (Cover Studio + Drag-Reorder + Home Progress Tracking)
// =====================================================================
@Composable
fun PlaylistDetailScreen(playlist: Playlist, state: UiState, vm: AppViewModel) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val density = LocalDensity.current

    var searchInPl by remember(playlist.id) { mutableStateOf("") }
    var filterDownloadedOnlyInPl by remember(playlist.id) { mutableStateOf(false) }
    var selectedLikedMood by remember(playlist.id) { mutableStateOf(LikedMoodFilter.ALL) }
    var inPlaylistSort by remember(playlist.id) { mutableStateOf(PlaylistSortOption.CUSTOM) }
    var showInPlaylistSortMenu by remember(playlist.id) { mutableStateOf(false) }
    val spExtrasPl by SpotifyPremiumExtrasStore.prefs.collectAsState()
    LaunchedEffect(Unit) { SpotifyPremiumExtrasStore.ensureLoaded(context) }
    var showEditDetailsDialog by remember { mutableStateOf(false) }
    var showAddSongsSheet by remember(playlist.id) { mutableStateOf(false) }
    var showMergePlaylistSheet by remember(playlist.id) { mutableStateOf(false) }
    var multiSelectMode by remember(playlist.id) { mutableStateOf(false) }
    var selectedTrackIds by remember(playlist.id) { mutableStateOf<Set<String>>(emptySet()) }
    var showBatchCopySheet by remember(playlist.id) { mutableStateOf(false) }
    var showPlOptions by remember { mutableStateOf(false) }
    var showLikedOptions by remember { mutableStateOf(false) }
    var showExportLikedDialog by remember { mutableStateOf(false) }
    var exportLikedName by remember { mutableStateOf(str.t("השירים שאהבתי • אוסף", "My Liked Collection")) }
    var showClearLikedConfirm by remember { mutableStateOf(false) }
    var showFolderPickerInSheet by remember { mutableStateOf(false) }
    var editOrderMode by remember(playlist.id) { mutableStateOf(false) }
    var showProCoverStudio by remember(playlist.id) { mutableStateOf(false) }
    var showSmartToolsSheet by remember(playlist.id) { mutableStateOf(false) }
    var showEatThisPlaylistGame by remember(playlist.id) { mutableStateOf(false) }
    var showLocalFileManager by remember(playlist.id) { mutableStateOf(false) }
    var showM3uExportSheet by remember(playlist.id) { mutableStateOf(false) }
    val autoDlPlIds by AutoDownloadPlaylistsStore.playlistIds.collectAsState()
    LaunchedEffect(Unit) { AutoDownloadPlaylistsStore.ensureLoaded(context) }
    val isAutoDlEnabledForPl = playlist.id in autoDlPlIds
    var localAudioEditMode by remember(playlist.id) { mutableStateOf(false) }
    var selectedLocalTrackIds by remember(playlist.id) { mutableStateOf<Set<String>>(emptySet()) }
    var inlineLocalActionTarget by remember(playlist.id) { mutableStateOf<Pair<Track, LocalAudioEditAction>?>(null) }
    var bulkDeleteLocalTargets by remember(playlist.id) { mutableStateOf<List<Track>>(emptyList()) }
    var showLocalTopMenu by remember(playlist.id) { mutableStateOf(false) }
    var expandPlDesc by remember(playlist.id) { mutableStateOf(false) }

    val haptic = LocalHapticFeedback.current
    val isRtlLayout = LocalLayoutDirection.current == LayoutDirection.Rtl
    val plScope = rememberCoroutineScope()
    val plListState = rememberLazyListState()
    val prewarmStatus by InnerTubeTurboStreamEngine.playlistPrewarmStatus.collectAsState()
    val powerPrefsPl by SonifyPowerPrefsStore.prefs.collectAsState()
    LaunchedEffect(Unit) { SonifyPowerPrefsStore.ensureLoaded(context) }

    // Automatically pre-stream the ENTIRE opened playlist via InnerTube Turbo so every track starts in ~0ms!
    LaunchedEffect(playlist.id, playlist.tracks.size, state.settings.offlineMode, state.settings.dataSaver, powerPrefsPl.prewarmPausedByUser, powerPrefsPl.weakSignalProfileEnabled) {
        val blockByWeak = powerPrefsPl.weakSignalProfileEnabled && !vm.repo.isOnWifi()
        if (!state.settings.offlineMode && !state.settings.dataSaver && !powerPrefsPl.prewarmPausedByUser && !blockByWeak &&
            playlist.id != "virtual_local" && playlist.tracks.isNotEmpty() &&
            state.settings.streamSource == StreamSource.YOUTUBE
        ) {
            val ytIds = playlist.tracks
                .filter { it.source == StreamSource.YOUTUBE && it.id.length == 11 }
                .map { it.id }
            if (ytIds.isNotEmpty()) {
                val prefKbps = vm.repo.effectiveQuality(state.settings, forDownload = false).kbps.coerceIn(48, 320)
                InnerTubeTurboStreamEngine.prewarmPlaylistTracks(
                    context = context,
                    playlistId = playlist.id,
                    videoIds = ytIds,
                    preferredKbps = prefKbps,
                    offlineIds = state.offlineTrackIds,
                    dataSaver = state.settings.dataSaver
                )
            }
        }
    }

    val visibleByOffline = remember(playlist.tracks, state.settings.offlineMode, state.settings.showUnplayableSongs, state.offlineTrackIds) {
        filterTracksForOfflineSetting(playlist.tracks, state)
    }
    val moodFilteredPool = remember(visibleByOffline, selectedLikedMood, playlist.id, state.offlineTrackIds, spExtrasPl.likedSongsMoodFiltersEnabled) {
        if (playlist.id == "virtual_liked" && spExtrasPl.likedSongsMoodFiltersEnabled && selectedLikedMood != LikedMoodFilter.ALL) {
            visibleByOffline.filter { LikedSongsMoodClassifier.matches(it, selectedLikedMood, state.offlineTrackIds) }
        } else visibleByOffline
    }
    val downloadedFilteredPool = remember(moodFilteredPool, filterDownloadedOnlyInPl, state.offlineTrackIds) {
        if (!filterDownloadedOnlyInPl) moodFilteredPool
        else moodFilteredPool.filter { it.id in state.offlineTrackIds || it.source == StreamSource.LOCAL }
    }
    val plSearchOutcome = remember(downloadedFilteredPool, searchInPl, isEn) {
        if (searchInPl.isBlank()) SmartOfflineSearchOutcome(downloadedFilteredPool, emptyList())
        else OfflineSmartSearchEngine.searchOfflineTracksSmart(searchInPl, downloadedFilteredPool, isEn)
    }
    val filteredTracks = remember(plSearchOutcome.results, inPlaylistSort, state.offlineTrackIds) {
        applyInPlaylistSort(plSearchOutcome.results, inPlaylistSort, state.offlineTrackIds)
    }
    var localPlTracks by remember(playlist.id) { mutableStateOf(filteredTracks) }
    var plOptimisticLockUntilMs by remember(playlist.id) { mutableLongStateOf(0L) }
    var plDragFromIdx by remember(playlist.id) { mutableStateOf<Int?>(null) }
    var plDragItemKey by remember(playlist.id) { mutableStateOf<Any?>(null) }
    var plDragTargetIdx by remember(playlist.id) { mutableIntStateOf(-1) }
    var plIsSettling by remember(playlist.id) { mutableStateOf(false) }

    LaunchedEffect(filteredTracks, plDragFromIdx, plIsSettling) {
        if (plDragFromIdx != null || plIsSettling) return@LaunchedEffect
        val nowMs = System.currentTimeMillis()
        val sameOrder = filteredTracks.size == localPlTracks.size &&
            filteredTracks.indices.all { i -> filteredTracks[i].id == localPlTracks[i].id }
        if (sameOrder || nowMs >= plOptimisticLockUntilMs) {
            localPlTracks = filteredTracks
            if (sameOrder) plOptimisticLockUntilMs = 0L
        } else {
            val waitMs = (plOptimisticLockUntilMs - nowMs).coerceIn(40L, 450L)
            delay(waitMs)
            if (plDragFromIdx == null && !plIsSettling) {
                localPlTracks = filteredTracks
                plOptimisticLockUntilMs = 0L
            }
        }
    }

    val keyedFiltered = remember(localPlTracks) {
        val counts = HashMap<String, Int>()
        localPlTracks.map { trk ->
            val occ = counts.getOrDefault(trk.id, 0)
            counts[trk.id] = occ + 1
            "${trk.id}_${trk.isSmartInjected}#$occ" to trk
        }
    }
    val latestKeyedPl by rememberUpdatedState(keyedFiltered)
    val latestLocalPlTracks by rememberUpdatedState(localPlTracks)

    val isSmartOn = playlist.id in state.smartShuffledPlaylistIds
    val isAlbum = playlist.id.startsWith("MPRE") ||
        playlist.id.startsWith("OLAK") ||
        playlist.id.startsWith("alb_") ||
        playlist.id.startsWith("album_") ||
        playlist.aiStyleTag == "ALBUM"
    val savedAlbumsList by SavedAlbumsStore.albums.collectAsState()
    LaunchedEffect(Unit) { SavedAlbumsStore.ensureLoaded(context) }
    val isAlbumSaved = remember(savedAlbumsList, playlist.id, playlist.name, playlist.creator) {
        isAlbum && SavedAlbumsStore.isSaved(playlist)
    }
    val isLocalPlaylist = playlist.id == "virtual_local"
    val isLikedPlaylist = playlist.id == "virtual_liked"
    val isUserOwned = !playlist.isRemote && !playlist.id.startsWith("virtual_")
    val isBulkDownloadingThis = state.activeBulkDownloadPlaylistId == playlist.id
    val allDownloaded = playlist.tracks.isNotEmpty() && playlist.tracks.all { it.id in state.offlineTrackIds || it.source == StreamSource.LOCAL }
    val canDragReorderPl = editOrderMode && isUserOwned && searchInPl.isBlank() && !filterDownloadedOnlyInPl && inPlaylistSort == PlaylistSortOption.CUSTOM
    var plDragItemHeightPx by remember(playlist.id) { mutableFloatStateOf(with(density) { 66.dp.toPx() }) }
    var plDragPointerY by remember(playlist.id) { mutableFloatStateOf(0f) }
    var plDragGrabOffsetY by remember(playlist.id) { mutableFloatStateOf(0f) }
    var plBoxWidthPx by remember { mutableFloatStateOf(1f) }
    var plBoxHeightPx by remember { mutableFloatStateOf(1f) }
    var plDragFloatingY by remember(playlist.id) { mutableFloatStateOf(0f) }
    val plFloatingYAnim = remember(playlist.id) { Animatable(0f) }
    val plFloatingScaleAnim = remember(playlist.id) { Animatable(1f) }
    val plHandleZonePx = remember(density) { with(density) { 64.dp.toPx() } }
    val plEdgeZonePx = remember(density) { with(density) { 64.dp.toPx() } }

    LaunchedEffect(keyedFiltered.size, canDragReorderPl) {
        val af = plDragFromIdx
        if (!canDragReorderPl || (af != null && af !in keyedFiltered.indices)) {
            plDragFromIdx = null
            plDragItemKey = null
            plDragTargetIdx = -1
            plIsSettling = false
        }
    }

    fun computePlTargetIdx(fromIdx: Int, dragTopY: Float): Int {
        val curList = latestKeyedPl
        if (curList.size <= 1) return 0
        val keyToIdx = HashMap<Any, Int>(curList.size * 2)
        curList.forEachIndexed { i, p -> keyToIdx[p.first] = i }
        val vpStart = plListState.layoutInfo.viewportStartOffset
        val visibleTrackItems = plListState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
            val tIdx = keyToIdx[info.key] ?: return@mapNotNull null
            Triple(tIdx, (info.offset - vpStart).toFloat(), info.size.toFloat())
        }
        if (visibleTrackItems.isEmpty()) return fromIdx.coerceIn(0, curList.lastIndex)
        val dragBottomY = dragTopY + plDragItemHeightPx

        val lastPassedBelow = visibleTrackItems.lastOrNull { (idx, topY, h) ->
            idx > fromIdx && dragBottomY > (topY + h * 0.5f)
        }
        if (lastPassedBelow != null) {
            return lastPassedBelow.first.coerceIn(0, curList.lastIndex)
        }

        val firstPassedAbove = visibleTrackItems.firstOrNull { (idx, topY, h) ->
            idx < fromIdx && dragTopY < (topY + h * 0.5f)
        }
        if (firstPassedAbove != null) {
            return firstPassedAbove.first.coerceIn(0, curList.lastIndex)
        }

        val firstVisIdx = visibleTrackItems.first().first
        val lastVisIdx = visibleTrackItems.last().first
        return when {
            fromIdx < firstVisIdx -> (firstVisIdx - 1).coerceAtLeast(fromIdx)
            fromIdx > lastVisIdx -> (lastVisIdx + 1).coerceAtMost(fromIdx)
            else -> fromIdx
        }.coerceIn(0, curList.lastIndex)
    }

    LaunchedEffect(plDragFromIdx, plIsSettling) {
        val fromIdx = plDragFromIdx ?: return@LaunchedEffect
        if (plIsSettling) return@LaunchedEffect
        while (isActive && plDragFromIdx == fromIdx && !plIsSettling) {
            val h = plBoxHeightPx
            val py = plDragPointerY
            val scrollDelta = when {
                py < plEdgeZonePx -> -(((plEdgeZonePx - py) / plEdgeZonePx).coerceIn(0.15f, 1f) * 16f)
                py > (h - plEdgeZonePx) -> (((py - (h - plEdgeZonePx)) / plEdgeZonePx).coerceIn(0.15f, 1f) * 16f)
                else -> 0f
            }
            if (scrollDelta != 0f) {
                val consumed = plListState.scrollBy(scrollDelta)
                if (consumed != 0f) {
                    val nextTarget = computePlTargetIdx(fromIdx, plDragFloatingY)
                    if (nextTarget != plDragTargetIdx) {
                        plDragTargetIdx = nextTarget
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            }
            delay(16L)
        }
    }

    val lgPl = LocalLiquidGlass.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (lgPl.isActive) Color(0xFF06080D) else SpotifyBlack)
            .clipToBounds()
    ) {
    if (lgPl.isActive) {
        LiquidGlassAmbientBackdrop(accentColor = Color(state.dynamicAccentColor))
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .clipToBounds()
            .onSizeChanged {
                plBoxWidthPx = it.width.toFloat().coerceAtLeast(1f)
                plBoxHeightPx = it.height.toFloat().coerceAtLeast(1f)
            }
            .pointerInput(playlist.id, canDragReorderPl, isRtlLayout) {
                if (!canDragReorderPl) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (plIsSettling) return@awaitEachGesture
                    val inHandleX = if (isRtlLayout) {
                        down.position.x >= (plBoxWidthPx - plHandleZonePx)
                    } else {
                        down.position.x <= plHandleZonePx
                    }
                    if (!inHandleX) return@awaitEachGesture

                    val curList = latestKeyedPl
                    val keyToIdx = HashMap<Any, Int>(curList.size * 2)
                    curList.forEachIndexed { i, p -> keyToIdx[p.first] = i }
                    val vpStart = plListState.layoutInfo.viewportStartOffset
                    val hitInfo = plListState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                        val topY = (info.offset - vpStart).toFloat()
                        down.position.y >= topY && down.position.y <= (topY + info.size)
                    } ?: return@awaitEachGesture
                    val startIdx = keyToIdx[hitInfo.key] ?: return@awaitEachGesture

                    down.consume()
                    val itemTopY = (hitInfo.offset - vpStart).toFloat()
                    plDragItemHeightPx = hitInfo.size.toFloat().coerceAtLeast(1f)
                    plDragGrabOffsetY = (down.position.y - itemTopY).coerceIn(0f, plDragItemHeightPx)
                    plDragPointerY = down.position.y
                    plDragFromIdx = startIdx
                    plDragItemKey = hitInfo.key
                    plDragTargetIdx = startIdx
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    plDragFloatingY = itemTopY
                    plScope.launch {
                        plFloatingScaleAnim.animateTo(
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
                        plDragPointerY = change.position.y
                        val clampedY = (change.position.y - plDragGrabOffsetY)
                            .coerceIn(0f, (plBoxHeightPx - plDragItemHeightPx).coerceAtLeast(0f))
                        plDragFloatingY = clampedY

                        val nextTarget = computePlTargetIdx(startIdx, clampedY)
                        if (nextTarget != plDragTargetIdx) {
                            plDragTargetIdx = nextTarget
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }

                    val finalFrom = plDragFromIdx ?: startIdx
                    val finalTo = plDragTargetIdx.coerceIn(0, latestKeyedPl.lastIndex.coerceAtLeast(0))
                    plIsSettling = true
                    val targetKey = latestKeyedPl.getOrNull(finalTo)?.first
                    val vpNow = plListState.layoutInfo.viewportStartOffset
                    val targetSlotInfo = if (targetKey != null) {
                        plListState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == targetKey }
                    } else null
                    val startSettleY = plDragFloatingY
                    val destY = targetSlotInfo?.let { (it.offset - vpNow).toFloat() } ?: startSettleY

                    plScope.launch {
                        plFloatingYAnim.snapTo(startSettleY)
                        launch {
                            plFloatingScaleAnim.animateTo(
                                1f,
                                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
                            )
                        }
                        plFloatingYAnim.animateTo(
                            destY,
                            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
                        )
                        val curTracks = latestLocalPlTracks
                        val didMove = finalFrom != finalTo && finalFrom in curTracks.indices && finalTo in curTracks.indices
                        Snapshot.withMutableSnapshot {
                            if (didMove) {
                                val nextList = curTracks.toMutableList()
                                val movedTrk = nextList.removeAt(finalFrom)
                                nextList.add(finalTo, movedTrk)
                                localPlTracks = nextList
                                plOptimisticLockUntilMs = System.currentTimeMillis() + 450L
                            }
                            plDragFromIdx = null
                            plDragItemKey = null
                            plDragTargetIdx = -1
                            plIsSettling = false
                        }
                        if (didMove) {
                            vm.movePlaylistTrack(playlist.id, finalFrom, finalTo)
                        }
                    }
                }
            }
    ) {
    LazyColumn(
        state = plListState,
        userScrollEnabled = plDragFromIdx == null,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 165.dp)
    ) {
        item(key = "pl_top_bar") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LiquidGlassCircleButton(
                    icon = if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                    contentDescription = str.back,
                    onClick = { vm.openPlaylist(null) }
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (editOrderMode) {
                        TextButton(onClick = { plDragFromIdx = null; plDragItemKey = null; plDragTargetIdx = -1; plIsSettling = false; editOrderMode = false }) {
                            Text(str.t("סיום עריכה", "Done"), color = lgAccent(), fontWeight = FontWeight.Bold)
                        }
                    }
                    if (multiSelectMode) {
                        TextButton(onClick = { multiSelectMode = false; selectedTrackIds = emptySet() }) {
                            Text(str.t("סיום בחירה", "Done"), color = lgAccent(), fontWeight = FontWeight.Bold)
                        }
                    }
                    val topPlayingIdx = remember(keyedFiltered, state.currentTrack?.id) {
                        val curId = state.currentTrack?.id ?: return@remember -1
                        keyedFiltered.indexOfFirst { it.second.id == curId }
                    }
                    if (topPlayingIdx >= 0 && !editOrderMode && !multiSelectMode) {
                        IconButton(
                            onClick = {
                                plScope.launch {
                                    runCatching {
                                        val headerOffset = 2 + (if (playlist.tracks.isNotEmpty()) 2 else 0)
                                        plListState.animateScrollToItem((topPlayingIdx + headerOffset).coerceAtLeast(0))
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.MyLocation, str.t("קפוץ לשיר המתנגן", "Jump to Playing"), tint = lgAccent())
                        }
                    }
                    if (isUserOwned && !editOrderMode && !multiSelectMode) {
                        IconButton(onClick = { showAddSongsSheet = true }) {
                            Icon(Icons.Rounded.Add, str.t("הוסף שירים", "Add Songs"), tint = lgAccent())
                        }
                    }
                    if (!isLocalPlaylist && BlendTasteCodec.canSharePlaylist(playlist)) {
                        IconButton(onClick = { vm.openPlaylistQrCodeUnlimited(playlist) }) {
                            Icon(Icons.Rounded.QrCode2, "QR", tint = SpotifyWhite)
                        }
                    }
                    if (playlist.isRemote && !playlist.id.startsWith("virtual_")) {
                        if (playlist.tracks.isNotEmpty()) {
                            IconButton(onClick = { vm.enqueuePlaylist(playlist, playNext = false) }) {
                                Icon(Icons.Rounded.QueueMusic, str.t("הוסף הכל לתור", "Add All to Queue"), tint = SpotifyWhite)
                            }
                            IconButton(onClick = { vm.saveAllTracksToLiked(playlist.tracks, playlist.name) }) {
                                Icon(Icons.Rounded.FavoriteBorder, str.t("אהוב הכל", "Like All"), tint = SpotifyWhite)
                            }
                        }
                        IconButton(onClick = { vm.saveRemotePlaylistToLibrary(playlist) }) {
                            Icon(Icons.Rounded.BookmarkAdd, "Save", tint = lgAccent())
                        }
                    } else if (isUserOwned) {
                        IconButton(onClick = { showFolderPickerInSheet = false; showPlOptions = true }) {
                            Icon(Icons.Rounded.MoreVert, "Options", tint = SpotifyWhite)
                        }
                    } else if (isLikedPlaylist) {
                        IconButton(onClick = { showLikedOptions = true }) {
                            Icon(Icons.Rounded.MoreVert, "Liked Options", tint = SpotifyWhite)
                        }
                    } else if (isLocalPlaylist) {
                        if (localAudioEditMode) {
                            TextButton(onClick = { localAudioEditMode = false; selectedLocalTrackIds = emptySet() }) {
                                Text(str.t("סיום", "Done"), color = lgAccent(), fontWeight = FontWeight.ExtraBold)
                            }
                        } else if (playlist.tracks.isNotEmpty()) {
                            IconButton(onClick = { localAudioEditMode = true; selectedLocalTrackIds = emptySet() }) {
                                Icon(Icons.Rounded.Checklist, str.t("עריכת קבצים", "Edit Files"), tint = lgAccent())
                            }
                        }
                        Box {
                            IconButton(onClick = { showLocalTopMenu = true }) {
                                Icon(Icons.Rounded.MoreVert, "Local Options", tint = SpotifyWhite)
                            }
                            DropdownMenu(
                                expanded = showLocalTopMenu,
                                onDismissRequest = { showLocalTopMenu = false },
                                containerColor = lgSurfaceBg()
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (localAudioEditMode) str.t("סיום עריכת קבצים", "Exit File Edit Mode")
                                            else str.t("עריכה ובחירה מרובה", "Edit & Multi-Select Files"),
                                            color = SpotifyWhite
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, null, tint = lgAccent(), modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        showLocalTopMenu = false
                                        localAudioEditMode = !localAudioEditMode
                                        if (!localAudioEditMode) selectedLocalTrackIds = emptySet()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(str.t("סרוק קבצי שמע מחדש", "Rescan Audio Files"), color = SpotifyWhite) },
                                    leadingIcon = { Icon(Icons.Rounded.Refresh, null, tint = SpotifyWhite, modifier = Modifier.size(18.dp)) },
                                    onClick = { showLocalTopMenu = false; vm.openLocalFilesPlaylist() }
                                )
                                DropdownMenuItem(
                                    text = { Text(str.t("ניהול קבצי אודיו ווידאו מלא", "Full Audio & Video Manager"), color = SpotifySubtle) },
                                    leadingIcon = { Icon(Icons.Rounded.FolderOpen, null, tint = SpotifySubtle, modifier = Modifier.size(18.dp)) },
                                    onClick = { showLocalTopMenu = false; showLocalFileManager = true }
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "pl_header_art") {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(if (lgPl.isActive) 216.dp else 204.dp)
                        .then(
                            if (lgPl.isActive) {
                                Modifier
                                    .liquidGlassSurface(cornerRadius = 24.dp, tintColor = lgAccent(), tintStrength = 0.22f, activeGlow = true)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .lgGlassEnter(0)
                            } else Modifier
                        )
                        .then(if (isUserOwned) Modifier.lgPress(cornerRadius = 22.dp) { showProCoverStudio = true } else Modifier)
                ) {
                    EnhancedPlaylistCoverArt(
                        playlist = playlist,
                        useAiCovers = state.settings.aiUniqueCovers,
                        modifier = Modifier.fillMaxSize(),
                        coverRefreshKey = state.coverRefreshKey,
                        settings = state.settings
                    )
                    if (isUserOwned) {
                        Box(
                            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                                .size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.72f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Edit, "Edit Cover", tint = lgAccent(), modifier = Modifier.size(16.dp))
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(playlist.name, color = SpotifyWhite, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                val totalDurText = remember(playlist.tracks, isEn) { formatFolderTotalDuration(playlist.tracks, isEn) }
                val subLine = if (totalDurText.isNotBlank()) "${playlist.creator} • ${playlist.countLabel(str)} • $totalDurText" else "${playlist.creator} • ${playlist.countLabel(str)}"
                Text(subLine, color = SpotifySubtle, fontSize = 13.sp)
                val activePlWarm = prewarmStatus?.takeIf { it.playlistId == playlist.id && it.totalCount > 0 && !state.settings.offlineMode && !isLocalPlaylist }
                if (activePlWarm != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(lgAccent().copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (activePlWarm.isRunning) {
                            CircularProgressIndicator(
                                color = lgAccent(),
                                strokeWidth = 1.6.dp,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = str.t(
                                    "מכין הזרמה מהירה לפלייליסט (${activePlWarm.readyCount}/${activePlWarm.totalCount})",
                                    "Pre-streaming playlist (${activePlWarm.readyCount}/${activePlWarm.totalCount})"
                                ),
                                color = lgAccent(),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(Icons.Rounded.Bolt, null, tint = lgAccent(), modifier = Modifier.size(13.dp))
                            Text(
                                text = str.t(
                                    "פלייליסט מוכן להזרמה מיידית (${activePlWarm.readyCount}/${activePlWarm.totalCount})",
                                    "Playlist ready for instant play (${activePlWarm.readyCount}/${activePlWarm.totalCount})"
                                ),
                                color = lgAccent(),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (powerPrefsPl.prewarmPausedByUser) str.t("המשך", "Resume") else str.t("השהה", "Pause"),
                            color = SpotifyWhite,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.35f))
                                .clickable {
                                    val nextPaused = !powerPrefsPl.prewarmPausedByUser
                                    SonifyPowerPrefsStore.update(context) { it.copy(prewarmPausedByUser = nextPaused) }
                                    if (nextPaused) InnerTubeTurboStreamEngine.cancelAllBackgroundWork()
                                }
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                val missingOfflineCount = remember(playlist.tracks, state.offlineTrackIds) {
                    playlist.tracks.count { it.source != StreamSource.LOCAL && it.id !in state.offlineTrackIds }
                }
                if (missingOfflineCount > 0 && !state.settings.offlineMode && !isLocalPlaylist && !isBulkDownloadingThis) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(lgCardBg())
                            .clickable { vm.downloadEntirePlaylist(playlist) }
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Rounded.DownloadForOffline, null, tint = lgAccent(), modifier = Modifier.size(14.dp))
                        Text(
                            str.t("הורד חסרים עכשיו ($missingOfflineCount)", "Download Missing Now ($missingOfflineCount)"),
                            color = SpotifyWhite,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                if (playlist.description.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .animateContentSize()
                            .clickable { expandPlDesc = !expandPlDesc },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = playlist.description,
                            color = SpotifyMuted,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            maxLines = if (expandPlDesc) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (playlist.description.length > 85) {
                            Text(
                                text = if (expandPlDesc) str.t("הצג פחות", "Show less") else str.t("קרא עוד", "Read more"),
                                color = lgAccent(),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }
                if (editOrderMode) {
                    Spacer(Modifier.height(6.dp))
                    Text(str.t("החזק את הכפתור ≡ בצד השיר והחלק למעלה או למטה", "Hold ≡ on any song and drag up or down"), color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                if (isUserOwned && !editOrderMode && (playlist.isPinned || isAutoDlEnabledForPl || playlist.isCollaborative || playlist.isMixedMode || playlist.excludeFromTaste)) {
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (playlist.isPinned) item { MiniBadge(str.t("נעוץ", "Pinned")) }
                        if (isAutoDlEnabledForPl) item { MiniBadge(str.t("סנכרון אופליין", "Auto-Offline")) }
                        if (playlist.isCollaborative) item { MiniBadge(str.t("שיתופי", "Collaborative")) }
                        if (playlist.isMixedMode) item { MiniBadge("Mix") }
                        if (playlist.excludeFromTaste) item { MiniBadge(str.t("מוחרג מטעם", "Excluded")) }
                    }
                }
            }
        }

        if (playlist.tracks.isNotEmpty()) {
            item(key = "pl_search_box") {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(if (lgPl.isActive) 46.dp else 42.dp)
                        .then(
                            if (lgPl.isActive) Modifier.liquidGlassSurface(cornerRadius = 50.dp, tintStrength = 0.24f)
                            else Modifier.clip(RoundedCornerShape(8.dp)).background(lgCardBg())
                        )
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Search, null, tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchInPl.isEmpty()) Text(str.searchInPlaylist, color = SpotifyMuted, fontSize = 13.sp)
                        BasicTextField(
                            value = searchInPl, onValueChange = { searchInPl = it }, singleLine = true,
                            textStyle = TextStyle(color = SpotifyWhite, fontSize = 14.sp),
                            cursorBrush = SolidColor(lgAccent()), modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchInPl.isNotEmpty()) {
                        IconButton(onClick = { searchInPl = "" }, modifier = Modifier.size(22.dp)) {
                            Icon(Icons.Rounded.Close, null, tint = SpotifySubtle, modifier = Modifier.size(16.dp))
                        }
                    }
                    Box {
                        Row(
                            modifier = Modifier
                                .padding(start = 6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (inPlaylistSort != PlaylistSortOption.CUSTOM) lgAccent().copy(alpha = 0.22f) else lgSurfaceBg())
                                .clickable { showInPlaylistSortMenu = true }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.Sort,
                                null,
                                tint = if (inPlaylistSort != PlaylistSortOption.CUSTOM) lgAccent() else SpotifySubtle,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = if (inPlaylistSort == PlaylistSortOption.CUSTOM) str.t("מיין", "Sort") else inPlaylistSort.label(isEn).substringBefore(" ("),
                                color = if (inPlaylistSort != PlaylistSortOption.CUSTOM) lgAccent() else SpotifyWhite,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                        DropdownMenu(
                            expanded = showInPlaylistSortMenu,
                            onDismissRequest = { showInPlaylistSortMenu = false },
                            containerColor = lgSurfaceBg()
                        ) {
                            PlaylistSortOption.entries.forEach { opt ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            opt.label(isEn),
                                            color = if (inPlaylistSort == opt) lgAccent() else SpotifyWhite,
                                            fontWeight = if (inPlaylistSort == opt) FontWeight.ExtraBold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        inPlaylistSort = opt
                                        showInPlaylistSortMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
                val downloadedCountInPl = remember(visibleByOffline, state.offlineTrackIds) {
                    visibleByOffline.count { it.id in state.offlineTrackIds || it.source == StreamSource.LOCAL }
                }
                val playingIdxInPl = remember(keyedFiltered, state.currentTrack?.id) {
                    val curId = state.currentTrack?.id ?: return@remember -1
                    keyedFiltered.indexOfFirst { it.second.id == curId }
                }
                val showPlUtilityRow = (!isLocalPlaylist && !state.settings.offlineMode && downloadedCountInPl in 1 until visibleByOffline.size) || playingIdxInPl >= 0
                if (showPlUtilityRow) {
                    Spacer(Modifier.height(8.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!isLocalPlaylist && !state.settings.offlineMode && downloadedCountInPl in 1 until visibleByOffline.size) {
                            item(key = "pl_dl_only_chip") {
                                FilterChip(
                                    selected = filterDownloadedOnlyInPl,
                                    onClick = { filterDownloadedOnlyInPl = !filterDownloadedOnlyInPl },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Rounded.DownloadDone,
                                            null,
                                            tint = if (filterDownloadedOnlyInPl) lgAccent() else SpotifySubtle,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            str.t("באופליין בלבד ($downloadedCountInPl)", "Downloaded Only ($downloadedCountInPl)"),
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                )
                            }
                        }
                        if (playingIdxInPl >= 0) {
                            item(key = "pl_jump_playing_chip") {
                                AssistChip(
                                    onClick = {
                                        val targetKey = keyedFiltered.getOrNull(playingIdxInPl)?.first
                                        plScope.launch {
                                            runCatching {
                                                val offsetItem = (playingIdxInPl + 4).coerceAtLeast(0)
                                                plListState.animateScrollToItem(offsetItem)
                                            }
                                        }
                                        if (targetKey != null) {
                                            vm.notifyStatus(str.t("קפצת לשיר המתנגן ברשימה", "Jumped to currently playing track"))
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.MyLocation, null, tint = lgAccent(), modifier = Modifier.size(15.dp))
                                    },
                                    label = {
                                        Text(
                                            str.t("לשיר המתנגן", "Jump to Playing"),
                                            color = SpotifyWhite,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
                if (isLikedPlaylist && spExtrasPl.likedSongsMoodFiltersEnabled) {
                    LikedSongsMoodFilterBar(
                        tracks = visibleByOffline,
                        offlineIds = state.offlineTrackIds,
                        selectedFilter = selectedLikedMood,
                        isEn = isEn,
                        onSelectFilter = { selectedLikedMood = it },
                        onSaveMoodAsPlaylist = { mood, tracks ->
                            vm.saveFilteredLikedMoodAsPlaylist(mood, tracks)
                        }
                    )
                }
            }

            item(key = "pl_actions") {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isLocalPlaylist) {
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(lgCardBg())
                                    .lgPress { vm.openLocalFilesPlaylist() }
                                    .padding(horizontal = 13.dp, vertical = 8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Refresh, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(str.t("סרוק מכשיר מחדש", "Rescan Device"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        } else {
                            if (!state.settings.offlineMode) {
                                Box(
                                    modifier = Modifier.clip(RoundedCornerShape(50))
                                        .background(
                                            when {
                                                isBulkDownloadingThis -> Color(0xFF422020)
                                                allDownloaded -> lgAccent().copy(alpha = 0.2f)
                                                else -> lgCardBg()
                                            }
                                        )
                                        .lgPress { vm.downloadEntirePlaylist(playlist) }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        when {
                                            isBulkDownloadingThis -> {
                                                CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("${state.bulkDownloadDone}/${state.bulkDownloadTotal} • ${str.cancel}", color = Color(0xFFFF8A80), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                            }
                                            allDownloaded -> {
                                                Icon(Icons.Rounded.DownloadDone, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text(str.t("הכל באופליין", "Downloaded"), color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                            }
                                            else -> {
                                                Icon(Icons.Rounded.DownloadForOffline, null, tint = SpotifyWhite, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text(str.downloadAll, color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }

                            if (isLikedPlaylist) {
                                Box(
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(lgCardBg())
                                        .lgPress { showExportLikedDialog = true }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.PlaylistAdd, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(str.t("ייצא לפלייליסט", "Export"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            } else if (isAlbum) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (isAlbumSaved) lgAccent().copy(alpha = 0.22f) else lgCardBg())
                                        .lgPress { vm.toggleSaveAlbum(playlist) }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = if (isAlbumSaved) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkBorder,
                                            contentDescription = null,
                                            tint = if (isAlbumSaved) lgAccent() else SpotifyWhite,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            text = if (isAlbumSaved) str.t("שמור בספרייה ✓", "Saved ✓") else str.t("שמור אלבום", "Save Album"),
                                            color = if (isAlbumSaved) lgAccent() else SpotifyWhite,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            } else if (!isAlbum && !playlist.isPodcastPlaylist && !playlist.isAudiobookPlaylist && !state.settings.offlineMode) {
                                Box(
                                    modifier = Modifier.clip(RoundedCornerShape(50))
                                        .background(if (isSmartOn) lgAccent() else lgCardBg())
                                        .lgPress(enabled = !state.isLoadingSmartPlaylist) { vm.toggleSmartShuffleForPlaylist(playlist) }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (state.isLoadingSmartPlaylist) {
                                            CircularProgressIndicator(color = if (isSmartOn) Color.Black else lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                                        } else {
                                            Icon(Icons.Rounded.AutoAwesome, null, tint = if (isSmartOn) Color.Black else lgAccent(), modifier = Modifier.size(15.dp))
                                        }
                                        Spacer(Modifier.width(5.dp))
                                        Text(str.t("ערבוב חכם", "Smart Shuffle"), color = if (isSmartOn) Color.Black else SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconButton(onClick = {
                            val playableList = visibleByOffline.filter { isTrackPlayableNow(it, state) }
                            if (playableList.isNotEmpty()) vm.playTrack(playableList.random(), playableList.shuffled(), sourcePlaylist = playlist)
                            else if (playlist.tracks.isNotEmpty()) vm.playTrack(playlist.tracks.random(), playlist.tracks.shuffled(), sourcePlaylist = playlist)
                        }) {
                            Icon(Icons.Rounded.Shuffle, str.shuffle, tint = SpotifySubtle, modifier = Modifier.size(24.dp))
                        }
                        LiquidGlassPlayOrb(
                            icon = Icons.Rounded.PlayArrow,
                            contentDescription = str.playAll,
                            size = 56.dp,
                            iconSize = 32.dp,
                            onClick = {
                                val playableList = visibleByOffline.filter { isTrackPlayableNow(it, state) }
                                if (playableList.isNotEmpty()) vm.playTrack(playableList.first(), playableList, sourcePlaylist = playlist)
                                else if (playlist.tracks.isNotEmpty()) vm.playTrack(playlist.tracks.first(), playlist.tracks, sourcePlaylist = playlist)
                            }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }

        if (state.isLoadingPlaylist) {
            item(key = "pl_loading") {
                Box(Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) {
                    SpotifyMelodyDots(isPlaying = true, tint = lgAccent(), dotSize = 11.dp)
                }
            }
        } else if (playlist.tracks.isEmpty()) {
            item(key = "pl_empty") {
                Column(modifier = Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.QueueMusic, null, tint = SpotifyMuted, modifier = Modifier.size(52.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        when {
                            isLocalPlaylist -> str.t("לא נמצאו קובצי שמע במכשיר", "No local audio files found")
                            isLikedPlaylist -> str.t("עדיין אין שירים שאהבת", "No Liked Songs yet")
                            isAlbum -> str.t("לא נמצאו רצועות באלבום זה", "No tracks found in this album")
                            else -> str.t("הפלייליסט עדיין ריק", "This playlist is empty")
                        },
                        color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp
                    )
                    if (isLocalPlaylist) {
                        Spacer(Modifier.height(14.dp))
                        Button(onClick = { vm.openLocalFilesPlaylist() }, colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()), shape = RoundedCornerShape(50)) {
                            Text(str.t("סרוק מכשיר עכשיו", "Scan Device Now"), fontWeight = FontWeight.Bold)
                        }
                    } else if (isAlbum && !state.settings.offlineMode) {
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = { vm.retryLoadOpenedAlbumOrPlaylist(playlist) },
                            colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("חפש וטען את שירי האלבום", "Find & Load Album Tracks"), fontWeight = FontWeight.Bold)
                        }
                    } else if (!isAlbum && !isLikedPlaylist && !state.settings.offlineMode) {
                        Spacer(Modifier.height(4.dp))
                        Text(str.t("חפש שירים להוסיף או תן ל-AI למלא אותו בשבילך.", "Search songs to add or let AI fill it for you."), color = SpotifySubtle, fontSize = 13.sp)
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { if (isUserOwned) showAddSongsSheet = true else { vm.openPlaylist(null); vm.selectTab(MainTab.SEARCH) } }, colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()), shape = RoundedCornerShape(50)) {
                                Text(str.t("הוסף שירים", "Add Songs"), fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(onClick = { vm.loadMoreTracksForPlaylist(playlist) }, shape = RoundedCornerShape(50)) {
                                Icon(Icons.Rounded.AutoAwesome, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(str.t("מלא עם AI", "Fill with AI"), color = SpotifyWhite, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        } else {
            itemsIndexed(keyedFiltered, key = { _, pair -> pair.first }) { idx, (itemKey, track) ->
                val isExplicitBlocked = !state.settings.allowExplicit && track.isExplicit
                val isUnavailable = !isTrackPlayableNow(track, state) ||
                    isExplicitBlocked ||
                    track.id in state.hiddenTrackIds ||
                    SnoozeTrackHelper.isSnoozed(track.id, state.snoozedTracks)
                if (!isUnavailable || state.settings.showUnplayableSongs) {
                    val activeFrom = plDragFromIdx
                    val activeTo = plDragTargetIdx
                    val isDraggedPlaceholder = canDragReorderPl && plDragItemKey != null && plDragItemKey == itemKey
                    val rawShiftY = when {
                        !canDragReorderPl || activeFrom == null || activeTo < 0 || isDraggedPlaceholder -> 0f
                        activeFrom < activeTo && idx in (activeFrom + 1)..activeTo -> -plDragItemHeightPx
                        activeFrom > activeTo && idx in activeTo until activeFrom -> plDragItemHeightPx
                        else -> 0f
                    }
                    val shiftYAnim = remember(itemKey, playlist.id) { Animatable(0f) }
                    LaunchedEffect(activeFrom != null, rawShiftY) {
                        if (activeFrom == null) {
                            shiftYAnim.snapTo(0f)
                        } else {
                            shiftYAnim.animateTo(
                                targetValue = rawShiftY,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            )
                        }
                    }
                    val appliedShiftY = if (activeFrom != null) shiftYAnim.value else 0f

                    var rowSwipeOffsetPx by remember(track.id, playlist.id, editOrderMode) { mutableFloatStateOf(0f) }
                    var rowDraggingHoriz by remember(track.id, playlist.id, editOrderMode) { mutableStateOf(false) }
                    var rowDismissed by remember(track.id, playlist.id, editOrderMode) { mutableStateOf(false) }
                    val rowDismissThresholdPx = remember(density) { with(density) { 84.dp.toPx() } }
                    val animatedRowSwipePx by animateFloatAsState(
                        targetValue = rowSwipeOffsetPx,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "pl_edit_row_swipe_x"
                    )
                    val displayRowSwipePx = if (rowDraggingHoriz) rowSwipeOffsetPx else animatedRowSwipePx
                    val animatedRowAlpha by animateFloatAsState(
                        targetValue = if (rowDismissed) 0f else 1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        ),
                        label = "pl_edit_row_alpha"
                    )
                    LaunchedEffect(rowDismissed) {
                        if (rowDismissed) {
                            kotlinx.coroutines.delay(210L)
                            val origIdx = playlist.tracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                            PlaylistRemoveUndoBus.record(playlist.id, track, origIdx)
                            Snapshot.withMutableSnapshot {
                                localPlTracks = localPlTracks.filterNot { it.id == track.id }
                                plOptimisticLockUntilMs = System.currentTimeMillis() + 450L
                            }
                            vm.removeTrackFromPlaylist(playlist.id, track.id)
                            rowDismissed = false
                            rowSwipeOffsetPx = 0f
                            rowDraggingHoriz = false
                        }
                    }
                    val canSwipeRemoveRow = canDragReorderPl && isUserOwned && plDragFromIdx == null && !rowDismissed
                    val editRowSwipeMod = if (canSwipeRemoveRow) {
                        Modifier.pointerInput(track.id, playlist.id) {
                            detectHorizontalDragGestures(
                                onDragStart = { rowDraggingHoriz = true },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    val maxDrag = plBoxWidthPx.coerceAtLeast(360f)
                                    rowSwipeOffsetPx = (rowSwipeOffsetPx + dragAmount).coerceIn(-maxDrag, maxDrag)
                                },
                                onDragEnd = {
                                    rowDraggingHoriz = false
                                    if (kotlin.math.abs(rowSwipeOffsetPx) >= rowDismissThresholdPx) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        rowDismissed = true
                                        val exitX = plBoxWidthPx.coerceAtLeast(480f) * 1.05f
                                        rowSwipeOffsetPx = if (rowSwipeOffsetPx >= 0f) exitX else -exitX
                                    } else {
                                        rowSwipeOffsetPx = 0f
                                    }
                                },
                                onDragCancel = {
                                    rowDraggingHoriz = false
                                    rowSwipeOffsetPx = 0f
                                }
                            )
                        }
                    } else Modifier

                    // NOTE: Never apply animateContentSize()/clipToBounds() before vertical translationY,
                    // otherwise bypassed tracks get clipped invisible while gliding into the vacated slot!
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                translationY = appliedShiftY
                                alpha = if (isDraggedPlaceholder) 0f else animatedRowAlpha
                            }
                            .padding(horizontal = 8.dp)
                            .then(editRowSwipeMod)
                    ) {
                        if (canDragReorderPl && (kotlin.math.abs(displayRowSwipePx) > 8f || rowDismissed)) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF4A1D1D))
                                    .padding(horizontal = 20.dp),
                                contentAlignment = if (displayRowSwipePx >= 0f) Alignment.CenterStart else Alignment.CenterEnd
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        str.t("הסר מהרשימה", "Remove"),
                                        color = Color(0xFFFF8A80),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { translationX = displayRowSwipePx }
                        ) {
                        if (multiSelectMode && !isLocalPlaylist) {
                            val isSel = track.id in selectedTrackIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSel) lgHighlightTint() else Color.Transparent)
                                    .clickable {
                                        selectedTrackIds = if (isSel) selectedTrackIds - track.id else selectedTrackIds + track.id
                                    }
                                    .padding(horizontal = 6.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isSel,
                                    onCheckedChange = { on -> selectedTrackIds = if (on) selectedTrackIds + track.id else selectedTrackIds - track.id },
                                    colors = CheckboxDefaults.colors(checkedColor = lgAccent())
                                )
                                ArtworkImage(track.artworkUrl, track.title, Modifier.size(46.dp), trackId = track.id, targetSizePx = 140)
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(track.title, color = if (isSel) lgAccent() else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(track.artist, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        } else if (isLocalPlaylist && localAudioEditMode) {
                            val isLocalSel = track.id in selectedLocalTrackIds
                            LocalAudioInlineEditableRow(
                                track = track,
                                selected = isLocalSel,
                                isPlayingCurrent = state.currentTrack?.id == track.id,
                                onToggleSelect = {
                                    selectedLocalTrackIds = if (isLocalSel) selectedLocalTrackIds - track.id else selectedLocalTrackIds + track.id
                                },
                                onRenameClick = { inlineLocalActionTarget = track to LocalAudioEditAction.RENAME },
                                onDeleteClick = { bulkDeleteLocalTargets = listOf(track) }
                            )
                        } else TrackRowItem(
                            track = track,
                            isOffline = track.id in state.offlineTrackIds,
                            isDownloading = track.id in state.downloadingIds,
                            downloadPct = state.downloadProgress[track.id],
                            isPlayingCurrent = state.currentTrack?.id == track.id,
                            isAudioPlaying = state.isPlaying,
                            isUnavailable = isUnavailable,
                            showDownloadButton = !isLocalPlaylist && track.source != StreamSource.LOCAL && !state.settings.offlineMode,
                            isEditOrderMode = canDragReorderPl,
                            dragHandleModifier = Modifier,
                            isBeingDragged = false,
                            onRemoveFromPlaylist = if (isUserOwned) { {
                                if (plDragFromIdx == null && !rowDismissed) {
                                    rowDismissed = true
                                    val exitX = plBoxWidthPx.coerceAtLeast(480f) * 1.05f
                                    rowSwipeOffsetPx = if (isRtlLayout) -exitX else exitX
                                }
                            } } else null,
                            onKeepSmartClick = if (track.isSmartInjected) { { vm.keepSmartTrackInPlaylist(playlist.id, track) } } else null,
                            onClick = {
                                if (plDragFromIdx == null) {
                                    if (isExplicitBlocked) {
                                        vm.notifyStatus(str.t("תוכן בוטה (Explicit) חסום בהגדרות הפרטיות", "Explicit content is blocked in Privacy settings"))
                                    } else {
                                        vm.playTrack(track, playlist.tracks, sourcePlaylist = playlist)
                                    }
                                }
                            },
                            onDownloadClick = { vm.downloadOffline(track) },
                            onMoreClick = { vm.openTrackOptions(track) },
                            isLiked = state.likedTracks.any { it.id == track.id },
                            onLikeClick = { vm.toggleLike(track) },
                            onSwipeQueue = { vm.addTrackToQueueAllowDuplicate(track) },
                            onSwipeSnooze = { vm.toggleSnoozeTrack(track) },
                            isInQueue = state.queue.indices.any { qi -> qi != state.currentIndex && state.queue[qi].id == track.id },
                            onSwipeRemoveFromQueue = { vm.removeTrackFromQueueBySwipe(track) }
                        )
                        }
                    }
                }
            }

            if (isUserOwned && spExtrasPl.playlistRecommendedSongsEnabled && !state.settings.offlineMode) {
                item(key = "pl_recommended_songs") {
                    PlaylistRecommendedSongsSection(playlist = playlist, state = state, vm = vm)
                }
            }

            if (!playlist.id.startsWith("virtual_") && !isAlbum && !state.settings.offlineMode) {
                item(key = "pl_load_more") {
                    val moreLabel = when {
                        playlist.isAudiobookPlaylist -> str.t("טען עוד ספרי שמע", "Load more audiobooks")
                        playlist.isPodcastPlaylist -> str.t("טען עוד פרקים", "Load more episodes")
                        else -> str.loadMore
                    }
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        OutlinedButton(onClick = { vm.loadMoreTracksForPlaylist(playlist) }, enabled = !state.isExpandingPlaylist, shape = RoundedCornerShape(50)) {
                            if (state.isExpandingPlaylist) CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            else Icon(Icons.Rounded.Add, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(moreLabel, color = SpotifyWhite, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    // Elevated Floating Dragged Track Card for Playlist Reorder (0 jumps, smooth spring settle!)
    val activePlFrom = plDragFromIdx
    val floatingPlTrack = activePlFrom?.let { keyedFiltered.getOrNull(it)?.second }
    if (canDragReorderPl && activePlFrom != null && floatingPlTrack != null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .zIndex(20f)
                .graphicsLayer {
                    translationY = if (plIsSettling) plFloatingYAnim.value else plDragFloatingY
                    scaleX = plFloatingScaleAnim.value
                    scaleY = plFloatingScaleAnim.value
                    shadowElevation = 18f
                }
                .clip(RoundedCornerShape(12.dp))
                .background(if (lgPl.isActive) lgHighlightTint() else omniBeatGlassSafeColor(Color(0xFF233229)))
                .border(1.dp, lgAccent().copy(alpha = 0.72f), RoundedCornerShape(12.dp))
        ) {
            TrackRowItem(
                track = floatingPlTrack,
                isOffline = floatingPlTrack.id in state.offlineTrackIds,
                isDownloading = floatingPlTrack.id in state.downloadingIds,
                downloadPct = state.downloadProgress[floatingPlTrack.id],
                containerColor = Color.Transparent,
                isPlayingCurrent = state.currentTrack?.id == floatingPlTrack.id,
                isAudioPlaying = state.isPlaying,
                showDownloadButton = false,
                isEditOrderMode = true,
                isBeingDragged = true,
                onRemoveFromPlaylist = {},
                onClick = {},
                onDownloadClick = {},
                onMoreClick = {}
            )
        }
    }

    if (isLocalPlaylist) {
        val selectedLocalList = remember(localPlTracks, selectedLocalTrackIds) {
            localPlTracks.filter { it.id in selectedLocalTrackIds }
        }
        LocalAudioInlineSelectionBar(
            visible = localAudioEditMode && localPlTracks.isNotEmpty(),
            selectedCount = selectedLocalList.size,
            totalCount = localPlTracks.size,
            str = str,
            onToggleSelectAll = {
                selectedLocalTrackIds = if (selectedLocalList.size == localPlTracks.size) emptySet()
                else localPlTracks.map { it.id }.toSet()
            },
            onRenameSingle = {
                selectedLocalList.firstOrNull()?.let { inlineLocalActionTarget = it to LocalAudioEditAction.RENAME }
            },
            onDetailsSingle = {
                selectedLocalList.firstOrNull()?.let { inlineLocalActionTarget = it to LocalAudioEditAction.DETAILS }
            },
            onShareSingle = {
                selectedLocalList.firstOrNull()?.let { trk ->
                    val uri = LocalMediaFileOps.resolveAudioContentUriForTrack(context, trk)
                    if (uri != null) LocalMediaFileOps.shareMediaFile(context, uri, "audio/*", trk.title)
                }
            },
            onDeleteSelected = {
                if (selectedLocalList.isNotEmpty()) bulkDeleteLocalTargets = selectedLocalList
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (state.currentTrack != null) 128.dp else 72.dp)
        )
    }

    if (!isLocalPlaylist) {
        val selectedBatchTracks = remember(localPlTracks, selectedTrackIds) {
            localPlTracks.filter { it.id in selectedTrackIds }
        }
        PlaylistMultiSelectBar(
            visible = multiSelectMode && localPlTracks.isNotEmpty(),
            selectedCount = selectedBatchTracks.size,
            totalCount = localPlTracks.size,
            isUserOwned = isUserOwned,
            isOfflineMode = state.settings.offlineMode,
            str = str,
            onToggleSelectAll = {
                selectedTrackIds = if (selectedBatchTracks.size >= localPlTracks.size) emptySet()
                else localPlTracks.map { it.id }.toSet()
            },
            onQueueSelected = {
                if (selectedBatchTracks.isNotEmpty()) {
                    vm.enqueuePlaylist(Playlist(id = "sel_q", name = "${selectedBatchTracks.size} ${str.songs}", tracks = selectedBatchTracks), playNext = false)
                    multiSelectMode = false
                    selectedTrackIds = emptySet()
                }
            },
            onCopyToPlaylist = {
                if (selectedBatchTracks.isNotEmpty()) showBatchCopySheet = true
            },
            onDownloadSelected = {
                if (selectedBatchTracks.isNotEmpty()) {
                    vm.downloadEntirePlaylist(Playlist(id = "sel_dl_${playlist.id}", name = playlist.name, tracks = selectedBatchTracks))
                    multiSelectMode = false
                    selectedTrackIds = emptySet()
                }
            },
            onRemoveSelected = {
                if (selectedBatchTracks.isNotEmpty() && isUserOwned) {
                    vm.batchRemoveTracksFromPlaylist(playlist.id, selectedTrackIds)
                    multiSelectMode = false
                    selectedTrackIds = emptySet()
                }
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (state.currentTrack != null) 128.dp else 72.dp)
        )
    }

    val pendingPlUndo by PlaylistRemoveUndoBus.pending.collectAsState()
    val activeUndoForThisPl = pendingPlUndo?.takeIf { it.playlistId == playlist.id && isUserOwned }
    LaunchedEffect(activeUndoForThisPl?.timestampMs) {
        if (activeUndoForThisPl != null) {
            delay(5_500L)
            if (PlaylistRemoveUndoBus.pending.value?.timestampMs == activeUndoForThisPl.timestampMs) {
                PlaylistRemoveUndoBus.clear()
            }
        }
    }
    UndoActionBanner(
        visible = activeUndoForThisPl != null && !multiSelectMode,
        message = activeUndoForThisPl?.let { str.t("הוסר: ${it.track.title}", "Removed: ${it.track.title}") }.orEmpty(),
        undoLabel = str.t("בטל", "Undo"),
        onUndo = {
            activeUndoForThisPl?.let { u ->
                PlaylistRemoveUndoBus.clear()
                vm.restoreTrackInPlaylist(u.playlistId, u.track, u.originalIndex)
            }
        },
        onDismiss = { PlaylistRemoveUndoBus.clear() },
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(bottom = if (state.currentTrack != null) 136.dp else 80.dp)
    )
    }
    }

    inlineLocalActionTarget?.let { (targetTrk, act) ->
        LocalAudioTrackFileEditHost(
            track = targetTrk,
            action = act,
            vm = vm,
            str = str,
            onDismiss = { inlineLocalActionTarget = null }
        )
    }

    if (bulkDeleteLocalTargets.isNotEmpty()) {
        LocalAudioBulkDeleteHost(
            tracksToDelete = bulkDeleteLocalTargets,
            vm = vm,
            str = str,
            onCompleted = {
                bulkDeleteLocalTargets = emptyList()
                selectedLocalTrackIds = emptySet()
            },
            onDismiss = { bulkDeleteLocalTargets = emptyList() }
        )
    }

    // Complete Liked Songs Options Sheet
    if (showLikedOptions && isLikedPlaylist) {
        ModalBottomSheet(onDismissRequest = { showLikedOptions = false }, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                Text(str.likedSongs, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp)
                Text("${playlist.tracks.size} ${str.songs}", color = SpotifySubtle, fontSize = 12.sp)
                HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 12.dp))
                OptionSheetRow(Icons.Rounded.PlaylistAdd, str.t("ייצוא לפלייליסט חדש", "Export to New Playlist"), tint = lgAccent()) { showLikedOptions = false; showExportLikedDialog = true }
                if (playlist.tracks.isNotEmpty()) {
                    OptionSheetRow(Icons.Rounded.SportsEsports, str.t("אכול את הפלייליסט! (משחק סנייק)", "Eat This Playlist! (Snake Game)"), tint = lgAccent()) { showLikedOptions = false; showEatThisPlaylistGame = true }
                }
                OptionSheetRow(Icons.Rounded.AccessTime, str.t("מיין לפי תאריך הוספה (חדש לישן)", "Sort: Recently Added")) { showLikedOptions = false; vm.sortLikedSongs("recent") }
                OptionSheetRow(Icons.Rounded.History, str.t("מיין לפי ותק (ישן לחדש)", "Sort: Oldest First")) { showLikedOptions = false; vm.sortLikedSongs("oldest") }
                OptionSheetRow(Icons.Rounded.SortByAlpha, str.t("מיין א'-ב' לפי שם שיר", "Sort: Title A-Z")) { showLikedOptions = false; vm.sortLikedSongs("title") }
                OptionSheetRow(Icons.Rounded.Person, str.t("מיין א'-ב' לפי אמן", "Sort: Artist A-Z")) { showLikedOptions = false; vm.sortLikedSongs("artist") }
                OptionSheetRow(Icons.Rounded.Shuffle, str.t("ערבב סדר רשימה קבוע", "Shuffle Order Permanently")) { showLikedOptions = false; vm.sortLikedSongs("shuffle") }
                OptionSheetRow(Icons.Rounded.AutoFixHigh, str.t("נקה כפילויות", "Remove Duplicates")) { showLikedOptions = false; vm.removeDuplicatesFromLikedSongs() }
                if (!state.settings.offlineMode && playlist.tracks.isNotEmpty()) {
                    val likedDlIcon = if (allDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.DownloadForOffline
                    val likedDlLabel = when {
                        isBulkDownloadingThis -> str.t("עצור הורדת שירים שאהבת (${state.bulkDownloadDone}/${state.bulkDownloadTotal})", "Cancel Liked Download (${state.bulkDownloadDone}/${state.bulkDownloadTotal})")
                        allDownloaded -> str.t("כל השירים שאהבת כבר באופליין", "All Liked Songs Downloaded")
                        else -> str.t("הורד את כל השירים שאהבת לאופליין", "Download All Liked Offline")
                    }
                    val likedDlTint = when {
                        isBulkDownloadingThis -> Color(0xFFFF8A80)
                        allDownloaded -> lgAccent()
                        else -> SpotifyWhite
                    }
                    OptionSheetRow(likedDlIcon, likedDlLabel, tint = likedDlTint) { showLikedOptions = false; vm.downloadEntirePlaylist(playlist) }
                }
                if (playlist.tracks.isNotEmpty()) {
                    OptionSheetRow(Icons.Rounded.Share, str.t("שתף אוסף כקישור לאפליקציה (ללא הגבלה)", "Share Full Collection Link")) {
                        showLikedOptions = false
                        vm.sharePlaylistExternallyUnlimited(playlist) { link, shareBody ->
                            clipboard.setText(AnnotatedString(link))
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"; putExtra(Intent.EXTRA_TEXT, shareBody)
                            }, str.t("שתף", "Share")))
                        }
                    }
                    HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 8.dp))
                    OptionSheetRow(Icons.Rounded.DeleteSweep, str.t("נקה את כל השירים שאהבת", "Clear All Liked Songs"), tint = Color(0xFFFF6B6B)) { showLikedOptions = false; showClearLikedConfirm = true }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showExportLikedDialog) {
        AlertDialog(
            onDismissRequest = { showExportLikedDialog = false },
            containerColor = lgSurfaceBg(),
            title = { Text(str.t("ייצוא השירים שאהבת לפלייליסט", "Export Liked Songs to Playlist"), color = SpotifyWhite) },
            text = { OutlinedTextField(value = exportLikedName, onValueChange = { exportLikedName = it }, label = { Text(str.t("שם הפלייליסט החדש", "New Playlist Name")) }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { vm.exportLikedSongsToPlaylist(exportLikedName); showExportLikedDialog = false }) {
                    Text(str.t("ייצא", "Export"), color = lgAccent(), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { showExportLikedDialog = false }) { Text(str.cancel, color = SpotifySubtle) } }
        )
    }

    if (showClearLikedConfirm) {
        AlertDialog(
            onDismissRequest = { showClearLikedConfirm = false },
            containerColor = lgSurfaceBg(),
            title = { Text(str.t("ניקוי השירים שאהבת", "Clear Liked Songs?"), color = SpotifyWhite) },
            text = { Text(str.t("פעולה זו תסיר את כל השירים מרשימת האהובים. ניתן לייצא לפלייליסט קודם.", "This removes all songs from Liked Songs. You can export to a playlist first."), color = SpotifySubtle) },
            confirmButton = { TextButton(onClick = { vm.clearAllLikedSongs(); showClearLikedConfirm = false }) { Text(str.t("נקה הכל", "Clear All"), color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { showClearLikedConfirm = false }) { Text(str.cancel, color = SpotifySubtle) } }
        )
    }

    if (showPlOptions && isUserOwned) {
        ModalBottomSheet(onDismissRequest = { showPlOptions = false }, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                Text(playlist.name, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Spacer(Modifier.height(12.dp))

                if (showFolderPickerInSheet) {
                    Text(str.t("בחר תיקייה לפלייליסט:", "Assign to folder:"), color = SpotifySubtle, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    OptionSheetRow(Icons.Rounded.FolderOff, str.t("ללא תיקייה (ראשי)", "No Folder (Root)"), tint = if (playlist.folderId == null) lgAccent() else SpotifyWhite) { vm.assignPlaylistToFolder(playlist.id, null); showPlOptions = false }
                    state.folders.forEach { f ->
                        OptionSheetRow(folderIconFor(f.iconKey), f.name, tint = if (playlist.folderId == f.id) lgAccent() else Color(f.colorHex)) { vm.assignPlaylistToFolder(playlist.id, f.id); showPlOptions = false }
                    }
                    if (state.folders.isEmpty()) {
                        Text(str.t("עדיין אין תיקיות בספרייה", "No folders in Library yet"), color = SpotifyMuted, fontSize = 12.5.sp, modifier = Modifier.padding(vertical = 6.dp))
                    }
                    OptionSheetRow(Icons.Rounded.CreateNewFolder, str.t("+ צור תיקייה חדשה", "+ Create New Folder"), tint = lgAccent()) {
                        showPlOptions = false
                        vm.setShowCreateSheet(true)
                    }
                } else {
                    OptionSheetRow(Icons.Rounded.Add, str.t("הוסף שירים לפלייליסט", "Add Songs to Playlist"), tint = lgAccent()) { showPlOptions = false; showAddSongsSheet = true }
                    OptionSheetRow(Icons.Rounded.Edit, str.t("ערוך שם ותיאור פלייליסט", "Edit Name & Description")) { showPlOptions = false; showEditDetailsDialog = true }
                    if (playlist.tracks.isNotEmpty()) {
                        OptionSheetRow(Icons.Rounded.Checklist, str.t("בחירה מרובה של שירים", "Multi-Select Tracks")) {
                            showPlOptions = false
                            editOrderMode = false
                            multiSelectMode = !multiSelectMode
                            selectedTrackIds = emptySet()
                        }
                        OptionSheetRow(Icons.Rounded.PlaylistPlay, str.t("השמע פלייליסט הבא (Play Next)", "Play Playlist Next")) { showPlOptions = false; vm.enqueuePlaylist(playlist, playNext = true) }
                        OptionSheetRow(Icons.Rounded.QueueMusic, str.t("הוסף את כל הפלייליסט לתור", "Add Entire Playlist to Queue")) { showPlOptions = false; vm.enqueuePlaylist(playlist, playNext = false) }
                        if (!state.settings.offlineMode) {
                            OptionSheetRow(Icons.Rounded.Radio, str.t("התחל רדיו לפלייליסט", "Start Playlist Radio")) { showPlOptions = false; vm.startPlaylistRadio(playlist) }
                        }
                    }
                    if (playlist.tracks.isNotEmpty()) {
                        OptionSheetRow(Icons.Rounded.Favorite, str.t("שמור את כל השירים באהובים", "Save All Songs to Liked")) {
                            showPlOptions = false
                            vm.saveAllTracksToLiked(playlist.tracks, playlist.name)
                        }
                        OptionSheetRow(
                            Icons.Rounded.Sync,
                            if (isAutoDlEnabledForPl) str.t("כבה הורדה אוטומטית לשירים חדשים", "Disable Auto-Download Sync")
                            else str.t("הורד אוטומטית כל שיר שיתווסף לפלייליסט", "Auto-Download New Songs in Playlist"),
                            tint = if (isAutoDlEnabledForPl) lgAccent() else SpotifyWhite
                        ) {
                            showPlOptions = false
                            vm.toggleAutoDownloadPlaylist(playlist)
                        }
                        OptionSheetRow(Icons.Rounded.Description, str.t("ייצא פלייליסט (.m3u / טקסט)", "Export Playlist (.m3u / Text)")) {
                            showPlOptions = false
                            showM3uExportSheet = true
                        }
                    }
                    OptionSheetRow(Icons.Rounded.ContentCopy, str.t("שכפל פלייליסט", "Duplicate Playlist")) { showPlOptions = false; vm.duplicatePlaylist(playlist) }
                    OptionSheetRow(Icons.Rounded.CallMerge, str.t("מזג שירים מפלייליסט אחר", "Merge From Another Playlist")) { showPlOptions = false; showMergePlaylistSheet = true }
                    OptionSheetRow(Icons.Rounded.DragHandle, str.t("סדר שירים בגרירה / מחיקה", "Drag-Reorder / Remove Tracks")) { showPlOptions = false; multiSelectMode = false; editOrderMode = !editOrderMode }
                    OptionSheetRow(Icons.Rounded.FilterNone, str.t("נקה כפילויות ומיון חכם לפלייליסט", "Remove Duplicates & Smart Sort"), tint = lgAccent()) { showPlOptions = false; showSmartToolsSheet = true }
                    if (playlist.tracks.isNotEmpty()) {
                        OptionSheetRow(Icons.Rounded.SportsEsports, str.t("אכול את הפלייליסט! (משחק סנייק)", "Eat This Playlist! (Snake Game)"), tint = lgAccent()) { showPlOptions = false; showEatThisPlaylistGame = true }
                    }
                    OptionSheetRow(Icons.Rounded.AutoFixHigh, str.t("סטודיו עטיפות Pro (22 סגנונות + העלאת תמונה)", "Cover Studio Pro (22 Styles + Photo Upload)"), tint = lgAccent()) { showPlOptions = false; showProCoverStudio = true }
                    OptionSheetRow(Icons.Rounded.Palette, str.t("עורך עטיפות AI קלאסי", "Classic AI Cover Studio")) { showPlOptions = false; vm.setEditingCoverPlaylist(playlist.id) }
                    OptionSheetRow(Icons.Rounded.Folder, str.t("העבר לתיקייה", "Move to Folder")) { showFolderPickerInSheet = true }
                    OptionSheetRow(Icons.Rounded.Share, str.t("שתף קישור ישיר לאפליקציה (ללא הגבלה)", "Share Direct App Link (Unlimited)"), tint = lgAccent()) {
                        showPlOptions = false
                        vm.sharePlaylistExternallyUnlimited(playlist) { link, shareBody ->
                            clipboard.setText(AnnotatedString(link))
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareBody)
                            }, str.t("שתף פלייליסט", "Share Playlist")))
                        }
                    }
                    if (BlendTasteCodec.canSharePlaylist(playlist)) {
                        OptionSheetRow(Icons.Rounded.Send, str.t("שלח פלייליסט לצ'אט (ללא הגבלה)", "Send Full Playlist to Chat")) {
                            showPlOptions = false
                            vm.sharePlaylistToChatUnlimited(playlist, state.activeChatFriend)
                            vm.setShowMessagesSheet(true)
                        }
                    }
                    OptionSheetRow(Icons.Rounded.PushPin, if (playlist.isPinned) str.t("הסר נעיצה", "Unpin") else str.t("נעץ לראש הספרייה", "Pin to Top")) { showPlOptions = false; vm.togglePinPlaylist(playlist.id) }
                    OptionSheetRow(Icons.Rounded.Public, if (playlist.isPublic) str.t("הפוך לפרטי", "Make Private") else str.t("הפוך לציבורי", "Make Public")) { showPlOptions = false; vm.togglePlaylistFlag(playlist.id, "public") }
                    OptionSheetRow(Icons.Rounded.Groups, if (playlist.isCollaborative) str.t("כבה מצב שיתופי", "Disable Collaborative") else str.t("הפעל מצב שיתופי", "Enable Collaborative")) { showPlOptions = false; vm.togglePlaylistFlag(playlist.id, "collab") }
                    OptionSheetRow(Icons.Rounded.GraphicEq, if (playlist.isMixedMode) str.t("כבה מעברי Mix", "Disable Mix Mode") else str.t("הפעל מעברי Mix", "Enable Mix Mode")) { showPlOptions = false; vm.togglePlaylistFlag(playlist.id, "mix") }
                    OptionSheetRow(Icons.Rounded.Block, if (playlist.excludeFromTaste) str.t("כלול בפרופיל הטעם", "Include in Taste Profile") else str.t("החרג מפרופיל הטעם", "Exclude from Taste Profile")) { showPlOptions = false; vm.togglePlaylistFlag(playlist.id, "taste") }
                    HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 8.dp))
                    OptionSheetRow(Icons.Rounded.Delete, str.t("מחק פלייליסט", "Delete Playlist"), tint = Color(0xFFFF6B6B)) { showPlOptions = false; vm.deletePlaylist(playlist.id) }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showEditDetailsDialog) {
        EditPlaylistDetailsDialog(
            playlist = playlist,
            str = str,
            onSave = { n, d ->
                vm.updatePlaylistDetails(playlist.id, n, d)
                showEditDetailsDialog = false
            },
            onDismiss = { showEditDetailsDialog = false }
        )
    }

    if (showAddSongsSheet && isUserOwned) {
        InPlaylistAddSongsSheet(
            playlist = playlist,
            state = state,
            vm = vm,
            onDismiss = { showAddSongsSheet = false }
        )
    }

    if (showMergePlaylistSheet && isUserOwned) {
        MergePlaylistPickerSheet(
            targetPlaylist = playlist,
            state = state,
            vm = vm,
            onDismiss = { showMergePlaylistSheet = false }
        )
    }

    if (showBatchCopySheet && selectedTrackIds.isNotEmpty()) {
        val batchCopyList = remember(localPlTracks, selectedTrackIds) {
            localPlTracks.filter { it.id in selectedTrackIds }
        }
        BatchCopyTracksToPlaylistSheet(
            tracksToCopy = batchCopyList,
            excludePlaylistId = playlist.id,
            state = state,
            vm = vm,
            onDismiss = {
                showBatchCopySheet = false
                multiSelectMode = false
                selectedTrackIds = emptySet()
            }
        )
    }

    if (showProCoverStudio) {
        PlaylistCoverStudioProSheet(
            playlist = playlist,
            state = state,
            vm = vm,
            onDismiss = { showProCoverStudio = false }
        )
    }

    if (showSmartToolsSheet && isUserOwned) {
        PlaylistSmartToolsSheet(
            playlist = playlist,
            str = str,
            onApplyUpdatedTracks = { newTracks, msg ->
                vm.replacePlaylistTracks(playlist.id, newTracks, msg)
            },
            onDismiss = { showSmartToolsSheet = false }
        )
    }

    if (showEatThisPlaylistGame && playlist.tracks.isNotEmpty()) {
        EatThisPlaylistGameDialog(
            playlistName = playlist.name,
            tracks = playlist.tracks,
            vm = vm,
            isEn = isEn,
            onDismiss = { showEatThisPlaylistGame = false }
        )
    }

    if (showLocalFileManager) {
        LocalMediaFileManagerSheet(
            initialKind = LocalMediaKind.AUDIO,
            state = state,
            vm = vm,
            onDismiss = { showLocalFileManager = false }
        )
    }

    if (showM3uExportSheet && playlist.tracks.isNotEmpty()) {
        PlaylistM3uExportSheet(
            playlist = playlist,
            str = str,
            vm = vm,
            onDismiss = { showM3uExportSheet = false }
        )
    }

    StreamedPodcastPlayerHost(vm = vm, state = state, hostTag = "playlist")
    WorkoutPlayerHost(vm = vm, state = state, hostTag = "playlist")
    ComedyClubHost(vm = vm, state = state, hostTag = "playlist")
    MemesHubHost(vm = vm, state = state, hostTag = "playlist")
    SonifyCoolLabHost(vm = vm, state = state, hostTag = "playlist")
}

@Composable
private fun MiniBadge(text: String) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(lgCardBg()).padding(horizontal = 9.dp, vertical = 3.dp)) {
        Text(text, color = lgAccent(), fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

// =====================================================================
// 5. COMPLETE LIBRARY SCREEN
// =====================================================================
@Composable
fun LibraryScreen(state: UiState, vm: AppViewModel) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val libScope = rememberCoroutineScope()
    var showLibSearch by remember { mutableStateOf(false) }
    var showDownloadsManager by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }
    var showDeviceVideosHub by remember { mutableStateOf(false) }
    var showVideoFileEditorScreen by remember { mutableStateOf(false) }
    var showVideoCardMenu by remember { mutableStateOf(false) }
    var optionsFolder by remember { mutableStateOf<PlaylistFolder?>(null) }
    var editingFolderSheet by remember { mutableStateOf<PlaylistFolder?>(null) }
    var showCreateSubFolderForId by remember { mutableStateOf<String?>(null) }
    var showCreateRootFolderSheet by remember { mutableStateOf(false) }
    var managePlaylistsFolder by remember { mutableStateOf<PlaylistFolder?>(null) }
    var deleteConfirmFolder by remember { mutableStateOf<PlaylistFolder?>(null) }
    val smartExtrasPrefs by SonifySmartExtrasStore.prefs.collectAsState()
    LaunchedEffect(Unit) { SonifySmartExtrasStore.ensureLoaded(context) }
    val deviceVideos by DeviceVideoRepository.videos.collectAsState()

    LaunchedEffect(Unit) {
        if (DeviceVideoRepository.hasVideoPermission(context)) {
            DeviceVideoRepository.scanDeviceVideos(context)
        }
    }

    val activeFolder = state.folders.firstOrNull { it.id == state.selectedFolderId }

    val folderScopedPlaylists = remember(
        state.playlists,
        state.selectedFolderId,
        state.librarySearchQuery,
        smartExtrasPrefs.hideFolderedPlaylistsFromRoot,
        state.folders
    ) {
        val validFolderIds = state.folders.map { it.id }.toSet()
        when {
            state.librarySearchQuery.isNotBlank() && state.selectedFolderId == null -> state.playlists
            state.selectedFolderId != null -> state.playlists.filter { it.folderId == state.selectedFolderId }
            smartExtrasPrefs.hideFolderedPlaylistsFromRoot -> state.playlists.filter { it.folderId == null || it.folderId !in validFolderIds }
            else -> state.playlists
        }
    }
    val visibleSubFolders = remember(state.folders, state.selectedFolderId, state.librarySort) {
        val list = state.folders.filter { it.parentFolderId == state.selectedFolderId }
        val sorted = when (state.librarySort) {
            LibrarySort.ALPHA -> list.sortedBy { it.name.lowercase() }
            LibrarySort.DATE_ADDED -> list.sortedByDescending { it.createdAt }
            else -> list
        }
        sorted.sortedByDescending { it.isPinned }
    }
    val libSearchOutcome = remember(folderScopedPlaylists, state.librarySearchQuery, isEn) {
        if (state.librarySearchQuery.isBlank()) SmartOfflineSearchOutcome(folderScopedPlaylists, emptyList())
        else OfflineSmartSearchEngine.searchPlaylistsSmart(state.librarySearchQuery, folderScopedPlaylists, isEn)
    }
    val sortedPlaylists = remember(libSearchOutcome.results, state.librarySort, state.librarySearchQuery) {
        val base = libSearchOutcome.results
        if (state.librarySearchQuery.isNotBlank()) base
        else {
            val sorted = when (state.librarySort) {
                LibrarySort.ALPHA -> base.sortedBy { it.name.lowercase() }
                LibrarySort.CREATOR -> base.sortedBy { it.creator.lowercase() }
                LibrarySort.DATE_ADDED -> base.sortedByDescending { it.createdAt }
                else -> base
            }
            sorted.sortedByDescending { it.isPinned }
        }
    }

    val savedAlbums by SavedAlbumsStore.albums.collectAsState()
    LaunchedEffect(Unit) { SavedAlbumsStore.ensureLoaded(context) }

    val filteredSavedAlbums = remember(savedAlbums, state.librarySearchQuery) {
        val q = state.librarySearchQuery.trim().lowercase()
        if (q.isBlank()) savedAlbums
        else savedAlbums.filter { it.name.lowercase().contains(q) || it.creator.lowercase().contains(q) }
    }

    val libraryAlbums = remember(state.likedTracks, state.recentTracks, state.localAudioTracks, savedAlbums, state.librarySearchQuery) {
        val savedNames = savedAlbums.map { it.name.trim().lowercase() }.toSet()
        val q = state.librarySearchQuery.trim().lowercase()
        (state.likedTracks + state.recentTracks + state.localAudioTracks)
            .distinctBy { it.id }
            .filter { it.album.isNotBlank() && it.album.trim().lowercase() !in savedNames }
            .groupBy { it.album }
            .entries
            .filter { (albName, trks) ->
                q.isBlank() || albName.lowercase().contains(q) || trks.any { it.artist.lowercase().contains(q) }
            }
            .toList()
    }

    val playedEpisodeIdsLib by PlayedEpisodesStore.playedIds.collectAsState()
    val savedLovedPodcastsLib by SavedPodcastsStore.lovedPodcasts.collectAsState()
    val savedDownloadedPodMetaLib by SavedPodcastsStore.downloadedMeta.collectAsState()
    LaunchedEffect(Unit) {
        PlayedEpisodesStore.ensureLoaded(context)
        SavedPodcastsStore.ensureLoaded(context)
    }
    var filterUnplayedPodcastsOnly by remember { mutableStateOf(false) }
    var filterDownloadedPodcastsOnly by remember { mutableStateOf(false) }

    val lovedPodcastsCombined = remember(savedLovedPodcastsLib, state.likedTracks) {
        (savedLovedPodcastsLib + state.likedTracks.filter { it.isPodcast || it.isAudiobook }).distinctBy { it.id }
    }
    val downloadedPodcastsCount = remember(lovedPodcastsCombined, savedDownloadedPodMetaLib, state.recentTracks, state.offlineTrackIds) {
        (lovedPodcastsCombined + savedDownloadedPodMetaLib + state.recentTracks.filter { it.isPodcast || it.isAudiobook })
            .distinctBy { it.id }
            .count { it.id in state.offlineTrackIds || vm.repo.getOfflineFile(it.id).let { f -> f.exists() && f.length() > 8_192L } }
    }
    val libraryPodcasts = remember(savedLovedPodcastsLib, savedDownloadedPodMetaLib, state.likedTracks, state.recentTracks) {
        (savedLovedPodcastsLib + savedDownloadedPodMetaLib + state.likedTracks + state.recentTracks)
            .distinctBy { it.id }
            .filter { it.isPodcast || it.isAudiobook }
    }
    val displayedLibraryPodcasts = remember(libraryPodcasts, filterUnplayedPodcastsOnly, filterDownloadedPodcastsOnly, playedEpisodeIdsLib, state.offlineTrackIds) {
        libraryPodcasts.filter { ep ->
            val unplayedOk = !filterUnplayedPodcastsOnly || ep.id !in playedEpisodeIdsLib
            val downloadedOk = !filterDownloadedPodcastsOnly ||
                ep.id in state.offlineTrackIds ||
                vm.repo.getOfflineFile(ep.id).let { f -> f.exists() && f.length() > 8_192L }
            unplayedOk && downloadedOk
        }
    }

    val libListState = rememberLazyListState()
    val libScrollTopEvent by TabScrollToTopBus.events.collectAsState()
    LaunchedEffect(libScrollTopEvent) {
        if (libScrollTopEvent?.first == MainTab.LIBRARY) {
            runCatching { libListState.animateScrollToItem(0) }
        }
    }
    var isRefreshingLibrary by remember { mutableStateOf(false) }

    val lg = LocalLiquidGlass.current
    Box(modifier = Modifier.fillMaxSize().background(if (lg.isActive) Color(0xFF06080D) else SpotifyBlack)) {
        if (lg.isActive) {
            LiquidGlassAmbientBackdrop(accentColor = Color(state.dynamicAccentColor))
        }
    SonifyPullToRefreshContainer(
        isRefreshing = isRefreshingLibrary,
        onRefresh = {
            if (!isRefreshingLibrary) {
                isRefreshingLibrary = true
                libScope.launch {
                    vm.refreshOfflineStorageState()
                    vm.scanLocalFiles()
                    if (DeviceVideoRepository.hasVideoPermission(context)) {
                        runCatching { DeviceVideoRepository.scanDeviceVideos(context) }
                    }
                    delay(650L)
                    isRefreshingLibrary = false
                }
            }
        },
        isEn = isEn,
        modifier = Modifier.fillMaxSize()
    ) {
    LazyColumn(
        state = libListState,
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(bottom = 165.dp)
    ) {
        item(key = "lib_header") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (activeFolder != null) {
                        IconButton(onClick = { vm.navigateFolderUp() }, modifier = Modifier.size(34.dp)) {
                            Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, str.back, tint = SpotifyWhite)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(activeFolder.name, color = SpotifyWhite, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else {
                        val libUiAccent = lgAccent()
                        val libUiSec = lgSecondary()
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .then(
                                    if (lg.isActive) Modifier.background(Brush.linearGradient(listOf(libUiAccent, libUiSec))).border(1.dp, Color.White.copy(alpha = 0.50f), CircleShape)
                                    else Modifier.background(lgAccent())
                                )
                                .lgPress(cornerRadius = 50.dp) { vm.setShowStatsSheet(true) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(state.settings.jamUserDisplayName.firstOrNull()?.uppercase() ?: "O", color = if (lg.isActive) Color.White else Color.Black, fontWeight = FontWeight.Black)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(str.yourLibrary, color = SpotifyWhite, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
                Row(
                    modifier = Modifier.then(
                        if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 50.dp, tintStrength = 0.28f).padding(horizontal = 4.dp)
                        else Modifier
                    ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        val activeDlCount = state.downloadingIds.size
                        IconButton(onClick = { showDownloadsManager = true }) {
                            Icon(
                                Icons.Rounded.DownloadForOffline,
                                str.t("מנהל הורדות", "Downloads Manager"),
                                tint = if (activeDlCount > 0) lgAccent() else SpotifyWhite
                            )
                        }
                        if (activeDlCount > 0) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 6.dp, end = 6.dp)
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(lgAccent()),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("$activeDlCount", color = lgOnAccent(), fontSize = 8.5.sp, fontWeight = FontWeight.Black)
                            }
                        }
                    }
                    IconButton(onClick = { showLibSearch = !showLibSearch }) { Icon(Icons.Rounded.Search, str.search, tint = SpotifyWhite) }
                    IconButton(onClick = { vm.toggleLibraryGrid() }) { Icon(if (state.libraryGridView) Icons.Rounded.ViewList else Icons.Rounded.GridView, "Layout", tint = SpotifyWhite) }
                    IconButton(onClick = { vm.setShowCreateSheet(true) }) { Icon(Icons.Rounded.Add, str.create, tint = SpotifyWhite) }
                }
            }
        }

        if (activeFolder != null) {
            item(key = "lib_folder_breadcrumbs") {
                FolderBreadcrumbsRow(
                    activeFolder = activeFolder,
                    allFolders = state.folders,
                    str = str,
                    onSelectFolder = { vm.selectFolder(it) }
                )
            }
            item(key = "lib_folder_hero") {
                FolderHeroHeaderCard(
                    folder = activeFolder,
                    allFolders = state.folders,
                    allPlaylists = state.playlists,
                    showCollage = smartExtrasPrefs.showFolderArtCollage,
                    str = str,
                    onPlayAll = { vm.playAllInFolder(activeFolder.id, shuffle = false) },
                    onShuffleAll = { vm.playAllInFolder(activeFolder.id, shuffle = true) },
                    onAddPlaylists = { managePlaylistsFolder = activeFolder },
                    onOpenOptions = { optionsFolder = activeFolder }
                )
            }
        }

        if (showLibSearch) {
            item(key = "lib_search") {
                OutlinedTextField(
                    value = state.librarySearchQuery, onValueChange = { vm.onLibrarySearchChange(it) },
                    placeholder = { Text(str.searchInLibrary) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            if (state.librarySearchQuery.isNotBlank() && sortedPlaylists.isEmpty()) {
                item(key = "lib_dym_empty") {
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        DidYouMeanOfflineScreen(
                            query = state.librarySearchQuery.trim(),
                            suggestions = libSearchOutcome.didYouMean,
                            keyboardFixedQuery = libSearchOutcome.keyboardFixedQuery,
                            quickFallbackTopics = if (isEn) listOf("Workout", "Chill", "Israeli", "Pop", "Rock") else listOf("אימון", "שקט", "ישראלי", "פופ", "מזרחית"),
                            isEn = isEn,
                            emptyHeadlineHe = "לא נמצאו פלייליסטים תואמים בספרייה",
                            emptyHeadlineEn = "No matching playlists in Library",
                            onSelectSuggestion = { sug -> vm.onLibrarySearchChange(sug) },
                            onClearQuery = { vm.onLibrarySearchChange("") }
                        )
                    }
                }
            } else if (state.librarySearchQuery.isNotBlank() && libSearchOutcome.didYouMean.isNotEmpty() && libSearchOutcome.usedFuzzyOrSynonymFallback) {
                item(key = "lib_dym_strip") {
                    DidYouMeanInlineStrip(
                        suggestions = libSearchOutcome.didYouMean,
                        isEn = isEn,
                        onSelectSuggestion = { sug -> vm.onLibrarySearchChange(sug) },
                        modifier = Modifier.padding(horizontal = 14.dp)
                    )
                }
            }
        }

        if (activeFolder == null) {
            item(key = "lib_filters") {
                val visibleFilters = remember(state.folders.size) {
                    LibraryFilter.entries.filter { it != LibraryFilter.FOLDERS || state.folders.isNotEmpty() }
                }
                if (lg.isActive) {
                    LiquidGlassSegmentedBar(
                        items = visibleFilters,
                        selectedItem = state.libraryFilter,
                        labelFor = { it.label(isEn) },
                        onSelect = { vm.setLibraryFilter(it) },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                } else {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(visibleFilters) { f ->
                            val sel = state.libraryFilter == f
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (sel) lgAccent() else lgCardBg())
                                    .lgPress { vm.setLibraryFilter(f) }
                                    .padding(horizontal = 13.dp, vertical = 7.dp)
                            ) {
                                Text(f.label(isEn), color = if (sel) Color.Black else SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        item(key = "lib_sort_row") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { showSortSheet = true }.padding(vertical = 4.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Sort, null, tint = SpotifySubtle, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(state.librarySort.label(isEn), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                if (state.deletedPlaylists.isNotEmpty()) {
                    Row(
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(lgCardBg())
                            .clickable { vm.setShowRecoverSheet(true) }.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Restore, null, tint = lgAccent(), modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("${str.t("שחזור", "Recover")} (${state.deletedPlaylists.size})", color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        if (activeFolder == null && (state.libraryFilter == LibraryFilter.ALL || state.libraryFilter == LibraryFilter.PLAYLISTS || state.libraryFilter == LibraryFilter.OFFLINE)) {
            item(key = "lib_virtual_cards") {
                Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.libraryFilter != LibraryFilter.OFFLINE) {
                        LibrarySpecialRow(str.likedSongs, "${state.likedTracks.size} ${str.songs}", 0xFF503750, Icons.Rounded.Favorite) { vm.openLikedSongsPlaylist() }
                    }
                    val showPodcastsCategoryRow = if (state.libraryFilter == LibraryFilter.OFFLINE) {
                        downloadedPodcastsCount > 0
                    } else {
                        lovedPodcastsCombined.isNotEmpty() || downloadedPodcastsCount > 0
                    }
                    if (showPodcastsCategoryRow) {
                        val podCardSub = str.t(
                            "${lovedPodcastsCombined.size} פרקים אהובים • $downloadedPodcastsCount הורדו",
                            "${lovedPodcastsCombined.size} loved • $downloadedPodcastsCount downloaded"
                        )
                        LibrarySpecialRow(
                            title = str.t("פודקאסטים", "Podcasts"),
                            subtitle = podCardSub,
                            bgHex = 0xFFF59E0B,
                            icon = Icons.Rounded.Podcasts,
                            bgEndHex = 0xFFC2410C
                        ) { LovedPodcastsLibraryController.open() }
                    }
                    LibrarySpecialRow(str.offlineDownloads, "${state.offlineTrackIds.size} ${str.songs} • ${String.format("%.1f", vm.repo.getOfflineSizeMb())} MB", 0xFF007A5E, Icons.Rounded.DownloadDone) { vm.openOfflineDownloadsPlaylist() }
                    LibrarySpecialRow(
                        str.t("קבצי שמע במכשיר", "Device Audio Files"),
                        "${state.localAudioTracks.size} ${str.songs} • ${str.t("אחסון מקומי", "Local Storage")}",
                        0xFF1E3264,
                        Icons.Rounded.MusicNote
                    ) { vm.openLocalFilesPlaylist() }
                    val videoSub = if (deviceVideos.isNotEmpty()) {
                        val moviesCount = deviceVideos.count { it.isMovieLike }
                        if (moviesCount > 0) "${deviceVideos.size} ${str.t("סרטונים", "videos")} • $moviesCount ${str.t("סרטים", "movies")}"
                        else "${deviceVideos.size} ${str.t("סרטונים", "videos")} • ${str.t("מסך סרטים ווידאו", "Movies & Video Cinema")}"
                    } else {
                        str.t("סרטים וסרטונים • אחסון מקומי", "Movies & Videos • Local Storage")
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (lg.isActive) {
                                    Modifier
                                        .liquidGlassCard(cornerRadius = 16.dp, tintStrength = 0.22f)
                                        .liquidGlassClickable(cornerRadius = 16.dp, pressedScale = 0.97f) { showDeviceVideosHub = true }
                                } else {
                                    Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(lgSurfaceBg())
                                        .lgPress(pressedScale = 0.98f) { showDeviceVideosHub = true }
                                }
                            )
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DeviceVideoLibraryIconBox(size = 52.dp, cornerRadius = 8.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(str.t("קובצי וידאו במכשיר", "Device Video Files"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(videoSub, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Box {
                            IconButton(
                                onClick = { showVideoCardMenu = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Rounded.MoreVert, str.t("אפשרויות וידאו", "Video Options"), tint = SpotifySubtle, modifier = Modifier.size(19.dp))
                            }
                            DropdownMenu(
                                expanded = showVideoCardMenu,
                                onDismissRequest = { showVideoCardMenu = false },
                                containerColor = lgSurfaceBg()
                            ) {
                                DropdownMenuItem(
                                    text = { Text(str.t("מסך סרטים ווידאו (קולנוע)", "Movies & Video Cinema"), color = SpotifyWhite) },
                                    leadingIcon = { Icon(Icons.Rounded.Movie, null, tint = SpotifyWhite, modifier = Modifier.size(18.dp)) },
                                    onClick = { showVideoCardMenu = false; showDeviceVideosHub = true }
                                )
                                DropdownMenuItem(
                                    text = { Text(str.t("עריכה וניהול קבצי וידאו", "Manage & Edit Video Files"), color = lgAccent(), fontWeight = FontWeight.Bold) },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, null, tint = lgAccent(), modifier = Modifier.size(18.dp)) },
                                    onClick = { showVideoCardMenu = false; showVideoFileEditorScreen = true }
                                )
                                DropdownMenuItem(
                                    text = { Text(str.t("סרוק וידאו מחדש", "Rescan Videos"), color = SpotifySubtle) },
                                    leadingIcon = { Icon(Icons.Rounded.Refresh, null, tint = SpotifySubtle, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        showVideoCardMenu = false
                                        if (DeviceVideoRepository.hasVideoPermission(context)) {
                                            vm.notifyStatus(str.t("סורק קובצי וידאו במכשיר...", "Scanning device videos..."))
                                            libScope.launch {
                                                DeviceVideoRepository.scanDeviceVideos(context)
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        if (visibleSubFolders.isNotEmpty() && (activeFolder != null || state.libraryFilter == LibraryFilter.FOLDERS || state.libraryFilter == LibraryFilter.ALL)) {
            item(key = "lib_folders_hdr") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (activeFolder != null) str.t("תתי-תיקיות (${visibleSubFolders.size})", "Sub-Folders (${visibleSubFolders.size})")
                        else str.t("תיקיות פלייליסטים (${visibleSubFolders.size})", "Playlist Folders (${visibleSubFolders.size})"),
                        color = SpotifySubtle,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        str.t("+ תיקייה חדשה", "+ New Folder"),
                        color = lgAccent(),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.clickable {
                            if (activeFolder != null) showCreateSubFolderForId = activeFolder.id
                            else showCreateRootFolderSheet = true
                        }.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }
            if (state.libraryGridView) {
                items(visibleSubFolders.chunked(2), key = { "fgrid_${it.first().id}" }) { row ->
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { folder ->
                            FolderGridCard(
                                folder = folder,
                                allFolders = state.folders,
                                allPlaylists = state.playlists,
                                showCollage = smartExtrasPrefs.showFolderArtCollage,
                                str = str,
                                modifier = Modifier.weight(1f),
                                onOpen = { vm.selectFolder(folder.id) },
                                onMoreClick = { optionsFolder = folder }
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                items(visibleSubFolders, key = { "fld_${it.id}" }) { folder ->
                    FolderListRow(
                        folder = folder,
                        allFolders = state.folders,
                        allPlaylists = state.playlists,
                        showCollage = smartExtrasPrefs.showFolderArtCollage,
                        str = str,
                        onOpen = { vm.selectFolder(folder.id) },
                        onMoreClick = { optionsFolder = folder }
                    )
                }
            }
        }

        if (activeFolder == null && state.libraryFilter == LibraryFilter.ALBUMS) {
            if (filteredSavedAlbums.isEmpty() && libraryAlbums.isEmpty()) {
                item { Text(str.t("אין אלבומים שמורים עדיין", "No saved albums yet"), color = SpotifySubtle, modifier = Modifier.padding(20.dp)) }
            } else {
                if (filteredSavedAlbums.isNotEmpty()) {
                    item(key = "lib_saved_alb_hdr") {
                        Text(
                            text = str.t("אלבומים ששמרת (${filteredSavedAlbums.size})", "Saved Albums (${filteredSavedAlbums.size})"),
                            color = lgAccent(),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                    items(filteredSavedAlbums, key = { "savedalb_${it.id}_${it.name}" }) { alb ->
                        val cover = alb.coverUrl.ifBlank { alb.tracks.firstOrNull()?.artworkUrl.orEmpty() }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp) else Modifier.clip(RoundedCornerShape(10.dp)))
                                .lgPress { vm.openPlaylist(alb) }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(cover, alb.name, Modifier.size(56.dp), trackId = alb.tracks.firstOrNull()?.id.orEmpty(), targetSizePx = 160)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(alb.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val cntPart = if (alb.tracks.isNotEmpty()) " • ${alb.tracks.size} ${str.songs}" else ""
                                Text("${alb.creator.ifBlank { str.t("אלבום", "Album") }}$cntPart", color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(
                                onClick = { vm.toggleSaveAlbum(alb) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Rounded.BookmarkAdded, str.t("הסר אלבום", "Unsave Album"), tint = lgAccent(), modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
                if (libraryAlbums.isNotEmpty()) {
                    if (filteredSavedAlbums.isNotEmpty()) {
                        item(key = "lib_auto_alb_hdr") {
                            Text(
                                text = str.t("מהשירים שלך", "From Your Songs"),
                                color = SpotifySubtle,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                    }
                    items(libraryAlbums, key = { "libalb_${it.key}" }) { (albumName, albumTracks) ->
                        val albPl = remember(albumName, albumTracks) {
                            Playlist(
                                id = "alb_lib_${albumName.hashCode()}",
                                name = albumName,
                                creator = albumTracks.first().artist,
                                coverUrl = albumTracks.first().artworkUrl,
                                tracks = albumTracks,
                                isRemote = true,
                                aiStyleTag = "ALBUM"
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().lgPress {
                                vm.openPlaylist(albPl)
                            }.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(albumTracks.first().artworkUrl, albumName, Modifier.size(56.dp), trackId = albumTracks.first().id, targetSizePx = 160)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(albumName, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${albumTracks.first().artist} • ${albumTracks.size} ${str.songs}", color = SpotifySubtle, fontSize = 12.sp)
                            }
                            IconButton(
                                onClick = { vm.toggleSaveAlbum(albPl) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Rounded.BookmarkBorder, str.t("שמור אלבום", "Save Album"), tint = SpotifySubtle, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }

        if (activeFolder == null && state.libraryFilter == LibraryFilter.PODCASTS) {
            if (libraryPodcasts.isEmpty()) {
                item { Text(str.t("אין פרקי פודקאסט שמורים עדיין", "No saved podcast episodes yet"), color = SpotifySubtle, modifier = Modifier.padding(20.dp)) }
            } else {
                val unplayedCount = libraryPodcasts.count { it.id !in playedEpisodeIdsLib }
                item(key = "lib_pod_filter_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        item {
                            AssistChip(
                                onClick = { LovedPodcastsLibraryController.open() },
                                leadingIcon = { Icon(Icons.Rounded.Podcasts, null, tint = lgAccent(), modifier = Modifier.size(15.dp)) },
                                label = { Text(str.t("מסך פודקאסטים אהובים (${lovedPodcastsCombined.size})", "Loved Podcasts (${lovedPodcastsCombined.size})"), fontSize = 11.5.sp, color = SpotifyWhite) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = !filterUnplayedPodcastsOnly && !filterDownloadedPodcastsOnly,
                                onClick = { filterUnplayedPodcastsOnly = false; filterDownloadedPodcastsOnly = false },
                                label = { Text("${str.t("הכל", "All")} (${libraryPodcasts.size})", fontSize = 11.5.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = filterDownloadedPodcastsOnly,
                                onClick = { filterDownloadedPodcastsOnly = !filterDownloadedPodcastsOnly },
                                label = { Text(str.t("הורדו בלבד ($downloadedPodcastsCount)", "Downloaded ($downloadedPodcastsCount)"), fontSize = 11.5.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = filterUnplayedPodcastsOnly,
                                onClick = { filterUnplayedPodcastsOnly = !filterUnplayedPodcastsOnly },
                                label = { Text(str.t("לא נשמעו בלבד ($unplayedCount)", "Unplayed Only ($unplayedCount)"), fontSize = 11.5.sp) }
                            )
                        }
                        if (unplayedCount > 0) {
                            item {
                                AssistChip(
                                    onClick = { vm.markAllPodcastEpisodesPlayed(libraryPodcasts) },
                                    leadingIcon = { Icon(Icons.Rounded.DoneAll, null, tint = lgAccent(), modifier = Modifier.size(15.dp)) },
                                    label = { Text(str.t("סמן הכל כנשמע", "Mark All Played"), fontSize = 11.5.sp, color = SpotifyWhite) }
                                )
                            }
                        }
                    }
                }
                if (displayedLibraryPodcasts.isEmpty()) {
                    item(key = "lib_pod_all_played") {
                        Text(
                            str.t("כל הפרקים בספרייה כבר נשמעו ✓", "All podcast episodes in your library are played ✓"),
                            color = SpotifySubtle,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                } else {
                    items(displayedLibraryPodcasts, key = { "libpod_${it.id}" }) { trk ->
                        Box(Modifier.padding(horizontal = 8.dp)) {
                            TrackRowItem(
                                track = trk,
                                isOffline = trk.id in state.offlineTrackIds,
                                isDownloading = trk.id in state.downloadingIds,
                                downloadPct = state.downloadProgress[trk.id],
                                isPlayingCurrent = state.currentTrack?.id == trk.id,
                                isAudioPlaying = state.isPlaying,
                                onClick = {
                                    vm.playTrack(trk, displayedLibraryPodcasts)
                                    if (SonifyEducationalHub.isDirectEducationalTrack(trk)) StreamedPodcastPlayerController.open()
                                },
                                onDownloadClick = {
                                    if (SonifyEducationalHub.isDirectEducationalTrack(trk)) {
                                        DirectPodcastDownloadManager.startOrCancelDownload(context, trk, vm)
                                    } else {
                                        vm.downloadOffline(trk)
                                    }
                                },
                                onMoreClick = { vm.openTrackOptions(trk) },
                                isLiked = state.likedTracks.any { it.id == trk.id },
                                onLikeClick = { vm.toggleLike(trk) },
                                onSwipeQueue = { vm.addTrackToQueueAllowDuplicate(trk) },
                                onSwipeSnooze = { vm.toggleSnoozeTrack(trk) },
                                isInQueue = state.queue.indices.any { qi -> qi != state.currentIndex && state.queue[qi].id == trk.id },
                                onSwipeRemoveFromQueue = { vm.removeTrackFromQueueBySwipe(trk) }
                            )
                        }
                    }
                }
            }
        }

        if (activeFolder == null && (state.libraryFilter == LibraryFilter.ALL || state.libraryFilter == LibraryFilter.ARTISTS) && state.followedArtists.isNotEmpty()) {
            item(key = "lib_artists") {
                val followedList = remember(state.followedArtists) { state.followedArtists.toList() }
                LaunchedEffect(followedList) {
                    if (followedList.isNotEmpty()) vm.prefetchArtistPhotos(followedList)
                }
                Text(str.t("אמנים שאתה עוקב אחריהם", "Followed Artists"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(followedList, key = { "fa_$it" }) { artName ->
                        val realPhotoUrl = vm.getArtistPortraitFromState(artName, state)
                        Column(modifier = Modifier.width(86.dp).lgPress { vm.openArtistPage(artName, realPhotoUrl) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            ArtistPortraitCircle(
                                artistName = artName,
                                portraitUrl = realPhotoUrl,
                                size = 76.dp,
                                targetSizePx = 200
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(artName, color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        if (activeFolder != null && sortedPlaylists.isEmpty() && visibleSubFolders.isEmpty() && state.librarySearchQuery.isBlank()) {
            item(key = "lib_empty_folder") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(folderIconFor(activeFolder.iconKey), null, tint = Color(activeFolder.colorHex).copy(alpha = 0.7f), modifier = Modifier.size(52.dp))
                    Text(str.t("התיקייה \"${activeFolder.name}\" ריקה", "Folder \"${activeFolder.name}\" is empty"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                    Text(str.t("הוסף פלייליסטים קיימים מהספרייה או צור תת-תיקייה מסודרת.", "Add existing playlists from your Library or create a sub-folder."), color = SpotifySubtle, fontSize = 12.5.sp, textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { managePlaylistsFolder = activeFolder },
                            colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(Icons.Rounded.PlaylistAdd, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(str.t("הוסף פלייליסטים", "Add Playlists"), fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                        }
                        OutlinedButton(
                            onClick = { showCreateSubFolderForId = activeFolder.id },
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(Icons.Rounded.CreateNewFolder, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(str.t("תת-תיקייה", "Sub-Folder"), color = SpotifyWhite, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }

        if (activeFolder != null || state.libraryFilter == LibraryFilter.ALL || state.libraryFilter == LibraryFilter.PLAYLISTS) {
            if (state.libraryGridView) {
                items(sortedPlaylists.chunked(2), key = { "grid_${it.first().id}" }) { row ->
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { pl ->
                            Column(modifier = Modifier.weight(1f).lgPress { vm.openPlaylist(pl) }) {
                                EnhancedPlaylistCoverArt(
                                    playlist = pl,
                                    useAiCovers = state.settings.aiUniqueCovers,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                                    coverRefreshKey = state.coverRefreshKey,
                                    settings = state.settings
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(pl.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(pl.countLabel(str), color = SpotifySubtle, fontSize = 11.sp)
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                items(sortedPlaylists, key = { "libpl_${it.id}" }) { pl ->
                    Row(
                        modifier = Modifier.fillMaxWidth().lgPress(pressedScale = 0.98f) { vm.openPlaylist(pl) }
                            .padding(horizontal = 16.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EnhancedPlaylistCoverArt(
                            playlist = pl,
                            useAiCovers = state.settings.aiUniqueCovers,
                            modifier = Modifier.size(58.dp),
                            isCompactTile = !pl.hasRenderedCoverFile,
                            coverRefreshKey = state.coverRefreshKey,
                            settings = state.settings
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (pl.isPinned) Icon(Icons.Rounded.PushPin, null, tint = lgAccent(), modifier = Modifier.size(13.dp).padding(end = 4.dp))
                                Text(pl.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("${pl.creator} • ${pl.countLabel(str)}", color = SpotifySubtle, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
    }
    }

    if (showSortSheet) {
        ModalBottomSheet(onDismissRequest = { showSortSheet = false }, containerColor = liquidGlassSheetContainerColor(lg), contentColor = SpotifyWhite) {
            Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
                Text(str.t("מיון ספרייה", "Sort Library"), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                LibrarySort.entries.forEach { sortOpt ->
                    val sel = state.librarySort == sortOpt
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { vm.setLibrarySort(sortOpt); showSortSheet = false }.padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(sortOpt.label(isEn), color = if (sel) lgAccent() else SpotifyWhite, fontSize = 15.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium)
                        if (sel) Icon(Icons.Rounded.Check, null, tint = lgAccent())
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showDeviceVideosHub) {
        DeviceVideoLibraryDialog(
            state = state,
            vm = vm,
            onDismiss = { showDeviceVideosHub = false }
        )
    }

    if (showVideoFileEditorScreen) {
        LocalVideoManagerFullScreenDialog(
            state = state,
            vm = vm,
            onOpenCinemaView = { showDeviceVideosHub = true },
            onDismiss = { showVideoFileEditorScreen = false }
        )
    }

    optionsFolder?.let { f ->
        FolderOptionsBottomSheet(
            folder = f,
            state = state,
            vm = vm,
            onEditFolder = { editingFolderSheet = f },
            onManagePlaylists = { managePlaylistsFolder = f },
            onCreateSubFolder = { showCreateSubFolderForId = f.id },
            onDeleteRequest = { deleteConfirmFolder = f },
            onDismiss = { optionsFolder = null }
        )
    }

    if (editingFolderSheet != null || showCreateSubFolderForId != null || showCreateRootFolderSheet) {
        FolderCreateOrEditSheet(
            editingFolder = editingFolderSheet,
            initialParentFolderId = showCreateSubFolderForId,
            state = state,
            vm = vm,
            onDismiss = {
                editingFolderSheet = null
                showCreateSubFolderForId = null
                showCreateRootFolderSheet = false
            }
        )
    }

    managePlaylistsFolder?.let { f ->
        FolderManagePlaylistsSheet(
            folder = f,
            state = state,
            vm = vm,
            onDismiss = { managePlaylistsFolder = null }
        )
    }

    deleteConfirmFolder?.let { f ->
        val contained = state.playlists.count { it.folderId == f.id }
        FolderDeleteConfirmDialog(
            folder = f,
            containedPlaylistsCount = contained,
            str = str,
            onConfirm = { delPls ->
                vm.deleteFolder(f.id, deleteContainedPlaylists = delPls)
                deleteConfirmFolder = null
            },
            onDismiss = { deleteConfirmFolder = null }
        )
    }

    if (showDownloadsManager) {
        DownloadsManagerSheet(
            state = state,
            vm = vm,
            onDismiss = { showDownloadsManager = false }
        )
    }

    StreamedPodcastPlayerHost(vm = vm, state = state, hostTag = "library")
    WorkoutPlayerHost(vm = vm, state = state, hostTag = "library")
    ComedyClubHost(vm = vm, state = state, hostTag = "library")
    MemesHubHost(vm = vm, state = state, hostTag = "library")
    SonifyCoolLabHost(vm = vm, state = state, hostTag = "library")
    LovedPodcastsLibraryHost(vm = vm, state = state)
}

@Composable
private fun LibrarySpecialRow(
    title: String,
    subtitle: String,
    bgHex: Long,
    icon: ImageVector,
    bgEndHex: Long? = null,
    onClick: () -> Unit
) {
    val lg = LocalLiquidGlass.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (lg.isActive) {
                    Modifier
                        .liquidGlassCard(cornerRadius = 16.dp, tintStrength = 0.22f)
                        .liquidGlassClickable(cornerRadius = 16.dp, pressedScale = 0.97f, onClick = onClick)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(lgSurfaceBg())
                        .lgPress(pressedScale = 0.98f, onClick = onClick)
                }
            )
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val iconBoxBg = if (bgEndHex != null) {
            Modifier.background(Brush.linearGradient(listOf(Color(bgHex), Color(bgEndHex))))
        } else {
            Modifier.background(Color(bgHex))
        }
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).then(iconBoxBg), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = SpotifyWhite, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(subtitle, color = SpotifySubtle, fontSize = 12.sp)
        }
    }
}

// =====================================================================
// 6. DEDICATED AI DJ STUDIO OVERLAY
// =====================================================================
@Composable
fun AiDjStudioOverlay(state: UiState, vm: AppViewModel) {
    val str = state.strings
    val isEn = str.isEn
    val presets = remember(isEn) {
        listOf(
            str.t("הטעם האישי שלי", "My Taste") to "",
            str.t("להיטים ישראליים", "Israeli Hits") to "להיטים ישראליים חדשים 2026",
            str.t("אימון ואנרגיה", "Workout Energy") to "gym workout high energy hits",
            str.t("צ'יל ולילה רגוע", "Late Night Chill") to "late night chill r&b acoustic",
            str.t("היפ הופ וראפ", "Hip-Hop & Rap") to "hip hop rap hits",
            str.t("רוק מודרני וקלאסי", "Rock Anthems") to "best modern and classic rock songs",
            str.t("מסיבה ודאנס", "Party & Club") to "party dance club hits",
            str.t("פוקוס ולימודים", "Focus & Study") to "lofi synthwave focus beats",
            str.t("אנימה וגיימינג", "Anime & Gaming") to "Arcane anime gaming ost phonk"
        )
    }

    var selectedPresetIdx by remember { mutableIntStateOf(0) }
    var customStyleInput by remember { mutableStateOf("") }
    var speakAtStart by remember { mutableStateOf(state.settings.djIntroVoice) }
    var speakBetweenTracks by remember { mutableStateOf(state.settings.djBetweenTracksVoice) }

    Box(
        modifier = Modifier.fillMaxSize()
            .background(Color.Black.copy(alpha = 0.68f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { vm.setShowDjStudioSheet(false) },
        contentAlignment = Alignment.BottomCenter
    ) {
        val lg = LocalLiquidGlass.current
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .then(if (lg.isActive) Modifier.liquidGlassTopBevel(24.dp) else Modifier)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = liquidGlassSheetContainerColor(lg)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            ) {
                Box(modifier = Modifier.align(Alignment.CenterHorizontally).width(40.dp).height(4.dp).clip(RoundedCornerShape(50)).background(SpotifyMuted))
                Spacer(Modifier.height(14.dp))

                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(lgAccent().copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.GraphicEq, null, tint = lgAccent(), modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("AI DJ Studio", color = SpotifyWhite, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                            Text(str.t("בחר סגנון מוכן או תאר ל-AI איזה סט לנגן", "Pick a vibe or write your own AI DJ set"), color = SpotifySubtle, fontSize = 12.sp)
                        }
                    }
                    IconButton(onClick = { vm.setShowDjStudioSheet(false) }) { Icon(Icons.Rounded.Close, "Close", tint = SpotifySubtle) }
                }

                Spacer(Modifier.height(16.dp))
                Text(str.t("בחר סגנון מהיר:", "Quick Vibes:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))

                presets.chunked(3).forEachIndexed { rowIdx, rowItems ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        rowItems.forEachIndexed { colIdx, (label, _) ->
                            val idx = rowIdx * 3 + colIdx
                            val sel = selectedPresetIdx == idx && customStyleInput.isBlank()
                            Box(
                                modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                    .background(if (sel) lgAccent() else lgCardBg())
                                    .clickable { selectedPresetIdx = idx; customStyleInput = "" }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) { Text(label, color = if (sel) Color.Black else SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                        repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }

                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = customStyleInput,
                    onValueChange = { customStyleInput = it },
                    label = { Text(str.t("או כתוב סגנון משלך ל-AI (אמן, אווירה, תקופה...)", "Or describe your own style (artist, mood, era...)")) },
                    placeholder = { Text(str.t("למשל: עומר אדם ואושר כהן קצבי לנסיעה...", "e.g. upbeat 2010s pop & Imagine Dragons...")) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(14.dp))
                Card(colors = CardDefaults.cardColors(containerColor = lgCardBg()), shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(str.t("קריינות AI בפתיחת ה-DJ", "AI Voice Intro at Start"), color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(str.t("הצגת הסט והשיר הראשון בקול", "Introduces your set out loud"), color = SpotifySubtle, fontSize = 11.sp)
                            }
                            Switch(checked = speakAtStart, onCheckedChange = { speakAtStart = it }, colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent()))
                        }
                        HorizontalDivider(color = lgSurfaceBg())
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(str.t("קריינות AI בין שירים", "AI Voice Between Tracks"), color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(str.t("מכריז על השיר הבא ומעברי אווירה", "Announces next song & vibe switches"), color = SpotifySubtle, fontSize = 11.sp)
                            }
                            Switch(checked = speakBetweenTracks, onCheckedChange = { speakBetweenTracks = it }, colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent()))
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        val (presetLabel, presetQuery) = presets[selectedPresetIdx]
                        val finalStyleName = if (customStyleInput.isNotBlank()) customStyleInput.trim().take(24) else presetLabel
                        val finalPrompt = customStyleInput.trim().ifBlank { presetQuery }
                        vm.launchAiDj(AiDjConfig(finalStyleName, finalPrompt, speakAtStart, speakBetweenTracks))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str.t("הפעל AI DJ עכשיו", "Launch AI DJ Now"), fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

// =====================================================================
// 7. COMPLETE CREATE (+) HUB SHEET (Uniform White + Full New Playlist + Auto AI Count)
// =====================================================================
@Composable
fun CreateHubSheet(state: UiState, vm: AppViewModel) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    // 0=Menu, 1=New Playlist, 2=AI Studio, 3=Cloudless Blend, 5=Live Jam
    var tab by remember { mutableIntStateOf(0) }
    var plName by remember { mutableStateOf("") }
    var plDesc by remember { mutableStateOf("") }
    var plPublic by remember { mutableStateOf(true) }
    var plCollab by remember { mutableStateOf(false) }
    var plCoverMode by remember { mutableStateOf("AUTO") }
    var plBgHex by remember { mutableLongStateOf(0xFF1DB954) }
    var plSeedLikedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var aiPrompt by remember { mutableStateOf("") }
    var aiExclude by remember { mutableStateOf("") }
    var aiAutoCount by remember { mutableStateOf(true) }
    var aiCount by remember { mutableIntStateOf(25) }
    var aiLang by remember { mutableStateOf("משולב") }
    var aiEnergy by remember { mutableStateOf("מאוזן") }
    var aiEra by remember { mutableStateOf("הכל") }
    var aiFreshDiscovery by remember { mutableStateOf(false) }
    var aiStudioOnly by remember { mutableStateOf(true) }
    var aiStrictVibe by remember { mutableStateOf(false) }
    var friendCodeOrName by remember { mutableStateOf("") }
    var friendManualArtists by remember { mutableStateOf("") }
    var jamJoinInput by remember { mutableStateOf("") }
    var folderNameInput by remember { mutableStateOf("") }
    var folderColorHex by remember { mutableLongStateOf(0xFF1DB954L) }
    var folderIconKey by remember { mutableStateOf("FOLDER") }
    var folderInitialPls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var plTargetFolderId by remember { mutableStateOf(state.selectedFolderId) }
    var showNicheMixFromCreate by remember { mutableStateOf(false) }
    var showBottleFromCreate by remember { mutableStateOf(false) }
    var showCommuteBuilderFromCreate by remember { mutableStateOf(false) }
    var showCountdownAlarmFromCreate by remember { mutableStateOf(false) }
    var showLibraryCleanerFromCreate by remember { mutableStateOf(false) }

    val lg = LocalLiquidGlass.current
    ModalBottomSheet(onDismissRequest = { vm.setShowCreateSheet(false) }, containerColor = liquidGlassSheetContainerColor(lg), contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassTopBevel(26.dp) else Modifier).verticalScroll(rememberScrollState()).padding(20.dp).imePadding()) {
            if (tab != 0) {
                Row(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { tab = 0 }, modifier = Modifier.size(32.dp)) {
                        Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, str.back, tint = SpotifyWhite)
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(str.t("חזרה לתפריט יצירה", "Back to Create"), color = SpotifySubtle, fontSize = 13.sp, modifier = Modifier.clickable { tab = 0 })
                }
            }

            when (tab) {
                0 -> {
                    Text(str.create, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = SpotifyWhite)
                    Spacer(Modifier.height(12.dp))
                    SonifyCreateHubProDjButton(
                        isEn = isEn,
                        onClick = {
                            vm.setShowCreateSheet(false)
                            SonifyProDjBridge.open(state.currentTrack)
                        }
                    )
                    Spacer(Modifier.height(10.dp))
                    SonifyCreateHubConverterButton(
                        isEn = isEn,
                        onClick = {
                            vm.setShowCreateSheet(false)
                            SonifyMediaConverterBridge.open(0)
                        }
                    )
                    Spacer(Modifier.height(10.dp))
                    OptionSheetRow(Icons.Rounded.QueueMusic, str.t("פלייליסט חדש", "New Playlist"), tint = SpotifyWhite) { tab = 1 }
                    OptionSheetRow(Icons.Rounded.AutoAwesome, "${str.aiStudioTitle} • ${str.t("בניית פלייליסט חכם", "Smart AI Builder")}", tint = SpotifyWhite) { tab = 2 }
                    OptionSheetRow(Icons.Rounded.GraphicEq, str.t("AI DJ אישי — בחירת סגנון וקול", "Personal AI DJ — Style & Voice"), tint = SpotifyWhite) { vm.startAiDj() }
                    OptionSheetRow(Icons.Rounded.Groups, str.t("סשן Jam חי (פתיחה / הצטרפות ללא חשבון)", "Live Jam Room (Host or Join — No Cloud)"), tint = SpotifyWhite) { tab = 5 }
                    OptionSheetRow(Icons.Rounded.Diversity2, str.t("Blend עם חבר (קוד טעם ללא ענן)", "Blend with Friend (Cloudless Taste Code)"), tint = SpotifyWhite) { tab = 3 }
                    OptionSheetRow(Icons.Rounded.CreateNewFolder, str.t("תיקיית פלייליסטים חדשה", "New Playlist Folder"), tint = SpotifyWhite) { tab = 4 }
                    OptionSheetRow(Icons.Rounded.AutoFixHigh, str.t("מיקסי נישה (Niche Mixes)", "Niche Mixes"), tint = SpotifyWhite) { showNicheMixFromCreate = true }
                    OptionSheetRow(Icons.Rounded.LocalBar, str.t("פלייליסט בבקבוק (Playlist in a Bottle)", "Playlist in a Bottle"), tint = SpotifyWhite) { showBottleFromCreate = true }
                    OptionSheetRow(Icons.Rounded.FileDownload, str.t("ייבוא פלייליסט (YouTube / קישור / טקסט)", "Import Playlist (YouTube / Link / Text)"), tint = SpotifyWhite) { vm.setShowCreateSheet(false); vm.setShowImportSheet(true) }
                    HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 8.dp))
                    Text(str.t("כלים ייחודיים ושימושיים", "Unique Smart Utilities"), color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(bottom = 4.dp))
                    OptionSheetRow(Icons.Rounded.Timer, str.t("בונה פלייליסט לפי זמן מדויק (נסיעה / אימון)", "Exact-Duration Playlist (Commute / Workout)"), tint = SpotifyWhite) { showCommuteBuilderFromCreate = true }
                    OptionSheetRow(Icons.Rounded.AlarmOn, str.t("טיימר הפעלה עם מוזיקה (Power Nap / תזכורת)", "Music Start Timer (Power Nap Fade-In)"), tint = SpotifyWhite) { showCountdownAlarmFromCreate = true }
                    OptionSheetRow(Icons.Rounded.CleaningServices, str.t("מנקה כפילויות חכם לספרייה", "Smart Library Duplicate Cleaner"), tint = SpotifyWhite) { showLibraryCleanerFromCreate = true }
                    OptionSheetRow(Icons.Rounded.Timer, str.t("מאמן אימון מוזיקלי (HIIT / שכיבות סמיכה)", "Workout Beat Coach (HIIT & Reps)"), tint = SpotifyWhite) {
                        vm.setShowCreateSheet(false)
                        SonifyCoolLabController.openHub(CoolLabTool.WORKOUT_COACH)
                    }
                    OptionSheetRow(Icons.Rounded.GraphicEq, str.t("מיקסר אווירה וריכוז חי (גשם / רעש חום / 40Hz)", "Live Focus Soundscape & Binaural Mixer"), tint = SpotifyWhite) {
                        vm.setShowCreateSheet(false)
                        SonifyCoolLabController.openHub(CoolLabTool.FOCUS_MIXER)
                    }
                    OptionSheetRow(Icons.Rounded.SportsEsports, str.t("זהה את השיר מהספרייה שלך (טריוויה)", "Guess Your Song (Library Trivia)"), tint = SpotifyWhite) {
                        vm.setShowCreateSheet(false)
                        SonifyCoolLabController.openHub(CoolLabTool.GUESS_SONG)
                    }
                    OptionSheetRow(Icons.Rounded.Bolt, str.t("מד BPM והתאמת מהירות / Nightcore", "Live Tap-BPM & Tempo Matcher"), tint = SpotifyWhite) {
                        vm.setShowCreateSheet(false)
                        SonifyCoolLabController.openHub(CoolLabTool.BPM_MATCHER)
                    }
                    OptionSheetRow(Icons.Rounded.DirectionsCar, str.t("מצב נהיגה (מסך כפתורי ענק)", "Drive Mode HUD (Big Buttons)"), tint = SpotifyWhite) {
                        vm.setShowCreateSheet(false)
                        SonifyCoolLabController.openHub(CoolLabTool.DRIVE_MODE)
                    }
                    OptionSheetRow(Icons.Rounded.AccessTime, str.t("טיימר לימודים פומודורו + מוזיקת ריכוז", "Study Pomodoro + Auto Focus Audio"), tint = SpotifyWhite) {
                        vm.setShowCreateSheet(false)
                        SonifyCoolLabController.openHub(CoolLabTool.STUDY_POMODORO)
                    }
                    OptionSheetRow(Icons.Rounded.BookmarkAdded, str.t("סימניות והערות לפי חותמת זמן", "Timestamp Bookmarks & Study Notes"), tint = SpotifyWhite) {
                        vm.setShowCreateSheet(false)
                        SonifyCoolLabController.openHub(CoolLabTool.TIMESTAMP_NOTES)
                    }
                    OptionSheetRow(Icons.Rounded.Headphones, str.t("בודק אוזניות, באס וניקוי רמקול (165Hz)", "Headphone, Bass & Water-Eject Lab"), tint = SpotifyWhite) {
                        vm.setShowCreateSheet(false)
                        SonifyCoolLabController.openHub(CoolLabTool.AUDIO_TEST_LAB)
                    }
                    OptionSheetRow(Icons.Rounded.Palette, str.t("יוצר כרטיסיות ציטוט ומילים (PNG)", "Lyric & Song Quote Card Studio (PNG)"), tint = SpotifyWhite) {
                        vm.setShowCreateSheet(false)
                        SonifyCoolLabController.openHub(CoolLabTool.QUOTE_CARDS, seedTrack = state.currentTrack)
                    }
                    OptionSheetRow(Icons.Rounded.AutoAwesome, str.t("מנתח ספרייה, אחסון ומיקסים חכמים", "Library Insights, Storage & Smart Mixes"), tint = SpotifyWhite) {
                        vm.setShowCreateSheet(false)
                        SonifyCoolLabController.openHub(CoolLabTool.LIBRARY_ANALYZER)
                    }
                }
                1 -> {
                    Text(str.t("פלייליסט חדש", "New Playlist"), fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(value = plName, onValueChange = { plName = it }, label = { Text(str.t("שם הפלייליסט", "Playlist Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = plDesc, onValueChange = { plDesc = it }, label = { Text(str.t("תיאור (אופציונלי)", "Description (optional)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))

                    Text(str.t("סגנון עטיפה:", "Cover Style:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    val coverModes = listOf(
                        "AUTO" to str.t("אוטומטי", "Auto"),
                        "ARTIST_ONLY" to str.t("אמן", "Artist"),
                        "COLLAGE" to str.t("קולאז'", "Collage"),
                        "MINIMAL" to str.t("מינימליסטי", "Minimal")
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(coverModes) { (key, lbl) ->
                            FilterChip(selected = plCoverMode == key, onClick = { plCoverMode = key }, label = { Text(lbl, fontSize = 12.sp) })
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    val colors = listOf(0xFF1DB954L, 0xFF503750L, 0xFF1E3264L, 0xFFE8115BL, 0xFFBC5900L, 0xFF007A5EL)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(colors) { hex ->
                            Box(
                                modifier = Modifier.size(30.dp).clip(CircleShape).background(Color(hex))
                                    .then(if (plBgHex == hex) Modifier.border(2.5.dp, SpotifyWhite, CircleShape) else Modifier)
                                    .clickable { plBgHex = hex }
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(str.t("פלייליסט ציבורי", "Public Playlist"), color = SpotifyWhite, fontSize = 14.sp)
                        Switch(checked = plPublic, onCheckedChange = { plPublic = it }, colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent()))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(str.t("פלייליסט שיתופי", "Collaborative Playlist"), color = SpotifyWhite, fontSize = 14.sp)
                            Text(str.t("ניתן לשתף בקישור ישיר או QR", "Shareable via direct link or QR"), color = SpotifySubtle, fontSize = 11.sp)
                        }
                        Switch(checked = plCollab, onCheckedChange = { plCollab = it }, colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent()))
                    }

                    if (state.likedTracks.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(str.t("הוספה מהירה מהשירים שאהבת (${plSeedLikedIds.size} נבחרו):", "Quick-add from Liked (${plSeedLikedIds.size} selected):"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.likedTracks.take(15), key = { "seed_${it.id}" }) { trk ->
                                val picked = trk.id in plSeedLikedIds
                                FilterChip(
                                    selected = picked,
                                    onClick = { plSeedLikedIds = if (picked) plSeedLikedIds - trk.id else plSeedLikedIds + trk.id },
                                    label = { Text(trk.title.take(18), fontSize = 11.5.sp, maxLines = 1) }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    if (state.folders.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(str.t("שמור בתיקייה (אופציונלי):", "Save inside Folder (optional):"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            item {
                                FilterChip(
                                    selected = plTargetFolderId == null,
                                    onClick = { plTargetFolderId = null },
                                    label = { Text(str.t("ספרייה ראשית", "Root"), fontSize = 11.5.sp) }
                                )
                            }
                            items(state.folders, key = { "cp_f_${it.id}" }) { f ->
                                FilterChip(
                                    selected = plTargetFolderId == f.id,
                                    onClick = { plTargetFolderId = f.id },
                                    leadingIcon = { Icon(folderIconFor(f.iconKey), null, tint = Color(f.colorHex), modifier = Modifier.size(15.dp)) },
                                    label = { Text(f.name.take(16), fontSize = 11.5.sp) }
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            val chosenTracks = state.likedTracks.filter { it.id in plSeedLikedIds }
                            vm.createPlaylist(plName, initialTracks = chosenTracks, isCollaborative = plCollab, description = plDesc, isPublic = plPublic, coverBgHex = plBgHex, coverMode = plCoverMode, folderId = plTargetFolderId)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(str.create, fontWeight = FontWeight.ExtraBold) }
                }
                2 -> {
                    val quickVibePresets = remember(isEn) {
                        listOf(
                            Triple(str.t("אימון חזק", "Gym Pump"), str.t("אימון כושר אינטנסיבי עם באס וקצב גבוה שמרים אנרגיה", "High-energy gym workout with driving beats and hype hooks"), Triple("משולב", "אנרגטי", "חדש (2024+)")),
                            Triple(str.t("דרייב לילה", "Night Drive"), str.t("נסיעת לילה על כביש מהיר, אווירה קולנועית וביטים חלקים", "Late night highway drive, sleek atmospheric R&B and synth pop"), Triple("אנגלית", "מאוזן", "הכל")),
                            Triple(str.t("ישראלי חדש", "New Israeli"), str.t("להיטי פופ ומוזיקה ישראלית עדכנית ואווירה כיפית", "Modern Israeli pop and fresh Hebrew chart hits"), Triple("עברית", "מאוזן", "חדש (2024+)")),
                            Triple(str.t("לימודים וריכוז", "Deep Focus"), str.t("מוזיקה שקטה לריכוז ולימודים, ביטים רכים ללא הפרעות", "Calm lo-fi, ambient and soft acoustic tracks for deep focus"), Triple("אנגלית", "רגוע", "הכל")),
                            Triple(str.t("מסיבה והיטים", "Party Hits"), str.t("שירי מסיבה קצביים ומוכרים שמרימים את האווירה מהשיר הראשון", "Upbeat party bangers and instant dancefloor hooks"), Triple("משולב", "אנרגטי", "חדש (2024+)")),
                            Triple(str.t("רוק וגיטרות", "Alt Rock"), str.t("רוק אלטרנטיבי וגיטרות סוחפות עם פזמונים אדירים", "Driving alternative rock and iconic anthems with strong guitars"), Triple("אנגלית", "אנרגטי", "הכל")),
                            Triple(str.t("צ'יל לילה", "Late Chill"), str.t("וייב לילה רגוע, אינדי רך ושירים חמים להירגעות", "Warm late-night chill, mellow indie and smooth vocals"), Triple("משולב", "רגוע", "הכל")),
                            Triple(str.t("קלאסיקות", "Classics"), str.t("קלאסיקות נצחיות ושירים שכולם אוהבים מכל הזמנים", "Timeless evergreen classics and legendary songs"), Triple("משולב", "מאוזן", "קלאסיקות"))
                        )
                    }
                    val surpriseIdeas = remember(isEn) {
                        if (isEn) listOf(
                            "Late night rooftop R&B and moody alt-pop with smooth basslines",
                            "High-tempo running mix with punchy hip-hop and electronic drops",
                            "Rainy afternoon indie acoustic and warm nostalgic melodies",
                            "2010s throwback pop and dance hits everyone knows by heart",
                            "Dark cinematic electronic and cyberpunk beats for gaming & coding"
                        ) else listOf(
                            "נסיעת ערב שקטה עם אינדי, פופ אלטרנטיבי ובאס עמוק",
                            "אימון ריצה בקצב גבוה עם היפ הופ, רוק ואלקטרוני ממריץ",
                            "שירים ישראליים מרגשים וכיפיים לשישי בצהריים עם חברים",
                            "נוסטלגיה של שנות ה-2010 — להיטים שכולם מכירים בעל פה",
                            "וייב סייברפאנק וגיימינג לילי עם ביטים חדים ואנרגיה בלתי פוסקת"
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(str.aiStudioTitle, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = lgAccent())
                        TextButton(
                            onClick = {
                                val nextIdea = surpriseIdeas.filter { it != aiPrompt }.randomOrNull() ?: surpriseIdeas.first()
                                aiPrompt = nextIdea
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Rounded.Casino, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("הפתע אותי", "Surprise Me"), color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // 1-Tap Quick Vibe Templates
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(quickVibePresets) { (chipLabel, templatePrompt, defaults) ->
                            AssistChip(
                                onClick = {
                                    aiPrompt = templatePrompt
                                    aiLang = defaults.first
                                    aiEnergy = defaults.second
                                    aiEra = defaults.third
                                },
                                label = { Text(chipLabel, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold) }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = aiPrompt,
                        onValueChange = { if (it.length <= 320) aiPrompt = it },
                        label = { Text(str.t("תאר סגנון, אווירה, אמן או פעילות...", "Describe vibe, genre, artist or activity...")) },
                        placeholder = { Text(str.t("למשל: דרייב לילה עם The Weeknd, או רק שירים של עומר אדם...", "e.g. Late night drive with The Weeknd, or energetic gym rap..."), fontSize = 12.sp) },
                        trailingIcon = {
                            if (aiPrompt.isNotBlank()) {
                                IconButton(onClick = { aiPrompt = "" }) {
                                    Icon(Icons.Rounded.Close, str.t("נקה", "Clear"), tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = aiExclude,
                        onValueChange = { if (it.length <= 120) aiExclude = it },
                        label = { Text(str.t("החרגה (אופציונלי — אמן או סגנון שלא לשים)", "Exclude (optional — artists or genres to skip)"), fontSize = 12.sp) },
                        placeholder = { Text(str.t("למשל: שירים איטיים, מטאל...", "e.g. slow ballads, metal..."), fontSize = 11.5.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(lgCardBg()).padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(str.t("ה-AI יבחר את מספר השירים", "Let AI Choose Track Count"), color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                            Text(str.t("מתאים אוטומטית את אורך הפלייליסט לפעילות ולאווירה", "Automatically matches length to your vibe"), color = SpotifySubtle, fontSize = 11.sp)
                        }
                        Switch(checked = aiAutoCount, onCheckedChange = { aiAutoCount = it }, colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent()))
                    }

                    if (!aiAutoCount) {
                        Spacer(Modifier.height(8.dp))
                        Text("${str.t("מספר שירים ידני:", "Manual track count:")} $aiCount", color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Slider(value = aiCount.toFloat(), onValueChange = { aiCount = it.toInt() }, valueRange = 10f..50f, colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent()))
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(str.t("שפה:", "Language:"), color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    val langOptions = listOf(
                        "משולב" to str.t("משולב", "Mixed"),
                        "עברית" to str.t("עברית", "Hebrew"),
                        "אנגלית" to str.t("אנגלית", "English")
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(langOptions) { (key, lbl) ->
                            FilterChip(selected = aiLang == key, onClick = { aiLang = key }, label = { Text(lbl, fontSize = 12.sp) })
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Text(str.t("אנרגיה וקצב:", "Energy & Tempo:"), color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    val energyOptions = listOf(
                        "מאוזן" to str.t("מאוזן", "Balanced"),
                        "אנרגטי" to str.t("אנרגטי", "Energetic"),
                        "רגוע" to str.t("רגוע", "Chill")
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(energyOptions) { (key, lbl) ->
                            FilterChip(selected = aiEnergy == key, onClick = { aiEnergy = key }, label = { Text(lbl, fontSize = 12.sp) })
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Text(str.t("תקופה:", "Era:"), color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    val eraOptions = listOf(
                        "הכל" to str.t("הכל", "All Eras"),
                        "חדש (2024+)" to str.t("חדש (2024+)", "New (2024+)"),
                        "2010s" to "2010s",
                        "קלאסיקות" to str.t("קלאסיקות", "Classics")
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(eraOptions) { (key, lbl) ->
                            FilterChip(selected = aiEra == key, onClick = { aiEra = key }, label = { Text(lbl, fontSize = 12.sp) })
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(str.t("בקרת איכות:", "Quality Controls:"), color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = aiStudioOnly,
                                onClick = { aiStudioOnly = !aiStudioOnly },
                                label = { Text(str.t("אולפן בלבד (בלי רימיקסים)", "Studio Only"), fontSize = 11.5.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = aiFreshDiscovery,
                                onClick = { aiFreshDiscovery = !aiFreshDiscovery },
                                label = { Text(str.t("גילוי שירים חדשים", "Fresh Discovery"), fontSize = 11.5.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = aiStrictVibe,
                                onClick = { aiStrictVibe = !aiStrictVibe },
                                label = { Text(str.t("היצמדות קפדנית לסגנון", "Strict Vibe"), fontSize = 11.5.sp) }
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    val canGenerate = aiPrompt.isNotBlank() && !state.isBuildingAiPlaylist
                    Button(
                        onClick = {
                            if (!canGenerate) return@Button
                            val finalPrompt = buildString {
                                append(aiPrompt.trim())
                                val mods = buildList {
                                    if (aiStudioOnly) add(if (isEn) "studio only, no remixes" else "אולפן בלבד, בלי רימיקסים")
                                    if (aiFreshDiscovery) add(if (isEn) "fresh discovery" else "גילוי שירים חדשים לי")
                                    if (aiStrictVibe) add(if (isEn) "strict vibe" else "היצמדות קפדנית לסגנון")
                                }
                                if (mods.isNotEmpty()) append(" • ").append(mods.joinToString(", "))
                                val ex = aiExclude.trim()
                                if (ex.isNotBlank()) append(" (").append(if (isEn) "exclude: " else "החרגות: ").append(ex).append(")")
                            }
                            vm.setShowCreateSheet(false)
                            vm.createAiPlaylist(AiPlaylistConfig(finalPrompt, aiCount, aiAutoCount, aiLang, aiEnergy, aiEra))
                        },
                        enabled = canGenerate,
                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        if (state.isBuildingAiPlaylist) {
                            CircularProgressIndicator(color = lgOnAccent(), strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(str.t("ה-AI כבר בונה פלייליסט...", "AI is already building..."), fontWeight = FontWeight.ExtraBold)
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (aiPrompt.isBlank()) str.t("כתוב תיאור או בחר תבנית למעלה", "Describe a vibe or pick a preset")
                                else str.t("בנה פלייליסט עכשיו", "Generate Playlist"),
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
                3 -> {
                    val myTasteCode = remember { vm.buildMyBlendTasteCode() }
                    val myBlendLink = remember(myTasteCode) { SonifyShareLinks.blendUrl(myTasteCode) }
                    val isPastedCode = friendCodeOrName.trim().contains("sonify:blend:", true) || friendCodeOrName.trim().contains("/blend/", true)
                    Text(str.t("Blend עם חבר (ללא חשבון ענן)", "Friend Blend (Zero Cloud Accounts)"), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = lgAccent())
                    Spacer(Modifier.height(6.dp))
                    Text(str.t("שלח קישור Blend לחבר — לחיצה עליו תפתח אצלו מיד את OmniBeat ותמזג את הטעם שלכם.", "Send your Blend link — tapping it launches OmniBeat directly and merges your tastes."), color = SpotifySubtle, fontSize = 12.sp)
                    Spacer(Modifier.height(12.dp))
                    Card(colors = CardDefaults.cardColors(containerColor = lgCardBg()), shape = RoundedCornerShape(12.dp)) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(str.t("1. שלח לחבר את קישור הטעם שלך:", "1. Send your Blend link to a friend:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(myBlendLink)); vm.notifyStatus(str.t("קישור ה-Blend הועתק ללוח!", "Blend link copied!")) }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Rounded.ContentCopy, null, tint = SpotifyWhite, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(4.dp)); Text(str.t("העתק", "Copy"), color = SpotifyWhite, fontSize = 12.sp)
                                }
                                OutlinedButton(onClick = {
                                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "בוא ניצור Blend ב-OmniBeat! לחץ על הקישור:\n$myBlendLink")
                                    }, "Blend"))
                                }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Rounded.Share, null, tint = lgAccent(), modifier = Modifier.size(15.dp)); Spacer(Modifier.width(4.dp)); Text(str.t("שתף", "Share"), color = SpotifyWhite, fontSize = 12.sp)
                                }
                                IconButton(onClick = { vm.setShowCreateSheet(false); vm.setShowCodeFor("Blend" to myBlendLink) }) {
                                    Icon(Icons.Rounded.QrCode2, "QR", tint = SpotifyWhite)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(str.t("2. הדבק קישור/קוד של חבר (או הזן שם ואמנים):", "2. Paste friend's link/code (or enter manually):"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(value = friendCodeOrName, onValueChange = { friendCodeOrName = it }, label = { Text(str.t("קישור Blend או שם החבר", "Blend link/code or Friend Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (!isPastedCode) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = friendManualArtists, onValueChange = { friendManualArtists = it },
                            label = { Text(str.t("אמנים שהחבר אוהב (מופרד בפסיקים, אופציונלי)", "Friend's favorite artists (comma separated, optional)")) },
                            placeholder = { Text(str.t("למשל: עומר אדם, The Weeknd, אושר כהן", "e.g. Drake, The Weeknd, Imagine Dragons")) },
                            singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { vm.createBlendFromFriendCode(friendCodeOrName, friendManualArtists) },
                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(str.t("צור Blend מותאם עכשיו", "Build Custom Blend"), fontWeight = FontWeight.ExtraBold) }
                }
                4 -> {
                    Text(str.t("תיקיית פלייליסטים חדשה", "New Playlist Folder"), fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(6.dp))
                    Text(str.t("בחר שם, צבע, אייקון ופלייליסטים לתיקייה", "Pick name, color, icon & playlists for your folder"), color = SpotifySubtle, fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = folderNameInput,
                        onValueChange = { folderNameInput = it },
                        label = { Text(str.t("שם התיקייה", "Folder Name")) },
                        placeholder = { Text(str.t("למשל: אימונים, נסיעות, ישראלי...", "e.g. Workout, Drive, Favorites...")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(str.t("צבע התיקייה:", "Folder Color:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(FOLDER_ACCENT_SWATCHES) { hex ->
                            Box(
                                modifier = Modifier.size(30.dp).clip(CircleShape).background(Color(hex))
                                    .then(if (folderColorHex == hex) Modifier.border(2.5.dp, SpotifyWhite, CircleShape) else Modifier)
                                    .clickable { folderColorHex = hex }
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(str.t("אייקון:", "Icon:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(FolderIconOption.entries) { opt ->
                            FilterChip(
                                selected = folderIconKey == opt.key,
                                onClick = { folderIconKey = opt.key },
                                leadingIcon = { Icon(opt.icon, null, modifier = Modifier.size(15.dp)) },
                                label = { Text(if (isEn) opt.labelEn else opt.labelHe, fontSize = 11.5.sp) }
                            )
                        }
                    }
                    if (state.playlists.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(str.t("הוסף פלייליסטים לתיקייה (${folderInitialPls.size}):", "Add playlists (${folderInitialPls.size}):"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            items(state.playlists.take(20), key = { "chfpl_${it.id}" }) { pl ->
                                val picked = pl.id in folderInitialPls
                                FilterChip(
                                    selected = picked,
                                    onClick = { folderInitialPls = if (picked) folderInitialPls - pl.id else folderInitialPls + pl.id },
                                    label = { Text(pl.name.take(18), fontSize = 11.5.sp, maxLines = 1) }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            vm.createFolder(
                                name = folderNameInput,
                                colorHex = folderColorHex,
                                iconKey = folderIconKey,
                                parentFolderId = state.selectedFolderId,
                                initialPlaylistIds = folderInitialPls
                            )
                        },
                        enabled = folderNameInput.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(str.t("צור תיקייה", "Create Folder"), fontWeight = FontWeight.ExtraBold) }
                }
                5 -> {
                    Text(str.t("Jam חי — האזנה משותפת ללא חשבון", "Live Jam — Shared Listening (No Cloud Account)"), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = lgAccent())
                    Spacer(Modifier.height(6.dp))
                    Text(str.t("פתח חדר משותף ושלח קישור ישיר או QR לחברים — השיר, ההשהיה והזמן יסתנכרנו בזמן אמת.", "Start a room and share a direct link or QR — track, play/pause & timeline sync in real time."), color = SpotifySubtle, fontSize = 12.sp)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { vm.startJamSession() }, colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()), shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth()) {
                        Text(str.startJam, fontWeight = FontWeight.ExtraBold)
                    }
                    HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 14.dp))
                    Text(str.t("או הצטרף לחדר קיים של חבר:", "Or join a friend's room:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = jamJoinInput, onValueChange = { jamJoinInput = it }, placeholder = { Text(str.joinJam) }, singleLine = true, modifier = Modifier.weight(1f))
                        Button(onClick = { vm.joinJamByCode(jamJoinInput) }, colors = ButtonDefaults.buttonColors(containerColor = lgCardBg())) { Text(str.t("הצטרף", "Join"), color = SpotifyWhite, fontWeight = FontWeight.Bold) }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { vm.setShowCreateSheet(false); vm.setShowCodeFor(str.t("סרוק QR של Jam", "Scan Jam QR") to "") }, shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.QrCodeScanner, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.t("סרוק קוד QR להצטרפות", "Scan QR Code to Join"), color = SpotifyWhite)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
    if (showNicheMixFromCreate) {
        NicheMixesStudioSheet(
            state = state,
            vm = vm,
            onDismiss = {
                showNicheMixFromCreate = false
                vm.setShowCreateSheet(false)
            }
        )
    }
    if (showBottleFromCreate) {
        PlaylistInABottleSheet(
            state = state,
            vm = vm,
            onDismiss = {
                showBottleFromCreate = false
                vm.setShowCreateSheet(false)
            }
        )
    }
    if (showCommuteBuilderFromCreate) {
        CommutePlaylistBuilderSheet(
            state = state,
            vm = vm,
            onDismiss = {
                showCommuteBuilderFromCreate = false
                vm.setShowCreateSheet(false)
            }
        )
    }
    if (showCountdownAlarmFromCreate) {
        MusicCountdownAlarmSheet(
            state = state,
            vm = vm,
            onDismiss = {
                showCountdownAlarmFromCreate = false
                vm.setShowCreateSheet(false)
            }
        )
    }
    if (showLibraryCleanerFromCreate) {
        SmartLibraryCleanerSheet(
            state = state,
            vm = vm,
            onDismiss = {
                showLibraryCleanerFromCreate = false
                vm.setShowCreateSheet(false)
            }
        )
    }
}

// =====================================================================
// 8. TRACK OPTIONS BOTTOM SHEET (Includes Spotify Premium 30-Day Snooze)
// =====================================================================
@Composable
fun TrackOptionsBottomSheet(track: Track, state: UiState, vm: AppViewModel) {
    val str = state.strings
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val playedEpIds by PlayedEpisodesStore.playedIds.collectAsState()
    LaunchedEffect(Unit) { PlayedEpisodesStore.ensureLoaded(context) }
    val isEpisodePlayed = track.isPodcastOrAudiobook && (track.id in playedEpIds)
    val isLiked = state.likedTracks.any { it.id == track.id }
    val isHidden = track.id in state.hiddenTrackIds
    val isLocal = track.source == StreamSource.LOCAL
    val isOffline = track.id in state.offlineTrackIds
    val isDownloading = track.id in state.downloadingIds
    val downloadPct = state.downloadProgress[track.id]
    val isUnknownArtist = track.artist.isBlank() ||
        track.artist.contains("unknown", true) ||
        track.artist == "אמן לא ידוע" ||
        track.artist == "אמן"
    val openedOwnedPl = state.openedPlaylist?.takeIf { !it.isRemote && !it.id.startsWith("virtual_") && it.tracks.any { t -> t.id == track.id } }

    var subMode by remember { mutableIntStateOf(0) }
    var showCreditsSheet by remember(track.id) { mutableStateOf(false) }
    var localEditAction by remember(track.id) { mutableStateOf<LocalAudioEditAction?>(null) }

    val lg = LocalLiquidGlass.current
    ModalBottomSheet(onDismissRequest = { vm.openTrackOptions(null) }, containerColor = liquidGlassSheetContainerColor(lg), contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassTopBevel(26.dp) else Modifier).verticalScroll(rememberScrollState()).padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtworkImage(track.artworkUrl, track.title, Modifier.size(52.dp), trackId = track.id, targetSizePx = 160)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(track.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, color = SpotifySubtle, fontSize = 13.sp, maxLines = 1)
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = lgCardBg())

            when (subMode) {
                1 -> {
                    var selectedIds by remember(track.id) { mutableStateOf(state.playlists.filter { pl -> pl.tracks.any { it.id == track.id } }.map { it.id }.toSet()) }
                    var plSearch by remember(track.id) { mutableStateOf("") }
                    var showQuickNewPl by remember(track.id) { mutableStateOf(false) }
                    var quickNewPlName by remember(track.id) { mutableStateOf("") }

                    // "+ New Playlist" quick creator right inside Add-to-Playlists sheet!
                    if (showQuickNewPl) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = quickNewPlName,
                                onValueChange = { quickNewPlName = it },
                                placeholder = { Text(str.t("שם לפלייליסט החדש...", "New playlist name..."), fontSize = 13.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val clean = quickNewPlName.trim()
                                    if (clean.isNotBlank()) {
                                        vm.createPlaylist(
                                            clean,
                                            initialTracks = listOf(track),
                                            isCollaborative = false,
                                            description = "",
                                            isPublic = true,
                                            coverBgHex = 0xFF1DB954L,
                                            coverMode = "AUTO",
                                            folderId = null
                                        )
                                        vm.openTrackOptions(null)
                                    }
                                },
                                enabled = quickNewPlName.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.height(50.dp)
                            ) {
                                Text(str.t("צור", "Create"), fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = { showQuickNewPl = true },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                        ) {
                            Icon(Icons.Rounded.PlaylistAdd, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("+ צור פלייליסט חדש עם השיר הזה", "+ New Playlist With This Song"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }

                    if (state.playlists.size >= 5) {
                        OutlinedTextField(
                            value = plSearch,
                            onValueChange = { plSearch = it },
                            placeholder = { Text(str.t("חפש פלייליסט...", "Find a playlist..."), fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = SpotifySubtle, modifier = Modifier.size(18.dp)) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                        )
                    }

                    val shownPlaylists = remember(state.playlists, plSearch) {
                        val q = plSearch.trim().lowercase()
                        if (q.isBlank()) state.playlists else state.playlists.filter { it.name.lowercase().contains(q) }
                    }
                    shownPlaylists.forEach { pl ->
                        val checked = pl.id in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { selectedIds = if (checked) selectedIds - pl.id else selectedIds + pl.id }
                                .padding(vertical = 6.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            EnhancedPlaylistCoverArt(pl, state.settings.aiUniqueCovers, Modifier.size(40.dp), isCompactTile = true, settings = state.settings)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pl.name, color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(pl.countLabel(str), color = SpotifySubtle, fontSize = 11.5.sp)
                            }
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { selectedIds = if (it) selectedIds + pl.id else selectedIds - pl.id },
                                colors = CheckboxDefaults.colors(checkedColor = lgAccent(), checkmarkColor = lgOnAccent())
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { vm.syncTrackPlaylists(selectedIds, track) },
                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Text(str.save, fontWeight = FontWeight.ExtraBold)
                    }
                }
                2 -> {
                    Text(str.t("שלח שיר לצ'אט:", "Send track to chat:"), color = SpotifySubtle, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    val targets = state.friends + listOf(FriendProfile("כללי"))
                    targets.forEach { fr ->
                        val displayLabel = when {
                            fr.name == "כללי" -> str.t("פתקים / כללי (מקומי)", "Notes / General (Local)")
                            fr.roomCode.isNotBlank() -> "${fr.name} • ${str.t("חדר חי", "Live Room")} (${fr.roomCode})"
                            else -> fr.name
                        }
                        OptionSheetRow(
                            icon = if (fr.roomCode.isNotBlank()) Icons.Rounded.Send else Icons.Rounded.BookmarkBorder,
                            label = displayLabel,
                            tint = if (fr.roomCode.isNotBlank()) lgAccent() else SpotifyWhite
                        ) {
                            val sec = if (state.currentTrack?.id == track.id) (state.positionMs / 1000).toInt() else null
                            vm.sendMessage(text = str.t("שמע את השיר הזה!", "Check out this song!"), sharedTrack = track, timestampSec = sec, friendThread = fr.name)
                            vm.openTrackOptions(null)
                        }
                    }
                    if (state.friends.isEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        OptionSheetRow(Icons.Rounded.PersonAdd, str.t("פתח חדר צ'אט חי חדש עם חבר", "Open New Live Chat Room"), tint = lgAccent()) {
                            vm.openTrackOptions(null)
                            vm.setShowMessagesSheet(true)
                        }
                    }
                }
                else -> {
                    OptionSheetRow(if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (isLiked) str.t("הסר משירים שאהבת", "Remove from Liked") else str.t("שמור בשירים שאהבת", "Save to Liked"), tint = SpotifyWhite) { vm.toggleLike(track); vm.openTrackOptions(null) }
                    if (track.isPodcastOrAudiobook) {
                        OptionSheetRow(
                            icon = if (isEpisodePlayed) Icons.Rounded.CheckCircle else Icons.Rounded.CheckCircleOutline,
                            label = if (isEpisodePlayed) str.t("סמן פרק כלא נשמע", "Mark Episode as Unplayed") else str.t("סמן פרק כנשמע ✓", "Mark Episode as Played ✓"),
                            tint = if (isEpisodePlayed) lgAccent() else SpotifyWhite
                        ) {
                            vm.toggleEpisodePlayed(track)
                            vm.openTrackOptions(null)
                        }
                    }
                    OptionSheetRow(Icons.Rounded.ContentCopy, str.t("העתק שם שיר ואמן", "Copy Song & Artist")) {
                        val copyText = if (track.artist.isNotBlank() && !isUnknownArtist) "${track.title} - ${track.artist}" else track.title
                        clipboard.setText(AnnotatedString(copyText))
                        vm.notifyStatus(str.t("הועתק ללוח: $copyText", "Copied: $copyText"))
                        vm.openTrackOptions(null)
                    }
                    OptionSheetRow(Icons.Rounded.PlaylistAdd, str.t("הוסף / הסר מפלייליסטים", "Add to Playlists")) { subMode = 1 }
                    if (openedOwnedPl != null) {
                        OptionSheetRow(Icons.Rounded.RemoveCircleOutline, str.t("הסר מפלייליסט זה", "Remove from this playlist"), tint = SpotifyWhite) {
                            val origIdx = openedOwnedPl.tracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                            PlaylistRemoveUndoBus.record(openedOwnedPl.id, track, origIdx)
                            vm.removeTrackFromPlaylist(openedOwnedPl.id, track.id); vm.openTrackOptions(null)
                        }
                    }
                    OptionSheetRow(Icons.Rounded.SkipNext, str.t("השמע הבא (מיד אחרי השיר הנוכחי)", "Play Next")) { vm.playNextInQueue(track); vm.openTrackOptions(null) }
                    OptionSheetRow(Icons.Rounded.QueueMusic, str.t("הוסף לתור ההשמעה", "Add to Queue")) { vm.addToQueue(track); vm.openTrackOptions(null) }
                    val isQuickPinned = remember(track.id) { PinnedQuickTracksStore.isPinned(context, track.id) }
                    OptionSheetRow(
                        Icons.Rounded.PushPin,
                        if (isQuickPinned) str.t("הסר מגישה מהירה (Quick Hub)", "Unpin from Quick Hub")
                        else str.t("הצמד לגישה מהירה (Quick Hub)", "Pin to Quick Hub"),
                        tint = if (isQuickPinned) lgAccent() else SpotifyWhite
                    ) {
                        val nowPinned = PinnedQuickTracksStore.togglePin(context, track)
                        vm.notifyStatus(
                            if (nowPinned) str.t("הוצמד למרכז הגישה המהירה!", "Pinned to Quick Command Hub!")
                            else str.t("הוסר מהגישה המהירה", "Removed from Quick Command Hub")
                        )
                        vm.openTrackOptions(null)
                    }
                    if (state.currentTrack?.id == track.id && !state.settings.offlineMode && !isLocal) {
                        OptionSheetRow(Icons.Rounded.Refresh, str.t("רענן זרם שמע מחדש (תיקון תקיעה/דיליי)", "Reload Fresh Stream"), tint = SpotifyWhite) {
                            vm.openTrackOptions(null)
                            vm.forceReloadCurrentStreamAtPosition(silent = false)
                        }
                    }
                    if (state.currentTrack?.id == track.id) {
                        OptionSheetRow(Icons.Rounded.Close, str.t("עצור השמעה וסגור נגן", "Stop Playback & Dismiss Player"), tint = Color(0xFFFF8A80)) {
                            vm.openTrackOptions(null)
                            vm.stopAndClearPlayback()
                        }
                    }
                    if (!isUnknownArtist) {
                        OptionSheetRow(Icons.Rounded.Person, str.t("עבור לדף האמן", "Go to Artist")) { vm.openTrackOptions(null); vm.openArtistPage(track.artist, track.artworkUrl) }
                    }
                    if (!track.isPodcastOrAudiobook) {
                        val albLabel = if (track.album.isNotBlank()) str.t("עבור לאלבום (${track.album.take(22)})", "Go to Album (${track.album.take(22)})") else str.t("עבור לאלבום", "Go to Album")
                        OptionSheetRow(Icons.Rounded.Album, albLabel) { vm.openAlbumForTrack(track) }
                    }
                    OptionSheetRow(Icons.Rounded.Info, str.t("צפה בקרדיטים לשיר (Credits)", "View Song Credits")) { showCreditsSheet = true }
                    if (!state.settings.offlineMode && !isLocal) {
                        OptionSheetRow(Icons.Rounded.Radio, str.startRadio) { vm.startSongOrArtistRadio(track) }
                        if (track.source == StreamSource.YOUTUBE) {
                            val curPref = remember(track.id) { SonifyPowerPrefsStore.preferredModeFor(context, track) }
                            val nextPref = when (curPref) {
                                TrackPreferredPlaybackMode.AUTO -> TrackPreferredPlaybackMode.ALWAYS_VIDEO
                                TrackPreferredPlaybackMode.ALWAYS_VIDEO -> TrackPreferredPlaybackMode.ALWAYS_AUDIO
                                TrackPreferredPlaybackMode.ALWAYS_AUDIO -> TrackPreferredPlaybackMode.AUTO
                            }
                            OptionSheetRow(
                                icon = if (curPref == TrackPreferredPlaybackMode.ALWAYS_VIDEO) Icons.Rounded.OndemandVideo else Icons.Rounded.Headphones,
                                label = str.t(
                                    "מצב ניגון קבוע לשיר: ${curPref.labelHe} (לחץ להחלפה)",
                                    "Song Playback Mode: ${curPref.labelEn} (tap)"
                                ),
                                tint = SpotifyWhite
                            ) {
                                SonifyPowerPrefsStore.setTrackPreferredMode(context, track.id, nextPref)
                                vm.notifyStatus(str.t("הוגדר לשיר: ${nextPref.labelHe}", "Set for track: ${nextPref.labelEn}"))
                                vm.openTrackOptions(null)
                            }
                            if (!isUnknownArtist) {
                                val powerSnap = SonifyPowerPrefsStore.ensureLoaded(context)
                                val curArtPref = TrackPreferredPlaybackMode.fromCode(powerSnap.artistPlaybackModes[track.artist.trim().lowercase()])
                                val nextArtPref = when (curArtPref) {
                                    TrackPreferredPlaybackMode.AUTO -> TrackPreferredPlaybackMode.ALWAYS_VIDEO
                                    TrackPreferredPlaybackMode.ALWAYS_VIDEO -> TrackPreferredPlaybackMode.ALWAYS_AUDIO
                                    TrackPreferredPlaybackMode.ALWAYS_AUDIO -> TrackPreferredPlaybackMode.AUTO
                                }
                                OptionSheetRow(
                                    icon = if (curArtPref == TrackPreferredPlaybackMode.ALWAYS_VIDEO) Icons.Rounded.OndemandVideo else Icons.Rounded.Person,
                                    label = str.t(
                                        "מצב ניגון קבוע ל-${track.artist}: ${curArtPref.labelHe}",
                                        "Artist Mode (${track.artist}): ${curArtPref.labelEn}"
                                    ),
                                    tint = SpotifyWhite
                                ) {
                                    SonifyPowerPrefsStore.setArtistPreferredMode(context, track.artist, nextArtPref)
                                    vm.notifyStatus(str.t("הוגדר ל-${track.artist}: ${nextArtPref.labelHe}", "Set for ${track.artist}: ${nextArtPref.labelEn}"))
                                    vm.openTrackOptions(null)
                                }
                            }
                        }
                    }
                    if (isLocal) {
                        OptionSheetRow(Icons.Rounded.Edit, str.t("שינוי שם קובץ אודיו", "Rename Audio File"), tint = lgAccent()) {
                            localEditAction = LocalAudioEditAction.RENAME
                        }
                        OptionSheetRow(Icons.Rounded.Share, str.t("שתף קובץ אודיו", "Share Audio File"), tint = SpotifyWhite) {
                            val uri = LocalMediaFileOps.resolveAudioContentUriForTrack(context, track)
                            if (uri != null) {
                                LocalMediaFileOps.shareMediaFile(context, uri, "audio/*", track.title)
                                vm.openTrackOptions(null)
                            } else {
                                vm.notifyStatus(str.t("לא ניתן לשתף את הקובץ", "Could not share file"))
                            }
                        }
                        OptionSheetRow(Icons.Rounded.Description, str.t("פרטי קובץ (גודל, נתיב, פורמט)", "File Details (Size, Path, Format)"), tint = SpotifyWhite) {
                            localEditAction = LocalAudioEditAction.DETAILS
                        }
                        OptionSheetRow(Icons.Rounded.Album, str.t("טען שיר זה לקונטרולר DJ (Deck A)", "Load Track in Pro DJ Controller"), tint = SpotifyWhite) {
                            vm.openTrackOptions(null)
                            SonifyProDjBridge.open(track)
                        }
                        OptionSheetRow(Icons.Rounded.DeleteForever, str.t("מחק קובץ מהמכשיר", "Delete File from Device"), tint = Color(0xFFFF6B6B)) {
                            localEditAction = LocalAudioEditAction.DELETE
                        }
                    }
                    if (!isLocal) {
                        if (!state.settings.offlineMode || isOffline || isDownloading) {
                            val offlineRowIcon = when {
                                isOffline -> Icons.Rounded.DownloadDone
                                isDownloading -> Icons.Rounded.DownloadForOffline
                                else -> Icons.Rounded.Download
                            }
                            val offlineRowLabel = when {
                                isOffline -> str.t("הסר אודיו מהורדות אופליין", "Remove Offline Audio")
                                isDownloading -> if (downloadPct != null) {
                                    str.t("מוריד אודיו לאופליין ($downloadPct%) • בטל", "Downloading Offline ($downloadPct%) • Cancel")
                                } else {
                                    str.t("מוריד אודיו לאופליין... • בטל", "Downloading Offline... • Cancel")
                                }
                                else -> str.t("הורד אודיו להאזנה אופליין", "Download Audio Offline")
                            }
                            OptionSheetRow(offlineRowIcon, offlineRowLabel, tint = SpotifyWhite) {
                                vm.downloadOffline(track)
                                vm.openTrackOptions(null)
                            }
                        }
                        OptionSheetRow(
                            icon = Icons.Rounded.DriveFileMove,
                            label = if (isOffline) str.t("שמור כ-MP3 בתיקייה במכשיר...", "Save MP3 to Device Folder...")
                                    else str.t("הורד ושמור כ-MP3 בתיקייה במכשיר...", "Download & Save MP3 to Folder..."),
                            tint = lgAccent()
                        ) {
                            SonifyTrackMetadataVault.rememberTrack(context, track)
                            vm.openTrackOptions(null)
                            SonifyEssentialsBridge.openSingleTrackExport(track)
                        }
                        if (isOffline) {
                            OptionSheetRow(
                                icon = Icons.Rounded.Album,
                                label = str.t("טען שיר זה לקונטרולר DJ (Deck A)", "Load Track in Pro DJ Controller"),
                                tint = SpotifyWhite
                            ) {
                                SonifyTrackMetadataVault.rememberTrack(context, track)
                                vm.openTrackOptions(null)
                                SonifyProDjBridge.open(track)
                            }
                        }
                        OptionSheetRow(Icons.Rounded.Share, str.t("שתף קישור ישיר לאפליקציה", "Share Direct App Link")) {
                            val link = SonifyShareLinks.trackUrl(track, 0L)
                            vm.openTrackOptions(null)
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "${track.title} - ${track.artist}\n$link")
                            }, str.t("שתף שיר", "Share Track")))
                        }
                        if (state.currentTrack?.id == track.id && state.positionMs >= 5_000L) {
                            val stampSec = state.positionMs / 1000L
                            val stampFormatted = "%d:%02d".format(stampSec / 60L, stampSec % 60L)
                            OptionSheetRow(Icons.Rounded.ScheduleSend, str.t("שתף מהשנייה הנוכחית ($stampFormatted)", "Share from Timestamp ($stampFormatted)"), tint = lgAccent()) {
                                val link = SonifyShareLinks.trackUrl(track, state.positionMs)
                                vm.openTrackOptions(null)
                                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "${track.title} - ${track.artist} ($stampFormatted)\n$link")
                                }, str.t("שתף מהרגע הנוכחי", "Share at Timestamp")))
                            }
                        }
                        OptionSheetRow(Icons.Rounded.Palette, str.t("צור כרטיסיית ציטוט / מילים לשיתוף (PNG)", "Create Lyric Quote Card (PNG)"), tint = lgAccent()) {
                            vm.openTrackOptions(null)
                            SonifyCoolLabController.openHub(CoolLabTool.QUOTE_CARDS, seedTrack = track)
                        }
                        OptionSheetRow(Icons.Rounded.BookmarkAdded, str.t("שמור סימניית זמן / הערה לרגע זה", "Save Timestamp Bookmark / Note"), tint = SpotifyWhite) {
                            vm.openTrackOptions(null)
                            SonifyCoolLabController.openHub(CoolLabTool.TIMESTAMP_NOTES)
                        }
                        OptionSheetRow(Icons.Rounded.QrCode2, str.t("קוד QR לשיר", "Track QR Code")) { vm.openTrackOptions(null); vm.setShowCodeFor(track.title to SonifyShareLinks.trackUrl(track, 0L)) }
                        OptionSheetRow(Icons.Rounded.Send, str.t("שלח לחבר בצ'אט", "Send to Friend")) { subMode = 2 }
                    }
                    if (state.queue.size >= 2) {
                        OptionSheetRow(Icons.Rounded.PlaylistAddCheck, str.t("שמור את תור ההשמעה כפלייליסט (${state.queue.size})", "Save Current Queue as Playlist (${state.queue.size})")) {
                            vm.saveCurrentQueueAsPlaylist()
                            vm.openTrackOptions(null)
                        }
                    }
                    val ultraOpts = SonifyPlusExperiencesStore.ensureLoaded(context)
                    val isTrackExcl = track.id in ultraOpts.excludedTrackIds
                    OptionSheetRow(
                        Icons.Rounded.DoNotDisturbOn,
                        if (isTrackExcl) str.t("החזר שיר זה לפרופיל הטעם", "Include Song in Taste Profile")
                        else str.t("החרג שיר זה מפרופיל הטעם", "Exclude Song from Taste Profile")
                    ) {
                        vm.toggleExcludeSingleTrackFromTaste(track)
                        vm.openTrackOptions(null)
                    }
                    if (!isUnknownArtist && !isLocal) {
                        val blockedArtSet by BlockedArtistsStore.blockedArtists.collectAsState()
                        LaunchedEffect(Unit) { BlockedArtistsStore.ensureLoaded(context) }
                        val isArtBlocked = remember(blockedArtSet, track.artist) { BlockedArtistsStore.isArtistBlocked(track.artist) }
                        OptionSheetRow(
                            Icons.Rounded.DoNotDisturbAlt,
                            if (isArtBlocked) str.t("בטל חסימת ניגון ל-${track.artist}", "Unblock ${track.artist}")
                            else str.t("אל תנגן את ${track.artist} (חסום אמן)", "Don't play ${track.artist}"),
                            tint = Color(0xFFFF8A80)
                        ) { vm.toggleBlockArtist(track.artist) }
                        OptionSheetRow(Icons.Rounded.Block, str.t("החרג את ${track.artist} מהמלצות", "Exclude ${track.artist} from taste")) { vm.toggleExcludeArtistFromTaste(track.artist); vm.openTrackOptions(null) }
                    }
                    val isSnoozed = SnoozeTrackHelper.isSnoozed(track.id, state.snoozedTracks)
                    val snoozeDays = SnoozeTrackHelper.remainingDays(track.id, state.snoozedTracks)
                    OptionSheetRow(
                        Icons.Rounded.Snooze,
                        if (isSnoozed) str.t("בטל השהיית 30 יום (נותרו $snoozeDays ימים)", "Unsnooze ($snoozeDays days left)")
                        else str.t("השהה שיר ל-30 יום (Snooze)", "Snooze for 30 days"),
                        tint = SpotifyWhite
                    ) { vm.toggleSnoozeTrack(track) }
                    OptionSheetRow(Icons.Rounded.VisibilityOff, if (isHidden) str.t("הצג שיר מחדש", "Unhide Song") else str.t("הסתר שיר זה", "Hide Song"), tint = Color(0xFFFF8A80)) { vm.toggleHideTrack(track) }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (showCreditsSheet) {
        SongCreditsBottomSheet(
            track = track,
            state = state,
            vm = vm,
            onDismiss = {
                showCreditsSheet = false
                vm.openTrackOptions(null)
            }
        )
    }
    localEditAction?.let { act ->
        LocalAudioTrackFileEditHost(
            track = track,
            action = act,
            vm = vm,
            str = str,
            onDismiss = {
                localEditAction = null
                if (act == LocalAudioEditAction.DELETE) vm.openTrackOptions(null)
            }
        )
    }
}

@Composable
private fun OptionSheetRow(icon: ImageVector, label: String, tint: Color = SpotifyWhite, onClick: () -> Unit) {
    val lg = LocalLiquidGlass.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (lg.isActive) {
                    Modifier
                        .padding(vertical = 2.5.dp)
                        .liquidGlassCard(cornerRadius = 14.dp, tintStrength = 0.16f)
                        .liquidGlassClickable(cornerRadius = 14.dp, pressedScale = 0.97f, onClick = onClick)
                        .padding(vertical = 11.dp, horizontal = 12.dp)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onClick)
                        .padding(vertical = 11.dp, horizontal = 4.dp)
                }
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}


@Composable
private fun SeriesCategoryCard(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .height(110.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF00C9A7), // Vibrant Emerald Teal
                        Color(0xFF0083A8), // Electric Ocean Cyan
                        Color(0xFF0A1F38)  // Deep Midnight Navy
                    )
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(
                        Color(0x997CFFE8),
                        Color(0x33FFFFFF),
                        Color(0x2200C9A7)
                    )
                ),
                shape = shape
            )
            .clickable(onClick = onClick)
    ) {
        // Subtle geometric stacked-episode bars & warm golden glow in the background
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x45FFB74D), Color.Transparent),
                    center = Offset(size.width * 0.14f, size.height * 0.16f),
                    radius = size.width * 0.55f
                ),
                radius = size.width * 0.55f,
                center = Offset(size.width * 0.14f, size.height * 0.16f)
            )
            val barW = size.width * 0.24f
            val barH = size.height * 0.11f
            for (i in 0..2) {
                val x = size.width * (0.08f + i * 0.06f)
                val y = size.height * (0.42f + i * 0.17f)
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.08f + i * 0.03f),
                    topLeft = Offset(x, y),
                    size = Size(barW + i * 18f, barH),
                    cornerRadius = CornerRadius(12f, 12f)
                )
            }
        }

        // Category Title (top-start -> top-right in RTL, matching all sibling cards)
        Text(
            text = title,
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 16.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 14.dp, vertical = 12.dp)
        )

        // Custom Multi-Color Vector TV / Series Badge (bottom-end -> bottom-left in RTL)
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp)
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0x5207182B))
                .border(1.dp, Color(0x667CFFE8), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(26.dp)) {
                val w = size.width
                val h = size.height

                // Back stacked season/episode layer (warm amber-gold)
                drawRoundRect(
                    color = Color(0xFFFFCA28),
                    topLeft = Offset(w * 0.22f, h * 0.06f),
                    size = Size(w * 0.56f, h * 0.14f),
                    cornerRadius = CornerRadius(w * 0.07f, w * 0.07f)
                )
                // Middle stacked episode layer (bright aqua-cyan)
                drawRoundRect(
                    color = Color(0xFF40E8FF),
                    topLeft = Offset(w * 0.14f, h * 0.18f),
                    size = Size(w * 0.72f, h * 0.16f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
                )
                // Main crisp widescreen TV / Series frame
                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(Color.White, Color(0xFFD6FFF6))
                    ),
                    topLeft = Offset(w * 0.06f, h * 0.30f),
                    size = Size(w * 0.88f, h * 0.54f),
                    cornerRadius = CornerRadius(w * 0.14f, w * 0.14f)
                )
                // Inner dark-teal glass screen
                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(Color(0xFF0A2E47), Color(0xFF0E4D64))
                    ),
                    topLeft = Offset(w * 0.14f, h * 0.38f),
                    size = Size(w * 0.72f, h * 0.38f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
                )
                // Vibrant Coral-Gold Play Triangle inside the screen
                val playPath = Path().apply {
                    moveTo(w * 0.43f, h * 0.46f)
                    lineTo(w * 0.63f, h * 0.57f)
                    lineTo(w * 0.43f, h * 0.68f)
                    close()
                }
                drawPath(
                    path = playPath,
                    brush = Brush.linearGradient(
                        listOf(Color(0xFFFFD54F), Color(0xFFFF6E40))
                    )
                )
                // Minimalist TV stand bar at bottom
                drawLine(
                    color = Color(0xFF7CFFE8),
                    start = Offset(w * 0.32f, h * 0.93f),
                    end = Offset(w * 0.68f, h * 0.93f),
                    strokeWidth = h * 0.08f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun GamesCategoryCard(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .height(110.dp)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF7C3AED), // Electric Violet
                        Color(0xFF3B82F6), // Vivid Cobalt
                        Color(0xFF0A1430)  // Deep Obsidian Navy
                    )
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(
                        Color(0x9938E8FF),
                        Color(0x33FFFFFF),
                        Color(0x227C3AED)
                    )
                ),
                shape = shape
            )
            .clickable(onClick = onClick)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x4A38E8FF), Color.Transparent),
                    center = Offset(size.width * 0.16f, size.height * 0.22f),
                    radius = size.width * 0.56f
                ),
                radius = size.width * 0.56f,
                center = Offset(size.width * 0.16f, size.height * 0.22f)
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.08f),
                radius = size.height * 0.34f,
                center = Offset(size.width * 0.24f, size.height * 0.86f)
            )
        }

        Text(
            text = title,
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 16.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 14.dp, vertical = 12.dp)
        )

        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp)
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0x5209112A))
                .border(1.dp, Color(0x6638E8FF), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.SportsEsports,
                contentDescription = title,
                tint = Color(0xFF7CEEFF),
                modifier = Modifier.size(25.dp)
            )
        }
    }
}

// OmniBeat — Every Sound. One Place.
