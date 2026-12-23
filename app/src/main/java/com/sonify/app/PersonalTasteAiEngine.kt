package com.sonify.app

import android.content.Context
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ln
import kotlin.math.pow

data class TrackTasteRecord(
    val trackId: String,
    val title: String,
    val artist: String,
    val qualifiedPlays: Int = 0,
    val fullCompletions: Int = 0,
    val quickSkips: Int = 0,
    val totalActiveListenMs: Long = 0L,
    val lastQualifiedPlayMs: Long = 0L,
    val lastQuickSkipMs: Long = 0L
)

data class ArtistTasteRecord(
    val artistKey: String,
    val displayName: String,
    val qualifiedPlays: Int = 0,
    val fullCompletions: Int = 0,
    val quickSkips: Int = 0,
    val totalActiveListenMs: Long = 0L,
    val distinctTrackIds: Set<String> = emptySet(),
    val lastInteractionMs: Long = 0L
)

data class TasteAiConfig(
    val minListenSecondsToCount: Int = 30,
    val quickSkipPenaltyEnabled: Boolean = true,
    val singlePlayMinimalWeight: Boolean = true
)

data class TasteAiSnapshot(
    val config: TasteAiConfig = TasteAiConfig(),
    val trackRecords: Map<String, TrackTasteRecord> = emptyMap(),
    val artistRecords: Map<String, ArtistTasteRecord> = emptyMap(),
    val totalQuickSkipsIgnored: Int = 0
)

data class RankedTasteArtist(
    val name: String,
    val score: Float,
    val qualifiedPlays: Int,
    val quickSkips: Int
)

/**
 * Behavioral Personal Taste AI Engine:
 * - Tracks REAL active elapsed playback time (immune to seek-bar scrubbing).
 * - Quick-skipped tracks (< threshold, default 30s) earn ZERO taste credit, are excluded
 *   from play counts & recent taste signals, and repeatedly quick-skipped tracks/artists are demoted.
 * - Single 1-time listens carry minimal weight (~1.5 pts vs 18-65 pts for repeated favorites & likes),
 *   preventing casual one-off listens from hijacking recommendations, Home mixes, or AI DJ.
 * - Respects Private Session and Playlist `excludeFromTaste` flags strictly.
 */
object PersonalTasteAiEngine {
    private const val PREF_NAME = "sonify_personal_taste_ai_v2"

    private val _snapshot = MutableStateFlow(TasteAiSnapshot())
    val snapshot: StateFlow<TasteAiSnapshot> = _snapshot.asStateFlow()

    @Volatile private var loaded = false

    private data class ActiveSession(
        val track: Track,
        var durationMs: Long,
        val excludedFromTaste: Boolean,
        val isPrivateSession: Boolean,
        val isSamplePreview: Boolean,
        var activeListenedMs: Long = 0L,
        var lastTickWallMs: Long = 0L,
        var hasQualified: Boolean = false,
        var hasCompleted: Boolean = false,
        var completionRecorded: Boolean = false,
        var finalized: Boolean = false
    )

    private val sessionLock = Any()
    @Volatile private var currentSession: ActiveSession? = null

    fun ensureLoaded(context: Context): TasteAiSnapshot {
        if (loaded) return _snapshot.value
        synchronized(this) {
            if (loaded) return _snapshot.value
            val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val cfg = TasteAiConfig(
                minListenSecondsToCount = sp.getInt("min_listen_sec", 30).coerceIn(15, 60),
                quickSkipPenaltyEnabled = sp.getBoolean("skip_penalty_on", true),
                singlePlayMinimalWeight = sp.getBoolean("single_play_min", true)
            )
            val tracks = decodeTracks(sp.getString("track_records", "[]") ?: "[]")
            val artists = decodeArtists(sp.getString("artist_records", "[]") ?: "[]")
            val skips = sp.getInt("total_quick_skips", 0)
            val snap = TasteAiSnapshot(
                config = cfg,
                trackRecords = tracks,
                artistRecords = artists,
                totalQuickSkipsIgnored = skips
            )
            _snapshot.value = snap
            loaded = true
            return snap
        }
    }

    fun updateConfig(context: Context, transform: (TasteAiConfig) -> TasteAiConfig) {
        val cur = ensureLoaded(context)
        val nextCfg = transform(cur.config)
        val next = cur.copy(config = nextCfg)
        _snapshot.value = next
        persist(context, next)
    }

    fun resetLearnedData(context: Context) {
        val cur = ensureLoaded(context)
        currentSession = null
        val cleared = TasteAiSnapshot(config = cur.config)
        _snapshot.value = cleared
        persist(context, cleared)
    }

    private fun cleanArtistKey(rawArtist: String): String {
        val cleaned = rawArtist
            .replace("- Topic", "", true)
            .replace("VEVO", "", true)
            .replace("Official", "", true)
            .replace(Regex("\\s*(?:feat\\.|ft\\.).*", RegexOption.IGNORE_CASE), "")
            .substringBefore(",")
            .substringBefore("&")
            .trim()
        return cleaned.lowercase()
    }

