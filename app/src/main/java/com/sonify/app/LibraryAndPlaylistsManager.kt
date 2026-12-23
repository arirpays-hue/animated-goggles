package com.sonify.app

import android.app.Application
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.abs

/**
 * Library, Liked Songs, Offline Catalog & Downloads, Playlists CRUD,
 * Cover Art Studio, Folders, Playlist Smart Shuffle, AI Playlist Studio & AI DJ manager.
 */

// ---------- Offline Catalog & Metadata Backfill (Fixes Offline Count Mismatch) ----------
internal fun AppViewModel.collectAllOfflineTracks(state: UiState): List<Track> {
    val offlineIds = state.offlineTrackIds
    if (offlineIds.isEmpty()) return emptyList()
    val knownMap = LinkedHashMap<String, Track>()
    (state.likedTracks + state.recentTracks + state.playlists.flatMap { it.tracks } + state.queue + offlineCatalog.values)
        .forEach { t ->
            if (t.source != StreamSource.LOCAL && t.id in offlineIds && !knownMap.containsKey(t.id)) {
                knownMap[t.id] = t
            }
        }
    val missingIds = offlineIds.filterNot { it in knownMap.keys }
    missingIds.forEach { id ->
        knownMap[id] = Track(
            id = id,
            title = if (state.strings.isEn) "Offline Audio ($id)" else "קובץ אופליין ($id)",
            artist = "OmniBeat Offline",
            artworkUrl = if (id.length == 11) "https://i.ytimg.com/vi/$id/hqdefault.jpg" else "",
            source = StreamSource.YOUTUBE
        )
    }
    return knownMap.values.toList()
}

internal fun AppViewModel.registerOfflineTracksMetadata(tracks: List<Track>) {
    var changed = false
    tracks.forEach { t ->
        if (t.source != StreamSource.LOCAL && t.id.isNotBlank()) {
            offlineCatalog[t.id] = t
            changed = true
        }
    }
    if (changed) {
        val snapshot = offlineCatalog.values.toList()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                prefs.edit().putString("offline_tracks_catalog", AppStatePersistence.encodeTracks(snapshot)).apply()
            }
        }
    }
}

internal fun AppViewModel.backfillMissingOfflineMetadata(offlineIds: Set<String>) {
    viewModelScope.launch(Dispatchers.IO) {
        val st = _uiState.value
        val knownIds = (st.likedTracks.map { it.id } + st.recentTracks.map { it.id } +
            st.playlists.flatMap { it.tracks }.map { it.id } + offlineCatalog.keys).toSet()
        val missingYtIds = offlineIds.filter { it !in knownIds && it.length == 11 }
        if (missingYtIds.isEmpty()) return@launch

        val fetched = coroutineScope {
            missingYtIds.take(25).map { id ->
                async { runCatching { repo.fetchTrackMetadataById(id) }.getOrNull() }
            }.awaitAll().filterNotNull()
        }
        if (fetched.isNotEmpty()) {
            registerOfflineTracksMetadata(fetched)
            _uiState.update { cur ->
                val refreshedOpen = if (cur.openedPlaylist?.id == "virtual_offline") {
                    cur.openedPlaylist.copy(tracks = collectAllOfflineTracks(cur))
                } else cur.openedPlaylist
                cur.copy(openedPlaylist = refreshedOpen)
            }
        }
    }
}

// ---------- Complete Liked Songs & Smart Library Virtual Playlists ----------
fun AppViewModel.toggleLike(track: Track) {
    val cur = _uiState.value.likedTracks
    val exists = cur.any { it.id == track.id }
    val updated = if (exists) cur.filterNot { it.id == track.id } else listOf(track.copy(addedAt = System.currentTimeMillis())) + cur
    prefs.edit().putString("liked_tracks", AppStatePersistence.encodeTracks(updated)).apply()
    val s = _uiState.value.strings
    _uiState.update { st ->
        val refreshedOpen = if (st.openedPlaylist?.id == "virtual_liked") st.openedPlaylist.copy(tracks = updated) else st.openedPlaylist
        st.copy(
            likedTracks = updated,
            openedPlaylist = refreshedOpen,
            statusMessage = if (exists) s.t("הוסר מהספרייה", "Removed from Liked Songs") else s.t("נשמר בשירים שאהבת", "Saved to Liked Songs")
        )
    }
    val st = _uiState.value
    if (st.currentTrack?.id == track.id && st.samplesFeed == null) {
        val permille = if (st.durationMs > 0) ((st.positionMs * 1000L) / st.durationMs).toInt() else 0
        pushWidgetAsync(track.title, track.artist, track.artworkUrl, st.isPlaying, !exists, permille)
        syncTopMediaPill(track, st.isPlaying, force = true)
    }
}

fun AppViewModel.openLikedSongsPlaylist() {
    val st = _uiState.value; val s = st.strings
    openPlaylist(
        Playlist(
            id = "virtual_liked",
            name = s.likedSongs,
            creator = "OmniBeat",
            description = "${st.likedTracks.size} ${s.songs}",
            coverUrl = st.likedTracks.firstOrNull()?.artworkUrl ?: "",
            customCoverBgHex = 0xFF503750,
            customCoverSticker = "♥",
            tracks = st.likedTracks,
            isRemote = true,
            aiStyleTag = "LIKED"
        )
    )
}

fun AppViewModel.exportLikedSongsToPlaylist(customName: String = "") {
    val st = _uiState.value
    val s = st.strings
    if (st.likedTracks.isEmpty()) {
        _uiState.update { it.copy(statusMessage = s.t("אין שירים שאהבת לייצוא", "No liked songs to export")) }
        return
    }
    val name = customName.trim().ifBlank { s.t("השירים שאהבתי • אוסף", "My Liked Collection") }
    val pl = Playlist(
        name = name,
        creator = effectiveJamName(),
        description = s.t("יוצא מתוך השירים שאהבת (${st.likedTracks.size} שירים)", "Exported from Liked Songs (${st.likedTracks.size} tracks)"),
        coverUrl = st.likedTracks.firstOrNull()?.artworkUrl ?: "",
        customCoverBgHex = 0xFF503750,
        tracks = st.likedTracks
    )
    savePlaylists(listOf(pl) + st.playlists)
    _uiState.update {
        it.copy(
            openedPlaylist = pl,
            selectedTab = MainTab.LIBRARY,
            statusMessage = s.t("נוצר פלייליסט \"$name\" עם ${pl.tracks.size} שירים!", "Exported \"$name\" (${pl.tracks.size} tracks)!")
        )
    }
}

fun AppViewModel.sortLikedSongs(mode: String) {
    val cur = _uiState.value.likedTracks
    if (cur.size < 2) return
    val s = _uiState.value.strings
    val sorted = when (mode) {
        "title" -> cur.sortedBy { it.title.lowercase() }
        "artist" -> cur.sortedBy { it.artist.lowercase() }
        "recent" -> cur.sortedByDescending { it.addedAt }
        "oldest" -> cur.sortedBy { it.addedAt }
        "shuffle" -> cur.shuffled()
        else -> cur
    }
    prefs.edit().putString("liked_tracks", AppStatePersistence.encodeTracks(sorted)).apply()
    _uiState.update { st ->
        val updatedOpen = if (st.openedPlaylist?.id == "virtual_liked") st.openedPlaylist.copy(tracks = sorted) else st.openedPlaylist
        st.copy(likedTracks = sorted, openedPlaylist = updatedOpen, statusMessage = s.t("השירים שאהבת מוינו", "Liked songs sorted"))
    }
}

fun AppViewModel.removeDuplicatesFromLikedSongs() {
    val cur = _uiState.value.likedTracks
    val s = _uiState.value.strings
    val seenKeys = mutableSetOf<String>()
    val deduped = cur.filter { t ->
        val key = "${t.title.lowercase().replace(Regex("[^a-z0-9א-ת]"), "")}_${t.artist.lowercase().take(12)}"
        seenKeys.add(key)
    }
    val removed = cur.size - deduped.size
    if (removed <= 0) {
        _uiState.update { it.copy(statusMessage = s.t("לא נמצאו כפילויות בשירים שאהבת", "No duplicates found")) }
        return
    }
    prefs.edit().putString("liked_tracks", AppStatePersistence.encodeTracks(deduped)).apply()
    _uiState.update { st ->
        val updatedOpen = if (st.openedPlaylist?.id == "virtual_liked") st.openedPlaylist.copy(tracks = deduped) else st.openedPlaylist
        st.copy(likedTracks = deduped, openedPlaylist = updatedOpen, statusMessage = s.t("הוסרו $removed כפילויות!", "Removed $removed duplicates!"))
    }
}

fun AppViewModel.clearAllLikedSongs() {
    prefs.edit().putString("liked_tracks", "[]").apply()
    val s = _uiState.value.strings
    _uiState.update { st ->
        val updatedOpen = if (st.openedPlaylist?.id == "virtual_liked") st.openedPlaylist.copy(tracks = emptyList()) else st.openedPlaylist
        st.copy(likedTracks = emptyList(), openedPlaylist = updatedOpen, statusMessage = s.t("רשימת השירים שאהבת נוקתה", "Liked songs cleared"))
    }
}

fun AppViewModel.saveAllTracksToLiked(tracks: List<Track>, sourceName: String = "") {
    val st = _uiState.value
    val s = st.strings
    val existingIds = st.likedTracks.map { it.id }.toSet()
    val now = System.currentTimeMillis()
    val toAdd = tracks
        .filter { it.id !in existingIds }
        .distinctBy { it.id }
        .mapIndexed { idx, t -> t.copy(addedAt = now - idx) }
    if (toAdd.isEmpty()) {
        notifyStatus(s.t("כל השירים כבר שמורים בשירים שאהבת", "All songs are already in Liked Songs"))
        return
    }
    val updated = toAdd + st.likedTracks
    prefs.edit().putString("liked_tracks", AppStatePersistence.encodeTracks(updated)).apply()
    _uiState.update { cur ->
        val refreshedOpen = if (cur.openedPlaylist?.id == "virtual_liked") cur.openedPlaylist.copy(tracks = updated) else cur.openedPlaylist
        cur.copy(
            likedTracks = updated,
            openedPlaylist = refreshedOpen,
            statusMessage = if (sourceName.isNotBlank()) s.t("נוספו ${toAdd.size} שירים מ-\"$sourceName\" לשירים שאהבת!", "Saved ${toAdd.size} songs from \"$sourceName\" to Liked!")
            else s.t("נוספו ${toAdd.size} שירים לשירים שאהבת!", "Saved ${toAdd.size} songs to Liked Songs!")
        )
    }
}

fun AppViewModel.buildPlaylistExportText(playlist: Playlist): String {
    val isEn = _uiState.value.strings.isEn
    return buildString {
        append("#EXTM3U\n")
        append("#PLAYLIST:").append(playlist.name).append('\n')
        append(playlist.name).append(" — ").append(playlist.tracks.size)
            .append(if (isEn) " tracks\n\n" else " שירים\n\n")
        playlist.tracks.forEachIndexed { idx, t ->
            val sec = (t.durationMs / 1000L).coerceAtLeast(0L)
            append("#EXTINF:").append(sec).append(',').append(t.artist).append(" - ").append(t.title).append('\n')
            append(idx + 1).append(". ").append(t.title).append(" — ").append(t.artist)
            if (t.source == StreamSource.YOUTUBE && t.id.length == 11) {
                append(" (https://youtu.be/").append(t.id).append(')')
            }
            append('\n')
        }
    }.trim()
}

fun AppViewModel.saveRecentHistoryAsPlaylist(tracks: List<Track>) {
    val st = _uiState.value
    val s = st.strings
    val cleanTracks = tracks.distinctBy { it.id }
    if (cleanTracks.isEmpty()) {
        notifyStatus(s.t("אין שירים בהיסטוריה לשמירה", "No history tracks to save"))
        return
    }
    val name = s.t("האזנות אחרונות • היסטוריה", "Recent Listening History")
    val pl = Playlist(
        name = name,
        creator = effectiveJamName(),
        description = s.t("נוצר מתוך היסטוריית ההשמעות (${cleanTracks.size} שירים)", "Saved from Listening History (${cleanTracks.size} tracks)"),
        coverUrl = cleanTracks.first().artworkUrl,
        tracks = cleanTracks
    )
    savePlaylists(listOf(pl) + st.playlists)
    _uiState.update {
        it.copy(
            showHistorySheet = false,
            openedPlaylist = pl,
            selectedTab = MainTab.LIBRARY,
            statusMessage = s.t("ההיסטוריה נשמרה כפלייליסט \"$name\"!", "Saved history as \"$name\"!")
        )
    }
}

