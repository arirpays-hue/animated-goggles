@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.content.Intent
import android.net.TrafficStats
import android.os.Process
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

// =====================================================================
// SHARED TIME FORMATTER
// =====================================================================

internal fun formatSonifyTimestamp(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hrs > 0L) String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
    else String.format(Locale.US, "%d:%02d", mins, secs)
}

// =====================================================================
// FEATURE 1: LIVE DATA USAGE MONITOR & MONTHLY CELLULAR BUDGET GUARD
// =====================================================================

data class LiveDataUsageSnapshot(
    val dayKey: String = "",
    val monthKey: String = "",
    val todayWifiBytes: Long = 0L,
    val todayCellularBytes: Long = 0L,
    val monthWifiBytes: Long = 0L,
    val monthCellularBytes: Long = 0L,
    val monthlyCellularLimitMb: Int = 0, // 0 = Unlimited
    val autoEnableDataSaverAtLimit: Boolean = true,
    val limitTriggeredMonthKey: String = ""
) {
    val todayWifiMb: Float get() = todayWifiBytes / (1024f * 1024f)
    val todayCellularMb: Float get() = todayCellularBytes / (1024f * 1024f)
    val monthWifiMb: Float get() = monthWifiBytes / (1024f * 1024f)
    val monthCellularMb: Float get() = monthCellularBytes / (1024f * 1024f)
}

object LiveDataUsageStore {
    private const val PREF_NAME = "sonify_live_data_usage_v1"
    private val _snapshot = MutableStateFlow(LiveDataUsageSnapshot())
    val snapshot: StateFlow<LiveDataUsageSnapshot> = _snapshot.asStateFlow()

    @Volatile private var loaded = false
    @Volatile private var lastObservedUidBytes: Long = -1L

    private fun currentKeys(): Pair<String, String> {
        val cal = Calendar.getInstance()
        val y = cal.get(Calendar.YEAR)
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)
        val monthKey = String.format(Locale.US, "%04d-%02d", y, m)
        val dayKey = String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
        return dayKey to monthKey
    }

    private fun readUidTotalBytes(): Long {
        val uid = Process.myUid()
        val rx = TrafficStats.getUidRxBytes(uid)
        val tx = TrafficStats.getUidTxBytes(uid)
        if (rx == TrafficStats.UNSUPPORTED.toLong()) return -1L
        return rx.coerceAtLeast(0L) + tx.coerceAtLeast(0L)
    }

    fun ensureLoaded(context: Context): LiveDataUsageSnapshot {
        if (loaded) return _snapshot.value
        synchronized(this) {
            if (loaded) return _snapshot.value
            val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val (todayKey, monthKey) = currentKeys()
            val savedDay = sp.getString("day_key", todayKey) ?: todayKey
            val savedMonth = sp.getString("month_key", monthKey) ?: monthKey
            val sameDay = savedDay == todayKey
            val sameMonth = savedMonth == monthKey
            val snap = LiveDataUsageSnapshot(
                dayKey = todayKey,
                monthKey = monthKey,
                todayWifiBytes = if (sameDay) sp.getLong("today_wifi", 0L) else 0L,
                todayCellularBytes = if (sameDay) sp.getLong("today_cell", 0L) else 0L,
                monthWifiBytes = if (sameMonth) sp.getLong("month_wifi", 0L) else 0L,
                monthCellularBytes = if (sameMonth) sp.getLong("month_cell", 0L) else 0L,
                monthlyCellularLimitMb = sp.getInt("cell_limit_mb", 0),
                autoEnableDataSaverAtLimit = sp.getBoolean("auto_data_saver", true),
                limitTriggeredMonthKey = sp.getString("limit_triggered_month", "") ?: ""
            )
            _snapshot.value = snap
            lastObservedUidBytes = readUidTotalBytes()
            loaded = true
            return snap
        }
    }

    private fun persist(context: Context, snap: LiveDataUsageSnapshot) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("day_key", snap.dayKey)
            .putString("month_key", snap.monthKey)
            .putLong("today_wifi", snap.todayWifiBytes)
            .putLong("today_cell", snap.todayCellularBytes)
            .putLong("month_wifi", snap.monthWifiBytes)
            .putLong("month_cell", snap.monthCellularBytes)
            .putInt("cell_limit_mb", snap.monthlyCellularLimitMb)
            .putBoolean("auto_data_saver", snap.autoEnableDataSaverAtLimit)
            .putString("limit_triggered_month", snap.limitTriggeredMonthKey)
            .apply()
    }

    /**
     * Samples real OS TrafficStats delta for Sonify and returns true ONCE if monthly cellular limit was just crossed.
     */
    fun sampleNow(context: Context, isOnWifi: Boolean): Boolean {
        val cur = ensureLoaded(context)
        val nowBytes = readUidTotalBytes()
        if (nowBytes < 0L) return false
        val prev = lastObservedUidBytes
        lastObservedUidBytes = nowBytes
        if (prev < 0L || nowBytes <= prev) return false
        val delta = (nowBytes - prev).coerceAtMost(250L * 1024L * 1024L)
        if (delta < 4_096L) return false

        val (todayKey, monthKey) = currentKeys()
        val sameDay = cur.dayKey == todayKey
        val sameMonth = cur.monthKey == monthKey
        var next = cur.copy(
            dayKey = todayKey,
            monthKey = monthKey,
            todayWifiBytes = (if (sameDay) cur.todayWifiBytes else 0L) + (if (isOnWifi) delta else 0L),
            todayCellularBytes = (if (sameDay) cur.todayCellularBytes else 0L) + (if (!isOnWifi) delta else 0L),
            monthWifiBytes = (if (sameMonth) cur.monthWifiBytes else 0L) + (if (isOnWifi) delta else 0L),
            monthCellularBytes = (if (sameMonth) cur.monthCellularBytes else 0L) + (if (!isOnWifi) delta else 0L)
        )
        val limitBytes = next.monthlyCellularLimitMb.toLong() * 1024L * 1024L
        val crossedNow = !isOnWifi &&
            next.monthlyCellularLimitMb > 0 &&
            next.monthCellularBytes >= limitBytes &&
            next.limitTriggeredMonthKey != monthKey
        if (crossedNow) {
            next = next.copy(limitTriggeredMonthKey = monthKey)
        }
        _snapshot.value = next
        persist(context, next)
        return crossedNow
    }

    fun setMonthlyCellularLimitMb(context: Context, limitMb: Int) {
        val cur = ensureLoaded(context)
        val updated = cur.copy(
            monthlyCellularLimitMb = limitMb.coerceAtLeast(0),
            limitTriggeredMonthKey = ""
        )
        _snapshot.value = updated
        persist(context, updated)
    }

    fun setAutoEnableDataSaver(context: Context, enabled: Boolean) {
        val cur = ensureLoaded(context)
        val updated = cur.copy(autoEnableDataSaverAtLimit = enabled)
        _snapshot.value = updated
        persist(context, updated)
    }

    fun resetCounters(context: Context) {
        val cur = ensureLoaded(context)
        val (todayKey, monthKey) = currentKeys()
        val reset = cur.copy(
            dayKey = todayKey,
            monthKey = monthKey,
            todayWifiBytes = 0L,
            todayCellularBytes = 0L,
            monthWifiBytes = 0L,
            monthCellularBytes = 0L,
            limitTriggeredMonthKey = ""
        )
        lastObservedUidBytes = readUidTotalBytes()
        _snapshot.value = reset
        persist(context, reset)
    }
}

