@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.compose.animation.animateContentSize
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class SonifyStabilityPrefs(
    val autoRecoverOnNetworkReturn: Boolean = true,
    val autoSkipUnplayableOnError: Boolean = true,
    val speakerSafeVolumeGuardEnabled: Boolean = true,
    val speakerSafeMaxVolumePct: Int = 45,
    val perDeviceVolumeMemoryEnabled: Boolean = false
)

data class StabilityEventItem(
    val timestampMs: Long,
    val tag: String,
    val detail: String
)

/**
 * Thread-safe diagnostic ring buffer (last 25 self-heal, network recovery, & audio protection events).
 */
object SonifyStabilityEventLog {
    private val items = CopyOnWriteArrayList<StabilityEventItem>()
    private val healedCounter = AtomicInteger(0)

    private val _events = MutableStateFlow<List<StabilityEventItem>>(emptyList())
    val events: StateFlow<List<StabilityEventItem>> = _events.asStateFlow()

    private val _healedCount = MutableStateFlow(0)
    val healedCount: StateFlow<Int> = _healedCount.asStateFlow()

    fun record(tag: String, detail: String, countsAsHeal: Boolean = false) {
        val entry = StabilityEventItem(System.currentTimeMillis(), tag, detail)
        items.add(0, entry)
        while (items.size > 25) {
            runCatching { items.removeAt(items.lastIndex) }
        }
        _events.value = items.toList()
        if (countsAsHeal) {
            _healedCount.value = healedCounter.incrementAndGet()
        }
    }

    fun clear() {
        items.clear()
        _events.value = emptyList()
    }

    fun exportAsText(): String {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        return buildString {
            append("OmniBeat Stability Log (Self-healed: ${healedCounter.get()})\n")
            items.forEach { e ->
                append("[").append(fmt.format(Date(e.timestampMs))).append("] ")
                append(e.tag).append(": ").append(e.detail).append('\n')
            }
        }.trim()
    }
}

/**
 * Persistent store for Stability Shield, Speaker Volume Protection & Per-Device Volume Memory.
 */
object SonifyStabilityStore {
    private const val PREF_NAME = "sonify_stability_shield_v1"

    private val _prefs = MutableStateFlow(SonifyStabilityPrefs())
    val prefs: StateFlow<SonifyStabilityPrefs> = _prefs.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): SonifyStabilityPrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val cfg = SonifyStabilityPrefs(
                autoRecoverOnNetworkReturn = p.getBoolean("auto_net_recover", true),
                autoSkipUnplayableOnError = p.getBoolean("auto_skip_error", true),
                speakerSafeVolumeGuardEnabled = p.getBoolean("speaker_vol_guard", true),
                speakerSafeMaxVolumePct = p.getInt("speaker_max_pct", 45).let { if (it in listOf(30, 45, 60)) it else 45 },
                perDeviceVolumeMemoryEnabled = p.getBoolean("per_device_vol_mem", false)
            )
            _prefs.value = cfg
            loaded = true
            return cfg
        }
    }

    fun current(): SonifyStabilityPrefs = _prefs.value

    fun update(context: Context, transform: (SonifyStabilityPrefs) -> SonifyStabilityPrefs): SonifyStabilityPrefs {
        val next = transform(ensureLoaded(context)).let {
            it.copy(speakerSafeMaxVolumePct = it.speakerSafeMaxVolumePct.coerceIn(20, 80))
        }
        _prefs.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("auto_net_recover", next.autoRecoverOnNetworkReturn)
            .putBoolean("auto_skip_error", next.autoSkipUnplayableOnError)
            .putBoolean("speaker_vol_guard", next.speakerSafeVolumeGuardEnabled)
            .putInt("speaker_max_pct", next.speakerSafeMaxVolumePct)
            .putBoolean("per_device_vol_mem", next.perDeviceVolumeMemoryEnabled)
            .apply()
        return next
    }

    fun saveVolumeForOutput(context: Context, outputType: DetectedAudioOutputType, volumeFraction: Float) {
        val clamped = volumeFraction.coerceIn(0.05f, 1.0f)
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putFloat("saved_vol_${outputType.name}", clamped)
            .apply()
    }

    fun loadVolumeForOutput(context: Context, outputType: DetectedAudioOutputType): Float? {
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val key = "saved_vol_${outputType.name}"
        return if (sp.contains(key)) sp.getFloat(key, 0.5f).coerceIn(0.05f, 1.0f) else null
    }
}

/**
 * Zero-battery-drain ConnectivityManager callback that triggers `onReconnected`
 * ONLY when internet genuinely returns after a network drop (elevator/tunnel/Wi-Fi->4G switch).
 */
