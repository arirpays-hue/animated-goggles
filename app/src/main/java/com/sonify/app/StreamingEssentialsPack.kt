@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// =====================================================================
// 1. IN-PLAYLIST QUICK ADD SONGS SHEET (+ הוסף שירים ישירות בתוך הפלייליסט)
// =====================================================================

@Composable
fun InPlaylistAddSongsSheet(
    playlist: Playlist,
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    var activeTab by remember { mutableIntStateOf(0) } // 0=Search, 1=Liked, 2=Recent
    var query by remember { mutableStateOf("") }
    var searchHits by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isSearchingNow by remember { mutableStateOf(false) }

    val existingIds = remember(playlist.tracks) { playlist.tracks.map { it.id }.toSet() }
    val offlinePool = remember(state.likedTracks, state.recentTracks, state.localAudioTracks, state.offlineTrackIds) {
        (state.likedTracks + state.recentTracks + state.localAudioTracks)
            .distinctBy { it.id }
            .filter { it.id in state.offlineTrackIds || it.source == StreamSource.LOCAL }
    }

    LaunchedEffect(query, state.settings.offlineMode) {
        val clean = query.trim()
        if (clean.length < 2) {
            searchHits = emptyList()
            isSearchingNow = false
            return@LaunchedEffect
        }
        if (state.settings.offlineMode) {
            searchHits = OfflineSmartSearchEngine.searchOfflineTracksSmart(clean, offlinePool, isEn).results.take(25)
            isSearchingNow = false
            return@LaunchedEffect
        }
        isSearchingNow = true
        delay(240L)
        val found = runCatching {
            vm.repo.searchTracks(clean, state.settings, maxResults = 20)
        }.getOrDefault(emptyList())
            .filter { state.settings.allowExplicit || !it.isExplicit }
        if (query.trim() == clean) {
            searchHits = found
            isSearchingNow = false
        }
    }

    val displayedTracks = remember(activeTab, query, searchHits, state.likedTracks, state.recentTracks) {
        val qLow = query.trim().lowercase()
        when (activeTab) {
            1 -> if (qLow.isBlank()) state.likedTracks else state.likedTracks.filter { it.title.lowercase().contains(qLow) || it.artist.lowercase().contains(qLow) }
            2 -> if (qLow.isBlank()) state.recentTracks else state.recentTracks.filter { it.title.lowercase().contains(qLow) || it.artist.lowercase().contains(qLow) }
            else -> if (query.trim().length >= 2) searchHits else (state.trendingSongs + state.communityTasteTracks).distinctBy { it.id }.take(18)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).imePadding()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(str.t("הוסף שירים לפלייליסט", "Add Songs to Playlist"), fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                    Text("${playlist.name} • ${playlist.tracks.size} ${str.songs}", color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = onDismiss) {
                    Text(str.t("סיום", "Done"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold)
                }
            }
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(str.t("חפש שיר או אמן להוספה מיידית...", "Search a song or artist to add..."), fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp)) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, "Clear", tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val tabs = listOf(
                    0 to str.t("חיפוש ומומלצים", "Search & Picks"),
                    1 to "${str.t("אהובים", "Liked")} (${state.likedTracks.size})",
                    2 to "${str.t("אחרונים", "Recent")} (${state.recentTracks.size})"
                )
                tabs.forEach { (idx, label) ->
                    FilterChip(
                        selected = activeTab == idx,
                        onClick = { activeTab = idx },
                        label = { Text(label, fontSize = 11.5.sp, maxLines = 1) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))

            if (isSearchingNow) {
                Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
                }
            } else if (displayedTracks.isEmpty()) {
                Text(
                    text = str.t("הקלד שם שיר או אמן למעלה כדי להוסיף בלחיצה אחת", "Type a song or artist above to add with 1 tap"),
                    color = SpotifySubtle,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp)
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 390.dp)) {
                    items(displayedTracks, key = { "addpl_${activeTab}_${it.id}" }) { trk ->
                        val isAdded = trk.id in existingIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    if (isAdded) vm.removeTrackFromPlaylist(playlist.id, trk.id)
                                    else vm.addSingleTrackToPlaylistWithGuard(playlist.id, trk)
                                }
                                .padding(vertical = 7.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(trk.artworkUrl, trk.title, Modifier.size(46.dp), trackId = trk.id, targetSizePx = 140)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(trk.title, color = if (isAdded) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(trk.artist, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(if (isAdded) SpotifyGreen else SpotifyCard),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isAdded) Icons.Rounded.Check else Icons.Rounded.Add,
                                    contentDescription = if (isAdded) "Added" else "Add",
                                    tint = if (isAdded) lgOnAccent() else SpotifyWhite,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

// =====================================================================
// 2. EDIT PLAYLIST DETAILS DIALOG (Name + Description Together!)
// =====================================================================

@Composable
fun EditPlaylistDetailsDialog(
    playlist: Playlist,
    str: AppStrings,
    onSave: (newName: String, newDesc: String) -> Unit,
    onDismiss: () -> Unit
) {
    var nameInput by remember(playlist.id, playlist.name) { mutableStateOf(playlist.name) }
    var descInput by remember(playlist.id, playlist.description) { mutableStateOf(playlist.description) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        title = { Text(str.t("עריכת פרטי פלייליסט", "Edit Playlist Details"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text(str.t("שם הפלייליסט", "Playlist Name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = descInput,
                    onValueChange = { descInput = it },
                    label = { Text(str.t("תיאור הפלייליסט", "Description")) },
                    placeholder = { Text(str.t("הוסף תיאור אופציונלי...", "Add an optional description...")) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(nameInput, descInput) },
                enabled = nameInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent())
            ) { Text(str.save, fontWeight = FontWeight.ExtraBold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str.cancel, color = SpotifySubtle) } }
    )
}

// =====================================================================
// 3. MERGE ANOTHER PLAYLIST INTO CURRENT PLAYLIST SHEET
// =====================================================================

@Composable
fun MergePlaylistPickerSheet(
    targetPlaylist: Playlist,
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val candidates = remember(state.playlists, targetPlaylist.id) {
        state.playlists.filter { it.id != targetPlaylist.id && it.tracks.isNotEmpty() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            Text(str.t("מזג שירים לתוך \"${targetPlaylist.name}\"", "Merge Songs Into \"${targetPlaylist.name}\""), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Text(str.t("בחר פלייליסט מקור — כפילויות יסוננו אוטומטית", "Pick a source playlist — duplicates are skipped automatically"), color = SpotifySubtle, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                if (state.likedTracks.isNotEmpty()) {
                    item(key = "merge_liked") {
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    vm.mergePlaylistsInto(targetPlaylist.id, state.likedTracks, str.likedSongs)
                                    onDismiss()
                                }.padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF503750)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Favorite, null, tint = SpotifyWhite, modifier = Modifier.size(22.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(str.likedSongs, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("${state.likedTracks.size} ${str.songs}", color = SpotifySubtle, fontSize = 12.sp)
                            }
                            Icon(Icons.Rounded.AddCircleOutline, null, tint = SpotifyGreen)
                        }
                    }
                }
                items(candidates, key = { "merge_${it.id}" }) { pl ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .clickable {
                                vm.mergePlaylistsInto(targetPlaylist.id, pl.tracks, pl.name)
                                onDismiss()
                            }.padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EnhancedPlaylistCoverArt(pl, state.settings.aiUniqueCovers, Modifier.size(46.dp), isCompactTile = true, settings = state.settings)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(pl.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(pl.countLabel(str), color = SpotifySubtle, fontSize = 12.sp)
                        }
                        Icon(Icons.Rounded.AddCircleOutline, null, tint = SpotifyGreen)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

// =====================================================================
// 4. MULTI-SELECT TRACKS ACTION BAR + BATCH COPY-TO-PLAYLIST SHEET
// =====================================================================

@Composable
fun PlaylistMultiSelectBar(
    visible: Boolean,
    selectedCount: Int,
    totalCount: Int,
    isUserOwned: Boolean,
    isOfflineMode: Boolean,
    str: AppStrings,
    onToggleSelectAll: () -> Unit,
    onQueueSelected: () -> Unit,
    onCopyToPlaylist: () -> Unit,
    onDownloadSelected: () -> Unit,
    onRemoveSelected: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier
    ) {
        val lg = LocalLiquidGlass.current
        Card(
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) lgSheetBg() else Color(0xF51A251F)),
            shape = RoundedCornerShape(if (lg.isActive) 22.dp else 18.dp),
            border = if (lg.isActive) null else BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.55f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 22.dp, tintColor = lgAccent(), tintStrength = 0.24f, activeGlow = true) else Modifier)
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        str.t("נבחרו $selectedCount מתוך $totalCount", "$selectedCount of $totalCount selected"),
                        color = SpotifyGreen,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.5.sp
                    )
                    TextButton(onClick = onToggleSelectAll, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                        Text(
                            if (selectedCount >= totalCount && totalCount > 0) str.t("נקה בחירה", "Clear")
                            else str.t("בחר הכל", "Select All"),
                            color = SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    MultiSelectActionBtn(Icons.Rounded.QueueMusic, str.t("לתור", "Queue"), selectedCount > 0, onQueueSelected)
                    MultiSelectActionBtn(Icons.Rounded.PlaylistAdd, str.t("העתק", "Copy"), selectedCount > 0, onCopyToPlaylist)
                    if (!isOfflineMode) {
                        MultiSelectActionBtn(Icons.Rounded.DownloadForOffline, str.t("הורד", "Offline"), selectedCount > 0, onDownloadSelected)
                    }
                    if (isUserOwned) {
                        MultiSelectActionBtn(Icons.Rounded.DeleteOutline, str.t("הסר", "Remove"), selectedCount > 0, onRemoveSelected, tint = Color(0xFFFF8A80))
                    }
                }
            }
        }
    }
}

@Composable
private fun MultiSelectActionBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    tint: Color = SpotifyWhite
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = if (enabled) tint else SpotifyMuted, modifier = Modifier.size(20.dp))
        Text(label, color = if (enabled) tint else SpotifyMuted, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun BatchCopyTracksToPlaylistSheet(
    tracksToCopy: List<Track>,
    excludePlaylistId: String,
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val targets = remember(state.playlists, excludePlaylistId) {
        state.playlists.filter { it.id != excludePlaylistId }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            Text(str.t("העתק ${tracksToCopy.size} שירים לפלייליסט:", "Copy ${tracksToCopy.size} songs to playlist:"), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(10.dp))
            if (targets.isEmpty()) {
                Text(str.t("צור פלייליסט נוסף קודם", "Create another playlist first"), color = SpotifySubtle, modifier = Modifier.padding(vertical = 16.dp))
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
                    items(targets, key = { "bcp_${it.id}" }) { pl ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    vm.batchAddTracksToPlaylist(pl.id, tracksToCopy)
                                    onDismiss()
                                }.padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            EnhancedPlaylistCoverArt(pl, state.settings.aiUniqueCovers, Modifier.size(44.dp), isCompactTile = true, settings = state.settings)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(pl.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(pl.countLabel(str), color = SpotifySubtle, fontSize = 12.sp)
                            }
                            Icon(Icons.Rounded.Add, null, tint = SpotifyGreen)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

// =====================================================================
// 5. HOME SCREEN "WHAT'S NEW" BELL SHEET (פעמון עדכונים / מה חדש מהאמנים שלך)
// =====================================================================

@Composable
fun WhatsNewBellSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    var filterTab by remember { mutableIntStateOf(0) } // 0=All, 1=Music, 2=Podcasts
    var isLoading by remember { mutableStateOf(false) }
    var freshTracks by remember { mutableStateOf<List<Track>>(emptyList()) }

    val seedArtists = remember(state.followedArtists, state.recentTracks, state.likedTracks) {
        val followed = state.followedArtists.toList()
        val topRecent = (state.likedTracks + state.recentTracks)
            .filterNot { it.isPodcastOrAudiobook || it.source == StreamSource.LOCAL }
            .map { it.artist.trim() }
            .filter { it.length >= 2 && !it.equals("YouTube", true) && !it.contains("unknown", true) }
            .distinct()
        (followed + topRecent).distinct().take(5)
    }

    LaunchedEffect(Unit) {
        if (state.settings.offlineMode) return@LaunchedEffect
        isLoading = true
        val collected = mutableListOf<Track>()
        val queries = if (seedArtists.isNotEmpty()) {
            seedArtists.map { "$it new song 2026" }
        } else {
            listOf(if (isEn) "new music release 2026" else "שירים חדשים 2026")
        }
        queries.take(4).forEach { q ->
            val hits = runCatching { vm.repo.searchTracks(q, state.settings, maxResults = 5) }.getOrDefault(emptyList())
            collected.addAll(hits)
        }
        freshTracks = collected
            .filter { state.settings.allowExplicit || !it.isExplicit }
            .distinctBy { it.id }
            .take(24)
        isLoading = false
    }

    val displayed = remember(freshTracks, filterTab) {
        when (filterTab) {
            1 -> freshTracks.filterNot { it.isPodcastOrAudiobook }
            2 -> freshTracks.filter { it.isPodcastOrAudiobook }
            else -> freshTracks
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.NotificationsActive, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                    Column {
                        Text(str.t("מה חדש מהאמנים שלך", "What's New From Your Artists"), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                        Text(
                            if (seedArtists.isNotEmpty()) seedArtists.take(3).joinToString(" • ")
                            else str.t("השחרורים החדשים ביותר", "Latest music releases"),
                            color = SpotifySubtle,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (displayed.isNotEmpty()) {
                    TextButton(onClick = { vm.playTrack(displayed.first(), displayed); onDismiss() }) {
                        Text(str.t("נגן הכל", "Play All"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = filterTab == 0, onClick = { filterTab = 0 }, label = { Text(str.t("הכל", "All"), fontSize = 12.sp) })
                FilterChip(selected = filterTab == 1, onClick = { filterTab = 1 }, label = { Text(str.t("מוזיקה", "Music"), fontSize = 12.sp) })
                FilterChip(selected = filterTab == 2, onClick = { filterTab = 2 }, label = { Text(str.t("פודקאסטים", "Podcasts"), fontSize = 12.sp) })
            }
            Spacer(Modifier.height(8.dp))

            when {
                state.settings.offlineMode -> {
                    Text(str.t("כבה מצב אופליין כדי לטעון שחרורים חדשים", "Disable Offline Mode to load new releases"), color = SpotifySubtle, modifier = Modifier.padding(vertical = 28.dp))
                }
                isLoading -> {
                    Box(Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                    }
                }
                displayed.isEmpty() -> {
                    Text(str.t("לא נמצאו שחרורים חדשים כרגע — עקוב אחרי אמנים כדי לקבל כאן עדכונים", "No new releases right now — follow artists to see updates here"), color = SpotifySubtle, fontSize = 13.sp, modifier = Modifier.padding(vertical = 24.dp))
                }
                else -> {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                        items(displayed, key = { "wnb_${it.id}" }) { trk ->
                            val isLiked = state.likedTracks.any { it.id == trk.id }
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .clickable { vm.playTrack(trk, displayed); onDismiss() }
                                    .padding(vertical = 7.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ArtworkImage(trk.artworkUrl, trk.title, Modifier.size(50.dp), trackId = trk.id, targetSizePx = 150)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(trk.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(trk.artist, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(onClick = { vm.addToQueue(trk) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Rounded.QueueMusic, "Queue", tint = SpotifySubtle, modifier = Modifier.size(19.dp))
                                }
                                IconButton(onClick = { vm.toggleLike(trk) }, modifier = Modifier.size(34.dp)) {
                                    Icon(if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Like", tint = if (isLiked) SpotifyGreen else SpotifySubtle, modifier = Modifier.size(19.dp))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

// =====================================================================
// 6. PREVIOUSLY PLAYED HISTORY LIST INSIDE QUEUE SHEET
// =====================================================================

@Composable
fun QueuePreviouslyPlayedList(
    state: UiState,
    vm: AppViewModel,
    onTrackPlayed: () -> Unit
) {
    val str = state.strings
    val historyTracks = remember(state.recentTracks, state.currentTrack?.id) {
        state.recentTracks.filterNot { it.id == state.currentTrack?.id }.take(40)
    }
    if (historyTracks.isEmpty()) {
        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
            Text(str.t("עדיין לא נוגנו שירים קודמים בסשן זה", "No previously played tracks yet"), color = SpotifySubtle, fontSize = 13.5.sp)
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
        itemsIndexed(historyTracks, key = { idx, t -> "qhist_${idx}_${t.id}" }) { _, item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        vm.playTrack(item, historyTracks)
                        onTrackPlayed()
                    }
                    .padding(vertical = 8.dp, horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtworkImage(item.artworkUrl, item.title, Modifier.size(44.dp), trackId = item.id, targetSizePx = 128)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.title, color = SpotifyWhite, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.artist, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { vm.addToQueue(item) }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.QueueMusic, "Add to Queue", tint = SpotifyGreen, modifier = Modifier.size(19.dp))
                }
            }
        }
    }
}