// =====================================================================
// FEATURE 2: PER-TRACK CUSTOM INTRO / OUTRO TRIM (AUTO-SKIP INTROS & OUTROS)
// =====================================================================

data class TrackTrimRule(
    val trackId: String,
    val title: String,
    val artist: String,
    val startMs: Long = 0L,
    val endMs: Long = 0L // 0L = play to natural end
)

object TrackTrimStore {
    private const val PREF_NAME = "sonify_track_trim_rules_v1"
    private const val KEY_JSON = "rules_json"

    private val _rules = MutableStateFlow<Map<String, TrackTrimRule>>(emptyMap())
    val rules: StateFlow<Map<String, TrackTrimRule>> = _rules.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): Map<String, TrackTrimRule> {
        if (loaded) return _rules.value
        synchronized(this) {
            if (loaded) return _rules.value
            val raw = context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_JSON, "[]") ?: "[]"
            val map = LinkedHashMap<String, TrackTrimRule>()
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isNotBlank()) {
                        map[id] = TrackTrimRule(
                            trackId = id,
                            title = o.optString("t", ""),
                            artist = o.optString("a", ""),
                            startMs = o.optLong("s", 0L).coerceAtLeast(0L),
                            endMs = o.optLong("e", 0L).coerceAtLeast(0L)
                        )
                    }
                }
            }
            _rules.value = map
            loaded = true
            return map
        }
    }

    fun getTrim(trackId: String): TrackTrimRule? = _rules.value[trackId]

    private fun saveAll(context: Context, map: Map<String, TrackTrimRule>) {
        val arr = JSONArray()
        map.values.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.trackId)
                put("t", r.title)
                put("a", r.artist)
                put("s", r.startMs)
                put("e", r.endMs)
            })
        }
        _rules.value = map
        context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, arr.toString())
            .apply()
    }

    fun upsertTrim(context: Context, track: Track, startMs: Long? = null, endMs: Long? = null): TrackTrimRule? {
        val cur = ensureLoaded(context).toMutableMap()
        val prev = cur[track.id]
        val nextStart = (startMs ?: prev?.startMs ?: 0L).coerceAtLeast(0L)
        val rawEnd = (endMs ?: prev?.endMs ?: 0L).coerceAtLeast(0L)
        val nextEnd = if (rawEnd > 0L && rawEnd <= nextStart + 2_000L) 0L else rawEnd
        if (nextStart == 0L && nextEnd == 0L) {
            cur.remove(track.id)
            saveAll(context, cur)
            return null
        }
        val rule = TrackTrimRule(
            trackId = track.id,
            title = track.title,
            artist = track.artist,
            startMs = nextStart,
            endMs = nextEnd
        )
        cur[track.id] = rule
        saveAll(context, cur)
        return rule
    }

    fun removeTrim(context: Context, trackId: String) {
        val cur = ensureLoaded(context).toMutableMap()
        if (cur.remove(trackId) != null) {
            saveAll(context, cur)
        }
    }
}

// =====================================================================
// FEATURE 3: MULTI-TIMESTAMP BOOKMARKS & FAVORITE MOMENTS
// =====================================================================

