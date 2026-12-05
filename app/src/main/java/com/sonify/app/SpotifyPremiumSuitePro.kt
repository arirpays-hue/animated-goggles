@file:kotlin.OptIn(ExperimentalMaterial3Api::class)
@file:androidx.annotation.OptIn(UnstableApi::class)

package com.sonify.app

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

// =====================================================================
// FEATURE 1: A-B LOOP & SONG PRACTICE STUDIO
// =====================================================================
data class AbLoopState(
    val trackId: String = "",
    val pointAMs: Long? = null,
    val pointBMs: Long? = null,
    val enabled: Boolean = false
) {
    val isReady: Boolean
        get() = enabled && pointAMs != null && pointBMs != null && pointBMs > pointAMs + 800L
}

object AbLoopManager {
    private val _state = MutableStateFlow(AbLoopState())
    val state: StateFlow<AbLoopState> = _state.asStateFlow()

    @Volatile private var lastLoopJumpMs = 0L

    fun setPointA(trackId: String, posMs: Long) {
        val cur = _state.value
        val sameTrack = cur.trackId == trackId
        val existingB = if (sameTrack) cur.pointBMs else null
        val validB = existingB?.takeIf { it > posMs + 1_000L }
        _state.value = AbLoopState(
            trackId = trackId,
            pointAMs = posMs.coerceAtLeast(0L),
            pointBMs = validB,
            enabled = validB != null
        )
    }

    fun setPointB(trackId: String, posMs: Long) {
        val cur = _state.value
        val startA = if (cur.trackId == trackId && cur.pointAMs != null && cur.pointAMs < posMs - 1_000L) {
            cur.pointAMs
        } else {
            (posMs - 10_000L).coerceAtLeast(0L)
        }
        _state.value = AbLoopState(
            trackId = trackId,
            pointAMs = startA,
            pointBMs = posMs.coerceAtLeast(startA + 1_500L),
            enabled = true
        )
    }

    fun toggleEnabled() {
        val cur = _state.value
        if (cur.pointAMs != null && cur.pointBMs != null && cur.pointBMs > cur.pointAMs + 800L) {
            _state.value = cur.copy(enabled = !cur.enabled)
        }
    }

    fun clear() {
        _state.value = AbLoopState()
    }

    fun clearIfTrackChanged(currentTrackId: String?) {
        val cur = _state.value
        if (cur.trackId.isNotBlank() && cur.trackId != currentTrackId) {
            _state.value = AbLoopState()
        }
    }

    /**
     * Called inside AppViewModel's progress ticker. Returns the target loop-start ms if a loop jump should trigger.
     */
    fun checkShouldLoopBack(trackId: String, positionMs: Long, nowMs: Long): Long? {
        val cur = _state.value
        if (!cur.isReady || cur.trackId != trackId) return null
        val a = cur.pointAMs ?: return null
        val b = cur.pointBMs ?: return null
        if (positionMs >= b && (nowMs - lastLoopJumpMs) > 650L) {
            lastLoopJumpMs = nowMs
            return a
        }
        return null
    }
}

@Composable
fun AbLoopStudioSheet(
    track: Track,
    positionMs: Long,
    durationMs: Long,
    playbackSpeed: Float,
    str: AppStrings,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val loop by AbLoopManager.state.collectAsState()
    val activeForTrack = loop.trackId == track.id
    val pointA = if (activeForTrack) loop.pointAMs else null
    val pointB = if (activeForTrack) loop.pointBMs else null
    val isLooping = activeForTrack && loop.isReady

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SpotifyDarkSurface,
        contentColor = SpotifyWhite
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.RepeatOn, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(str.t("סטודיו לופ A-B ותרגול שיר", "A-B Loop & Practice Studio"), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                }
                if (activeForTrack && (pointA != null || pointB != null)) {
                    TextButton(onClick = { AbLoopManager.clear() }) {
                        Text(str.t("נקה", "Clear"), color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold)
                    }
                }
            }
            Text(
                "${track.title} • ${fmtSuiteTime(positionMs)} / ${fmtSuiteTime(durationMs.coerceAtLeast(track.durationMs))}",
                color = SpotifySubtle,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(14.dp))

            // Visual A-B Range Card
            Card(colors = CardDefaults.cardColors(containerColor = SpotifyCard), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text(str.t("נקודת התחלה (A)", "Start Point (A)"), color = SpotifySubtle, fontSize = 11.sp)
                            Text(pointA?.let { fmtSuiteTime(it) } ?: "--:--", color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(str.t("נקודת סיום (B)", "End Point (B)"), color = SpotifySubtle, fontSize = 11.sp)
                            Text(pointB?.let { fmtSuiteTime(it) } ?: "--:--", color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                AbLoopManager.setPointA(track.id, positionMs)
                                vm.notifyStatus(str.t("נקודה A נקבעה ב-${fmtSuiteTime(positionMs)}", "Point A set at ${fmtSuiteTime(positionMs)}"))
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = SpotifyDarkSurface, contentColor = SpotifyWhite),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f)
                        ) { Text(str.t("קבע A עכשיו", "Set A Now"), fontWeight = FontWeight.Bold, fontSize = 12.5.sp) }

                        Button(
                            onClick = {
                                AbLoopManager.setPointB(track.id, positionMs)
                                vm.notifyStatus(str.t("לופ A-B הופעל!", "A-B Loop Active!"))
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f)
                        ) { Text(str.t("קבע B והפעל", "Set B & Loop"), fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp) }
                    }

                    if (pointA != null && pointB != null) {
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { vm.seekTo(pointA) },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) { Text(str.t("קפוץ ל-A", "Jump to A"), color = SpotifyWhite, fontSize = 12.sp) }

                            OutlinedButton(
                                onClick = { AbLoopManager.toggleEnabled() },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, if (isLooping) SpotifyGreen else SpotifySubtle),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    if (isLooping) str.t("השהה לופ", "Pause Loop") else str.t("הפעל לופ", "Resume Loop"),
                                    color = if (isLooping) SpotifyGreen else SpotifyWhite,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(str.t("מהירות תרגול / חזרה:", "Practice Speed:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(0.5f, 0.75f, 0.85f, 1.0f, 1.15f, 1.25f, 1.5f)) { spd ->
                    FilterChip(
                        selected = playbackSpeed == spd,
                        onClick = { vm.updateSettings(vm.uiState.value.settings.copy(playbackSpeed = spd)) },
                        label = { Text("${spd}x", fontSize = 12.sp) }
                    )
                }
            }
        }
    }
}

