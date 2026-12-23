@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// =====================================================================
// 1. FULL BACKUP & RESTORE MANAGER (Single JSON file via Android SAF)
// =====================================================================
object FullBackupManager {
    private val BACKED_UP_PREF_FILES = listOf(
        "sonify_prefs",
        "sonify_song_notes_ratings_v1",
        "sonify_listening_streak_v1",
        "sonify_custom_ai_categories_v1",
        "sonify_device_ui_adaptation_v1",
        "sonify_per_device_audio_tuning_v1",
        "sonify_now_playing_visibility_v1",
        "sonify_workout_commute_deck_v1",
        "sonify_device_video_progress_v1",
        "sonify_smart_ux_prefs_v1",
        "sonify_ai_sound_lab_v1",
        "sonify_ai_quota_saver_v1",
        "sonify_track_bookmarks_v1",
        "sonify_sample_speed_v1"
    )

    suspend fun exportBackupToUri(context: Context, uri: Uri): Pair<Boolean, Int> = withContext(Dispatchers.IO) {
        runCatching {
            val app = context.applicationContext
            val root = JSONObject().apply {
                put("format", "sonify_full_backup_v1")
                put("exportedAtMs", System.currentTimeMillis())
            }
            val prefsBundle = JSONObject()
            var totalKeys = 0

            for (prefName in BACKED_UP_PREF_FILES) {
                val all = app.getSharedPreferences(prefName, Context.MODE_PRIVATE).all
                if (all.isEmpty()) continue
                val storeObj = JSONObject()
                for ((k, v) in all) {
                    if (v == null) continue
                    val entry = JSONObject()
                    when (v) {
                        is Boolean -> { entry.put("t", "b"); entry.put("v", v) }
                        is Int -> { entry.put("t", "i"); entry.put("v", v) }
                        is Long -> { entry.put("t", "l"); entry.put("v", v) }
                        is Float -> { entry.put("t", "f"); entry.put("v", v.toDouble()) }
                        is String -> { entry.put("t", "s"); entry.put("v", v) }
                        is Set<*> -> {
                            val arr = JSONArray()
                            v.filterIsInstance<String>().forEach { arr.put(it) }
                            entry.put("t", "ss")
                            entry.put("v", arr)
                        }
                        else -> continue
                    }
                    storeObj.put(k, entry)
                    totalKeys++
                }
                if (storeObj.length() > 0) prefsBundle.put(prefName, storeObj)
            }
            root.put("stores", prefsBundle)

            app.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(root.toString(2).toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return@withContext false to 0

            true to totalKeys
        }.getOrDefault(false to 0)
    }

    suspend fun importBackupFromUri(context: Context, uri: Uri): Pair<Boolean, Int> = withContext(Dispatchers.IO) {
        runCatching {
            val app = context.applicationContext
            val raw = app.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: return@withContext false to 0
            val root = JSONObject(raw)
            if (root.optString("format") != "sonify_full_backup_v1") {
                return@withContext false to 0
            }
            val stores = root.optJSONObject("stores") ?: return@withContext false to 0
            var restoredKeys = 0
            val storeNames = stores.keys()
            while (storeNames.hasNext()) {
                val prefName = storeNames.next()
                if (prefName !in BACKED_UP_PREF_FILES) continue
                val storeObj = stores.optJSONObject(prefName) ?: continue
                val ed = app.getSharedPreferences(prefName, Context.MODE_PRIVATE).edit()
                val keys = storeObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val entry = storeObj.optJSONObject(k) ?: continue
                    when (entry.optString("t")) {
                        "b" -> ed.putBoolean(k, entry.optBoolean("v"))
                        "i" -> ed.putInt(k, entry.optInt("v"))
                        "l" -> ed.putLong(k, entry.optLong("v"))
                        "f" -> ed.putFloat(k, entry.optDouble("v", 0.0).toFloat())
                        "s" -> ed.putString(k, entry.optString("v"))
                        "ss" -> {
                            val arr = entry.optJSONArray("v")
                            val set = LinkedHashSet<String>()
                            if (arr != null) {
                                for (i in 0 until arr.length()) {
                                    arr.optString(i).takeIf { it.isNotBlank() }?.let { set.add(it) }
                                }
                            }
                            ed.putStringSet(k, set)
                        }
                    }
                    restoredKeys++
                }
                ed.commit()
            }
            true to restoredKeys
        }.getOrDefault(false to 0)
    }

    fun suggestedBackupFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return "Sonify_FullBackup_$stamp.json"
    }
}

