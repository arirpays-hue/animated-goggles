@file:kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@file:androidx.annotation.OptIn(UnstableApi::class)

package com.sonify.app

import android.Manifest
import android.app.Activity
import android.app.PictureInPictureParams
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.media.MediaMetadataRetriever
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.LruCache
import android.util.Rational
import android.util.Size as AndroidSize
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DeviceVideoItem(
    val id: Long,
    val title: String,
    val folderName: String,
    val contentUri: Uri,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val dateAddedSec: Long
) {
    val isMovieLike: Boolean
        get() = durationMs >= 8L * 60_000L ||
            folderName.contains("movie", ignoreCase = true) ||
            folderName.contains("film", ignoreCase = true) ||
            folderName.contains("סרט", ignoreCase = true) ||
            folderName.contains("cinema", ignoreCase = true)

    val qualityBadge: String
        get() {
            val shortSide = minOf(width, height)
            val longSide = maxOf(width, height)
            return when {
                shortSide >= 2160 || longSide >= 3800 -> "4K"
                shortSide >= 1080 || longSide >= 1900 -> "FHD"
                shortSide >= 720 || longSide >= 1200 -> "HD"
                else -> ""
            }
        }

    val sizeMbLabel: String
        get() {
            val mb = sizeBytes / (1024f * 1024f)
            return if (mb >= 1024f) String.format("%.2f GB", mb / 1024f)
            else String.format("%.1f MB", mb)
        }
}

enum class DeviceVideoSort(val labelHe: String, val labelEn: String) {
    NEWEST("חדשים ביותר", "Newest"),
    LONGEST("ארוכים / סרטים", "Movies / Longest"),
    TITLE("שם א–ת", "Title A–Z"),
    LARGEST("גודל קובץ", "Largest");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

enum class VideoStartOrientation(val labelHe: String, val labelEn: String) {
    AUTO_BY_VIDEO("אוטומטי לפי הסרטון", "Auto by Video"),
    LANDSCAPE("תמיד לרוחב", "Always Landscape"),
    PORTRAIT("תמיד לאורך", "Always Portrait"),
    DEVICE_SENSOR("לפי סיבוב המכשיר", "Device Sensor");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

enum class VideoPicturePreset(
    val labelHe: String,
    val labelEn: String,
    val tintColor: Color
) {
    NORMAL("רגיל", "Normal", Color.Transparent),
    NIGHT_WARM("לילה חם", "Night Warm", Color(0x2EFF9E2C)),
    CINEMA_SOFT("קולנוע רך", "Soft Cinema", Color(0x1E1B2A4A)),
    DARK_THEATER("אולם חשוך", "Dark Theater", Color(0x36000000));

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

data class VideoMomentBookmark(
    val id: Long,
    val positionMs: Long,
    val label: String
)

data class DeviceVideoPlayerPrefs(
    val autoPlayNextVideo: Boolean = true,
    val resumeFromLastPosition: Boolean = true,
    val defaultPlaybackSpeed: Float = 1.0f,
    val skipIntervalSec: Int = 10,
    val longSkipIntervalSec: Int = 30,
    val startOrientation: VideoStartOrientation = VideoStartOrientation.AUTO_BY_VIDEO,
    val defaultResizeModeIdx: Int = 0,
    val autoHideControlsSec: Int = 4,
    val enableSwipeBrightnessVolume: Boolean = true,
    val enableSwipeHorizontalSeek: Boolean = true,
    val enableDoubleTapSkip: Boolean = true,
    val enableHoldSpeedBoost: Boolean = true,
    val holdSpeedMultiplier: Float = 2.0f,
    val enablePinchToZoom: Boolean = true,
    val showClockAndBatteryInHud: Boolean = true,
    val showRemainingTime: Boolean = false,
    val rememberLastBrightness: Boolean = true,
    val savedBrightness: Float = -1f,
    val defaultAudioBoostDb: Int = 0,
    val clearDialogueBoost: Boolean = false,
    val defaultPicturePreset: VideoPicturePreset = VideoPicturePreset.NORMAL,
    val defaultExtraDimAlpha: Float = 0f,
    val keepScreenAwakeWhilePaused: Boolean = false,
    val minDurationFilterSec: Int = 1,
    val showContinueWatchingShelf: Boolean = true,
    val showMoviesShelf: Boolean = true,
    val showFavoritesShelf: Boolean = true,
    val hiddenFolders: Set<String> = emptySet()
)

/**
 * Dedicated Persistent Settings Store exclusively for the Device Video Player & Cinema Menu.
 */
object DeviceVideoPlayerPrefsStore {
    private const val PREF_NAME = "sonify_device_video_settings_v1"

    private val _prefs = MutableStateFlow(DeviceVideoPlayerPrefs())
    val prefs: StateFlow<DeviceVideoPlayerPrefs> = _prefs.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): DeviceVideoPlayerPrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val orient = runCatching {
                VideoStartOrientation.valueOf(sp.getString("start_orientation", VideoStartOrientation.AUTO_BY_VIDEO.name) ?: VideoStartOrientation.AUTO_BY_VIDEO.name)
            }.getOrDefault(VideoStartOrientation.AUTO_BY_VIDEO)
            val pic = runCatching {
                VideoPicturePreset.valueOf(sp.getString("picture_preset", VideoPicturePreset.NORMAL.name) ?: VideoPicturePreset.NORMAL.name)
            }.getOrDefault(VideoPicturePreset.NORMAL)
            val loadedPrefs = DeviceVideoPlayerPrefs(
                autoPlayNextVideo = sp.getBoolean("auto_play_next", true),
                resumeFromLastPosition = sp.getBoolean("resume_last_pos", true),
                defaultPlaybackSpeed = sp.getFloat("default_speed", 1.0f).coerceIn(0.25f, 3.0f),
                skipIntervalSec = sp.getInt("skip_sec", 10).coerceIn(5, 60),
                longSkipIntervalSec = sp.getInt("long_skip_sec", 30).coerceIn(15, 120),
                startOrientation = orient,
                defaultResizeModeIdx = sp.getInt("resize_mode", 0).coerceIn(0, 3),
                autoHideControlsSec = sp.getInt("auto_hide_sec", 4).coerceIn(2, 10),
                enableSwipeBrightnessVolume = sp.getBoolean("swipe_bright_vol", true),
                enableSwipeHorizontalSeek = sp.getBoolean("swipe_horiz_seek", true),
                enableDoubleTapSkip = sp.getBoolean("double_tap_skip", true),
                enableHoldSpeedBoost = sp.getBoolean("hold_speed_boost", true),
                holdSpeedMultiplier = sp.getFloat("hold_speed_mult", 2.0f).coerceIn(1.5f, 3.0f),
                enablePinchToZoom = sp.getBoolean("pinch_zoom", true),
                showClockAndBatteryInHud = sp.getBoolean("hud_clock_battery", true),
                showRemainingTime = sp.getBoolean("show_remaining_time", false),
                rememberLastBrightness = sp.getBoolean("remember_brightness", true),
                savedBrightness = sp.getFloat("saved_brightness", -1f),
                defaultAudioBoostDb = sp.getInt("audio_boost_db", 0).coerceIn(0, 15),
                clearDialogueBoost = sp.getBoolean("clear_dialogue", false),
                defaultPicturePreset = pic,
                defaultExtraDimAlpha = sp.getFloat("extra_dim", 0f).coerceIn(0f, 0.55f),
                keepScreenAwakeWhilePaused = sp.getBoolean("keep_awake_paused", false),
                minDurationFilterSec = sp.getInt("min_dur_sec", 1).coerceIn(1, 300),
                showContinueWatchingShelf = sp.getBoolean("show_continue_shelf", true),
                showMoviesShelf = sp.getBoolean("show_movies_shelf", true),
                showFavoritesShelf = sp.getBoolean("show_fav_shelf", true),
                hiddenFolders = sp.getStringSet("hidden_folders", emptySet())?.toSet() ?: emptySet()
            )
            _prefs.value = loadedPrefs
            loaded = true
            return loadedPrefs
        }
    }

    fun update(context: Context, transform: (DeviceVideoPlayerPrefs) -> DeviceVideoPlayerPrefs): DeviceVideoPlayerPrefs {
        val next = transform(ensureLoaded(context))
        _prefs.value = next
        persist(context.applicationContext, next)
        return next
    }

    fun saveLastBrightness(context: Context, frac: Float) {
        val cur = ensureLoaded(context)
        if (!cur.rememberLastBrightness) return
        val clamped = frac.coerceIn(0.05f, 1.0f)
        val next = cur.copy(savedBrightness = clamped)
        _prefs.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putFloat("saved_brightness", clamped).apply()
    }

    fun toggleHiddenFolder(context: Context, folderName: String) {
        update(context) { cur ->
            val nextSet = if (folderName in cur.hiddenFolders) cur.hiddenFolders - folderName else cur.hiddenFolders + folderName
            cur.copy(hiddenFolders = nextSet)
        }
    }

    fun resetToDefaults(context: Context) {
        val def = DeviceVideoPlayerPrefs()
        _prefs.value = def
        loaded = true
        persist(context.applicationContext, def)
    }

    private fun persist(appCtx: Context, p: DeviceVideoPlayerPrefs) {
        appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("auto_play_next", p.autoPlayNextVideo)
            .putBoolean("resume_last_pos", p.resumeFromLastPosition)
            .putFloat("default_speed", p.defaultPlaybackSpeed)
            .putInt("skip_sec", p.skipIntervalSec)
            .putInt("long_skip_sec", p.longSkipIntervalSec)
            .putString("start_orientation", p.startOrientation.name)
            .putInt("resize_mode", p.defaultResizeModeIdx)
            .putInt("auto_hide_sec", p.autoHideControlsSec)
            .putBoolean("swipe_bright_vol", p.enableSwipeBrightnessVolume)
            .putBoolean("swipe_horiz_seek", p.enableSwipeHorizontalSeek)
            .putBoolean("double_tap_skip", p.enableDoubleTapSkip)
            .putBoolean("hold_speed_boost", p.enableHoldSpeedBoost)
            .putFloat("hold_speed_mult", p.holdSpeedMultiplier)
            .putBoolean("pinch_zoom", p.enablePinchToZoom)
            .putBoolean("hud_clock_battery", p.showClockAndBatteryInHud)
            .putBoolean("show_remaining_time", p.showRemainingTime)
            .putBoolean("remember_brightness", p.rememberLastBrightness)
            .putFloat("saved_brightness", p.savedBrightness)
            .putInt("audio_boost_db", p.defaultAudioBoostDb)
            .putBoolean("clear_dialogue", p.clearDialogueBoost)
            .putString("picture_preset", p.defaultPicturePreset.name)
            .putFloat("extra_dim", p.defaultExtraDimAlpha)
            .putBoolean("keep_awake_paused", p.keepScreenAwakeWhilePaused)
            .putInt("min_dur_sec", p.minDurationFilterSec)
            .putBoolean("show_continue_shelf", p.showContinueWatchingShelf)
            .putBoolean("show_movies_shelf", p.showMoviesShelf)
            .putBoolean("show_fav_shelf", p.showFavoritesShelf)
            .putStringSet("hidden_folders", p.hiddenFolders)
            .apply()
    }
}

/**
 * Persistent Store for Video Favorites, Watched Badges & Scene Timestamp Bookmarks.
 */
data class DeviceVideoExtrasState(
    val favoriteIds: Set<Long> = emptySet(),
    val watchedIds: Set<Long> = emptySet(),
    val bookmarksByVideo: Map<Long, List<VideoMomentBookmark>> = emptyMap()
)

object DeviceVideoExtrasStore {
    private const val PREF_NAME = "sonify_device_video_extras_v1"

    private val _state = MutableStateFlow(DeviceVideoExtrasState())
    val state: StateFlow<DeviceVideoExtrasState> = _state.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): DeviceVideoExtrasState {
        if (loaded) return _state.value
        synchronized(this) {
            if (loaded) return _state.value
            val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val favs = sp.getStringSet("favorite_ids", emptySet())?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
            val watched = sp.getStringSet("watched_ids", emptySet())?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
            val bmRaw = sp.getString("bookmarks_json", "{}") ?: "{}"
            val bmMap = LinkedHashMap<Long, List<VideoMomentBookmark>>()
            runCatching {
                val root = JSONObject(bmRaw)
                val keys = root.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val vid = k.toLongOrNull() ?: continue
                    val arr = root.optJSONArray(k) ?: continue
                    val list = buildList {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            add(
                                VideoMomentBookmark(
                                    id = o.optLong("id", System.currentTimeMillis() + i),
                                    positionMs = o.optLong("pos", 0L).coerceAtLeast(0L),
                                    label = o.optString("label", "")
                                )
                            )
                        }
                    }.sortedBy { it.positionMs }
                    if (list.isNotEmpty()) bmMap[vid] = list
                }
            }
            val loadedSt = DeviceVideoExtrasState(favs, watched, bmMap)
            _state.value = loadedSt
            loaded = true
            return loadedSt
        }
    }

    fun toggleFavorite(context: Context, videoId: Long): Boolean {
        val cur = ensureLoaded(context)
        val nowFav = videoId !in cur.favoriteIds
        val nextSet = if (nowFav) cur.favoriteIds + videoId else cur.favoriteIds - videoId
        _state.update { it.copy(favoriteIds = nextSet) }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putStringSet("favorite_ids", nextSet.map { it.toString() }.toSet())
            .apply()
        return nowFav
    }

    fun setWatched(context: Context, videoId: Long, watched: Boolean) {
        val cur = ensureLoaded(context)
        val nextSet = if (watched) cur.watchedIds + videoId else cur.watchedIds - videoId
        if (nextSet == cur.watchedIds) return
        _state.update { it.copy(watchedIds = nextSet) }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putStringSet("watched_ids", nextSet.map { it.toString() }.toSet())
            .apply()
    }

    fun addBookmark(context: Context, videoId: Long, positionMs: Long, label: String) {
        val cur = ensureLoaded(context)
        val existing = cur.bookmarksByVideo[videoId].orEmpty()
        val item = VideoMomentBookmark(
            id = System.currentTimeMillis(),
            positionMs = positionMs.coerceAtLeast(0L),
            label = label.trim()
        )
        val updatedList = (existing + item).sortedBy { it.positionMs }.take(25)
        val nextMap = cur.bookmarksByVideo + (videoId to updatedList)
        _state.update { it.copy(bookmarksByVideo = nextMap) }
        saveBookmarks(context.applicationContext, nextMap)
    }

    fun removeBookmark(context: Context, videoId: Long, bookmarkId: Long) {
        val cur = ensureLoaded(context)
        val updatedList = cur.bookmarksByVideo[videoId].orEmpty().filterNot { it.id == bookmarkId }
        val nextMap = if (updatedList.isEmpty()) cur.bookmarksByVideo - videoId else cur.bookmarksByVideo + (videoId to updatedList)
        _state.update { it.copy(bookmarksByVideo = nextMap) }
        saveBookmarks(context.applicationContext, nextMap)
    }

    fun clearAllFavorites(context: Context) {
        ensureLoaded(context)
        _state.update { it.copy(favoriteIds = emptySet()) }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putStringSet("favorite_ids", emptySet()).apply()
    }

    fun clearAllWatched(context: Context) {
        ensureLoaded(context)
        _state.update { it.copy(watchedIds = emptySet()) }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putStringSet("watched_ids", emptySet()).apply()
    }

    fun clearAllBookmarks(context: Context) {
        ensureLoaded(context)
        _state.update { it.copy(bookmarksByVideo = emptyMap()) }
        saveBookmarks(context.applicationContext, emptyMap())
    }

    private fun saveBookmarks(appCtx: Context, map: Map<Long, List<VideoMomentBookmark>>) {
        val root = JSONObject()
        map.forEach { (vid, list) ->
            val arr = JSONArray()
            list.forEach { b ->
                arr.put(
                    JSONObject().apply {
                        put("id", b.id)
                        put("pos", b.positionMs)
                        put("label", b.label)
                    }
                )
            }
            root.put(vid.toString(), arr)
        }
        appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("bookmarks_json", root.toString())
            .apply()
    }
}

/**
 * Custom-designed vector category icon matching the exact style of the adjacent Library tiles:
 * - Liked Songs (52dp purple square + white heart)
 * - Offline Downloads (52dp teal square + white download check)
 * - Device Audio (52dp deep blue square + white music note)
 * - Device Videos (52dp cinema crimson-plum gradient square + crisp custom vector film-frame play emblem)
 */
@Composable
fun DeviceVideoLibraryIconBox(
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    cornerRadius: Dp = 8.dp
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF9C1F4D), Color(0xFF5A1238))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size * 0.54f)) {
            val w = this.size.width
            val h = this.size.height
            val stroke = (w * 0.085f).coerceAtLeast(1.8.dp.toPx())

            val frameTop = h * 0.14f
            val frameHeight = h * 0.72f
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(w * 0.06f, frameTop),
                size = Size(w * 0.88f, frameHeight),
                cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
                style = Stroke(width = stroke)
            )

            val dotW = w * 0.10f
            val dotH = h * 0.075f
            listOf(0.22f, 0.45f, 0.68f).forEach { xFrac ->
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.90f),
                    topLeft = Offset(w * xFrac, frameTop + h * 0.06f),
                    size = Size(dotW, dotH),
                    cornerRadius = CornerRadius(2f, 2f)
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.90f),
                    topLeft = Offset(w * xFrac, frameTop + frameHeight - h * 0.06f - dotH),
                    size = Size(dotW, dotH),
                    cornerRadius = CornerRadius(2f, 2f)
                )
            }

            val playPath = Path().apply {
                moveTo(w * 0.42f, h * 0.36f)
                lineTo(w * 0.65f, h * 0.50f)
                lineTo(w * 0.42f, h * 0.64f)
                close()
            }
            drawPath(path = playPath, color = Color.White)
        }
    }
}

/**
 * Persistent resume-position store ("Continue Watching") for local device videos & movies.
 */
object DeviceVideoProgressStore {
    private const val PREF_NAME = "sonify_device_video_progress_v1"

    private val _progressMap = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val progressMap: StateFlow<Map<Long, Long>> = _progressMap.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): Map<Long, Long> {
        if (loaded) return _progressMap.value
        synchronized(this) {
            if (loaded) return _progressMap.value
            val raw = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString("positions_json", "{}") ?: "{}"
            val out = LinkedHashMap<Long, Long>()
            runCatching {
                val obj = JSONObject(raw)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val id = k.toLongOrNull() ?: continue
                    val pos = obj.optLong(k, 0L)
                    if (pos > 0L) out[id] = pos
                }
            }
            _progressMap.value = out
            loaded = true
            return out
        }
    }

    fun savePosition(context: Context, videoId: Long, positionMs: Long, durationMs: Long) {
        val map = ensureLoaded(context).toMutableMap()
        if (durationMs > 0L && positionMs >= (durationMs - 4_000L)) {
            map.remove(videoId)
            DeviceVideoExtrasStore.setWatched(context, videoId, true)
        } else if (positionMs >= 3_000L) {
            map[videoId] = positionMs
        } else if (positionMs <= 0L) {
            map.remove(videoId)
        }
        _progressMap.value = map
        val obj = JSONObject()
        map.entries.take(120).forEach { (id, pos) -> obj.put(id.toString(), pos) }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("positions_json", obj.toString()).apply()
    }

    fun clearAll(context: Context) {
        _progressMap.value = emptyMap()
        loaded = true
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("positions_json", "{}").apply()
    }
}

/**
 * Fast, permission-safe MediaStore video scanner + LRU thumbnail cache.
 */
object DeviceVideoRepository {
    private const val PREF_PICKED = "sonify_picked_device_videos_v1"
    private const val PERM_VISUAL_USER_SELECTED = "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"

    private val thumbCache = object : LruCache<Long, Bitmap>(64) {}

    private val _videos = MutableStateFlow<List<DeviceVideoItem>>(emptyList())
    val videos: StateFlow<List<DeviceVideoItem>> = _videos.asStateFlow()

    fun requiredVideoPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    fun requiredVideoPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO, PERM_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
        else ->
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun hasVideoPermission(context: Context): Boolean {
        val primary = ContextCompat.checkSelfPermission(context, requiredVideoPermission()) == PackageManager.PERMISSION_GRANTED
        if (primary) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (ContextCompat.checkSelfPermission(context, PERM_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED) {
                return true
            }
        }
        return false
    }

