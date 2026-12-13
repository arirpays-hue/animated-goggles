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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

// =====================================================================
// FEATURE 1: CUSTOM NAMED 10-BAND EQ PRESETS MANAGER
// =====================================================================

data class CustomEqPreset(
    val id: String,
    val name: String,
    val bands: List<Int>,
    val savedAtMs: Long
)

object CustomEqPresetsStore {
    private const val PREFS_NAME = "sonify_power_suite_v4_prefs"
    private const val KEY_JSON = "custom_eq_presets_v1"
    private const val MAX_PRESETS = 20

    @Volatile private var loaded = false
    private val _presets = MutableStateFlow<List<CustomEqPreset>>(emptyList())
    val presets: StateFlow<List<CustomEqPreset>> = _presets.asStateFlow()

    fun ensureLoaded(context: Context): List<CustomEqPreset> {
        if (loaded) return _presets.value
        synchronized(this) {
            if (loaded) return _presets.value
            val raw = runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_JSON, null)
            }.getOrNull()
            val out = mutableListOf<CustomEqPreset>()
            if (!raw.isNullOrBlank()) {
                runCatching {
                    val arr = JSONArray(raw)
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val name = o.optString("name", "").trim()
                        val bArr = o.optJSONArray("bands") ?: continue
                        if (name.isBlank() || bArr.length() < 10) continue
                        val bands = List(10) { idx -> bArr.optInt(idx, 0).coerceIn(-12, 12) }
                        out.add(
                            CustomEqPreset(
                                id = o.optString("id", "eq_${System.currentTimeMillis()}_$i"),
                                name = name,
                                bands = bands,
                                savedAtMs = o.optLong("savedAtMs", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }
            _presets.value = out
            loaded = true
            return out
        }
    }

    fun savePreset(context: Context, rawName: String, rawBands: List<Int>): CustomEqPreset? {
        val cleanName = rawName.trim().take(28)
        if (cleanName.isBlank()) return null
        val safeBands = List(10) { i -> rawBands.getOrElse(i) { 0 }.coerceIn(-12, 12) }
        val existing = ensureLoaded(context)
        val preset = CustomEqPreset(
            id = "eqp_${System.currentTimeMillis()}",
            name = cleanName,
            bands = safeBands,
            savedAtMs = System.currentTimeMillis()
        )
        val filtered = existing.filterNot { it.name.equals(cleanName, ignoreCase = true) }
        val next = (listOf(preset) + filtered).take(MAX_PRESETS)
        _presets.value = next
        persist(context, next)
        return preset
    }

    fun deletePreset(context: Context, id: String) {
        val next = ensureLoaded(context).filterNot { it.id == id }
        _presets.value = next
        persist(context, next)
    }

    private fun persist(context: Context, list: List<CustomEqPreset>) {
        val arr = JSONArray()
        list.forEach { p ->
            val bArr = JSONArray()
            p.bands.forEach { bArr.put(it) }
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("bands", bArr)
                put("savedAtMs", p.savedAtMs)
            })
        }
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_JSON, arr.toString()).apply()
        }
    }
}

// =====================================================================
// FEATURE 2: LONG-TRACK & DJ MIX AUTO-RESUME MEMORY (NON-PODCAST TRACKS)
// =====================================================================

data class LongTrackResumeEntry(
    val track: Track,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long
)

data class LongTrackResumeState(
    val enabled: Boolean = true,
    val minDurationMinutes: Int = 12,
    val entries: Map<String, LongTrackResumeEntry> = emptyMap()
)

object LongTrackResumeStore {
    private const val PREFS_NAME = "sonify_power_suite_v4_prefs"
    private const val KEY_JSON = "long_track_resume_v1"
    private const val MAX_ENTRIES = 40

    @Volatile private var loaded = false
    private val _state = MutableStateFlow(LongTrackResumeState())
    val state: StateFlow<LongTrackResumeState> = _state.asStateFlow()