fun AppViewModel.openOfflineDownloadsPlaylist() {
    val st = _uiState.value; val s = st.strings
    val offTracks = collectAllOfflineTracks(st)
    openPlaylist(
        Playlist(
            id = "virtual_offline",
            name = s.offlineDownloads,
            creator = "OmniBeat",
            description = "${offTracks.size} ${s.songs}",
            coverUrl = offTracks.firstOrNull()?.artworkUrl ?: "",
            customCoverBgHex = 0xFF007A5E,
            customCoverSticker = "⬇",
            tracks = offTracks,
            isRemote = true,
            aiStyleTag = "OFFLINE"
        )
    )
    if (!st.settings.offlineMode && st.offlineTrackIds.isNotEmpty()) {
        backfillMissingOfflineMetadata(st.offlineTrackIds)
    }
}

fun AppViewModel.openLocalFilesPlaylist() {
    viewModelScope.launch {
        val found = withContext(Dispatchers.IO) { repo.searchLocalAudio("") }
        val s = _uiState.value.strings
        _uiState.update { it.copy(localAudioTracks = found) }
        openPlaylist(
            Playlist(
                id = "virtual_local",
                name = s.t("קבצי שמע במכשיר", "Device Audio Files"),
                creator = s.t("אחסון מקומי • ללא אינטרנט", "Local Storage • Offline"),
                description = "${found.size} ${s.songs}",
                coverUrl = found.firstOrNull()?.artworkUrl ?: "",
                customCoverBgHex = 0xFF1E3264,
                customCoverSticker = "♫",
                tracks = found,
                isRemote = true,
                aiStyleTag = "LOCAL"
            )
        )
    }
}

// ---------- Dedicated Pure-Audio Offline Downloads ----------
fun AppViewModel.downloadOffline(track: Track) {
    if (track.source == StreamSource.LOCAL) return
    val st = _uiState.value
    val s = st.strings
    if (track.id in st.downloadingIds) {
        OfflineDownloadCoordinator.cancelSingle(getApplication(), track.id, s.isEn)
        return
    }
    if (st.offlineTrackIds.contains(track.id)) {
        repo.deleteOfflineTrack(track.id)
        offlineCatalog.remove(track.id)
        val snapshot = offlineCatalog.values.toList()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { prefs.edit().putString("offline_tracks_catalog", AppStatePersistence.encodeTracks(snapshot)).apply() }
        }
        val newIds = repo.getOfflineTrackIds()
        _uiState.update { cur ->
            val refreshedOpen = if (cur.openedPlaylist?.id == "virtual_offline") {
                cur.openedPlaylist.copy(tracks = collectAllOfflineTracks(cur.copy(offlineTrackIds = newIds)))
            } else cur.openedPlaylist
            cur.copy(offlineTrackIds = newIds, openedPlaylist = refreshedOpen, storageRefreshKey = cur.storageRefreshKey + 1, statusMessage = s.t("הוסר מהורדות האופליין", "Removed from downloads"))
        }
        return
    }
    if (st.settings.offlineMode) {
        _uiState.update { it.copy(statusMessage = s.t("מצב אופליין פעיל — כבה אותו כדי להוריד", "Turn off Offline Mode to download")) }
        return
    }
    if (!st.settings.downloadUsingCellular && !repo.isOnWifi()) {
        _uiState.update { it.copy(statusMessage = s.t("הורדה בסלולר חסומה בהגדרות", "Cellular downloads disabled in settings")) }
        return
    }
    registerOfflineTracksMetadata(listOf(track))
    val captured = audioEngine.getCapturedStreams(track.id)
    OfflineDownloadCoordinator.enqueueSingle(getApplication(), track, st.settings, captured)
}

fun AppViewModel.cancelPlaylistDownload() {
    OfflineDownloadCoordinator.cancelAll(getApplication(), _uiState.value.strings.isEn)
}

fun AppViewModel.downloadEntirePlaylist(playlist: Playlist) {
    val st = _uiState.value
    val s = st.strings
    if (playlist.id == "virtual_local") return

    if (st.activeBulkDownloadPlaylistId == playlist.id) {
        cancelPlaylistDownload()
        return
    }
    if (playlist.tracks.isEmpty()) {
        _uiState.update { it.copy(statusMessage = s.t("אין פריטים בפלייליסט להורדה", "No items in playlist to download")) }
        return
    }
    if (st.settings.offlineMode) {
        _uiState.update { it.copy(statusMessage = s.t("מצב אופליין פעיל — כבה אותו כדי להוריד", "Turn off Offline Mode to download")) }
        return
    }
    if (!st.settings.downloadUsingCellular && !repo.isOnWifi()) {
        _uiState.update { it.copy(statusMessage = s.t("הורדה בסלולר חסומה בהגדרות", "Cellular downloads disabled in settings")) }
        return
    }
    registerOfflineTracksMetadata(playlist.tracks)
    OfflineDownloadCoordinator.enqueuePlaylist(getApplication(), playlist.id, playlist.name, playlist.tracks, st.settings)
}

// ---------- Playlist Smart Shuffle ----------
fun AppViewModel.toggleSmartShuffleForPlaylist(playlist: Playlist) {
    val st = _uiState.value
    val s = st.strings
    if (st.settings.offlineMode) {
        _uiState.update { it.copy(statusMessage = s.t("ערבוב חכם דורש חיבור לאינטרנט", "Smart Shuffle requires internet")) }
        return
    }
    if (playlist.tracks.isEmpty()) {
        _uiState.update { it.copy(statusMessage = s.t("הפלייליסט ריק — הוסף שירים קודם", "Playlist is empty — add songs first")) }
        return
    }

    val isCurrentlyOn = playlist.id in st.smartShuffledPlaylistIds
    if (isCurrentlyOn) {
        val cleaned = playlist.copy(tracks = playlist.tracks.filterNot { it.isSmartInjected })
        updateOpenedAndSavedPlaylist(cleaned)
        _uiState.update {
            it.copy(
                smartShuffledPlaylistIds = it.smartShuffledPlaylistIds - playlist.id,
                statusMessage = s.t("ערבוב חכם כובה בפלייליסט", "Smart Shuffle turned off")
            )
        }
        return
    }

    if (st.isLoadingSmartPlaylist) return
    _uiState.update { it.copy(isLoadingSmartPlaylist = true, statusMessage = s.t("Smart Shuffle • מוסיף שירים תואמי-סגנון...", "Smart Shuffle • Blending matching songs...")) }

    viewModelScope.launch {
        val existingIds = playlist.tracks.map { it.id }.toSet()
        val existingSigs = playlist.tracks.map { repo.canonicalTrackSignature(it) }.toSet()
        val hiddenAll = st.hiddenTrackIds + st.snoozedTracks.keys
        val radioPicks = runCatching {
            repo.fetchPlaylistSmartRecommendations(
                playlist = playlist,
                settings = _uiState.value.settings,
                excludedArtists = st.excludedArtistsFromTaste,
                hiddenTrackIds = hiddenAll,
                maxResults = 9
            )
        }.getOrDefault(emptyList())

        val communityPicks = st.communityTasteTracks
            .filterNot { it.id in existingIds || isTrackHiddenOrSnoozed(it.id) || repo.canonicalTrackSignature(it) in existingSigs }
            .shuffled()
            .take(2)

        val candidates = repo.interleaveTracksByArtist(
            (radioPicks + communityPicks).distinctBy { it.id },
            maxPerArtist = 2,
            topWindowSinglePerArtist = 7
        )
            .take(7)
            .map { it.copy(isSmartInjected = true) }

        if (candidates.isEmpty()) {
            _uiState.update { it.copy(isLoadingSmartPlaylist = false, statusMessage = s.t("לא נמצאו המלצות נוספות כרגע", "No extra matches found right now")) }
            return@launch
        }

        val baseTracks = playlist.tracks.filterNot { it.isSmartInjected }
        val woven = mutableListOf<Track>()
        var smartIdx = 0
        baseTracks.forEachIndexed { idx, t ->
            woven.add(t)
            if ((idx + 1) % 3 == 0 && smartIdx < candidates.size) woven.add(candidates[smartIdx++])
        }
        while (smartIdx < candidates.size) woven.add(candidates[smartIdx++])

        val updatedPl = playlist.copy(tracks = woven)
        updateOpenedAndSavedPlaylist(updatedPl)
        _uiState.update {
            it.copy(
                isLoadingSmartPlaylist = false,
                smartShuffledPlaylistIds = it.smartShuffledPlaylistIds + playlist.id,
                shuffleEnabled = true,
                smartShuffleEnabled = true,
                statusMessage = s.t("Smart Shuffle פעיל • נוספו ${candidates.size} המלצות חכמות", "Smart Shuffle ON • Blended ${candidates.size} picks")
            )
        }
    }
}

fun AppViewModel.keepSmartTrackInPlaylist(playlistId: String, track: Track) {
    val st = _uiState.value
    val target = st.openedPlaylist?.takeIf { it.id == playlistId } ?: st.playlists.firstOrNull { it.id == playlistId } ?: return
    val updated = target.copy(tracks = target.tracks.map { if (it.id == track.id) it.copy(isSmartInjected = false) else it })
    updateOpenedAndSavedPlaylist(updated)
    _uiState.update { it.copy(statusMessage = it.strings.t("\"${track.title}\" נשמר קבוע בפלייליסט", "Saved \"${track.title}\" to playlist")) }
}

internal fun AppViewModel.updateOpenedAndSavedPlaylist(updated: Playlist) {
    if (!updated.isRemote && _uiState.value.playlists.any { it.id == updated.id }) {
        savePlaylists(_uiState.value.playlists.map { if (it.id == updated.id) updated else it })
    }
    _uiState.update { st ->
        if (st.openedPlaylist?.id == updated.id) st.copy(openedPlaylist = updated) else st
    }
}

// ---------- Playlists, Upgraded Cover Studio, AI Cover API & Folders ----------
internal fun AppViewModel.savePlaylists(updated: List<Playlist>) {
    prefs.edit().putString("playlists", AppStatePersistence.encodePlaylists(updated)).apply()
    activePlaylistContext?.let { activePl ->
        updated.firstOrNull { it.id == activePl.id }?.let { activePlaylistContext = it }
    }
    _uiState.update { state ->
        val refreshedOpen = state.openedPlaylist?.let { open -> updated.firstOrNull { it.id == open.id } ?: open }
        state.copy(playlists = updated, openedPlaylist = refreshedOpen)
    }
    pushWidgetQuickTiles()
}

fun AppViewModel.buildSharedPlaylistCode(playlist: Playlist): String = SonifyShareLinks.playlistUrl(playlist)

/**
 * Prepares a share link for ANY playlist with ZERO song-count limit:
 * - Remote YouTube playlists -> direct `sonify://playlist/<id>` (instant).
 * - Custom playlists <= 25 tracks -> compact DEFLATE inline `sonify://plshare/z...` (works forever offline).
 * - Custom playlists > 25 tracks (50, 200, 1,000, 5,000+ songs) -> publishes an AES-256 encrypted
 *   multi-chunk Mesh Bundle and returns a tiny ~65-char `sonify://plbundle/<id>?c=...&t=...&n=...`
 *   that works in Chat, WhatsApp, AND renders as a super-crisp single QR code!
 */
fun AppViewModel.prepareUnlimitedPlaylistShareLink(
    playlist: Playlist,
    onReady: (link: String, trackCount: Int) -> Unit
) {
    val st = _uiState.value
    val s = st.strings
    if (playlist.isRemote && SonifyShareLinks.isRealRemotePlaylistId(playlist.id)) {
        onReady("sonify://playlist/${playlist.id.trim()}", playlist.tracks.size)
        return
    }
    val stubs = BlendTasteCodec.shareableTrackStubs(playlist)
    if (stubs.isEmpty()) {
        notifyStatus(s.t("הפלייליסט ריק או מכיל קבצים מקומיים בלבד שלא ניתן לשתף", "Playlist is empty or local-only and cannot be shared"))
        return
    }
    if (stubs.size <= SonifyShareLinks.INLINE_PLAYLIST_SOFT_LIMIT || st.settings.offlineMode) {
        val inlineLink = SonifyShareLinks.playlistUrl(playlist)
        if (inlineLink.isNotBlank()) onReady(inlineLink, stubs.size)
        else notifyStatus(s.t("לא ניתן ליצור קישור לפלייליסט זה", "Could not generate link for this playlist"))
        return
    }

    _uiState.update {
        it.copy(
            isPreparingShareLink = true,
            statusMessage = s.t("מכין שיתוף ללא הגבלה (${stubs.size} שירים)...", "Preparing unlimited share (${stubs.size} songs)...")
        )
    }
    SonifyUnlimitedPlaylistRelay.publishUnlimitedPlaylist(
        scope = viewModelScope,
        playlist = playlist,
        creatorName = effectiveJamName(),
        serverBaseUrl = st.settings.jamSyncServerUrl,
        onComplete = { url, total, usedFallback ->
            _uiState.update { it.copy(isPreparingShareLink = false) }
            if (url.isNullOrBlank()) {
                notifyStatus(s.t("שגיאה בהכנת קישור השיתוף — נסה שוב", "Failed to prepare share link — try again"))
            } else {
                if (usedFallback) {
                    notifyStatus(s.t("נוצר קישור אופליין מלא ($total שירים)", "Created full offline link ($total songs)"))
                }
                onReady(url, total)
            }
        }
    )
}

