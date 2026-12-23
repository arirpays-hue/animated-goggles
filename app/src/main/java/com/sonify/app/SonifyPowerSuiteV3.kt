@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

// =====================================================================
// FEATURE 1: REPEAT-N-TIMES LOOP COUNTER (FINITE TRACK REPEATS)
// =====================================================================

data class TrackRepeatCounterState(
    val trackId: String = "",
    val trackTitle: String = "",
    val remainingRepeats: Int = 0, // Additional plays remaining AFTER current play finishes
    val totalLoops: Int = 0
)

object TrackRepeatCounterManager {
    private val _state = MutableStateFlow(TrackRepeatCounterState())
    val state: StateFlow<TrackRepeatCounterState> = _state.asStateFlow()

    fun armForTrack(track: Track, totalPlays: Int) {
        val clamped = totalPlays.coerceIn(1, 25)
        if (clamped <= 1) {
            clear()
        } else {
            _state.value = TrackRepeatCounterState(
                trackId = track.id,
                trackTitle = track.title,
                remainingRepeats = clamped - 1,
                totalLoops = clamped
            )
        }
    }

    fun clear() {
        _state.value = TrackRepeatCounterState()
    }

    fun clearIfTrackChanged(newTrackId: String?) {
        val cur = _state.value
        if (cur.trackId.isNotBlank() && cur.trackId != newTrackId) {
            clear()
        }
    }

    /**
     * Called inside handleTrackEnded(). Returns Pair(currentLoopNumber, totalLoops) if track should replay,
     * or null if no finite repeats remain.
     */
    fun consumeRepeatIfArmed(finishedTrackId: String?): Pair<Int, Int>? {
        val cur = _state.value
        if (finishedTrackId.isNullOrBlank() || cur.trackId != finishedTrackId || cur.remainingRepeats <= 0) {
            if (cur.trackId == finishedTrackId) clear()
            return null
        }
        val nextRemaining = cur.remainingRepeats - 1
        val playedIndex = cur.totalLoops - nextRemaining
        if (nextRemaining <= 0) {
            clear()
        } else {
            _state.value = cur.copy(remainingRepeats = nextRemaining)
        }
        return playedIndex to cur.totalLoops
    }
}

// =====================================================================
// FEATURE 2: PER-TRACK VOLUME / GAIN MEMORY (-6 dB TO +6 dB)
// =====================================================================

data class TrackGainRule(
    val trackId: String,
    val title: String,
    val artist: String,
    val gainDb: Int
)

object PerTrackGainMemoryStore {
    private const val PREFS_NAME = "sonify_power_suite_v3_prefs"
    private const val KEY_JSON = "per_track_gain_db_v1"

    @Volatile private var loaded = false
    private val _rules = MutableStateFlow<Map<String, TrackGainRule>>(emptyMap())
    val rules: StateFlow<Map<String, TrackGainRule>> = _rules.asStateFlow()

    fun ensureLoaded(context: Context): Map<String, TrackGainRule> {
        if (loaded) return _rules.value
        synchronized(this) {
            if (loaded) return _rules.value
            val raw = runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_JSON, null)
            }.getOrNull()
            val out = LinkedHashMap<String, TrackGainRule>()
            if (!raw.isNullOrBlank()) {
                runCatching {
                    val arr = JSONArray(raw)
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("id", "").trim()
                        val db = o.optInt("db", 0).coerceIn(-6, 6)
                        if (id.isNotBlank() && db != 0) {
                            out[id] = TrackGainRule(
                                trackId = id,
                                title = o.optString("title", ""),
                                artist = o.optString("artist", ""),
                                gainDb = db
                            )
                        }
                    }
                }
            }
            _rules.value = out
            loaded = true
            return out
        }
    }

    fun getGainDbForTrack(context: Context, trackId: String?): Int {
        if (trackId.isNullOrBlank()) return 0
        return ensureLoaded(context)[trackId]?.gainDb ?: 0
    }

    fun setGainDbForTrack(context: Context, track: Track, gainDb: Int) {
        val clamped = gainDb.coerceIn(-6, 6)
        val cur = ensureLoaded(context).toMutableMap()
        if (clamped == 0) {
            cur.remove(track.id)
        } else {
            cur[track.id] = TrackGainRule(
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                gainDb = clamped
            )
        }
        val trimmed = if (cur.size > 150) cur.entries.toList().takeLast(150).associate { it.key to it.value } else cur
        _rules.value = trimmed
        persist(context, trimmed)
    }

    fun removeGainRule(context: Context, trackId: String) {
        val cur = ensureLoaded(context).toMutableMap()
        if (cur.remove(trackId) != null) {
            _rules.value = cur
            persist(context, cur)
        }
    }

    fun clearAll(context: Context) {
        _rules.value = emptyMap()
        persist(context, emptyMap())
    }

    private fun persist(context: Context, map: Map<String, TrackGainRule>) {
        val arr = JSONArray()
        map.values.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.trackId)
                put("title", r.title)
                put("artist", r.artist)
                put("db", r.gainDb)
            })
        }
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_JSON, arr.toString()).apply()
        }
    }
}

// =====================================================================
// FEATURE 3: PERSONAL TRACK TAGS & TAG MIXES
// =====================================================================

data class TaggedTrackRecord(
    val track: Track,
    val tags: Set<String>
)

object PersonalTrackTagsStore {
    private const val PREFS_NAME = "sonify_power_suite_v3_prefs"
    private const val KEY_JSON = "personal_track_tags_v1"

