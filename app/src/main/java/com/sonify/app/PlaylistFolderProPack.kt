@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import java.util.Locale
import kotlin.math.roundToInt

// =====================================================================
// 1. SMART EXTRAS & FOLDERS PREFERENCES STORE
// =====================================================================

data class SonifySmartExtrasPrefs(
    // Pro Folder Organization Preferences
    val hideFolderedPlaylistsFromRoot: Boolean = true,
    val showFolderArtCollage: Boolean = true,
    // Low-Battery Eco-Audio Guard
    val lowBatteryEcoGuardEnabled: Boolean = true,
    val lowBatteryThresholdPct: Int = 15,
    // Smart Clipboard Music Link Detector
    val clipboardLinkDetectorEnabled: Boolean = true,
    // Inactivity Auto-Pause Guard (0 = Off, else minutes)
    val inactivityAutoPauseMinutes: Int = 0
)

object SonifySmartExtrasStore {
    private const val PREF_NAME = "sonify_smart_extras_prefs"
    private val _prefs = MutableStateFlow(SonifySmartExtrasPrefs())
    val prefs: StateFlow<SonifySmartExtrasPrefs> = _prefs.asStateFlow()
    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): SonifySmartExtrasPrefs {
        if (loaded) return _prefs.value
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val p = SonifySmartExtrasPrefs(
            hideFolderedPlaylistsFromRoot = sp.getBoolean("hide_foldered_root", true),
            showFolderArtCollage = sp.getBoolean("folder_collage", true),
            lowBatteryEcoGuardEnabled = sp.getBoolean("low_bat_eco", true),
            lowBatteryThresholdPct = sp.getInt("low_bat_pct", 15).coerceIn(10, 30),
            clipboardLinkDetectorEnabled = sp.getBoolean("clip_link_detect", true),
            inactivityAutoPauseMinutes = sp.getInt("inactivity_pause_min", 0).coerceIn(0, 180)
        )
        _prefs.value = p
        loaded = true
        return p
    }

    fun update(context: Context, transform: (SonifySmartExtrasPrefs) -> SonifySmartExtrasPrefs): SonifySmartExtrasPrefs {
        val raw = transform(ensureLoaded(context))
        val next = raw.copy(
            lowBatteryThresholdPct = raw.lowBatteryThresholdPct.coerceIn(10, 30),
            inactivityAutoPauseMinutes = raw.inactivityAutoPauseMinutes.coerceIn(0, 180)
        )
        _prefs.value = next
        loaded = true
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("hide_foldered_root", next.hideFolderedPlaylistsFromRoot)
            .putBoolean("folder_collage", next.showFolderArtCollage)
            .putBoolean("low_bat_eco", next.lowBatteryEcoGuardEnabled)
            .putInt("low_bat_pct", next.lowBatteryThresholdPct)
            .putBoolean("clip_link_detect", next.clipboardLinkDetectorEnabled)
            .putInt("inactivity_pause_min", next.inactivityAutoPauseMinutes)
            .apply()
        return next
    }

    fun resetToDefaults(context: Context) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().clear().apply()
        _prefs.value = SonifySmartExtrasPrefs()
        loaded = true
    }

    fun reloadFromDisk(context: Context) {
        loaded = false
        ensureLoaded(context)
    }
}

object SonifyExtraOverlaysBridge {
    private val _showFineSpeedTuner = MutableStateFlow(false)
    val showFineSpeedTuner: StateFlow<Boolean> = _showFineSpeedTuner.asStateFlow()

    fun openFineSpeedTuner() {
        SonifyQuickOverlaysBridge.closeQuickHub()
        _showFineSpeedTuner.value = true
    }

    fun closeFineSpeedTuner() { _showFineSpeedTuner.value = false }
}

// =====================================================================
// 2. FOLDER VISUAL CATALOG (Vector Icons + Curated Spotify Swatches)
// =====================================================================

enum class FolderIconOption(
    val key: String,
    val labelHe: String,
    val labelEn: String,
    val icon: ImageVector
) {
    FOLDER("FOLDER", "תיקייה", "Folder", Icons.Rounded.Folder),
    MUSIC("MUSIC", "מוזיקה", "Music", Icons.Rounded.LibraryMusic),
    WORKOUT("WORKOUT", "אימון", "Workout", Icons.Rounded.FitnessCenter),
    CAR("CAR", "נסיעה", "Drive", Icons.Rounded.DirectionsCar),
    NIGHT("NIGHT", "לילה", "Night", Icons.Rounded.Bedtime),
    HEART("HEART", "מועדפים", "Favorites", Icons.Rounded.Favorite),
    STUDY("STUDY", "לימודים", "Focus", Icons.Rounded.MenuBook),
    PARTY("PARTY", "מסיבה", "Party", Icons.Rounded.Celebration),
    BOLT("BOLT", "אנרגיה", "Energy", Icons.Rounded.Bolt),
    STAR("STAR", "נבחרים", "Starred", Icons.Rounded.Star);

    companion object {
        fun fromKey(key: String?): FolderIconOption =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: FOLDER
    }
}

