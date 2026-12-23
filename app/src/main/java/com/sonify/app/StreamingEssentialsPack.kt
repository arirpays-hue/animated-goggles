@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

// =====================================================================
// 0. REUSABLE ANIMATED ADD-TO-LIST BUTTON & COUNTER BADGE
// =====================================================================

@Composable
private fun AnimatedAddedCounterBadge(
    count: Int,
    label: String,
    accentColor: Color = lgAccent(),
    onAccentColor: Color = lgOnAccent()
) {
    val popScale = remember { Animatable(1f) }
    LaunchedEffect(count) {
        if (count > 0) {
            popScale.snapTo(0.82f)
            popScale.animateTo(
                1.14f,
                spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
            )
            popScale.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
            )
        }
    }
    AnimatedVisibility(
        visible = count > 0,
        enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) + fadeIn(tween(150)),
        exit = scaleOut(tween(120)) + fadeOut(tween(120))
    ) {
        Row(
            modifier = Modifier
                .graphicsLayer {
                    scaleX = popScale.value
                    scaleY = popScale.value
                }
                .clip(RoundedCornerShape(50))
                .background(accentColor)
                .padding(horizontal = 9.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(Icons.Rounded.Check, null, tint = onAccentColor, modifier = Modifier.size(12.dp))
            Text(
                text = "+$count $label",
                color = onAccentColor,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun AnimatedAddTrackPillButton(
    isAdded: Boolean,
    pulseNonce: Int,
    expandedLabel: String? = null,
    isRemovedFlash: Boolean = false,
    countSuffix: Int = 0,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    val popScale = remember { Animatable(1f) }
    val ringProgress = remember { Animatable(1f) }

    LaunchedEffect(pulseNonce) {
        if (pulseNonce > 0) {
            launch {
                popScale.snapTo(0.76f)
                popScale.animateTo(
                    1.20f,
                    spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
                )
                popScale.animateTo(
                    1f,
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
                )
            }
            launch {
                ringProgress.snapTo(0f)
                ringProgress.animateTo(
                    1f,
                    tween(durationMillis = 440, easing = FastOutSlowInEasing)
                )
            }
        }
    }

    val bgColor by animateColorAsState(
        targetValue = when {
            isRemovedFlash -> Color(0xFF4A2323)
            isAdded -> accent
            else -> lgCardBg()
        },
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "add_track_pill_bg"
    )
    val fgColor by animateColorAsState(
        targetValue = when {
            isRemovedFlash -> Color(0xFFFF8A80)
            isAdded -> onAccent
            else -> SpotifyWhite
        },
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "add_track_pill_fg"
    )
    val iconRotation by animateFloatAsState(
        targetValue = if (isAdded) 0f else -90f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "add_track_icon_rot"
    )
    val iconState = when {
        isRemovedFlash -> -1
        isAdded -> 1
        else -> 0
    }

    Box(
        modifier = modifier.height(36.dp),
        contentAlignment = Alignment.Center
    ) {
        // Expanding celebration ring around the button on every add
        if (ringProgress.value < 0.99f && !isRemovedFlash) {
            Canvas(modifier = Modifier.size(44.dp)) {
                val p = ringProgress.value.coerceIn(0f, 1f)
                val radius = (size.minDimension * 0.34f) + (size.minDimension * 0.34f * p)
                val alpha = ((1f - p) * 0.72f).coerceIn(0f, 1f)
                drawCircle(
                    color = accent.copy(alpha = alpha),
                    radius = radius,
                    style = Stroke(width = (2.6.dp.toPx() * (1f - p * 0.65f)).coerceAtLeast(0.8.dp.toPx()))
                )
            }
        }

        Row(
            modifier = Modifier
                .graphicsLayer {
                    scaleX = popScale.value
                    scaleY = popScale.value
                }
                .animateContentSize(
                    animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
                )
                .height(34.dp)
                .widthIn(min = 34.dp)
                .clip(RoundedCornerShape(50))
                .background(bgColor)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = if (expandedLabel != null || countSuffix > 1) 10.dp else 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            AnimatedContent(
                targetState = iconState,
                transitionSpec = {
                    (scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)) + fadeIn(tween(140)))
                        .togetherWith(scaleOut(tween(110)) + fadeOut(tween(110)))
                },
                label = "add_check_morph"
            ) { st ->
                Icon(
                    imageVector = when (st) {
                        -1 -> Icons.Rounded.Remove
                        1 -> Icons.Rounded.Check
                        else -> Icons.Rounded.Add
                    },
                    contentDescription = when (st) {
                        -1 -> "Removed"
                        1 -> "Added"
                        else -> "Add"
                    },
                    tint = fgColor,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = if (st == 1) iconRotation else 0f }
                )
            }

            if (expandedLabel != null) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = expandedLabel,
                    color = fgColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )
            } else if (isAdded && countSuffix > 1) {
                Spacer(Modifier.width(3.dp))
                Text(
                    text = "×$countSuffix",
                    color = fgColor,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Persistent toggle allowing users to switch between the new Maximum Data-Saving network mode (default)
 * and the Legacy/Classic full-preload network usage behavior from Settings at any time.
 */
object NetworkUsageModeStore {
    private const val PREF_NAME = "sonify_network_usage_mode_v1"
    private const val KEY_LEGACY = "use_legacy_network_usage"

    private val _useLegacyNetworkUsage = MutableStateFlow(false)
    val useLegacyNetworkUsage: StateFlow<Boolean> = _useLegacyNetworkUsage.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): Boolean {
        if (loaded) return _useLegacyNetworkUsage.value
        synchronized(this) {
            if (loaded) return _useLegacyNetworkUsage.value
            val saved = context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_LEGACY, false)
            _useLegacyNetworkUsage.value = saved
            loaded = true
            return saved
        }
    }

    fun isLegacyEnabled(context: Context): Boolean = ensureLoaded(context)

    fun isLegacyEnabledFast(): Boolean = _useLegacyNetworkUsage.value

    fun setLegacyEnabled(context: Context, enabled: Boolean) {
        _useLegacyNetworkUsage.value = enabled
        loaded = true
        context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_LEGACY, enabled)
            .apply()
    }
}

private object QuickSheetDataSaverCache {
    private val searchCache = LinkedHashMap<String, Pair<List<Track>, Long>>()
    private var whatsNewKey: String = ""
    private var whatsNewTracks: List<Track> = emptyList()
    private var whatsNewAtMs: Long = 0L

    @Synchronized
    fun getSearch(key: String): List<Track>? {
        val hit = searchCache[key] ?: return null
        if ((System.currentTimeMillis() - hit.second) > 10L * 60_000L) {
            searchCache.remove(key)
            return null
        }
        return hit.first
    }

    @Synchronized
    fun putSearch(key: String, results: List<Track>) {
        searchCache[key] = results to System.currentTimeMillis()
        while (searchCache.size > 40) {
            val oldest = searchCache.keys.firstOrNull() ?: break
            searchCache.remove(oldest)
        }
    }

    @Synchronized
    fun getWhatsNew(key: String): List<Track>? {
        if (key != whatsNewKey || whatsNewTracks.isEmpty()) return null
        return if ((System.currentTimeMillis() - whatsNewAtMs) < 30L * 60_000L) whatsNewTracks else null
    }

    @Synchronized
    fun putWhatsNew(key: String, tracks: List<Track>) {
        whatsNewKey = key
        whatsNewTracks = tracks
        whatsNewAtMs = System.currentTimeMillis()
    }

    @Synchronized
    fun invalidateWhatsNew() {
        whatsNewAtMs = 0L
    }
}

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
    val sheetContext = LocalContext.current
    val useLegacyNet by NetworkUsageModeStore.useLegacyNetworkUsage.collectAsState()
    LaunchedEffect(Unit) { NetworkUsageModeStore.ensureLoaded(sheetContext) }
    val str = state.strings
    val isEn = str.isEn
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableIntStateOf(0) } // 0=Search, 1=Liked, 2=Recent
    var query by remember { mutableStateOf("") }
    var searchHits by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isSearchingNow by remember { mutableStateOf(false) }
    var sessionAddedCount by remember(playlist.id) { mutableIntStateOf(0) }
    var addPulseNonces by remember(playlist.id) { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var justAddedPillIds by remember(playlist.id) { mutableStateOf<Set<String>>(emptySet()) }

    val existingIds = remember(playlist.tracks) { playlist.tracks.map { it.id }.toSet() }
    val offlinePool = remember(state.likedTracks, state.recentTracks, state.localAudioTracks, state.offlineTrackIds) {
        (state.likedTracks + state.recentTracks + state.localAudioTracks)
            .distinctBy { it.id }
            .filter { it.id in state.offlineTrackIds || it.source == StreamSource.LOCAL }
    }

    LaunchedEffect(query, state.settings.offlineMode, useLegacyNet) {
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
        val cacheKey = "${clean.lowercase()}|${state.settings.allowExplicit}|${state.settings.streamSource.name}"
        if (!useLegacyNet) {
            QuickSheetDataSaverCache.getSearch(cacheKey)?.let { cached ->
                searchHits = cached
                isSearchingNow = false
                return@LaunchedEffect
            }
        }
        isSearchingNow = true
        delay(if (useLegacyNet) 240L else 480L)
        val found = runCatching {
            val cap = if (!useLegacyNet && state.settings.dataSaver) 14 else 20
            vm.repo.searchTracks(clean, state.settings, maxResults = cap)
        }.getOrDefault(emptyList())
            .filter { state.settings.allowExplicit || !it.isExplicit }
        if (!useLegacyNet && found.isNotEmpty()) QuickSheetDataSaverCache.putSearch(cacheKey, found)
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(str.t("הוסף שירים לפלייליסט", "Add Songs to Playlist"), fontSize = 18.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        AnimatedAddedCounterBadge(count = sessionAddedCount, label = str.t("נוספו", "added"))
                    }
                    Text("${playlist.name} • ${playlist.tracks.size} ${str.songs}", color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = onDismiss) {
                    Text(str.t("סיום", "Done"), color = lgAccent(), fontWeight = FontWeight.ExtraBold)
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
                        val isFlashing = trk.id in justAddedPillIds
                        val pulseNonce = addPulseNonces[trk.id] ?: 0
                        val rowBg by animateColorAsState(
                            targetValue = when {
                                isFlashing -> lgAccent().copy(alpha = 0.18f)
                                isAdded -> lgAccent().copy(alpha = 0.07f)
                                else -> Color.Transparent
                            },
                            animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                            label = "pl_add_row_bg"
                        )
                        val titleColor by animateColorAsState(
                            targetValue = if (isAdded) lgAccent() else SpotifyWhite,
                            animationSpec = tween(durationMillis = 220),
                            label = "pl_add_title_col"
                        )

                        fun toggleTrack() {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (isAdded) {
                                vm.removeTrackFromPlaylist(playlist.id, trk.id)
                                justAddedPillIds = justAddedPillIds - trk.id
                                if (sessionAddedCount > 0) sessionAddedCount--
                            } else {
                                vm.addSingleTrackToPlaylistWithGuard(playlist.id, trk)
                                sessionAddedCount++
                                val nextNonce = pulseNonce + 1
                                addPulseNonces = addPulseNonces + (trk.id to nextNonce)
                                justAddedPillIds = justAddedPillIds + trk.id
                                scope.launch {
                                    delay(1_350L)
                                    if (addPulseNonces[trk.id] == nextNonce) {
                                        justAddedPillIds = justAddedPillIds - trk.id
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(rowBg)
                                .clickable { toggleTrack() }
                                .padding(vertical = 6.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(trk.artworkUrl, trk.title, Modifier.size(46.dp), trackId = trk.id, targetSizePx = 140)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(trk.title, color = titleColor, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(trk.artist, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.width(6.dp))
                            AnimatedAddTrackPillButton(
                                isAdded = isAdded,
                                pulseNonce = pulseNonce,
                                expandedLabel = if (isFlashing && isAdded) str.t("נוסף", "Added") else null,
                                onClick = { toggleTrack() }
                            )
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
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) lgSheetBg() else omniBeatGlassSafeColor(Color(0xF51A251F))),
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

    val bellContext = LocalContext.current
    val useLegacyNet by NetworkUsageModeStore.useLegacyNetworkUsage.collectAsState()
    LaunchedEffect(Unit) { NetworkUsageModeStore.ensureLoaded(bellContext) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    val bellCacheKey = remember(seedArtists, state.settings.allowExplicit, isEn) {
        "${seedArtists.joinToString(",")}|${state.settings.allowExplicit}|$isEn"
    }

    LaunchedEffect(bellCacheKey, refreshNonce, useLegacyNet) {
        if (state.settings.offlineMode) return@LaunchedEffect
        if (refreshNonce == 0 && !useLegacyNet) {
            QuickSheetDataSaverCache.getWhatsNew(bellCacheKey)?.let { cached ->
                freshTracks = cached
                isLoading = false
                return@LaunchedEffect
            }
        }
        isLoading = true
        val collected = mutableListOf<Track>()
        val queries = if (seedArtists.isNotEmpty()) {
            seedArtists.map { "$it new song 2026" }
        } else {
            listOf(if (isEn) "new music release 2026" else "שירים חדשים 2026")
        }
        val maxQueries = if (!useLegacyNet && (state.settings.dataSaver || !vm.repo.isOnWifi())) 2 else 4
        queries.take(maxQueries).forEach { q ->
            val hits = runCatching { vm.repo.searchTracks(q, state.settings, maxResults = 5) }.getOrDefault(emptyList())
            collected.addAll(hits)
        }
        val deduped = collected
            .filter { state.settings.allowExplicit || !it.isExplicit }
            .distinctBy { it.id }
            .take(24)
        freshTracks = deduped
        if (deduped.isNotEmpty()) QuickSheetDataSaverCache.putWhatsNew(bellCacheKey, deduped)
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!state.settings.offlineMode && !isLoading) {
                        IconButton(
                            onClick = {
                                QuickSheetDataSaverCache.invalidateWhatsNew()
                                refreshNonce++
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, str.t("רענן", "Refresh"), tint = SpotifySubtle, modifier = Modifier.size(19.dp))
                        }
                    }
                    if (displayed.isNotEmpty()) {
                        TextButton(onClick = { vm.playTrack(displayed.first(), displayed); onDismiss() }) {
                            Text(str.t("נגן הכל", "Play All"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                        }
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
// =====================================================================
// 7. BLOCKED ARTISTS STORE ("אל תנגן את האמן הזה" — Full Auto-Skip Block)
// =====================================================================

object BlockedArtistsStore {
    private const val PREF_NAME = "sonify_blocked_artists_v1"
    private const val KEY_SET = "blocked_artists_set"

    private val _blockedArtists = MutableStateFlow<Set<String>>(emptySet())
    val blockedArtists: StateFlow<Set<String>> = _blockedArtists.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): Set<String> {
        if (loaded) return _blockedArtists.value
        synchronized(this) {
            if (loaded) return _blockedArtists.value
            val saved = context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getStringSet(KEY_SET, emptySet())
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.toSet()
                ?: emptySet()
            _blockedArtists.value = saved
            loaded = true
            return saved
        }
    }

    private fun normalize(name: String): String =
        name.trim()
            .replace(" - Topic", "", ignoreCase = true)
            .replace("VEVO", "", ignoreCase = true)
            .replace(Regex("\\s+"), " ")
            .lowercase()

    fun isArtistBlocked(artistName: String): Boolean {
        val norm = normalize(artistName)
        if (norm.length < 2) return false
        return _blockedArtists.value.any { blocked ->
            val bn = normalize(blocked)
            bn.length >= 2 && (norm == bn || norm.contains(bn) || bn.contains(norm))
        }
    }

    fun isTrackBlocked(track: Track): Boolean {
        if (track.artist.isBlank() || track.isPodcastOrAudiobook) return false
        return isArtistBlocked(track.artist)
    }

    fun toggle(context: Context, artistName: String): Boolean {
        val clean = artistName.trim()
        if (clean.length < 2) return false
        val current = ensureLoaded(context)
        val normTarget = normalize(clean)
        val existingMatch = current.firstOrNull { normalize(it) == normTarget }
        val updated: Set<String>
        val nowBlocked: Boolean
        if (existingMatch != null) {
            updated = current - existingMatch
            nowBlocked = false
        } else {
            updated = current + clean
            nowBlocked = true
        }
        _blockedArtists.value = updated
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY_SET, updated).apply()
        return nowBlocked
    }

    fun clearAll(context: Context) {
        _blockedArtists.value = emptySet()
        loaded = true
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY_SET, emptySet()).apply()
    }
}

// =====================================================================
// 8. AUTO-DOWNLOAD PLAYLISTS STORE (Per-Playlist Automatic Offline Sync)
// =====================================================================

object AutoDownloadPlaylistsStore {
    private const val PREF_NAME = "sonify_auto_dl_playlists_v1"
    private const val KEY_SET = "auto_dl_playlist_ids"

    private val _playlistIds = MutableStateFlow<Set<String>>(emptySet())
    val playlistIds: StateFlow<Set<String>> = _playlistIds.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): Set<String> {
        if (loaded) return _playlistIds.value
        synchronized(this) {
            if (loaded) return _playlistIds.value
            val saved = context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getStringSet(KEY_SET, emptySet())
                ?.toSet()
                ?: emptySet()
            _playlistIds.value = saved
            loaded = true
            return saved
        }
    }

    fun isEnabled(playlistId: String): Boolean = playlistId in _playlistIds.value

    fun toggle(context: Context, playlistId: String): Boolean {
        val cur = ensureLoaded(context)
        val nowOn = playlistId !in cur
        val updated = if (nowOn) cur + playlistId else cur - playlistId
        _playlistIds.value = updated
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY_SET, updated).apply()
        return nowOn
    }
}

// =====================================================================
// 9. SMOOTH PULL-TO-REFRESH CONTAINER (Works on All Material3 Versions!)
// =====================================================================

@Composable
fun SonifyPullToRefreshContainer(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    isEn: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val lg = LocalLiquidGlass.current
    val latestOnRefresh by rememberUpdatedState(onRefresh)
    val latestIsRefreshing by rememberUpdatedState(isRefreshing)

    val triggerPx = 155f
    var pullPx by remember { mutableFloatStateOf(0f) }
    var crossedOnce by remember { mutableStateOf(false) }

    LaunchedEffect(isRefreshing) {
        if (!isRefreshing) {
            pullPx = 0f
            crossedOnce = false
        }
    }

    val conn = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && pullPx > 0f && available.y < 0f) {
                    val consumedY = available.y.coerceAtLeast(-pullPx)
                    pullPx = (pullPx + consumedY).coerceAtLeast(0f)
                    if (pullPx < triggerPx) crossedOnce = false
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && !latestIsRefreshing && available.y > 0f && consumed.y == 0f) {
                    pullPx = (pullPx + available.y * 0.48f).coerceIn(0f, triggerPx * 1.45f)
                    if (pullPx >= triggerPx && !crossedOnce) {
                        crossedOnce = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pullPx >= triggerPx && !latestIsRefreshing) {
                    latestOnRefresh()
                }
                pullPx = 0f
                crossedOnce = false
                return Velocity.Zero
            }
        }
    }

    val visualOffset by animateFloatAsState(
        targetValue = when {
            isRefreshing -> 92f
            pullPx > 8f -> pullPx.coerceAtMost(140f)
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.80f, stiffness = 420f),
        label = "sonify_ptr_offset"
    )
    val progress = (pullPx / triggerPx).coerceIn(0f, 1f)

    Box(modifier = modifier.nestedScroll(conn)) {
        content()

        if (visualOffset > 6f || isRefreshing) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .graphicsLayer {
                        translationY = (visualOffset - 40f).coerceIn(8f, 92f)
                        alpha = if (isRefreshing) 1f else (progress * 1.25f).coerceIn(0f, 1f)
                    }
                    .then(
                        if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 50.dp, tintColor = lgAccent(), tintStrength = 0.30f, activeGlow = true)
                        else Modifier.clip(RoundedCornerShape(50)).background(SpotifyDarkSurface)
                    )
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.2.dp, modifier = Modifier.size(16.dp))
                    Text(
                        text = if (isEn) "Refreshing..." else "מרענן...",
                        color = SpotifyWhite,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = if (progress >= 1f) lgAccent() else SpotifyWhite,
                        modifier = Modifier
                            .size(17.dp)
                            .graphicsLayer { rotationZ = progress * 240f }
                    )
                    Text(
                        text = if (progress >= 1f) {
                            if (isEn) "Release to refresh" else "שחרר לרענון"
                        } else {
                            if (isEn) "Pull to refresh" else "משוך לרענון"
                        },
                        color = if (progress >= 1f) lgAccent() else SpotifyWhite,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

// =====================================================================
// 10. CENTRAL DOWNLOADS MANAGER SHEET (מנהל הורדות מרכזי)
// =====================================================================

@Composable
fun DownloadsManagerSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val lg = LocalLiquidGlass.current
    val scope = rememberCoroutineScope()

    val autoDlIds by AutoDownloadPlaylistsStore.playlistIds.collectAsState()
    LaunchedEffect(Unit) { AutoDownloadPlaylistsStore.ensureLoaded(context) }

    var searchQuery by remember { mutableStateOf("") }
    var showDeleteAllConfirm by remember { mutableStateOf(false) }
    var isScanningIntegrity by remember { mutableStateOf(false) }

    val allDownloadedTracks = remember(
        state.offlineTrackIds,
        state.likedTracks,
        state.recentTracks,
        state.playlists,
        state.storageRefreshKey
    ) {
        val pool = (state.likedTracks + state.recentTracks + state.playlists.flatMap { it.tracks })
            .distinctBy { it.id }
            .filter { it.source != StreamSource.LOCAL && it.id in state.offlineTrackIds }
        pool
    }

    val activeDownloadTracks = remember(state.downloadingIds, state.likedTracks, state.recentTracks, state.playlists, state.queue) {
        val lookup = (state.queue + state.likedTracks + state.recentTracks + state.playlists.flatMap { it.tracks }).associateBy { it.id }
        state.downloadingIds.map { id ->
            lookup[id] ?: Track(id = id, title = id, artist = str.t("מוריד...", "Downloading..."))
        }
    }

    val filteredDownloaded = remember(allDownloadedTracks, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isBlank()) allDownloadedTracks
        else allDownloadedTracks.filter { it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) }
    }

    val autoSyncPlaylists = remember(state.playlists, autoDlIds) {
        state.playlists.filter { it.id in autoDlIds }
    }

    val totalMb = remember(state.offlineTrackIds.size, state.storageRefreshKey) {
        vm.repo.getOfflineSizeMb()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp)
                .imePadding()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(lgAccent().copy(alpha = 0.20f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.DownloadForOffline, null, tint = lgAccent(), modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(str.t("מנהל הורדות אופליין", "Downloads Manager"), fontSize = 18.5.sp, fontWeight = FontWeight.ExtraBold)
                        Text(
                            str.t(
                                "${state.offlineTrackIds.size} שירים שמורים • ${String.format(Locale.US, "%.1f", totalMb)} MB",
                                "${state.offlineTrackIds.size} offline tracks • ${String.format(Locale.US, "%.1f", totalMb)} MB"
                            ),
                            color = SpotifySubtle,
                            fontSize = 12.sp
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(str.t("סגור", "Done"), color = lgAccent(), fontWeight = FontWeight.ExtraBold)
                }
            }

            Spacer(Modifier.height(10.dp))

            // Action strip: Integrity Check, Open Offline Playlist, Delete All
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    OutlinedButton(
                        onClick = {
                            if (!isScanningIntegrity) {
                                isScanningIntegrity = true
                                scope.launch {
                                    val rep = OfflineIntegrityScanner.scanAndRepair(context)
                                    vm.refreshOfflineStorageState()
                                    isScanningIntegrity = false
                                    vm.notifyStatus(
                                        str.t(
                                            "בדיקת תקינות: ${rep.healthyTracksCount} תקינים • נוקו ${rep.removedCorruptCount + rep.removedTempCount} קבצים",
                                            "Integrity check: ${rep.healthyTracksCount} healthy • Cleaned ${rep.removedCorruptCount + rep.removedTempCount} files"
                                        )
                                    )
                                }
                            }
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.65f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        if (isScanningIntegrity) {
                            CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                        } else {
                            Icon(Icons.Rounded.Verified, null, tint = lgAccent(), modifier = Modifier.size(15.dp))
                        }
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("בדוק תקינות", "Verify Files"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (state.offlineTrackIds.isNotEmpty()) {
                    item {
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                vm.openOfflineDownloadsPlaylist()
                            },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, SpotifyCard),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("פתח פלייליסט אופליין", "Open Offline List"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item {
                        OutlinedButton(
                            onClick = { showDeleteAllConfirm = true },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color(0xFFFF8A80).copy(alpha = 0.6f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, null, tint = Color(0xFFFF8A80), modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("מחק הכל", "Delete All"), color = Color(0xFFFF8A80), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Active Bulk / Single Downloads Section
            if (state.activeBulkDownloadPlaylistId != null || activeDownloadTracks.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp, tintColor = lgAccent(), tintStrength = 0.20f, activeGlow = true) else Modifier),
                    shape = RoundedCornerShape(if (lg.isActive) 16.dp else 12.dp),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (state.activeBulkDownloadPlaylistId != null) {
                                    str.t("הורדת פלייליסט פעילה (${state.bulkDownloadDone}/${state.bulkDownloadTotal})", "Active Playlist Download (${state.bulkDownloadDone}/${state.bulkDownloadTotal})")
                                } else {
                                    str.t("הורדות פעילות כעת (${activeDownloadTracks.size})", "Downloading Now (${activeDownloadTracks.size})")
                                },
                                color = lgAccent(),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.5.sp
                            )
                            TextButton(
                                onClick = { vm.cancelAllActiveDownloads() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(str.t("עצור הכל", "Stop All"), color = Color(0xFFFF8A80), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (state.activeBulkDownloadPlaylistId != null && state.bulkDownloadTotal > 0) {
                            LinearProgressIndicator(
                                progress = { (state.bulkDownloadDone.toFloat() / state.bulkDownloadTotal.toFloat()).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                                color = lgAccent(),
                                trackColor = SpotifyDarkSurface
                            )
                        }
                        activeDownloadTracks.take(4).forEach { dlTrk ->
                            val pct = state.downloadProgress[dlTrk.id]
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(dlTrk.title, color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(if (pct != null) "$pct%" else str.t("מכין זרם...", "Resolving..."), color = SpotifySubtle, fontSize = 10.5.sp)
                                }
                                IconButton(onClick = { vm.downloadOffline(dlTrk) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Rounded.Close, "Cancel", tint = Color(0xFFFF8A80), modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Auto-Download Synced Playlists Pills
            if (autoSyncPlaylists.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    str.t("פלייליסטים בסנכרון אופליין אוטומטי:", "Auto-Downloading Playlists:"),
                    color = SpotifySubtle,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(5.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(autoSyncPlaylists, key = { "autosync_${it.id}" }) { pl ->
                        Row(
                            modifier = Modifier
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassPill(selected = true)
                                    else Modifier.clip(RoundedCornerShape(50)).background(lgAccent().copy(alpha = 0.2f))
                                )
                                .clickable {
                                    onDismiss()
                                    vm.openPlaylist(pl)
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Sync, null, tint = lgAccent(), modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(pl.name, color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            if (allDownloadedTracks.size >= 4) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(str.t("סנן שירים שהורדו...", "Filter downloaded songs..."), fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = lgAccent(), modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, null, tint = SpotifySubtle, modifier = Modifier.size(17.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
            }

            if (filteredDownloaded.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.CloudDone, null, tint = SpotifySubtle, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (allDownloadedTracks.isEmpty()) {
                                str.t("אין עדיין שירים שהורדו לאופליין", "No offline downloads yet")
                            } else {
                                str.t("לא נמצאו הורדות תואמות לחיפוש", "No matching downloads")
                            },
                            color = SpotifySubtle,
                            fontSize = 13.sp
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(filteredDownloaded, key = { "dlmgr_${it.id}" }) { trk ->
                        val sizeMb = remember(trk.id, state.storageRefreshKey) { vm.repo.getOfflineFileSizeMb(trk.id) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 14.dp, tintStrength = 0.12f)
                                    else Modifier.clip(RoundedCornerShape(10.dp)).background(SpotifyCard)
                                )
                                .clickable {
                                    vm.playTrack(trk, filteredDownloaded)
                                    onDismiss()
                                }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(trk.artworkUrl, trk.title, Modifier.size(44.dp), trackId = trk.id, targetSizePx = 128)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(trk.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val sizeLabel = if (sizeMb >= 0.1f) " • ${String.format(Locale.US, "%.1f", sizeMb)} MB" else ""
                                Text("${trk.artist}$sizeLabel", color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(
                                onClick = { vm.downloadOffline(trk) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, str.t("הסר מהורדות", "Remove Download"), tint = Color(0xFFFF8A80), modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeleteAllConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteAllConfirm = false },
            containerColor = lgSheetBg(),
            title = { Text(str.t("מחיקת כל ההורדות", "Delete All Downloads?"), color = SpotifyWhite, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    str.t("פעולה זו תמחק את כל ${state.offlineTrackIds.size} השירים השמורים לאופליין (${String.format(Locale.US, "%.1f", totalMb)} MB).",
                        "This removes all ${state.offlineTrackIds.size} offline songs (${String.format(Locale.US, "%.1f", totalMb)} MB)."),
                    color = SpotifySubtle
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.removeAllDownloads()
                    showDeleteAllConfirm = false
                }) { Text(str.t("מחק הכל", "Delete All"), color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showDeleteAllConfirm = false }) { Text(str.cancel, color = SpotifySubtle) } }
        )
    }
}

// =====================================================================
// 11. PLAYLIST .M3U & TEXT EXPORT SHEET (ייצוא קובץ M3U אמיתי + שיתוף)
// =====================================================================

@Composable
fun PlaylistM3uExportSheet(
    playlist: Playlist,
    str: AppStrings,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val lg = LocalLiquidGlass.current

    val m3uContent = remember(playlist.id, playlist.tracks) {
        buildString {
            appendLine("#EXTM3U")
            appendLine("#PLAYLIST:${playlist.name}")
            playlist.tracks.forEach { t ->
                val durSec = (t.durationMs / 1000L).coerceAtLeast(-1L)
                appendLine("#EXTINF:$durSec,${t.artist} - ${t.title}")
                val loc = when {
                    t.source == StreamSource.LOCAL && !t.localUri.isNullOrBlank() -> t.localUri.orEmpty()
                    t.source == StreamSource.YOUTUBE && t.id.length == 11 -> "https://music.youtube.com/watch?v=${t.id}"
                    else -> SonifyShareLinks.trackUrl(t, 0L)
                }
                appendLine(loc)
            }
        }
    }

    val safeFileName = remember(playlist.name) {
        val clean = playlist.name.replace(Regex("[^\\p{L}\\p{N}_\\- ]"), "").trim().ifBlank { "Sonify_Playlist" }
        "${clean.take(40)}.m3u"
    }

    val saveM3uLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/x-mpegurl")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(m3uContent.toByteArray(Charsets.UTF_8))
                            out.flush()
                        } != null
                    }.getOrDefault(false)
                }
                vm.notifyStatus(
                    if (ok) str.t("קובץ $safeFileName נשמר בהצלחה!", "Saved $safeFileName!")
                    else str.t("שמירת קובץ ה-M3U נכשלה", "Failed to save .m3u file")
                )
                if (ok) onDismiss()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Description, null, tint = lgAccent(), modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(str.t("ייצוא ושיתוף פלייליסט", "Export Playlist"), fontSize = 18.5.sp, fontWeight = FontWeight.ExtraBold)
                    Text("${playlist.name} • ${playlist.tracks.size} ${str.songs}", color = SpotifySubtle, fontSize = 12.sp)
                }
            }

            Button(
                onClick = { saveM3uLauncher.launch(safeFileName) },
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Icon(Icons.Rounded.SaveAlt, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(str.t("שמור קובץ .m3u למכשיר", "Save .m3u File to Device"), fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
            }

            OutlinedButton(
                onClick = {
                    val exportBody = vm.buildPlaylistExportText(playlist)
                    clipboard.setText(AnnotatedString(exportBody))
                    vm.notifyStatus(str.t("רשימת השירים הועתקה ללוח", "Tracklist copied to clipboard"))
                    runCatching {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, exportBody)
                        }, str.t("שתף רשימת שירים", "Share Tracklist")))
                    }
                    onDismiss()
                },
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Icon(Icons.Rounded.Share, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(str.t("שתף רשימת שירים כטקסט (WhatsApp / הודעה)", "Share Clean Tracklist Text"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }

            OutlinedButton(
                onClick = {
                    clipboard.setText(AnnotatedString(m3uContent))
                    vm.notifyStatus(str.t("תוכן ה-M3U הועתק ללוח!", "M3U text copied to clipboard!"))
                    onDismiss()
                },
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, if (lg.isActive) Color.White.copy(alpha = 0.25f) else SpotifyCard),
                modifier = Modifier.fillMaxWidth().height(44.dp)
            ) {
                Icon(Icons.Rounded.ContentCopy, null, tint = SpotifySubtle, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(str.t("העתק קוד M3U ללוח", "Copy M3U Text to Clipboard"), color = SpotifyWhite, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
            }
        }
    }
}

// =====================================================================
// 12. BLOCKED ARTISTS MANAGEMENT CARD (For Privacy & Taste Settings)
// =====================================================================

@Composable
fun BlockedArtistsSettingsCard(
    str: AppStrings,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val blocked by BlockedArtistsStore.blockedArtists.collectAsState()
    val lg = LocalLiquidGlass.current
    LaunchedEffect(Unit) { BlockedArtistsStore.ensureLoaded(context) }

    if (blocked.isEmpty()) return

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.DoNotDisturbAlt, null, tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        str.t("אמנים חסומים (\"אל תנגן אמן זה\")", "Blocked Artists (Don't Play)"),
                        color = Color(0xFFFF8A80),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp
                    )
                }
                TextButton(onClick = { vm.clearAllBlockedArtists() }) {
                    Text(str.t("בטל הכל", "Unblock All"), color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(6.dp))
            blocked.sorted().forEach { artist ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(artist, color = SpotifyWhite, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { vm.toggleBlockArtist(artist) }) {
                        Text(str.t("בטל חסימה", "Unblock"), color = lgAccent(), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
// =====================================================================
// 12B. LEGACY NETWORK USAGE SETTINGS CARD (החלפה בין חיסכון נתונים לשימוש ברשת הישן)
// =====================================================================

@Composable
fun LegacyNetworkUsageSettingsCard(
    str: AppStrings,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val useLegacy by NetworkUsageModeStore.useLegacyNetworkUsage.collectAsState()
    val lg = LocalLiquidGlass.current
    LaunchedEffect(Unit) { NetworkUsageModeStore.ensureLoaded(context) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { vm.setUseLegacyNetworkUsage(!useLegacy) }
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (useLegacy) Icons.Rounded.Sync else Icons.Rounded.CloudDone,
                        contentDescription = null,
                        tint = lgAccent(),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = str.t("שימוש ברשת הישן (טעינה מלאה מראש)", "Legacy Network Usage (Full Preload)"),
                        color = SpotifyWhite,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (useLegacy) {
                        str.t(
                            "פעיל • מחזיר את השימוש הישן ברשת: טעינה מוקדמת מלאה של השירים הבאים, חיפוש מילים מקבילי מכל הספקים ותמונות ברזולוציה מלאה.",
                            "ON • Restores classic network behavior: full next-track preloading, parallel multi-provider lyrics race, and full-res images."
                        )
                    } else {
                        str.t(
                            "כבוי (מצב חיסכון נתונים חכם) • חוסך דאטה ברקע בלי לפגוע באיכות הזרמת האודיו שבחרת בהגדרות.",
                            "OFF (Smart Data Saver) • Cuts background traffic while keeping your exact selected audio streaming quality."
                        )
                    },
                    color = SpotifySubtle,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
            val accent = if (lg.isActive) lg.resolvedAccent else lgAccent()
            Switch(
                checked = useLegacy,
                onCheckedChange = { vm.setUseLegacyNetworkUsage(it) },
                colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF070A0F), checkedTrackColor = accent)
            )
        }
    }
}

// =====================================================================
// 13. TAP-ACTIVE-TAB SCROLL-TO-TOP BUS & PLAYLIST REMOVE UNDO BUS
// =====================================================================

object TabScrollToTopBus {
    private val _events = MutableStateFlow<Pair<MainTab, Long>?>(null)
    val events: StateFlow<Pair<MainTab, Long>?> = _events.asStateFlow()

    fun trigger(tab: MainTab) {
        _events.value = tab to System.nanoTime()
    }
}

data class PlaylistRemovedTrackUndo(
    val playlistId: String,
    val track: Track,
    val originalIndex: Int,
    val timestampMs: Long = System.currentTimeMillis()
)

object PlaylistRemoveUndoBus {
    private val _pending = MutableStateFlow<PlaylistRemovedTrackUndo?>(null)
    val pending: StateFlow<PlaylistRemovedTrackUndo?> = _pending.asStateFlow()

    fun record(playlistId: String, track: Track, originalIndex: Int) {
        _pending.value = PlaylistRemovedTrackUndo(playlistId, track, originalIndex)
    }

    fun clear() {
        _pending.value = null
    }
}

// =====================================================================
// 14. REUSABLE FLOATING UNDO ACTION BANNER (Liquid Glass + Classic)
// =====================================================================

@Composable
fun UndoActionBanner(
    visible: Boolean,
    message: String,
    undoLabel: String,
    onUndo: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier
    ) {
        val lg = LocalLiquidGlass.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .then(
                    if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 18.dp, tintColor = lgAccent(), tintStrength = 0.28f, activeGlow = true)
                    else Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xF51E2622))
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.Undo, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = message,
                    color = SpotifyWhite,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onUndo,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                ) {
                    Text(undoLabel, color = lgAccent(), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Close, "Dismiss", tint = SpotifySubtle, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

// =====================================================================
// 15. SEARCH "TOP RESULT" HERO CARD (כרטיס "התוצאה המובילה" בחיפוש)
// =====================================================================

@Composable
fun SearchTopResultCard(
    query: String,
    topArtist: SearchArtistResult?,
    topTrack: Track?,
    allTracks: List<Track>,
    isPlayingCurrentTrack: Boolean,
    isAudioPlaying: Boolean,
    str: AppStrings,
    onOpenArtist: (SearchArtistResult) -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onTrackOptions: (Track) -> Unit
) {
    val q = query.trim().lowercase()
    if (q.isBlank() || (topArtist == null && topTrack == null)) return

    val artistWins = remember(q, topArtist, topTrack) {
        if (topArtist == null) false
        else if (topTrack == null) true
        else {
            val aName = topArtist.name.trim().lowercase()
            val tTitle = topTrack.title.trim().lowercase()
            val aExact = aName == q || aName.startsWith(q)
            val tExact = tTitle == q || tTitle.startsWith(q)
            when {
                aExact && !tExact -> true
                tExact && !aExact -> false
                aName.contains(q) && !tTitle.contains(q) -> true
                else -> false
            }
        }
    }

    val lg = LocalLiquidGlass.current
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(
            text = str.t("התוצאה המובילה", "Top result"),
            color = SpotifyWhite,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 16.5.sp
        )
        Spacer(Modifier.height(8.dp))
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintColor = lgAccent(), tintStrength = 0.16f)
                    else Modifier
                )
                .clickable {
                    if (artistWins && topArtist != null) onOpenArtist(topArtist)
                    else if (topTrack != null) onPlayTrack(topTrack, allTracks)
                },
            shape = RoundedCornerShape(if (lg.isActive) 20.dp else 14.dp),
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (artistWins && topArtist != null) {
                    ArtworkImage(
                        url = topArtist.artworkUrl,
                        contentDescription = topArtist.name,
                        modifier = Modifier.size(84.dp).clip(CircleShape),
                        targetSizePx = 220
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = topArtist.name,
                                color = SpotifyWhite,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(Modifier.width(5.dp))
                            SpotifyVerifiedBadge(size = 16.dp)
                        }
                        Spacer(Modifier.height(5.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.42f))
                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                            ) {
                                Text(str.t("אמן", "Artist"), color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            if (topArtist.subscribers.isNotBlank()) {
                                Text(topArtist.subscribers, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    LiquidGlassPlayOrb(
                        icon = Icons.Rounded.PlayArrow,
                        contentDescription = str.playAll,
                        size = 46.dp,
                        iconSize = 26.dp,
                        onClick = {
                            if (topTrack != null) onPlayTrack(topTrack, allTracks)
                            else onOpenArtist(topArtist)
                        }
                    )
                } else if (topTrack != null) {
                    ArtworkImage(
                        url = topTrack.artworkUrl,
                        contentDescription = topTrack.title,
                        modifier = Modifier.size(84.dp).clip(RoundedCornerShape(12.dp)),
                        trackId = topTrack.id,
                        targetSizePx = 220
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = topTrack.title,
                            color = if (isPlayingCurrentTrack) lgAccent() else SpotifyWhite,
                            fontSize = 17.5.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(5.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.42f))
                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    if (topTrack.isPodcastOrAudiobook) str.t("פודקאסט", "Podcast") else str.t("שיר", "Song"),
                                    color = SpotifyWhite,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = topTrack.artist,
                                color = SpotifySubtle,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LiquidGlassPlayOrb(
                            icon = if (isPlayingCurrentTrack && isAudioPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Play",
                            size = 46.dp,
                            iconSize = 26.dp,
                            onClick = { onPlayTrack(topTrack, allTracks) }
                        )
                        IconButton(onClick = { onTrackOptions(topTrack) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.MoreHoriz, "More", tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// 16. FULL-SCREEN ZOOMABLE ALBUM ARTWORK VIEWER (תצוגת עטיפה במסך מלא)
// =====================================================================

@Composable
fun FullScreenArtworkDialog(
    track: Track,
    str: AppStrings,
    onDismiss: () -> Unit
) {
    var scale by remember(track.id) { mutableFloatStateOf(1f) }
    var offset by remember(track.id) { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .pointerInput(track.id) {
                    detectTapGestures(
                        onTap = { if (scale <= 1.05f) onDismiss() },
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.3f
                            }
                        }
                    )
                }
                .pointerInput(track.id) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4.2f)
                        scale = nextScale
                        offset = if (nextScale <= 1.02f) {
                            Offset.Zero
                        } else {
                            val maxPan = (nextScale - 1f) * 320f
                            Offset(
                                x = (offset.x + pan.x).coerceIn(-maxPan, maxPan),
                                y = (offset.y + pan.y).coerceIn(-maxPan, maxPan)
                            )
                        }
                    }
                }
        ) {
            ArtworkImage(
                url = track.artworkUrl,
                contentDescription = track.title,
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(0.92f)
                    .aspectRatio(1f)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
                    .clip(RoundedCornerShape(16.dp)),
                trackId = track.id,
                targetSizePx = 720
            )

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (scale > 1.05f) "${String.format(Locale.US, "%.1f", scale)}x" else str.t("צביטה או לחיצה כפולה לזום", "Pinch or double-tap to zoom"),
                    color = SpotifyWhite.copy(alpha = 0.72f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f))
                ) {
                    Icon(Icons.Rounded.Close, "Close", tint = SpotifyWhite)
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = track.title,
                    color = SpotifyWhite,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (track.album.isNotBlank() && !track.album.equals(track.title, ignoreCase = true)) {
                        "${track.artist} • ${track.album}"
                    } else track.artist,
                    color = SpotifySubtle,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

// =====================================================================
// 17. "+ ADD SONGS TO QUEUE" SHEET (הוספת שירים ישירות מתוך תור ההשמעה)
// =====================================================================

@Composable
fun QueueAddSongsSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val qContext = LocalContext.current
    val useLegacyNet by NetworkUsageModeStore.useLegacyNetworkUsage.collectAsState()
    LaunchedEffect(Unit) { NetworkUsageModeStore.ensureLoaded(qContext) }
    val str = state.strings
    val isEn = str.isEn
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableIntStateOf(0) } // 0=Search, 1=Liked, 2=Recent
    var query by remember { mutableStateOf("") }
    var searchHits by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isSearchingNow by remember { mutableStateOf(false) }
    var sessionQueuedTotal by remember { mutableIntStateOf(0) }
    var queuedCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var pulseNonces by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var flashLabels by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var removedFlashIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var lastAddedAtMs by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    val latestState by rememberUpdatedState(state)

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
        val cacheKey = "${clean.lowercase()}|${state.settings.allowExplicit}|${state.settings.streamSource.name}"
        if (!useLegacyNet) {
            QuickSheetDataSaverCache.getSearch(cacheKey)?.let { cached ->
                searchHits = cached
                isSearchingNow = false
                return@LaunchedEffect
            }
        }
        isSearchingNow = true
        delay(if (useLegacyNet) 220L else 480L)
        val found = runCatching {
            val cap = if (!useLegacyNet && state.settings.dataSaver) 14 else 20
            vm.repo.searchTracks(clean, state.settings, maxResults = cap)
        }.getOrDefault(emptyList())
            .filter { state.settings.allowExplicit || !it.isExplicit }
        if (!useLegacyNet && found.isNotEmpty()) QuickSheetDataSaverCache.putSearch(cacheKey, found)
        if (query.trim() == clean) {
            searchHits = found
            isSearchingNow = false
        }
    }

    val displayed = remember(activeTab, query, searchHits, state.likedTracks, state.recentTracks, state.trendingSongs) {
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(str.t("הוסף שירים לתור", "Add to Queue"), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        AnimatedAddedCounterBadge(count = sessionQueuedTotal, label = str.t("נוספו", "added"))
                    }
                    Text(
                        str.t("לחיצה להוספה/הסרה • לחיצה כפולה להוספה שוב • ${state.queue.size} בתור", "Tap to add/remove • Double-tap to add again • ${state.queue.size} in queue"),
                        color = SpotifySubtle,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(str.t("סיום", "Done"), color = lgAccent(), fontWeight = FontWeight.ExtraBold)
                }
            }
            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(str.t("חפש שיר או אמן להוספה לתור...", "Search a song or artist to queue..."), fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = lgAccent(), modifier = Modifier.size(19.dp)) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, "Clear", tint = SpotifySubtle, modifier = Modifier.size(17.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    0 to str.t("חיפוש ומומלצים", "Search & Picks"),
                    1 to "${str.t("אהובים", "Liked")} (${state.likedTracks.size})",
                    2 to "${str.t("אחרונים", "Recent")} (${state.recentTracks.size})"
                ).forEach { (idx, label) ->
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
                    CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
                }
            } else if (displayed.isEmpty()) {
                Text(
                    text = str.t("הקלד שם שיר או אמן למעלה להוספה מיידית לתור", "Type a song or artist above to add to your queue"),
                    color = SpotifySubtle,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 30.dp)
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 390.dp)) {
                    items(displayed, key = { "qadd_${activeTab}_${it.id}" }) { trk ->
                        val addedCount = queuedCounts[trk.id] ?: 0
                        val isAdded = addedCount > 0
                        val isRemovedFlash = trk.id in removedFlashIds
                        val flashText = flashLabels[trk.id]
                        val pulseNonce = pulseNonces[trk.id] ?: 0
                        val rowBg by animateColorAsState(
                            targetValue = when {
                                isRemovedFlash -> Color(0xFF4A2323).copy(alpha = 0.45f)
                                flashText != null -> lgAccent().copy(alpha = 0.20f)
                                isAdded -> lgAccent().copy(alpha = 0.08f)
                                else -> Color.Transparent
                            },
                            animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                            label = "q_add_row_bg"
                        )
                        val titleColor by animateColorAsState(
                            targetValue = when {
                                isRemovedFlash -> Color(0xFFFF8A80)
                                isAdded -> lgAccent()
                                else -> SpotifyWhite
                            },
                            animationSpec = tween(durationMillis = 220),
                            label = "q_add_title_col"
                        )

                        fun triggerQueueAdd(playNext: Boolean, isRepeatAdd: Boolean = false) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (playNext) vm.playNextInQueue(trk) else vm.addToQueue(trk)
                            val curCount = queuedCounts[trk.id] ?: 0
                            sessionQueuedTotal++
                            queuedCounts = queuedCounts + (trk.id to (curCount + 1))
                            removedFlashIds = removedFlashIds - trk.id
                            lastAddedAtMs = lastAddedAtMs + (trk.id to System.currentTimeMillis())
                            val nextNonce = (pulseNonces[trk.id] ?: 0) + 1
                            pulseNonces = pulseNonces + (trk.id to nextNonce)
                            val label = when {
                                playNext -> str.t("הבא בתור", "Up Next")
                                isRepeatAdd || curCount >= 1 -> str.t("נוסף שוב", "Added Again")
                                else -> str.t("נוסף", "Added")
                            }
                            flashLabels = flashLabels + (trk.id to label)
                            scope.launch {
                                delay(1_400L)
                                if (pulseNonces[trk.id] == nextNonce) {
                                    flashLabels = flashLabels - trk.id
                                }
                            }
                        }

                        fun triggerQueueRemove() {
                            val curCount = queuedCounts[trk.id] ?: 0
                            if (curCount <= 0) return
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val curQ = latestState.queue
                            val curIdx = latestState.currentIndex
                            val removeIdx = curQ.indices.lastOrNull { i -> i > curIdx && curQ[i].id == trk.id }
                                ?: curQ.indices.lastOrNull { i -> i != curIdx && curQ[i].id == trk.id }
                            if (removeIdx != null) {
                                vm.removeFromQueue(removeIdx)
                            }
                            val nextCount = (curCount - 1).coerceAtLeast(0)
                            queuedCounts = if (nextCount > 0) queuedCounts + (trk.id to nextCount) else queuedCounts - trk.id
                            sessionQueuedTotal = (sessionQueuedTotal - 1).coerceAtLeast(0)
                            val nextNonce = (pulseNonces[trk.id] ?: 0) + 1
                            pulseNonces = pulseNonces + (trk.id to nextNonce)
                            removedFlashIds = removedFlashIds + trk.id
                            flashLabels = flashLabels + (trk.id to str.t("הוסר", "Removed"))
                            scope.launch {
                                delay(950L)
                                if (pulseNonces[trk.id] == nextNonce) {
                                    removedFlashIds = removedFlashIds - trk.id
                                    flashLabels = flashLabels - trk.id
                                }
                            }
                        }

                        val latestTriggerAdd by rememberUpdatedState<(Boolean, Boolean) -> Unit> { pn, rep ->
                            triggerQueueAdd(pn, rep)
                        }
                        val latestTriggerRemove by rememberUpdatedState<() -> Unit> {
                            triggerQueueRemove()
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(rowBg)
                                .pointerInput(trk.id, isAdded) {
                                    if (!isAdded) {
                                        detectTapGestures(
                                            onTap = { latestTriggerAdd(false, false) }
                                        )
                                    } else {
                                        detectTapGestures(
                                            onTap = {
                                                val elapsed = System.currentTimeMillis() - (lastAddedAtMs[trk.id] ?: 0L)
                                                if (elapsed < 340L) {
                                                    latestTriggerAdd(false, true)
                                                } else {
                                                    latestTriggerRemove()
                                                }
                                            },
                                            onDoubleTap = {
                                                latestTriggerAdd(false, true)
                                            }
                                        )
                                    }
                                }
                                .padding(vertical = 6.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtworkImage(trk.artworkUrl, trk.title, Modifier.size(44.dp), trackId = trk.id, targetSizePx = 128)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(trk.title, color = titleColor, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(trk.artist, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (flashText == null) {
                                IconButton(
                                    onClick = { triggerQueueAdd(playNext = true) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Rounded.SkipNext, str.t("השמע הבא", "Play Next"), tint = lgAccent(), modifier = Modifier.size(20.dp))
                                }
                            }
                            Spacer(Modifier.width(4.dp))
                            AnimatedAddTrackPillButton(
                                isAdded = isAdded,
                                pulseNonce = pulseNonce,
                                expandedLabel = flashText,
                                isRemovedFlash = isRemovedFlash,
                                countSuffix = addedCount,
                                onClick = null
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