    private fun cleanArtistDisplay(rawArtist: String): String {
        return rawArtist
            .replace("- Topic", "", true)
            .replace("VEVO", "", true)
            .replace("Official", "", true)
            .replace(Regex("\\s*(?:feat\\.|ft\\.).*", RegexOption.IGNORE_CASE), "")
            .substringBefore(",")
            .substringBefore("&")
            .trim()
    }

    private fun isValidTasteArtist(artist: String): Boolean {
        val clean = cleanArtistDisplay(artist)
        if (clean.length < 2) return false
        if (clean.equals("YouTube", true) || clean.equals("אמן", true) ||
            clean.contains("unknown", true) || clean == "אמן לא ידוע"
        ) return false
        return true
    }

    private fun qualifiedThresholdMs(durationMs: Long, config: TasteAiConfig): Long {
        val configuredMs = config.minListenSecondsToCount.coerceIn(15, 60) * 1000L
        return if (durationMs in 15_000L..120_000L) {
            minOf(configuredMs, (durationMs * 0.42).toLong().coerceAtLeast(12_000L))
        } else {
            configuredMs
        }
    }

    /**
     * Starts tracking a new song session and finalizes the previous session (detecting quick-skips!).
     */
    fun onTrackSessionStarted(
        context: Context,
        track: Track,
        durationMs: Long,
        excludedFromTaste: Boolean,
        isPrivateSession: Boolean,
        isSamplePreview: Boolean
    ) {
        ensureLoaded(context)
        synchronized(sessionLock) {
            finalizeCurrentSessionLocked(context, naturalEnd = false)
            if (isSamplePreview || track.isPodcastOrAudiobook) {
                currentSession = null
                return
            }
            currentSession = ActiveSession(
                track = track,
                durationMs = durationMs.coerceAtLeast(track.durationMs),
                excludedFromTaste = excludedFromTaste,
                isPrivateSession = isPrivateSession,
                isSamplePreview = isSamplePreview
            )
        }
    }

    /**
     * Called on every live progress tick. Accumulates REAL active playback time ONLY while
     * audio is playing and not buffering.
     * Returns `true` ONCE per session at the exact moment the listen crosses the qualified threshold
     * (so stats & recentTracks are ONLY updated for genuine listens, NEVER for instant skips!).
     */
    fun onPlaybackTick(
        context: Context,
        trackId: String,
        durationMs: Long,
        isPlaying: Boolean,
        isBuffering: Boolean,
        nowWallMs: Long = System.currentTimeMillis()
    ): Boolean = synchronized(sessionLock) {
        val sess = currentSession ?: return@synchronized false
        if (sess.track.id != trackId || sess.finalized) return@synchronized false
        if (durationMs > 15_000L) sess.durationMs = durationMs

        if (!isPlaying || isBuffering) {
            sess.lastTickWallMs = 0L
            return@synchronized false
        }

        if (sess.lastTickWallMs > 0L) {
            val delta = (nowWallMs - sess.lastTickWallMs).coerceIn(0L, 1_500L)
            sess.activeListenedMs += delta
        }
        sess.lastTickWallMs = nowWallMs

        val snap = ensureLoaded(context)
        val effDur = sess.durationMs.coerceAtLeast(sess.track.durationMs)
        val completionTargetMs = if (effDur > 20_000L) (effDur * 0.75).toLong() else 120_000L
        if (!sess.hasCompleted && sess.activeListenedMs >= completionTargetMs) {
            sess.hasCompleted = true
        }

        val thresholdMs = qualifiedThresholdMs(effDur, snap.config)
        if (!sess.hasQualified && sess.activeListenedMs >= thresholdMs) {
            sess.hasQualified = true
            if (!sess.excludedFromTaste && !sess.isPrivateSession) {
                val completedNow = sess.hasCompleted
                if (completedNow) sess.completionRecorded = true
                recordQualifiedListen(context, sess, completedNow = completedNow)
                return@synchronized true
            }
        }
        false
    }

    /**
     * Finalizes the active listening session on track end, manual skip, or app exit.
     * - If stopped before crossing threshold -> records a QUICK SKIP (zero taste credit!).
     * - If already qualified and reached >= 75% / natural end -> upgrades completion bonus ONCE!
     */
    fun finalizeCurrentSession(context: Context, naturalEnd: Boolean = false) {
        synchronized(sessionLock) {
            finalizeCurrentSessionLocked(context, naturalEnd)
        }
    }

