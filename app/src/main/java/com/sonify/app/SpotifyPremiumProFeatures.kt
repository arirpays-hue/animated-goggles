@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

// =====================================================================
// 1. SONG & PODCAST MOMENT BOOKMARKS (Save Favorite Timestamps + Notes)
// =====================================================================
data class TrackMomentBookmark(
    val id: String = UUID.randomUUID().toString().take(8),
    val trackId: String,
    val trackTitle: String,
    val trackArtist: String,
    val positionMs: Long,
    val note: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

object TrackBookmarksStore {
    private const val PREF_NAME = "sonify_moment_bookmarks_v1"
    private const val KEY = "bookmarks_json"

    private val _bookmarks = MutableStateFlow<List<TrackMomentBookmark>>(emptyList())
    val bookmarks: StateFlow<List<TrackMomentBookmark>> = _bookmarks.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): List<TrackMomentBookmark> {
        if (loaded) return _bookmarks.value
        synchronized(this) {
            if (loaded) return _bookmarks.value
            val raw = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY, "[]") ?: "[]"
            val parsed = decode(raw)
            _bookmarks.value = parsed
            loaded = true
            return parsed
        }
    }

    fun add(context: Context, track: Track, positionMs: Long, note: String) {
        val current = ensureLoaded(context)
        val entry = TrackMomentBookmark(
            trackId = track.id,
            trackTitle = track.title,
            trackArtist = track.artist,
            positionMs = positionMs.coerceAtLeast(0L),
            note = note.trim().ifBlank { "רגע שמור" }
        )
        val updated = (listOf(entry) + current).take(200)
        _bookmarks.value = updated
        persist(context, updated)
    }

    fun remove(context: Context, bookmarkId: String) {
        val updated = ensureLoaded(context).filterNot { it.id == bookmarkId }
        _bookmarks.value = updated
        persist(context, updated)
    }

    private fun persist(context: Context, list: List<TrackMomentBookmark>) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY, encode(list)).apply()
    }

    private fun encode(list: List<TrackMomentBookmark>): String {
        val arr = JSONArray()
        list.forEach { b ->
            arr.put(JSONObject().apply {
                put("id", b.id); put("tid", b.trackId); put("t", b.trackTitle)
                put("a", b.trackArtist); put("pos", b.positionMs); put("n", b.note); put("ts", b.createdAtMs)
            })
        }
        return arr.toString()
    }

    private fun decode(raw: String): List<TrackMomentBookmark> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    TrackMomentBookmark(
                        id = o.optString("id"),
                        trackId = o.optString("tid"),
                        trackTitle = o.optString("t"),
                        trackArtist = o.optString("a"),
                        positionMs = o.optLong("pos", 0L),
                        note = o.optString("n"),
                        createdAtMs = o.optLong("ts", System.currentTimeMillis())
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}

