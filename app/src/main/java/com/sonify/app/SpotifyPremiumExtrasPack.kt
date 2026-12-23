@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Calendar

// =====================================================================
// 1. PERSISTENT SPOTIFY PREMIUM PLUS PREFERENCES & TELEMETRY STORE
// =====================================================================

data class SpotifyPremiumExtrasPrefs(
    // Private Session Auto-Expiration (Spotify standard 6 hours)
    val privateSessionAutoDisable6h: Boolean = true,
    val privateSessionStartedAtMs: Long = 0L,

    // Podcast & Audiobook Pro Controls
    val autoSwitchPodcastSpeed: Boolean = true,
    val podcastCustomSpeed: Float = 1.25f,
    val podcastSkipBackSec: Int = 15,
    val podcastSkipForwardSec: Int = 30,
    val autoClearFinishedPodcastProgress: Boolean = true,

    // Wind-Down Late-Night Listening Mode
    val windDownNightModeEnabled: Boolean = false,
    val windDownStartHour: Int = 23,
    val windDownEndHour: Int = 6,

    // Spotify Premium Library & Playlist Tools
    val likedSongsMoodFiltersEnabled: Boolean = true,
    val playlistRecommendedSongsEnabled: Boolean = true,
    val duplicateTrackGuardEnabled: Boolean = true,

    // Audiobook Monthly Hours Tracker (Spotify Premium 15h meter, customizable or unlimited!)
    val audiobookMonthlyLimitHours: Int = 15, // 0 = Unlimited
    val audiobookMonthKey: String = "",
    val audiobookListenedMsThisMonth: Long = 0L,

    // Sound Capsule Listening Clock (Morning 05-11, Afternoon 12-16, Evening 17-21, Night 22-04)
    val clockMorningMs: Long = 0L,
    val clockAfternoonMs: Long = 0L,
    val clockEveningMs: Long = 0L,
    val clockNightMs: Long = 0L
)

object SpotifyPremiumExtrasStore {
    private const val PREF_NAME = "sonify_spotify_premium_extras_v1"
    private const val PRIVATE_SESSION_MAX_MS = 6L * 60L * 60L * 1000L

    private val _prefs = MutableStateFlow(SpotifyPremiumExtrasPrefs())
    val prefs: StateFlow<SpotifyPremiumExtrasPrefs> = _prefs.asStateFlow()

    @Volatile private var loaded = false

    private fun currentMonthKey(): String {
        val c = Calendar.getInstance()
        return "%04d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
    }

    fun ensureLoaded(context: Context): SpotifyPremiumExtrasPrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val curMonth = currentMonthKey()
            val savedMonth = p.getString("ab_month_key", curMonth) ?: curMonth
            val savedAbMs = if (savedMonth == curMonth) p.getLong("ab_listened_ms", 0L) else 0L

