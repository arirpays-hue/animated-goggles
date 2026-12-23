@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class TrackPreferredPlaybackMode(val code: String, val labelHe: String, val labelEn: String) {
    AUTO("AUTO", "ברירת מחדל (אוטומטי)", "Default (Auto)"),
    ALWAYS_VIDEO("VIDEO", "תמיד פתח קליפ וידאו", "Always Open Video Clip"),
    ALWAYS_AUDIO("AUDIO", "תמיד אודיו נקי בלבד", "Always Audio-Only");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe

    companion object {
        fun fromCode(raw: String?): TrackPreferredPlaybackMode =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: AUTO
    }
}

data class SonifyPowerPrefs(
    val defaultLyricsOffsetMs: Long = 0L,
    val trackLyricsOffsets: Map<String, Long> = emptyMap(),
    val autoSnapMidSongLyrics: Boolean = true,
    val showLyricsOffsetButton: Boolean = false,
    val keepScreenOnInlineVideo: Boolean = true,
    val wifiMaxVideoHeight: Int = 720,
    val cellularMaxVideoHeight: Int = 480,
    val preferHardwareH264_30fps: Boolean = true,
    val showLiveClipBadge: Boolean = true,
    val weakSignalProfileEnabled: Boolean = false,
    val trackPlaybackModes: Map<String, String> = emptyMap(),
    val artistPlaybackModes: Map<String, String> = emptyMap(),
    val autoOfflineOnlyWhenCharging: Boolean = false,
    val autoOfflineMinBatteryPct: Int = 30,
    val prewarmPausedByUser: Boolean = false
)

/**
 * Persistent store for all Sonify Pro Power Settings (Lyrics Sync Offset, Clip Quality & Memory,
 * Weak-Signal Master Shield, Charging/Battery Offline Rules & Background Pre-Warm Pause).
 */
object SonifyPowerPrefsStore {
    private const val PREF_NAME = "sonify_power_prefs_v1"

