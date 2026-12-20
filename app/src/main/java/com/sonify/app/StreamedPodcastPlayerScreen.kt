package com.sonify.app

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.net.URL

object StreamedPodcastPlayerController {
    private val _isOpen = MutableStateFlow(false)
    val isOpen: StateFlow<Boolean> = _isOpen.asStateFlow()

    private val _activeHostTag = MutableStateFlow<String?>(null)

    fun open() { _isOpen.value = true }
    fun close() { _isOpen.value = false }

    internal fun claimHost(tag: String): Boolean {
        val cur = _activeHostTag.value
        if (cur == null || cur == tag) {
            _activeHostTag.value = tag
            return true
        }
        return false
    }

    internal fun releaseHost(tag: String) {
        if (_activeHostTag.value == tag) _activeHostTag.value = null
    }
}

private object PodcastArtworkMemoryCache {
    val cache = LruCache<String, ImageBitmap>(24)
}

@Composable
private fun PodcastSquareCover(
    url: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val bmp by produceState<ImageBitmap?>(initialValue = PodcastArtworkMemoryCache.cache.get(url), key1 = url) {
        if (url.isBlank() || value != null) return@produceState
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val conn = URL(url).openConnection().apply {
                    connectTimeout = 6_000
                    readTimeout = 8_000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
                }
                conn.getInputStream().use { inp -> BitmapFactory.decodeStream(inp)?.asImageBitmap() }
            }.getOrNull()
        }
        if (loaded != null) {
            PodcastArtworkMemoryCache.cache.put(url, loaded)
            value = loaded
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    listOf(accentColor.copy(alpha = 0.35f), Color(0xFF1A1E24))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp!!,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Podcasts,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.72f),
                modifier = Modifier.size(64.dp)
            )
        }
    }
}

@Composable
fun StreamedPodcastPlayerHost(
    vm: AppViewModel,
    state: UiState,
    hostTag: String = "main"
) {
    val isOpen by StreamedPodcastPlayerController.isOpen.collectAsState()
    val track = state.currentTrack
    val shouldShow = isOpen && track != null && SonifyEducationalHub.isDirectEducationalTrack(track)

    DisposableEffect(hostTag, shouldShow) {
        if (shouldShow) StreamedPodcastPlayerController.claimHost(hostTag)
        onDispose { StreamedPodcastPlayerController.releaseHost(hostTag) }
    }

    if (shouldShow && StreamedPodcastPlayerController.claimHost(hostTag) && track != null) {
        Dialog(
            onDismissRequest = { StreamedPodcastPlayerController.close() },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            StreamedPodcastPlayerScreen(
                vm = vm,
                state = state,
                track = track,
                onDismiss = { StreamedPodcastPlayerController.close() }
            )
        }
    }
}