    private fun finalizeCurrentSessionLocked(context: Context, naturalEnd: Boolean) {
        val sess = currentSession ?: return
        if (sess.finalized) return
        sess.finalized = true
        currentSession = null

        if (sess.isSamplePreview || sess.isPrivateSession || sess.excludedFromTaste || sess.track.isPodcastOrAudiobook) {
            return
        }

        val snap = ensureLoaded(context)
        val effDur = sess.durationMs.coerceAtLeast(sess.track.durationMs)
        val thresholdMs = qualifiedThresholdMs(effDur, snap.config)
        val completionTargetMs = if (effDur > 20_000L) (effDur * 0.72).toLong() else 90_000L

        if (naturalEnd && sess.activeListenedMs >= minOf(thresholdMs, 10_000L)) {
            if (!sess.hasQualified) {
                sess.hasQualified = true
                sess.hasCompleted = true
                sess.completionRecorded = true
                recordQualifiedListen(context, sess, completedNow = true)
            } else if (!sess.completionRecorded) {
                sess.completionRecorded = true
                recordCompletionBonus(context, sess)
            } else {
                addExtraListenTimeOnly(context, sess)
            }
            return
        }

        if (sess.hasQualified) {
            if (!sess.completionRecorded && (sess.hasCompleted || sess.activeListenedMs >= completionTargetMs)) {
                sess.completionRecorded = true
                recordCompletionBonus(context, sess)
            } else {
                addExtraListenTimeOnly(context, sess)
            }
        } else {
            // Stopped / skipped before reaching the listening threshold -> ZERO positive credit + record Quick Skip!
            if (sess.activeListenedMs >= 800L) {
                recordQuickSkip(context, sess.track)
            }
        }
    }

    private fun recordQualifiedListen(context: Context, sess: ActiveSession, completedNow: Boolean) {
        val cur = ensureLoaded(context)
        val now = System.currentTimeMillis()
        val trk = sess.track

        val nextTracks = cur.trackRecords.toMutableMap()
        val prevT = nextTracks[trk.id]
        nextTracks[trk.id] = TrackTasteRecord(
            trackId = trk.id,
            title = trk.title,
            artist = trk.artist,
            qualifiedPlays = (prevT?.qualifiedPlays ?: 0) + 1,
            fullCompletions = (prevT?.fullCompletions ?: 0) + (if (completedNow) 1 else 0),
            quickSkips = prevT?.quickSkips ?: 0,
            totalActiveListenMs = (prevT?.totalActiveListenMs ?: 0L) + sess.activeListenedMs,
            lastQualifiedPlayMs = now,
            lastQuickSkipMs = prevT?.lastQuickSkipMs ?: 0L
        )

        val nextArtists = cur.artistRecords.toMutableMap()
        if (isValidTasteArtist(trk.artist) && trk.source != StreamSource.LOCAL) {
            val aKey = cleanArtistKey(trk.artist)
            val aDisp = cleanArtistDisplay(trk.artist)
            val prevA = nextArtists[aKey]
            nextArtists[aKey] = ArtistTasteRecord(
                artistKey = aKey,
                displayName = prevA?.displayName?.ifBlank { aDisp } ?: aDisp,
                qualifiedPlays = (prevA?.qualifiedPlays ?: 0) + 1,
                fullCompletions = (prevA?.fullCompletions ?: 0) + (if (completedNow) 1 else 0),
                quickSkips = prevA?.quickSkips ?: 0,
                totalActiveListenMs = (prevA?.totalActiveListenMs ?: 0L) + sess.activeListenedMs,
                distinctTrackIds = (prevA?.distinctTrackIds.orEmpty() + trk.id).take(40).toSet(),
                lastInteractionMs = now
            )
        }

        val pruned = cur.copy(
            trackRecords = pruneTracks(nextTracks),
            artistRecords = pruneArtists(nextArtists)
        )
        _snapshot.value = pruned
        persist(context, pruned)
    }

    private fun recordCompletionBonus(context: Context, sess: ActiveSession) {
        val cur = ensureLoaded(context)
        val trk = sess.track
        val nextTracks = cur.trackRecords.toMutableMap()
        val prevT = nextTracks[trk.id] ?: return
        nextTracks[trk.id] = prevT.copy(
            fullCompletions = prevT.fullCompletions + 1,
            totalActiveListenMs = prevT.totalActiveListenMs + (sess.activeListenedMs / 2L)
        )

        val nextArtists = cur.artistRecords.toMutableMap()
        val aKey = cleanArtistKey(trk.artist)
        nextArtists[aKey]?.let { prevA ->
            nextArtists[aKey] = prevA.copy(
                fullCompletions = prevA.fullCompletions + 1,
                totalActiveListenMs = prevA.totalActiveListenMs + (sess.activeListenedMs / 2L)
            )
        }
        val next = cur.copy(trackRecords = nextTracks, artistRecords = nextArtists)
        _snapshot.value = next
        persist(context, next)
    }