    private val _prefs = MutableStateFlow(SonifyPowerPrefs())
    val prefs: StateFlow<SonifyPowerPrefs> = _prefs.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): SonifyPowerPrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val loadedPrefs = SonifyPowerPrefs(
                defaultLyricsOffsetMs = p.getLong("def_lyr_offset", 0L).coerceIn(-2_500L, 2_500L),
                trackLyricsOffsets = decodeLongMap(p.getString("trk_lyr_offsets", "{}") ?: "{}"),
                autoSnapMidSongLyrics = p.getBoolean("auto_snap_mid_lyr", true),
                showLyricsOffsetButton = p.getBoolean("show_lyr_offset_btn", false),
                keepScreenOnInlineVideo = p.getBoolean("keep_screen_inline_vid", true),
                wifiMaxVideoHeight = p.getInt("wifi_max_vid_h", 720).let { if (it in listOf(360, 480, 720)) it else 720 },
                cellularMaxVideoHeight = p.getInt("cell_max_vid_h", 480).let { if (it in listOf(360, 480)) it else 480 },
                preferHardwareH264_30fps = p.getBoolean("pref_h264_30", true),
                showLiveClipBadge = p.getBoolean("show_clip_badge", true),
                weakSignalProfileEnabled = p.getBoolean("weak_signal_profile", false),
                trackPlaybackModes = decodeStringMap(p.getString("trk_pb_modes", "{}") ?: "{}"),
                artistPlaybackModes = decodeStringMap(p.getString("art_pb_modes", "{}") ?: "{}"),
                autoOfflineOnlyWhenCharging = p.getBoolean("auto_off_charging", false),
                autoOfflineMinBatteryPct = p.getInt("auto_off_min_bat", 30).coerceIn(15, 80),
                prewarmPausedByUser = p.getBoolean("prewarm_paused", false)
            )
            _prefs.value = loadedPrefs
            loaded = true
            return loadedPrefs
        }
    }

    fun update(context: Context, transform: (SonifyPowerPrefs) -> SonifyPowerPrefs): SonifyPowerPrefs {
        val next = transform(ensureLoaded(context))
        _prefs.value = next
        persist(context, next)
        return next
    }

    fun effectiveLyricsOffsetMs(trackId: String): Long {
        val p = _prefs.value
        return p.trackLyricsOffsets[trackId] ?: p.defaultLyricsOffsetMs
    }

    fun nudgeTrackLyricsOffset(context: Context, trackId: String, deltaMs: Long): Long {
        val cur = effectiveLyricsOffsetMs(trackId)
        val next = (cur + deltaMs).coerceIn(-3_000L, 3_000L)
        update(context) { p ->
            val m = p.trackLyricsOffsets.toMutableMap()
            m[trackId] = next
            if (m.size > 200) m.remove(m.keys.first())
            p.copy(trackLyricsOffsets = m)
        }
        return next
    }

    fun resetTrackLyricsOffset(context: Context, trackId: String) {
        update(context) { p ->
            p.copy(trackLyricsOffsets = p.trackLyricsOffsets - trackId)
        }
    }

    fun preferredModeFor(context: Context, track: Track): TrackPreferredPlaybackMode {
        val p = ensureLoaded(context)
        p.trackPlaybackModes[track.id]?.let { return TrackPreferredPlaybackMode.fromCode(it) }
        val artKey = track.artist.trim().lowercase()
        p.artistPlaybackModes[artKey]?.let { return TrackPreferredPlaybackMode.fromCode(it) }
        return TrackPreferredPlaybackMode.AUTO
    }

    fun setTrackPreferredMode(context: Context, trackId: String, mode: TrackPreferredPlaybackMode) {
        update(context) { p ->
            val m = p.trackPlaybackModes.toMutableMap()
            if (mode == TrackPreferredPlaybackMode.AUTO) m.remove(trackId) else m[trackId] = mode.code
            if (m.size > 300) m.remove(m.keys.first())
            p.copy(trackPlaybackModes = m)
        }
    }

    fun setArtistPreferredMode(context: Context, artistName: String, mode: TrackPreferredPlaybackMode) {
        val key = artistName.trim().lowercase()
        if (key.isBlank()) return
        update(context) { p ->
            val m = p.artistPlaybackModes.toMutableMap()
            if (mode == TrackPreferredPlaybackMode.AUTO) m.remove(key) else m[key] = mode.code
            if (m.size > 150) m.remove(m.keys.first())
            p.copy(artistPlaybackModes = m)
        }
    }

    private fun persist(context: Context, p: SonifyPowerPrefs) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putLong("def_lyr_offset", p.defaultLyricsOffsetMs)
            .putString("trk_lyr_offsets", encodeLongMap(p.trackLyricsOffsets))
            .putBoolean("auto_snap_mid_lyr", p.autoSnapMidSongLyrics)
            .putBoolean("show_lyr_offset_btn", p.showLyricsOffsetButton)
            .putBoolean("keep_screen_inline_vid", p.keepScreenOnInlineVideo)
            .putInt("wifi_max_vid_h", p.wifiMaxVideoHeight)
            .putInt("cell_max_vid_h", p.cellularMaxVideoHeight)
            .putBoolean("pref_h264_30", p.preferHardwareH264_30fps)
            .putBoolean("show_clip_badge", p.showLiveClipBadge)
            .putBoolean("weak_signal_profile", p.weakSignalProfileEnabled)
            .putString("trk_pb_modes", encodeStringMap(p.trackPlaybackModes))
            .putString("art_pb_modes", encodeStringMap(p.artistPlaybackModes))
            .putBoolean("auto_off_charging", p.autoOfflineOnlyWhenCharging)
            .putInt("auto_off_min_bat", p.autoOfflineMinBatteryPct)
            .putBoolean("prewarm_paused", p.prewarmPausedByUser)
            .apply()
    }

    private fun encodeLongMap(m: Map<String, Long>): String =
        JSONObject().apply { m.forEach { (k, v) -> put(k, v) } }.toString()

    private fun decodeLongMap(raw: String): Map<String, Long> = runCatching {
        val o = JSONObject(raw)
        buildMap { o.keys().forEach { k -> put(k, o.optLong(k, 0L)) } }
    }.getOrDefault(emptyMap())

    private fun encodeStringMap(m: Map<String, String>): String =
        JSONObject().apply { m.forEach { (k, v) -> put(k, v) } }.toString()

    private fun decodeStringMap(raw: String): Map<String, String> = runCatching {
        val o = JSONObject(raw)
        buildMap { o.keys().forEach { k -> put(k, o.optString(k, "")) } }
    }.getOrDefault(emptyMap())
}

