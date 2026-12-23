package com.sonify.app

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.util.Locale

/**
 * Persistent store for Loved Podcasts ("פודקאסטים" category in Your Library) & downloaded podcast metadata.
 * Preserves localUri (RSS MP3 URL) + description + publishDate so episodes stream & play cleanly after restart!
 */
object SavedPodcastsStore {
    private const val PREF_NAME = "sonify_saved_podcasts_v1"
    private const val KEY_LOVED = "loved_podcasts_json"
    private const val KEY_DOWNLOADED_META = "downloaded_podcasts_meta_json"
    private const val KEY_UNLOCKED = "podcasts_category_unlocked"

    private val _lovedPodcasts = MutableStateFlow<List<Track>>(emptyList())
    val lovedPodcasts: StateFlow<List<Track>> = _lovedPodcasts.asStateFlow()

    private val _downloadedMeta = MutableStateFlow<List<Track>>(emptyList())
    val downloadedMeta: StateFlow<List<Track>> = _downloadedMeta.asStateFlow()

    private val _categoryUnlocked = MutableStateFlow(false)
    val categoryUnlocked: StateFlow<Boolean> = _categoryUnlocked.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val loved = decodePodcastTracks(prefs.getString(KEY_LOVED, "[]") ?: "[]")
            val dlMeta = decodePodcastTracks(prefs.getString(KEY_DOWNLOADED_META, "[]") ?: "[]")
            val unlocked = loved.isNotEmpty() || dlMeta.isNotEmpty()
            _lovedPodcasts.value = loved
            _downloadedMeta.value = dlMeta
            _categoryUnlocked.value = unlocked
            loaded = true
        }
    }

    fun isLoved(trackId: String): Boolean = _lovedPodcasts.value.any { it.id == trackId }

    fun toggleLovedPodcast(context: Context, track: Track): Boolean {
        ensureLoaded(context)
        val cur = _lovedPodcasts.value
        val exists = cur.any { it.id == track.id }
        val normalized = track.copy(isPodcast = !track.isAudiobook)
        val updated = if (exists) {
            cur.filterNot { it.id == track.id }
        } else {
            (listOf(normalized) + cur.filterNot { it.id == track.id }).take(250)
        }
        val nowLoved = !exists
        _lovedPodcasts.value = updated
        _categoryUnlocked.value = updated.isNotEmpty() || _downloadedMeta.value.isNotEmpty()
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_LOVED, encodePodcastTracks(updated))
            .putBoolean(KEY_UNLOCKED, _categoryUnlocked.value)
            .apply()
        return nowLoved
    }

    fun recordDownloadedMetadata(context: Context, track: Track) {
        ensureLoaded(context)
        val cur = _downloadedMeta.value
        val normalized = track.copy(isPodcast = !track.isAudiobook)
        val updated = (listOf(normalized) + cur.filterNot { it.id == track.id }).take(250)
        _downloadedMeta.value = updated
        _categoryUnlocked.value = true
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_DOWNLOADED_META, encodePodcastTracks(updated))
            .putBoolean(KEY_UNLOCKED, true)
            .apply()
    }

    fun removeDownloadedMetadata(context: Context, trackId: String) {
        ensureLoaded(context)
        val cur = _downloadedMeta.value
        if (cur.none { it.id == trackId }) return
        val updated = cur.filterNot { it.id == trackId }
        _downloadedMeta.value = updated
        _categoryUnlocked.value = _lovedPodcasts.value.isNotEmpty() || updated.isNotEmpty()
        context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DOWNLOADED_META, encodePodcastTracks(updated))
            .putBoolean(KEY_UNLOCKED, _categoryUnlocked.value)
            .apply()
    }

    private fun encodePodcastTracks(tracks: List<Track>): String {
        val arr = JSONArray()
        tracks.forEach { t ->
            val details = SonifyEducationalHub.getEpisodeDetails(t)
            val o = JSONObject().apply {
                put("id", t.id)
                put("title", t.title)
                put("artist", t.artist)
                put("album", t.album)
                put("artworkUrl", t.artworkUrl)
                put("durationMs", t.durationMs)
                put("localUri", t.localUri ?: details.directAudioUrl)
                put("isPodcast", t.isPodcast)
                put("isAudiobook", t.isAudiobook)
                put("description", details.description.take(2500))
                put("publishDate", details.publishDate)
                put("sourceBadge", details.sourceBadge)
            }
            arr.put(o)
        }
        return arr.toString()
    }

    private fun decodePodcastTracks(raw: String): List<Track> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val title = o.optString("title").trim()
                if (id.isBlank() || title.isBlank()) continue
                val localUri = o.optString("localUri").takeIf { it.isNotBlank() }
                val isBook = o.optBoolean("isAudiobook", false)
                val isPod = o.optBoolean("isPodcast", !isBook)
                val trk = Track(
                    id = id,
                    title = title,
                    artist = o.optString("artist", "Podcast"),
                    album = o.optString("album", ""),
                    artworkUrl = o.optString("artworkUrl", ""),
                    durationMs = o.optLong("durationMs", 0L),
                    source = StreamSource.YOUTUBE,
                    localUri = localUri,
                    isPodcast = isPod,
                    isAudiobook = isBook
                )
                SonifyEducationalHub.registerDirectStreamIfMissing(
                    track = trk,
                    description = o.optString("description", ""),
                    publishDate = o.optString("publishDate", ""),
                    sourceBadge = o.optString("sourceBadge", "")
                )
                add(trk)
            }
        }
    }.getOrDefault(emptyList())
}

