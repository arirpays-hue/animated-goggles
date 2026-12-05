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
import android.os.PowerManager
import android.provider.MediaStore
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
// FEATURE 2: COMPLETE MULTI-LAYER STUDIO HD AMBIENT & SLEEP SOUNDSCAPES
//            - Battle-tested Search (StreamRepository + YouTube Music WEB_REMIX + YouTube WEB)
//            - Battle-tested InnerTubeTurboStreamEngine resolver & turbo downloader (multi-candidate retry!)
//            - Strict cross-soundscape videoId deduplication + 10 distinct 48kHz Stereo DSP engines
//            - Clean non-overlapping Pause & Stop controls (zero 48dp IconButton collision!)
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
        "הקלטת גשם עדין אמיתית באיכות HD לשינה וריכוז",
        "Real HD gentle window rain recording",
        Icons.Rounded.WaterDrop,
        "gentle light rain on window glass sound",
        "soft rain falling sound effect",
        preferRealRecording = true
    ),
    THUNDERSTORM(
        "סופת רעמים וגשם לילה",
        "Night Thunderstorm & Rain",
        "הקלטת גשם חזק ורעמים רועמים באיכות סטודיו",
        "Real HD heavy rain & rolling thunder",
        Icons.Rounded.Thunderstorm,
        "loud rolling thunder storm heavy rain sound",
        "thunderstorm rumble rain sound effect",
        preferRealRecording = true
    ),
    OCEAN_WAVES(
        "גלי ים אמיתיים בחוף",
        "Real Ocean Waves",
        "הקלטת גלי ים מתנפצים על החוף",
        "Real HD ocean surf & beach waves",
        Icons.Rounded.Waves,
        "ocean waves crashing beach surf sound",
        "sea waves shore nature sound effect",
        preferRealRecording = true
    ),
    FIREPLACE(
        "אח בוערת ועץ מתפצפץ",
        "Crackling Fireplace",
        "הקלטת אח אמיתית עם פצפוץ עצים חם ומרגיע",
        "Real HD crackling wood fire ambience",
        Icons.Rounded.LocalFireDepartment,
        "fireplace wood logs crackling fire sound",
        "campfire burning wood crackle sound effect",
        preferRealRecording = true
    ),
    COFFEE_SHOP(
        "בית קפה שקט לריכוז",
        "Cozy Coffee Shop",
        "אווירת בית קפה אמיתית עם רחש שיחות וכוסות",
        "Real HD coffee shop chatter & espresso ambience",
        Icons.Rounded.LocalCafe,
        "coffee shop cafe people chatter ambience sound",
        "busy cafe background murmur sound effect",
        preferRealRecording = true
    ),
    NIGHT_FOREST(
        "יער לילה וצרצרים",
        "Night Forest & Crickets",
        "הקלטת לילה אמיתית של צרצרים וטבע ביער",
        "Real HD night crickets & forest ambience",
        Icons.Rounded.Forest,
        "crickets chirping summer night forest sound",
        "night cicadas crickets nature sound effect",
        preferRealRecording = true
    ),
    FOREST_STREAM(
        "נחל ופלג מים ביער",
        "Forest Stream & River",
        "הקלטת זרימת נחל ופלג מים צלול בטבע",
        "Real HD flowing mountain brook & river stream",
        Icons.Rounded.Water,
        "babbling brook mountain river stream water sound",
        "flowing creek waterfall nature sound effect",
        preferRealRecording = true
    ),
    PINK_NOISE(
        "רעש ורוד HD (פוקוס)",
        "HD Pink Noise (Focus)",
        "רעש ורוד סטריאו מאוזן 48kHz (0ms אופליין)",
        "Balanced studio 48kHz stereo pink noise (0ms offline)",
        Icons.Rounded.GraphicEq,
        "",
        "",
        preferRealRecording = false
    ),
    DEEP_BROWN(
        "רעש חום עמוק HD (שינה)",
        "HD Deep Brown Noise",
        "תדרים נמוכים עמוקים וחמים 48kHz (0ms אופליין)",
        "Deep warm 48kHz sub-bass brown noise (0ms offline)",
        Icons.Rounded.NightsStay,
        "",
        "",
        preferRealRecording = false
    ),
    WHITE_NOISE(
        "רעש לבן HD (מיסוך מלא)",
        "HD Pure White Noise",
        "רעש לבן בהיר למיסוך מלא 48kHz (0ms אופליין)",
        "Crisp bright 48kHz full-spectrum masking noise (0ms offline)",
        Icons.Rounded.Air,
        "",
        "",
        preferRealRecording = false
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun desc(isEn: Boolean) = if (isEn) descEn else descHe
}