/**
 * Checks device charging state & battery threshold for Smart Auto-Offline background downloads.
 */
object SmartChargingBatteryGate {
    fun isAllowedNow(context: Context): Boolean {
        val power = SonifyPowerPrefsStore.ensureLoaded(context)
        val intent = runCatching {
            context.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return true

        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) (level * 100) / scale else 100
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        if (power.autoOfflineOnlyWhenCharging && !isCharging) return false
        if (!isCharging && pct < power.autoOfflineMinBatteryPct) return false
        return true
    }
}

// =====================================================================
// Download Diagnostics & Telemetry History Store
// =====================================================================
data class DownloadTelemetryEntry(
    val trackTitle: String,
    val sourceEngine: String,
    val sizeMb: Float,
    val speedMbps: Float,
    val success: Boolean,
    val timestampMs: Long
)

object DownloadTelemetryStore {
    private const val PREF_NAME = "sonify_dl_telemetry_v1"
    private val _entries = MutableStateFlow<List<DownloadTelemetryEntry>>(emptyList())
    val entries: StateFlow<List<DownloadTelemetryEntry>> = _entries.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): List<DownloadTelemetryEntry> {
        if (loaded) return _entries.value
        synchronized(this) {
            if (loaded) return _entries.value
            val raw = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString("items", "[]") ?: "[]"
            val parsed = runCatching {
                val arr = JSONArray(raw)
                List(arr.length()) { i ->
                    val o = arr.optJSONObject(i)
                    DownloadTelemetryEntry(
                        trackTitle = o.optString("t"),
                        sourceEngine = o.optString("s"),
                        sizeMb = o.optDouble("mb", 0.0).toFloat(),
                        speedMbps = o.optDouble("sp", 0.0).toFloat(),
                        success = o.optBoolean("ok", true),
                        timestampMs = o.optLong("ts", 0L)
                    )
                }.filter { it.trackTitle.isNotBlank() }
            }.getOrDefault(emptyList())
            _entries.value = parsed
            loaded = true
            return parsed
        }
    }

    fun record(
        context: Context,
        trackTitle: String,
        sourceEngine: String,
        sizeMb: Float,
        speedMbps: Float,
        success: Boolean
    ) {
        val cur = ensureLoaded(context)
        val entry = DownloadTelemetryEntry(
            trackTitle = trackTitle,
            sourceEngine = sourceEngine,
            sizeMb = sizeMb.coerceAtLeast(0f),
            speedMbps = speedMbps.coerceAtLeast(0f),
            success = success,
            timestampMs = System.currentTimeMillis()
        )
        val updated = (listOf(entry) + cur).take(20)
        _entries.value = updated
        runCatching {
            val arr = JSONArray()
            updated.forEach { e ->
                arr.put(JSONObject().apply {
                    put("t", e.trackTitle)
                    put("s", e.sourceEngine)
                    put("mb", e.sizeMb.toDouble())
                    put("sp", e.speedMbps.toDouble())
                    put("ok", e.success)
                    put("ts", e.timestampMs)
                })
            }
            context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit().putString("items", arr.toString()).apply()
        }
    }

    fun clear(context: Context) {
        _entries.value = emptyList()
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("items", "[]").apply()
    }
}

// =====================================================================
// Offline File Integrity Scanner & Repair Utility
// =====================================================================
data class OfflineIntegrityReport(
    val healthyTracksCount: Int,
    val removedCorruptCount: Int,
    val removedTempCount: Int,
    val freedMb: Float
)