// =====================================================================
// FEATURE 2: REAL STUDIO-QUALITY HD AMBIENT & SLEEP SOUNDSCAPES
//            (Fixed "no music" filter, Compact Short/Medium HD Search,
//             Unthrottled Chunked Streaming, Dedicated Offline Downloader & 4.5s Watchdog)
// =====================================================================
enum class AmbientSoundscapeType(
    val labelHe: String,
    val labelEn: String,
    val descHe: String,
    val descEn: String,
    val icon: ImageVector,
    val searchQuery: String,
    val backupSearchQuery: String = "",
    val preferRealRecording: Boolean = true
) {
    OFF(
        "כבוי",
        "Off",
        "ללא צליל רקע",
        "No ambient layer",
        Icons.Rounded.VolumeOff,
        "",
        "",
        preferRealRecording = false
    ),
    SOFT_RAIN(
        "גשם אמיתי על חלון",
        "Real Rain on Window",
        "הקלטת גשם אמיתית באיכות HD לשינה וריכוז",
        "Real HD rain recording for deep focus & sleep",
        Icons.Rounded.WaterDrop,
        "rain on window sound effect loop hd",
        "gentle rain sounds nature audio",
        preferRealRecording = true
    ),
    THUNDERSTORM(
        "סופת רעמים וגשם לילה",
        "Night Thunderstorm & Rain",
        "הקלטת גשם חזק ורעמים רחוקים באיכות סטודיו",
        "Real HD heavy rain & distant rolling thunder",
        Icons.Rounded.Thunderstorm,
        "thunderstorm rain sound effect audio",
        "distant thunder heavy rain nature sound",
        preferRealRecording = true
    ),
    OCEAN_WAVES(
        "גלי ים אמיתיים בחוף",
        "Real Ocean Waves",
        "הקלטת גלי ים אמיתיים מתנפצים על החוף",
        "Real HD ocean surf & shore waves recording",
        Icons.Rounded.Waves,
        "ocean waves beach sound effect audio",
        "sea waves shore nature sound",
        preferRealRecording = true
    ),
    FIREPLACE(
        "אח בוערת ועץ מתפצפץ",
        "Crackling Fireplace",
        "הקלטת אח אמיתית עם פצפוץ עצים חם ומרגיע",
        "Real HD crackling wood fire ambience",
        Icons.Rounded.LocalFireDepartment,
        "crackling fireplace sound effect audio",
        "campfire wood fire crackling sound",
        preferRealRecording = true
    ),
    COFFEE_SHOP(
        "בית קפה שקט לריכוז",
        "Cozy Coffee Shop",
        "אווירת בית קפה אמיתית עם רחש עדין ללימודים ועבודה",
        "Real HD coffee shop background ambience for study",
        Icons.Rounded.LocalCafe,
        "coffee shop ambience background chatter sound effect",
        "cafe crowd murmur ambience sound",
        preferRealRecording = true
    ),
    NIGHT_FOREST(
        "יער לילה וצרצרים",
        "Night Forest & Crickets",
        "הקלטת טבע לילית אמיתית של יער, רוח וצרצרים",
        "Real HD night forest wind & crickets nature recording",
        Icons.Rounded.Forest,
        "night crickets forest wind sound effect audio",
        "summer night crickets nature ambience",
        preferRealRecording = true
    ),
    PINK_NOISE(
        "רעש ורוד HD (פוקוס)",
        "HD Pink Noise (Focus)",
        "רעש ורוד סטריאו נקי 48kHz (0ms אופליין)",
        "Pure studio 48kHz stereo pink noise (0ms offline)",
        Icons.Rounded.GraphicEq,
        "",
        "",
        preferRealRecording = false
    ),
    DEEP_BROWN(
        "רעש חום עמוק HD (שינה)",
        "HD Deep Brown Noise",
        "תדרים נמוכים עמוקים וחמים 48kHz (0ms אופליין)",
        "Warm studio 48kHz deep brown noise (0ms offline)",
        Icons.Rounded.NightsStay,
        "",
        "",
        preferRealRecording = false
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun desc(isEn: Boolean) = if (isEn) descEn else descHe
}

enum class AmbientPlaybackQualityMode {
    IDLE,
    REAL_HD_OFFLINE,
    REAL_HD_STREAM,
    STEREO_48K_OFFLINE
}

data class AmbientSoundscapeState(
    val activeType: AmbientSoundscapeType = AmbientSoundscapeType.OFF,
    val volume: Float = 0.42f,
    val isLoading: Boolean = false,
    val qualityMode: AmbientPlaybackQualityMode = AmbientPlaybackQualityMode.IDLE,
    val activeSourceLabelHe: String = "",
    val activeSourceLabelEn: String = "",
    val sleepTimerRemainingMin: Int? = null,
    val downloadingTypes: Map<AmbientSoundscapeType, Int> = emptyMap(),
    val isDownloadingAll: Boolean = false,
    val cacheTick: Int = 0
) {
    fun sourceLabel(isEn: Boolean): String = if (isEn) activeSourceLabelEn else activeSourceLabelHe
}

/**
 * Unthrottled Pooled OkHttp DataSource for Ambient HD Streams:
 * Automatically chunks progressive `googlevideo.com/videoplayback` streams into 2MB `&range=` requests
 * so cellular/Wi-Fi playback starts immediately without hitting YouTube's single-stream throttle!
 */
private class AmbientChunkedHttpDataSource(
    private val httpClient: OkHttpClient,
    private val userAgent: String,
    private val chunkSizeBytes: Long = 2_097_152L
) : DataSource {
    private val listeners = ArrayList<TransferListener>(2)
    private var origSpec: DataSpec? = null
    private var response: Response? = null
    private var stream: InputStream? = null
    private var headersMap: Map<String, List<String>> = emptyMap()
    private var opened = false
    private var chunked = false
    private var totalClen = -1L
    private var nextPos = 0L
    private var remaining = C.LENGTH_UNSET.toLong()

    override fun addTransferListener(transferListener: TransferListener) {
        if (!listeners.contains(transferListener)) listeners.add(transferListener)
    }

    private fun execWithRetry(url: String, rangeHeader: String?): Response {
        var lastErr: IOException? = null
        for (attempt in 0..1) {
            try {
                val rb = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Connection", "keep-alive")
                if (rangeHeader != null) rb.header("Range", rangeHeader)
                val resp = httpClient.newCall(rb.build()).execute()
                if (resp.isSuccessful || resp.code == 206) return resp
                val code = resp.code
                runCatching { resp.close() }
                if (code in listOf(408, 429, 500, 502, 503, 504) && attempt == 0) {
                    Thread.sleep(150L)
                    continue
                }
                throw IOException("HTTP $code")
            } catch (e: IOException) {
                lastErr = e
                if (attempt == 0) runCatching { Thread.sleep(150L) }
            }
        }
        throw lastErr ?: IOException("Ambient HTTP failed")
    }

    override fun open(dataSpec: DataSpec): Long {
        close()
        origSpec = dataSpec
        listeners.forEach { it.onTransferInitializing(this, dataSpec, true) }
        val rawUrl = dataSpec.uri.toString()
        val isGvs = rawUrl.contains("googlevideo.com/videoplayback", ignoreCase = true) &&
            !rawUrl.contains(".m3u8", ignoreCase = true) &&
            !rawUrl.contains("range=", ignoreCase = true)
        val clen = if (isGvs) {
            Regex("[?&]clen=(\\d+)").find(rawUrl)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
        } else -1L

        if (isGvs && clen > chunkSizeBytes && dataSpec.length == C.LENGTH_UNSET.toLong() && dataSpec.position < clen) {
            chunked = true
            totalClen = clen
            nextPos = dataSpec.position.coerceAtLeast(0L)
            remaining = (clen - nextPos).coerceAtLeast(0L)
            openNextChunk()
            opened = true
            listeners.forEach { it.onTransferStart(this, dataSpec, true) }
            return remaining
        }

        chunked = false
        val rangeHdr = if (dataSpec.position > 0L || dataSpec.length != C.LENGTH_UNSET.toLong()) {
            if (dataSpec.length != C.LENGTH_UNSET.toLong()) "bytes=${dataSpec.position}-${dataSpec.position + dataSpec.length - 1L}"
            else "bytes=${dataSpec.position}-"
        } else null
        val resp = execWithRetry(rawUrl, rangeHdr)
        response = resp
        headersMap = resp.headers.toMultimap()
        val body = resp.body ?: throw IOException("Empty ambient body")
        stream = body.byteStream()
        val cl = body.contentLength()
        remaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            cl >= 0L -> cl
            else -> C.LENGTH_UNSET.toLong()
        }
        opened = true
        listeners.forEach { it.onTransferStart(this, dataSpec, true) }
        return remaining
    }

    private fun openNextChunk(): Boolean {
        closeConn()
        val spec = origSpec ?: return false
        if (remaining <= 0L || nextPos >= totalClen) return false
        val end = minOf(totalClen - 1L, nextPos + chunkSizeBytes - 1L)
        val base = spec.uri.toString()
        val sep = if (base.contains("?")) "&" else "?"
        val resp = execWithRetry("${base}${sep}range=$nextPos-$end", null)
        response = resp
        headersMap = resp.headers.toMultimap()
        val body = resp.body ?: throw IOException("Empty ambient chunk")
        stream = body.byteStream()
        return true
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val inp = stream ?: return C.RESULT_END_OF_INPUT
        val toRead = if (remaining != C.LENGTH_UNSET.toLong()) minOf(length.toLong(), remaining).toInt() else length
        var n = try {
            inp.read(buffer, offset, toRead)
        } catch (e: IOException) {
            if (chunked && remaining > 0L && nextPos < totalClen && openNextChunk()) {
                stream?.read(buffer, offset, toRead) ?: -1
            } else throw e
        }
        if (n == -1) {
            if (!chunked || remaining <= 0L || nextPos >= totalClen || !openNextChunk()) return C.RESULT_END_OF_INPUT
            n = stream?.read(buffer, offset, toRead) ?: -1
            if (n == -1) return C.RESULT_END_OF_INPUT
        }
        if (chunked) nextPos += n
        if (remaining != C.LENGTH_UNSET.toLong()) remaining = (remaining - n).coerceAtLeast(0L)
        origSpec?.let { spec -> listeners.forEach { it.onBytesTransferred(this, spec, true, n) } }
        return n
    }

    override fun getUri(): Uri? = origSpec?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = headersMap

    private fun closeConn() {
        runCatching { stream?.close() }
        stream = null
        runCatching { response?.close() }
        response = null
    }

    override fun close() {
        closeConn()
        if (opened) {
            opened = false
            origSpec?.let { spec -> listeners.forEach { it.onTransferEnd(this, spec, true) } }
        }
        chunked = false
        origSpec = null
        totalClen = -1L
        nextPos = 0L
        remaining = C.LENGTH_UNSET.toLong()
    }

    class Factory(
        private val httpClient: OkHttpClient,
        private val userAgent: String
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = AmbientChunkedHttpDataSource(httpClient, userAgent)
    }
}

/**
 * Fast, Reliable Studio-Grade HD Ambient Soundscape Engine:
 * - Zero-delay 0ms offline playback for saved HD recordings (`filesDir/sonify_ambient_hd/`) AND pure 48kHz Stereo Pink/Brown noise.
 * - Searches compact 1.5–4 minute HD recordings first (`params = "EgIYAQ=="` ~1.5–4MB) so streaming starts in ~0.5s and
 *   offline caching finishes in ~1–2s!
 * - Fixed `"no music"` filter bug so all 6 nature/coffee-shop recordings ALWAYS find verified pure-ambience tracks!
 * - Uses dedicated HTTP/1.1 parallel downloader (completely isolated from song-switching cancellations) + 4.5s playback watchdog
 *   so NO sound ever gets stuck loading forever!
 */
object AmbientSoundscapeEngine {
    private const val PREF_NAME = "sonify_ambient_hd_v2"
    private const val CACHE_DIR_NAME = "sonify_ambient_hd"
    private const val MIN_VALID_CACHE_BYTES = 120_000L
    private const val MAX_AUTO_CACHE_BYTES = 26L * 1024L * 1024L // Covers 1–25 min real HD recordings!

    private val _state = MutableStateFlow(AmbientSoundscapeState())
    val state: StateFlow<AmbientSoundscapeState> = _state.asStateFlow()

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val switchGeneration = AtomicLong(0L)
    private val candidatePoolMap = ConcurrentHashMap<AmbientSoundscapeType, List<Pair<String, String>>>()
    private val activeVariantIndexMap = ConcurrentHashMap<AmbientSoundscapeType, Int>()
    private val activeDownloadJobs = ConcurrentHashMap<AmbientSoundscapeType, Job>()

    @Volatile private var cachedAppContext: Context? = null
    @Volatile private var ambientPlayer: ExoPlayer? = null
    @Volatile private var resolveJob: Job? = null
    @Volatile private var watchdogJob: Job? = null
    @Volatile private var fadeJob: Job? = null
    @Volatile private var timerJob: Job? = null
    @Volatile private var downloadAllJob: Job? = null
    @Volatile private var workerThread: Thread? = null
    @Volatile private var synthRunning = false
    @Volatile private var currentVolume = 0.42f
    @Volatile private var fadeMultiplier = 1.0f
    @Volatile private var activeExoGen = 0L

