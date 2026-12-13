@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.content.Intent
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

// =====================================================================
// FEATURE 1: VERSION SKIP SHIELD (AUTO-SKIP SPED UP / SLOWED / LIVE / KARAOKE)
// =====================================================================

data class VersionSkipShieldPrefs(
    val enabled: Boolean = false,
    val skipSpedUp: Boolean = true,
    val skipSlowedReverb: Boolean = true,
    val skipNightcore: Boolean = true,
    val skipLive: Boolean = false,
    val skipKaraoke: Boolean = true,
    val skipInstrumental: Boolean = false,
    val skip8DAudio: Boolean = true,
    val skipRemix: Boolean = false,
    val customKeywordsCsv: String = "",
    val totalSkippedCount: Int = 0
)

object VersionSkipShieldStore {
    private const val PREFS_NAME = "sonify_power_suite_v2_prefs"
    private const val KEY_JSON = "version_skip_shield_v1"

    @Volatile private var loaded = false
    private val _prefs = MutableStateFlow(VersionSkipShieldPrefs())
    val prefs: StateFlow<VersionSkipShieldPrefs> = _prefs.asStateFlow()

    fun ensureLoaded(context: Context): VersionSkipShieldPrefs {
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
                    _prefs.value = VersionSkipShieldPrefs(
                        enabled = o.optBoolean("enabled", false),
                        skipSpedUp = o.optBoolean("skipSpedUp", true),
                        skipSlowedReverb = o.optBoolean("skipSlowedReverb", true),
                        skipNightcore = o.optBoolean("skipNightcore", true),
                        skipLive = o.optBoolean("skipLive", false),
                        skipKaraoke = o.optBoolean("skipKaraoke", true),
                        skipInstrumental = o.optBoolean("skipInstrumental", false),
                        skip8DAudio = o.optBoolean("skip8DAudio", true),
                        skipRemix = o.optBoolean("skipRemix", false),
                        customKeywordsCsv = o.optString("customKeywordsCsv", ""),
                        totalSkippedCount = o.optInt("totalSkippedCount", 0).coerceAtLeast(0)
                    )
                }
            }
            loaded = true
            return _prefs.value
        }
    }

    fun update(context: Context, transform: (VersionSkipShieldPrefs) -> VersionSkipShieldPrefs) {
        val next = transform(ensureLoaded(context))
        _prefs.value = next
        persist(context, next)
    }

    fun recordSkipped(context: Context, count: Int = 1) {
        if (count <= 0) return
        val cur = ensureLoaded(context)
        val next = cur.copy(totalSkippedCount = (cur.totalSkippedCount + count).coerceAtLeast(0))
        _prefs.value = next
        persist(context, next)
    }

    fun matchReason(context: Context, track: Track): String? {
        val cfg = ensureLoaded(context)
        if (!cfg.enabled || track.isPodcastOrAudiobook) return null
        val hay = "${track.title} ${track.album}".lowercase(Locale.ROOT)
        if (cfg.skipSpedUp && (hay.contains("sped up") || hay.contains("speed up") || hay.contains("fast version"))) {
            return "Sped Up"
        }
        if (cfg.skipSlowedReverb && (hay.contains("slowed") || hay.contains("reverb") || hay.contains("chopped"))) {
            return "Slowed + Reverb"
        }
        if (cfg.skipNightcore && hay.contains("nightcore")) {
            return "Nightcore"
        }
        if (cfg.skipKaraoke && (hay.contains("karaoke") || hay.contains("קריוקי") || hay.contains("backing track"))) {
            return "Karaoke"
        }
        if (cfg.skipInstrumental && (hay.contains("instrumental") || hay.contains("אינסטרומנטל") || hay.contains("ללא מילים"))) {
            return "Instrumental"
        }
        if (cfg.skip8DAudio && (hay.contains("8d audio") || hay.contains("8d ") || hay.contains("(8d)") || hay.contains("16d"))) {
            return "8D Audio"
        }
        if (cfg.skipLive && (hay.contains("(live") || hay.contains("[live") || hay.contains("live at") || hay.contains("בהופעה") || hay.contains("הופעה חיה"))) {
            return "Live"
        }
        if (cfg.skipRemix && (hay.contains("remix") || hay.contains("רמיקס"))) {
            return "Remix"
        }
        val customs = cfg.customKeywordsCsv
            .split(",", "\n", ";")
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.length >= 2 }
        for (kw in customs) {
            if (hay.contains(kw)) return kw
        }
        return null
    }

    fun shouldAutoSkip(context: Context, track: Track): Boolean = matchReason(context, track) != null

    private fun persist(context: Context, cfg: VersionSkipShieldPrefs) {
        val o = JSONObject().apply {
            put("enabled", cfg.enabled)
            put("skipSpedUp", cfg.skipSpedUp)
            put("skipSlowedReverb", cfg.skipSlowedReverb)
            put("skipNightcore", cfg.skipNightcore)
            put("skipLive", cfg.skipLive)
            put("skipKaraoke", cfg.skipKaraoke)
            put("skipInstrumental", cfg.skipInstrumental)
            put("skip8DAudio", cfg.skip8DAudio)
            put("skipRemix", cfg.skipRemix)
            put("customKeywordsCsv", cfg.customKeywordsCsv)
            put("totalSkippedCount", cfg.totalSkippedCount)
        }
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_JSON, o.toString()).apply()
        }
    }
}

// =====================================================================
// FEATURE 2: PER-TRACK PLAYBACK SPEED MEMORY (0.75x - 2.0x)
// =====================================================================

data class TrackSpeedRule(
    val trackId: String,
    val title: String,
    val artist: String,
    val speed: Float
)

object TrackSpeedMemoryStore {
    private const val PREFS_NAME = "sonify_power_suite_v2_prefs"
    private const val KEY_JSON = "per_track_speed_rules_v1"

    @Volatile private var loaded = false
    private val _rules = MutableStateFlow<Map<String, TrackSpeedRule>>(emptyMap())
    val rules: StateFlow<Map<String, TrackSpeedRule>> = _rules.asStateFlow()