fun AppViewModel.openPlaylistQrCodeUnlimited(playlist: Playlist) {
    val st = _uiState.value
    val s = st.strings
    if (!BlendTasteCodec.canSharePlaylist(playlist)) {
        notifyStatus(s.t("הפלייליסט ריק או מכיל קבצים מקומיים בלבד", "Playlist is empty or local-only"))
        return
    }
    val stubs = BlendTasteCodec.shareableTrackStubs(playlist)
    val isRemoteId = playlist.isRemote && SonifyShareLinks.isRealRemotePlaylistId(playlist.id)

    // Instant QR for remote playlists or <= 25 songs
    if (isRemoteId || stubs.size <= SonifyShareLinks.INLINE_PLAYLIST_SOFT_LIMIT) {
        val directUrl = SonifyShareLinks.playlistUrl(playlist)
        _uiState.update {
            it.copy(
                showCodeSheetFor = playlist.name to directUrl,
                showCodeSheetPlaylist = playlist,
                isPreparingShareLink = false
            )
        }
        return
    }

    // Offline large playlist -> open directly with playlist attached so VisualCodeSheet auto-activates Multi-Part Offline QR!
    if (st.settings.offlineMode) {
        _uiState.update {
            it.copy(
                showCodeSheetFor = playlist.name to "",
                showCodeSheetPlaylist = playlist,
                isPreparingShareLink = false
            )
        }
        return
    }

    // Large playlist online -> open sheet immediately with spinner & publish tiny ~65-char crisp QR bundle!
    _uiState.update {
        it.copy(
            showCodeSheetFor = playlist.name to "",
            showCodeSheetPlaylist = playlist,
            isPreparingShareLink = true
        )
    }
    SonifyUnlimitedPlaylistRelay.publishUnlimitedPlaylist(
        scope = viewModelScope,
        playlist = playlist,
        creatorName = effectiveJamName(),
        serverBaseUrl = st.settings.jamSyncServerUrl,
        onComplete = { url, total, _ ->
            _uiState.update { cur ->
                if (cur.showCodeSheetPlaylist?.id != playlist.id) cur.copy(isPreparingShareLink = false)
                else cur.copy(
                    showCodeSheetFor = playlist.name to url.orEmpty(),
                    isPreparingShareLink = false,
                    statusMessage = if (!url.isNullOrBlank()) {
                        s.t("ברקוד מוכן לכל $total השירים!", "QR code ready for all $total songs!")
                    } else {
                        s.t("אין חיבור לשרת — עבר למצב ברקוד אופליין מרובה", "Offline — use Multi-Part Offline QR tab")
                    }
                )
            }
        }
    )
}

fun AppViewModel.sharePlaylistToChatUnlimited(
    playlist: Playlist,
    friendThread: String = _uiState.value.activeChatFriend,
    replyTo: ChatMessage? = null
) {
    val st = _uiState.value
    val s = st.strings
    SonifyUnlimitedPlaylistRelay.attachAppContext(getApplication())

    val friendObj = st.friends.firstOrNull { it.name == friendThread }
    val isLiveRoom = friendObj != null && friendObj.roomCode.length >= 4

    // 1. Remote YouTube playlist -> instant 0ms send!
    if (playlist.isRemote && SonifyShareLinks.isRealRemotePlaylistId(playlist.id)) {
        val link = "sonify://playlist/${playlist.id.trim()}"
        val countSuffix = if (playlist.tracks.isNotEmpty()) " (${playlist.tracks.size} ${s.songs})" else ""
        sendMessage(
            text = s.t("שיתפתי איתך את הפלייליסט \"${playlist.name}\"$countSuffix!", "Shared playlist \"${playlist.name}\"$countSuffix!"),
            friendThread = friendThread,
            sharedPlaylistName = "${playlist.name}$countSuffix",
            sharedPlaylistCode = link,
            replyTo = replyTo
        )
        return
    }

    val stubs = BlendTasteCodec.shareableTrackStubs(playlist)
    if (stubs.isEmpty()) {
        notifyStatus(s.t("הפלייליסט \"${playlist.name}\" ריק או מכיל קבצים מקומיים בלבד", "Playlist \"${playlist.name}\" is empty or local-only"))
        return
    }

    val countSuffix = " (${stubs.size} ${s.songs})"

    // 2. Small playlist (<= 25 songs) -> compact DEFLATE inline link, instant 0ms send!
    if (stubs.size <= SonifyShareLinks.INLINE_PLAYLIST_SOFT_LIMIT) {
        val inlineLink = SonifyShareLinks.playlistUrl(playlist)
        if (inlineLink.isNotBlank()) {
            sendMessage(
                text = s.t("שיתפתי איתך את הפלייליסט \"${playlist.name}\"$countSuffix!", "Shared playlist \"${playlist.name}\"$countSuffix!"),
                friendThread = friendThread,
                sharedPlaylistName = "${playlist.name}$countSuffix",
                sharedPlaylistCode = inlineLink,
                replyTo = replyTo
            )
            return
        }
    }

    // 3. Large playlist (> 25 songs, unlimited!) in Personal Notes (!isLiveRoom) or Offline Mode:
    //    Persist bundle locally & insert into chat INSTANTLY (0ms!), and upload to Mesh Relay in background!
    if (!isLiveRoom || st.settings.offlineMode) {
        val instant = SonifyUnlimitedPlaylistRelay.prepareInstantBundlePointer(playlist, effectiveJamName())
        val finalLink = instant?.first ?: SonifyShareLinks.playlistUrl(playlist)
        if (finalLink.isBlank()) {
            notifyStatus(s.t("לא ניתן ליצור קישור לפלייליסט זה", "Could not generate playlist link"))
            return
        }
        sendMessage(
            text = s.t("שיתפתי את הפלייליסט \"${playlist.name}\"$countSuffix!", "Shared playlist \"${playlist.name}\"$countSuffix!"),
            friendThread = friendThread,
            sharedPlaylistName = "${playlist.name}$countSuffix",
            sharedPlaylistCode = finalLink,
            replyTo = replyTo
        )
        // Quietly publish chunks to cloud relay in background so tapping Share on this bubble works for friends too!
        if (!st.settings.offlineMode && finalLink.contains("plbundle", ignoreCase = true)) {
            SonifyUnlimitedPlaylistRelay.publishUnlimitedPlaylist(
                scope = viewModelScope,
                playlist = playlist,
                creatorName = effectiveJamName(),
                serverBaseUrl = st.settings.jamSyncServerUrl,
                onComplete = { _, _, _ -> }
            )
        }
        return
    }

    // 4. Large playlist (> 25 songs, unlimited!) in a Live Chat Room:
    //    Upload encrypted chunks in parallel (fast 4.5s cap) with visible inline status, then send guaranteed message!
    prepareUnlimitedPlaylistShareLink(playlist) { link, count ->
        val cSuffix = if (count > 0) " ($count ${s.songs})" else ""
        sendMessage(
            text = s.t("שיתפתי איתך את הפלייליסט \"${playlist.name}\"$cSuffix!", "Shared playlist \"${playlist.name}\"$cSuffix!"),
            friendThread = friendThread,
            sharedPlaylistName = "${playlist.name}$cSuffix",
            sharedPlaylistCode = link,
            replyTo = replyTo
        )
    }
}

fun AppViewModel.sharePlaylistExternallyUnlimited(
    playlist: Playlist,
    onReadyToShare: (link: String, shareBodyText: String) -> Unit
) {
    val s = _uiState.value.strings
    prepareUnlimitedPlaylistShareLink(playlist) { link, count ->
        val body = if (playlist.id == "virtual_liked") {
            s.t("השירים שאהבתי ב-OmniBeat ($count שירים):\n$link", "My Liked Songs on OmniBeat ($count songs):\n$link")
        } else {
            s.t(
                "הפלייליסט שלי \"${playlist.name}\" ($count שירים) ב-OmniBeat — לחץ לפתיחה באפליקציה:\n$link",
                "My playlist \"${playlist.name}\" ($count songs) on OmniBeat — tap to open:\n$link"
            )
        }
        onReadyToShare(link, body)
    }
}

fun AppViewModel.openRemotePlaylist(remote: RemotePlaylist) {
    _uiState.update {
        it.copy(
            isLoadingPlaylist = true,
            openedArtist = null,
            openedArtistProfile = null,
            openedCategoryHub = null,
            openedLiveEvent = null,
            openedPlaylist = Playlist(remote.id, remote.title, remote.subtitle, coverUrl = remote.artworkUrl, isRemote = true)
        )
    }
    viewModelScope.launch {
        var tracks = repo.fetchPlaylistTracks(
            playlistId = remote.id,
            maxTracks = 100,
            fallbackCoverUrl = remote.artworkUrl,
            fallbackArtist = remote.subtitle
        )
        if (tracks.isEmpty() && !_uiState.value.settings.offlineMode) {
            tracks = repo.fetchAlbumTracksByTitleAndArtist(
                albumTitle = remote.title,
                artistName = remote.subtitle,
                settings = _uiState.value.settings,
                fallbackCoverUrl = remote.artworkUrl
            )
        }
        _uiState.update { state ->
            val cur = state.openedPlaylist
            if (cur != null && cur.id == remote.id) state.copy(isLoadingPlaylist = false, openedPlaylist = cur.copy(tracks = tracks))
            else state.copy(isLoadingPlaylist = false)
        }
    }
}

fun AppViewModel.retryLoadOpenedAlbumOrPlaylist(pl: Playlist) {
    if (_uiState.value.settings.offlineMode) return
    _uiState.update { it.copy(isLoadingPlaylist = true) }
    viewModelScope.launch {
        var tracks = if (!pl.id.startsWith("MPRE_wn_")) {
            repo.fetchPlaylistTracks(
                playlistId = pl.id,
                maxTracks = 100,
                fallbackCoverUrl = pl.coverUrl,
                fallbackArtist = pl.creator
            )
        } else emptyList()
        if (tracks.isEmpty()) {
            tracks = repo.fetchAlbumTracksByTitleAndArtist(
                albumTitle = pl.name,
                artistName = pl.creator,
                settings = _uiState.value.settings,
                fallbackCoverUrl = pl.coverUrl
            )
        }
        _uiState.update { state ->
            val cur = state.openedPlaylist
            if (cur != null && cur.id == pl.id) {
                state.copy(isLoadingPlaylist = false, openedPlaylist = cur.copy(tracks = tracks))
            } else {
                state.copy(isLoadingPlaylist = false)
            }
        }
    }
}

fun AppViewModel.loadMoreTracksForPlaylist(pl: Playlist) {
    if (pl.id.startsWith("MPRE") || pl.id.startsWith("OLAK") || pl.id == "virtual_local" || _uiState.value.settings.offlineMode) return
    if (_uiState.value.isExpandingPlaylist) return
    val s = _uiState.value.strings
    _uiState.update { it.copy(isExpandingPlaylist = true, statusMessage = s.t("מוסיף פריטים דומים...", "Adding more items...")) }
    viewModelScope.launch {
        val stCur = _uiState.value
        val hiddenAll = stCur.hiddenTrackIds + stCur.snoozedTracks.keys
        val existingSigs = pl.tracks.map { repo.canonicalTrackSignature(it) }.toSet()
        val smartExtra = if (!pl.isPodcastPlaylist && !pl.isAudiobookPlaylist && pl.tracks.isNotEmpty()) {
            runCatching {
                repo.fetchPlaylistSmartRecommendations(
                    playlist = pl,
                    settings = stCur.settings,
                    excludedArtists = stCur.excludedArtistsFromTaste,
                    hiddenTrackIds = hiddenAll,
                    maxResults = 15
                )
            }.getOrDefault(emptyList())
        } else emptyList()

        val extra = if (smartExtra.size >= 5) {
            smartExtra
        } else {
            val seedQuery = pl.aiSeedPrompt.ifBlank { pl.tracks.randomOrNull()?.artist ?: pl.name }
            val fallbackSearch = repo.searchTracks(
                query = "$seedQuery similar hits",
                settings = stCur.settings,
                podcastsOnly = pl.isPodcastPlaylist,
                audiobooksOnly = pl.isAudiobookPlaylist,
                maxResults = 25
            ).filterNot { cand ->
                pl.tracks.any { it.id == cand.id } ||
                    isTrackHiddenOrSnoozed(cand.id) ||
                    repo.canonicalTrackSignature(cand) in existingSigs
            }
            (smartExtra + fallbackSearch).distinctBy { it.id }.take(15)
        }
        if (extra.isEmpty()) {
            _uiState.update { it.copy(isExpandingPlaylist = false, statusMessage = s.t("לא נמצאו פריטים נוספים", "No more items found")) }
            return@launch
        }
        val updatedPl = pl.copy(tracks = pl.tracks + extra)
        updateOpenedAndSavedPlaylist(updatedPl)
        _uiState.update { it.copy(isExpandingPlaylist = false, statusMessage = s.t("נוספו ${extra.size} (${updatedPl.countLabel(s)})", "Added ${extra.size} (${updatedPl.countLabel(s)})")) }
    }
}