    private fun addExtraListenTimeOnly(context: Context, sess: ActiveSession) {
        val cur = ensureLoaded(context)
        val trk = sess.track
        val prevT = cur.trackRecords[trk.id] ?: return
        val nextTracks = cur.trackRecords.toMutableMap()
        nextTracks[trk.id] = prevT.copy(totalActiveListenMs = prevT.totalActiveListenMs + (sess.activeListenedMs / 3L))
        val next = cur.copy(trackRecords = nextTracks)
        _snapshot.value = next
        persist(context, next)
    }

    private fun recordQuickSkip(context: Context, track: Track) {
        val cur = ensureLoaded(context)
        val now = System.currentTimeMillis()
        val nextTracks = cur.trackRecords.toMutableMap()
        val prevT = nextTracks[track.id]
        nextTracks[track.id] = TrackTasteRecord(
            trackId = track.id,
            title = track.title,
            artist = track.artist,
            qualifiedPlays = prevT?.qualifiedPlays ?: 0,
            fullCompletions = prevT?.fullCompletions ?: 0,
            quickSkips = (prevT?.quickSkips ?: 0) + 1,
            totalActiveListenMs = prevT?.totalActiveListenMs ?: 0L,
            lastQualifiedPlayMs = prevT?.lastQualifiedPlayMs ?: 0L,
            lastQuickSkipMs = now
        )

        val nextArtists = cur.artistRecords.toMutableMap()
        if (isValidTasteArtist(track.artist) && track.source != StreamSource.LOCAL) {
            val aKey = cleanArtistKey(track.artist)
            val aDisp = cleanArtistDisplay(track.artist)
            val prevA = nextArtists[aKey]
            nextArtists[aKey] = ArtistTasteRecord(
                artistKey = aKey,
                displayName = prevA?.displayName?.ifBlank { aDisp } ?: aDisp,
                qualifiedPlays = prevA?.qualifiedPlays ?: 0,
                fullCompletions = prevA?.fullCompletions ?: 0,
                quickSkips = (prevA?.quickSkips ?: 0) + 1,
                totalActiveListenMs = prevA?.totalActiveListenMs ?: 0L,
                distinctTrackIds = prevA?.distinctTrackIds.orEmpty(),
                lastInteractionMs = now
            )
        }

        val next = cur.copy(
            trackRecords = pruneTracks(nextTracks),
            artistRecords = pruneArtists(nextArtists),
            totalQuickSkipsIgnored = cur.totalQuickSkipsIgnored + 1
        )
        _snapshot.value = next
        persist(context, next)
    }

    // =========================================================================
    // SMART NON-LINEAR TASTE SCORING ENGINE
    // - 0 qualified listens / quick-skipped -> 0 or negative score
    // - 1 qualified listen -> tiny minimal weight (~1.5 pts, fast decay)
    // - 2+ qualified listens -> steep genuine-favorite curve (9 -> 18 -> 27 -> 65+ pts)
    // =========================================================================

    fun computeTrackAffinityScore(
        context: Context,
        track: Track,
        likedIds: Set<String>,
        legacyPlayCount: Int = 0
    ): Float {
        val snap = ensureLoaded(context)
        val rec = snap.trackRecords[track.id]
        val now = System.currentTimeMillis()
        var score = 0f

        if (track.id in likedIds) score += 20f

        val plays = rec?.qualifiedPlays ?: legacyPlayCount.coerceAtLeast(0)
        val completions = rec?.fullCompletions ?: 0
        val skips = rec?.quickSkips ?: 0

        val basePlayScore = when {
            plays <= 0 -> 0f
            plays == 1 -> if (snap.config.singlePlayMinimalWeight) {
                if (completions >= 1) 2.2f else 1.1f
            } else 6f
            plays == 2 -> 9.5f
            plays == 3 -> 18.5f
            plays == 4 -> 27.0f
            else -> (34.0 + ln((plays - 3).toDouble()) * 14.0).toFloat().coerceAtMost(72f)
        }

        val completionBoost = if (plays >= 2) {
            val ratio = (completions.toFloat() / plays.toFloat()).coerceIn(0f, 1.2f)
            1f + (ratio * 0.25f)
        } else 1f

        val ageDays = if (rec != null && rec.lastQualifiedPlayMs > 0L) {
            ((now - rec.lastQualifiedPlayMs).coerceAtLeast(0L) / 86_400_000.0)
        } else 0.0
        val decayFloor = if (plays <= 1) 0.15 else 0.40
        val decayFactor = 0.5.pow(ageDays / 21.0).coerceAtLeast(decayFloor).toFloat()

        score += basePlayScore * completionBoost * decayFactor

        if (snap.config.quickSkipPenaltyEnabled && skips > 0) {
            val skipRatio = skips.toFloat() / (plays + skips).coerceAtLeast(1).toFloat()
            val penalty = when {
                plays == 0 && skips >= 2 -> 18f + (skips * 4f)
                plays == 0 -> 8f
                skipRatio >= 0.60f -> 10f * skipRatio
                else -> 2f * skipRatio
            }
            score -= penalty
        }

        return score
    }