    fun ensureLoaded(context: Context): LongTrackResumeState {
        if (loaded) return _state.value
        synchronized(this) {
            if (loaded) return _state.value
            val raw = runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_JSON, null)
            }.getOrNull()
            if (!raw.isNullOrBlank()) {
                runCatching {
                    val o = JSONObject(raw)
                    val map = LinkedHashMap<String, LongTrackResumeEntry>()
                    val arr = o.optJSONArray("entries")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue
                            val trk = AppStatePersistence.decodeTracks(item.optString("trackJson", "")).firstOrNull() ?: continue
                            val pos = item.optLong("posMs", 0L).coerceAtLeast(0L)
                            val dur = item.optLong("durMs", trk.durationMs).coerceAtLeast(0L)
                            if (pos > 5_000L) {
                                map[trk.id] = LongTrackResumeEntry(
                                    track = trk,
                                    positionMs = pos,
                                    durationMs = dur,
                                    updatedAtMs = item.optLong("updatedAtMs", System.currentTimeMillis())
                                )
                            }
                        }
                    }
                    _state.value = LongTrackResumeState(
                        enabled = o.optBoolean("enabled", true),
                        minDurationMinutes = o.optInt("minDurationMinutes", 12).coerceIn(5, 45),
                        entries = map
                    )
                }
            }
            loaded = true
            return _state.value
        }
    }

    fun updateSettings(context: Context, enabled: Boolean? = null, minMinutes: Int? = null) {
        val cur = ensureLoaded(context)
        val next = cur.copy(
            enabled = enabled ?: cur.enabled,
            minDurationMinutes = (minMinutes ?: cur.minDurationMinutes).coerceIn(5, 45)
        )
        _state.value = next
        persist(context, next)
    }

    fun saveProgressIfEligible(context: Context, track: Track, posMs: Long, durationMs: Long) {
        if (track.isPodcastOrAudiobook || posMs < 12_000L) return
        val cur = ensureLoaded(context)
        if (!cur.enabled) return
        val effectiveDur = durationMs.coerceAtLeast(track.durationMs)
        val minMs = cur.minDurationMinutes * 60_000L
        if (effectiveDur < minMs) return

        // Auto-clear when near the end (>= 94% or last 25 seconds)
        if (posMs >= (effectiveDur * 94L) / 100L || (effectiveDur - posMs) <= 25_000L) {
            clearEntry(context, track.id)
            return
        }

        val map = cur.entries.toMutableMap()
        map[track.id] = LongTrackResumeEntry(
            track = track,
            positionMs = posMs,
            durationMs = effectiveDur,
            updatedAtMs = System.currentTimeMillis()
        )
        val trimmed = if (map.size > MAX_ENTRIES) {
            map.entries.sortedByDescending { it.value.updatedAtMs }.take(MAX_ENTRIES).associate { it.key to it.value }
        } else map
        val next = cur.copy(entries = trimmed)
        _state.value = next
        persist(context, next)
    }

    fun getResumePositionMs(context: Context, track: Track): Long {
        if (track.isPodcastOrAudiobook) return 0L
        val cur = ensureLoaded(context)
        if (!cur.enabled) return 0L
        val entry = cur.entries[track.id] ?: return 0L
        val dur = entry.durationMs.coerceAtLeast(track.durationMs)
        return if (entry.positionMs > 10_000L && (dur == 0L || entry.positionMs < dur - 20_000L)) {
            entry.positionMs
        } else 0L
    }

    fun clearEntry(context: Context, trackId: String) {
        val cur = ensureLoaded(context)
        if (!cur.entries.containsKey(trackId)) return
        val next = cur.copy(entries = cur.entries - trackId)
        _state.value = next
        persist(context, next)
    }

    fun clearAllEntries(context: Context) {
        val cur = ensureLoaded(context)
        val next = cur.copy(entries = emptyMap())
        _state.value = next
        persist(context, next)
    }

    private fun persist(context: Context, st: LongTrackResumeState) {
        val arr = JSONArray()
        st.entries.values.forEach { e ->
            arr.put(JSONObject().apply {
                put("trackJson", AppStatePersistence.encodeTracks(listOf(e.track)))
                put("posMs", e.positionMs)
                put("durMs", e.durationMs)
                put("updatedAtMs", e.updatedAtMs)
            })
        }
        val root = JSONObject().apply {
            put("enabled", st.enabled)
            put("minDurationMinutes", st.minDurationMinutes)
            put("entries", arr)
        }
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_JSON, root.toString()).apply()
        }
    }
}

// =====================================================================
// FEATURE 3: SMART TRACK DURATION GUARD (AUTO-SKIP SKITS & 1-HR MIXES)
// =====================================================================

data class TrackDurationGuardPrefs(
    val enabled: Boolean = false,
    val skipShortEnabled: Boolean = true,
    val minSeconds: Int = 45,
    val skipLongEnabled: Boolean = true,
    val maxMinutes: Int = 10,
    val totalSkippedCount: Int = 0
)

object TrackDurationGuardStore {
    private const val PREFS_NAME = "sonify_power_suite_v4_prefs"
    private const val KEY_JSON = "track_duration_guard_v1"

    @Volatile private var loaded = false
    private val _prefs = MutableStateFlow(TrackDurationGuardPrefs())
    val prefs: StateFlow<TrackDurationGuardPrefs> = _prefs.asStateFlow()

    fun ensureLoaded(context: Context): TrackDurationGuardPrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val raw = runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_JSON, null)
            }.getOrNull()
            if (!raw.isNullOrBlank()) {
                runCatching {
                    val o = JSONObject(raw)
                    _prefs.value = TrackDurationGuardPrefs(
                        enabled = o.optBoolean("enabled", false),
                        skipShortEnabled = o.optBoolean("skipShortEnabled", true),
                        minSeconds = o.optInt("minSeconds", 45).coerceIn(15, 150),
                        skipLongEnabled = o.optBoolean("skipLongEnabled", true),
                        maxMinutes = o.optInt("maxMinutes", 10).coerceIn(5, 45),
                        totalSkippedCount = o.optInt("totalSkippedCount", 0).coerceAtLeast(0)
                    )
                }
            }
            loaded = true
            return _prefs.value
        }
    }

    fun update(context: Context, transform: (TrackDurationGuardPrefs) -> TrackDurationGuardPrefs) {
        val next = transform(ensureLoaded(context))
        _prefs.value = next
        persist(context, next)
    }

    fun shouldAutoSkip(context: Context, track: Track): Boolean {
        val cfg = ensureLoaded(context)
        if (!cfg.enabled || track.isPodcastOrAudiobook) return false
        val dur = track.durationMs
        if (dur <= 0L) return false
        val tooShort = cfg.skipShortEnabled && dur < cfg.minSeconds * 1_000L
        val tooLong = cfg.skipLongEnabled && dur > cfg.maxMinutes * 60_000L
        if (tooShort || tooLong) {
            val next = cfg.copy(totalSkippedCount = cfg.totalSkippedCount + 1)
            _prefs.value = next
            persist(context, next)
            return true
        }
        return false
    }

    private fun persist(context: Context, cfg: TrackDurationGuardPrefs) {
        val o = JSONObject().apply {
            put("enabled", cfg.enabled)
            put("skipShortEnabled", cfg.skipShortEnabled)
            put("minSeconds", cfg.minSeconds)
            put("skipLongEnabled", cfg.skipLongEnabled)
            put("maxMinutes", cfg.maxMinutes)
            put("totalSkippedCount", cfg.totalSkippedCount)
        }
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_JSON, o.toString()).apply()
        }
    }
}

