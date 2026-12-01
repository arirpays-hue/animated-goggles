@file:kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@file:androidx.annotation.OptIn(UnstableApi::class)

package com.sonify.app

import android.Manifest
import android.app.Activity
import android.app.PictureInPictureParams
import android.util.Rational
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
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
    DisposableEffect(view, immersiveCinema) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) {
            runCatching {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.setDimAmount(0f)
                window.setBackgroundDrawableResource(android.R.color.transparent)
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
                if (immersiveCinema) {
                    controller.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
        onDispose {
            if (immersiveCinema && window != null) {
                runCatching {
                    WindowCompat.getInsetsController(window, view)
                        .show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
    }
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SpotifyBlack)
                .background(
                    Brush.verticalGradient(
                        0f to Color(0xFF2B0E1D),
                        0.22f to Color(0xFF121212),
                        1f to SpotifyBlack
                    )
                )
                .safeDrawingPadding()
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
    val scope = rememberCoroutineScope()
    val isEn = str.isEn

    var currentIdx by remember(videos, startIndex) { mutableIntStateOf(startIndex.coerceIn(0, videos.lastIndex)) }
    val currentVideo = videos.getOrElse(currentIdx) { videos.first() }

    val moviePlayer = remember {
        ExoPlayer.Builder(context.applicationContext).build()
    }

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(false) }
    var positionMs by remember(currentVideo.id) { mutableLongStateOf(0L) }
    var durationMs by remember(currentVideo.id) { mutableLongStateOf(currentVideo.durationMs.coerceAtLeast(1L)) }
    var isScrubbing by remember(currentVideo.id) { mutableStateOf(false) }
    var scrubFrac by remember(currentVideo.id) { mutableFloatStateOf(0f) }

    var showControls by remember { mutableStateOf(true) }
    var controlsTouchTick by remember { mutableIntStateOf(0) }
    var isScreenLocked by remember { mutableStateOf(false) }
    var isLandscape by remember { mutableStateOf(currentVideo.width >= currentVideo.height) }
    var resizeModeIdx by remember { mutableIntStateOf(0) } // 0=FIT, 1=ZOOM, 2=FILL
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var skipFeedbackText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(isScreenLocked) {
        onScreenLockChanged(isScreenLocked)
    }

    // Subtitle (.srt / .vtt) state
    var subtitleCues by remember(currentVideo.id) { mutableStateOf<List<LocalSubtitleCue>>(emptyList()) }
    var subtitleFileName by remember(currentVideo.id) { mutableStateOf("") }
    var subtitleConfig by remember { mutableStateOf(SubtitleDisplayConfig()) }
    var showSubtitleSheet by remember { mutableStateOf(false) }

    // Swipe gesture HUD (Left = Brightness, Right = Volume, Horizontal = Seek)
    var gestureHudLabel by remember { mutableStateOf<String?>(null) }
    var gestureHudFrac by remember { mutableStateOf<Float?>(null) }
    var brightnessFrac by remember {
        val cur = activity?.window?.attributes?.screenBrightness ?: -1f
        mutableFloatStateOf(if (cur in 0.05f..1f) cur else 0.55f)
    }
    var volumeFrac by remember { mutableFloatStateOf(vm.audioEngine.getSystemVolumeFraction()) }
    var swipeSeekTargetMs by remember { mutableLongStateOf(-1L) }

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

    val resizeModes = listOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT to str.t("התאם", "Fit"),
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM to str.t("מלא מסך", "Zoom"),
        AspectRatioFrameLayout.RESIZE_MODE_FILL to str.t("מתיחה", "Fill")
    )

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
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    val d = moviePlayer.duration
                    if (d > 0L) durationMs = d
                }
                if (playbackState == Player.STATE_ENDED) {
                    DeviceVideoProgressStore.savePosition(context, currentVideo.id, durationMs, durationMs)
                    if (currentIdx + 1 < videos.size) {
                        currentIdx++
                    } else {
                        showControls = true
                    }
                }
            }
        }
        moviePlayer.addListener(listener)
        onDispose {
            onScreenLockChanged(false)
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
        moviePlayer.playWhenReady = true
    }

    // Live position ticker + periodic resume save
    LaunchedEffect(currentVideo.id) {
        var tick = 0
        while (isActive) {
            val cur = moviePlayer.currentPosition.coerceAtLeast(0L)
            val dur = moviePlayer.duration.takeIf { it > 0L } ?: currentVideo.durationMs.coerceAtLeast(1L)
            if (!isScrubbing && swipeSeekTargetMs < 0L) positionMs = cur
            durationMs = dur
            tick++
            if (tick % 8 == 0 && cur > 0L) {
                DeviceVideoProgressStore.savePosition(context, currentVideo.id, cur, dur)
            }
            delay(300L)
        }
    }

    // Auto-hide controls after 3.6 seconds while playing
    LaunchedEffect(showControls, controlsTouchTick, isPlaying, isScrubbing, showSubtitleSheet) {
        if (showControls && isPlaying && !isScrubbing && !showSubtitleSheet) {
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
        skipFeedbackText = if (sec > 0) "+${sec}s" else "${sec}s"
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
                val ratioW = currentVideo.width.takeIf { it > 0 } ?: 16
                val ratioH = currentVideo.height.takeIf { it > 0 } ?: 9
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

    val activeSubtitleText = remember(subtitleCues, positionMs, subtitleConfig.offsetMs, subtitleConfig.enabled) {
        if (subtitleConfig.enabled) LocalSubtitleParser.findActiveCue(subtitleCues, positionMs, subtitleConfig.offsetMs) else null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(isScreenLocked) {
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
                    }
                )
            }
            .pointerInput(isScreenLocked, currentVideo.id) {
                // Swipe Gestures: Left Vertical = Brightness, Right Vertical = Volume, Horizontal = Seek!
                var dragMode = 0 // 0=undecided, 1=brightness, 2=volume, 3=horizontal seek
                var startX = 0f
                var totalDx = 0f
                var startPosAtDrag = 0L
                detectDragGestures(
                    onDragStart = { startOffset ->
                        if (isScreenLocked) return@detectDragGestures
                        dragMode = 0
                        startX = startOffset.x
                        totalDx = 0f
                        startPosAtDrag = moviePlayer.currentPosition.coerceAtLeast(0L)
                        volumeFrac = vm.audioEngine.getSystemVolumeFraction()
                    },
                    onDrag = { change, dragAmount ->
                        if (isScreenLocked) return@detectDragGestures
                        change.consume()
                        if (dragMode == 0) {
                            if (kotlin.math.abs(dragAmount.x) > kotlin.math.abs(dragAmount.y) * 1.25f) {
                                dragMode = 3
                            } else {
                                dragMode = if (startX < size.width / 2f) 1 else 2
                            }
                        }
                        when (dragMode) {
                            1 -> {
                                val delta = -dragAmount.y / (size.height.toFloat().coerceAtLeast(300f) * 0.72f)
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
                                val delta = -dragAmount.y / (size.height.toFloat().coerceAtLeast(300f) * 0.72f)
                                volumeFrac = (volumeFrac + delta).coerceIn(0f, 1f)
                                vm.setVolumeFromDevicesSheet(volumeFrac)
                                gestureHudLabel = "${str.t("עוצמה", "Volume")} ${(volumeFrac * 100).toInt()}%"
                                gestureHudFrac = volumeFrac
                            }
                            3 -> {
                                totalDx += dragAmount.x
                                val seekDeltaMs = ((totalDx / size.width.toFloat().coerceAtLeast(300f)) * 90_000f).toLong()
                                val target = (startPosAtDrag + seekDeltaMs).coerceIn(0L, durationMs)
                                swipeSeekTargetMs = target
                                positionMs = target
                                val secDelta = (seekDeltaMs / 1000L).toInt()
                                val sign = if (secDelta >= 0) "+" else ""
                                gestureHudLabel = "${fmtVideoDuration(target)}  (${sign}${secDelta}s)"
                                gestureHudFrac = if (durationMs > 0L) (target.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                            }
                        }
                    },
                    onDragEnd = {
                        if (dragMode == 3 && swipeSeekTargetMs >= 0L) {
                            moviePlayer.seekTo(swipeSeekTargetMs)
                        }
                        swipeSeekTargetMs = -1L
                        gestureHudLabel = null
                        gestureHudFrac = null
                        dragMode = 0
                    },
                    onDragCancel = {
                        swipeSeekTargetMs = -1L
                        gestureHudLabel = null
                        gestureHudFrac = null
                        dragMode = 0
                    }
                )
            }
    ) {
        // Single persistent PlayerView (never destroyed on orientation/resize change -> 0 audio stutter!)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        layoutDirection = View.LAYOUT_DIRECTION_LTR
                        setBackgroundColor(AndroidColor.BLACK)
                        setShutterBackgroundColor(AndroidColor.BLACK)
                        useController = false
                        resizeMode = resizeModes[resizeModeIdx].first
                        player = moviePlayer
                    }
                },
                update = { pv ->
                    pv.resizeMode = resizeModes[resizeModeIdx].first
                    if (pv.player !== moviePlayer) pv.player = moviePlayer
                },
                modifier = Modifier.fillMaxSize().clipToBounds()
            )
        }

        // Live Synced Subtitles Overlay (.srt / .vtt) inside safe drawing bounds
        CinemaSubtitleOverlay(
            text = activeSubtitleText,
            config = subtitleConfig,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(bottom = if (showControls) 88.dp else 20.dp)
        )

        if (isBuffering) {
            CircularProgressIndicator(
                color = SpotifyGreen,
                strokeWidth = 3.dp,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Swipe Gesture Live HUD (Brightness / Volume / Horizontal Seek)
        gestureHudLabel?.let { label ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.80f))
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(label, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                gestureHudFrac?.let { f ->
                    Spacer(Modifier.height(8.dp))
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        LinearProgressIndicator(
                            progress = { f },
                            modifier = Modifier.width(150.dp).height(5.dp).clip(RoundedCornerShape(50)),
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
                    .padding(horizontal = 22.dp, vertical = 12.dp)
            ) {
                Text(
                    text = skipFeedbackText.orEmpty(),
                    color = SpotifyGreen,
                    fontWeight = FontWeight.Black,
                    fontSize = 24.sp
                )
            }
        }

        // Normative Screen-Shape & Cutout-Adaptive Cinema Player HUD
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.fillMaxSize()
        ) {
            if (isScreenLocked) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .padding(18.dp)
                ) {
                    Button(
                        onClick = { isScreenLocked = false; controlsTouchTick++ },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Black.copy(alpha = 0.78f), contentColor = SpotifyGreen),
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
                                0f to Color.Black.copy(alpha = 0.80f),
                                0.34f to Color.Black.copy(alpha = 0.18f),
                                0.66f to Color.Black.copy(alpha = 0.18f),
                                1f to Color.Black.copy(alpha = 0.88f)
                            )
                        )
                ) {
                    // Safe-area-aware adaptive container (respects status bar, nav/gesture bar AND camera cutout!)
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .safeDrawingPadding()
                    ) {
                        val availW = maxWidth
                        val availH = maxHeight
                        val minDim = if (availW < availH) availW else availH
                        val isCompactWidth = availW < 500.dp
                        val isUltraNarrow = availW < 380.dp
                        val isShortHeight = availH < 340.dp

                        val hPad = (availW * 0.025f).coerceIn(10.dp, 22.dp)
                        val vPad = (availH * 0.022f).coerceIn(6.dp, 16.dp)
                        val topActionBtnSize = if (isCompactWidth || isShortHeight) 34.dp else 38.dp
                        val playSize = (minDim * 0.175f).coerceIn(54.dp, 72.dp)
                        val skipSize = (minDim * 0.138f).coerceIn(44.dp, 58.dp)
                        val prevNextSize = (minDim * 0.118f).coerceIn(40.dp, 50.dp)
                        val centerGap = (availW * 0.024f).coerceIn(8.dp, 22.dp)

                        val videoSubtitleMeta = buildList {
                            add(currentVideo.folderName)
                            if (currentVideo.qualityBadge.isNotBlank()) add(currentVideo.qualityBadge)
                            add("${currentIdx + 1}/${videos.size}")
                        }.joinToString(" • ")

                        val secondaryToolsRow: @Composable () -> Unit = {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                // Subtitles (.srt / .vtt)
                                IconButton(
                                    onClick = { showSubtitleSheet = true; controlsTouchTick++ },
                                    modifier = Modifier.size(topActionBtnSize)
                                ) {
                                    Icon(
                                        Icons.Rounded.Subtitles,
                                        str.t("כתוביות", "Subtitles"),
                                        tint = if (subtitleCues.isNotEmpty() && subtitleConfig.enabled) SpotifyGreen else SpotifyWhite,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                // Audio-only background playback
                                IconButton(
                                    onClick = { switchToBackgroundAudioOnly() },
                                    modifier = Modifier.size(topActionBtnSize)
                                ) {
                                    Icon(Icons.Rounded.Headphones, str.t("אודיו ברקע", "Background Audio"), tint = SpotifyGreen, modifier = Modifier.size(20.dp))
                                }
                                // PiP window button
                                IconButton(
                                    onClick = { tryEnterPipMode() },
                                    modifier = Modifier.size(topActionBtnSize)
                                ) {
                                    Icon(Icons.Rounded.PictureInPictureAlt, "PiP", tint = SpotifyWhite, modifier = Modifier.size(19.dp))
                                }
                                // Speed chip
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.White.copy(alpha = 0.16f))
                                        .clickable {
                                            val steps = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                                            val nextIdx = (steps.indexOf(playbackSpeed) + 1) % steps.size
                                            playbackSpeed = steps[nextIdx]
                                            moviePlayer.playbackParameters = PlaybackParameters(playbackSpeed)
                                            controlsTouchTick++
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp)
                                ) {
                                    Text("${playbackSpeed}x", color = if (playbackSpeed != 1f) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                                }
                                // Fit / Zoom / Fill chip
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.White.copy(alpha = 0.16f))
                                        .clickable {
                                            resizeModeIdx = (resizeModeIdx + 1) % resizeModes.size
                                            controlsTouchTick++
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp)
                                ) {
                                    Text(resizeModes[resizeModeIdx].second, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                }
                                // Rotate & Lock inside single row when landscape/wide
                                if (!isCompactWidth) {
                                    IconButton(
                                        onClick = { isLandscape = !isLandscape; controlsTouchTick++ },
                                        modifier = Modifier.size(topActionBtnSize)
                                    ) {
                                        Icon(Icons.Rounded.ScreenRotation, "Rotate", tint = SpotifyWhite, modifier = Modifier.size(19.dp))
                                    }
                                    IconButton(
                                        onClick = { isScreenLocked = true; controlsTouchTick++ },
                                        modifier = Modifier.size(topActionBtnSize)
                                    ) {
                                        Icon(Icons.Rounded.Lock, "Lock", tint = SpotifyWhite, modifier = Modifier.size(19.dp))
                                    }
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = hPad, vertical = vPad)
                        ) {
                            // TOP BAR: Exit Arrow ALWAYS inside safe bounds + Adaptive Portrait/Landscape Tool Layout
                            Column(
                                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = {
                                            DeviceVideoProgressStore.savePosition(context, currentVideo.id, moviePlayer.currentPosition, durationMs)
                                            onDismiss()
                                        },
                                        modifier = Modifier
                                            .size(if (isCompactWidth) 38.dp else 40.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.52f))
                                    ) {
                                        Icon(
                                            imageVector = if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                                            contentDescription = str.back,
                                            tint = SpotifyWhite,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                        Text(
                                            currentVideo.title,
                                            color = SpotifyWhite,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = if (isCompactWidth) 14.sp else 15.sp,
                                            maxLines = 1,
                                            modifier = Modifier.basicMarquee()
                                        )
                                        Text(
                                            videoSubtitleMeta,
                                            color = SpotifyWhite.copy(alpha = 0.78f),
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isCompactWidth) {
                                        IconButton(
                                            onClick = { isLandscape = !isLandscape; controlsTouchTick++ },
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(Icons.Rounded.ScreenRotation, "Rotate", tint = SpotifyWhite, modifier = Modifier.size(20.dp))
                                        }
                                        IconButton(
                                            onClick = { isScreenLocked = true; controlsTouchTick++ },
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(Icons.Rounded.Lock, "Lock", tint = SpotifyWhite, modifier = Modifier.size(20.dp))
                                        }
                                    } else {
                                        Box(modifier = Modifier.widthIn(max = availW * 0.58f)) {
                                            secondaryToolsRow()
                                        }
                                    }
                                }

                                // Portrait / narrow-screen second clean action row
                                if (isCompactWidth) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(50))
                                            .background(Color.Black.copy(alpha = 0.45f))
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        secondaryToolsRow()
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
                                    IconButton(
                                        onClick = {
                                            if (currentIdx > 0) {
                                                DeviceVideoProgressStore.savePosition(context, currentVideo.id, moviePlayer.currentPosition, durationMs)
                                                currentIdx--
                                            } else {
                                                moviePlayer.seekTo(0L)
                                            }
                                            controlsTouchTick++
                                        },
                                        modifier = Modifier.size(prevNextSize).clip(CircleShape).background(Color.Black.copy(alpha = 0.48f))
                                    ) {
                                        Icon(Icons.Rounded.SkipPrevious, "Previous", tint = SpotifyWhite, modifier = Modifier.size(prevNextSize * 0.62f))
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(skipSize)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.52f))
                                            .clickable { jumpBy(-10_000L) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Replay10, "-10s", tint = SpotifyWhite, modifier = Modifier.size(skipSize * 0.52f))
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
                                            .background(Color.Black.copy(alpha = 0.52f))
                                            .clickable { jumpBy(10_000L) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Forward10, "+10s", tint = SpotifyWhite, modifier = Modifier.size(skipSize * 0.52f))
                                    }

                                    IconButton(
                                        onClick = {
                                            if (currentIdx + 1 < videos.size) {
                                                DeviceVideoProgressStore.savePosition(context, currentVideo.id, moviePlayer.currentPosition, durationMs)
                                                currentIdx++
                                                controlsTouchTick++
                                            }
                                        },
                                        enabled = currentIdx + 1 < videos.size,
                                        modifier = Modifier.size(prevNextSize).clip(CircleShape).background(Color.Black.copy(alpha = 0.48f))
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

                            // BOTTOM PROGRESS BAR & QUICK ±30s + BACKGROUND AUDIO PILL (100% visible above gesture bar!)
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
                                            fontSize = if (isUltraNarrow) 11.sp else 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(if (isUltraNarrow) 5.dp else 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                "-30s",
                                                color = SpotifyWhite.copy(alpha = 0.88f),
                                                fontSize = if (isUltraNarrow) 10.5.sp else 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color.White.copy(alpha = 0.14f))
                                                    .clickable { jumpBy(-30_000L) }
                                                    .padding(horizontal = if (isUltraNarrow) 7.dp else 9.dp, vertical = 4.dp)
                                            )
                                            Text(
                                                str.t("המשך כאודיו", "Audio Only"),
                                                color = SpotifyGreen,
                                                fontSize = if (isUltraNarrow) 10.sp else 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(SpotifyGreen.copy(alpha = 0.18f))
                                                    .clickable { switchToBackgroundAudioOnly() }
                                                    .padding(horizontal = if (isUltraNarrow) 8.dp else 10.dp, vertical = 4.dp)
                                            )
                                            Text(
                                                "+30s",
                                                color = SpotifyWhite.copy(alpha = 0.88f),
                                                fontSize = if (isUltraNarrow) 10.5.sp else 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color.White.copy(alpha = 0.14f))
                                                    .clickable { jumpBy(30_000L) }
                                                    .padding(horizontal = if (isUltraNarrow) 7.dp else 9.dp, vertical = 4.dp)
                                            )
                                        }
                                        Text(
                                            fmtVideoDuration(effDur),
                                            color = SpotifyWhite.copy(alpha = 0.84f),
                                            fontSize = if (isUltraNarrow) 11.sp else 12.sp,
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
}

private fun fmtVideoDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