    /**
     * Returns true if the user repeatedly quick-skipped this song without actually listening to it.
     */
    fun isTrackRepeatedlySkipped(context: Context, trackId: String, likedIds: Set<String> = emptySet()): Boolean {
        if (trackId in likedIds) return false
        val snap = ensureLoaded(context)
        if (!snap.config.quickSkipPenaltyEnabled) return false
        val rec = snap.trackRecords[trackId] ?: return false
        return (rec.quickSkips >= 2 && rec.qualifiedPlays == 0) ||
            (rec.quickSkips >= 4 && rec.qualifiedPlays <= 1)
    }

    fun getFrequentlySkippedTrackIds(context: Context, likedIds: Set<String> = emptySet()): Set<String> {
        val snap = ensureLoaded(context)
        if (!snap.config.quickSkipPenaltyEnabled) return emptySet()
        return snap.trackRecords.values
            .filter { it.trackId !in likedIds && ((it.quickSkips >= 2 && it.qualifiedPlays == 0) || (it.quickSkips >= 4 && it.qualifiedPlays <= 1)) }
            .map { it.trackId }
            .toSet()
    }

    fun getDemotedArtistsToAvoid(context: Context, followedArtists: Set<String> = emptySet()): List<String> {
        val snap = ensureLoaded(context)
        if (!snap.config.quickSkipPenaltyEnabled) return emptyList()
        val followedKeys = followedArtists.map { cleanArtistKey(it) }.toSet()
        return snap.artistRecords.values
            .filter { rec ->
                rec.artistKey !in followedKeys &&
                    rec.quickSkips >= 3 &&
                    rec.qualifiedPlays <= 1
            }
            .sortedByDescending { it.quickSkips }
            .map { it.displayName }
            .take(8)
    }