object LovedPodcastsLibraryController {
    private val _isOpen = MutableStateFlow(false)
    val isOpen: StateFlow<Boolean> = _isOpen.asStateFlow()

    fun open() { _isOpen.value = true }
    fun close() { _isOpen.value = false }
}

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
    val cache = LruCache<String, ImageBitmap>(32)
}

@Composable
private fun PodcastSquareCover(
    url: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    trackId: String = "",
    cornerRadiusDp: Int = 22
) {
    val context = LocalContext.current
    val bmp by produceState<ImageBitmap?>(initialValue = PodcastArtworkMemoryCache.cache.get(url), key1 = url, key2 = trackId) {
        if (value != null) return@produceState
        val loaded = withContext(Dispatchers.IO) {
            // Try offline saved artwork first so covers appear crisply even in Airplane Mode!
            val localFile: File? = if (trackId.isNotBlank()) OfflineArtworkStore.getLocalArtworkFile(context, trackId) else null
            val fromDisk = localFile?.takeIf { it.exists() && it.length() > 256L }?.let { f ->
                runCatching { BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() }.getOrNull()
            }
            if (fromDisk != null) return@withContext fromDisk
            if (url.isBlank()) return@withContext null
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
            if (url.isNotBlank()) PodcastArtworkMemoryCache.cache.put(url, loaded)
            value = loaded
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadiusDp.dp))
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
                modifier = Modifier.fillMaxSize(0.46f)
            )
        }
    }
}

@Composable
fun LovedPodcastsLibraryHost(
    vm: AppViewModel,
    state: UiState
) {
    val isOpen by LovedPodcastsLibraryController.isOpen.collectAsState()
    if (isOpen) {
        Dialog(
            onDismissRequest = { LovedPodcastsLibraryController.close() },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            LovedPodcastsLibraryScreen(
                vm = vm,
                state = state,
                onDismiss = { LovedPodcastsLibraryController.close() }
            )
        }
    }
}