// =====================================================================
// FEATURE 4: ARTIST COOLDOWN SHIELD (ANTI-CLUSTERING IN SHUFFLE & RADIO)
// =====================================================================

data class ArtistCooldownPrefs(
    val enabled: Boolean = false,
    val cooldownSongs: Int = 3
)

object ArtistCooldownStore {
    private const val PREFS_NAME = "sonify_power_suite_v4_prefs"
    private const val KEY_JSON = "artist_cooldown_v1"

    @Volatile private var loaded = false
    private val _prefs = MutableStateFlow(ArtistCooldownPrefs())
    val prefs: StateFlow<ArtistCooldownPrefs> = _prefs.asStateFlow()

    private val recentArtists = ArrayDeque<String>()

    fun ensureLoaded(context: Context): ArtistCooldownPrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val raw = runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_JSON, null)
            }.getOrNull()
            if (!raw.isNullOrBlank()) {
                runCatching {
                    val o = JSONObject(raw)
                    _prefs.value = ArtistCooldownPrefs(
                        enabled = o.optBoolean("enabled", false),
                        cooldownSongs = o.optInt("cooldownSongs", 3).coerceIn(1, 10)
                    )
                }
            }
            loaded = true
            return _prefs.value
        }
    }

    fun update(context: Context, transform: (ArtistCooldownPrefs) -> ArtistCooldownPrefs) {
        val next = transform(ensureLoaded(context))
        _prefs.value = next
        val o = JSONObject().apply {
            put("enabled", next.enabled)
            put("cooldownSongs", next.cooldownSongs)
        }
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_JSON, o.toString()).apply()
        }
    }

    private fun normalizeArtist(raw: String): String =
        raw.substringBefore(",").substringBefore(" feat").substringBefore(" ft.").trim().lowercase(Locale.ROOT)

    fun recordArtistPlayed(artist: String) {
        val norm = normalizeArtist(artist)
        if (norm.length < 2) return
        synchronized(recentArtists) {
            recentArtists.addLast(norm)
            while (recentArtists.size > 16) recentArtists.removeFirst()
        }
    }

    fun isInCooldown(context: Context, artist: String): Boolean {
        val cfg = ensureLoaded(context)
        if (!cfg.enabled) return false
        val norm = normalizeArtist(artist)
        if (norm.length < 2) return false
        synchronized(recentArtists) {
            val window = recentArtists.takeLast(cfg.cooldownSongs)
            return norm in window
        }
    }

    fun recentWindowArtists(context: Context): List<String> {
        val cfg = ensureLoaded(context)
        synchronized(recentArtists) {
            return recentArtists.takeLast(cfg.cooldownSongs)
        }
    }
}

// =====================================================================
// FEATURE 5: LISTEN-LATER INBOX QUEUE ("WATCH LATER" FOR SONGS)
// =====================================================================

data class ListenLaterState(
    val tracks: List<Track> = emptyList(),
    val autoRemoveAfterPlayed: Boolean = true
)

object ListenLaterInboxStore {
    private const val PREFS_NAME = "sonify_power_suite_v4_prefs"
    private const val KEY_JSON = "listen_later_inbox_v1"
    private const val MAX_ITEMS = 120

    @Volatile private var loaded = false
    private val _state = MutableStateFlow(ListenLaterState())
    val state: StateFlow<ListenLaterState> = _state.asStateFlow()