    val defaultPresetTagsHe = listOf("אימון", "נסיעה", "לילה", "לימודים", "גיימינג", "צ'יל", "מסיבה", "בוקר")
    val defaultPresetTagsEn = listOf("Workout", "Commute", "Night", "Study", "Gaming", "Chill", "Party", "Morning")

    @Volatile private var loaded = false
    private val _records = MutableStateFlow<Map<String, TaggedTrackRecord>>(emptyMap())
    val records: StateFlow<Map<String, TaggedTrackRecord>> = _records.asStateFlow()

    fun ensureLoaded(context: Context): Map<String, TaggedTrackRecord> {
        if (loaded) return _records.value
        synchronized(this) {
            if (loaded) return _records.value
            val raw = runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_JSON, null)
            }.getOrNull()
            val out = LinkedHashMap<String, TaggedTrackRecord>()
            if (!raw.isNullOrBlank()) {
                runCatching {
                    val arr = JSONArray(raw)
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val trkJson = o.optString("trackJson", "")
                        val trk = AppStatePersistence.decodeTracks(trkJson).firstOrNull() ?: continue
                        val tagsArr = o.optJSONArray("tags") ?: continue
                        val tagSet = LinkedHashSet<String>()
                        for (j in 0 until tagsArr.length()) {
                            val tg = tagsArr.optString(j, "").trim()
                            if (tg.isNotBlank()) tagSet.add(tg)
                        }
                        if (tagSet.isNotEmpty()) {
                            out[trk.id] = TaggedTrackRecord(trk, tagSet)
                        }
                    }
                }
            }
            _records.value = out
            loaded = true
            return out
        }
    }

    fun tagsForTrack(context: Context, trackId: String?): Set<String> {
        if (trackId.isNullOrBlank()) return emptySet()
        return ensureLoaded(context)[trackId]?.tags ?: emptySet()
    }

    fun toggleTagForTrack(context: Context, track: Track, rawTag: String): Boolean {
        val tag = rawTag.trim().take(24)
        if (tag.isBlank()) return false
        val cur = ensureLoaded(context).toMutableMap()
        val existing = cur[track.id]
        val nextTags = (existing?.tags ?: emptySet()).toMutableSet()
        val added = if (tag in nextTags) {
            nextTags.remove(tag)
            false
        } else {
            nextTags.add(tag)
            true
        }
        if (nextTags.isEmpty()) {
            cur.remove(track.id)
        } else {
            cur[track.id] = TaggedTrackRecord(track, nextTags)
        }
        _records.value = cur
        persist(context, cur)
        return added
    }

    fun tracksForTag(context: Context, tag: String): List<Track> {
        return ensureLoaded(context).values
            .filter { tag in it.tags }
            .map { it.track }
    }

    fun allTagCounts(context: Context): List<Pair<String, Int>> {
        val counts = LinkedHashMap<String, Int>()
        ensureLoaded(context).values.forEach { rec ->
            rec.tags.forEach { tg -> counts[tg] = (counts[tg] ?: 0) + 1 }
        }
        return counts.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    private fun persist(context: Context, map: Map<String, TaggedTrackRecord>) {
        val arr = JSONArray()
        map.values.forEach { rec ->
            val tagsArr = JSONArray()
            rec.tags.forEach { tagsArr.put(it) }
            arr.put(JSONObject().apply {
                put("trackJson", AppStatePersistence.encodeTracks(listOf(rec.track)))
                put("tags", tagsArr)
            })
        }
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_JSON, arr.toString()).apply()
        }
    }
}

// =====================================================================
// FEATURE 4: EXACT DURATION TRIP & WORKOUT QUEUE PLANNER
// =====================================================================

enum class TripSourceMode(val heLabel: String, val enLabel: String) {
    ALL_LIBRARY("כל הספרייה", "All Library"),
    OFFLINE_ONLY("אופליין בלבד", "Offline Only"),
    LIKED_ONLY("אהובים בלבד", "Liked Only"),
    PLAYLIST("פלייליסט", "Playlist")
}

data class TripQueuePlanResult(
    val tracks: List<Track>,
    val totalDurationMs: Long,
    val targetDurationMs: Long
)