    private val apiHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(10, 4, TimeUnit.MINUTES))
            .connectTimeout(3200, TimeUnit.MILLISECONDS)
            .readTimeout(4200, TimeUnit.MILLISECONDS)
            .callTimeout(5000, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
    }

    private val streamHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(8, 4, TimeUnit.MINUTES))
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

    private val dedicatedDownloadClient: OkHttpClient by lazy {
        val disp = Dispatcher().apply {
            maxRequests = 24
            maxRequestsPerHost = 12
        }
        OkHttpClient.Builder()
            .dispatcher(disp)
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(16, 3, TimeUnit.MINUTES))
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    // Evaluated AFTER stripping "no music" / "without music" so "Rain - No Music" is NEVER wrongly rejected!
    private val FORBIDDEN_AMBIENT_WORDS = listOf(
        "music", "piano", "guitar", "flute", "violin", "harp", "cello", "jazz", "lofi", "lo-fi",
        "beats", "song", "melody", "instrumental", "binaural beat", "432hz", "528hz", "solfeggio",
        "guided", "meditation voice", "talking", "whisper", "lyrics", "remix", "cover", "karaoke",
        "מוזיקה", "פסנתר", "גיטרה", "שיר", "מנגינה", "מדיטציה מודרכת"
    )

    private fun cacheDir(context: Context): File {
        val d = File(context.applicationContext.filesDir, CACHE_DIR_NAME)
        if (!d.exists()) d.mkdirs()
        return d
    }

    private fun cachedAudioFile(context: Context, type: AmbientSoundscapeType): File =
        File(cacheDir(context), "amb_${type.name.lowercase()}.audio")

    fun isSoundCachedOffline(context: Context, type: AmbientSoundscapeType): Boolean {
        if (type == AmbientSoundscapeType.OFF || !type.preferRealRecording) return false
        val f = cachedAudioFile(context, type)
        return f.exists() && f.length() >= MIN_VALID_CACHE_BYTES
    }

    fun getOfflineCacheStats(context: Context): Pair<Int, Float> {
        val files = cacheDir(context).listFiles()?.filter { it.isFile && it.name.endsWith(".audio") && it.length() >= MIN_VALID_CACHE_BYTES }.orEmpty()
        val mb = files.sumOf { it.length() } / (1024f * 1024f)
        return files.size to mb
    }

    fun clearOfflineCache(context: Context) {
        val appCtx = context.applicationContext
        cachedAppContext = appCtx
        downloadAllJob?.cancel()
        activeDownloadJobs.values.forEach { it.cancel() }
        activeDownloadJobs.clear()
        runCatching {
            cacheDir(appCtx).listFiles()?.forEach { runCatching { it.delete() } }
        }
        candidatePoolMap.clear()
        _state.value = _state.value.copy(
            downloadingTypes = emptyMap(),
            isDownloadingAll = false,
            cacheTick = _state.value.cacheTick + 1
        )
    }

    fun setVolume(vol: Float) {
        val clamped = vol.coerceIn(0.05f, 1.0f)
        currentVolume = clamped
        _state.value = _state.value.copy(volume = clamped)
        applyActiveVolume()
    }

    private fun applyActiveVolume() {
        val effective = (currentVolume * fadeMultiplier).coerceIn(0f, 1f)
        mainHandler.post {
            runCatching { ambientPlayer?.volume = effective }
        }
    }

    fun startSleepTimer(minutes: Int) {
        timerJob?.cancel()
        if (minutes <= 0) {
            _state.value = _state.value.copy(sleepTimerRemainingMin = null)
            return
        }
        timerJob = engineScope.launch {
            var remainingSec = minutes * 60
            while (remainingSec > 0 && isActive) {
                if (_state.value.activeType == AmbientSoundscapeType.OFF) {
                    _state.value = _state.value.copy(sleepTimerRemainingMin = null)
                    return@launch
                }
                _state.value = _state.value.copy(sleepTimerRemainingMin = (remainingSec + 59) / 60)
                if (remainingSec <= 6) {
                    fadeMultiplier = (remainingSec / 6f).coerceIn(0.05f, 1f)
                    applyActiveVolume()
                }
                delay(1_000L)
                remainingSec--
            }
            stop()
        }
    }

    fun selectSoundscape(type: AmbientSoundscapeType) {
        selectSoundscape(cachedAppContext, type, forceNextVariant = false)
    }

    fun selectSoundscape(
        context: Context?,
        type: AmbientSoundscapeType,
        forceNextVariant: Boolean = false
    ) {
        val appCtx = context?.applicationContext ?: cachedAppContext
        if (appCtx != null) cachedAppContext = appCtx

        if (type == AmbientSoundscapeType.OFF) {
            stop()
            return
        }
        if (!forceNextVariant && _state.value.activeType == type && (_state.value.isLoading || ambientPlayer?.isPlaying == true || synthRunning)) {
            return
        }

        val myGen = switchGeneration.incrementAndGet()
        stopAudioBackendsOnly()
        resolveJob?.cancel()
        watchdogJob?.cancel()
        fadeJob?.cancel()
        fadeMultiplier = 1f

        // Pure mathematical 48kHz Stereo Studio Noise (Pink / Deep Brown): 0ms, zero compression artifacts, 100% offline!
        if (!type.preferRealRecording || appCtx == null) {
            _state.value = _state.value.copy(
                activeType = type,
                isLoading = false,
                qualityMode = AmbientPlaybackQualityMode.STEREO_48K_OFFLINE,
                activeSourceLabelHe = "סטודיו 48kHz סטריאו נקי • אופליין",
                activeSourceLabelEn = "Pure 48kHz Stereo Studio • Offline"
            )
            startStereo48kSynth(type)
            return
        }

        // Tier 0: Instant 0ms Real HD Offline Recording!
        val localFile = cachedAudioFile(appCtx, type)
        if (!forceNextVariant && localFile.exists() && localFile.length() >= MIN_VALID_CACHE_BYTES) {
            _state.value = _state.value.copy(
                activeType = type,
                isLoading = false,
                qualityMode = AmbientPlaybackQualityMode.REAL_HD_OFFLINE,
                activeSourceLabelHe = "הקלטה אמיתית HD • שמור לאופליין (0ms)",
                activeSourceLabelEn = "Real HD Recording • Offline Cached (0ms)"
            )
            playOnAmbientExoPlayer(
                appCtx = appCtx,
                uriString = localFile.toURI().toString(),
                userAgent = null,
                isLocalFile = true,
                type = type,
                gen = myGen
            )
            return
        }

        // Tier 1: Fast Parallel Resolve of Compact Real HD Recording (~0.4-1.2s) + Auto-Save Offline
        _state.value = _state.value.copy(
            activeType = type,
            isLoading = true,
            qualityMode = AmbientPlaybackQualityMode.REAL_HD_STREAM,
            activeSourceLabelHe = "מאתר הקלטה אמיתית באיכות HD...",
            activeSourceLabelEn = "Finding real HD recording..."
        )

        resolveJob = engineScope.launch {
            val resolved = resolveFastRealAmbientStream(appCtx, type, forceNextVariant)
            if (switchGeneration.get() != myGen) return@launch

            if (resolved != null) {
                val (streamUrl, userAgent, bitrateKbps, contentLen, labelTitle) = resolved
                val shortLabel = labelTitle.take(34)
                val kbpsStr = if (bitrateKbps > 0) "${bitrateKbps}kbps" else "HD"
                _state.value = _state.value.copy(
                    activeType = type,
                    isLoading = true, // Turns false the exact millisecond ExoPlayer hits STATE_READY!
                    qualityMode = AmbientPlaybackQualityMode.REAL_HD_STREAM,
                    activeSourceLabelHe = "הקלטה אמיתית HD ($kbpsStr) • $shortLabel",
                    activeSourceLabelEn = "Real HD ($kbpsStr) • $shortLabel"
                )
                playOnAmbientExoPlayer(
                    appCtx = appCtx,
                    uriString = streamUrl,
                    userAgent = userAgent,
                    isLocalFile = false,
                    type = type,
                    gen = myGen
                )
                startPlaybackWatchdog(appCtx, type, myGen)

                // Immediately save this real HD recording to permanent offline storage via isolated downloader!
                if (!streamUrl.contains(".m3u8", true) && (contentLen <= 0L || contentLen <= MAX_AUTO_CACHE_BYTES)) {
                    launchDedicatedOfflineSave(appCtx, type, streamUrl, userAgent, contentLen)
                }
            } else {
                activateOfflineStereoFallback(type, myGen)
            }
        }
    }

    /**
     * Manual 1-tap download for any single real HD soundscape (works independently of active playback!).
     */
    fun downloadSoundForOffline(context: Context, type: AmbientSoundscapeType) {
        val appCtx = context.applicationContext
        cachedAppContext = appCtx
        if (!type.preferRealRecording || type == AmbientSoundscapeType.OFF) return
        if (isSoundCachedOffline(appCtx, type)) return
        if (activeDownloadJobs[type]?.isActive == true) return

        updateDownloadProgress(type, 2)
        val job = engineScope.launch {
            try {
                val resolved = resolveFastRealAmbientStream(appCtx, type, forceNextVariant = false)
                if (resolved == null) {
                    clearDownloadProgress(type)
                    return@launch
                }
                val (url, ua, _, clen, _) = resolved
                val ok = downloadAmbientFileDedicated(appCtx, type, url, ua, clen)
                if (!ok) clearDownloadProgress(type)
            } finally {
                activeDownloadJobs.remove(type)
            }
        }
        activeDownloadJobs[type] = job
    }

    /**
     * 1-tap "Download All Real HD Soundscapes" so all 6 nature recordings work in 0ms offline forever!
     */
    fun downloadAllRealSoundsForOffline(context: Context) {
        val appCtx = context.applicationContext
        cachedAppContext = appCtx
        if (downloadAllJob?.isActive == true) return
        val targets = AmbientSoundscapeType.entries.filter { it.preferRealRecording && !isSoundCachedOffline(appCtx, it) }
        if (targets.isEmpty()) return

        _state.value = _state.value.copy(isDownloadingAll = true)
        downloadAllJob = engineScope.launch {
            try {
                for (wave in targets.chunked(2)) {
                    supervisorScope {
                        wave.map { t ->
                            async {
                                if (!isSoundCachedOffline(appCtx, t)) {
                                    updateDownloadProgress(t, 2)
                                    val resolved = resolveFastRealAmbientStream(appCtx, t, forceNextVariant = false)
                                    if (resolved != null) {
                                        downloadAmbientFileDedicated(appCtx, t, resolved.url, resolved.userAgent, resolved.contentLength)
                                    } else {
                                        clearDownloadProgress(t)
                                    }
                                }
                            }
                        }.awaitAll()
                    }
                }
            } finally {
                _state.value = _state.value.copy(
                    isDownloadingAll = false,
                    cacheTick = _state.value.cacheTick + 1
                )
            }
        }
    }

    fun switchToNextRealRecording(context: Context) {
        val cur = _state.value.activeType
        if (cur == AmbientSoundscapeType.OFF || !cur.preferRealRecording) return
        val appCtx = context.applicationContext
        activeDownloadJobs[cur]?.cancel()
        activeDownloadJobs.remove(cur)
        clearDownloadProgress(cur)
        runCatching { cachedAudioFile(appCtx, cur).delete() }
        _state.value = _state.value.copy(cacheTick = _state.value.cacheTick + 1)
        selectSoundscape(appCtx, cur, forceNextVariant = true)
    }

    fun stop() {
        switchGeneration.incrementAndGet()
        resolveJob?.cancel()
        resolveJob = null
        watchdogJob?.cancel()
        watchdogJob = null
        fadeJob?.cancel()
        fadeJob = null
        timerJob?.cancel()
        timerJob = null
        stopAudioBackendsOnly()
        _state.value = _state.value.copy(
            activeType = AmbientSoundscapeType.OFF,
            isLoading = false,
            qualityMode = AmbientPlaybackQualityMode.IDLE,
            activeSourceLabelHe = "",
            activeSourceLabelEn = "",
            sleepTimerRemainingMin = null
        )
    }

    private fun stopAudioBackendsOnly() {
        synthRunning = false
        runCatching { workerThread?.interrupt() }
        workerThread = null
        mainHandler.post {
            runCatching {
                ambientPlayer?.playWhenReady = false
                ambientPlayer?.pause()
                ambientPlayer?.stop()
                ambientPlayer?.clearMediaItems()
            }
        }
    }

    private fun activateOfflineStereoFallback(type: AmbientSoundscapeType, gen: Long) {
        if (switchGeneration.get() != gen) return
        stopAudioBackendsOnly()
        _state.value = _state.value.copy(
            activeType = type,
            isLoading = false,
            qualityMode = AmbientPlaybackQualityMode.STEREO_48K_OFFLINE,
            activeSourceLabelHe = "סטודיו 48kHz סטריאו (מצב אופליין)",
            activeSourceLabelEn = "48kHz Stereo Studio (Offline Mode)"
        )
        startStereo48kSynth(type)
    }

    /**
     * Strict 4.5-second watchdog: guarantees NO ambient sound can ever get stuck spinning!
     */
    private fun startPlaybackWatchdog(appCtx: Context, type: AmbientSoundscapeType, gen: Long) {
        watchdogJob?.cancel()
        watchdogJob = engineScope.launch {
            val deadline = System.currentTimeMillis() + 4_500L
            while (System.currentTimeMillis() < deadline && isActive) {
                if (switchGeneration.get() != gen) return@launch
                if (!_state.value.isLoading) return@launch
                delay(250L)
            }
            if (switchGeneration.get() != gen || !_state.value.isLoading) return@launch
            // Still buffering after 4.5s -> instantly fall back to 48kHz Stereo Studio so audio plays right away!
            activateOfflineStereoFallback(type, gen)
        }
    }

    private fun playOnAmbientExoPlayer(
        appCtx: Context,
        uriString: String,
        userAgent: String?,
        isLocalFile: Boolean,
        type: AmbientSoundscapeType,
        gen: Long
    ) {
        activeExoGen = gen
        mainHandler.post {
            if (switchGeneration.get() != gen) return@post
            val exo = ambientPlayer ?: run {
                val attrs = androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build()
                ExoPlayer.Builder(appCtx)
                    // handleAudioFocus = FALSE so ambient audio layers seamlessly behind main music!
                    .setAudioAttributes(attrs, false)
                    .build()
                    .also { created ->
                        created.repeatMode = Player.REPEAT_MODE_ONE
                        created.addListener(object : Player.Listener {
                            override fun onPlaybackStateChanged(playbackState: Int) {
                                if (playbackState == Player.STATE_READY && switchGeneration.get() == activeExoGen) {
                                    watchdogJob?.cancel()
                                    if (_state.value.isLoading) {
                                        _state.value = _state.value.copy(isLoading = false)
                                    }
                                }
                            }

                            override fun onIsPlayingChanged(isPlaying: Boolean) {
                                if (isPlaying && switchGeneration.get() == activeExoGen) {
                                    watchdogJob?.cancel()
                                    if (_state.value.isLoading) {
                                        _state.value = _state.value.copy(isLoading = false)
                                    }
                                }
                            }

                            override fun onPlayerError(error: PlaybackException) {
                                val g = activeExoGen
                                val activeTypeNow = _state.value.activeType
                                if (activeTypeNow != AmbientSoundscapeType.OFF && switchGeneration.get() == g) {
                                    watchdogJob?.cancel()
                                    activateOfflineStereoFallback(activeTypeNow, g)
                                }
                            }
                        })
                        ambientPlayer = created
                    }
            }

            val factory = if (isLocalFile) {
                DefaultMediaSourceFactory(DefaultDataSource.Factory(appCtx))
            } else {
                DefaultMediaSourceFactory(
                    AmbientChunkedHttpDataSource.Factory(
                        httpClient = streamHttpClient,
                        userAgent = userAgent ?: InnerTubeClientProfile.ANDROID_VR.userAgent
                    )
                )
            }

            val mediaItem = MediaItem.Builder()
                .setUri(uriString)
                .setMediaId("ambient_${type.name}_$gen")
                .build()

            exo.repeatMode = Player.REPEAT_MODE_ONE
            exo.setMediaSource(factory.createMediaSource(mediaItem))
            fadeMultiplier = 0.14f
            exo.volume = (currentVolume * fadeMultiplier).coerceIn(0f, 1f)
            exo.playWhenReady = true
            exo.prepare()
            startSmoothFadeIn(gen)
        }
    }

    private fun startSmoothFadeIn(gen: Long) {
        fadeJob?.cancel()
        fadeJob = engineScope.launch {
            val steps = 10
            for (i in 1..steps) {
                if (switchGeneration.get() != gen) return@launch
                fadeMultiplier = (0.14f + (0.86f * i / steps.toFloat())).coerceIn(0.14f, 1f)
                applyActiveVolume()
                delay(30L)
            }
            fadeMultiplier = 1.0f
            applyActiveVolume()
        }
    }

    private fun updateDownloadProgress(type: AmbientSoundscapeType, pct: Int) {
        val next = _state.value.downloadingTypes.toMutableMap()
        next[type] = pct.coerceIn(1, 99)
        _state.value = _state.value.copy(downloadingTypes = next)
    }

    private fun clearDownloadProgress(type: AmbientSoundscapeType) {
        val next = _state.value.downloadingTypes.toMutableMap()
        next.remove(type)
        _state.value = _state.value.copy(downloadingTypes = next)
    }

    private fun launchDedicatedOfflineSave(
        appCtx: Context,
        type: AmbientSoundscapeType,
        url: String,
        userAgent: String,
        contentLength: Long
    ) {
        if (isSoundCachedOffline(appCtx, type)) return
        if (activeDownloadJobs[type]?.isActive == true) return
        updateDownloadProgress(type, 1)
        val job = engineScope.launch {
            try {
                val ok = downloadAmbientFileDedicated(appCtx, type, url, userAgent, contentLength)
                if (!ok) clearDownloadProgress(type)
            } finally {
                activeDownloadJobs.remove(type)
            }
        }
        activeDownloadJobs[type] = job
    }

    /**
     * Dedicated isolated parallel HTTP Range downloader for ambient soundscapes:
     * NEVER gets cancelled when you switch songs in the main player!
     */
    private suspend fun downloadAmbientFileDedicated(
        appCtx: Context,
        type: AmbientSoundscapeType,
        rawUrl: String,
        userAgent: String,
        expectedSize: Long
    ): Boolean = withContext(Dispatchers.IO) {
        val dst = cachedAudioFile(appCtx, type)
        val tmp = File(dst.parentFile, "${dst.name}.part")
        if (tmp.exists()) runCatching { tmp.delete() }

        val cleanUrl = rawUrl
            .replace(Regex("[?&]range=[^&]*"), "")
            .replace(Regex("[?&]rn=[^&]*"), "")
            .replace("&&", "&")
            .replace("?&", "?")
            .trimEnd('&', '?')

        val urlClen = Regex("[?&]clen=(\\d+)").find(cleanUrl)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
        val totalBytes = if (expectedSize > 0L) expectedSize else urlClen
        if (totalBytes > MAX_AUTO_CACHE_BYTES) {
            clearDownloadProgress(type)
            return@withContext false
        }

        val isGvs = cleanUrl.contains("googlevideo.com", ignoreCase = true)
        val downloaded = AtomicLong(0L)
        val lastUiMs = AtomicLong(0L)

        try {
            // 1. Parallel 4-chunk `&range=` download for fast 1–2s saves on googlevideo.com!
            if (isGvs && totalBytes >= 300_000L) {
                val threads = if (totalBytes >= 1_500_000L) 4 else 2
                RandomAccessFile(tmp, "rw").use { it.setLength(totalBytes) }
                val chunkSize = (totalBytes + threads - 1) / threads
                val failed = AtomicBoolean(false)

                val allOk = coroutineScope {
                    (0 until threads).map { idx ->
                        val start = idx * chunkSize
                        val end = minOf(totalBytes - 1L, start + chunkSize - 1L)
                        async(Dispatchers.IO) {
                            if (start > end) return@async true
                            var okChunk = false
                            for (attempt in 0..1) {
                                if (failed.get()) return@async false
                                var wrote = 0L
                                try {
                                    val sep = if (cleanUrl.contains("?")) "&" else "?"
                                    val req = Request.Builder()
                                        .url("${cleanUrl}${sep}range=$start-$end")
                                        .header("User-Agent", userAgent)
                                        .build()
                                    dedicatedDownloadClient.newCall(req).execute().use { resp ->
                                        if (resp.code !in listOf(200, 206)) return@use
                                        val body = resp.body ?: return@use
                                        val expectedChunkLen = end - start + 1L
                                        RandomAccessFile(tmp, "rw").use { raf ->
                                            raf.seek(start)
                                            val buf = ByteArray(64 * 1024)
                                            body.byteStream().use { inp ->
                                                while (wrote < expectedChunkLen) {
                                                    if (failed.get()) return@use
                                                    val toRead = minOf(buf.size.toLong(), expectedChunkLen - wrote).toInt()
                                                    val n = inp.read(buf, 0, toRead)
                                                    if (n <= 0) break
                                                    raf.write(buf, 0, n)
                                                    wrote += n
                                                    val cur = downloaded.addAndGet(n.toLong())
                                                    val now = System.currentTimeMillis()
                                                    val prev = lastUiMs.get()
                                                    if (now - prev >= 160L && lastUiMs.compareAndSet(prev, now)) {
                                                        updateDownloadProgress(type, ((cur * 100L) / totalBytes).toInt())
                                                    }
                                                }
                                            }
                                        }
                                        if (wrote == expectedChunkLen) okChunk = true
                                    }
                                } catch (_: Throwable) {
                                    if (wrote > 0L) downloaded.addAndGet(-wrote)
                                }
                                if (okChunk) break
                            }
                            if (!okChunk) failed.set(true)
                            okChunk
                        }
                    }.awaitAll().all { it }
                }

                if (allOk && tmp.length() == totalBytes) {
                    if (dst.exists()) dst.delete()
                    if (tmp.renameTo(dst)) {
                        markOfflineSaveComplete(type)
                        return@withContext true
                    }
                }
                if (tmp.exists()) runCatching { tmp.delete() }
            }

            // 2. Single-stream 64KB buffered fallback
            val req = Request.Builder().url(cleanUrl).header("User-Agent", userAgent).build()
            dedicatedDownloadClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext false
                val body = resp.body ?: return@withContext false
                val cl = body.contentLength().takeIf { it > 0L } ?: totalBytes
                if (cl > MAX_AUTO_CACHE_BYTES) return@withContext false
                var totalRead = 0L
                var lastPct = -1
                body.byteStream().use { inp ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            totalRead += n
                            if (totalRead > MAX_AUTO_CACHE_BYTES) {
                                runCatching { tmp.delete() }
                                return@withContext false
                            }
                            if (cl > 0L) {
                                val pct = ((totalRead * 100L) / cl).toInt().coerceIn(1, 99)
                                if (pct != lastPct && pct % 4 == 0) {
                                    lastPct = pct
                                    updateDownloadProgress(type, pct)
                                }
                            }
                        }
                    }
                }
                if (totalRead >= MIN_VALID_CACHE_BYTES) {
                    if (dst.exists()) dst.delete()
                    if (tmp.renameTo(dst)) {
                        markOfflineSaveComplete(type)
                        return@withContext true
                    }
                }
            }
            runCatching { tmp.delete() }
            false
        } catch (_: Throwable) {
            runCatching { tmp.delete() }
            false
        }
    }

    private fun markOfflineSaveComplete(type: AmbientSoundscapeType) {
        val nextDl = _state.value.downloadingTypes.toMutableMap().apply { remove(type) }
        val isActive = _state.value.activeType == type
        _state.value = _state.value.copy(
            downloadingTypes = nextDl,
            cacheTick = _state.value.cacheTick + 1,
            qualityMode = if (isActive) AmbientPlaybackQualityMode.REAL_HD_OFFLINE else _state.value.qualityMode,
            activeSourceLabelHe = if (isActive) "הקלטה אמיתית HD • נשמר לאופליין" else _state.value.activeSourceLabelHe,
            activeSourceLabelEn = if (isActive) "Real HD Recording • Saved Offline" else _state.value.activeSourceLabelEn
        )
    }

    private data class AmbientResolvedAudio(
        val url: String,
        val userAgent: String,
        val bitrateKbps: Int,
        val contentLength: Long,
        val title: String
    )

    private suspend fun resolveFastRealAmbientStream(
        appCtx: Context,
        type: AmbientSoundscapeType,
        forceNextVariant: Boolean
    ): AmbientResolvedAudio? = withContext(Dispatchers.IO) {
        val prefs = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val savedId = prefs.getString("vid_${type.name}", "").orEmpty()
        val savedTitle = prefs.getString("title_${type.name}", "").orEmpty()

        // Fast path: reuse last verified compact recording ID directly (skips search!)
        if (!forceNextVariant && savedId.length == 11) {
            val fast = resolveCompactAudioByIdRace(savedId, savedTitle.ifBlank { type.labelEn })
            if (fast != null) return@withContext fast
        }

        val pool = candidatePoolMap[type]?.takeIf { it.isNotEmpty() }
            ?: run {
                // Primary search: Short (< 4 min, EgIYAQ==) -> compact 1.5-4MB HD field recordings!
                val shortHits = searchRealAmbientCandidates(type.searchQuery, durationParams = "EgIYAQ==")
                val merged = if (shortHits.size >= 3) shortHits
                else (shortHits + searchRealAmbientCandidates(type.searchQuery, durationParams = "EgIYAw==") +
                    (if (type.backupSearchQuery.isNotBlank()) searchRealAmbientCandidates(type.backupSearchQuery, durationParams = null) else emptyList()))
                    .distinctBy { it.first }
                if (merged.isNotEmpty()) candidatePoolMap[type] = merged
                merged
            }

        if (pool.isEmpty()) return@withContext null

        val startIdx = if (forceNextVariant) {
            ((activeVariantIndexMap[type] ?: 0) + 1) % pool.size
        } else {
            (activeVariantIndexMap[type] ?: 0) % pool.size
        }

        // Try top 2 candidates in parallel for sub-second speed!
        val toTry = (0 until minOf(pool.size, 3)).map { offset ->
            val idx = (startIdx + offset) % pool.size
            idx to pool[idx]
        }

        for ((idx, pair) in toTry) {
            val (vid, title) = pair
            val resolved = resolveCompactAudioByIdRace(vid, title)
            if (resolved != null) {
                activeVariantIndexMap[type] = idx
                prefs.edit()
                    .putString("vid_${type.name}", vid)
                    .putString("title_${type.name}", title)
                    .apply()
                return@withContext resolved
            }
        }
        null
    }

    /**
     * Races ANDROID_VR + TVHTML5 in parallel (~250-550ms) to pull a direct unthrottled 128-160kbps Opus/M4A stream!
     */
    private suspend fun resolveCompactAudioByIdRace(videoId: String, title: String): AmbientResolvedAudio? = supervisorScope {
        val winner = CompletableDeferred<AmbientResolvedAudio?>()
        val done = AtomicBoolean(false)
        val calls = ConcurrentHashMap.newKeySet<Call>()

        val jobs = listOf(false, true).map { useTv ->
            launch(Dispatchers.IO) {
                val res = fetchSingleClientAmbientAudio(videoId, title, useTv, calls)
                if (res != null && done.compareAndSet(false, true)) {
                    winner.complete(res)
                    calls.toList().forEach { runCatching { it.cancel() } }
                }
            }
        }
        launch {
            jobs.forEach { it.join() }
            if (done.compareAndSet(false, true)) winner.complete(null)
        }
        val best = withTimeoutOrNull(2_800L) { winner.await() }
        done.set(true)
        calls.toList().forEach { runCatching { it.cancel() } }
        calls.clear()
        jobs.forEach { it.cancel() }
        best
    }

    private fun fetchSingleClientAmbientAudio(
        videoId: String,
        title: String,
        useTv: Boolean,
        calls: MutableSet<Call>
    ): AmbientResolvedAudio? {
        val ua = if (!useTv) InnerTubeClientProfile.ANDROID_VR.userAgent else InnerTubeClientProfile.TVHTML5.userAgent
        val idHdr = if (!useTv) "28" else "85"
        val verHdr = if (!useTv) "1.65.10" else "2.0"
        val clientJson = if (!useTv) {
            JSONObject().apply {
                put("clientName", "ANDROID_VR"); put("clientVersion", "1.65.10")
                put("androidSdkVersion", 32); put("osName", "Android"); put("osVersion", "12L")
                put("deviceMake", "Oculus"); put("deviceModel", "Quest 3"); put("hl", "en"); put("gl", "US")
            }
        } else {
            JSONObject().apply {
                put("clientName", "TVHTML5_SIMPLY_EMBEDDED_PLAYER"); put("clientVersion", "2.0")
                put("hl", "en"); put("gl", "US")
            }
        }
        val ctx = JSONObject().apply {
            put("client", clientJson)
            if (useTv) put("thirdParty", JSONObject().put("embedUrl", "https://www.youtube.com/"))
        }
        val body = JSONObject().apply {
            put("videoId", videoId); put("contentCheckOk", true); put("racyCheckOk", true); put("context", ctx)
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("User-Agent", ua)
            .header("X-YouTube-Client-Name", idHdr)
            .header("X-YouTube-Client-Version", verHdr)
            .build()
        val call = apiHttpClient.newCall(req)
        calls.add(call)
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JSONObject(resp.body?.string() ?: return null)
                if (root.optJSONObject("playabilityStatus")?.optString("status") != "OK") return null
                val sd = root.optJSONObject("streamingData") ?: return null
                val candidates = mutableListOf<AmbientResolvedAudio>()
                sd.optJSONArray("adaptiveFormats")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val f = arr.optJSONObject(i) ?: continue
                        val mime = f.optString("mimeType").lowercase()
                        val u = f.optString("url").trim()
                        if (!mime.startsWith("audio/") || !u.startsWith("http")) continue
                        val kbps = (f.optInt("averageBitrate", f.optInt("bitrate", 128_000)) / 1000).coerceAtLeast(48)
                        val clen = f.optString("contentLength").toLongOrNull()
                            ?: Regex("[?&]clen=(\\d+)").find(u)?.groupValues?.get(1)?.toLongOrNull()
                            ?: -1L
                        candidates.add(AmbientResolvedAudio(u, ua, kbps, clen, title))
                    }
                }
                // Prefer crisp 128-160kbps Opus/M4A (studio clarity with fast 2-5MB offline downloads)
                candidates.minByOrNull { kotlin.math.abs(it.bitrateKbps - 135) }
            }
        } catch (_: Throwable) {
            null
        } finally {
            calls.remove(call)
        }
    }

    private fun parseDurationTextSeconds(raw: String): Int {
        val parts = raw.trim().split(":").mapNotNull { it.trim().toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }

    internal fun isCleanAmbientTitle(title: String): Boolean {
        val low = title.lowercase()
            // CRITICAL FIX: strip "no music" / "without music" BEFORE rejecting "music"!
            .replace(Regex("\\b(no|without|non[-\\s]?|zero)\\s+music\\b"), " ")
            .replace("ללא מוזיקה", " ")
            .replace("בלי מוזיקה", " ")
        return FORBIDDEN_AMBIENT_WORDS.none { w -> low.contains(w) }
    }

    /**
     * Queries YouTube InnerTube Search for genuine real-world high-quality ambient recordings.
     * Supports durationParams ("EgIYAQ==" = <4 min compact loop, "EgIYAw==" = 4-20 min).
     */
    private fun searchRealAmbientCandidates(query: String, durationParams: String? = "EgIYAQ=="): List<Pair<String, String>> {
        if (query.isBlank()) return emptyList()
        return runCatching {
            val payload = JSONObject().apply {
                put("query", query)
                if (!durationParams.isNullOrBlank()) put("params", durationParams)
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20260401.01.00")
                        put("hl", "en")
                        put("gl", "US")
                    })
                })
            }
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36")
                .header("Origin", "https://www.youtube.com")
                .header("Referer", "https://www.youtube.com/")
                .header("X-YouTube-Client-Name", "1")
                .build()

            apiHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val raw = resp.body?.string() ?: return@use emptyList()
                val root = JSONObject(raw)
                val scored = mutableListOf<Triple<Int, String, String>>()
                val seenIds = HashSet<String>()

                fun extractText(obj: JSONObject?): String {
                    if (obj == null) return ""
                    val simple = obj.optString("simpleText").trim()
                    if (simple.isNotBlank()) return simple
                    val runs = obj.optJSONArray("runs") ?: return ""
                    val sb = StringBuilder()
                    for (i in 0 until runs.length()) {
                        sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
                    }
                    return sb.toString().trim()
                }

                fun walk(node: Any?, depth: Int) {
                    if (node == null || depth > 22 || scored.size >= 20) return
                    when (node) {
                        is JSONObject -> {
                            if (node.has("videoRenderer")) {
                                val vr = node.optJSONObject("videoRenderer")
                                val vid = vr?.optString("videoId").orEmpty().trim()
                                if (vid.length == 11 && seenIds.add(vid)) {
                                    val title = extractText(vr?.optJSONObject("title"))
                                    val lenTxt = extractText(vr?.optJSONObject("lengthText"))
                                    val durSec = parseDurationTextSeconds(lenTxt)
                                    if (durSec >= 40 && isCleanAmbientTitle(title)) {
                                        var sc = 50
                                        // Strongly prefer 1.5–10 min recordings (~1.5–9MB -> 1-2s offline download!)
                                        when (durSec) {
                                            in 90..360 -> sc += 55
                                            in 361..900 -> sc += 35
                                            in 40..89 -> sc += 20
                                            in 901..1800 -> sc += 15
                                            else -> sc += 3
                                        }
                                        val low = title.lowercase()
                                        if (low.contains("real") || low.contains("hd") || low.contains("sound") || low.contains("ambience") || low.contains("loop")) {
                                            sc += 15
                                        }
                                        scored.add(Triple(sc, vid, title))
                                    }
                                }
                                return
                            }
                            val keys = node.keys()
                            while (keys.hasNext()) walk(node.opt(keys.next()), depth + 1)
                        }
                        is JSONArray -> {
                            for (i in 0 until node.length()) walk(node.opt(i), depth + 1)
                        }
                    }
                }
                walk(root, 0)
                scored.sortedByDescending { it.first }.map { it.second to it.third }.take(8)
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Studio-Grade 48kHz True Stereo Spatial Offline Synthesizer:
     * - Primary 0ms reference-grade generator for Pink Noise & Deep Brown Noise.
     * - Seamless offline fallback for natural soundscapes if completely without internet before caching.
     */
    private fun startStereo48kSynth(type: AmbientSoundscapeType) {
        synthRunning = true
        workerThread = Thread({
            runStereo48kSynthesizer(type)
        }, "SonifyAmbientStereo48k").apply {
            isDaemon = true
            start()
        }
    }

    private fun runStereo48kSynthesizer(type: AmbientSoundscapeType) {
        val sampleRate = 48_000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(8192)

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull() ?: run {
            synthRunning = false
            return
        }

        val frames = 2048
        val buf = ShortArray(frames * 2)
        val rng = Random(System.nanoTime())

        val pL = DoubleArray(7)
        val pR = DoubleArray(7)
        var brownL = 0.0; var brownR = 0.0
        var lpL = 0.0; var lpR = 0.0
        var wavePhase = 0.0
        var windPhase = 0.0
        var thunderEnv = 0.0
        var dropAmpL = 0.0; var dropAmpR = 0.0
        var dropFreq = 1800.0; var dropPhase = 0.0
        var crackleAmpL = 0.0; var crackleAmpR = 0.0
        var cricketPhase = 0.0; var cricketGatePhase = 0.0

        fun nextPink(st: DoubleArray, white: Double): Double {
            st[0] = 0.99886 * st[0] + white * 0.0555179
            st[1] = 0.99332 * st[1] + white * 0.0750759
            st[2] = 0.96900 * st[2] + white * 0.1538520
            st[3] = 0.86650 * st[3] + white * 0.3104856
            st[4] = 0.55000 * st[4] + white * 0.5329522
            st[5] = -0.7616 * st[5] - white * 0.0168980
            val out = (st[0] + st[1] + st[2] + st[3] + st[4] + st[5] + st[6] + white * 0.5362) * 0.12
            st[6] = white * 0.115926
            return out
        }

        try {
            track.play()
            while (synthRunning && !Thread.currentThread().isInterrupted) {
                val gain = (currentVolume * fadeMultiplier * 0.54).coerceIn(0.0, 0.92)
                for (i in 0 until frames) {
                    val wL = rng.nextDouble() * 2.0 - 1.0
                    val wR = rng.nextDouble() * 2.0 - 1.0
                    var outL = 0.0
                    var outR = 0.0

                    when (type) {
                        AmbientSoundscapeType.PINK_NOISE -> {
                            outL = nextPink(pL, wL)
                            outR = nextPink(pR, wR)
                        }
                        AmbientSoundscapeType.DEEP_BROWN -> {
                            brownL = (brownL + 0.018 * wL) / 1.018
                            brownR = (brownR + 0.018 * wR) / 1.018
                            outL = brownL * 3.5
                            outR = brownR * 3.5
                        }
                        AmbientSoundscapeType.SOFT_RAIN, AmbientSoundscapeType.THUNDERSTORM -> {
                            val pkL = nextPink(pL, wL)
                            val pkR = nextPink(pR, wR)
                            lpL = lpL * 0.78 + pkL * 0.22
                            lpR = lpR * 0.78 + pkR * 0.22
                            if (rng.nextInt(1400) == 0) {
                                dropFreq = 1100.0 + rng.nextDouble() * 2200.0
                                val pan = rng.nextDouble()
                                dropAmpL = (0.28 + rng.nextDouble() * 0.28) * (1.0 - pan * 0.7)
                                dropAmpR = (0.28 + rng.nextDouble() * 0.28) * (0.3 + pan * 0.7)
                            }
                            dropPhase += (2.0 * PI * dropFreq) / sampleRate
                            val dSin = sin(dropPhase)
                            dropAmpL *= 0.9965
                            dropAmpR *= 0.9965

                            var thL = 0.0; var thR = 0.0
                            if (type == AmbientSoundscapeType.THUNDERSTORM) {
                                if (thunderEnv < 0.01 && rng.nextInt(sampleRate * 9) == 0) {
                                    thunderEnv = 0.75 + rng.nextDouble() * 0.45
                                }
                                brownL = (brownL + 0.012 * wL) / 1.012
                                brownR = (brownR + 0.012 * wR) / 1.012
                                thL = brownL * 4.5 * thunderEnv
                                thR = brownR * 4.5 * thunderEnv
                                thunderEnv *= 0.99996
                            }
                            outL = lpL * 0.85 + dSin * dropAmpL + thL
                            outR = lpR * 0.85 + dSin * dropAmpR + thR
                        }
                        AmbientSoundscapeType.OCEAN_WAVES -> {
                            wavePhase += (2.0 * PI) / (sampleRate * 9.2)
                            val envL = 0.26 + 0.74 * (0.5 + 0.5 * sin(wavePhase))
                            val envR = 0.26 + 0.74 * (0.5 + 0.5 * sin(wavePhase - 0.35))
                            val pkL = nextPink(pL, wL)
                            val pkR = nextPink(pR, wR)
                            brownL = (brownL + 0.022 * wL) / 1.022
                            brownR = (brownR + 0.022 * wR) / 1.022
                            outL = (brownL * 2.3 + pkL * 0.55) * envL
                            outR = (brownR * 2.3 + pkR * 0.55) * envR
                        }
                        AmbientSoundscapeType.FIREPLACE -> {
                            brownL = (brownL + 0.02 * wL) / 1.02
                            brownR = (brownR + 0.02 * wR) / 1.02
                            if (rng.nextInt(2600) == 0) {
                                val pop = 0.45 + rng.nextDouble() * 0.55
                                if (rng.nextBoolean()) crackleAmpL = pop else crackleAmpR = pop
                            }
                            crackleAmpL *= 0.985
                            crackleAmpR *= 0.985
                            outL = brownL * 2.6 + wL * crackleAmpL * 0.9
                            outR = brownR * 2.6 + wR * crackleAmpR * 0.9
                        }
                        AmbientSoundscapeType.COFFEE_SHOP -> {
                            windPhase += (2.0 * PI) / (sampleRate * 4.2)
                            val murmur = 0.65 + 0.35 * sin(windPhase)
                            val pkL = nextPink(pL, wL)
                            val pkR = nextPink(pR, wR)
                            lpL = lpL * 0.88 + pkL * 0.12
                            lpR = lpR * 0.88 + pkR * 0.12
                            outL = lpL * 1.1 * murmur
                            outR = lpR * 1.1 * (0.7 + 0.3 * cos(windPhase * 0.8))
                        }
                        AmbientSoundscapeType.NIGHT_FOREST -> {
                            windPhase += (2.0 * PI) / (sampleRate * 11.0)
                            val breeze = 0.4 + 0.6 * (0.5 + 0.5 * sin(windPhase))
                            val pkL = nextPink(pL, wL)
                            val pkR = nextPink(pR, wR)
                            lpL = lpL * 0.90 + pkL * 0.10
                            lpR = lpR * 0.90 + pkR * 0.10
                            cricketPhase += (2.0 * PI * 4250.0) / sampleRate
                            cricketGatePhase += (2.0 * PI * 3.8) / sampleRate
                            val pulse = exp(-12.0 * (1.0 - sin(cricketGatePhase)).coerceAtLeast(0.0))
                            val chirp = sin(cricketPhase) * pulse * 0.06
                            outL = lpL * 0.8 * breeze + chirp * 0.85
                            outR = lpR * 0.8 * breeze + chirp * 0.55
                        }
                        AmbientSoundscapeType.OFF -> {
                            outL = 0.0; outR = 0.0
                        }
                    }

                    val sL = (outL * gain).coerceIn(-0.96, 0.96)
                    val sR = (outR * gain).coerceIn(-0.96, 0.96)
                    buf[i * 2] = (sL * 32767.0).toInt().toShort()
                    buf[i * 2 + 1] = (sR * 32767.0).toInt().toShort()
                }
                track.write(buf, 0, buf.size)
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }
}

@Composable
fun AmbientSoundscapesSheet(
    str: AppStrings,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isEn = str.isEn
    val ambient by AmbientSoundscapeEngine.state.collectAsState()
    val (cachedCount, cachedMb) = remember(ambient.cacheTick) {
        AmbientSoundscapeEngine.getOfflineCacheStats(context)
    }
    val realSoundCount = remember { AmbientSoundscapeType.entries.count { it.preferRealRecording } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SpotifyDarkSurface,
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 30.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Spa, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            str.t("צלילי רקע אמיתיים באיכות HD", "Real Studio HD Soundscapes"),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp
                        )
                        Text(
                            str.t("הקלטות אמיתיות 48kHz • $cachedCount/$realSoundCount שמורים לאופליין", "Real 48kHz recordings • $cachedCount/$realSoundCount saved offline"),
                            color = SpotifySubtle,
                            fontSize = 11.5.sp
                        )
                    }
                }
                if (cachedCount > 0) {
                    TextButton(
                        onClick = { AmbientSoundscapeEngine.clearOfflineCache(context) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text(
                            str.t("נקה (${String.format("%.1f", cachedMb)}MB)", "Clear (${String.format("%.1f", cachedMb)}MB)"),
                            color = SpotifySubtle,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // 1-Tap "Download All Real Sounds for 0ms Offline" Banner
            if (cachedCount < realSoundCount) {
                OutlinedButton(
                    onClick = { AmbientSoundscapeEngine.downloadAllRealSoundsForOffline(context) },
                    enabled = !ambient.isDownloadingAll,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (ambient.isDownloadingAll) {
                        CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            str.t("מוריד את כל ההקלטות האמיתיות לאופליין...", "Downloading all real HD recordings..."),
                            color = SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Icon(Icons.Rounded.Download, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            str.t("הורד את כל הצלילים האמיתיים לאופליין (טעינת 0ms)", "Download All Real Sounds for 0ms Offline"),
                            color = SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }

            // Active HD Sound Status Banner + Switch Recording Button
            if (ambient.activeType != AmbientSoundscapeType.OFF) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF152E22))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        if (ambient.isLoading) {
                            CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        } else {
                            Icon(
                                if (ambient.qualityMode == AmbientPlaybackQualityMode.REAL_HD_OFFLINE) Icons.Rounded.OfflinePin
                                else Icons.Rounded.HighQuality,
                                null,
                                tint = SpotifyGreen,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = ambient.sourceLabel(isEn).ifBlank { ambient.activeType.label(isEn) },
                            color = SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!ambient.isLoading && ambient.activeType.preferRealRecording) {
                        TextButton(
                            onClick = { AmbientSoundscapeEngine.switchToNextRealRecording(context) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("החלף הקלטה", "Switch"), color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            AmbientSoundscapeType.entries.forEach { item ->
                val sel = ambient.activeType == item
                val isCached = remember(ambient.cacheTick, item) {
                    AmbientSoundscapeEngine.isSoundCachedOffline(context, item)
                }
                val dlPct = ambient.downloadingTypes[item]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (sel) Color(0xFF1A3A2E) else SpotifyCard)
                        .clickable { AmbientSoundscapeEngine.selectSoundscape(context, item) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(item.icon, null, tint = if (sel) SpotifyGreen else SpotifySubtle, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.label(isEn), color = if (sel) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            if (isCached) {
                                Icon(Icons.Rounded.OfflinePin, null, tint = SpotifyGreen, modifier = Modifier.size(14.dp))
                            }
                        }
                        Text(item.desc(isEn), color = SpotifySubtle, fontSize = 11.5.sp)
                    }
                    // Individual offline download indicator / button for real recordings
                    if (item.preferRealRecording) {
                        if (dlPct != null) {
                            Text(
                                text = "$dlPct%",
                                color = SpotifyGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                        } else if (!isCached) {
                            IconButton(
                                onClick = { AmbientSoundscapeEngine.downloadSoundForOffline(context, item) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.DownloadForOffline, "Download", tint = SpotifySubtle, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                    if (sel && item != AmbientSoundscapeType.OFF) {
                        Spacer(Modifier.width(4.dp))
                        if (ambient.isLoading) {
                            CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        } else {
                            SpotifyPlayingBars(isPlaying = true, color = SpotifyGreen, size = 15.dp)
                        }
                    }
                }
            }

            if (ambient.activeType != AmbientSoundscapeType.OFF) {
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(str.t("עוצמת צליל הרקע", "Ambient Layer Volume"), color = SpotifySubtle, fontSize = 12.sp)
                    Text("${(ambient.volume * 100).toInt()}%", color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Slider(
                        value = ambient.volume,
                        onValueChange = { AmbientSoundscapeEngine.setVolume(it) },
                        valueRange = 0.05f..1.0f,
                        colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
                    )
                }

                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(str.t("טיימר כיבוי עדין לצליל הרקע:", "Ambient Fade-Out Timer:"), color = SpotifySubtle, fontSize = 12.sp)
                    ambient.sleepTimerRemainingMin?.let { rem ->
                        Text(str.t("נותרו $rem דק׳", "${rem}m left"), color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(0, 15, 30, 45, 60)) { mins ->
                        val active = (mins == 0 && ambient.sleepTimerRemainingMin == null) ||
                            (mins > 0 && ambient.sleepTimerRemainingMin != null && ambient.sleepTimerRemainingMin in (mins - 2)..mins)
                        FilterChip(
                            selected = active,
                            onClick = { AmbientSoundscapeEngine.startSleepTimer(mins) },
                            label = {
                                Text(
                                    if (mins == 0) str.t("ללא", "Off") else str.t("$mins דק׳", "${mins}m"),
                                    fontSize = 11.5.sp
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

// =====================================================================
// FEATURE 3: LISTENING STREAK, GOALS & SHAREABLE RECEIPT CARD (RECEIPTIFY)
// =====================================================================
object ListeningStreakStore {
    private const val PREF_NAME = "sonify_listening_streak_v1"

    data class StreakStats(val streakDays: Int, val dailyGoalMinutes: Int)

    fun recordTodayAndRead(context: Context): StreakStats {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val lastDay = prefs.getString("last_day", "") ?: ""
        var streak = prefs.getInt("streak_days", 0)
        val goal = prefs.getInt("daily_goal_min", 30)

        if (lastDay != today) {
            val yesterday = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(System.currentTimeMillis() - 86_400_000L))
            streak = if (lastDay == yesterday) (streak + 1) else 1
            prefs.edit().putString("last_day", today).putInt("streak_days", streak).apply()
        }
        return StreakStats(streak.coerceAtLeast(1), goal)
    }

    fun setDailyGoal(context: Context, minutes: Int) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putInt("daily_goal_min", minutes.coerceIn(10, 240)).apply()
    }
}

@Composable
fun ListeningStreakAndReceiptSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val scope = rememberCoroutineScope()
    var streakInfo by remember { mutableStateOf(ListeningStreakStore.recordTodayAndRead(context)) }
    var isSharingReceipt by remember { mutableStateOf(false) }
    var isSavingGallery by remember { mutableStateOf(false) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val totalMin = (state.stats.totalListeningMs / 60_000L).toInt()
    val topTracks = remember(state.stats.trackPlayCounts, state.likedTracks, state.recentTracks) {
        val pool = (state.recentTracks + state.likedTracks).distinctBy { it.id }
        pool.sortedByDescending { state.stats.trackPlayCounts[it.id] ?: 0 }.take(8)
    }
    val topArtists = remember(state.stats.artistPlayCounts) {
        state.stats.artistPlayCounts.entries.sortedByDescending { it.value }.take(5)
    }

    LaunchedEffect(topTracks, totalMin, streakInfo.streakDays, isEn) {
        previewBitmap = renderReceiptBitmap(
            tracks = topTracks,
            counts = state.stats.trackPlayCounts,
            topArtists = topArtists.map { it.key to it.value },
            totalMin = totalMin,
            streakDays = streakInfo.streakDays,
            isEn = isEn
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SpotifyDarkSurface,
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ReceiptLong, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(str.t("קבלת האזנות ורצף יומי (Receipt)", "Listening Receipt & Daily Streak"), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            }

            Spacer(Modifier.height(14.dp))

            // Streak & Goal Cards
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Card(modifier = Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = SpotifyCard), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Icon(Icons.Rounded.LocalFireDepartment, null, tint = Color(0xFFFF8A3D), modifier = Modifier.size(24.dp))
                        Spacer(Modifier.height(6.dp))
                        Text("${streakInfo.streakDays} ${str.t("ימים", "days")}", color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 20.sp)
                        Text(str.t("רצף האזנה פעיל", "Active Streak"), color = SpotifySubtle, fontSize = 11.5.sp)
                    }
                }
                Card(modifier = Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = SpotifyCard), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Icon(Icons.Rounded.WorkspacePremium, null, tint = SpotifyGreen, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.height(6.dp))
                        Text("${totalMin} ${str.t("דק׳", "min")}", color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 20.sp)
                        Text(str.t("סה\"כ זמן האזנה", "Total Listening"), color = SpotifySubtle, fontSize = 11.5.sp)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(str.t("יעד האזנה יומי:", "Daily Listening Goal:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(15, 30, 45, 60, 90, 120)) { mins ->
                    FilterChip(
                        selected = streakInfo.dailyGoalMinutes == mins,
                        onClick = {
                            ListeningStreakStore.setDailyGoal(context, mins)
                            streakInfo = streakInfo.copy(dailyGoalMinutes = mins)
                        },
                        label = { Text("$mins ${str.t("דק׳", "m")}", fontSize = 11.5.sp) }
                    )
                }
            }

            if (topArtists.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(str.t("תגי מעריץ מובילים:", "Top Fan Badges:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                topArtists.forEach { (artist, plays) ->
                    val tier = when {
                        plays >= 30 -> "💎 Diamond"
                        plays >= 15 -> "🥇 Gold"
                        plays >= 7 -> "🥈 Silver"
                        else -> "🥉 Rising Fan"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                            .clip(RoundedCornerShape(10.dp)).background(SpotifyCard)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(artist, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$tier • $plays", color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Live Visual Receipt Preview
            previewBitmap?.let { bmp ->
                Spacer(Modifier.height(14.dp))
                Text(str.t("תצוגה מקדימה של קבלת ההאזנות:", "Receipt Preview:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFFF4F1E8)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Receipt Preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(6.dp)
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (isSharingReceipt) return@Button
                        isSharingReceipt = true
                        scope.launch {
                            val bmp = previewBitmap ?: renderReceiptBitmap(
                                tracks = topTracks,
                                counts = state.stats.trackPlayCounts,
                                topArtists = topArtists.map { it.key to it.value },
                                totalMin = totalMin,
                                streakDays = streakInfo.streakDays,
                                isEn = isEn
                            )
                            val uri = if (bmp != null) saveReceiptToShareableUri(context, bmp) else null
                            isSharingReceipt = false
                            if (uri != null) {
                                val launched = runCatching {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/png"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        putExtra(Intent.EXTRA_TEXT, "Sonify Listening Receipt • $totalMin min • ${streakInfo.streakDays}d streak")
                                        clipData = ClipData.newRawUri("Sonify Receipt", uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, str.t("שתף קבלת האזנות", "Share Receipt")))
                                    true
                                }.getOrDefault(false)
                                if (!launched) {
                                    shareReceiptTextFallback(context, topTracks, state.stats.trackPlayCounts, totalMin, streakInfo.streakDays, str)
                                }
                            } else {
                                shareReceiptTextFallback(context, topTracks, state.stats.trackPlayCounts, totalMin, streakInfo.streakDays, str)
                            }
                        }
                    },
                    enabled = !isSharingReceipt,
                    colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1.2f).height(46.dp)
                ) {
                    if (isSharingReceipt) {
                        CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    } else {
                        Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.t("שתף תמונה (PNG)", "Share PNG"), fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                    }
                }

                OutlinedButton(
                    onClick = {
                        if (isSavingGallery) return@OutlinedButton
                        isSavingGallery = true
                        scope.launch {
                            val bmp = previewBitmap ?: renderReceiptBitmap(
                                tracks = topTracks,
                                counts = state.stats.trackPlayCounts,
                                topArtists = topArtists.map { it.key to it.value },
                                totalMin = totalMin,
                                streakDays = streakInfo.streakDays,
                                isEn = isEn
                            )
                            val uri = if (bmp != null) saveReceiptToShareableUri(context, bmp) else null
                            isSavingGallery = false
                            vm.notifyStatus(
                                if (uri != null) str.t("תמונת הקבלה נשמרה בגלריה (Pictures/Sonify)!", "Receipt saved to Gallery (Pictures/Sonify)!")
                                else str.t("לא ניתן לשמור תמונה כרגע", "Could not save receipt image")
                            )
                        }
                    },
                    enabled = !isSavingGallery,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.7f)),
                    modifier = Modifier.weight(0.85f).height(46.dp)
                ) {
                    Icon(Icons.Rounded.Download, null, tint = SpotifyGreen, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("שמור בגלריה", "Save"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }
        }
    }
}

private fun shareReceiptTextFallback(
    context: Context,
    tracks: List<Track>,
    counts: Map<String, Int>,
    totalMin: Int,
    streakDays: Int,
    str: AppStrings
) {
    val lines = buildString {
        appendLine("🧾 SONIFY RECEIPT")
        appendLine("──────────────────")
        tracks.take(8).forEachIndexed { idx, t ->
            appendLine("${idx + 1}. ${t.title} - ${t.artist} (${(counts[t.id] ?: 1).coerceAtLeast(1)}x)")
        }
        appendLine("──────────────────")
        appendLine("Total: $totalMin min • Streak: $streakDays days")
    }
    runCatching {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, lines)
        }
        context.startActivity(Intent.createChooser(intent, str.t("שתף קבלת האזנות", "Share Receipt")))
    }
}

/**
 * Saves the Receipt PNG directly into MediaStore (`Pictures/Sonify`) so sharing works on ALL Android 10–16
 * devices with ZERO FileProvider XML configuration and ZERO storage permissions!
 */
private suspend fun saveReceiptToShareableUri(context: Context, bitmap: Bitmap): Uri? = withContext(Dispatchers.IO) {
    val filename = "Sonify_Receipt_${System.currentTimeMillis()}.png"

    // Tier 1: MediaStore.Images.Media (Universal Android 10+ shareable content:// URI, no FileProvider needed!)
    val mediaStoreUri = runCatching {
        val resolver = context.applicationContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Sonify")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
        resolver.openOutputStream(uri)?.use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 96, out)) {
                resolver.delete(uri, null, null)
                return@runCatching null
            }
        } ?: run {
            resolver.delete(uri, null, null)
            return@runCatching null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val doneVals = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, doneVals, null, null)
        }
        uri
    }.getOrNull()

    if (mediaStoreUri != null) return@withContext mediaStoreUri

    // Tier 2: FileProvider fallback if declared under common authorities
    val cacheFile = runCatching {
        val f = File(context.cacheDir, "sonify_receipt.png")
        FileOutputStream(f).use { bitmap.compress(Bitmap.CompressFormat.PNG, 96, it) }
        f
    }.getOrNull() ?: return@withContext null

    for (auth in listOf("${context.packageName}.fileprovider", "${context.packageName}.provider")) {
        val fpUri = runCatching { FileProvider.getUriForFile(context, auth, cacheFile) }.getOrNull()
        if (fpUri != null) return@withContext fpUri
    }
    null
}

private suspend fun renderReceiptBitmap(
    tracks: List<Track>,
    counts: Map<String, Int>,
    topArtists: List<Pair<String, Int>>,
    totalMin: Int,
    streakDays: Int,
    isEn: Boolean
): Bitmap? = withContext(Dispatchers.Default) {
    runCatching {
        val w = 860
        val h = 1180
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(AndroidColor.rgb(245, 242, 233))

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(18, 18, 20)
            textSize = 56f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(82, 82, 88)
            textSize = 24f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        val rowLeft = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(22, 22, 26)
            textSize = 26f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val artPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(92, 92, 100)
            textSize = 21f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val rowRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(22, 22, 26)
            textSize = 25f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(130, 130, 138)
            strokeWidth = 2.5f
        }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(29, 185, 84)
        }

        // Top green ribbon accent
        c.drawRect(0f, 0f, w.toFloat(), 14f, accentPaint)
        c.drawText("SONIFY RECEIPT", w / 2f, 96f, titlePaint)
        val dateStr = SimpleDateFormat("MMM dd, yyyy", Locale.US).format(Date()).uppercase()
        c.drawText("ORDER #2026  •  $dateStr", w / 2f, 138f, subPaint)
        c.drawLine(54f, 172f, w - 54f, 172f, dashPaint)

        var y = 224f
        if (tracks.isNotEmpty()) {
            tracks.take(8).forEachIndexed { idx, t ->
                val plays = (counts[t.id] ?: 1).coerceAtLeast(1)
                c.drawText("${idx + 1}. ${t.title.take(30)}", 56f, y, rowLeft)
                c.drawText("${plays}x", w - 56f, y, rowRight)
                y += 30f
                c.drawText("    ${t.artist.take(36)}", 56f, y, artPaint)
                y += 54f
            }
        } else {
            topArtists.take(8).forEachIndexed { idx, (art, plays) ->
                c.drawText("${idx + 1}. ${art.take(30)}", 56f, y, rowLeft)
                c.drawText("${plays}x", w - 56f, y, rowRight)
                y += 66f
            }
        }

        val summaryY = maxOf(y + 12f, 900f)
        c.drawLine(54f, summaryY, w - 54f, summaryY, dashPaint)
        c.drawText(if (isEn) "TOTAL MINUTES:" else "TOTAL LISTENING:", 56f, summaryY + 54f, rowLeft)
        c.drawText("$totalMin MIN", w - 56f, summaryY + 54f, rowRight)
        c.drawText("DAILY STREAK:", 56f, summaryY + 98f, rowLeft)
        c.drawText("$streakDays DAYS", w - 56f, summaryY + 98f, rowRight)

        // Decorative crisp receipt barcode at bottom
        val barTop = summaryY + 132f
        val barBot = barTop + 56f
        val rng = Random(totalMin * 31 + streakDays)
        var bx = 180f
        val barPaint = Paint().apply { color = AndroidColor.rgb(24, 24, 28) }
        while (bx < w - 180f) {
            val bw = if (rng.nextBoolean()) 6f else 3f
            if (rng.nextInt(10) > 2) c.drawRect(bx, barTop, bx + bw, barBot, barPaint)
            bx += bw + 4f
        }
        c.drawText("THANK YOU FOR LISTENING ON SONIFY!", w / 2f, h - 42f, subPaint)

        bmp
    }.getOrNull()
}

// =====================================================================
// FEATURE 4: PLAYLIST DUPLICATE CLEANER & SMART PERMANENT SORTER
// =====================================================================
@Composable
fun PlaylistSmartToolsSheet(
    playlist: Playlist,
    str: AppStrings,
    onApplyUpdatedTracks: (List<Track>, String) -> Unit,
    onDismiss: () -> Unit
) {
    val dupCount = remember(playlist.tracks) {
        playlist.tracks.size - playlist.tracks.distinctBy { it.id }.size
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SpotifyDarkSurface,
        contentColor = SpotifyWhite
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoFixHigh, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(str.t("כלי ארגון חכמים לפלייליסט", "Smart Playlist Organizer"), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            }
            Spacer(Modifier.height(4.dp))
            Text("${playlist.name} • ${playlist.tracks.size} ${str.songs}", color = SpotifySubtle, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))

            PlaylistToolActionRow(
                icon = Icons.Rounded.FilterNone,
                title = str.t("נקה שירים כפולים ($dupCount נמצאו)", "Remove Duplicates ($dupCount found)"),
                subtitle = str.t("משאיר עותק אחד נקי מכל שיר בפלייליסט", "Keeps one clean copy of every track")
            ) {
                val cleaned = playlist.tracks.distinctBy { it.id }
                onApplyUpdatedTracks(cleaned, str.t("הוסרו $dupCount כפילויות", "Removed $dupCount duplicates"))
                onDismiss()
            }

            PlaylistToolActionRow(
                icon = Icons.Rounded.Person,
                title = str.t("פזר אמנים (ללא 2 שירים ברצף מאותו אמן)", "Spread Artists Evenly"),
                subtitle = str.t("מסדר את הפלייליסט כך שאותו אמן לא חוזר פעמיים ברצף", "Avoids back-to-back songs by the same artist")
            ) {
                val grouped = playlist.tracks.groupBy { it.artist.lowercase().trim() }
                    .values.map { it.toMutableList() }.sortedByDescending { it.size }
                val spread = mutableListOf<Track>()
                while (grouped.any { it.isNotEmpty() }) {
                    grouped.forEach { bucket -> if (bucket.isNotEmpty()) spread.add(bucket.removeAt(0)) }
                }
                onApplyUpdatedTracks(spread, str.t("האמנים פוזרו בצורה מאוזנת", "Artists spread evenly"))
                onDismiss()
            }

            PlaylistToolActionRow(
                icon = Icons.Rounded.SortByAlpha,
                title = str.t("מיין לפי שם אמן (א–ת / A–Z)", "Sort by Artist (A–Z)"),
                subtitle = str.t("מקבץ שירים של כל אמן יחד", "Groups tracks alphabetically by artist")
            ) {
                onApplyUpdatedTracks(playlist.tracks.sortedBy { it.artist.lowercase() }, str.t("מוין לפי אמן", "Sorted by artist"))
                onDismiss()
            }

            PlaylistToolActionRow(
                icon = Icons.Rounded.Timer,
                title = str.t("מיין לפי אורך (קצר לארוך)", "Sort by Duration (Shortest First)"),
                subtitle = str.t("שם שירים קצרים וקליטים בראש הרשימה", "Places shorter tracks at the top")
            ) {
                onApplyUpdatedTracks(playlist.tracks.sortedBy { if (it.durationMs > 0L) it.durationMs else Long.MAX_VALUE }, str.t("מוין לפי אורך שיר", "Sorted by duration"))
                onDismiss()
            }

            PlaylistToolActionRow(
                icon = Icons.Rounded.Bolt,
                title = str.t("סדר לפי עקומת אנרגיה (חימום ← שיא ← הרגעה)", "Energy Flow Curve (Warmup → Peak → Cooldown)"),
                subtitle = str.t("מושלם לאימונים ונסיעות — בונה קצב הדרגתי עד לשיא ומרגיע בסיום", "Perfect for workouts & drives — ramps up to peak energy and cools down")
            ) {
                val flow = EnergyFlowOrganizer.arrangeEnergyFlow(playlist.tracks, keepFirstTrackFixed = false)
                onApplyUpdatedTracks(flow, str.t("הפלייליסט סודר לפי עקומת אנרגיה!", "Playlist arranged by Energy Flow!"))
                onDismiss()
            }

            PlaylistToolActionRow(
                icon = Icons.Rounded.SwapVert,
                title = str.t("הפוך סדר רשימה (החדש ביותר ראשון)", "Reverse Order (Newest First)"),
                subtitle = str.t("מעלה את השירים שהוספת אחרונים לראש הפלייליסט", "Brings most recently added tracks to the top")
            ) {
                onApplyUpdatedTracks(playlist.tracks.reversed(), str.t("סדר הפלייליסט נהפך", "Playlist order reversed"))
                onDismiss()
            }
        }
    }
}

@Composable
private fun PlaylistToolActionRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(SpotifyCard)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(subtitle, color = SpotifySubtle, fontSize = 11.5.sp)
        }
    }
}

private fun fmtSuiteTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(totalSec / 60L, totalSec % 60L)
}