@Composable
fun TrackBookmarksSheet(
    track: Track,
    currentPosMs: Long,
    str: AppStrings,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val allBookmarks by TrackBookmarksStore.bookmarks.collectAsState()
    LaunchedEffect(Unit) { TrackBookmarksStore.ensureLoaded(context) }
    val trackBookmarks = remember(allBookmarks, track.id) {
        allBookmarks.filter { it.trackId == track.id }.sortedBy { it.positionMs }
    }
    var noteInput by remember { mutableStateOf("") }
    val lg = LocalLiquidGlass.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp)
                .imePadding()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.BookmarkAdded, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(str.t("סימניות רגעים בשיר", "Track Moment Bookmarks"), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                    Text(track.title, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    placeholder = { Text(str.t("תאר את הרגע (${formatBookmarkTime(currentPosMs)})...", "Label moment (${formatBookmarkTime(currentPosMs)})..."), fontSize = 12.5.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        TrackBookmarksStore.add(context, track, currentPosMs, noteInput.ifBlank { str.t("רגע אהוב", "Favorite moment") })
                        noteInput = ""
                        vm.notifyStatus(str.t("סימנייה נשמרה ב-${formatBookmarkTime(currentPosMs)}", "Bookmark saved at ${formatBookmarkTime(currentPosMs)}"))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(if (lg.isActive) 16.dp else 12.dp),
                    modifier = Modifier.height(52.dp)
                ) {
                    Icon(Icons.Rounded.Add, "Save")
                }
            }

            Spacer(Modifier.height(14.dp))
            if (trackBookmarks.isEmpty()) {
                Text(
                    str.t("עדיין אין סימניות בשיר הזה. שמור פזמון, סולו או ציטוט כדי לקפוץ אליו בלחיצה!", "No bookmarks yet. Save a chorus, drop, or quote to jump right back!"),
                    color = SpotifySubtle,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 14.dp)
                )
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(trackBookmarks, key = { it.id }) { bm ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp, tintStrength = 0.14f)
                                    else Modifier.clip(RoundedCornerShape(12.dp)).background(SpotifyCard)
                                )
                                .clickable {
                                    vm.seekTo(bm.positionMs)
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.2f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(formatBookmarkTime(bm.positionMs), color = SpotifyGreen, fontWeight = FontWeight.Black, fontSize = 12.sp)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(bm.note, color = SpotifyWhite, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            IconButton(
                                onClick = {
                                    val link = SonifyShareLinks.trackUrl(track, bm.positionMs)
                                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "${track.title} (${formatBookmarkTime(bm.positionMs)}) • ${bm.note}\n$link")
                                    }, str.t("שתף רגע", "Share Moment")))
                                },
                                modifier = Modifier.size(32.dp)
                            ) { Icon(Icons.Rounded.Share, "Share", tint = SpotifySubtle, modifier = Modifier.size(17.dp)) }
                            IconButton(
                                onClick = { TrackBookmarksStore.remove(context, bm.id) },
                                modifier = Modifier.size(32.dp)
                            ) { Icon(Icons.Rounded.DeleteOutline, "Delete", tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp)) }
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// 2. SMART QUEUE TUNER (Spread Artists, Deduplicate, Bubble Liked, Reverse, Sort)
// =====================================================================
fun AppViewModel.applyTunedUpcomingQueue(newUpcoming: List<Track>, toastMsg: String) {
    val st = _uiState.value
    val curIdx = st.currentIndex.coerceIn(0, (st.queue.size - 1).coerceAtLeast(0))
    val playedPrefix = if (st.queue.isNotEmpty()) st.queue.take(curIdx + 1) else emptyList()
    val rebuilt = playedPrefix + newUpcoming
    _uiState.update {
        it.copy(
            queue = rebuilt,
            currentIndex = curIdx.coerceAtMost((rebuilt.size - 1).coerceAtLeast(0)),
            statusMessage = toastMsg
        )
    }
}

object SmartQueueAlgorithms {
    /**
     * Reorders upcoming tracks so no two consecutive tracks share the same artist (whenever possible).
     */
    fun spreadOutSameArtists(upcoming: List<Track>, currentArtist: String?): List<Track> {
        if (upcoming.size <= 2) return upcoming
        val buckets = upcoming.groupBy { it.artist.lowercase().trim() }.mapValues { it.value.toMutableList() }.toMutableMap()
        val result = mutableListOf<Track>()
        var lastArtist = currentArtist?.lowercase()?.trim().orEmpty()

        while (buckets.isNotEmpty()) {
            val nextKey = buckets.entries
                .filter { it.key != lastArtist }
                .maxByOrNull { it.value.size }?.key
                ?: buckets.entries.maxByOrNull { it.value.size }?.key
                ?: break
            val list = buckets[nextKey] ?: break
            result.add(list.removeAt(0))
            if (list.isEmpty()) buckets.remove(nextKey)
            lastArtist = nextKey
        }
        return result
    }
}

