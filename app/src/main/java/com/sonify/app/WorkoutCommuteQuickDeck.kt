@file:kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.sonify.app

import android.app.Activity
import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Active Quick-Deck Profile: Workout (Gym / Run) vs Commute (Drive / Transit).
 */
enum class QuickDeckMode(
    val labelHe: String,
    val labelEn: String,
    val subHe: String,
    val subEn: String,
    val icon: ImageVector,
    val accentHex: Long
) {
    WORKOUT(
        labelHe = "מצב אימון",
        labelEn = "Workout Mode",
        subHe = "כפתורים גדולים, נעילת כיס/יד ופלייליסט אימון",
        subEn = "Oversized buttons, pocket lock & workout playlist",
        icon = Icons.Rounded.FitnessCenter,
        accentHex = 0xFF1DB954
    ),
    COMMUTE(
        labelHe = "מצב נהיגה / נסיעה",
        labelEn = "Drive & Commute",
        subHe = "ניגודיות גבוהה לדרך, דילוג מהיר ו-Automix",
        subEn = "High-contrast road controls, quick skip & Automix",
        icon = Icons.Rounded.DirectionsCar,
        accentHex = 0xFF1E88E5
    );

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
    fun sub(isEn: Boolean): String = if (isEn) subEn else subHe
}

data class WorkoutCommutePrefs(
    val defaultMode: QuickDeckMode = QuickDeckMode.WORKOUT,
    val skipSeconds: Int = 15, // 15 or 30
    val keepScreenOn: Boolean = true,
    val pocketLockAutoDim: Boolean = true,
    val showVolumeControls: Boolean = true,
    val autoShuffleFavoritePlaylist: Boolean = true,
    val workoutPlaylistId: String = "virtual_liked",
    val workoutPlaylistTitle: String = "",
    val commutePlaylistId: String = "virtual_liked",
    val commutePlaylistTitle: String = ""
)

/**
 * Persistent preferences store for Workout & Commute Quick-Deck.
 */
object WorkoutCommuteStore {
    private const val PREF_NAME = "sonify_workout_commute_deck_v1"

    private val _prefs = MutableStateFlow(WorkoutCommutePrefs())
    val prefs: StateFlow<WorkoutCommutePrefs> = _prefs.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): WorkoutCommutePrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val mode = runCatching {
                QuickDeckMode.valueOf(p.getString("default_mode", QuickDeckMode.WORKOUT.name)!!)
            }.getOrDefault(QuickDeckMode.WORKOUT)
            val skipSec = p.getInt("skip_seconds", 15).let { if (it == 30) 30 else 15 }
            val parsed = WorkoutCommutePrefs(
                defaultMode = mode,
                skipSeconds = skipSec,
                keepScreenOn = p.getBoolean("keep_screen_on", true),
                pocketLockAutoDim = p.getBoolean("pocket_lock_dim", true),
                showVolumeControls = p.getBoolean("show_volume", true),
                autoShuffleFavoritePlaylist = p.getBoolean("auto_shuffle_fav", true),
                workoutPlaylistId = p.getString("workout_pl_id", "virtual_liked") ?: "virtual_liked",
                workoutPlaylistTitle = p.getString("workout_pl_title", "") ?: "",
                commutePlaylistId = p.getString("commute_pl_id", "virtual_liked") ?: "virtual_liked",
                commutePlaylistTitle = p.getString("commute_pl_title", "") ?: ""
            )
            _prefs.value = parsed
            loaded = true
            return parsed
        }
    }

    fun update(context: Context, transform: (WorkoutCommutePrefs) -> WorkoutCommutePrefs): WorkoutCommutePrefs {
        val next = transform(ensureLoaded(context))
        _prefs.value = next
        persist(context, next)
        return next
    }

    private fun persist(context: Context, s: WorkoutCommutePrefs) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("default_mode", s.defaultMode.name)
            .putInt("skip_seconds", if (s.skipSeconds == 30) 30 else 15)
            .putBoolean("keep_screen_on", s.keepScreenOn)
            .putBoolean("pocket_lock_dim", s.pocketLockAutoDim)
            .putBoolean("show_volume", s.showVolumeControls)
            .putBoolean("auto_shuffle_fav", s.autoShuffleFavoritePlaylist)
            .putString("workout_pl_id", s.workoutPlaylistId)
            .putString("workout_pl_title", s.workoutPlaylistTitle)
            .putString("commute_pl_id", s.commutePlaylistId)
            .putString("commute_pl_title", s.commutePlaylistTitle)
            .apply()
    }
}

private data class QuickDeckPlaylistOption(
    val id: String,
    val title: String,
    val subtitle: String,
    val tracks: List<Track>,
    val playlistRef: Playlist? = null
)

private fun buildQuickDeckPlaylistOptions(state: UiState): List<QuickDeckPlaylistOption> {
    val str = state.strings
    val out = mutableListOf<QuickDeckPlaylistOption>()

    if (state.likedTracks.isNotEmpty()) {
        out.add(
            QuickDeckPlaylistOption(
                id = "virtual_liked",
                title = str.likedSongs,
                subtitle = "${state.likedTracks.size} ${str.songs}",
                tracks = state.likedTracks
            )
        )
    }

    val offlineTracks = (state.likedTracks + state.recentTracks + state.playlists.flatMap { it.tracks })
        .distinctBy { it.id }
        .filter { it.id in state.offlineTrackIds }
    if (offlineTracks.isNotEmpty()) {
        out.add(
            QuickDeckPlaylistOption(
                id = "virtual_offline",
                title = str.offlineDownloads,
                subtitle = "${offlineTracks.size} ${str.songs}",
                tracks = offlineTracks
            )
        )
    }

    if (state.localAudioTracks.isNotEmpty()) {
        out.add(
            QuickDeckPlaylistOption(
                id = "virtual_local",
                title = str.t("קבצי המכשיר", "Device Audio"),
                subtitle = "${state.localAudioTracks.size} ${str.songs}",
                tracks = state.localAudioTracks
            )
        )
    }

    state.playlists.filter { it.tracks.isNotEmpty() }.forEach { pl ->
        out.add(
            QuickDeckPlaylistOption(
                id = pl.id,
                title = pl.name,
                subtitle = "${pl.tracks.size} ${str.songs}",
                tracks = pl.tracks,
                playlistRef = pl
            )
        )
    }

    state.homeMixPlaylists.filter { it.tracks.isNotEmpty() }.forEach { pl ->
        if (out.none { it.id == pl.id }) {
            out.add(
                QuickDeckPlaylistOption(
                    id = pl.id,
                    title = pl.name,
                    subtitle = "${pl.tracks.size} ${str.songs}",
                    tracks = pl.tracks,
                    playlistRef = pl
                )
            )
        }
    }

    return out
}