            val snap = SpotifyPremiumExtrasPrefs(
                privateSessionAutoDisable6h = p.getBoolean("priv_auto_6h", true),
                privateSessionStartedAtMs = p.getLong("priv_started_ms", 0L),
                autoSwitchPodcastSpeed = p.getBoolean("pod_auto_speed", true),
                podcastCustomSpeed = p.getFloat("pod_speed", 1.25f).coerceIn(0.75f, 2.5f),
                podcastSkipBackSec = p.getInt("pod_skip_back", 15).coerceIn(5, 60),
                podcastSkipForwardSec = p.getInt("pod_skip_fwd", 30).coerceIn(10, 60),
                autoClearFinishedPodcastProgress = p.getBoolean("pod_auto_clear", true),
                windDownNightModeEnabled = p.getBoolean("wind_down_on", false),
                windDownStartHour = p.getInt("wind_down_start", 23).coerceIn(18, 23),
                windDownEndHour = p.getInt("wind_down_end", 6).coerceIn(4, 9),
                likedSongsMoodFiltersEnabled = p.getBoolean("liked_mood_filters", true),
                playlistRecommendedSongsEnabled = p.getBoolean("pl_recommended_songs", true),
                duplicateTrackGuardEnabled = p.getBoolean("dup_guard", true),
                audiobookMonthlyLimitHours = p.getInt("ab_limit_hrs", 15).coerceIn(0, 100),
                audiobookMonthKey = curMonth,
                audiobookListenedMsThisMonth = savedAbMs,
                clockMorningMs = p.getLong("clk_morning", 0L),
                clockAfternoonMs = p.getLong("clk_afternoon", 0L),
                clockEveningMs = p.getLong("clk_evening", 0L),
                clockNightMs = p.getLong("clk_night", 0L)
            )
            _prefs.value = snap
            loaded = true
            return snap
        }
    }

    fun update(context: Context, transform: (SpotifyPremiumExtrasPrefs) -> SpotifyPremiumExtrasPrefs): SpotifyPremiumExtrasPrefs {
        val next = transform(ensureLoaded(context))
        _prefs.value = next
        loaded = true
        persist(context, next)
        return next
    }

    private fun persist(context: Context, p: SpotifyPremiumExtrasPrefs) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("priv_auto_6h", p.privateSessionAutoDisable6h)
            .putLong("priv_started_ms", p.privateSessionStartedAtMs)
            .putBoolean("pod_auto_speed", p.autoSwitchPodcastSpeed)
            .putFloat("pod_speed", p.podcastCustomSpeed)
            .putInt("pod_skip_back", p.podcastSkipBackSec)
            .putInt("pod_skip_fwd", p.podcastSkipForwardSec)
            .putBoolean("pod_auto_clear", p.autoClearFinishedPodcastProgress)
            .putBoolean("wind_down_on", p.windDownNightModeEnabled)
            .putInt("wind_down_start", p.windDownStartHour)
            .putInt("wind_down_end", p.windDownEndHour)
            .putBoolean("liked_mood_filters", p.likedSongsMoodFiltersEnabled)
            .putBoolean("pl_recommended_songs", p.playlistRecommendedSongsEnabled)
            .putBoolean("dup_guard", p.duplicateTrackGuardEnabled)
            .putInt("ab_limit_hrs", p.audiobookMonthlyLimitHours)
            .putString("ab_month_key", p.audiobookMonthKey.ifBlank { currentMonthKey() })
            .putLong("ab_listened_ms", p.audiobookListenedMsThisMonth)
            .putLong("clk_morning", p.clockMorningMs)
            .putLong("clk_afternoon", p.clockAfternoonMs)
            .putLong("clk_evening", p.clockEveningMs)
            .putLong("clk_night", p.clockNightMs)
            .apply()
    }

    fun markPrivateSessionChanged(context: Context, enabled: Boolean) {
        update(context) {
            it.copy(privateSessionStartedAtMs = if (enabled) System.currentTimeMillis() else 0L)
        }
    }

    fun isPrivateSessionExpired(context: Context, privateSessionCurrentlyOn: Boolean): Boolean {
        if (!privateSessionCurrentlyOn) return false
        val cfg = ensureLoaded(context)
        if (!cfg.privateSessionAutoDisable6h) return false
        if (cfg.privateSessionStartedAtMs <= 0L) return false
        return (System.currentTimeMillis() - cfg.privateSessionStartedAtMs) >= PRIVATE_SESSION_MAX_MS
    }

    fun isWindDownNightActiveNow(context: Context): Boolean {
        val cfg = ensureLoaded(context)
        if (!cfg.windDownNightModeEnabled) return false
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return if (cfg.windDownStartHour > cfg.windDownEndHour) {
            h >= cfg.windDownStartHour || h < cfg.windDownEndHour
        } else {
            h in cfg.windDownStartHour until cfg.windDownEndHour
        }
    }

    fun recordListeningTick(context: Context, deltaMs: Long, isAudiobook: Boolean) {
        if (deltaMs <= 0L) return
        val cur = ensureLoaded(context)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val monthNow = currentMonthKey()
        val baseAbMs = if (cur.audiobookMonthKey == monthNow) cur.audiobookListenedMsThisMonth else 0L
        val next = cur.copy(
            audiobookMonthKey = monthNow,
            audiobookListenedMsThisMonth = if (isAudiobook) baseAbMs + deltaMs else baseAbMs,
            clockMorningMs = cur.clockMorningMs + if (hour in 5..11) deltaMs else 0L,
            clockAfternoonMs = cur.clockAfternoonMs + if (hour in 12..16) deltaMs else 0L,
            clockEveningMs = cur.clockEveningMs + if (hour in 17..21) deltaMs else 0L,
            clockNightMs = cur.clockNightMs + if (hour >= 22 || hour <= 4) deltaMs else 0L
        )
        _prefs.value = next
        persist(context, next)
    }

    fun reloadFromDisk(context: Context) {
        synchronized(this) { loaded = false }
        ensureLoaded(context)
    }

    fun resetToDefaults(context: Context) {
        val cur = ensureLoaded(context)
        // Preserve the user's Listening Clock & Audiobook stats while resetting all settings toggles!
        val fresh = SpotifyPremiumExtrasPrefs(
            audiobookMonthKey = cur.audiobookMonthKey,
            audiobookListenedMsThisMonth = cur.audiobookListenedMsThisMonth,
            clockMorningMs = cur.clockMorningMs,
            clockAfternoonMs = cur.clockAfternoonMs,
            clockEveningMs = cur.clockEveningMs,
            clockNightMs = cur.clockNightMs
        )
        _prefs.value = fresh
        loaded = true
        persist(context, fresh)
    }
}

// =====================================================================
// 2. LIKED SONGS MOOD & GENRE FILTER ENGINE (Spotify Premium Style)
// =====================================================================

