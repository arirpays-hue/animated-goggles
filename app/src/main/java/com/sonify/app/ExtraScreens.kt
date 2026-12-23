@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import kotlinx.coroutines.delay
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
    val m = Regex("(sonify://[^\\s]+|sonify:(?:track|jam|blend|chat|plshare|plbundle|plpart|playlist):[^\\s]+|https?://(?:sonify\\.link|youtu\\.be|music\\.youtube\\.com|www\\.youtube\\.com|m\\.youtube\\.com|youtube\\.com|open\\.spotify\\.com)[^\\s]+)", RegexOption.IGNORE_CASE).find(text)
    return m?.value?.trim()?.trimEnd('.', ',', '!', '?', ';', ':', ')', ']', '}', '"', '\'', '>')
}

private fun stripRawBlendLinkFromText(text: String): String {
    return text.replace(Regex("(sonify://blend/[A-Za-z0-9_\\-+=]+|sonify:blend:[A-Za-z0-9_\\-+=]+|https?://[^\\s]*/blend/[A-Za-z0-9_\\-+=]+)", RegexOption.IGNORE_CASE), "")
        .trim()
}

private val OmniBlue = Color(0xFF2FA9F5)
private val OmniViolet = Color(0xFF8B5CF6)
private val OmniPink = Color(0xFFFF4D9E)