private fun launchFavoriteQuickDeckPlaylist(
    mode: QuickDeckMode,
    prefs: WorkoutCommutePrefs,
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val options = buildQuickDeckPlaylistOptions(state)
    val wantedId = if (mode == QuickDeckMode.WORKOUT) prefs.workoutPlaylistId else prefs.commutePlaylistId
    val chosen = options.firstOrNull { it.id == wantedId }
        ?: options.firstOrNull()

    if (chosen == null || chosen.tracks.isEmpty()) {
        vm.notifyStatus(
            str.t(
                "אין עדיין שירים זמינים להפעלה — שמור שירים או צור פלייליסט",
                "No playable tracks yet — save songs or create a playlist"
            )
        )
        return
    }

    val finalQueue = if (prefs.autoShuffleFavoritePlaylist && chosen.tracks.size > 1) {
        chosen.tracks.shuffled()
    } else chosen.tracks

    vm.playTrack(
        track = finalQueue.first(),
        list = finalQueue,
        sourcePlaylist = chosen.playlistRef
    )
    val modeLabel = mode.label(str.isEn)
    vm.notifyStatus("$modeLabel • ${chosen.title}")
}

/**
 * Full-Screen Floating Workout & Commute Quick-Deck Dialog:
 * - Oversized ergonomic buttons for driving, running or gym sets
 * - Live ±15s / ±30s skip buttons with one-tap toggle
 * - Pocket / Hand Accidental-Touch Lock with 1.2s Hold-to-Unlock ring
 * - One-tap Favorite Workout/Commute Playlist launcher + Automix & Crossfade Studio shortcut
 * - Optional Keep-Screen-On while open
 */
/**
 * Configures the Compose Dialog window to be truly edge-to-edge (MATCH_PARENT x MATCH_PARENT,
 * transparent status/nav bars, display cutout support) so the Dialog NEVER shifts downward
 * under the bottom gesture bar or gets clipped off any edge on Android 11-15 devices.
 */
@Composable
private fun ConfigureQuickDeckDialogWindow() {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) {
            runCatching {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                window.setDimAmount(0f)
                window.setBackgroundDrawableResource(android.R.color.transparent)
                @Suppress("DEPRECATION")
                window.statusBarColor = AndroidColor.TRANSPARENT
                @Suppress("DEPRECATION")
                window.navigationBarColor = AndroidColor.TRANSPARENT
                window.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                window.setGravity(Gravity.FILL)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val lp = window.attributes
                    lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    window.attributes = lp
                }
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = false
            }
        }
    }
}

