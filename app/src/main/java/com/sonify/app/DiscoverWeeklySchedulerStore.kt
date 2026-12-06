package com.sonify.app

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * True 7-Day Discover Weekly Persistence Store:
 * Locks the user's Discover Weekly playlist on disk for a genuine 7-day (168-hour) cycle
 * so normal Home refreshes, app restarts, or Home cache clears NEVER prematurely rotate it.
 * Only generates a fresh Discover Weekly edition once 7 full days have elapsed!
 */
object DiscoverWeeklySchedulerStore {

    private const val STORE_DIR = "sonify_discover_weekly"
    private const val STORE_FILE = "discover_weekly_v1.json"
    const val WEEKLY_INTERVAL_MS: Long = 7L * 24L * 60L * 60L * 1000L // Exact 7 days

    data class WeeklySnapshot(
        val generatedAtMs: Long,
        val playlist: Playlist
    ) {
        fun nextRefreshAtMs(): Long = generatedAtMs + WEEKLY_INTERVAL_MS

        fun isFresh(nowMs: Long = System.currentTimeMillis()): Boolean {
            if (generatedAtMs <= 0L || playlist.tracks.size < 4) return false
            val age = (nowMs - generatedAtMs).coerceAtLeast(0L)
            return age < WEEKLY_INTERVAL_MS
        }
    }

    private fun snapshotFile(context: Context): File {
        val dir = File(context.applicationContext.filesDir, STORE_DIR)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, STORE_FILE)
    }

    fun loadSnapshot(context: Context): WeeklySnapshot? {
        return runCatching {
            val f = snapshotFile(context)
            if (!f.exists() || f.length() < 24L) return@runCatching null
            val obj = JSONObject(f.readText(Charsets.UTF_8))
            val ts = obj.optLong("generatedAtMs", 0L)
            val plRaw = obj.optString("playlistJson", "")
            if (ts <= 0L || plRaw.isBlank()) return@runCatching null
            val pl = AppStatePersistence.decodePlaylists(plRaw).firstOrNull() ?: return@runCatching null
            if (pl.tracks.isEmpty()) return@runCatching null
            WeeklySnapshot(generatedAtMs = ts, playlist = pl)
        }.getOrNull()
    }

    fun isWeeklyRefreshDue(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val snap = loadSnapshot(context) ?: return true
        return !snap.isFresh(nowMs)
    }

    /**
     * Returns the active locked Discover Weekly playlist if it is still within its 7-day window,
     * with an up-to-date countdown subtitle showing when the next weekly edition drops.
     */
    fun loadValidWeeklyPlaylist(
        context: Context,
        isEn: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Playlist? {
        val snap = loadSnapshot(context) ?: return null
        if (!snap.isFresh(nowMs)) return null
        val countdown = formatNextWeeklyRefresh(snap.generatedAtMs, isEn, nowMs)
        val desc = if (isEn) {
            "Your weekly mix • $countdown"
        } else {
            "המיקס השבועי שלך • $countdown"
        }
        return snap.playlist.copy(
            id = "home_discover",
            name = "Discover Weekly",
            description = desc,
            isRemote = true,
            aiStyleTag = "DISCOVER"
        )
    }

    fun saveWeeklyPlaylist(
        context: Context,
        playlist: Playlist,
        generatedAtMs: Long = System.currentTimeMillis()
    ): Playlist {
        if (playlist.tracks.isEmpty()) return playlist
        val normalized = playlist.copy(
            id = "home_discover",
            name = "Discover Weekly",
            isRemote = true,
            aiStyleTag = "DISCOVER"
        )
        runCatching {
            val dst = snapshotFile(context)
            val tmp = File(dst.parentFile, "${dst.name}.tmp")
            val json = JSONObject().apply {
                put("generatedAtMs", generatedAtMs)
                put("playlistJson", AppStatePersistence.encodePlaylists(listOf(normalized)))
            }.toString()
            tmp.writeText(json, Charsets.UTF_8)
            if (dst.exists()) dst.delete()
            if (!tmp.renameTo(dst)) {
                tmp.copyTo(dst, overwrite = true)
                tmp.delete()
            }
        }
        return normalized
    }

    fun formatNextWeeklyRefresh(
        generatedAtMs: Long,
        isEn: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val remMs = ((generatedAtMs + WEEKLY_INTERVAL_MS) - nowMs).coerceAtLeast(0L)
        val remHours = (remMs / 3_600_000L).toInt()
        val remDays = ((remMs + 43_200_000L) / 86_400_000L).toInt()
        return when {
            remHours < 1 -> if (isEn) "Refreshes soon" else "מתרענן בקרוב"
            remHours < 24 -> if (isEn) "Refreshes in ${remHours}h" else "מתרענן בעוד $remHours שע׳"
            remDays <= 1 -> if (isEn) "Refreshes tomorrow" else "מתרענן מחר"
            else -> if (isEn) "Refreshes in $remDays days" else "מתרענן בעוד $remDays ימים"
        }
    }

    fun clearWeeklyCache(context: Context) {
        runCatching { snapshotFile(context).delete() }
    }
}