    fun ensureLoaded(context: Context): ListenLaterState {
        if (loaded) return _state.value
        synchronized(this) {
            if (loaded) return _state.value
            val raw = runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_JSON, null)
            }.getOrNull()
            if (!raw.isNullOrBlank()) {
                runCatching {
                    val o = JSONObject(raw)
                    val tracks = AppStatePersistence.decodeTracks(o.optString("tracksJson", "[]"))
                    _state.value = ListenLaterState(
                        tracks = tracks,
                        autoRemoveAfterPlayed = o.optBoolean("autoRemoveAfterPlayed", true)
                    )
                }
            }
            loaded = true
            return _state.value
        }
    }

    fun isSaved(context: Context, trackId: String?): Boolean {
        if (trackId.isNullOrBlank()) return false
        return ensureLoaded(context).tracks.any { it.id == trackId }
    }

    fun toggleTrack(context: Context, track: Track): Boolean {
        val cur = ensureLoaded(context)
        val exists = cur.tracks.any { it.id == track.id }
        val nextTracks = if (exists) {
            cur.tracks.filterNot { it.id == track.id }
        } else {
            (listOf(track) + cur.tracks).take(MAX_ITEMS)
        }
        val next = cur.copy(tracks = nextTracks)
        _state.value = next
        persist(context, next)
        return !exists
    }

    fun removeTrack(context: Context, trackId: String) {
        val cur = ensureLoaded(context)
        if (cur.tracks.none { it.id == trackId }) return
        val next = cur.copy(tracks = cur.tracks.filterNot { it.id == trackId })
        _state.value = next
        persist(context, next)
    }

    fun onTrackFinishedPlaying(context: Context, trackId: String?) {
        if (trackId.isNullOrBlank()) return
        val cur = ensureLoaded(context)
        if (!cur.autoRemoveAfterPlayed) return
        if (cur.tracks.any { it.id == trackId }) {
            removeTrack(context, trackId)
        }
    }

    fun setAutoRemove(context: Context, enabled: Boolean) {
        val cur = ensureLoaded(context)
        val next = cur.copy(autoRemoveAfterPlayed = enabled)
        _state.value = next
        persist(context, next)
    }

    fun clearAll(context: Context) {
        val cur = ensureLoaded(context)
        val next = cur.copy(tracks = emptyList())
        _state.value = next
        persist(context, next)
    }

    private fun persist(context: Context, st: ListenLaterState) {
        val o = JSONObject().apply {
            put("tracksJson", AppStatePersistence.encodeTracks(st.tracks))
            put("autoRemoveAfterPlayed", st.autoRemoveAfterPlayed)
        }
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_JSON, o.toString()).apply()
        }
    }
}

// =====================================================================
// FEATURE 6: PLAYLIST SORTER & DEEP INSIGHTS ENGINE
// =====================================================================

enum class PlaylistSortStrategy(val heLabel: String, val enLabel: String) {
    TITLE_AZ("שם שיר (א-ת / A-Z)", "Title A-Z"),
    ARTIST_AZ("אמן (א-ת / A-Z)", "Artist A-Z"),
    SHORTEST_FIRST("קצר לארוך", "Shortest First"),
    LONGEST_FIRST("ארוך לקצר", "Longest First"),
    MOST_PLAYED("הכי מושמעים קודם", "Most Played First"),
    LEAST_PLAYED("הכי פחות מושמעים (גילוי מחדש)", "Least Played First"),
    OFFLINE_FIRST("אופליין קודם", "Offline Ready First"),
    ARTIST_SPREAD_SHUFFLE("ערבוב קבוע ללא רצף אמן", "Artist-Spread Shuffle"),
    REVERSE("הפוך סדר פלייליסט", "Reverse Order")
}

object PlaylistSorterEngine {
    fun sortTracks(
        tracks: List<Track>,
        strategy: PlaylistSortStrategy,
        playCounts: Map<String, Int>,
        offlineIds: Set<String>
    ): List<Track> {
        if (tracks.size < 2) return tracks
        return when (strategy) {
            PlaylistSortStrategy.TITLE_AZ -> tracks.sortedBy { it.title.trim().lowercase(Locale.ROOT) }
            PlaylistSortStrategy.ARTIST_AZ -> tracks.sortedWith(
                compareBy({ it.artist.trim().lowercase(Locale.ROOT) }, { it.title.trim().lowercase(Locale.ROOT) })
            )
            PlaylistSortStrategy.SHORTEST_FIRST -> tracks.sortedBy { if (it.durationMs > 0L) it.durationMs else Long.MAX_VALUE }
            PlaylistSortStrategy.LONGEST_FIRST -> tracks.sortedByDescending { it.durationMs }
            PlaylistSortStrategy.MOST_PLAYED -> tracks.sortedByDescending { playCounts[it.id] ?: 0 }
            PlaylistSortStrategy.LEAST_PLAYED -> tracks.sortedBy { playCounts[it.id] ?: 0 }
            PlaylistSortStrategy.OFFLINE_FIRST -> tracks.sortedByDescending { it.source == StreamSource.LOCAL || it.id in offlineIds }
            PlaylistSortStrategy.REVERSE -> tracks.reversed()
            PlaylistSortStrategy.ARTIST_SPREAD_SHUFFLE -> {
                val remaining = tracks.shuffled().toMutableList()
                val result = ArrayList<Track>(remaining.size)
                while (remaining.isNotEmpty()) {
                    val lastArtist = result.lastOrNull()?.artist?.trim()?.lowercase(Locale.ROOT)
                    val pickIdx = if (!lastArtist.isNullOrBlank()) {
                        remaining.indexOfFirst { it.artist.trim().lowercase(Locale.ROOT) != lastArtist }.takeIf { it >= 0 } ?: 0
                    } else 0
                    result.add(remaining.removeAt(pickIdx))
                }
                result
            }
        }
    }
}

// =====================================================================
// UI CARD 1: CUSTOM NAMED 10-BAND EQ PRESETS CARD (EQUALIZER & FEATURES)
// =====================================================================