object OfflineIntegrityScanner {
    suspend fun scanAndRepair(context: Context): OfflineIntegrityReport = withContext(Dispatchers.IO) {
        val offlineDir = File(context.filesDir, "offline_tracks")
        val precacheDir = File(context.cacheDir, "stream_precache")
        var healthy = 0
        var corruptRemoved = 0
        var tempRemoved = 0
        var freedBytes = 0L

        fun dirBytes(f: File): Long = if (f.isDirectory) f.listFiles()?.sumOf { dirBytes(it) } ?: 0L else f.length()
        val hasActiveDownloads = OfflineDownloadCoordinator.state.value.downloadingIds.isNotEmpty()
        val activeCutoffMs = System.currentTimeMillis() - 2L * 60_000L

        if (offlineDir.exists()) {
            offlineDir.listFiles()?.forEach { f ->
                val n = f.name
                val isTemp = n.endsWith(".tmp") || n.endsWith(".part") || n.endsWith(".wvtmp") || n.startsWith("hls_seg_")
                when {
                    isTemp && (!hasActiveDownloads || f.lastModified() < activeCutoffMs) -> {
                        freedBytes += dirBytes(f)
                        if (f.deleteRecursively()) tempRemoved++
                    }
                    f.isFile && f.extension == "media" -> {
                        if (f.length() < 16_384L) {
                            freedBytes += f.length()
                            if (f.delete()) corruptRemoved++
                        } else {
                            healthy++
                        }
                    }
                }
            }
        }
        if (precacheDir.exists()) {
            precacheDir.listFiles()?.forEach { f ->
                val n = f.name
                val isStale = !hasActiveDownloads || f.lastModified() < activeCutoffMs
                if (isStale && (n.endsWith(".tmp") || n.endsWith(".part") || n.startsWith("hls_seg_") || (f.isFile && f.length() < 16_384L))) {
                    freedBytes += dirBytes(f)
                    if (f.deleteRecursively()) tempRemoved++
                }
            }
        }
        OfflineIntegrityReport(
            healthyTracksCount = healthy,
            removedCorruptCount = corruptRemoved,
            removedTempCount = tempRemoved,
            freedMb = freedBytes / (1024f * 1024f)
        )
    }
}