    fun ensureLoaded(context: Context): Map<String, TrackSpeedRule> {
        if (loaded) return _rules.value
        synchronized(this) {
            if (loaded) return _rules.value
            val raw = runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_JSON, null)
            }.getOrNull()
            val out = LinkedHashMap<String, TrackSpeedRule>()
            if (!raw.isNullOrBlank()) {
                runCatching {
                    val arr = JSONArray(raw)
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("id", "").trim()
                        val spd = o.optDouble("speed", 1.0).toFloat().coerceIn(0.60f, 2.25f)
                        if (id.isNotBlank() && kotlin.math.abs(spd - 1.0f) >= 0.02f) {
                            out[id] = TrackSpeedRule(
                                trackId = id,
                                title = o.optString("title", ""),
                                artist = o.optString("artist", ""),
                                speed = spd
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

    fun getSpeedForTrack(context: Context, trackId: String?): Float? {
        if (trackId.isNullOrBlank()) return null
        return ensureLoaded(context)[trackId]?.speed
    }

    fun setSpeedForTrack(context: Context, track: Track, speed: Float) {
        val clamped = speed.coerceIn(0.60f, 2.25f)
        val cur = ensureLoaded(context).toMutableMap()
        if (kotlin.math.abs(clamped - 1.0f) < 0.02f) {
            cur.remove(track.id)
        } else {
            cur[track.id] = TrackSpeedRule(
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                speed = clamped
            )
        }
        val trimmed = if (cur.size > 120) cur.entries.toList().takeLast(120).associate { it.key to it.value } else cur
        _rules.value = trimmed
        persist(context, trimmed)
    }

    fun removeSpeedRule(context: Context, trackId: String) {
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

    private fun persist(context: Context, map: Map<String, TrackSpeedRule>) {
        val arr = JSONArray()
        map.values.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.trackId)
                put("title", r.title)
                put("artist", r.artist)
                put("speed", r.speed.toDouble())
            })
        }
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_JSON, arr.toString()).apply()
        }
    }
}

// =====================================================================
// FEATURE 3: SAVED QUEUE SNAPSHOTS (SAVE & SWITCH MULTIPLE QUEUES)
// =====================================================================

data class SavedQueueSnapshot(
    val id: String,
    val name: String,
    val tracks: List<Track>,
    val currentIndex: Int,
    val positionMs: Long,
    val savedAtMs: Long
)

object SavedQueueSnapshotsStore {
    private const val PREFS_NAME = "sonify_power_suite_v2_prefs"
    private const val KEY_JSON = "saved_queue_snapshots_v1"
    private const val MAX_SNAPSHOTS = 15

    @Volatile private var loaded = false
    private val _snapshots = MutableStateFlow<List<SavedQueueSnapshot>>(emptyList())
    val snapshots: StateFlow<List<SavedQueueSnapshot>> = _snapshots.asStateFlow()

    fun ensureLoaded(context: Context): List<SavedQueueSnapshot> {
        if (loaded) return _snapshots.value
        synchronized(this) {
            if (loaded) return _snapshots.value
            val raw = runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_JSON, null)
            }.getOrNull()
            val out = mutableListOf<SavedQueueSnapshot>()
            if (!raw.isNullOrBlank()) {
                runCatching {
                    val arr = JSONArray(raw)
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val tracksJson = o.optString("tracksJson", "[]")
                        val tracks = AppStatePersistence.decodeTracks(tracksJson)
                        if (tracks.isEmpty()) continue
                        out.add(
                            SavedQueueSnapshot(
                                id = o.optString("id", "q_${System.currentTimeMillis()}_$i"),
                                name = o.optString("name", "Queue"),
                                tracks = tracks,
                                currentIndex = o.optInt("currentIndex", 0).coerceIn(0, tracks.lastIndex),
                                positionMs = o.optLong("positionMs", 0L).coerceAtLeast(0L),
                                savedAtMs = o.optLong("savedAtMs", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }
            _snapshots.value = out
            loaded = true
            return out
        }
    }

    fun saveSnapshot(
        context: Context,
        name: String,
        tracks: List<Track>,
        currentIndex: Int,
        positionMs: Long
    ): SavedQueueSnapshot? {
        if (tracks.isEmpty()) return null
        val safeTracks = tracks.take(120)
        val safeIdx = currentIndex.coerceIn(0, safeTracks.lastIndex)
        val snap = SavedQueueSnapshot(
            id = "qsnap_${System.currentTimeMillis()}",
            name = name.trim().ifBlank { safeTracks[safeIdx].title.take(28) },
            tracks = safeTracks,
            currentIndex = safeIdx,
            positionMs = positionMs.coerceAtLeast(0L),
            savedAtMs = System.currentTimeMillis()
        )
        val next = (listOf(snap) + ensureLoaded(context)).take(MAX_SNAPSHOTS)
        _snapshots.value = next
        persist(context, next)
        return snap
    }

    fun deleteSnapshot(context: Context, id: String) {
        val next = ensureLoaded(context).filterNot { it.id == id }
        _snapshots.value = next
        persist(context, next)
    }

    private fun persist(context: Context, list: List<SavedQueueSnapshot>) {
        val arr = JSONArray()
        list.forEach { snap ->
            arr.put(JSONObject().apply {
                put("id", snap.id)
                put("name", snap.name)
                put("tracksJson", AppStatePersistence.encodeTracks(snap.tracks))
                put("currentIndex", snap.currentIndex)
                put("positionMs", snap.positionMs)
                put("savedAtMs", snap.savedAtMs)
            })
        }
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_JSON, arr.toString()).apply()
        }
    }
}

// =====================================================================
// FEATURE 4: GENTLE MUSIC WAKE-UP (DAILY ALARM WITH GRADUAL VOLUME RAMP)
// =====================================================================

enum class GentleWakeSource(val heLabel: String, val enLabel: String) {
    LIKED("שירים שאהבתי", "Liked Songs"),
    OFFLINE("הורדות אופליין", "Offline Downloads"),
    PLAYLIST("פלייליסט נבחר", "Chosen Playlist")
}

data class GentleWakePrefs(
    val enabled: Boolean = false,
    val wakeHour: Int = 7,
    val wakeMinute: Int = 0,
    val rampSeconds: Int = 30,
    val targetVolumePct: Int = 65,
    val source: GentleWakeSource = GentleWakeSource.LIKED,
    val playlistId: String = "",
    val lastTriggeredDayKey: String = ""
)

object GentleWakeStore {
    private const val PREFS_NAME = "sonify_power_suite_v2_prefs"
    private const val KEY_JSON = "gentle_wake_prefs_v1"

    @Volatile private var loaded = false
    private val _prefs = MutableStateFlow(GentleWakePrefs())
    val prefs: StateFlow<GentleWakePrefs> = _prefs.asStateFlow()