class NetworkReconnectMonitor(
    private val context: Context,
    private val onReconnected: () -> Unit
) {
    private val registered = AtomicBoolean(false)
    @Volatile private var wasDisconnected = false
    @Volatile private var lastTriggerMs = 0L
    private var callback: ConnectivityManager.NetworkCallback? = null

    fun start() {
        if (!registered.compareAndSet(false, true)) return
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: run { registered.set(false); return }
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                wasDisconnected = true
            }

            override fun onAvailable(network: Network) {
                val now = System.currentTimeMillis()
                if (wasDisconnected && (now - lastTriggerMs) > 1_800L) {
                    wasDisconnected = false
                    lastTriggerMs = now
                    onReconnected()
                }
            }
        }
        callback = cb
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, cb)
        }.onFailure {
            registered.set(false)
            callback = null
        }
    }

    fun stop() {
        if (!registered.compareAndSet(true, false)) return
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        callback?.let { cb -> runCatching { cm?.unregisterNetworkCallback(cb) } }
        callback = null
    }
}

/**
 * Track-Countdown Sleep Timer ("Stop after 2 / 3 / 5 songs"):
 * Complements the minute-based & end-of-track sleep timers with clean live badge state.
 */
object SmartSleepByTracksManager {
    private val _remainingTracks = MutableStateFlow<Int?>(null)
    val remainingTracks: StateFlow<Int?> = _remainingTracks.asStateFlow()

    fun setTrackCount(count: Int?) {
        _remainingTracks.value = count?.takeIf { it > 0 }
    }

    fun clear() {
        _remainingTracks.value = null
    }

    /**
     * Called when a song finishes naturally. Returns `true` if playback should pause now!
     */
    fun onTrackEndedShouldStop(): Boolean {
        val cur = _remainingTracks.value ?: return false
        val next = cur - 1
        return if (next <= 0) {
            _remainingTracks.value = null
            true
        } else {
            _remainingTracks.value = next
            false
        }
    }
}

/**
 * Smart Queue Deduplicator & Artist-Spread Organizer:
 * - Removes duplicate track IDs from the upcoming queue.
 * - Reorders upcoming tracks using a greedy max-spacing algorithm so consecutive songs
 *   by the same artist are spread apart smoothly!
 */
object SmartQueueSpreadHelper {
    data class SpreadResult(
        val organized: List<Track>,
        val duplicatesRemoved: Int
    )

    fun dedupeAndSpreadUpcoming(upcoming: List<Track>, lastPlayedArtist: String?): SpreadResult {
        if (upcoming.isEmpty()) return SpreadResult(emptyList(), 0)
        val unique = upcoming.distinctBy { it.id }
        val removed = upcoming.size - unique.size
        if (unique.size <= 2) return SpreadResult(unique, removed)

        val buckets = LinkedHashMap<String, ArrayDeque<Track>>()
        unique.forEach { t ->
            val key = t.artist.trim().lowercase().ifBlank { t.id }
            buckets.getOrPut(key) { ArrayDeque() }.addLast(t)
        }

        val out = ArrayList<Track>(unique.size)
        var prevArtistKey = lastPlayedArtist?.trim()?.lowercase().orEmpty()

        while (out.size < unique.size) {
            // Pick the largest remaining artist bucket that differs from prevArtistKey
            val chosenKey = buckets.entries
                .filter { it.value.isNotEmpty() && it.key != prevArtistKey }
                .maxByOrNull { it.value.size }
                ?.key
                ?: buckets.entries.firstOrNull { it.value.isNotEmpty() }?.key
                ?: break

            val nextTrack = buckets[chosenKey]?.removeFirstOrNull() ?: break
            out.add(nextTrack)
            prevArtistKey = chosenKey
        }
        return SpreadResult(out, removed)
    }
}

/**
 * Settings Card: Stability Shield, Speaker Volume Protection & Recovery Log
 */
