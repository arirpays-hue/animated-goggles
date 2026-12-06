@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun formatChatClock(ms: Long): String {
    if (ms <= 0L) return ""
    return runCatching { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms)) }.getOrDefault("")
}

private fun formatSecStamp(sec: Int): String {
    val s = sec.coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

private fun extractActionableLinkInMessage(text: String): String? {
    val m = Regex("(sonify://[^\\s]+|sonify:(?:track|jam|blend|chat|plshare|playlist):[^\\s]+|https?://(?:sonify\\.link|youtu\\.be|music\\.youtube\\.com|www\\.youtube\\.com|m\\.youtube\\.com|youtube\\.com|open\\.spotify\\.com)[^\\s]+)", RegexOption.IGNORE_CASE).find(text)
    return m?.value?.trim()?.trimEnd('.', ',', '!', '?', ';', ':', ')', ']', '}', '"', '\'', '>')
}

private fun stripRawBlendLinkFromText(text: String): String {
    return text.replace(Regex("(sonify://blend/[A-Za-z0-9_\\-+=]+|sonify:blend:[A-Za-z0-9_\\-+=]+|https?://[^\\s]*/blend/[A-Za-z0-9_\\-+=]+)", RegexOption.IGNORE_CASE), "")
        .trim()
}

// =====================================================================
// 1. WRAPPED & LISTENING STATS SHEET
// =====================================================================
@Composable
fun StatsWrappedSheet(state: UiState, vm: AppViewModel) {
    val str = state.strings
    val context = LocalContext.current
    val totalMin = (state.stats.totalListeningMs / 60_000L).coerceAtLeast(0L)
    val topArtists = remember(state.stats.artistPlayCounts) {
        state.stats.artistPlayCounts.entries.sortedByDescending { it.value }.take(6)
    }
    val allKnown = remember(state.likedTracks, state.recentTracks, state.playlists) {
        (state.likedTracks + state.recentTracks + state.playlists.flatMap { it.tracks }).associateBy { it.id }
    }
    val topTracks = remember(state.stats.trackPlayCounts, allKnown) {
        state.stats.trackPlayCounts.entries.sortedByDescending { it.value }.mapNotNull { (id, cnt) ->
            allKnown[id]?.let { it to cnt }
        }.take(6)
    }

    ModalBottomSheet(onDismissRequest = { vm.setShowStatsSheet(false) }, containerColor = SpotifyDarkSurface, contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Box(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF1DB954), Color(0xFF1E3264))))
                    .padding(18.dp)
            ) {
                Column {
                    Text("SONIFY WRAPPED", color = Color.Black, fontWeight = FontWeight.Black, fontSize = 11.sp, letterSpacing = 1.sp)
                    Spacer(Modifier.height(6.dp))
                    Text("$totalMin ${str.t("דקות האזנה", "minutes listened")}", color = Color.White, fontWeight = FontWeight.Black, fontSize = 26.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${state.likedTracks.size} ${str.t("אהובים", "liked")} • ${state.playlists.size} ${str.t("פלייליסטים", "playlists")} • ${state.offlineTrackIds.size} ${str.t("באופליין", "offline")}",
                        color = Color.White.copy(alpha = 0.88f), fontSize = 12.sp
                    )
                }
            }

            if (topArtists.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text(str.t("האמנים המובילים שלך", "Your Top Artists"), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                topArtists.forEachIndexed { idx, (artist, plays) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable { vm.setShowStatsSheet(false); vm.openArtistPage(artist) }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${idx + 1}", color = SpotifyGreen, fontWeight = FontWeight.Black, modifier = Modifier.width(24.dp))
                        Text(artist, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$plays ${str.t("השמעות", "plays")}", color = SpotifySubtle, fontSize = 12.sp)
                    }
                }
            }

            if (topTracks.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(str.t("השירים שחרשת עליהם", "Your Top Songs"), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                topTracks.forEach { (trk, plays) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable { vm.setShowStatsSheet(false); vm.playTrack(trk, topTracks.map { it.first }) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ArtworkImage(trk.artworkUrl, trk.title, Modifier.size(42.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(trk.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(trk.artist, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1)
                        }
                        Text("${plays}x", color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    val topArtTxt = topArtists.take(3).joinToString(", ") { it.key }
                    val summary = "Sonify Wrapped: $totalMin ${str.t("דקות האזנה", "min listened")}! ${if (topArtTxt.isNotBlank()) "Top: $topArtTxt" else ""}"
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"; putExtra(Intent.EXTRA_TEXT, summary)
                    }, "Wrapped"))
                },
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(str.t("שתף סיכום האזנה", "Share Stats"), fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

// =====================================================================
// 2. LISTENING HISTORY SHEET
// =====================================================================
@Composable
fun ListeningHistorySheet(state: UiState, vm: AppViewModel) {
    val str = state.strings
    ModalBottomSheet(onDismissRequest = { vm.setShowHistorySheet(false) }, containerColor = SpotifyDarkSurface, contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(str.listeningHistory, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                if (state.recentTracks.isNotEmpty()) {
                    TextButton(onClick = { vm.clearRecentHistory() }) {
                        Text(str.t("נקה הכל", "Clear All"), color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (state.recentTracks.isEmpty()) {
                Text(str.t("עדיין אין היסטוריית השמעות.", "No listening history yet."), color = SpotifySubtle, modifier = Modifier.padding(vertical = 24.dp))
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 460.dp)) {
                    items(state.recentTracks, key = { "hist_${it.id}" }) { trk ->
                        TrackRowItem(
                            track = trk,
                            isOffline = trk.id in state.offlineTrackIds,
                            isDownloading = trk.id in state.downloadingIds,
                            downloadPct = state.downloadProgress[trk.id],
                            isPlayingCurrent = state.currentTrack?.id == trk.id,
                            isAudioPlaying = state.isPlaying,
                            onClick = { vm.setShowHistorySheet(false); vm.playTrack(trk, state.recentTracks) },
                            onDownloadClick = { vm.downloadOffline(trk) },
                            onMoreClick = { vm.openTrackOptions(trk) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

// =====================================================================
// 3. COMPLETE CLOUDLESS LIVE CHAT & FRIENDS SHEET (Zero Accounts, Real-Time Rooms!)
// =====================================================================
@Composable
fun MessagesAndFriendsSheet(state: UiState, vm: AppViewModel) {
    val str = state.strings
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var msgInput by remember { mutableStateOf("") }
    var showAddRoomPanel by remember { mutableStateOf(false) }
    var newFriendName by remember { mutableStateOf("") }
    var joinRoomCode by remember { mutableStateOf("") }
    var showSharePlaylistPicker by remember { mutableStateOf(false) }
    var showRenameRoomDialog by remember { mutableStateOf(false) }
    var renameRoomInput by remember(state.activeChatFriend) { mutableStateOf(state.activeChatFriend) }
    var showEditMyNameDialog by remember { mutableStateOf(false) }
    var myNameInput by remember(state.settings.jamUserDisplayName) { mutableStateOf(state.settings.jamUserDisplayName) }
    var showRemoveFriendConfirm by remember { mutableStateOf(false) }

    val activeFriendName = state.activeChatFriend
    val activeFriendObj = state.friends.firstOrNull { it.name == activeFriendName }
    val activeRoomCode = activeFriendObj?.roomCode.orEmpty()
    val isLiveRoomActive = activeRoomCode.length >= 4
    val threadMessages = remember(state.messages, activeFriendName) {
        state.messages.filter { it.friendThread == activeFriendName }
    }
    val chatListState = rememberLazyListState()

    LaunchedEffect(threadMessages.size, activeFriendName) {
        if (threadMessages.isNotEmpty()) {
            runCatching { chatListState.animateScrollToItem(threadMessages.lastIndex) }
        }
    }

    val qrJoinLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents?.trim().orEmpty()
        if (contents.isNotBlank()) {
            showAddRoomPanel = false
            vm.handleIncomingDeepLink(contents)
        }
    }

    fun submitTextMessage() {
        val clean = msgInput.trim()
        if (clean.isBlank()) return
        val detectedBlend = BlendTasteCodec.decodeTaste(clean)
        if (detectedBlend != null) {
            val blendLink = SonifyShareLinks.blendUrl(SonifyShareLinks.extractFirstLinkFromSharedText(clean))
            val cleanCaption = stripRawBlendLinkFromText(clean).ifBlank {
                str.t("הזמנת Blend מוזיקלי מ-${detectedBlend.name}!", "Music Blend invite from ${detectedBlend.name}!")
            }
            vm.sendMessage(text = cleanCaption, friendThread = activeFriendName, sharedBlendCode = blendLink)
            msgInput = ""
            return
        }
        val detectedPl = BlendTasteCodec.decodeSharedPlaylist(clean)
        if (detectedPl != null) {
            val plLink = SonifyShareLinks.extractFirstLinkFromSharedText(clean)
            vm.sendMessage(
                text = str.t("פלייליסט משותף: \"${detectedPl.name}\" (${detectedPl.trackIds.size} שירים)", "Shared playlist: \"${detectedPl.name}\" (${detectedPl.trackIds.size} songs)"),
                friendThread = activeFriendName,
                sharedPlaylistName = detectedPl.name,
                sharedPlaylistCode = plLink
            )
            msgInput = ""
            return
        }
        vm.sendMessage(text = clean, friendThread = activeFriendName)
        msgInput = ""
    }

    val shareablePlaylists = remember(state.playlists, state.likedTracks) {
        buildList {
            if (state.likedTracks.any { it.source == StreamSource.YOUTUBE && it.id.length == 11 }) {
                add(
                    Playlist(
                        id = "virtual_liked",
                        name = str.likedSongs,
                        creator = vm.effectiveJamName(),
                        tracks = state.likedTracks
                    )
                )
            }
            state.playlists.filter { BlendTasteCodec.canSharePlaylist(it) }.take(12).forEach { add(it) }
        }
    }

    ModalBottomSheet(onDismissRequest = { vm.setShowMessagesSheet(false) }, containerColor = SpotifyDarkSurface, contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).imePadding()) {
            // Header
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(str.t("צ'אט וחברים (ללא ענן)", "Live Chat & Friends"), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(SpotifyCard)
                                .clickable {
                                    myNameInput = state.settings.jamUserDisplayName
                                    showEditMyNameDialog = true
                                }
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = state.settings.jamUserDisplayName.ifBlank { str.t("הגדר שם", "Set Name") },
                                color = if (state.settings.jamUserDisplayName.isNotBlank()) SpotifyGreen else SpotifySubtle,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (isLiveRoomActive) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            state.settings.offlineMode -> Color(0xFFFF6B6B)
                                            state.activeChatLiveConnected -> SpotifyGreen
                                            else -> Color(0xFFFFB74D)
                                        }
                                    )
                            )
                        }
                        Text(
                            when {
                                isLiveRoomActive && state.settings.offlineMode ->
                                    str.t("מצב אופליין • חדר $activeRoomCode", "Offline Mode • Room $activeRoomCode")
                                isLiveRoomActive && state.activeChatLiveConnected ->
                                    str.t("מחובר חי לחדר $activeRoomCode", "Live Connected • Room $activeRoomCode")
                                isLiveRoomActive ->
                                    str.t("מתחבר לחדר $activeRoomCode...", "Connecting to room $activeRoomCode...")
                                else ->
                                    str.t("פתקים מקומיים • לחץ + לפתיחת חדר חי עם חבר", "Local notes • Tap + to open a live room")
                            },
                            color = if (state.activeChatLiveConnected) SpotifyGreen else SpotifySubtle,
                            fontSize = 11.5.sp
                        )
                        if (isLiveRoomActive && !state.activeChatLiveConnected && !state.settings.offlineMode) {
                            Text(
                                text = str.t("• נסה שוב", "• Retry"),
                                color = SpotifyGreen,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { vm.reconnectActiveChatRoom() }
                            )
                        }
                    }
                }
                Row {
                    IconButton(onClick = { showAddRoomPanel = !showAddRoomPanel }) {
                        Icon(if (showAddRoomPanel) Icons.Rounded.Close else Icons.Rounded.PersonAdd, "New Room", tint = SpotifyGreen)
                    }
                    if (activeFriendName != "כללי") {
                        IconButton(onClick = { renameRoomInput = activeFriendName; showRenameRoomDialog = true }) {
                            Icon(Icons.Rounded.Edit, "Rename", tint = SpotifySubtle, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { showRemoveFriendConfirm = true }) {
                            Icon(Icons.Rounded.DeleteOutline, "Remove", tint = Color(0xFFFF8A80))
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Friend / Room Chips Row
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    val sel = activeFriendName == "כללי"
                    FilterChip(
                        selected = sel,
                        onClick = { vm.selectChatFriend("כללי") },
                        label = { Text(str.t("פתקים / כללי", "Notes / General"), fontSize = 12.sp) }
                    )
                }
                items(state.friends, key = { "fr_${it.name}_${it.roomCode}" }) { fr ->
                    val sel = activeFriendName == fr.name
                    FilterChip(
                        selected = sel,
                        onClick = { vm.selectChatFriend(fr.name) },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (fr.roomCode.isNotBlank()) {
                                    Box(Modifier.size(7.dp).clip(CircleShape).background(if (sel && state.activeChatLiveConnected) SpotifyGreen else Color(0xFF66BB6A)))
                                    Spacer(Modifier.width(5.dp))
                                }
                                Text(fr.name, fontSize = 12.sp)
                            }
                        }
                    )
                }
            }

            // Helpful 1-tap callout when in local notes with no live room open yet
            if (!isLiveRoomActive && !showAddRoomPanel && state.friends.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF1A2E25))
                        .clickable { showAddRoomPanel = true }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        str.t("רוצה לצ'וטט חי עם חבר ולשתף שירים בזמן אמת?", "Want to chat & share music live with a friend?"),
                        color = SpotifyWhite,
                        fontSize = 11.5.sp,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Text(
                        str.t("פתח חדר חי", "Open Room"),
                        color = SpotifyGreen,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp
                    )
                }
            }

            // Create / Join Cloudless Live Room Panel
            if (showAddRoomPanel) {
                Spacer(Modifier.height(10.dp))
                Card(colors = CardDefaults.cardColors(containerColor = SpotifyCard), shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(str.t("פתח חדר צ'אט חי חדש (ללא חשבון)", "Open New Live Chat Room (No Account)"), color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = newFriendName, onValueChange = { newFriendName = it },
                                placeholder = { Text(str.t("שם החבר או הקבוצה...", "Friend or group name...")) },
                                singleLine = true, modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    if (newFriendName.isBlank()) {
                                        vm.notifyStatus(str.t("הזן שם לחבר או לקבוצה", "Enter a friend or group name"))
                                    } else {
                                        vm.createLiveChatRoom(newFriendName)
                                        newFriendName = ""
                                        showAddRoomPanel = false
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black)
                            ) { Text(str.t("פתח", "Open"), fontWeight = FontWeight.Bold) }
                        }
                        HorizontalDivider(color = SpotifyDarkSurface)
                        Text(str.t("או הצטרף לחדר קיים עם קוד / קישור / QR:", "Or join an existing room by code / link / QR:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = joinRoomCode, onValueChange = { joinRoomCode = it },
                                placeholder = { Text(str.t("קוד חדר (6 תווים) או קישור...", "Room code or link...")) },
                                singleLine = true, modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val raw = joinRoomCode.trim()
                                    if (raw.isBlank()) {
                                        vm.notifyStatus(str.t("הדבק קוד חדר או קישור הזמנה", "Paste a room code or invite link"))
                                    } else if (raw.contains("http", true) || raw.contains("sonify", true)) {
                                        vm.handleIncomingDeepLink(raw)
                                        joinRoomCode = ""
                                        showAddRoomPanel = false
                                    } else {
                                        val clean = raw.uppercase().replace(Regex("[^A-Z0-9]"), "")
                                        if (clean.length < 4) {
                                            vm.notifyStatus(str.t("קוד חדר קצר מדי (נדרשים לפחות 4 תווים)", "Room code too short (min 4 chars)"))
                                        } else {
                                            vm.joinLiveChatRoom(clean, newFriendName)
                                            joinRoomCode = ""
                                            newFriendName = ""
                                            showAddRoomPanel = false
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = SpotifyDarkSurface)
                            ) { Text(str.t("הצטרף", "Join"), color = SpotifyWhite, fontWeight = FontWeight.Bold) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    val pasted = clipboard.getText()?.text?.trim().orEmpty()
                                    if (pasted.isNotBlank()) joinRoomCode = pasted
                                    else vm.notifyStatus(str.t("הלוח ריק", "Clipboard is empty"))
                                },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.ContentPaste, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(str.t("הדבק", "Paste"), color = SpotifyWhite, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    val opts = ScanOptions().apply {
                                        setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                        setPrompt(str.t("סרוק קוד QR של חדר צ'אט ב-Sonify", "Scan Sonify Chat Room QR"))
                                        setBeepEnabled(false)
                                        setOrientationLocked(false)
                                    }
                                    qrJoinLauncher.launch(opts)
                                },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1.2f)
                            ) {
                                Icon(Icons.Rounded.QrCodeScanner, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(str.t("סרוק QR", "Scan QR"), color = SpotifyWhite, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            // Active Room Invite Bar (Direct sonify:// app link + Copy code/link + Share + QR)
            if (isLiveRoomActive) {
                Spacer(Modifier.height(8.dp))
                val inviteLink = SonifyShareLinks.chatRoomUrl(activeRoomCode, vm.effectiveJamName())
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF1A2E25))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "${str.t("קוד חדר", "Room")}: $activeRoomCode",
                        color = SpotifyGreen,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.5.sp,
                        modifier = Modifier.clickable {
                            clipboard.setText(AnnotatedString(activeRoomCode))
                            vm.notifyStatus(str.t("קוד החדר $activeRoomCode הועתק!", "Room code $activeRoomCode copied!"))
                        }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(inviteLink))
                                vm.notifyStatus(str.t("קישור החדר הועתק ללוח!", "Room link copied!"))
                            },
                            modifier = Modifier.size(30.dp)
                        ) { Icon(Icons.Rounded.ContentCopy, "Copy", tint = SpotifyWhite, modifier = Modifier.size(16.dp)) }
                        IconButton(
                            onClick = {
                                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, "הצטרף לצ'אט המוזיקה שלי ב-Sonify!\nקוד חדר: $activeRoomCode\n$inviteLink")
                                }, "Chat Invite"))
                            },
                            modifier = Modifier.size(30.dp)
                        ) { Icon(Icons.Rounded.Share, "Share", tint = SpotifyGreen, modifier = Modifier.size(16.dp)) }
                        IconButton(onClick = { vm.setShowMessagesSheet(false); vm.setShowCodeFor("${str.t("צ'אט", "Chat")} • $activeFriendName" to inviteLink) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.QrCode2, "QR", tint = SpotifyWhite, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Messages Feed
            if (threadMessages.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (isLiveRoomActive) str.t("החדר פעיל! שלח הודעה, שיר מתנגן, פלייליסט או Blend — יופיע אצל החבר בזמן אמת.", "Room is live! Send a message, track, playlist, or Blend to sync instantly.")
                        else str.t("אין הודעות בשיחה זו עדיין.", "No messages in this thread yet."),
                        color = SpotifySubtle, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                LazyColumn(
                    state = chatListState,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(threadMessages, key = { it.id }) { m ->
                        val isMe = m.isFromMe
                        val embeddedLink = remember(m.text) { extractActionableLinkInMessage(m.text) }
                        val resolvedBlendCode = m.sharedBlendCode ?: embeddedLink?.takeIf { it.contains("blend", true) }
                        val displayBodyText = remember(m.text, resolvedBlendCode) {
                            if (resolvedBlendCode != null) stripRawBlendLinkFromText(m.text) else m.text
                        }
                        val clockStr = remember(m.timestampMs) { formatChatClock(m.timestampMs) }
                        val isAlreadyInThisJam = !m.sharedJamCode.isNullOrBlank() &&
                            state.jamState.active &&
                            state.jamState.code.equals(m.sharedJamCode, ignoreCase = true)

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = if (isMe) Alignment.End else Alignment.Start
                        ) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = if (isMe) Color(0xFF1A3A2E) else SpotifyCard),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.widthIn(max = 304.dp)
                            ) {
                                Column(modifier = Modifier.padding(11.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (isMe) str.t("אתה", "You") else m.sender.ifBlank { activeFriendName },
                                            color = if (isMe) SpotifyGreen.copy(alpha = 0.9f) else SpotifyGreen,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (clockStr.isNotBlank()) {
                                                Text(clockStr, color = SpotifyMuted, fontSize = 10.sp)
                                            }
                                            if (isMe && isLiveRoomActive) {
                                                Icon(
                                                    imageVector = if (m.deliveryFailed) Icons.Rounded.ErrorOutline else Icons.Rounded.DoneAll,
                                                    contentDescription = null,
                                                    tint = if (m.deliveryFailed) Color(0xFFFF8A80) else SpotifyGreen.copy(alpha = 0.78f),
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = "Delete",
                                                tint = SpotifyMuted.copy(alpha = 0.7f),
                                                modifier = Modifier.size(14.dp).clickable { vm.deleteChatMessage(m.id) }
                                            )
                                        }
                                    }

                                    if (displayBodyText.isNotBlank()) {
                                        Spacer(Modifier.height(3.dp))
                                        Text(displayBodyText, color = SpotifyWhite, fontSize = 14.sp)
                                    }

                                    // Blend Rich Card (hides raw base64 blob!)
                                    if (!resolvedBlendCode.isNullOrBlank()) {
                                        val parsedBlend = remember(resolvedBlendCode) { BlendTasteCodec.decodeTaste(resolvedBlendCode) }
                                        Spacer(Modifier.height(7.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                            Button(
                                                onClick = {
                                                    vm.setShowMessagesSheet(false)
                                                    vm.createBlendFromFriendCode(resolvedBlendCode)
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF9C27B0), contentColor = Color.White),
                                                shape = RoundedCornerShape(50),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                modifier = Modifier.weight(1f).height(36.dp)
                                            ) {
                                                Icon(Icons.Rounded.Diversity2, null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text(
                                                    parsedBlend?.name?.let { str.t("צור Blend עם $it", "Blend with $it") }
                                                        ?: str.t("צור Blend משותף", "Build Blend"),
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(Intent.EXTRA_TEXT, "בוא ניצור Blend ב-Sonify!\n$resolvedBlendCode")
                                                    }, "Share Blend"))
                                                },
                                                modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.3f))
                                            ) { Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite, modifier = Modifier.size(16.dp)) }
                                        }
                                    }

                                    // Interactive button for any pasted sonify:// / YouTube / external link
                                    if (embeddedLink != null && resolvedBlendCode == null && m.sharedTrack == null && m.sharedPlaylistCode.isNullOrBlank() && m.sharedJamCode.isNullOrBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        OutlinedButton(
                                            onClick = {
                                                vm.setShowMessagesSheet(false)
                                                vm.handleIncomingDeepLink(embeddedLink)
                                            },
                                            shape = RoundedCornerShape(50),
                                            border = BorderStroke(1.dp, SpotifyGreen),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.fillMaxWidth().height(34.dp)
                                        ) {
                                            Icon(Icons.Rounded.OpenInNew, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = when {
                                                    embeddedLink.contains("jam", true) -> str.t("הצטרף ל-Jam באפליקציה", "Join Jam in App")
                                                    embeddedLink.contains("chat", true) -> str.t("הצטרף לחדר צ'אט", "Join Chat Room")
                                                    embeddedLink.contains("plshare", true) || embeddedLink.contains("playlist", true) -> str.t("פתח פלייליסט ב-Sonify", "Open Playlist in Sonify")
                                                    else -> str.t("פתח ב-Sonify", "Open in Sonify")
                                                },
                                                color = SpotifyWhite,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }

                                    // Shared Track Card (with Play + External Share!)
                                    m.sharedTrack?.let { trk ->
                                        Spacer(Modifier.height(6.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.35f))
                                                .clickable {
                                                    vm.setShowMessagesSheet(false)
                                                    vm.playSharedTrackFromChat(trk, m.trackTimestampSec ?: 0)
                                                }.padding(7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            ArtworkImage(trk.artworkUrl, trk.title, Modifier.size(40.dp), trackId = trk.id, targetSizePx = 120)
                                            Spacer(Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(trk.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                val stamp = m.trackTimestampSec?.takeIf { it > 3 }?.let { " • ⏱ ${formatSecStamp(it)}" }.orEmpty()
                                                Text("${trk.artist}$stamp", color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            if (trk.source == StreamSource.YOUTUBE && trk.id.length == 11) {
                                                IconButton(
                                                    onClick = {
                                                        val posMs = (m.trackTimestampSec ?: 0) * 1000L
                                                        val link = SonifyShareLinks.trackUrl(trk, posMs)
                                                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                                            type = "text/plain"
                                                            putExtra(Intent.EXTRA_TEXT, "${trk.title} - ${trk.artist}\n$link")
                                                        }, str.t("שתף שיר", "Share Track")))
                                                    },
                                                    modifier = Modifier.size(28.dp)
                                                ) { Icon(Icons.Rounded.Share, "Share", tint = SpotifySubtle, modifier = Modifier.size(15.dp)) }
                                            }
                                            Icon(Icons.Rounded.PlayArrow, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                                        }
                                    }

                                    // Shared Playlist Card (with Open/Import + External Share!)
                                    if (!m.sharedPlaylistCode.isNullOrBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                            OutlinedButton(
                                                onClick = { vm.setShowMessagesSheet(false); vm.openSonifyCodeOrLink(m.sharedPlaylistCode) },
                                                shape = RoundedCornerShape(50),
                                                border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.7f)),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.Rounded.QueueMusic, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(m.sharedPlaylistName ?: str.t("פתח פלייליסט משותף", "Open Shared Playlist"), color = SpotifyWhite, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            IconButton(
                                                onClick = {
                                                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(Intent.EXTRA_TEXT, "${m.sharedPlaylistName ?: "פלייליסט"} ב-Sonify:\n${m.sharedPlaylistCode}")
                                                    }, str.t("שתף פלייליסט", "Share Playlist")))
                                                },
                                                modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.3f))
                                            ) { Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite, modifier = Modifier.size(16.dp)) }
                                        }
                                    }

                                    // Shared Jam Invite Card (smart state if already inside this Jam + External Share!)
                                    if (!m.sharedJamCode.isNullOrBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        val jamInviteLink = SonifyShareLinks.jamUrl(m.sharedJamCode, state.currentTrack, state.positionMs)
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                            Button(
                                                onClick = {
                                                    vm.setShowMessagesSheet(false)
                                                    if (isAlreadyInThisJam) vm.setShowDevicesSheet(true)
                                                    else vm.joinJamByCode(m.sharedJamCode)
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                                                shape = RoundedCornerShape(50),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text(
                                                    if (isAlreadyInThisJam) "${str.t("חדר Jam פעיל", "Active Jam")} • ${m.sharedJamCode}"
                                                    else "${str.t("הצטרף ל-Jam", "Join Jam")} • ${m.sharedJamCode}",
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp,
                                                    maxLines = 1
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(Intent.EXTRA_TEXT, "הצטרף לחדר ה-Jam החי שלי ב-Sonify! קוד: ${m.sharedJamCode}\n$jamInviteLink")
                                                    }, "Share Jam"))
                                                },
                                                modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.3f))
                                            ) { Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite, modifier = Modifier.size(16.dp)) }
                                        }
                                    }

                                    // Failed delivery retry pill
                                    if (m.deliveryFailed && isMe && isLiveRoomActive) {
                                        Spacer(Modifier.height(6.dp))
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(Color(0xFF4A2020))
                                                .clickable { vm.retrySendChatMessage(m.id) }
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Rounded.Refresh, null, tint = Color(0xFFFF8A80), modifier = Modifier.size(13.dp))
                                            Text(str.t("לא נשלח • לחץ לשליחה חוזרת", "Failed • Tap to retry"), color = Color(0xFFFF8A80), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Quick Share Chips inside Chat (Current Song / Playlist / Blend / Jam Invite / Clear)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.currentTrack?.let { cur ->
                    item {
                        AssistChip(
                            onClick = {
                                vm.sendMessage(
                                    text = str.t("שמע מה אני שומע עכשיו!", "Listen to what's playing!"),
                                    sharedTrack = cur,
                                    timestampSec = (state.positionMs / 1000L).toInt(),
                                    friendThread = activeFriendName
                                )
                            },
                            leadingIcon = { Icon(Icons.Rounded.MusicNote, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp)) },
                            label = { Text(str.t("שלח שיר נוכחי", "Send Now Playing"), fontSize = 11.5.sp) }
                        )
                    }
                }
                if (shareablePlaylists.isNotEmpty()) {
                    item {
                        AssistChip(
                            onClick = { showSharePlaylistPicker = !showSharePlaylistPicker },
                            leadingIcon = { Icon(Icons.Rounded.QueueMusic, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp)) },
                            label = { Text(str.t("שלח פלייליסט", "Send Playlist"), fontSize = 11.5.sp) }
                        )
                    }
                }
                item {
                    AssistChip(
                        onClick = {
                            val blendLink = SonifyShareLinks.blendUrl(vm.buildMyBlendTasteCode())
                            vm.sendMessage(
                                text = str.t("בוא ניצור Blend מוזיקלי משותף!", "Let's build a Blend together!"),
                                friendThread = activeFriendName,
                                sharedBlendCode = blendLink
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.Diversity2, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp)) },
                        label = { Text(str.t("שלח Blend", "Send Blend"), fontSize = 11.5.sp) }
                    )
                }
                item {
                    AssistChip(
                        onClick = { vm.inviteFriendToJam(activeFriendName) },
                        leadingIcon = { Icon(Icons.Rounded.Groups, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp)) },
                        label = { Text(str.t("הזמן ל-Jam", "Invite to Jam"), fontSize = 11.5.sp) }
                    )
                }
                if (threadMessages.isNotEmpty()) {
                    item {
                        AssistChip(
                            onClick = { vm.clearChatThread(activeFriendName) },
                            label = { Text(str.t("נקה שיחה", "Clear"), fontSize = 11.5.sp, color = Color(0xFFFF8A80)) }
                        )
                    }
                }
            }

            if (showSharePlaylistPicker) {
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(shareablePlaylists, key = { "shpl_${it.id}" }) { pl ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                val code = vm.buildSharedPlaylistCode(pl)
                                if (code.isBlank()) {
                                    vm.notifyStatus(str.t("הפלייליסט ריק או מכיל קבצים מקומיים בלבד", "Playlist is empty or local-only"))
                                } else {
                                    vm.sendMessage(
                                        text = str.t("שיתפתי איתך את הפלייליסט \"${pl.name}\"!", "Shared playlist \"${pl.name}\"!"),
                                        friendThread = activeFriendName,
                                        sharedPlaylistName = pl.name,
                                        sharedPlaylistCode = code
                                    )
                                }
                                showSharePlaylistPicker = false
                            },
                            label = { Text(pl.name.take(22), fontSize = 11.5.sp) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Input Row with Keyboard Send Action
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = msgInput,
                    onValueChange = { msgInput = it },
                    placeholder = { Text(str.t("כתוב הודעה או הדבק קישור...", "Write a message or paste a link...")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submitTextMessage() }),
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { submitTextMessage() },
                    modifier = Modifier.size(46.dp).clip(CircleShape).background(SpotifyGreen)
                ) { Icon(Icons.Rounded.Send, "Send", tint = Color.Black) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showEditMyNameDialog) {
        AlertDialog(
            onDismissRequest = { showEditMyNameDialog = false },
            containerColor = SpotifyDarkSurface,
            title = { Text(str.t("שם התצוגה שלך בצ'אט וב-Jam", "Your Chat & Jam Display Name"), color = SpotifyWhite) },
            text = {
                OutlinedTextField(
                    value = myNameInput,
                    onValueChange = { myNameInput = it },
                    placeholder = { Text(str.t("למשל: אריה", "e.g. Alex")) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.updateDisplayNameQuick(myNameInput); showEditMyNameDialog = false }) {
                    Text(str.save, color = SpotifyGreen, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { showEditMyNameDialog = false }) { Text(str.cancel, color = SpotifySubtle) } }
        )
    }

    if (showRenameRoomDialog && activeFriendName != "כללי") {
        AlertDialog(
            onDismissRequest = { showRenameRoomDialog = false },
            containerColor = SpotifyDarkSurface,
            title = { Text(str.t("שינוי שם חדר הצ'אט", "Rename Chat Room"), color = SpotifyWhite) },
            text = { OutlinedTextField(value = renameRoomInput, onValueChange = { renameRoomInput = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { vm.renameFriend(activeFriendName, renameRoomInput); showRenameRoomDialog = false }) {
                    Text(str.save, color = SpotifyGreen, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { showRenameRoomDialog = false }) { Text(str.cancel, color = SpotifySubtle) } }
        )
    }

    if (showRemoveFriendConfirm && activeFriendName != "כללי") {
        AlertDialog(
            onDismissRequest = { showRemoveFriendConfirm = false },
            containerColor = SpotifyDarkSurface,
            title = { Text(str.t("הסרת חדר צ'אט", "Remove Chat Room?"), color = SpotifyWhite) },
            text = { Text(str.t("להסיר את \"$activeFriendName\" מרשימת החברים?", "Remove \"$activeFriendName\" from your chat rooms?"), color = SpotifySubtle) },
            confirmButton = {
                TextButton(onClick = { vm.removeFriend(activeFriendName); showRemoveFriendConfirm = false }) {
                    Text(str.t("הסר", "Remove"), color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { showRemoveFriendConfirm = false }) { Text(str.cancel, color = SpotifySubtle) } }
        )
    }
}

// =====================================================================
// 4. COMPLETE PLAYLIST IMPORT SHEET (YouTube + External Links + Sonify + Plain Text!)
// =====================================================================
@Composable
fun ImportPlaylistSheet(vm: AppViewModel, str: AppStrings) {
    val clipboard = LocalClipboardManager.current
    var nameInput by remember { mutableStateOf("") }
    var rawInput by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = { vm.setShowImportSheet(false) }, containerColor = SpotifyDarkSurface, contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).imePadding()) {
            Text(str.importPlaylist, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(6.dp))
            Text(
                str.t(
                    "תומך בקישורי פלייליסט YouTube / YouTube Music, קישורי פלייליסט חיצוניים, קישורי sonify:// או רשימת שמות שירים (שיר בכל שורה, עד 60).",
                    "Supports YouTube / YT Music playlists, external playlist links, sonify:// links, or plain-text song lists (up to 60 lines)."
                ),
                color = SpotifySubtle, fontSize = 12.5.sp
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                label = { Text(str.t("שם הפלייליסט (אופציונלי — זוהה אוטומטית מקישורים)", "Playlist name (optional — auto-detected from links)")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = rawInput,
                onValueChange = { rawInput = it },
                label = { Text(str.t("קישור או רשימת שירים", "Link or track list")) },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { clipboard.getText()?.text?.let { rawInput = it } },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.ContentPaste, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str.t("הדבק מהלוח", "Paste"), color = SpotifyWhite, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = { vm.importPlaylist(nameInput, rawInput) },
                    enabled = rawInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1.3f)
                ) { Text(str.t("ייבא עכשיו", "Import Now"), fontWeight = FontWeight.ExtraBold) }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

// =====================================================================
// 5. RECOVER DELETED PLAYLISTS SHEET
// =====================================================================
@Composable
fun RecoverPlaylistsSheet(state: UiState, vm: AppViewModel) {
    val str = state.strings
    ModalBottomSheet(onDismissRequest = { vm.setShowRecoverSheet(false) }, containerColor = SpotifyDarkSurface, contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Text(str.t("שחזור פלייליסטים שנמחקו", "Recover Deleted Playlists"), fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(10.dp))
            if (state.deletedPlaylists.isEmpty()) {
                Text(str.t("אין פלייליסטים שנמחקו.", "No deleted playlists to recover."), color = SpotifySubtle)
            } else {
                state.deletedPlaylists.forEach { rec ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EnhancedPlaylistCoverArt(
                            playlist = rec.playlist,
                            useAiCovers = state.settings.aiUniqueCovers,
                            modifier = Modifier.size(48.dp),
                            isCompactTile = !rec.playlist.hasRenderedCoverFile,
                            coverRefreshKey = state.coverRefreshKey,
                            settings = state.settings
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rec.playlist.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(rec.playlist.countLabel(str), color = SpotifySubtle, fontSize = 12.sp)
                        }
                        Button(
                            onClick = { vm.recoverDeletedPlaylist(rec) },
                            colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                            shape = RoundedCornerShape(50)
                        ) { Text(str.t("שחזר", "Restore"), fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

// =====================================================================
// 6. REAL QR CODE GENERATOR & SCANNER SHEET (Direct sonify:// Deep Links!)
// =====================================================================
@Composable
fun VisualCodeSheet(title: String, codeData: String, vm: AppViewModel, str: AppStrings, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var manualInput by remember { mutableStateOf("") }

    val qrBitmap = remember(codeData) {
        if (codeData.isBlank()) null
        else runCatching {
            val size = 720
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
                EncodeHintType.MARGIN to 1,
                EncodeHintType.CHARACTER_SET to "UTF-8"
            )
            val matrix = MultiFormatWriter().encode(codeData, BarcodeFormat.QR_CODE, size, size, hints)
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
                for (x in 0 until size) {
                    for (y in 0 until size) {
                        setPixel(x, y, if (matrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                    }
                }
            }
        }.getOrNull()
    }

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents?.trim().orEmpty()
        if (contents.isNotBlank()) {
            vm.handleIncomingDeepLink(contents)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SpotifyDarkSurface, contentColor = SpotifyWhite) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))

            if (qrBitmap != null) {
                Box(modifier = Modifier.size(236.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(10.dp)) {
                    Image(bitmap = qrBitmap.asImageBitmap(), contentDescription = "QR Code", modifier = Modifier.fillMaxSize())
                }
                Spacer(Modifier.height(10.dp))
                Text(codeData, color = SpotifySubtle, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(codeData))
                            vm.notifyStatus(str.t("הקישור הועתק ללוח!", "Link copied!"))
                        },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, null, tint = SpotifyWhite, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("העתק קישור", "Copy Link"), color = SpotifyWhite, fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "$title\n$codeData")
                            }, "Share"))
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Share, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("שתף קישור", "Share Link"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 16.dp))
            }

            Button(
                onClick = {
                    val opts = ScanOptions().apply {
                        setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                        setPrompt(str.t("כוון את המצלמה לקוד QR של Sonify", "Point camera at a Sonify QR code"))
                        setBeepEnabled(false)
                        setOrientationLocked(false)
                    }
                    scanLauncher.launch(opts)
                },
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyCard, contentColor = SpotifyWhite),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.QrCodeScanner, null, tint = SpotifyGreen, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text(str.t("סרוק קוד QR במצלמה", "Scan QR with Camera"), fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = manualInput,
                    onValueChange = { manualInput = it },
                    placeholder = { Text(str.t("או הדבק קישור sonify:// / YouTube / קוד...", "Or paste sonify:// / YouTube / room code...")) },
                    trailingIcon = {
                        IconButton(onClick = { clipboard.getText()?.text?.trim()?.let { manualInput = it } }) {
                            Icon(Icons.Rounded.ContentPaste, "Paste", tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (manualInput.isNotBlank()) {
                            vm.handleIncomingDeepLink(manualInput)
                            manualInput = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black)
                ) { Text(str.t("פתח", "Open"), fontWeight = FontWeight.Bold) }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

// =====================================================================
// 7. CLASSIC COVER ART STUDIO (Kept for backwards compatibility)
// =====================================================================
@Composable
fun CoverArtCreatorSheet(playlist: Playlist, vm: AppViewModel, str: AppStrings) {
    var selectedMode by remember(playlist.id) { mutableStateOf(playlist.coverMode.ifBlank { "AUTO" }) }
    var bgHex by remember(playlist.id) { mutableLongStateOf(playlist.customCoverBgHex ?: 0xFF1DB954L) }
    var customTitle by remember(playlist.id) { mutableStateOf(playlist.customCoverText) }
    var sticker by remember(playlist.id) { mutableStateOf(playlist.customCoverSticker) }
    var artistQuery by remember(playlist.id) { mutableStateOf(playlist.tracks.firstOrNull()?.artist.orEmpty()) }

    val previewPlaylist = remember(playlist, selectedMode, bgHex, customTitle, sticker) {
        playlist.copy(
            coverMode = selectedMode,
            customCoverBgHex = bgHex,
            customCoverText = customTitle,
            customCoverSticker = sticker
        )
    }

    val palette = listOf(0xFF1DB954L, 0xFF503750L, 0xFF1E3264L, 0xFFE8115BL, 0xFFBC5900L, 0xFF006450L, 0xFF8D67ABL, 0xFF282828L)
    val stickers = listOf("", "🔥", "⚡", "🎧", "💜", "🌙", "🎸", "🏋️", "🚗", "✨")
    val modes = listOf(
        "ARTIST_ONLY" to str.t("תמונת אמן בלבד", "Artist Photo Only"),
        "COLLAGE" to str.t("קולאז' 4 שירים", "4-Song Collage"),
        "MINIMAL" to str.t("מינימליסטי מעוצב", "Minimalist"),
        "AUTO" to str.t("אוטומטי AI", "Auto AI")
    )

    ModalBottomSheet(onDismissRequest = { vm.setEditingCoverPlaylist(null) }, containerColor = SpotifyDarkSurface, contentColor = SpotifyWhite) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(str.t("סטודיו עטיפות פלייליסט", "Playlist Cover Studio"), fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(14.dp))

            EnhancedPlaylistCoverArt(previewPlaylist, useAiCovers = true, modifier = Modifier.size(170.dp))

            Spacer(Modifier.height(14.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(modes) { (key, lbl) ->
                    FilterChip(selected = selectedMode == key, onClick = { selectedMode = key }, label = { Text(lbl, fontSize = 12.sp) })
                }
            }

            if (selectedMode == "ARTIST_ONLY") {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = artistQuery,
                    onValueChange = { artistQuery = it },
                    label = { Text(str.t("שם האמן להצגת תמונת הפרופיל האמיתית שלו", "Artist name for real portrait cover")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = customTitle,
                onValueChange = { customTitle = it },
                label = { Text(str.t("טקסט על העטיפה (אופציונלי)", "Cover overlay text (optional)")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(12.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(palette) { hex ->
                    Box(
                        modifier = Modifier.size(34.dp).clip(CircleShape).background(Color(hex))
                            .then(if (bgHex == hex) Modifier.border(2.5.dp, SpotifyWhite, CircleShape) else Modifier)
                            .clickable { bgHex = hex }
                    )
                }
            }

            if (selectedMode == "MINIMAL" || selectedMode == "AUTO") {
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(stickers) { st ->
                        val sel = sticker == st
                        Box(
                            modifier = Modifier.size(38.dp).clip(CircleShape).background(if (sel) SpotifyGreen else SpotifyCard)
                                .clickable { sticker = st },
                            contentAlignment = Alignment.Center
                        ) { Text(if (st.isEmpty()) "—" else st, color = if (sel) Color.Black else SpotifyWhite, fontSize = 17.sp) }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { vm.updatePlaylistCoverAdvanced(playlist.id, bgHex, customTitle, sticker, selectedMode, artistQuery) },
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) { Text(str.save, fontWeight = FontWeight.ExtraBold) }
            Spacer(Modifier.height(18.dp))
        }
    }
}