    fun ensureLoaded(context: Context): GentleWakePrefs {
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
                    val srcName = o.optString("source", GentleWakeSource.LIKED.name)
                    val src = GentleWakeSource.entries.firstOrNull { it.name == srcName } ?: GentleWakeSource.LIKED
                    _prefs.value = GentleWakePrefs(
                        enabled = o.optBoolean("enabled", false),
                        wakeHour = o.optInt("wakeHour", 7).coerceIn(0, 23),
                        wakeMinute = o.optInt("wakeMinute", 0).coerceIn(0, 59),
                        rampSeconds = o.optInt("rampSeconds", 30).coerceIn(10, 90),
                        targetVolumePct = o.optInt("targetVolumePct", 65).coerceIn(25, 100),
                        source = src,
                        playlistId = o.optString("playlistId", ""),
                        lastTriggeredDayKey = o.optString("lastTriggeredDayKey", "")
                    )
                }
            }
            loaded = true
            return _prefs.value
        }
    }

    fun update(context: Context, transform: (GentleWakePrefs) -> GentleWakePrefs) {
        val next = transform(ensureLoaded(context))
        _prefs.value = next
        persist(context, next)
    }

    fun shouldTriggerWakeNow(context: Context): Boolean {
        val cfg = ensureLoaded(context)
        if (!cfg.enabled) return false
        val cal = Calendar.getInstance()
        val dayKey = String.format(
            Locale.US, "%04d-%02d-%02d",
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)
        )
        if (cfg.lastTriggeredDayKey == dayKey) return false
        val nowMins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val targetMins = cfg.wakeHour * 60 + cfg.wakeMinute
        if (nowMins in targetMins..(targetMins + 2)) {
            update(context) { it.copy(lastTriggeredDayKey = dayKey) }
            return true
        }
        return false
    }

    private fun persist(context: Context, cfg: GentleWakePrefs) {
        val o = JSONObject().apply {
            put("enabled", cfg.enabled)
            put("wakeHour", cfg.wakeHour)
            put("wakeMinute", cfg.wakeMinute)
            put("rampSeconds", cfg.rampSeconds)
            put("targetVolumePct", cfg.targetVolumePct)
            put("source", cfg.source.name)
            put("playlistId", cfg.playlistId)
            put("lastTriggeredDayKey", cfg.lastTriggeredDayKey)
        }
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_JSON, o.toString()).apply()
        }
    }
}

// =====================================================================
// FEATURE 5: SMART RULE PLAYLIST ENGINE (DYNAMIC FILTERING FROM LIBRARY)
// =====================================================================

enum class SmartRuleSource(val heLabel: String, val enLabel: String) {
    ALL_LIBRARY("כל הספרייה", "All Library"),
    LIKED_ONLY("אהובים בלבד", "Liked Only"),
    OFFLINE_ONLY("זמין באופליין", "Offline Ready"),
    LOCAL_ONLY("קבצי מכשיר", "Local Files"),
    PODCASTS_ONLY("פודקאסטים", "Podcasts")
}

enum class SmartRuleDuration(val heLabel: String, val enLabel: String) {
    ANY("הכל", "Any"),
    SHORT("קצר (<3 דק')", "Short (<3m)"),
    MEDIUM("בינוני (3-5 דק')", "Mid (3-5m)"),
    LONG("ארוך (>5 דק')", "Long (>5m)")
}

enum class SmartRuleSort(val heLabel: String, val enLabel: String) {
    SHUFFLE("ערבוב חכם", "Smart Mix"),
    SHORTEST("קצר לארוך", "Shortest"),
    LONGEST("ארוך לקצר", "Longest"),
    ARTIST_AZ("אמן א-ת / A-Z", "Artist A-Z")
}

data class SmartRulePlaylistSpec(
    val source: SmartRuleSource = SmartRuleSource.ALL_LIBRARY,
    val duration: SmartRuleDuration = SmartRuleDuration.ANY,
    val includeKeyword: String = "",
    val excludeKeyword: String = "",
    val applyVersionShield: Boolean = true,
    val sort: SmartRuleSort = SmartRuleSort.SHUFFLE,
    val maxTracks: Int = 35
)

object SmartRulePlaylistEngine {
    fun evaluate(
        context: Context,
        state: UiState,
        spec: SmartRulePlaylistSpec
    ): List<Track> {
        val pool = LinkedHashMap<String, Track>()
        fun addAll(items: List<Track>) {
            items.forEach { t -> if (t.id.isNotBlank() && !pool.containsKey(t.id)) pool[t.id] = t }
        }
        when (spec.source) {
            SmartRuleSource.LIKED_ONLY -> addAll(state.likedTracks)
            SmartRuleSource.LOCAL_ONLY -> {
                addAll(state.localAudioTracks)
                addAll(state.likedTracks.filter { it.source == StreamSource.LOCAL })
                state.playlists.forEach { pl -> addAll(pl.tracks.filter { it.source == StreamSource.LOCAL }) }
            }
            SmartRuleSource.OFFLINE_ONLY -> {
                addAll(state.likedTracks)
                state.playlists.forEach { addAll(it.tracks) }
                addAll(state.recentTracks)
                addAll(state.localAudioTracks)
            }
            SmartRuleSource.PODCASTS_ONLY -> {
                addAll(state.likedTracks)
                state.playlists.forEach { addAll(it.tracks) }
                addAll(state.recentTracks)
            }
            SmartRuleSource.ALL_LIBRARY -> {
                addAll(state.likedTracks)
                state.playlists.forEach { addAll(it.tracks) }
                addAll(state.recentTracks)
                addAll(state.localAudioTracks)
            }
        }

        val incTerms = spec.includeKeyword.split(",", ";").map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotBlank() }
        val excTerms = spec.excludeKeyword.split(",", ";").map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotBlank() }

        val filtered = pool.values.filter { t ->
            if (t.id in state.hiddenTrackIds) return@filter false
            if (BlockedArtistsStore.isTrackBlocked(t)) return@filter false
            if (spec.applyVersionShield && VersionSkipShieldStore.matchReason(context, t) != null) return@filter false

            when (spec.source) {
                SmartRuleSource.OFFLINE_ONLY -> if (t.source != StreamSource.LOCAL && t.id !in state.offlineTrackIds) return@filter false
                SmartRuleSource.PODCASTS_ONLY -> if (!t.isPodcastOrAudiobook) return@filter false
                SmartRuleSource.LOCAL_ONLY -> if (t.source != StreamSource.LOCAL) return@filter false
                else -> {}
            }

            val dur = t.durationMs
            when (spec.duration) {
                SmartRuleDuration.SHORT -> if (dur <= 0L || dur >= 180_000L) return@filter false
                SmartRuleDuration.MEDIUM -> if (dur < 180_000L || dur > 300_000L) return@filter false
                SmartRuleDuration.LONG -> if (dur <= 300_000L) return@filter false
                SmartRuleDuration.ANY -> {}
            }

            val hay = "${t.title} ${t.artist} ${t.album}".lowercase(Locale.ROOT)
            if (incTerms.isNotEmpty() && incTerms.none { hay.contains(it) }) return@filter false
            if (excTerms.isNotEmpty() && excTerms.any { hay.contains(it) }) return@filter false
            true
        }

        val sorted = when (spec.sort) {
            SmartRuleSort.SHUFFLE -> filtered.shuffled()
            SmartRuleSort.SHORTEST -> filtered.sortedBy { if (it.durationMs > 0L) it.durationMs else Long.MAX_VALUE }
            SmartRuleSort.LONGEST -> filtered.sortedByDescending { it.durationMs }
            SmartRuleSort.ARTIST_AZ -> filtered.sortedWith(compareBy({ it.artist.lowercase(Locale.ROOT) }, { it.title.lowercase(Locale.ROOT) }))
        }
        return if (spec.maxTracks > 0) sorted.take(spec.maxTracks) else sorted
    }
}