val FOLDER_ACCENT_SWATCHES = listOf(
    0xFF1DB954L, // Spotify Green
    0xFF1E88E5L, // Electric Blue
    0xFF8E24AAL, // Deep Violet
    0xFFE53935L, // Crimson
    0xFFFB8C00L, // Amber
    0xFF00897BL, // Teal
    0xFFD81B60L, // Magenta
    0xFF546E7AL  // Slate
)

fun folderIconFor(iconKey: String?): ImageVector = FolderIconOption.fromKey(iconKey).icon

fun formatFolderTotalDuration(tracks: List<Track>, isEn: Boolean): String {
    val totalMin = (tracks.sumOf { it.durationMs.coerceAtLeast(0L) } / 60_000L).toInt()
    if (totalMin <= 0) return ""
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h > 0 && m > 0 -> if (isEn) "${h}h ${m}m" else "$h שע' $m דק'"
        h > 0 -> if (isEn) "${h}h" else "$h שעות"
        else -> if (isEn) "${m}m" else "$m דק'"
    }
}

/**
 * Dynamic 2x2 Mosaic Artwork Thumbnail for a Folder (falls back cleanly to stylized accent vector icon).
 */
@Composable
fun FolderCoverThumbnail(
    folder: PlaylistFolder,
    allFolders: List<PlaylistFolder>,
    allPlaylists: List<Playlist>,
    showCollage: Boolean,
    size: Dp = 56.dp,
    cornerRadius: Dp = 10.dp
) {
    val descendantIds = remember(folder.id, allFolders) {
        val set = LinkedHashSet<String>()
        val q = ArrayDeque<String>()
        q.add(folder.id)
        while (q.isNotEmpty()) {
            val cur = q.removeFirst()
            if (set.add(cur)) allFolders.filter { it.parentFolderId == cur }.forEach { q.add(it.id) }
        }
        set
    }
    val arts = remember(descendantIds, allPlaylists, showCollage) {
        if (!showCollage) emptyList()
        else allPlaylists
            .filter { it.folderId in descendantIds }
            .mapNotNull { pl ->
                pl.coverUrl.takeIf { it.isNotBlank() }
                    ?: pl.tracks.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
            }
            .distinct()
            .take(4)
    }
    val accent = Color(folder.colorHex)
    val iconVec = folderIconFor(folder.iconKey)

    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.85f), Color(0xFF171B19))))
    ) {
        if (arts.size >= 2) {
            val tiles = List(4) { i -> arts[i % arts.size] }
            Column(modifier = Modifier.fillMaxSize()) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    ArtworkImage(tiles[0], null, Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(0.dp)), targetSizePx = 120)
                    ArtworkImage(tiles[1], null, Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(0.dp)), targetSizePx = 120)
                }
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    ArtworkImage(tiles[2], null, Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(0.dp)), targetSizePx = 120)
                    ArtworkImage(tiles[3], null, Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(0.dp)), targetSizePx = 120)
                }
            }
            // Subtle bottom-end folder badge so user instantly distinguishes a Folder from a Playlist!
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(3.dp)
                    .size(if (size >= 100.dp) 30.dp else 20.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.78f))
                    .border(1.dp, accent, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(iconVec, null, tint = accent, modifier = Modifier.size(if (size >= 100.dp) 17.dp else 12.dp))
            }
        } else {
            Icon(
                imageVector = iconVec,
                contentDescription = folder.name,
                tint = Color.White,
                modifier = Modifier.align(Alignment.Center).size(size * 0.48f)
            )
        }
    }
}

// =====================================================================
// 3. FOLDER CARDS (LIST & GRID) + BREADCRUMBS + HERO HEADER
// =====================================================================