// =====================================================================
// UI COMPONENT #1: Compact Lyrics Sync Offset Bar (±0.2s)
// =====================================================================
@Composable
fun LyricsQuickOffsetBar(
    trackId: String,
    palette: LyricsContrastPalette,
    isEn: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val power by SonifyPowerPrefsStore.prefs.collectAsState()
    LaunchedEffect(Unit) { SonifyPowerPrefsStore.ensureLoaded(context) }
    val offsetMs = power.trackLyricsOffsets[trackId] ?: power.defaultLyricsOffsetMs
    val offsetSecLabel = remember(offsetMs) {
        val sec = offsetMs / 1000f
        if (offsetMs == 0L) "0.0s"
        else String.format(Locale.US, "%+.1fs", sec)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(palette.pillBackground)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Timer, null, tint = palette.pillText, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(5.dp))
            Text(
                text = if (isEn) "Sync: $offsetSecLabel" else "סנכרון: $offsetSecLabel",
                color = palette.pillText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(palette.cardBackground.copy(alpha = 0.55f))
                    .clickable { SonifyPowerPrefsStore.nudgeTrackLyricsOffset(context, trackId, -200L) }
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text("-0.2s", color = palette.headerText, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
            if (offsetMs != 0L) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.25f))
                        .clickable { SonifyPowerPrefsStore.resetTrackLyricsOffset(context, trackId) }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(if (isEn) "Reset" else "אפס", color = palette.headerText, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(palette.cardBackground.copy(alpha = 0.55f))
                    .clickable { SonifyPowerPrefsStore.nudgeTrackLyricsOffset(context, trackId, +200L) }
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text("+0.2s", color = palette.headerText, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

// =====================================================================
// UI COMPONENT #2: Live Clip Stream Badge & Quick Quality / Mode Sheet
// =====================================================================
@Composable
fun LiveClipStreamBadge(
    isUsingWebEngine: Boolean,
    codecLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = remember(isUsingWebEngine, codecLabel) {
        when {
            isUsingWebEngine -> "WebView Clip"
            codecLabel.isNotBlank() -> codecLabel
            else -> "H.264 Clip"
        }
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.76f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.HighQuality, null, tint = SpotifyGreen, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
fun ClipStreamQuickSwitchSheet(
    track: Track,
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val power by SonifyPowerPrefsStore.prefs.collectAsState()
    LaunchedEffect(Unit) { SonifyPowerPrefsStore.ensureLoaded(context) }

    val curTrackMode = TrackPreferredPlaybackMode.fromCode(power.trackPlaybackModes[track.id])
    val curArtistMode = TrackPreferredPlaybackMode.fromCode(power.artistPlaybackModes[track.artist.trim().lowercase()])

    val lg = LocalLiquidGlass.current

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(str.t("בקרת איכות קליפ ומנוע וידאו", "Live Clip Quality & Engine"), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (state.isUsingWebEngine) str.t("מצב פעיל: נגן WebView", "Active: WebView Clip Player")
                else "${str.t("זרם פעיל:", "Active stream:")} ${state.resolvedStreams?.codecLabel ?: "HD Video"}",
                color = SpotifyGreen,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(14.dp))
            Text(str.t("החלף איכות קליפ מיד (ללא קפיצה ל-0:00):", "Switch clip quality live (keeps timestamp):"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    Triple(720, "720p HD", false),
                    Triple(480, "480p", false),
                    Triple(360, "360p", false),
                    Triple(0, "WebView", true)
                ).forEach { (h, lbl, useWeb) ->
                    val active = (useWeb && state.isUsingWebEngine) ||
                        (!useWeb && !state.isUsingWebEngine && state.resolvedStreams?.codecLabel?.contains("${h}p", true) == true)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = active, cornerRadius = 14.dp)
                                else Modifier.clip(RoundedCornerShape(10.dp)).background(if (active) SpotifyGreen else SpotifyCard)
                            )
                            .clickable {
                                vm.switchClipQualityOrEngine(targetMaxHeight = h, forceWebEngine = useWeb)
                                onDismiss()
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(lbl, color = if (active) (if (lg.isActive) Color.White else lgOnAccent()) else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }

            HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 14.dp))

            Text(str.t("זיכרון העדפת קליפ/אודיו לשיר זה:", "Remember Video/Audio preference for this song:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(TrackPreferredPlaybackMode.entries) { mode ->
                    FilterChip(
                        selected = curTrackMode == mode,
                        onClick = {
                            SonifyPowerPrefsStore.setTrackPreferredMode(context, track.id, mode)
                            vm.notifyStatus(str.t("נשמרה העדפה לשיר: ${mode.label(isEn)}", "Saved for track: ${mode.label(isEn)}"))
                        },
                        label = { Text(mode.label(isEn), fontSize = 11.5.sp) }
                    )
                }
            }

            if (track.artist.isNotBlank() && !track.artist.contains("unknown", true)) {
                Spacer(Modifier.height(10.dp))
                Text(str.t("זיכרון העדפה עבור האמן (${track.artist}):", "Remember preference for artist (${track.artist}):"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(TrackPreferredPlaybackMode.entries) { mode ->
                        FilterChip(
                            selected = curArtistMode == mode,
                            onClick = {
                                SonifyPowerPrefsStore.setArtistPreferredMode(context, track.artist, mode)
                                vm.notifyStatus(str.t("נשמרה העדפה לאמן: ${mode.label(isEn)}", "Saved for artist: ${mode.label(isEn)}"))
                            },
                            label = { Text(mode.label(isEn), fontSize = 11.5.sp) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

// =====================================================================
// SETTINGS CARD #1: Lyrics Sync & Timing Calibration
// =====================================================================
@Composable
fun LyricsSyncSettingsCard(state: UiState, vm: AppViewModel) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val power by SonifyPowerPrefsStore.prefs.collectAsState()
    LaunchedEffect(Unit) { SonifyPowerPrefsStore.ensureLoaded(context) }

    val defSec = String.format(Locale.US, "%+.1fs", power.defaultLyricsOffsetMs / 1000f)
    val lg = LocalLiquidGlass.current

    Card(
        modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(str.t("סנכרון מילים וקיזוז זמן (Lyrics Sync)", "Synced Lyrics & Timing Offset"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(str.t("קיזוז ברירת מחדל למילים:", "Default Lyrics Offset:"), color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Text(if (power.defaultLyricsOffsetMs == 0L) "0.0s" else defSec, color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
            }
            Slider(
                value = power.defaultLyricsOffsetMs.toFloat(),
                onValueChange = { v ->
                    val snapped = ((v / 100f).toInt() * 100L).coerceIn(-2_500L, 2_500L)
                    SonifyPowerPrefsStore.update(context) { it.copy(defaultLyricsOffsetMs = snapped) }
                },
                valueRange = -2_500f..2_500f,
                colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
            )

            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(str.t("הצג כפתור שעון לקיזוז מילים בכרטיס השיר", "Show Lyrics Sync Timer Button"), color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(str.t("מוסתר כברירת מחדל לשמירה על כרטיס מילים נקי • מוסיף כפתור ±0.2s מהיר", "Hidden by default for a clean lyrics header • enables quick ±0.2s sync button"), color = SpotifySubtle, fontSize = 11.5.sp)
                }
                Switch(
                    checked = power.showLyricsOffsetButton,
                    onCheckedChange = { v -> SonifyPowerPrefsStore.update(context) { it.copy(showLyricsOffsetButton = v) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                )
            }

            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(str.t("קפיצה מיידית לשורה הפעילה באמצע שיר", "Auto-Snap Mid-Song Lyrics"), color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(str.t("כשמילים נמצאות תוך כדי שהשיר כבר מושמע, קופץ מיד לשורה הנוכחית", "Snaps immediately to the live line when lyrics finish loading mid-song"), color = SpotifySubtle, fontSize = 11.5.sp)
                }
                Switch(
                    checked = power.autoSnapMidSongLyrics,
                    onCheckedChange = { v -> SonifyPowerPrefsStore.update(context) { it.copy(autoSnapMidSongLyrics = v) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                )
            }

            if (power.defaultLyricsOffsetMs != 0L || power.trackLyricsOffsets.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        SonifyPowerPrefsStore.update(context) { it.copy(defaultLyricsOffsetMs = 0L, trackLyricsOffsets = emptyMap()) }
                        vm.notifyStatus(str.t("כל קיזוזי המילים אופסו ל-0.0s", "All lyrics timing offsets reset"))
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(str.t("אפס את כל קיזוזי המילים (${power.trackLyricsOffsets.size} שירים)", "Reset All Lyrics Offsets (${power.trackLyricsOffsets.size})"), color = SpotifyWhite, fontSize = 12.sp)
                }
            }
        }
    }
}

// =====================================================================
// SETTINGS CARD #2: Video Clips, H.264 30fps & Weak-Signal Shield
// =====================================================================
@Composable
fun VideoClipsAndWeakSignalSettingsCard(state: UiState, vm: AppViewModel) {
    val context = LocalContext.current
    val str = state.strings
    val power by SonifyPowerPrefsStore.prefs.collectAsState()
    val lg = LocalLiquidGlass.current
    LaunchedEffect(Unit) { SonifyPowerPrefsStore.ensureLoaded(context) }

    Card(
        modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(str.t("וידאו, קליפים ופרופיל קליטה חלשה", "Video Clips & Weak-Signal Shield"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(str.t("פרופיל חיסכון בנתונים וקליטה חלשה", "Weak-Signal & Data Saver Profile"), color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(str.t("מגביל קליפים ל-360p/480p, עוצר טעינות רקע בסלולר ומונע קטיעות", "Caps clips to 360p/480p, pauses heavy cellular pre-warming & prevents stalls"), color = SpotifySubtle, fontSize = 11.5.sp)
                }
                Switch(
                    checked = power.weakSignalProfileEnabled,
                    onCheckedChange = { v ->
                        SonifyPowerPrefsStore.update(context) { it.copy(weakSignalProfileEnabled = v) }
                        if (v) InnerTubeTurboStreamEngine.cancelAllBackgroundWork()
                        vm.notifyStatus(if (v) str.t("פרופיל קליטה חלשה הופעל", "Weak-Signal Shield ON") else str.t("פרופיל קליטה חלשה כובה", "Weak-Signal Shield OFF"))
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                )
            }

            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(str.t("שמור מסך דולק בזמן צפייה בקליפ", "Keep Screen Awake During Video Clips"), color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(str.t("מונע כיבוי מסך אוטומטי גם בקליפ מוקטן בתוך מסך הנגן", "Keeps screen awake for inline clips as well as fullscreen"), color = SpotifySubtle, fontSize = 11.5.sp)
                }
                Switch(
                    checked = power.keepScreenOnInlineVideo,
                    onCheckedChange = { v -> SonifyPowerPrefsStore.update(context) { it.copy(keepScreenOnInlineVideo = v) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                )
            }

            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(str.t("העדף קידוד חומרה H.264 ≤ 30fps", "Prefer Hardware H.264 ≤ 30fps"), color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(str.t("מונע קטיעות והתחממות לעומת 60fps / AV1", "Eliminates frame drops & heat vs 60fps / software AV1"), color = SpotifySubtle, fontSize = 11.5.sp)
                }
                Switch(
                    checked = power.preferHardwareH264_30fps,
                    onCheckedChange = { v -> SonifyPowerPrefsStore.update(context) { it.copy(preferHardwareH264_30fps = v) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                )
            }

            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(str.t("הצג תג איכות חי על קליפים (לחיץ)", "Show Live Clip Quality Badge"), color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(str.t("מאפשר להחליף רזולוציה או WebView בלחיצה אחת על הקליפ", "Tap badge on video to switch resolution, WebView or per-song video mode"), color = SpotifySubtle, fontSize = 11.5.sp)
                }
                Switch(
                    checked = power.showLiveClipBadge,
                    onCheckedChange = { v -> SonifyPowerPrefsStore.update(context) { it.copy(showLiveClipBadge = v) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                )
            }

            Spacer(Modifier.height(6.dp))
            Text(str.t("רזולוציית קליפ מקסימלית ב-Wi-Fi:", "Max Clip Resolution on Wi-Fi:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(360, 480, 720).forEach { h ->
                    FilterChip(
                        selected = power.wifiMaxVideoHeight == h,
                        onClick = { SonifyPowerPrefsStore.update(context) { it.copy(wifiMaxVideoHeight = h) } },
                        label = { Text("${h}p", fontSize = 12.sp) }
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(str.t("רזולוציית קליפ מקסימלית בסלולר:", "Max Clip Resolution on Cellular:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(360, 480).forEach { h ->
                    FilterChip(
                        selected = power.cellularMaxVideoHeight == h,
                        onClick = { SonifyPowerPrefsStore.update(context) { it.copy(cellularMaxVideoHeight = h) } },
                        label = { Text("${h}p", fontSize = 12.sp) }
                    )
                }
            }

            val savedModesCount = power.trackPlaybackModes.size + power.artistPlaybackModes.size
            if (savedModesCount > 0) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        SonifyPowerPrefsStore.update(context) { it.copy(trackPlaybackModes = emptyMap(), artistPlaybackModes = emptyMap()) }
                        vm.notifyStatus(str.t("העדפות קליפ/אודיו לפי שיר ואמן נוקו", "Cleared per-song/artist clip preferences"))
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(str.t("נקה העדפות קליפ/אודיו שמורות ($savedModesCount)", "Clear Saved Video/Audio Prefs ($savedModesCount)"), color = SpotifyWhite, fontSize = 12.sp)
                }
            }
        }
    }
}

// =====================================================================
// SETTINGS CARD #3: Download Diagnostics, Charging Rules & Integrity Check
// =====================================================================
@Composable
fun DownloadDiagnosticsAndIntegrityCard(state: UiState, vm: AppViewModel) {
    val context = LocalContext.current
    val str = state.strings
    val scope = rememberCoroutineScope()
    val power by SonifyPowerPrefsStore.prefs.collectAsState()
    val telemetry by DownloadTelemetryStore.entries.collectAsState()
    LaunchedEffect(Unit) {
        SonifyPowerPrefsStore.ensureLoaded(context)
        DownloadTelemetryStore.ensureLoaded(context)
    }

    var isScanning by remember { mutableStateOf(false) }
    var lastReport by remember { mutableStateOf<OfflineIntegrityReport?>(null) }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val lg = LocalLiquidGlass.current

    Card(
        modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(str.t("דיאגנוסטיקת הורדות, טעינה ובדיקת תקינות", "Download Diagnostics, Battery Rules & Integrity"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))

            // Smart Charging & Battery Rules for Auto-Offline
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(str.t("הורדה אוטומטית ברקע רק בטעינה", "Auto-Offline Only While Charging"), color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(str.t("מוריד שירים שאהבת אוטומטית רק כשהמכשיר מחובר למטען", "Background auto-downloads wait for power cable"), color = SpotifySubtle, fontSize = 11.5.sp)
                }
                Switch(
                    checked = power.autoOfflineOnlyWhenCharging,
                    onCheckedChange = { v -> SonifyPowerPrefsStore.update(context) { it.copy(autoOfflineOnlyWhenCharging = v) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                )
            }

            Spacer(Modifier.height(6.dp))
            Text(str.t("סף סוללה מינימלי להורדות אוטומטיות:", "Minimum battery for auto-downloads:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(20, 30, 50).forEach { pct ->
                    FilterChip(
                        selected = power.autoOfflineMinBatteryPct == pct,
                        onClick = { SonifyPowerPrefsStore.update(context) { it.copy(autoOfflineMinBatteryPct = pct) } },
                        label = { Text("$pct%+", fontSize = 12.sp) }
                    )
                }
            }

            HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 10.dp))

            // Offline Integrity Check Button
            Button(
                onClick = {
                    if (!isScanning) {
                        isScanning = true
                        scope.launch {
                            val rep = OfflineIntegrityScanner.scanAndRepair(context)
                            vm.refreshOfflineStorageState()
                            lastReport = rep
                            isScanning = false
                            vm.notifyStatus(
                                str.t(
                                    "בדיקת תקינות הושלמה: ${rep.healthyTracksCount} תקינים, הוסרו ${rep.removedCorruptCount} פגומים ו-${rep.removedTempCount} שאריות",
                                    "Integrity check done: ${rep.healthyTracksCount} healthy, removed ${rep.removedCorruptCount} corrupt & ${rep.removedTempCount} temp"
                                )
                            )
                        }
                    }
                },
                enabled = !isScanning,
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isScanning) {
                    CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(str.t("סורק קבצי אופליין...", "Scanning offline files..."), fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Rounded.Verified, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str.t("בדיקת תקינות קבצי אופליין וניקוי שאריות", "Offline Integrity Check & Temp Repair"), fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                }
            }

            lastReport?.let { rep ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = str.t(
                        "תוצאה: ${rep.healthyTracksCount} קבצים תקינים • נוקו ${rep.removedCorruptCount} פגומים + ${rep.removedTempCount} קבצים זמניים (${String.format("%.1f", rep.freedMb)} MB פונו)",
                        "Result: ${rep.healthyTracksCount} healthy • Cleaned ${rep.removedCorruptCount} corrupt + ${rep.removedTempCount} temp (${String.format("%.1f", rep.freedMb)} MB freed)"
                    ),
                    color = SpotifyGreen,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Recent Downloads Telemetry Log
            if (telemetry.isNotEmpty()) {
                HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(str.t("היסטוריית מקור ומהירות הורדות אחרונות:", "Recent Download Speed & Engine Log:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(
                        str.t("נקה", "Clear"),
                        color = SpotifySubtle,
                        fontSize = 11.5.sp,
                        modifier = Modifier.clickable { DownloadTelemetryStore.clear(context) }
                    )
                }
                Spacer(Modifier.height(6.dp))
                telemetry.take(5).forEach { e ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .then(
                                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 14.dp, tintStrength = 0.14f)
                                else Modifier.clip(RoundedCornerShape(10.dp)).background(SpotifyCard)
                            )
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (e.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                            null,
                            tint = if (e.success) SpotifyGreen else Color(0xFFFF8A80),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(e.trackTitle, color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val spdPart = if (e.speedMbps >= 0.1f) " • ${String.format("%.1f", e.speedMbps)} MB/s" else ""
                            val mbPart = if (e.sizeMb >= 0.1f) " • ${String.format("%.1f", e.sizeMb)} MB" else ""
                            Text("${e.sourceEngine}$spdPart$mbPart", color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (e.timestampMs > 0L) {
                            Text(timeFmt.format(Date(e.timestampMs)), color = SpotifyMuted, fontSize = 10.5.sp)
                        }
                    }
                }
            }
        }
    }
}
