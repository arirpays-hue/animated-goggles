@file:kotlin.OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@file:androidx.annotation.OptIn(UnstableApi::class)

package com.sonify.app

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
 * Ultra-Fast Spotify-Style 2D Song Samples Discovery Feed:
 * - Swipe UP / DOWN: switch tracks within the current style (with Peak Moments & 0ms prewarm).
 * - Swipe LEFT / RIGHT: switch styles / genres seamlessly (with Spotify top indicator dots).
 * - Tap ANY `#hashtag`: jump straight into samples matching that style.
 * - Preserves 100% of Wi-Fi video clips, aspect toggle, Sample Providers sheet, Follow, Share, Save & Full-Track Play.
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
    val lg = LocalLiquidGlass.current
    var fillScreenVideo by remember { mutableStateOf(true) }

    val useLegacyNet by NetworkUsageModeStore.useLegacyNetworkUsage.collectAsState()
    LaunchedEffect(Unit) { NetworkUsageModeStore.ensureLoaded(context) }
    val carouselState by SampleStylesCarouselManager.state.collectAsState()
    val sampleCfg by SampleSpeedStore.settings.collectAsState()
    val activePeak by SongPeakMomentEngine.activePeakFlow.collectAsState()
    val sampleLoadMode = sampleCfg.loadMode
    var showSampleSettingsSheet by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { SampleSpeedStore.ensureSettingsLoaded(context) }

    val channels = remember(carouselState.channels, feed.title, feed.tracks, feed.isLoading) {
        if (carouselState.channels.isNotEmpty()) {
            carouselState.channels
        } else {
            listOf(
                SampleStyleChannel(
                    id = "single_${feed.title}",
                    tagLabel = feed.title,
                    subtitle = feed.subtitle,
                    query = feed.title,
                    tracks = feed.tracks,
                    isLoading = feed.isLoading
                )
            )
        }
    }

    val isWeakOrSaver = remember(state.isWeakNetworkActive, state.settings.dataSaver) {
        state.isWeakNetworkActive || state.settings.dataSaver || vm.repo.isWeakNetwork()
    }
    val allowSampleVideo = remember(sampleLoadMode, state.settings.dataSaver, state.settings.offlineMode, isWeakOrSaver) {
        sampleLoadMode == SampleLoadMode.FAST_AUDIO_AND_WIFI_VIDEO &&
            !state.settings.dataSaver &&
            !state.settings.offlineMode &&
            !isWeakOrSaver &&
            vm.repo.isOnWifi()
    }

    LaunchedEffect(fillScreenVideo, state.isUsingWebEngine) {
        vm.audioEngine.webEngine.setVideoObjectFitCover(fillScreenVideo)
    }

    DisposableEffect(Unit) {
        onDispose {
            vm.audioEngine.webEngine.setVideoObjectFitCover(false)
        }
    }

    // Horizontal Pager for Spotify-style Sideways Style Switching
    val initialHorizontalPage = carouselState.activeChannelIndex.coerceIn(0, (channels.size - 1).coerceAtLeast(0))
    val hPagerState = rememberPagerState(
        initialPage = initialHorizontalPage,
        pageCount = { channels.size }
    )
    var hasSwipedOnce by remember(carouselState.sessionId) { mutableStateOf(false) }

    // Programmatic jump when user taps a #hashtag chip or opens a new session
    LaunchedEffect(carouselState.sessionId, carouselState.activeChannelIndex, channels.size) {
        val target = carouselState.activeChannelIndex.coerceIn(0, (channels.size - 1).coerceAtLeast(0))
        if (hPagerState.currentPage != target) {
            if (kotlin.math.abs(hPagerState.currentPage - target) <= 2) {
                hPagerState.animateScrollToPage(target)
            } else {
                hPagerState.scrollToPage(target)
            }
        }
    }

    // Notify ViewModel when user manually swipes sideways to a different style (reads live state, never stale!)
    LaunchedEffect(hPagerState, carouselState.sessionId) {
        snapshotFlow { hPagerState.settledPage }
            .collect { settled ->
                val liveCarousel = SampleStylesCarouselManager.state.value
                if (settled != liveCarousel.activeChannelIndex && settled in liveCarousel.channels.indices) {
                    hasSwipedOnce = true
                    vm.switchSamplesStylePage(settled)
                }
            }
    }

    val activeChannel = channels.getOrNull(hPagerState.currentPage) ?: channels.first()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        HorizontalPager(
            state = hPagerState,
            key = { idx -> "${carouselState.sessionId}_${channels[idx].id}" },
            modifier = Modifier.fillMaxSize()
        ) { stylePageIdx ->
            val channel = channels[stylePageIdx]
            val isActiveStylePage = hPagerState.settledPage == stylePageIdx
            val tracks = channel.tracks

            if (channel.isLoading && tracks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(channel.accentHex).copy(alpha = 0.45f), Color.Black)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        SpotifyMelodyDots(isPlaying = true, tint = SpotifyGreen, dotSize = 12.dp)
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = str.t("טוען דגימות עבור ${channel.tagLabel}...", "Loading samples for ${channel.tagLabel}..."),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        if (channels.size > 1) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = str.t("ניתן להחליק הצידה לסגנון אחר", "Swipe sideways for another style"),
                                color = SpotifySubtle,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            } else if (tracks.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(28.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Rounded.MusicOff, null, tint = SpotifySubtle, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        str.t("לא נמצאו דגימות עבור ${channel.tagLabel}", "No samples found for ${channel.tagLabel}"),
                        color = SpotifyWhite,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    if (channels.size > 1) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            str.t("החליקו הצידה לעבור לסגנון אחר", "Swipe sideways to switch style"),
                            color = SpotifySubtle,
                            fontSize = 12.5.sp
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { vm.switchSamplesStylePage(stylePageIdx) },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, SpotifyGreen)
                        ) {
                            Text(str.t("נסה שוב", "Retry"), color = SpotifyGreen, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { vm.closeSamplesFeed() },
                            colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                            shape = RoundedCornerShape(50)
                        ) { Text(str.back, fontWeight = FontWeight.Bold) }
                    }
                }
            } else {
                val initTrackIdx = channel.lastTrackIndex.coerceIn(0, tracks.lastIndex)
                val pagerState = rememberPagerState(
                    initialPage = initTrackIdx,
                    pageCount = { tracks.size }
                )
                val latestTracks by rememberUpdatedState(tracks)
                val latestPlayingTrackId by rememberUpdatedState(state.currentTrack?.id)

                // Play ONLY when settled in Smart Data-Saving mode, or immediately on currentPage in Legacy Network mode
                LaunchedEffect(isActiveStylePage, pagerState, tracks.isNotEmpty(), useLegacyNet) {
                    if (!isActiveStylePage || tracks.isEmpty()) return@LaunchedEffect
                    snapshotFlow { if (useLegacyNet) pagerState.currentPage else pagerState.settledPage }
                        .collect { pageIdx ->
                            if (pageIdx > 0) hasSwipedOnce = true
                            SampleStylesCarouselManager.saveChannelTrackIndex(channel.id, pageIdx)
                            latestTracks.getOrNull(pageIdx)?.let { trk ->
                                if (latestPlayingTrackId != trk.id) {
                                    vm.playSampleTrack(trk)
                                }
                            }
                        }
                }

                VerticalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    val sampleTrack = tracks[page]
                    val isCurrentPage = isActiveStylePage && pagerState.currentPage == page
                    val isTrackActive = isCurrentPage && state.currentTrack?.id == sampleTrack.id
                    val isLiked = state.likedTracks.any { it.id == sampleTrack.id }
                    val isFollowed = state.followedArtists.contains(sampleTrack.artist)
                    val isCurrentlyPlayingSample = isTrackActive && state.isPlaying

                    // On weak network: skip heavy artwork while audio is still buffering so audio starts first
                    val skipNonEssentialArt = isWeakOrSaver && isTrackActive && !isCurrentlyPlayingSample

                    val attachExoVideo = allowSampleVideo &&
                        isTrackActive &&
                        state.isVideoMode &&
                        state.isSampleVideoReady &&
                        !state.isUsingWebEngine

                    val attachWebVideo = allowSampleVideo &&
                        isTrackActive &&
                        state.isVideoMode &&
                        state.isUsingWebEngine

                    val videoFramesLive = (attachExoVideo && state.sampleFirstFrameRendered) ||
                        (attachWebVideo && state.isPlaying && !state.isBusyLoading)

                    val exoAlpha by animateFloatAsState(
                        targetValue = if (attachExoVideo && state.sampleFirstFrameRendered) 1f else 0f,
                        animationSpec = tween(durationMillis = 260),
                        label = "sample_exo_alpha"
                    )
                    val coverCardAlpha by animateFloatAsState(
                        targetValue = if (videoFramesLive) 0f else 1f,
                        animationSpec = tween(durationMillis = 260),
                        label = "sample_cover_alpha"
                    )

                    val tags = remember(sampleTrack.id, channel.tagLabel, isEn) {
                        SampleHashtagStyleResolver.buildRichHashtagsForTrack(sampleTrack, channel.tagLabel, isEn)
                    }

                    val isPreviewCdn = isTrackActive && SampleSpeedBoostEngine.isPreviewCdnStream(state.resolvedStreams)
                    val trackPeak = remember(sampleTrack.id, activePeak) {
                        activePeak?.takeIf { it.trackId == sampleTrack.id }
                            ?: SongPeakMomentEngine.getCachedPeak(sampleTrack.id)
                    }
                    val hookStartMs = remember(sampleTrack.id, sampleTrack.durationMs, isPreviewCdn, trackPeak) {
                        when {
                            trackPeak != null -> trackPeak.startMs
                            isPreviewCdn -> 0L
                            else -> SongPeakMomentEngine.computeSmartChorusFallback(sampleTrack).startMs
                        }
                    }
                    val sampleSpanMs = if (isPreviewCdn) 29_500f else 22_000f
                    val sampleProgress = if (isTrackActive) {
                        ((state.positionMs - hookStartMs).coerceAtLeast(0L).toFloat() / sampleSpanMs).coerceIn(0f, 1f)
                    } else 0f

                    val pageAccentColor = if (isTrackActive) Color(state.dynamicAccentColor) else Color(channel.accentHex)

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black)
                    ) {
                        // Layer 1: Lightweight backdrop (skipped on cellular in Smart Data-Saving mode; always shown in Legacy mode)
                        if (!isWeakOrSaver && !skipNonEssentialArt && (useLegacyNet || vm.repo.isOnWifi())) {
                            ArtworkImage(
                                url = sampleTrack.artworkUrl,
                                contentDescription = sampleTrack.title,
                                modifier = Modifier.fillMaxSize().alpha(0.42f),
                                trackId = sampleTrack.id,
                                targetSizePx = if (useLegacyNet) 220 else 180
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0f to pageAccentColor.copy(alpha = if (isWeakOrSaver) 0.85f else 0.58f),
                                        0.45f to Color.Black.copy(alpha = 0.56f),
                                        1f to Color.Black.copy(alpha = 0.94f)
                                    )
                                )
                        )

                        // Layer 2A: Native ExoPlayer Short Music Video Clip (Wi-Fi fast mode only)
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

                        // Layer 2B: Zero-UI CleanYouTubeWebVideoSurface (Wi-Fi fast mode only)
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

                        // Layer 3: Top & Bottom Readability Gradients
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.Black.copy(alpha = 0.68f),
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
                                    if (isTrackActive) vm.togglePlayPause()
                                    else vm.playSampleTrack(sampleTrack)
                                }
                        )

                        // Layer 5: Foreground UI Content
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 20.dp)
                                .padding(top = 74.dp, bottom = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Top Pills: Fast Audio / Peak Moment indicator + Sample Index
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val activeCodec = if (isTrackActive) state.resolvedStreams?.codecLabel.orEmpty() else ""
                                Box(
                                    modifier = Modifier
                                        .then(
                                            if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 50.dp, tintColor = Color(0xFF0A1224), tintStrength = 0.56f)
                                            else Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.62f))
                                        )
                                        .clickable { showSampleSettingsSheet = true }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    val hasVerifiedPeak = trackPeak != null &&
                                        trackPeak.source != PeakMomentSource.SMART_CHORUS &&
                                        sampleCfg.preferSongPeakMoments
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = when {
                                                allowSampleVideo && videoFramesLive -> Icons.Rounded.Videocam
                                                hasVerifiedPeak -> Icons.Rounded.LocalFireDepartment
                                                else -> Icons.Rounded.Bolt
                                            },
                                            contentDescription = null,
                                            tint = if (hasVerifiedPeak) Color(0xFFFFB74D) else SpotifyGreen,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = when {
                                                allowSampleVideo && videoFramesLive -> str.t("וידאו Wi-Fi", "Wi-Fi Video")
                                                activeCodec.contains("0ms", true) -> str.t("רגע שיא • מטמון 0ms", "Peak Sample • 0ms Cache")
                                                activeCodec.contains("Apple", true) -> str.t("רגע שיא • Apple CDN", "Peak Sample • Apple CDN")
                                                activeCodec.contains("Deezer", true) -> str.t("רגע שיא • Deezer CDN", "Peak Sample • Deezer CDN")
                                                activeCodec.contains("Shazam", true) -> str.t("רגע שיא • Shazam CDN", "Peak Sample • Shazam CDN")
                                                hasVerifiedPeak && trackPeak != null -> "${trackPeak.source.shortLabel(isEn)} • ${trackPeak.formattedStartTime()}"
                                                sampleCfg.preferSongPeakMoments && trackPeak != null -> "${trackPeak.source.shortLabel(isEn)} • ${trackPeak.formattedStartTime()}"
                                                activeCodec.isNotBlank() -> activeCodec
                                                isWeakOrSaver -> str.t("טעינה מהירה", "Fast Audio")
                                                else -> str.t("אודיו מיידי • ${sampleCfg.preloadAheadCount}x", "Instant • ${sampleCfg.preloadAheadCount}x")
                                            },
                                            color = SpotifyWhite.copy(alpha = 0.94f),
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Icon(Icons.Rounded.Tune, null, tint = SpotifyGreen.copy(alpha = 0.85f), modifier = Modifier.size(12.dp))
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .then(
                                            if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 50.dp, tintColor = Color(0xFF0A1224), tintStrength = 0.52f)
                                            else Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.56f))
                                        )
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

                            // Center Cover Card (skips downloading art while weak network buffers audio)
                            if (coverCardAlpha > 0.02f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.72f)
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
                                    if (skipNonEssentialArt) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(18.dp)) {
                                            Icon(Icons.Rounded.GraphicEq, null, tint = SpotifyGreen, modifier = Modifier.size(54.dp))
                                            Spacer(Modifier.height(10.dp))
                                            Text(
                                                sampleTrack.title,
                                                color = SpotifyWhite,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 16.sp,
                                                maxLines = 2,
                                                textAlign = TextAlign.Center,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                str.t("מתעדף אודיו מהיר...", "Prioritizing fast audio..."),
                                                color = SpotifySubtle,
                                                fontSize = 11.5.sp
                                            )
                                        }
                                    } else {
                                        ArtworkImage(
                                            sampleTrack.artworkUrl,
                                            sampleTrack.title,
                                            Modifier.fillMaxSize(),
                                            trackId = sampleTrack.id,
                                            targetSizePx = when {
                                                isWeakOrSaver -> 160
                                                !useLegacyNet && !vm.repo.isOnWifi() -> 220
                                                else -> 320
                                            }
                                        )
                                    }
                                    if (state.isBusyLoading && isTrackActive) {
                                        Box(
                                            modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)),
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

                            // Dual Swipe Hint (Up for more tracks, Sideways for another style)
                            AnimatedVisibility(
                                visible = !hasSwipedOnce && isActiveStylePage && page == 0 && (tracks.size > 1 || channels.size > 1),
                                enter = fadeIn(),
                                exit = fadeOut()
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 14.dp)) {
                                    Icon(Icons.Rounded.KeyboardArrowUp, null, tint = SpotifyWhite.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
                                    Text(
                                        text = if (channels.size > 1) {
                                            str.t("החליקו למעלה לעוד שירים • הצידה לסגנון אחר", "Swipe up for more • sideways for another style")
                                        } else {
                                            str.t("החליקו למעלה כדי לראות אפשרויות נוספות", "Swipe up to see more samples")
                                        },
                                        color = SpotifyWhite,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.5.sp,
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
                                    if (!skipNonEssentialArt) {
                                        ArtworkImage(sampleTrack.artworkUrl, sampleTrack.artist, Modifier.size(42.dp).clip(CircleShape), trackId = sampleTrack.id, targetSizePx = 120)
                                    } else {
                                        Box(Modifier.size(42.dp).clip(CircleShape).background(SpotifyCard), contentAlignment = Alignment.Center) {
                                            Text(sampleTrack.artist.firstOrNull()?.uppercase() ?: "♪", color = SpotifyGreen, fontWeight = FontWeight.Black)
                                        }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(sampleTrack.artist, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            str.t("דגימת שיר • ${channel.subtitle.ifBlank { channel.tagLabel }}", "Sample • ${channel.subtitle.ifBlank { channel.tagLabel }}"),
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

                            // Clickable Hashtags Row (Tap ANY hashtag to open/switch to samples in that style!)
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(tags, key = { "${sampleTrack.id}_$it" }) { tag ->
                                    val isLtrChip = tag.none { c -> c in '\u0590'..'\u05FF' }
                                    Box(
                                        modifier = Modifier
                                            .then(
                                                if (lg.isActive) Modifier.liquidGlassPill(selected = false)
                                                else Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.11f))
                                            )
                                            .clickable {
                                                hasSwipedOnce = true
                                                vm.openSamplesFeedForHashtag(tag)
                                            }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        CompositionLocalProvider(
                                            LocalLayoutDirection provides if (isLtrChip) LayoutDirection.Ltr else LocalLayoutDirection.current
                                        ) {
                                            Text(
                                                text = "#$tag",
                                                color = SpotifyWhite.copy(alpha = 0.92f),
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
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
                                    .then(
                                        if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 18.dp, tintColor = Color(0xFF0A1428), tintStrength = 0.56f)
                                        else Modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.62f))
                                    )
                                    .clickable { vm.playFullTrackFromSample(sampleTrack, tracks) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (!skipNonEssentialArt) {
                                    ArtworkImage(sampleTrack.artworkUrl, sampleTrack.title, Modifier.size(46.dp), trackId = sampleTrack.id, targetSizePx = 120)
                                } else {
                                    Box(Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)).background(SpotifyCard), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.MusicNote, null, tint = SpotifyGreen)
                                    }
                                }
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
        }

        // Fixed Transparent Top Bar: Back Arrow + Spotify-Style Horizontal Dots + Active #Style Title + Controls
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (lg.isActive) {
                LiquidGlassCircleButton(
                    icon = if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                    contentDescription = str.back,
                    onClick = { vm.closeSamplesFeed() },
                    size = 38.dp
                )
            } else {
                IconButton(onClick = { vm.closeSamplesFeed() }) {
                    Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, str.back, tint = SpotifyWhite)
                }
            }

            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (channels.size > 1) {
                    SpotifySamplesStyleDots(
                        totalCount = channels.size,
                        currentIndex = hPagerState.currentPage
                    )
                    Spacer(Modifier.height(5.dp))
                }
                val activeTitle = activeChannel.tagLabel
                val isLtrTag = remember(activeTitle) {
                    activeTitle.startsWith("#") && activeTitle.none { it in '\u0590'..'\u05FF' }
                }
                CompositionLocalProvider(
                    LocalLayoutDirection provides if (isLtrTag) LayoutDirection.Ltr else LocalLayoutDirection.current
                ) {
                    Text(
                        text = activeTitle,
                        color = SpotifyWhite.copy(alpha = 0.96f),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (allowSampleVideo && state.isVideoMode) {
                    IconButton(onClick = { fillScreenVideo = !fillScreenVideo }) {
                        Icon(
                            imageVector = if (fillScreenVideo) Icons.Rounded.FitScreen else Icons.Rounded.Fullscreen,
                            contentDescription = "Aspect",
                            tint = SpotifyWhite.copy(alpha = 0.88f)
                        )
                    }
                }
                IconButton(onClick = { showSampleSettingsSheet = true }) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = str.t("ספקי דגימות", "Sample Providers"),
                        tint = SpotifyGreen
                    )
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

        if (showSampleSettingsSheet) {
            ModalBottomSheet(
                onDismissRequest = { showSampleSettingsSheet = false },
                containerColor = lgSheetBg(),
                contentColor = SpotifyWhite
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 28.dp)
                ) {
                    SampleProvidersSettingsCard(state = state, vm = vm)
                }
            }
        }
    }
}