enum class LikedMoodFilter(val labelHe: String, val labelEn: String) {
    ALL("הכל", "All"),
    ISRAELI("ישראלי", "Israeli"),
    CHILL("צ'יל ורגוע", "Chill"),
    ENERGY("אנרגיה ואימון", "Upbeat / Workout"),
    EMOTIONAL("רגש ובלדות", "Emotional"),
    POP("פופ", "Pop"),
    ROCK("רוק", "Rock"),
    HIPHOP("היפ-הופ / ראפ", "Hip-Hop"),
    LATE_NIGHT("לילה", "Late Night"),
    OFFLINE("זמין באופליין", "Offline Ready");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

object LikedSongsMoodClassifier {

    fun matches(track: Track, filter: LikedMoodFilter, offlineIds: Set<String>): Boolean {
        if (filter == LikedMoodFilter.ALL) return true
        val txt = "${track.title} ${track.artist} ${track.album}".lowercase()
        val isHeb = track.title.any { it in '\u0590'..'\u05FF' } || track.artist.any { it in '\u0590'..'\u05FF' }
        return when (filter) {
            LikedMoodFilter.ALL -> true
            LikedMoodFilter.ISRAELI -> isHeb || txt.contains("israeli") || txt.contains("hebrew")
            LikedMoodFilter.CHILL -> txt.contains("chill") || txt.contains("lofi") || txt.contains("acoustic") ||
                txt.contains("calm") || txt.contains("ambient") || txt.contains("soft") ||
                txt.contains("שקט") || txt.contains("רגוע") || txt.contains("אקוסטי") || txt.contains("צ'יל")
            LikedMoodFilter.ENERGY -> txt.contains("workout") || txt.contains("gym") || txt.contains("phonk") ||
                txt.contains("party") || txt.contains("remix") || txt.contains("dance") || txt.contains("club") ||
                txt.contains("power") || txt.contains("enemy") || txt.contains("legends") || txt.contains("מסיבה") || txt.contains("קצבי")
            LikedMoodFilter.EMOTIONAL -> txt.contains("sad") || txt.contains("goodbye") || txt.contains("heart") ||
                txt.contains("cry") || txt.contains("broken") || txt.contains("lonely") || txt.contains("love") ||
                txt.contains("ballad") || txt.contains("דמעות") || txt.contains("אהבה") || txt.contains("לב") || txt.contains("געגוע")
            LikedMoodFilter.POP -> txt.contains("pop") || txt.contains("dua lipa") || txt.contains("weeknd") ||
                txt.contains("taylor") || txt.contains("ariana") || txt.contains("bruno mars") || txt.contains("coldplay") ||
                txt.contains("maroon 5") || txt.contains("billie eilish") || txt.contains("נועה קירל") || txt.contains("סטטיק")
            LikedMoodFilter.ROCK -> txt.contains("rock") || txt.contains("metal") || txt.contains("punk") ||
                txt.contains("linkin park") || txt.contains("queen") || txt.contains("nirvana") || txt.contains("arctic") ||
                txt.contains("רוק") || txt.contains("משינה") || txt.contains("היהודים") || txt.contains("ברי סחרוף") || txt.contains("אביב גפן")
            LikedMoodFilter.HIPHOP -> txt.contains("rap") || txt.contains("hip hop") || txt.contains("hip-hop") ||
                txt.contains("trap") || txt.contains("drake") || txt.contains("kendrick") || txt.contains("eminem") ||
                txt.contains("travis") || txt.contains("טונה") || txt.contains("רביד") || txt.contains("פלד") || txt.contains("ראפ")
            LikedMoodFilter.LATE_NIGHT -> txt.contains("night") || txt.contains("midnight") || txt.contains("moon") ||
                txt.contains("dark") || txt.contains("dream") || txt.contains("slow") || txt.contains("after hours") ||
                txt.contains("לילה") || txt.contains("חלום") || txt.contains("חצות")
            LikedMoodFilter.OFFLINE -> track.id in offlineIds || track.source == StreamSource.LOCAL
        }
    }