@Composable
fun StabilityAndResilienceSettingsCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val str = state.strings
    val isEn = str.isEn
    val stab by SonifyStabilityStore.prefs.collectAsState()
    val events by SonifyStabilityEventLog.events.collectAsState()
    val healedCount by SonifyStabilityEventLog.healedCount.collectAsState()
    var showLog by remember { mutableStateOf(false) }

    val lg = LocalLiquidGlass.current
    LaunchedEffect(Unit) { SonifyStabilityStore.ensureLoaded(context) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier.size(34.dp).clip(CircleShape).omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Shield, null, tint = SpotifyGreen, modifier = Modifier.size(19.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            str.t("מגן יציבות, התאוששות מרשת וווליום חכם", "Stability Shield, Network Recovery & Safe Volume"),
                            color = SpotifyGreen,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            str.t(
                                "שוחזר אוטומטית בסשן זה: $healedCount אירועים",
                                "Auto-healed this session: $healedCount events"
                            ),
                            color = SpotifySubtle,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp, tintStrength = 0.14f) else Modifier),
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard),
                shape = RoundedCornerShape(if (lg.isActive) 16.dp else 12.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    StabilitySwitchRow(
                        title = str.t("התאוששות אוטומטית בחזרת אינטרנט (מנהרה / 4G)", "Auto-Recover Playback on Network Return"),
                        subtitle = str.t("מחדש אוטומטית את השיר מהשנייה שנעצרה ברגע שהקליטה חוזרת", "Resumes stalled songs automatically the instant internet reconnects"),
                        checked = stab.autoRecoverOnNetworkReturn
                    ) { v -> SonifyStabilityStore.update(context) { it.copy(autoRecoverOnNetworkReturn = v) } }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    StabilitySwitchRow(
                        title = str.t("דילוג אוטומטי על שיר שבור/חסום", "Auto-Skip Broken or Unplayable Tracks"),
                        subtitle = str.t("אם שיר נכשל בכל הניסיונות, מדלג אוטומטית לבא בתור (עד 3 ברצף)", "Automatically advances to the next track after all retries fail (max 3 loop cap)"),
                        checked = stab.autoSkipUnplayableOnError
                    ) { v -> SonifyStabilityStore.update(context) { it.copy(autoSkipUnplayableOnError = v) } }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    StabilitySwitchRow(
                        title = str.t("הגנת ווליום במעבר מאוזניות לרמקול הטלפון", "Speaker Safe Volume Guard (Headset -> Speaker)"),
                        subtitle = str.t("מגביל אוטומטית את עוצמת הרמקול ל-${stab.speakerSafeMaxVolumePct}% בניתוק אוזניות למניעת הבהלה", "Caps phone speaker volume to ${stab.speakerSafeMaxVolumePct}% on headset disconnect"),
                        checked = stab.speakerSafeVolumeGuardEnabled
                    ) { v -> SonifyStabilityStore.update(context) { it.copy(speakerSafeVolumeGuardEnabled = v) } }

                    if (stab.speakerSafeVolumeGuardEnabled) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(str.t("תקרת ווליום רמקול:", "Speaker cap:"), color = SpotifySubtle, fontSize = 11.5.sp)
                            listOf(30, 45, 60).forEach { pct ->
                                val sel = stab.speakerSafeMaxVolumePct == pct
                                Box(
                                    modifier = Modifier
                                        .then(
                                            if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                            else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyDarkSurface)
                                        )
                                        .clickable { SonifyStabilityStore.update(context) { it.copy(speakerSafeMaxVolumePct = pct) } }
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text("$pct%", color = if (sel) (if (lg.isActive) Color.White else lgOnAccent()) else SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    StabilitySwitchRow(
                        title = str.t("זיכרון ווליום נפרד לכל מכשיר (רמקול / Bluetooth / חוטי)", "Per-Device Volume Memory (Speaker / BT / Wired)"),
                        subtitle = str.t("זוכר אוטומטית את הווליום שבחרת לרמקול בנפרד מהאוזניות", "Remembers & restores separate volume levels for speaker vs headphones"),
                        checked = stab.perDeviceVolumeMemoryEnabled
                    ) { v -> SonifyStabilityStore.update(context) { it.copy(perDeviceVolumeMemoryEnabled = v) } }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { showLog = !showLog },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.6f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.HealthAndSafety, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        if (showLog) str.t("הסתר יומן יציבות", "Hide Stability Log")
                        else str.t("יומן יציבות (${events.size})", "Stability Log (${events.size})"),
                        color = SpotifyWhite,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (events.isNotEmpty()) {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(SonifyStabilityEventLog.exportAsText()))
                            vm.notifyStatus(str.t("יומן היציבות הועתק ללוח!", "Stability log copied!"))
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, SpotifyCard)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, null, tint = SpotifySubtle, modifier = Modifier.size(15.dp))
                    }
                }
            }

            if (showLog) {
                Spacer(Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else Color(0xFF101613)),
                    shape = RoundedCornerShape(if (lg.isActive) 14.dp else 10.dp),
                    modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 14.dp, tintStrength = 0.16f) else Modifier)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (events.isEmpty()) {
                            Text(
                                str.t("הכל יציב וחלק — לא נרשמו תקלות או ניתוקים בסשן זה.", "All smooth — zero stalls or disconnects logged this session."),
                                color = SpotifyGreen,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        } else {
                            val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
                            events.take(8).forEach { ev ->
                                Text(
                                    text = "[${fmt.format(Date(ev.timestampMs))}] ${ev.tag} • ${ev.detail}",
                                    color = SpotifySubtle,
                                    fontSize = 11.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = { SonifyStabilityEventLog.clear() },
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text(str.t("נקה יומן", "Clear Log"), color = Color(0xFFFF8A80), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StabilitySwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = SpotifySubtle, fontSize = 11.sp, lineHeight = 14.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
        )
    }
}