object ExactDurationQueuePlanner {
    fun buildPlan(
        context: Context,
        state: UiState,
        targetMinutes: Int,
        sourceMode: TripSourceMode,
        playlistId: String = "",
        avoidConsecutiveSameArtist: Boolean = true,
        applyVersionShield: Boolean = true
    ): TripQueuePlanResult {
        val targetMs = targetMinutes.coerceIn(5, 240) * 60_000L
        val poolMap = LinkedHashMap<String, Track>()
        fun addAll(items: List<Track>) {
            items.forEach { t -> if (t.id.isNotBlank() && !poolMap.containsKey(t.id)) poolMap[t.id] = t }
        }
        when (sourceMode) {
            TripSourceMode.LIKED_ONLY -> addAll(state.likedTracks)
            TripSourceMode.PLAYLIST -> {
                state.playlists.firstOrNull { it.id == playlistId }?.let { addAll(it.tracks) }
            }
            TripSourceMode.OFFLINE_ONLY -> {
                addAll(state.likedTracks)
                state.playlists.forEach { addAll(it.tracks) }
                addAll(state.localAudioTracks)
                addAll(state.recentTracks)
            }
            TripSourceMode.ALL_LIBRARY -> {
                addAll(state.likedTracks)
                state.playlists.forEach { addAll(it.tracks) }
                addAll(state.recentTracks)
                addAll(state.localAudioTracks)
            }
        }

        val candidates = poolMap.values.filter { t ->
            if (t.isPodcastOrAudiobook) return@filter false
            if (t.id in state.hiddenTrackIds || BlockedArtistsStore.isTrackBlocked(t)) return@filter false
            if (applyVersionShield && VersionSkipShieldStore.matchReason(context, t) != null) return@filter false
            if (sourceMode == TripSourceMode.OFFLINE_ONLY && t.source != StreamSource.LOCAL && t.id !in state.offlineTrackIds) return@filter false
            true
        }.shuffled().toMutableList()

        if (candidates.isEmpty()) return TripQueuePlanResult(emptyList(), 0L, targetMs)

        fun estDur(t: Track): Long = if (t.durationMs in 30_000L..1_800_000L) t.durationMs else 205_000L

        val chosen = mutableListOf<Track>()
        var sumMs = 0L
        val remaining = candidates.toMutableList()

        // Phase 1: Fill cleanly up to target - 3.5 min avoiding back-to-back artists
        while (remaining.isNotEmpty() && sumMs < targetMs - 150_000L) {
            val lastArtist = chosen.lastOrNull()?.artist?.trim()?.lowercase(Locale.ROOT)
            val pickIdx = if (avoidConsecutiveSameArtist && !lastArtist.isNullOrBlank()) {
                remaining.indexOfFirst { it.artist.trim().lowercase(Locale.ROOT) != lastArtist }.takeIf { it >= 0 } ?: 0
            } else 0
            val next = remaining.removeAt(pickIdx)
            val d = estDur(next)
            if (sumMs + d <= targetMs + 60_000L || chosen.isEmpty()) {
                chosen.add(next)
                sumMs += d
            }
        }

        // Phase 2: Precision closer — pick the single remaining track that lands closest to exact targetMs!
        if (remaining.isNotEmpty() && sumMs < targetMs) {
            val needed = targetMs - sumMs
            val lastArtist = chosen.lastOrNull()?.artist?.trim()?.lowercase(Locale.ROOT)
            val best = remaining.minByOrNull { cand ->
                val diff = abs(estDur(cand) - needed)
                val artistPenalty = if (avoidConsecutiveSameArtist && !lastArtist.isNullOrBlank() && cand.artist.trim().lowercase(Locale.ROOT) == lastArtist) 18_000L else 0L
                diff + artistPenalty
            }
            if (best != null && abs((sumMs + estDur(best)) - targetMs) < abs(sumMs - targetMs)) {
                chosen.add(best)
                sumMs += estDur(best)
            }
        }

        return TripQueuePlanResult(chosen, sumMs, targetMs)
    }
}

// =====================================================================
// FEATURE 5: SMART OFFLINE STORAGE CAP & LEAST-PLAYED CLEANUP ADVISOR
// =====================================================================

data class OfflineCleanupCandidate(
    val track: Track,
    val sizeBytes: Long,
    val playCount: Int
)

object OfflineStorageCapStore {
    private const val PREFS_NAME = "sonify_power_suite_v3_prefs"
    private const val KEY_CAP_MB = "offline_cap_mb_v1"

    @Volatile private var loaded = false
    private val _capMb = MutableStateFlow(1024) // Default 1 GB soft cap
    val capMb: StateFlow<Int> = _capMb.asStateFlow()

    fun ensureLoaded(context: Context): Int {
        if (loaded) return _capMb.value
        synchronized(this) {
            if (loaded) return _capMb.value
            val saved = runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_CAP_MB, 1024)
            }.getOrDefault(1024).coerceIn(100, 16_384)
            _capMb.value = saved
            loaded = true
            return saved
        }
    }

    fun setCapMb(context: Context, mb: Int) {
        val clamped = mb.coerceIn(100, 16_384)
        _capMb.value = clamped
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putInt(KEY_CAP_MB, clamped).apply()
        }
    }

    fun scanCleanupCandidates(state: UiState, vm: AppViewModel): Pair<Long, List<OfflineCleanupCandidate>> {
        val lookup = LinkedHashMap<String, Track>()
        (state.likedTracks + state.recentTracks + state.playlists.flatMap { it.tracks }).forEach { t ->
            if (t.id.isNotBlank() && !lookup.containsKey(t.id)) lookup[t.id] = t
        }
        var totalBytes = 0L
        val items = mutableListOf<OfflineCleanupCandidate>()
        for (id in state.offlineTrackIds) {
            val file = vm.repo.getOfflineFile(id)
            if (!file.exists()) continue
            val len = file.length()
            if (len <= 0L) continue
            totalBytes += len
            val trk = lookup[id] ?: Track(id = id, title = id, artist = "")
            val plays = state.stats.trackPlayCounts[id] ?: 0
            items.add(OfflineCleanupCandidate(trk, len, plays))
        }
        // Rank least-played & largest files FIRST for highest storage savings with minimal loss!
        val ranked = items.sortedWith(compareBy<OfflineCleanupCandidate> { it.playCount }.thenByDescending { it.sizeBytes })
        return totalBytes to ranked
    }
}

// =====================================================================
// UI CARD 1: REPEAT-N-TIMES LOOP COUNTER CARD (PLAYBACK & FEATURES)
// =====================================================================