    fun availableFilters(tracks: List<Track>, offlineIds: Set<String>): List<Pair<LikedMoodFilter, Int>> {
        if (tracks.isEmpty()) return emptyList()
        return LikedMoodFilter.entries.mapNotNull { f ->
            if (f == LikedMoodFilter.ALL) f to tracks.size
            else {
                val cnt = tracks.count { matches(it, f, offlineIds) }
                if (cnt > 0) f to cnt else null
            }
        }
    }
}

@Composable
fun LikedSongsMoodFilterBar(
    tracks: List<Track>,
    offlineIds: Set<String>,
    selectedFilter: LikedMoodFilter,
    isEn: Boolean,
    onSelectFilter: (LikedMoodFilter) -> Unit,
    onSaveMoodAsPlaylist: (LikedMoodFilter, List<Track>) -> Unit
) {
    val available = remember(tracks, offlineIds) {
        LikedSongsMoodClassifier.availableFilters(tracks, offlineIds)
    }
    if (available.size <= 1) return

    Column(modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(available, key = { it.first.name }) { (filter, count) ->
                val sel = selectedFilter == filter
                FilterChip(
                    selected = sel,
                    onClick = { onSelectFilter(if (sel && filter != LikedMoodFilter.ALL) LikedMoodFilter.ALL else filter) },
                    label = {
                        Text(
                            text = if (filter == LikedMoodFilter.ALL) filter.label(isEn) else "${filter.label(isEn)} ($count)",
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.Medium
                        )
                    }
                )
            }
        }
        if (selectedFilter != LikedMoodFilter.ALL) {
            val matching = remember(tracks, selectedFilter, offlineIds) {
                tracks.filter { LikedSongsMoodClassifier.matches(it, selectedFilter, offlineIds) }
            }
            if (matching.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isEn) "${matching.size} songs in ${selectedFilter.labelEn}"
                        else "${matching.size} שירים בסגנון ${selectedFilter.labelHe}",
                        color = SpotifyGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(
                        onClick = { onSaveMoodAsPlaylist(selectedFilter, matching) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                    ) {
                        Icon(Icons.Rounded.PlaylistAdd, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (isEn) "Save as Playlist" else "שמור כפלייליסט",
                            color = SpotifyWhite,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

// =====================================================================
// 3. IN-PLAYLIST SORT ENGINE (Spotify Premium Sort Pill)
// =====================================================================

enum class PlaylistSortOption(val labelHe: String, val labelEn: String) {
    CUSTOM("סדר מקורי", "Custom Order"),
    TITLE_ASC("שם שיר (א-ת)", "Title (A-Z)"),
    ARTIST_ASC("אמן (א-ת)", "Artist (A-Z)"),
    SHORTEST("הכי קצר", "Shortest First"),
    LONGEST("הכי ארוך", "Longest First"),
    OFFLINE_FIRST("אופליין תחילה", "Offline First");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

fun applyInPlaylistSort(
    tracks: List<Track>,
    sort: PlaylistSortOption,
    offlineIds: Set<String>
): List<Track> = when (sort) {
    PlaylistSortOption.CUSTOM -> tracks
    PlaylistSortOption.TITLE_ASC -> tracks.sortedBy { it.title.lowercase() }
    PlaylistSortOption.ARTIST_ASC -> tracks.sortedBy { it.artist.lowercase() }
    PlaylistSortOption.SHORTEST -> tracks.sortedBy { if (it.durationMs > 0L) it.durationMs else Long.MAX_VALUE }
    PlaylistSortOption.LONGEST -> tracks.sortedByDescending { it.durationMs }
    PlaylistSortOption.OFFLINE_FIRST -> {
        val (off, rest) = tracks.partition { it.id in offlineIds || it.source == StreamSource.LOCAL }
        off + rest
    }
}

// =====================================================================
// 4. SPOTIFY-STYLE "RECOMMENDED SONGS" SECTION AT BOTTOM OF PLAYLIST
// =====================================================================

@Composable
fun PlaylistRecommendedSongsSection(
    playlist: Playlist,
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val isEn = str.isEn
    var recs by remember(playlist.id) { mutableStateOf<List<Track>>(emptyList()) }
    var isLoading by remember(playlist.id) { mutableStateOf(false) }
    var refreshNonce by remember(playlist.id) { mutableIntStateOf(0) }
    val existingIds = remember(playlist.tracks) { playlist.tracks.map { it.id }.toSet() }

    LaunchedEffect(playlist.id, refreshNonce) {
        if (state.settings.offlineMode) return@LaunchedEffect
        isLoading = true
        val seedArtists = playlist.tracks
            .map { it.artist.trim() }
            .filter { it.length >= 2 && !it.equals("YouTube", true) }
            .distinct()
            .shuffled()
            .take(2)
        val q = when {
            seedArtists.isNotEmpty() -> "${seedArtists.joinToString(" ")} similar songs"
            playlist.name.isNotBlank() -> "${playlist.name} songs"
            else -> if (isEn) "top hits" else "להיטים מומלצים"
        }
        val fetched = runCatching { vm.repo.searchTracks(q, state.settings, maxResults = 16) }.getOrDefault(emptyList())
        val existingNow = playlist.tracks.map { it.id }.toSet()
        recs = fetched
            .filterNot { it.isPodcastOrAudiobook || it.id in existingNow || it.id in state.hiddenTrackIds }
            .distinctBy { it.id }
            .shuffled()
            .take(5)
        isLoading = false
    }

    val visibleRecs = remember(recs, existingIds) {
        recs.filterNot { it.id in existingIds }
    }

    val lg = LocalLiquidGlass.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .then(
                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp)
                else Modifier.clip(RoundedCornerShape(16.dp)).background(SpotifyDarkSurface)
            )
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = str.t("שירים מומלצים לפלייליסט זה", "Recommended Songs"),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.5.sp
                )
                Text(
                    text = str.t("מבוסס על האמנים והאווירה בפלייליסט שלך", "Based on what's in this playlist"),
                    color = SpotifySubtle,
                    fontSize = 11.5.sp
                )
            }
            OutlinedButton(
                onClick = { if (!isLoading) refreshNonce++ },
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, SpotifyCard),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Icon(Icons.Rounded.Refresh, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(str.t("רענן", "Refresh"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(10.dp))

        if (isLoading && visibleRecs.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
            }
        } else if (visibleRecs.isEmpty()) {
            Text(
                text = str.t("לחץ על רענן כדי למצוא עוד שירים מתאימים", "Tap Refresh to find more matching songs"),
                color = SpotifySubtle,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            visibleRecs.forEach { rec ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { vm.playTrack(rec, visibleRecs) }
                        .padding(vertical = 7.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkImage(rec.artworkUrl, rec.title, Modifier.size(44.dp), trackId = rec.id, targetSizePx = 120)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(rec.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(rec.artist, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { vm.addSingleTrackToPlaylistWithGuard(playlist.id, rec) },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.75f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text(str.t("הוסף", "Add"), color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
    }
}

// =====================================================================
// 5. SPOTIFY PREMIUM SONG CREDITS BOTTOM SHEET
// =====================================================================

@Composable
fun SongCreditsBottomSheet(
    track: Track,
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    val isOffline = track.id in state.offlineTrackIds
    val playCount = state.stats.trackPlayCounts[track.id] ?: 0
    val isCurrent = state.currentTrack?.id == track.id
    val codecInfo = if (isCurrent) state.resolvedStreams?.codecLabel.orEmpty() else ""

    val parsedArtists = remember(track.artist, track.title) {
        val raw = buildList {
            addAll(track.artist.split(Regex("\\s*(?:,|&|feat\\.?|ft\\.?|×|x)\\s*", RegexOption.IGNORE_CASE)))
            val featInTitle = Regex("\\((?:feat\\.?|ft\\.?)\\s+([^)]+)\\)", RegexOption.IGNORE_CASE).find(track.title)?.groupValues?.getOrNull(1)
            if (!featInTitle.isNullOrBlank()) {
                addAll(featInTitle.split(Regex("\\s*(?:,|&)\\s*")))
            }
        }
        raw.map { it.trim() }.filter { it.length >= 2 }.distinct()
    }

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
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = str.t("קרדיטים ופרטי השיר", "Song Credits"),
                color = SpotifyWhite,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 20.sp
            )
            Spacer(Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtworkImage(track.artworkUrl, track.title, Modifier.size(56.dp), trackId = track.id, targetSizePx = 160)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(track.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (track.album.isNotBlank()) {
                        Text(track.album, color = SpotifySubtle, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp), color = SpotifyCard)

            Text(str.t("מבצעים ואמנים:", "Performed By:"), color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
            Spacer(Modifier.height(6.dp))
            if (parsedArtists.isEmpty()) {
                Text(track.artist, color = SpotifyWhite, fontSize = 14.sp)
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(parsedArtists) { art ->
                        AssistChip(
                            onClick = {
                                onDismiss()
                                vm.openArtistPage(art, track.artworkUrl)
                            },
                            label = { Text(art, color = SpotifyWhite, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp) },
                            leadingIcon = { Icon(Icons.Rounded.Person, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp)) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            CreditMetaRow(str.t("אלבום / סינגל", "Album / Release"), track.album.ifBlank { str.t("סינגל", "Single") })
            CreditMetaRow(
                str.t("אורך השיר", "Duration"),
                if (track.durationMs > 0L) formatCreditDuration(track.durationMs) else str.t("אוטומטי", "Auto")
            )
            CreditMetaRow(
                str.t("מקור שמע", "Audio Source"),
                when (track.source) {
                    StreamSource.LOCAL -> str.t("קובץ מקומי במכשיר", "Local Device Audio")
                    StreamSource.OPENSUBSONIC -> "OpenSubsonic / Lossless"
                    StreamSource.YOUTUBE -> codecInfo.ifBlank { "YouTube Music / OmniBeat Stream" }
                }
            )
            CreditMetaRow(
                str.t("זמינות אופליין", "Offline Status"),
                when {
                    track.source == StreamSource.LOCAL -> str.t("שמור במכשיר", "Stored on Device")
                    isOffline -> str.t("הורד להאזנה ללא אינטרנט ✓", "Downloaded for Offline ✓")
                    else -> str.t("הזרמה מקוונת", "Online Streaming")
                }
            )
            CreditMetaRow(
                str.t("האזנות שלך לשיר", "Your Plays"),
                if (playCount > 0) "$playCount" else str.t("האזנה ראשונה", "First listen")
            )
            if (track.isExplicit) {
                CreditMetaRow(str.t("דירוג תוכן", "Content Rating"), str.t("Explicit (תוכן בוטה)", "Explicit"))
            }
        }
    }
}

@Composable
private fun CreditMetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = SpotifySubtle, fontSize = 13.sp)
        Spacer(Modifier.width(12.dp))
        Text(value, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun formatCreditDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return "%d:%02d".format(m, s)
}

// =====================================================================
// 6. SOUND CAPSULE & TIME CAPSULE SHEET (Spotify Premium Analytics!)
// =====================================================================

@Composable
fun SoundCapsuleAndTimeCapsuleSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val extras by SpotifyPremiumExtrasStore.prefs.collectAsState()
    LaunchedEffect(Unit) { SpotifyPremiumExtrasStore.ensureLoaded(context) }

    val pool = remember(state.likedTracks, state.recentTracks) {
        (state.likedTracks + state.recentTracks).distinctBy { it.id }.filterNot { it.isPodcastOrAudiobook }
    }
    val moodBreakdown = remember(pool, state.offlineTrackIds) {
        val candidates = listOf(
            LikedMoodFilter.ISRAELI to 0xFF0D73ECL,
            LikedMoodFilter.ENERGY to 0xFFE8115BL,
            LikedMoodFilter.CHILL to 0xFF1DB954L,
            LikedMoodFilter.EMOTIONAL to 0xFF8D67ABL,
            LikedMoodFilter.POP to 0xFF00ACC1L,
            LikedMoodFilter.ROCK to 0xFFFF7043L,
            LikedMoodFilter.HIPHOP to 0xFF7E57C2L
        )
        candidates.map { (m, hex) ->
            Triple(m, pool.count { LikedSongsMoodClassifier.matches(it, m, state.offlineTrackIds) }, hex)
        }.filter { it.second > 0 }.sortedByDescending { it.second }.take(4)
    }

    val topArtists = remember(state.stats.artistPlayCounts, state.likedTracks) {
        if (state.stats.artistPlayCounts.isNotEmpty()) {
            state.stats.artistPlayCounts.entries.sortedByDescending { it.value }.take(5).map { it.key to it.value }
        } else {
            state.likedTracks.groupingBy { it.artist }.eachCount().entries.sortedByDescending { it.value }.take(5).map { it.key to it.value }
        }
    }

    val clockBuckets = listOf(
        Triple(str.t("בוקר", "Morning"), extras.clockMorningMs, Icons.Rounded.WbSunny),
        Triple(str.t("צהריים", "Afternoon"), extras.clockAfternoonMs, Icons.Rounded.LightMode),
        Triple(str.t("ערב", "Evening"), extras.clockEveningMs, Icons.Rounded.WbTwilight),
        Triple(str.t("לילה", "Night"), extras.clockNightMs, Icons.Rounded.NightsStay)
    )
    val totalClockMs = clockBuckets.sumOf { it.second }.coerceAtLeast(1L)

    val abHoursUsed = extras.audiobookListenedMsThisMonth / 3_600_000f
    val abLimit = extras.audiobookMonthlyLimitHours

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
                .padding(horizontal = 18.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Hero Aura Card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(if (lg.isActive) 22.dp else 18.dp))
                    .background(
                        Brush.linearGradient(
                            if (lg.isActive) listOf(lgAccent(), Color(0xFF1E3264), lgSecondary())
                            else listOf(omniBeatGlassSafeColor(Color(0xFF1DB954)), Color(0xFF1E3264), Color(0xFF8D67AB))
                        )
                    )
                    .then(if (lg.isActive) Modifier.liquidGlassTopBevel(22.dp) else Modifier)
                    .padding(18.dp)
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sound Capsule", color = Color.White, fontWeight = FontWeight.Black, fontSize = 18.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    val totalMin = (state.stats.totalListeningMs / 60_000L).coerceAtLeast(0L)
                    val uniqueArtists = pool.map { it.artist }.distinct().size
                    Text(
                        text = str.t(
                            "$totalMin דקות האזנה • $uniqueArtists אמנים שונים • ${state.likedTracks.size} שירים שאהבת",
                            "$totalMin mins listened • $uniqueArtists unique artists • ${state.likedTracks.size} liked tracks"
                        ),
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (moodBreakdown.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "${str.t("ההילה המוזיקלית שלך:", "Your Musical Aura:")} ${moodBreakdown.take(3).joinToString(" • ") { it.first.label(isEn) }}",
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.5.sp
                        )
                    }
                }
            }

            // 1-Tap Spotify Nostalgia Playlists (Time Capsule + Forgotten Gems)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        onDismiss()
                        vm.createTimeCapsulePlaylist()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(if (lg.isActive) 50 else 14),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Rounded.HistoryToggleOff, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("קפסולת זמן", "Time Capsule"), fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        vm.createForgottenGemsPlaylist()
                    },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SpotifyGreen),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Rounded.Diamond, null, tint = SpotifyGreen, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("שירים שנשכחו", "Forgotten Gems"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                }
            }

            // Listening Clock Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                shape = RoundedCornerShape(if (lg.isActive) 18.dp else 16.dp),
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(str.t("שעון ההאזנה שלך", "Your Listening Clock"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        clockBuckets.forEach { (lbl, ms, ic) ->
                            val pct = if (clockBuckets.sumOf { it.second } == 0L) 0 else ((ms * 100L) / totalClockMs).toInt()
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .then(
                                        if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 14.dp, tintStrength = 0.14f)
                                        else Modifier.clip(RoundedCornerShape(12.dp)).background(SpotifyCard)
                                    )
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(ic, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.height(4.dp))
                                Text("$pct%", color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                                Text(lbl, color = SpotifySubtle, fontSize = 10.5.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Top Artists Card
            if (topArtists.isNotEmpty()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                    shape = RoundedCornerShape(if (lg.isActive) 18.dp else 16.dp),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(str.t("האמנים המובילים שלך", "Your Top Artists"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                        topArtists.forEachIndexed { idx, (artist, cnt) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        onDismiss()
                                        vm.openArtistPage(artist, "")
                                    }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("#${idx + 1}", color = SpotifyGreen, fontWeight = FontWeight.Black, fontSize = 13.sp, modifier = Modifier.width(28.dp))
                                Text(artist, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("$cnt", color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // Audiobook Monthly Listening Meter (Spotify Premium 15h Tracker)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                shape = RoundedCornerShape(if (lg.isActive) 18.dp else 16.dp),
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(str.t("מד ספרי אודיו חודשי", "Monthly Audiobook Meter"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                        Text(
                            text = if (abLimit <= 0) {
                                "${String.format("%.1f", abHoursUsed)} ${str.t("שע׳ • ללא הגבלה", "h • Unlimited")}"
                            } else {
                                "${String.format("%.1f", abHoursUsed)} / ${abLimit}h"
                            },
                            color = SpotifyWhite,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    val frac = if (abLimit <= 0) (abHoursUsed / 20f).coerceIn(0f, 1f) else (abHoursUsed / abLimit.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { frac },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                        color = SpotifyGreen,
                        trackColor = SpotifyCard
                    )
                }
            }
        }
    }
}

// =====================================================================
// 7. SPOTIFY PREMIUM PLUS DEDICATED SETTINGS SCREEN CONTENT
// =====================================================================

@Composable
fun SpotifyPremiumExtrasSettingsContent(
    state: UiState,
    vm: AppViewModel,
    onOpenSoundCapsule: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val prefs by SpotifyPremiumExtrasStore.prefs.collectAsState()
    val lg = LocalLiquidGlass.current
    LaunchedEffect(Unit) { SpotifyPremiumExtrasStore.ensureLoaded(context) }

    fun updateP(transform: (SpotifyPremiumExtrasPrefs) -> SpotifyPremiumExtrasPrefs) {
        SpotifyPremiumExtrasStore.update(context, transform)
        vm.applyEffectiveAudioSettings()
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {

        // Sound Capsule & Time Capsule Launch Banner
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintColor = lgAccent(), tintStrength = 0.20f, activeGlow = true)
                    else Modifier
                ),
            shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(lgAccent(), lgSecondary()))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.WorkspacePremium, null, tint = lgOnAccent(), modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("OmniBeat Plus", color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                        Text(
                            str.t("Sound Capsule, פודקאסטים מתקדמים, מסנני אווירה, Wind-Down ועוד", "Sound Capsule, Podcast Pro, Liked Moods, Wind-Down & more"),
                            color = SpotifySubtle,
                            fontSize = 11.5.sp
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onOpenSoundCapsule,
                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("פתח Sound Capsule", "Open Sound Capsule"), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { vm.createTimeCapsulePlaylist() },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.7f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.HistoryToggleOff, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("צור קפסולת זמן", "Time Capsule"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }

        // Podcast & Audiobook Pro Settings
        SpExtraCard(str.t("פודקאסטים וספרי אודיו מתקדמים (Podcast Pro)", "Podcast & Audiobook Pro")) {
            SpExtraSwitch(
                str.t("מהירות נפרדת אוטומטית לפודקאסטים וספרי שמע", "Auto-Switch Dedicated Podcast Speed"),
                str.t("משתמש במהירות פודקאסטים שבחרת וחוזר למהירות רגילה כשחוזרים למוזיקה", "Uses your podcast speed automatically and restores normal speed for music"),
                prefs.autoSwitchPodcastSpeed
            ) { on -> updateP { it.copy(autoSwitchPodcastSpeed = on) } }

            if (prefs.autoSwitchPodcastSpeed) {
                Spacer(Modifier.height(6.dp))
                Text(str.t("מהירות ברירת מחדל לפודקאסטים:", "Default Podcast Speed:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(5.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(1.0f, 1.15f, 1.25f, 1.5f, 1.75f, 2.0f)) { spd ->
                        FilterChip(
                            selected = kotlin.math.abs(prefs.podcastCustomSpeed - spd) < 0.02f,
                            onClick = { updateP { it.copy(podcastCustomSpeed = spd) } },
                            label = { Text("${spd}x", fontSize = 12.sp) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(str.t("קפיצה אחורה / קדימה בפודקאסטים:", "Podcast Skip Back / Forward:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(10 to 15, 15 to 15, 15 to 30, 30 to 30, 15 to 45)) { (b, f) ->
                    FilterChip(
                        selected = prefs.podcastSkipBackSec == b && prefs.podcastSkipForwardSec == f,
                        onClick = { updateP { it.copy(podcastSkipBackSec = b, podcastSkipForwardSec = f) } },
                        label = { Text("-${b}s / +${f}s", fontSize = 11.5.sp) }
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            SpExtraSwitch(
                str.t("נקה אוטומטית התקדמות פרק פודקאסט שהסתיים", "Auto-Clear Completed Podcast Progress"),
                str.t("מאפס את סימניית הזמן כשמסיימים 95% מהפרק", "Resets saved timestamp once you finish 95% of an episode"),
                prefs.autoClearFinishedPodcastProgress
            ) { on -> updateP { it.copy(autoClearFinishedPodcastProgress = on) } }

            Spacer(Modifier.height(6.dp))
            Text(str.t("יעד/מכסת שעות ספרי אודיו חודשית:", "Monthly Audiobook Hours Goal:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(0, 10, 15, 30, 50)) { hrs ->
                    FilterChip(
                        selected = prefs.audiobookMonthlyLimitHours == hrs,
                        onClick = { updateP { it.copy(audiobookMonthlyLimitHours = hrs) } },
                        label = { Text(if (hrs == 0) str.t("ללא הגבלה", "Unlimited") else "${hrs}h", fontSize = 11.5.sp) }
                    )
                }
            }
        }

        // Library, Liked Songs & Playlist Pro Tools
        SpExtraCard(str.t("ספרייה, שירים שאהבתי ופלייליסטים (Premium Tools)", "Library, Liked Songs & Playlist Tools")) {
            SpExtraSwitch(
                str.t("מסנני אווירה וז'אנר ב\"שירים שאהבתי\"", "Mood & Genre Filter Chips in Liked Songs"),
                str.t("כפתורי סינון מהיר (צ'יל, אימון, ישראלי, רגש, לילה) + שמירה כפלייליסט חדש", "Quick mood pills (Chill, Workout, Israeli, Emotional, Night) + 1-tap Save as Playlist"),
                prefs.likedSongsMoodFiltersEnabled
            ) { on -> updateP { it.copy(likedSongsMoodFiltersEnabled = on) } }

            SpExtraSwitch(
                str.t("שירים מומלצים בתחתית פלייליסטים אישיים", "Recommended Songs at Bottom of Playlists"),
                str.t("מציע שירים מתאימים עם כפתור הוספה מהירה ורענון ישירות מתחת לפלייליסט", "Suggests matching songs with 1-tap Add & Refresh right below your playlist"),
                prefs.playlistRecommendedSongsEnabled
            ) { on -> updateP { it.copy(playlistRecommendedSongsEnabled = on) } }

            SpExtraSwitch(
                str.t("הגנה מפני כפילויות בפלייליסטים (Duplicate Guard)", "Smart Duplicate Track Guard"),
                str.t("מונע הוספה כפולה בטעות של שיר שכבר קיים בפלייליסט", "Prevents accidentally adding a track that's already in a playlist"),
                prefs.duplicateTrackGuardEnabled
            ) { on -> updateP { it.copy(duplicateTrackGuardEnabled = on) } }
        }

        // Wind-Down Night Mode & Private Session 6h Auto-Off
        SpExtraCard(str.t("הירגעות לילה (Wind-Down) ופרטיות חכמה", "Night Wind-Down & Smart Privacy")) {
            SpExtraSwitch(
                str.t("מצב הירגעות לילה אוטומטי (Wind-Down 23:00–06:00)", "Auto Night Wind-Down Sound (23:00–06:00)"),
                str.t("מרכך אוטומטית תדרים גבוהים צורמים בשעות הלילה להאזנה רגועה לפני השינה", "Gently softens harsh highs during late-night hours for relaxed bedtime listening"),
                prefs.windDownNightModeEnabled
            ) { on -> updateP { it.copy(windDownNightModeEnabled = on) } }

            SpExtraSwitch(
                str.t("כיבוי אוטומטי ל-Private Session אחרי 6 שעות", "Auto-Disable Private Session After 6 Hours"),
                str.t("מבטיח שלא תישאר בטעות בסשן פרטי לנצח ותאבד המלצות", "Ensures Private Session turns off after 6h so recommendations stay fresh"),
                prefs.privateSessionAutoDisable6h
            ) { on -> updateP { it.copy(privateSessionAutoDisable6h = on) } }
        }
    }
}

@Composable
private fun SpExtraCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    val lg = LocalLiquidGlass.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, color = lgAccent(), fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SpExtraSwitch(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) Text(subtitle, color = SpotifySubtle, fontSize = 11.sp, lineHeight = 14.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
        )
    }
}