enum class AmbientMixPreset(
    val labelHe: String,
    val labelEn: String,
    val icon: ImageVector,
    val layers: Map<AmbientSoundscapeType, Float>
) {
    DEEP_SLEEP(
        "שינה עמוקה",
        "Deep Sleep",
        Icons.Rounded.Bedtime,
        mapOf(AmbientSoundscapeType.SOFT_RAIN to 0.72f, AmbientSoundscapeType.DEEP_BROWN to 0.45f)
    ),
    RAINY_CABIN(
        "בקתה גשומה",
        "Rainy Cabin",
        Icons.Rounded.Fireplace,
        mapOf(AmbientSoundscapeType.SOFT_RAIN to 0.68f, AmbientSoundscapeType.FIREPLACE to 0.58f)
    ),
    STUDY_CAFE(
        "בית קפה לפוקוס",
        "Study Cafe",
        Icons.Rounded.LocalCafe,
        mapOf(AmbientSoundscapeType.COFFEE_SHOP to 0.66f, AmbientSoundscapeType.SOFT_RAIN to 0.36f)
    ),
    NIGHT_NATURE(
        "טבע לילי",
        "Night Nature",
        Icons.Rounded.Forest,
        mapOf(AmbientSoundscapeType.FOREST_STREAM to 0.64f, AmbientSoundscapeType.NIGHT_FOREST to 0.48f)
    ),
    DEEP_FOCUS(
        "ריכוז עמוק (0ms)",
        "Deep Focus (0ms)",
        Icons.Rounded.Psychology,
        mapOf(AmbientSoundscapeType.PINK_NOISE to 0.58f, AmbientSoundscapeType.DEEP_BROWN to 0.34f)
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class AmbientPlaybackQualityMode {
    IDLE,
    REAL_HD_OFFLINE,
    REAL_HD_STREAM,
    STEREO_48K_OFFLINE
}

data class AmbientSoundscapeState(
    val activeType: AmbientSoundscapeType = AmbientSoundscapeType.OFF,
    val activeLayers: Map<AmbientSoundscapeType, Float> = emptyMap(),
    val layerQualityModes: Map<AmbientSoundscapeType, AmbientPlaybackQualityMode> = emptyMap(),
    val loadingLayers: Set<AmbientSoundscapeType> = emptySet(),
    val volume: Float = 0.48f,
    val isPaused: Boolean = false,
    val isLoading: Boolean = false,
    val qualityMode: AmbientPlaybackQualityMode = AmbientPlaybackQualityMode.IDLE,
    val activeSourceLabelHe: String = "",
    val activeSourceLabelEn: String = "",
    val downloadNoticeHe: String = "",
    val downloadNoticeEn: String = "",
    val sleepTimerRemainingMin: Int? = null,
    val pauseWithMusic: Boolean = false,
    val duckDuringDj: Boolean = true,
    val stopWithMainSleepTimer: Boolean = true,
    val downloadingTypes: Map<AmbientSoundscapeType, Int> = emptyMap(),
    val isDownloadingAll: Boolean = false,
    val cacheTick: Int = 0
) {
    val isActive: Boolean
        get() = activeLayers.isNotEmpty() && activeType != AmbientSoundscapeType.OFF

    val activeLayerCount: Int
        get() = activeLayers.size

    fun sourceLabel(isEn: Boolean): String = if (isEn) activeSourceLabelEn else activeSourceLabelHe
    fun downloadNotice(isEn: Boolean): String = if (isEn) downloadNoticeEn else downloadNoticeHe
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

object AmbientSoundscapeEngine {
    private const val PREF_NAME = "sonify_ambient_hd_v3"
    private const val CACHE_DIR_NAME = "sonify_ambient_hd"
    private const val MIN_VALID_CACHE_BYTES = 80_000L
    private const val MAX_AUTO_CACHE_BYTES = 45L * 1024L * 1024L
    const val MAX_ACTIVE_LAYERS = 3

    private val _state = MutableStateFlow(AmbientSoundscapeState())
    val state: StateFlow<AmbientSoundscapeState> = _state.asStateFlow()

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val layerGenerations = ConcurrentHashMap<AmbientSoundscapeType, AtomicLong>()
    private val candidatePoolMap = ConcurrentHashMap<AmbientSoundscapeType, List<Pair<String, String>>>()
    private val activeVariantIndexMap = ConcurrentHashMap<AmbientSoundscapeType, Int>()
    private val assignedVideoIdByType = ConcurrentHashMap<AmbientSoundscapeType, String>()
    private val activeDownloadJobs = ConcurrentHashMap<AmbientSoundscapeType, Job>()
    private val layerResolveJobs = ConcurrentHashMap<AmbientSoundscapeType, Job>()
    private val layerWatchdogJobs = ConcurrentHashMap<AmbientSoundscapeType, Job>()

    private val layerExoPlayers = ConcurrentHashMap<AmbientSoundscapeType, ExoPlayer>()
    private val layerActiveGens = ConcurrentHashMap<AmbientSoundscapeType, Long>()
    private val layerIsStreamingRemote = ConcurrentHashMap<AmbientSoundscapeType, Boolean>()

    private val activeSynthLayers = ConcurrentHashMap<AmbientSoundscapeType, Float>()
    private val allLayerVolumes = ConcurrentHashMap<AmbientSoundscapeType, Float>()

    @Volatile private var boundRepo: StreamRepository? = null
    @Volatile private var prefsLoaded = false
    @Volatile private var cachedAppContext: Context? = null
    @Volatile private var offlineModeEnabled = false
    @Volatile private var pausedByMusicSync = false
    @Volatile private var djDuckingActive = false
    @Volatile private var masterVolume = 0.48f
    @Volatile private var fadeMultiplier = 1.0f
    @Volatile private var fadeJob: Job? = null
    @Volatile private var timerJob: Job? = null
    @Volatile private var downloadAllJob: Job? = null
    @Volatile private var synthThread: Thread? = null
    @Volatile private var synthRunning = false
    @Volatile private var ambientWakeLock: PowerManager.WakeLock? = null

    private val apiHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(10, 4, TimeUnit.MINUTES))
            .connectTimeout(4500, TimeUnit.MILLISECONDS)
            .readTimeout(6000, TimeUnit.MILLISECONDS)
            .callTimeout(7500, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
    }

    private val streamHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(8, 4, TimeUnit.MINUTES))
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(14, TimeUnit.SECONDS)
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
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(14, TimeUnit.SECONDS)
            .callTimeout(40, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val FORBIDDEN_AMBIENT_WORDS = listOf(
        "music", "piano", "guitar", "flute", "violin", "harp", "cello", "jazz", "lofi", "lo-fi",
        "beats", "song", "melody", "instrumental", "binaural beat", "432hz", "528hz", "solfeggio",
        "guided", "meditation voice", "talking", "whisper", "lyrics", "remix", "cover", "karaoke",
        "מוזיקה", "פסנתר", "גיטרה", "שיר", "מנגינה", "מדיטציה מודרכת"
    )

    private fun genFor(type: AmbientSoundscapeType): AtomicLong =
        layerGenerations.getOrPut(type) { AtomicLong(0L) }

    fun bindRepository(repo: StreamRepository) {
        boundRepo = repo
    }

    fun ensureLoaded(context: Context) {
        val appCtx = context.applicationContext
        cachedAppContext = appCtx
        if (prefsLoaded) return
        synchronized(this) {
            if (prefsLoaded) return
            val p = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val vol = p.getFloat("master_vol", 0.48f).coerceIn(0.05f, 1.0f)
            val pauseWithMusic = p.getBoolean("pause_with_music", false)
            val duckDj = p.getBoolean("duck_during_dj", true)
            val stopSleep = p.getBoolean("stop_with_main_sleep", true)
            AmbientSoundscapeType.entries.filter { it.preferRealRecording }.forEach { t ->
                val vid = p.getString("vid_${t.name}", "").orEmpty()
                if (vid.length == 11) assignedVideoIdByType[t] = vid
            }
            masterVolume = vol
            _state.update {
                it.copy(
                    volume = vol,
                    pauseWithMusic = pauseWithMusic,
                    duckDuringDj = duckDj,
                    stopWithMainSleepTimer = stopSleep
                )
            }
            prefsLoaded = true
        }
    }

    fun setOfflineMode(offline: Boolean) {
        offlineModeEnabled = offline
    }

    fun setPauseWithMusic(context: Context, enabled: Boolean) {
        ensureLoaded(context)
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean("pause_with_music", enabled).apply()
        _state.update { it.copy(pauseWithMusic = enabled) }
        if (!enabled && pausedByMusicSync) {
            pausedByMusicSync = false
            setPaused(false)
        }
    }

    fun setDuckDuringDj(context: Context, enabled: Boolean) {
        ensureLoaded(context)
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean("duck_during_dj", enabled).apply()
        _state.update { it.copy(duckDuringDj = enabled) }
        applyAllLayerVolumes()
    }

    fun setStopWithMainSleepTimer(context: Context, enabled: Boolean) {
        ensureLoaded(context)
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean("stop_with_main_sleep", enabled).apply()
        _state.update { it.copy(stopWithMainSleepTimer = enabled) }
    }

    fun onMainMusicPlaybackChanged(isMainPlaying: Boolean) {
        val st = _state.value
        if (!st.pauseWithMusic || !st.isActive) return
        if (!isMainPlaying && !st.isPaused) {
            pausedByMusicSync = true
            setPaused(true)
        } else if (isMainPlaying && st.isPaused && pausedByMusicSync) {
            pausedByMusicSync = false
            setPaused(false)
        }
    }

    fun onDjDuckingChanged(ducking: Boolean) {
        if (djDuckingActive == ducking) return
        djDuckingActive = ducking
        applyAllLayerVolumes()
    }

    fun onMainSleepTimerFinished() {
        val st = _state.value
        if (st.stopWithMainSleepTimer && st.isActive) {
            stop()
        }
    }

    fun resetPrefsToDefaults(context: Context) {
        val appCtx = context.applicationContext
        cachedAppContext = appCtx
        stop()
        masterVolume = 0.48f
        prefsLoaded = true
        appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putFloat("master_vol", 0.48f)
            .putBoolean("pause_with_music", false)
            .putBoolean("duck_during_dj", true)
            .putBoolean("stop_with_main_sleep", true)
            .apply()
        _state.update {
            it.copy(
                volume = 0.48f,
                pauseWithMusic = false,
                duckDuringDj = true,
                stopWithMainSleepTimer = true
            )
        }
    }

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
        assignedVideoIdByType.clear()
        _state.update {
            it.copy(
                downloadingTypes = emptyMap(),
                isDownloadingAll = false,
                downloadNoticeHe = "",
                downloadNoticeEn = "",
                cacheTick = it.cacheTick + 1
            )
        }
    }

    private fun acquireWakeLockIfNeeded() {
        val ctx = cachedAppContext ?: return
        runCatching {
            if (ambientWakeLock == null) {
                val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
                ambientWakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sonify::AmbientWakeLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (ambientWakeLock?.isHeld == false) {
                ambientWakeLock?.acquire(4L * 60L * 60L * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (ambientWakeLock?.isHeld == true) ambientWakeLock?.release()
        }
    }

    fun setVolume(vol: Float) {
        val clamped = vol.coerceIn(0.05f, 1.0f)
        masterVolume = clamped
        cachedAppContext?.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            ?.edit()?.putFloat("master_vol", clamped)?.apply()
        _state.update { it.copy(volume = clamped) }
        applyAllLayerVolumes()
    }

    fun setLayerVolume(type: AmbientSoundscapeType, vol: Float) {
        if (type == AmbientSoundscapeType.OFF) return
        val clamped = vol.coerceIn(0.10f, 1.0f)
        allLayerVolumes[type] = clamped
        if (activeSynthLayers.containsKey(type)) {
            activeSynthLayers[type] = clamped
        }
        _state.update { cur ->
            if (type !in cur.activeLayers) cur
            else cur.copy(activeLayers = cur.activeLayers + (type to clamped))
        }
        applyAllLayerVolumes()
    }

    private fun effectiveLayerGain(type: AmbientSoundscapeType): Float {
        val layerVol = allLayerVolumes[type] ?: 0.72f
        val duckMult = if (djDuckingActive && _state.value.duckDuringDj) 0.25f else 1.0f
        val pauseMult = if (_state.value.isPaused) 0f else 1.0f
        return (masterVolume * layerVol * fadeMultiplier * duckMult * pauseMult).coerceIn(0f, 1f)
    }

    private fun applyAllLayerVolumes() {
        val snapshot = allLayerVolumes.keys.associateWith { effectiveLayerGain(it) }
        mainHandler.post {
            layerExoPlayers.forEach { (type, exo) ->
                val g = snapshot[type] ?: 0f
                runCatching { exo.volume = g }
            }
        }
    }

    fun togglePaused() {
        pausedByMusicSync = false
        setPaused(!_state.value.isPaused)
    }

    fun setPaused(paused: Boolean) {
        if (!_state.value.isActive) return
        _state.update { it.copy(isPaused = paused) }
        if (paused) {
            releaseWakeLock()
            mainHandler.post {
                layerExoPlayers.values.forEach { exo ->
                    runCatching {
                        exo.playWhenReady = false
                        exo.pause()
                    }
                }
            }
        } else {
            acquireWakeLockIfNeeded()
            mainHandler.post {
                layerExoPlayers.forEach { (type, exo) ->
                    if (_state.value.activeLayers.containsKey(type)) {
                        runCatching {
                            exo.volume = effectiveLayerGain(type)
                            exo.playWhenReady = true
                            exo.play()
                        }
                    }
                }
            }
            if (activeSynthLayers.isNotEmpty() && !synthRunning) {
                ensureStereo48kSynthRunning()
            }
        }
        applyAllLayerVolumes()
    }

    fun startSleepTimer(minutes: Int) {
        timerJob?.cancel()
        if (minutes <= 0) {
            fadeMultiplier = 1f
            applyAllLayerVolumes()
            _state.update { it.copy(sleepTimerRemainingMin = null) }
            return
        }
        timerJob = engineScope.launch {
            var remainingSec = minutes * 60
            while (remainingSec > 0 && isActive) {
                if (!_state.value.isActive) {
                    _state.update { it.copy(sleepTimerRemainingMin = null) }
                    return@launch
                }
                _state.update { it.copy(sleepTimerRemainingMin = (remainingSec + 59) / 60) }
                if (remainingSec <= 6) {
                    fadeMultiplier = (remainingSec / 6f).coerceIn(0.05f, 1f)
                    applyAllLayerVolumes()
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
        if (appCtx != null) ensureLoaded(appCtx)

        if (type == AmbientSoundscapeType.OFF) {
            stop()
            return
        }

        if (!forceNextVariant && _state.value.activeLayers.size == 1 && _state.value.activeLayers.containsKey(type)) {
            if (_state.value.isPaused) setPaused(false)
            return
        }

        val others = _state.value.activeLayers.keys.filter { it != type }
        others.forEach { removeLayerInternal(it) }
        addOrStartLayer(appCtx, type, initialVol = allLayerVolumes[type] ?: 0.78f, forceNextVariant = forceNextVariant)
    }

    fun toggleLayer(context: Context?, type: AmbientSoundscapeType): Boolean {
        val appCtx = context?.applicationContext ?: cachedAppContext
        if (appCtx != null) ensureLoaded(appCtx)

        if (type == AmbientSoundscapeType.OFF) {
            stop()
            return true
        }

        val currentLayers = _state.value.activeLayers
        if (type in currentLayers) {
            removeLayerInternal(type)
            if (_state.value.activeLayers.isEmpty()) {
                stop()
            } else {
                refreshPrimarySummaryState()
            }
            return true
        }

        if (currentLayers.size >= MAX_ACTIVE_LAYERS) {
            return false
        }

        val defaultVol = when (currentLayers.size) {
            0 -> 0.78f
            1 -> 0.56f
            else -> 0.44f
        }
        addOrStartLayer(appCtx, type, initialVol = allLayerVolumes[type] ?: defaultVol, forceNextVariant = false)
        return true
    }

    fun applyMixPreset(context: Context?, preset: AmbientMixPreset) {
        val appCtx = context?.applicationContext ?: cachedAppContext
        if (appCtx != null) ensureLoaded(appCtx)

        val existingKeys = _state.value.activeLayers.keys.toList()
        existingKeys.filterNot { it in preset.layers.keys }.forEach { removeLayerInternal(it) }

        pausedByMusicSync = false
        fadeMultiplier = 1f
        _state.update { it.copy(isPaused = false) }

        preset.layers.forEach { (type, layerVol) ->
            allLayerVolumes[type] = layerVol
            if (type in _state.value.activeLayers) {
                setLayerVolume(type, layerVol)
            } else {
                addOrStartLayer(appCtx, type, initialVol = layerVol, forceNextVariant = false)
            }
        }
        refreshPrimarySummaryState()
    }

    private fun addOrStartLayer(
        appCtx: Context?,
        type: AmbientSoundscapeType,
        initialVol: Float,
        forceNextVariant: Boolean
    ) {
        val myGen = genFor(type).incrementAndGet()
        stopSingleLayerBackend(type)
        layerResolveJobs.remove(type)?.cancel()
        layerWatchdogJobs.remove(type)?.cancel()

        val clampedVol = initialVol.coerceIn(0.10f, 1.0f)
        allLayerVolumes[type] = clampedVol
        pausedByMusicSync = false
        fadeMultiplier = 1f
        acquireWakeLockIfNeeded()

        _state.update { cur ->
            val nextLayers = cur.activeLayers + (type to clampedVol)
            cur.copy(
                activeType = nextLayers.keys.firstOrNull() ?: type,
                activeLayers = nextLayers,
                isPaused = false,
                downloadNoticeHe = "",
                downloadNoticeEn = ""
            )
        }

        // Pure 48kHz Stereo Noise (Pink / Deep Brown / White) -> 0ms offline!
        if (!type.preferRealRecording || appCtx == null) {
            layerIsStreamingRemote[type] = false
            activeSynthLayers[type] = clampedVol
            ensureStereo48kSynthRunning()
            _state.update { cur ->
                val nextModes = cur.layerQualityModes + (type to AmbientPlaybackQualityMode.STEREO_48K_OFFLINE)
                val nextLoading = cur.loadingLayers - type
                cur.copy(
                    layerQualityModes = nextModes,
                    loadingLayers = nextLoading,
                    isLoading = nextLoading.isNotEmpty(),
                    qualityMode = AmbientPlaybackQualityMode.STEREO_48K_OFFLINE,
                    activeSourceLabelHe = "סטודיו 48kHz סטריאו נקי • אופליין",
                    activeSourceLabelEn = "Pure 48kHz Stereo Studio • Offline"
                )
            }
            refreshPrimarySummaryState()
            return
        }

        // Tier 0: 0ms Permanent Offline HD Recording!
        val localFile = cachedAudioFile(appCtx, type)
        if (!forceNextVariant && localFile.exists() && localFile.length() >= MIN_VALID_CACHE_BYTES) {
            layerIsStreamingRemote[type] = false
            _state.update { cur ->
                val nextModes = cur.layerQualityModes + (type to AmbientPlaybackQualityMode.REAL_HD_OFFLINE)
                val nextLoading = cur.loadingLayers - type
                cur.copy(
                    layerQualityModes = nextModes,
                    loadingLayers = nextLoading,
                    isLoading = nextLoading.isNotEmpty(),
                    qualityMode = AmbientPlaybackQualityMode.REAL_HD_OFFLINE,
                    activeSourceLabelHe = "הקלטה אמיתית HD • שמור לאופליין (0ms)",
                    activeSourceLabelEn = "Real HD Recording • Offline Cached (0ms)"
                )
            }
            playLayerOnExoPlayer(
                appCtx = appCtx,
                uriString = localFile.toURI().toString(),
                userAgent = null,
                isLocalFile = true,
                type = type,
                gen = myGen
            )
            refreshPrimarySummaryState()
            return
        }

        // Offline Mode Active + Not Cached Yet -> Instant 0ms 48kHz Stereo Studio Engine
        if (offlineModeEnabled) {
            activateLayerOfflineStereoFallback(type, myGen)
            return
        }

        // Tier 1: Battle-Tested Search + InnerTubeTurbo Resolve + Auto-Save Offline
        _state.update { cur ->
            val nextLoading = cur.loadingLayers + type
            val nextModes = cur.layerQualityModes + (type to AmbientPlaybackQualityMode.REAL_HD_STREAM)
            cur.copy(
                layerQualityModes = nextModes,
                loadingLayers = nextLoading,
                isLoading = true,
                qualityMode = AmbientPlaybackQualityMode.REAL_HD_STREAM,
                activeSourceLabelHe = "טוען הקלטה אמיתית באיכות HD...",
                activeSourceLabelEn = "Loading real HD recording..."
            )
        }

        val job = engineScope.launch {
            val resolved = resolveRealAmbientStreamMultiTier(appCtx, type, forceNextVariant, forDownload = false)
            if (genFor(type).get() != myGen) return@launch

            if (resolved != null) {
                val shortLabel = resolved.title.take(32)
                val kbpsStr = if (resolved.bitrateKbps > 0) "${resolved.bitrateKbps}kbps" else "HD"
                layerIsStreamingRemote[type] = true
                _state.update { cur ->
                    cur.copy(
                        qualityMode = AmbientPlaybackQualityMode.REAL_HD_STREAM,
                        activeSourceLabelHe = "הקלטה אמיתית HD ($kbpsStr) • $shortLabel",
                        activeSourceLabelEn = "Real HD ($kbpsStr) • $shortLabel"
                    )
                }
                playLayerOnExoPlayer(
                    appCtx = appCtx,
                    uriString = resolved.url,
                    userAgent = resolved.userAgent,
                    isLocalFile = false,
                    type = type,
                    gen = myGen
                )
                startLayerWatchdog(type, myGen)

                // Silently cache to permanent offline storage in background!
                if (!resolved.url.contains(".m3u8", true) && (resolved.contentLength <= 0L || resolved.contentLength <= MAX_AUTO_CACHE_BYTES)) {
                    launchDedicatedOfflineSave(appCtx, type, resolved)
                }
            } else {
                activateLayerOfflineStereoFallback(type, myGen)
            }
        }
        layerResolveJobs[type] = job
    }

    private fun removeLayerInternal(type: AmbientSoundscapeType) {
        genFor(type).incrementAndGet()
        layerResolveJobs.remove(type)?.cancel()
        layerWatchdogJobs.remove(type)?.cancel()
        layerIsStreamingRemote.remove(type)
        stopSingleLayerBackend(type)

        _state.update { cur ->
            val nextLayers = cur.activeLayers - type
            val nextModes = cur.layerQualityModes - type
            val nextLoading = cur.loadingLayers - type
            val nextPrimary = nextLayers.keys.firstOrNull() ?: AmbientSoundscapeType.OFF
            cur.copy(
                activeType = nextPrimary,
                activeLayers = nextLayers,
                layerQualityModes = nextModes,
                loadingLayers = nextLoading,
                isLoading = nextLoading.isNotEmpty(),
                qualityMode = nextModes[nextPrimary] ?: AmbientPlaybackQualityMode.IDLE
            )
        }
        if (activeSynthLayers.isEmpty()) {
            stopStereo48kSynthThread()
        }
    }

    private fun refreshPrimarySummaryState() {
        _state.update { cur ->
            val keys = cur.activeLayers.keys.toList()
            if (keys.isEmpty()) {
                cur.copy(
                    activeType = AmbientSoundscapeType.OFF,
                    isLoading = false,
                    qualityMode = AmbientPlaybackQualityMode.IDLE,
                    activeSourceLabelHe = "",
                    activeSourceLabelEn = ""
                )
            } else if (keys.size > 1) {
                val namesHe = keys.joinToString(" + ") { it.labelHe.substringBefore(" (") }
                val namesEn = keys.joinToString(" + ") { it.labelEn.substringBefore(" (") }
                val primary = keys.first()
                cur.copy(
                    activeType = primary,
                    qualityMode = cur.layerQualityModes[primary] ?: cur.qualityMode,
                    activeSourceLabelHe = "מיקס פעיל (${keys.size}): $namesHe",
                    activeSourceLabelEn = "Active Mix (${keys.size}): $namesEn"
                )
            } else {
                val only = keys.first()
                cur.copy(
                    activeType = only,
                    qualityMode = cur.layerQualityModes[only] ?: cur.qualityMode
                )
            }
        }
    }

    /**
     * Multi-candidate resilient downloader:
     * Tries up to 4 distinct recordings for this soundscape using InnerTubeTurboStreamEngine.downloadFileTurbo
     * + direct stream fallback, so transient 403/size issues NEVER reset the download to 0% unnecessarily!
     */
    fun downloadSoundForOffline(context: Context, type: AmbientSoundscapeType) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        if (!type.preferRealRecording || type == AmbientSoundscapeType.OFF || offlineModeEnabled) return
        if (isSoundCachedOffline(appCtx, type)) return
        if (activeDownloadJobs[type]?.isActive == true) return

        _state.update { it.copy(downloadNoticeHe = "", downloadNoticeEn = "") }
        updateDownloadProgress(type, 3)
        val job = engineScope.launch {
            try {
                val ok = downloadWithMultiCandidateRetry(appCtx, type)
                if (!ok) {
                    clearDownloadProgress(type)
                    _state.update {
                        it.copy(
                            downloadNoticeHe = "לא הצלחנו להוריד את '${type.labelHe}' כרגע — נסה שוב בעוד רגע",
                            downloadNoticeEn = "Could not download '${type.labelEn}' right now — please retry"
                        )
                    }
                }
            } finally {
                activeDownloadJobs.remove(type)
            }
        }
        activeDownloadJobs[type] = job
    }

    fun downloadAllRealSoundsForOffline(context: Context) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        if (offlineModeEnabled || downloadAllJob?.isActive == true) return
        val targets = AmbientSoundscapeType.entries.filter { it.preferRealRecording && !isSoundCachedOffline(appCtx, it) }
        if (targets.isEmpty()) return

        _state.update { it.copy(isDownloadingAll = true, downloadNoticeHe = "", downloadNoticeEn = "") }
        downloadAllJob = engineScope.launch {
            var successCount = 0
            try {
                for (wave in targets.chunked(2)) {
                    supervisorScope {
                        wave.map { t ->
                            async {
                                if (!isSoundCachedOffline(appCtx, t)) {
                                    updateDownloadProgress(t, 3)
                                    val ok = downloadWithMultiCandidateRetry(appCtx, t)
                                    if (ok) successCount++
                                    else clearDownloadProgress(t)
                                }
                            }
                        }.awaitAll()
                    }
                }
            } finally {
                val remaining = AmbientSoundscapeType.entries.count { it.preferRealRecording && !isSoundCachedOffline(appCtx, it) }
                _state.update {
                    it.copy(
                        isDownloadingAll = false,
                        cacheTick = it.cacheTick + 1,
                        downloadNoticeHe = if (remaining > 0 && successCount == 0) "ההורדה נכשלה ברשת הנוכחית — בדוק חיבור ונסה שוב" else "",
                        downloadNoticeEn = if (remaining > 0 && successCount == 0) "Download failed on current network — check connection & retry" else ""
                    )
                }
            }
        }
    }

    private suspend fun downloadWithMultiCandidateRetry(
        appCtx: Context,
        type: AmbientSoundscapeType
    ): Boolean {
        val candidates = getOrBuildCandidatePool(appCtx, type)
        if (candidates.isEmpty()) return false

        val prefs = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val savedId = prefs.getString("vid_${type.name}", "").orEmpty()
        val ordered = buildList {
            if (savedId.length == 11) {
                candidates.firstOrNull { it.first == savedId }?.let { add(it) }
                    ?: add(savedId to prefs.getString("title_${type.name}", type.labelEn).orEmpty())
            }
            candidates.forEach { pair ->
                if (none { it.first == pair.first }) add(pair)
            }
        }.take(4)

        for ((vid, title) in ordered) {
            val resolved = resolveSingleVideoIdForAmbient(appCtx, vid, title, forDownload = true) ?: continue
            if (resolved.url.contains(".m3u8", true)) continue
            if (resolved.contentLength > MAX_AUTO_CACHE_BYTES) continue

            val ok = downloadAmbientFileResilient(appCtx, type, resolved)
            if (ok) {
                assignedVideoIdByType[type] = vid
                prefs.edit()
                    .putString("vid_${type.name}", vid)
                    .putString("title_${type.name}", title)
                    .apply()
                return true
            }
        }
        return false
    }

    fun switchToNextRealRecording(context: Context, targetType: AmbientSoundscapeType = _state.value.activeType) {
        if (targetType == AmbientSoundscapeType.OFF || !targetType.preferRealRecording || offlineModeEnabled) return
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        activeDownloadJobs.remove(targetType)?.cancel()
        clearDownloadProgress(targetType)
        runCatching { cachedAudioFile(appCtx, targetType).delete() }
        _state.update { it.copy(cacheTick = it.cacheTick + 1) }
        val vol = allLayerVolumes[targetType] ?: 0.75f
        addOrStartLayer(appCtx, targetType, initialVol = vol, forceNextVariant = true)
    }

    fun stop() {
        AmbientSoundscapeType.entries.forEach { genFor(it).incrementAndGet() }
        layerResolveJobs.values.forEach { it.cancel() }
        layerResolveJobs.clear()
        layerWatchdogJobs.values.forEach { it.cancel() }
        layerWatchdogJobs.clear()
        layerIsStreamingRemote.clear()
        fadeJob?.cancel()
        fadeJob = null
        timerJob?.cancel()
        timerJob = null
        pausedByMusicSync = false
        fadeMultiplier = 1f
        stopAllAudioBackends()
        releaseWakeLock()
        _state.update {
            it.copy(
                activeType = AmbientSoundscapeType.OFF,
                activeLayers = emptyMap(),
                layerQualityModes = emptyMap(),
                loadingLayers = emptySet(),
                isPaused = false,
                isLoading = false,
                qualityMode = AmbientPlaybackQualityMode.IDLE,
                activeSourceLabelHe = "",
                activeSourceLabelEn = "",
                sleepTimerRemainingMin = null
            )
        }
    }

    fun release() {
        stop()
        downloadAllJob?.cancel()
        activeDownloadJobs.values.forEach { it.cancel() }
        activeDownloadJobs.clear()
        mainHandler.post {
            val players = layerExoPlayers.values.toList()
            layerExoPlayers.clear()
            players.forEach { exo -> runCatching { exo.release() } }
        }
    }

    private fun stopSingleLayerBackend(type: AmbientSoundscapeType) {
        activeSynthLayers.remove(type)
        mainHandler.post {
            layerExoPlayers[type]?.let { exo ->
                runCatching {
                    exo.playWhenReady = false
                    exo.pause()
                    exo.stop()
                    exo.clearMediaItems()
                }
            }
        }
    }

    private fun stopAllAudioBackends() {
        activeSynthLayers.clear()
        stopStereo48kSynthThread()
        mainHandler.post {
            layerExoPlayers.values.forEach { exo ->
                runCatching {
                    exo.playWhenReady = false
                    exo.pause()
                    exo.stop()
                    exo.clearMediaItems()
                }
            }
        }
    }

    private fun activateLayerOfflineStereoFallback(type: AmbientSoundscapeType, gen: Long) {
        if (genFor(type).get() != gen) return
        layerIsStreamingRemote[type] = false
        mainHandler.post {
            layerExoPlayers[type]?.let { exo ->
                runCatching {
                    exo.playWhenReady = false
                    exo.stop()
                    exo.clearMediaItems()
                }
            }
        }
        val vol = allLayerVolumes[type] ?: 0.72f
        activeSynthLayers[type] = vol
        ensureStereo48kSynthRunning()
        _state.update { cur ->
            if (type !in cur.activeLayers) return@update cur
            val nextLoading = cur.loadingLayers - type
            val nextModes = cur.layerQualityModes + (type to AmbientPlaybackQualityMode.STEREO_48K_OFFLINE)
            cur.copy(
                layerQualityModes = nextModes,
                loadingLayers = nextLoading,
                isLoading = nextLoading.isNotEmpty(),
                qualityMode = AmbientPlaybackQualityMode.STEREO_48K_OFFLINE,
                activeSourceLabelHe = "סטודיו 48kHz סטריאו (מצב אופליין)",
                activeSourceLabelEn = "48kHz Stereo Studio (Offline Mode)"
            )
        }
        refreshPrimarySummaryState()
    }

    private fun startLayerWatchdog(type: AmbientSoundscapeType, gen: Long) {
        layerWatchdogJobs.remove(type)?.cancel()
        layerWatchdogJobs[type] = engineScope.launch {
            val deadline = System.currentTimeMillis() + 6_000L
            while (System.currentTimeMillis() < deadline && isActive) {
                if (genFor(type).get() != gen) return@launch
                if (type !in _state.value.loadingLayers) return@launch
                delay(240L)
            }
            if (genFor(type).get() != gen || type !in _state.value.loadingLayers) return@launch
            activateLayerOfflineStereoFallback(type, gen)
        }
    }

    private fun playLayerOnExoPlayer(
        appCtx: Context,
        uriString: String,
        userAgent: String?,
        isLocalFile: Boolean,
        type: AmbientSoundscapeType,
        gen: Long
    ) {
        layerActiveGens[type] = gen
        mainHandler.post {
            if (genFor(type).get() != gen) return@post
            val exo = layerExoPlayers[type] ?: run {
                val attrs = androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build()
                ExoPlayer.Builder(appCtx)
                    .setAudioAttributes(attrs, false)
                    .build()
                    .also { created ->
                        created.repeatMode = Player.REPEAT_MODE_ONE
                        created.addListener(object : Player.Listener {
                            override fun onPlaybackStateChanged(playbackState: Int) {
                                val expectedGen = layerActiveGens[type] ?: -1L
                                if (playbackState == Player.STATE_READY && genFor(type).get() == expectedGen) {
                                    layerWatchdogJobs.remove(type)?.cancel()
                                    _state.update { cur ->
                                        val nextLoading = cur.loadingLayers - type
                                        cur.copy(loadingLayers = nextLoading, isLoading = nextLoading.isNotEmpty())
                                    }
                                    refreshPrimarySummaryState()
                                }
                            }

                            override fun onIsPlayingChanged(isPlaying: Boolean) {
                                val expectedGen = layerActiveGens[type] ?: -1L
                                if (isPlaying && genFor(type).get() == expectedGen) {
                                    layerWatchdogJobs.remove(type)?.cancel()
                                    _state.update { cur ->
                                        val nextLoading = cur.loadingLayers - type
                                        cur.copy(loadingLayers = nextLoading, isLoading = nextLoading.isNotEmpty())
                                    }
                                    refreshPrimarySummaryState()
                                }
                            }

                            override fun onPlayerError(error: PlaybackException) {
                                val expectedGen = layerActiveGens[type] ?: -1L
                                if (genFor(type).get() == expectedGen && type in _state.value.activeLayers) {
                                    layerWatchdogJobs.remove(type)?.cancel()
                                    activateLayerOfflineStereoFallback(type, expectedGen)
                                }
                            }
                        })
                        layerExoPlayers[type] = created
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
            val shouldPlayNow = !_state.value.isPaused
            fadeMultiplier = 0.18f
            exo.volume = effectiveLayerGain(type)
            exo.playWhenReady = shouldPlayNow
            exo.prepare()
            if (shouldPlayNow) startSmoothFadeIn()
        }
    }

    private fun startSmoothFadeIn() {
        fadeJob?.cancel()
        fadeJob = engineScope.launch {
            val steps = 10
            for (i in 1..steps) {
                fadeMultiplier = (0.18f + (0.82f * i / steps.toFloat())).coerceIn(0.18f, 1f)
                applyAllLayerVolumes()
                delay(28L)
            }
            fadeMultiplier = 1.0f
            applyAllLayerVolumes()
        }
    }

    private fun updateDownloadProgress(type: AmbientSoundscapeType, pct: Int) {
        _state.update { cur ->
            cur.copy(downloadingTypes = cur.downloadingTypes + (type to pct.coerceIn(1, 99)))
        }
    }

    private fun clearDownloadProgress(type: AmbientSoundscapeType) {
        _state.update { cur ->
            cur.copy(downloadingTypes = cur.downloadingTypes - type)
        }
    }

    private fun launchDedicatedOfflineSave(
        appCtx: Context,
        type: AmbientSoundscapeType,
        resolved: AmbientResolvedAudio
    ) {
        if (isSoundCachedOffline(appCtx, type)) return
        if (activeDownloadJobs[type]?.isActive == true) return
        updateDownloadProgress(type, 2)
        val job = engineScope.launch {
            try {
                val ok = downloadAmbientFileResilient(appCtx, type, resolved)
                if (!ok) clearDownloadProgress(type)
            } finally {
                activeDownloadJobs.remove(type)
            }
        }
        activeDownloadJobs[type] = job
    }

    /**
     * Primary: Uses Sonify's battle-tested InnerTubeTurboStreamEngine.downloadFileTurbo (with isBackground = false
     * so song switches NEVER abort it!).
     * Fallback: Clean buffered single-stream HTTP download with atomic `.part` -> `.audio` rename.
     */
    private suspend fun downloadAmbientFileResilient(
        appCtx: Context,
        type: AmbientSoundscapeType,
        resolved: AmbientResolvedAudio
    ): Boolean = withContext(Dispatchers.IO) {
        val dst = cachedAudioFile(appCtx, type)
        val cleanUrl = resolved.url
            .replace(Regex("[?&]range=[^&]*"), "")
            .replace(Regex("[?&]rn=[^&]*"), "")
            .replace("&&", "&")
            .replace("?&", "?")
            .trimEnd('&', '?')

        val urlClen = Regex("[?&]clen=(\\d+)").find(cleanUrl)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
        val totalBytes = if (resolved.contentLength > 0L) resolved.contentLength else urlClen
        if (totalBytes > MAX_AUTO_CACHE_BYTES) return@withContext false

        // 1. Battle-tested InnerTubeTurboStreamEngine.downloadFileTurbo (identical engine used for Song Downloads!)
        val turboOk = runCatching {
            InnerTubeTurboStreamEngine.downloadFileTurbo(
                context = appCtx,
                streamUrl = cleanUrl,
                targetFile = dst,
                expectedSizeBytes = totalBytes,
                userAgent = resolved.userAgent,
                isBackground = false,
                maxThreadsOverride = 4,
                onProgress = { pct, _ ->
                    if (pct in 1..99) updateDownloadProgress(type, pct)
                }
            )
        }.getOrDefault(false)

        if (turboOk && dst.exists() && dst.length() >= MIN_VALID_CACHE_BYTES) {
            markOfflineSaveComplete(appCtx, type, dst)
            return@withContext true
        }

        // 2. Direct single-stream fallback (if range/parallel was blocked on carrier)
        val tmp = File(dst.parentFile, "${dst.name}.direct.part")
        if (tmp.exists()) runCatching { tmp.delete() }
        return@withContext try {
            val req = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", resolved.userAgent)
                .build()
            dedicatedDownloadClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (ct.contains("text/html") || ct.contains("yt-ump")) return@use false
                val body = resp.body ?: return@use false
                val cl = body.contentLength().takeIf { it > 0L } ?: totalBytes
                if (cl > MAX_AUTO_CACHE_BYTES) return@use false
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
                                return@use false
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
                        markOfflineSaveComplete(appCtx, type, dst)
                        return@use true
                    }
                }
                runCatching { tmp.delete() }
                false
            }
        } catch (_: Throwable) {
            runCatching { tmp.delete() }
            false
        }
    }

    private fun markOfflineSaveComplete(appCtx: Context, type: AmbientSoundscapeType, localFile: File) {
        val isLayerActive = type in _state.value.activeLayers
        val wasRemote = layerIsStreamingRemote[type] == true
        layerIsStreamingRemote[type] = false

        _state.update { cur ->
            val nextModes = if (type in cur.activeLayers) {
                cur.layerQualityModes + (type to AmbientPlaybackQualityMode.REAL_HD_OFFLINE)
            } else cur.layerQualityModes
            cur.copy(
                downloadingTypes = cur.downloadingTypes - type,
                layerQualityModes = nextModes,
                cacheTick = cur.cacheTick + 1,
                downloadNoticeHe = "",
                downloadNoticeEn = "",
                qualityMode = if (cur.activeType == type) AmbientPlaybackQualityMode.REAL_HD_OFFLINE else cur.qualityMode,
                activeSourceLabelHe = if (cur.activeLayers.size == 1 && cur.activeType == type) "הקלטה אמיתית HD • נשמר לאופליין" else cur.activeSourceLabelHe,
                activeSourceLabelEn = if (cur.activeLayers.size == 1 && cur.activeType == type) "Real HD Recording • Saved Offline" else cur.activeSourceLabelEn
            )
        }

        if (isLayerActive && wasRemote && localFile.exists() && localFile.length() >= MIN_VALID_CACHE_BYTES) {
            val curGen = genFor(type).get()
            mainHandler.post {
                if (genFor(type).get() != curGen) return@post
                val exo = layerExoPlayers[type] ?: return@post
                runCatching {
                    val curPos = exo.currentPosition.coerceAtLeast(0L)
                    val localFactory = DefaultMediaSourceFactory(DefaultDataSource.Factory(appCtx))
                    val item = MediaItem.Builder()
                        .setUri(localFile.toURI().toString())
                        .setMediaId("ambient_local_${type.name}_$curGen")
                        .build()
                    exo.setMediaSource(localFactory.createMediaSource(item), curPos)
                    exo.repeatMode = Player.REPEAT_MODE_ONE
                    exo.playWhenReady = !_state.value.isPaused
                    exo.prepare()
                }
            }
        }
    }

    private data class AmbientResolvedAudio(
        val videoId: String,
        val url: String,
        val userAgent: String,
        val bitrateKbps: Int,
        val contentLength: Long,
        val title: String
    )

    private suspend fun getOrBuildCandidatePool(
        appCtx: Context,
        type: AmbientSoundscapeType
    ): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        candidatePoolMap[type]?.takeIf { it.isNotEmpty() }?.let { return@withContext it }

        val usedByOthers = assignedVideoIdByType.entries
            .filter { it.key != type }
            .map { it.value }
            .toSet()

        val found = mutableListOf<Pair<String, String>>()
        val seen = HashSet<String>()

        fun appendClean(items: List<Pair<String, String>>) {
            for ((vid, title) in items) {
                if (vid.length == 11 && vid !in usedByOthers && seen.add(vid)) {
                    found.add(vid to title)
                }
            }
        }

        // Tier 1: Sonify's own battle-tested StreamRepository search (YouTube Music songs — compact 2-6 min studio tracks!)
        boundRepo?.let { repo ->
            val tracks = runCatching {
                repo.searchTracks(
                    query = type.searchQuery,
                    settings = AppSettings(language = AppLanguage.ENGLISH),
                    podcastsOnly = false,
                    audiobooksOnly = false,
                    maxResults = 12
                )
            }.getOrDefault(emptyList())
            val scoredRepo = tracks
                .filter { t ->
                    t.source == StreamSource.YOUTUBE &&
                        t.id.length == 11 &&
                        isCleanAmbientTitle(t.title) &&
                        (t.durationMs <= 0L || t.durationMs in 35_000L..1_800_000L)
                }
                .sortedBy { t ->
                    // Prefer crisp 2-6 min recordings (~2-6MB!)
                    val sec = (t.durationMs / 1000L).toInt()
                    when (sec) {
                        in 100..420 -> 0
                        in 421..900 -> 1
                        in 35..99 -> 2
                        else -> 3
                    }
                }
                .map { it.id to it.title }
            appendClean(scoredRepo)
        }

        // Tier 2: Direct YouTube Music WEB_REMIX search (compact studio tracks, no WEB consent walls!)
        if (found.size < 4) {
            appendClean(searchYouTubeMusicAmbient(type.searchQuery))
        }

        // Tier 3: YouTube WEB search without overly restrictive params (backup query if needed)
        if (found.size < 3) {
            appendClean(searchYouTubeWebAmbient(type.searchQuery))
            if (found.size < 3 && type.backupSearchQuery.isNotBlank()) {
                appendClean(searchYouTubeMusicAmbient(type.backupSearchQuery))
                appendClean(searchYouTubeWebAmbient(type.backupSearchQuery))
            }
        }

        val finalPool = found.take(10)
        if (finalPool.isNotEmpty()) {
            candidatePoolMap[type] = finalPool
        }
        finalPool
    }

    private suspend fun resolveRealAmbientStreamMultiTier(
        appCtx: Context,
        type: AmbientSoundscapeType,
        forceNextVariant: Boolean,
        forDownload: Boolean
    ): AmbientResolvedAudio? = withContext(Dispatchers.IO) {
        val prefs = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val savedId = prefs.getString("vid_${type.name}", "").orEmpty()
        val savedTitle = prefs.getString("title_${type.name}", "").orEmpty()
        val usedByOthers = assignedVideoIdByType.entries.filter { it.key != type }.map { it.value }.toSet()

        if (!forceNextVariant && savedId.length == 11 && savedId !in usedByOthers) {
            val fast = resolveSingleVideoIdForAmbient(appCtx, savedId, savedTitle.ifBlank { type.labelEn }, forDownload)
            if (fast != null) {
                assignedVideoIdByType[type] = savedId
                return@withContext fast
            }
        }

        val pool = getOrBuildCandidatePool(appCtx, type)
        if (pool.isEmpty()) return@withContext null

        val startIdx = if (forceNextVariant) {
            ((activeVariantIndexMap[type] ?: 0) + 1) % pool.size
        } else {
            (activeVariantIndexMap[type] ?: 0) % pool.size
        }

        for (offset in 0 until minOf(pool.size, 4)) {
            val idx = (startIdx + offset) % pool.size
            val (vid, title) = pool[idx]
            val resolved = resolveSingleVideoIdForAmbient(appCtx, vid, title, forDownload)
            if (resolved != null) {
                activeVariantIndexMap[type] = idx
                assignedVideoIdByType[type] = vid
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
     * Resolves a single videoId using Sonify's battle-tested InnerTubeTurboStreamEngine FIRST,
     * with direct ANDROID_VR + TVHTML5 (with proper Origin/Referer & IL locale) fallback!
     */
    private suspend fun resolveSingleVideoIdForAmbient(
        appCtx: Context,
        videoId: String,
        title: String,
        forDownload: Boolean
    ): AmbientResolvedAudio? {
        // Primary: Battle-tested InnerTubeTurboStreamEngine (already working for all songs in Sonify!)
        val engineHit = runCatching {
            InnerTubeTurboStreamEngine.resolveTrackFast(
                context = appCtx,
                videoId = videoId,
                preferredKbps = 128,
                needVideo = false,
                forceRefresh = false,
                isBackground = false,
                forDownload = forDownload
            )
        }.getOrNull()

        if (engineHit != null && engineHit.audioUrl.startsWith("http")) {
            val clen = if (engineHit.contentLengthBytes > 0L) engineHit.contentLengthBytes
            else Regex("[?&]clen=(\\d+)").find(engineHit.audioUrl)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
            if (!forDownload || (!engineHit.audioUrl.contains(".m3u8", true) && (clen <= 0L || clen <= MAX_AUTO_CACHE_BYTES))) {
                return AmbientResolvedAudio(
                    videoId = videoId,
                    url = engineHit.audioUrl,
                    userAgent = engineHit.sourceClient.userAgent,
                    bitrateKbps = engineHit.audioBitrateKbps,
                    contentLength = clen,
                    title = title
                )
            }
        }

        // Secondary: Direct parallel ANDROID_VR + TVHTML5 race (proper headers + hl=he, gl=IL)
        return resolveCompactAudioByIdRace(videoId, title)
    }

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
        val best = withTimeoutOrNull(3_200L) { winner.await() }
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
                put("deviceMake", "Oculus"); put("deviceModel", "Quest 3"); put("hl", "he"); put("gl", "IL")
            }
        } else {
            JSONObject().apply {
                put("clientName", "TVHTML5_SIMPLY_EMBEDDED_PLAYER"); put("clientVersion", "2.0")
                put("hl", "he"); put("gl", "IL")
            }
        }
        val ctx = JSONObject().apply {
            put("client", clientJson)
            if (useTv) put("thirdParty", JSONObject().put("embedUrl", "https://www.youtube.com/"))
        }
        val body = JSONObject().apply {
            put("videoId", videoId); put("contentCheckOk", true); put("racyCheckOk", true); put("context", ctx)
        }
        val rb = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("User-Agent", ua)
            .header("Content-Type", "application/json")
            .header("X-YouTube-Client-Name", idHdr)
            .header("X-YouTube-Client-Version", verHdr)
        if (useTv) {
            rb.header("Origin", "https://www.youtube.com")
            rb.header("Referer", "https://www.youtube.com/")
        }
        val call = apiHttpClient.newCall(rb.build())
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
                        if (!mime.startsWith("audio/") || !u.startsWith("http") || u.contains(".m3u8", true)) continue
                        val kbps = (f.optInt("averageBitrate", f.optInt("bitrate", 128_000)) / 1000).coerceAtLeast(48)
                        val clen = f.optString("contentLength").toLongOrNull()
                            ?: Regex("[?&]clen=(\\d+)").find(u)?.groupValues?.get(1)?.toLongOrNull()
                            ?: -1L
                        candidates.add(AmbientResolvedAudio(videoId, u, ua, kbps, clen, title))
                    }
                }
                candidates.minByOrNull { kotlin.math.abs(it.bitrateKbps - 128) }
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
            .replace(Regex("\\b(no|without|non[-\\s]?|zero)\\s+music\\b"), " ")
            .replace("ללא מוזיקה", " ")
            .replace("בלי מוזיקה", " ")
        return FORBIDDEN_AMBIENT_WORDS.none { w -> low.contains(w) }
    }

    /**
     * Direct YouTube Music WEB_REMIX search — returns clean 2–6 min studio nature recordings!
     */
    private fun searchYouTubeMusicAmbient(query: String): List<Pair<String, String>> {
        if (query.isBlank()) return emptyList()
        return runCatching {
            val payload = JSONObject().apply {
                put("query", query)
                put("params", "EgWKAQIIAWoKEAMQBBAJEAoQBQ%3D%3D") // Songs filter -> 2-6 min studio tracks!
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20260401.01.00")
                        put("hl", "en")
                        put("gl", "IL")
                    })
                })
            }
            val req = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", InnerTubeClientProfile.WEB_REMIX.userAgent)
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .header("X-YouTube-Client-Name", "67")
                .header("X-YouTube-Client-Version", "1.20260401.01.00")
                .build()

            apiHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val raw = resp.body?.string() ?: return@use emptyList()
                val root = JSONObject(raw)
                val out = mutableListOf<Pair<String, String>>()
                val seen = HashSet<String>()

                fun walk(node: Any?, depth: Int) {
                    if (node == null || depth > 24 || out.size >= 14) return
                    when (node) {
                        is JSONObject -> {
                            if (node.has("musicResponsiveListItemRenderer")) {
                                val item = node.optJSONObject("musicResponsiveListItemRenderer") ?: return
                                val vid = item.optJSONObject("playlistItemData")?.optString("videoId").orEmpty().trim()
                                if (vid.length == 11 && seen.add(vid)) {
                                    val flex = item.optJSONArray("flexColumns")
                                    val title = flex?.optJSONObject(0)
                                        ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                        ?.optJSONObject("text")
                                        ?.optJSONArray("runs")
                                        ?.optJSONObject(0)
                                        ?.optString("text")
                                        .orEmpty()
                                        .trim()
                                    if (title.isNotBlank() && isCleanAmbientTitle(title)) {
                                        out.add(vid to title)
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
                out
            }
        }.getOrDefault(emptyList())
    }

    private fun searchYouTubeWebAmbient(query: String): List<Pair<String, String>> {
        if (query.isBlank()) return emptyList()
        return runCatching {
            val payload = JSONObject().apply {
                put("query", query)
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20260401.01.00")
                        put("hl", "en")
                        put("gl", "IL")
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
                            val vr = node.optJSONObject("videoRenderer") ?: node.optJSONObject("compactVideoRenderer")
                            if (vr != null) {
                                val vid = vr.optString("videoId").trim()
                                if (vid.length == 11 && seenIds.add(vid)) {
                                    val title = extractText(vr.optJSONObject("title"))
                                    val lenTxt = extractText(vr.optJSONObject("lengthText"))
                                    val durSec = parseDurationTextSeconds(lenTxt)
                                    if (durSec in 25..2400 && isCleanAmbientTitle(title)) {
                                        val sc = when (durSec) {
                                            in 90..420 -> 100
                                            in 421..1000 -> 80
                                            in 25..89 -> 60
                                            else -> 40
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
     * Unified 48kHz True Stereo Multi-Layer Synthesizer:
     * Every single soundscape has its own dedicated, acoustically distinct filter & texture engine —
     * ZERO two soundscapes sound alike!
     */
    private fun ensureStereo48kSynthRunning() {
        if (synthRunning && synthThread?.isAlive == true) return
        synchronized(this) {
            if (synthRunning && synthThread?.isAlive == true) return
            synthRunning = true
            synthThread = Thread({
                runMultiLayerStereo48kSynth()
            }, "SonifyAmbientMultiStereo48k").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun stopStereo48kSynthThread() {
        synthRunning = false
        runCatching { synthThread?.interrupt() }
        synthThread = null
    }

    private fun runMultiLayerStereo48kSynth() {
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

        // Dedicated filter states so each soundscape has a completely distinct acoustic signature
        val pL = DoubleArray(7)
        val pR = DoubleArray(7)
        var brownL = 0.0; var brownR = 0.0
        var deepBrownL = 0.0; var deepBrownR = 0.0
        var rainHpL = 0.0; var rainHpR = 0.0
        var stormLpL = 0.0; var stormLpR = 0.0
        var cafeBpL = 0.0; var cafeBpR = 0.0; var cafeLpL = 0.0; var cafeLpR = 0.0
        var streamBpL = 0.0; var streamBpR = 0.0; var streamLpL = 0.0; var streamLpR = 0.0
        var fireLpL = 0.0; var fireLpR = 0.0
        var whitePrevL = 0.0; var whitePrevR = 0.0

        // Distinct LFO & event states
        var wavePhase = 0.0
        var cafePhase1 = 0.0; var cafePhase2 = 1.4
        var cupAmp = 0.0; var cupFreq = 2900.0; var cupPhase = 0.0
        var thunderEnv = 0.0; var thunderLfo = 0.0; var thunderCooldown = 96_000
        var rainDropAmpL = 0.0; var rainDropAmpR = 0.0; var rainDropFreq = 3200.0; var rainDropPhase = 0.0
        var bubbleAmpL = 0.0; var bubbleAmpR = 0.0; var bubbleFreq = 650.0; var bubblePhase = 0.0
        var crackleAmpL = 0.0; var crackleAmpR = 0.0; var crackleDecay = 0.96
        var forestWindPhase = 0.0
        var cricketCarrier = 0.0; var cricketChirpLfo = 0.0; var cricketGroupLfo = 0.0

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
                if (activeSynthLayers.isEmpty()) break
                if (_state.value.isPaused) {
                    Thread.sleep(60L)
                    continue
                }
                val duckMult = if (djDuckingActive && _state.value.duckDuringDj) 0.25 else 1.0
                val baseMaster = (masterVolume * fadeMultiplier * duckMult * 0.56).coerceIn(0.0, 0.92)
                val layersSnapshot = activeSynthLayers.entries.map { it.key to it.value.toDouble() }

                for (i in 0 until frames) {
                    val wL = rng.nextDouble() * 2.0 - 1.0
                    val wR = rng.nextDouble() * 2.0 - 1.0
                    val pkL = nextPink(pL, wL)
                    val pkR = nextPink(pR, wR)
                    brownL = (brownL + 0.020 * wL) / 1.020
                    brownR = (brownR + 0.020 * wR) / 1.020
                    deepBrownL = (deepBrownL + 0.008 * brownL) / 1.008
                    deepBrownR = (deepBrownR + 0.008 * brownR) / 1.008

                    var mixL = 0.0
                    var mixR = 0.0

                    for ((type, layerVol) in layersSnapshot) {
                        var outL = 0.0
                        var outR = 0.0
                        when (type) {
                            AmbientSoundscapeType.PINK_NOISE -> {
                                outL = pkL * 0.92
                                outR = pkR * 0.92
                            }
                            AmbientSoundscapeType.DEEP_BROWN -> {
                                // Ultra-warm deep low-pass cabin rumble (zero treble hiss)
                                outL = deepBrownL * 5.8
                                outR = deepBrownR * 5.8
                            }
                            AmbientSoundscapeType.WHITE_NOISE -> {
                                // Bright airy lifted masking noise (distinct from warm Pink & deep Brown!)
                                val hiL = (wL - whitePrevL * 0.55) * 0.34
                                val hiR = (wR - whitePrevR * 0.55) * 0.34
                                whitePrevL = wL; whitePrevR = wR
                                outL = hiL
                                outR = hiR
                            }
                            AmbientSoundscapeType.SOFT_RAIN -> {
                                // Bright light window-glass rainfall + delicate high-pitched raindrop taps (NO thunder!)
                                rainHpL = rainHpL * 0.55 + (pkL - brownL * 1.4) * 0.45
                                rainHpR = rainHpR * 0.55 + (pkR - brownR * 1.4) * 0.45
                                if (rng.nextInt(550) == 0) {
                                    rainDropFreq = 2200.0 + rng.nextDouble() * 3000.0
                                    val pan = rng.nextDouble()
                                    rainDropAmpL = (0.24 + rng.nextDouble() * 0.24) * (1.0 - pan * 0.8)
                                    rainDropAmpR = (0.24 + rng.nextDouble() * 0.24) * (0.2 + pan * 0.8)
                                }
                                rainDropPhase += (2.0 * PI * rainDropFreq) / sampleRate
                                val d = sin(rainDropPhase)
                                rainDropAmpL *= 0.992
                                rainDropAmpR *= 0.992
                                outL = rainHpL * 0.72 + d * rainDropAmpL
                                outR = rainHpR * 0.72 + d * rainDropAmpR
                            }
                            AmbientSoundscapeType.THUNDERSTORM -> {
                                // Heavy dark storm downpour + frequent booming sub-bass thunder rumbles every 3–5s!
                                stormLpL = stormLpL * 0.86 + pkL * 0.14
                                stormLpR = stormLpR * 0.86 + pkR * 0.14
                                thunderCooldown--
                                if (thunderCooldown <= 0 && thunderEnv < 0.05) {
                                    thunderEnv = 1.0
                                    thunderCooldown = sampleRate * 3 + rng.nextInt(sampleRate * 3)
                                }
                                thunderLfo += (2.0 * PI * 6.5) / sampleRate
                                val rumbleMod = 0.65 + 0.35 * sin(thunderLfo)
                                val thL = deepBrownL * 8.5 * thunderEnv * rumbleMod
                                val thR = deepBrownR * 8.5 * thunderEnv * (0.65 + 0.35 * cos(thunderLfo * 0.7))
                                thunderEnv *= 0.999935
                                outL = stormLpL * 1.05 + thL
                                outR = stormLpR * 1.05 + thR
                            }
                            AmbientSoundscapeType.OCEAN_WAVES -> {
                                // Slow dramatic 8.5s ocean surf swell with bright foamy crest wash left<->right
                                wavePhase += (2.0 * PI) / (sampleRate * 8.5)
                                val crestL = (0.5 + 0.5 * sin(wavePhase))
                                val crestR = (0.5 + 0.5 * sin(wavePhase - 0.42))
                                val swellL = 0.08 + 0.92 * (crestL * crestL)
                                val swellR = 0.08 + 0.92 * (crestR * crestR)
                                outL = (brownL * 2.2 + pkL * 0.75 * crestL) * swellL
                                outR = (brownR * 2.2 + pkR * 0.75 * crestR) * swellR
                            }
                            AmbientSoundscapeType.FIREPLACE -> {
                                // Warm low hearth glow + frequent crisp wood pops & snapping sparks!
                                fireLpL = fireLpL * 0.94 + brownL * 0.06
                                fireLpR = fireLpR * 0.94 + brownR * 0.06
                                if (rng.nextInt(950) == 0) {
                                    val pop = 0.55 + rng.nextDouble() * 0.55
                                    crackleDecay = 0.955 + rng.nextDouble() * 0.032
                                    if (rng.nextBoolean()) crackleAmpL = pop else crackleAmpR = pop
                                }
                                crackleAmpL *= crackleDecay
                                crackleAmpR *= crackleDecay
                                outL = fireLpL * 3.8 + (wL - brownL) * crackleAmpL * 0.95
                                outR = fireLpR * 3.8 + (wR - brownR) * crackleAmpR * 0.95
                            }
                            AmbientSoundscapeType.COFFEE_SHOP -> {
                                // Warm vocal-band café room murmur (syllable cadence modulation) + soft ceramic clinks
                                cafePhase1 += (2.0 * PI * 3.1) / sampleRate
                                cafePhase2 += (2.0 * PI * 4.7) / sampleRate
                                val voiceEnvL = 0.45 + 0.35 * sin(cafePhase1) + 0.20 * sin(cafePhase2 * 0.6)
                                val voiceEnvR = 0.45 + 0.35 * cos(cafePhase2) + 0.20 * sin(cafePhase1 * 0.8)
                                cafeLpL = cafeLpL * 0.82 + pkL * 0.18
                                cafeLpR = cafeLpR * 0.82 + pkR * 0.18
                                cafeBpL = cafeLpL - deepBrownL * 2.2
                                cafeBpR = cafeLpR - deepBrownR * 2.2
                                if (rng.nextInt(sampleRate * 3) == 0) {
                                    cupFreq = 2500.0 + rng.nextDouble() * 1400.0
                                    cupAmp = 0.14
                                }
                                cupPhase += (2.0 * PI * cupFreq) / sampleRate
                                cupAmp *= 0.9978
                                val clink = sin(cupPhase) * cupAmp
                                outL = cafeBpL * 1.35 * voiceEnvL + clink * 0.8
                                outR = cafeBpR * 1.35 * voiceEnvR + clink * 0.5
                            }
                            AmbientSoundscapeType.NIGHT_FOREST -> {
                                // Quiet night breeze + clear rhythmic stereo 3-pulse cricket chorus!
                                forestWindPhase += (2.0 * PI) / (sampleRate * 12.0)
                                val breeze = 0.18 + 0.24 * (0.5 + 0.5 * sin(forestWindPhase))
                                cricketCarrier += (2.0 * PI * 4350.0) / sampleRate
                                cricketChirpLfo += (2.0 * PI * 14.0) / sampleRate
                                cricketGroupLfo += (2.0 * PI * 1.15) / sampleRate
                                val groupOn = if (sin(cricketGroupLfo) > 0.15) 1.0 else 0.0
                                val pulse = exp(-8.0 * (1.0 - sin(cricketChirpLfo)).coerceAtLeast(0.0)) * groupOn
                                val chirp = sin(cricketCarrier) * pulse * 0.24
                                outL = brownL * breeze + chirp * 0.95
                                outR = brownR * breeze + chirp * 0.55
                            }
                            AmbientSoundscapeType.FOREST_STREAM -> {
                                // Fast sparkling mountain brook + frequent rising water bubble plops (500->1250Hz)!
                                streamLpL = streamLpL * 0.65 + pkL * 0.35
                                streamLpR = streamLpR * 0.65 + pkR * 0.35
                                streamBpL = streamLpL - brownL * 1.6
                                streamBpR = streamLpR - brownR * 1.6
                                if (rng.nextInt(420) == 0) {
                                    bubbleFreq = 480.0 + rng.nextDouble() * 480.0
                                    val pan = rng.nextDouble()
                                    bubbleAmpL = (0.30 + rng.nextDouble() * 0.25) * (1.0 - pan * 0.7)
                                    bubbleAmpR = (0.30 + rng.nextDouble() * 0.25) * (0.3 + pan * 0.7)
                                }
                                bubbleFreq = (bubbleFreq * 1.00055).coerceAtMost(1450.0)
                                bubblePhase += (2.0 * PI * bubbleFreq) / sampleRate
                                val bub = sin(bubblePhase)
                                bubbleAmpL *= 0.9945
                                bubbleAmpR *= 0.9945
                                outL = streamBpL * 0.95 + bub * bubbleAmpL
                                outR = streamBpR * 0.95 + bub * bubbleAmpR
                            }
                            AmbientSoundscapeType.OFF -> {}
                        }
                        mixL += outL * layerVol
                        mixR += outR * layerVol
                    }

                    val sL = (mixL * baseMaster).coerceIn(-0.96, 0.96)
                    val sR = (mixR * baseMaster).coerceIn(-0.96, 0.96)
                    buf[i * 2] = (sL * 32767.0).toInt().toShort()
                    buf[i * 2 + 1] = (sR * 32767.0).toInt().toShort()
                }
                track.write(buf, 0, buf.size)
            }
        } catch (_: Throwable) {
        } finally {
            synthRunning = false
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }
}

@Composable
fun AmbientSoundscapesSheet(
    str: AppStrings,
    isOfflineMode: Boolean = false,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isEn = str.isEn
    val ambient by AmbientSoundscapeEngine.state.collectAsState()
    var limitNotice by remember { mutableStateOf(false) }

    LaunchedEffect(isOfflineMode) {
        AmbientSoundscapeEngine.ensureLoaded(context)
        AmbientSoundscapeEngine.setOfflineMode(isOfflineMode)
    }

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
            // Header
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
                            str.t("סטודיו צלילי רקע HD (מיקסר שכבות)", "Studio HD Soundscapes & Mixer"),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.5.sp
                        )
                        Text(
                            str.t(
                                "שלב עד ${AmbientSoundscapeEngine.MAX_ACTIVE_LAYERS} שכבות • $cachedCount/$realSoundCount הקלטות שמורות לאופליין",
                                "Mix up to ${AmbientSoundscapeEngine.MAX_ACTIVE_LAYERS} layers • $cachedCount/$realSoundCount cached offline"
                            ),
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

            Spacer(Modifier.height(10.dp))

            // 1. One-Tap Curated Studio Mix Presets
            Text(
                str.t("מיקסים מוכנים בלחיצה:", "One-Tap Studio Mixes:"),
                color = SpotifySubtle,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AmbientMixPreset.entries, key = { it.name }) { preset ->
                    val isPresetActive = ambient.activeLayers.keys == preset.layers.keys
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (isPresetActive) SpotifyGreen else SpotifyCard)
                            .clickable {
                                limitNotice = false
                                AmbientSoundscapeEngine.applyMixPreset(context, preset)
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            preset.icon,
                            null,
                            tint = if (isPresetActive) Color.Black else SpotifyGreen,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            preset.label(isEn),
                            color = if (isPresetActive) Color.Black else SpotifyWhite,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // 2. 1-Tap Download All Real HD Recordings
            if (!isOfflineMode && cachedCount < realSoundCount) {
                Spacer(Modifier.height(10.dp))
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
                            str.t("הורד את כל 7 ההקלטות האמיתיות לאופליין (0ms)", "Download All 7 Real Recordings for 0ms Offline"),
                            color = SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (ambient.downloadNotice(isEn).isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = ambient.downloadNotice(isEn),
                    color = Color(0xFFFFB74D),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // 3. Active Mix Control Panel (Clean separated Pause & Stop buttons — ZERO overlap!)
            if (ambient.isActive) {
                Spacer(Modifier.height(10.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF14281E)),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f).padding(end = 10.dp)
                            ) {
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
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(SpotifyGreen.copy(alpha = 0.22f))
                                        .clickable { AmbientSoundscapeEngine.togglePaused() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (ambient.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                        contentDescription = "Play/Pause",
                                        tint = SpotifyGreen,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF4A1D1D))
                                        .clickable { AmbientSoundscapeEngine.stop() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.Stop,
                                        contentDescription = "Stop",
                                        tint = Color(0xFFFF8A80),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        // Per-layer independent sliders
                        Spacer(Modifier.height(10.dp))
                        ambient.activeLayers.forEach { (layerType, layerVol) ->
                            val isLayerLoading = layerType in ambient.loadingLayers
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Icon(layerType.icon, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            layerType.label(isEn),
                                            color = SpotifyWhite,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (!isLayerLoading && layerType.preferRealRecording && !isOfflineMode) {
                                            Box(
                                                modifier = Modifier
                                                    .size(26.dp)
                                                    .clip(CircleShape)
                                                    .background(SpotifyGreen.copy(alpha = 0.14f))
                                                    .clickable { AmbientSoundscapeEngine.switchToNextRealRecording(context, layerType) },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Rounded.Refresh, "Switch", tint = SpotifyGreen, modifier = Modifier.size(14.dp))
                                            }
                                        }
                                        Text("${(layerVol * 100).toInt()}%", color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Slider(
                                        value = layerVol,
                                        onValueChange = { AmbientSoundscapeEngine.setLayerVolume(layerType, it) },
                                        valueRange = 0.10f..1.0f,
                                        colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen),
                                        modifier = Modifier.height(28.dp)
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = SpotifyGreen.copy(alpha = 0.18f), modifier = Modifier.padding(vertical = 6.dp))

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(str.t("עוצמה ראשית לכל שכבות הרקע", "Master Ambient Volume"), color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            Text("${(ambient.volume * 100).toInt()}%", color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                        }
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Slider(
                                value = ambient.volume,
                                onValueChange = { AmbientSoundscapeEngine.setVolume(it) },
                                valueRange = 0.05f..1.0f,
                                colors = SliderDefaults.colors(thumbColor = SpotifyWhite, activeTrackColor = SpotifyGreen),
                                modifier = Modifier.height(30.dp)
                            )
                        }
                    }
                }
            }

            if (limitNotice) {
                Spacer(Modifier.height(6.dp))
                Text(
                    str.t(
                        "ניתן לשלב עד ${AmbientSoundscapeEngine.MAX_ACTIVE_LAYERS} צלילי רקע במקביל — כבה שכבה אחת כדי להוסיף אחרת.",
                        "Up to ${AmbientSoundscapeEngine.MAX_ACTIVE_LAYERS} simultaneous layers — tap an active layer to remove it first."
                    ),
                    color = Color(0xFFFFB74D),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                str.t("בחר או שלב צלילים (לחיצה מוסיפה/מסירה שכבה):", "Pick or Layer Sounds (Tap to add/remove layer):"),
                color = SpotifySubtle,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))

            AmbientSoundscapeType.entries.forEach { item ->
                val isLayerOn = if (item == AmbientSoundscapeType.OFF) !ambient.isActive else item in ambient.activeLayers
                val isLayerLoading = item in ambient.loadingLayers
                val isCached = remember(ambient.cacheTick, item) {
                    AmbientSoundscapeEngine.isSoundCachedOffline(context, item)
                }
                val dlPct = ambient.downloadingTypes[item]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isLayerOn) Color(0xFF1A3A2E) else SpotifyCard)
                        .clickable {
                            val ok = AmbientSoundscapeEngine.toggleLayer(context, item)
                            limitNotice = !ok
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(item.icon, null, tint = if (isLayerOn) SpotifyGreen else SpotifySubtle, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.label(isEn), color = if (isLayerOn) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            if (isCached || (!item.preferRealRecording && item != AmbientSoundscapeType.OFF)) {
                                Icon(Icons.Rounded.OfflinePin, null, tint = SpotifyGreen.copy(alpha = 0.85f), modifier = Modifier.size(14.dp))
                            }
                        }
                        Text(item.desc(isEn), color = SpotifySubtle, fontSize = 11.5.sp)
                    }
                    if (item.preferRealRecording && !isOfflineMode) {
                        if (dlPct != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 4.dp)
                            ) {
                                CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 1.8.dp, modifier = Modifier.size(13.dp))
                                Text(
                                    text = "$dlPct%",
                                    color = SpotifyGreen,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        } else if (!isCached) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .clickable { AmbientSoundscapeEngine.downloadSoundForOffline(context, item) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.DownloadForOffline, "Download", tint = SpotifySubtle, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                    if (isLayerOn && item != AmbientSoundscapeType.OFF) {
                        Spacer(Modifier.width(6.dp))
                        if (isLayerLoading) {
                            CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        } else if (ambient.isPaused) {
                            Icon(Icons.Rounded.PauseCircleOutline, null, tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                        } else {
                            SpotifyPlayingBars(isPlaying = true, color = SpotifyGreen, size = 15.dp)
                        }
                    }
                }
            }

            // 4. Smart Behavior & Sleep Timer Card
            Spacer(Modifier.height(12.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = SpotifyCard),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(
                        str.t("סנכרון חכם וטיימר שינה", "Smart Sync & Sleep Timer"),
                        color = SpotifyGreen,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(str.t("השהה צליל רקע כשעוצרים את השיר", "Pause Ambience With Music"), color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(str.t("כבוי = מאפשר האזנה לשינה גם ללא מוזיקה", "Off = standalone sleep mode without music"), color = SpotifySubtle, fontSize = 11.sp)
                        }
                        Switch(
                            checked = ambient.pauseWithMusic,
                            onCheckedChange = { AmbientSoundscapeEngine.setPauseWithMusic(context, it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(str.t("הנמך בעדינות בקריינות AI DJ", "Duck Gently During AI DJ Voice"), color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Switch(
                            checked = ambient.duckDuringDj,
                            onCheckedChange = { AmbientSoundscapeEngine.setDuckDuringDj(context, it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(str.t("כבה יחד עם טיימר השינה של המוזיקה", "Stop With Main Sleep Timer"), color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Switch(
                            checked = ambient.stopWithMainSleepTimer,
                            onCheckedChange = { AmbientSoundscapeEngine.setStopWithMainSleepTimer(context, it) },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
                        )
                    }

                    if (ambient.isActive) {
                        HorizontalDivider(color = SpotifyDarkSurface, modifier = Modifier.padding(vertical = 8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(str.t("טיימר כיבוי עדין לצליל הרקע:", "Ambient Fade-Out Timer:"), color = SpotifySubtle, fontSize = 12.sp)
                            ambient.sleepTimerRemainingMin?.let { rem ->
                                Text(str.t("נותרו $rem דק׳", "${rem}m left"), color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(listOf(0, 15, 30, 45, 60, 90)) { mins ->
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