data class TrackMomentBookmark(
    val id: String,
    val trackId: String,
    val title: String,
    val artist: String,
    val artworkUrl: String,
    val positionMs: Long,
    val label: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

object TrackBookmarksStore {
    private const val PREF_NAME = "sonify_moment_bookmarks_v1"
    private const val KEY_JSON = "bookmarks_json"

    private val _bookmarks = MutableStateFlow<List<TrackMomentBookmark>>(emptyList())
    val bookmarks: StateFlow<List<TrackMomentBookmark>> = _bookmarks.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): List<TrackMomentBookmark> {
        if (loaded) return _bookmarks.value
        synchronized(this) {
            if (loaded) return _bookmarks.value
            val raw = context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_JSON, "[]") ?: "[]"
            val list = mutableListOf<TrackMomentBookmark>()
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    val tid = o.optString("tid").trim()
                    if (id.isNotBlank() && tid.isNotBlank()) {
                        list.add(
                            TrackMomentBookmark(
                                id = id,
                                trackId = tid,
                                title = o.optString("t", ""),
                                artist = o.optString("a", ""),
                                artworkUrl = o.optString("art", ""),
                                positionMs = o.optLong("pos", 0L).coerceAtLeast(0L),
                                label = o.optString("lbl", ""),
                                createdAtMs = o.optLong("ts", 0L)
                            )
                        )
                    }
                }
            }
            _bookmarks.value = list
            loaded = true
            return list
        }
    }

    private fun save(context: Context, list: List<TrackMomentBookmark>) {
        val arr = JSONArray()
        list.take(250).forEach { b ->
            arr.put(JSONObject().apply {
                put("id", b.id)
                put("tid", b.trackId)
                put("t", b.title)
                put("a", b.artist)
                put("art", b.artworkUrl)
                put("pos", b.positionMs)
                put("lbl", b.label)
                put("ts", b.createdAtMs)
            })
        }
        val capped = list.take(250)
        _bookmarks.value = capped
        context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, arr.toString())
            .apply()
    }

    fun addBookmark(context: Context, track: Track, positionMs: Long, label: String): TrackMomentBookmark {
        val cur = ensureLoaded(context)
        val item = TrackMomentBookmark(
            id = "bm_${System.currentTimeMillis()}_${track.id.take(6)}",
            trackId = track.id,
            title = track.title,
            artist = track.artist,
            artworkUrl = track.artworkUrl,
            positionMs = positionMs.coerceAtLeast(0L),
            label = label.trim()
        )
        save(context, listOf(item) + cur)
        return item
    }

    fun deleteBookmark(context: Context, bookmarkId: String) {
        val cur = ensureLoaded(context)
        save(context, cur.filterNot { it.id == bookmarkId })
    }
}

// =====================================================================
// FEATURE 4: NIGHTLY BEDTIME AUTO-STOP & GENTLE SLEEP VOLUME FADE-OUT
// =====================================================================

data class BedtimeFadePrefs(
    val bedtimeEnabled: Boolean = false,
    val bedtimeHour: Int = 23,
    val bedtimeMinute: Int = 30,
    val fadeDurationSec: Int = 30, // 15, 30, 60
    val restoreVolumeOnNextPlay: Boolean = true
) {
    fun formattedBedtime(): String = String.format(Locale.US, "%02d:%02d", bedtimeHour, bedtimeMinute)
}

object BedtimeFadeOutStore {
    private const val PREF_NAME = "sonify_bedtime_fade_v1"
    private val _prefs = MutableStateFlow(BedtimeFadePrefs())
    val prefs: StateFlow<BedtimeFadePrefs> = _prefs.asStateFlow()

    @Volatile private var loaded = false
    @Volatile private var lastTriggeredDayKey: String = ""
    @Volatile var activeFadeEndsAtMs: Long = 0L
        private set
    @Volatile var savedPreFadeVolume: Float? = null
        private set

    fun ensureLoaded(context: Context): BedtimeFadePrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val loadedPrefs = BedtimeFadePrefs(
                bedtimeEnabled = sp.getBoolean("bedtime_on", false),
                bedtimeHour = sp.getInt("bedtime_hr", 23).coerceIn(0, 23),
                bedtimeMinute = sp.getInt("bedtime_min", 30).coerceIn(0, 59),
                fadeDurationSec = sp.getInt("fade_sec", 30).coerceIn(10, 90),
                restoreVolumeOnNextPlay = sp.getBoolean("restore_vol", true)
            )
            _prefs.value = loadedPrefs
            loaded = true
            return loadedPrefs
        }
    }

    fun update(context: Context, transform: (BedtimeFadePrefs) -> BedtimeFadePrefs) {
        val next = transform(ensureLoaded(context))
        _prefs.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("bedtime_on", next.bedtimeEnabled)
            .putInt("bedtime_hr", next.bedtimeHour)
            .putInt("bedtime_min", next.bedtimeMinute)
            .putInt("fade_sec", next.fadeDurationSec)
            .putBoolean("restore_vol", next.restoreVolumeOnNextPlay)
            .apply()
    }

    fun shouldTriggerBedtimeNow(context: Context): Boolean {
        val cfg = ensureLoaded(context)
        if (!cfg.bedtimeEnabled || activeFadeEndsAtMs > 0L) return false
        val cal = Calendar.getInstance()
        val dayKey = "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
        if (dayKey == lastTriggeredDayKey) return false
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val m = cal.get(Calendar.MINUTE)
        if (h == cfg.bedtimeHour && m == cfg.bedtimeMinute) {
            lastTriggeredDayKey = dayKey
            return true
        }
        return false
    }

    fun beginFade(initialVol: Float, durationSec: Int) {
        savedPreFadeVolume = initialVol.coerceIn(0.05f, 1f)
        activeFadeEndsAtMs = System.currentTimeMillis() + (durationSec.coerceIn(5, 90) * 1000L)
    }

    fun clearActiveFadeOnly() {
        activeFadeEndsAtMs = 0L
    }

    fun consumeSavedVolumeToRestore(context: Context): Float? {
        val cfg = ensureLoaded(context)
        val vol = savedPreFadeVolume
        savedPreFadeVolume = null
        activeFadeEndsAtMs = 0L
        return if (cfg.restoreVolumeOnNextPlay) vol else null
    }
}

