@file:kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@file:androidx.annotation.OptIn(UnstableApi::class)

package com.sonify.app

import android.Manifest
import android.app.Activity
import android.app.PictureInPictureParams
import android.util.Rational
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
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.LruCache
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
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
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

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

            // Rounded cinema frame outline
            val frameTop = h * 0.14f
            val frameHeight = h * 0.72f
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(w * 0.06f, frameTop),
                size = Size(w * 0.88f, frameHeight),
                cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
                style = Stroke(width = stroke)
            )

            // Crisp film sprocket dots on top & bottom edges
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

            // Center solid cinema play triangle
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
            map.remove(videoId) // Finished watching
        } else if (positionMs >= 3_000L) {
            map[videoId] = positionMs
        }
        _progressMap.value = map
        val obj = JSONObject()
        map.entries.take(120).forEach { (id, pos) -> obj.put(id.toString(), pos) }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("positions_json", obj.toString()).apply()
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

    /**
     * Checks whether READ_MEDIA_VIDEO / READ_EXTERNAL_STORAGE is actually declared in AndroidManifest.xml.
     * On Android 13+, calling RequestPermission() without READ_MEDIA_VIDEO in AndroidManifest.xml
     * gets silently auto-denied by the OS with zero popup dialog!
     */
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

/**
 * Custom-Designed "Device Videos & Movies Hub" full-screen experience:
 * - Continue Watching shelf with real saved progress bars
 * - Dedicated Movies & Long Videos Cinema shelf (≥ 8 min or Movies folder)
 * - Folder filter chips, Search bar, Sort modes, Grid/List toggle
 * - Launches the full normative Movie Player (DeviceMoviePlayerDialog)
 */
/**
 * Forces Compose Dialog windows to cover 100% of the physical screen (edge-to-edge, including
 * display cutouts/notches in both portrait & landscape) so Dialog content NEVER shifts sideways
 * or gets clipped off the right/bottom edge on Android 12-15 phones.
 */