@Composable
fun WorkoutCommuteQuickDeckDialog(
    state: UiState,
    vm: AppViewModel,
    initialMode: QuickDeckMode? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val str = state.strings
    val isEn = str.isEn
    val deckPrefs by WorkoutCommuteStore.prefs.collectAsState()
    val smartUx by SonifySmartPrefsStore.prefs.collectAsState()
    LaunchedEffect(Unit) {
        WorkoutCommuteStore.ensureLoaded(context)
        SonifySmartPrefsStore.ensureLoaded(context)
    }

    var activeMode by remember(initialMode) { mutableStateOf(initialMode ?: deckPrefs.defaultMode) }
    var isPocketLocked by remember { mutableStateOf(false) }
    var showAutomixSheet by remember { mutableStateOf(false) }
    var showPlaylistPickerFor by remember { mutableStateOf<QuickDeckMode?>(null) }
    var volumeFrac by remember { mutableFloatStateOf(vm.audioEngine.getSystemVolumeFraction()) }

    // Keep screen awake while Quick-Deck is open if enabled in settings
    DisposableEffect(deckPrefs.keepScreenOn) {
        if (deckPrefs.keepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val track = state.currentTrack
    val isLiked = track != null && state.likedTracks.any { it.id == track.id }
    val duration = state.durationMs.coerceAtLeast(track?.durationMs ?: 0L).coerceAtLeast(1L)
    val progress = (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val skipSec = if (deckPrefs.skipSeconds == 30) 30 else 15
    val skipMs = skipSec * 1000L

    val lg = LocalLiquidGlass.current
    val onAccent = lgOnAccent()
    val accentColor by animateColorAsState(
        targetValue = if (lg.isActive) {
            if (activeMode == QuickDeckMode.WORKOUT) lg.resolvedAccent else lg.resolvedSecondary
        } else {
            Color(activeMode.accentHex)
        },
        animationSpec = tween(320),
        label = "quick_deck_accent"
    )

    val allOptions = remember(state.likedTracks.size, state.playlists, state.homeMixPlaylists, state.offlineTrackIds.size, state.localAudioTracks.size) {
        buildQuickDeckPlaylistOptions(state)
    }
    val favId = if (activeMode == QuickDeckMode.WORKOUT) deckPrefs.workoutPlaylistId else deckPrefs.commutePlaylistId
    val favTitle = allOptions.firstOrNull { it.id == favId }?.title
        ?: (if (activeMode == QuickDeckMode.WORKOUT) deckPrefs.workoutPlaylistTitle else deckPrefs.commutePlaylistTitle)
            .ifBlank { str.likedSongs }

    val automixActive = state.settings.automixEnabled || state.settings.crossfadeSeconds > 0

    Dialog(
        onDismissRequest = { if (!isPocketLocked) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = !isPocketLocked,
            dismissOnClickOutside = false
        )
    ) {
        ConfigureQuickDeckDialogWindow()

        val rootView = LocalView.current
        val density = LocalDensity.current
        val layoutDir = LocalLayoutDirection.current
        val safeInsets = WindowInsets.safeDrawing

        var boxScreenX by remember { mutableIntStateOf(0) }
        var boxScreenY by remember { mutableIntStateOf(0) }
        var boxWidthPx by remember { mutableIntStateOf(0) }
        var boxHeightPx by remember { mutableIntStateOf(0) }

        val (screenW, screenH) = remember(activity, boxWidthPx, boxHeightPx) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && activity != null) {
                val b = activity.windowManager.currentWindowMetrics.bounds
                b.width() to b.height()
            } else {
                val dm = context.resources.displayMetrics
                dm.widthPixels to dm.heightPixels
            }
        }

        val activitySysInsets = remember(activity, boxWidthPx, boxHeightPx) {
            activity?.window?.decorView?.let { decor ->
                ViewCompat.getRootWindowInsets(decor)?.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
            }
        }

        val rawTopPx = maxOf(safeInsets.getTop(density), activitySysInsets?.top ?: 0)
        val rawBottomPx = maxOf(safeInsets.getBottom(density), activitySysInsets?.bottom ?: 0)
        val rawLeftPx = maxOf(safeInsets.getLeft(density, layoutDir), activitySysInsets?.left ?: 0)
        val rawRightPx = maxOf(safeInsets.getRight(density, layoutDir), activitySysInsets?.right ?: 0)

        // Exact OEM-proof visible-screen clamping: handles edge-to-edge AND MIUI/HyperOS shifted Dialog windows!
        val safeTopDp = with(density) { (rawTopPx - boxScreenY).coerceAtLeast(0).toDp() }
        val safeBottomDp = with(density) {
            val neededBottom = if (screenH > 0 && boxHeightPx > 0) {
                val visibleBottomLimit = screenH - rawBottomPx
                ((boxScreenY + boxHeightPx) - visibleBottomLimit).coerceAtLeast(0)
            } else {
                rawBottomPx
            }
            neededBottom.toDp()
        }
        val safeLeftDp = with(density) { (rawLeftPx - boxScreenX).coerceAtLeast(0).toDp() }
        val safeRightDp = with(density) {
            val neededRight = if (screenW > 0 && boxWidthPx > 0) {
                val visibleRightLimit = screenW - rawRightPx
                ((boxScreenX + boxWidthPx) - visibleRightLimit).coerceAtLeast(0)
            } else {
                rawRightPx
            }
            neededRight.toDp()
        }

        // Solid opaque edge-to-edge background covering status bar, cutouts & gesture bar cleanly
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    val loc = IntArray(2)
                    rootView.getLocationOnScreen(loc)
                    boxScreenX = loc[0]
                    boxScreenY = loc[1]
                    boxWidthPx = coords.size.width
                    boxHeightPx = coords.size.height
                }
                .background(if (lg.isActive) lgCanvasBg() else Color(0xFF07090B))
                .then(
                    if (lg.isActive) Modifier
                    else Modifier.background(
                        Brush.verticalGradient(
                            0f to accentColor.copy(alpha = 0.28f),
                            0.36f to Color(0xFF0E1012),
                            1f to Color.Black
                        )
                    )
                )
        ) {
            if (lg.isActive) {
                LiquidGlassAmbientBackdrop(accentColor = accentColor)
            }
            val fontScale = density.fontScale

            // Measure exact SAFE usable area INSIDE real status bar, camera cutout, and bottom navigation/gesture bar!
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = if (layoutDir == LayoutDirection.Rtl) safeRightDp else safeLeftDp,
                        end = if (layoutDir == LayoutDirection.Rtl) safeLeftDp else safeRightDp,
                        top = safeTopDp,
                        bottom = safeBottomDp
                    )
            ) {
                val availW = maxWidth
                val availH = maxHeight
                val isLandscapeDeck = availW > availH && availW >= 500.dp
                val needsScrollPortrait = !isLandscapeDeck && (availH < 590.dp || fontScale > 1.15f)
                val isCompactH = availH < 670.dp
                val isNarrowW = availW < 365.dp

                // Mathematically bounded proportional sizing so total content height NEVER exceeds availH
                val hPad = (availW * 0.042f).coerceIn(12.dp, 24.dp)
                val topPad = (availH * 0.018f).coerceIn(10.dp, 18.dp)
                val bottomPad = (availH * 0.018f).coerceIn(12.dp, 20.dp)
                val sectionGap = (availH * 0.015f).coerceIn(8.dp, 15.dp)

                val topBtnSize = if (isNarrowW) 34.dp else 38.dp
                val artSize = if (isLandscapeDeck) 52.dp else (availH * 0.072f).coerceIn(44.dp, 62.dp)
                val mainBtnH = if (isLandscapeDeck) {
                    (availH * 0.22f).coerceIn(58.dp, 86.dp)
                } else {
                    (availH * 0.112f).coerceIn(56.dp, 96.dp)
                }
                val playBtnH = if (isLandscapeDeck) {
                    (availH * 0.25f).coerceIn(66.dp, 96.dp)
                } else {
                    (availH * 0.128f).coerceIn(62.dp, 108.dp)
                }
                val skipBtnH = if (isLandscapeDeck) {
                    (availH * 0.16f).coerceIn(46.dp, 64.dp)
                } else {
                    (availH * 0.078f).coerceIn(46.dp, 70.dp)
                }
                val bottomBtnH = if (isLandscapeDeck) 46.dp else (availH * 0.068f).coerceIn(46.dp, 56.dp)

                val topBarContent: @Composable () -> Unit = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 42.dp)
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Mode Toggle Pill (Workout / Drive) — sleek, balanced spacing
                        Row(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 50.dp, tintColor = Color(0xFF0D172B), tintStrength = 0.45f)
                                    else Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF171C1F))
                                )
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            QuickDeckMode.entries.forEach { m ->
                                val sel = activeMode == m
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (sel) accentColor else Color.Transparent)
                                        .clickable {
                                            activeMode = m
                                            WorkoutCommuteStore.update(context) { it.copy(defaultMode = m) }
                                        }
                                        .padding(horizontal = if (isNarrowW) 9.dp else 11.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        m.icon,
                                        null,
                                        tint = if (sel) onAccent else SpotifyWhite,
                                        modifier = Modifier.size(if (isNarrowW) 13.5.dp else 15.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (m == QuickDeckMode.WORKOUT) str.t("אימון", "Workout") else str.t("נהיגה", "Drive"),
                                        color = if (sel) onAccent else SpotifyWhite,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = if (isNarrowW) 11.sp else 12.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.width(if (isNarrowW) 8.dp else 12.dp))

                        // Crisp non-inflating action circles (avoids Material3 48dp IconButton crowding!)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(if (isNarrowW) 8.dp else 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .height(topBtnSize)
                                    .then(
                                        if (lg.isActive) Modifier.liquidGlassPill(selected = false)
                                        else Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF1C2124))
                                    )
                                    .clickable {
                                        val nextSkip = if (skipSec == 15) 30 else 15
                                        WorkoutCommuteStore.update(context) { it.copy(skipSeconds = nextSkip) }
                                        vm.notifyStatus(str.t("דילוג מהיר הוגדר ל-±${nextSkip} שניות", "Quick skip set to ±${nextSkip}s"))
                                    }
                                    .padding(horizontal = if (isNarrowW) 10.dp else 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("±${skipSec}s", color = accentColor, fontWeight = FontWeight.Black, fontSize = if (isNarrowW) 11.sp else 12.sp, maxLines = 1)
                            }

                            Box(
                                modifier = Modifier
                                    .size(topBtnSize)
                                    .clip(CircleShape)
                                    .background(accentColor.copy(alpha = 0.22f))
                                    .clickable { isPocketLocked = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Lock, str.t("נעילת כיס", "Pocket Lock"), tint = accentColor, modifier = Modifier.size(18.dp))
                            }

                            Box(
                                modifier = Modifier
                                    .size(topBtnSize)
                                    .then(
                                        if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 50.dp, tintColor = Color(0xFF101C32), tintStrength = 0.44f)
                                        else Modifier.clip(CircleShape).background(Color(0xFF1E2226))
                                    )
                                    .clickable { onDismiss() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Close, str.back, tint = SpotifyWhite, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }

                val nowPlayingCardContent: @Composable () -> Unit = {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface),
                        shape = RoundedCornerShape(if (lg.isActive) 22.dp else 18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 22.dp) else Modifier)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = if (isCompactH) 10.dp else 12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (track != null) {
                                    ArtworkImage(
                                        url = track.artworkUrl,
                                        contentDescription = track.title,
                                        modifier = Modifier.size(artSize),
                                        trackId = track.id,
                                        targetSizePx = 180
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier.size(artSize).clip(RoundedCornerShape(10.dp)).background(SpotifyCard),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(activeMode.icon, null, tint = accentColor, modifier = Modifier.size(26.dp))
                                    }
                                }
                                Spacer(Modifier.width(11.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track?.title ?: str.t("אין שיר מתנגן כרגע", "No track playing"),
                                        color = SpotifyWhite,
                                        fontWeight = FontWeight.Black,
                                        fontSize = if (isCompactH) 15.5.sp else 18.sp,
                                        maxLines = 1,
                                        modifier = Modifier.basicMarquee()
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = track?.artist ?: str.t("הפעל פלייליסט מועדף למטה", "Tap your favorite playlist below"),
                                        color = SpotifySubtle,
                                        fontSize = if (isCompactH) 12.sp else 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (track != null) {
                                    IconButton(
                                        onClick = { vm.toggleLike(track) },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            imageVector = SonifySmartPrefsStore.likeIconVector(isLiked, smartUx.likeIconStyle),
                                            contentDescription = "Like",
                                            tint = if (isLiked) accentColor else SpotifyWhite,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(if (isCompactH) 6.dp else 8.dp))
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                SpotifySeekBar(
                                    progress = progress,
                                    onScrubChange = {},
                                    onScrubFinished = { frac ->
                                        if (track != null) vm.seekTo((frac * duration).toLong())
                                    }
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(fmtQuickDeckTime(state.positionMs), color = SpotifySubtle, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Text(fmtQuickDeckTime(duration), color = SpotifySubtle, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                val transportControlsContent: @Composable () -> Unit = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(if (isCompactH) 8.dp else 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(mainBtnH)
                                        .then(
                                            if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 24.dp)
                                            else Modifier.clip(RoundedCornerShape(22.dp)).background(SpotifyCard)
                                        )
                                        .lgPress(cornerRadius = 24.dp, pressedScale = 0.92f) { vm.skipPrevious() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.SkipPrevious, "Previous", tint = SpotifyWhite, modifier = Modifier.size(if (isCompactH) 34.dp else 42.dp))
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1.25f)
                                        .height(playBtnH)
                                        .clip(RoundedCornerShape(26.dp))
                                        .then(
                                            if (lg.isActive) Modifier.background(lgPlayOrbBrush()).liquidGlassTopBevel(26.dp)
                                            else Modifier.background(accentColor)
                                        )
                                        .lgPress(cornerRadius = 26.dp, pressedScale = 0.92f) {
                                            if (track != null) vm.togglePlayPause()
                                            else launchFavoriteQuickDeckPlaylist(activeMode, deckPrefs, state, vm)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (state.isBusyLoading) {
                                        CircularProgressIndicator(color = onAccent, strokeWidth = 3.5.dp, modifier = Modifier.size(32.dp))
                                    } else {
                                        Icon(
                                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = "Play/Pause",
                                            tint = onAccent,
                                            modifier = Modifier.size(if (isCompactH) 42.dp else 52.dp)
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(mainBtnH)
                                        .then(
                                            if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 24.dp)
                                            else Modifier.clip(RoundedCornerShape(22.dp)).background(SpotifyCard)
                                        )
                                        .lgPress(cornerRadius = 24.dp, pressedScale = 0.92f) { vm.skipNext() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.SkipNext, "Next", tint = SpotifyWhite, modifier = Modifier.size(if (isCompactH) 34.dp else 42.dp))
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1.2f)
                                        .height(skipBtnH)
                                        .then(
                                            if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp)
                                            else Modifier.clip(RoundedCornerShape(18.dp)).background(SpotifyDarkSurface)
                                        )
                                        .lgPress(cornerRadius = 18.dp, pressedScale = 0.93f) { vm.skipByDelta(-skipMs) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.FastRewind, null, tint = SpotifyWhite, modifier = Modifier.size(if (isCompactH) 20.dp else 24.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("-${skipSec}s", color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = if (isCompactH) 15.sp else 17.sp, maxLines = 1)
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(0.85f)
                                        .height(skipBtnH)
                                        .then(
                                            if (lg.isActive) Modifier.liquidGlassCard(
                                                cornerRadius = 18.dp,
                                                tintColor = if (state.shuffleEnabled) accentColor else Color.White,
                                                tintStrength = if (state.shuffleEnabled) 0.30f else 0.08f,
                                                activeGlow = state.shuffleEnabled
                                            ) else Modifier.clip(RoundedCornerShape(18.dp)).background(if (state.shuffleEnabled) accentColor.copy(alpha = 0.22f) else SpotifyDarkSurface)
                                        )
                                        .lgPress(cornerRadius = 18.dp, pressedScale = 0.93f) { vm.cycleShuffleMode() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (state.smartShuffleEnabled) Icons.Rounded.AutoAwesome else Icons.Rounded.Shuffle,
                                        contentDescription = str.shuffle,
                                        tint = if (state.shuffleEnabled) accentColor else SpotifyWhite,
                                        modifier = Modifier.size(if (isCompactH) 24.dp else 28.dp)
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1.2f)
                                        .height(skipBtnH)
                                        .then(
                                            if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp)
                                            else Modifier.clip(RoundedCornerShape(18.dp)).background(SpotifyDarkSurface)
                                        )
                                        .lgPress(cornerRadius = 18.dp, pressedScale = 0.93f) { vm.skipByDelta(skipMs) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("+${skipSec}s", color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = if (isCompactH) 15.sp else 17.sp, maxLines = 1)
                                        Spacer(Modifier.width(4.dp))
                                        Icon(Icons.Rounded.FastForward, null, tint = SpotifyWhite, modifier = Modifier.size(if (isCompactH) 20.dp else 24.dp))
                                    }
                                }
                            }
                        }

                        if (deckPrefs.showVolumeControls) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp)
                                        else Modifier.clip(RoundedCornerShape(16.dp)).background(SpotifyDarkSurface)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = {
                                        val nv = (volumeFrac - 0.1f).coerceIn(0f, 1f)
                                        volumeFrac = nv
                                        vm.setVolumeFromDevicesSheet(nv)
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Rounded.VolumeDown, "Vol-", tint = SpotifyWhite, modifier = Modifier.size(22.dp))
                                }
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Slider(
                                        value = volumeFrac,
                                        onValueChange = {
                                            volumeFrac = it
                                            vm.setVolumeFromDevicesSheet(it)
                                        },
                                        modifier = Modifier.weight(1f),
                                        colors = SliderDefaults.colors(
                                            thumbColor = accentColor,
                                            activeTrackColor = accentColor,
                                            inactiveTrackColor = SpotifyCard
                                        )
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val nv = (volumeFrac + 0.1f).coerceIn(0f, 1f)
                                        volumeFrac = nv
                                        vm.setVolumeFromDevicesSheet(nv)
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Rounded.VolumeUp, "Vol+", tint = SpotifyWhite, modifier = Modifier.size(22.dp))
                                }
                            }
                        }
                    }
                }

                val bottomShortcutsContent: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(if (isCompactH) 7.dp else 9.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp)
                                    else Modifier.clip(RoundedCornerShape(16.dp)).background(SpotifyCard)
                                )
                                .lgPress(cornerRadius = 18.dp, pressedScale = 0.97f) {
                                    launchFavoriteQuickDeckPlaylist(activeMode, deckPrefs, state, vm)
                                }
                                .padding(horizontal = 12.dp, vertical = if (isCompactH) 8.dp else 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier.size(38.dp).clip(CircleShape).background(accentColor.copy(alpha = 0.22f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.PlaylistPlay, null, tint = accentColor, modifier = Modifier.size(22.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (activeMode == QuickDeckMode.WORKOUT) {
                                        str.t("פלייליסט אימון מועדף", "Favorite Workout Playlist")
                                    } else {
                                        str.t("פלייליסט נהיגה/נסיעה מועדף", "Favorite Commute Playlist")
                                    },
                                    color = accentColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = favTitle,
                                    color = SpotifyWhite,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { vm.applyEnergyFlowToQueue() },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Rounded.Bolt, str.t("סדר תור לפי עקומת אנרגיה", "Energy Flow Queue"), tint = accentColor, modifier = Modifier.size(19.dp))
                            }
                            IconButton(
                                onClick = { showPlaylistPickerFor = activeMode },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, str.t("החלף פלייליסט", "Change Playlist"), tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showAutomixSheet = true },
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.2.dp, if (automixActive) accentColor else SpotifyCard),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (automixActive) accentColor.copy(alpha = 0.14f) else SpotifyDarkSurface
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f).height(bottomBtnH)
                            ) {
                                Icon(Icons.Rounded.Tune, null, tint = if (automixActive) accentColor else SpotifyWhite, modifier = Modifier.size(19.dp))
                                Spacer(Modifier.width(7.dp))
                                Column(modifier = Modifier.weight(1f, fill = false)) {
                                    Text("Automix", color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = if (state.settings.crossfadeSeconds > 0) "Crossfade ${state.settings.crossfadeSeconds}s"
                                        else if (state.settings.automixEnabled) str.t("פעיל", "ON")
                                        else str.t("מעברים", "Transitions"),
                                        color = if (automixActive) accentColor else SpotifySubtle,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Button(
                                onClick = { isPocketLocked = true },
                                colors = ButtonDefaults.buttonColors(containerColor = SpotifyCard, contentColor = SpotifyWhite),
                                shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.weight(1f).height(bottomBtnH)
                            ) {
                                Icon(Icons.Rounded.Lock, null, tint = accentColor, modifier = Modifier.size(19.dp))
                                Spacer(Modifier.width(7.dp))
                                Column(modifier = Modifier.weight(1f, fill = false)) {
                                    Text(str.t("נעילת כיס", "Pocket Lock"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(str.t("מונע לחיצות", "Blocks taps"), color = SpotifySubtle, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                if (isLandscapeDeck) {
                    // Landscape / Car Dashboard / Tablet 2-Column Adaptive Layout
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = hPad, end = hPad, top = topPad, bottom = bottomPad),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        topBarContent()
                        Row(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                nowPlayingCardContent()
                                bottomShortcutsContent()
                            }
                            Box(
                                modifier = Modifier.weight(1.05f),
                                contentAlignment = Alignment.Center
                            ) {
                                transportControlsContent()
                            }
                        }
                    }
                } else if (needsScrollPortrait) {
                    // Compact / Split-Screen / Large-Font Safe Scroll Mode (zero clipping ever!)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(start = hPad, end = hPad, top = topPad, bottom = bottomPad),
                        verticalArrangement = Arrangement.spacedBy(sectionGap)
                    ) {
                        topBarContent()
                        nowPlayingCardContent()
                        transportControlsContent()
                        bottomShortcutsContent()
                    }
                } else {
                    // Full-Height Balanced Portrait Layout: fits 100% cleanly inside safe bounds above gesture bar!
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = hPad, end = hPad, top = topPad, bottom = bottomPad),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(sectionGap)) {
                            topBarContent()
                            nowPlayingCardContent()
                        }
                        Box(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            transportControlsContent()
                        }
                        bottomShortcutsContent()
                    }
                }
            }

            // Pocket / Hand Accidental-Touch Lock Shield (2 quick taps within 1 second — ignores continuous pocket press!)
            AnimatedVisibility(
                visible = isPocketLocked,
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(180))
            ) {
                PocketLockShieldOverlay(
                    track = track,
                    isPlaying = state.isPlaying,
                    accentColor = accentColor,
                    autoDim = deckPrefs.pocketLockAutoDim,
                    safeTopDp = safeTopDp,
                    safeBottomDp = safeBottomDp,
                    str = str,
                    onUnlocked = { isPocketLocked = false }
                )
            }
        }
    }

    if (showAutomixSheet) {
        AutomixTransitionStudioSheet(
            state = state,
            vm = vm,
            onDismiss = { showAutomixSheet = false }
        )
    }

    showPlaylistPickerFor?.let { targetMode ->
        QuickDeckFavoritePlaylistPickerSheet(
            mode = targetMode,
            options = allOptions,
            selectedId = if (targetMode == QuickDeckMode.WORKOUT) deckPrefs.workoutPlaylistId else deckPrefs.commutePlaylistId,
            str = str,
            onPicked = { picked ->
                WorkoutCommuteStore.update(context) { cur ->
                    if (targetMode == QuickDeckMode.WORKOUT) {
                        cur.copy(workoutPlaylistId = picked.id, workoutPlaylistTitle = picked.title)
                    } else {
                        cur.copy(commutePlaylistId = picked.id, commutePlaylistTitle = picked.title)
                    }
                }
                vm.notifyStatus(str.t("נשמר כפלייליסט מועדף: ${picked.title}", "Saved favorite: ${picked.title}"))
                showPlaylistPickerFor = null
            },
            onDismiss = { showPlaylistPickerFor = null }
        )
    }
}