@Composable
fun StreamedPodcastPlayerScreen(
    vm: AppViewModel,
    state: UiState,
    track: Track,
    onDismiss: () -> Unit
) {
    val isEn = state.strings.isEn
    val adaptiveAudio by vm.audioEngine.adaptiveAudioState.collectAsState()
    LaunchedEffect(Unit) { vm.audioEngine.refreshAdaptiveAudioOutput() }
    val outputVisual = remember(adaptiveAudio.detectedType, adaptiveAudio.deviceName, isEn) {
        resolveOutputDeviceVisual(
            typeName = adaptiveAudio.detectedType.name,
            deviceName = adaptiveAudio.deviceName,
            isEn = isEn
        )
    }
    val accent = Color(state.dynamicAccentColor).takeIf { state.dynamicAccentColor != 0L } ?: Color(0xFF3E7B8C)
    val details = remember(track.id) { SonifyEducationalHub.getEpisodeDetails(track) }
    var selectedTab by remember(track.id) { mutableIntStateOf(0) } // 0=Notes & Chapters, 1=Up Next, 2=Transcript
    var sliderDragFraction by remember(track.id) { mutableStateOf<Float?>(null) }

    val transcriptLines by produceState<List<Pair<Long, String>>>(initialValue = emptyList(), key1 = track.id) {
        value = SonifyEducationalHub.fetchRssTranscriptLines(track)
    }

    val totalDurationMs = state.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)
    val livePosMs = state.positionMs.coerceIn(0L, totalDurationMs)
    val shownPosMs = sliderDragFraction?.let { (it * totalDurationMs).toLong() } ?: livePosMs
    val remainingMs = (totalDurationMs - shownPosMs).coerceAtLeast(0L)
    val isLiked = state.likedTracks.any { it.id == track.id }
    val isDownloaded = track.id in state.offlineTrackIds
    val isDownloading = track.id in state.downloadingIds
    val dlPct = state.downloadProgress[track.id] ?: 0
    val isBufferingNow = state.isResolvingStream || state.isPlayerBuffering
    val codecBadge = state.resolvedStreams?.codecLabel?.takeIf { it.isNotBlank() } ?: details.sourceBadge

    val speeds = remember { listOf(0.8f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f) }
    val curSpeed = state.settings.playbackSpeed
    val upcomingEpisodes: List<Track> = remember(state.queue, track.id) {
        val idx = state.queue.indexOfFirst { it.id == track.id }
        if (idx >= 0) state.queue.drop(idx + 1).take(12) else state.queue.filterNot { it.id == track.id }.take(12)
    }

    val bgBrush = remember(accent) {
        Brush.verticalGradient(
            colors = listOf(
                accent.copy(alpha = 0.42f),
                Color(0xFF101318),
                Color(0xFF0A0C10)
            )
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF0A0C10)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Top Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    Column(
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (isEn) "STREAMED PODCAST" else "פודקאסט בהזרמה ישירה",
                            color = Color.White.copy(alpha = 0.68f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.8.sp
                        )
                        Text(
                            text = details.showTitle.ifBlank { track.artist },
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { vm.openTrackOptions(track) }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = null, tint = Color.White)
                    }
                }
            }

            // 2. Crisp 1:1 Square Podcast Cover (Never cropped!) + Source Pill
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PodcastSquareCover(
                        url = track.artworkUrl,
                        accentColor = accent,
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .aspectRatio(1f)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = Color.White.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = Color(0xFF4ADE80), modifier = Modifier.size(15.dp))
                                Text(codecBadge, color = Color.White.copy(alpha = 0.92f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                        Surface(
                            color = Color.White.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                SonifyEducationalHub.clearCachedStreamForTrack(track.id)
                                vm.forceReloadCurrentStreamAtPosition(silent = false)
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                                Text(
                                    if (isEn) "Reload stream" else "טען זרם מחדש",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            // 3. Episode Title, Meta & Action Icons
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val metaLine = buildList {
                            if (details.author.isNotBlank() && details.author != track.artist) add(details.author)
                            if (details.seasonNumber.isNotBlank() && details.episodeNumber.isNotBlank()) {
                                add("S${details.seasonNumber} • E${details.episodeNumber}")
                            } else if (details.episodeNumber.isNotBlank()) {
                                add(if (isEn) "Ep. ${details.episodeNumber}" else "פרק ${details.episodeNumber}")
                            }
                            if (details.publishDate.isNotBlank()) add(details.publishDate)
                        }.joinToString(" • ")
                        if (metaLine.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(metaLine, color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconButton(onClick = { vm.toggleLike(track) }) {
                        Icon(
                            imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                            tint = if (isLiked) Color(0xFF1DB954) else Color.White
                        )
                    }
                    IconButton(onClick = { if (!isDownloaded && !isDownloading) vm.downloadOffline(track) }) {
                        when {
                            isDownloaded -> Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color(0xFF1DB954))
                            isDownloading -> Box(contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    progress = { (dlPct / 100f).coerceIn(0.05f, 1f) },
                                    color = Color(0xFF1DB954),
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            else -> Icon(Icons.Rounded.Download, contentDescription = null, tint = Color.White)
                        }
                    }
                }
            }

            // 4. Scrub Bar + Elapsed / Remaining Timestamps
            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Slider(
                        value = sliderDragFraction ?: (livePosMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f),
                        onValueChange = { sliderDragFraction = it },
                        onValueChangeFinished = {
                            val target = ((sliderDragFraction ?: 0f) * totalDurationMs).toLong()
                            sliderDragFraction = null
                            vm.seekTo(target)
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(formatPodcastClock(shownPosMs), color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp)
                        Text("-${formatPodcastClock(remainingMs)}", color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp)
                    }
                }
            }

            // 5. Podcast Transport Bar: Speed | -15s | Play/Pause | +30s | Output Device
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        color = Color.White.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable {
                            val curIdx = speeds.indexOfFirst { kotlin.math.abs(it - curSpeed) < 0.06f }
                            val nextSpd = speeds[(curIdx + 1) % speeds.size]
                            vm.updateSettings(state.settings.copy(playbackSpeed = nextSpd))
                        }
                    ) {
                        Text(
                            text = "${if (curSpeed % 1f == 0f) curSpeed.toInt() else curSpeed}x",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }

                    IconButton(
                        onClick = { vm.seekTo((livePosMs - 15_000L).coerceAtLeast(0L)) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.Replay10, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                            Text("-15", color = Color.White.copy(alpha = 0.7f), fontSize = 9.sp)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(70.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable { vm.togglePlayPause() },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isBufferingNow) {
                            CircularProgressIndicator(
                                color = Color(0xFF0A0C10),
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(30.dp)
                            )
                        } else {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color(0xFF0A0C10),
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = { vm.seekTo((livePosMs + 30_000L).coerceAtMost(totalDurationMs)) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.Forward30, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                            Text("+30", color = Color.White.copy(alpha = 0.7f), fontSize = 9.sp)
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .widthIn(min = 48.dp, max = 66.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { vm.setShowDevicesSheet(true) }
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = outputVisual.icon,
                            contentDescription = outputVisual.shortLabel,
                            tint = if (outputVisual.isExternal) Color(0xFF4ADE80) else Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = outputVisual.shortLabel,
                            color = if (outputVisual.isExternal) Color(0xFF4ADE80) else Color.White.copy(alpha = 0.7f),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 6. Quick Actions Bar (Prev/Next Episode + Mark Played)
            item {
                Surface(
                    color = Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { vm.skipPrevious() }) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isEn) "Prev" else "הקודם", color = Color.White, fontSize = 12.sp)
                        }
                        TextButton(onClick = { vm.toggleEpisodePlayed(track) }) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color(0xFF4ADE80), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isEn) "Mark Played" else "סמן כנשמע", color = Color.White, fontSize = 12.sp)
                        }
                        TextButton(onClick = { vm.skipNext() }) {
                            Text(if (isEn) "Next" else "הבא", color = Color.White, fontSize = 12.sp)
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Rounded.SkipNext, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }

            // 7. Dedicated Podcast Section Tabs
            item {
                val tabs = listOf(
                    if (isEn) "Notes & Chapters" else "תיאור ופרקים",
                    if (isEn) "Up Next (${upcomingEpisodes.size})" else "הבאים (${upcomingEpisodes.size})",
                    if (isEn) "Transcript" else "תמלול"
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    tabs.forEachIndexed { idx, title ->
                        val active = selectedTab == idx
                        Surface(
                            color = if (active) Color.White else Color.White.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).clickable { selectedTab = idx }
                        ) {
                            Box(modifier = Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = title,
                                    color = if (active) Color(0xFF0A0C10) else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // 8. Tab Content
            when (selectedTab) {
                0 -> {
                    if (details.chapters.isNotEmpty()) {
                        item {
                            Text(
                                text = if (isEn) "Jump to Chapter" else "קפיצה לנקודות בפרק",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        items(details.chapters) { ch ->
                            Surface(
                                color = Color.White.copy(alpha = 0.08f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { vm.seekTo(ch.timeMs) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = formatPodcastClock(ch.timeMs),
                                        color = Color(0xFF4ADE80),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = ch.label,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                    item {
                        Surface(
                            color = Color.White.copy(alpha = 0.07f),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = if (isEn) "About this Episode" else "על הפרק",
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = details.description.ifBlank {
                                        if (isEn) "Direct educational audio stream from ${details.showTitle}."
                                        else "הזרמת אודיו ישירה מתוך ${details.showTitle}."
                                    },
                                    color = Color.White.copy(alpha = 0.84f),
                                    fontSize = 13.5.sp,
                                    lineHeight = 20.sp
                                )
                            }
                        }
                    }
                }

                1 -> {
                    if (upcomingEpisodes.isEmpty()) {
                        item {
                            Text(
                                text = if (isEn) "No additional episodes in queue." else "אין פרקים נוספים בתור.",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        items(upcomingEpisodes, key = { it.id }) { ep ->
                            Surface(
                                color = Color.White.copy(alpha = 0.08f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                                    vm.playTrack(ep, state.queue)
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    PodcastSquareCover(url = ep.artworkUrl, accentColor = accent, modifier = Modifier.size(48.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(ep.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        if (ep.durationMs > 0L) {
                                            Text(formatPodcastClock(ep.durationMs), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                                        }
                                    }
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White)
                                }
                            }
                        }
                    }
                }

                2 -> {
                    if (transcriptLines.isEmpty()) {
                        item {
                            Surface(
                                color = Color.White.copy(alpha = 0.08f),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (isEn) "This podcast feed did not include an RSS transcript file for this episode."
                                    else "פיד ה-RSS של פודקאסט זה לא כלל קובץ תמלול לפרק זה.",
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    } else {
                        items(transcriptLines) { (tsMs, line) ->
                            val isActiveLine = kotlin.math.abs(livePosMs - tsMs) < 5_000L
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isActiveLine) accent.copy(alpha = 0.28f) else Color.Transparent)
                                    .clickable { vm.seekTo(tsMs) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(formatPodcastClock(tsMs), color = Color(0xFF4ADE80), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text(line, color = Color.White.copy(alpha = if (isActiveLine) 1f else 0.78f), fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

private fun formatPodcastClock(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hrs > 0L) "%d:%02d:%02d".format(hrs, mins, secs) else "%d:%02d".format(mins, secs)
}

private data class PodcastOutputVisual(
    val icon: ImageVector,
    val shortLabel: String,
    val isExternal: Boolean
)

private fun resolveOutputDeviceVisual(
    typeName: String,
    deviceName: String,
    isEn: Boolean
): PodcastOutputVisual {
    val t = typeName.uppercase()
    val nameTrim = deviceName.trim()
    val n = nameTrim.lowercase()

    val isPhoneSpeaker = t.contains("PHONE_SPEAKER") || t == "SPEAKER" || t == "BUILTIN" || t == "INTERNAL"
    if (isPhoneSpeaker) {
        return PodcastOutputVisual(
            icon = Icons.Rounded.PhoneAndroid,
            shortLabel = if (isEn) "Phone" else "טלפון",
            isExternal = false
        )
    }

    val isCar = t.contains("CAR") || t.contains("AUTO") ||
        listOf("car", "auto", "handsfree", "hands-free", "toyota", "hyundai", "kia", "mazda", "skoda", "seat", "honda", "ford", "bmw", "audi", "mercedes", "volkswagen", "tesla", "byd", "chevrolet", "subaru", "suzuki", "peugeot", "renault", "nissan", "mitsubishi", "רכב")
            .any { n.contains(it) }
    if (isCar) {
        return PodcastOutputVisual(
            icon = Icons.Rounded.DirectionsCar,
            shortLabel = nameTrim.ifBlank { if (isEn) "Car" else "רכב" },
            isExternal = true
        )
    }

    val isTv = t.contains("TV") || t.contains("HDMI") || t.contains("CAST") ||
        listOf("tv", "chromecast", "bravia", "webos", "firetv", "apple tv").any { n.contains(it) }
    if (isTv) {
        return PodcastOutputVisual(
            icon = Icons.Rounded.Tv,
            shortLabel = nameTrim.ifBlank { "TV" },
            isExternal = true
        )
    }

    val isUsb = t.contains("USB") || t.contains("DAC") || n.contains("dac") || n.contains("usb")
    if (isUsb) {
        return PodcastOutputVisual(
            icon = Icons.Rounded.Usb,
            shortLabel = nameTrim.ifBlank { "USB" },
            isExternal = true
        )
    }

    val isExternalSpeaker = t.contains("SPEAKER") || t.contains("BOOMBOX") || t.contains("SOUNDBAR") ||
        listOf("jbl", "flip", "charge", "xtreme", "boombox", "partybox", "marshall", "sonos", "soundlink", "soundcore", "harman", "bose", "speaker", "soundbar", "echo", "homepod", "nest audio", "רמקול")
            .any { n.contains(it) }
    if (isExternalSpeaker) {
        return PodcastOutputVisual(
            icon = Icons.Rounded.Speaker,
            shortLabel = nameTrim.ifBlank { if (isEn) "Speaker" else "רמקול" },
            isExternal = true
        )
    }

    val isWired = t.contains("WIRED") || t.contains("AUX") || t.contains("LINE")
    if (isWired) {
        return PodcastOutputVisual(
            icon = Icons.Rounded.Headphones,
            shortLabel = nameTrim.ifBlank { if (isEn) "Wired" else "חוטי" },
            isExternal = true
        )
    }

    val isBt = t.contains("BLUETOOTH") || t.contains("BT") || t.contains("BLE") || t.contains("A2DP") || t.contains("EARBUD") || t.contains("TWS")
    if (isBt) {
        return PodcastOutputVisual(
            icon = Icons.Rounded.BluetoothAudio,
            shortLabel = nameTrim.ifBlank { "BT" },
            isExternal = true
        )
    }

    return PodcastOutputVisual(
        icon = Icons.Rounded.Headphones,
        shortLabel = nameTrim.ifBlank { if (isEn) "Audio" else "שמע" },
        isExternal = true
    )
}