@Composable
private fun ConfigureEdgeToEdgeDialogWindow(immersiveCinema: Boolean) {
    val view = LocalView.current
    val context = LocalContext.current
    val activity = context as? Activity
    val config = LocalConfiguration.current

    // Lock #1: Opaque solid-black full-screen curtain over the host Activity's decorView while this Dialog is open.
    // Guarantees ZERO bleed-through of the previous screen (bottom nav bar / library / mini-player) on EVERY Android OEM!
    DisposableEffect(activity) {
        val hostDecor = activity?.window?.decorView as? ViewGroup
        val curtain = if (hostDecor != null) {
            android.view.View(context).apply {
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
            // Solid 100% black dim layer + black decorView prevents ANY edge/nav-bar bleed-through on Android 10-16!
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

    // Re-enforce on every recomposition so Compose DialogWrapper never reverts decorFitsSystemWindows!
    SideEffect {
        val dialogWindow = (view.parent as? DialogWindowProvider)?.window
        applyWindowConfig(dialogWindow)
    }

    // Also sync host Activity system bars in cinema mode & re-apply across orientation / screen-shape changes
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
    var activeMovieState by remember { mutableStateOf<Pair<List<DeviceVideoItem>, Int>?>(null) }
    var detailsVideo by remember { mutableStateOf<DeviceVideoItem?>(null) }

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
                // Android silently blocked the popup ("Don't ask again") -> jump straight to App Permissions Settings!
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

    // Automatically re-check permission & scan when returning from Android App Settings!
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
        hasPerm = DeviceVideoRepository.hasVideoPermission(context)
        triggerRescan()
    }

    val folders = remember(videos) {
        videos.map { it.folderName }.distinct().sorted()
    }
    val continueWatching = remember(videos, progressMap) {
        videos.filter { v ->
            val p = progressMap[v.id] ?: 0L
            p >= 3_000L && (v.durationMs <= 0L || p < v.durationMs - 4_000L)
        }.take(10)
    }
    val movieVideos = remember(videos) {
        videos.filter { it.isMovieLike }.sortedByDescending { it.durationMs }
    }
    val filteredVideos = remember(videos, searchQuery, selectedFolder, selectedSort) {
        val base = videos.filter { v ->
            val matchFolder = when (selectedFolder) {
                "__ALL__" -> true
                "__MOVIES__" -> v.isMovieLike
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

    val totalGb = remember(videos) {
        val bytes = videos.sumOf { it.sizeBytes }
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

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    val loc = IntArray(2)
                    hubView.getLocationOnScreen(loc)
                    hubX = loc[0]; hubY = loc[1]
                    hubW = coords.size.width; hubH = coords.size.height
                }
                .background(SpotifyBlack)
                .background(
                    Brush.verticalGradient(
                        0f to Color(0xFF2B0E1D),
                        0.22f to Color(0xFF121212),
                        1f to SpotifyBlack
                    )
                )
                .padding(start = hubSafe.start, end = hubSafe.end, top = hubSafe.top, bottom = hubSafe.bottom)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 32.dp)
            ) {
                // 1. Cinema Hub Header
                item(key = "vid_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                                str.back,
                                tint = SpotifyWhite
                            )
                        }
                        DeviceVideoLibraryIconBox(size = 42.dp, cornerRadius = 8.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                str.t("קובצי וידאו במכשיר", "Device Videos & Movies"),
                                color = SpotifyWhite,
                                fontWeight = FontWeight.Black,
                                fontSize = 19.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (videos.isEmpty()) str.t("סרטיית וידאו ומסך קולנוע מקומי", "Local Video & Movie Cinema")
                                else "${videos.size} ${str.t("סרטונים", "videos")} • ${movieVideos.size} ${str.t("סרטים", "movies")} • ${String.format("%.1f", totalGb)} GB",
                                color = SpotifySubtle,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = {
                            runCatching { pickVideosLauncher.launch(arrayOf("video/*")) }
                        }) {
                            Icon(Icons.Rounded.Add, str.t("הוסף סרטונים ידנית", "Pick Videos"), tint = SpotifyWhite)
                        }
                        IconButton(onClick = { gridView = !gridView }) {
                            Icon(if (gridView) Icons.Rounded.ViewList else Icons.Rounded.GridView, "View", tint = SpotifyWhite)
                        }
                        IconButton(onClick = {
                            if (!hasPerm && videos.isEmpty()) {
                                requestVideoAccessNow()
                            } else {
                                triggerRescan()
                            }
                        }) {
                            Icon(Icons.Rounded.Refresh, "Rescan", tint = SpotifyGreen)
                        }
                    }
                }

                // Permission Prompt Card when no automatic permission AND no manually picked videos yet
                if (!hasPerm && videos.isEmpty()) {
                    item(key = "vid_perm_card") {
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(18.dp),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = SpotifyDarkSurface)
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
                                    colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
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
                                .clip(RoundedCornerShape(10.dp))
                                .background(SpotifyCard)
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

                    // 3. Folder Filter Chips (All, Movies, + actual device folders)
                    item(key = "vid_folders") {
                        Spacer(Modifier.height(8.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                val sel = selectedFolder == "__ALL__"
                                Box(
                                    modifier = Modifier.clip(RoundedCornerShape(50))
                                        .background(if (sel) SpotifyGreen else SpotifyCard)
                                        .clickable { selectedFolder = "__ALL__" }
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                ) {
                                    Text("${str.t("הכל", "All")} (${videos.size})", color = if (sel) Color.Black else SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
                                    modifier = Modifier.clip(RoundedCornerShape(50))
                                        .background(if (sel) SpotifyGreen else SpotifyCard)
                                        .clickable { selectedFolder = folder }
                                        .padding(horizontal = 13.dp, vertical = 7.dp)
                                ) {
                                    Text(folder, color = if (sel) Color.Black else SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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

                    if (isScanning && videos.isEmpty()) {
                        item(key = "vid_loading") {
                            Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = SpotifyGreen)
                            }
                        }
                    } else if (videos.isEmpty()) {
                        item(key = "vid_empty") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(40.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Rounded.Movie, null, tint = SpotifySubtle, modifier = Modifier.size(52.dp))
                                Spacer(Modifier.height(10.dp))
                                Text(str.t("לא נמצאו קובצי וידאו במכשיר", "No video files found on device"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Spacer(Modifier.height(6.dp))
                                Text(str.t("צלם סרטון או הורד סרט למכשיר ולחץ על רענון.", "Record or save videos on your device and tap refresh."), color = SpotifySubtle, fontSize = 12.5.sp, textAlign = TextAlign.Center)
                            }
                        }
                    } else {
                        // 5. Continue Watching Shelf
                        if (continueWatching.isNotEmpty() && searchQuery.isBlank() && selectedFolder == "__ALL__") {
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
                                                    activeMovieState = continueWatching to idx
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

                        // 6. Dedicated Cinema Movies Shelf (Videos >= 8 min or Movies folder)
                        if (movieVideos.isNotEmpty() && searchQuery.isBlank() && selectedFolder == "__ALL__") {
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
                                                    activeMovieState = movieVideos to idx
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

                        // 7. Main All-Videos Grid / List Header
                        item(key = "vid_all_hdr") {
                            Spacer(Modifier.height(18.dp))
                            Text(
                                text = when (selectedFolder) {
                                    "__ALL__" -> str.t("כל קובצי הווידאו (${filteredVideos.size})", "All Videos (${filteredVideos.size})")
                                    "__MOVIES__" -> str.t("סרטים (${filteredVideos.size})", "Movies (${filteredVideos.size})")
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
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(SpotifyDarkSurface)
                                                .spotifyPressClickable(pressedScale = 0.97f) {
                                                    val idx = filteredVideos.indexOfFirst { it.id == vid.id }.coerceAtLeast(0)
                                                    activeMovieState = filteredVideos to idx
                                                }
                                        ) {
                                            Box(modifier = Modifier.fillMaxWidth().aspectRatio(16f / 10f)) {
                                                DeviceVideoThumbnail(vid, Modifier.fillMaxSize())
                                                if (vid.qualityBadge.isNotBlank()) {
                                                    Box(
                                                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                                                            .clip(RoundedCornerShape(4.dp)).background(Color(0xCCD81B60))
                                                            .padding(horizontal = 5.dp, vertical = 1.5.dp)
                                                    ) { Text(vid.qualityBadge, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black) }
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
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 4.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(SpotifyDarkSurface)
                                        .spotifyPressClickable(pressedScale = 0.98f) {
                                            val idx = filteredVideos.indexOfFirst { it.id == vid.id }.coerceAtLeast(0)
                                            activeMovieState = filteredVideos to idx
                                        }
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(modifier = Modifier.width(106.dp).height(62.dp)) {
                                        DeviceVideoThumbnail(vid, Modifier.fillMaxSize())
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

    // Video Details / Actions Bottom Sheet
    detailsVideo?.let { vid ->
        val savedPos = progressMap[vid.id] ?: 0L
        ModalBottomSheet(
            onDismissRequest = { detailsVideo = null },
            containerColor = SpotifyDarkSurface,
            contentColor = SpotifyWhite
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 26.dp)) {
                Text(vid.title, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                val dims = if (vid.width > 0 && vid.height > 0) "${vid.width}×${vid.height} • " else ""
                Text("$dims${fmtVideoDuration(vid.durationMs)} • ${vid.sizeMbLabel} • ${vid.folderName}", color = SpotifySubtle, fontSize = 12.sp)
                HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 12.dp))

                if (savedPos >= 3_000L) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                            detailsVideo = null
                            val idx = filteredVideos.indexOfFirst { it.id == vid.id }.coerceAtLeast(0)
                            activeMovieState = filteredVideos to idx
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
                        activeMovieState = filteredVideos to idx
                    }.padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Replay, null, tint = SpotifyWhite, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(str.t("נגן מההתחלה", "Play from Beginning"), color = SpotifyWhite, fontWeight = FontWeight.Medium, fontSize = 14.5.sp)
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
            }
        }
    }

}

/**
 * Full-Featured Local Movie & Video Player Dialog:
 * - Dedicated ExoPlayer (pauses background Sonify music automatically)
 * - 100% Edge-to-Edge Dialog window with display-cutout support (zero sideways shift or cutoff!)
 * - Fully adaptive HUD via BoxWithConstraints + safeDrawingPadding() for every screen size,
 *   aspect ratio, orientation (portrait & landscape), notch/punch-hole, and split-screen window
 * - Auto-hiding cinema HUD, double-tap left/right to skip ±10s, functional SeekBar
 * - ±10s & ±30s skip buttons, Prev/Next video, Playback Speed, Fit/Zoom/Stretch, Rotation & Screen Lock
 * - Persistent resume-position memory ("Continue Watching")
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
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Sonify")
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

@Composable
private fun DeviceMoviePlayerContent(
    videos: List<DeviceVideoItem>,
    startIndex: Int,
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

    var currentIdx by remember(videos, startIndex) { mutableIntStateOf(startIndex.coerceIn(0, videos.lastIndex)) }
    val currentVideo = videos.getOrElse(currentIdx) { videos.first() }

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

    // Live decoded video dimensions for exact screen-shape Auto-Fit
    var decodedVideoW by remember(currentVideo.id) { mutableIntStateOf(currentVideo.width.coerceAtLeast(0)) }
    var decodedVideoH by remember(currentVideo.id) { mutableIntStateOf(currentVideo.height.coerceAtLeast(0)) }

    var showControls by remember { mutableStateOf(true) }
    var controlsTouchTick by remember { mutableIntStateOf(0) }
    var isScreenLocked by remember { mutableStateOf(false) }
    var isLandscape by remember { mutableStateOf(currentVideo.width >= currentVideo.height) }

    // 0=AUTO SMART FIT, 1=FIT, 2=ZOOM, 3=FILL
    var resizeModeIdx by remember { mutableIntStateOf(0) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var isHold2xActive by remember { mutableStateOf(false) }
    var skipFeedbackText by remember { mutableStateOf<String?>(null) }

    // New Pro Cinema Features state
    var repeatCurrentVideo by remember { mutableStateOf(false) }
    var loopPointAMs by remember(currentVideo.id) { mutableStateOf<Long?>(null) }
    var loopPointBMs by remember(currentVideo.id) { mutableStateOf<Long?>(null) }
    var isMuted by remember { mutableStateOf(false) }
    var audioBoostDb by remember { mutableIntStateOf(0) } // 0..12 dB
    var isMirrorFlipped by remember { mutableStateOf(false) }
    var isNightWarmFilter by remember { mutableStateOf(false) }
    var extraDimAlpha by remember { mutableFloatStateOf(0f) } // 0f..0.55f
    var videoZoomScale by remember(currentVideo.id) { mutableFloatStateOf(1f) }
    var videoPanX by remember(currentVideo.id) { mutableFloatStateOf(0f) }
    var videoPanY by remember(currentVideo.id) { mutableFloatStateOf(0f) }

    // Cinema Sleep Timer state (null = off, -1L = end of video, >0L = remaining seconds)
    var sleepTimerEndOfVideo by remember { mutableStateOf(false) }
    var sleepTimerSecLeft by remember { mutableStateOf<Int?>(null) }

    // Sheets
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var showProToolsSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var isCapturingSnapshot by remember { mutableStateOf(false) }

    // OEM-proof Dialog screen coordinates
    var rootBoxX by remember { mutableIntStateOf(0) }
    var rootBoxY by remember { mutableIntStateOf(0) }
    var rootBoxW by remember { mutableIntStateOf(0) }
    var rootBoxH by remember { mutableIntStateOf(0) }
    val safePad = rememberDialogSafePadding(rootBoxX, rootBoxY, rootBoxW, rootBoxH, immersiveCinema = true)

    LaunchedEffect(isScreenLocked) {
        onScreenLockChanged(isScreenLocked)
    }

    // Subtitle (.srt / .vtt) state
    var subtitleCues by remember(currentVideo.id) { mutableStateOf<List<LocalSubtitleCue>>(emptyList()) }
    var subtitleFileName by remember(currentVideo.id) { mutableStateOf("") }
    var subtitleConfig by remember { mutableStateOf(SubtitleDisplayConfig()) }

    // Swipe gesture HUD (Left = Brightness, Right = Volume, Horizontal = Seek, Pinch = Zoom)
    var gestureHudLabel by remember { mutableStateOf<String?>(null) }
    var gestureHudFrac by remember { mutableStateOf<Float?>(null) }
    var brightnessFrac by remember {
        val cur = activity?.window?.attributes?.screenBrightness ?: -1f
        mutableFloatStateOf(if (cur in 0.05f..1f) cur else 0.55f)
    }
    var volumeFrac by remember { mutableFloatStateOf(vm.audioEngine.getSystemVolumeFraction()) }
    var swipeSeekTargetMs by remember { mutableLongStateOf(-1L) }

    // LoudnessEnhancer Audio Boost (0..+12 dB)
    val loudnessEnhancer = remember { mutableStateOf<LoudnessEnhancer?>(null) }
    LaunchedEffect(audioBoostDb, moviePlayer.audioSessionId) {
        val sessionId = moviePlayer.audioSessionId
        if (sessionId > 0) {
            runCatching {
                if (audioBoostDb > 0) {
                    val le = loudnessEnhancer.value ?: LoudnessEnhancer(sessionId).also { loudnessEnhancer.value = it }
                    le.setTargetGain(audioBoostDb * 100) // mB (100 mB = 1 dB)
                    le.enabled = true
                } else {
                    loudnessEnhancer.value?.enabled = false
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
    val latestSleepEndOfVideo by rememberUpdatedState(sleepTimerEndOfVideo)

    // Pause background Sonify music while watching local movie & keep screen on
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
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    val d = moviePlayer.duration
                    if (d > 0L) durationMs = d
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
                        currentIdx + 1 < videos.size -> {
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
            runCatching {
                DeviceVideoProgressStore.savePosition(
                    context,
                    currentVideo.id,
                    moviePlayer.currentPosition,
                    moviePlayer.duration.coerceAtLeast(currentVideo.durationMs)
                )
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

    LaunchedEffect(isLandscape) {
        activity?.requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
    }

    // Load video & restore saved resume position
    LaunchedEffect(currentVideo.id) {
        val saved = DeviceVideoProgressStore.ensureLoaded(context)[currentVideo.id] ?: 0L
        moviePlayer.setMediaItem(MediaItem.fromUri(currentVideo.contentUri))
        moviePlayer.prepare()
        if (saved in 3_000L until (currentVideo.durationMs - 5_000L).coerceAtLeast(4_000L)) {
            moviePlayer.seekTo(saved)
            positionMs = saved
        } else {
            positionMs = 0L
        }
        moviePlayer.playbackParameters = PlaybackParameters(playbackSpeed)
        moviePlayer.volume = if (isMuted) 0f else 1f
        moviePlayer.playWhenReady = true
    }

    // Live position ticker + A-B loop enforcement + periodic resume save
    LaunchedEffect(currentVideo.id, loopPointAMs, loopPointBMs) {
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
            if (tick % 10 == 0 && cur > 0L) {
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

    // Auto-hide controls after 3.6 seconds while playing
    LaunchedEffect(showControls, controlsTouchTick, isPlaying, isScrubbing, showSubtitleSheet, showProToolsSheet, showQueueSheet) {
        if (showControls && isPlaying && !isScrubbing && !showSubtitleSheet && !showProToolsSheet && !showQueueSheet) {
            delay(3600L)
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
                if (ok) str.t("הפריים נשמר בגלריה (Pictures/Sonify)!", "Frame saved to Gallery (Pictures/Sonify)!")
                else str.t("לא ניתן לשמור צילום מהווידאו הזה", "Could not capture frame from this video")
            )
        }
    }

    val activeSubtitleText = remember(subtitleCues, positionMs, subtitleConfig.offsetMs, subtitleConfig.enabled) {
        if (subtitleConfig.enabled) LocalSubtitleParser.findActiveCue(subtitleCues, positionMs, subtitleConfig.offsetMs) else null
    }

    // Smart Auto-Aspect resolution based on real physical screen shape vs real decoded video ratio!
    val screenRatio = if (rootBoxW > 0 && rootBoxH > 0) rootBoxW.toFloat() / rootBoxH.toFloat() else (if (isLandscape) 16f / 9f else 9f / 16f)
    val videoRatio = if (decodedVideoW > 0 && decodedVideoH > 0) decodedVideoW.toFloat() / decodedVideoH.toFloat() else 16f / 9f
    val autoSmartResizeMode = remember(screenRatio, videoRatio) {
        val ratioDiff = kotlin.math.abs(videoRatio - screenRatio) / maxOf(videoRatio, screenRatio).coerceAtLeast(0.01f)
        // Within 20% shape match -> full-bleed ZOOM (no thin black slivers on odd aspect screens);
        // Large mismatch (e.g. vertical clip on landscape or 21:9 on 4:3) -> FIT (zero cropping!)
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
            .pointerInput(isScreenLocked, playbackSpeed) {
                detectTapGestures(
                    onTap = {
                        showControls = !showControls
                        controlsTouchTick++
                    },
                    onDoubleTap = { offset ->
                        if (!isScreenLocked) {
                            val isLeftHalf = offset.x < size.width / 2f
                            if (isLeftHalf) jumpBy(-10_000L) else jumpBy(10_000L)
                        }
                    },
                    onPress = {
                        val holdJob = scope.launch {
                            delay(380L)
                            if (!isScreenLocked && moviePlayer.isPlaying) {
                                isHold2xActive = true
                                moviePlayer.playbackParameters = PlaybackParameters(2.0f)
                            }
                        }
                        tryAwaitRelease()
                        holdJob.cancel()
                        if (isHold2xActive) {
                            isHold2xActive = false
                            moviePlayer.playbackParameters = PlaybackParameters(playbackSpeed)
                        }
                    }
                )
            }
            .pointerInput(isScreenLocked, currentVideo.id) {
                // Unified Multi-Touch Gesture Handler:
                // - 2 fingers: Pinch-to-Zoom (1.0x..3.0x) + Pan
                // - 1 finger while zoomed: Pan across zoomed frame
                // - 1 finger at 1.0x: Left vertical = Brightness, Right vertical = Volume, Horizontal = Seek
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
                            mode = 4
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                val newScale = (videoZoomScale * zoomChange).coerceIn(1f, 3.0f)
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
                                gestureHudFrac = ((videoZoomScale - 1f) / 2f).coerceIn(0f, 1f)
                                event.changes.forEach { it.consume() }
                            }
                            continue
                        }

                        if (mode == 4) continue // Wait until all fingers release after pinch

                        val c = pressed.first()
                        val dx = c.position.x - lastPos.x
                        val dy = c.position.y - lastPos.y
                        lastPos = c.position

                        if (mode == 0) {
                            val dist = kotlin.math.hypot((c.position.x - startX).toDouble(), (c.position.y - startY).toDouble()).toFloat()
                            if (dist < slop) continue
                            if (videoZoomScale > 1.05f) {
                                mode = 5
                            } else if (kotlin.math.abs(c.position.x - startX) > kotlin.math.abs(c.position.y - startY) * 1.25f) {
                                mode = 3
                            } else {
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

                    if (mode == 3 && swipeSeekTargetMs >= 0L) {
                        moviePlayer.seekTo(swipeSeekTargetMs)
                    }
                    swipeSeekTargetMs = -1L
                    gestureHudLabel = null
                    gestureHudFrac = null
                }
            }
    ) {
        // Single persistent PlayerView with Pinch-to-Zoom, Pan & Horizontal Mirror Flip (zero stutter!)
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

        // Optional Night Warm Cinema Filter & Extra Dim Overlay (zero touch interception)
        if (isNightWarmFilter) {
            Box(modifier = Modifier.fillMaxSize().background(Color(0x2EFF9E2C)))
        }
        if (extraDimAlpha > 0.01f) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = extraDimAlpha.coerceIn(0f, 0.55f))))
        }

        // Live Synced Subtitles Overlay (.srt / .vtt) inside OEM-proof safe bounds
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

        // Hold-for-2x Speed Live Floating Pill
        AnimatedVisibility(
            visible = isHold2xActive,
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
                Text("2.0x", color = SpotifyGreen, fontWeight = FontWeight.Black, fontSize = 13.sp)
            }
        }

        // Swipe Gesture Live HUD (Brightness / Volume / Horizontal Seek / Zoom)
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
                                0f to Color.Black.copy(alpha = 0.82f),
                                0.34f to Color.Black.copy(alpha = 0.16f),
                                0.66f to Color.Black.copy(alpha = 0.16f),
                                1f to Color.Black.copy(alpha = 0.90f)
                            )
                        )
                ) {
                    // OEM-proof safe container that adapts to EVERY screen shape (tiny keypad, 4:3, 16:9, 21:9, tablet!)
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
                                if (minSide >= 1080) add("1080p")
                                else if (minSide >= 720) add("720p")
                            } else if (currentVideo.qualityBadge.isNotBlank()) {
                                add(currentVideo.qualityBadge)
                            }
                            add("${currentIdx + 1}/${videos.size}")
                        }.joinToString(" • ")

                        val hasActiveProTool = repeatCurrentVideo || loopPointAMs != null ||
                            audioBoostDb > 0 || isMirrorFlipped || isNightWarmFilter ||
                            extraDimAlpha > 0.01f || sleepTimerSecLeft != null || sleepTimerEndOfVideo

                        val secondaryToolsRow: @Composable () -> Unit = {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (isTinyScreen) 4.dp else 6.dp)
                            ) {
                                // Pro Cinema Tools Drawer (A-B Loop, Audio Boost, Sleep Timer, Mirror, Night Filter, Snapshot, Frame Step)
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

                                // Subtitles (.srt / .vtt)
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
                                        .background(SpotifyGreen.copy(alpha = 0.18f))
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

                                // Speed chip
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.White.copy(alpha = 0.16f))
                                        .clickable {
                                            val steps = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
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

                                // Rotate & Lock inside single row when landscape/wide
                                if (!isCompactWidth) {
                                    Box(
                                        modifier = Modifier
                                            .size(topActionBtnSize)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.12f))
                                            .clickable { isLandscape = !isLandscape; controlsTouchTick++ },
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
                            // TOP BAR: Back Button ALWAYS inside visible safe bounds + Adaptive Status Badges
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
                                                DeviceVideoProgressStore.savePosition(context, currentVideo.id, moviePlayer.currentPosition, durationMs)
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
                                                .clickable { isLandscape = !isLandscape; controlsTouchTick++ },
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

                                // Portrait / narrow-screen clean scrollable tools row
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

                                // Active Pro Feature Status Pills (Zoom Reset / A-B Loop / Sleep Timer / Audio Boost)
                                val showStatusPills = videoZoomScale > 1.05f || loopPointAMs != null ||
                                    sleepTimerSecLeft != null || sleepTimerEndOfVideo || audioBoostDb > 0 || isMirrorFlipped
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
                                                    .background(SpotifyGreen)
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

                            // CENTER CONTROLS: Prev | -10s | Play/Pause | +10s | Next (Proportionally scaled!)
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
                                            .clickable { jumpBy(-10_000L) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Replay10, "-10s", tint = SpotifyWhite, modifier = Modifier.size(skipSize * 0.54f))
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(playSize)
                                            .clip(CircleShape)
                                            .background(SpotifyGreen)
                                            .clickable {
                                                if (moviePlayer.isPlaying) moviePlayer.pause() else moviePlayer.play()
                                                controlsTouchTick++
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = "Play/Pause",
                                            tint = Color.Black,
                                            modifier = Modifier.size(playSize * 0.58f)
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(skipSize)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.55f))
                                            .clickable { jumpBy(10_000L) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Forward10, "+10s", tint = SpotifyWhite, modifier = Modifier.size(skipSize * 0.54f))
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

                            // BOTTOM PROGRESS BAR & QUICK CONTROLS (100% inside visible screen on every device!)
                            Column(
                                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    val effDur = durationMs.coerceAtLeast(1L)
                                    val frac = if (isScrubbing) scrubFrac else (positionMs.toFloat() / effDur.toFloat()).coerceIn(0f, 1f)
                                    val displayPos = (frac * effDur).toLong()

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
                                                "-30s",
                                                color = SpotifyWhite.copy(alpha = 0.88f),
                                                fontSize = if (isTinyScreen || isUltraNarrow) 10.sp else 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color.White.copy(alpha = 0.15f))
                                                    .clickable { jumpBy(-30_000L) }
                                                    .padding(horizontal = if (isTinyScreen) 7.dp else 9.dp, vertical = 3.5.dp)
                                            )
                                            Text(
                                                str.t("המשך כאודיו", "Audio Only"),
                                                color = SpotifyGreen,
                                                fontSize = if (isTinyScreen || isUltraNarrow) 10.sp else 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(SpotifyGreen.copy(alpha = 0.20f))
                                                    .clickable { switchToBackgroundAudioOnly() }
                                                    .padding(horizontal = if (isTinyScreen) 7.dp else 10.dp, vertical = 3.5.dp)
                                            )
                                            Text(
                                                "+30s",
                                                color = SpotifyWhite.copy(alpha = 0.88f),
                                                fontSize = if (isTinyScreen || isUltraNarrow) 10.sp else 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color.White.copy(alpha = 0.15f))
                                                    .clickable { jumpBy(30_000L) }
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
                                        Text(
                                            fmtVideoDuration(effDur),
                                            color = SpotifyWhite.copy(alpha = 0.86f),
                                            fontSize = if (isTinyScreen || isUltraNarrow) 10.5.sp else 12.sp,
                                            fontWeight = FontWeight.Bold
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

    if (showProToolsSheet) {
        CinemaProToolsSheet(
            str = str,
            resizeModeIdx = resizeModeIdx,
            resizeModeLabels = resizeModeLabels,
            activeResizeLabel = activeResizeChipLabel,
            repeatCurrentVideo = repeatCurrentVideo,
            loopPointAMs = loopPointAMs,
            loopPointBMs = loopPointBMs,
            currentPositionMs = positionMs,
            audioBoostDb = audioBoostDb,
            isMirrorFlipped = isMirrorFlipped,
            isNightWarmFilter = isNightWarmFilter,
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
            onToggleMirror = { isMirrorFlipped = !isMirrorFlipped },
            onToggleNightWarm = { isNightWarmFilter = !isNightWarmFilter },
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
            onDismiss = { showProToolsSheet = false }
        )
    }

    if (showQueueSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            containerColor = SpotifyDarkSurface,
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
                                .background(if (isCur) Color(0xFF1A3A2E) else SpotifyCard)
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
private fun CinemaProToolsSheet(
    str: AppStrings,
    resizeModeIdx: Int,
    resizeModeLabels: List<String>,
    activeResizeLabel: String,
    repeatCurrentVideo: Boolean,
    loopPointAMs: Long?,
    loopPointBMs: Long?,
    currentPositionMs: Long,
    audioBoostDb: Int,
    isMirrorFlipped: Boolean,
    isNightWarmFilter: Boolean,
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
    onToggleMirror: () -> Unit,
    onToggleNightWarm: () -> Unit,
    onChangeExtraDim: (Float) -> Unit,
    onSetSleepMinutes: (Int) -> Unit,
    onSetSleepEndOfVideo: () -> Unit,
    onStepFrame: (Long) -> Unit,
    onTakeSnapshot: () -> Unit,
    onResetZoom: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SpotifyDarkSurface,
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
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
                Text(str.t("כלי קולנוע מתקדמים", "Pro Cinema Tools"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                Text(str.t("לחיצה ארוכה = 2x • צביטה = זום", "Hold = 2x • Pinch = Zoom"), color = SpotifySubtle, fontSize = 11.sp)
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

            // 2. Audio Boost (+0..+12dB)
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(str.t("הגברת שמע (Audio Boost)", "Audio Volume Boost"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                    Text(if (audioBoostDb > 0) "+${audioBoostDb} dB" else str.t("כבוי", "OFF"), color = if (audioBoostDb > 0) SpotifyGreen else SpotifySubtle, fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                }
                Slider(
                    value = audioBoostDb.toFloat(),
                    onValueChange = { onChangeAudioBoost(it.toInt()) },
                    valueRange = 0f..12f,
                    steps = 11,
                    colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
                )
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
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
                    )
                }
            }

            // 4. Visual Comfort: Mirror Flip, Night Warm Filter & Extra Dim
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(str.t("תצוגה, לילה ושיקוף", "Display, Night Mode & Mirror"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isMirrorFlipped,
                        onClick = onToggleMirror,
                        label = { Text(str.t("שיקוף אופקי", "Mirror Flip"), fontSize = 12.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = isNightWarmFilter,
                        onClick = onToggleNightWarm,
                        label = { Text(str.t("סינון אור כחול", "Night Warm"), fontSize = 12.sp) },
                        modifier = Modifier.weight(1f)
                    )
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
                        colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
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