@Composable
fun FullBackupRestoreSettingsCard(
    state: UiState,
    vm: AppViewModel,
    onReloadAllStores: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val scope = rememberCoroutineScope()
    var isWorking by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            isWorking = true
            scope.launch {
                val (ok, count) = FullBackupManager.exportBackupToUri(context, uri)
                isWorking = false
                val msg = if (ok) {
                    str.t("הגיבוי המלא נשמר בהצלחה ($count רשומות והגדרות)!", "Full backup exported ($count entries saved)!")
                } else {
                    str.t("שמירת הגיבוי נכשלה", "Backup export failed")
                }
                statusBanner = msg
                vm.notifyStatus(msg)
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            isWorking = true
            scope.launch {
                val (ok, count) = FullBackupManager.importBackupFromUri(context, uri)
                isWorking = false
                if (ok) {
                    onReloadAllStores()
                    val msg = str.t("שוחזרו $count רשומות, פלייליסטים והגדרות בהצלחה!", "Restored $count entries, playlists & settings!")
                    statusBanner = msg
                    vm.notifyStatus(msg)
                } else {
                    val msg = str.t("קובץ הגיבוי אינו תקין (נדרש קובץ OmniBeat JSON)", "Invalid backup file (OmniBeat JSON required)")
                    statusBanner = msg
                    vm.notifyStatus(msg)
                }
            }
        }
    }

    val lg = LocalLiquidGlass.current

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(40.dp).clip(CircleShape).omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.20f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Backup, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        str.t("גיבוי ושחזור מלא בקובץ אחד (JSON)", "Full 1-Click Backup & Restore"),
                        color = SpotifyWhite,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp
                    )
                    Text(
                        str.t("פלייליסטים, אהובים, דירוגים, הערות, סימניות, קטגוריות והגדרות אוזניות", "Playlists, liked, ratings, notes, bookmarks, categories & audio profiles"),
                        color = SpotifySubtle,
                        fontSize = 11.sp
                    )
                }
            }

            statusBanner?.let { banner ->
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 14.dp, tintColor = lgAccent(), tintStrength = 0.24f, activeGlow = true)
                            else Modifier.clip(RoundedCornerShape(10.dp)).omniBeatGlassSafeBackground(Color(0xFF1A3A2E))
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(banner, color = SpotifyGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { exportLauncher.launch(FullBackupManager.suggestedBackupFileName()) },
                    enabled = !isWorking,
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    Icon(Icons.Rounded.CloudUpload, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("ייצא גיבוי מלא", "Export Backup"), fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                }
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    enabled = !isWorking,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.7f)),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    Icon(Icons.Rounded.Restore, null, tint = SpotifyGreen, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("שחזר מקובץ", "Restore File"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }
        }
    }
}

// =====================================================================
// 2. AUTOMATIC SESSION RESTORE (Exact Track, Queue, Position, Shuffle/Repeat)
// =====================================================================
data class SavedPlaybackSession(
    val queue: List<Track>,
    val currentIndex: Int,
    val positionMs: Long,
    val shuffleEnabled: Boolean,
    val repeatMode: RepeatMode,
    val savedAtMs: Long
)

object SessionRestoreStore {
    private const val PREF_NAME = "sonify_playback_session_v1"

    fun saveSession(
        context: Context,
        queue: List<Track>,
        currentIndex: Int,
        positionMs: Long,
        shuffleEnabled: Boolean,
        repeatMode: RepeatMode
    ) {
        if (queue.isEmpty() || currentIndex !in queue.indices) return
        val trimmedQueue = if (queue.size <= 80) queue else {
            val start = (currentIndex - 20).coerceAtLeast(0)
            val end = (start + 80).coerceAtMost(queue.size)
            queue.subList(start, end)
        }
        val adjustedIdx = if (queue.size <= 80) currentIndex else (currentIndex - (currentIndex - 20).coerceAtLeast(0)).coerceIn(0, trimmedQueue.lastIndex)

        runCatching {
            val encoded = AppStatePersistence.encodeTracks(trimmedQueue)
            context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
                .putString("queue_json", encoded)
                .putInt("current_index", adjustedIdx)
                .putLong("position_ms", positionMs.coerceAtLeast(0L))
                .putBoolean("shuffle", shuffleEnabled)
                .putString("repeat_mode", repeatMode.name)
                .putLong("saved_at", System.currentTimeMillis())
                .apply()
        }
    }