// =====================================================================
// FEATURE 5: GLOBAL PLAYLIST HEALTH & DUPLICATE CLEANER
// =====================================================================

data class PlaylistHealthEntry(
    val playlist: Playlist,
    val exactDuplicates: Int,
    val fuzzyDuplicates: Int,
    val hiddenOrBlockedCount: Int,
    val cleanedTracks: List<Track>
) {
    val totalRemovable: Int get() = exactDuplicates + fuzzyDuplicates + hiddenOrBlockedCount
}

object PlaylistHealthScanner {
    private fun normKey(title: String, artist: String): String {
        val cleanTitle = title.lowercase()
            .replace(Regex("\\([^)]*(official|video|audio|lyric|remaster|hd|4k|קליפ|מילים)[^)]*\\)"), "")
            .replace(Regex("\\[[^]]*]"), "")
            .replace(Regex("[^\\p{L}\\p{N}]"), "")
        val cleanArtist = artist.lowercase()
            .replace("- topic", "")
            .replace("vevo", "")
            .replace(Regex("[^\\p{L}\\p{N}]"), "")
        return "${cleanTitle}__${cleanArtist}"
    }

    fun scanAll(
        playlists: List<Playlist>,
        offlineIds: Set<String>,
        hiddenIds: Set<String>
    ): List<PlaylistHealthEntry> {
        return playlists.filter { !it.isRemote && it.tracks.isNotEmpty() }.map { pl ->
            var exactDup = 0
            var fuzzyDup = 0
            var blockedOrHidden = 0
            val seenIds = LinkedHashMap<String, Int>()
            val seenFuzzy = LinkedHashMap<String, Int>()
            val kept = mutableListOf<Track>()

            for (t in pl.tracks) {
                if (t.id in hiddenIds || BlockedArtistsStore.isTrackBlocked(t)) {
                    blockedOrHidden++
                    continue
                }
                val prevIdIdx = seenIds[t.id]
                if (prevIdIdx != null) {
                    exactDup++
                    continue
                }
                val fk = normKey(t.title, t.artist)
                val prevFuzzyIdx = if (fk.length >= 6) seenFuzzy[fk] else null
                if (prevFuzzyIdx != null) {
                    fuzzyDup++
                    // Prefer keeping the offline-downloaded copy if the new duplicate is offline and previous isn't
                    if (t.id in offlineIds && kept[prevFuzzyIdx].id !in offlineIds) {
                        kept[prevFuzzyIdx] = t
                        seenIds[t.id] = prevFuzzyIdx
                    }
                    continue
                }
                val idx = kept.size
                kept.add(t)
                seenIds[t.id] = idx
                if (fk.length >= 6) seenFuzzy[fk] = idx
            }
            PlaylistHealthEntry(
                playlist = pl,
                exactDuplicates = exactDup,
                fuzzyDuplicates = fuzzyDup,
                hiddenOrBlockedCount = blockedOrHidden,
                cleanedTracks = kept
            )
        }
    }
}

// =====================================================================
// UI CARDS & SHEETS FOR SETTINGS (Liquid Glass + Classic Styled!)
// =====================================================================