fun AppViewModel.renamePlaylist(playlistId: String, newName: String) {
    val clean = newName.trim()
    if (clean.isBlank()) return
    savePlaylists(_uiState.value.playlists.map { if (it.id == playlistId) it.copy(name = clean) else it })
    _uiState.update { it.copy(statusMessage = it.strings.t("שם הפלייליסט עודכן", "Playlist renamed")) }
}

fun AppViewModel.updatePlaylistDetails(playlistId: String, newName: String, newDescription: String) {
    val cleanName = newName.trim()
    if (cleanName.isBlank()) return
    val cleanDesc = newDescription.trim()
    savePlaylists(_uiState.value.playlists.map {
        if (it.id == playlistId) it.copy(name = cleanName, description = cleanDesc) else it
    })
    _uiState.update { it.copy(statusMessage = it.strings.t("פרטי הפלייליסט עודכנו", "Playlist details updated")) }
}

fun AppViewModel.duplicatePlaylist(source: Playlist) {
    val s = _uiState.value.strings
    val copyName = "${source.name} (${s.t("עותק", "Copy")})"
    val cloned = source.copy(
        id = UUID.randomUUID().toString(),
        name = copyName,
        creator = effectiveJamName(),
        isRemote = false,
        isPinned = false,
        renderedCoverPath = "",
        createdAt = System.currentTimeMillis()
    )
    savePlaylists(listOf(cloned) + _uiState.value.playlists)
    _uiState.update {
        it.copy(
            openedPlaylist = cloned,
            statusMessage = s.t("הפלייליסט שוכפל ל-\"$copyName\"", "Duplicated as \"$copyName\"")
        )
    }
}

fun AppViewModel.mergePlaylistsInto(targetPlaylistId: String, sourceTracks: List<Track>, sourceName: String) {
    val st = _uiState.value
    val s = st.strings
    val target = st.playlists.firstOrNull { it.id == targetPlaylistId } ?: return
    val existingIds = target.tracks.map { it.id }.toSet()
    val toAdd = sourceTracks.filterNot { it.id in existingIds }.distinctBy { it.id }
    if (toAdd.isEmpty()) {
        notifyStatus(s.t("כל השירים מתוך \"$sourceName\" כבר נמצאים בפלייליסט", "All songs from \"$sourceName\" are already in this playlist"))
        return
    }
    val updated = target.copy(
        tracks = target.tracks + toAdd,
        coverUrl = target.coverUrl.ifBlank { toAdd.first().artworkUrl }
    )
    updateOpenedAndSavedPlaylist(updated)
    notifyStatus(s.t("מוזגו ${toAdd.size} שירים חדשים מתוך \"$sourceName\"!", "Merged ${toAdd.size} new songs from \"$sourceName\"!"))
}

fun AppViewModel.batchRemoveTracksFromPlaylist(playlistId: String, trackIds: Set<String>) {
    if (trackIds.isEmpty()) return
    val s = _uiState.value.strings
    savePlaylists(_uiState.value.playlists.map { pl ->
        if (pl.id == playlistId) pl.copy(tracks = pl.tracks.filterNot { it.id in trackIds }) else pl
    })
    notifyStatus(s.t("הוסרו ${trackIds.size} שירים מהפלייליסט", "Removed ${trackIds.size} songs from playlist"))
}

fun AppViewModel.batchAddTracksToPlaylist(targetPlaylistId: String, tracks: List<Track>) {
    val target = _uiState.value.playlists.firstOrNull { it.id == targetPlaylistId } ?: return
    val s = _uiState.value.strings
    val existing = target.tracks.map { it.id }.toSet()
    val fresh = tracks.filterNot { it.id in existing }.distinctBy { it.id }
    if (fresh.isEmpty()) {
        notifyStatus(s.t("השירים שנבחרו כבר קיימים ב-\"${target.name}\"", "Selected songs are already in \"${target.name}\""))
        return
    }
    updateOpenedAndSavedPlaylist(target.copy(tracks = target.tracks + fresh, coverUrl = target.coverUrl.ifBlank { fresh.first().artworkUrl }))
    notifyStatus(s.t("נוספו ${fresh.size} שירים ל-\"${target.name}\"", "Added ${fresh.size} songs to \"${target.name}\""))
}

fun AppViewModel.enqueuePlaylist(playlist: Playlist, playNext: Boolean = false) {
    val st = _uiState.value
    val s = st.strings
    val playable = playlist.tracks.filter { st.settings.allowExplicit || !it.isExplicit }
        .filter { !st.settings.offlineMode || it.id in st.offlineTrackIds || it.source == StreamSource.LOCAL }
    if (playable.isEmpty()) {
        notifyStatus(s.t("אין שירים זמינים להוספה לתור", "No playable tracks to enqueue"))
        return
    }
    if (st.currentTrack == null || st.queue.isEmpty()) {
        playTrack(playable.first(), playable, sourcePlaylist = playlist)
        return
    }
    val curQueue = st.queue.toMutableList()
    val insertPos = if (playNext) (st.currentIndex + 1).coerceIn(0, curQueue.size) else curQueue.size
    curQueue.addAll(insertPos, playable)
    _uiState.update { it.copy(queue = curQueue) }
    notifyStatus(
        if (playNext) s.t("${playable.size} שירים מ-\"${playlist.name}\" הוגדרו להשמעה הבאה", "${playable.size} songs from \"${playlist.name}\" will play next")
        else s.t("${playable.size} שירים מ-\"${playlist.name}\" נוספו לסוף התור", "Added ${playable.size} songs from \"${playlist.name}\" to queue")
    )
}

fun AppViewModel.startPlaylistRadio(playlist: Playlist) {
    val st = _uiState.value
    val s = st.strings
    if (st.settings.offlineMode) {
        notifyStatus(s.t("רדיו לפלייליסט דורש חיבור לאינטרנט", "Playlist Radio requires internet"))
        return
    }
    if (playlist.tracks.isEmpty()) {
        notifyStatus(s.t("הפלייליסט ריק — הוסף שירים קודם", "Playlist is empty — add songs first"))
        return
    }
    notifyStatus(s.t("בונה תחנת רדיו לפי \"${playlist.name}\"...", "Starting radio based on \"${playlist.name}\"..."))
    viewModelScope.launch {
        val hiddenAll = st.hiddenTrackIds + st.snoozedTracks.keys
        val recs = runCatching {
            repo.fetchPlaylistSmartRecommendations(
                playlist = playlist,
                settings = _uiState.value.settings,
                excludedArtists = st.excludedArtistsFromTaste,
                hiddenTrackIds = hiddenAll,
                maxResults = 25
            )
        }.getOrDefault(emptyList())
        val finalRadio = (recs + playlist.tracks.shuffled().take(5)).distinctBy { it.id }
        if (finalRadio.isEmpty()) {
            notifyStatus(s.t("לא נמצאו שירים לתחנת הרדיו", "No radio tracks found"))
            return@launch
        }
        playTrack(finalRadio.first(), finalRadio)
        _uiState.update { it.copy(showNowPlaying = true, statusMessage = s.t("רדיו \"${playlist.name}\" פועל (${finalRadio.size} שירים)", "\"${playlist.name}\" Radio (${finalRadio.size} tracks)")) }
    }
}

fun AppViewModel.openAlbumForTrack(track: Track) {
    val st = _uiState.value
    val s = st.strings
    val albumTitle = track.album.trim().ifBlank { track.title.substringBefore(" (").substringBefore(" -").trim() }
    val artistName = track.artist.trim()
    val albumPlId = "MPRE_trk_${track.id}"

    // Local / Offline fast path: gather any saved/local tracks sharing the same album
    val localMatches = (st.localAudioTracks + st.likedTracks + st.recentTracks)
        .distinctBy { it.id }
        .filter { track.album.isNotBlank() && it.album.equals(track.album, ignoreCase = true) }

    val initialTracks = if (localMatches.size >= 2 || st.settings.offlineMode || track.source == StreamSource.LOCAL) {
        localMatches.ifEmpty { listOf(track) }
    } else emptyList()

    val placeholder = Playlist(
        id = albumPlId,
        name = albumTitle,
        creator = artistName.ifBlank { "Album" },
        description = s.t("אלבום • $artistName", "Album • $artistName"),
        coverUrl = track.artworkUrl,
        tracks = initialTracks,
        isRemote = true
    )
    _uiState.update {
        it.copy(
            showNowPlaying = false,
            trackForOptions = null,
            isLoadingPlaylist = initialTracks.isEmpty() && !st.settings.offlineMode,
            openedArtist = null,
            openedArtistProfile = null,
            openedCategoryHub = null,
            openedLiveEvent = null,
            openedPlaylist = placeholder
        )
    }
    if (st.settings.offlineMode || track.source == StreamSource.LOCAL) return

    viewModelScope.launch {
        val fetched = runCatching {
            repo.fetchAlbumTracksByTitleAndArtist(
                albumTitle = albumTitle,
                artistName = artistName,
                settings = _uiState.value.settings,
                fallbackCoverUrl = track.artworkUrl
            )
        }.getOrDefault(emptyList())
        val finalTracks = if (fetched.isNotEmpty()) fetched else (localMatches + listOf(track)).distinctBy { it.id }
        _uiState.update { cur ->
            val open = cur.openedPlaylist
            if (open != null && open.id == albumPlId) {
                cur.copy(isLoadingPlaylist = false, openedPlaylist = open.copy(tracks = finalTracks))
            } else cur.copy(isLoadingPlaylist = false)
        }
    }
}

fun AppViewModel.movePlaylistTrack(playlistId: String, from: Int, to: Int) {
    val pl = _uiState.value.playlists.firstOrNull { it.id == playlistId } ?: return
    val list = pl.tracks.toMutableList()
    if (from !in list.indices || to !in list.indices || from == to) return
    list.add(to, list.removeAt(from))
    savePlaylists(_uiState.value.playlists.map { if (it.id == playlistId) it.copy(tracks = list) else it })
}

fun AppViewModel.saveRemotePlaylistToLibrary(pl: Playlist) {
    val saved = pl.copy(id = UUID.randomUUID().toString(), isRemote = false)
    savePlaylists(listOf(saved) + _uiState.value.playlists)
    _uiState.update { it.copy(openedPlaylist = saved, statusMessage = it.strings.t("הפלייליסט נשמר בספרייה!", "Saved to your library!")) }
}

fun AppViewModel.createPlaylist(
    name: String,
    initialTracks: List<Track> = emptyList(),
    isCollaborative: Boolean = false,
    description: String = "",
    isPublic: Boolean = true,
    coverBgHex: Long? = null,
    coverMode: String = "AUTO",
    folderId: String? = null
) {
    val clean = name.trim()
    val s = _uiState.value.strings
    if (clean.isBlank()) { _uiState.update { it.copy(statusMessage = s.t("יש להזין שם לפלייליסט", "Enter a playlist name")) }; return }
    val pl = Playlist(
        name = clean,
        creator = effectiveJamName(),
        description = description.trim(),
        coverUrl = initialTracks.firstOrNull()?.artworkUrl ?: "",
        customCoverBgHex = coverBgHex,
        coverMode = coverMode,
        tracks = initialTracks,
        isPublic = isPublic,
        isCollaborative = isCollaborative,
        collaborators = if (isCollaborative) listOf(effectiveJamName()) else emptyList(),
        folderId = folderId
    )
    savePlaylists(listOf(pl) + _uiState.value.playlists)
    _uiState.update { it.copy(showCreateSheet = false, openedPlaylist = pl, selectedTab = MainTab.LIBRARY, statusMessage = s.t("הפלייליסט \"$clean\" נוצר", "Created \"$clean\"")) }
    if (coverMode == "ARTIST_ONLY" && initialTracks.isNotEmpty()) {
        fetchArtistCoverForPlaylist(pl.id, initialTracks.first().artist)
    } else if (_uiState.value.settings.aiGenerateCoversApi && !_uiState.value.settings.offlineMode && _uiState.value.settings.geminiApiKey.isNotBlank()) {
        generateAiCoverForPlaylist(pl.id, silent = true)
    }
}

fun AppViewModel.updatePlaylistCover(playlistId: String, bgHex: Long, titleText: String, sticker: String) {
    updatePlaylistCoverAdvanced(playlistId, bgHex, titleText, sticker, "AUTO", "")
}