    /**
     * Master Ranked Artist Taste Profile combining:
     * - Followed artists (+26 pts)
     * - Liked songs (+16 pts recent / +10 pts older, diminishing per extra song by same artist)
     * - Behavioral Repeat Listens from `PersonalTasteAiEngine` (1 play = tiny ~1.5 pts; 2+ plays = strong!)
     * - Legacy `stats.artistPlayCounts` ONLY as gentle fallback for songs played before v12.2 (1 play = tiny 1.5 pts!)
     * - Quick-skip penalty & strict exclusion of `excludedArtists` and `excludeFromTaste` playlists!
     */
    fun computeRankedTasteArtists(
        context: Context,
        likedTracks: List<Track>,
        recentTracks: List<Track>,
        followedArtists: Set<String>,
        stats: ListeningStats,
        excludedArtists: Set<String>
    ): List<RankedTasteArtist> {
        val snap = ensureLoaded(context)
        val now = System.currentTimeMillis()
        val scores = LinkedHashMap<String, Float>()
        val displayNames = HashMap<String, String>()
        val qualifiedCounts = HashMap<String, Int>()
        val skipCounts = HashMap<String, Int>()

        fun addPts(rawArtist: String, pts: Float) {
            if (!isValidTasteArtist(rawArtist)) return
            val disp = cleanArtistDisplay(rawArtist)
            if (excludedArtists.any { ex -> disp.contains(ex, true) }) return
            val key = cleanArtistKey(rawArtist)
            displayNames.putIfAbsent(key, disp)
            scores[key] = (scores[key] ?: 0f) + pts
        }

        // 1. Followed artists = strongest explicit anchor
        followedArtists.forEach { addPts(it, 26f) }

        // 2. Liked songs = strong explicit signal (diminishing per artist so one artist with 40 likes doesn't bury others)
        val likedPerArtist = HashMap<String, Int>()
        likedTracks.take(60).forEachIndexed { idx, t ->
            val key = cleanArtistKey(t.artist)
            val seen = likedPerArtist.getOrDefault(key, 0)
            likedPerArtist[key] = seen + 1
            val recencyBonus = if (idx < 12) 1.25f else 1.0f
            val pts = when (seen) {
                0 -> 15f * recencyBonus
                1 -> 10f * recencyBonus
                2 -> 6f
                else -> 2.5f
            }
            addPts(t.artist, pts)
        }

        // 3. Behavioral Personal Taste AI records (accurate active listening + quick-skip penalties!)
        snap.artistRecords.values.forEach { rec ->
            if (!isValidTasteArtist(rec.displayName)) return@forEach
            if (excludedArtists.any { ex -> rec.displayName.contains(ex, true) }) return@forEach
            val key = rec.artistKey
            displayNames.putIfAbsent(key, rec.displayName)
            qualifiedCounts[key] = rec.qualifiedPlays
            skipCounts[key] = rec.quickSkips

            val plays = rec.qualifiedPlays
            val playPts = when {
                plays <= 0 -> 0f
                plays == 1 -> if (snap.config.singlePlayMinimalWeight) 1.5f else 5f
                plays == 2 -> 9f
                plays == 3 -> 17f
                plays == 4 -> 25f
                else -> (32.0 + ln((plays - 3).toDouble()) * 13.0).toFloat().coerceAtMost(66f)
            }
            // Extra bonus for loving MULTIPLE distinct tracks by this artist
            val depthBonus = if (plays >= 2 && rec.distinctTrackIds.size >= 2) {
                ((rec.distinctTrackIds.size - 1) * 5.5f).coerceAtMost(22f)
            } else 0f

            val ageDays = if (rec.lastInteractionMs > 0L) {
                ((now - rec.lastInteractionMs).coerceAtLeast(0L) / 86_400_000.0)
            } else 0.0
            val decay = 0.5.pow(ageDays / 24.0).coerceAtLeast(if (plays <= 1) 0.15 else 0.45).toFloat()

            var net = (playPts + depthBonus) * decay

            if (snap.config.quickSkipPenaltyEnabled && rec.quickSkips > 0) {
                val ratio = rec.quickSkips.toFloat() / (plays + rec.quickSkips).coerceAtLeast(1).toFloat()
                if (plays == 0 && rec.quickSkips >= 2) {
                    net -= (12f + rec.quickSkips * 3.5f)
                } else if (ratio >= 0.55f && rec.quickSkips >= 3) {
                    net -= (14f * ratio)
                }
            }
            scores[key] = (scores[key] ?: 0f) + net
        }

        // 4. Legacy stats.artistPlayCounts (only for artists without new behavioral records yet; 1-time listen = tiny 1.5 pts!)
        stats.artistPlayCounts.entries.forEach { (artist, count) ->
            val key = cleanArtistKey(artist)
            if (key in snap.artistRecords) return@forEach
            val pts = when {
                count <= 0 -> 0f
                count == 1 -> if (snap.config.singlePlayMinimalWeight) 1.5f else 4f
                count == 2 -> 7f
                else -> (count * 4f).coerceAtMost(32f)
            }
            if (pts > 0f) {
                qualifiedCounts.putIfAbsent(key, count)
                addPts(artist, pts)
            }
        }

        // 5. Recent tracks: ONLY give a small boost if played >= 2 times or liked (1-time casual plays get almost nothing!)
        val likedIdSet = likedTracks.map { it.id }.toSet()
        recentTracks.take(20).forEach { t ->
            val rec = snap.trackRecords[t.id]
            val plays = rec?.qualifiedPlays ?: (stats.trackPlayCounts[t.id] ?: 0)
            when {
                t.id in likedIdSet -> addPts(t.artist, 3.5f)
                plays >= 3 -> addPts(t.artist, 4.5f)
                plays == 2 -> addPts(t.artist, 2.0f)
                plays == 1 && !snap.config.singlePlayMinimalWeight -> addPts(t.artist, 1.5f)
                plays == 1 -> addPts(t.artist, 0.35f) // Minimal nudge for 1-time listen!
                else -> Unit // 0 qualified plays (quick-skipped) = 0 pts!
            }
        }

        return scores.entries
            .filter { it.value > 0.8f }
            .sortedByDescending { it.value }
            .map { (key, sc) ->
                RankedTasteArtist(
                    name = displayNames[key] ?: key,
                    score = sc,
                    qualifiedPlays = qualifiedCounts[key] ?: 0,
                    quickSkips = skipCounts[key] ?: 0
                )
            }
    }

    /**
     * Picks the best genuine seed tracks for YouTube Music Community Radio:
     * NEVER seeds from quick-skipped tracks and strongly prefers liked or repeatedly listened (>=2) tracks!
     */
    fun pickBestRadioSeedTracks(
        context: Context,
        likedTracks: List<Track>,
        recentTracks: List<Track>,
        stats: ListeningStats,
        limit: Int = 3
    ): List<Track> {
        val likedIds = likedTracks.map { it.id }.toSet()
        val pool = (likedTracks + recentTracks)
            .filter { it.source == StreamSource.YOUTUBE && it.id.length == 11 && !it.isPodcastOrAudiobook }
            .distinctBy { it.id }

        return pool
            .map { t -> t to computeTrackAffinityScore(context, t, likedIds, stats.trackPlayCounts[t.id] ?: 0) }
            .filter { (_, sc) -> sc >= 4.0f } // Excludes quick-skipped & low-weight 1-time casual listens!
            .sortedByDescending { it.second }
            .map { it.first }
            .distinctBy { cleanArtistKey(it.artist) }
            .take(limit)
    }

    private fun pruneTracks(map: MutableMap<String, TrackTasteRecord>): Map<String, TrackTasteRecord> {
        if (map.size <= 350) return map.toMap()
        return map.values
            .sortedByDescending { maxOf(it.lastQualifiedPlayMs, it.lastQuickSkipMs) }
            .take(300)
            .associateBy { it.trackId }
    }