@Composable
fun LiveDataUsageMonitorSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val lg = LocalLiquidGlass.current
    val accent = if (lg.isActive) lg.resolvedAccent else lgAccent()
    val snap by LiveDataUsageStore.snapshot.collectAsState()
    LaunchedEffect(Unit) {
        LiveDataUsageStore.ensureLoaded(context)
        LiveDataUsageStore.sampleNow(context, vm.repo.isOnWifi())
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintStrength = 0.20f) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.NetworkCheck, null, tint = accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        str.t("מד שימוש בנתונים ומכסה חודשית בסלולר", "Live Data Usage & Cellular Budget"),
                        color = accent,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp
                    )
                }
                TextButton(
                    onClick = {
                        LiveDataUsageStore.resetCounters(context)
                        vm.notifyStatus(str.t("מונה הנתונים אופס", "Data usage counters reset"))
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text(str.t("אפס", "Reset"), color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(lgCardBg())
                        .padding(10.dp)
                ) {
                    Text(str.t("סלולר החודש", "Cellular (Month)"), color = SpotifySubtle, fontSize = 11.sp)
                    Text(
                        String.format(Locale.US, "%.1f MB", snap.monthCellularMb),
                        color = SpotifyWhite,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp
                    )
                    Text(
                        str.t("היום: ${String.format(Locale.US, "%.1f", snap.todayCellularMb)} MB", "Today: ${String.format(Locale.US, "%.1f", snap.todayCellularMb)} MB"),
                        color = SpotifySubtle,
                        fontSize = 10.5.sp
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(lgCardBg())
                        .padding(10.dp)
                ) {
                    Text(str.t("Wi-Fi החודש", "Wi-Fi (Month)"), color = SpotifySubtle, fontSize = 11.sp)
                    Text(
                        String.format(Locale.US, "%.1f MB", snap.monthWifiMb),
                        color = accent,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp
                    )
                    Text(
                        str.t("היום: ${String.format(Locale.US, "%.1f", snap.todayWifiMb)} MB", "Today: ${String.format(Locale.US, "%.1f", snap.todayWifiMb)} MB"),
                        color = SpotifySubtle,
                        fontSize = 10.5.sp
                    )
                }
            }

            if (snap.monthlyCellularLimitMb > 0) {
                val frac = (snap.monthCellularMb / snap.monthlyCellularLimitMb.toFloat()).coerceIn(0f, 1f)
                val barColor = if (frac >= 0.9f) Color(0xFFFF8A80) else accent
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(str.t("ניצול מכסת סלולר חודשית:", "Monthly cellular budget:"), color = SpotifySubtle, fontSize = 11.5.sp)
                        Text(
                            "${String.format(Locale.US, "%.0f", snap.monthCellularMb)} / ${snap.monthlyCellularLimitMb} MB (${(frac * 100).toInt()}%)",
                            color = barColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp
                        )
                    }
                    LinearProgressIndicator(
                        progress = { frac },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                        color = barColor,
                        trackColor = lgCardBg()
                    )
                }
            }

            Text(str.t("תקרת דאטה חודשית בסלולר:", "Monthly Cellular Limit:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            val limits = listOf(0 to str.t("ללא הגבלה", "Unlimited"), 500 to "500 MB", 1024 to "1 GB", 2048 to "2 GB", 5120 to "5 GB")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(limits) { (mb, lbl) ->
                    FilterChip(
                        selected = snap.monthlyCellularLimitMb == mb,
                        onClick = { LiveDataUsageStore.setMonthlyCellularLimitMb(context, mb) },
                        label = { Text(lbl, fontSize = 11.5.sp) }
                    )
                }
            }

            if (snap.monthlyCellularLimitMb > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(str.t("הפעל חיסכון נתונים אוטומטית בהגעה למכסה", "Auto-Enable Data Saver at Limit"), color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(str.t("מונע חריגה מחבילת הגלישה בסלולר", "Prevents exceeding your mobile plan"), color = SpotifySubtle, fontSize = 11.sp)
                    }
                    Switch(
                        checked = snap.autoEnableDataSaverAtLimit,
                        onCheckedChange = { LiveDataUsageStore.setAutoEnableDataSaver(context, it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF070A0F), checkedTrackColor = accent)
                    )
                }
            }
        }
    }
}

