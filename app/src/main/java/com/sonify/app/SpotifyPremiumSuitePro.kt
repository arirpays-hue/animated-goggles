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
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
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
// =====================================================================
enum class AmbientSoundscapeType(
    val labelHe: String,
    val labelEn: String,
    val descHe: String,
    val descEn: String,
    val icon: ImageVector,
    val searchQuery: String,
    val preferRealRecording: Boolean = true
) {
    OFF(
        "כבוי",
        "Off",
        "ללא צליל רקע",
        "No ambient layer",
        Icons.Rounded.VolumeOff,
        "",
        preferRealRecording = false
    ),
    SOFT_RAIN(
        "גשם אמיתי על חלון",
        "Real Rain on Window",
        "הקלטת גשם אמיתית באיכות HD לשינה וריכוז",
        "Real HD rain recording for deep focus & sleep",
        Icons.Rounded.WaterDrop,
        "real rain on window sound effects no music hd audio"
    ),
    THUNDERSTORM(
        "סופת רעמים וגשם לילה",
        "Night Thunderstorm & Rain",
        "הקלטת גשם חזק ורעמים רחוקים באיכות סטודיו",
        "Real HD heavy rain & distant rolling thunder",
        Icons.Rounded.Thunderstorm,
        "real thunderstorm heavy rain sounds no music hd audio"
    ),
    OCEAN_WAVES(
        "גלי ים אמיתיים בחוף",
        "Real Ocean Waves",
        "הקלטת גלי ים אמיתיים מתנפצים על החוף",
        "Real HD ocean surf & shore waves recording",
        Icons.Rounded.Waves,
        "real ocean waves beach sounds no music hd audio"
    ),
    FIREPLACE(
        "אח בוערת ועץ מתפצפץ",
        "Crackling Fireplace",
        "הקלטת אח אמיתית עם פצפוץ עצים חם ומרגיע",
        "Real HD crackling wood fire ambience",
        Icons.Rounded.LocalFireDepartment,
        "real crackling fireplace fire sounds no music hd audio"
    ),
    COFFEE_SHOP(
        "בית קפה שקט לריכוז",
        "Cozy Coffee Shop",
        "אווירת בית קפה אמיתית עם רחש עדין ללימודים ועבודה",
        "Real HD coffee shop background ambience for study",
        Icons.Rounded.LocalCafe,
        "real coffee shop ambience background chatter no music"
    ),
    NIGHT_FOREST(
        "יער לילה וצרצרים",
        "Night Forest & Crickets",
        "הקלטת טבע לילית אמיתית של יער, רוח וצרצרים",
        "Real HD night forest wind & crickets nature recording",
        Icons.Rounded.Forest,
        "real night forest crickets wind nature sounds no music"
    ),
    PINK_NOISE(
        "רעש ורוד HD (פוקוס)",
        "HD Pink Noise (Focus)",
        "רעש ורוד סטריאו איכותי 48kHz למסוך רעשי רקע",
        "Studio 48kHz stereo pink noise for deep focus",
        Icons.Rounded.GraphicEq,
        "pure pink noise high quality audio no music",
        preferRealRecording = true
    ),
    DEEP_BROWN(
        "רעש חום עמוק HD (שינה)",
        "HD Deep Brown Noise",
        "תדרים נמוכים עמוקים וחמים באיכות סטודיו לשינה",
        "Warm studio 48kHz deep brown noise for sleep",
        Icons.Rounded.NightsStay,
        "pure deep brown noise sleep high quality audio",
        preferRealRecording = true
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
    val cacheTick: Int = 0
) {
    fun sourceLabel(isEn: Boolean): String = if (isEn) activeSourceLabelEn else activeSourceLabelHe
}

/**
 * Real Studio-Grade HD Ambient Soundscape Engine:
 * 1) Tier 0 (0ms Offline): Plays permanently cached real HD field recordings from `filesDir/sonify_ambient_hd/`.
 * 2) Tier 1 (Real Studio HD Audio): Discovers genuine pure-ambience recordings (strictly filtering out music/piano/talking)
 *    via InnerTube Search + InnerTubeTurboStreamEngine (128-160kbps 48kHz Stereo Opus/M4A), loops them seamlessly on a
 *    dedicated ExoPlayer with `handleAudioFocus = false` (so it layers smoothly behind your music without pausing songs!),
 *    and automatically caches 2-12 min studio recordings to disk so next playback is 0ms 100% offline!
 * 3) Tier 2 (48kHz Binaural Stereo Offline Fallback): If completely offline before caching, synthesizes rich 48kHz True Stereo
 *    nature/noise ambience with spatial water droplets, thunder swells, ocean surf sweep & fire crackles.
 */
object AmbientSoundscapeEngine {
    private const val PREF_NAME = "sonify_ambient_hd_v1"
    private const val CACHE_DIR_NAME = "sonify_ambient_hd"
    private const val MIN_VALID_CACHE_BYTES = 180_000L
    private const val MAX_AUTO_CACHE_BYTES = 14L * 1024L * 1024L

    private val _state = MutableStateFlow(AmbientSoundscapeState())
    val state: StateFlow<AmbientSoundscapeState> = _state.asStateFlow()

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val switchGeneration = AtomicLong(0L)
    private val candidatePoolMap = ConcurrentHashMap<AmbientSoundscapeType, List<Pair<String, String>>>()
    private val activeVariantIndexMap = ConcurrentHashMap<AmbientSoundscapeType, Int>()

    @Volatile private var cachedAppContext: Context? = null
    @Volatile private var ambientPlayer: ExoPlayer? = null
    @Volatile private var resolveJob: Job? = null
    @Volatile private var fadeJob: Job? = null
    @Volatile private var timerJob: Job? = null
    @Volatile private var cacheDownloadJob: Job? = null
    @Volatile private var workerThread: Thread? = null
    @Volatile private var synthRunning = false
    @Volatile private var currentVolume = 0.42f
    @Volatile private var fadeMultiplier = 1.0f

    private val searchHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(7, TimeUnit.SECONDS)
            .callTimeout(9, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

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
        if (type == AmbientSoundscapeType.OFF) return false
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
        cacheDownloadJob?.cancel()
        runCatching {
            cacheDir(appCtx).listFiles()?.forEach { runCatching { it.delete() } }
        }
        candidatePoolMap.clear()
        _state.value = _state.value.copy(cacheTick = _state.value.cacheTick + 1)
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

    /**
     * Backward-compatible overload if called without Context (uses cachedAppContext if available).
     */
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
        cacheDownloadJob?.cancel()
        fadeJob?.cancel()
        fadeMultiplier = 1f

        if (appCtx == null) {
            // No Android Context available yet — start 48kHz Stereo DSP immediately
            _state.value = _state.value.copy(
                activeType = type,
                isLoading = false,
                qualityMode = AmbientPlaybackQualityMode.STEREO_48K_OFFLINE,
                activeSourceLabelHe = "סטודיו 48kHz סטריאו (אופליין)",
                activeSourceLabelEn = "48kHz Stereo Studio (Offline)"
            )
            startStereo48kSynth(type)
            return
        }

        // Tier 0: Instant 0ms Real HD Offline Recording (unless user asked for next recording variant)
        val localFile = cachedAudioFile(appCtx, type)
        if (!forceNextVariant && localFile.exists() && localFile.length() >= MIN_VALID_CACHE_BYTES) {
            _state.value = _state.value.copy(
                activeType = type,
                isLoading = false,
                qualityMode = AmbientPlaybackQualityMode.REAL_HD_OFFLINE,
                activeSourceLabelHe = "הקלטה אמיתית HD • שמור לאופליין",
                activeSourceLabelEn = "Real HD Recording • Offline Cached"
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

        // Tier 1: Fetch & Stream Genuine Real HD Field Recording
        _state.value = _state.value.copy(
            activeType = type,
            isLoading = true,
            qualityMode = AmbientPlaybackQualityMode.REAL_HD_STREAM,
            activeSourceLabelHe = "טוען הקלטה אמיתית באיכות HD...",
            activeSourceLabelEn = "Loading real HD recording..."
        )

        resolveJob = engineScope.launch {
            val resolved = resolveRealAmbientRecording(appCtx, type, forceNextVariant)
            if (switchGeneration.get() != myGen) return@launch

            if (resolved != null) {
                val (stream, labelTitle) = resolved
                val bitrateNote = if (stream.audioBitrateKbps > 0) "${stream.audioBitrateKbps}kbps" else "HD"
                val shortLabel = labelTitle.take(36)
                _state.value = _state.value.copy(
                    activeType = type,
                    isLoading = false,
                    qualityMode = AmbientPlaybackQualityMode.REAL_HD_STREAM,
                    activeSourceLabelHe = "הקלטה אמיתית HD ($bitrateNote) • $shortLabel",
                    activeSourceLabelEn = "Real HD ($bitrateNote) • $shortLabel"
                )
                playOnAmbientExoPlayer(
                    appCtx = appCtx,
                    uriString = stream.audioUrl,
                    userAgent = stream.sourceClient.userAgent,
                    isLocalFile = false,
                    type = type,
                    gen = myGen
                )

                // Silently save 2-12 minute real recordings to permanent offline cache for 0ms next launch!
                val expectedLen = stream.contentLengthBytes
                if (expectedLen in MIN_VALID_CACHE_BYTES..MAX_AUTO_CACHE_BYTES && !stream.audioUrl.contains(".m3u8", true)) {
                    cacheDownloadJob?.cancel()
                    cacheDownloadJob = engineScope.launch {
                        delay(1_200L)
                        if (switchGeneration.get() != myGen) return@launch
                        val dst = cachedAudioFile(appCtx, type)
                        val ok = InnerTubeTurboStreamEngine.downloadFileTurbo(
                            context = appCtx,
                            streamUrl = stream.audioUrl,
                            targetFile = dst,
                            expectedSizeBytes = expectedLen,
                            userAgent = stream.sourceClient.userAgent,
                            isBackground = true,
                            maxThreadsOverride = 2
                        )
                        if (ok && dst.exists() && dst.length() >= MIN_VALID_CACHE_BYTES) {
                            _state.value = _state.value.copy(
                                cacheTick = _state.value.cacheTick + 1,
                                qualityMode = if (_state.value.activeType == type) AmbientPlaybackQualityMode.REAL_HD_OFFLINE else _state.value.qualityMode,
                                activeSourceLabelHe = if (_state.value.activeType == type) "הקלטה אמיתית HD • נשמר לאופליין" else _state.value.activeSourceLabelHe,
                                activeSourceLabelEn = if (_state.value.activeType == type) "Real HD Recording • Saved Offline" else _state.value.activeSourceLabelEn
                            )
                        }
                    }
                }
            } else {
                // Tier 2: Offline / Unreachable fallback -> 48kHz True Stereo Spatial DSP!
                _state.value = _state.value.copy(
                    activeType = type,
                    isLoading = false,
                    qualityMode = AmbientPlaybackQualityMode.STEREO_48K_OFFLINE,
                    activeSourceLabelHe = "סטודיו 48kHz סטריאו (מצב אופליין)",
                    activeSourceLabelEn = "48kHz Stereo Studio (Offline Mode)"
                )
                startStereo48kSynth(type)
            }
        }
    }

    fun switchToNextRealRecording(context: Context) {
        val cur = _state.value.activeType
        if (cur == AmbientSoundscapeType.OFF) return
        val appCtx = context.applicationContext
        // Remove old cached file for this type so the new real recording takes its place
        runCatching { cachedAudioFile(appCtx, cur).delete() }
        selectSoundscape(appCtx, cur, forceNextVariant = true)
    }

    fun stop() {
        switchGeneration.incrementAndGet()
        resolveJob?.cancel()
        resolveJob = null
        cacheDownloadJob?.cancel()
        cacheDownloadJob = null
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

    private fun playOnAmbientExoPlayer(
        appCtx: Context,
        uriString: String,
        userAgent: String?,
        isLocalFile: Boolean,
        type: AmbientSoundscapeType,
        gen: Long
    ) {
        mainHandler.post {
            if (switchGeneration.get() != gen) return@post
            val exo = ambientPlayer ?: run {
                val attrs = androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build()
                ExoPlayer.Builder(appCtx)
                    // handleAudioFocus = FALSE so ambient audio layers seamlessly WITH main music without pausing songs!
                    .setAudioAttributes(attrs, false)
                    .build()
                    .also { created ->
                        created.repeatMode = Player.REPEAT_MODE_ONE
                        created.addListener(object : Player.Listener {
                            override fun onPlayerError(error: PlaybackException) {
                                // Seamless automatic fallback to 48kHz Stereo DSP if stream expires or network drops!
                                val activeTypeNow = _state.value.activeType
                                if (activeTypeNow != AmbientSoundscapeType.OFF && switchGeneration.get() == gen) {
                                    runCatching {
                                        created.stop()
                                        created.clearMediaItems()
                                    }
                                    _state.value = _state.value.copy(
                                        isLoading = false,
                                        qualityMode = AmbientPlaybackQualityMode.STEREO_48K_OFFLINE,
                                        activeSourceLabelHe = "סטודיו 48kHz סטריאו (גיבוי אופליין)",
                                        activeSourceLabelEn = "48kHz Stereo Studio (Offline Fallback)"
                                    )
                                    startStereo48kSynth(activeTypeNow)
                                }
                            }
                        })
                        ambientPlayer = created
                    }
            }

            val factory = if (isLocalFile) {
                DefaultMediaSourceFactory(DefaultDataSource.Factory(appCtx))
            } else {
                val httpFactory = DefaultHttpDataSource.Factory()
                    .setUserAgent(userAgent ?: InnerTubeClientProfile.ANDROID_VR.userAgent)
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(8_000)
                    .setReadTimeoutMs(14_000)
                DefaultMediaSourceFactory(httpFactory)
            }

            val mediaItem = MediaItem.Builder()
                .setUri(uriString)
                .setMediaId("ambient_${type.name}")
                .build()

            exo.repeatMode = Player.REPEAT_MODE_ONE
            exo.setMediaSource(factory.createMediaSource(mediaItem))
            fadeMultiplier = 0.12f
            exo.volume = (currentVolume * fadeMultiplier).coerceIn(0f, 1f)
            exo.playWhenReady = true
            exo.prepare()
            startSmoothFadeIn(gen)
        }
    }

    private fun startSmoothFadeIn(gen: Long) {
        fadeJob?.cancel()
        fadeJob = engineScope.launch {
            val steps = 12
            for (i in 1..steps) {
                if (switchGeneration.get() != gen) return@launch
                fadeMultiplier = (0.12f + (0.88f * i / steps.toFloat())).coerceIn(0.12f, 1f)
                applyActiveVolume()
                delay(35L)
            }
            fadeMultiplier = 1.0f
            applyActiveVolume()
        }
    }

    private suspend fun resolveRealAmbientRecording(
        appCtx: Context,
        type: AmbientSoundscapeType,
        forceNextVariant: Boolean
    ): Pair<InnerTubeResolvedStream, String>? = withContext(Dispatchers.IO) {
        val prefs = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val savedId = prefs.getString("vid_${type.name}", "").orEmpty()
        val savedTitle = prefs.getString("title_${type.name}", "").orEmpty()

        // Fast path: reuse last verified real recording ID if not switching variants
        if (!forceNextVariant && savedId.length == 11) {
            val fastHit = InnerTubeTurboStreamEngine.resolveTrackFast(
                context = appCtx,
                videoId = savedId,
                preferredKbps = 160,
                needVideo = false,
                forDownload = false
            )
            if (fastHit != null) {
                return@withContext fastHit to savedTitle.ifBlank { type.labelEn }
            }
        }

        // Fetch clean pool of real pure-ambience recordings (strictly filtered for no music/voice)
        val pool = candidatePoolMap[type]?.takeIf { it.isNotEmpty() }
            ?: searchRealAmbientCandidates(type.searchQuery).also {
                if (it.isNotEmpty()) candidatePoolMap[type] = it
            }

        if (pool.isEmpty()) return@withContext null

        val startIdx = if (forceNextVariant) {
            ((activeVariantIndexMap[type] ?: 0) + 1) % pool.size
        } else {
            (activeVariantIndexMap[type] ?: 0) % pool.size
        }

        for (offset in 0 until minOf(pool.size, 4)) {
            val idx = (startIdx + offset) % pool.size
            val (vid, title) = pool[idx]
            val resolved = InnerTubeTurboStreamEngine.resolveTrackFast(
                context = appCtx,
                videoId = vid,
                preferredKbps = 160,
                needVideo = false,
                forDownload = false
            )
            if (resolved != null) {
                activeVariantIndexMap[type] = idx
                prefs.edit()
                    .putString("vid_${type.name}", vid)
                    .putString("title_${type.name}", title)
                    .apply()
                return@withContext resolved to title
            }
        }
        null
    }

    private fun parseDurationTextSeconds(raw: String): Int {
        val parts = raw.trim().split(":").mapNotNull { it.trim().toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }

    /**
     * Queries YouTube InnerTube Search for genuine real-world high-quality ambient recordings.
     * Strictly rejects music/piano/lofi/talking and prefers 2–15 minute recordings (ideal for 0ms offline caching!).
     */
    private fun searchRealAmbientCandidates(query: String): List<Pair<String, String>> {
        if (query.isBlank()) return emptyList()
        return runCatching {
            val payload = JSONObject().apply {
                put("query", query)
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

            searchHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val root = JSONObject(resp.body?.string() ?: return@use emptyList())
                val scored = mutableListOf<Triple<Int, String, String>>() // score, videoId, title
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
                    if (node == null || depth > 22 || scored.size >= 24) return
                    when (node) {
                        is JSONObject -> {
                            if (node.has("videoRenderer")) {
                                val vr = node.optJSONObject("videoRenderer")
                                val vid = vr?.optString("videoId").orEmpty().trim()
                                if (vid.length == 11 && seenIds.add(vid)) {
                                    val title = extractText(vr?.optJSONObject("title"))
                                    val lenTxt = extractText(vr?.optJSONObject("lengthText"))
                                    val durSec = parseDurationTextSeconds(lenTxt)
                                    val low = title.lowercase()
                                    val hasForbidden = FORBIDDEN_AMBIENT_WORDS.any { w -> low.contains(w) }
                                    // Skip live streams (durSec == 0) and ultra-short (<45s) clips
                                    if (!hasForbidden && durSec >= 45) {
                                        var sc = 50
                                        // Strongly prefer 2–15 min recordings so they download cleanly to offline cache!
                                        when (durSec) {
                                            in 120..900 -> sc += 45
                                            in 901..2400 -> sc += 25
                                            in 2401..7200 -> sc += 10
                                            else -> sc += 2
                                        }
                                        if (low.contains("no music") || low.contains("pure") || low.contains("real") || low.contains("hd") || low.contains("sound")) {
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
     * Studio-Grade 48kHz True Stereo Spatial Offline Fallback Synthesizer:
     * Used only when 100% offline with no cached real recording yet.
     * Produces spacious stereo rain droplets, rolling distant thunder, dual-channel surf wash,
     * crackling wood embers, and crisp 48kHz Voss-McCartney stereo Pink/Brown noise.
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
        val buf = ShortArray(frames * 2) // Interleaved Stereo L, R
        val rng = Random(System.nanoTime())

        // Independent L/R Voss-McCartney pink states & warm integrators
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
                val gain = (currentVolume * fadeMultiplier * 0.52).coerceIn(0.0, 0.92)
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
                            outL = brownL * 3.4
                            outR = brownR * 3.4
                        }
                        AmbientSoundscapeType.SOFT_RAIN, AmbientSoundscapeType.THUNDERSTORM -> {
                            val pkL = nextPink(pL, wL)
                            val pkR = nextPink(pR, wR)
                            lpL = lpL * 0.78 + pkL * 0.22
                            lpR = lpR * 0.78 + pkR * 0.22
                            // Realistic stereo water droplet resonances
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

                    // Soft saturation prevents harsh digital clipping at high volume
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
                            str.t("הקלטות אמיתיות 48kHz • נשמר אוטומטית לאופליין", "Real 48kHz recordings • auto-caches for offline"),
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

            Spacer(Modifier.height(6.dp))
            Text(
                str.t(
                    "אפשר לשלב צליל רקע אמיתי מאחורי המוזיקה בלי לעצור את השיר, או להפעיל לבד לשינה וריכוז.",
                    "Layer real ambient recordings seamlessly behind your music, or play standalone for sleep & focus."
                ),
                color = SpotifySubtle,
                fontSize = 12.sp
            )

            // Active HD Sound Status Banner + Switch Recording Button
            if (ambient.activeType != AmbientSoundscapeType.OFF) {
                Spacer(Modifier.height(10.dp))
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
                    if (!ambient.isLoading) {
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

            Spacer(Modifier.height(10.dp))

            AmbientSoundscapeType.entries.forEach { item ->
                val sel = ambient.activeType == item
                val isCached = remember(ambient.cacheTick, item) {
                    AmbientSoundscapeEngine.isSoundCachedOffline(context, item)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (sel) Color(0xFF1A3A2E) else SpotifyCard)
                        .clickable { AmbientSoundscapeEngine.selectSoundscape(context, item) }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(item.icon, null, tint = if (sel) SpotifyGreen else SpotifySubtle, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.label(isEn), color = if (sel) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            if (isCached) {
                                Icon(Icons.Rounded.OfflinePin, null, tint = SpotifyGreen.copy(alpha = 0.85f), modifier = Modifier.size(14.dp))
                            }
                        }
                        Text(item.desc(isEn), color = SpotifySubtle, fontSize = 11.5.sp)
                    }
                    if (sel && item != AmbientSoundscapeType.OFF) {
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