    fun isPermissionDeclaredInManifest(context: Context): Boolean {
        val target = requiredVideoPermission()
        return runCatching {
            val pm = context.applicationContext.packageManager
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            }
            pkgInfo.requestedPermissions?.any { it == target } == true
        }.getOrDefault(false)
    }

    suspend fun addPickedVideoUris(context: Context, uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext 0
        val app = context.applicationContext
        val existing = loadPickedUris(app).toMutableList()
        var added = 0
        for (uri in uris) {
            runCatching {
                app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val s = uri.toString()
            if (s !in existing) {
                existing.add(0, s)
                added++
            }
        }
        app.getSharedPreferences(PREF_PICKED, Context.MODE_PRIVATE)
            .edit()
            .putString("uris_json", JSONArray(existing.take(150)).toString())
            .apply()
        scanDeviceVideos(app)
        added
    }

    private fun loadPickedUris(context: Context): List<String> {
        val raw = context.applicationContext.getSharedPreferences(PREF_PICKED, Context.MODE_PRIVATE)
            .getString("uris_json", "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun resolvePickedVideoItems(context: Context): List<DeviceVideoItem> {
        val app = context.applicationContext
        val uris = loadPickedUris(app)
        if (uris.isEmpty()) return emptyList()
        val out = mutableListOf<DeviceVideoItem>()
        for (raw in uris) {
            val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: continue
            val item = runCatching {
                var displayName = ""
                var sizeBytes = 0L
                app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (nIdx >= 0) displayName = c.getString(nIdx).orEmpty()
                        if (sIdx >= 0) sizeBytes = c.getLong(sIdx).coerceAtLeast(0L)
                    }
                }
                var durMs = 0L
                var w = 0
                var h = 0
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(app, uri)
                    durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                } finally {
                    runCatching { mmr.release() }
                }
                val niceTitle = displayName.substringBeforeLast('.').ifBlank { uri.lastPathSegment?.substringAfterLast('/') ?: "Video" }
                val stableId = -kotlin.math.abs(raw.hashCode().toLong()).coerceAtLeast(1L)
                DeviceVideoItem(
                    id = stableId,
                    title = niceTitle,
                    folderName = "Movies / Picked",
                    contentUri = uri,
                    durationMs = durMs.coerceAtLeast(1_000L),
                    sizeBytes = sizeBytes,
                    width = w,
                    height = h,
                    dateAddedSec = System.currentTimeMillis() / 1000L
                )
            }.getOrNull()
            if (item != null) out.add(item)
        }
        return out
    }

    suspend fun scanDeviceVideos(context: Context): List<DeviceVideoItem> = withContext(Dispatchers.IO) {
        val list = mutableListOf<DeviceVideoItem>()
        if (hasVideoPermission(context)) {
            runCatching {
                val projection = arrayOf(
                    MediaStore.Video.Media._ID,
                    MediaStore.Video.Media.DISPLAY_NAME,
                    MediaStore.Video.Media.TITLE,
                    MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
                    MediaStore.Video.Media.DURATION,
                    MediaStore.Video.Media.SIZE,
                    MediaStore.Video.Media.WIDTH,
                    MediaStore.Video.Media.HEIGHT,
                    MediaStore.Video.Media.DATE_ADDED
                )
                context.applicationContext.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    "${MediaStore.Video.Media.DURATION} >= ?",
                    arrayOf("1000"),
                    "${MediaStore.Video.Media.DATE_ADDED} DESC"
                )?.use { c ->
                    val idCol = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val titleCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                    val bucketCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                    val durCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val sizeCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    val widthCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                    val heightCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                    val dateCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)

                    while (c.moveToNext()) {
                        val id = c.getLong(idCol)
                        val dur = c.getLong(durCol)
                        if (dur < 1000L) continue
                        val rawName = c.getString(nameCol)?.trim().orEmpty()
                        val rawTitle = c.getString(titleCol)?.trim().orEmpty()
                        val niceTitle = rawTitle.ifBlank { rawName.substringBeforeLast('.') }.ifBlank { "Video #$id" }
                        val folder = c.getString(bucketCol)?.trim()?.ifBlank { "Device" } ?: "Device"
                        val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                        list.add(
                            DeviceVideoItem(
                                id = id,
                                title = niceTitle,
                                folderName = folder,
                                contentUri = uri,
                                durationMs = dur,
                                sizeBytes = c.getLong(sizeCol).coerceAtLeast(0L),
                                width = c.getInt(widthCol).coerceAtLeast(0),
                                height = c.getInt(heightCol).coerceAtLeast(0),
                                dateAddedSec = c.getLong(dateCol).coerceAtLeast(0L)
                            )
                        )
                    }
                }
            }
        }
        val picked = resolvePickedVideoItems(context)
        val merged = (list + picked).distinctBy { it.contentUri.toString() }
        _videos.value = merged
        merged
    }

    suspend fun loadThumbnail(context: Context, video: DeviceVideoItem): Bitmap? {
        thumbCache.get(video.id)?.let { return it }
        return withContext(Dispatchers.IO) {
            val bmp = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && video.id > 0L) {
                    context.applicationContext.contentResolver.loadThumbnail(
                        video.contentUri,
                        AndroidSize(360, 220),
                        null
                    )
                } else null
            }.getOrNull() ?: runCatching {
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(context.applicationContext, video.contentUri)
                    val frameTimeUs = (video.durationMs.coerceAtMost(30_000L) / 4L) * 1000L
                    mmr.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } finally {
                    runCatching { mmr.release() }
                }
            }.getOrNull()

            if (bmp != null) thumbCache.put(video.id, bmp)
            bmp
        }
    }
}

private data class VideoTechMetadata(
    val width: Int,
    val height: Int,
    val fps: Float,
    val bitrateMbps: Float,
    val mimeType: String,
    val audioInfo: String
)

private suspend fun inspectVideoTechMetadata(
    context: Context,
    video: DeviceVideoItem,
    liveVideoFormat: androidx.media3.common.Format? = null,
    liveAudioFormat: androidx.media3.common.Format? = null
): VideoTechMetadata = withContext(Dispatchers.IO) {
    var w = liveVideoFormat?.width?.takeIf { it > 0 } ?: video.width
    var h = liveVideoFormat?.height?.takeIf { it > 0 } ?: video.height
    var fps = liveVideoFormat?.frameRate?.takeIf { it > 0f } ?: 0f
    var bitrateBps = liveVideoFormat?.bitrate?.takeIf { it > 0 }?.toLong() ?: 0L
    var mime = liveVideoFormat?.sampleMimeType.orEmpty()

    if (fps <= 0f || bitrateBps <= 0L || mime.isBlank() || w <= 0) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context.applicationContext, video.contentUri)
            if (w <= 0) w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            if (h <= 0) h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            if (bitrateBps <= 0L) bitrateBps = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
            if (mime.isBlank()) mime = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE).orEmpty()
            if (fps <= 0f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val frameCount = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toFloatOrNull()
                if (frameCount != null && frameCount > 0f && video.durationMs > 1000L) {
                    fps = frameCount / (video.durationMs / 1000f)
                }
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { mmr.release() }
        }
    }

    val audioParts = buildList {
        liveAudioFormat?.sampleMimeType?.substringAfter('/')?.uppercase()?.let { add(it) }
        liveAudioFormat?.channelCount?.takeIf { it > 0 }?.let { ch ->
            add(if (ch == 1) "Mono" else if (ch == 2) "Stereo" else "${ch}ch")
        }
        liveAudioFormat?.sampleRate?.takeIf { it > 0 }?.let { sr ->
            add("${sr / 1000}kHz")
        }
    }

    VideoTechMetadata(
        width = w,
        height = h,
        fps = fps.coerceIn(0f, 240f),
        bitrateMbps = if (bitrateBps > 0L) bitrateBps / 1_000_000f else 0f,
        mimeType = mime.substringAfter('/').uppercase().ifBlank { "VIDEO" },
        audioInfo = audioParts.joinToString(" • ")
    )
}

@Composable
private fun DeviceVideoThumbnail(
    video: DeviceVideoItem,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var bmp by remember(video.id) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(video.id) {
        bmp = DeviceVideoRepository.loadThumbnail(context, video)
    }

    Box(
        modifier = modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFF1A1418)),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bmp
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(Icons.Rounded.Movie, null, tint = Color(0xFF9C1F4D).copy(alpha = 0.7f), modifier = Modifier.size(30.dp))
        }
    }
}