    private fun pruneArtists(map: MutableMap<String, ArtistTasteRecord>): Map<String, ArtistTasteRecord> {
        if (map.size <= 160) return map.toMap()
        return map.values
            .sortedByDescending { it.lastInteractionMs }
            .take(140)
            .associateBy { it.artistKey }
    }

    private fun persist(context: Context, snap: TasteAiSnapshot) {
        runCatching {
            val tArr = JSONArray()
            snap.trackRecords.values.forEach { r ->
                tArr.put(JSONObject().apply {
                    put("id", r.trackId)
                    put("t", r.title)
                    put("a", r.artist)
                    put("p", r.qualifiedPlays)
                    put("c", r.fullCompletions)
                    put("s", r.quickSkips)
                    put("ms", r.totalActiveListenMs)
                    put("lp", r.lastQualifiedPlayMs)
                    put("ls", r.lastQuickSkipMs)
                })
            }
            val aArr = JSONArray()
            snap.artistRecords.values.forEach { r ->
                aArr.put(JSONObject().apply {
                    put("k", r.artistKey)
                    put("d", r.displayName)
                    put("p", r.qualifiedPlays)
                    put("c", r.fullCompletions)
                    put("s", r.quickSkips)
                    put("ms", r.totalActiveListenMs)
                    put("li", r.lastInteractionMs)
                    val dt = JSONArray()
                    r.distinctTrackIds.forEach { dt.put(it) }
                    put("dt", dt)
                })
            }
            context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
                .putInt("min_listen_sec", snap.config.minListenSecondsToCount)
                .putBoolean("skip_penalty_on", snap.config.quickSkipPenaltyEnabled)
                .putBoolean("single_play_min", snap.config.singlePlayMinimalWeight)
                .putInt("total_quick_skips", snap.totalQuickSkipsIgnored)
                .putString("track_records", tArr.toString())
                .putString("artist_records", aArr.toString())
                .apply()
        }
    }

    private fun decodeTracks(raw: String): Map<String, TrackTasteRecord> = runCatching {
        val arr = JSONArray(raw)
        val out = LinkedHashMap<String, TrackTasteRecord>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            if (id.isBlank()) continue
            out[id] = TrackTasteRecord(
                trackId = id,
                title = o.optString("t"),
                artist = o.optString("a"),
                qualifiedPlays = o.optInt("p", 0),
                fullCompletions = o.optInt("c", 0),
                quickSkips = o.optInt("s", 0),
                totalActiveListenMs = o.optLong("ms", 0L),
                lastQualifiedPlayMs = o.optLong("lp", 0L),
                lastQuickSkipMs = o.optLong("ls", 0L)
            )
        }
        out
    }.getOrDefault(emptyMap())

    private fun decodeArtists(raw: String): Map<String, ArtistTasteRecord> = runCatching {
        val arr = JSONArray(raw)
        val out = LinkedHashMap<String, ArtistTasteRecord>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val k = o.optString("k").trim()
            if (k.isBlank()) continue
            val dtArr = o.optJSONArray("dt")
            val dtSet = buildSet {
                if (dtArr != null) {
                    for (j in 0 until dtArr.length()) {
                        dtArr.optString(j).takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
            }
            out[k] = ArtistTasteRecord(
                artistKey = k,
                displayName = o.optString("d", k),
                qualifiedPlays = o.optInt("p", 0),
                fullCompletions = o.optInt("c", 0),
                quickSkips = o.optInt("s", 0),
                totalActiveListenMs = o.optLong("ms", 0L),
                distinctTrackIds = dtSet,
                lastInteractionMs = o.optLong("li", 0L)
            )
        }
        out
    }.getOrDefault(emptyMap())
}

/**
 * Interactive Settings Dashboard for the Personal Taste AI inside Privacy & Taste Settings.
 */