/**
 * Spotify-style top horizontal style indicator dots (`• ━━ • • •`),
 * showing a smooth sliding window of up to 7 dots with an elongated white pill for the active style.
 */
@Composable
private fun SpotifySamplesStyleDots(
    totalCount: Int,
    currentIndex: Int
) {
    if (totalCount <= 1) return
    val maxVisible = 7
    val startIdx = if (totalCount <= maxVisible) {
        0
    } else {
        (currentIndex - maxVisible / 2).coerceIn(0, totalCount - maxVisible)
    }
    val endIdx = (startIdx + maxVisible - 1).coerceAtMost(totalCount - 1)

    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in startIdx..endIdx) {
            val isSelected = i == currentIndex
            val dist = kotlin.math.abs(i - currentIndex)
            val width by animateDpAsState(
                targetValue = when {
                    isSelected -> 18.dp
                    dist >= 3 -> 4.dp
                    else -> 5.dp
                },
                animationSpec = tween(durationMillis = 200),
                label = "style_dot_w_$i"
            )
            val alpha = when {
                isSelected -> 0.96f
                dist == 1 -> 0.48f
                dist == 2 -> 0.30f
                else -> 0.18f
            }
            Box(
                modifier = Modifier
                    .height(4.5.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(SpotifyWhite.copy(alpha = alpha))
            )
        }
    }
}

private fun buildSampleHashtags(track: Track, isEn: Boolean): List<String> =
    SampleHashtagStyleResolver.buildRichHashtagsForTrack(track, "", isEn)