private fun omniGlassGradBrush(alpha: Float = 1f): Brush = Brush.linearGradient(
    listOf(
        OmniBlue.copy(alpha = alpha),
        OmniViolet.copy(alpha = alpha),
        OmniPink.copy(alpha = alpha)
    )
)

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

    val lg = LocalLiquidGlass.current
    val brandAccent = if (lg.isActive) OmniBlue else SpotifyGreen
    val accent = lgAccent()
    val secondary = lgSecondary()
    val onAccent = lgOnAccent()
    ModalBottomSheet(onDismissRequest = { vm.setShowStatsSheet(false) }, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Box(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp))
                    .background(
                        if (lg.isActive) omniGlassGradBrush()
                        else Brush.linearGradient(listOf(Color(0xFF1DB954), Color(0xFF1E3264)))
                    )
                    .then(if (lg.isActive) Modifier.liquidGlassTopBevel(20.dp) else Modifier)
                    .padding(18.dp)
            ) {
                Column {
                    Text("OMNIBEAT WRAPPED", color = onAccent, fontWeight = FontWeight.Black, fontSize = 11.sp, letterSpacing = 1.sp)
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
                        Text("${idx + 1}", color = brandAccent, fontWeight = FontWeight.Black, modifier = Modifier.width(24.dp))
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
                        Text("${plays}x", color = brandAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    val topArtTxt = topArtists.take(3).joinToString(", ") { it.key }
                    val summary = "OmniBeat Wrapped: $totalMin ${str.t("דקות האזנה", "min listened")}! ${if (topArtTxt.isNotBlank()) "Top: $topArtTxt" else ""}"
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"; putExtra(Intent.EXTRA_TEXT, summary)
                    }, "Wrapped"))
                },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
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
    val lg = LocalLiquidGlass.current
    val brandAccent = if (lg.isActive) OmniBlue else SpotifyGreen
    val str = state.strings
    var histQuery by remember { mutableStateOf("") }
    var histFilter by remember { mutableIntStateOf(0) } // 0=All, 1=Songs, 2=Podcasts

    val filteredHistory = remember(state.recentTracks, histQuery, histFilter) {
        val byType = when (histFilter) {
            1 -> state.recentTracks.filterNot { it.isPodcastOrAudiobook }
            2 -> state.recentTracks.filter { it.isPodcastOrAudiobook }
            else -> state.recentTracks
        }
        val q = histQuery.trim().lowercase()
        if (q.isBlank()) byType
        else byType.filter { it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q) }
    }

    ModalBottomSheet(onDismissRequest = { vm.setShowHistorySheet(false) }, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).imePadding()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${str.listeningHistory} (${state.recentTracks.size})", fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                if (state.recentTracks.isNotEmpty()) {
                    TextButton(onClick = { vm.clearRecentHistory() }) {
                        Text(str.t("נקה הכל", "Clear All"), color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (state.recentTracks.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = histQuery,
                    onValueChange = { histQuery = it },
                    placeholder = { Text(str.t("חפש בהיסטוריית השמעות...", "Search listening history..."), fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = brandAccent, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (histQuery.isNotEmpty()) {
                            IconButton(onClick = { histQuery = "" }) {
                                Icon(Icons.Rounded.Close, "Clear", tint = SpotifySubtle, modifier = Modifier.size(17.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    item {
                        FilterChip(selected = histFilter == 0, onClick = { histFilter = 0 }, label = { Text(str.t("הכל", "All"), fontSize = 11.5.sp) })
                    }
                    item {
                        FilterChip(selected = histFilter == 1, onClick = { histFilter = 1 }, label = { Text(str.t("שירים", "Songs"), fontSize = 11.5.sp) })
                    }
                    item {
                        FilterChip(selected = histFilter == 2, onClick = { histFilter = 2 }, label = { Text(str.t("פודקאסטים", "Podcasts"), fontSize = 11.5.sp) })
                    }
                    if (filteredHistory.isNotEmpty()) {
                        item {
                            AssistChip(
                                onClick = { vm.setShowHistorySheet(false); vm.playTrack(filteredHistory.first(), filteredHistory) },
                                leadingIcon = { Icon(Icons.Rounded.PlayArrow, null, tint = brandAccent, modifier = Modifier.size(16.dp)) },
                                label = { Text(str.t("נגן הכל", "Play All"), fontSize = 11.5.sp) }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = { vm.saveRecentHistoryAsPlaylist(filteredHistory) },
                                leadingIcon = { Icon(Icons.Rounded.PlaylistAdd, null, tint = brandAccent, modifier = Modifier.size(16.dp)) },
                                label = { Text(str.t("שמור כפלייליסט", "Save Playlist"), fontSize = 11.5.sp) }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (state.recentTracks.isEmpty()) {
                Text(str.t("עדיין אין היסטוריית השמעות.", "No listening history yet."), color = SpotifySubtle, modifier = Modifier.padding(vertical = 24.dp))
            } else if (filteredHistory.isEmpty()) {
                Text(str.t("לא נמצאו תוצאות תואמות בהיסטוריה.", "No matching history items."), color = SpotifySubtle, modifier = Modifier.padding(vertical = 24.dp))
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    items(filteredHistory, key = { "hist_${it.id}" }) { trk ->
                        TrackRowItem(
                            track = trk,
                            isOffline = trk.id in state.offlineTrackIds,
                            isDownloading = trk.id in state.downloadingIds,
                            downloadPct = state.downloadProgress[trk.id],
                            isPlayingCurrent = state.currentTrack?.id == trk.id,
                            isAudioPlaying = state.isPlaying,
                            onClick = { vm.setShowHistorySheet(false); vm.playTrack(trk, filteredHistory) },
                            onDownloadClick = { vm.downloadOffline(trk) },
                            onMoreClick = { vm.openTrackOptions(trk) },
                            isLiked = state.likedTracks.any { it.id == trk.id },
                            onLikeClick = { vm.toggleLike(trk) },
                            onSwipeQueue = { vm.addToQueue(trk) },
                            onSwipeSnooze = { vm.toggleSnoozeTrack(trk) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

// =====================================================================
// 3. REBUILT MULTI-TRANSPORT LIVE CHAT & FRIENDS SHEET (MQTT-WS + Relay-WS + Wi-Fi P2P + E2EE)
// =====================================================================
@Composable
fun MessagesAndFriendsSheet(state: UiState, vm: AppViewModel) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var msgInput by remember { mutableStateOf("") }
    var showAddRoomPanel by remember { mutableStateOf(false) }
    var showDiagnosticsPanel by remember { mutableStateOf(false) }
    var newFriendName by remember { mutableStateOf("") }
    var joinRoomCode by remember { mutableStateOf("") }
    var showSharePlaylistPicker by remember { mutableStateOf(false) }
    var showRenameRoomDialog by remember { mutableStateOf(false) }
    var renameRoomInput by remember(state.activeChatFriend) { mutableStateOf(state.activeChatFriend) }
    var showEditMyNameDialog by remember { mutableStateOf(false) }
    var myNameInput by remember(state.settings.jamUserDisplayName) { mutableStateOf(state.settings.jamUserDisplayName) }
    var showRemoveFriendConfirm by remember { mutableStateOf(false) }
    var replyingToMsg by remember(state.activeChatFriend) { mutableStateOf<ChatMessage?>(null) }
    var activeReactionTargetId by remember(state.activeChatFriend) { mutableStateOf<String?>(null) }

    val activeFriendName = state.activeChatFriend
    val activeFriendObj = state.friends.firstOrNull { it.name == activeFriendName }
    val activeRoomCode = activeFriendObj?.roomCode.orEmpty().uppercase()
    val isLiveRoomActive = activeRoomCode.length >= 4
    val diag = state.chatDiagnostics
    val onlinePeers = state.chatOnlinePeersByRoom[activeRoomCode].orEmpty()
    val peerActivity = state.chatPeerActivityByRoom[activeRoomCode]
    val typingPeer = state.chatTypingPeerByRoom[activeRoomCode]
    val threadMessages = remember(state.messages, activeFriendName) {
        state.messages.filter { it.friendThread == activeFriendName }
    }
    val chatListState = rememberLazyListState()

    LaunchedEffect(threadMessages.size, activeFriendName, typingPeer) {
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
        val activeReply = replyingToMsg
        val detectedBlend = BlendTasteCodec.decodeTaste(clean)
        if (detectedBlend != null) {
            val blendLink = SonifyShareLinks.blendUrl(SonifyShareLinks.extractFirstLinkFromSharedText(clean))
            val cleanCaption = stripRawBlendLinkFromText(clean).ifBlank {
                str.t("הזמנת Blend מוזיקלי מ-${detectedBlend.name}!", "Music Blend invite from ${detectedBlend.name}!")
            }
            vm.sendMessage(text = cleanCaption, friendThread = activeFriendName, sharedBlendCode = blendLink, replyTo = activeReply)
            msgInput = ""
            replyingToMsg = null
            return
        }
        val detectedBundle = SonifyShareLinks.parsePlaylistBundleUrl(clean)
        if (detectedBundle != null) {
            val plLink = SonifyShareLinks.extractFirstLinkFromSharedText(clean)
            val cntTxt = if (detectedBundle.totalTracks > 0) " (${detectedBundle.totalTracks} ${str.songs})" else ""
            vm.sendMessage(
                text = str.t("פלייליסט משותף: \"${detectedBundle.name}\"$cntTxt", "Shared playlist: \"${detectedBundle.name}\"$cntTxt"),
                friendThread = activeFriendName,
                sharedPlaylistName = "${detectedBundle.name}$cntTxt",
                sharedPlaylistCode = plLink,
                replyTo = activeReply
            )
            msgInput = ""
            replyingToMsg = null
            return
        }
        val detectedPl = BlendTasteCodec.decodeSharedPlaylist(clean)
        if (detectedPl != null) {
            val plLink = SonifyShareLinks.extractFirstLinkFromSharedText(clean)
            vm.sendMessage(
                text = str.t("פלייליסט משותף: \"${detectedPl.name}\" (${detectedPl.trackIds.size} שירים)", "Shared playlist: \"${detectedPl.name}\" (${detectedPl.trackIds.size} songs)"),
                friendThread = activeFriendName,
                sharedPlaylistName = "${detectedPl.name} (${detectedPl.trackIds.size} ${str.songs})",
                sharedPlaylistCode = plLink,
                replyTo = activeReply
            )
            msgInput = ""
            replyingToMsg = null
            return
        }
        vm.sendMessage(text = clean, friendThread = activeFriendName, replyTo = activeReply)
        msgInput = ""
        replyingToMsg = null
    }

    val shareablePlaylistsWithCounts = remember(state.playlists, state.likedTracks) {
        buildList {
            if (state.likedTracks.any { it.source == StreamSource.YOUTUBE && it.id.length == 11 }) {
                val likedPl = Playlist(
                    id = "virtual_liked",
                    name = str.likedSongs,
                    creator = vm.effectiveJamName(),
                    tracks = state.likedTracks
                )
                add(likedPl to BlendTasteCodec.shareableTrackStubs(likedPl).size)
            }
            state.playlists.filter { BlendTasteCodec.canSharePlaylist(it) }.forEach { pl ->
                add(pl to BlendTasteCodec.shareableTrackStubs(pl).size)
            }
        }
    }
    val chatSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val lg = LocalLiquidGlass.current
    val brandAccent = if (lg.isActive) OmniBlue else SpotifyGreen
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    ModalBottomSheet(
        onDismissRequest = { vm.setShowMessagesSheet(false) },
        sheetState = chatSheetState,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).imePadding()) {
            // Row 1: Clean Header Title + Action Icons (Zero Squashing!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = str.t("צ'אט וחברים", "Chat & Friends"),
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .then(if (lg.isActive) Modifier.liquidGlassPill(selected = false) else Modifier.clip(RoundedCornerShape(50)).background(SpotifyCard))
                            .clickable {
                                myNameInput = state.settings.jamUserDisplayName
                                showEditMyNameDialog = true
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Rounded.Person, null, tint = brandAccent, modifier = Modifier.size(13.dp))
                            Text(
                                text = state.settings.jamUserDisplayName.ifBlank { str.t("הגדר שם", "Set Name") },
                                color = if (state.settings.jamUserDisplayName.isNotBlank()) SpotifyWhite else brandAccent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 84.dp)
                            )
                        }
                    }
                    IconButton(onClick = { showAddRoomPanel = !showAddRoomPanel }, modifier = Modifier.size(36.dp)) {
                        Icon(if (showAddRoomPanel) Icons.Rounded.Close else Icons.Rounded.PersonAdd, "New Room", tint = brandAccent, modifier = Modifier.size(21.dp))
                    }
                    if (isLiveRoomActive) {
                        IconButton(onClick = { showDiagnosticsPanel = !showDiagnosticsPanel }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.NetworkCheck, "Network", tint = if (diag.anyConnected) brandAccent else Color(0xFFFFB74D), modifier = Modifier.size(20.dp))
                        }
                    }
                    if (activeFriendName != "כללי") {
                        IconButton(onClick = { renameRoomInput = activeFriendName; showRenameRoomDialog = true }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Edit, "Rename", tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { showRemoveFriendConfirm = true }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.DeleteOutline, "Remove", tint = Color(0xFFFF8A80), modifier = Modifier.size(19.dp))
                        }
                    }
                }
            }

            // Row 2: Live Connection, E2EE & Online Peers Status Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .clickable(enabled = isLiveRoomActive) { showDiagnosticsPanel = !showDiagnosticsPanel },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f)) {
                    if (isLiveRoomActive) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        state.settings.offlineMode -> Color(0xFFFF6B6B)
                                        diag.anyConnected -> brandAccent
                                        else -> Color(0xFFFFB74D)
                                    }
                                )
                        )
                    }
                    Text(
                        text = when {
                            !isLiveRoomActive -> str.t("פתקים אישיים (מקומי) • לחץ + לפתיחת חדר חי מוצפן", "Personal notes • Tap + to open a live encrypted room")
                            state.settings.offlineMode -> str.t("מצב אופליין • Wi-Fi ישיר בלבד", "Offline Mode • Local Wi-Fi P2P only")
                            onlinePeers.isNotEmpty() -> str.t("אונליין בחדר: ${onlinePeers.joinToString(", ")} • מוצפן", "Online: ${onlinePeers.joinToString(", ")} • E2EE")
                            diag.anyConnected -> "${str.t("מחובר", "Connected")}: ${state.chatTransportSummary.ifBlank { "Mesh" }} • ${str.t("ממתין לחבר", "Waiting for peer")}"
                            else -> str.t("מתחבר לרשת התקשורת...", "Connecting to real-time mesh...")
                        },
                        color = if (onlinePeers.isNotEmpty() || (isLiveRoomActive && diag.anyConnected)) brandAccent else SpotifySubtle,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (isLiveRoomActive) {
                    Text(
                        text = diag.lastPingMs?.let { "${it}ms" } ?: str.t("אבחון ▾", "Net ▾"),
                        color = SpotifySubtle,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Expandable Real-Time Multi-Transport Diagnostics & Live Ping Card
            if (isLiveRoomActive && showDiagnosticsPanel) {
                Spacer(Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp) else Modifier),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard),
                    shape = RoundedCornerShape(if (lg.isActive) 16.dp else 12.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(str.t("ערוצי תקשורת חיים (הצפנת AES-256 מקצה לקצה)", "Live Encrypted Mesh Transports (AES-256 E2EE)"), color = brandAccent, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TransportStatusPill("MQTT-WS", diag.mqttConnected, diag.mqttBrokerName, Modifier.weight(1f))
                            TransportStatusPill("Relay-WS", diag.ntfyWsConnected, "12h", Modifier.weight(1f))
                            TransportStatusPill(str.t("Wi-Fi ישיר", "Wi-Fi P2P"), diag.lanUdpActive, "LAN", Modifier.weight(1f))
                        }
                        diag.lastPingMs?.let { ms ->
                            Text(
                                str.t("פינג אחרון מאומת: ${ms}ms (${diag.lastPingVia})", "Last verified round-trip ping: ${ms}ms (${diag.lastPingVia})"),
                                color = brandAccent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { vm.runLiveChatPingTest() },
                                enabled = !diag.isTestingPing,
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text(if (diag.isTestingPing) "..." else str.t("בדוק פינג", "Ping Test"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { vm.syncActiveChatHistoryNow() },
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text(str.t("סנכרן הודעות", "Sync History"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { vm.reconnectActiveChatRoom() },
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier.weight(0.9f).height(34.dp)
                            ) {
                                Text(str.t("חבר מחדש", "Reconnect"), color = brandAccent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Friend / Room Chips Row with Live Online Dot + Unread Counters
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    val sel = activeFriendName == "כללי"
                    FilterChip(
                        selected = sel,
                        onClick = { vm.selectChatFriend("כללי") },
                        label = { Text(str.t("פתקים אישיים", "Personal Notes"), fontSize = 12.sp) }
                    )
                }
                items(state.friends, key = { "fr_${it.name}_${it.roomCode}" }) { fr ->
                    val sel = activeFriendName == fr.name
                    val unread = state.unreadChatCounts[fr.name] ?: 0
                    val peersHere = state.chatOnlinePeersByRoom[fr.roomCode.uppercase()].orEmpty()
                    FilterChip(
                        selected = sel,
                        onClick = { vm.selectChatFriend(fr.name) },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                if (fr.roomCode.isNotBlank()) {
                                    Box(
                                        Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(if (peersHere.isNotEmpty() || (sel && diag.anyConnected)) accent else accent.copy(alpha = 0.55f))
                                    )
                                }
                                Text(fr.name, fontSize = 12.sp)
                                if (unread > 0) {
                                    Box(
                                        modifier = Modifier.clip(CircleShape).then(if (lg.isActive) Modifier.background(omniGlassGradBrush()) else Modifier.background(brandAccent)).padding(horizontal = 5.dp, vertical = 1.dp)
                                    ) {
                                        Text("$unread", color = onAccent, fontSize = 9.5.sp, fontWeight = FontWeight.Black)
                                    }
                                }
                            }
                        }
                    )
                }
            }

            // Live Peer Now-Playing Banner (shows what your friend in this room is listening to right now!)
            if (isLiveRoomActive && peerActivity != null) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 12.dp, tintColor = accent, tintStrength = 0.28f)
                            else Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFF172C22))
                        )
                        .clickable {
                            vm.setShowMessagesSheet(false)
                            vm.selectTab(MainTab.SEARCH)
                            vm.performSearch(peerActivity.second)
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Headphones, null, tint = brandAccent, modifier = Modifier.size(16.dp))
                    Text(
                        text = str.t("${peerActivity.first} שומע עכשיו: ${peerActivity.second}", "${peerActivity.first} is listening to: ${peerActivity.second}"),
                        color = SpotifyWhite,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Rounded.PlayArrow, null, tint = brandAccent, modifier = Modifier.size(16.dp))
                }
            }

            // Create / Join Cloudless Live Room Panel
            if (showAddRoomPanel) {
                Spacer(Modifier.height(10.dp))
                Card(
                    modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard),
                    shape = RoundedCornerShape(if (lg.isActive) 18.dp else 14.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(str.t("פתח חדר צ'אט חי מוצפן (ללא חשבון)", "Open Encrypted Live Chat Room (Zero Accounts)"), color = brandAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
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
                                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent())
                            ) { Text(str.t("פתח", "Open"), fontWeight = FontWeight.Bold) }
                        }
                        HorizontalDivider(color = SpotifyDarkSurface)
                        Text(str.t("או הצטרף לחדר קיים (קוד, הודעת וואטסאפ, קישור או QR):", "Or join an existing room (code, WhatsApp text, link or QR):"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = joinRoomCode, onValueChange = { joinRoomCode = it },
                                placeholder = { Text(str.t("קוד 6 תווים או הדבק הזמנה...", "6-char code or paste invite...")) },
                                singleLine = true, modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val raw = joinRoomCode.trim()
                                    if (raw.isBlank()) {
                                        vm.notifyStatus(str.t("הדבק קוד חדר או הודעת הזמנה", "Paste a room code or invite message"))
                                    } else {
                                        val (code, _) = extractSmartRoomCodeFromInput(raw)
                                        if (code.length >= 4) {
                                            vm.joinLiveChatRoom(raw, newFriendName)
                                            joinRoomCode = ""
                                            newFriendName = ""
                                            showAddRoomPanel = false
                                        } else if (raw.contains("http", true) || raw.contains("sonify", true)) {
                                            vm.handleIncomingDeepLink(raw)
                                            joinRoomCode = ""
                                            showAddRoomPanel = false
                                        } else {
                                            vm.notifyStatus(str.t("לא זוהה קוד חדר תקין (נדרשים 4–10 תווים)", "No valid room code detected (4-10 chars)"))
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
                                Icon(Icons.Rounded.ContentPaste, null, tint = brandAccent, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(str.t("הדבק", "Paste"), color = SpotifyWhite, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    val opts = ScanOptions().apply {
                                        setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                        setPrompt(str.t("סרוק קוד QR של חדר צ'אט ב-OmniBeat", "Scan OmniBeat Chat Room QR"))
                                        setBeepEnabled(false)
                                        setOrientationLocked(false)
                                    }
                                    qrJoinLauncher.launch(opts)
                                },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1.2f)
                            ) {
                                Icon(Icons.Rounded.QrCodeScanner, null, tint = brandAccent, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(str.t("סרוק QR", "Scan QR"), color = SpotifyWhite, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            // Active Room Invite Bar (Code + Copy + Share WhatsApp-friendly text + QR)
            if (isLiveRoomActive) {
                Spacer(Modifier.height(8.dp))
                val inviteLink = SonifyShareLinks.chatRoomUrl(activeRoomCode, vm.effectiveJamName())
                val shareInviteBody = if (isEn) {
                    "Join my encrypted OmniBeat Music Chat!\nRoom Code: $activeRoomCode\n$inviteLink"
                } else {
                    "הצטרף לצ'אט המוזיקה החי שלי ב-OmniBeat!\nקוד חדר: $activeRoomCode\n(פתח צ'אט -> + -> הדבק קוד $activeRoomCode)\n$inviteLink"
                }
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .then(
                            if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 12.dp, tintColor = accent, tintStrength = 0.24f)
                            else Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFF1A2E25))
                        )
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.clickable {
                            clipboard.setText(AnnotatedString(activeRoomCode))
                            vm.notifyStatus(str.t("קוד החדר $activeRoomCode הועתק!", "Room code $activeRoomCode copied!"))
                        }
                    ) {
                        Icon(Icons.Rounded.Lock, null, tint = brandAccent, modifier = Modifier.size(14.dp))
                        Text("${str.t("קוד חדר", "Room")}: $activeRoomCode", color = brandAccent, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(activeRoomCode))
                                vm.notifyStatus(str.t("קוד החדר $activeRoomCode הועתק ללוח!", "Room code $activeRoomCode copied!"))
                            },
                            modifier = Modifier.size(30.dp)
                        ) { Icon(Icons.Rounded.ContentCopy, "Copy Code", tint = SpotifyWhite, modifier = Modifier.size(16.dp)) }
                        IconButton(
                            onClick = {
                                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareInviteBody)
                                }, "Chat Invite"))
                            },
                            modifier = Modifier.size(30.dp)
                        ) { Icon(Icons.Rounded.Share, "Share", tint = brandAccent, modifier = Modifier.size(16.dp)) }
                        IconButton(onClick = { vm.setShowMessagesSheet(false); vm.setShowCodeFor("${str.t("צ'אט", "Chat")} • $activeFriendName" to inviteLink) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.QrCode2, "QR", tint = SpotifyWhite, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Fixed-height Messages Feed + Zero-Jump Floating Playlist Picker & Preparing Overlay
            val feedHeight = if (showAddRoomPanel || showDiagnosticsPanel) 185.dp else 285.dp
            Box(modifier = Modifier.fillMaxWidth().height(feedHeight)) {
            if (threadMessages.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (isLiveRoomActive) {
                        val inviteLink = SonifyShareLinks.chatRoomUrl(activeRoomCode, vm.effectiveJamName())
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp) else Modifier.clip(RoundedCornerShape(14.dp)).background(SpotifyCard))
                                .padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(str.t("שלח את קוד החדר לחבר כדי להתחיל לצ'וטט חי:", "Send this room code to your friend to chat live:"), color = SpotifySubtle, fontSize = 12.sp, textAlign = TextAlign.Center)
                            Text(activeRoomCode, color = brandAccent, fontSize = 24.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(activeRoomCode))
                                        vm.notifyStatus(str.t("קוד $activeRoomCode הועתק!", "Copied $activeRoomCode!"))
                                    },
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp)
                                ) { Text(str.t("העתק קוד", "Copy Code"), color = SpotifyWhite, fontSize = 12.sp) }
                                Button(
                                    onClick = {
                                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, "הצטרף לצ'אט שלי ב-OmniBeat!\nקוד חדר: $activeRoomCode\n$inviteLink")
                                        }, "Invite"))
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp)
                                ) { Text(str.t("שתף הזמנה", "Share Invite"), fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                            }
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(str.t("כאן נשמרים פתקים, שירים וקישורים אישיים.\nלצ'אט חי עם חבר לחץ על הכפתור למטה:", "Personal notes & saved links live here.\nTo chat live with a friend, tap below:"), color = SpotifySubtle, fontSize = 12.5.sp, textAlign = TextAlign.Center)
                            Button(
                                onClick = { showAddRoomPanel = true },
                                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                                shape = RoundedCornerShape(50)
                            ) {
                                Icon(Icons.Rounded.PersonAdd, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(str.t("פתח / הצטרף לחדר חי", "Open / Join Live Room"), fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = chatListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = if (showSharePlaylistPicker || state.isPreparingShareLink) 68.dp else 4.dp),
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
                                colors = CardDefaults.cardColors(
                                    containerColor = when {
                                        lg.isActive -> Color.Transparent
                                        isMe -> Color(0xFF1A3A2E)
                                        else -> SpotifyCard
                                    }
                                ),
                                shape = RoundedCornerShape(if (lg.isActive) 16.dp else 14.dp),
                                modifier = Modifier
                                    .widthIn(max = 304.dp)
                                    .then(
                                        if (lg.isActive) Modifier.liquidGlassCard(
                                            cornerRadius = 16.dp,
                                            tintColor = if (isMe) accent else Color.White,
                                            tintStrength = if (isMe) 0.34f else 0.08f,
                                            activeGlow = isMe
                                        ) else Modifier
                                    )
                            ) {
                                Column(modifier = Modifier.padding(11.dp)) {
                                    // Top Row: Sender, Time, Honest 4-Stage Delivery Tick, Reply, React, Delete
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (isMe) str.t("אתה", "You") else m.sender.ifBlank { activeFriendName },
                                            color = if (isMe) brandAccent.copy(alpha = 0.9f) else brandAccent,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            if (clockStr.isNotBlank()) {
                                                Text(clockStr, color = SpotifyMuted, fontSize = 10.sp)
                                            }
                                            if (isMe && isLiveRoomActive) {
                                                val (tickIcon, tickTint) = when {
                                                    m.deliveryFailed || m.deliveryStatus == "FAILED" -> Icons.Rounded.ErrorOutline to Color(0xFFFF8A80)
                                                    m.deliveryStatus == "SENDING" -> Icons.Rounded.Schedule to SpotifyMuted
                                                    m.deliveryStatus == "DELIVERED" -> Icons.Rounded.DoneAll to brandAccent
                                                    else -> Icons.Rounded.Done to SpotifySubtle
                                                }
                                                Icon(tickIcon, null, tint = tickTint, modifier = Modifier.size(13.dp))
                                            }
                                            Icon(
                                                Icons.Rounded.Reply,
                                                contentDescription = "Reply",
                                                tint = SpotifyMuted.copy(alpha = 0.85f),
                                                modifier = Modifier.size(14.dp).clickable { replyingToMsg = m }
                                            )
                                            Icon(
                                                Icons.Rounded.AddReaction,
                                                contentDescription = "React",
                                                tint = SpotifyMuted.copy(alpha = 0.85f),
                                                modifier = Modifier.size(14.dp).clickable {
                                                    activeReactionTargetId = if (activeReactionTargetId == m.id) null else m.id
                                                }
                                            )
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = "Delete",
                                                tint = SpotifyMuted.copy(alpha = 0.7f),
                                                modifier = Modifier.size(14.dp).clickable { vm.deleteChatMessage(m.id) }
                                            )
                                        }
                                    }

                                    // Quoted Reply Preview Block
                                    if (!m.replyToPreview.isNullOrBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Color.Black.copy(alpha = 0.28f))
                                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                        ) {
                                            Text(m.replyToSender.orEmpty(), color = brandAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            Text(m.replyToPreview, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }

                                    if (displayBodyText.isNotBlank()) {
                                        Spacer(Modifier.height(3.dp))
                                        Text(displayBodyText, color = SpotifyWhite, fontSize = 14.sp)
                                    }

                                    // Blend Rich Card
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
                                                        putExtra(Intent.EXTRA_TEXT, "בוא ניצור Blend ב-OmniBeat!\n$resolvedBlendCode")
                                                    }, "Share Blend"))
                                                },
                                                modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.3f))
                                            ) { Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite, modifier = Modifier.size(16.dp)) }
                                        }
                                    }

                                    // Actionable Embedded Link Button
                                    if (embeddedLink != null && resolvedBlendCode == null && m.sharedTrack == null && m.sharedPlaylistCode.isNullOrBlank() && m.sharedJamCode.isNullOrBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        OutlinedButton(
                                            onClick = {
                                                vm.setShowMessagesSheet(false)
                                                vm.handleIncomingDeepLink(embeddedLink)
                                            },
                                            shape = RoundedCornerShape(50),
                                            border = BorderStroke(1.dp, brandAccent),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.fillMaxWidth().height(34.dp)
                                        ) {
                                            Icon(Icons.Rounded.OpenInNew, null, tint = brandAccent, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = when {
                                                    embeddedLink.contains("jam", true) -> str.t("הצטרף ל-Jam באפליקציה", "Join Jam in App")
                                                    embeddedLink.contains("chat", true) -> str.t("הצטרף לחדר צ'אט", "Join Chat Room")
                                                    embeddedLink.contains("plshare", true) || embeddedLink.contains("plbundle", true) || embeddedLink.contains("playlist", true) -> str.t("פתח פלייליסט ב-OmniBeat", "Open Playlist in OmniBeat")
                                                    else -> str.t("פתח ב-OmniBeat", "Open in OmniBeat")
                                                },
                                                color = SpotifyWhite,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }

                                    // Shared Track Card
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
                                            Icon(Icons.Rounded.PlayArrow, null, tint = brandAccent, modifier = Modifier.size(22.dp))
                                        }
                                    }

                                    // Shared Playlist Card
                                    if (!m.sharedPlaylistCode.isNullOrBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                            OutlinedButton(
                                                onClick = { vm.setShowMessagesSheet(false); vm.openSonifyCodeOrLink(m.sharedPlaylistCode) },
                                                shape = RoundedCornerShape(50),
                                                border = BorderStroke(1.dp, brandAccent.copy(alpha = 0.7f)),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.Rounded.QueueMusic, null, tint = brandAccent, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(m.sharedPlaylistName ?: str.t("פתח פלייליסט משותף", "Open Shared Playlist"), color = SpotifyWhite, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            IconButton(
                                                onClick = {
                                                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(Intent.EXTRA_TEXT, "${m.sharedPlaylistName ?: "פלייליסט"} ב-OmniBeat:\n${m.sharedPlaylistCode}")
                                                    }, str.t("שתף פלייליסט", "Share Playlist")))
                                                },
                                                modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.3f))
                                            ) { Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite, modifier = Modifier.size(16.dp)) }
                                        }
                                    }

                                    // Shared Jam Invite Card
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
                                                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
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
                                                        putExtra(Intent.EXTRA_TEXT, "הצטרף לחדר ה-Jam החי שלי ב-OmniBeat! קוד: ${m.sharedJamCode}\n$jamInviteLink")
                                                    }, "Share Jam"))
                                                },
                                                modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.3f))
                                            ) { Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite, modifier = Modifier.size(16.dp)) }
                                        }
                                    }

                                    // Quick Reaction Picker Row
                                    if (activeReactionTargetId == m.id) {
                                        Spacer(Modifier.height(6.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            listOf("❤️", "🔥", "😂", "👍", "🎧").forEach { em ->
                                                Box(
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .background(Color.Black.copy(alpha = 0.35f))
                                                        .clickable {
                                                            vm.toggleMessageReaction(m.id, em)
                                                            activeReactionTargetId = null
                                                        }
                                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                                ) { Text(em, fontSize = 15.sp) }
                                            }
                                        }
                                    }

                                    // Existing Reactions Strip
                                    if (m.reactions.isNotEmpty()) {
                                        Spacer(Modifier.height(5.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            m.reactions.entries.forEach { (em, cnt) ->
                                                Row(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(50))
                                                        .background(Color.Black.copy(alpha = 0.32f))
                                                        .clickable { vm.toggleMessageReaction(m.id, em) }
                                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    Text(em, fontSize = 12.sp)
                                                    if (cnt > 1) Text("$cnt", color = SpotifyWhite, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                    }

                                    // Failed delivery retry pill
                                    if ((m.deliveryFailed || m.deliveryStatus == "FAILED") && isMe && isLiveRoomActive) {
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

                    if (!typingPeer.isNullOrBlank()) {
                        item(key = "typing_indicator") {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(SpotifyCard)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(str.t("$typingPeer מקליד/ה...", "$typingPeer is typing..."), color = brandAccent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

                // Zero-Jump Floating Playlist Picker Overlay (top-level helper avoids ColumnScope receiver conflict!)
                ChatPlaylistPickerOverlay(
                    visible = showSharePlaylistPicker && !state.isPreparingShareLink && shareablePlaylistsWithCounts.isNotEmpty(),
                    playlistsWithCounts = shareablePlaylistsWithCounts,
                    isPreparing = state.isPreparingShareLink,
                    onSelectPlaylist = { pl ->
                        vm.sharePlaylistToChatUnlimited(pl, activeFriendName)
                        replyingToMsg = null
                        showSharePlaylistPicker = false
                    },
                    onClose = { showSharePlaylistPicker = false },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                )

                // Zero-Jump Floating Preparing Banner Overlay
                ChatPreparingShareOverlay(
                    visible = state.isPreparingShareLink,
                    label = str.t("מכין ושולח פלייליסט ללא הגבלה...", "Preparing & sending unlimited playlist..."),
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                )
            }

            Spacer(Modifier.height(8.dp))

            // Quick Share Chips inside Chat (Pinned — NEVER jumps vertically!)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.currentTrack?.let { cur ->
                    item {
                        AssistChip(
                            onClick = {
                                showSharePlaylistPicker = false
                                vm.sendMessage(
                                    text = str.t("שמע מה אני שומע עכשיו!", "Listen to what's playing!"),
                                    sharedTrack = cur,
                                    timestampSec = (state.positionMs / 1000L).toInt(),
                                    friendThread = activeFriendName,
                                    replyTo = replyingToMsg
                                )
                                replyingToMsg = null
                            },
                            leadingIcon = { Icon(Icons.Rounded.MusicNote, null, tint = brandAccent, modifier = Modifier.size(16.dp)) },
                            label = { Text(str.t("שלח שיר נוכחי", "Send Now Playing"), fontSize = 11.5.sp) }
                        )
                    }
                }
                if (shareablePlaylistsWithCounts.isNotEmpty()) {
                    item {
                        FilterChip(
                            selected = showSharePlaylistPicker,
                            onClick = { showSharePlaylistPicker = !showSharePlaylistPicker },
                            leadingIcon = { Icon(Icons.Rounded.QueueMusic, null, tint = brandAccent, modifier = Modifier.size(16.dp)) },
                            label = { Text(str.t("שלח פלייליסט", "Send Playlist"), fontSize = 11.5.sp) }
                        )
                    }
                }
                item {
                    AssistChip(
                        onClick = {
                            showSharePlaylistPicker = false
                            val blendLink = SonifyShareLinks.blendUrl(vm.buildMyBlendTasteCode())
                            vm.sendMessage(
                                text = str.t("בוא ניצור Blend מוזיקלי משותף!", "Let's build a Blend together!"),
                                friendThread = activeFriendName,
                                sharedBlendCode = blendLink
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.Diversity2, null, tint = brandAccent, modifier = Modifier.size(16.dp)) },
                        label = { Text(str.t("שלח Blend", "Send Blend"), fontSize = 11.5.sp) }
                    )
                }
                item {
                    AssistChip(
                        onClick = {
                            showSharePlaylistPicker = false
                            vm.inviteFriendToJam(activeFriendName)
                        },
                        leadingIcon = { Icon(Icons.Rounded.Groups, null, tint = brandAccent, modifier = Modifier.size(16.dp)) },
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

            // Active Reply Bar above input
            replyingToMsg?.let { r ->
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SpotifyCard)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${str.t("משיב ל-", "Replying to ")}${if (r.isFromMe) str.t("אתה", "You") else r.sender}",
                            color = brandAccent,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            r.text.ifBlank { r.sharedTrack?.title ?: r.sharedPlaylistName ?: "🎵" },
                            color = SpotifySubtle,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { replyingToMsg = null }, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Rounded.Close, "Cancel Reply", tint = SpotifySubtle, modifier = Modifier.size(16.dp))
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Input Row with Live Typing Broadcast
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = msgInput,
                    onValueChange = {
                        msgInput = it
                        if (isLiveRoomActive && it.isNotBlank()) vm.onChatTypingInputChanged(it)
                    },
                    placeholder = { Text(str.t("כתוב הודעה או הדבק קישור...", "Write a message or paste a link...")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submitTextMessage() }),
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { submitTextMessage() },
                    modifier = Modifier.size(46.dp).clip(CircleShape).background(accent)
                ) { Icon(Icons.Rounded.Send, "Send", tint = onAccent) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showEditMyNameDialog) {
        AlertDialog(
            onDismissRequest = { showEditMyNameDialog = false },
            containerColor = lgSheetBg(),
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
                    Text(str.save, color = brandAccent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { showEditMyNameDialog = false }) { Text(str.cancel, color = SpotifySubtle) } }
        )
    }

    if (showRenameRoomDialog && activeFriendName != "כללי") {
        AlertDialog(
            onDismissRequest = { showRenameRoomDialog = false },
            containerColor = lgSheetBg(),
            title = { Text(str.t("שינוי שם חדר הצ'אט", "Rename Chat Room"), color = SpotifyWhite) },
            text = { OutlinedTextField(value = renameRoomInput, onValueChange = { renameRoomInput = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { vm.renameFriend(activeFriendName, renameRoomInput); showRenameRoomDialog = false }) {
                    Text(str.save, color = brandAccent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { showRenameRoomDialog = false }) { Text(str.cancel, color = SpotifySubtle) } }
        )
    }

    if (showRemoveFriendConfirm && activeFriendName != "כללי") {
        AlertDialog(
            onDismissRequest = { showRemoveFriendConfirm = false },
            containerColor = lgSheetBg(),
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

@Composable
private fun ChatPlaylistPickerOverlay(
    visible: Boolean,
    playlistsWithCounts: List<Pair<Playlist, Int>>,
    isPreparing: Boolean,
    onSelectPlaylist: (Playlist) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lg = LocalLiquidGlass.current
    val brandAccent = if (lg.isActive) OmniBlue else SpotifyGreen
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(140)) + slideInVertically(tween(170)) { it / 2 },
        exit = fadeOut(tween(120)) + slideOutVertically(tween(140)) { it / 2 },
        modifier = modifier
    ) {
        Surface(
            color = if (lg.isActive) Color.Transparent else Color(0xF5181C1A),
            shape = RoundedCornerShape(if (lg.isActive) 16.dp else 14.dp),
            border = if (lg.isActive) null else BorderStroke(1.dp, brandAccent.copy(alpha = 0.45f)),
            shadowElevation = if (lg.isActive) 0.dp else 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 2.dp)
                .then(if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 16.dp, tintColor = Color(0xFF0E1A30), tintStrength = 0.52f) else Modifier)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(playlistsWithCounts, key = { "shpl_${it.first.id}" }) { (pl, shareCount) ->
                        val isRemotePl = pl.isRemote && SonifyShareLinks.isRealRemotePlaylistId(pl.id)
                        FilterChip(
                            selected = false,
                            enabled = !isPreparing,
                            onClick = { onSelectPlaylist(pl) },
                            label = {
                                val suffix = when {
                                    shareCount > 0 -> " ($shareCount)"
                                    isRemotePl -> " (YT)"
                                    else -> ""
                                }
                                Text("${pl.name.take(20)}$suffix", fontSize = 11.5.sp)
                            }
                        )
                    }
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(Icons.Rounded.Close, "Close Picker", tint = SpotifySubtle, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun ChatPreparingShareOverlay(
    visible: Boolean,
    label: String,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(120)),
        exit = fadeOut(tween(120)),
        modifier = modifier
    ) {
        val lg = LocalLiquidGlass.current
        val brandAccent = if (lg.isActive) OmniBlue else SpotifyGreen
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 14.dp, tintColor = lgAccent(), tintStrength = 0.36f, activeGlow = true)
                    else Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xF01A3A2E))
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircularProgressIndicator(color = brandAccent, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
            Text(
                label,
                color = brandAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun TransportStatusPill(name: String, isUp: Boolean, detail: String, modifier: Modifier = Modifier) {
    val lg = LocalLiquidGlass.current
    val brandAccent = if (lg.isActive) OmniBlue else SpotifyGreen
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (isUp) lgHighlightTint() else lgSurfaceBg())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (isUp) brandAccent else Color(0xFF757575))
        )
        Column {
            Text(name, color = if (isUp) SpotifyWhite else SpotifySubtle, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (detail.isNotBlank()) Text(detail, color = if (isUp) brandAccent else SpotifyMuted, fontSize = 9.sp, maxLines = 1)
        }
    }
}

// =====================================================================
// 4. COMPLETE PLAYLIST IMPORT SHEET (YouTube + External Links + Sonify + Plain Text!)
// =====================================================================
@Composable
fun ImportPlaylistSheet(vm: AppViewModel, str: AppStrings) {
    val lg = LocalLiquidGlass.current
    val brandAccent = if (lg.isActive) OmniBlue else SpotifyGreen
    val clipboard = LocalClipboardManager.current
    var nameInput by remember { mutableStateOf("") }
    var rawInput by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = { vm.setShowImportSheet(false) }, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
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
                    Icon(Icons.Rounded.ContentPaste, null, tint = brandAccent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str.t("הדבק מהלוח", "Paste"), color = SpotifyWhite, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = { vm.importPlaylist(nameInput, rawInput) },
                    enabled = rawInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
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
    val lg = LocalLiquidGlass.current
    var pendingDeleteRec by remember { mutableStateOf<DeletedPlaylistRecord?>(null) }
    var showClearAllDialog by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = { vm.setShowRecoverSheet(false) }, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = str.t("שחזור פלייליסטים שנמחקו", "Recover Deleted Playlists"),
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f)
                )
                if (state.deletedPlaylists.isNotEmpty()) {
                    TextButton(
                        onClick = { showClearAllDialog = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            Icons.Rounded.DeleteSweep,
                            contentDescription = str.t("רוקן הכל", "Clear All"),
                            tint = Color(0xFFFF8A80),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = str.t("רוקן הכל", "Clear All"),
                            color = Color(0xFFFF8A80),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            if (state.deletedPlaylists.isEmpty()) {
                Text(str.t("אין פלייליסטים שנמחקו.", "No deleted playlists to recover."), color = SpotifySubtle)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(if (lg.isActive) 8.dp else 4.dp)) {
                    state.deletedPlaylists.forEach { rec ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp).padding(horizontal = 10.dp, vertical = 8.dp)
                                    else Modifier.padding(vertical = 6.dp)
                                ),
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
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = { vm.recoverDeletedPlaylist(rec) },
                                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                Text(str.t("שחזר", "Restore"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            Spacer(Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFFF5252).copy(alpha = 0.14f))
                                    .clickable { pendingDeleteRec = rec },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = str.t("מחק לצמיתות", "Delete permanently"),
                                    tint = Color(0xFFFF8A80),
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }

    pendingDeleteRec?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteRec = null },
            containerColor = lgSheetBg(),
            title = {
                Text(
                    str.t("מחיקה לצמיתות מהשחזור?", "Permanently Delete Playlist?"),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                Text(
                    str.t(
                        "הפלייליסט \"${target.playlist.name}\" יימחק לצמיתות מרשימת השחזור ולא ניתן יהיה לשחזר אותו.",
                        "\"${target.playlist.name}\" will be permanently removed from recovery and cannot be restored."
                    ),
                    color = SpotifySubtle,
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.permanentlyDeleteFromRecovery(target)
                        pendingDeleteRec = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935), contentColor = Color.White),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(str.t("מחק לצמיתות", "Delete"), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteRec = null }) {
                    Text(str.t("ביטול", "Cancel"), color = SpotifySubtle)
                }
            }
        )
    }

    if (showClearAllDialog) {
        AlertDialog(
            onDismissRequest = { showClearAllDialog = false },
            containerColor = lgSheetBg(),
            title = {
                Text(
                    str.t("לרוקן את כל השחזור?", "Clear All Recovery?"),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                Text(
                    str.t(
                        "כל ${state.deletedPlaylists.size} הפלייליסטים שברשימת השחזור יימחקו לצמיתות ולא ניתן יהיה לשחזר אותם.",
                        "All ${state.deletedPlaylists.size} playlists in recovery will be permanently deleted and cannot be restored."
                    ),
                    color = SpotifySubtle,
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.clearAllDeletedPlaylists()
                        showClearAllDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935), contentColor = Color.White),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(str.t("מחק הכל", "Clear All"), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllDialog = false }) {
                    Text(str.t("ביטול", "Cancel"), color = SpotifySubtle)
                }
            }
        )
    }
}

// =====================================================================
// 6. UNLIMITED QR CODE GENERATOR & SCANNER SHEET (Single Crisp Mesh QR + Offline Multi-Part QR!)
// =====================================================================
@Composable
fun VisualCodeSheet(title: String, codeData: String, vm: AppViewModel, str: AppStrings, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val uiState by vm.uiState.collectAsState()
    var manualInput by remember { mutableStateOf("") }

    val playlistForQr = uiState.showCodeSheetPlaylist
    val isPreparing = uiState.isPreparingShareLink
    val scanMultiProgress = uiState.qrMultiPartProgress
    val shareableCount = remember(playlistForQr) {
        playlistForQr?.let { BlendTasteCodec.shareableTrackStubs(it).size } ?: 0
    }
    val supportsOfflineMultiQr = playlistForQr != null && shareableCount > SonifyShareLinks.INLINE_PLAYLIST_SOFT_LIMIT

    var useOfflineMultiQr by remember(playlistForQr?.id, codeData, isPreparing) {
        mutableStateOf(supportsOfflineMultiQr && codeData.isBlank() && !isPreparing)
    }
    val multiQrFrames = remember(playlistForQr?.id, useOfflineMultiQr) {
        if (useOfflineMultiQr && playlistForQr != null) {
            SonifyShareLinks.buildMultiPartQrFrames(playlistForQr, vm.effectiveJamName(), maxCharsPerFrame = 420)
        } else emptyList()
    }
    var activeFrameIdx by remember(multiQrFrames) { mutableIntStateOf(0) }
    var autoCycleMultiQr by remember(useOfflineMultiQr) { mutableStateOf(false) }

    LaunchedEffect(useOfflineMultiQr, autoCycleMultiQr, multiQrFrames.size) {
        if (useOfflineMultiQr && autoCycleMultiQr && multiQrFrames.size > 1) {
            while (true) {
                delay(1_400L)
                activeFrameIdx = (activeFrameIdx + 1) % multiQrFrames.size
            }
        }
    }

    val displayedQrPayload = when {
        useOfflineMultiQr && multiQrFrames.isNotEmpty() -> multiQrFrames[activeFrameIdx.coerceIn(0, multiQrFrames.lastIndex)]
        else -> codeData
    }

    val qrBitmap = remember(displayedQrPayload) {
        if (displayedQrPayload.isBlank() || displayedQrPayload.length > 2_800) null
        else runCatching {
            val size = 720
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
                EncodeHintType.MARGIN to 1,
                EncodeHintType.CHARACTER_SET to "UTF-8"
            )
            val matrix = MultiFormatWriter().encode(displayedQrPayload, BarcodeFormat.QR_CODE, size, size, hints)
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

    fun launchCameraScan() {
        val opts = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt(
                scanMultiProgress?.let { (done, total) ->
                    str.t("נסרק $done/$total — כוון לברקוד הבא", "Scanned $done/$total — point at next QR")
                } ?: str.t("כוון את המצלמה לקוד QR של OmniBeat", "Point camera at an OmniBeat QR code")
            )
            setBeepEnabled(false)
            setOrientationLocked(false)
        }
        scanLauncher.launch(opts)
    }

    val lg = LocalLiquidGlass.current
    val brandAccent = if (lg.isActive) OmniBlue else SpotifyGreen
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)

            if (playlistForQr != null && shareableCount > 0) {
                Spacer(Modifier.height(4.dp))
                Text(
                    str.t("פלייליסט מלא • $shareableCount שירים (ללא הגבלה)", "Full Playlist • $shareableCount songs (Unlimited)"),
                    color = brandAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // Multi-Part Offline QR Scan Progress Banner (for Receiver)
            if (scanMultiProgress != null) {
                val (done, total) = scanMultiProgress
                Spacer(Modifier.height(10.dp))
                Card(colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else Color(0xFF1A3A2E)), shape = RoundedCornerShape(if (lg.isActive) 16.dp else 12.dp), modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp, tintColor = lgAccent(), tintStrength = 0.30f, activeGlow = true) else Modifier)) {
                    Column(modifier = Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            str.t("סריקת פלייליסט אופליין: נסרקו $done מתוך $total חלקים", "Offline Playlist Scan: $done / $total parts scanned"),
                            color = brandAccent,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { (done.toFloat() / total.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                            color = brandAccent,
                            trackColor = Color.White.copy(alpha = 0.2f)
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { launchCameraScan() },
                            colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.QrCodeScanner, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("סרוק את החלק הבא (${done + 1}/$total)", "Scan Next Part (${done + 1}/$total)"), fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }

            // Toggle between Single Crisp Mesh QR (Online Unlimited) vs Offline Multi-Part QR Frames
            if (supportsOfflineMultiQr) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = !useOfflineMultiQr,
                        onClick = {
                            useOfflineMultiQr = false
                            autoCycleMultiQr = false
                            if (codeData.isBlank() && !isPreparing && playlistForQr != null) {
                                vm.openPlaylistQrCodeUnlimited(playlistForQr)
                            }
                        },
                        label = { Text(str.t("QR קצר אחד (אונליין)", "1 Short QR (Online)"), fontSize = 11.5.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = useOfflineMultiQr,
                        onClick = { useOfflineMultiQr = true },
                        label = { Text(str.t("QR מרובה (אופליין)", "Multi-QR (Offline)"), fontSize = 11.5.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            if (isPreparing && !useOfflineMultiQr) {
                Box(
                    modifier = Modifier.size(236.dp).then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier.clip(RoundedCornerShape(16.dp)).background(SpotifyCard)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                        CircularProgressIndicator(color = brandAccent, strokeWidth = 3.dp)
                        Text(
                            str.t("מכין ברקוד קצר וחד לכל $shareableCount השירים...", "Building crisp QR for all $shareableCount songs..."),
                            color = SpotifyWhite,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            } else if (qrBitmap != null) {
                Box(modifier = Modifier.size(242.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(10.dp)) {
                    Image(bitmap = qrBitmap.asImageBitmap(), contentDescription = "QR Code", modifier = Modifier.fillMaxSize())
                }

                // Multi-Part Offline QR Controls (Prev / Frame Indicator / Next / Auto-Play)
                if (useOfflineMultiQr && multiQrFrames.size > 1) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                autoCycleMultiQr = false
                                activeFrameIdx = if (activeFrameIdx > 0) activeFrameIdx - 1 else multiQrFrames.lastIndex
                            },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) { Text(str.t("הקודם", "Prev"), color = SpotifyWhite, fontSize = 12.sp) }

                        Text(
                            str.t("ברקוד ${activeFrameIdx + 1} מתוך ${multiQrFrames.size}", "QR ${activeFrameIdx + 1} / ${multiQrFrames.size}"),
                            color = brandAccent,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )

                        OutlinedButton(
                            onClick = {
                                autoCycleMultiQr = false
                                activeFrameIdx = (activeFrameIdx + 1) % multiQrFrames.size
                            },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) { Text(str.t("הבא", "Next"), color = SpotifyWhite, fontSize = 12.sp) }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { autoCycleMultiQr = !autoCycleMultiQr },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, if (autoCycleMultiQr) brandAccent else SpotifyCard),
                        modifier = Modifier.fillMaxWidth().height(36.dp)
                    ) {
                        Icon(if (autoCycleMultiQr) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = brandAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (autoCycleMultiQr) str.t("עצור מעבר אוטומטי", "Pause Auto-Cycle")
                            else str.t("החלפה אוטומטית בין הברקודים", "Auto-Cycle QR Frames"),
                            color = SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                val linkForCopyShare = codeData.ifBlank { playlistForQr?.let { SonifyShareLinks.playlistUrl(it) }.orEmpty() }
                if (linkForCopyShare.isNotBlank()) {
                    Text(
                        text = if (linkForCopyShare.length > 90) "${linkForCopyShare.take(72)}..." else linkForCopyShare,
                        color = SpotifySubtle,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(linkForCopyShare))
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
                                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "$title\n$linkForCopyShare")
                                }, "Share"))
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Share, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(str.t("שתף קישור", "Share Link"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
                HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 16.dp))
            } else if (displayedQrPayload.length > 2_800 && supportsOfflineMultiQr) {
                Text(
                    str.t("הפלייליסט גדול מאוד — עבור ל-\"QR מרובה (אופליין)\" או התחבר לאינטרנט ל-QR קצר אחד.", "Very large playlist — switch to Multi-QR (Offline) or go online for 1 short QR."),
                    color = SpotifySubtle,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(12.dp))
            }

            Button(
                onClick = { launchCameraScan() },
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyCard, contentColor = SpotifyWhite),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.QrCodeScanner, null, tint = brandAccent, modifier = Modifier.size(19.dp))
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
                            Icon(Icons.Rounded.ContentPaste, "Paste", tint = brandAccent, modifier = Modifier.size(18.dp))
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
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent())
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
    val lg = LocalLiquidGlass.current
    val brandAccent = if (lg.isActive) OmniBlue else SpotifyGreen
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

    ModalBottomSheet(onDismissRequest = { vm.setEditingCoverPlaylist(null) }, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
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
                            modifier = Modifier.size(38.dp).clip(CircleShape).then(if (sel && lg.isActive) Modifier.background(omniGlassGradBrush()) else Modifier.background(if (sel) brandAccent else SpotifyCard))
                                .clickable { sticker = st },
                            contentAlignment = Alignment.Center
                        ) { Text(if (st.isEmpty()) "—" else st, color = if (sel) lgOnAccent() else SpotifyWhite, fontSize = 17.sp) }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { vm.updatePlaylistCoverAdvanced(playlist.id, bgHex, customTitle, sticker, selectedMode, artistQuery) },
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) { Text(str.save, fontWeight = FontWeight.ExtraBold) }
            Spacer(Modifier.height(18.dp))
        }
    }
}