    fun loadSession(context: Context): SavedPlaybackSession? {
        val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = p.getString("queue_json", null) ?: return null
        return runCatching {
            val queue = AppStatePersistence.decodeTracks(raw)
            if (queue.isEmpty()) return null
            val idx = p.getInt("current_index", 0).coerceIn(0, queue.lastIndex)
            val pos = p.getLong("position_ms", 0L).coerceAtLeast(0L)
            val shuf = p.getBoolean("shuffle", false)
            val rep = runCatching { RepeatMode.valueOf(p.getString("repeat_mode", RepeatMode.OFF.name)!!) }.getOrDefault(RepeatMode.OFF)
            val savedAt = p.getLong("saved_at", 0L)
            SavedPlaybackSession(queue, idx, pos, shuf, rep, savedAt)
        }.getOrNull()
    }

    fun clearSession(context: Context) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().clear().apply()
    }
}

// =====================================================================
// 3. SMART AUTO-PLAYLISTS (ON REPEAT & REPEAT REWIND — 0 API CALLS!)
// =====================================================================
object SmartAutoPlaylistsEngine {
    fun buildOnRepeatPlaylist(state: UiState, isEn: Boolean): Playlist? {
        val pool = (state.recentTracks + state.likedTracks + state.playlists.flatMap { it.tracks })
            .filter { !it.isPodcastOrAudiobook }
            .distinctBy { it.id }
        if (pool.size < 3) return null

        val counts = state.stats.trackPlayCounts
        val recentRank = state.recentTracks.mapIndexed { idx, t -> t.id to (30 - idx).coerceAtLeast(1) }.toMap()
        val ranked = pool.sortedByDescending { t ->
            (counts[t.id] ?: 0) * 10 + (recentRank[t.id] ?: 0)
        }.take(25)

        if (ranked.isEmpty()) return null
        return Playlist(
            id = "smart_on_repeat",
            name = if (isEn) "On Repeat" else "חוזר על עצמו (On Repeat)",
            creator = "OmniBeat Auto",
            description = if (isEn) "Songs you can't stop playing lately" else "השירים שאתה חורש עליהם לאחרונה",
            coverUrl = ranked.first().artworkUrl,
            customCoverBgHex = 0xFF1DB954,
            tracks = ranked,
            isRemote = true,
            aiStyleTag = "REPEAT"
        )
    }

    fun buildRepeatRewindPlaylist(context: Context, state: UiState, isEn: Boolean): Playlist? {
        val recentTopIds = state.recentTracks.take(18).map { it.id }.toSet()
        val topRatedIds = SongNotesAndRatingStore.topRatedTrackIds(context, minStars = 4)
        val pool = (state.likedTracks + state.playlists.flatMap { it.tracks })
            .filter { !it.isPodcastOrAudiobook }
            .distinctBy { it.id }

        val nostalgia = pool.filter { t ->
            t.id !in recentTopIds && (t.id in topRatedIds || state.likedTracks.any { it.id == t.id })
        }.sortedByDescending { t ->
            val starBoost = if (t.id in topRatedIds) 25 else 0
            val plays = (state.stats.trackPlayCounts[t.id] ?: 0).coerceAtMost(15)
            starBoost + plays
        }.take(25)

        val finalList = if (nostalgia.size >= 3) nostalgia else pool.reversed().take(20)
        if (finalList.size < 3) return null

        return Playlist(
            id = "smart_repeat_rewind",
            name = if (isEn) "Repeat Rewind" else "נוסטלגיה (Repeat Rewind)",
            creator = "OmniBeat Auto",
            description = if (isEn) "Favorites & top-rated tracks you haven't played in a while" else "אהובים ושירי 4–5 כוכבים שלא שמעת זמן מה",
            coverUrl = finalList.first().artworkUrl,
            customCoverBgHex = 0xFF5E35B1,
            tracks = finalList,
            isRemote = true,
            aiStyleTag = "REWIND"
        )
    }
}

// =====================================================================
// 4. ENERGY FLOW QUEUE & PLAYLIST ORGANIZER (Warmup -> Peak -> Cooldown)
// =====================================================================
object EnergyFlowOrganizer {
    private val highEnergyWords = listOf(
        "remix", "workout", "gym", "phonk", "trap", "rock", "metal", "party", "club", "dance",
        "fire", "power", "enemy", "legends", "stronger", "believer", "thunder", "royalty", "run",
        "קצבי", "מסיבה", "אימון", "אש", "לייב"
    )
    private val calmWords = listOf(
        "acoustic", "piano", "lofi", "chill", "ballad", "slow", "night", "sleep", "calm",
        "unplugged", "soft", "rain", "sunset", "שקט", "בלדה", "אקוסטי", "לילה", "רגוע"
    )