@Composable
fun RepeatCounterSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val accent = lgAccent()
    val loopState by TrackRepeatCounterManager.state.collectAsState()
    val cur = state.currentTrack
    val isArmedOnCur = cur != null && loopState.trackId == cur.id && loopState.remainingRepeats > 0

    PowerV3SectionCard(str.t("חזרה ספורה לשיר (Repeat N Times)", "Finite Track Repeat Counter (Repeat N Times)")) {
        Text(
            text = str.t(
                "במקום חזרה אינסופית על שיר אחד — קבע במדויק שהשיר הנוכחי יחזור 2, 3, 5 או 10 פעמים ואז ימשיך אוטומטית לשיר הבא.",
                "Instead of infinite Repeat One — replay the current track exactly 2x, 3x, 5x or 10x and then advance automatically."
            ),
            color = SpotifySubtle,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(8.dp))

        if (cur != null) {
            Surface(color = Color.White.copy(alpha = 0.06f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(cur.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(cur.artist, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Surface(
                            color = if (isArmedOnCur) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = if (isArmedOnCur) {
                                    str.t("נותרו ${loopState.remainingRepeats} חזרות", "${loopState.remainingRepeats} left")
                                } else {
                                    str.t("כבוי", "Off")
                                },
                                color = if (isArmedOnCur) accent else SpotifySubtle,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(1, 2, 3, 5, 10)) { loops ->
                            val selected = (loops == 1 && !isArmedOnCur) || (isArmedOnCur && loopState.totalLoops == loops)
                            FilterChip(
                                selected = selected,
                                onClick = { vm.setFiniteRepeatForCurrentTrack(loops) },
                                label = {
                                    Text(
                                        if (loops == 1) str.t("כבוי", "Off") else "${loops}×",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                            )
                        }
                    }
                }
            }
        } else {
            Text(
                str.t("נגן שיר כדי להגדיר לו מספר חזרות מדויק.", "Play a track to set a finite repeat count."),
                color = SpotifySubtle,
                fontSize = 12.sp
            )
        }
    }
}

// =====================================================================
// UI CARD 2: PER-TRACK VOLUME / GAIN MEMORY CARD (PLAYBACK & EQ)
// =====================================================================

@Composable
fun PerTrackGainSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val accent = lgAccent()
    val rulesMap by PerTrackGainMemoryStore.rules.collectAsState()
    LaunchedEffect(Unit) { PerTrackGainMemoryStore.ensureLoaded(context) }

    val cur = state.currentTrack
    val curGainDb = cur?.let { rulesMap[it.id]?.gainDb } ?: 0
    val dbOptions = listOf(-6, -4, -2, 0, 2, 4, 6)

    PowerV3SectionCard(str.t("איזון עוצמה שמור לכל שיר (Per-Track Volume Gain)", "Per-Track Volume Gain Memory (-6dB to +6dB)")) {
        Text(
            text = str.t(
                "פותר שירים חלשים או רועשים מדי: שומר הגברה או הנמכה אישית לכל שיר, מופעל אוטומטית כשהוא מתנגן ומאופס בשיר הבא.",
                "Fixes overly quiet or loud tracks: remembers a custom dB offset per song, auto-applied on playback and reset on the next track."
            ),
            color = SpotifySubtle,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(8.dp))

        if (cur != null) {
            Surface(color = Color.White.copy(alpha = 0.06f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(cur.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(cur.artist, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Surface(
                            color = if (curGainDb != 0) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = if (curGainDb == 0) "0 dB" else "${if (curGainDb > 0) "+" else ""}$curGainDb dB",
                                color = if (curGainDb != 0) accent else SpotifySubtle,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(dbOptions) { db ->
                            FilterChip(
                                selected = curGainDb == db,
                                onClick = { vm.setGainDbForCurrentTrack(db) },
                                label = {
                                    Text(
                                        if (db == 0) str.t("רגיל", "0dB") else "${if (db > 0) "+" else ""}${db}dB",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                            )
                        }
                    }
                }
            }
        } else {
            Text(
                str.t("נגן שיר כדי לשמור לו איזון עוצמה מותאם.", "Play a track to save a custom volume offset."),
                color = SpotifySubtle,
                fontSize = 12.sp
            )
        }

        if (rulesMap.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    str.t("שירים עם עוצמה שמורה (${rulesMap.size})", "Saved track gain offsets (${rulesMap.size})"),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp
                )
                TextButton(onClick = { vm.clearAllTrackGainMemory() }) {
                    Text(str.t("נקה הכל", "Clear All"), color = Color(0xFFFF6E6E), fontSize = 11.5.sp)
                }
            }
            rulesMap.values.toList().reversed().take(6).forEach { rule ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(rule.title, color = SpotifyWhite, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${rule.artist} • ${if (rule.gainDb > 0) "+" else ""}${rule.gainDb} dB",
                            color = accent,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { vm.removeTrackGainMemory(rule.trackId) }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, null, tint = SpotifySubtle, modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
    }
}

// =====================================================================
// UI CARD 3: SMART OFFLINE STORAGE CAP & LEAST-PLAYED CLEANUP ADVISOR
// =====================================================================

@Composable
fun SmartOfflineStorageCapCard(
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val accent = lgAccent()
    val capMb by OfflineStorageCapStore.capMb.collectAsState()
    LaunchedEffect(Unit) { OfflineStorageCapStore.ensureLoaded(context) }

    val scanResult = remember(state.offlineTrackIds, state.storageRefreshKey, state.stats.trackPlayCounts) {
        OfflineStorageCapStore.scanCleanupCandidates(state, vm)
    }
    val totalBytes = scanResult.first
    val candidates = scanResult.second
    val usedMb = totalBytes / (1024f * 1024f)
    val fillFrac = (usedMb / capMb.coerceAtLeast(100).toFloat()).coerceIn(0f, 1f)
    val isOverCap = usedMb > capMb.toFloat()

    PowerV3SectionCard(str.t("מגן אחסון אופליין וניקוי חכם (לפי מיעוט האזנות)", "Smart Offline Storage Cap & Least-Played Cleanup")) {
        Text(
            text = str.t(
                "קבע תקרת נפח להורדות האופליין וזהה שירים כבדים שכמעט לא שמעת כדי לפנות מקום בלחיצה אחת.",
                "Set an offline storage cap and spot heavy least-played downloads to free space in one tap."
            ),
            color = SpotifySubtle,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(8.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(str.t("נפח הורדות בפועל:", "Offline used:"), color = SpotifySubtle, fontSize = 12.5.sp)
            val capLabel = if (capMb >= 1024) String.format(Locale.US, "%.1f GB", capMb / 1024f) else "$capMb MB"
            Text(
                text = String.format(Locale.US, "%.1f MB / %s (%d)", usedMb, capLabel, candidates.size),
                color = if (isOverCap) Color(0xFFFF6E6E) else accent,
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp
            )
        }
        Spacer(Modifier.height(5.dp))
        LinearProgressIndicator(
            progress = { fillFrac },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
            color = if (isOverCap) Color(0xFFFF6E6E) else accent,
            trackColor = Color.White.copy(alpha = 0.10f)
        )
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(listOf(250 to "250MB", 500 to "500MB", 1024 to "1GB", 2048 to "2GB", 4096 to "4GB")) { (mb, lbl) ->
                FilterChip(
                    selected = capMb == mb,
                    onClick = { OfflineStorageCapStore.setCapMb(context, mb) },
                    label = { Text(lbl, fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                )
            }
        }

        if (isOverCap) {
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { vm.pruneOfflineDownloadsToCap(capMb) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6E6E), contentColor = Color.Black),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.CleaningServices, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(str.t("פנה מקום לתקרה (מחק הכי פחות מושמעים)", "Free Space to Cap (Remove Least Played)"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }

        if (candidates.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                str.t("מועמדים מומלצים לפינוי מקום (הכי פחות מושמעים):", "Top cleanup candidates (least played & largest):"),
                color = SpotifyWhite,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(4.dp))
            candidates.take(5).forEach { cand ->
                val mbTxt = String.format(Locale.US, "%.1f MB", cand.sizeBytes / (1024f * 1024f))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(cand.track.title, color = SpotifyWhite, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            str.t("$mbTxt • ${cand.playCount} השמעות • ${cand.track.artist}", "$mbTxt • ${cand.playCount} plays • ${cand.track.artist}"),
                            color = SpotifySubtle,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { vm.deleteSingleOfflineTrackById(cand.track.id, cand.track.title) }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFFFF6E6E), modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
    }
}

// =====================================================================
// SHEET 1: EXACT DURATION TRIP & WORKOUT QUEUE PLANNER SHEET
// =====================================================================

@Composable
fun ExactDurationTripPlannerSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val accent = lgAccent()

    var targetMinutes by remember { mutableIntStateOf(30) }
    var sourceMode by remember { mutableStateOf(TripSourceMode.ALL_LIBRARY) }
    var selectedPlaylistId by remember(state.playlists) { mutableStateOf(state.playlists.firstOrNull()?.id ?: "") }
    var avoidSameArtist by remember { mutableStateOf(true) }
    var applyShield by remember { mutableStateOf(true) }
    var regenTick by remember { mutableIntStateOf(0) }

    val plan = remember(targetMinutes, sourceMode, selectedPlaylistId, avoidSameArtist, applyShield, regenTick, state.likedTracks, state.playlists, state.offlineTrackIds) {
        ExactDurationQueuePlanner.buildPlan(
            context = context,
            state = state,
            targetMinutes = targetMinutes,
            sourceMode = sourceMode,
            playlistId = selectedPlaylistId,
            avoidConsecutiveSameArtist = avoidSameArtist,
            applyVersionShield = applyShield
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF14171F),
        contentColor = SpotifyWhite
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Timer, null, tint = accent, modifier = Modifier.size(22.dp))
                    Text(str.t("מתכנן נסיעה וזמן מדויק", "Exact Duration Trip & Workout Planner"), color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 17.sp)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    str.t("בחר כמה דקות נמשכת הנסיעה או האימון — והאפליקציה תרכיב תור שירים באורך המדויק ביותר!", "Pick your exact trip or workout minutes — OmniBeat packs songs to match your time budget to the second!"),
                    color = SpotifySubtle,
                    fontSize = 12.sp
                )
            }

            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(str.t("משך זמן יעד:", "Target duration:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { targetMinutes = (targetMinutes - 5).coerceAtLeast(5) },
                            shape = CircleShape,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(32.dp)
                        ) { Text("-", color = SpotifyWhite, fontWeight = FontWeight.Black) }
                        Surface(color = accent.copy(alpha = 0.22f), shape = RoundedCornerShape(10.dp)) {
                            Text(
                                str.t("$targetMinutes דקות", "$targetMinutes min"),
                                color = accent,
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                        OutlinedButton(
                            onClick = { targetMinutes = (targetMinutes + 5).coerceAtMost(240) },
                            shape = CircleShape,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(32.dp)
                        ) { Text("+", color = SpotifyWhite, fontWeight = FontWeight.Black) }
                    }
                }
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(15, 20, 30, 45, 60, 90)) { mins ->
                        FilterChip(
                            selected = targetMinutes == mins,
                            onClick = { targetMinutes = mins },
                            label = { Text("${mins}m", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                        )
                    }
                }
            }

            item {
                Text(str.t("מקור שירים:", "Track source:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(TripSourceMode.entries) { mode ->
                        FilterChip(
                            selected = sourceMode == mode,
                            onClick = { sourceMode = mode },
                            label = { Text(str.t(mode.heLabel, mode.enLabel), fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                        )
                    }
                }
                if (sourceMode == TripSourceMode.PLAYLIST && state.playlists.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(state.playlists.take(15)) { pl ->
                            FilterChip(
                                selected = selectedPlaylistId == pl.id,
                                onClick = { selectedPlaylistId = pl.id },
                                label = { Text(pl.name, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                            )
                        }
                    }
                }
            }

            item {
                PowerV3SwitchRow(
                    title = str.t("ללא אותו אמן ברצף", "Avoid back-to-back same artist"),
                    subtitle = "",
                    checked = avoidSameArtist
                ) { avoidSameArtist = it }
                PowerV3SwitchRow(
                    title = str.t("החל מגן גרסאות (סנן Sped Up / Live)", "Apply Version Skip Shield"),
                    subtitle = "",
                    checked = applyShield
                ) { applyShield = it }
            }

            item {
                Surface(color = accent.copy(alpha = 0.14f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = str.t(
                                        "${plan.tracks.size} שירים • אורך מדויק ${formatSonifyTimestamp(plan.totalDurationMs)}",
                                        "${plan.tracks.size} tracks • Exact runtime ${formatSonifyTimestamp(plan.totalDurationMs)}"
                                    ),
                                    color = accent,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 14.sp
                                )
                                val preview = plan.tracks.take(3).joinToString(" • ") { it.title }
                                if (preview.isNotBlank()) {
                                    Text(preview, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            IconButton(onClick = { regenTick++ }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.RestartAlt, null, tint = accent, modifier = Modifier.size(20.dp))
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = plan.tracks.isNotEmpty(),
                                onClick = {
                                    vm.playExactDurationTripQueue(plan.tracks, targetMinutes)
                                    onDismiss()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(str.t("נגן עכשיו", "Play Trip"), fontWeight = FontWeight.Black, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                enabled = plan.tracks.isNotEmpty(),
                                onClick = {
                                    vm.createSmartRulePlaylist(
                                        str.t("סט $targetMinutes דקות", "$targetMinutes-Min Mix"),
                                        str.t("תור מתוזמן מדויק (${formatSonifyTimestamp(plan.totalDurationMs)} • ${plan.tracks.size} שירים)", "Exact duration mix (${formatSonifyTimestamp(plan.totalDurationMs)} • ${plan.tracks.size} tracks)"),
                                        plan.tracks
                                    )
                                    onDismiss()
                                },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.PlaylistAdd, null, tint = SpotifyWhite, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(str.t("שמור פלייליסט", "Save Playlist"), color = SpotifyWhite, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// SHEET 2: PERSONAL TRACK TAGS & TAG MIXES SHEET
// =====================================================================

@Composable
fun PersonalTrackTagsSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val accent = lgAccent()
    val records by PersonalTrackTagsStore.records.collectAsState()
    LaunchedEffect(Unit) { PersonalTrackTagsStore.ensureLoaded(context) }

    val cur = state.currentTrack
    val curTags = cur?.let { records[it.id]?.tags } ?: emptySet()
    var customTagInput by remember { mutableStateOf("") }

    val presets = if (str.isEn) PersonalTrackTagsStore.defaultPresetTagsEn else PersonalTrackTagsStore.defaultPresetTagsHe
    val tagCounts = remember(records) { PersonalTrackTagsStore.allTagCounts(context) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF14171F),
        contentColor = SpotifyWhite
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Star, null, tint = accent, modifier = Modifier.size(22.dp))
                    Text(str.t("תגיות אישיות ומיקסים לפי תג", "Personal Track Tags & Tag Mixes"), color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 17.sp)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    str.t("תייג כל שיר בכמה תגיות שתרצה (אימון, לילה, לימודים...) ונגן מיקס מיידי של כל תגית בלחיצה אחת.", "Tag any song with custom moods or contexts and play instant mixes by tag in one tap."),
                    color = SpotifySubtle,
                    fontSize = 12.sp
                )
            }

            if (cur != null) {
                item {
                    Surface(color = Color.White.copy(alpha = 0.06f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                str.t("תיוג השיר המתנגן כרגע: ${cur.title}", "Tag currently playing: ${cur.title}"),
                                color = accent,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items((presets + curTags.toList()).distinct()) { tag ->
                                    val selected = tag in curTags
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            val added = PersonalTrackTagsStore.toggleTagForTrack(context, cur, tag)
                                            vm.notifyStatus(
                                                if (added) str.t("התגית #$tag נוספה לשיר", "Added #$tag to track")
                                                else str.t("התגית #$tag הוסרה מהשיר", "Removed #$tag from track")
                                            )
                                        },
                                        label = { Text("#$tag", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                                    )
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = customTagInput,
                                    onValueChange = { customTagInput = it },
                                    singleLine = true,
                                    label = { Text(str.t("תגית מותאמת אישית", "Custom tag"), fontSize = 11.5.sp) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                Button(
                                    enabled = customTagInput.trim().isNotBlank(),
                                    onClick = {
                                        val clean = customTagInput.trim().removePrefix("#")
                                        PersonalTrackTagsStore.toggleTagForTrack(context, cur, clean)
                                        vm.notifyStatus(str.t("התגית #$clean נשמרה לשיר", "Saved #$clean tag"))
                                        customTagInput = ""
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                                    Text(str.t("הוסף", "Add"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            if (tagCounts.isEmpty()) {
                item {
                    Text(
                        str.t("עדיין אין שירים מתויגים. נגן שיר ולחץ על תגיות למעלה כדי לבנות אוספי תגיות.", "No tagged tracks yet. Play a track and tap tags above to start building tag mixes."),
                        color = SpotifySubtle,
                        fontSize = 12.5.sp
                    )
                }
            } else {
                item {
                    Text(str.t("התגיות שלך (${tagCounts.size}):", "Your tags (${tagCounts.size}):"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                items(tagCounts, key = { it.first }) { (tag, count) ->
                    Surface(color = Color.White.copy(alpha = 0.05f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("#$tag", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(str.t("$count שירים מתויגים", "$count tagged tracks"), color = SpotifySubtle, fontSize = 11.5.sp)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = {
                                        val tracks = PersonalTrackTagsStore.tracksForTag(context, tag).shuffled()
                                        if (tracks.isNotEmpty()) {
                                            vm.playTrack(tracks.first(), tracks)
                                            vm.notifyStatus(str.t("מנגן מיקס #$tag (${tracks.size} שירים)", "Playing #$tag mix (${tracks.size} tracks)"))
                                            onDismiss()
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(16.dp))
                                    Text(str.t("נגן", "Play"), fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val tracks = PersonalTrackTagsStore.tracksForTag(context, tag)
                                        if (tracks.isNotEmpty()) {
                                            vm.createSmartRulePlaylist("#$tag", str.t("פלייליסט מתגית אישית #$tag (${tracks.size} שירים)", "Generated from personal tag #$tag (${tracks.size} tracks)"), tracks)
                                            onDismiss()
                                        }
                                    },
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Rounded.PlaylistAdd, null, tint = SpotifyWhite, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// SHEET 3: CROSS-PLAYLIST TRACK LOCATOR & PLAYLIST OVERLAP COMPARE
// =====================================================================

@Composable
fun CrossPlaylistLocatorAndCompareSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val accent = lgAccent()

    var activeTab by remember { mutableIntStateOf(0) } // 0 = Track Locator, 1 = Compare 2 Playlists
    var searchQuery by remember { mutableStateOf("") }
    var pickedTrackId by remember(state.currentTrack?.id) { mutableStateOf(state.currentTrack?.id ?: "") }

    val allKnownTracks = remember(state.currentTrack, state.likedTracks, state.playlists, state.recentTracks) {
        val map = LinkedHashMap<String, Track>()
        state.currentTrack?.let { map[it.id] = it }
        state.likedTracks.forEach { if (!map.containsKey(it.id)) map[it.id] = it }
        state.playlists.forEach { pl -> pl.tracks.forEach { if (!map.containsKey(it.id)) map[it.id] = it } }
        state.recentTracks.forEach { if (!map.containsKey(it.id)) map[it.id] = it }
        map.values.toList()
    }
    val targetTrack = allKnownTracks.firstOrNull { it.id == pickedTrackId } ?: state.currentTrack ?: allKnownTracks.firstOrNull()

    var plAId by remember(state.playlists) { mutableStateOf(state.playlists.getOrNull(0)?.id ?: "") }
    var plBId by remember(state.playlists) { mutableStateOf(state.playlists.getOrNull(1)?.id ?: state.playlists.getOrNull(0)?.id ?: "") }
    val plA = state.playlists.firstOrNull { it.id == plAId }
    val plB = state.playlists.firstOrNull { it.id == plBId }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF14171F),
        contentColor = SpotifyWhite
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Search, null, tint = accent, modifier = Modifier.size(22.dp))
                    Text(str.t("מאתר שירים והשוואת פלייליסטים", "Track Locator & Playlist Compare"), color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 17.sp)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        label = { Text(str.t("באיזה פלייליסט השיר?", "Where Is This Song?"), fontSize = 12.sp, fontWeight = FontWeight.Bold) },
                        modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                    )
                    FilterChip(
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 },
                        label = { Text(str.t("השוואת 2 פלייליסטים", "Compare 2 Playlists"), fontSize = 12.sp, fontWeight = FontWeight.Bold) },
                        modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                    )
                }
            }

            if (activeTab == 0) {
                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = SpotifySubtle) },
                        label = { Text(str.t("חפש שיר מהספרייה לבדיקה", "Search any song in library"), fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )
                }
                if (searchQuery.trim().isNotBlank()) {
                    val q = searchQuery.trim().lowercase(Locale.ROOT)
                    val hits = allKnownTracks.filter { it.title.lowercase(Locale.ROOT).contains(q) || it.artist.lowercase(Locale.ROOT).contains(q) }.take(5)
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(hits, key = { it.id }) { t ->
                                AssistChip(
                                    onClick = { pickedTrackId = t.id; searchQuery = "" },
                                    label = { Text("${t.title} - ${t.artist}", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
                            }
                        }
                    }
                }
                if (targetTrack == null || state.playlists.isEmpty()) {
                    item {
                        Text(str.t("נגן שיר או צור פלייליסטים כדי לנהל שיוך מהיר.", "Play a song or create playlists to manage cross-playlist placement."), color = SpotifySubtle, fontSize = 12.5.sp)
                    }
                } else {
                    val presentCount = state.playlists.count { pl -> pl.tracks.any { it.id == targetTrack.id } }
                    item {
                        Surface(color = accent.copy(alpha = 0.14f), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp)) {
                                Text(targetTrack.title, color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    str.t("${targetTrack.artist} • נמצא ב-$presentCount מתוך ${state.playlists.size} פלייליסטים", "${targetTrack.artist} • In $presentCount of ${state.playlists.size} playlists"),
                                    color = accent,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    items(state.playlists, key = { it.id }) { pl ->
                        val isIn = pl.tracks.any { it.id == targetTrack.id }
                        Surface(
                            color = if (isIn) accent.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.04f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().clickable { vm.toggleTrackMembershipInPlaylist(pl.id, targetTrack) }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(pl.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${pl.tracks.size} ${str.t("שירים", "tracks")}", color = SpotifySubtle, fontSize = 11.sp)
                                }
                                Icon(
                                    if (isIn) Icons.Rounded.CheckCircle else Icons.Rounded.Add,
                                    null,
                                    tint = if (isIn) accent else SpotifySubtle,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                if (state.playlists.size < 2) {
                    item {
                        Text(str.t("יש צורך בלפחות 2 פלייליסטים להשוואה.", "Need at least 2 playlists to compare."), color = SpotifySubtle, fontSize = 13.sp)
                    }
                } else {
                    item {
                        Text(str.t("פלייליסט א':", "Playlist A:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(state.playlists, key = { "a_${it.id}" }) { pl ->
                                FilterChip(
                                    selected = plAId == pl.id,
                                    onClick = { plAId = pl.id },
                                    label = { Text("${pl.name} (${pl.tracks.size})", fontSize = 11.5.sp) },
                                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(str.t("פלייליסט ב':", "Playlist B:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(state.playlists, key = { "b_${it.id}" }) { pl ->
                                FilterChip(
                                    selected = plBId == pl.id,
                                    onClick = { plBId = pl.id },
                                    label = { Text("${pl.name} (${pl.tracks.size})", fontSize = 11.5.sp) },
                                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                                )
                            }
                        }
                    }

                    if (plA != null && plB != null) {
                        val bIds = plB.tracks.map { it.id }.toSet()
                        val aIds = plA.tracks.map { it.id }.toSet()
                        val shared = plA.tracks.filter { it.id in bIds }.distinctBy { it.id }
                        val onlyA = plA.tracks.filterNot { it.id in bIds }.distinctBy { it.id }
                        val onlyB = plB.tracks.filterNot { it.id in aIds }.distinctBy { it.id }

                        item {
                            Surface(color = Color.White.copy(alpha = 0.06f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        str.t("חפיפה: ${shared.size} משותפים • ${onlyA.size} רק ב-א' • ${onlyB.size} רק ב-ב'", "Overlap: ${shared.size} shared • ${onlyA.size} only in A • ${onlyB.size} only in B"),
                                        color = accent,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 13.sp
                                    )
                                    if (shared.isNotEmpty()) {
                                        Button(
                                            onClick = {
                                                vm.createSmartRulePlaylist(
                                                    str.t("משותפים: ${plA.name} × ${plB.name}", "Shared: ${plA.name} × ${plB.name}"),
                                                    str.t("שירים שמופיעים בשני הפלייליסטים (${shared.size})", "Tracks appearing in both playlists (${shared.size})"),
                                                    shared
                                                )
                                                onDismiss()
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                                            shape = RoundedCornerShape(50),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(str.t("צור פלייליסט משירים משותפים (${shared.size})", "Create Shared Favorites Playlist (${shared.size})"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            enabled = onlyA.isNotEmpty() && plA.id != plB.id,
                                            onClick = {
                                                vm.replacePlaylistTracks(
                                                    plB.id,
                                                    plB.tracks + onlyA,
                                                    str.t("נוספו ${onlyA.size} שירים חסרים אל ${plB.name}", "Copied ${onlyA.size} missing tracks to ${plB.name}")
                                                )
                                            },
                                            shape = RoundedCornerShape(50),
                                            modifier = Modifier.weight(1f)
                                        ) { Text(str.t("השלם חסרים ל-ב' (+${onlyA.size})", "Sync A→B (+${onlyA.size})"), color = SpotifyWhite, fontSize = 11.sp, maxLines = 1) }
                                        OutlinedButton(
                                            enabled = onlyB.isNotEmpty() && plA.id != plB.id,
                                            onClick = {
                                                vm.replacePlaylistTracks(
                                                    plA.id,
                                                    plA.tracks + onlyB,
                                                    str.t("נוספו ${onlyB.size} שירים חסרים אל ${plA.name}", "Copied ${onlyB.size} missing tracks to ${plA.name}")
                                                )
                                            },
                                            shape = RoundedCornerShape(50),
                                            modifier = Modifier.weight(1f)
                                        ) { Text(str.t("השלם חסרים ל-א' (+${onlyB.size})", "Sync B→A (+${onlyB.size})"), color = SpotifyWhite, fontSize = 11.sp, maxLines = 1) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// SELF-CONTAINED LIQUID GLASS & CLASSIC CARD/SWITCH HELPERS
// =====================================================================

@Composable
private fun PowerV3SectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val lg = LocalLiquidGlass.current
    val accent = if (lg.isActive) lg.resolvedAccent else lgAccent()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintStrength = 0.20f) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, color = accent, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun PowerV3SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val lg = LocalLiquidGlass.current
    val accent = if (lg.isActive) lg.resolvedAccent else lgAccent()
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = SpotifyWhite, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) Text(subtitle, color = SpotifySubtle, fontSize = 11.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF070A0F), checkedTrackColor = accent)
        )
    }
}