@Composable
fun LovedPodcastsLibraryScreen(
    vm: AppViewModel,
    state: UiState,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isEn = state.strings.isEn
    LaunchedEffect(Unit) {
        SavedPodcastsStore.ensureLoaded(context)
        PlayedEpisodesStore.ensureLoaded(context)
    }
    val savedLoved by SavedPodcastsStore.lovedPodcasts.collectAsState()
    val savedDownloadedMeta by SavedPodcastsStore.downloadedMeta.collectAsState()
    val playedIds by PlayedEpisodesStore.playedIds.collectAsState()
    val dlMap by DirectPodcastDownloadManager.progressMap.collectAsState()

    var filterMode by remember { mutableIntStateOf(0) } // 0 = All Loved, 1 = Downloaded, 2 = Unplayed
    var searchQuery by remember { mutableStateOf("") }
    var deleteConfirmTrack by remember { mutableStateOf<Track?>(null) }

    val mergedLoved = remember(savedLoved, state.likedTracks) {
        val fromLiked = state.likedTracks.filter { it.isPodcast || it.isAudiobook }
        (savedLoved + fromLiked).distinctBy { it.id }
    }

    val allDownloadedPodcasts = remember(mergedLoved, savedDownloadedMeta, state.recentTracks, state.offlineTrackIds) {
        val candidates = (mergedLoved + savedDownloadedMeta + state.recentTracks.filter { it.isPodcast || it.isAudiobook })
            .distinctBy { it.id }
        candidates.filter { ep ->
            ep.id in state.offlineTrackIds || vm.repo.getOfflineFile(ep.id).let { it.exists() && it.length() > 8_192L }
        }
    }

    val unplayedCount = remember(mergedLoved, playedIds) {
        mergedLoved.count { it.id !in playedIds }
    }

    val displayedEpisodes = remember(filterMode, mergedLoved, allDownloadedPodcasts, playedIds, searchQuery) {
        val base = when (filterMode) {
            1 -> allDownloadedPodcasts
            2 -> mergedLoved.filter { it.id !in playedIds }
            else -> mergedLoved
        }
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        if (q.isBlank()) base
        else base.filter { it.title.lowercase(Locale.ROOT).contains(q) || it.artist.lowercase(Locale.ROOT).contains(q) }
    }

    val bgBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF42210B),
                Color(0xFF141114),
                Color(0xFF0A0C10)
            )
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0A0C10)) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top bar
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = Color.White
                        )
                    }
                    Text(
                        text = if (isEn) "Podcasts" else "פודקאסטים",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Spacer(Modifier.size(48.dp))
                }
            }

            // Hero Header Card
            item {
                Surface(
                    color = Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    Brush.linearGradient(listOf(Color(0xFFF59E0B), Color(0xFFC2410C)))
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Podcasts, contentDescription = null, tint = Color.White, modifier = Modifier.size(34.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isEn) "Your Loved Podcasts" else "הפודקאסטים האהובים שלך",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (isEn) {
                                    "${mergedLoved.size} loved • ${allDownloadedPodcasts.size} downloaded"
                                } else {
                                    "${mergedLoved.size} פרקים אהובים • ${allDownloadedPodcasts.size} הורדו לאופליין"
                                },
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 12.5.sp
                            )
                        }
                        if (displayedEpisodes.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .omniBeatGlassSafeBackground(Color(0xFF1DB954))
                                    .clickable {
                                        val first = displayedEpisodes.first()
                                        vm.playTrack(first, displayedEpisodes)
                                        if (SonifyEducationalHub.isDirectEducationalTrack(first)) {
                                            StreamedPodcastPlayerController.open()
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.Black, modifier = Modifier.size(28.dp))
                            }
                        }
                    }
                }
            }

            // Search bar inside loved podcasts
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        Text(
                            if (isEn) "Search episodes or shows..." else "חפש פרק או תוכנית...",
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 13.sp
                        )
                    },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = Color.White.copy(alpha = 0.7f)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = null, tint = Color.White.copy(alpha = 0.7f))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = omniBeatGlassSafeColor(Color(0xFF1DB954)),
                        unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
                        focusedContainerColor = Color.White.copy(alpha = 0.06f),
                        unfocusedContainerColor = Color.White.copy(alpha = 0.05f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Filter Pills: All Loved | Downloaded Only | Unplayed
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val chips = listOf(
                        Triple(0, if (isEn) "All (${mergedLoved.size})" else "הכל (${mergedLoved.size})", Icons.Rounded.Favorite),
                        Triple(1, if (isEn) "Downloaded (${allDownloadedPodcasts.size})" else "הורדו (${allDownloadedPodcasts.size})", Icons.Rounded.DownloadDone),
                        Triple(2, if (isEn) "Unplayed ($unplayedCount)" else "לא נשמעו ($unplayedCount)", Icons.Rounded.Schedule)
                    )
                    items(chips) { (mode, label, icon) ->
                        val active = filterMode == mode
                        Surface(
                            color = if (active) omniBeatGlassSafeColor(Color(0xFF1DB954)) else Color.White.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { filterMode = mode }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (active) Color.Black else Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = label,
                                    color = if (active) Color.Black else Color.White,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            if (displayedEpisodes.isEmpty()) {
                item {
                    Surface(
                        color = Color.White.copy(alpha = 0.06f),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (filterMode == 1) Icons.Rounded.DownloadForOffline else Icons.Rounded.Podcasts,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.55f),
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = when (filterMode) {
                                    1 -> if (isEn) "No downloaded podcasts yet" else "עדיין אין פודקאסטים שהורדו לאופליין"
                                    2 -> if (isEn) "All loved episodes are played" else "כל הפרקים האהובים כבר נשמעו"
                                    else -> if (isEn) "Tap the heart on any podcast episode to save it here" else "לחץ על הלב בכל פרק פודקאסט כדי לשמור אותו כאן"
                                },
                                color = Color.White.copy(alpha = 0.8f),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            } else {
                items(displayedEpisodes, key = { "loved_pod_${it.id}" }) { ep ->
                    val isOffline = ep.id in state.offlineTrackIds || vm.repo.getOfflineFile(ep.id).let { it.exists() && it.length() > 8_192L }
                    val directDl = dlMap[ep.id]
                    val isDownloading = directDl?.isActive == true || ep.id in state.downloadingIds
                    val dlPct = directDl?.percent ?: state.downloadProgress[ep.id] ?: 0
                    val isCurrent = state.currentTrack?.id == ep.id
                    val isLovedEp = SavedPodcastsStore.isLoved(ep.id) || state.likedTracks.any { it.id == ep.id }
                    val savedPos = state.podcastProgressMap[ep.id] ?: 0L
                    val progressFrac = if (ep.durationMs > 0L && savedPos > 0L) (savedPos.toFloat() / ep.durationMs.toFloat()).coerceIn(0.03f, 1f) else 0f

                    Surface(
                        color = if (isCurrent) omniBeatGlassSafeColor(Color(0xFF1DB954)).copy(alpha = 0.16f) else Color.White.copy(alpha = 0.07f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                SonifyEducationalHub.registerDirectStreamIfMissing(ep)
                                vm.playTrack(ep, displayedEpisodes)
                                if (SonifyEducationalHub.isDirectEducationalTrack(ep)) {
                                    StreamedPodcastPlayerController.open()
                                }
                            }
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                PodcastSquareCover(
                                    url = ep.artworkUrl,
                                    accentColor = Color(0xFFD97706),
                                    trackId = ep.id,
                                    cornerRadiusDp = 12,
                                    modifier = Modifier.size(58.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ep.title,
                                        color = if (isCurrent) omniBeatGlassSafeColor(Color(0xFF4ADE80)) else Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (isOffline) {
                                            Icon(Icons.Rounded.DownloadDone, contentDescription = null, tint = omniBeatGlassSafeColor(Color(0xFF4ADE80)), modifier = Modifier.size(14.dp))
                                        }
                                        val durTxt = if (ep.durationMs > 0L) " • ${formatPodcastClock(ep.durationMs)}" else ""
                                        Text(
                                            text = "${ep.artist}$durTxt",
                                            color = Color.White.copy(alpha = 0.68f),
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isOffline) {
                                        val mb = vm.repo.getOfflineFileSizeMb(ep.id)
                                        if (mb > 0.05f) {
                                            Text(
                                                text = if (isEn) "Offline • ${String.format(Locale.US, "%.1f", mb)} MB" else "שמור באופליין • ${String.format(Locale.US, "%.1f", mb)} MB",
                                                color = omniBeatGlassSafeColor(Color(0xFF4ADE80)),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }

                                // Download / Cancel / Delete Offline Button
                                IconButton(onClick = {
                                    if (isOffline) {
                                        deleteConfirmTrack = ep
                                    } else {
                                        DirectPodcastDownloadManager.startOrCancelDownload(context, ep, vm)
                                    }
                                }) {
                                    when {
                                        isOffline -> Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = omniBeatGlassSafeColor(Color(0xFF1DB954)))
                                        isDownloading -> Box(contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(
                                                progress = { (dlPct / 100f).coerceIn(0.05f, 1f) },
                                                color = omniBeatGlassSafeColor(Color(0xFF1DB954)),
                                                strokeWidth = 2.5.dp,
                                                modifier = Modifier.size(26.dp)
                                            )
                                            Text("$dlPct", color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                        }
                                        else -> Icon(Icons.Rounded.Download, contentDescription = null, tint = Color.White)
                                    }
                                }

                                // Heart Toggle
                                IconButton(onClick = {
                                    val wasLikedInMain = state.likedTracks.any { it.id == ep.id }
                                    val nowLoved = SavedPodcastsStore.toggleLovedPodcast(context, ep)
                                    if (!nowLoved && wasLikedInMain) vm.toggleLike(ep)
                                }) {
                                    Icon(
                                        imageVector = if (isLovedEp) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        contentDescription = null,
                                        tint = if (isLovedEp) omniBeatGlassSafeColor(Color(0xFF1DB954)) else Color.White.copy(alpha = 0.7f)
                                    )
                                }
                            }

                            // Active Download Progress Strip
                            if (isDownloading) {
                                val mbDone = (directDl?.downloadedBytes ?: 0L) / (1024f * 1024f)
                                val mbTot = (directDl?.totalBytes ?: -1L) / (1024f * 1024f)
                                val sizeInfo = if (mbTot > 0.1f) {
                                    "${String.format(Locale.US, "%.1f", mbDone)} / ${String.format(Locale.US, "%.1f", mbTot)} MB"
                                } else if (mbDone > 0.05f) {
                                    "${String.format(Locale.US, "%.1f", mbDone)} MB"
                                } else ""
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    LinearProgressIndicator(
                                        progress = { (dlPct / 100f).coerceIn(0.03f, 1f) },
                                        color = omniBeatGlassSafeColor(Color(0xFF1DB954)),
                                        trackColor = Color.White.copy(alpha = 0.15f),
                                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50))
                                    )
                                    Text(
                                        text = "${directDl?.statusText.orEmpty()} $dlPct% $sizeInfo".trim(),
                                        color = omniBeatGlassSafeColor(Color(0xFF4ADE80)),
                                        fontSize = 11.sp
                                    )
                                }
                            } else if (progressFrac > 0f) {
                                LinearProgressIndicator(
                                    progress = { progressFrac },
                                    color = omniBeatGlassSafeColor(Color(0xFF1DB954)),
                                    trackColor = Color.White.copy(alpha = 0.15f),
                                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50))
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    deleteConfirmTrack?.let { trk ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTrack = null },
            containerColor = Color(0xFF181C22),
            title = {
                Text(
                    if (isEn) "Remove Offline Download?" else "למחוק את הורדת הפרק?",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    if (isEn) "\"${trk.title}\" will be deleted from device storage (it stays in your loved podcasts)."
                    else "הקובץ של \"${trk.title}\" יימחק מהמכשיר (הפרק יישאר ברשימת הפודקאסטים האהובים).",
                    color = Color.White.copy(alpha = 0.78f)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    DirectPodcastDownloadManager.deleteDownloadedEpisode(context, trk, vm)
                    deleteConfirmTrack = null
                }) {
                    Text(if (isEn) "Delete" else "מחק הורדה", color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTrack = null }) {
                    Text(if (isEn) "Cancel" else "ביטול", color = Color.White.copy(alpha = 0.7f))
                }
            }
        )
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
    val context = LocalContext.current
    val isEn = state.strings.isEn
    LaunchedEffect(Unit) {
        SavedPodcastsStore.ensureLoaded(context)
        vm.audioEngine.refreshAdaptiveAudioOutput()
    }
    val adaptiveAudio by vm.audioEngine.adaptiveAudioState.collectAsState()
    val savedLovedList by SavedPodcastsStore.lovedPodcasts.collectAsState()
    val directDlMap by DirectPodcastDownloadManager.progressMap.collectAsState()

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
    var inlineBanner by remember(track.id) { mutableStateOf<Pair<String, Boolean>?>(null) } // (message, showOpenLibraryBtn)
    var showDeleteDownloadDialog by remember(track.id) { mutableStateOf(false) }

    LaunchedEffect(inlineBanner) {
        if (inlineBanner != null) {
            delay(4_200L)
            inlineBanner = null
        }
    }

    val transcriptLines by produceState<List<Pair<Long, String>>>(initialValue = emptyList(), key1 = track.id) {
        value = SonifyEducationalHub.fetchRssTranscriptLines(track)
    }

    val totalDurationMs = state.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)
    val livePosMs = state.positionMs.coerceIn(0L, totalDurationMs)
    val shownPosMs = sliderDragFraction?.let { (it * totalDurationMs).toLong() } ?: livePosMs
    val remainingMs = (totalDurationMs - shownPosMs).coerceAtLeast(0L)

    val isLiked = remember(savedLovedList, state.likedTracks, track.id) {
        savedLovedList.any { it.id == track.id } || state.likedTracks.any { it.id == track.id }
    }
    val directDlState = directDlMap[track.id]
    val isDownloaded = track.id in state.offlineTrackIds || vm.repo.getOfflineFile(track.id).let { it.exists() && it.length() > 8_192L }
    val isDownloading = directDlState?.isActive == true || track.id in state.downloadingIds
    val dlPct = directDlState?.percent ?: state.downloadProgress[track.id] ?: 0
    val isBufferingNow = state.isResolvingStream || state.isPlayerBuffering
    val codecBadge = if (isDownloaded && state.resolvedStreams?.isOffline == true) {
        if (isEn) "Offline Audio • MP3" else "מושמע מאופליין • MP3"
    } else {
        state.resolvedStreams?.codecLabel?.takeIf { it.isNotBlank() } ?: details.sourceBadge
    }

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
        Box(modifier = Modifier.fillMaxSize()) {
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
                            trackId = track.id,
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
                                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = omniBeatGlassSafeColor(Color(0xFF4ADE80)), modifier = Modifier.size(15.dp))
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

                // 3. Episode Title, Meta & Action Icons (Heart -> Library "פודקאסטים", Download -> DirectPodcastDownloadManager!)
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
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

                            // Heart Button -> Saves to dedicated "פודקאסטים" category in Your Library!
                            IconButton(onClick = {
                                val wasInMainLiked = state.likedTracks.any { it.id == track.id }
                                val nowLoved = SavedPodcastsStore.toggleLovedPodcast(context, track)
                                if (!nowLoved && wasInMainLiked) vm.toggleLike(track)
                                inlineBanner = if (nowLoved) {
                                    (if (isEn) "Saved in Library → Podcasts" else "נשמר ב'פודקאסטים' בספרייה שלך") to true
                                } else {
                                    (if (isEn) "Removed from Podcasts" else "הוסר מ'פודקאסטים' בספרייה") to false
                                }
                            }) {
                                Icon(
                                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = null,
                                    tint = if (isLiked) omniBeatGlassSafeColor(Color(0xFF1DB954)) else Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }

                            // Working Download Button with live % ring, cancel & delete-offline dialog!
                            IconButton(onClick = {
                                if (isDownloaded) {
                                    showDeleteDownloadDialog = true
                                } else {
                                    DirectPodcastDownloadManager.startOrCancelDownload(context, track, vm) { ok, msg ->
                                        inlineBanner = msg to ok
                                    }
                                }
                            }) {
                                when {
                                    isDownloaded -> Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = omniBeatGlassSafeColor(Color(0xFF1DB954)),
                                        modifier = Modifier.size(26.dp)
                                    )
                                    isDownloading -> Box(contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(
                                            progress = { (dlPct / 100f).coerceIn(0.05f, 1f) },
                                            color = omniBeatGlassSafeColor(Color(0xFF1DB954)),
                                            strokeWidth = 2.6.dp,
                                            modifier = Modifier.size(28.dp)
                                        )
                                        Text("$dlPct", color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                    else -> Icon(
                                        Icons.Rounded.Download,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                        }

                        // Live Download Progress Strip inside the player Dialog
                        if (isDownloading) {
                            val mbDone = (directDlState?.downloadedBytes ?: 0L) / (1024f * 1024f)
                            val mbTot = (directDlState?.totalBytes ?: -1L) / (1024f * 1024f)
                            val sizeLabel = when {
                                mbTot > 0.1f -> "${String.format(Locale.US, "%.1f", mbDone)} / ${String.format(Locale.US, "%.1f", mbTot)} MB"
                                mbDone > 0.05f -> "${String.format(Locale.US, "%.1f", mbDone)} MB"
                                else -> ""
                            }
                            Surface(
                                color = omniBeatGlassSafeColor(Color(0xFF1DB954)).copy(alpha = 0.14f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${directDlState?.statusText.orEmpty().ifBlank { if (isEn) "Downloading..." else "מוריד פרק..." }} $dlPct% $sizeLabel".trim(),
                                            color = omniBeatGlassSafeColor(Color(0xFF4ADE80)),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = if (isEn) "Cancel" else "בטל",
                                            color = Color.White.copy(alpha = 0.8f),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { DirectPodcastDownloadManager.cancelDownload(track.id) }
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { (dlPct / 100f).coerceIn(0.03f, 1f) },
                                        color = omniBeatGlassSafeColor(Color(0xFF1DB954)),
                                        trackColor = Color.White.copy(alpha = 0.16f),
                                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50))
                                    )
                                }
                            }
                        } else if (directDlState?.errorMessage != null) {
                            Surface(
                                color = Color(0xFFFF5252).copy(alpha = 0.16f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().clickable { DirectPodcastDownloadManager.clearError(track.id) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = directDlState.errorMessage,
                                        color = Color(0xFFFF8A80),
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(Icons.Rounded.Close, contentDescription = null, tint = Color(0xFFFF8A80), modifier = Modifier.size(16.dp))
                                }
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

                // 5. Podcast Transport Bar: Speed | -15s | Play/Pause | +30s | Dynamic Output Device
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
                                tint = if (outputVisual.isExternal) omniBeatGlassSafeColor(Color(0xFF4ADE80)) else Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                            Text(
                                text = outputVisual.shortLabel,
                                color = if (outputVisual.isExternal) omniBeatGlassSafeColor(Color(0xFF4ADE80)) else Color.White.copy(alpha = 0.7f),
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
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = omniBeatGlassSafeColor(Color(0xFF4ADE80)), modifier = Modifier.size(18.dp))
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
                                            color = omniBeatGlassSafeColor(Color(0xFF4ADE80)),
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
                                        PodcastSquareCover(url = ep.artworkUrl, accentColor = accent, trackId = ep.id, cornerRadiusDp = 10, modifier = Modifier.size(48.dp))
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
                                    Text(formatPodcastClock(tsMs), color = omniBeatGlassSafeColor(Color(0xFF4ADE80)), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    Text(line, color = Color.White.copy(alpha = if (isActiveLine) 1f else 0.78f), fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                item { Spacer(Modifier.height(42.dp)) }
            }

            // Floating Toast Banner inside the Dialog (always visible!)
            inlineBanner?.let { (msg, showOpenLibrary) ->
                Surface(
                    color = omniBeatGlassSafeColor(Color(0xFF1A2420)),
                    shape = RoundedCornerShape(16.dp),
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = msg,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        if (showOpenLibrary) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                color = omniBeatGlassSafeColor(Color(0xFF1DB954)),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                    inlineBanner = null
                                    onDismiss()
                                    vm.selectTab(MainTab.LIBRARY)
                                    LovedPodcastsLibraryController.open()
                                }
                            ) {
                                Text(
                                    text = if (isEn) "Open" else "פתח בספרייה",
                                    color = Color.Black,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeleteDownloadDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDownloadDialog = false },
            containerColor = Color(0xFF181C22),
            title = {
                Text(
                    if (isEn) "Offline Episode Downloaded" else "הפרק שמור באופליין",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                val mb = vm.repo.getOfflineFileSizeMb(track.id)
                Text(
                    if (isEn) "Saved on device (${String.format(Locale.US, "%.1f", mb)} MB). Remove offline file?"
                    else "הפרק שמור במכשיר (${String.format(Locale.US, "%.1f", mb)} MB). למחוק את ההורדה?",
                    color = Color.White.copy(alpha = 0.78f)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    DirectPodcastDownloadManager.deleteDownloadedEpisode(context, track, vm)
                    showDeleteDownloadDialog = false
                    inlineBanner = (if (isEn) "Offline download removed" else "הורדת הפרק הוסרה מהמכשיר") to false
                }) {
                    Text(if (isEn) "Remove" else "מחק הורדה", color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDownloadDialog = false }) {
                    Text(if (isEn) "Keep" else "השאר", color = omniBeatGlassSafeColor(Color(0xFF4ADE80)), fontWeight = FontWeight.Bold)
                }
            }
        )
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