@Composable
private fun PocketLockShieldOverlay(
    track: Track?,
    isPlaying: Boolean,
    accentColor: Color,
    autoDim: Boolean,
    safeTopDp: androidx.compose.ui.unit.Dp,
    safeBottomDp: androidx.compose.ui.unit.Dp,
    str: AppStrings,
    onUnlocked: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val latestOnUnlocked by rememberUpdatedState(onUnlocked)

    var tapCount by remember { mutableIntStateOf(0) }
    var firstTapTimeMs by remember { mutableLongStateOf(0L) }
    var windowProgress by remember { mutableFloatStateOf(0f) }
    var rejectedLongPress by remember { mutableStateOf(false) }

    // 1-second countdown window after the 1st quick tap; auto-resets if 2nd tap doesn't arrive within 1000ms
    LaunchedEffect(tapCount, firstTapTimeMs) {
        if (tapCount == 1 && firstTapTimeMs > 0L) {
            val windowMs = 1000L
            while (isActive && tapCount == 1) {
                val elapsed = System.currentTimeMillis() - firstTapTimeMs
                if (elapsed >= windowMs) {
                    tapCount = 0
                    firstTapTimeMs = 0L
                    windowProgress = 0f
                    break
                }
                windowProgress = (1f - (elapsed.toFloat() / windowMs.toFloat())).coerceIn(0f, 1f)
                delay(16L)
            }
        } else {
            windowProgress = 0f
        }
    }

    LaunchedEffect(rejectedLongPress) {
        if (rejectedLongPress) {
            delay(2200L)
            rejectedLongPress = false
        }
    }

    val smoothSweep by animateFloatAsState(
        targetValue = windowProgress * 360f,
        animationSpec = tween(durationMillis = 32, easing = LinearEasing),
        label = "pocket_double_tap_sweep"
    )

    // Outer shield absorbs ALL touches outside the unlock circle (requireUnconsumed = true ensures
    // taps consumed by the inner circle NEVER bubble here and NEVER reset tapCount!)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (autoDim) 0.96f else 0.88f))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    down.consume()
                    val up = waitForUpOrCancellation()
                    if (up != null) {
                        up.consume()
                        tapCount = 0
                        firstTapTimeMs = 0L
                        windowProgress = 0f
                    }
                }
            }
            .padding(top = safeTopDp, bottom = safeBottomDp)
            .padding(horizontal = 28.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Rounded.Lock, null, tint = accentColor, modifier = Modifier.size(38.dp))
            Spacer(Modifier.height(10.dp))
            Text(
                text = str.t("מצב נעילת כיס / יד פעיל", "Pocket & Hand Touch Lock Active"),
                color = SpotifyWhite,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                textAlign = TextAlign.Center
            )
            if (track != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${if (isPlaying) "▶ " else "⏸ "}${track.title} • ${track.artist}",
                    color = SpotifySubtle,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(Modifier.height(22.dp))

            // Two tap-step indicator dots (0/2 -> 1/2 -> Unlock)
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(if (tapCount >= 1) accentColor else Color.White.copy(alpha = 0.22f))
                )
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f))
                )
            }

            Spacer(Modifier.height(16.dp))

            // Pocket-Safe Double-Tap Circular Pad:
            // Consumes down & up events so the outer shield NEVER cancels tap 1!
            // Requires 2 quick discrete taps (<= 420ms each, minimal drag) within 1 second (1000ms).
            // Continuous pressure in a pocket (> 420ms) is automatically ignored & resets the counter!
            val lgLock = LocalLiquidGlass.current
            Box(
                modifier = Modifier
                    .size(156.dp)
                    .then(
                        if (lgLock.isActive) Modifier.liquidGlassSurface(
                            cornerRadius = 90.dp,
                            tintColor = if (tapCount == 1) accentColor else Color(0xFF101C34),
                            tintStrength = if (tapCount == 1) 0.38f else 0.30f,
                            activeGlow = tapCount == 1
                        ) else Modifier.clip(CircleShape).background(if (tapCount == 1) accentColor.copy(alpha = 0.24f) else SpotifyDarkSurface)
                    )
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            val downTime = System.currentTimeMillis()
                            val downPos = down.position
                            val up = waitForUpOrCancellation()
                            if (up != null) {
                                up.consume()
                                val now = System.currentTimeMillis()
                                val pressDur = now - downTime
                                val movedPx = (up.position - downPos).getDistance()
                                if (pressDur in 1L..420L && movedPx < 72f) {
                                    rejectedLongPress = false
                                    if (tapCount == 1 && (now - firstTapTimeMs) in 10L..1000L) {
                                        tapCount = 0
                                        firstTapTimeMs = 0L
                                        windowProgress = 0f
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        latestOnUnlocked()
                                    } else {
                                        tapCount = 1
                                        firstTapTimeMs = now
                                        windowProgress = 1f
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                } else if (pressDur > 420L) {
                                    // Continuous pocket press detected -> reject & reset!
                                    tapCount = 0
                                    firstTapTimeMs = 0L
                                    windowProgress = 0f
                                    rejectedLongPress = true
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                    val stroke = 5.dp.toPx()
                    val inset = stroke / 2f
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    drawArc(
                        color = Color.White.copy(alpha = 0.16f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = stroke)
                    )
                    if (smoothSweep > 1f) {
                        drawArc(
                            color = accentColor,
                            startAngle = -90f,
                            sweepAngle = smoothSweep,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Icon(
                        imageVector = if (tapCount == 1) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                        contentDescription = "Unlock",
                        tint = if (tapCount == 1) accentColor else SpotifyWhite,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (tapCount == 1) str.t("עוד לחיצה!", "Tap again!") else str.t("הקש פעמיים", "Double-Tap"),
                        color = if (tapCount == 1) accentColor else SpotifyWhite,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.5.sp,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = if (tapCount == 1) "1 / 2" else str.t("לשחרור", "to Unlock"),
                        color = SpotifySubtle,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = when {
                    rejectedLongPress -> str.t(
                        "לחיצה ממושכת נחסמה (הגנת כיס) — הקש פעמיים קצר ומהיר",
                        "Continuous press ignored (pocket guard) — tap twice quickly"
                    )
                    tapCount == 1 -> str.t(
                        "לחץ לחיצה שנייה תוך שנייה כדי לבטל נעילה",
                        "Tap a second time within 1 second to unlock"
                    )
                    else -> str.t(
                        "2 לחיצות מהירות תוך שנייה לשחרור • לחיצה רצופה בכיס נחסמת",
                        "2 quick taps within 1 second to unlock • Continuous press ignored"
                    )
                },
                color = if (rejectedLongPress) accentColor else SpotifySubtle,
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun QuickDeckFavoritePlaylistPickerSheet(
    mode: QuickDeckMode,
    options: List<QuickDeckPlaylistOption>,
    selectedId: String,
    str: AppStrings,
    onPicked: (QuickDeckPlaylistOption) -> Unit,
    onDismiss: () -> Unit
) {
    val isEn = str.isEn
    val lg = LocalLiquidGlass.current
    val accent = lgAccent()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 26.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(mode.icon, null, tint = Color(mode.accentHex), modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (mode == QuickDeckMode.WORKOUT) {
                        str.t("בחר פלייליסט אימון מועדף", "Choose Favorite Workout Playlist")
                    } else {
                        str.t("בחר פלייליסט נהיגה/נסיעה מועדף", "Choose Favorite Commute Playlist")
                    },
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.5.sp
                )
            }
            Spacer(Modifier.height(12.dp))
            if (options.isEmpty()) {
                Text(
                    str.t("אין עדיין פלייליסטים עם שירים — הוסף שירים או צור פלייליסט.", "No playlists with tracks yet."),
                    color = SpotifySubtle,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 14.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(options, key = { "qdp_${it.id}" }) { opt ->
                        val sel = opt.id == selectedId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassCard(
                                        cornerRadius = 14.dp,
                                        tintColor = if (sel) accent else Color.White,
                                        tintStrength = if (sel) 0.32f else 0.06f,
                                        activeGlow = sel
                                    ) else Modifier.clip(RoundedCornerShape(12.dp)).background(if (sel) omniBeatGlassSafeColor(Color(0xFF1A3A2E)) else SpotifyCard)
                                )
                                .clickable { onPicked(opt) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.PlaylistPlay,
                                null,
                                tint = if (sel) SpotifyGreen else SpotifySubtle,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(opt.title, color = if (sel) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(opt.subtitle, color = SpotifySubtle, fontSize = 11.5.sp)
                            }
                            if (sel) {
                                Icon(Icons.Rounded.Check, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dedicated Settings Card for Workout & Commute Quick-Deck:
 * - Two instant launch buttons (Workout Mode / Drive & Commute Mode)
 * - Skip interval selector (±15s / ±30s)
 * - Separate Favorite Workout Playlist & Favorite Commute Playlist pickers
 * - Dedicated toggles for Keep Screen On, Pocket Lock Auto-Dim, Volume Bar & Auto-Shuffle
 */
@Composable
fun WorkoutCommuteSettingsCard(
    state: UiState,
    vm: AppViewModel,
    onOpenQuickDeck: (QuickDeckMode) -> Unit,
    onOpenAutomix: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val deckPrefs by WorkoutCommuteStore.prefs.collectAsState()
    LaunchedEffect(Unit) { WorkoutCommuteStore.ensureLoaded(context) }

    var expanded by remember { mutableStateOf(false) }
    var pickingPlaylistMode by remember { mutableStateOf<QuickDeckMode?>(null) }

    val options = remember(state.likedTracks.size, state.playlists, state.homeMixPlaylists, state.offlineTrackIds.size, state.localAudioTracks.size) {
        buildQuickDeckPlaylistOptions(state)
    }
    val workoutPlTitle = options.firstOrNull { it.id == deckPrefs.workoutPlaylistId }?.title
        ?: deckPrefs.workoutPlaylistTitle.ifBlank { str.likedSongs }
    val commutePlTitle = options.firstOrNull { it.id == deckPrefs.commutePlaylistId }?.title
        ?: deckPrefs.commutePlaylistTitle.ifBlank { str.likedSongs }

    val lg = LocalLiquidGlass.current
    val accent = lgAccent()
    val secondary = lgSecondary()
    val onAccent = lgOnAccent()
    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier)
            .animateContentSize(),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier.size(40.dp).clip(CircleShape).omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.20f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.DirectionsCar, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            str.t("מצב נהיגה ואימון מהיר (Quick-Deck)", "Workout & Commute Quick-Deck"),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.5.sp
                        )
                        Text(
                            str.t(
                                "כפתורים מוגדלים • דילוג ±${deckPrefs.skipSeconds}s • נעילת כיס • Automix",
                                "Giant controls • ±${deckPrefs.skipSeconds}s skip • Pocket lock • Automix"
                            ),
                            color = SpotifyGreen,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = "Expand",
                    tint = SpotifyWhite
                )
            }

            Spacer(Modifier.height(12.dp))

            // Dedicated Instant Launch Buttons right in Settings!
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onOpenQuickDeck(QuickDeckMode.WORKOUT) },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).height(42.dp)
                ) {
                    Icon(Icons.Rounded.FitnessCenter, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("פתח מצב אימון", "Workout Deck"), fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, maxLines = 1)
                }
                Button(
                    onClick = { onOpenQuickDeck(QuickDeckMode.COMMUTE) },
                    colors = ButtonDefaults.buttonColors(containerColor = if (lg.isActive) secondary else Color(0xFF1E88E5), contentColor = Color.White),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).height(42.dp)
                ) {
                    Icon(Icons.Rounded.DirectionsCar, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("פתח מצב נהיגה", "Drive Deck"), fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp, maxLines = 1)
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.fillMaxWidth().padding(top = 14.dp)) {
                    Text(str.t("קפיצת דילוג מהיר בכפתורים:", "Quick-Skip Step Interval:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15, 30).forEach { sec ->
                            FilterChip(
                                selected = deckPrefs.skipSeconds == sec,
                                onClick = {
                                    WorkoutCommuteStore.update(context) { it.copy(skipSeconds = sec) }
                                    vm.notifyStatus(str.t("דילוג Quick-Deck הוגדר ל-±${sec} שניות", "Quick-Deck skip set to ±${sec}s"))
                                },
                                label = { Text("±${sec} ${str.t("שניות", "sec")}", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(str.t("פלייליסטים מועדפים להפעלה בלחיצה:", "Favorite One-Tap Playlists:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 14.dp) else Modifier.clip(RoundedCornerShape(10.dp)).background(SpotifyCard))
                            .clickable { pickingPlaylistMode = QuickDeckMode.WORKOUT }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.FitnessCenter, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(str.t("פלייליסט אימון מועדף", "Workout Favorite"), color = SpotifySubtle, fontSize = 11.sp)
                                Text(workoutPlTitle, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Text(str.t("בחר", "Pick"), color = SpotifyGreen, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }

                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 14.dp) else Modifier.clip(RoundedCornerShape(10.dp)).background(SpotifyCard))
                            .clickable { pickingPlaylistMode = QuickDeckMode.COMMUTE }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.DirectionsCar, null, tint = Color(0xFF64B5F6), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(str.t("פלייליסט נהיגה/נסיעה מועדף", "Commute Favorite"), color = SpotifySubtle, fontSize = 11.sp)
                                Text(commutePlTitle, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Text(str.t("בחר", "Pick"), color = SpotifyGreen, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }

                    Spacer(Modifier.height(10.dp))
                    QuickDeckToggleRow(
                        title = str.t("השאר מסך דלוק בזמן Quick-Deck", "Keep Screen On in Quick-Deck"),
                        subtitle = str.t("שימושי בתושבת רכב או על מכשיר אימון", "Great for car mounts and gym benches"),
                        checked = deckPrefs.keepScreenOn
                    ) { v -> WorkoutCommuteStore.update(context) { it.copy(keepScreenOn = v) } }

                    QuickDeckToggleRow(
                        title = str.t("עמעום מסך אוטומטי בנעילת כיס", "Auto-Dim Screen on Pocket Lock"),
                        subtitle = str.t("חוסך סוללה ומונע סנוור בנהיגת לילה או בכיס", "Saves battery & prevents glare while locked"),
                        checked = deckPrefs.pocketLockAutoDim
                    ) { v -> WorkoutCommuteStore.update(context) { it.copy(pocketLockAutoDim = v) } }

                    QuickDeckToggleRow(
                        title = str.t("הצג סרגל עוצמה מוגדל ב-Quick-Deck", "Show Oversized Volume Bar"),
                        subtitle = str.t("כפתורי ווליום גדולים לשליטה מהירה ביד אחת", "Big +/- volume buttons for easy one-hand use"),
                        checked = deckPrefs.showVolumeControls
                    ) { v -> WorkoutCommuteStore.update(context) { it.copy(showVolumeControls = v) } }

                    QuickDeckToggleRow(
                        title = str.t("ערבב אוטומטית פלייליסט מועדף", "Auto-Shuffle Favorite Playlist"),
                        subtitle = str.t("מתחיל כל אימון או נסיעה בסדר רענן", "Starts every workout or commute with a fresh order"),
                        checked = deckPrefs.autoShuffleFavoritePlaylist
                    ) { v -> WorkoutCommuteStore.update(context) { it.copy(autoShuffleFavoritePlaylist = v) } }

                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onOpenAutomix,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.65f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Tune, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.t("הגדר Automix ו-Crossfade מהיר", "Configure Quick Automix & Crossfade"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                }
            }
        }
    }

    pickingPlaylistMode?.let { targetMode ->
        QuickDeckFavoritePlaylistPickerSheet(
            mode = targetMode,
            options = options,
            selectedId = if (targetMode == QuickDeckMode.WORKOUT) deckPrefs.workoutPlaylistId else deckPrefs.commutePlaylistId,
            str = str,
            onPicked = { picked ->
                WorkoutCommuteStore.update(context) { cur ->
                    if (targetMode == QuickDeckMode.WORKOUT) {
                        cur.copy(workoutPlaylistId = picked.id, workoutPlaylistTitle = picked.title)
                    } else {
                        cur.copy(commutePlaylistId = picked.id, commutePlaylistTitle = picked.title)
                    }
                }
                vm.notifyStatus(str.t("נשמר כפלייליסט מועדף: ${picked.title}", "Saved favorite: ${picked.title}"))
                pickingPlaylistMode = null
            },
            onDismiss = { pickingPlaylistMode = null }
        )
    }
}

@Composable
private fun QuickDeckToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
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

private fun fmtQuickDeckTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(totalSec / 60L, totalSec % 60L)
}
