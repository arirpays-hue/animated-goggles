@file:kotlin.OptIn(ExperimentalFoundationApi::class)
@file:androidx.annotation.OptIn(UnstableApi::class)

package com.sonify.app

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/**
 * Spotify-style Vertical Song Samples Discovery Feed with Full-Screen Looping Music Video Clips.
 * Zero black screens: keeps crisp artwork visible until video frames truly render,
 * and supports BOTH native ExoPlayer HD clips AND zero-UI CleanYouTubeWebVideoSurface clips!
 */
@Composable
fun SongSamplesScreen(
    feed: SamplesFeedState,
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val tracks = feed.tracks
    var fillScreenVideo by remember { mutableStateOf(true) }

    LaunchedEffect(fillScreenVideo, state.isUsingWebEngine) {
        vm.audioEngine.webEngine.setVideoObjectFitCover(fillScreenVideo)
    }

    DisposableEffect(Unit) {
        onDispose {
            vm.audioEngine.webEngine.setVideoObjectFitCover(false)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        if (feed.isLoading && tracks.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                SpotifyMelodyDots(isPlaying = true, tint = SpotifyGreen, dotSize = 12.dp)
                Spacer(Modifier.height(14.dp))
                Text(
                    str.t("טוען דגימות שירים עבור ${feed.title}...", "Loading song samples for ${feed.title}..."),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
        } else if (tracks.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Rounded.MusicOff, null, tint = SpotifySubtle, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(10.dp))
                Text(str.t("לא נמצאו דגימות נוספות כרגע", "No samples found right now"), color = SpotifyWhite, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = { vm.closeSamplesFeed() },
                    colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                    shape = RoundedCornerShape(50)
                ) { Text(str.back, fontWeight = FontWeight.Bold) }
            }
        } else {
            val pagerState = rememberPagerState(pageCount = { tracks.size })
            var hasSwipedOnce by remember { mutableStateOf(false) }

            LaunchedEffect(pagerState.currentPage, tracks) {
                if (pagerState.currentPage > 0) hasSwipedOnce = true
                tracks.getOrNull(pagerState.currentPage)?.let { trk ->
                    vm.playSampleTrack(trk)
                }
            }

            VerticalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val sampleTrack = tracks[page]
                val isCurrentPage = pagerState.currentPage == page
                val isTrackActive = isCurrentPage && state.currentTrack?.id == sampleTrack.id
                val isLiked = state.likedTracks.any { it.id == sampleTrack.id }
                val isFollowed = state.followedArtists.contains(sampleTrack.artist)
                val isCurrentlyPlayingSample = isTrackActive && state.isPlaying

                val attachExoVideo = isTrackActive &&
                    state.isVideoMode &&
                    state.isSampleVideoReady &&
                    !state.isUsingWebEngine

                val attachWebVideo = isTrackActive &&
                    state.isVideoMode &&
                    state.isUsingWebEngine &&
                    !state.settings.dataSaver &&
                    !state.settings.offlineMode

                // Reveal video smoothly ONLY when actual frames are painted (zero black screen!)
                val videoFramesLive = (attachExoVideo && state.sampleFirstFrameRendered) ||
                    (attachWebVideo && state.isPlaying && !state.isBusyLoading)

                val exoAlpha by animateFloatAsState(
                    targetValue = if (attachExoVideo && state.sampleFirstFrameRendered) 1f else 0f,
                    animationSpec = tween(durationMillis = 320),
                    label = "sample_exo_alpha"
                )
                val coverCardAlpha by animateFloatAsState(
                    targetValue = if (videoFramesLive) 0f else 1f,
                    animationSpec = tween(durationMillis = 320),
                    label = "sample_cover_alpha"
                )

                val tags = remember(sampleTrack.id, feed.tags) {
                    if (feed.tags.isNotEmpty()) feed.tags
                    else buildSampleHashtags(sampleTrack, isEn)
                }

                val hookStartMs = remember(sampleTrack.id, sampleTrack.durationMs) {
                    val dur = sampleTrack.durationMs
                    when {
                        dur > 100_000L -> (dur * 0.25f).toLong().coerceIn(18_000L, 35_000L).coerceAtMost(dur - 30_000L)
                        dur > 50_000L -> 12_000L
                        else -> 0L
                    }
                }
                val sampleProgress = if (isTrackActive) {
                    ((state.positionMs - hookStartMs).coerceAtLeast(0L).toFloat() / 22_000f).coerceIn(0f, 1f)
                } else 0f

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                ) {
                    // Layer 1: Full-Bleed Atmospheric Artwork Backdrop (always alive behind video so screen is NEVER blank black)
                    ArtworkImage(
                        url = sampleTrack.artworkUrl,
                        contentDescription = sampleTrack.title,
                        modifier = Modifier.fillMaxSize().alpha(0.45f)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color(state.dynamicAccentColor).copy(alpha = 0.58f),
                                    0.45f to Color.Black.copy(alpha = 0.52f),
                                    1f to Color.Black.copy(alpha = 0.92f)
                                )
                            )
                    )

                    // Layer 2A: Native ExoPlayer HD Short Music Video Clip
                    if (attachExoVideo) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    player = vm.audioEngine.player
                                    useController = false
                                    resizeMode = if (fillScreenVideo) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                    else AspectRatioFrameLayout.RESIZE_MODE_FIT
                                }
                            },
                            update = { pv ->
                                pv.player = vm.audioEngine.player
                                pv.resizeMode = if (fillScreenVideo) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                else AspectRatioFrameLayout.RESIZE_MODE_FIT
                            },
                            onRelease = { it.player = null },
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(exoAlpha)
                        )
                    }

                    // Layer 2B: Zero-UI CleanYouTubeWebVideoSurface (Full-Screen Video fallback when ExoPlayer hits 403!)
                    if (attachWebVideo) {
                        CleanYouTubeWebVideoSurface(
                            track = sampleTrack,
                            isPlaying = state.isPlaying,
                            isBusy = state.isBusyLoading,
                            isFullscreen = true,
                            onAttachWebView = { vm.audioEngine.attachWebView(it) },
                            onTogglePlayPause = { vm.togglePlayPause() },
                            fillScreen = fillScreenVideo,
                            showOverlayIndicators = false,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Layer 3: Top & Bottom Readability Gradients over the video clip
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.65f),
                                    0.20f to Color.Transparent,
                                    0.56f to Color.Transparent,
                                    0.78f to Color.Black.copy(alpha = 0.72f),
                                    1f to Color.Black.copy(alpha = 0.95f)
                                )
                            )
                    )

                    // Layer 4: Full-screen tap target to Pause/Resume sample anytime
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (isTrackActive) {
                                    vm.togglePlayPause()
                                } else {
                                    vm.playSampleTrack(sampleTrack)
                                }
                            }
                    )

                    // Layer 5: Foreground UI Content
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp)
                            .padding(top = 64.dp, bottom = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Sample index pill (e.g. 1/18) + Live Video badge
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.56f))
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isCurrentlyPlayingSample) {
                                        SpotifyPlayingBars(isPlaying = true, color = SpotifyGreen, size = 11.dp)
                                        Spacer(Modifier.width(5.dp))
                                    }
                                    if (videoFramesLive) {
                                        Icon(Icons.Rounded.Videocam, null, tint = SpotifyGreen, modifier = Modifier.size(13.dp))
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    Text("${page + 1}/${tracks.size}", color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        Spacer(Modifier.weight(0.6f))

                        // Center Cover Card (stays visible smoothly until real video frames fade in -> ZERO black screen!)
                        if (coverCardAlpha > 0.02f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.74f)
                                    .aspectRatio(1f)
                                    .alpha(coverCardAlpha)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(SpotifyCard)
                                    .clickable {
                                        if (isTrackActive) vm.togglePlayPause()
                                        else vm.playSampleTrack(sampleTrack)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                ArtworkImage(sampleTrack.artworkUrl, sampleTrack.title, Modifier.fillMaxSize())
                                if (state.isBusyLoading && isTrackActive) {
                                    Box(
                                        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)),
                                        contentAlignment = Alignment.Center
                                    ) { CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 3.dp) }
                                } else if (!isCurrentlyPlayingSample && isTrackActive) {
                                    Box(
                                        modifier = Modifier.size(62.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.70f)),
                                        contentAlignment = Alignment.Center
                                    ) { Icon(Icons.Rounded.PlayArrow, "Play", tint = SpotifyWhite, modifier = Modifier.size(38.dp)) }
                                }
                            }
                        } else {
                            // Over full-screen live video: show Play button only if user paused
                            Box(
                                modifier = Modifier.size(72.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!isCurrentlyPlayingSample && isTrackActive && !state.isBusyLoading) {
                                    Box(
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.65f))
                                            .clickable { vm.setPlayingExplicit(true) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, "Play", tint = SpotifyWhite, modifier = Modifier.size(40.dp))
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.weight(0.55f))

                        // Swipe Hint (matches Spotify!)
                        AnimatedVisibility(
                            visible = !hasSwipedOnce && page == 0 && tracks.size > 1,
                            enter = fadeIn(),
                            exit = fadeOut()
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 14.dp)) {
                                Icon(Icons.Rounded.KeyboardArrowUp, null, tint = SpotifyWhite.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
                                Text(
                                    text = str.t("החליקו למעלה כדי לראות אפשרויות נוספות", "Swipe up to see more samples"),
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        // Artist Row + Follow Button + Share & 3-Dots
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f).clickable {
                                    vm.closeSamplesFeed()
                                    vm.openArtistPage(sampleTrack.artist, sampleTrack.artworkUrl)
                                }
                            ) {
                                ArtworkImage(sampleTrack.artworkUrl, sampleTrack.artist, Modifier.size(42.dp).clip(CircleShape))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(sampleTrack.artist, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        str.t("דגימת שיר • ${feed.subtitle.ifBlank { feed.title }}", "Sample • ${feed.subtitle.ifBlank { feed.title }}"),
                                        color = SpotifyWhite.copy(alpha = 0.78f),
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = { vm.toggleFollowArtist(sampleTrack.artist) },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, if (isFollowed) SpotifyGreen else SpotifyWhite.copy(alpha = 0.7f)),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Text(
                                    if (isFollowed) str.following else str.t("מעקב", "Follow"),
                                    color = if (isFollowed) SpotifyGreen else SpotifyWhite,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            IconButton(
                                onClick = {
                                    val link = SonifyShareLinks.trackUrl(sampleTrack, 0L)
                                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "${sampleTrack.title} - ${sampleTrack.artist}\n$link")
                                    }, str.t("שתף", "Share")))
                                },
                                modifier = Modifier.size(36.dp)
                            ) { Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite.copy(alpha = 0.90f), modifier = Modifier.size(20.dp)) }
                            IconButton(
                                onClick = { vm.openTrackOptions(sampleTrack) },
                                modifier = Modifier.size(34.dp)
                            ) { Icon(Icons.Rounded.MoreVert, "More", tint = SpotifyWhite.copy(alpha = 0.90f), modifier = Modifier.size(20.dp)) }
                        }

                        Spacer(Modifier.height(8.dp))

                        // Hashtags Row
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(tags) { tag ->
                                Text(
                                    text = "#$tag",
                                    color = SpotifyWhite.copy(alpha = 0.78f),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        // Thin 22-Second Sample Hook Progress Bar
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            LinearProgressIndicator(
                                progress = { sampleProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(50)),
                                color = SpotifyWhite,
                                trackColor = SpotifyWhite.copy(alpha = 0.25f)
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        // Bottom Track Card (tap to play full track from 0:00, tap + to save!)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black.copy(alpha = 0.62f))
                                .clickable { vm.playFullTrackFromSample(sampleTrack, tracks) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(sampleTrack.artworkUrl, sampleTrack.title, Modifier.size(46.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    sampleTrack.title,
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    sampleTrack.artist,
                                    color = SpotifySubtle,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { vm.toggleLike(sampleTrack) }, modifier = Modifier.size(38.dp)) {
                                Icon(
                                    imageVector = if (isLiked) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                                    contentDescription = "Save",
                                    tint = if (isLiked) SpotifyGreen else SpotifyWhite,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Fixed Transparent Top Bar: Back Arrow + Feed Title + Fit/Fill Aspect Toggle + Mute Toggle
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = { vm.closeSamplesFeed() }) {
                Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, str.back, tint = SpotifyWhite)
            }
            Text(
                text = feed.title,
                color = SpotifyWhite.copy(alpha = 0.94f),
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                textAlign = TextAlign.Center
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.isVideoMode) {
                    IconButton(onClick = { fillScreenVideo = !fillScreenVideo }) {
                        Icon(
                            imageVector = if (fillScreenVideo) Icons.Rounded.FitScreen else Icons.Rounded.Fullscreen,
                            contentDescription = "Aspect",
                            tint = SpotifyWhite.copy(alpha = 0.88f)
                        )
                    }
                }
                IconButton(onClick = { vm.toggleSamplesMute() }) {
                    Icon(
                        imageVector = if (feed.isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                        contentDescription = "Mute",
                        tint = if (feed.isMuted) Color(0xFFFF8A80) else SpotifyWhite
                    )
                }
            }
        }
    }
}

private fun buildSampleHashtags(track: Track, isEn: Boolean): List<String> {
    val l = "${track.title} ${track.artist}".lowercase()
    return when {
        l.contains("sad") || l.contains("bleed") || l.contains("cry") || l.contains("heart") ->
            if (isEn) listOf("heartache", "chill", "late-night") else listOf("רגש", "צ'יל", "לילה")
        l.contains("workout") || l.contains("gym") || l.contains("phonk") || l.contains("enemy") || l.contains("darkside") ->
            if (isEn) listOf("energy", "hype", "workout") else listOf("אנרגיה", "אימון", "עוצמה")
        track.title.any { it in '\u0590'..'\u05FF' } ->
            listOf("ישראלי", "להיטים", "וייב")
        else ->
            if (isEn) listOf("discover", "vibes", "trending") else listOf("גילוי", "וייב", "מומלץ")
    }
}