fun AppViewModel.updatePlaylistCoverAdvanced(
    playlistId: String,
    bgHex: Long,
    titleText: String,
    sticker: String,
    coverMode: String,
    artistNameQuery: String = ""
) {
    val pl = _uiState.value.playlists.firstOrNull { it.id == playlistId } ?: return
    savePlaylists(_uiState.value.playlists.map {
        if (it.id == playlistId) it.copy(
            customCoverBgHex = bgHex,
            customCoverText = titleText,
            customCoverSticker = sticker,
            coverMode = coverMode,
            renderedCoverPath = if (coverMode == "AUTO" || coverMode == "COLLAGE" || coverMode == "ARTIST_ONLY") "" else it.renderedCoverPath
        ) else it
    })
    _uiState.update { it.copy(editingCoverPlaylistId = null, coverRefreshKey = it.coverRefreshKey + 1, statusMessage = it.strings.t("עטיפת הפלייליסט עודכנה!", "Cover art updated!")) }
    if (coverMode == "ARTIST_ONLY") {
        val targetArtist = artistNameQuery.trim().ifBlank { pl.tracks.firstOrNull()?.artist.orEmpty() }
        if (targetArtist.isNotBlank()) fetchArtistCoverForPlaylist(playlistId, targetArtist)
    }
}

fun AppViewModel.renderSpotifyPlaylistCover(
    playlistId: String,
    style: SpotifyCoverStyle,
    bgHex: Long,
    titleText: String,
    sticker: String = "",
    artistNameQuery: String = "",
    customLocalPhotoPath: String = ""
) {
    val pl = _uiState.value.playlists.firstOrNull { it.id == playlistId } ?: return
    val s = _uiState.value.strings
    if (_uiState.value.isGeneratingCover) return

    _uiState.update { it.copy(isGeneratingCover = true, statusMessage = s.t("מעצב עטיפה לפלייליסט...", "Designing playlist cover...")) }
    viewModelScope.launch {
        val needsArtist = style == SpotifyCoverStyle.SPOTIFY_CLEAN ||
            style == SpotifyCoverStyle.CUTOUT_MIX ||
            style == SpotifyCoverStyle.DUOTONE_POP ||
            style == SpotifyCoverStyle.EDITORIAL_HALO ||
            style == SpotifyCoverStyle.CLEAN_PHOTO ||
            style == SpotifyCoverStyle.VINYL_CLASSIC ||
            style == SpotifyCoverStyle.AURORA_GLOW ||
            style == SpotifyCoverStyle.NEON_POSTER

        val targetArtist = artistNameQuery.trim().ifBlank { pl.tracks.firstOrNull()?.artist.orEmpty() }
        var photoUrl = ""
        if (needsArtist) {
            photoUrl = when {
                customLocalPhotoPath.isNotBlank() -> customLocalPhotoPath
                artistNameQuery.isNotBlank() && !_uiState.value.settings.offlineMode ->
                    runCatching { repo.fetchArtistPhotoUrl(artistNameQuery.trim()) }.getOrDefault("")
                pl.artistCoverUrl.isNotBlank() -> pl.artistCoverUrl
                targetArtist.isNotBlank() && !_uiState.value.settings.offlineMode ->
                    runCatching { repo.fetchArtistPhotoUrl(targetArtist) }.getOrDefault("")
                else -> ""
            }.ifBlank { pl.coverUrl.ifBlank { pl.tracks.firstOrNull()?.artworkUrl.orEmpty() } }
        }

        val displayTitle = titleText.trim().ifBlank { pl.name }
        val file = SpotifyCoverEngine.renderAndSaveSpotifyCover(
            context = getApplication(),
            playlistId = playlistId,
            playlistTitle = displayTitle,
            artistImageUrl = photoUrl,
            style = style,
            accentColorHex = bgHex,
            sticker = sticker
        )

        if (file != null) {
            PlaylistProCoverStore.deleteSavedProCover(getApplication(), playlistId)
            savePlaylists(_uiState.value.playlists.map {
                if (it.id == playlistId) it.copy(
                    customCoverBgHex = bgHex,
                    customCoverText = titleText,
                    customCoverSticker = sticker,
                    coverMode = style.id,
                    coverStyleId = style.id,
                    artistCoverUrl = photoUrl.ifBlank { it.artistCoverUrl },
                    renderedCoverPath = file.absolutePath
                ) else it
            })
            _uiState.update {
                it.copy(
                    isGeneratingCover = false,
                    editingCoverPlaylistId = null,
                    coverRefreshKey = it.coverRefreshKey + 1,
                    statusMessage = s.t("עטיפה מעוצבת נשמרה!", "Styled cover saved!")
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    isGeneratingCover = false,
                    statusMessage = s.t("לא הצלחנו לעצב את העטיפה — נסה סגנון אחר", "Could not render cover — try another style")
                )
            }
        }
    }
}

fun AppViewModel.generateAiCoverForPlaylist(playlistId: String, customPromptHint: String = "", silent: Boolean = false) {
    val pl = _uiState.value.playlists.firstOrNull { it.id == playlistId } ?: return
    val st = _uiState.value
    val s = st.strings
    if (st.settings.offlineMode) {
        if (!silent) _uiState.update { it.copy(statusMessage = s.t("יצירת עטיפת AI דורשת אינטרנט", "AI Cover generation requires internet")) }
        return
    }
    if (st.isGeneratingCover && !silent) return

    if (!silent) {
        _uiState.update { it.copy(isGeneratingCover = true, statusMessage = s.t("יוצר עטיפת פלייליסט מה-AI API...", "Generating cover from AI API...")) }
    }
    viewModelScope.launch {
        val mainArtist = pl.tracks.firstOrNull()?.artist.orEmpty()
        val artistPhoto = pl.artistCoverUrl.ifBlank {
            if (mainArtist.isNotBlank()) runCatching { repo.fetchArtistPhotoUrl(mainArtist) }.getOrDefault("") else ""
        }.ifBlank { pl.coverUrl }

        val (file, note) = SpotifyCoverEngine.generateCoverViaAiApi(
            context = getApplication(),
            playlistId = playlistId,
            playlistTitle = pl.customCoverText.ifBlank { pl.name },
            description = customPromptHint.ifBlank { pl.description.ifBlank { pl.aiSeedPrompt } },
            artistHint = mainArtist,
            artistImageUrl = artistPhoto,
            settings = _uiState.value.settings
        )

        if (file != null) {
            PlaylistProCoverStore.deleteSavedProCover(getApplication(), playlistId)
            savePlaylists(_uiState.value.playlists.map {
                if (it.id == playlistId) it.copy(
                    coverMode = SpotifyCoverStyle.AI_API.id,
                    coverStyleId = SpotifyCoverStyle.AI_API.id,
                    artistCoverUrl = artistPhoto.ifBlank { it.artistCoverUrl },
                    renderedCoverPath = file.absolutePath
                ) else it
            })
            _uiState.update {
                it.copy(
                    isGeneratingCover = false,
                    editingCoverPlaylistId = if (silent) it.editingCoverPlaylistId else null,
                    coverRefreshKey = it.coverRefreshKey + 1,
                    statusMessage = if (silent) it.statusMessage else (note ?: s.t("עטיפת ה-AI נוצרה ונשמרה!", "AI cover generated & saved!"))
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    isGeneratingCover = false,
                    statusMessage = if (silent) it.statusMessage else (note ?: s.t("יצירת תמונת AI נכשלה", "AI cover generation failed"))
                )
            }
        }
    }
}

fun AppViewModel.resetPlaylistCoverToAuto(playlistId: String) {
    SpotifyCoverEngine.deleteSavedCover(getApplication(), playlistId)
    PlaylistProCoverStore.deleteSavedProCover(getApplication(), playlistId)
    savePlaylists(_uiState.value.playlists.map {
        if (it.id == playlistId) it.copy(
            customCoverBgHex = null,
            customCoverText = "",
            customCoverSticker = "",
            coverMode = "AUTO",
            coverStyleId = SpotifyCoverStyle.SPOTIFY_CLEAN.id,
            renderedCoverPath = ""
        ) else it
    })
    _uiState.update {
        it.copy(
            editingCoverPlaylistId = null,
            coverRefreshKey = it.coverRefreshKey + 1,
            statusMessage = it.strings.t("העטיפה אופסה לברירת מחדל", "Cover reset to default")
        )
    }
}

fun AppViewModel.fetchArtistCoverForPlaylist(playlistId: String, artistName: String) {
    if (artistName.isBlank() || _uiState.value.settings.offlineMode) return
    viewModelScope.launch {
        val photoUrl = repo.fetchArtistPhotoUrl(artistName)
        if (photoUrl.isNotBlank()) {
            savePlaylists(_uiState.value.playlists.map {
                if (it.id == playlistId) it.copy(artistCoverUrl = photoUrl, coverMode = "ARTIST_ONLY", renderedCoverPath = "") else it
            })
        }
    }
}

private fun AppViewModel.saveFolders(updated: List<PlaylistFolder>) {
    prefs.edit().putString("folders", AppStatePersistence.encodeFolders(updated)).apply()
    _uiState.update { it.copy(folders = updated) }
}

fun AppViewModel.createFolder(
    name: String,
    colorHex: Long = 0xFF1DB954L,
    iconKey: String = "FOLDER",
    parentFolderId: String? = null,
    initialPlaylistIds: Set<String> = emptySet()
) {
    val clean = name.trim()
    if (clean.isBlank()) return
    val validParent = parentFolderId?.takeIf { pid -> _uiState.value.folders.any { it.id == pid } }
    val newFolder = PlaylistFolder(
        name = clean,
        parentFolderId = validParent,
        colorHex = colorHex,
        iconKey = iconKey.ifBlank { "FOLDER" },
        isPinned = false,
        createdAt = System.currentTimeMillis()
    )
    val updated = listOf(newFolder) + _uiState.value.folders
    prefs.edit().putString("folders", AppStatePersistence.encodeFolders(updated)).apply()
    if (initialPlaylistIds.isNotEmpty()) {
        savePlaylists(_uiState.value.playlists.map { pl ->
            if (pl.id in initialPlaylistIds) pl.copy(folderId = newFolder.id) else pl
        })
    }
    _uiState.update {
        it.copy(
            folders = updated,
            showCreateSheet = false,
            statusMessage = it.strings.t("התיקייה \"$clean\" נוצרה", "Folder \"$clean\" created")
        )
    }
}

fun AppViewModel.updateFolder(
    folderId: String,
    newName: String,
    colorHex: Long,
    iconKey: String
) {
    val clean = newName.trim()
    if (clean.isBlank()) return
    val updated = _uiState.value.folders.map { f ->
        if (f.id == folderId) f.copy(name = clean, colorHex = colorHex, iconKey = iconKey.ifBlank { "FOLDER" }) else f
    }
    saveFolders(updated)
    _uiState.update { it.copy(statusMessage = it.strings.t("התיקייה עודכנה", "Folder updated")) }
}

fun AppViewModel.togglePinFolder(folderId: String) {
    val target = _uiState.value.folders.firstOrNull { it.id == folderId } ?: return
    val updated = _uiState.value.folders.map { f ->
        if (f.id == folderId) f.copy(isPinned = !f.isPinned) else f
    }
    saveFolders(updated)
    val s = _uiState.value.strings
    _uiState.update {
        it.copy(statusMessage = if (!target.isPinned) s.t("התיקייה ננעצה לראש הספרייה", "Folder pinned to top") else s.t("נעיצת התיקייה הוסרה", "Folder unpinned"))
    }
}

fun AppViewModel.collectFolderDescendantIds(folderId: String, folders: List<PlaylistFolder> = _uiState.value.folders): Set<String> {
    val result = LinkedHashSet<String>()
    val queue = ArrayDeque<String>()
    queue.add(folderId)
    while (queue.isNotEmpty()) {
        val cur = queue.removeFirst()
        if (result.add(cur)) {
            folders.filter { it.parentFolderId == cur }.forEach { child -> queue.add(child.id) }
        }
    }
    return result
}

fun AppViewModel.moveFolderToParent(folderId: String, newParentId: String?) {
    val folders = _uiState.value.folders
    val target = folders.firstOrNull { it.id == folderId } ?: return
    val descendants = collectFolderDescendantIds(folderId, folders)
    if (newParentId != null && newParentId in descendants) {
        val s = _uiState.value.strings
        _uiState.update { it.copy(statusMessage = s.t("לא ניתן להעביר תיקייה לתוך עצמה", "Cannot move a folder inside itself")) }
        return
    }
    if (target.parentFolderId == newParentId) return
    val updated = folders.map { f -> if (f.id == folderId) f.copy(parentFolderId = newParentId) else f }
    saveFolders(updated)
    val s = _uiState.value.strings
    _uiState.update { it.copy(statusMessage = s.t("מיקום התיקייה עודכן", "Folder moved")) }
}

fun AppViewModel.navigateFolderUp() {
    val curId = _uiState.value.selectedFolderId ?: return
    val parentId = _uiState.value.folders.firstOrNull { it.id == curId }?.parentFolderId
    _uiState.update { it.copy(selectedFolderId = parentId) }
}