@Composable
fun SmartQueueTunerSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val curIdx = state.currentIndex.coerceIn(0, (state.queue.size - 1).coerceAtLeast(0))
    val upcoming = if (curIdx + 1 < state.queue.size) state.queue.drop(curIdx + 1) else emptyList()
    val likedIds = remember(state.likedTracks) { state.likedTracks.map { it.id }.toSet() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Tune, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(str.t("מכוון תור חכם (Premium Queue Tuner)", "Smart Queue Tuner"), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            }
            Text(
                str.t("${upcoming.size} שירים ממתינים בתור ההשמעה", "${upcoming.size} upcoming tracks in queue"),
                color = SpotifySubtle,
                fontSize = 12.5.sp
            )
            Spacer(Modifier.height(4.dp))

            QueueActionTile(
                icon = Icons.Rounded.Shuffle,
                title = str.t("פזר אמנים (מונע אמן פעמיים ברצף)", "Spread Out Artists (No Back-to-Back)"),
                subtitle = str.t("מסדר את התור כך שכל שיר יהיה מאמן שונה", "Balances queue so the same artist never repeats consecutively"),
                enabled = upcoming.size >= 3
            ) {
                val spread = SmartQueueAlgorithms.spreadOutSameArtists(upcoming, state.currentTrack?.artist)
                vm.applyTunedUpcomingQueue(spread, str.t("התור פוזר ללא אמנים עוקבים!", "Queue artists spread out!"))
                onDismiss()
            }

            QueueActionTile(
                icon = Icons.Rounded.FilterNone,
                title = str.t("הסר כפילויות מהתור", "Remove Duplicate Tracks"),
                subtitle = str.t("משאיר כל שיר בתור פעם אחת בלבד", "Keeps every track unique in the upcoming queue"),
                enabled = upcoming.isNotEmpty()
            ) {
                val curId = state.currentTrack?.id
                val deduped = upcoming.filterNot { it.id == curId }.distinctBy { it.id }
                val removed = upcoming.size - deduped.size
                vm.applyTunedUpcomingQueue(deduped, str.t("הוסרו $removed כפילויות מהתור", "Removed $removed duplicate(s)"))
                onDismiss()
            }

            QueueActionTile(
                icon = Icons.Rounded.Favorite,
                title = str.t("קדם שירים אהובים לראש התור", "Bubble Liked Songs Up Next"),
                subtitle = str.t("שם קודם את השירים שסימנת בלייק מתוך התור", "Plays your liked tracks from this queue first"),
                enabled = upcoming.size >= 2
            ) {
                val prioritized = upcoming.sortedByDescending { it.id in likedIds }
                vm.applyTunedUpcomingQueue(prioritized, str.t("השירים האהובים קודמו לראש התור!", "Liked tracks moved up next!"))
                onDismiss()
            }

            QueueActionTile(
                icon = Icons.Rounded.SwapVert,
                title = str.t("הפוך את סדר השירים הבאים", "Reverse Upcoming Order"),
                subtitle = str.t("מנגן מהסוף להתחלה", "Reverses the upcoming queue order"),
                enabled = upcoming.size >= 2
            ) {
                vm.applyTunedUpcomingQueue(upcoming.reversed(), str.t("סדר התור התהפך!", "Upcoming queue reversed!"))
                onDismiss()
            }

            QueueActionTile(
                icon = Icons.Rounded.Timer,
                title = str.t("מיין לפי אורך (קצר לארוך)", "Sort by Duration (Shortest First)"),
                subtitle = str.t("מעולה לנסיעות קצרות", "Great for quick listening sessions"),
                enabled = upcoming.size >= 2
            ) {
                vm.applyTunedUpcomingQueue(upcoming.sortedBy { if (it.durationMs > 0L) it.durationMs else Long.MAX_VALUE }, str.t("התור מוין לפי אורך!", "Sorted by duration!"))
                onDismiss()
            }

            QueueActionTile(
                icon = Icons.Rounded.PlaylistAdd,
                title = str.t("שמור את כל התור כפלייליסט קבוע", "Save Entire Queue as Playlist"),
                subtitle = str.t("יוצר פלייליסט חדש בספרייה שלך", "Creates a permanent playlist in your library"),
                enabled = state.queue.isNotEmpty()
            ) {
                vm.saveCurrentQueueAsPlaylist()
                onDismiss()
            }
        }
    }
}

@Composable
private fun QueueActionTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val lg = LocalLiquidGlass.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (lg.isActive) {
                    Modifier
                        .liquidGlassCard(cornerRadius = 16.dp, tintStrength = if (enabled) 0.16f else 0.06f)
                        .lgPress(cornerRadius = 16.dp, enabled = enabled, onClick = onClick)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (enabled) SpotifyCard else SpotifyCard.copy(alpha = 0.45f))
                        .clickable(enabled = enabled, onClick = onClick)
                }
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = if (enabled) SpotifyGreen else SpotifyMuted, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = if (enabled) SpotifyWhite else SpotifyMuted, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            Text(subtitle, color = SpotifySubtle, fontSize = 11.5.sp)
        }
    }
}