    fun estimateEnergyScore(track: Track): Int {
        val text = "${track.title} ${track.artist} ${track.album}".lowercase()
        var score = 50
        if (highEnergyWords.any { text.contains(it) }) score += 28
        if (calmWords.any { text.contains(it) }) score -= 28
        val durSec = track.durationMs / 1000L
        when {
            durSec in 135L..215L -> score += 8 // punchy upbeat tracks
            durSec > 270L -> score -= 10       // longer ballads / chill tracks
        }
        return score.coerceIn(5, 100)
    }

    /**
     * Arranges tracks into a smooth DJ/Workout Energy Flow curve:
     * 20% Warmup (medium energy) -> 60% Peak (highest energy) -> 20% Cooldown (calmest tracks).
     */
    fun arrangeEnergyFlow(tracks: List<Track>, keepFirstTrackFixed: Boolean = false): List<Track> {
        if (tracks.size <= 3) return tracks
        val fixedFirst = if (keepFirstTrackFixed) tracks.first() else null
        val rest = if (keepFirstTrackFixed) tracks.drop(1) else tracks

        val sortedHighToLow = rest.sortedByDescending { estimateEnergyScore(it) }
        val peakCount = (sortedHighToLow.size * 0.55f).toInt().coerceAtLeast(1)
        val peak = sortedHighToLow.take(peakCount)
        val remaining = sortedHighToLow.drop(peakCount)

        val cooldownCount = (remaining.size / 2).coerceAtLeast(1)
        val cooldown = remaining.takeLast(cooldownCount)
        val warmup = remaining.dropLast(cooldownCount).reversed() // gradually rises toward peak

        val result = buildList {
            if (fixedFirst != null) add(fixedFirst)
            addAll(warmup)
            addAll(peak)
            addAll(cooldown)
        }
        return result
    }
}

// =====================================================================
// 5. WI-FI BACKGROUND NEW-RELEASES CHECKER (Native Android Notification, 0 extra deps)
// =====================================================================
object NewReleasesAutoChecker {
    private const val PREF_NAME = "sonify_new_releases_checker_v1"
    private const val CHANNEL_ID = "sonify_new_releases_channel"
    private const val MIN_INTERVAL_MS = 18L * 3600_000L // Check at most once per 18 hours

    suspend fun checkIfDueOnWifi(
        context: Context,
        followedArtists: Set<String>,
        settings: AppSettings,
        repo: StreamRepository,
        forceNow: Boolean = false
    ): Track? = withContext(Dispatchers.IO) {
        if (!settings.notifyNewReleases || settings.offlineMode || followedArtists.isEmpty()) return@withContext null
        if (!repo.isOnWifi() && !forceNow) return@withContext null

        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastCheck = prefs.getLong("last_check_ms", 0L)
        if (!forceNow && (now - lastCheck) < MIN_INTERVAL_MS) return@withContext null

        prefs.edit().putLong("last_check_ms", now).apply()

        val seenIds = prefs.getStringSet("seen_release_ids", emptySet())?.toMutableSet() ?: mutableSetOf()
        val artistsToScan = followedArtists.shuffled().take(3)

        for (artist in artistsToScan) {
            val found = runCatching {
                repo.searchTracks("$artist new song 2026", settings, maxResults = 4)
            }.getOrDefault(emptyList())
            val fresh = found.firstOrNull { t ->
                !t.isPodcastOrAudiobook &&
                    t.id !in seenIds &&
                    t.artist.contains(artist.substringBefore(" "), ignoreCase = true)
            }
            if (fresh != null) {
                seenIds.add(fresh.id)
                prefs.edit().putStringSet("seen_release_ids", seenIds.take(120).toSet()).apply()
                postNewReleaseNotification(context, fresh, settings.language == AppLanguage.ENGLISH)
                return@withContext fresh
            }
        }
        null
    }

    private fun postNewReleaseNotification(context: Context, track: Track, isEn: Boolean) {
        runCatching {
            val app = context.applicationContext
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    if (isEn) "New Releases" else "שחרורים חדשים",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
                nm.createNotificationChannel(ch)
            }

            val openIntent = app.packageManager.getLaunchIntentForPackage(app.packageName)?.apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = openIntent?.let {
                PendingIntent.getActivity(
                    app,
                    track.id.hashCode(),
                    it,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }

            val notif = NotificationCompat.Builder(app, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(if (isEn) "New from ${track.artist}" else "שחרור חדש מ-${track.artist}")
                .setContentText(track.title)
                .setAutoCancel(true)
                .apply { if (pi != null) setContentIntent(pi) }
                .build()

            nm.notify(4901, notif)
        }
    }
}