fun AppViewModel.deleteFolder(folderId: String, deleteContainedPlaylists: Boolean = false) {
    val curFolders = _uiState.value.folders
    val target = curFolders.firstOrNull { it.id == folderId }
    val parentId = target?.parentFolderId
    val updatedFolders = curFolders
        .filterNot { it.id == folderId }
        .map { f -> if (f.parentFolderId == folderId) f.copy(parentFolderId = parentId) else f }
    prefs.edit().putString("folders", AppStatePersistence.encodeFolders(updatedFolders)).apply()

    val curPlaylists = _uiState.value.playlists
    if (deleteContainedPlaylists) {
        val toRemove = curPlaylists.filter { it.folderId == folderId }
        val kept = curPlaylists.filterNot { it.folderId == folderId }
        val deletedRecs = (toRemove.map { DeletedPlaylistRecord(it.copy(folderId = null)) } + _uiState.value.deletedPlaylists).take(30)
        prefs.edit().putString("deleted_playlists", AppStatePersistence.encodeDeletedPlaylists(deletedRecs)).apply()
        savePlaylists(kept)
        _uiState.update {
            it.copy(
                folders = updatedFolders,
                deletedPlaylists = deletedRecs,
                selectedFolderId = if (it.selectedFolderId == folderId) parentId else it.selectedFolderId,
                statusMessage = it.strings.t("התיקייה והפלייליסטים שבה הועברו לסל השחזור", "Folder & playlists moved to Recover")
            )
        }
    } else {
        savePlaylists(curPlaylists.map { if (it.folderId == folderId) it.copy(folderId = parentId) else it })
        _uiState.update {
            it.copy(
                folders = updatedFolders,
                selectedFolderId = if (it.selectedFolderId == folderId) parentId else it.selectedFolderId,
                statusMessage = it.strings.t("התיקייה נמחקה (הפלייליסטים נשמרו בספרייה)", "Folder deleted (playlists kept in Library)")
            )
        }
    }
}

fun AppViewModel.assignPlaylistToFolder(playlistId: String, folderId: String?) {
    savePlaylists(_uiState.value.playlists.map { if (it.id == playlistId) it.copy(folderId = folderId) else it })
    _uiState.update { it.copy(statusMessage = it.strings.t("התיקייה עודכנה", "Folder updated")) }
}

fun AppViewModel.batchAssignPlaylistsToFolder(selectedPlaylistIds: Set<String>, folderId: String) {
    val updated = _uiState.value.playlists.map { pl ->
        when {
            pl.id in selectedPlaylistIds -> pl.copy(folderId = folderId)
            pl.folderId == folderId -> pl.copy(folderId = null)
            else -> pl
        }
    }
    savePlaylists(updated)
    val s = _uiState.value.strings
    _uiState.update { it.copy(statusMessage = s.t("תוכן התיקייה עודכן (${selectedPlaylistIds.size} פלייליסטים)", "Folder updated (${selectedPlaylistIds.size} playlists)")) }
}

fun AppViewModel.collectAllTracksInFolder(folderId: String): List<Track> {
    val st = _uiState.value
    val ids = collectFolderDescendantIds(folderId, st.folders)
    return st.playlists
        .filter { it.folderId in ids }
        .flatMap { it.tracks }
        .distinctBy { it.id }
        .filter { st.settings.allowExplicit || !it.isExplicit }
        .filter { !st.settings.offlineMode || it.id in st.offlineTrackIds || it.source == StreamSource.LOCAL }
}

fun AppViewModel.playAllInFolder(folderId: String, shuffle: Boolean = false) {
    val st = _uiState.value
    val s = st.strings
    val folderName = st.folders.firstOrNull { it.id == folderId }?.name.orEmpty()
    val tracks = collectAllTracksInFolder(folderId)
    if (tracks.isEmpty()) {
        notifyStatus(s.t("אין שירים זמינים להשמעה בתיקייה זו", "No playable songs in this folder"))
        return
    }
    val ordered = if (shuffle) tracks.shuffled() else tracks
    playTrack(ordered.first(), ordered)
    notifyStatus(
        if (shuffle) s.t("מערבב ${ordered.size} שירים מתוך \"$folderName\"", "Shuffling ${ordered.size} songs from \"$folderName\"")
        else s.t("מנגן ${ordered.size} שירים מתוך \"$folderName\"", "Playing ${ordered.size} songs from \"$folderName\"")
    )
}

fun AppViewModel.downloadAllInFolder(folderId: String) {
    val st = _uiState.value
    val s = st.strings
    val folderName = st.folders.firstOrNull { it.id == folderId }?.name ?: "Folder"
    val ids = collectFolderDescendantIds(folderId, st.folders)
    val tracks = st.playlists
        .filter { it.folderId in ids }
        .flatMap { it.tracks }
        .distinctBy { it.id }
        .filter { it.source != StreamSource.LOCAL }
    if (tracks.isEmpty()) {
        notifyStatus(s.t("אין שירים להורדה בתיקייה זו", "No songs to download in this folder"))
        return
    }
    val virtualPl = Playlist(
        id = "folder_dl_$folderId",
        name = folderName,
        creator = "OmniBeat",
        tracks = tracks
    )
    downloadEntirePlaylist(virtualPl)
}

fun AppViewModel.togglePinPlaylist(playlistId: String) {
    val cur = _uiState.value.playlists
    val target = cur.firstOrNull { it.id == playlistId } ?: return
    val s = _uiState.value.strings
    if (!target.isPinned && cur.count { it.isPinned } >= 4) {
        _uiState.update { it.copy(statusMessage = s.t("ניתן לנעוץ עד 4 פלייליסטים", "You can pin up to 4 playlists")) }
        return
    }
    savePlaylists(cur.map { if (it.id == playlistId) it.copy(isPinned = !it.isPinned) else it })
    _uiState.update { it.copy(statusMessage = if (!target.isPinned) s.t("ננעץ לראש הספרייה", "Pinned to top") else s.t("הוסרה הנעיצה", "Unpinned")) }
}

fun AppViewModel.togglePlaylistFlag(playlistId: String, flag: String) {
    val s = _uiState.value.strings
    var msg = ""
    val updated = _uiState.value.playlists.map { pl ->
        if (pl.id != playlistId) pl else when (flag) {
            "public" -> { msg = if (!pl.isPublic) s.t("הפלייליסט הפך לציבורי", "Playlist is now Public") else s.t("הפלייליסט הפך לפרטי", "Playlist is now Private"); pl.copy(isPublic = !pl.isPublic) }
            "collab" -> { msg = if (!pl.isCollaborative) s.t("מצב שיתופי הופעל", "Collaborative mode ON") else s.t("מצב שיתופי כובה", "Collaborative mode OFF"); pl.copy(isCollaborative = !pl.isCollaborative) }
            "taste" -> { msg = if (!pl.excludeFromTaste) s.t("הוחרג מפרופיל הטעם", "Excluded from taste profile") else s.t("הוחזר לפרופיל הטעם", "Included in taste profile"); pl.copy(excludeFromTaste = !pl.excludeFromTaste) }
            "mix" -> { msg = if (!pl.isMixedMode) s.t("מעברי Mix הופעלו", "Mix transitions ON") else s.t("מעברי Mix כובו", "Mix transitions OFF"); pl.copy(isMixedMode = !pl.isMixedMode) }
            else -> pl
        }
    }
    savePlaylists(updated)
    if (msg.isNotBlank()) _uiState.update { it.copy(statusMessage = msg) }
}

fun AppViewModel.syncTrackPlaylists(selectedPlaylistIds: Set<String>, track: Track) {
    val updated = _uiState.value.playlists.map { pl ->
        val shouldHave = pl.id in selectedPlaylistIds
        val hasNow = pl.tracks.any { it.id == track.id }
        when {
            shouldHave && !hasNow -> pl.copy(tracks = pl.tracks + track, coverUrl = pl.coverUrl.ifBlank { track.artworkUrl })
            !shouldHave && hasNow -> pl.copy(tracks = pl.tracks.filterNot { it.id == track.id })
            else -> pl
        }
    }
    savePlaylists(updated)
    _uiState.update { it.copy(trackForOptions = null, statusMessage = it.strings.t("הפלייליסטים עודכנו (${selectedPlaylistIds.size})", "Playlists updated (${selectedPlaylistIds.size})")) }
}

fun AppViewModel.removeTrackFromPlaylist(playlistId: String, trackId: String) {
    savePlaylists(_uiState.value.playlists.map { pl -> if (pl.id == playlistId) pl.copy(tracks = pl.tracks.filterNot { it.id == trackId }) else pl })
    _uiState.update { it.copy(statusMessage = it.strings.t("השיר הוסר מהפלייליסט", "Track removed")) }
}

fun AppViewModel.deletePlaylist(playlistId: String) {
    val target = _uiState.value.playlists.firstOrNull { it.id == playlistId } ?: return
    val newDeleted = (listOf(DeletedPlaylistRecord(target)) + _uiState.value.deletedPlaylists).take(15)
    prefs.edit().putString("deleted_playlists", AppStatePersistence.encodeDeletedPlaylists(newDeleted)).apply()
    if (activePlaylistContext?.id == playlistId) activePlaylistContext = null
    savePlaylists(_uiState.value.playlists.filterNot { it.id == playlistId })
    val prunedRecent = _uiState.value.recentPlaylists.filterNot { it.playlistId == playlistId }
    prefs.edit().putString("recent_playlists", AppStatePersistence.encodeRecentPlaylists(prunedRecent)).apply()
    _uiState.update { it.copy(deletedPlaylists = newDeleted, recentPlaylists = prunedRecent, openedPlaylist = null, statusMessage = it.strings.t("הפלייליסט נמחק (ניתן לשחזור)", "Playlist deleted (recoverable)")) }
}

fun AppViewModel.recoverDeletedPlaylist(record: DeletedPlaylistRecord) {
    val newDeleted = _uiState.value.deletedPlaylists.filterNot { it.playlist.id == record.playlist.id }
    prefs.edit().putString("deleted_playlists", AppStatePersistence.encodeDeletedPlaylists(newDeleted)).apply()
    savePlaylists(listOf(record.playlist) + _uiState.value.playlists)
    _uiState.update { it.copy(deletedPlaylists = newDeleted, statusMessage = it.strings.t("\"${record.playlist.name}\" שוחזר!", "Restored \"${record.playlist.name}\"!")) }
}

fun AppViewModel.importPlaylist(name: String, rawInput: String) {
    val s = _uiState.value.strings
    val trimmed = rawInput.trim()
    if (trimmed.isBlank()) { _uiState.update { it.copy(statusMessage = s.t("הדבק קישור פלייליסט (YouTube / OmniBeat / חיצוני) או רשימת שירים", "Paste a link or track list")) }; return }
    if (trimmed.contains("sonify:plshare:", true) || trimmed.contains("/plshare/", true) || trimmed.contains("plbundle", true) || trimmed.contains("plpart", true) || trimmed.contains("sonify:blend:", true) || trimmed.contains("/blend/", true) || trimmed.contains("sonify://", true)) {
        _uiState.update { it.copy(showImportSheet = false) }
        openSonifyCodeOrLink(trimmed)
        return
    }
    if (_uiState.value.settings.offlineMode) {
        _uiState.update { it.copy(statusMessage = s.t("ייבוא פלייליסט דורש חיבור לאינטרנט", "Playlist import requires internet")) }
        return
    }
    _uiState.update { it.copy(showImportSheet = false, isBuildingAiPlaylist = true, statusMessage = s.t("מייבא פלייליסט...", "Importing playlist...")) }
    viewModelScope.launch {
        val (detectedName, tracks) = repo.importPlaylistFromTextOrUrl(trimmed, _uiState.value.settings)
        if (tracks.isEmpty()) {
            _uiState.update { it.copy(isBuildingAiPlaylist = false, statusMessage = s.t("לא הצלחנו למצוא שירים — בדוק שהקישור ציבורי", "Could not import tracks — make sure link is public")) }
            return@launch
        }
        val finalName = name.trim().ifBlank { detectedName ?: s.t("פלייליסט מיובא", "Imported Playlist") }
        val pl = Playlist(name = finalName, creator = s.t("ייבוא", "Import"), coverUrl = tracks.first().artworkUrl, tracks = tracks)
        savePlaylists(listOf(pl) + _uiState.value.playlists)
        _uiState.update { it.copy(isBuildingAiPlaylist = false, openedPlaylist = pl, selectedTab = MainTab.LIBRARY, statusMessage = s.t("יובאו ${tracks.size} שירים ל-\"$finalName\"!", "Imported ${tracks.size} tracks!")) }
    }
}