@Composable
fun CustomEqPresetsSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val accent = lgAccent()
    val presets by CustomEqPresetsStore.presets.collectAsState()
    LaunchedEffect(Unit) { CustomEqPresetsStore.ensureLoaded(context) }

    var presetNameInput by remember { mutableStateOf("") }
    val curBands = state.settings.eqBands

    PowerV4SectionCard(str.t("פריסטים שמורים אישיים לאקולייזר (Custom EQ)", "Custom Saved 10-Band EQ Presets")) {
        Text(
            text = str.t(
                "שמור את כוונון 10 הערוצים הנוכחי בשם משלך (למשל: רכב, אימון, אוזניות, לילה) ועבור בין פריסטים בלחיצה אחת.",
                "Save your current 10-band EQ curve under a custom name (e.g. Car, Gym, Night) and switch anytime in one tap."
            ),
            color = SpotifySubtle,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = presetNameInput,
                onValueChange = { presetNameInput = it },
                singleLine = true,
                label = { Text(str.t("שם לפריסט ה-EQ הנוכחי", "Name for current EQ"), fontSize = 11.5.sp) },
                placeholder = { Text(str.t("למשל: בס לאוזניות", "e.g., Warm Bass"), fontSize = 11.5.sp) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            )
            Button(
                enabled = presetNameInput.trim().isNotBlank(),
                onClick = {
                    val saved = CustomEqPresetsStore.savePreset(context, presetNameInput, curBands)
                    if (saved != null) {
                        presetNameInput = ""
                        vm.notifyStatus(str.t("פריסט ה-EQ \"${saved.name}\" נשמר!", "Saved EQ preset \"${saved.name}\"!"))
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                shape = RoundedCornerShape(50)
            ) {
                Icon(Icons.Rounded.SaveAlt, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(str.t("שמור", "Save"), fontWeight = FontWeight.Black, fontSize = 12.sp)
            }
        }

        if (presets.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                str.t("עדיין אין פריסטים אישיים שמורים. כוון את המחוונים למעלה ושמור כאן.", "No custom presets yet. Adjust the sliders above and save your favorite curve here."),
                color = SpotifySubtle,
                fontSize = 11.5.sp
            )
        } else {
            Spacer(Modifier.height(10.dp))
            presets.forEach { preset ->
                val isCurrentMatch = state.settings.eqEnabled && curBands.size >= 10 &&
                    (0 until 10).all { i -> curBands[i] == preset.bands[i] }
                Surface(
                    color = if (isCurrentMatch) accent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable {
                        vm.updateSettings(state.settings.copy(eqEnabled = true, eqPresetIndex = -1, eqBands = preset.bands))
                        vm.notifyStatus(str.t("הופעל פריסט EQ: ${preset.name}", "Applied EQ preset: ${preset.name}"))
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                preset.name,
                                color = if (isCurrentMatch) accent else SpotifyWhite,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val curveSummary = preset.bands.take(5).joinToString(" ") { b -> if (b > 0) "+$b" else "$b" } + " | " +
                                preset.bands.drop(5).joinToString(" ") { b -> if (b > 0) "+$b" else "$b" }
                            Text(curveSummary, color = SpotifySubtle, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isCurrentMatch) {
                                Icon(Icons.Rounded.CheckCircle, null, tint = accent, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                            }
                            IconButton(
                                onClick = { CustomEqPresetsStore.deletePreset(context, preset.id) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFFFF6E6E), modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// UI CARD 2: LONG-TRACK & DJ MIX AUTO-RESUME CARD (PLAYBACK & FEATURES)
// =====================================================================

@Composable
fun LongTrackResumeSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val accent = lgAccent()
    val resumeState by LongTrackResumeStore.state.collectAsState()
    LaunchedEffect(Unit) { LongTrackResumeStore.ensureLoaded(context) }

    PowerV4SectionCard(str.t("המשך אוטומטי למיקסים ושירים ארוכים (DJ Sets & Mixes)", "Auto-Resume Long Tracks & DJ Mixes")) {
        Text(
            text = str.t(
                "שומר אוטומטית את הנקודה המדויקת בסטים של DJ, הופעות ומיקסים ארוכים (מעבר לפודקאסטים) וממשיך בדיוק מאיפה שעצרת.",
                "Automatically saves exact playback positions for DJ sets, live concerts & long mixes so you never lose your spot."
            ),
            color = SpotifySubtle,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(6.dp))
        PowerV4SwitchRow(
            title = str.t("זכור מיקום אוטומטית לשירים ארוכים", "Remember Position for Long Tracks"),
            subtitle = str.t("חל על כל שיר שארוך מ-${resumeState.minDurationMinutes} דקות", "Applies to any track longer than ${resumeState.minDurationMinutes} minutes"),
            checked = resumeState.enabled
        ) { on ->
            LongTrackResumeStore.updateSettings(context, enabled = on)
            vm.notifyStatus(if (on) str.t("שמירת מיקום למיקסים ארוכים הופעלה", "Long-track auto-resume ON") else str.t("שמירת מיקום למיקסים ארוכים כובתה", "Long-track auto-resume OFF"))
        }

        if (resumeState.enabled) {
            Spacer(Modifier.height(6.dp))
            Text(str.t("אורך מינימלי לשמירת מיקום:", "Minimum track length:"), color = SpotifySubtle, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(8, 10, 12, 15, 20, 30)) { mins ->
                    FilterChip(
                        selected = resumeState.minDurationMinutes == mins,
                        onClick = { LongTrackResumeStore.updateSettings(context, minMinutes = mins) },
                        label = { Text("${mins}m+", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                    )
                }
            }
        }

        val savedList = remember(resumeState.entries) {
            resumeState.entries.values.sortedByDescending { it.updatedAtMs }
        }
        if (savedList.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    str.t("מיקסים באמצע האזנה (${savedList.size})", "In-progress long tracks (${savedList.size})"),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp
                )
                TextButton(onClick = { LongTrackResumeStore.clearAllEntries(context) }) {
                    Text(str.t("נקה הכל", "Clear All"), color = Color(0xFFFF6E6E), fontSize = 11.5.sp)
                }
            }
            savedList.take(5).forEach { entry ->
                Surface(
                    color = Color.White.copy(alpha = 0.05f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable {
                        vm.playTrack(entry.track, listOf(entry.track), startAtMs = entry.positionMs, autoPlay = true)
                        vm.setShowSettings(false)
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(entry.track.title, color = SpotifyWhite, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${formatSonifyTimestamp(entry.positionMs)} / ${formatSonifyTimestamp(entry.durationMs)} • ${entry.track.artist}",
                                color = accent,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { LongTrackResumeStore.clearEntry(context, entry.track.id) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.DeleteOutline, null, tint = SpotifySubtle, modifier = Modifier.size(17.dp))
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// UI CARD 3: TRACK DURATION GUARD + ARTIST COOLDOWN (PRIVACY & TASTE)
// =====================================================================

@Composable
fun PlaybackGuardsSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val accent = lgAccent()
    val durCfg by TrackDurationGuardStore.prefs.collectAsState()
    val coolCfg by ArtistCooldownStore.prefs.collectAsState()
    LaunchedEffect(Unit) {
        TrackDurationGuardStore.ensureLoaded(context)
        ArtistCooldownStore.ensureLoaded(context)
    }

    PowerV4SectionCard(str.t("מגן אורך שירים ומניעת רצף אמן (Duration & Cooldown)", "Track Duration Guard & Artist Cooldown")) {
        // PART A: TRACK DURATION GUARD
        PowerV4SwitchRow(
            title = str.t("מגן אורך שירים אוטומטי (Shuffle / רדיו)", "Smart Track Duration Guard (Shuffle / Radio)"),
            subtitle = if (durCfg.totalSkippedCount > 0) {
                str.t("דולגו עד היום ${durCfg.totalSkippedCount} קטעי מעבר/מיקסים ארוכים", "Auto-skipped ${durCfg.totalSkippedCount} skits/long tracks so far")
            } else {
                str.t("מדלג אוטומטית על קטעי מעבר קצרים מדי או סטים ארוכים מדי", "Auto-skips ultra-short skits or overly long mixes in auto queues")
            },
            checked = durCfg.enabled
        ) { on ->
            TrackDurationGuardStore.update(context) { it.copy(enabled = on) }
            vm.notifyStatus(if (on) str.t("מגן אורך שירים הופעל", "Track Duration Guard ON") else str.t("מגן אורך שירים כובה", "Track Duration Guard OFF"))
        }

        if (durCfg.enabled) {
            Spacer(Modifier.height(6.dp))
            Text(str.t("דלג על שירים קצרים מ:", "Skip tracks shorter than:"), color = SpotifySubtle, fontSize = 11.5.sp)
            Spacer(Modifier.height(4.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(0, 30, 45, 60, 90)) { sec ->
                    val sel = (sec == 0 && !durCfg.skipShortEnabled) || (durCfg.skipShortEnabled && durCfg.minSeconds == sec)
                    FilterChip(
                        selected = sel,
                        onClick = {
                            TrackDurationGuardStore.update(context) {
                                if (sec == 0) it.copy(skipShortEnabled = false)
                                else it.copy(skipShortEnabled = true, minSeconds = sec)
                            }
                        },
                        label = { Text(if (sec == 0) str.t("ללא", "Off") else "${sec}s", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(str.t("דלג על שירים ארוכים מ:", "Skip tracks longer than:"), color = SpotifySubtle, fontSize = 11.5.sp)
            Spacer(Modifier.height(4.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(0, 7, 10, 15, 25)) { mins ->
                    val sel = (mins == 0 && !durCfg.skipLongEnabled) || (durCfg.skipLongEnabled && durCfg.maxMinutes == mins)
                    FilterChip(
                        selected = sel,
                        onClick = {
                            TrackDurationGuardStore.update(context) {
                                if (mins == 0) it.copy(skipLongEnabled = false)
                                else it.copy(skipLongEnabled = true, maxMinutes = mins)
                            }
                        },
                        label = { Text(if (mins == 0) str.t("ללא", "Off") else "${mins}m", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        Spacer(Modifier.height(8.dp))

        // PART B: ARTIST COOLDOWN SHIELD
        PowerV4SwitchRow(
            title = str.t("מניעת רצף של אותו אמן (Artist Cooldown)", "Artist Cooldown Shield (Anti-Clustering)"),
            subtitle = str.t(
                "ב-Shuffle וברדיו — מונע מאותו אמן להתנגן שוב במהלך ${coolCfg.cooldownSongs} השירים הבאים",
                "In Shuffle & Radio — prevents the same artist from repeating within the next ${coolCfg.cooldownSongs} songs"
            ),
            checked = coolCfg.enabled
        ) { on ->
            ArtistCooldownStore.update(context) { it.copy(enabled = on) }
            vm.notifyStatus(if (on) str.t("מניעת רצף אמן הופעלה (${coolCfg.cooldownSongs} שירים)", "Artist Cooldown ON (${coolCfg.cooldownSongs} songs)") else str.t("מניעת רצף אמן כובתה", "Artist Cooldown OFF"))
        }

        if (coolCfg.enabled) {
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(1, 2, 3, 5, 8)) { gap ->
                    FilterChip(
                        selected = coolCfg.cooldownSongs == gap,
                        onClick = { ArtistCooldownStore.update(context) { it.copy(cooldownSongs = gap) } },
                        label = { Text(str.t("$gap שירים הפרש", "$gap-song gap"), fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                    )
                }
            }
        }
    }
}

// =====================================================================
// SHEET 1: LISTEN-LATER INBOX QUEUE ("WATCH LATER" FOR SONGS)
// =====================================================================

@Composable
fun ListenLaterInboxSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val accent = lgAccent()
    val inboxState by ListenLaterInboxStore.state.collectAsState()
    LaunchedEffect(Unit) { ListenLaterInboxStore.ensureLoaded(context) }

    val cur = state.currentTrack
    val curInInbox = cur != null && inboxState.tracks.any { it.id == cur.id }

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
                    Icon(Icons.Rounded.AccessTime, null, tint = accent, modifier = Modifier.size(22.dp))
                    Text(
                        str.t("תיבת \"אשמע אחר כך\" (${inboxState.tracks.size})", "Listen Later Inbox (${inboxState.tracks.size})"),
                        color = SpotifyWhite,
                        fontWeight = FontWeight.Black,
                        fontSize = 17.sp
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    str.t(
                        "שמור כאן שירים ופרקים שתרצה להאזין להם מאוחר יותר — בלי להעמיס על השירים שאהבת או הפלייליסטים הקבועים.",
                        "Save tracks & episodes to check out later — keeping Liked Songs and permanent playlists clean."
                    ),
                    color = SpotifySubtle,
                    fontSize = 12.sp
                )
            }

            if (cur != null) {
                item {
                    Surface(color = Color.White.copy(alpha = 0.06f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(cur.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(cur.artist, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Button(
                                onClick = { vm.toggleCurrentTrackInListenLater() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (curInInbox) Color(0xFFFF6E6E) else accent,
                                    contentColor = Color.Black
                                ),
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Icon(if (curInInbox) Icons.Rounded.CheckCircle else Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    if (curInInbox) str.t("הסר", "Remove") else str.t("שמור לאחר כך", "Save Later"),
                                    fontWeight = FontWeight.Black,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                    }
                }
            }

            item {
                PowerV4SwitchRow(
                    title = str.t("הסר אוטומטית לאחר האזנה מלאה", "Auto-remove after finishing playback"),
                    subtitle = str.t("מנקה שירים מהתיבה מיד אחרי ששמעת אותם עד הסוף", "Automatically clears items once you finish playing them"),
                    checked = inboxState.autoRemoveAfterPlayed
                ) { ListenLaterInboxStore.setAutoRemove(context, it) }
            }

            if (inboxState.tracks.isEmpty()) {
                item {
                    Text(
                        str.t("התיבה ריקה כרגע. שמור כאן שירים חדשים, אלבומים או פרקים לפעם הבאה.", "Your Listen Later inbox is empty. Save tracks here for your next session."),
                        color = SpotifySubtle,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            } else {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                vm.playListenLaterInbox()
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("נגן הכל (${inboxState.tracks.size})", "Play All (${inboxState.tracks.size})"), fontWeight = FontWeight.Black, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                vm.createSmartRulePlaylist(
                                    str.t("אשמע אחר כך", "Listen Later"),
                                    str.t("נשמר מתיבת אשמע אחר כך (${inboxState.tracks.size} שירים)", "Saved from Listen Later inbox (${inboxState.tracks.size} tracks)"),
                                    inboxState.tracks
                                )
                                onDismiss()
                            },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PlaylistAdd, null, tint = SpotifyWhite, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("הפוך לפלייליסט", "To Playlist"), color = SpotifyWhite, fontSize = 12.sp)
                        }
                    }
                }

                items(inboxState.tracks, key = { it.id }) { trk ->
                    Surface(
                        color = Color.White.copy(alpha = 0.05f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().clickable {
                            vm.playTrack(trk, inboxState.tracks, autoPlay = true)
                            vm.setShowSettings(false)
                            onDismiss()
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(trk.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val durTxt = if (trk.durationMs > 0L) " • ${formatSonifyTimestamp(trk.durationMs)}" else ""
                                Text("${trk.artist}$durTxt", color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { ListenLaterInboxStore.removeTrack(context, trk.id) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFFFF6E6E), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                item {
                    OutlinedButton(
                        onClick = { ListenLaterInboxStore.clearAll(context) },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, Color(0xFFFF6E6E).copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(str.t("רוקן תיבת אשמע אחר כך", "Clear Listen Later Inbox"), color = Color(0xFFFF6E6E), fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

// =====================================================================
// SHEET 2: SMART PLAYLIST SORTER & DEEP INSIGHTS STUDIO
// =====================================================================

@Composable
fun PlaylistSorterAndStatsSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val accent = lgAccent()
    var selectedPlId by remember(state.playlists) { mutableStateOf(state.playlists.firstOrNull()?.id ?: "") }
    val selectedPl = state.playlists.firstOrNull { it.id == selectedPlId } ?: state.playlists.firstOrNull()
    var undoSnapshot by remember { mutableStateOf<Pair<String, List<Track>>?>(null) }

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
                    Icon(Icons.Rounded.BarChart, null, tint = accent, modifier = Modifier.size(22.dp))
                    Text(str.t("מיון קבוע וניתוח עומק לפלייליסטים", "Playlist Sorter & Deep Insights"), color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 17.sp)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    str.t("סדר לצמיתות כל פלייליסט לפי אמן, אורך, כמות השמעות או ערבוב ללא רצף אמן — וצפה בסטטיסטיקות המלאות שלו.", "Permanently sort any playlist by artist, duration, play count or anti-cluster shuffle — plus full runtime & artist stats."),
                    color = SpotifySubtle,
                    fontSize = 12.sp
                )
            }

            if (state.playlists.isEmpty()) {
                item {
                    Text(str.t("אין עדיין פלייליסטים בספרייה.", "No playlists in your library yet."), color = SpotifySubtle, fontSize = 13.sp)
                }
            } else {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(state.playlists, key = { it.id }) { pl ->
                            FilterChip(
                                selected = selectedPl?.id == pl.id,
                                onClick = { selectedPlId = pl.id },
                                label = { Text("${pl.name} (${pl.tracks.size})", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                            )
                        }
                    }
                }

                if (selectedPl != null) {
                    val trks = selectedPl.tracks
                    val totalMs = trks.sumOf { if (it.durationMs > 0L) it.durationMs else 205_000L }
                    val avgMs = if (trks.isNotEmpty()) totalMs / trks.size else 0L
                    val offlineCnt = trks.count { it.source == StreamSource.LOCAL || it.id in state.offlineTrackIds }
                    val offlinePct = if (trks.isNotEmpty()) (offlineCnt * 100) / trks.size else 0
                    val topArtists = trks.filter { it.artist.isNotBlank() }
                        .groupBy { it.artist.trim() }
                        .entries.sortedByDescending { it.value.size }
                        .take(3)
                        .joinToString(" • ") { "${it.key} (${it.value.size})" }

                    item {
                        Surface(color = accent.copy(alpha = 0.14f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(selectedPl.name, color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 14.5.sp)
                                Text(
                                    str.t(
                                        "${trks.size} שירים • אורך כולל ${formatSonifyTimestamp(totalMs)} • ממוצע ${formatSonifyTimestamp(avgMs)}",
                                        "${trks.size} tracks • Total ${formatSonifyTimestamp(totalMs)} • Avg ${formatSonifyTimestamp(avgMs)}"
                                    ),
                                    color = accent,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                                Text(
                                    str.t("זמינות אופליין: $offlineCnt/${trks.size} ($offlinePct%)", "Offline coverage: $offlineCnt/${trks.size} ($offlinePct%)"),
                                    color = SpotifySubtle,
                                    fontSize = 11.5.sp
                                )
                                if (topArtists.isNotBlank()) {
                                    Text(
                                        str.t("אמנים מובילים: $topArtists", "Top artists: $topArtists"),
                                        color = SpotifySubtle,
                                        fontSize = 11.5.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    undoSnapshot?.takeIf { it.first == selectedPl.id }?.let { (plId, prevOrder) ->
                        item {
                            OutlinedButton(
                                onClick = {
                                    vm.replacePlaylistTracks(
                                        plId,
                                        prevOrder,
                                        str.t("סדר הפלייליסט הקודם שוחזר!", "Restored previous playlist order!")
                                    )
                                    undoSnapshot = null
                                },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, accent),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Restore, null, tint = accent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(str.t("בטל מיון אחרון (Undo)", "Undo Last Sort"), color = accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }

                    item {
                        Text(str.t("בחר שיטת מיון קבוע לפלייליסט:", "Choose permanent sort order:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }

                    items(PlaylistSortStrategy.entries) { strategy ->
                        Surface(
                            color = Color.White.copy(alpha = 0.05f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().clickable(enabled = trks.size >= 2) {
                                undoSnapshot = selectedPl.id to trks
                                vm.sortPlaylistPermanently(selectedPl.id, strategy)
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    str.t(strategy.heLabel, strategy.enLabel),
                                    color = if (trks.size >= 2) SpotifyWhite else SpotifySubtle,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Icon(
                                    if (strategy == PlaylistSortStrategy.ARTIST_SPREAD_SHUFFLE) Icons.Rounded.Shuffle else Icons.Rounded.Tune,
                                    null,
                                    tint = accent,
                                    modifier = Modifier.size(18.dp)
                                )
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
private fun PowerV4SectionCard(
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
private fun PowerV4SwitchRow(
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