// =====================================================================
// UI CARD 1: VERSION SKIP SHIELD SETTINGS CARD (PRIVACY & TASTE)
// =====================================================================

@Composable
fun VersionSkipShieldSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val accent = lgAccent()
    val cfg by VersionSkipShieldStore.prefs.collectAsState()
    LaunchedEffect(Unit) { VersionSkipShieldStore.ensureLoaded(context) }

    var customInput by remember(cfg.customKeywordsCsv) { mutableStateOf(cfg.customKeywordsCsv) }

    PowerV2SectionCard(str.t("מגן גרסאות אוטומטי (דילוג על Sped Up / Slowed / Live)", "Version Skip Shield (Auto-Skip Sped Up / Slowed / Live)")) {
        Text(
            text = str.t(
                "מדלג אוטומטית על גרסאות לא רצויות ב-Shuffle, רדיו ו-Autoplay. לחיצה ידנית ישירה על שיר תמיד תנגן אותו כרגיל.",
                "Auto-skips unwanted versions in Shuffle, Radio & Autoplay. Direct manual taps always play normally."
            ),
            color = SpotifySubtle,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(6.dp))
        PowerV2SwitchRow(
            title = str.t("הפעל מגן גרסאות אוטומטי", "Enable Version Skip Shield"),
            subtitle = if (cfg.totalSkippedCount > 0) {
                str.t("דולגו עד היום ${cfg.totalSkippedCount} גרסאות לא רצויות", "Auto-skipped ${cfg.totalSkippedCount} unwanted versions so far")
            } else {
                str.t("מסנן Sped Up, Slowed, Nightcore, Karaoke ועוד", "Filters Sped Up, Slowed, Nightcore, Karaoke & more")
            },
            checked = cfg.enabled
        ) { on ->
            VersionSkipShieldStore.update(context) { it.copy(enabled = on) }
            vm.notifyStatus(if (on) str.t("מגן גרסאות הופעל", "Version Skip Shield ON") else str.t("מגן גרסאות כובה", "Version Skip Shield OFF"))
        }

        if (cfg.enabled) {
            Spacer(Modifier.height(8.dp))
            val chips = listOf(
                Triple("Sped Up", cfg.skipSpedUp) { c: VersionSkipShieldPrefs -> c.copy(skipSpedUp = !c.skipSpedUp) },
                Triple("Slowed + Reverb", cfg.skipSlowedReverb) { c: VersionSkipShieldPrefs -> c.copy(skipSlowedReverb = !c.skipSlowedReverb) },
                Triple("Nightcore", cfg.skipNightcore) { c: VersionSkipShieldPrefs -> c.copy(skipNightcore = !c.skipNightcore) },
                Triple(str.t("קריוקי", "Karaoke"), cfg.skipKaraoke) { c: VersionSkipShieldPrefs -> c.copy(skipKaraoke = !c.skipKaraoke) },
                Triple("8D Audio", cfg.skip8DAudio) { c: VersionSkipShieldPrefs -> c.copy(skip8DAudio = !c.skip8DAudio) },
                Triple(str.t("הופעה חיה (Live)", "Live"), cfg.skipLive) { c: VersionSkipShieldPrefs -> c.copy(skipLive = !c.skipLive) },
                Triple(str.t("אינסטרומנטלי", "Instrumental"), cfg.skipInstrumental) { c: VersionSkipShieldPrefs -> c.copy(skipInstrumental = !c.skipInstrumental) },
                Triple(str.t("רמיקס", "Remix"), cfg.skipRemix) { c: VersionSkipShieldPrefs -> c.copy(skipRemix = !c.skipRemix) }
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(chips) { (label, active, updater) ->
                    FilterChip(
                        selected = active,
                        onClick = { VersionSkipShieldStore.update(context, updater) },
                        label = { Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent.copy(alpha = 0.25f),
                            selectedLabelColor = accent
                        )
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = customInput,
                onValueChange = { customInput = it },
                singleLine = true,
                label = { Text(str.t("מילות סינון מותאמות (מופרדות בפסיק)", "Custom skip keywords (comma-separated)"), fontSize = 12.sp) },
                placeholder = { Text("acoustic, demo, cover, bass boosted", fontSize = 12.sp) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        VersionSkipShieldStore.update(context) { it.copy(customKeywordsCsv = customInput.trim()) }
                        vm.notifyStatus(str.t("חוקי סינון הגרסאות נשמרו", "Version filter keywords saved"))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(str.t("שמור מילות סינון", "Save Keywords"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                if (cfg.totalSkippedCount > 0) {
                    OutlinedButton(
                        onClick = { VersionSkipShieldStore.update(context) { it.copy(totalSkippedCount = 0) } },
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(str.t("אפס מונה", "Reset"), color = SpotifyWhite, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

// =====================================================================
// UI CARD 2: PER-TRACK SPEED MEMORY SETTINGS CARD (PLAYBACK & AUDIO)
// =====================================================================

@Composable
fun PerTrackSpeedSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val accent = lgAccent()
    val rulesMap by TrackSpeedMemoryStore.rules.collectAsState()
    LaunchedEffect(Unit) { TrackSpeedMemoryStore.ensureLoaded(context) }

    val cur = state.currentTrack
    val curSavedSpeed = cur?.let { rulesMap[it.id]?.speed }
    val presets = listOf(0.75f, 0.85f, 0.90f, 1.0f, 1.15f, 1.25f, 1.50f, 1.75f, 2.0f)

    PowerV2SectionCard(str.t("זיכרון מהירות ניגון לפי שיר (Per-Track Speed)", "Per-Track Playback Speed Memory")) {
        Text(
            text = str.t(
                "שמור מהירות קבועה לשיר או פרק ספציפי — האפליקציה תתאים את הקצב אוטומטית כשהוא מתחיל ותחזור לרגיל בשיר הבא.",
                "Remember custom speed for any specific song or episode — auto-applied when it starts and reset on the next track."
            ),
            color = SpotifySubtle,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(8.dp))

        if (cur != null) {
            Surface(
                color = Color.White.copy(alpha = 0.06f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(cur.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(cur.artist, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Surface(
                            color = if (curSavedSpeed != null) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = curSavedSpeed?.let { String.format(Locale.US, "%.2fx", it) } ?: str.t("רגיל (1.0x)", "Normal (1.0x)"),
                                color = if (curSavedSpeed != null) accent else SpotifySubtle,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(presets) { spd ->
                            val isSelected = (curSavedSpeed == null && spd == 1.0f) ||
                                (curSavedSpeed != null && kotlin.math.abs(curSavedSpeed - spd) < 0.02f)
                            FilterChip(
                                selected = isSelected,
                                onClick = { vm.setSpeedMemoryForCurrentTrack(spd) },
                                label = {
                                    Text(
                                        if (spd == 1.0f) str.t("רגיל", "1.0x") else String.format(Locale.US, "%.2fx", spd).replace(".00", ".0"),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = accent.copy(alpha = 0.25f),
                                    selectedLabelColor = accent
                                )
                            )
                        }
                    }
                }
            }
        } else {
            Text(
                text = str.t("נגן שיר כדי לשמור לו מהירות ניגון קבועה.", "Play a track to assign a saved playback speed."),
                color = SpotifySubtle,
                fontSize = 12.sp
            )
        }

        if (rulesMap.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = str.t("שירים עם מהירות שמורה (${rulesMap.size})", "Saved track speeds (${rulesMap.size})"),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp
                )
                TextButton(onClick = { vm.clearAllTrackSpeedMemory() }) {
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
                            "${rule.artist} • ${String.format(Locale.US, "%.2fx", rule.speed)}",
                            color = accent,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { vm.removeTrackSpeedMemory(rule.trackId) }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, null, tint = SpotifySubtle, modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
    }
}

// =====================================================================
// UI CARD 3: GENTLE MUSIC WAKE-UP SETTINGS CARD (PLAYBACK & FEATURES)
// =====================================================================

@Composable
fun GentleWakeSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val accent = lgAccent()
    val cfg by GentleWakeStore.prefs.collectAsState()
    LaunchedEffect(Unit) { GentleWakeStore.ensureLoaded(context) }

    val timeFormatted = String.format(Locale.US, "%02d:%02d", cfg.wakeHour, cfg.wakeMinute)

    PowerV2SectionCard(str.t("השכמת מוזיקה עדינה (עלייה הדרגתית בווליום)", "Gentle Music Wake-Up (Gradual Volume Ramp)")) {
        Text(
            text = str.t(
                "מתחיל לנגן אוטומטית בשעה שבחרת כשהאפליקציה פתוחה ברקע, ומעלה את הווליום בהדרגה מ-10% עד לעוצמת היעד.",
                "Automatically starts music at your chosen time while active and smoothly ramps volume from 10% to your target."
            ),
            color = SpotifySubtle,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(6.dp))
        PowerV2SwitchRow(
            title = str.t("הפעל השכמת מוזיקה יומית", "Enable Daily Gentle Wake"),
            subtitle = if (cfg.enabled) {
                str.t("מתוזמן ל-$timeFormatted • עלייה של ${cfg.rampSeconds} שנ׳ עד ${cfg.targetVolumePct}%", "Scheduled for $timeFormatted • ${cfg.rampSeconds}s ramp to ${cfg.targetVolumePct}%")
            } else {
                str.t("כבוי", "Disabled")
            },
            checked = cfg.enabled
        ) { on ->
            GentleWakeStore.update(context) { it.copy(enabled = on, lastTriggeredDayKey = "") }
            vm.notifyStatus(if (on) str.t("השכמת מוזיקה הופעלה ל-$timeFormatted", "Gentle Wake enabled for $timeFormatted") else str.t("השכמת מוזיקה כובתה", "Gentle Wake OFF"))
        }

        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(str.t("שעת השכמה:", "Wake time:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = {
                        GentleWakeStore.update(context) {
                            val total = (it.wakeHour * 60 + it.wakeMinute - 15 + 1440) % 1440
                            it.copy(wakeHour = total / 60, wakeMinute = total % 60, lastTriggeredDayKey = "")
                        }
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(32.dp)
                ) { Text("-", color = SpotifyWhite, fontWeight = FontWeight.Black) }
                Surface(color = accent.copy(alpha = 0.20f), shape = RoundedCornerShape(10.dp)) {
                    Text(timeFormatted, color = accent, fontWeight = FontWeight.Black, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                }
                OutlinedButton(
                    onClick = {
                        GentleWakeStore.update(context) {
                            val total = (it.wakeHour * 60 + it.wakeMinute + 15) % 1440
                            it.copy(wakeHour = total / 60, wakeMinute = total % 60, lastTriggeredDayKey = "")
                        }
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(32.dp)
                ) { Text("+", color = SpotifyWhite, fontWeight = FontWeight.Black) }
            }
        }

        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(listOf(6 to 30, 7 to 0, 7 to 30, 8 to 0, 9 to 0)) { (h, m) ->
                val sel = cfg.wakeHour == h && cfg.wakeMinute == m
                FilterChip(
                    selected = sel,
                    onClick = { GentleWakeStore.update(context) { it.copy(wakeHour = h, wakeMinute = m, lastTriggeredDayKey = "") } },
                    label = { Text(String.format(Locale.US, "%02d:%02d", h, m), fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(str.t("מקור המוזיקה:", "Music source:"), color = SpotifySubtle, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(GentleWakeSource.entries) { src ->
                FilterChip(
                    selected = cfg.source == src,
                    onClick = { GentleWakeStore.update(context) { it.copy(source = src) } },
                    label = { Text(str.t(src.heLabel, src.enLabel), fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                )
            }
        }

        if (cfg.source == GentleWakeSource.PLAYLIST && state.playlists.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(state.playlists.take(12)) { pl ->
                    FilterChip(
                        selected = cfg.playlistId == pl.id,
                        onClick = { GentleWakeStore.update(context) { it.copy(playlistId = pl.id) } },
                        label = { Text(pl.name, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(15, 30, 60).forEach { sec ->
                FilterChip(
                    selected = cfg.rampSeconds == sec,
                    onClick = { GentleWakeStore.update(context) { it.copy(rampSeconds = sec) } },
                    label = { Text("${sec}s", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                    modifier = Modifier.weight(1f),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                )
            }
            listOf(45, 65, 85).forEach { vol ->
                FilterChip(
                    selected = cfg.targetVolumePct == vol,
                    onClick = { GentleWakeStore.update(context) { it.copy(targetVolumePct = vol) } },
                    label = { Text("${vol}%", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                    modifier = Modifier.weight(1f),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { vm.startGentleWakeNow(isTest = true) },
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.AccessTime, null, tint = accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(str.t("בדוק השכמת מוזיקה עכשיו", "Test Gentle Wake Now"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
    }
}

// =====================================================================
// SHEET 1: SMART RULE PLAYLIST BUILDER SHEET
// =====================================================================

@Composable
fun SmartRulePlaylistBuilderSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val accent = lgAccent()

    var playlistName by remember { mutableStateOf("") }
    var spec by remember { mutableStateOf(SmartRulePlaylistSpec()) }
    val matchingTracks = remember(spec, state.likedTracks, state.playlists, state.recentTracks, state.localAudioTracks, state.offlineTrackIds) {
        SmartRulePlaylistEngine.evaluate(context, state, spec)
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
                    Icon(Icons.Rounded.AutoFixHigh, null, tint = accent, modifier = Modifier.size(22.dp))
                    Text(str.t("בונה פלייליסטים חכם לפי חוקים", "Smart Rule Playlist Builder"), color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 17.sp)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    str.t("סנן את כל הספרייה שלך לפי אופליין, אורך שיר, מילות מפתח ומיון — וצור פלייליסט מותאם בשנייה.", "Filter your entire library by offline status, length, keywords & sorting to generate custom playlists instantly."),
                    color = SpotifySubtle,
                    fontSize = 12.sp
                )
            }

            item {
                Text(str.t("תבניות מוכנות בלחיצה:", "Quick 1-tap presets:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        AssistChip(
                            onClick = {
                                playlistName = str.t("מיקס אופליין מהיר", "Fast Offline Mix")
                                spec = SmartRulePlaylistSpec(source = SmartRuleSource.OFFLINE_ONLY, duration = SmartRuleDuration.SHORT, sort = SmartRuleSort.SHUFFLE, maxTracks = 30)
                            },
                            label = { Text(str.t("אופליין קצרים (<3 דק')", "Offline Short"), fontSize = 11.5.sp) }
                        )
                    }
                    item {
                        AssistChip(
                            onClick = {
                                playlistName = str.t("יצירות ארוכות ועמוקות", "Long Deep Cuts")
                                spec = SmartRulePlaylistSpec(source = SmartRuleSource.ALL_LIBRARY, duration = SmartRuleDuration.LONG, sort = SmartRuleSort.LONGEST, maxTracks = 30)
                            },
                            label = { Text(str.t("ארוכים (>5 דק')", "Long Cuts (>5m)"), fontSize = 11.5.sp) }
                        )
                    }
                    item {
                        AssistChip(
                            onClick = {
                                playlistName = str.t("אהובים ממוקססים", "Liked Gems Mix")
                                spec = SmartRulePlaylistSpec(source = SmartRuleSource.LIKED_ONLY, duration = SmartRuleDuration.ANY, sort = SmartRuleSort.SHUFFLE, maxTracks = 40)
                            },
                            label = { Text(str.t("מיקס אהובים", "Liked Mix"), fontSize = 11.5.sp) }
                        )
                    }
                    item {
                        AssistChip(
                            onClick = {
                                playlistName = str.t("מוזיקה מקומית במכשיר", "Device Local Mix")
                                spec = SmartRulePlaylistSpec(source = SmartRuleSource.LOCAL_ONLY, duration = SmartRuleDuration.ANY, sort = SmartRuleSort.ARTIST_AZ, maxTracks = 0)
                            },
                            label = { Text(str.t("קבצי מכשיר", "Local Files"), fontSize = 11.5.sp) }
                        )
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = playlistName,
                    onValueChange = { playlistName = it },
                    singleLine = true,
                    label = { Text(str.t("שם הפלייליסט החדש", "New playlist name"), fontSize = 12.sp) },
                    placeholder = { Text(str.t("למשל: נסיעות לילה באופליין", "e.g., Night Drive Offline"), fontSize = 12.sp) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                )
            }

            item {
                Text(str.t("מקור שירים:", "Track source:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(SmartRuleSource.entries) { src ->
                        FilterChip(
                            selected = spec.source == src,
                            onClick = { spec = spec.copy(source = src) },
                            label = { Text(str.t(src.heLabel, src.enLabel), fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                        )
                    }
                }
            }

            item {
                Text(str.t("אורך שיר:", "Duration:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(SmartRuleDuration.entries) { d ->
                        FilterChip(
                            selected = spec.duration == d,
                            onClick = { spec = spec.copy(duration = d) },
                            label = { Text(str.t(d.heLabel, d.enLabel), fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                        )
                    }
                }
            }

            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = spec.includeKeyword,
                        onValueChange = { spec = spec.copy(includeKeyword = it) },
                        singleLine = true,
                        label = { Text(str.t("כולל מילה/אמן", "Include keyword"), fontSize = 11.5.sp) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    )
                    OutlinedTextField(
                        value = spec.excludeKeyword,
                        onValueChange = { spec = spec.copy(excludeKeyword = it) },
                        singleLine = true,
                        label = { Text(str.t("החרג מילה/אמן", "Exclude keyword"), fontSize = 11.5.sp) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    )
                }
            }

            item {
                Text(str.t("מיון ומגבלת שירים:", "Sorting & max count:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(SmartRuleSort.entries) { srt ->
                        FilterChip(
                            selected = spec.sort == srt,
                            onClick = { spec = spec.copy(sort = srt) },
                            label = { Text(str.t(srt.heLabel, srt.enLabel), fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(15, 25, 40, 75, 0)) { lim ->
                        FilterChip(
                            selected = spec.maxTracks == lim,
                            onClick = { spec = spec.copy(maxTracks = lim) },
                            label = { Text(if (lim == 0) str.t("ללא הגבלה", "Unlimited") else "$lim", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                        )
                    }
                }
                PowerV2SwitchRow(
                    title = str.t("החל מגן גרסאות (סנן Sped Up / Live)", "Apply Version Skip Shield"),
                    subtitle = "",
                    checked = spec.applyVersionShield
                ) { on -> spec = spec.copy(applyVersionShield = on) }
            }

            item {
                Surface(
                    color = accent.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = str.t("נמצאו ${matchingTracks.size} שירים תואמים", "${matchingTracks.size} matching tracks found"),
                                color = accent,
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp
                            )
                            val previewNames = matchingTracks.take(3).joinToString(" • ") { it.title }
                            if (previewNames.isNotBlank()) {
                                Text(previewNames, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Button(
                            enabled = matchingTracks.isNotEmpty(),
                            onClick = {
                                val finalName = playlistName.trim().ifBlank {
                                    str.t("פלייליסט חכם • ${spec.source.heLabel}", "Smart Mix • ${spec.source.enLabel}")
                                }
                                val desc = str.t(
                                    "נוצר לפי חוקים (${spec.source.heLabel} • ${spec.duration.heLabel} • ${matchingTracks.size} שירים)",
                                    "Smart Rule Mix (${spec.source.enLabel} • ${spec.duration.enLabel} • ${matchingTracks.size} tracks)"
                                )
                                vm.createSmartRulePlaylist(finalName, desc, matchingTracks)
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(str.t("צור פלייליסט", "Create"), fontWeight = FontWeight.Black, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// SHEET 2: SAVED QUEUE SNAPSHOTS HUB (SAVE, RESTORE & PROMOTE TO PLAYLIST)
// =====================================================================

@Composable
fun SavedQueueSnapshotsSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val accent = lgAccent()
    val snapshots by SavedQueueSnapshotsStore.snapshots.collectAsState()
    LaunchedEffect(Unit) { SavedQueueSnapshotsStore.ensureLoaded(context) }

    var customName by remember { mutableStateOf("") }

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
                    Icon(Icons.Rounded.QueueMusic, null, tint = accent, modifier = Modifier.size(22.dp))
                    Text(str.t("תורי השמעה שמורים (Queue Snapshots)", "Saved Queue Snapshots"), color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 17.sp)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    str.t("שמור את התור הנוכחי כולל השיר והשנייה המדויקת כדי לעבור לפודקאסט או פלייליסט אחר ולחזור בדיוק לאותו מקום.", "Save your current queue with exact track & timestamp so you can switch away and resume right where you left off."),
                    color = SpotifySubtle,
                    fontSize = 12.sp
                )
            }

            item {
                Surface(color = Color.White.copy(alpha = 0.06f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val curTrack = state.currentTrack
                        Text(
                            text = if (curTrack != null) {
                                str.t(
                                    "תור פעיל: ${state.queue.size} שירים • ${curTrack.title} (${formatSonifyTimestamp(state.positionMs)})",
                                    "Active queue: ${state.queue.size} tracks • ${curTrack.title} (${formatSonifyTimestamp(state.positionMs)})"
                                )
                            } else {
                                str.t("אין כרגע תור השמעה פעיל לשמירה", "No active queue to save")
                            },
                            color = if (curTrack != null) accent else SpotifySubtle,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = customName,
                                onValueChange = { customName = it },
                                singleLine = true,
                                label = { Text(str.t("שם לתור (אופציונלי)", "Snapshot name (optional)"), fontSize = 11.5.sp) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            Button(
                                enabled = state.queue.isNotEmpty(),
                                onClick = {
                                    vm.saveCurrentQueueAsSnapshot(customName)
                                    customName = ""
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                                shape = RoundedCornerShape(50)
                            ) {
                                Icon(Icons.Rounded.SaveAlt, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(str.t("שמור", "Save"), fontWeight = FontWeight.Black, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            if (snapshots.isEmpty()) {
                item {
                    Text(
                        str.t("עדיין אין תורים שמורים. שמור כאן תור נסיעה, תור אימון או רצף פודקאסטים.", "No saved queues yet. Save your commute, workout, or podcast queues here."),
                        color = SpotifySubtle,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(vertical = 10.dp)
                    )
                }
            } else {
                items(snapshots, key = { it.id }) { snap ->
                    val curT = snap.tracks.getOrNull(snap.currentIndex)
                    Surface(
                        color = Color.White.copy(alpha = 0.05f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(snap.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${snap.tracks.size} ${str.t("שירים", "tracks")} • ${curT?.title ?: ""} (${formatSonifyTimestamp(snap.positionMs)})",
                                        color = SpotifySubtle,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { SavedQueueSnapshotsStore.deleteSnapshot(context, snap.id) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFFFF6E6E), modifier = Modifier.size(18.dp))
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        vm.restoreSavedQueueSnapshot(snap)
                                        onDismiss()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(str.t("המשך מכאן", "Resume Queue"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        vm.createSmartRulePlaylist(
                                            snap.name,
                                            str.t("נשמר מתור השמעה (${snap.tracks.size} שירים)", "Saved from queue snapshot (${snap.tracks.size} tracks)"),
                                            snap.tracks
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
                    }
                }
            }
        }
    }
}

// =====================================================================
// SHEET 3: PLAYLIST SPLITTER & CLEAN TEXT EXPORTER
// =====================================================================

@Composable
fun PlaylistSplitterAndExportSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val str = state.strings
    val accent = lgAccent()

    // Selectable sources: Playlists + Liked Songs + Current Queue
    val sources = remember(state.playlists, state.likedTracks, state.queue) {
        buildList {
            state.playlists.forEach { pl -> add(Triple("pl:${pl.id}", pl.name, pl.tracks)) }
            if (state.likedTracks.isNotEmpty()) add(Triple("liked", str.t("שירים שאהבתי", "Liked Songs"), state.likedTracks))
            if (state.queue.isNotEmpty()) add(Triple("queue", str.t("תור ההשמעה הנוכחי", "Current Queue"), state.queue))
        }
    }
    var selectedKey by remember(sources) { mutableStateOf(sources.firstOrNull()?.first ?: "") }
    val selectedSource = sources.firstOrNull { it.first == selectedKey } ?: sources.firstOrNull()
    val selName = selectedSource?.second ?: ""
    val selTracks = selectedSource?.third ?: emptyList()

    var chunkSize by remember { mutableIntStateOf(25) }
    var numberedExport by remember { mutableStateOf(false) }

    val topArtists = remember(selTracks) {
        selTracks
            .filter { it.artist.isNotBlank() }
            .groupBy { it.artist.trim() }
            .entries
            .filter { it.value.size >= 2 }
            .sortedByDescending { it.value.size }
            .take(8)
    }

    val offlineSubset = remember(selTracks, state.offlineTrackIds) {
        selTracks.filter { it.source == StreamSource.LOCAL || it.id in state.offlineTrackIds }
    }
    val onlineSubset = remember(selTracks, state.offlineTrackIds) {
        selTracks.filterNot { it.source == StreamSource.LOCAL || it.id in state.offlineTrackIds }
    }

    fun buildCleanText(): String = selTracks.mapIndexed { idx, t ->
        val core = "${t.artist} - ${t.title}".trim(' ', '-')
        if (numberedExport) "${idx + 1}. $core" else core
    }.joinToString("\n")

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
                    Icon(Icons.Rounded.Tune, null, tint = accent, modifier = Modifier.size(22.dp))
                    Text(str.t("מפצל ומייצא פלייליסטים", "Playlist Splitter & Text Exporter"), color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 17.sp)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    str.t("פצל פלייליסטים גדולים לחלקים נוחים, הפרד אופליין מול אונליין, חלץ אמן ספציפי או ייצא רשימת שירים נקייה לשיתוף.", "Split huge playlists into parts, separate offline vs online tracks, extract a single artist, or export clean text lists."),
                    color = SpotifySubtle,
                    fontSize = 12.sp
                )
            }

            if (sources.isEmpty()) {
                item {
                    Text(str.t("אין עדיין פלייליסטים או שירים זמינים.", "No playlists or tracks available yet."), color = SpotifySubtle, fontSize = 13.sp)
                }
            } else {
                item {
                    Text(str.t("בחר מקור:", "Choose source:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(sources) { (key, title, list) ->
                            FilterChip(
                                selected = selectedKey == key,
                                onClick = { selectedKey = key },
                                label = { Text("$title (${list.size})", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                            )
                        }
                    }
                }

                // SECTION A: SPLIT BY CHUNKS
                item {
                    Surface(color = Color.White.copy(alpha = 0.05f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(str.t("פיצול לחלקים שווים", "Split into equal parts"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(15, 25, 50).forEach { sz ->
                                    FilterChip(
                                        selected = chunkSize == sz,
                                        onClick = { chunkSize = sz },
                                        label = { Text("$sz ${str.t("שירים", "songs")}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = accent.copy(alpha = 0.25f), selectedLabelColor = accent)
                                    )
                                }
                            }
                            val partCount = if (selTracks.isEmpty()) 0 else ((selTracks.size + chunkSize - 1) / chunkSize)
                            Button(
                                enabled = partCount >= 2,
                                onClick = {
                                    vm.splitTracksIntoChunkPlaylists(selName, selTracks, chunkSize)
                                    onDismiss()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    if (partCount >= 2) str.t("פצל ל-$partCount פלייליסטים", "Split into $partCount Playlists")
                                    else str.t("נדרשים יותר מ-$chunkSize שירים לפיצול", "Needs more than $chunkSize tracks to split"),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }

                // SECTION B: SPLIT OFFLINE vs ONLINE
                if (offlineSubset.isNotEmpty() && onlineSubset.isNotEmpty()) {
                    item {
                        Surface(color = Color.White.copy(alpha = 0.05f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(str.t("הפרדת אופליין מול אונליין", "Separate Offline vs Online"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                Text(
                                    str.t("אופליין: ${offlineSubset.size} שירים • אונליין בלבד: ${onlineSubset.size} שירים", "Offline: ${offlineSubset.size} tracks • Online only: ${onlineSubset.size} tracks"),
                                    color = SpotifySubtle,
                                    fontSize = 12.sp
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            vm.createSmartRulePlaylist("$selName (${str.t("אופליין", "Offline")})", str.t("שירים זמינים אופליין מתוך $selName", "Offline tracks from $selName"), offlineSubset)
                                            onDismiss()
                                        },
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.weight(1f)
                                    ) { Text(str.t("פלייליסט אופליין", "Offline Only"), color = SpotifyWhite, fontSize = 11.5.sp) }
                                    OutlinedButton(
                                        onClick = {
                                            vm.createSmartRulePlaylist("$selName (${str.t("אונליין", "Online")})", str.t("שירים לא מורדים מתוך $selName", "Non-downloaded tracks from $selName"), onlineSubset)
                                            onDismiss()
                                        },
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.weight(1f)
                                    ) { Text(str.t("פלייליסט אונליין", "Online Only"), color = SpotifyWhite, fontSize = 11.5.sp) }
                                }
                            }
                        }
                    }
                }

                // SECTION C: EXTRACT BY ARTIST
                if (topArtists.isNotEmpty()) {
                    item {
                        Surface(color = Color.White.copy(alpha = 0.05f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(str.t("חילוץ אמן לפלייליסט נפרד", "Extract single artist into playlist"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(topArtists) { (artist, artistTracks) ->
                                        AssistChip(
                                            onClick = {
                                                vm.createSmartRulePlaylist(
                                                    "$artist • $selName",
                                                    str.t("חולץ מתוך $selName (${artistTracks.size} שירים)", "Extracted from $selName (${artistTracks.size} tracks)"),
                                                    artistTracks
                                                )
                                                onDismiss()
                                            },
                                            label = { Text("$artist (${artistTracks.size})", fontSize = 11.5.sp) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // SECTION D: CLEAN TEXT EXPORT (COPY / SHARE)
                item {
                    Surface(color = Color.White.copy(alpha = 0.05f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(str.t("ייצוא רשימת שירים נקייה (Artist - Title)", "Export Clean Song List (Artist - Title)"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            PowerV2SwitchRow(
                                title = str.t("מספור שורות (1. 2. 3.)", "Numbered lines (1. 2. 3.)"),
                                subtitle = "",
                                checked = numberedExport
                            ) { numberedExport = it }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    enabled = selTracks.isNotEmpty(),
                                    onClick = {
                                        clipboard.setText(AnnotatedString(buildCleanText()))
                                        vm.notifyStatus(str.t("הועתקו ${selTracks.size} שירים ללוח!", "Copied ${selTracks.size} songs to clipboard!"))
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(str.t("העתק רשימה", "Copy List"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    enabled = selTracks.isNotEmpty(),
                                    onClick = {
                                        val shareText = "$selName (${selTracks.size})\n\n${buildCleanText()}"
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, selName)
                                            putExtra(Intent.EXTRA_TEXT, shareText)
                                        }
                                        runCatching {
                                            context.startActivity(Intent.createChooser(intent, str.t("שתף רשימת שירים", "Share Tracklist")))
                                        }
                                    },
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Share, null, tint = SpotifyWhite, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(str.t("שתף טקסט", "Share Text"), color = SpotifyWhite, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable
private fun PowerV2SectionCard(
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
private fun PowerV2SwitchRow(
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