@Composable
fun PersonalTasteAiSettingsCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val snap by PersonalTasteAiEngine.snapshot.collectAsState()

    LaunchedEffect(Unit) { PersonalTasteAiEngine.ensureLoaded(context) }

    val topArtists = remember(snap, state.likedTracks, state.recentTracks, state.followedArtists, state.stats, state.excludedArtistsFromTaste) {
        PersonalTasteAiEngine.computeRankedTasteArtists(
            context = context,
            likedTracks = state.likedTracks,
            recentTracks = state.recentTracks,
            followedArtists = state.followedArtists,
            stats = state.stats,
            excludedArtists = state.excludedArtistsFromTaste
        ).take(5)
    }

    val repeatedSongsCount = remember(snap) { snap.trackRecords.values.count { it.qualifiedPlays >= 2 } }
    val singleListenCount = remember(snap) { snap.trackRecords.values.count { it.qualifiedPlays == 1 } }
    val skippedIgnoredCount = snap.totalQuickSkipsIgnored
    val lg = LocalLiquidGlass.current

    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(34.dp).clip(CircleShape).omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = SpotifyGreen, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        str.t("AI חכם לטעם אישי (סינון דילוגים)", "Smart Personal Taste AI (Skip-Aware)"),
                        color = SpotifyGreen,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp
                    )
                    Text(
                        str.t(
                            "שיר שמעבירים מיד לא נחשב • האזנה חד-פעמית מקבלת משקל מזערי",
                            "Quick skips don't count • Single listens get minimal weight"
                        ),
                        color = SpotifySubtle,
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // Compact live metrics strip
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TasteMetricChip(
                    value = "$repeatedSongsCount",
                    label = str.t("אהובים חוזרים", "Repeat Favs"),
                    highlight = true,
                    modifier = Modifier.weight(1f)
                )
                TasteMetricChip(
                    value = "$singleListenCount",
                    label = str.t("פעם אחת (חלש)", "1-Time (Low)"),
                    highlight = false,
                    modifier = Modifier.weight(1f)
                )
                TasteMetricChip(
                    value = "$skippedIgnoredCount",
                    label = str.t("דילוגים שסוננו", "Skips Ignored"),
                    highlight = false,
                    modifier = Modifier.weight(1f)
                )
            }

            if (topArtists.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    str.t("האמנים המובילים בפרופיל הטעם האמיתי שלך:", "Top Artists in Your True Taste Profile:"),
                    color = SpotifySubtle,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                val maxSc = topArtists.first().score.coerceAtLeast(1f)
                topArtists.forEach { item ->
                    val frac = (item.score / maxSc).coerceIn(0.12f, 1f)
                    Column(modifier = Modifier.padding(vertical = 3.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(item.name, color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(
                                "${(frac * 100).toInt()}%",
                                color = SpotifyGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.height(3.dp))
                        LinearProgressIndicator(
                            progress = { frac },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),
                            color = SpotifyGreen,
                            trackColor = SpotifyCard
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                str.t("זמן האזנה מינימלי לפני ששיר נחשב בטעם:", "Minimum listen time before a track counts:"),
                color = SpotifySubtle,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(15, 25, 30, 45)) { sec ->
                    FilterChip(
                        selected = snap.config.minListenSecondsToCount == sec,
                        onClick = {
                            PersonalTasteAiEngine.updateConfig(context) { it.copy(minListenSecondsToCount = sec) }
                            vm.notifyStatus(str.t("דילוג מתחת ל-${sec} שניות לא ייחשב בטעם", "Skips under ${sec}s will be ignored"))
                        },
                        label = { Text("${sec}s", fontSize = 12.sp) }
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(str.t("משקל מזערי להאזנה חד-פעמית", "Minimal Weight for 1-Time Listens"), color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(str.t("שיר שנשמע רק פעם אחת בקושי ישפיע על ההמלצות", "Songs played only once barely influence your Home feed & AI DJ"), color = SpotifySubtle, fontSize = 11.sp)
                }
                Switch(
                    checked = snap.config.singlePlayMinimalWeight,
                    onCheckedChange = { on ->
                        PersonalTasteAiEngine.updateConfig(context) { it.copy(singlePlayMinimalWeight = on) }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(str.t("הורד עדיפות לשירים שמדלגים עליהם", "Demote Frequently Skipped Tracks"), color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(str.t("אם דילגת מיד כמה פעמים על שיר/אמן — הוא לא יוצע שוב", "Stops recommending songs & artists you repeatedly skip"), color = SpotifySubtle, fontSize = 11.sp)
                }
                Switch(
                    checked = snap.config.quickSkipPenaltyEnabled,
                    onCheckedChange = { on ->
                        PersonalTasteAiEngine.updateConfig(context) { it.copy(quickSkipPenaltyEnabled = on) }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        vm.refreshHomeContent()
                        vm.notifyStatus(str.t("מרענן את דף הבית לפי הטעם האמיתי שלך...", "Refreshing Home with your true taste..."))
                    },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.65f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Refresh, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("רענן המלצות", "Refresh Feed"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = {
                        PersonalTasteAiEngine.resetLearnedData(context)
                        vm.notifyStatus(str.t("נתוני למידת הטעם אופסו", "Taste AI learning reset"))
                    },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyCard),
                    modifier = Modifier.weight(0.85f)
                ) {
                    Text(str.t("אפס למידה", "Reset AI"), color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun TasteMetricChip(
    value: String,
    label: String,
    highlight: Boolean,
    modifier: Modifier = Modifier
) {
    val lg = LocalLiquidGlass.current
    Column(
        modifier = modifier
            .then(
                if (lg.isActive) {
                    Modifier.liquidGlassCard(
                        cornerRadius = 14.dp,
                        tintColor = if (highlight) lgAccent() else Color.White,
                        tintStrength = if (highlight) 0.24f else 0.10f,
                        activeGlow = highlight
                    )
                } else {
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (highlight) SpotifyGreen.copy(alpha = 0.14f) else SpotifyCard)
                }
            )
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, color = if (highlight) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
        Text(label, color = SpotifySubtle, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