@Composable
private fun ConfigureEdgeToEdgeDialogWindow(immersiveCinema: Boolean) {
    val view = LocalView.current
    val context = LocalContext.current
    val activity = context as? Activity
    val config = LocalConfiguration.current

    DisposableEffect(activity) {
        val hostDecor = activity?.window?.decorView as? ViewGroup
        val curtain = if (hostDecor != null) {
            View(context).apply {
                setBackgroundColor(AndroidColor.BLACK)
                isClickable = true
                isFocusable = true
                elevation = 1000f
            }
        } else null
        if (hostDecor != null && curtain != null) {
            runCatching {
                hostDecor.addView(
                    curtain,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            }
        }
        onDispose {
            if (hostDecor != null && curtain != null) {
                runCatching { hostDecor.removeView(curtain) }
            }
        }
    }

    fun applyWindowConfig(window: android.view.Window?) {
        if (window == null) return
        runCatching {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
            window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(1.0f)
            window.setBackgroundDrawable(ColorDrawable(AndroidColor.BLACK))
            window.decorView.setBackgroundColor(AndroidColor.BLACK)
            @Suppress("DEPRECATION")
            window.statusBarColor = if (immersiveCinema) AndroidColor.BLACK else AndroidColor.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = AndroidColor.BLACK
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
                window.isStatusBarContrastEnforced = false
            }
            window.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            window.setGravity(Gravity.FILL)
            val lp = window.attributes
            lp.width = WindowManager.LayoutParams.MATCH_PARENT
            lp.height = WindowManager.LayoutParams.MATCH_PARENT
            lp.x = 0
            lp.y = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                lp.fitInsetsTypes = 0
                lp.fitInsetsSides = 0
            }
            window.attributes = lp
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
            if (immersiveCinema) {
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    SideEffect {
        val dialogWindow = (view.parent as? DialogWindowProvider)?.window
        applyWindowConfig(dialogWindow)
    }

    DisposableEffect(view, immersiveCinema, config.orientation, config.screenWidthDp, config.screenHeightDp) {
        val dialogWindow = (view.parent as? DialogWindowProvider)?.window
        applyWindowConfig(dialogWindow)
        if (immersiveCinema && activity != null) {
            runCatching {
                val actCtrl = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                actCtrl.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                actCtrl.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (immersiveCinema) {
                runCatching {
                    dialogWindow?.let { w ->
                        WindowCompat.getInsetsController(w, view).show(WindowInsetsCompat.Type.systemBars())
                    }
                }
                runCatching {
                    activity?.let { act ->
                        WindowCompat.getInsetsController(act.window, act.window.decorView)
                            .show(WindowInsetsCompat.Type.systemBars())
                    }
                }
            }
        }
    }
}

private data class DialogSafePadding(
    val start: Dp,
    val end: Dp,
    val top: Dp,
    val bottom: Dp
)

@Composable
private fun rememberDialogSafePadding(
    boxScreenX: Int,
    boxScreenY: Int,
    boxWidthPx: Int,
    boxHeightPx: Int,
    immersiveCinema: Boolean
): DialogSafePadding {
    val context = LocalContext.current
    val activity = context as? Activity
    val density = LocalDensity.current
    val layoutDir = LocalLayoutDirection.current
    val safeInsets = WindowInsets.safeDrawing
    val cutoutInsets = WindowInsets.displayCutout

    val (screenW, screenH) = remember(activity, boxWidthPx, boxHeightPx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && activity != null) {
            val b = activity.windowManager.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = context.resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    val actInsets = remember(activity, boxWidthPx, boxHeightPx, immersiveCinema) {
        activity?.window?.decorView?.let { decor ->
            val typeMask = if (immersiveCinema) {
                WindowInsetsCompat.Type.displayCutout()
            } else {
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            }
            ViewCompat.getRootWindowInsets(decor)?.getInsets(typeMask)
        }
    }

    val composeInsets = if (immersiveCinema) cutoutInsets else safeInsets
    val rawTopPx = maxOf(composeInsets.getTop(density), actInsets?.top ?: 0)
    val rawBottomPx = maxOf(composeInsets.getBottom(density), actInsets?.bottom ?: 0)
    val rawLeftPx = maxOf(composeInsets.getLeft(density, layoutDir), actInsets?.left ?: 0)
    val rawRightPx = maxOf(composeInsets.getRight(density, layoutDir), actInsets?.right ?: 0)

    val topDp = with(density) { (rawTopPx - boxScreenY).coerceAtLeast(0).toDp() }
    val bottomDp = with(density) {
        val needed = if (screenH > 0 && boxHeightPx > 0) {
            val visibleBottomLimit = screenH - rawBottomPx
            ((boxScreenY + boxHeightPx) - visibleBottomLimit).coerceAtLeast(0)
        } else rawBottomPx
        needed.toDp()
    }
    val leftDp = with(density) { (rawLeftPx - boxScreenX).coerceAtLeast(0).toDp() }
    val rightDp = with(density) {
        val needed = if (screenW > 0 && boxWidthPx > 0) {
            val visibleRightLimit = screenW - rawRightPx
            ((boxScreenX + boxWidthPx) - visibleRightLimit).coerceAtLeast(0)
        } else rawRightPx
        needed.toDp()
    }

    return DialogSafePadding(
        start = if (layoutDir == LayoutDirection.Rtl) rightDp else leftDp,
        end = if (layoutDir == LayoutDirection.Rtl) leftDp else rightDp,
        top = topDp,
        bottom = bottomDp
    )
}

/**
 * Full "Device Videos & Movies Hub" with its own built-in Settings button & Settings Sheet,
 * Favorites shelf, Continue Watching shelf, Movies shelf, Bookmarks jump-in & Watched badges.
 */
@Composable
fun DeviceVideoLibraryDialog(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val scope = rememberCoroutineScope()

    val videos by DeviceVideoRepository.videos.collectAsState()
    val progressMap by DeviceVideoProgressStore.progressMap.collectAsState()
    val videoPrefs by DeviceVideoPlayerPrefsStore.prefs.collectAsState()
    val extrasState by DeviceVideoExtrasStore.state.collectAsState()

    val lifecycleOwner = LocalLifecycleOwner.current
    val manifestHasVideoPerm = remember { DeviceVideoRepository.isPermissionDeclaredInManifest(context) }
    var hasPerm by remember { mutableStateOf(DeviceVideoRepository.hasVideoPermission(context)) }
    var permFeedbackMsg by remember { mutableStateOf<String?>(null) }
    var lastPermLaunchMs by remember { mutableLongStateOf(0L) }
    var isScanning by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedSort by remember { mutableStateOf(DeviceVideoSort.NEWEST) }
    var selectedFolder by remember { mutableStateOf("__ALL__") }
    var gridView by remember { mutableStateOf(true) }
    var activeMovieState by remember { mutableStateOf<Triple<List<DeviceVideoItem>, Int, Long?>?>(null) }
    var detailsVideo by remember { mutableStateOf<DeviceVideoItem?>(null) }
    var showVideoSettingsSheet by remember { mutableStateOf(false) }

    fun openAppPermissionSettings() {
        runCatching {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun triggerRescan() {
        scope.launch {
            isScanning = true
            DeviceVideoRepository.scanDeviceVideos(context)
            isScanning = false
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val anyGranted = results.values.any { it } || DeviceVideoRepository.hasVideoPermission(context)
        hasPerm = anyGranted
        if (anyGranted) {
            permFeedbackMsg = null
            triggerRescan()
        } else {
            val elapsed = System.currentTimeMillis() - lastPermLaunchMs
            if (!manifestHasVideoPerm) {
                permFeedbackMsg = str.t(
                    "חסרה שורת ההרשאה READ_MEDIA_VIDEO בקובץ AndroidManifest.xml — אפשר להוסיף אותה ב-GitHub, או ללחוץ מיד על 'בחר סרטים / סרטונים ידנית' למטה (עובד עכשיו בלי הרשאה!).",
                    "READ_MEDIA_VIDEO is missing from AndroidManifest.xml — add it in GitHub, or tap 'Pick Videos Manually' below (works right now!)."
                )
            } else if (elapsed < 450L) {
                permFeedbackMsg = str.t(
                    "אנדרואיד חסם את חלון ההרשאה — פתחתי את הגדרות האפליקציה, הפעל שם 'תמונות וסרטונים' וחזור לכאן.",
                    "Android blocked the prompt — enable 'Photos & Videos' in App Settings and return."
                )
                openAppPermissionSettings()
            } else {
                permFeedbackMsg = str.t(
                    "ההרשאה לא אושרה — ניתן לנסות שוב או לבחור סרטונים ידנית למטה.",
                    "Permission denied — try again or pick videos manually below."
                )
            }
        }
    }

    val pickVideosLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (!uris.isNullOrEmpty()) {
            scope.launch {
                isScanning = true
                val added = DeviceVideoRepository.addPickedVideoUris(context, uris)
                isScanning = false
                permFeedbackMsg = null
                vm.notifyStatus(
                    if (added > 0) str.t("נוספו $added סרטונים למסך הקולנוע!", "Added $added videos to Cinema Hub!")
                    else str.t("הסרטונים כבר נמצאים ברשימה", "Selected videos are already loaded")
                )
            }
        }
    }

    fun requestVideoAccessNow() {
        if (!manifestHasVideoPerm) {
            permFeedbackMsg = str.t(
                "ב-AndroidManifest.xml עדיין חסרה הרשאת READ_MEDIA_VIDEO ולכן אנדרואיד לא מציג את חלון ההרשאה. הוסף אותה במניפסט, או השתמש בכפתור 'בחר סרטים / סרטונים ידנית' שמתחת (עובד מיד!).",
                "READ_MEDIA_VIDEO is not declared in AndroidManifest.xml yet, so Android suppresses the popup. Add it to your Manifest, or use 'Pick Videos Manually' below (works immediately!)."
            )
            return
        }
        lastPermLaunchMs = System.currentTimeMillis()
        runCatching {
            permLauncher.launch(DeviceVideoRepository.requiredVideoPermissions())
        }.onFailure {
            openAppPermissionSettings()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowPerm = DeviceVideoRepository.hasVideoPermission(context)
                if (nowPerm != hasPerm) {
                    hasPerm = nowPerm
                }
                if (nowPerm) {
                    permFeedbackMsg = null
                    triggerRescan()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        DeviceVideoProgressStore.ensureLoaded(context)
        DeviceVideoPlayerPrefsStore.ensureLoaded(context)
        DeviceVideoExtrasStore.ensureLoaded(context)
        hasPerm = DeviceVideoRepository.hasVideoPermission(context)
        triggerRescan()
    }

    val allDiscoveredFolders = remember(videos) {
        videos.map { it.folderName }.distinct().sorted()
    }

    // Apply Video Library Settings filters (Hidden Folders + Minimum Duration)
    val visibleVideos = remember(videos, videoPrefs.hiddenFolders, videoPrefs.minDurationFilterSec) {
        val minMs = videoPrefs.minDurationFilterSec.coerceAtLeast(1) * 1000L
        videos.filter { v ->
            v.folderName !in videoPrefs.hiddenFolders && v.durationMs >= minMs
        }
    }

    val folders = remember(visibleVideos) {
        visibleVideos.map { it.folderName }.distinct().sorted()
    }
    val favoriteVideos = remember(visibleVideos, extrasState.favoriteIds) {
        visibleVideos.filter { it.id in extrasState.favoriteIds }
    }
    val continueWatching = remember(visibleVideos, progressMap) {
        visibleVideos.filter { v ->
            val p = progressMap[v.id] ?: 0L
            p >= 3_000L && (v.durationMs <= 0L || p < v.durationMs - 4_000L)
        }.take(10)
    }
    val movieVideos = remember(visibleVideos) {
        visibleVideos.filter { it.isMovieLike }.sortedByDescending { it.durationMs }
    }
    val filteredVideos = remember(visibleVideos, searchQuery, selectedFolder, selectedSort, extrasState.favoriteIds) {
        val base = visibleVideos.filter { v ->
            val matchFolder = when (selectedFolder) {
                "__ALL__" -> true
                "__MOVIES__" -> v.isMovieLike
                "__FAVS__" -> v.id in extrasState.favoriteIds
                else -> v.folderName == selectedFolder
            }
            val matchQuery = searchQuery.isBlank() ||
                v.title.contains(searchQuery.trim(), ignoreCase = true) ||
                v.folderName.contains(searchQuery.trim(), ignoreCase = true)
            matchFolder && matchQuery
        }
        when (selectedSort) {
            DeviceVideoSort.NEWEST -> base.sortedByDescending { it.dateAddedSec }
            DeviceVideoSort.LONGEST -> base.sortedByDescending { it.durationMs }
            DeviceVideoSort.TITLE -> base.sortedBy { it.title.lowercase() }
            DeviceVideoSort.LARGEST -> base.sortedByDescending { it.sizeBytes }
        }
    }

    val totalGb = remember(visibleVideos) {
        val bytes = visibleVideos.sumOf { it.sizeBytes }
        bytes / (1024f * 1024f * 1024f)
    }

    var isMovieScreenLocked by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = {
            if (activeMovieState != null) {
                if (!isMovieScreenLocked) {
                    activeMovieState = null
                }
            } else {
                onDismiss()
            }
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = activeMovieState == null || !isMovieScreenLocked,
            dismissOnClickOutside = false
        )
    ) {
        ConfigureEdgeToEdgeDialogWindow(immersiveCinema = activeMovieState != null)

        val currentMovie = activeMovieState
        if (currentMovie != null) {
            DeviceMoviePlayerContent(
                videos = currentMovie.first,
                startIndex = currentMovie.second,
                initialOverridePositionMs = currentMovie.third,
                allDiscoveredFolders = allDiscoveredFolders,
                str = str,
                vm = vm,
                onScreenLockChanged = { isMovieScreenLocked = it },
                onDismiss = {
                    isMovieScreenLocked = false
                    activeMovieState = null
                }
            )
        } else {
            val hubView = LocalView.current
            var hubX by remember { mutableIntStateOf(0) }
            var hubY by remember { mutableIntStateOf(0) }
            var hubW by remember { mutableIntStateOf(0) }
            var hubH by remember { mutableIntStateOf(0) }
            val hubSafe = rememberDialogSafePadding(hubX, hubY, hubW, hubH, immersiveCinema = false)

            val lg = LocalLiquidGlass.current
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords ->
                        val loc = IntArray(2)
                        hubView.getLocationOnScreen(loc)
                        hubX = loc[0]; hubY = loc[1]
                        hubW = coords.size.width; hubH = coords.size.height
                    }
                    .background(lgCanvasBg())
            ) {
                if (lg.isActive) {
                    LiquidGlassAmbientBackdrop(accentColor = Color(0xFF9C1F4D))
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color(0xFF2B0E1D),
                                    0.22f to Color(0xFF121212),
                                    1f to SpotifyBlack
                                )
                            )
                    )
                }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = hubSafe.start, end = hubSafe.end, top = hubSafe.top, bottom = hubSafe.bottom)
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 32.dp)
                ) {
                    // 1. Cinema Hub Header with Dedicated Video Player Settings Button
                    item(key = "vid_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = onDismiss, modifier = Modifier.size(38.dp)) {
                                Icon(
                                    if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                                    str.back,
                                    tint = SpotifyWhite
                                )
                            }
                            DeviceVideoLibraryIconBox(size = 40.dp, cornerRadius = 8.dp)
                            Spacer(Modifier.width(9.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    str.t("קובצי וידאו במכשיר", "Device Videos & Movies"),
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 18.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    if (visibleVideos.isEmpty()) str.t("סרטיית וידאו ומסך קולנוע מקומי", "Local Video & Movie Cinema")
                                    else "${visibleVideos.size} ${str.t("סרטונים", "videos")} • ${movieVideos.size} ${str.t("סרטים", "movies")} • ${String.format("%.1f", totalGb)} GB",
                                    color = SpotifySubtle,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { runCatching { pickVideosLauncher.launch(arrayOf("video/*")) } },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Rounded.Add, str.t("הוסף סרטונים ידנית", "Pick Videos"), tint = SpotifyWhite, modifier = Modifier.size(21.dp))
                            }
                            IconButton(
                                onClick = { gridView = !gridView },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(if (gridView) Icons.Rounded.ViewList else Icons.Rounded.GridView, "View", tint = SpotifyWhite, modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                onClick = {
                                    if (!hasPerm && videos.isEmpty()) requestVideoAccessNow() else triggerRescan()
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, "Rescan", tint = SpotifyGreen, modifier = Modifier.size(20.dp))
                            }
                            // Dedicated Video Player Settings Button inside the Video Menu Screen!
                            Box(
                                modifier = Modifier
                                    .padding(start = 2.dp, end = 4.dp)
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF9C1F4D).copy(alpha = 0.35f))
                                    .clickable { showVideoSettingsSheet = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.Settings,
                                    str.t("הגדרות נגן הווידאו", "Video Player Settings"),
                                    tint = SpotifyWhite,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    // Active Filter Banner (if hidden folders or min duration filter are hiding videos)
                    val hiddenVideosCount = (videos.size - visibleVideos.size).coerceAtLeast(0)
                    if (hiddenVideosCount > 0) {
                        item(key = "vid_filter_notice") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 2.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF241620))
                                    .clickable { showVideoSettingsSheet = true }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Rounded.VisibilityOff, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        str.t(
                                            "מוסתרים $hiddenVideosCount סרטונים לפי סינון הגדרות הווידאו",
                                            "$hiddenVideosCount videos filtered by Video Settings"
                                        ),
                                        color = SpotifySubtle,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    str.t("ערוך", "Edit"),
                                    color = SpotifyGreen,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                    }

                    // Permission Prompt Card when no automatic permission AND no manually picked videos yet
                    if (!hasPerm && videos.isEmpty()) {
                        item(key = "vid_perm_card") {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp)
                                    .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 22.dp) else Modifier),
                                shape = RoundedCornerShape(if (lg.isActive) 22.dp else 18.dp),
                                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(22.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    DeviceVideoLibraryIconBox(size = 72.dp, cornerRadius = 16.dp)
                                    Spacer(Modifier.height(14.dp))
                                    Text(
                                        str.t("גישה לקובצי הווידאו והסרטים במכשיר", "Access Device Videos & Movies"),
                                        color = SpotifyWhite,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 17.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        str.t(
                                            "כדי לסרוק ולהציג אוטומטית את כל הסרטונים והסרטים בטלפון, אשר הרשאת צפייה בווידאו — או בחר סרטונים ישירות ללא צורך בהרשאה.",
                                            "Allow video access to auto-scan all videos & movies on your phone — or pick videos directly with zero permissions."
                                        ),
                                        color = SpotifySubtle,
                                        fontSize = 13.sp,
                                        textAlign = TextAlign.Center
                                    )

                                    permFeedbackMsg?.let { msg ->
                                        Spacer(Modifier.height(12.dp))
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color(0xFF3A1E1E))
                                                .padding(10.dp)
                                        ) {
                                            Text(
                                                text = msg,
                                                color = Color(0xFFFFB4AB),
                                                fontSize = 12.sp,
                                                lineHeight = 17.sp,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }

                                    Spacer(Modifier.height(16.dp))
                                    Button(
                                        onClick = { requestVideoAccessNow() },
                                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.fillMaxWidth().height(46.dp)
                                    ) {
                                        Icon(Icons.Rounded.VideoLibrary, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(str.t("אפשר גישה לווידאו וסרוק עכשיו", "Allow Video Access & Scan"), fontWeight = FontWeight.ExtraBold)
                                    }

                                    Spacer(Modifier.height(10.dp))
                                    OutlinedButton(
                                        onClick = {
                                            runCatching { pickVideosLauncher.launch(arrayOf("video/*")) }
                                        },
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.75f)),
                                        modifier = Modifier.fillMaxWidth().height(44.dp)
                                    ) {
                                        Icon(Icons.Rounded.FolderOpen, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            str.t("בחר סרטים / סרטונים ידנית (עובד מיד)", "Pick Videos Manually (Instant)"),
                                            color = SpotifyWhite,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                    }

                                    Spacer(Modifier.height(6.dp))
                                    TextButton(onClick = { openAppPermissionSettings() }) {
                                        Icon(Icons.Rounded.Settings, null, tint = SpotifySubtle, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            str.t("פתח הגדרות הרשאות אפליקציה", "Open App Permission Settings"),
                                            color = SpotifySubtle,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        // 2. Search Bar
                        item(key = "vid_search") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .height(44.dp)
                                    .then(
                                        if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 14.dp)
                                        else Modifier.clip(RoundedCornerShape(10.dp)).background(SpotifyCard)
                                    )
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Search, null, tint = SpotifySubtle, modifier = Modifier.size(19.dp))
                                Spacer(Modifier.width(8.dp))
                                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                    if (searchQuery.isEmpty()) {
                                        Text(str.t("חפש סרט, קליפ או תיקייה...", "Search movies, clips or folders..."), color = SpotifySubtle, fontSize = 13.sp)
                                    }
                                    BasicTextField(
                                        value = searchQuery,
                                        onValueChange = { searchQuery = it },
                                        singleLine = true,
                                        textStyle = TextStyle(color = SpotifyWhite, fontSize = 14.sp),
                                        cursorBrush = SolidColor(SpotifyGreen),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(24.dp)) {
                                        Icon(Icons.Rounded.Close, "Clear", tint = SpotifySubtle, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }

                        // 3. Folder & Favorites Filter Chips
                        item(key = "vid_folders") {
                            Spacer(Modifier.height(8.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                item {
                                    val sel = selectedFolder == "__ALL__"
                                    Box(
                                        modifier = Modifier
                                            .then(
                                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                                else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyCard)
                                            )
                                            .clickable { selectedFolder = "__ALL__" }
                                            .padding(horizontal = 14.dp, vertical = 7.dp)
                                    ) {
                                        Text("${str.t("הכל", "All")} (${visibleVideos.size})", color = if (lg.isActive) SpotifyWhite else if (sel) Color.Black else SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                if (favoriteVideos.isNotEmpty()) {
                                    item {
                                        val sel = selectedFolder == "__FAVS__"
                                        Row(
                                            modifier = Modifier.clip(RoundedCornerShape(50))
                                                .background(if (sel) Color(0xFFE91E63) else SpotifyCard)
                                                .clickable { selectedFolder = "__FAVS__" }
                                                .padding(horizontal = 13.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Rounded.Favorite, null, tint = if (sel) Color.White else Color(0xFFFF6B9E), modifier = Modifier.size(13.dp))
                                            Text("${str.t("מועדפים", "Favorites")} (${favoriteVideos.size})", color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                if (movieVideos.isNotEmpty()) {
                                    item {
                                        val sel = selectedFolder == "__MOVIES__"
                                        Box(
                                            modifier = Modifier.clip(RoundedCornerShape(50))
                                                .background(if (sel) Color(0xFFD81B60) else SpotifyCard)
                                                .clickable { selectedFolder = "__MOVIES__" }
                                                .padding(horizontal = 14.dp, vertical = 7.dp)
                                        ) {
                                            Text("${str.t("סרטים", "Movies")} (${movieVideos.size})", color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                items(folders, key = { "vfld_$it" }) { folder ->
                                    val sel = selectedFolder == folder
                                    Box(
                                        modifier = Modifier
                                            .then(
                                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                                else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyCard)
                                            )
                                            .clickable { selectedFolder = folder }
                                            .padding(horizontal = 13.dp, vertical = 7.dp)
                                    ) {
                                        Text(folder, color = if (lg.isActive) SpotifyWhite else if (sel) Color.Black else SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }

                        // 4. Sort Chips
                        item(key = "vid_sort") {
                            Spacer(Modifier.height(6.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(DeviceVideoSort.entries) { sortOpt ->
                                    FilterChip(
                                        selected = selectedSort == sortOpt,
                                        onClick = { selectedSort = sortOpt },
                                        label = { Text(sortOpt.label(isEn), fontSize = 11.5.sp) }
                                    )
                                }
                            }
                        }

                        if (isScanning && visibleVideos.isEmpty()) {
                            item(key = "vid_loading") {
                                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = SpotifyGreen)
                                }
                            }
                        } else if (visibleVideos.isEmpty()) {
                            item(key = "vid_empty") {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(40.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(Icons.Rounded.Movie, null, tint = SpotifySubtle, modifier = Modifier.size(52.dp))
                                    Spacer(Modifier.height(10.dp))
                                    Text(str.t("לא נמצאו קובצי וידאו להצגה", "No video files to display"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        if (hiddenVideosCount > 0) str.t("ייתכן שחלק מהסרטונים מוסתרים בהגדרות הווידאו.", "Some videos may be hidden by your Video Settings filters.")
                                        else str.t("צלם סרטון או הורד סרט למכשיר ולחץ על רענון.", "Record or save videos on your device and tap refresh."),
                                        color = SpotifySubtle,
                                        fontSize = 12.5.sp,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        } else {
                            // 5. Continue Watching Shelf
                            if (videoPrefs.showContinueWatchingShelf && continueWatching.isNotEmpty() && searchQuery.isBlank() && selectedFolder == "__ALL__") {
                                item(key = "vid_continue_shelf") {
                                    Spacer(Modifier.height(14.dp))
                                    Text(
                                        str.t("המשך צפייה", "Continue Watching"),
                                        color = SpotifyWhite,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 17.5.sp,
                                        modifier = Modifier.padding(horizontal = 16.dp)
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        items(continueWatching, key = { "cw_${it.id}" }) { vid ->
                                            val savedPos = progressMap[vid.id] ?: 0L
                                            val frac = if (vid.durationMs > 0L) (savedPos.toFloat() / vid.durationMs.toFloat()).coerceIn(0.03f, 0.99f) else 0f
                                            val remMs = (vid.durationMs - savedPos).coerceAtLeast(0L)
                                            Column(
                                                modifier = Modifier
                                                    .width(195.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(SpotifyDarkSurface)
                                                    .spotifyPressClickable(pressedScale = 0.96f) {
                                                        val idx = continueWatching.indexOfFirst { it.id == vid.id }.coerceAtLeast(0)
                                                        activeMovieState = Triple(continueWatching, idx, null)
                                                    }
                                            ) {
                                                Box(modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                                                    DeviceVideoThumbnail(vid, Modifier.fillMaxSize())
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.Center)
                                                            .size(40.dp)
                                                            .clip(CircleShape)
                                                            .background(Color.Black.copy(alpha = 0.65f)),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(Icons.Rounded.PlayArrow, null, tint = SpotifyGreen, modifier = Modifier.size(26.dp))
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.BottomEnd)
                                                            .padding(6.dp)
                                                            .clip(RoundedCornerShape(4.dp))
                                                            .background(Color.Black.copy(alpha = 0.78f))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    ) {
                                                        Text(
                                                            "${str.t("נותרו", "Left")} ${fmtVideoDuration(remMs)}",
                                                            color = SpotifyWhite,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }
                                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                                    LinearProgressIndicator(
                                                        progress = { frac },
                                                        modifier = Modifier.fillMaxWidth().height(3.5.dp),
                                                        color = SpotifyGreen,
                                                        trackColor = Color.White.copy(alpha = 0.16f)
                                                    )
                                                }
                                                Column(modifier = Modifier.padding(9.dp)) {
                                                    Text(vid.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(vid.folderName, color = SpotifySubtle, fontSize = 10.5.sp, maxLines = 1)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // 6. Favorites Shelf
                            if (videoPrefs.showFavoritesShelf && favoriteVideos.isNotEmpty() && searchQuery.isBlank() && selectedFolder == "__ALL__") {
                                item(key = "vid_favs_shelf") {
                                    Spacer(Modifier.height(16.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.Favorite, null, tint = Color(0xFFFF6B9E), modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(str.t("סרטונים מועדפים", "Favorite Videos"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                                        }
                                        Text(
                                            str.t("הצג הכל", "See all"),
                                            color = SpotifyGreen,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.clickable { selectedFolder = "__FAVS__" }
                                        )
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        items(favoriteVideos.take(10), key = { "fv_${it.id}" }) { fav ->
                                            Column(
                                                modifier = Modifier
                                                    .width(168.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(SpotifyDarkSurface)
                                                    .spotifyPressClickable(pressedScale = 0.96f) {
                                                        val idx = favoriteVideos.indexOfFirst { it.id == fav.id }.coerceAtLeast(0)
                                                        activeMovieState = Triple(favoriteVideos, idx, null)
                                                    }
                                            ) {
                                                Box(modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                                                    DeviceVideoThumbnail(fav, Modifier.fillMaxSize())
                                                    Box(
                                                        modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                                                            .clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.78f))
                                                            .padding(horizontal = 5.dp, vertical = 1.5.dp)
                                                    ) {
                                                        Text(fmtVideoDuration(fav.durationMs), color = SpotifyWhite, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                                Column(modifier = Modifier.padding(8.dp)) {
                                                    Text(fav.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(fav.folderName, color = SpotifySubtle, fontSize = 10.sp, maxLines = 1)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // 7. Dedicated Cinema Movies Shelf
                            if (videoPrefs.showMoviesShelf && movieVideos.isNotEmpty() && searchQuery.isBlank() && selectedFolder == "__ALL__") {
                                item(key = "vid_movies_shelf") {
                                    Spacer(Modifier.height(18.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.Movie, null, tint = Color(0xFFE91E63), modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(str.t("סרטים ומסך קולנוע", "Movies & Long Videos"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp)
                                        }
                                        Text(
                                            str.t("הצג הכל", "See all"),
                                            color = SpotifyGreen,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.clickable { selectedFolder = "__MOVIES__" }
                                        )
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        items(movieVideos.take(12), key = { "mov_${it.id}" }) { mov ->
                                            Box(
                                                modifier = Modifier
                                                    .width(220.dp)
                                                    .height(136.dp)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .background(SpotifyCard)
                                                    .spotifyPressClickable(pressedScale = 0.96f) {
                                                        val idx = movieVideos.indexOfFirst { it.id == mov.id }.coerceAtLeast(0)
                                                        activeMovieState = Triple(movieVideos, idx, null)
                                                    }
                                            ) {
                                                DeviceVideoThumbnail(mov, Modifier.fillMaxSize())
                                                Box(
                                                    modifier = Modifier.fillMaxSize().background(
                                                        Brush.verticalGradient(
                                                            0f to Color.Black.copy(alpha = 0.2f),
                                                            0.5f to Color.Black.copy(alpha = 0.35f),
                                                            1f to Color.Black.copy(alpha = 0.92f)
                                                        )
                                                    )
                                                )
                                                Row(
                                                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                ) {
                                                    if (mov.qualityBadge.isNotBlank()) {
                                                        Box(
                                                            modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0xFFD81B60)).padding(horizontal = 6.dp, vertical = 2.dp)
                                                        ) { Text(mov.qualityBadge, color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Black) }
                                                    }
                                                    Box(
                                                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = 6.dp, vertical = 2.dp)
                                                    ) { Text(fmtVideoDuration(mov.durationMs), color = SpotifyWhite, fontSize = 9.5.sp, fontWeight = FontWeight.Bold) }
                                                }
                                                Column(modifier = Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                                                    Text(mov.title, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text("${mov.folderName} • ${mov.sizeMbLabel}", color = SpotifyWhite.copy(alpha = 0.78f), fontSize = 11.sp, maxLines = 1)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // 8. Main All-Videos Grid / List Header
                            item(key = "vid_all_hdr") {
                                Spacer(Modifier.height(18.dp))
                                Text(
                                    text = when (selectedFolder) {
                                        "__ALL__" -> str.t("כל קובצי הווידאו (${filteredVideos.size})", "All Videos (${filteredVideos.size})")
                                        "__MOVIES__" -> str.t("סרטים (${filteredVideos.size})", "Movies (${filteredVideos.size})")
                                        "__FAVS__" -> str.t("סרטונים מועדפים (${filteredVideos.size})", "Favorite Videos (${filteredVideos.size})")
                                        else -> "$selectedFolder (${filteredVideos.size})"
                                    },
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 17.sp,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                                )
                                Spacer(Modifier.height(6.dp))
                            }

                            if (gridView) {
                                items(filteredVideos.chunked(2), key = { row -> "vgrid_${row.first().id}" }) { row ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        row.forEach { vid ->
                                            val savedPos = progressMap[vid.id] ?: 0L
                                            val watchedFrac = if (vid.durationMs > 0L && savedPos >= 3_000L) {
                                                (savedPos.toFloat() / vid.durationMs.toFloat()).coerceIn(0.03f, 0.99f)
                                            } else 0f
                                            val isFav = vid.id in extrasState.favoriteIds
                                            val isWatched = vid.id in extrasState.watchedIds
                                            val bmCount = extrasState.bookmarksByVideo[vid.id]?.size ?: 0
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(SpotifyDarkSurface)
                                                    .spotifyPressClickable(pressedScale = 0.97f) {
                                                        val idx = filteredVideos.indexOfFirst { it.id == vid.id }.coerceAtLeast(0)
                                                        activeMovieState = Triple(filteredVideos, idx, null)
                                                    }
                                            ) {
                                                Box(modifier = Modifier.fillMaxWidth().aspectRatio(16f / 10f)) {
                                                    DeviceVideoThumbnail(vid, Modifier.fillMaxSize())
                                                    Row(
                                                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        if (vid.qualityBadge.isNotBlank()) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .clip(RoundedCornerShape(4.dp)).background(Color(0xCCD81B60))
                                                                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
                                                            ) { Text(vid.qualityBadge, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black) }
                                                        }
                                                        if (isWatched) {
                                                            Box(
                                                                modifier = Modifier.size(18.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.72f)),
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Icon(Icons.Rounded.CheckCircle, null, tint = SpotifyGreen, modifier = Modifier.size(13.dp))
                                                            }
                                                        }
                                                        if (bmCount > 0) {
                                                            Box(
                                                                modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = 4.dp, vertical = 1.dp)
                                                            ) {
                                                                Text("🔖$bmCount", color = SpotifyWhite, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                                                            }
                                                        }
                                                    }
                                                    if (isFav) {
                                                        Box(
                                                            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                                                                .size(22.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.65f)),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Icon(Icons.Rounded.Favorite, null, tint = Color(0xFFFF6B9E), modifier = Modifier.size(13.dp))
                                                        }
                                                    }
                                                    Box(
                                                        modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                                                            .clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.80f))
                                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                                    ) { Text(fmtVideoDuration(vid.durationMs), color = SpotifyWhite, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                                                }
                                                if (watchedFrac > 0f) {
                                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                                        LinearProgressIndicator(
                                                            progress = { watchedFrac },
                                                            modifier = Modifier.fillMaxWidth().height(3.dp),
                                                            color = SpotifyGreen,
                                                            trackColor = Color.White.copy(alpha = 0.14f)
                                                        )
                                                    }
                                                }
                                                Row(
                                                    modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 2.dp, top = 6.dp, bottom = 7.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(vid.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        Text("${vid.folderName} • ${vid.sizeMbLabel}", color = SpotifySubtle, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                    IconButton(onClick = { detailsVideo = vid }, modifier = Modifier.size(28.dp)) {
                                                        Icon(Icons.Rounded.MoreVert, "More", tint = SpotifySubtle, modifier = Modifier.size(16.dp))
                                                    }
                                                }
                                            }
                                        }
                                        if (row.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            } else {
                                items(filteredVideos, key = { "vlist_${it.id}" }) { vid ->
                                    val isFav = vid.id in extrasState.favoriteIds
                                    val isWatched = vid.id in extrasState.watchedIds
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 4.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(SpotifyDarkSurface)
                                            .spotifyPressClickable(pressedScale = 0.98f) {
                                                val idx = filteredVideos.indexOfFirst { it.id == vid.id }.coerceAtLeast(0)
                                                activeMovieState = Triple(filteredVideos, idx, null)
                                            }
                                            .padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(modifier = Modifier.width(106.dp).height(62.dp)) {
                                            DeviceVideoThumbnail(vid, Modifier.fillMaxSize())
                                            if (isWatched) {
                                                Icon(
                                                    Icons.Rounded.CheckCircle,
                                                    null,
                                                    tint = SpotifyGreen,
                                                    modifier = Modifier.align(Alignment.TopStart).padding(4.dp).size(15.dp)
                                                )
                                            }
                                            Box(
                                                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                                    .clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.80f))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            ) { Text(fmtVideoDuration(vid.durationMs), color = SpotifyWhite, fontSize = 9.5.sp, fontWeight = FontWeight.Bold) }
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(vid.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Spacer(Modifier.height(2.dp))
                                            val resTxt = if (vid.qualityBadge.isNotBlank()) " • ${vid.qualityBadge}" else ""
                                            Text("${vid.folderName} • ${vid.sizeMbLabel}$resTxt", color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1)
                                        }
                                        IconButton(
                                            onClick = { DeviceVideoExtrasStore.toggleFavorite(context, vid.id) },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                                "Favorite",
                                                tint = if (isFav) Color(0xFFFF6B9E) else SpotifySubtle,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        IconButton(onClick = { detailsVideo = vid }, modifier = Modifier.size(34.dp)) {
                                            Icon(Icons.Rounded.MoreVert, "Details", tint = SpotifySubtle, modifier = Modifier.size(19.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }

    // Dedicated Video Player Settings Sheet (accessible from the Video Menu header!)
    if (showVideoSettingsSheet) {
        DeviceVideoSettingsSheet(
            allFolders = allDiscoveredFolders,
            str = str,
            onFeedback = { vm.notifyStatus(it) },
            onDismiss = { showVideoSettingsSheet = false }
        )
    }

    // Video Details / Bookmarks / Technical Info Bottom Sheet
    detailsVideo?.let { vid ->
        val savedPos = progressMap[vid.id] ?: 0L
        val isFav = vid.id in extrasState.favoriteIds
        val isWatched = vid.id in extrasState.watchedIds
        val bookmarks = extrasState.bookmarksByVideo[vid.id].orEmpty()
        var techInfo by remember(vid.id) { mutableStateOf<VideoTechMetadata?>(null) }

        LaunchedEffect(vid.id) {
            techInfo = inspectVideoTechMetadata(context, vid)
        }

        ModalBottomSheet(
            onDismissRequest = { detailsVideo = null },
            containerColor = lgSheetBg(),
            contentColor = SpotifyWhite
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp)
            ) {
                Text(vid.title, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                val dims = if (vid.width > 0 && vid.height > 0) "${vid.width}×${vid.height} • " else ""
                Text("$dims${fmtVideoDuration(vid.durationMs)} • ${vid.sizeMbLabel} • ${vid.folderName}", color = SpotifySubtle, fontSize = 12.sp)

                techInfo?.let { ti ->
                    Spacer(Modifier.height(6.dp))
                    val fpsPart = if (ti.fps >= 10f) "${String.format("%.0f", ti.fps)} FPS • " else ""
                    val brPart = if (ti.bitrateMbps > 0.1f) "${String.format("%.1f", ti.bitrateMbps)} Mbps • " else ""
                    Text(
                        "${ti.mimeType} • $fpsPart$brPart${if (ti.width > 0) "${ti.width}×${ti.height}" else ""}".trimEnd(' ', '•'),
                        color = SpotifyGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 12.dp))

                if (savedPos >= 3_000L) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                            detailsVideo = null
                            val idx = filteredVideos.indexOfFirst { it.id == vid.id }.coerceAtLeast(0)
                            activeMovieState = Triple(filteredVideos, idx, savedPos)
                        }.padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("${str.t("המשך צפייה מ-", "Resume from ")}${fmtVideoDuration(savedPos)}", color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                        DeviceVideoProgressStore.savePosition(context, vid.id, 0L, vid.durationMs)
                        detailsVideo = null
                        val idx = filteredVideos.indexOfFirst { it.id == vid.id }.coerceAtLeast(0)
                        activeMovieState = Triple(filteredVideos, idx, 0L)
                    }.padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Replay, null, tint = SpotifyWhite, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(str.t("נגן מההתחלה", "Play from Beginning"), color = SpotifyWhite, fontWeight = FontWeight.Medium, fontSize = 14.5.sp)
                }

                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                        val added = DeviceVideoExtrasStore.toggleFavorite(context, vid.id)
                        vm.notifyStatus(
                            if (added) str.t("נוסף לסרטונים מועדפים", "Added to Favorite Videos")
                            else str.t("הוסר מסרטונים מועדפים", "Removed from Favorites")
                        )
                    }.padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        null,
                        tint = if (isFav) Color(0xFFFF6B9E) else SpotifyWhite,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (isFav) str.t("הסר מסרטונים מועדפים", "Remove from Favorites") else str.t("הוסף לסרטונים מועדפים", "Add to Favorites"),
                        color = SpotifyWhite,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.5.sp
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                        DeviceVideoExtrasStore.setWatched(context, vid.id, !isWatched)
                    }.padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        null,
                        tint = if (isWatched) SpotifyGreen else SpotifySubtle,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (isWatched) str.t("סמן כלא נצפה", "Mark as Unwatched") else str.t("סמן כנצפה", "Mark as Watched"),
                        color = SpotifyWhite,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.5.sp
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                        detailsVideo = null
                        runCatching {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "video/*"
                                putExtra(Intent.EXTRA_STREAM, vid.contentUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, str.t("שתף וידאו", "Share Video")))
                        }
                    }.padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Share, null, tint = SpotifyWhite, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(str.t("שתף קובץ וידאו", "Share Video File"), color = SpotifyWhite, fontWeight = FontWeight.Medium, fontSize = 14.5.sp)
                }

                if (bookmarks.isNotEmpty()) {
                    HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 10.dp))
                    Text(
                        str.t("סימניות שמורות בסרטון (${bookmarks.size}):", "Saved Scene Bookmarks (${bookmarks.size}):"),
                        color = SpotifyGreen,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    bookmarks.forEach { bm ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(SpotifyCard)
                                .clickable {
                                    detailsVideo = null
                                    val idx = filteredVideos.indexOfFirst { it.id == vid.id }.coerceAtLeast(0)
                                    activeMovieState = Triple(filteredVideos, idx, bm.positionMs)
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Bookmark, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${fmtVideoDuration(bm.positionMs)}  •  ${bm.label.ifBlank { str.t("רגע שמור", "Saved moment") }}",
                                color = SpotifyWhite,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(
                                onClick = { DeviceVideoExtrasStore.removeBookmark(context, vid.id, bm.id) },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, "Delete", tint = Color(0xFFFF8A80), modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full Dedicated Settings Sheet for the Device Video Player & Video Library Menu.
 */
@Composable
private fun DeviceVideoSettingsSheet(
    allFolders: List<String>,
    str: AppStrings,
    onFeedback: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isEn = str.isEn
    val prefs by DeviceVideoPlayerPrefsStore.prefs.collectAsState()

    LaunchedEffect(Unit) {
        DeviceVideoPlayerPrefsStore.ensureLoaded(context)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.size(36.dp).clip(CircleShape).background(Color(0xFF9C1F4D).copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Settings, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            str.t("הגדרות נגן הווידאו", "Video Player Settings"),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp
                        )
                        Text(
                            str.t("התאמה אישית לסרטים, מחוות, סאונד ותיקיות", "Customize movies, gestures, audio & folders"),
                            color = SpotifySubtle,
                            fontSize = 11.5.sp
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(str.t("סיום", "Done"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold)
                }
            }

            // 1. Playback & Behavior Card
            VideoSettingsSectionCard(str.t("השמעה והתנהגות", "Playback & Behavior")) {
                VideoSettingsSwitchRow(
                    title = str.t("מעבר אוטומטי לסרטון הבא", "Auto-Play Next Video"),
                    subtitle = str.t("ממשיך אוטומטית לסרטון הבא ברשימה בסיום", "Automatically starts next video in queue"),
                    checked = prefs.autoPlayNextVideo
                ) { v -> DeviceVideoPlayerPrefsStore.update(context) { it.copy(autoPlayNextVideo = v) } }

                VideoSettingsSwitchRow(
                    title = str.t("זכור נקודת צפייה אחרונה", "Resume From Last Position"),
                    subtitle = str.t("ממשיך סרטים מהשנייה המדויקת שבה עצרת", "Saves and resumes movies where you left off"),
                    checked = prefs.resumeFromLastPosition
                ) { v -> DeviceVideoPlayerPrefsStore.update(context) { it.copy(resumeFromLastPosition = v) } }

                Spacer(Modifier.height(6.dp))
                Text(str.t("מהירות ניגון ברירת מחדל:", "Default Playback Speed:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)) { spd ->
                        FilterChip(
                            selected = prefs.defaultPlaybackSpeed == spd,
                            onClick = { DeviceVideoPlayerPrefsStore.update(context) { it.copy(defaultPlaybackSpeed = spd) } },
                            label = { Text("${spd}x", fontSize = 11.5.sp) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text(str.t("קפיצה קצרה (כפתורים ולחיצה כפולה):", "Short Skip (Buttons & Double-Tap):"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(5, 10, 15, 30)) { sec ->
                        FilterChip(
                            selected = prefs.skipIntervalSec == sec,
                            onClick = { DeviceVideoPlayerPrefsStore.update(context) { it.copy(skipIntervalSec = sec) } },
                            label = { Text("±${sec}s", fontSize = 11.5.sp) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text(str.t("קפיצה ארוכה / דלג פתיח בסרגל התחתון:", "Long Skip / Intro Skip Button:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(15, 30, 60, 85)) { sec ->
                        val lbl = if (sec == 85) str.t("85s (פתיח)", "85s (Intro)") else "±${sec}s"
                        FilterChip(
                            selected = prefs.longSkipIntervalSec == sec,
                            onClick = { DeviceVideoPlayerPrefsStore.update(context) { it.copy(longSkipIntervalSec = sec) } },
                            label = { Text(lbl, fontSize = 11.5.sp) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text(str.t("כיוון מסך בפתיחת סרטון:", "Opening Screen Orientation:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(VideoStartOrientation.entries) { orient ->
                        FilterChip(
                            selected = prefs.startOrientation == orient,
                            onClick = { DeviceVideoPlayerPrefsStore.update(context) { it.copy(startOrientation = orient) } },
                            label = { Text(orient.label(isEn), fontSize = 11.5.sp) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text(str.t("מצב התאמת מסך ברירת מחדל:", "Default Screen Fit Mode:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                val fitLabels = listOf(str.t("אוטומטי", "Auto"), str.t("התאם", "Fit"), str.t("מלא מסך", "Zoom"), str.t("מתיחה", "Fill"))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(fitLabels.indices.toList()) { idx ->
                        FilterChip(
                            selected = prefs.defaultResizeModeIdx == idx,
                            onClick = { DeviceVideoPlayerPrefsStore.update(context) { it.copy(defaultResizeModeIdx = idx) } },
                            label = { Text(fitLabels[idx], fontSize = 11.5.sp) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text(str.t("הסתרת כפתורי נגן אוטומטית אחרי:", "Auto-Hide Controls After:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(2, 3, 4, 6, 8)) { sec ->
                        FilterChip(
                            selected = prefs.autoHideControlsSec == sec,
                            onClick = { DeviceVideoPlayerPrefsStore.update(context) { it.copy(autoHideControlsSec = sec) } },
                            label = { Text("${sec}s", fontSize = 11.5.sp) }
                        )
                    }
                }
            }

            // 2. Gestures & HUD Card
            VideoSettingsSectionCard(str.t("מחוות מגע ותצוגת HUD", "Touch Gestures & HUD")) {
                VideoSettingsSwitchRow(
                    title = str.t("החלקה לבהירות (שמאל) ועוצמה (ימין)", "Swipe Brightness (Left) & Volume (Right)"),
                    subtitle = "",
                    checked = prefs.enableSwipeBrightnessVolume
                ) { v -> DeviceVideoPlayerPrefsStore.update(context) { it.copy(enableSwipeBrightnessVolume = v) } }

                VideoSettingsSwitchRow(
                    title = str.t("החלקה אופקית להרצה על ציר הזמן", "Horizontal Swipe to Seek Timeline"),
                    subtitle = "",
                    checked = prefs.enableSwipeHorizontalSeek
                ) { v -> DeviceVideoPlayerPrefsStore.update(context) { it.copy(enableSwipeHorizontalSeek = v) } }

                VideoSettingsSwitchRow(
                    title = str.t("לחיצה כפולה בצדדים לדילוג ±${prefs.skipIntervalSec}s", "Double-Tap Sides to Skip ±${prefs.skipIntervalSec}s"),
                    subtitle = "",
                    checked = prefs.enableDoubleTapSkip
                ) { v -> DeviceVideoPlayerPrefsStore.update(context) { it.copy(enableDoubleTapSkip = v) } }

                VideoSettingsSwitchRow(
                    title = str.t("לחיצה ארוכה להאצה מהירה", "Press & Hold for Speed Boost"),
                    subtitle = str.t("מאיץ כל עוד האצבע לחוצה על המסך", "Accelerates playback while holding finger on screen"),
                    checked = prefs.enableHoldSpeedBoost
                ) { v -> DeviceVideoPlayerPrefsStore.update(context) { it.copy(enableHoldSpeedBoost = v) } }

                if (prefs.enableHoldSpeedBoost) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(1.5f, 2.0f, 2.5f, 3.0f)) { mult ->
                            FilterChip(
                                selected = prefs.holdSpeedMultiplier == mult,
                                onClick = { DeviceVideoPlayerPrefsStore.update(context) { it.copy(holdSpeedMultiplier = mult) } },
                                label = { Text("${mult}x", fontSize = 11.5.sp) }
                            )
                        }
                    }
                }

                VideoSettingsSwitchRow(
                    title = str.t("צביטה לזום והזזה (עד 4.0x)", "Pinch-to-Zoom & Pan (up to 4.0x)"),
                    subtitle = "",
                    checked = prefs.enablePinchToZoom
                ) { v -> DeviceVideoPlayerPrefsStore.update(context) { it.copy(enablePinchToZoom = v) } }

                VideoSettingsSwitchRow(
                    title = str.t("הצג שעה ואחוז סוללה ב-HUD", "Show Live Clock & Battery in HUD"),
                    subtitle = str.t("מוצג בראש המסך כשכפתורי הנגן גלויים", "Shown in top HUD bar while controls are visible"),
                    checked = prefs.showClockAndBatteryInHud
                ) { v -> DeviceVideoPlayerPrefsStore.update(context) { it.copy(showClockAndBatteryInHud = v) } }

                VideoSettingsSwitchRow(
                    title = str.t("הצג זמן נותר (-MM:SS) במקום זמן כולל", "Show Remaining Time (-MM:SS)"),
                    subtitle = str.t("ניתן גם ללחוץ על הזמן בתוך הנגן להחלפה", "Tap the time text inside the player to toggle anytime"),
                    checked = prefs.showRemainingTime
                ) { v -> DeviceVideoPlayerPrefsStore.update(context) { it.copy(showRemainingTime = v) } }

                VideoSettingsSwitchRow(
                    title = str.t("השאר מסך דולק גם בזמן השהיה", "Keep Screen Awake While Paused"),
                    subtitle = "",
                    checked = prefs.keepScreenAwakeWhilePaused
                ) { v -> DeviceVideoPlayerPrefsStore.update(context) { it.copy(keepScreenAwakeWhilePaused = v) } }
            }

            // 3. Video Picture & Audio Defaults Card
            VideoSettingsSectionCard(str.t("תמונה, בהירות וסאונד קולנועי", "Picture, Brightness & Cinema Audio")) {
                VideoSettingsSwitchRow(
                    title = str.t("זכור בהירות אחרונה של נגן הווידאו", "Remember Last Video Brightness"),
                    subtitle = "",
                    checked = prefs.rememberLastBrightness
                ) { v -> DeviceVideoPlayerPrefsStore.update(context) { it.copy(rememberLastBrightness = v) } }

                VideoSettingsSwitchRow(
                    title = str.t("מצב דיאלוג ברור (Voice Clarity)", "Clear Dialogue Mode (Voice Clarity)"),
                    subtitle = str.t("מחדד קולות דיבור בסרטים עם פס קול שקט", "Boosts vocal frequencies for quiet movie dialogue"),
                    checked = prefs.clearDialogueBoost
                ) { v -> DeviceVideoPlayerPrefsStore.update(context) { it.copy(clearDialogueBoost = v) } }

                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(str.t("הגברת שמע ברירת מחדל:", "Default Audio Boost:"), color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (prefs.defaultAudioBoostDb > 0) "+${prefs.defaultAudioBoostDb} dB" else str.t("כבוי", "OFF"), color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
                Slider(
                    value = prefs.defaultAudioBoostDb.toFloat(),
                    onValueChange = { nv -> DeviceVideoPlayerPrefsStore.update(context) { it.copy(defaultAudioBoostDb = nv.toInt()) } },
                    valueRange = 0f..15f,
                    steps = 14,
                    colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
                )

                Text(str.t("פרופיל תמונה ברירת מחדל:", "Default Picture Preset:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(VideoPicturePreset.entries) { preset ->
                        FilterChip(
                            selected = prefs.defaultPicturePreset == preset,
                            onClick = { DeviceVideoPlayerPrefsStore.update(context) { it.copy(defaultPicturePreset = preset) } },
                            label = { Text(preset.label(isEn), fontSize = 11.5.sp) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(str.t("עמעום מסך לילה ברירת מחדל:", "Default Night Screen Dim:"), color = SpotifySubtle, fontSize = 12.sp)
                    Text("${(prefs.defaultExtraDimAlpha * 100).toInt()}%", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                Slider(
                    value = prefs.defaultExtraDimAlpha,
                    onValueChange = { nv -> DeviceVideoPlayerPrefsStore.update(context) { it.copy(defaultExtraDimAlpha = nv) } },
                    valueRange = 0f..0.55f,
                    colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
                )
            }

            // 4. Video Library Display & Hidden Folders Card
            VideoSettingsSectionCard(str.t("ספריית הווידאו וסינון תיקיות", "Video Library & Folder Filtering")) {
                Text(str.t("אורך מינימלי להצגת סרטון (סינון קליפים קצרצרים):", "Minimum Video Length Filter:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(1 to str.t("הכל (1s+)", "All (1s+)"), 5 to "5s+", 15 to "15s+", 60 to "60s+")) { (sec, lbl) ->
                        FilterChip(
                            selected = prefs.minDurationFilterSec == sec,
                            onClick = { DeviceVideoPlayerPrefsStore.update(context) { it.copy(minDurationFilterSec = sec) } },
                            label = { Text(lbl, fontSize = 11.5.sp) }
                        )
                    }
                }

                VideoSettingsSwitchRow(str.t("הצג מדף 'המשך צפייה'", "Show 'Continue Watching' Shelf"), "", prefs.showContinueWatchingShelf) { v ->
                    DeviceVideoPlayerPrefsStore.update(context) { it.copy(showContinueWatchingShelf = v) }
                }
                VideoSettingsSwitchRow(str.t("הצג מדף 'סרטונים מועדפים'", "Show 'Favorite Videos' Shelf"), "", prefs.showFavoritesShelf) { v ->
                    DeviceVideoPlayerPrefsStore.update(context) { it.copy(showFavoritesShelf = v) }
                }
                VideoSettingsSwitchRow(str.t("הצג מדף 'סרטים ומסך קולנוע'", "Show 'Movies & Long Videos' Shelf"), "", prefs.showMoviesShelf) { v ->
                    DeviceVideoPlayerPrefsStore.update(context) { it.copy(showMoviesShelf = v) }
                }

                if (allFolders.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        str.t("הסתר תיקיות לא רצויות (לחץ להסתרה / הצגה):", "Hide Unwanted Folders (Tap to hide/show):"),
                        color = SpotifySubtle,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(allFolders, key = { "hf_$it" }) { folder ->
                            val isHidden = folder in prefs.hiddenFolders
                            FilterChip(
                                selected = isHidden,
                                onClick = { DeviceVideoPlayerPrefsStore.toggleHiddenFolder(context, folder) },
                                leadingIcon = {
                                    Icon(
                                        if (isHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Folder,
                                        null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                label = { Text(folder, fontSize = 11.5.sp) }
                            )
                        }
                    }
                }
            }

            // 5. Data Management & Reset Card
            VideoSettingsSectionCard(str.t("ניהול היסטוריה ואיפוס", "History & Reset")) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            DeviceVideoProgressStore.clearAll(context)
                            onFeedback(str.t("היסטוריית 'המשך צפייה' נוקתה", "'Continue Watching' history cleared"))
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, SpotifyCard),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(str.t("נקה המשך צפייה", "Clear Progress"), color = SpotifyWhite, fontSize = 11.5.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            DeviceVideoExtrasStore.clearAllWatched(context)
                            onFeedback(str.t("סימוני 'נצפה' אופסו", "Watched badges cleared"))
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, SpotifyCard),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(str.t("אפס 'נצפה'", "Clear Watched"), color = SpotifyWhite, fontSize = 11.5.sp, maxLines = 1)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            DeviceVideoExtrasStore.clearAllFavorites(context)
                            DeviceVideoExtrasStore.clearAllBookmarks(context)
                            onFeedback(str.t("מועדפים וסימניות וידאו נוקו", "Video favorites & bookmarks cleared"))
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, SpotifyCard),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(str.t("נקה מועדפים/סימניות", "Clear Favs/Marks"), color = SpotifyWhite, fontSize = 11.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            DeviceVideoPlayerPrefsStore.resetToDefaults(context)
                            onFeedback(str.t("הגדרות נגן הווידאו אופסו לברירת מחדל", "Video player settings reset to defaults"))
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, Color(0xFFFF6B6B).copy(alpha = 0.7f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.RestartAlt, null, tint = Color(0xFFFF8A80), modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(str.t("איפוס הגדרות", "Reset Defaults"), color = Color(0xFFFF8A80), fontSize = 11.5.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoSettingsSectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val lg = LocalLiquidGlass.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 18.dp else 14.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun VideoSettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) {
                Text(subtitle, color = SpotifySubtle, fontSize = 11.sp)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
        )
    }
}

/**
 * Full-Featured Local Movie & Video Player Dialog (public compatibility wrapper).
 */
@Composable
fun DeviceMoviePlayerDialog(
    videos: List<DeviceVideoItem>,
    startIndex: Int,
    str: AppStrings,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    if (videos.isEmpty()) return
    var isScreenLocked by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = { if (!isScreenLocked) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = !isScreenLocked,
            dismissOnClickOutside = false
        )
    ) {
        ConfigureEdgeToEdgeDialogWindow(immersiveCinema = true)
        DeviceMoviePlayerContent(
            videos = videos,
            startIndex = startIndex,
            initialOverridePositionMs = null,
            allDiscoveredFolders = videos.map { it.folderName }.distinct().sorted(),
            str = str,
            vm = vm,
            onScreenLockChanged = { isScreenLocked = it },
            onDismiss = onDismiss
        )
    }
}

private suspend fun captureAndSaveVideoFrameSnapshot(
    context: Context,
    videoUri: Uri,
    videoTitle: String,
    positionMs: Long
): Boolean = withContext(Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, videoUri)
        val bmp = retriever.getFrameAtTime(
            positionMs.coerceAtLeast(0L) * 1000L,
            MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        ) ?: return@withContext false

        val safeTitle = videoTitle.replace(Regex("[^a-zA-Z0-9א-ת_-]"), "_").take(28).ifBlank { "video" }
        val fileName = "Sonify_${safeTitle}_${System.currentTimeMillis() / 1000L}.jpg"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/OmniBeat")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
        resolver.openOutputStream(uri)?.use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 94, out)
        } ?: return@withContext false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        }
        true
    } catch (_: Throwable) {
        false
    } finally {
        runCatching { retriever.release() }
    }
}

private fun readBatteryPercent(context: Context): Int? {
    return runCatching {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        if (pct in 0..100) pct else null
    }.getOrNull()
}

@Composable
private fun DeviceMoviePlayerContent(
    videos: List<DeviceVideoItem>,
    startIndex: Int,
    initialOverridePositionMs: Long? = null,
    allDiscoveredFolders: List<String> = emptyList(),
    str: AppStrings,
    vm: AppViewModel,
    onScreenLockChanged: (Boolean) -> Unit = {},
    onDismiss: () -> Unit
) {
    if (videos.isEmpty()) return
    val context = LocalContext.current
    val activity = context as? Activity
    val rootView = LocalView.current
    val scope = rememberCoroutineScope()
    val isEn = str.isEn

    val initialPrefs = remember { DeviceVideoPlayerPrefsStore.ensureLoaded(context) }
    val videoPrefs by DeviceVideoPlayerPrefsStore.prefs.collectAsState()
    val extrasState by DeviceVideoExtrasStore.state.collectAsState()

    var currentIdx by remember(videos, startIndex) { mutableIntStateOf(startIndex.coerceIn(0, videos.lastIndex)) }
    val currentVideo = videos.getOrElse(currentIdx) { videos.first() }
    var pendingOverridePosMs by remember(videos, startIndex, initialOverridePositionMs) { mutableStateOf(initialOverridePositionMs) }

    val moviePlayer = remember {
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        ExoPlayer.Builder(context.applicationContext)
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(false) }
    var positionMs by remember(currentVideo.id) { mutableLongStateOf(0L) }
    var durationMs by remember(currentVideo.id) { mutableLongStateOf(currentVideo.durationMs.coerceAtLeast(1L)) }
    var isScrubbing by remember(currentVideo.id) { mutableStateOf(false) }
    var scrubFrac by remember(currentVideo.id) { mutableFloatStateOf(0f) }

    var decodedVideoW by remember(currentVideo.id) { mutableIntStateOf(currentVideo.width.coerceAtLeast(0)) }
    var decodedVideoH by remember(currentVideo.id) { mutableIntStateOf(currentVideo.height.coerceAtLeast(0)) }
    var currentTracksSnapshot by remember(currentVideo.id) { mutableStateOf<Tracks>(Tracks.EMPTY) }

    var showControls by remember { mutableStateOf(true) }
    var controlsTouchTick by remember { mutableIntStateOf(0) }
    var isScreenLocked by remember { mutableStateOf(false) }
    var orientationMode by remember {
        mutableStateOf(
            when (initialPrefs.startOrientation) {
                VideoStartOrientation.LANDSCAPE -> 1
                VideoStartOrientation.PORTRAIT -> 2
                VideoStartOrientation.DEVICE_SENSOR -> 0
                VideoStartOrientation.AUTO_BY_VIDEO -> if (currentVideo.width >= currentVideo.height) 1 else 2
            }
        )
    }

    // 0=AUTO SMART FIT, 1=FIT, 2=ZOOM, 3=FILL
    var resizeModeIdx by remember { mutableIntStateOf(initialPrefs.defaultResizeModeIdx) }
    var playbackSpeed by remember { mutableFloatStateOf(initialPrefs.defaultPlaybackSpeed) }
    var isHoldBoostActive by remember { mutableStateOf(false) }
    var skipFeedbackText by remember { mutableStateOf<String?>(null) }

    // Pro Cinema Features state (initialized from DeviceVideoPlayerPrefsStore!)
    var repeatCurrentVideo by remember { mutableStateOf(false) }
    var loopPointAMs by remember(currentVideo.id) { mutableStateOf<Long?>(null) }
    var loopPointBMs by remember(currentVideo.id) { mutableStateOf<Long?>(null) }
    var isMuted by remember { mutableStateOf(false) }
    var audioBoostDb by remember { mutableIntStateOf(initialPrefs.defaultAudioBoostDb) }
    var clearDialogueOn by remember { mutableStateOf(initialPrefs.clearDialogueBoost) }
    var isMirrorFlipped by remember { mutableStateOf(false) }
    var picturePreset by remember { mutableStateOf(initialPrefs.defaultPicturePreset) }
    var extraDimAlpha by remember { mutableFloatStateOf(initialPrefs.defaultExtraDimAlpha) }
    var showRemainingTime by remember { mutableStateOf(initialPrefs.showRemainingTime) }
    var videoZoomScale by remember(currentVideo.id) { mutableFloatStateOf(1f) }
    var videoPanX by remember(currentVideo.id) { mutableFloatStateOf(0f) }
    var videoPanY by remember(currentVideo.id) { mutableFloatStateOf(0f) }

    // Cinema Sleep Timer state
    var sleepTimerEndOfVideo by remember { mutableStateOf(false) }
    var sleepTimerSecLeft by remember { mutableStateOf<Int?>(null) }

    // Sheets
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var showProToolsSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var showAudioTracksSheet by remember { mutableStateOf(false) }
    var showPlayerSettingsSheet by remember { mutableStateOf(false) }
    var isCapturingSnapshot by remember { mutableStateOf(false) }

    // Live Clock & Battery HUD
    var liveClockStr by remember { mutableStateOf(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())) }
    var liveBatteryPct by remember { mutableStateOf(readBatteryPercent(context)) }
    LaunchedEffect(videoPrefs.showClockAndBatteryInHud) {
        if (!videoPrefs.showClockAndBatteryInHud) return@LaunchedEffect
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (isActive) {
            liveClockStr = fmt.format(Date())
            liveBatteryPct = readBatteryPercent(context)
            delay(20_000L)
        }
    }

    // OEM-proof Dialog screen coordinates
    var rootBoxX by remember { mutableIntStateOf(0) }
    var rootBoxY by remember { mutableIntStateOf(0) }
    var rootBoxW by remember { mutableIntStateOf(0) }
    var rootBoxH by remember { mutableIntStateOf(0) }
    val safePad = rememberDialogSafePadding(rootBoxX, rootBoxY, rootBoxW, rootBoxH, immersiveCinema = true)

    LaunchedEffect(isScreenLocked) {
        onScreenLockChanged(isScreenLocked)
    }

    // Sync live settings changes made inside the player's own Settings sheet
    LaunchedEffect(videoPrefs.showRemainingTime) { showRemainingTime = videoPrefs.showRemainingTime }
    LaunchedEffect(videoPrefs.clearDialogueBoost) { clearDialogueOn = videoPrefs.clearDialogueBoost }
    LaunchedEffect(videoPrefs.defaultPicturePreset) { picturePreset = videoPrefs.defaultPicturePreset }

    // Subtitle (.srt / .vtt) state
    var subtitleCues by remember(currentVideo.id) { mutableStateOf<List<LocalSubtitleCue>>(emptyList()) }
    var subtitleFileName by remember(currentVideo.id) { mutableStateOf("") }
    var subtitleConfig by remember { mutableStateOf(SubtitleDisplayConfig()) }

    // Swipe gesture HUD
    var gestureHudLabel by remember { mutableStateOf<String?>(null) }
    var gestureHudFrac by remember { mutableStateOf<Float?>(null) }
    var brightnessFrac by remember {
        val savedB = if (initialPrefs.rememberLastBrightness && initialPrefs.savedBrightness in 0.05f..1f) initialPrefs.savedBrightness else -1f
        val cur = activity?.window?.attributes?.screenBrightness ?: -1f
        mutableFloatStateOf(
            when {
                savedB > 0f -> savedB
                cur in 0.05f..1f -> cur
                else -> 0.55f
            }
        )
    }
    var volumeFrac by remember { mutableFloatStateOf(vm.audioEngine.getSystemVolumeFraction()) }
    var swipeSeekTargetMs by remember { mutableLongStateOf(-1L) }

    // Apply saved brightness on open if enabled
    LaunchedEffect(Unit) {
        if (initialPrefs.rememberLastBrightness && initialPrefs.savedBrightness in 0.05f..1f) {
            runCatching {
                val lp = activity?.window?.attributes
                if (lp != null) {
                    lp.screenBrightness = initialPrefs.savedBrightness
                    activity.window.attributes = lp
                }
            }
        }
    }

    // Keep screen awake dynamically based on playback & keepScreenAwakeWhilePaused setting
    LaunchedEffect(isPlaying, videoPrefs.keepScreenAwakeWhilePaused) {
        if (isPlaying || videoPrefs.keepScreenAwakeWhilePaused) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // LoudnessEnhancer Audio Boost (0..+15 dB) + Clear Dialogue Voice EQ
    val loudnessEnhancer = remember { mutableStateOf<LoudnessEnhancer?>(null) }
    val dialogueEq = remember { mutableStateOf<Equalizer?>(null) }

    LaunchedEffect(audioBoostDb, clearDialogueOn, moviePlayer.audioSessionId) {
        val sessionId = moviePlayer.audioSessionId
        if (sessionId > 0) {
            runCatching {
                val effectiveGainMb = (audioBoostDb * 100) + if (clearDialogueOn) 250 else 0
                if (effectiveGainMb > 0) {
                    val le = loudnessEnhancer.value ?: LoudnessEnhancer(sessionId).also { loudnessEnhancer.value = it }
                    le.setTargetGain(effectiveGainMb.coerceAtMost(1600))
                    le.enabled = true
                } else {
                    loudnessEnhancer.value?.enabled = false
                }
            }
            runCatching {
                if (clearDialogueOn) {
                    val eq = dialogueEq.value ?: Equalizer(0, sessionId).also { dialogueEq.value = it }
                    val bands = eq.numberOfBands.toInt()
                    val maxLvl = eq.bandLevelRange.getOrElse(1) { 1500.toShort() }.toInt()
                    for (b in 0 until bands) {
                        val centerHz = eq.getCenterFreq(b.toShort()) / 1000
                        val targetMb = when {
                            centerHz < 160 -> -200
                            centerHz in 800..4200 -> minOf(450, maxLvl)
                            centerHz > 8000 -> 150
                            else -> 0
                        }
                        eq.setBandLevel(b.toShort(), targetMb.toShort())
                    }
                    eq.enabled = true
                } else {
                    dialogueEq.value?.enabled = false
                }
            }
        }
    }

    LaunchedEffect(isMuted) {
        moviePlayer.volume = if (isMuted) 0f else 1f
    }

    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val cues = LocalSubtitleParser.loadFromUri(context, uri)
                if (cues.isNotEmpty()) {
                    var name = ""
                    runCatching {
                        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                            if (c.moveToFirst()) name = c.getString(0).orEmpty()
                        }
                    }
                    subtitleCues = cues
                    subtitleFileName = name.ifBlank { "Subtitles" }
                    subtitleConfig = subtitleConfig.copy(enabled = true)
                    vm.notifyStatus(str.t("נטענו ${cues.size} שורות כתוביות!", "Loaded ${cues.size} subtitle cues!"))
                } else {
                    vm.notifyStatus(str.t("לא נמצאו כתוביות תקינות בקובץ (.srt / .vtt)", "No valid .srt / .vtt subtitles found"))
                }
            }
        }
    }

    val resizeModeLabels = listOf(
        str.t("אוטומטי", "Auto"),
        str.t("התאם", "Fit"),
        str.t("מלא מסך", "Zoom"),
        str.t("מתיחה", "Fill")
    )

    val latestRepeatCurrent by rememberUpdatedState(repeatCurrentVideo)
    val latestAutoPlayNext by rememberUpdatedState(videoPrefs.autoPlayNextVideo)
    val latestSleepEndOfVideo by rememberUpdatedState(sleepTimerEndOfVideo)

    DisposableEffect(Unit) {
        if (vm.uiState.value.isPlaying) {
            vm.setPlayingExplicit(false)
        }
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    decodedVideoW = videoSize.width
                    decodedVideoH = videoSize.height
                }
            }
            override fun onTracksChanged(tracks: Tracks) {
                currentTracksSnapshot = tracks
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    val d = moviePlayer.duration
                    if (d > 0L) durationMs = d
                    currentTracksSnapshot = moviePlayer.currentTracks
                }
                if (playbackState == Player.STATE_ENDED) {
                    DeviceVideoProgressStore.savePosition(context, currentVideo.id, durationMs, durationMs)
                    when {
                        latestSleepEndOfVideo -> {
                            sleepTimerEndOfVideo = false
                            moviePlayer.pause()
                            showControls = true
                            vm.notifyStatus(str.t("טיימר שינה עצר את הסרטון בסיומו", "Sleep timer paused at end of video"))
                        }
                        latestRepeatCurrent -> {
                            moviePlayer.seekTo(0L)
                            moviePlayer.play()
                        }
                        latestAutoPlayNext && currentIdx + 1 < videos.size -> {
                            currentIdx++
                        }
                        else -> {
                            showControls = true
                        }
                    }
                }
            }
        }
        moviePlayer.addListener(listener)
        onDispose {
            onScreenLockChanged(false)
            runCatching { loudnessEnhancer.value?.release() }
            loudnessEnhancer.value = null
            runCatching { dialogueEq.value?.release() }
            dialogueEq.value = null
            runCatching {
                if (DeviceVideoPlayerPrefsStore.ensureLoaded(context).resumeFromLastPosition) {
                    DeviceVideoProgressStore.savePosition(
                        context,
                        currentVideo.id,
                        moviePlayer.currentPosition,
                        moviePlayer.duration.coerceAtLeast(currentVideo.durationMs)
                    )
                }
            }
            moviePlayer.removeListener(listener)
            moviePlayer.release()
            runCatching {
                val lp = activity?.window?.attributes
                if (lp != null) {
                    lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    activity.window.attributes = lp
                }
            }
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    LaunchedEffect(orientationMode) {
        activity?.requestedOrientation = when (orientationMode) {
            1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            2 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
    }

    // Load video & restore saved resume position or bookmark jump position
    LaunchedEffect(currentVideo.id) {
        val overridePos = pendingOverridePosMs
        pendingOverridePosMs = null
        val saved = if (videoPrefs.resumeFromLastPosition) {
            DeviceVideoProgressStore.ensureLoaded(context)[currentVideo.id] ?: 0L
        } else 0L

        moviePlayer.setMediaItem(MediaItem.fromUri(currentVideo.contentUri))
        moviePlayer.prepare()

        val startTarget = when {
            overridePos != null -> overridePos.coerceIn(0L, currentVideo.durationMs.coerceAtLeast(1L))
            saved in 3_000L until (currentVideo.durationMs - 5_000L).coerceAtLeast(4_000L) -> saved
            else -> 0L
        }
        if (startTarget > 0L) {
            moviePlayer.seekTo(startTarget)
            positionMs = startTarget
        } else {
            positionMs = 0L
        }
        moviePlayer.playbackParameters = PlaybackParameters(playbackSpeed)
        moviePlayer.volume = if (isMuted) 0f else 1f
        moviePlayer.playWhenReady = true
    }

    // Live position ticker + A-B loop enforcement + periodic resume save
    LaunchedEffect(currentVideo.id, loopPointAMs, loopPointBMs, videoPrefs.resumeFromLastPosition) {
        var tick = 0
        while (isActive) {
            val cur = moviePlayer.currentPosition.coerceAtLeast(0L)
            val dur = moviePlayer.duration.takeIf { it > 0L } ?: currentVideo.durationMs.coerceAtLeast(1L)
            if (!isScrubbing && swipeSeekTargetMs < 0L) positionMs = cur
            durationMs = dur

            val a = loopPointAMs
            val b = loopPointBMs
            if (a != null && b != null && b > a + 500L && cur >= b && !isScrubbing) {
                moviePlayer.seekTo(a)
                positionMs = a
            }

            tick++
            if (tick % 10 == 0 && cur > 0L && videoPrefs.resumeFromLastPosition) {
                DeviceVideoProgressStore.savePosition(context, currentVideo.id, cur, dur)
            }
            delay(220L)
        }
    }

    // Cinema Sleep Timer countdown
    LaunchedEffect(sleepTimerSecLeft) {
        val rem = sleepTimerSecLeft ?: return@LaunchedEffect
        if (rem <= 0) {
            sleepTimerSecLeft = null
            moviePlayer.pause()
            DeviceVideoProgressStore.savePosition(context, currentVideo.id, moviePlayer.currentPosition, durationMs)
            showControls = true
            vm.notifyStatus(str.t("טיימר השינה עצר את הנגן", "Sleep timer paused video playback"))
        } else {
            delay(1_000L)
            sleepTimerSecLeft = rem - 1
        }
    }

    val anySheetOpen = showSubtitleSheet || showProToolsSheet || showQueueSheet ||
        showBookmarksSheet || showAudioTracksSheet || showPlayerSettingsSheet

    // Auto-hide controls after user's configured duration while playing
    LaunchedEffect(showControls, controlsTouchTick, isPlaying, isScrubbing, anySheetOpen, videoPrefs.autoHideControlsSec) {
        if (showControls && isPlaying && !isScrubbing && !anySheetOpen) {
            delay(videoPrefs.autoHideControlsSec.coerceIn(2, 10) * 1000L)
            showControls = false
        }
    }

    LaunchedEffect(skipFeedbackText) {
        if (skipFeedbackText != null) {
            delay(750L)
            skipFeedbackText = null
        }
    }

    fun jumpBy(deltaMs: Long) {
        val target = (moviePlayer.currentPosition + deltaMs).coerceIn(0L, durationMs)
        moviePlayer.seekTo(target)
        positionMs = target
        val sec = (deltaMs / 1000L).toInt()
        skipFeedbackText = if (sec == 0) {
            if (deltaMs > 0) "+1f" else "-1f"
        } else if (sec > 0) "+${sec}s" else "${sec}s"
        controlsTouchTick++
    }

    fun switchToBackgroundAudioOnly() {
        val curPos = moviePlayer.currentPosition.coerceAtLeast(0L)
        val effDur = moviePlayer.duration.takeIf { it > 0L } ?: currentVideo.durationMs
        DeviceVideoProgressStore.savePosition(context, currentVideo.id, curPos, effDur)
        val audioTrack = Track(
            id = "local_vid_audio_${currentVideo.id}",
            title = currentVideo.title,
            artist = currentVideo.folderName,
            album = str.t("אודיו מתוך וידאו", "Video Background Audio"),
            artworkUrl = "",
            durationMs = effDur,
            source = StreamSource.LOCAL,
            localUri = currentVideo.contentUri.toString()
        )
        moviePlayer.pause()
        vm.playTrack(audioTrack, listOf(audioTrack), startAtMs = curPos, autoPlay = true)
        vm.notifyStatus(str.t("ממשיך להשמיע אודיו ברקע (ניתן לכבות מסך)", "Continuing audio in background (screen-off ready)"))
        onDismiss()
    }

    fun tryEnterPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
            val entered = runCatching {
                val ratioW = decodedVideoW.takeIf { it > 0 } ?: 16
                val ratioH = decodedVideoH.takeIf { it > 0 } ?: 9
                val clampedRatio = Rational(ratioW, ratioH).let { r ->
                    val f = r.toFloat()
                    when {
                        f > 2.35f -> Rational(235, 100)
                        f < 0.45f -> Rational(45, 100)
                        else -> r
                    }
                }
                val params = PictureInPictureParams.Builder().setAspectRatio(clampedRatio).build()
                activity.enterPictureInPictureMode(params)
            }.getOrDefault(false)
            if (!entered) {
                vm.notifyStatus(str.t("PiP לא מופעל במניפסט — עובר לניגון אודיו ברקע", "PiP not declared in Manifest — switching to background audio"))
                switchToBackgroundAudioOnly()
            }
        } else {
            switchToBackgroundAudioOnly()
        }
    }

    fun takeVideoSnapshot() {
        if (isCapturingSnapshot) return
        isCapturingSnapshot = true
        val posNow = moviePlayer.currentPosition.coerceAtLeast(0L)
        scope.launch {
            val ok = captureAndSaveVideoFrameSnapshot(context, currentVideo.contentUri, currentVideo.title, posNow)
            isCapturingSnapshot = false
            vm.notifyStatus(
                if (ok) str.t("הפריים נשמר בגלריה (Pictures/OmniBeat)!", "Frame saved to Gallery (Pictures/OmniBeat)!")
                else str.t("לא ניתן לשמור צילום מהווידאו הזה", "Could not capture frame from this video")
            )
        }
    }

    val activeSubtitleText = remember(subtitleCues, positionMs, subtitleConfig.offsetMs, subtitleConfig.enabled) {
        if (subtitleConfig.enabled) LocalSubtitleParser.findActiveCue(subtitleCues, positionMs, subtitleConfig.offsetMs) else null
    }

    val screenRatio = if (rootBoxW > 0 && rootBoxH > 0) rootBoxW.toFloat() / rootBoxH.toFloat() else (if (orientationMode == 1) 16f / 9f else 9f / 16f)
    val videoRatio = if (decodedVideoW > 0 && decodedVideoH > 0) decodedVideoW.toFloat() / decodedVideoH.toFloat() else 16f / 9f
    val autoSmartResizeMode = remember(screenRatio, videoRatio) {
        val ratioDiff = kotlin.math.abs(videoRatio - screenRatio) / maxOf(videoRatio, screenRatio).coerceAtLeast(0.01f)
        if (ratioDiff <= 0.20f) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    val effectiveResizeMode = when (resizeModeIdx) {
        0 -> autoSmartResizeMode
        1 -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        2 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        else -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    }
    val activeResizeChipLabel = if (resizeModeIdx == 0) {
        val sub = if (autoSmartResizeMode == AspectRatioFrameLayout.RESIZE_MODE_ZOOM) str.t("מלא", "Fill") else str.t("התאם", "Fit")
        "${str.t("אוטו", "Auto")} • $sub"
    } else {
        resizeModeLabels[resizeModeIdx]
    }

    val isCurrentFav = currentVideo.id in extrasState.favoriteIds
    val currentBookmarks = extrasState.bookmarksByVideo[currentVideo.id].orEmpty()
    val embeddedAudioCount = remember(currentTracksSnapshot) {
        currentTracksSnapshot.groups.count { it.type == C.TRACK_TYPE_AUDIO }
    }
    val embeddedSubCount = remember(currentTracksSnapshot) {
        currentTracksSnapshot.groups.count { it.type == C.TRACK_TYPE_TEXT }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                val loc = IntArray(2)
                rootView.getLocationOnScreen(loc)
                rootBoxX = loc[0]
                rootBoxY = loc[1]
                rootBoxW = coords.size.width
                rootBoxH = coords.size.height
            }
            .background(Color.Black)
            .pointerInput(
                isScreenLocked,
                playbackSpeed,
                videoPrefs.enableDoubleTapSkip,
                videoPrefs.skipIntervalSec,
                videoPrefs.enableHoldSpeedBoost,
                videoPrefs.holdSpeedMultiplier
            ) {
                detectTapGestures(
                    onTap = {
                        showControls = !showControls
                        controlsTouchTick++
                    },
                    onDoubleTap = { offset ->
                        if (!isScreenLocked && videoPrefs.enableDoubleTapSkip) {
                            val skipMs = videoPrefs.skipIntervalSec * 1000L
                            val isLeftHalf = offset.x < size.width / 2f
                            if (isLeftHalf) jumpBy(-skipMs) else jumpBy(skipMs)
                        }
                    },
                    onPress = {
                        val holdJob = scope.launch {
                            delay(380L)
                            if (!isScreenLocked && videoPrefs.enableHoldSpeedBoost && moviePlayer.isPlaying) {
                                isHoldBoostActive = true
                                moviePlayer.playbackParameters = PlaybackParameters(videoPrefs.holdSpeedMultiplier)
                            }
                        }
                        tryAwaitRelease()
                        holdJob.cancel()
                        if (isHoldBoostActive) {
                            isHoldBoostActive = false
                            moviePlayer.playbackParameters = PlaybackParameters(playbackSpeed)
                        }
                    }
                )
            }
            .pointerInput(
                isScreenLocked,
                currentVideo.id,
                videoPrefs.enablePinchToZoom,
                videoPrefs.enableSwipeBrightnessVolume,
                videoPrefs.enableSwipeHorizontalSeek
            ) {
                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                    if (isScreenLocked) return@awaitEachGesture
                    var mode = 0 // 0=undecided, 1=brightness, 2=volume, 3=seek, 4=pinchZoom, 5=zoomedPan
                    val startX = firstDown.position.x
                    val startY = firstDown.position.y
                    var lastPos = firstDown.position
                    var totalDx = 0f
                    val startPosAtDrag = moviePlayer.currentPosition.coerceAtLeast(0L)
                    volumeFrac = vm.audioEngine.getSystemVolumeFraction()
                    val slop = viewConfiguration.touchSlop

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break

                        if (pressed.size >= 2) {
                            if (!videoPrefs.enablePinchToZoom) continue
                            mode = 4
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                val newScale = (videoZoomScale * zoomChange).coerceIn(1f, 4.0f)
                                videoZoomScale = newScale
                                if (newScale <= 1.02f) {
                                    videoZoomScale = 1f
                                    videoPanX = 0f
                                    videoPanY = 0f
                                } else {
                                    val maxPanX = (size.width * (newScale - 1f)) / 2f
                                    val maxPanY = (size.height * (newScale - 1f)) / 2f
                                    videoPanX = (videoPanX + panChange.x).coerceIn(-maxPanX, maxPanX)
                                    videoPanY = (videoPanY + panChange.y).coerceIn(-maxPanY, maxPanY)
                                }
                                gestureHudLabel = "${str.t("זום", "Zoom")} ${String.format("%.1fx", videoZoomScale)}"
                                gestureHudFrac = ((videoZoomScale - 1f) / 3f).coerceIn(0f, 1f)
                                event.changes.forEach { it.consume() }
                            }
                            continue
                        }

                        if (mode == 4) continue

                        val c = pressed.first()
                        val dx = c.position.x - lastPos.x
                        val dy = c.position.y - lastPos.y
                        lastPos = c.position

                        if (mode == 0) {
                            val dist = kotlin.math.hypot((c.position.x - startX).toDouble(), (c.position.y - startY).toDouble()).toFloat()
                            if (dist < slop) continue
                            if (videoZoomScale > 1.05f && videoPrefs.enablePinchToZoom) {
                                mode = 5
                            } else if (kotlin.math.abs(c.position.x - startX) > kotlin.math.abs(c.position.y - startY) * 1.25f) {
                                if (!videoPrefs.enableSwipeHorizontalSeek) continue
                                mode = 3
                            } else {
                                if (!videoPrefs.enableSwipeBrightnessVolume) continue
                                mode = if (startX < size.width / 2f) 1 else 2
                            }
                        }

                        c.consume()
                        when (mode) {
                            1 -> {
                                val delta = -dy / (size.height.toFloat().coerceAtLeast(240f) * 0.72f)
                                brightnessFrac = (brightnessFrac + delta).coerceIn(0.05f, 1.0f)
                                runCatching {
                                    val lp = activity?.window?.attributes
                                    if (lp != null) {
                                        lp.screenBrightness = brightnessFrac
                                        activity.window.attributes = lp
                                    }
                                }
                                gestureHudLabel = "${str.t("בהירות", "Brightness")} ${(brightnessFrac * 100).toInt()}%"
                                gestureHudFrac = brightnessFrac
                            }
                            2 -> {
                                val delta = -dy / (size.height.toFloat().coerceAtLeast(240f) * 0.72f)
                                volumeFrac = (volumeFrac + delta).coerceIn(0f, 1f)
                                if (isMuted && volumeFrac > 0.02f) isMuted = false
                                vm.setVolumeFromDevicesSheet(volumeFrac)
                                gestureHudLabel = "${str.t("עוצמה", "Volume")} ${(volumeFrac * 100).toInt()}%"
                                gestureHudFrac = volumeFrac
                            }
                            3 -> {
                                totalDx += dx
                                val seekDeltaMs = ((totalDx / size.width.toFloat().coerceAtLeast(260f)) * 90_000f).toLong()
                                val target = (startPosAtDrag + seekDeltaMs).coerceIn(0L, durationMs)
                                swipeSeekTargetMs = target
                                positionMs = target
                                val secDelta = (seekDeltaMs / 1000L).toInt()
                                val sign = if (secDelta >= 0) "+" else ""
                                gestureHudLabel = "${fmtVideoDuration(target)}  (${sign}${secDelta}s)"
                                gestureHudFrac = if (durationMs > 0L) (target.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                            }
                            5 -> {
                                val maxPanX = (size.width * (videoZoomScale - 1f)) / 2f
                                val maxPanY = (size.height * (videoZoomScale - 1f)) / 2f
                                videoPanX = (videoPanX + dx).coerceIn(-maxPanX, maxPanX)
                                videoPanY = (videoPanY + dy).coerceIn(-maxPanY, maxPanY)
                            }
                        }
                    }

                    if (mode == 1) {
                        DeviceVideoPlayerPrefsStore.saveLastBrightness(context, brightnessFrac)
                    }
                    if (mode == 3 && swipeSeekTargetMs >= 0L) {
                        moviePlayer.seekTo(swipeSeekTargetMs)
                    }
                    swipeSeekTargetMs = -1L
                    gestureHudLabel = null
                    gestureHudFrac = null
                }
            }
    ) {
        // Persistent PlayerView with Pinch-to-Zoom (up to 4x), Pan & Horizontal Mirror Flip
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        layoutDirection = View.LAYOUT_DIRECTION_LTR
                        setBackgroundColor(AndroidColor.BLACK)
                        setShutterBackgroundColor(AndroidColor.BLACK)
                        useController = false
                        resizeMode = effectiveResizeMode
                        player = moviePlayer
                    }
                },
                update = { pv ->
                    pv.resizeMode = effectiveResizeMode
                    if (pv.player !== moviePlayer) pv.player = moviePlayer
                },
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .graphicsLayer {
                        scaleX = if (isMirrorFlipped) -videoZoomScale else videoZoomScale
                        scaleY = videoZoomScale
                        translationX = videoPanX
                        translationY = videoPanY
                    }
            )
        }

        // Cinema Picture Preset Filter & Extra Night Dim Overlay
        if (picturePreset.tintColor != Color.Transparent) {
            Box(modifier = Modifier.fillMaxSize().background(picturePreset.tintColor))
        }
        if (extraDimAlpha > 0.01f) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = extraDimAlpha.coerceIn(0f, 0.55f))))
        }

        // Live Synced Subtitles Overlay (.srt / .vtt)
        CinemaSubtitleOverlay(
            text = activeSubtitleText,
            config = subtitleConfig,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = safePad.start, end = safePad.end, bottom = safePad.bottom + if (showControls) 82.dp else 18.dp)
        )

        if (isBuffering) {
            CircularProgressIndicator(
                color = SpotifyGreen,
                strokeWidth = 3.dp,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Hold-for-Speed Live Floating Pill
        AnimatedVisibility(
            visible = isHoldBoostActive,
            enter = fadeIn(tween(110)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = safePad.top + 12.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.82f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(Icons.Rounded.FastForward, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                Text("${videoPrefs.holdSpeedMultiplier}x", color = SpotifyGreen, fontWeight = FontWeight.Black, fontSize = 13.sp)
            }
        }

        // Swipe Gesture Live HUD
        gestureHudLabel?.let { label ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.82f))
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(label, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                gestureHudFrac?.let { f ->
                    Spacer(Modifier.height(7.dp))
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        LinearProgressIndicator(
                            progress = { f },
                            modifier = Modifier.width(140.dp).height(5.dp).clip(RoundedCornerShape(50)),
                            color = SpotifyGreen,
                            trackColor = Color.White.copy(alpha = 0.22f)
                        )
                    }
                }
            }
        }

        // Double-Tap / Skip instant badge
        AnimatedVisibility(
            visible = skipFeedbackText != null && gestureHudLabel == null,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text(
                    text = skipFeedbackText.orEmpty(),
                    color = SpotifyGreen,
                    fontWeight = FontWeight.Black,
                    fontSize = 22.sp
                )
            }
        }

        // Adaptive Screen-Shape & Cutout-Safe Cinema Player HUD
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(tween(170)),
            exit = fadeOut(tween(210)),
            modifier = Modifier.fillMaxSize()
        ) {
            if (isScreenLocked) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = safePad.start, end = safePad.end, top = safePad.top, bottom = safePad.bottom)
                        .padding(16.dp)
                ) {
                    Button(
                        onClick = { isScreenLocked = false; controlsTouchTick++ },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Black.copy(alpha = 0.82f), contentColor = SpotifyGreen),
                        border = BorderStroke(1.dp, SpotifyGreen),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.align(Alignment.BottomCenter)
                    ) {
                        Icon(Icons.Rounded.LockOpen, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.t("בטל נעילת מסך", "Unlock Screen"), fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.84f),
                                0.34f to Color.Black.copy(alpha = 0.16f),
                                0.66f to Color.Black.copy(alpha = 0.16f),
                                1f to Color.Black.copy(alpha = 0.90f)
                            )
                        )
                ) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = safePad.start, end = safePad.end, top = safePad.top, bottom = safePad.bottom)
                    ) {
                        val availW = maxWidth
                        val availH = maxHeight
                        val minDim = if (availW < availH) availW else availH
                        val isTinyScreen = minDim < 320.dp || availH < 305.dp
                        val isCompactWidth = availW < 480.dp
                        val isUltraNarrow = availW < 360.dp

                        val hPad = (availW * 0.024f).coerceIn(8.dp, 22.dp)
                        val vPad = (availH * 0.020f).coerceIn(5.dp, 16.dp)
                        val topActionBtnSize = if (isTinyScreen) 30.dp else if (isCompactWidth) 34.dp else 38.dp
                        val topIconSize = if (isTinyScreen) 17.dp else 19.dp
                        val playSize = (minDim * 0.17f).coerceIn(46.dp, 70.dp)
                        val skipSize = (minDim * 0.132f).coerceIn(36.dp, 56.dp)
                        val prevNextSize = (minDim * 0.112f).coerceIn(32.dp, 48.dp)
                        val centerGap = (availW * 0.022f).coerceIn(7.dp, 22.dp)

                        val videoSubtitleMeta = buildList {
                            add(currentVideo.folderName)
                            if (decodedVideoW > 0 && decodedVideoH > 0) {
                                val minSide = minOf(decodedVideoW, decodedVideoH)
                                if (minSide >= 2160) add("4K")
                                else if (minSide >= 1080) add("1080p")
                                else if (minSide >= 720) add("720p")
                            } else if (currentVideo.qualityBadge.isNotBlank()) {
                                add(currentVideo.qualityBadge)
                            }
                            add("${currentIdx + 1}/${videos.size}")
                            if (videoPrefs.showClockAndBatteryInHud) {
                                val batStr = liveBatteryPct?.let { " • $it%" }.orEmpty()
                                add("$liveClockStr$batStr")
                            }
                        }.joinToString(" • ")

                        val hasActiveProTool = repeatCurrentVideo || loopPointAMs != null ||
                            audioBoostDb > 0 || clearDialogueOn || isMirrorFlipped ||
                            picturePreset != VideoPicturePreset.NORMAL ||
                            extraDimAlpha > 0.01f || sleepTimerSecLeft != null || sleepTimerEndOfVideo

                        val secondaryToolsRow: @Composable () -> Unit = {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (isTinyScreen) 4.dp else 6.dp)
                            ) {
                                // Pro Cinema Tools Drawer
                                Box(
                                    modifier = Modifier
                                        .size(topActionBtnSize)
                                        .clip(CircleShape)
                                        .background(if (hasActiveProTool) SpotifyGreen.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.12f))
                                        .clickable { showProToolsSheet = true; controlsTouchTick++ },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Tune, str.t("כלי קולנוע", "Cinema Tools"), tint = if (hasActiveProTool) SpotifyGreen else SpotifyWhite, modifier = Modifier.size(topIconSize))
                                }

                                // Video Player Settings directly from inside the Player HUD!
                                Box(
                                    modifier = Modifier
                                        .size(topActionBtnSize)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .clickable { showPlayerSettingsSheet = true; controlsTouchTick++ },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Settings, str.t("הגדרות נגן", "Player Settings"), tint = SpotifyWhite, modifier = Modifier.size(topIconSize))
                                }

                                // Timestamp Scene Bookmarks
                                Box(
                                    modifier = Modifier
                                        .size(topActionBtnSize)
                                        .clip(CircleShape)
                                        .background(if (currentBookmarks.isNotEmpty()) SpotifyGreen.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.12f))
                                        .clickable { showBookmarksSheet = true; controlsTouchTick++ },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (currentBookmarks.isNotEmpty()) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkAdd,
                                        str.t("סימניות רגעים", "Scene Bookmarks"),
                                        tint = if (currentBookmarks.isNotEmpty()) SpotifyGreen else SpotifyWhite,
                                        modifier = Modifier.size(topIconSize)
                                    )
                                }

                                // Multi-Track Audio & Embedded Subtitles (MKV/MP4)
                                if (embeddedAudioCount > 1 || embeddedSubCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .size(topActionBtnSize)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.14f))
                                            .clickable { showAudioTracksSheet = true; controlsTouchTick++ },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Audiotrack, str.t("ערוצי שמע וכתוביות", "Audio & Subtitle Tracks"), tint = SpotifyGreen, modifier = Modifier.size(topIconSize))
                                    }
                                }

                                // Quick Favorite Star/Heart
                                Box(
                                    modifier = Modifier
                                        .size(topActionBtnSize)
                                        .clip(CircleShape)
                                        .background(if (isCurrentFav) Color(0x44FF6B9E) else Color.White.copy(alpha = 0.12f))
                                        .clickable {
                                            val added = DeviceVideoExtrasStore.toggleFavorite(context, currentVideo.id)
                                            vm.notifyStatus(
                                                if (added) str.t("נשמר במועדפים", "Saved to Favorites")
                                                else str.t("הוסר מהמועדפים", "Removed from Favorites")
                                            )
                                            controlsTouchTick++
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (isCurrentFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        str.t("מועדף", "Favorite"),
                                        tint = if (isCurrentFav) Color(0xFFFF6B9E) else SpotifyWhite,
                                        modifier = Modifier.size(topIconSize)
                                    )
                                }

                                // In-Player Video Queue Drawer
                                if (videos.size > 1) {
                                    Box(
                                        modifier = Modifier
                                            .size(topActionBtnSize)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.12f))
                                            .clickable { showQueueSheet = true; controlsTouchTick++ },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.PlaylistPlay, str.t("רשימת סרטונים", "Video Queue"), tint = SpotifyWhite, modifier = Modifier.size(topIconSize + 2.dp))
                                    }
                                }

                                // Quick Mute Toggle
                                Box(
                                    modifier = Modifier
                                        .size(topActionBtnSize)
                                        .clip(CircleShape)
                                        .background(if (isMuted) Color(0x55FF5252) else Color.White.copy(alpha = 0.12f))
                                        .clickable { isMuted = !isMuted; controlsTouchTick++ },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                                        str.t("השתקה", "Mute"),
                                        tint = if (isMuted) Color(0xFFFF8A80) else SpotifyWhite,
                                        modifier = Modifier.size(topIconSize)
                                    )
                                }

                                // External Subtitles (.srt / .vtt)
                                Box(
                                    modifier = Modifier
                                        .size(topActionBtnSize)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .clickable { showSubtitleSheet = true; controlsTouchTick++ },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.Subtitles,
                                        str.t("כתוביות", "Subtitles"),
                                        tint = if (subtitleCues.isNotEmpty() && subtitleConfig.enabled) SpotifyGreen else SpotifyWhite,
                                        modifier = Modifier.size(topIconSize)
                                    )
                                }

                                // Background Audio Only
                                Box(
                                    modifier = Modifier
                                        .size(topActionBtnSize)
                                        .clip(CircleShape)
                                        .omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.18f))
                                        .clickable { switchToBackgroundAudioOnly() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Headphones, str.t("אודיו ברקע", "Background Audio"), tint = SpotifyGreen, modifier = Modifier.size(topIconSize))
                                }

                                // PiP window button
                                Box(
                                    modifier = Modifier
                                        .size(topActionBtnSize)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .clickable { tryEnterPipMode() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.PictureInPictureAlt, "PiP", tint = SpotifyWhite, modifier = Modifier.size(topIconSize - 1.dp))
                                }

                                // Speed chip (expanded 0.25x..2.5x)
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.White.copy(alpha = 0.16f))
                                        .clickable {
                                            val steps = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f)
                                            val nextIdx = (steps.indexOf(playbackSpeed) + 1) % steps.size
                                            playbackSpeed = steps[nextIdx]
                                            moviePlayer.playbackParameters = PlaybackParameters(playbackSpeed)
                                            controlsTouchTick++
                                        }
                                        .padding(horizontal = if (isTinyScreen) 7.dp else 9.dp, vertical = 4.dp)
                                ) {
                                    Text("${playbackSpeed}x", color = if (playbackSpeed != 1f) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = if (isTinyScreen) 10.5.sp else 11.5.sp)
                                }

                                // Smart Auto / Fit / Zoom / Fill chip
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (resizeModeIdx == 0) SpotifyGreen.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.16f))
                                        .clickable {
                                            resizeModeIdx = (resizeModeIdx + 1) % resizeModeLabels.size
                                            controlsTouchTick++
                                        }
                                        .padding(horizontal = if (isTinyScreen) 7.dp else 9.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        activeResizeChipLabel,
                                        color = if (resizeModeIdx == 0) SpotifyGreen else SpotifyWhite,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = if (isTinyScreen) 10.sp else 11.sp,
                                        maxLines = 1
                                    )
                                }

                                if (!isCompactWidth) {
                                    Box(
                                        modifier = Modifier
                                            .size(topActionBtnSize)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.12f))
                                            .clickable {
                                                orientationMode = if (orientationMode == 1) 2 else 1
                                                controlsTouchTick++
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.ScreenRotation, "Rotate", tint = SpotifyWhite, modifier = Modifier.size(topIconSize))
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(topActionBtnSize)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.12f))
                                            .clickable { isScreenLocked = true; controlsTouchTick++ },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Lock, "Lock", tint = SpotifyWhite, modifier = Modifier.size(topIconSize))
                                    }
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = hPad, vertical = vPad)
                        ) {
                            // TOP BAR
                            Column(
                                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(if (isTinyScreen) 4.dp else 6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(if (isTinyScreen) 32.dp else 38.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.62f))
                                            .clickable {
                                                if (videoPrefs.resumeFromLastPosition) {
                                                    DeviceVideoProgressStore.savePosition(context, currentVideo.id, moviePlayer.currentPosition, durationMs)
                                                }
                                                onDismiss()
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                                            contentDescription = str.back,
                                            tint = SpotifyWhite,
                                            modifier = Modifier.size(if (isTinyScreen) 18.dp else 21.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(if (isTinyScreen) 6.dp else 8.dp))
                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                        Text(
                                            currentVideo.title,
                                            color = SpotifyWhite,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = if (isTinyScreen) 12.5.sp else if (isCompactWidth) 14.sp else 15.sp,
                                            maxLines = 1,
                                            modifier = Modifier.basicMarquee()
                                        )
                                        Text(
                                            videoSubtitleMeta,
                                            color = SpotifyWhite.copy(alpha = 0.78f),
                                            fontSize = if (isTinyScreen) 10.sp else 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isCompactWidth) {
                                        Box(
                                            modifier = Modifier
                                                .size(topActionBtnSize)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.45f))
                                                .clickable {
                                                    orientationMode = if (orientationMode == 1) 2 else 1
                                                    controlsTouchTick++
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.ScreenRotation, "Rotate", tint = SpotifyWhite, modifier = Modifier.size(topIconSize))
                                        }
                                        Spacer(Modifier.width(5.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(topActionBtnSize)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.45f))
                                                .clickable { isScreenLocked = true; controlsTouchTick++ },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.Lock, "Lock", tint = SpotifyWhite, modifier = Modifier.size(topIconSize))
                                        }
                                    } else {
                                        Box(modifier = Modifier.widthIn(max = availW * 0.62f)) {
                                            secondaryToolsRow()
                                        }
                                    }
                                }

                                if (isCompactWidth) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(50))
                                            .background(Color.Black.copy(alpha = 0.50f))
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        secondaryToolsRow()
                                    }
                                }

                                // Active Pro Feature Status Pills
                                val showStatusPills = videoZoomScale > 1.05f || loopPointAMs != null ||
                                    sleepTimerSecLeft != null || sleepTimerEndOfVideo || audioBoostDb > 0 ||
                                    clearDialogueOn || isMirrorFlipped || picturePreset != VideoPicturePreset.NORMAL
                                if (showStatusPills) {
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (videoZoomScale > 1.05f) {
                                            Text(
                                                "${String.format("%.1fx", videoZoomScale)} • ${str.t("איפוס זום", "Reset Zoom")}",
                                                color = Color.Black,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .omniBeatGlassSafeBackground(SpotifyGreen)
                                                    .clickable { videoZoomScale = 1f; videoPanX = 0f; videoPanY = 0f; controlsTouchTick++ }
                                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                                            )
                                        }
                                        val curLoopA = loopPointAMs
                                        val curLoopB = loopPointBMs
                                        if (curLoopA != null) {
                                            val abLabel = if (curLoopB != null) {
                                                "A-B ${fmtVideoDuration(curLoopA)}–${fmtVideoDuration(curLoopB)} ✕"
                                            } else {
                                                "A: ${fmtVideoDuration(curLoopA)} (${str.t("הגדר B", "Set B")})"
                                            }
                                            Text(
                                                abLabel,
                                                color = SpotifyGreen,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color.Black.copy(alpha = 0.72f))
                                                    .clickable {
                                                        if (loopPointBMs != null) {
                                                            loopPointAMs = null; loopPointBMs = null
                                                        } else {
                                                            showProToolsSheet = true
                                                        }
                                                        controlsTouchTick++
                                                    }
                                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                                            )
                                        }
                                        if (sleepTimerSecLeft != null || sleepTimerEndOfVideo) {
                                            val tText = if (sleepTimerEndOfVideo) str.t("שינה בסוף הסרטון", "Sleep at End")
                                            else "⏱ ${fmtVideoDuration((sleepTimerSecLeft ?: 0) * 1000L)}"
                                            Text(
                                                tText,
                                                color = SpotifyWhite,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color.Black.copy(alpha = 0.72f))
                                                    .clickable { showProToolsSheet = true; controlsTouchTick++ }
                                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                                            )
                                        }
                                        if (audioBoostDb > 0) {
                                            Text(
                                                "+${audioBoostDb}dB",
                                                color = SpotifyGreen,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color.Black.copy(alpha = 0.72f))
                                                    .clickable { showProToolsSheet = true; controlsTouchTick++ }
                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                        if (clearDialogueOn) {
                                            Text(
                                                str.t("דיאלוג ברור", "Voice+"),
                                                color = SpotifyGreen,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color.Black.copy(alpha = 0.72f))
                                                    .clickable { showProToolsSheet = true; controlsTouchTick++ }
                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                        if (picturePreset != VideoPicturePreset.NORMAL) {
                                            Text(
                                                picturePreset.label(isEn),
                                                color = SpotifyWhite,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color.Black.copy(alpha = 0.72f))
                                                    .clickable { showProToolsSheet = true; controlsTouchTick++ }
                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                        if (isMirrorFlipped) {
                                            Text(
                                                str.t("שיקוף", "Mirror"),
                                                color = SpotifyWhite,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color.Black.copy(alpha = 0.72f))
                                                    .clickable { isMirrorFlipped = false; controlsTouchTick++ }
                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // CENTER CONTROLS: Prev | -Skip | Play/Pause | +Skip | Next
                            val shortSkipMs = videoPrefs.skipIntervalSec * 1000L
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Row(
                                    modifier = Modifier.align(Alignment.Center),
                                    horizontalArrangement = Arrangement.spacedBy(centerGap),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(prevNextSize)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.52f))
                                            .clickable {
                                                if (currentIdx > 0) {
                                                    DeviceVideoProgressStore.savePosition(context, currentVideo.id, moviePlayer.currentPosition, durationMs)
                                                    currentIdx--
                                                } else {
                                                    moviePlayer.seekTo(0L)
                                                }
                                                controlsTouchTick++
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.SkipPrevious, "Previous", tint = SpotifyWhite, modifier = Modifier.size(prevNextSize * 0.62f))
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(skipSize)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.55f))
                                            .clickable { jumpBy(-shortSkipMs) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (videoPrefs.skipIntervalSec == 10) {
                                            Icon(Icons.Rounded.Replay10, "-10s", tint = SpotifyWhite, modifier = Modifier.size(skipSize * 0.54f))
                                        } else {
                                            Text("-${videoPrefs.skipIntervalSec}s", color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                                        }
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(playSize)
                                            .clip(CircleShape)
                                            .omniBeatGlassSafeBackground(SpotifyGreen)
                                            .clickable {
                                                if (moviePlayer.isPlaying) moviePlayer.pause() else moviePlayer.play()
                                                controlsTouchTick++
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = "Play/Pause",
                                            tint = lgOnAccent(),
                                            modifier = Modifier.size(playSize * 0.58f)
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(skipSize)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.55f))
                                            .clickable { jumpBy(shortSkipMs) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (videoPrefs.skipIntervalSec == 10) {
                                            Icon(Icons.Rounded.Forward10, "+10s", tint = SpotifyWhite, modifier = Modifier.size(skipSize * 0.54f))
                                        } else {
                                            Text("+${videoPrefs.skipIntervalSec}s", color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                                        }
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(prevNextSize)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.52f))
                                            .clickable(enabled = currentIdx + 1 < videos.size) {
                                                if (currentIdx + 1 < videos.size) {
                                                    DeviceVideoProgressStore.savePosition(context, currentVideo.id, moviePlayer.currentPosition, durationMs)
                                                    currentIdx++
                                                    controlsTouchTick++
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Rounded.SkipNext,
                                            "Next",
                                            tint = if (currentIdx + 1 < videos.size) SpotifyWhite else SpotifyWhite.copy(alpha = 0.35f),
                                            modifier = Modifier.size(prevNextSize * 0.62f)
                                        )
                                    }
                                }
                            }

                            // BOTTOM PROGRESS BAR & QUICK CONTROLS
                            val longSkipSec = videoPrefs.longSkipIntervalSec
                            val longSkipMs = longSkipSec * 1000L
                            Column(
                                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    val effDur = durationMs.coerceAtLeast(1L)
                                    val frac = if (isScrubbing) scrubFrac else (positionMs.toFloat() / effDur.toFloat()).coerceIn(0f, 1f)
                                    val displayPos = (frac * effDur).toLong()
                                    val remainingMs = (effDur - displayPos).coerceAtLeast(0L)

                                    SpotifySeekBar(
                                        progress = frac,
                                        onScrubChange = { f ->
                                            isScrubbing = true
                                            scrubFrac = f
                                            controlsTouchTick++
                                        },
                                        onScrubFinished = { f ->
                                            scrubFrac = f
                                            isScrubbing = false
                                            val target = (f * effDur).toLong()
                                            moviePlayer.seekTo(target)
                                            positionMs = target
                                            controlsTouchTick++
                                        }
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            fmtVideoDuration(displayPos),
                                            color = SpotifyWhite,
                                            fontSize = if (isTinyScreen || isUltraNarrow) 10.5.sp else 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Row(
                                            modifier = Modifier
                                                .weight(1f, fill = false)
                                                .padding(horizontal = 6.dp)
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(if (isTinyScreen || isUltraNarrow) 5.dp else 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                "-${longSkipSec}s",
                                                color = SpotifyWhite.copy(alpha = 0.88f),
                                                fontSize = if (isTinyScreen || isUltraNarrow) 10.sp else 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color.White.copy(alpha = 0.15f))
                                                    .clickable { jumpBy(-longSkipMs) }
                                                    .padding(horizontal = if (isTinyScreen) 7.dp else 9.dp, vertical = 3.5.dp)
                                            )
                                            Text(
                                                str.t("המשך כאודיו", "Audio Only"),
                                                color = SpotifyGreen,
                                                fontSize = if (isTinyScreen || isUltraNarrow) 10.sp else 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.20f))
                                                    .clickable { switchToBackgroundAudioOnly() }
                                                    .padding(horizontal = if (isTinyScreen) 7.dp else 10.dp, vertical = 3.5.dp)
                                            )
                                            Text(
                                                if (longSkipSec == 85) str.t("דלג פתיח", "Skip Intro") else "+${longSkipSec}s",
                                                color = SpotifyWhite.copy(alpha = 0.88f),
                                                fontSize = if (isTinyScreen || isUltraNarrow) 10.sp else 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color.White.copy(alpha = 0.15f))
                                                    .clickable { jumpBy(longSkipMs) }
                                                    .padding(horizontal = if (isTinyScreen) 7.dp else 9.dp, vertical = 3.5.dp)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(if (repeatCurrentVideo) SpotifyGreen.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.14f))
                                                    .clickable {
                                                        repeatCurrentVideo = !repeatCurrentVideo
                                                        vm.notifyStatus(
                                                            if (repeatCurrentVideo) str.t("חזרה על סרטון פעילה", "Repeat current video ON")
                                                            else str.t("מעבר אוטומטי לסרטון הבא", "Auto-next video ON")
                                                        )
                                                        controlsTouchTick++
                                                    }
                                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                                            ) {
                                                Icon(
                                                    if (repeatCurrentVideo) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                                    "Repeat",
                                                    tint = if (repeatCurrentVideo) SpotifyGreen else SpotifyWhite,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        }
                                        // Tap right duration text to toggle between Total Duration and Remaining Time (-MM:SS)
                                        Text(
                                            text = if (showRemainingTime) "-${fmtVideoDuration(remainingMs)}" else fmtVideoDuration(effDur),
                                            color = SpotifyWhite.copy(alpha = 0.86f),
                                            fontSize = if (isTinyScreen || isUltraNarrow) 10.5.sp else 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.clickable {
                                                showRemainingTime = !showRemainingTime
                                                controlsTouchTick++
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSubtitleSheet) {
        MovieSubtitleSettingsSheet(
            cuesCount = subtitleCues.size,
            loadedFileName = subtitleFileName,
            config = subtitleConfig,
            str = str,
            onPickSubtitleFile = {
                runCatching { subtitlePicker.launch(arrayOf("*/*")) }
            },
            onUpdateConfig = { subtitleConfig = it },
            onClearSubtitles = {
                subtitleCues = emptyList()
                subtitleFileName = ""
            },
            onDismiss = { showSubtitleSheet = false }
        )
    }

    if (showPlayerSettingsSheet) {
        DeviceVideoSettingsSheet(
            allFolders = allDiscoveredFolders,
            str = str,
            onFeedback = { vm.notifyStatus(it) },
            onDismiss = { showPlayerSettingsSheet = false }
        )
    }

    if (showBookmarksSheet) {
        VideoBookmarksSheet(
            video = currentVideo,
            currentPositionMs = positionMs,
            bookmarks = currentBookmarks,
            str = str,
            onAddBookmark = { label ->
                val pos = moviePlayer.currentPosition.coerceAtLeast(0L)
                DeviceVideoExtrasStore.addBookmark(context, currentVideo.id, pos, label)
                vm.notifyStatus(str.t("נשמרה סימנייה ב-${fmtVideoDuration(pos)}", "Bookmarked at ${fmtVideoDuration(pos)}"))
            },
            onJumpToBookmark = { pos ->
                moviePlayer.seekTo(pos)
                positionMs = pos
                showBookmarksSheet = false
                controlsTouchTick++
            },
            onRemoveBookmark = { bmId ->
                DeviceVideoExtrasStore.removeBookmark(context, currentVideo.id, bmId)
            },
            onDismiss = { showBookmarksSheet = false }
        )
    }

    if (showAudioTracksSheet) {
        EmbeddedTracksSelectorSheet(
            tracks = currentTracksSnapshot,
            str = str,
            onSelectTrack = { group, trackIndex ->
                val params = moviePlayer.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(group.type, false)
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(trackIndex)))
                    .build()
                moviePlayer.trackSelectionParameters = params
                showAudioTracksSheet = false
                controlsTouchTick++
            },
            onDisableEmbeddedSubs = {
                val params = moviePlayer.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
                moviePlayer.trackSelectionParameters = params
                showAudioTracksSheet = false
                controlsTouchTick++
            },
            onDismiss = { showAudioTracksSheet = false }
        )
    }

    if (showProToolsSheet) {
        var techStats by remember(currentVideo.id) { mutableStateOf<VideoTechMetadata?>(null) }
        LaunchedEffect(currentVideo.id) {
            techStats = inspectVideoTechMetadata(
                context = context,
                video = currentVideo,
                liveVideoFormat = moviePlayer.videoFormat,
                liveAudioFormat = moviePlayer.audioFormat
            )
        }
        CinemaProToolsSheet(
            str = str,
            techStats = techStats,
            video = currentVideo,
            resizeModeIdx = resizeModeIdx,
            resizeModeLabels = resizeModeLabels,
            activeResizeLabel = activeResizeChipLabel,
            repeatCurrentVideo = repeatCurrentVideo,
            loopPointAMs = loopPointAMs,
            loopPointBMs = loopPointBMs,
            currentPositionMs = positionMs,
            audioBoostDb = audioBoostDb,
            clearDialogueOn = clearDialogueOn,
            isMirrorFlipped = isMirrorFlipped,
            picturePreset = picturePreset,
            extraDimAlpha = extraDimAlpha,
            sleepTimerSecLeft = sleepTimerSecLeft,
            sleepTimerEndOfVideo = sleepTimerEndOfVideo,
            isCapturingSnapshot = isCapturingSnapshot,
            onSelectResizeMode = { resizeModeIdx = it },
            onToggleRepeat = { repeatCurrentVideo = !repeatCurrentVideo },
            onSetLoopA = {
                val newA = moviePlayer.currentPosition.coerceAtLeast(0L)
                loopPointAMs = newA
                val curB = loopPointBMs
                if (curB != null && curB <= newA) loopPointBMs = null
            },
            onSetLoopB = {
                val cur = moviePlayer.currentPosition.coerceAtLeast(0L)
                val a = loopPointAMs ?: 0L
                if (cur > a + 500L) {
                    loopPointAMs = a
                    loopPointBMs = cur
                    moviePlayer.seekTo(a)
                } else {
                    vm.notifyStatus(str.t("נקודה B חייבת להיות אחרי נקודה A", "Point B must be after Point A"))
                }
            },
            onClearLoop = { loopPointAMs = null; loopPointBMs = null },
            onChangeAudioBoost = { audioBoostDb = it },
            onToggleClearDialogue = { clearDialogueOn = !clearDialogueOn },
            onToggleMirror = { isMirrorFlipped = !isMirrorFlipped },
            onSelectPicturePreset = { picturePreset = it },
            onChangeExtraDim = { extraDimAlpha = it },
            onSetSleepMinutes = { mins ->
                sleepTimerEndOfVideo = false
                sleepTimerSecLeft = if (mins > 0) mins * 60 else null
            },
            onSetSleepEndOfVideo = {
                sleepTimerSecLeft = null
                sleepTimerEndOfVideo = !sleepTimerEndOfVideo
            },
            onStepFrame = { deltaMs ->
                moviePlayer.pause()
                jumpBy(deltaMs)
            },
            onTakeSnapshot = { takeVideoSnapshot() },
            onResetZoom = { videoZoomScale = 1f; videoPanX = 0f; videoPanY = 0f },
            onOpenFullSettings = {
                showProToolsSheet = false
                showPlayerSettingsSheet = true
            },
            onDismiss = { showProToolsSheet = false }
        )
    }

    if (showQueueSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            containerColor = lgSheetBg(),
            contentColor = SpotifyWhite
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 24.dp)) {
                Text(
                    str.t("רשימת סרטונים (${videos.size})", "Video Queue (${videos.size})"),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(videos.indices.toList(), key = { "vq_${videos[it].id}" }) { idx ->
                        val v = videos[idx]
                        val isCur = idx == currentIdx
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isCur) lgHighlightTint() else SpotifyCard)
                                .clickable {
                                    DeviceVideoProgressStore.savePosition(context, currentVideo.id, moviePlayer.currentPosition, durationMs)
                                    currentIdx = idx
                                    showQueueSheet = false
                                    controlsTouchTick++
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (isCur) Icons.Rounded.PlayArrow else Icons.Rounded.Movie,
                                null,
                                tint = if (isCur) SpotifyGreen else SpotifySubtle,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(v.title, color = if (isCur) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${v.folderName} • ${fmtVideoDuration(v.durationMs)}", color = SpotifySubtle, fontSize = 11.sp, maxLines = 1)
                            }
                            if (isCur) {
                                Icon(Icons.Rounded.Check, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoBookmarksSheet(
    video: DeviceVideoItem,
    currentPositionMs: Long,
    bookmarks: List<VideoMomentBookmark>,
    str: AppStrings,
    onAddBookmark: (String) -> Unit,
    onJumpToBookmark: (Long) -> Unit,
    onRemoveBookmark: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    var noteInput by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                str.t("סימניות רגעים בסרטון", "Video Scene Bookmarks"),
                color = SpotifyGreen,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp
            )
            Text(video.title, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    placeholder = { Text(str.t("תיאור לרגע (${fmtVideoDuration(currentPositionMs)})...", "Label for ${fmtVideoDuration(currentPositionMs)}..."), fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        onAddBookmark(noteInput.trim().ifBlank { str.t("סצנה שמורה", "Saved Scene") })
                        noteInput = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50)
                ) {
                    Icon(Icons.Rounded.BookmarkAdd, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str.t("שמור", "Save"), fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                }
            }

            if (bookmarks.isEmpty()) {
                Text(
                    str.t("עדיין אין סימניות לסרטון זה — שמור את הרגע הנוכחי לקפיצה מהירה בעתיד.", "No bookmarks yet — save the current moment for 1-tap jumping."),
                    color = SpotifySubtle,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(bookmarks, key = { "bm_${it.id}" }) { bm ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(SpotifyCard)
                                .clickable { onJumpToBookmark(bm.positionMs) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Bookmark, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(bm.label.ifBlank { str.t("רגע שמור", "Saved moment") }, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(fmtVideoDuration(bm.positionMs), color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(onClick = { onRemoveBookmark(bm.id) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, "Delete", tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmbeddedTracksSelectorSheet(
    tracks: Tracks,
    str: AppStrings,
    onSelectTrack: (Tracks.Group, Int) -> Unit,
    onDisableEmbeddedSubs: () -> Unit,
    onDismiss: () -> Unit
) {
    val audioGroups = remember(tracks) { tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO } }
    val textGroups = remember(tracks) { tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT } }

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
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                str.t("פסי קול וכתוביות מובנות בקובץ", "Embedded Audio & Subtitle Tracks"),
                color = SpotifyGreen,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp
            )

            if (audioGroups.isNotEmpty()) {
                Text(str.t("ערוצי שמע (Audio Tracks):", "Audio Tracks:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                audioGroups.forEachIndexed { gIdx, group ->
                    for (tIdx in 0 until group.length) {
                        val fmt = group.getTrackFormat(tIdx)
                        val selected = group.isTrackSelected(tIdx)
                        val lang = fmt.language?.uppercase() ?: "TRACK ${gIdx + 1}"
                        val label = fmt.label?.takeIf { it.isNotBlank() } ?: lang
                        val codec = fmt.sampleMimeType?.substringAfter('/')?.uppercase().orEmpty()
                        val ch = if (fmt.channelCount > 0) "${fmt.channelCount}ch" else ""
                        val meta = listOf(lang, codec, ch).filter { it.isNotBlank() }.distinct().joinToString(" • ")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) lgHighlightTint() else SpotifyCard)
                                .clickable { onSelectTrack(group, tIdx) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Audiotrack, null, tint = if (selected) SpotifyGreen else SpotifySubtle, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(label, color = if (selected) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                if (meta.isNotBlank()) Text(meta, color = SpotifySubtle, fontSize = 11.sp)
                            }
                            if (selected) Icon(Icons.Rounded.Check, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            if (textGroups.isNotEmpty()) {
                Text(str.t("כתוביות מובנות בקובץ:", "Embedded Subtitles:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SpotifyCard)
                        .clickable { onDisableEmbeddedSubs() }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Close, null, tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(str.t("כבה כתוביות מובנות", "Disable Embedded Subtitles"), color = SpotifyWhite, fontSize = 13.5.sp)
                }
                textGroups.forEachIndexed { gIdx, group ->
                    for (tIdx in 0 until group.length) {
                        val fmt = group.getTrackFormat(tIdx)
                        val selected = group.isTrackSelected(tIdx)
                        val label = fmt.label?.takeIf { it.isNotBlank() }
                            ?: fmt.language?.uppercase()
                            ?: "${str.t("כתוביות", "Subtitles")} #${gIdx + 1}"
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) lgHighlightTint() else SpotifyCard)
                                .clickable { onSelectTrack(group, tIdx) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Subtitles, null, tint = if (selected) SpotifyGreen else SpotifySubtle, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(label, color = if (selected) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                            if (selected) Icon(Icons.Rounded.Check, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CinemaProToolsSheet(
    str: AppStrings,
    techStats: VideoTechMetadata?,
    video: DeviceVideoItem,
    resizeModeIdx: Int,
    resizeModeLabels: List<String>,
    activeResizeLabel: String,
    repeatCurrentVideo: Boolean,
    loopPointAMs: Long?,
    loopPointBMs: Long?,
    currentPositionMs: Long,
    audioBoostDb: Int,
    clearDialogueOn: Boolean,
    isMirrorFlipped: Boolean,
    picturePreset: VideoPicturePreset,
    extraDimAlpha: Float,
    sleepTimerSecLeft: Int?,
    sleepTimerEndOfVideo: Boolean,
    isCapturingSnapshot: Boolean,
    onSelectResizeMode: (Int) -> Unit,
    onToggleRepeat: () -> Unit,
    onSetLoopA: () -> Unit,
    onSetLoopB: () -> Unit,
    onClearLoop: () -> Unit,
    onChangeAudioBoost: (Int) -> Unit,
    onToggleClearDialogue: () -> Unit,
    onToggleMirror: () -> Unit,
    onSelectPicturePreset: (VideoPicturePreset) -> Unit,
    onChangeExtraDim: (Float) -> Unit,
    onSetSleepMinutes: (Int) -> Unit,
    onSetSleepEndOfVideo: () -> Unit,
    onStepFrame: (Long) -> Unit,
    onTakeSnapshot: () -> Unit,
    onResetZoom: () -> Unit,
    onOpenFullSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val isEn = str.isEn
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 540.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(str.t("כלי קולנוע מתקדמים", "Pro Cinema Tools"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                    Text(str.t("לחיצה ארוכה = האצה • צביטה = זום עד 4x", "Hold = Speed Boost • Pinch = Zoom up to 4x"), color = SpotifySubtle, fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = onOpenFullSettings,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.65f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Rounded.Settings, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str.t("הגדרות נגן", "Settings"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }

            // 1. Smart Screen-Shape Adaptation Modes
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "${str.t("התאמה לצורת המסך", "Screen Shape Fit")} ($activeResizeLabel)",
                    color = SpotifyWhite,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(resizeModeLabels.indices.toList()) { idx ->
                        FilterChip(
                            selected = resizeModeIdx == idx,
                            onClick = { onSelectResizeMode(idx) },
                            label = { Text(resizeModeLabels[idx], fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = false,
                            onClick = onResetZoom,
                            label = { Text(str.t("אפס זום", "Reset Zoom"), fontSize = 12.sp) }
                        )
                    }
                }
            }

            // 2. Audio Boost (+0..+15dB) & Clear Dialogue Mode
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(str.t("הגברת שמע (Audio Boost)", "Audio Volume Boost"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                    Text(if (audioBoostDb > 0) "+${audioBoostDb} dB" else str.t("כבוי", "OFF"), color = if (audioBoostDb > 0) SpotifyGreen else SpotifySubtle, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                }
                Slider(
                    value = audioBoostDb.toFloat(),
                    onValueChange = { onChangeAudioBoost(it.toInt()) },
                    valueRange = 0f..15f,
                    steps = 14,
                    colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
                )
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(SpotifyCard).clickable { onToggleClearDialogue() }.padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(str.t("דיאלוג ברור (הגברת קול דיבור)", "Clear Dialogue (Voice Clarity)"), color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(str.t("מבליט קולות דיבור בסרטים שקטים", "Enhances speech frequencies in quiet movies"), color = SpotifySubtle, fontSize = 11.sp)
                    }
                    Switch(
                        checked = clearDialogueOn,
                        onCheckedChange = { onToggleClearDialogue() },
                        colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                    )
                }
            }

            // 3. A-B Loop & Repeat
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(str.t("לולאת A–B וחזרה על קטע", "A–B Section Loop & Repeat"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onSetLoopA,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, if (loopPointAMs != null) SpotifyGreen else SpotifyCard),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (loopPointAMs != null) "A: ${fmtVideoDuration(loopPointAMs)}" else "A (${fmtVideoDuration(currentPositionMs)})",
                            color = if (loopPointAMs != null) SpotifyGreen else SpotifyWhite,
                            fontSize = 11.5.sp,
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        onClick = onSetLoopB,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, if (loopPointBMs != null) SpotifyGreen else SpotifyCard),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (loopPointBMs != null) "B: ${fmtVideoDuration(loopPointBMs)}" else str.t("הגדר B", "Set B"),
                            color = if (loopPointBMs != null) SpotifyGreen else SpotifyWhite,
                            fontSize = 11.5.sp,
                            maxLines = 1
                        )
                    }
                    if (loopPointAMs != null || loopPointBMs != null) {
                        IconButton(onClick = onClearLoop) {
                            Icon(Icons.Rounded.Close, "Clear Loop", tint = Color(0xFFFF8A80))
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(SpotifyCard).clickable { onToggleRepeat() }.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(str.t("חזור על הסרטון הנוכחי בלולאה", "Repeat Current Video"), color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Switch(
                        checked = repeatCurrentVideo,
                        onCheckedChange = { onToggleRepeat() },
                        colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                    )
                }
            }

            // 4. Picture Presets, Mirror Flip & Extra Dim
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(str.t("פרופילי תמונה, לילה ושיקוף", "Picture Presets, Night Mode & Mirror"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(VideoPicturePreset.entries) { preset ->
                        FilterChip(
                            selected = picturePreset == preset,
                            onClick = { onSelectPicturePreset(preset) },
                            label = { Text(preset.label(isEn), fontSize = 12.sp) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = isMirrorFlipped,
                            onClick = onToggleMirror,
                            label = { Text(str.t("שיקוף אופקי", "Mirror Flip"), fontSize = 12.sp) }
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(str.t("עמעום מסך נוסף ללילה", "Extra Night Screen Dim"), color = SpotifySubtle, fontSize = 12.sp)
                    Text("${(extraDimAlpha * 100).toInt()}%", color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = extraDimAlpha,
                    onValueChange = onChangeExtraDim,
                    valueRange = 0f..0.55f,
                    colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
                )
            }

            // 5. Frame-by-Frame Step & HD Frame Snapshot
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(str.t("פריים-אחר-פריים וצילום מסך HD", "Frame Step & HD Snapshot"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onStepFrame(-40L) }, shape = RoundedCornerShape(50), modifier = Modifier.weight(0.9f)) {
                        Text("-1 Frame", color = SpotifyWhite, fontSize = 11.5.sp)
                    }
                    OutlinedButton(onClick = { onStepFrame(40L) }, shape = RoundedCornerShape(50), modifier = Modifier.weight(0.9f)) {
                        Text("+1 Frame", color = SpotifyWhite, fontSize = 11.5.sp)
                    }
                    Button(
                        onClick = onTakeSnapshot,
                        enabled = !isCapturingSnapshot,
                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1.25f)
                    ) {
                        Text(if (isCapturingSnapshot) "..." else str.t("צלם פריים", "Snapshot"), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }

            // 6. Cinema Sleep Timer
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(str.t("טיימר שינה לווידאו", "Video Sleep Timer"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = sleepTimerSecLeft == null && !sleepTimerEndOfVideo,
                            onClick = { onSetSleepMinutes(0) },
                            label = { Text(str.t("כבוי", "Off"), fontSize = 12.sp) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = sleepTimerEndOfVideo,
                            onClick = onSetSleepEndOfVideo,
                            label = { Text(str.t("סוף הסרטון", "End of Video"), fontSize = 12.sp) }
                        )
                    }
                    items(listOf(10, 20, 30, 60)) { m ->
                        val activeMin = sleepTimerSecLeft != null && !sleepTimerEndOfVideo && ((sleepTimerSecLeft + 59) / 60) == m
                        FilterChip(
                            selected = activeMin,
                            onClick = { onSetSleepMinutes(m) },
                            label = { Text("${m}m", fontSize = 12.sp) }
                        )
                    }
                }
            }

            // 7. Media Technical Stats Card
            techStats?.let { ti ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = SpotifyCard),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Info, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("פרטים טכניים של הקובץ", "Media Codec & File Info"), color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        val fpsTxt = if (ti.fps >= 10f) " • ${String.format("%.0f", ti.fps)} FPS" else ""
                        val brTxt = if (ti.bitrateMbps > 0.1f) " • ${String.format("%.1f", ti.bitrateMbps)} Mbps" else ""
                        Text(
                            "${if (ti.width > 0) "${ti.width}×${ti.height}" else "HD"} • ${ti.mimeType}$fpsTxt$brTxt",
                            color = SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        val audioLine = if (ti.audioInfo.isNotBlank()) "${ti.audioInfo} • " else ""
                        Text(
                            "$audioLine${video.sizeMbLabel} • ${video.folderName}",
                            color = SpotifySubtle,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

private fun fmtVideoDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