@Composable
fun TrackIntroOutroTrimSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val lg = LocalLiquidGlass.current
    val accent = if (lg.isActive) lg.resolvedAccent else lgAccent()
    val rules by TrackTrimStore.rules.collectAsState()
    LaunchedEffect(Unit) { TrackTrimStore.ensureLoaded(context) }

    val curTrack = state.currentTrack
    val curRule = curTrack?.let { rules[it.id] }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintStrength = 0.20f) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.SkipNext, null, tint = accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    str.t("חיתוך פתיח וסיום מותאם לכל שיר (דילוג אוטומטי)", "Per-Track Intro / Outro Trim (Auto-Skip)"),
                    color = accent,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp
                )
            }
            Text(
                str.t(
                    "דלג אוטומטית על פתיחים ארוכים, דיבורים או סיומות שקטות בשירים ויוטיוב בכל פעם שהשיר מתנגן.",
                    "Automatically skip long movie intros, talking, or silent outros on any song every time it plays."
                ),
                color = SpotifySubtle,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )

            if (curTrack != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(lgCardBg())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "${str.t("מתנגן עכשיו:", "Now Playing:")} ${curTrack.title}",
                        color = SpotifyWhite,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        str.t(
                            "מיקום נוכחי: ${formatSonifyTimestamp(state.positionMs)} • התחלה: ${formatSonifyTimestamp(curRule?.startMs ?: 0L)} • סיום: ${if ((curRule?.endMs ?: 0L) > 0L) formatSonifyTimestamp(curRule!!.endMs) else str.t("רגיל", "End")}",
                            "Current: ${formatSonifyTimestamp(state.positionMs)} • Start: ${formatSonifyTimestamp(curRule?.startMs ?: 0L)} • End: ${if ((curRule?.endMs ?: 0L) > 0L) formatSonifyTimestamp(curRule!!.endMs) else "End"}"
                        ),
                        color = accent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { vm.setCurrentTrackTrimStart() },
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = lgOnAccent()),
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(str.t("קבע התחלה מכאן", "Set Start Here"), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { vm.setCurrentTrackTrimEnd() },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, accent),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(str.t("קבע סיום מכאן", "Set End Here"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    if (curRule != null) {
                        TextButton(
                            onClick = { vm.clearTrackTrim(curTrack.id) },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                        ) {
                            Text(str.t("נקה חיתוך משיר זה", "Clear trim for this track"), color = Color(0xFFFF8A80), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
                Text(
                    str.t("נגן שיר כדי לקבוע לו נקודת התחלה/סיום בלחיצה אחת", "Play a track to set its custom start/end in 1 tap"),
                    color = SpotifySubtle,
                    fontSize = 11.5.sp
                )
            }

            if (rules.isNotEmpty()) {
                Text(
                    str.t("שירים עם חיתוך שמור (${rules.size}):", "Saved Track Trims (${rules.size}):"),
                    color = SpotifySubtle,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
                rules.values.take(6).forEach { r ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(r.title.ifBlank { r.trackId }, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${formatSonifyTimestamp(r.startMs)} → ${if (r.endMs > 0L) formatSonifyTimestamp(r.endMs) else str.t("סוף השיר", "End")}",
                                color = accent,
                                fontSize = 11.sp
                            )
                        }
                        IconButton(onClick = { vm.clearTrackTrim(r.trackId) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.DeleteOutline, "Remove", tint = Color(0xFFFF8A80), modifier = Modifier.size(17.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BedtimeFadeOutSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val lg = LocalLiquidGlass.current
    val accent = if (lg.isActive) lg.resolvedAccent else lgAccent()
    val cfg by BedtimeFadeOutStore.prefs.collectAsState()
    LaunchedEffect(Unit) { BedtimeFadeOutStore.ensureLoaded(context) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintStrength = 0.20f) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.DarkMode, null, tint = accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    str.t("כיבוי לילה אוטומטי ועמעום הדרגתי בשינה", "Nightly Bedtime Auto-Stop & Gentle Fade-Out"),
                    color = accent,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(str.t("הפעל שעת כיבוי אוטומטית כל לילה", "Enable Daily Bedtime Auto-Stop"), color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        str.t("מעמעם בעדינות את הווליום ועוצר את המוזיקה בשעה ${cfg.formattedBedtime()}", "Smoothly fades volume down & pauses at ${cfg.formattedBedtime()}"),
                        color = SpotifySubtle,
                        fontSize = 11.5.sp
                    )
                }
                Switch(
                    checked = cfg.bedtimeEnabled,
                    onCheckedChange = { on -> BedtimeFadeOutStore.update(context) { it.copy(bedtimeEnabled = on) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF070A0F), checkedTrackColor = accent)
                )
            }

            if (cfg.bedtimeEnabled) {
                Text(str.t("בחר שעת כיבוי:", "Bedtime Hour:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                val presets = listOf(22 to 0, 22 to 30, 23 to 0, 23 to 30, 0 to 0, 0 to 30, 1 to 0)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(presets) { (h, m) ->
                        val lbl = String.format(Locale.US, "%02d:%02d", h, m)
                        FilterChip(
                            selected = cfg.bedtimeHour == h && cfg.bedtimeMinute == m,
                            onClick = { BedtimeFadeOutStore.update(context) { it.copy(bedtimeHour = h, bedtimeMinute = m) } },
                            label = { Text(lbl, fontSize = 12.sp) }
                        )
                    }
                }
            }

            Text(str.t("משך עמעום הדרגתי לפני עצירה:", "Gentle fade-out duration:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15, 30, 60).forEach { sec ->
                    FilterChip(
                        selected = cfg.fadeDurationSec == sec,
                        onClick = { BedtimeFadeOutStore.update(context) { it.copy(fadeDurationSec = sec) } },
                        label = { Text("${sec}s", fontSize = 12.sp) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(str.t("שחזר ווליום אוטומטית בבוקר", "Auto-Restore Volume Next Play"), color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(str.t("מחזיר את הווליום המקורי בפעם הבאה שתלחץ Play", "Restores original volume next time you press Play"), color = SpotifySubtle, fontSize = 11.sp)
                }
                Switch(
                    checked = cfg.restoreVolumeOnNextPlay,
                    onCheckedChange = { on -> BedtimeFadeOutStore.update(context) { it.copy(restoreVolumeOnNextPlay = on) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF070A0F), checkedTrackColor = accent)
                )
            }

            OutlinedButton(
                onClick = { vm.startGentleFadeOutNow() },
                enabled = state.isPlaying,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, accent),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Timer, null, tint = accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    str.t("התחל עמעום ועצירה הדרגתית עכשיו (${cfg.fadeDurationSec}s)", "Start Gentle Fade-Out Pause Now (${cfg.fadeDurationSec}s)"),
                    color = SpotifyWhite,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun PlaylistHealthCleanerSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val lg = LocalLiquidGlass.current
    val accent = if (lg.isActive) lg.resolvedAccent else lgAccent()
    val scanResults = remember(state.playlists, state.offlineTrackIds, state.hiddenTrackIds) {
        PlaylistHealthScanner.scanAll(state.playlists, state.offlineTrackIds, state.hiddenTrackIds)
    }
    val dirtyEntries = remember(scanResults) { scanResults.filter { it.totalRemovable > 0 } }
    val totalIssues = remember(dirtyEntries) { dirtyEntries.sumOf { it.totalRemovable } }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintStrength = 0.20f) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CleaningServices, null, tint = accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    str.t("סורק ומנקה כפילויות בכל הפלייליסטים", "Global Playlist Health & Duplicate Cleaner"),
                    color = accent,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp
                )
            }
            if (totalIssues == 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        str.t("כל ${scanResults.size} הפלייליסטים שלך נקיים לחלוטין מכפילויות ושירים חסומים!", "All ${scanResults.size} playlists are 100% clean of duplicates & blocked tracks!"),
                        color = SpotifyWhite,
                        fontSize = 12.5.sp
                    )
                }
            } else {
                Text(
                    str.t(
                        "נמצאו $totalIssues שירים כפולים או חסומים ב-${dirtyEntries.size} פלייליסטים (העותק שהורד לאופליין תמיד נשמר):",
                        "Found $totalIssues duplicate or blocked items across ${dirtyEntries.size} playlists (offline copies are always kept):"
                    ),
                    color = SpotifySubtle,
                    fontSize = 12.sp
                )
                dirtyEntries.take(5).forEach { entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(lgCardBg()).padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(entry.playlist.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                str.t(
                                    "${entry.exactDuplicates + entry.fuzzyDuplicates} כפילויות • ${entry.hiddenOrBlockedCount} מוסתרים/חסומים",
                                    "${entry.exactDuplicates + entry.fuzzyDuplicates} duplicates • ${entry.hiddenOrBlockedCount} hidden/blocked"
                                ),
                                color = SpotifySubtle,
                                fontSize = 11.sp
                            )
                        }
                        TextButton(onClick = {
                            vm.replacePlaylistTracks(
                                entry.playlist.id,
                                entry.cleanedTracks,
                                str.t("נוקו ${entry.totalRemovable} כפילויות מ-\"${entry.playlist.name}\"", "Cleaned ${entry.totalRemovable} items from \"${entry.playlist.name}\"")
                            )
                        }) {
                            Text(str.t("נקה", "Clean"), color = accent, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                        }
                    }
                }
                Button(
                    onClick = { vm.cleanAllPlaylistDuplicates() },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.AutoFixHigh, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str.t("נקה הכל בלחיצה אחת ($totalIssues)", "Clean All in 1 Tap ($totalIssues)"), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
fun MomentBookmarksHubSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val lg = LocalLiquidGlass.current
    val accent = if (lg.isActive) lg.resolvedAccent else lgAccent()
    val bookmarks by TrackBookmarksStore.bookmarks.collectAsState()
    LaunchedEffect(Unit) { TrackBookmarksStore.ensureLoaded(context) }

    var labelInput by remember { mutableStateOf("") }
    var searchQ by remember { mutableStateOf("") }

    val filtered = remember(bookmarks, searchQ) {
        val q = searchQ.trim().lowercase()
        if (q.isBlank()) bookmarks
        else bookmarks.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.label.lowercase().contains(q)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(str.t("סימניות זמן ורגעים אהובים", "Timestamp Bookmarks & Moments"), fontSize = 18.5.sp, fontWeight = FontWeight.ExtraBold)
                    Text(str.t("${bookmarks.size} רגעים שמורים בשירים ופודקאסטים", "${bookmarks.size} saved moments across songs & podcasts"), color = SpotifySubtle, fontSize = 12.sp)
                }
                TextButton(onClick = onDismiss) { Text(str.t("סגור", "Done"), color = accent, fontWeight = FontWeight.ExtraBold) }
            }

            state.currentTrack?.let { cur ->
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(lgCardBg()).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "${str.t("שמור רגע נוכחי:", "Save Current Moment:")} ${cur.title} (${formatSonifyTimestamp(state.positionMs)})",
                        color = accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    OutlinedTextField(
                        value = labelInput,
                        onValueChange = { labelInput = it },
                        placeholder = { Text(str.t("תווית אופציונלית (למשל: הסולו / הפזמון / ציטוט)...", "Optional note (e.g. Guitar solo / Quote)..."), fontSize = 12.5.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            vm.saveCurrentMomentBookmark(labelInput)
                            labelInput = ""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = lgOnAccent()),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("שמור סימנייה ב-${formatSonifyTimestamp(state.positionMs)}", "Bookmark at ${formatSonifyTimestamp(state.positionMs)}"), fontWeight = FontWeight.ExtraBold)
                    }
                }
            }

            if (bookmarks.size >= 3) {
                OutlinedTextField(
                    value = searchQ,
                    onValueChange = { searchQ = it },
                    placeholder = { Text(str.t("חפש בסימניות...", "Search bookmarks..."), fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = accent, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (filtered.isEmpty()) {
                Text(
                    str.t("אין עדיין סימניות שמורות — נגן שיר או פודקאסט ושמור רגעים בלחיצה אחת!", "No saved bookmarks yet — play any song or podcast and bookmark moments in 1 tap!"),
                    color = SpotifySubtle,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 22.dp)
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filtered, key = { it.id }) { bm ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(lgCardBg())
                                .clickable {
                                    val trackObj = Track(id = bm.trackId, title = bm.title, artist = bm.artist, artworkUrl = bm.artworkUrl)
                                    vm.playTrack(trackObj, listOf(trackObj), startAtMs = bm.positionMs)
                                    onDismiss()
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(bm.artworkUrl, bm.title, Modifier.size(44.dp), trackId = bm.trackId, targetSizePx = 128)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(
                                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(accent.copy(alpha = 0.22f)).padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(formatSonifyTimestamp(bm.positionMs), color = accent, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
                                    }
                                    Text(bm.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text(
                                    if (bm.label.isNotBlank()) "${bm.label} • ${bm.artist}" else bm.artist,
                                    color = SpotifySubtle,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    val trackObj = Track(id = bm.trackId, title = bm.title, artist = bm.artist, artworkUrl = bm.artworkUrl)
                                    val link = SonifyShareLinks.trackUrl(trackObj, bm.positionMs)
                                    runCatching {
                                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, "${bm.title} (${formatSonifyTimestamp(bm.positionMs)})\n$link")
                                        }, str.t("שתף רגע", "Share Moment")))
                                    }
                                },
                                modifier = Modifier.size(32.dp)
                            ) { Icon(Icons.Rounded.Share, "Share", tint = SpotifySubtle, modifier = Modifier.size(17.dp)) }
                            IconButton(
                                onClick = { TrackBookmarksStore.deleteBookmark(context, bm.id) },
                                modifier = Modifier.size(32.dp)
                            ) { Icon(Icons.Rounded.DeleteOutline, "Delete", tint = Color(0xFFFF8A80), modifier = Modifier.size(17.dp)) }
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// FEATURE 6: SMART FREE-TEXT PLAYLIST IMPORTER (PASTE ANY SONG LIST)
// =====================================================================

@Composable
fun FreeTextPlaylistImporterSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val lg = LocalLiquidGlass.current
    val accent = if (lg.isActive) lg.resolvedAccent else lgAccent()

    var playlistName by remember { mutableStateOf("") }
    var rawText by remember { mutableStateOf("") }
    var isImporting by remember { mutableStateOf(false) }
    var doneCount by remember { mutableIntStateOf(0) }
    var totalCount by remember { mutableIntStateOf(0) }

    fun parseSongQueries(input: String): List<String> {
        return input.lines()
            .map { line ->
                line.trim()
                    .replace(Regex("^\\s*(?:\\d+[.)\\-:\\s]+|[•*\\-–—]+\\s+)"), "")
                    .replace(Regex("\\s*\\[\\d{1,2}:\\d{2}].*$"), "")
                    .replace(Regex("\\s+"), " ")
                    .trim()
            }
            .filter { it.length >= 3 }
            .distinct()
            .take(60)
    }

    val parsedPreview = remember(rawText) { parseSongQueries(rawText) }

    ModalBottomSheet(onDismissRequest = { if (!isImporting) onDismiss() }, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(str.t("ייבוא פלייליסט חופשי מטקסט", "Smart Free-Text Playlist Importer"), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                    Text(str.t("הדבק רשימת שירים מווטסאפ, פתקים או AI — נהפוך אותה לפלייליסט!", "Paste any song list from WhatsApp, Notes, or AI to build a playlist!"), color = SpotifySubtle, fontSize = 11.5.sp)
                }
                if (!isImporting) {
                    TextButton(onClick = onDismiss) { Text(str.cancel, color = SpotifySubtle) }
                }
            }

            OutlinedTextField(
                value = playlistName,
                onValueChange = { playlistName = it },
                label = { Text(str.t("שם הפלייליסט החדש", "New Playlist Name")) },
                placeholder = { Text(str.t("למשל: מיקס לדרך / שירים מחברים", "e.g. Roadtrip Mix / Friends List")) },
                singleLine = true,
                enabled = !isImporting,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = rawText,
                onValueChange = { rawText = it },
                label = { Text(str.t("רשימת שירים (שיר אחד בכל שורה)", "Song List (one song per line)")) },
                placeholder = { Text("1. Imagine Dragons - Believer\n2. עומר אדם - תל אביב\n3. Coldplay - Viva La Vida") },
                minLines = 5,
                maxLines = 9,
                enabled = !isImporting,
                modifier = Modifier.fillMaxWidth()
            )

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    str.t("זוהו ${parsedPreview.size} שורות לייבוא (עד 60)", "Detected ${parsedPreview.size} lines to import (max 60)"),
                    color = if (parsedPreview.isNotEmpty()) accent else SpotifySubtle,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                TextButton(
                    onClick = { clipboard.getText()?.text?.let { rawText = it } },
                    enabled = !isImporting
                ) {
                    Icon(Icons.Rounded.ContentPaste, null, tint = accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str.t("הדבק מהלוח", "Paste"), color = accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

            if (isImporting && totalCount > 0) {
                LinearProgressIndicator(
                    progress = { (doneCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                    color = accent,
                    trackColor = lgCardBg()
                )
                Text(
                    str.t("מאתר שירים... $doneCount / $totalCount", "Matching tracks... $doneCount / $totalCount"),
                    color = accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Button(
                onClick = {
                    if (state.settings.offlineMode) {
                        vm.notifyStatus(str.t("כבה מצב אופליין כדי לייבא שירים מטקסט", "Disable Offline Mode to import tracks from text"))
                        return@Button
                    }
                    if (parsedPreview.isEmpty()) return@Button
                    isImporting = true
                    doneCount = 0
                    totalCount = parsedPreview.size
                    scope.launch {
                        val matched = mutableListOf<Track>()
                        for (q in parsedPreview) {
                            val hit = withContext(Dispatchers.IO) {
                                runCatching { vm.repo.searchTracks(q, state.settings, maxResults = 3) }
                                    .getOrDefault(emptyList())
                                    .firstOrNull { state.settings.allowExplicit || !it.isExplicit }
                            }
                            if (hit != null && matched.none { it.id == hit.id }) {
                                matched.add(hit)
                            }
                            doneCount++
                        }
                        isImporting = false
                        if (matched.isNotEmpty()) {
                            vm.createPlaylistFromFreeTextTracks(playlistName, matched)
                            onDismiss()
                        } else {
                            vm.notifyStatus(str.t("לא נמצאו התאמות לרשימת השירים", "No matching tracks found"))
                        }
                    }
                },
                enabled = !isImporting && parsedPreview.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = lgOnAccent()),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Icon(Icons.Rounded.PlaylistAdd, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (isImporting) str.t("מייבא פלייליסט...", "Importing Playlist...")
                    else str.t("צור פלייליסט מ-${parsedPreview.size} שירים", "Build Playlist from ${parsedPreview.size} Songs"),
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}