// ---------- AI Playlist Studio & Strict-Style AI DJ ----------
fun AppViewModel.createAiPlaylist(config: AiPlaylistConfig) {
    val st = _uiState.value
    val s = st.strings
    if (st.isBuildingAiPlaylist) {
        _uiState.update { it.copy(statusMessage = s.t("ה-AI כבר בונה פלייליסט — המתן לסיום", "AI is already building a playlist")) }
        return
    }
    if (config.prompt.isBlank()) {
        _uiState.update { it.copy(statusMessage = s.t("תאר איזה פלייליסט תרצה", "Describe your playlist")) }
        return
    }
    if (st.settings.offlineMode) {
        _uiState.update { it.copy(statusMessage = s.t("יצירת פלייליסט ב-AI דורשת חיבור לאינטרנט", "AI Playlist requires internet")) }
        return
    }
    val intent = AiPlaylistPrompts.analyzeIntent(config, s.isEn)
    val countHint = if (config.autoCountByAi) {
        s.t("ה-AI בוחר את כמות השירים האידיאלית...", "AI choosing optimal track count...")
    } else {
        s.t("AI Studio בונה פלייליסט של ${config.targetCount} שירים...", "AI Studio building ${config.targetCount} tracks...")
    }
    _uiState.update { it.copy(showCreateSheet = false, isBuildingAiPlaylist = true, statusMessage = countHint) }

    viewModelScope.launch {
        try {
            val snap = _uiState.value
            val excludedTrackIds = snap.hiddenTrackIds + snap.snoozedTracks.keys
            val built = repo.buildAiPlaylistRich(
                config = config,
                settings = snap.settings,
                likedContext = snap.likedTracks,
                excludeTrackIds = excludedTrackIds,
                excludedArtists = snap.excludedArtistsFromTaste
            )
            val title = built.title
            val tracks = built.tracks
            if (tracks.isEmpty()) {
                val emptyMsg = built.fallbackNote?.takeIf { it.isNotBlank() }
                    ?: s.t("לא נמצאו שירים — נסה תיאור אחר", "No tracks found — try another prompt")
                _uiState.update { it.copy(statusMessage = emptyMsg) }
                return@launch
            }
            val mainArtist = tracks.firstOrNull()?.artist.orEmpty()
            val artPhoto = if (mainArtist.isNotBlank()) runCatching { repo.fetchArtistPhotoUrl(mainArtist) }.getOrDefault("") else ""
            val cleanPromptForMeta = intent.coreSearchPrompt.ifBlank { config.prompt.trim() }
            val pl = Playlist(
                name = title,
                creator = if (built.poweredByAi) "AI Studio" else s.t("מנוע חכם", "Smart Studio"),
                description = built.subtitle.ifBlank { "$cleanPromptForMeta • ${config.energyPref} • ${config.eraPref}" },
                coverUrl = tracks.first().artworkUrl,
                artistCoverUrl = artPhoto,
                tracks = tracks,
                aiSeedPrompt = cleanPromptForMeta,
                aiStyleTag = built.styleTag.ifBlank { "MIX" }
            )
            savePlaylists(listOf(pl) + _uiState.value.playlists)
            val doneMsg = when {
                built.poweredByAi -> s.t("AI Studio בנה \"$title\" (${tracks.size} שירים)!", "AI Studio built \"$title\" (${tracks.size} tracks)!")
                !built.fallbackNote.isNullOrBlank() -> s.t("נבנה \"$title\" (${tracks.size} שירים) • ${built.fallbackNote}", "Built \"$title\" (${tracks.size} tracks) • ${built.fallbackNote}")
                else -> s.t("נבנה פלייליסט \"$title\" (${tracks.size} שירים)!", "Built \"$title\" (${tracks.size} tracks)!")
            }
            _uiState.update { it.copy(openedPlaylist = pl, selectedTab = MainTab.LIBRARY, statusMessage = doneMsg) }
            playTrack(tracks.first(), tracks, sourcePlaylist = pl)

            val curSettings = _uiState.value.settings
            if (curSettings.aiGenerateCoversApi && curSettings.geminiApiKey.isNotBlank()) {
                generateAiCoverForPlaylist(pl.id, customPromptHint = cleanPromptForMeta, silent = true)
            } else if (curSettings.playlistCoverStyle == PlaylistCoverStyleMode.ARTIST_CUTOUT) {
                val palettePool = listOf(0xFFE8115B, 0xFF1DB954, 0xFF0D73EC, 0xFF8D67AB, 0xFFBC5900, 0xFF007A5E)
                val accent = palettePool[abs(title.hashCode()) % palettePool.size]
                renderSpotifyPlaylistCover(
                    playlistId = pl.id,
                    style = if (artPhoto.isNotBlank()) SpotifyCoverStyle.CUTOUT_MIX else SpotifyCoverStyle.DIAGONAL_STRIPES,
                    bgHex = accent,
                    titleText = title,
                    artistNameQuery = mainArtist
                )
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            _uiState.update { it.copy(statusMessage = s.t("שגיאה בבניית הפלייליסט — נסה שוב", "Error building playlist — please retry")) }
        } finally {
            _uiState.update { it.copy(isBuildingAiPlaylist = false) }
        }
    }
}

fun AppViewModel.startAiDj() {
    _uiState.update { it.copy(showCreateSheet = false, showDjStudioSheet = true) }
}

private fun AppViewModel.recordDjOpener(trackId: String) {
    recentDjOpenerIds.remove(trackId)
    recentDjOpenerIds.addLast(trackId)
    while (recentDjOpenerIds.size > 8) recentDjOpenerIds.removeFirst()
}

private fun ensureFreshDjOpener(tracks: List<Track>, avoidIds: Set<String>): List<Track> {
    if (tracks.size <= 1) return tracks
    val freshIdx = tracks.indexOfFirst { it.id !in avoidIds }
    if (freshIdx <= 0) return tracks
    val mutable = tracks.toMutableList()
    val chosen = mutable.removeAt(freshIdx)
    mutable.add(0, chosen)
    return mutable
}

fun AppViewModel.launchAiDj(config: AiDjConfig) {
    val st = _uiState.value
    val s = st.strings
    val updatedSettings = st.settings.copy(
        djIntroVoice = config.speakAtStart,
        djBetweenTracksVoice = config.speakBetweenTracks,
        djVoiceEnabled = config.speakAtStart || config.speakBetweenTracks
    )
    updateSettings(updatedSettings)

    val chosenPrompt = config.customPrompt.trim().ifBlank { config.styleName.trim() }
    val isMyTasteMode = chosenPrompt.isBlank() ||
        chosenPrompt.equals("הטעם האישי שלי", true) ||
        chosenPrompt.equals("My Taste", true)
    val styleLabel = config.styleName.trim().ifBlank { config.customPrompt.trim().take(24) }.ifBlank { s.t("סט אישי", "Personal Mix") }
    val avoidOpenerIds = (recentDjOpenerIds + listOfNotNull(st.currentTrack?.id)).toSet()

    _uiState.update {
        it.copy(
            showDjStudioSheet = false,
            showCreateSheet = false,
            isAiDjActive = true,
            activeDjStyleLabel = styleLabel,
            statusMessage = "AI DJ • ${s.t("בונה סט: $styleLabel...", "Curating $styleLabel...")}"
        )
    }

    viewModelScope.launch {
        val rawMix = if (st.settings.offlineMode) {
            (collectAllOfflineTracks(st) + st.localAudioTracks)
                .distinctBy { it.id }
                .shuffled()
        } else if (!isMyTasteMode) {
            val (_, built) = repo.buildAiPlaylist(
                config = AiPlaylistConfig(prompt = chosenPrompt, targetCount = 25),
                settings = updatedSettings,
                likedContext = emptyList(),
                strictStyle = true,
                excludeTrackIds = avoidOpenerIds + st.hiddenTrackIds + st.snoozedTracks.keys,
                excludedArtists = st.excludedArtistsFromTaste
            )
            built.ifEmpty {
                repo.searchTracks(chosenPrompt, updatedSettings, maxResults = 25)
            }.filterNot { isTrackHiddenOrSnoozed(it.id) }.distinctBy { it.id }.shuffled()
        } else {
            val appCtx = getApplication<Application>()
            val likedIds = st.likedTracks.map { it.id }.toSet()
            val skippedIds = PersonalTasteAiEngine.getFrequentlySkippedTrackIds(appCtx, likedIds)
            val demotedArtists = PersonalTasteAiEngine.getDemotedArtistsToAvoid(appCtx, st.followedArtists)
            val rankedTasteArtists = PersonalTasteAiEngine.computeRankedTasteArtists(
                context = appCtx,
                likedTracks = st.likedTracks,
                recentTracks = st.recentTracks,
                followedArtists = st.followedArtists,
                stats = st.stats,
                excludedArtists = st.excludedArtistsFromTaste
            ).map { it.name }
            val randomSeedArtist = rankedTasteArtists.take(6).shuffled().firstOrNull()
            val seedTrackId = st.likedTracks.firstOrNull { trk ->
                randomSeedArtist != null && trk.artist.contains(randomSeedArtist, true) && trk.id.length == 11
            }?.id
            val freshRadio = if (randomSeedArtist != null) {
                repo.fetchArtistRadioMixTracks(
                    artistName = randomSeedArtist,
                    seedTrackId = seedTrackId,
                    settings = updatedSettings,
                    excludedArtists = st.excludedArtistsFromTaste,
                    hiddenTrackIds = skippedIds + st.hiddenTrackIds + st.snoozedTracks.keys,
                    maxResults = 18
                )
            } else {
                repo.searchTracks("להיטים ישראליים 2026", updatedSettings, maxResults = 18)
            }
            val liveCommunity = if (st.communityTasteTracks.size >= 8) {
                st.communityTasteTracks
            } else {
                runCatching {
                    repo.fetchCommunityTasteRecommendations(
                        likedTracks = st.likedTracks,
                        recentTracks = st.recentTracks,
                        followedArtists = st.followedArtists,
                        stats = st.stats,
                        excludedArtists = st.excludedArtistsFromTaste,
                        hiddenTrackIds = st.hiddenTrackIds + st.snoozedTracks.keys,
                        settings = updatedSettings,
                        maxResults = 16
                    )
                }.getOrDefault(emptyList())
            }
            val trueRecentFavs = st.recentTracks.filter { t ->
                PersonalTasteAiEngine.computeTrackAffinityScore(appCtx, t, likedIds, st.stats.trackPlayCounts[t.id] ?: 0) >= 7.0f
            }
            val combined = (liveCommunity.shuffled().take(12) + freshRadio + st.likedTracks.shuffled().take(8) + trueRecentFavs.shuffled().take(5) + st.trendingSongs.shuffled().take(6))
                .filterNot { trk ->
                    isTrackHiddenOrSnoozed(trk.id) ||
                        trk.id in skippedIds ||
                        st.excludedArtistsFromTaste.any { ex -> trk.artist.contains(ex, true) } ||
                        demotedArtists.any { da -> trk.artist.contains(da, true) }
                }
                .distinctBy { it.id }
            repo.interleaveTracksByArtist(combined.shuffled(), maxPerArtist = 2, topWindowSinglePerArtist = 8).take(30)
        }

        if (rawMix.isEmpty()) {
            _uiState.update { it.copy(isAiDjActive = false, statusMessage = s.t("לא נמצאו שירים לסגנון שנבחר", "No tracks found for this style")) }
            return@launch
        }

        val finalMix = ensureFreshDjOpener(rawMix, avoidOpenerIds)
        val first = finalMix.first()
        recordDjOpener(first.id)

        playTrack(first, finalMix, keepDjActive = true)
        _uiState.update { it.copy(showNowPlaying = true, isAiDjActive = true, activeDjStyleLabel = styleLabel) }

        if (config.speakAtStart) {
            val intro = if (s.isEn) "Hey! I'm your OmniBeat DJ with a $styleLabel set. Kicking off with ${first.title} by ${first.artist}."
            else "היי! כאן הדי ג'יי של OmniBeat עם סט $styleLabel. מתחילים עם ${first.title} של ${first.artist}."
            audioEngine.speakDjAnnouncement(intro, s.isEn, forceAllow = true)
        }
    }
}

fun AppViewModel.switchAiDjVibe() {
    val vibes = listOf(
        Triple("אנרגיה ואימון", "High Energy & Workout", "gym workout high energy hits"),
        Triple("צ'יל ורוגע", "Chill & Relax", "chill lofi r&b vibes"),
        Triple("להיטים ישראליים", "Israeli Hits", "להיטים ישראליים חדשים"),
        Triple("היפ הופ וראפ", "Hip-Hop & Rap", "hip hop rap bangers"),
        Triple("רוק קלאסי ומודרני", "Rock Essentials", "best rock songs")
    )
    val nextIdx = (_uiState.value.djVibeIndex + 1) % vibes.size
    val (heName, enName, q) = vibes[nextIdx]
    val s = _uiState.value.strings
    val label = if (s.isEn) enName else heName
    val avoidIds = (recentDjOpenerIds + listOfNotNull(_uiState.value.currentTrack?.id)).toSet()
    _uiState.update { it.copy(djVibeIndex = nextIdx, activeDjStyleLabel = label, statusMessage = "AI DJ • $label") }
    viewModelScope.launch {
        val rawTracks = repo.searchTracks(q, _uiState.value.settings, maxResults = 25)
            .filterNot { isTrackHiddenOrSnoozed(it.id) }
            .shuffled()
        if (rawTracks.isNotEmpty()) {
            val ordered = ensureFreshDjOpener(rawTracks, avoidIds)
            val first = ordered.first()
            recordDjOpener(first.id)
            playTrack(first, ordered, keepDjActive = true)
            if (_uiState.value.settings.djBetweenTracksVoice) {
                val line = if (s.isEn) "Switching the vibe to $enName. Up next, ${first.title}."
                else "מחליף אווירה ל$heName. השיר הבא הוא ${first.title}."
                audioEngine.speakDjAnnouncement(line, s.isEn, forceAllow = true)
            }
        }
    }
}


// ---------- Spotify Premium Plus Playlist Creators & Smart Duplicate-Guarded Add ----------
fun AppViewModel.addSingleTrackToPlaylistWithGuard(playlistId: String, track: Track) {
    val st = _uiState.value
    val s = st.strings
    val target = st.playlists.firstOrNull { it.id == playlistId } ?: return
    val dupGuard = SpotifyPremiumExtrasStore.ensureLoaded(getApplication()).duplicateTrackGuardEnabled
    if (dupGuard && target.tracks.any { it.id == track.id }) {
        notifyStatus(s.t("השיר כבר קיים ב-\"${target.name}\" (הגנת כפילויות)", "Already in \"${target.name}\" (Duplicate Guard)"))
        return
    }
    val updatedPl = target.copy(
        tracks = target.tracks + track,
        coverUrl = target.coverUrl.ifBlank { track.artworkUrl }
    )
    updateOpenedAndSavedPlaylist(updatedPl)
    notifyStatus(s.t("נוסף ל-\"${target.name}\"", "Added to \"${target.name}\""))
}

fun AppViewModel.saveFilteredLikedMoodAsPlaylist(mood: LikedMoodFilter, tracks: List<Track>) {
    val st = _uiState.value
    val s = st.strings
    if (tracks.isEmpty()) return
    val name = s.t("שירים שאהבתי • ${mood.labelHe}", "Liked Songs • ${mood.labelEn}")
    val pl = Playlist(
        name = name,
        creator = effectiveJamName(),
        description = s.t("נוצר אוטומטית ממסנן האווירה בשירים שאהבתי", "Created from Liked Songs Mood Filter"),
        coverUrl = tracks.first().artworkUrl,
        tracks = tracks.distinctBy { it.id }
    )
    savePlaylists(listOf(pl) + st.playlists)
    _uiState.update {
        it.copy(
            openedPlaylist = pl,
            statusMessage = s.t("נוצר פלייליסט \"$name\" (${pl.tracks.size} שירים)", "Created \"$name\" (${pl.tracks.size} tracks)")
        )
    }
}

fun AppViewModel.createTimeCapsulePlaylist() {
    val st = _uiState.value
    val s = st.strings
    val oldestLiked = st.likedTracks.reversed().filterNot { it.isPodcastOrAudiobook }
    val pool = (oldestLiked + st.recentTracks.reversed().filterNot { it.isPodcastOrAudiobook })
        .distinctBy { it.id }
        .take(30)
    if (pool.isEmpty()) {
        notifyStatus(s.t("אהוב או האזן לכמה שירים כדי ליצור קפסולת זמן", "Like or play a few songs first to build a Time Capsule"))
        return
    }
    val name = s.t("קפסולת הזמן שלך • Time Capsule", "Your Time Capsule")
    val pl = Playlist(
        name = name,
        creator = "OmniBeat Sound Capsule",
        description = s.t("השירים הראשונים והאהובים ביותר מהארכיון שלך", "Your earliest favorites & nostalgic classics"),
        coverUrl = pool.first().artworkUrl,
        customCoverBgHex = 0xFF3E4A89,
        tracks = pool,
        aiStyleTag = "CAPSULE"
    )
    savePlaylists(listOf(pl) + st.playlists)
    _uiState.update {
        it.copy(
            showSettings = false,
            openedPlaylist = pl,
            selectedTab = MainTab.LIBRARY,
            statusMessage = s.t("קפסולת הזמן נוצרה (${pool.size} שירים)!", "Time Capsule created (${pool.size} tracks)!")
        )
    }
}

fun AppViewModel.createForgottenGemsPlaylist() {
    val st = _uiState.value
    val s = st.strings
    val recentIds = st.recentTracks.take(25).map { it.id }.toSet()
    val forgotten = st.likedTracks
        .filterNot { it.isPodcastOrAudiobook || it.id in recentIds }
        .reversed()
        .take(30)
    val finalTracks = if (forgotten.size >= 3) forgotten else st.likedTracks.filterNot { it.isPodcastOrAudiobook }.reversed().take(25)
    if (finalTracks.isEmpty()) {
        notifyStatus(s.t("אין עדיין מספיק שירים שאהבת ליצירת שירים שנשכחו", "Not enough liked songs yet for Forgotten Gems"))
        return
    }
    val name = s.t("שירים שנשכחו • Forgotten Gems", "Forgotten Gems")
    val pl = Playlist(
        name = name,
        creator = "OmniBeat Sound Capsule",
        description = s.t("שירים שאהבת בעבר ולא שמעת לאחרונה", "Songs you loved before but haven't played lately"),
        coverUrl = finalTracks.first().artworkUrl,
        customCoverBgHex = 0xFF00695C,
        tracks = finalTracks,
        aiStyleTag = "GEMS"
    )
    savePlaylists(listOf(pl) + st.playlists)
    _uiState.update {
        it.copy(
            showSettings = false,
            openedPlaylist = pl,
            selectedTab = MainTab.LIBRARY,
            statusMessage = s.t("נוצר פלייליסט \"שירים שנשכחו\" (${finalTracks.size} שירים)!", "Forgotten Gems created (${finalTracks.size} tracks)!")
        )
    }
}


// ---------- Spotify Premium Ultra: Niche Mixes, Bottle Opener, Save Queue, Smart Offline & Single-Track Taste Exclusion ----------
fun AppViewModel.createNicheMixPlaylist(
    title: String,
    subtitle: String,
    query: String,
    accentHex: Long = 0xFF1DB954L
) {
    val st = _uiState.value
    val s = st.strings
    if (st.settings.offlineMode) {
        notifyStatus(s.t("מיקסי נישה דורשים חיבור לאינטרנט", "Niche Mixes require internet"))
        return
    }
    _uiState.update { it.copy(isBuildingAiPlaylist = true, statusMessage = s.t("בונה מיקס נישה: $title...", "Building Niche Mix: $title...")) }
    viewModelScope.launch {
        val found = runCatching {
            repo.searchTracks(query, _uiState.value.settings, maxResults = 28)
        }.getOrDefault(emptyList())
            .filterNot { it.isPodcastOrAudiobook || isTrackHiddenOrSnoozed(it.id) }
            .distinctBy { it.id }
            .let { list -> repo.interleaveTracksByArtist(list, maxPerArtist = 2, topWindowSinglePerArtist = 8) }
            .take(25)

        if (found.isEmpty()) {
            _uiState.update { it.copy(isBuildingAiPlaylist = false, statusMessage = s.t("לא נמצאו שירים למיקס זה", "No tracks found for this mix")) }
            return@launch
        }
        val pl = Playlist(
            name = title,
            creator = "OmniBeat Niche Mix",
            description = subtitle,
            coverUrl = found.first().artworkUrl,
            customCoverBgHex = accentHex,
            tracks = found,
            aiSeedPrompt = query,
            aiStyleTag = "NICHE"
        )
        savePlaylists(listOf(pl) + _uiState.value.playlists)
        _uiState.update {
            it.copy(
                isBuildingAiPlaylist = false,
                showSettings = false,
                openedPlaylist = pl,
                selectedTab = MainTab.LIBRARY,
                statusMessage = s.t("מיקס הנישה \"$title\" נוצר (${found.size} שירים)!", "Niche Mix \"$title\" created (${found.size} tracks)!")
            )
        }
        playTrack(found.first(), found, sourcePlaylist = pl)
    }
}

fun AppViewModel.openSealedBottleAsPlaylist(bottle: SealedPlaylistBottle) {
    val st = _uiState.value
    val s = st.strings
    if (bottle.tracks.isEmpty()) {
        notifyStatus(s.t("הבקבוק ריק משירים", "This bottle has no tracks"))
        return
    }
    val existing = st.playlists.firstOrNull { it.id == "bottle_${bottle.id}" }
    val pl = existing ?: Playlist(
        id = "bottle_${bottle.id}",
        name = bottle.name,
        creator = "Playlist in a Bottle",
        description = s.t("נפתח מתוך קפסולת ${bottle.container.labelHe}", "Unlocked from ${bottle.container.labelEn}"),
        coverUrl = bottle.tracks.first().artworkUrl,
        customCoverBgHex = bottle.container.accentHex,
        tracks = bottle.tracks,
        aiStyleTag = "BOTTLE"
    )
    if (existing == null) {
        savePlaylists(listOf(pl) + st.playlists)
    }
    _uiState.update {
        it.copy(
            showSettings = false,
            openedPlaylist = pl,
            selectedTab = MainTab.LIBRARY,
            statusMessage = s.t("נפתח פלייליסט הבקבוק \"${pl.name}\"!", "Opened \"${pl.name}\"!")
        )
    }
}

fun AppViewModel.saveCurrentQueueAsPlaylist() {
    val st = _uiState.value
    val s = st.strings
    val tracks = st.queue.distinctBy { it.id }
    if (tracks.isEmpty()) {
        notifyStatus(s.t("תור ההשמעה ריק", "Playback queue is empty"))
        return
    }
    val seedName = st.currentTrack?.title?.take(22) ?: s.t("תור השמעה", "Queue")
    val name = s.t("תור השמעה • $seedName", "Queue • $seedName")
    val pl = Playlist(
        name = name,
        creator = effectiveJamName(),
        description = s.t("נשמר מתוך תור ההשמעה (${tracks.size} שירים)", "Saved from playback queue (${tracks.size} tracks)"),
        coverUrl = tracks.first().artworkUrl,
        tracks = tracks
    )
    savePlaylists(listOf(pl) + st.playlists)
    notifyStatus(s.t("תור ההשמעה נשמר כפלייליסט \"$name\"!", "Queue saved as \"$name\"!"))
}

fun AppViewModel.toggleExcludeSingleTrackFromTaste(track: Track) {
    val nowExcluded = SonifyPlusExperiencesStore.toggleExcludedTrack(getApplication(), track.id)
    val s = _uiState.value.strings
    notifyStatus(
        if (nowExcluded) s.t("\"${track.title}\" הוחרג מפרופיל הטעם וההמלצות", "Excluded \"${track.title}\" from taste profile")
        else s.t("\"${track.title}\" הוחזר לפרופיל הטעם", "Restored \"${track.title}\" to taste profile")
    )
}

fun AppViewModel.runSmartOfflineDownloadsNow() {
    val st = _uiState.value
    val s = st.strings
    val app = getApplication<Application>()
    val ultra = SonifyPlusExperiencesStore.ensureLoaded(app)
    if (st.settings.offlineMode) {
        notifyStatus(s.t("כבה מצב אופליין כדי לסנכרן הורדות חכמות", "Disable Offline Mode to run Smart Downloads"))
        return
    }
    if (!st.settings.downloadUsingCellular && !repo.isOnWifi()) {
        notifyStatus(s.t("הורדות חכמות רצות על Wi-Fi (או הפעל הורדה בסלולר)", "Smart Downloads run on Wi-Fi (or enable cellular downloads)"))
        return
    }
    val usedOfflineMb = repo.getOfflineSizeMb()
    if (usedOfflineMb >= ultra.smartDownloadsMaxStorageMb.toDouble()) {
        notifyStatus(s.t("הגעת לתקרת האחסון של הורדות חכמות (${ultra.smartDownloadsMaxStorageMb}MB)", "Smart Downloads storage cap reached (${ultra.smartDownloadsMaxStorageMb}MB)"))
        return
    }
    val topCandidates = (st.recentTracks + st.likedTracks)
        .filter { it.source != StreamSource.LOCAL && !it.isPodcastOrAudiobook }
        .distinctBy { it.id }
        .filterNot { it.id in st.offlineTrackIds || it.id in st.downloadingIds }
        .take(ultra.smartDownloadsTrackCount)

    if (topCandidates.isEmpty()) {
        notifyStatus(s.t("כל השירים המובילים שלך כבר זמינים באופליין!", "All your top songs are already downloaded offline!"))
        return
    }
    val smartPl = Playlist(
        id = "smart_offline_sync",
        name = s.t("הורדות חכמות (Smart Downloads)", "Smart Offline Downloads"),
        creator = "OmniBeat",
        tracks = topCandidates,
        isRemote = false
    )
    downloadEntirePlaylist(smartPl)
}