// =====================================================================
// 3. SPOTIFY AUDIO AURA & TIME CAPSULE GENERATOR
// =====================================================================
@Composable
fun AudioAuraAndCapsuleSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    val topArtists = remember(state.stats.artistPlayCounts, state.likedTracks) {
        state.stats.artistPlayCounts.entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }
            .take(5)
            .ifEmpty { state.likedTracks.map { it.artist }.distinct().take(5).map { it to 1 } }
    }

    val auraColors = remember(topArtists, state.likedTracks.size) {
        val sig = (topArtists.joinToString(" ") { it.first } + " " + state.likedTracks.take(10).joinToString(" ") { it.title }).lowercase()
        when {
            sig.contains("arcane") || sig.contains("cyberpunk") || sig.contains("phonk") || sig.contains("alan walker") ->
                Triple(Color(0xFF7B2FF7), Color(0xFF00D4FF), str.t("אלקטרוני אפל וקולנועי", "Electric Cinematic"))
            sig.contains("eminem") || sig.contains("kendrick") || sig.contains("travis") || sig.contains("טונה") ->
                Triple(Color(0xFFFF4D00), Color(0xFFE8115B), str.t("אנרגטי, חד וקצבי", "Bold & High-Energy"))
            sig.contains("עידן רייכל") || sig.contains("ישי ריבו") || sig.contains("billie") || sig.contains("acoustic") ->
                Triple(omniBeatGlassSafeColor(Color(0xFF1DB954)), omniBeatGlassSafeColor(Color(0xFF64E6B8)), str.t("חם, רגשי ואינטימי", "Warm & Introspective"))
            else ->
                Triple(omniBeatGlassSafeColor(Color(0xFF1DB954)), Color(0xFF8B3DFF), str.t("מאוזן, מגוון ודינמי", "Vibrant & Eclectic"))
        }
    }

    val totalMinutes = (state.stats.totalListeningMs / 60_000L).coerceAtLeast(1L)
    val totalHours = totalMinutes / 60L
    val lg = LocalLiquidGlass.current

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
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(str.t("Audio Aura • הילת המוזיקה שלך", "Your Audio Aura"), fontWeight = FontWeight.Black, fontSize = 20.sp)
            Spacer(Modifier.height(14.dp))

            // Glowing Spotify Audio Aura Orb
            Box(
                modifier = Modifier.size(164.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(auraColors.first, auraColors.second.copy(alpha = 0.72f), Color.Transparent),
                            center = Offset(size.width * 0.42f, size.height * 0.42f),
                            radius = size.minDimension * 0.56f
                        )
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(auraColors.second.copy(alpha = 0.85f), auraColors.first.copy(alpha = 0.45f), Color.Transparent),
                            center = Offset(size.width * 0.62f, size.height * 0.58f),
                            radius = size.minDimension * 0.48f
                        )
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (totalHours > 0) "${totalHours}h ${totalMinutes % 60}m" else "${totalMinutes}m",
                        color = Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 24.sp
                    )
                    Text(str.t("זמן האזנה", "Listening Time"), color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(auraColors.third, color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            Text(
                str.t("${state.likedTracks.size} שירים אהובים • ${state.playlists.size} פלייליסטים • ${state.followedArtists.size} אמנים נעקבים",
                    "${state.likedTracks.size} liked • ${state.playlists.size} playlists • ${state.followedArtists.size} followed"),
                color = SpotifySubtle,
                fontSize = 12.sp
            )

            if (topArtists.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard),
                    shape = RoundedCornerShape(if (lg.isActive) 18.dp else 14.dp),
                    modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(str.t("האמנים שמעצבים את ההילה שלך", "Artists Shaping Your Aura"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        topArtists.forEachIndexed { idx, (name, count) ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    onDismiss()
                                    vm.openArtistPage(name)
                                },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("#${idx + 1}  $name", color = SpotifyWhite, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                Text("$count ${str.t("השמעות", "plays")}", color = SpotifyGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val capsulePool = (state.likedTracks.reversed() + state.recentTracks.reversed())
                            .filter { !it.isPodcastOrAudiobook }
                            .distinctBy { it.id }
                            .take(25)
                        if (capsulePool.isNotEmpty()) {
                            val pl = Playlist(
                                id = "time_capsule_${System.currentTimeMillis()}",
                                name = str.t("קפסולת הזמן שלי (Time Capsule)", "My Time Capsule"),
                                creator = "OmniBeat • Audio Aura",
                                description = str.t("שירים שאהבת מהעבר • ${auraColors.third}", "Your throwback favorites • ${auraColors.third}"),
                                coverUrl = capsulePool.first().artworkUrl,
                                customCoverBgHex = 0xFF7B2FF7,
                                tracks = capsulePool,
                                isRemote = true
                            )
                            onDismiss()
                            vm.openPlaylist(pl)
                        } else {
                            vm.notifyStatus(str.t("סמן כמה שירים בלייק כדי לבנות קפסולת זמן", "Like a few tracks to build your Time Capsule"))
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.History, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("Time Capsule", "Time Capsule"), fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                }

                OutlinedButton(
                    onClick = {
                        val topTracks = (state.recentTracks + state.likedTracks)
                            .filter { !it.isPodcastOrAudiobook }
                            .distinctBy { it.id }
                            .sortedByDescending { state.stats.trackPlayCounts[it.id] ?: 0 }
                            .take(25)
                        if (topTracks.isNotEmpty()) {
                            val pl = Playlist(
                                id = "aura_mix_${System.currentTimeMillis()}",
                                name = str.t("מיקס ההילה שלי", "My Audio Aura Mix"),
                                creator = "OmniBeat • Audio Aura",
                                description = auraColors.third,
                                coverUrl = topTracks.first().artworkUrl,
                                customCoverBgHex = 0xFF1DB954,
                                tracks = topTracks,
                                isRemote = true
                            )
                            onDismiss()
                            vm.openPlaylist(pl)
                        }
                    },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyCard),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = SpotifyGreen, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("מיקס ההילה", "Aura Mix"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }
        }
    }
}

private fun formatBookmarkTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(totalSec / 60L, totalSec % 60L)
}