@Composable
fun FolderListRow(
    folder: PlaylistFolder,
    allFolders: List<PlaylistFolder>,
    allPlaylists: List<Playlist>,
    showCollage: Boolean,
    str: AppStrings,
    onOpen: () -> Unit,
    onMoreClick: () -> Unit
) {
    val (plCount, subCount, songCount) = remember(folder.id, allFolders, allPlaylists) {
        val desc = LinkedHashSet<String>().apply {
            val q = ArrayDeque<String>()
            q.add(folder.id)
            while (q.isNotEmpty()) {
                val c = q.removeFirst()
                if (add(c)) allFolders.filter { it.parentFolderId == c }.forEach { q.add(it.id) }
            }
        }
        val directSub = allFolders.count { it.parentFolderId == folder.id }
        val pls = allPlaylists.filter { it.folderId in desc }
        Triple(pls.size, directSub, pls.sumOf { it.tracks.size })
    }
    val subText = buildList {
        add("$plCount ${str.t("פלייליסטים", "playlists")}")
        if (subCount > 0) add("$subCount ${str.t("תתי-תיקיות", "subfolders")}")
        if (songCount > 0) add("$songCount ${str.songs}")
    }.joinToString(" • ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .lgPress(cornerRadius = 14.dp, pressedScale = 0.975f, onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FolderCoverThumbnail(
            folder = folder,
            allFolders = allFolders,
            allPlaylists = allPlaylists,
            showCollage = showCollage,
            size = 56.dp,
            cornerRadius = 10.dp
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (folder.isPinned) {
                    Icon(Icons.Rounded.PushPin, null, tint = SpotifyGreen, modifier = Modifier.size(13.dp).padding(end = 4.dp))
                }
                Text(
                    folder.name,
                    color = SpotifyWhite,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(subText, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onMoreClick, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.MoreVert, "Folder Options", tint = SpotifySubtle, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun FolderGridCard(
    folder: PlaylistFolder,
    allFolders: List<PlaylistFolder>,
    allPlaylists: List<Playlist>,
    showCollage: Boolean,
    str: AppStrings,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onMoreClick: () -> Unit
) {
    val plCount = remember(folder.id, allFolders, allPlaylists) {
        val desc = LinkedHashSet<String>().apply {
            val q = ArrayDeque<String>()
            q.add(folder.id)
            while (q.isNotEmpty()) {
                val c = q.removeFirst()
                if (add(c)) allFolders.filter { it.parentFolderId == c }.forEach { q.add(it.id) }
            }
        }
        allPlaylists.count { it.folderId in desc }
    }
    Column(modifier = modifier.lgPress(cornerRadius = 14.dp, onClick = onOpen)) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
            FolderCoverThumbnail(
                folder = folder,
                allFolders = allFolders,
                allPlaylists = allPlaylists,
                showCollage = showCollage,
                size = 170.dp,
                cornerRadius = 12.dp
            )
            IconButton(
                onClick = onMoreClick,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
            ) {
                Icon(Icons.Rounded.MoreVert, "Options", tint = SpotifyWhite, modifier = Modifier.size(17.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (folder.isPinned) Icon(Icons.Rounded.PushPin, null, tint = SpotifyGreen, modifier = Modifier.size(12.dp).padding(end = 3.dp))
            Text(folder.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("$plCount ${str.t("פלייליסטים", "playlists")}", color = SpotifySubtle, fontSize = 11.sp)
    }
}

@Composable
fun FolderBreadcrumbsRow(
    activeFolder: PlaylistFolder,
    allFolders: List<PlaylistFolder>,
    str: AppStrings,
    onSelectFolder: (String?) -> Unit
) {
    val chain = remember(activeFolder, allFolders) {
        val list = mutableListOf<PlaylistFolder>()
        val visited = HashSet<String>()
        var cur: PlaylistFolder? = activeFolder
        while (cur != null && visited.add(cur.id)) {
            list.add(0, cur)
            val pid = cur.parentFolderId
            cur = if (pid != null) allFolders.firstOrNull { it.id == pid } else null
        }
        list
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item {
            Text(
                str.yourLibrary,
                color = SpotifySubtle,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onSelectFolder(null) }
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }
        items(chain, key = { "bc_${it.id}" }) { item ->
            val isLast = item.id == activeFolder.id
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (str.isEn) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft,
                    null,
                    tint = SpotifyMuted,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    item.name,
                    color = if (isLast) SpotifyGreen else SpotifySubtle,
                    fontSize = 12.sp,
                    fontWeight = if (isLast) FontWeight.ExtraBold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = !isLast) { onSelectFolder(item.id) }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
fun FolderHeroHeaderCard(
    folder: PlaylistFolder,
    allFolders: List<PlaylistFolder>,
    allPlaylists: List<Playlist>,
    showCollage: Boolean,
    str: AppStrings,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onAddPlaylists: () -> Unit,
    onOpenOptions: () -> Unit
) {
    val isEn = str.isEn
    val (plCount, allTracks) = remember(folder.id, allFolders, allPlaylists) {
        val desc = LinkedHashSet<String>().apply {
            val q = ArrayDeque<String>()
            q.add(folder.id)
            while (q.isNotEmpty()) {
                val c = q.removeFirst()
                if (add(c)) allFolders.filter { it.parentFolderId == c }.forEach { q.add(it.id) }
            }
        }
        val pls = allPlaylists.filter { it.folderId in desc }
        pls.size to pls.flatMap { it.tracks }.distinctBy { it.id }
    }
    val durStr = remember(allTracks, isEn) { formatFolderTotalDuration(allTracks, isEn) }
    val lg = LocalLiquidGlass.current
    val accent = Color(folder.colorHex)

    Card(
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        border = if (lg.isActive) null else BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .then(
                if (lg.isActive) Modifier.liquidGlassSurface(
                    cornerRadius = 20.dp,
                    tintColor = accent,
                    tintStrength = 0.24f,
                    activeGlow = true
                ) else Modifier
            )
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FolderCoverThumbnail(
                    folder = folder,
                    allFolders = allFolders,
                    allPlaylists = allPlaylists,
                    showCollage = showCollage,
                    size = 76.dp,
                    cornerRadius = 12.dp
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (folder.isPinned) Icon(Icons.Rounded.PushPin, null, tint = SpotifyGreen, modifier = Modifier.size(14.dp).padding(end = 4.dp))
                        Text(folder.name, color = SpotifyWhite, fontSize = 19.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(3.dp))
                    val statsTxt = buildList {
                        add("$plCount ${str.t("פלייליסטים", "playlists")}")
                        add("${allTracks.size} ${str.songs}")
                        if (durStr.isNotBlank()) add(durStr)
                    }.joinToString(" • ")
                    Text(statsTxt, color = SpotifySubtle, fontSize = 12.sp)
                }
                IconButton(onClick = onOpenOptions, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.MoreVert, "Options", tint = SpotifyWhite)
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onPlayAll,
                    enabled = allTracks.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).height(38.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str.t("נגן הכל", "Play All"), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onShuffleAll,
                    enabled = allTracks.isNotEmpty(),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.55f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(0.9f).height(38.dp)
                ) {
                    Icon(Icons.Rounded.Shuffle, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str.shuffle, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onAddPlaylists,
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1.05f).height(38.dp)
                ) {
                    Icon(Icons.Rounded.PlaylistAdd, null, tint = SpotifyWhite, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str.t("פלייליסטים", "Playlists"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}

// =====================================================================
// 4. FOLDER SHEETS (Options, Create/Edit Style, Manage Playlists, Delete Confirm)
// =====================================================================

@Composable
fun FolderOptionsBottomSheet(
    folder: PlaylistFolder,
    state: UiState,
    vm: AppViewModel,
    onEditFolder: () -> Unit,
    onManagePlaylists: () -> Unit,
    onCreateSubFolder: () -> Unit,
    onDeleteRequest: () -> Unit,
    onDismiss: () -> Unit
) {
    val str = state.strings
    var showMoveParentPicker by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FolderCoverThumbnail(
                    folder = folder,
                    allFolders = state.folders,
                    allPlaylists = state.playlists,
                    showCollage = SonifySmartExtrasStore.prefs.value.showFolderArtCollage,
                    size = 48.dp
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(folder.name, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(str.t("ניהול תיקייה", "Folder Options"), color = SpotifySubtle, fontSize = 12.sp)
                }
            }
            HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 12.dp))

            if (showMoveParentPicker) {
                Text(str.t("בחר תיקיית אב (או שורש הספרייה):", "Move inside parent folder (or Library Root):"), color = SpotifySubtle, fontSize = 12.5.sp)
                Spacer(Modifier.height(8.dp))
                val forbidden = remember(folder.id, state.folders) { vm.collectFolderDescendantIds(folder.id) }
                FolderOptionItem(
                    Icons.Rounded.Home,
                    str.t("שורש הספרייה (ללא תיקיית אב)", "Library Root (Top Level)"),
                    if (folder.parentFolderId == null) SpotifyGreen else SpotifyWhite
                ) {
                    vm.moveFolderToParent(folder.id, null)
                    onDismiss()
                }
                state.folders.filter { it.id !in forbidden }.forEach { candidate ->
                    FolderOptionItem(
                        folderIconFor(candidate.iconKey),
                        candidate.name,
                        if (folder.parentFolderId == candidate.id) SpotifyGreen else SpotifyWhite
                    ) {
                        vm.moveFolderToParent(folder.id, candidate.id)
                        onDismiss()
                    }
                }
            } else {
                FolderOptionItem(Icons.Rounded.PlayArrow, str.t("הפעל את כל השירים בתיקייה", "Play All Songs in Folder"), SpotifyGreen) {
                    onDismiss(); vm.playAllInFolder(folder.id, shuffle = false)
                }
                FolderOptionItem(Icons.Rounded.Shuffle, str.t("ערבב את כל התיקייה", "Shuffle All in Folder"), SpotifyWhite) {
                    onDismiss(); vm.playAllInFolder(folder.id, shuffle = true)
                }
                FolderOptionItem(Icons.Rounded.PlaylistAdd, str.t("הוסף / הסר פלייליסטים בתיקייה", "Add / Remove Playlists"), SpotifyWhite) {
                    onDismiss(); onManagePlaylists()
                }
                FolderOptionItem(Icons.Rounded.Edit, str.t("ערוך שם, צבע ואייקון תיקייה", "Edit Name, Color & Icon"), SpotifyWhite) {
                    onDismiss(); onEditFolder()
                }
                FolderOptionItem(Icons.Rounded.CreateNewFolder, str.t("צור תת-תיקייה בתוך תיקייה זו", "Create Sub-Folder Inside"), SpotifyWhite) {
                    onDismiss(); onCreateSubFolder()
                }
                FolderOptionItem(
                    Icons.Rounded.PushPin,
                    if (folder.isPinned) str.t("הסר נעיצה", "Unpin Folder") else str.t("נעץ לראש הספרייה", "Pin Folder to Top"),
                    SpotifyWhite
                ) {
                    vm.togglePinFolder(folder.id); onDismiss()
                }
                if (state.folders.size > 1) {
                    FolderOptionItem(Icons.Rounded.DriveFileMove, str.t("העבר לתיקייה אחרת / שורש", "Move to Another Folder / Root"), SpotifyWhite) {
                        showMoveParentPicker = true
                    }
                }
                if (!state.settings.offlineMode) {
                    FolderOptionItem(Icons.Rounded.DownloadForOffline, str.t("הורד את כל התיקייה לאופליין", "Download Entire Folder Offline"), SpotifyWhite) {
                        onDismiss(); vm.downloadAllInFolder(folder.id)
                    }
                }
                HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 6.dp))
                FolderOptionItem(Icons.Rounded.DeleteOutline, str.t("מחק תיקייה", "Delete Folder"), Color(0xFFFF6B6B)) {
                    onDismiss(); onDeleteRequest()
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun FolderOptionItem(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 11.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun FolderCreateOrEditSheet(
    editingFolder: PlaylistFolder?,
    initialParentFolderId: String?,
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    var name by remember(editingFolder?.id) { mutableStateOf(editingFolder?.name.orEmpty()) }
    var selectedColor by remember(editingFolder?.id) { mutableLongStateOf(editingFolder?.colorHex ?: 0xFF1DB954L) }
    var selectedIcon by remember(editingFolder?.id) { mutableStateOf(editingFolder?.iconKey ?: "FOLDER") }
    var chosenPlaylists by remember(editingFolder?.id) {
        mutableStateOf(
            if (editingFolder != null) state.playlists.filter { it.folderId == editingFolder.id }.map { it.id }.toSet()
            else emptySet()
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp).imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                if (editingFolder != null) str.t("עריכת תיקייה", "Edit Folder")
                else if (initialParentFolderId != null) str.t("תת-תיקייה חדשה", "New Sub-Folder")
                else str.t("תיקיית פלייליסטים חדשה", "New Playlist Folder"),
                fontSize = 19.sp,
                fontWeight = FontWeight.ExtraBold
            )

            val lg = LocalLiquidGlass.current
            // Live Folder Preview Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp) else Modifier.clip(RoundedCornerShape(12.dp)).background(SpotifyCard))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Brush.linearGradient(listOf(Color(selectedColor), Color(0xFF141816)))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(folderIconFor(selectedIcon), null, tint = Color.White, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(name.ifBlank { str.t("שם התיקייה", "Folder Name") }, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("${chosenPlaylists.size} ${str.t("פלייליסטים נבחרו", "playlists selected")}", color = SpotifySubtle, fontSize = 12.sp)
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(str.t("שם התיקייה", "Folder Name")) },
                placeholder = { Text(str.t("למשל: אימונים, נסיעות, ישראלי...", "e.g. Workout, Drive, Favorites...")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text(str.t("צבע התיקייה:", "Folder Accent Color:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(FOLDER_ACCENT_SWATCHES) { hex ->
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(hex))
                            .then(if (selectedColor == hex) Modifier.border(2.5.dp, Color.White, CircleShape) else Modifier)
                            .clickable { selectedColor = hex }
                    )
                }
            }

            Text(str.t("אייקון התיקייה:", "Folder Icon:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(FolderIconOption.entries) { opt ->
                    FilterChip(
                        selected = selectedIcon == opt.key,
                        onClick = { selectedIcon = opt.key },
                        leadingIcon = { Icon(opt.icon, null, modifier = Modifier.size(16.dp)) },
                        label = { Text(if (isEn) opt.labelEn else opt.labelHe, fontSize = 11.5.sp) }
                    )
                }
            }

            if (editingFolder == null && state.playlists.isNotEmpty()) {
                Text(str.t("שייך פלייליסטים עכשיו (אופציונלי):", "Add Playlists Now (Optional):"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(state.playlists.take(20), key = { "fpick_${it.id}" }) { pl ->
                        val picked = pl.id in chosenPlaylists
                        FilterChip(
                            selected = picked,
                            onClick = { chosenPlaylists = if (picked) chosenPlaylists - pl.id else chosenPlaylists + pl.id },
                            label = { Text(pl.name.take(18), fontSize = 11.5.sp, maxLines = 1) }
                        )
                    }
                }
            }

            Button(
                onClick = {
                    if (editingFolder != null) {
                        vm.updateFolder(editingFolder.id, name, selectedColor, selectedIcon)
                    } else {
                        vm.createFolder(name, selectedColor, selectedIcon, initialParentFolderId, chosenPlaylists)
                    }
                    onDismiss()
                },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Text(if (editingFolder != null) str.save else str.t("צור תיקייה", "Create Folder"), fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
fun FolderManagePlaylistsSheet(
    folder: PlaylistFolder,
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    var selectedIds by remember(folder.id, state.playlists) {
        mutableStateOf(state.playlists.filter { it.folderId == folder.id }.map { it.id }.toSet())
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            Text(str.t("ניהול פלייליסטים ב-\"${folder.name}\"", "Manage Playlists in \"${folder.name}\""), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Text(str.t("סמן אילו פלייליסטים יופיעו בתוך התיקייה (${selectedIds.size} נבחרו)", "Check playlists to include in this folder (${selectedIds.size} selected)"), color = SpotifySubtle, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            if (state.playlists.isEmpty()) {
                Text(str.t("עדיין אין לך פלייליסטים בספרייה.", "You don't have any playlists yet."), color = SpotifySubtle, modifier = Modifier.padding(vertical = 20.dp))
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    items(state.playlists, key = { "fmgr_${it.id}" }) { pl ->
                        val checked = pl.id in selectedIds
                        val otherFolderName = pl.folderId?.takeIf { it != folder.id }?.let { fid ->
                            state.folders.firstOrNull { it.id == fid }?.name
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { selectedIds = if (checked) selectedIds - pl.id else selectedIds + pl.id }
                                .padding(vertical = 7.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { on -> selectedIds = if (on) selectedIds + pl.id else selectedIds - pl.id },
                                colors = CheckboxDefaults.colors(checkedColor = SpotifyGreen)
                            )
                            EnhancedPlaylistCoverArt(pl, state.settings.aiUniqueCovers, Modifier.size(42.dp), isCompactTile = true, settings = state.settings)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pl.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val sub = if (otherFolderName != null) "${pl.countLabel(str)} • ${str.t("בתיקייה: $otherFolderName", "In: $otherFolderName")}" else pl.countLabel(str)
                                Text(sub, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    vm.batchAssignPlaylistsToFolder(selectedIds, folder.id)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Text(str.t("שמור שיוך (${selectedIds.size})", "Save (${selectedIds.size})"), fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
fun FolderDeleteConfirmDialog(
    folder: PlaylistFolder,
    containedPlaylistsCount: Int,
    str: AppStrings,
    onConfirm: (deleteContainedPlaylists: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var alsoDeletePlaylists by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        title = { Text(str.t("מחיקת התיקייה \"${folder.name}\"?", "Delete Folder \"${folder.name}\"?"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (containedPlaylistsCount > 0) {
                        str.t("בתיקייה זו יש $containedPlaylistsCount פלייליסטים. כברירת מחדל הם יוחזרו בבטחה לספרייה הראשית.", "This folder contains $containedPlaylistsCount playlists. By default they are safely kept in your Library.")
                    } else {
                        str.t("האם למחוק את התיקייה?", "Are you sure you want to delete this folder?")
                    },
                    color = SpotifySubtle,
                    fontSize = 13.5.sp
                )
                if (containedPlaylistsCount > 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { alsoDeletePlaylists = !alsoDeletePlaylists }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = alsoDeletePlaylists,
                            onCheckedChange = { alsoDeletePlaylists = it },
                            colors = CheckboxDefaults.colors(checkedColor = Color(0xFFFF6B6B))
                        )
                        Text(str.t("העבר גם את $containedPlaylistsCount הפלייליסטים לסל השחזור", "Also move $containedPlaylistsCount playlists to Recover"), color = Color(0xFFFF8A80), fontSize = 12.5.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(alsoDeletePlaylists) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252), contentColor = Color.White)
            ) { Text(str.t("מחק תיקייה", "Delete"), fontWeight = FontWeight.ExtraBold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str.cancel, color = SpotifySubtle) } }
    )
}

// =====================================================================
// 5. FINE-GRAINED PLAYBACK SPEED TUNER SHEET (0.50x - 3.50x in 0.05x steps)
// =====================================================================

@Composable
fun FineSpeedTunerSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val curSpeed = state.settings.playbackSpeed.coerceIn(0.50f, 3.50f)
    val quickPresets = listOf(
        0.85f to str.t("Slowed 0.85x", "Slowed 0.85x"),
        1.00f to str.t("רגיל 1.00x", "Normal 1.00x"),
        1.15f to str.t("קצבי 1.15x", "Upbeat 1.15x"),
        1.25f to "1.25x",
        1.50f to str.t("פודקאסט 1.50x", "Podcast 1.50x"),
        2.00f to "2.00x"
    )

    fun applyStep(target: Float) {
        val snapped = ((target * 20f).roundToInt() / 20f).coerceIn(0.50f, 3.50f)
        vm.updateSettings(state.settings.copy(playbackSpeed = snapped))
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(str.t("כוונון מהירות מדויק (צעדי 0.05x)", "Precision Speed Tuner (0.05x steps)"), fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedButton(onClick = { applyStep(curSpeed - 0.05f) }, shape = CircleShape, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(44.dp)) {
                    Text("-0.05", color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    String.format(Locale.US, "%.2fx", curSpeed),
                    color = SpotifyGreen,
                    fontSize = 38.sp,
                    fontWeight = FontWeight.Black
                )
                OutlinedButton(onClick = { applyStep(curSpeed + 0.05f) }, shape = CircleShape, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(44.dp)) {
                    Text("+0.05", color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            Slider(
                value = curSpeed,
                onValueChange = { applyStep(it) },
                valueRange = 0.50f..3.50f,
                colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(quickPresets) { (spd, lbl) ->
                    FilterChip(
                        selected = kotlin.math.abs(curSpeed - spd) < 0.02f,
                        onClick = { applyStep(spd) },
                        label = { Text(lbl, fontSize = 12.sp) }
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

// =====================================================================
// 6. SMART CLIPBOARD MUSIC LINK DETECTOR BANNER + LOW-BATTERY ECO GUARD
// =====================================================================

object ClipboardLinkDetectorState {
    private var lastPromptedLink: String = ""

    fun extractSupportedMusicLink(context: Context): String? {
        if (!SonifySmartExtrasStore.ensureLoaded(context).clipboardLinkDetectorEnabled) return null
        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
            val clip = cm.primaryClip ?: return null
            if (clip.itemCount <= 0) return null
            val text = clip.getItemAt(0).coerceToText(context)?.toString()?.trim().orEmpty()
            if (text.isBlank() || text.length > 600) return null
            val link = SonifyShareLinks.extractFirstLinkFromSharedText(text)
            val low = link.lowercase()
            val supported = low.startsWith("sonify://") ||
                low.startsWith("sonify:") ||
                low.contains("youtube.com/watch") ||
                low.contains("music.youtube.com/") ||
                low.contains("youtu.be/") ||
                low.contains("youtube.com/playlist")
            if (supported && link != lastPromptedLink) link else null
        }.getOrNull()
    }

    fun markHandled(link: String) {
        lastPromptedLink = link
    }
}

@Composable
fun ClipboardMusicLinkBanner(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val extrasPrefs by SonifySmartExtrasStore.prefs.collectAsState()
    var detectedLink by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(extrasPrefs.clipboardLinkDetectorEnabled) {
        SonifySmartExtrasStore.ensureLoaded(context)
        if (!extrasPrefs.clipboardLinkDetectorEnabled) {
            detectedLink = null
            return@LaunchedEffect
        }
        delay(900L)
        detectedLink = ClipboardLinkDetectorState.extractSupportedMusicLink(context)
    }

    AnimatedVisibility(
        visible = detectedLink != null && !state.showSettings && !state.showNowPlaying,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = modifier
    ) {
        val link = detectedLink ?: return@AnimatedVisibility
        val lg = LocalLiquidGlass.current
        Card(
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else omniBeatGlassSafeColor(Color(0xF515261D))),
            shape = RoundedCornerShape(if (lg.isActive) 18.dp else 16.dp),
            border = if (lg.isActive) null else BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.65f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .then(
                    if (lg.isActive) Modifier.liquidGlassSurface(
                        cornerRadius = 18.dp,
                        tintColor = lgAccent(),
                        tintStrength = 0.34f,
                        activeGlow = true
                    ) else Modifier
                )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Link, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(str.t("זוהה קישור מוזיקה בלוח ההעתקה", "Music link detected in clipboard"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    Text(link, color = SpotifySubtle, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = {
                    ClipboardLinkDetectorState.markHandled(link)
                    detectedLink = null
                    vm.handleIncomingDeepLink(link)
                }) {
                    Text(str.t("פתח", "Open"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                }
                IconButton(onClick = {
                    ClipboardLinkDetectorState.markHandled(link)
                    detectedLink = null
                }, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Rounded.Close, "Dismiss", tint = SpotifySubtle, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

/**
 * Background Low-Battery Eco-Audio Guard:
 * Monitors battery every 90s; when battery drops below threshold while unplugged,
 * automatically switches to audio-saving eco mode (AMOLED black, disables auto video, saves data).
 */
@Composable
fun LowBatteryEcoGuardEffect(state: UiState, vm: AppViewModel) {
    val context = LocalContext.current
    val extrasPrefs by SonifySmartExtrasStore.prefs.collectAsState()
    var triggeredForSession by remember { mutableStateOf(false) }

    LaunchedEffect(extrasPrefs.lowBatteryEcoGuardEnabled, extrasPrefs.lowBatteryThresholdPct) {
        if (!extrasPrefs.lowBatteryEcoGuardEnabled) return@LaunchedEffect
        while (isActive) {
            runCatching {
                val batIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = batIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = batIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
                val status = batIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
                val pct = if (level >= 0) (level * 100) / scale else 100
                if (!isCharging && pct in 1..extrasPrefs.lowBatteryThresholdPct && !triggeredForSession) {
                    triggeredForSession = true
                    SonifyUsabilityStore.update(context) { it.copy(amoledPureBlackNowPlaying = true) }
                    if (state.settings.autoVideoOnWifi || !state.settings.dataSaver) {
                        vm.updateSettings(state.settings.copy(autoVideoOnWifi = false, canvasEnabled = false))
                    }
                    vm.notifyStatus(state.strings.t("סוללה נמוכה ($pct%) • מצב חיסכון Eco-Audio הופעל", "Low battery ($pct%) • Eco-Audio power saver ON"))
                } else if (isCharging || pct > extrasPrefs.lowBatteryThresholdPct + 5) {
                    triggeredForSession = false
                }
            }
            delay(90_000L)
        }
    }
}

// =====================================================================
// 7. QUICK FOLDERS STRIP (For Quick Command Hub) + DEDICATED SETTINGS CARD
// =====================================================================

@Composable
fun QuickHubFoldersStrip(
    state: UiState,
    vm: AppViewModel,
    onFolderOpened: () -> Unit
) {
    if (state.folders.isEmpty()) return
    val str = state.strings
    val sortedFolders = remember(state.folders) {
        state.folders.filter { it.parentFolderId == null }.sortedByDescending { it.isPinned }.take(8)
    }
    if (sortedFolders.isEmpty()) return

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(str.t("התיקיות שלך:", "Your Folders:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(sortedFolders, key = { "qhf_${it.id}" }) { f ->
                AssistChip(
                    onClick = {
                        onFolderOpened()
                        vm.selectTab(MainTab.LIBRARY)
                        vm.selectFolder(f.id)
                    },
                    leadingIcon = { Icon(folderIconFor(f.iconKey), null, tint = Color(f.colorHex), modifier = Modifier.size(16.dp)) },
                    label = { Text(f.name.take(18), fontSize = 12.sp) }
                )
            }
        }
    }
}

@Composable
fun SmartExtrasAndFoldersSettingsCard(state: UiState, vm: AppViewModel) {
    val context = LocalContext.current
    val str = state.strings
    val prefs by SonifySmartExtrasStore.prefs.collectAsState()
    LaunchedEffect(Unit) { SonifySmartExtrasStore.ensureLoaded(context) }

    val lg = LocalLiquidGlass.current
    Card(
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.FolderSpecial, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp))
                Column {
                    Text(str.t("תיקיות Pro, מגן סוללה וכלים חכמים", "Pro Folders, Battery Eco Guard & Smart Tools"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                    Text(str.t("ארגון ספרייה נקי, קישורים מהלוח, כוונון מהירות 0.05x וחיסכון בסוללה", "Clean folder organization, clipboard links, 0.05x speed & battery eco"), color = SpotifySubtle, fontSize = 11.5.sp)
                }
            }

            SmartExtraSwitchRow(
                title = str.t("הסתר פלייליסטים שבתוך תיקייה מהספרייה הראשית", "Hide Foldered Playlists from Main Library"),
                subtitle = str.t("שומר על ספרייה מסודרת ונקייה • החיפוש עדיין מוצא הכל", "Keeps root Library tidy • Search still finds all playlists"),
                checked = prefs.hideFolderedPlaylistsFromRoot
            ) { v -> SonifySmartExtrasStore.update(context) { it.copy(hideFolderedPlaylistsFromRoot = v) } }

            SmartExtraSwitchRow(
                title = str.t("תצוגת קולאז' 2×2 לתיקיות פלייליסטים", "2×2 Mosaic Cover Collage for Folders"),
                subtitle = str.t("מציג עטיפות של הפלייליסטים שבתוך כל תיקייה", "Displays covers from playlists inside each folder"),
                checked = prefs.showFolderArtCollage
            ) { v -> SonifySmartExtrasStore.update(context) { it.copy(showFolderArtCollage = v) } }

            HorizontalDivider(color = SpotifyCard)

            SmartExtraSwitchRow(
                title = str.t("מגן סוללה אוטומטי (Eco-Audio Guard)", "Low-Battery Eco-Audio Guard"),
                subtitle = str.t("מתחת ל-${prefs.lowBatteryThresholdPct}% סוללה: עובר ל-AMOLED שחור ומכבה קליפים ו-Canvas", "Below ${prefs.lowBatteryThresholdPct}% battery: enables AMOLED Black & disables auto-video/Canvas"),
                checked = prefs.lowBatteryEcoGuardEnabled
            ) { v -> SonifySmartExtrasStore.update(context) { it.copy(lowBatteryEcoGuardEnabled = v) } }

            if (prefs.lowBatteryEcoGuardEnabled) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(listOf(10, 15, 20, 25)) { pct ->
                        FilterChip(
                            selected = prefs.lowBatteryThresholdPct == pct,
                            onClick = { SonifySmartExtrasStore.update(context) { it.copy(lowBatteryThresholdPct = pct) } },
                            label = { Text("$pct%", fontSize = 11.5.sp) }
                        )
                    }
                }
            }

            SmartExtraSwitchRow(
                title = str.t("זיהוי אוטומטי של קישורי מוזיקה בלוח ההעתקה", "Smart Clipboard Music Link Detector"),
                subtitle = str.t("מציע לפתוח בלחיצה אחת קישור YouTube / OmniBeat שהעתקת", "Offers 1-tap launch when a YouTube / OmniBeat link is copied"),
                checked = prefs.clipboardLinkDetectorEnabled
            ) { v -> SonifySmartExtrasStore.update(context) { it.copy(clipboardLinkDetectorEnabled = v) } }

            // Inactivity Auto-Pause Selector
            Text(str.t("השהיה אוטומטית בהשמעה רציפה ללא פעילות:", "Auto-Pause on Long Inactivity:"), color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(listOf(0, 30, 60, 90, 120)) { mins ->
                    FilterChip(
                        selected = prefs.inactivityAutoPauseMinutes == mins,
                        onClick = { SonifySmartExtrasStore.update(context) { it.copy(inactivityAutoPauseMinutes = mins) } },
                        label = { Text(if (mins == 0) str.t("כבוי", "Off") else "${mins}m", fontSize = 11.5.sp) }
                    )
                }
            }

            OutlinedButton(
                onClick = { SonifyExtraOverlaysBridge.openFineSpeedTuner() },
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Speed, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    str.t("פתח כוונון מהירות מדויק (${String.format(Locale.US, "%.2fx", state.settings.playbackSpeed)})", "Open Precision Speed Tuner (${String.format(Locale.US, "%.2fx", state.settings.playbackSpeed)})"),
                    color = SpotifyWhite,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun SmartExtraSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = SpotifySubtle, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
        )
    }
}
