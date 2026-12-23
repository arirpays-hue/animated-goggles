@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode as ComposeRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt

// =========================================================================
// 1. CONTROLLERS (COMEDY CLUB HUB + COMEDY NOW PLAYING SCREEN)
// =========================================================================
object ComedyClubController {
    private val _isHubOpen = MutableStateFlow(false)
    val isHubOpen: StateFlow<Boolean> = _isHubOpen.asStateFlow()

    private val _isPlayerOpen = MutableStateFlow(false)
    val isPlayerOpen: StateFlow<Boolean> = _isPlayerOpen.asStateFlow()

    private val _isActiveComedySession = MutableStateFlow(false)
    val isActiveComedySession: StateFlow<Boolean> = _isActiveComedySession.asStateFlow()

    private val _activeHostTag = MutableStateFlow<String?>(null)
    val sessionTrackIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile private var vmRef: WeakReference<AppViewModel>? = null
    @Volatile private var bypassStandardOnceTrackId: String? = null
    private val autoHostSeq = AtomicInteger(0)

    fun nextAutoHostTag(): String = "cmd_auto_${autoHostSeq.incrementAndGet()}"

    fun attachViewModel(vm: AppViewModel) {
        vmRef = WeakReference(vm)
    }

    fun getAttachedViewModel(): AppViewModel? = vmRef?.get()

    fun openHub() {
        _isHubOpen.value = true
    }

    fun closeHub() {
        _isHubOpen.value = false
    }

    fun activateComedySession(trackIds: Collection<String>) {
        trackIds.forEach { id -> if (id.isNotBlank()) sessionTrackIds.add(id) }
        _isActiveComedySession.value = true
    }

    fun clearSession() {
        _isActiveComedySession.value = false
        sessionTrackIds.clear()
        bypassStandardOnceTrackId = null
        _isPlayerOpen.value = false
    }

    fun openPlayer() {
        bypassStandardOnceTrackId = null
        _isPlayerOpen.value = true
    }

    fun closePlayer() {
        _isPlayerOpen.value = false
    }

    fun closeAllOverlays() {
        _isHubOpen.value = false
        _isPlayerOpen.value = false
    }

    fun shouldHandleNowPlaying(track: Track): Boolean {
        if (bypassStandardOnceTrackId == track.id) {
            bypassStandardOnceTrackId = null
            return false
        }
        return _isActiveComedySession.value &&
            (track.id in sessionTrackIds || SonifyComedyHub.isComedyTrack(track.id))
    }

    fun openStandardPlayerOnce(vm: AppViewModel) {
        val curId = vm.uiState.value.currentTrack?.id
        bypassStandardOnceTrackId = curId
        _isPlayerOpen.value = false
        _isHubOpen.value = false
        vm.setShowNowPlaying(true)
    }

    internal fun claimHost(tag: String): Boolean {
        val cur = _activeHostTag.value
        if (cur == null || cur == tag) {
            _activeHostTag.value = tag
            return true
        }
        return false
    }

    internal fun releaseHost(tag: String) {
        if (_activeHostTag.value == tag) _activeHostTag.value = null
    }
}

// =========================================================================
// 2. REAL RECORDED COMEDY CLUB SOUNDBOARD ENGINE (STREAMED + CACHED MP3s)
// Downloads real studio-recorded SFX (MyInstants direct MP3 + live MyInstants
// resolver + Internet Archive fallback) and caches them on disk for 0ms playback!
// =========================================================================
enum class ComedySfxType(
    val labelHe: String,
    val labelEn: String,
    val badgeHe: String,
    val accentHex: Long,
    val cacheKey: String,
    val directUrls: List<String>,
    val searchQueries: List<String>
) {
    BADUM_TSS(
        labelHe = "בא-דאם-טס!",
        labelEn = "Ba-Dum-Tss!",
        badgeHe = "תופים",
        accentHex = 0xFFF59E0BL,
        cacheKey = "badumtss",
        directUrls = listOf(
            "https://www.myinstants.com/media/sounds/badumtss.swf.mp3",
            "https://www.myinstants.com/media/sounds/ba-dum-tss.mp3",
            "https://www.myinstants.com/media/sounds/badumtss.mp3"
        ),
        searchQueries = listOf("ba dum tss", "badumtss", "rimshot")
    ),
    APPLAUSE(
        labelHe = "מחיאות כפיים",
        labelEn = "Applause",
        badgeHe = "קהל",
        accentHex = 0xFF10B981L,
        cacheKey = "applause",
        directUrls = listOf(
            "https://www.myinstants.com/media/sounds/applause.mp3",
            "https://www.myinstants.com/media/sounds/audience-applause.mp3",
            "https://www.myinstants.com/media/sounds/crowd-applause.mp3"
        ),
        searchQueries = listOf("crowd applause", "audience applause", "applause")
    ),
    LAUGH(
        labelHe = "צחוק קהל",
        labelEn = "Audience Laugh",
        badgeHe = "צחוק",
        accentHex = 0xFFEC4899L,
        cacheKey = "sitcom_laugh",
        directUrls = listOf(
            "https://www.myinstants.com/media/sounds/sitcom-laugh.mp3",
            "https://www.myinstants.com/media/sounds/laugh-track.mp3",
            "https://www.myinstants.com/media/sounds/sitcom-laughing-and-applause.mp3"
        ),
        searchQueries = listOf("sitcom laugh", "laugh track", "audience laughing")
    ),
    CRICKETS(
        labelHe = "צרצרים...",
        labelEn = "Crickets...",
        badgeHe = "יבש",
        accentHex = 0xFF38BDF8L,
        cacheKey = "crickets",
        directUrls = listOf(
            "https://www.myinstants.com/media/sounds/crickets.swf.mp3",
            "https://www.myinstants.com/media/sounds/crickets.mp3",
            "https://www.myinstants.com/media/sounds/awkward-crickets.mp3"
        ),
        searchQueries = listOf("awkward crickets", "crickets sound effect", "crickets")
    ),
    SAD_TROMBONE(
        labelHe = "טרומבון פספוס",
        labelEn = "Sad Trombone",
        badgeHe = "ווא-ווא",
        accentHex = 0xFFA855F7L,
        cacheKey = "sadtrombone",
        directUrls = listOf(
            "https://www.myinstants.com/media/sounds/sadtrombone.swf.mp3",
            "https://www.myinstants.com/media/sounds/sad-trombone.mp3",
            "https://www.myinstants.com/media/sounds/wah-wah-wah-waaah.mp3"
        ),
        searchQueries = listOf("sad trombone", "wah wah wah", "fail trombone")
    ),
    CLUB_HORN(
        labelHe = "צופר במה!",
        labelEn = "Club Airhorn",
        badgeHe = "הייפ",
        accentHex = 0xFFEF4444L,
        cacheKey = "airhorn",
        directUrls = listOf(
            "https://www.myinstants.com/media/sounds/mlg-airhorn.mp3",
            "https://www.myinstants.com/media/sounds/air-horn-club-sample_1.mp3",
            "https://www.myinstants.com/media/sounds/air-horn-sound-effect.mp3"
        ),
        searchQueries = listOf("mlg airhorn", "air horn club", "airhorn")
    )
}

object ComedyClubSoundboardEngine {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val sfxScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(14, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val _loadingSfx = MutableStateFlow<Set<ComedySfxType>>(emptySet())
    val loadingSfx: StateFlow<Set<ComedySfxType>> = _loadingSfx.asStateFlow()

    private val _readySfx = MutableStateFlow<Set<ComedySfxType>>(emptySet())
    val readySfx: StateFlow<Set<ComedySfxType>> = _readySfx.asStateFlow()

    private val playerLock = Any()
    @Volatile private var activePlayer: MediaPlayer? = null
    @Volatile private var prewarmStarted = false

    private fun cacheDir(context: Context): File =
        File(context.applicationContext.cacheDir, "comedy_sfx_v2").apply { if (!exists()) mkdirs() }

    private fun cacheFileFor(context: Context, type: ComedySfxType): File =
        File(cacheDir(context), "sfx_${type.cacheKey}.mp3")

    private fun isValidAudioFile(f: File): Boolean = f.exists() && f.length() >= 3_500L

    fun prewarmAll(context: Context) {
        val appCtx = context.applicationContext
        val alreadyReady = ComedySfxType.entries.filter { isValidAudioFile(cacheFileFor(appCtx, it)) }.toSet()
        if (alreadyReady.isNotEmpty()) {
            _readySfx.update { it + alreadyReady }
        }
        if (prewarmStarted && alreadyReady.size == ComedySfxType.entries.size) return
        prewarmStarted = true
        sfxScope.launch {
            ComedySfxType.entries.forEach { sfx ->
                if (!isValidAudioFile(cacheFileFor(appCtx, sfx))) {
                    runCatching { ensureCachedRealAudioFile(appCtx, sfx) }
                }
            }
        }
    }

    fun playSfx(
        context: Context,
        type: ComedySfxType,
        onStatusError: ((String) -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        sfxScope.launch {
            val cached = cacheFileFor(appCtx, type)
            val audioFile = if (isValidAudioFile(cached)) {
                _readySfx.update { it + type }
                cached
            } else {
                _loadingSfx.update { it + type }
                try {
                    ensureCachedRealAudioFile(appCtx, type)
                } finally {
                    _loadingSfx.update { it - type }
                }
            }

            if (audioFile != null && isValidAudioFile(audioFile)) {
                playLocalAudioFile(audioFile)
            } else {
                onStatusError?.invoke("לא ניתן לטעון את האפקט כרגע — בדוק חיבור לאינטרנט")
            }
        }
    }

    private fun ensureCachedRealAudioFile(appCtx: Context, type: ComedySfxType): File? {
        val target = cacheFileFor(appCtx, type)
        if (isValidAudioFile(target)) {
            _readySfx.update { it + type }
            return target
        }

        // Tier 1: Direct verified real MP3 URLs
        for (url in type.directUrls) {
            if (downloadAudioToFile(url, target)) {
                _readySfx.update { it + type }
                return target
            }
        }

        // Tier 2: Dynamic MyInstants search resolver (finds the top real MP3 live!)
        for (q in type.searchQueries) {
            val discoveredUrls = discoverMyInstantsMp3Urls(q)
            for (u in discoveredUrls.take(3)) {
                if (downloadAudioToFile(u, target)) {
                    _readySfx.update { it + type }
                    return target
                }
            }
        }

        return null
    }

    private fun discoverMyInstantsMp3Urls(query: String): List<String> {
        return runCatching {
            val enc = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder()
                .url("https://www.myinstants.com/en/search/?name=$enc")
                .header("User-Agent", UA)
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val html = resp.body?.string().orEmpty()
                Regex("play\\(['\"](/media/sounds/[^'\"]+\\.mp3)['\"]", RegexOption.IGNORE_CASE)
                    .findAll(html)
                    .map { "https://www.myinstants.com${it.groupValues[1]}" }
                    .distinct()
                    .take(5)
                    .toList()
            }
        }.getOrDefault(emptyList())
    }

    private fun downloadAudioToFile(url: String, target: File): Boolean {
        val tmp = File(target.parentFile, "${target.name}.part")
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Referer", "https://www.myinstants.com/")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                if (ct.contains("text/html") || ct.contains("application/json")) return@use false
                val bytes = resp.body?.bytes() ?: return@use false
                if (bytes.size < 3_500 || bytes.size > 1_800_000) return@use false
                tmp.writeBytes(bytes)
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                isValidAudioFile(target)
            }
        }.getOrElse {
            runCatching { tmp.delete() }
            false
        }
    }

    private fun playLocalAudioFile(file: File) {
        synchronized(playerLock) {
            runCatching {
                activePlayer?.stop()
                activePlayer?.release()
            }
            activePlayer = null
            runCatching {
                val mp = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(file.absolutePath)
                    setOnCompletionListener { finished ->
                        synchronized(playerLock) {
                            if (activePlayer === finished) activePlayer = null
                        }
                        runCatching { finished.release() }
                    }
                    setOnErrorListener { failed, _, _ ->
                        synchronized(playerLock) {
                            if (activePlayer === failed) activePlayer = null
                        }
                        runCatching { failed.release() }
                        true
                    }
                    prepare()
                    start()
                }
                activePlayer = mp
            }
        }
    }
}

// =========================================================================
// 3. PERSISTENT LAUGH COUNTER + PUNCHLINE BOOKMARKS + VOICE CLARITY EQ STATE
// =========================================================================
data class ComedyPunchlineBookmark(
    val id: String,
    val trackId: String,
    val trackTitle: String,
    val comedian: String,
    val positionMs: Long,
    val note: String,
    val savedAtMs: Long
)

data class ComedySessionUiState(
    val totalLaughs: Int = 0,
    val trackLaughs: Map<String, Int> = emptyMap(),
    val bookmarks: List<ComedyPunchlineBookmark> = emptyList(),
    val voiceClarityOn: Boolean = false
)

object ComedySessionStore {
    private const val PREF_NAME = "sonify_comedy_club_v1"

    private val _state = MutableStateFlow(ComedySessionUiState())
    val state: StateFlow<ComedySessionUiState> = _state.asStateFlow()

    @Volatile private var loaded = false
    @Volatile private var prevEqEnabled: Boolean = false
    @Volatile private var prevEqBands: List<Int> = List(10) { 0 }

    // Dedicated stand-up microphone vocal clarity EQ: cuts low room rumble, boosts 1kHz–4kHz speech presence!
    private val standupVoiceEqBands = listOf(-4, -3, -1, 1, 3, 5, 5, 3, 1, -1)

    fun ensureLoaded(context: Context) {
        if (loaded) return
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val total = sp.getInt("total_laughs", 0)
        val rawPins = sp.getString("punchline_bookmarks", "[]") ?: "[]"
        val pins = runCatching {
            val arr = JSONArray(rawPins)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        ComedyPunchlineBookmark(
                            id = o.optString("id"),
                            trackId = o.optString("trackId"),
                            trackTitle = o.optString("trackTitle"),
                            comedian = o.optString("comedian"),
                            positionMs = o.optLong("positionMs", 0L),
                            note = o.optString("note"),
                            savedAtMs = o.optLong("savedAtMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
        _state.update { it.copy(totalLaughs = total, bookmarks = pins) }
        loaded = true
    }

    fun recordLaughAndBookmark(context: Context, track: Track, posMs: Long, customNote: String = "") {
        ensureLoaded(context)
        val cur = _state.value
        val nextTotal = cur.totalLaughs + 1
        val nextTrackMap = cur.trackLaughs.toMutableMap().apply {
            this[track.id] = (this[track.id] ?: 0) + 1
        }
        val pin = ComedyPunchlineBookmark(
            id = "pl_${System.currentTimeMillis()}_${track.id.take(6)}",
            trackId = track.id,
            trackTitle = track.title,
            comedian = track.artist,
            positionMs = posMs.coerceAtLeast(0L),
            note = customNote.trim(),
            savedAtMs = System.currentTimeMillis()
        )
        // Avoid spamming bookmarks within 4s of the previous one unless a custom note was entered
        val duplicateNear = customNote.isBlank() && cur.bookmarks.any {
            it.trackId == track.id && abs(it.positionMs - posMs) < 4_000L
        }
        val nextPins = if (duplicateNear) cur.bookmarks else (listOf(pin) + cur.bookmarks).take(60)
        _state.update {
            it.copy(
                totalLaughs = nextTotal,
                trackLaughs = nextTrackMap,
                bookmarks = nextPins
            )
        }
        persist(context, nextTotal, nextPins)
    }

    fun deleteBookmark(context: Context, bookmarkId: String) {
        ensureLoaded(context)
        val nextPins = _state.value.bookmarks.filterNot { it.id == bookmarkId }
        _state.update { it.copy(bookmarks = nextPins) }
        persist(context, _state.value.totalLaughs, nextPins)
    }

    fun toggleVoiceClarityEq(vm: AppViewModel, isEn: Boolean) {
        val turningOn = !_state.value.voiceClarityOn
        val curSettings = vm.uiState.value.settings
        if (turningOn) {
            prevEqEnabled = curSettings.eqEnabled
            prevEqBands = curSettings.eqBands
            vm.updateSettings(curSettings.copy(eqEnabled = true, eqBands = standupVoiceEqBands))
            _state.update { it.copy(voiceClarityOn = true) }
            vm.notifyStatus(if (isEn) "Stand-Up Voice Clarity ON" else "שיפור קול סטנדאפ הופעל")
        } else {
            vm.updateSettings(curSettings.copy(eqEnabled = prevEqEnabled, eqBands = prevEqBands))
            _state.update { it.copy(voiceClarityOn = false) }
            vm.notifyStatus(if (isEn) "Stand-Up Voice Clarity OFF" else "שיפור קול סטנדאפ כובה")
        }
    }

    private fun persist(context: Context, total: Int, pins: List<ComedyPunchlineBookmark>) {
        val arr = JSONArray()
        pins.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("trackId", p.trackId)
                    put("trackTitle", p.trackTitle)
                    put("comedian", p.comedian)
                    put("positionMs", p.positionMs)
                    put("note", p.note)
                    put("savedAtMs", p.savedAtMs)
                }
            )
        }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putInt("total_laughs", total)
            .putString("punchline_bookmarks", arr.toString())
            .apply()
    }
}

// =========================================================================
// 4. GLOBAL HOSTS FOR COMEDY CLUB HUB + COMEDY PLAYER
// =========================================================================
@Composable
fun ComedyClubHost(
    vm: AppViewModel,
    state: UiState,
    hostTag: String
) {
    val isHubOpen by ComedyClubController.isHubOpen.collectAsState()
    val isPlayerOpen by ComedyClubController.isPlayerOpen.collectAsState()
    val track = state.currentTrack
    val needHost = isHubOpen || (isPlayerOpen && track != null)

    DisposableEffect(hostTag, needHost) {
        if (needHost) ComedyClubController.claimHost(hostTag)
        onDispose { ComedyClubController.releaseHost(hostTag) }
    }

    if (needHost && ComedyClubController.claimHost(hostTag)) {
        if (isHubOpen) {
            Dialog(
                onDismissRequest = { ComedyClubController.closeHub() },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false
                )
            ) {
                ComedyClubHubScreen(
                    vm = vm,
                    state = state,
                    onDismiss = { ComedyClubController.closeHub() }
                )
            }
        }
        if (isPlayerOpen && track != null) {
            Dialog(
                onDismissRequest = { ComedyClubController.closePlayer() },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false
                )
            ) {
                ComedyNowPlayingScreen(
                    vm = vm,
                    state = state,
                    track = track,
                    onDismiss = { ComedyClubController.closePlayer() }
                )
            }
        }
    }
}

@Composable
fun ComedyClubGlobalAutoHost() {
    val isHubOpen by ComedyClubController.isHubOpen.collectAsState()
    val isPlayerOpen by ComedyClubController.isPlayerOpen.collectAsState()
    if (!isHubOpen && !isPlayerOpen) return
    val vm = remember { ComedyClubController.getAttachedViewModel() } ?: return
    val tag = remember { ComedyClubController.nextAutoHostTag() }
    val state by vm.uiState.collectAsState()
    val track = state.currentTrack

    DisposableEffect(tag, isHubOpen, isPlayerOpen) {
        ComedyClubController.claimHost(tag)
        onDispose { ComedyClubController.releaseHost(tag) }
    }

    if (ComedyClubController.claimHost(tag)) {
        if (isHubOpen) {
            Dialog(
                onDismissRequest = { ComedyClubController.closeHub() },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false
                )
            ) {
                ComedyClubHubScreen(
                    vm = vm,
                    state = state,
                    onDismiss = { ComedyClubController.closeHub() }
                )
            }
        }
        if (isPlayerOpen && track != null) {
            Dialog(
                onDismissRequest = { ComedyClubController.closePlayer() },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false
                )
            ) {
                ComedyNowPlayingScreen(
                    vm = vm,
                    state = state,
                    track = track,
                    onDismiss = { ComedyClubController.closePlayer() }
                )
            }
        }
    }
}

// =========================================================================
// 5. SPECIALLY DESIGNED COMEDY CLUB HUB SCREEN (NEON STAGE + MULTI-SOURCE)
// =========================================================================
@Composable
fun ComedyClubHubScreen(
    vm: AppViewModel,
    state: UiState,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val isEn = state.strings.isEn
    val scope = rememberCoroutineScope()

    // Dedicated Comedy Search state
    var searchQuery by remember { mutableStateOf("") }
    var activeSearchQuery by remember { mutableStateOf("") }
    var searchResult by remember { mutableStateOf<ComedySearchResult?>(null) }
    var isSearchingComedy by remember { mutableStateOf(false) }
    var searchFilterTab by remember { mutableIntStateOf(0) } // 0=All, 1=Clips, 2=Shows & Podcasts

    fun runComedySearch(rawQ: String) {
        val clean = rawQ.trim()
        searchQuery = clean
        if (clean.isBlank()) {
            activeSearchQuery = ""
            searchResult = null
            isSearchingComedy = false
            return
        }
        focusManager.clearFocus()
        activeSearchQuery = clean
        isSearchingComedy = true
        searchFilterTab = 0
        scope.launch {
            val res = SonifyComedyHub.searchComedyContent(clean, state.settings, vm.repo)
            if (activeSearchQuery == clean) {
                searchResult = res
                isSearchingComedy = false
            }
        }
    }

    var selectedTabIndex by remember { mutableIntStateOf(0) }
    var hubData by remember { mutableStateOf<ComedyHubData?>(null) }
    var isLoadingHub by remember { mutableStateOf(true) }
    var liveJokes by remember { mutableStateOf<List<ComedyLiveJoke>>(emptyList()) }
    var jokeIndex by remember { mutableIntStateOf(0) }
    var isLoadingJokes by remember { mutableStateOf(true) }
    var revealPunchline by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        ComedyClubSoundboardEngine.prewarmAll(context)
    }

    LaunchedEffect(isEn, state.settings.offlineMode) {
        isLoadingJokes = true
        val batch = ComedyLiveJokeEngine.fetchLiveJokesBatch(isEn = isEn, offlineMode = state.settings.offlineMode)
        liveJokes = batch
        jokeIndex = 0
        revealPunchline = false
        isLoadingJokes = false
    }

    fun advanceToNextLiveJoke() {
        revealPunchline = false
        if (liveJokes.isEmpty()) return
        val nextIdx = jokeIndex + 1
        if (nextIdx < liveJokes.size) {
            jokeIndex = nextIdx
            // Silently prefetch a fresh batch when 3 jokes remain
            if (liveJokes.size - nextIdx <= 3 && !isLoadingJokes && !state.settings.offlineMode) {
                scope.launch {
                    val more = ComedyLiveJokeEngine.fetchLiveJokesBatch(isEn = isEn, offlineMode = false)
                    val fresh = more.filter { m -> liveJokes.none { it.id == m.id } }
                    if (fresh.isNotEmpty()) liveJokes = liveJokes + fresh
                }
            }
        } else {
            scope.launch {
                isLoadingJokes = true
                val freshBatch = ComedyLiveJokeEngine.fetchLiveJokesBatch(isEn = isEn, offlineMode = state.settings.offlineMode)
                if (freshBatch.isNotEmpty()) {
                    liveJokes = freshBatch
                    jokeIndex = 0
                } else {
                    jokeIndex = 0
                }
                isLoadingJokes = false
            }
        }
    }

    // In-hub Show / Comedian Detail View state
    var openedShowTitle by remember { mutableStateOf<String?>(null) }
    var openedShowSubtitle by remember { mutableStateOf("") }
    var openedShowCover by remember { mutableStateOf("") }
    var openedShowId by remember { mutableStateOf("") }
    var openedShowTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isLoadingShowTracks by remember { mutableStateOf(false) }

    LaunchedEffect(selectedTabIndex, state.settings.offlineMode, isEn) {
        isLoadingHub = true
        val effectiveIdx = if (selectedTabIndex == 0) -1 else selectedTabIndex
        hubData = SonifyComedyHub.loadComedyClubHub(
            subFilterIndex = effectiveIdx,
            settings = state.settings,
            repo = vm.repo,
            forceRefresh = false
        )
        isLoadingHub = false
    }

    fun openComedyShow(playlistId: String, title: String, subtitle: String, coverUrl: String) {
        openedShowId = playlistId
        openedShowTitle = title
        openedShowSubtitle = subtitle
        openedShowCover = coverUrl
        openedShowTracks = emptyList()
        isLoadingShowTracks = true
        scope.launch {
            val loaded = runCatching {
                vm.repo.fetchPlaylistTracks(
                    playlistId = playlistId,
                    maxTracks = 24,
                    fallbackCoverUrl = coverUrl,
                    fallbackArtist = title
                )
            }.getOrDefault(emptyList())
            if (openedShowId == playlistId) {
                openedShowTracks = loaded
                isLoadingShowTracks = false
            }
        }
    }

    fun playComedyTrackAndOpenStage(track: Track, list: List<Track>, showName: String? = null) {
        val cleanList = list.ifEmpty { listOf(track) }
        cleanList.forEach { t ->
            if (!SonifyComedyHub.isComedyTrack(t.id)) {
                SonifyComedyHub.registerComedyTrack(t, sourceBadge = showName ?: if (isEn) "Comedy Club" else "מועדון קומדיה")
            }
        }
        ComedyClubController.activateComedySession(cleanList.map { it.id })
        vm.playTrack(track, cleanList, autoPlay = true)
        ComedyClubController.openPlayer()
    }

    val stageGold = Color(0xFFF59E0B)
    val stageMagenta = Color(0xFFEC4899)
    val stageBg = remember {
        Brush.verticalGradient(
            listOf(
                Color(0xFF2B0E2A),
                Color(0xFF160B1E),
                Color(0xFF0A070F)
            )
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0A070F)) {
        Box(modifier = Modifier.fillMaxSize().background(stageBg)) {
            if (openedShowTitle != null) {
                // IN-HUB DEDICATED COMEDY SHOW / COMEDIAN SET SCREEN
                LazyColumn(
                    modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
                    contentPadding = PaddingValues(bottom = 110.dp)
                ) {
                    item(key = "show_top_bar") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.11f))
                                    .clickable { openedShowTitle = null },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, null, tint = Color.White, modifier = Modifier.size(21.dp))
                            }
                            Text(
                                text = if (isEn) "COMEDY SHOW" else "מופע קומדיה",
                                color = stageGold,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.sp
                            )
                            Spacer(Modifier.size(40.dp))
                        }
                    }

                    item(key = "show_hero") {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(182.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .border(2.dp, stageGold.copy(alpha = 0.7f), RoundedCornerShape(22.dp))
                            ) {
                                ArtworkImage(openedShowCover, openedShowTitle, Modifier.fillMaxSize(), targetSizePx = 360)
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = openedShowTitle.orEmpty(),
                                color = Color.White,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Black,
                                textAlign = TextAlign.Center,
                                maxLines = 2
                            )
                            if (openedShowSubtitle.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(openedShowSubtitle, color = Color.White.copy(alpha = 0.70f), fontSize = 12.5.sp, textAlign = TextAlign.Center)
                            }
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = {
                                        openedShowTracks.firstOrNull()?.let { first ->
                                            playComedyTrackAndOpenStage(first, openedShowTracks, openedShowTitle)
                                        }
                                    },
                                    enabled = openedShowTracks.isNotEmpty(),
                                    colors = ButtonDefaults.buttonColors(containerColor = stageGold, contentColor = Color.Black),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.height(46.dp)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(if (isEn) "Play Set" else "נגן מופע", fontWeight = FontWeight.ExtraBold)
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (openedShowTracks.isNotEmpty()) {
                                            val sh = openedShowTracks.shuffled()
                                            playComedyTrackAndOpenStage(sh.first(), sh, openedShowTitle)
                                        }
                                    },
                                    enabled = openedShowTracks.isNotEmpty(),
                                    border = BorderStroke(1.dp, stageMagenta.copy(alpha = 0.75f)),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.height(46.dp)
                                ) {
                                    Icon(Icons.Rounded.Shuffle, null, tint = stageMagenta, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(if (isEn) "Shuffle" else "ערבב", color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }

                    if (isLoadingShowTracks) {
                        item(key = "show_loading") {
                            Box(Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = stageGold)
                            }
                        }
                    } else if (openedShowTracks.isEmpty()) {
                        item(key = "show_empty") {
                            Text(
                                text = if (isEn) "No episodes or clips found for this show right now." else "לא נמצאו קטעים או פרקים זמינים כרגע.",
                                color = Color.White.copy(alpha = 0.65f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(24.dp)
                            )
                        }
                    } else {
                        itemsIndexed(openedShowTracks, key = { idx, t -> "csh_${idx}_${t.id}" }) { idx, trk ->
                            Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) {
                                TrackRowItem(
                                    track = trk,
                                    isOffline = trk.id in state.offlineTrackIds,
                                    isDownloading = trk.id in state.downloadingIds,
                                    downloadPct = state.downloadProgress[trk.id],
                                    isPlayingCurrent = state.currentTrack?.id == trk.id,
                                    isAudioPlaying = state.isPlaying,
                                    indexNumber = idx + 1,
                                    onClick = { playComedyTrackAndOpenStage(trk, openedShowTracks, openedShowTitle) },
                                    onDownloadClick = { vm.downloadOffline(trk) },
                                    onMoreClick = { vm.openTrackOptions(trk) },
                                    isLiked = state.likedTracks.any { it.id == trk.id },
                                    onLikeClick = { vm.toggleLike(trk) }
                                )
                            }
                        }
                    }
                }
            } else {
                // MAIN COMEDY CLUB STAGE HUB SCREEN
                val data = hubData
                LazyColumn(
                    modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
                    contentPadding = PaddingValues(bottom = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 1. NEON STAGE TOP BAR + HERO MARQUEE
                    item(key = "cmd_hero_header") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.11f))
                                        .clickable { onDismiss() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                                        null,
                                        tint = Color.White,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }

                                Surface(
                                    color = stageMagenta.copy(alpha = 0.22f),
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, stageGold.copy(alpha = 0.7f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(Icons.Rounded.Mic, null, tint = stageGold, modifier = Modifier.size(15.dp))
                                        Text(
                                            text = if (isEn) "COMEDY CLUB" else "מועדון הקומדיה • לייב",
                                            color = Color.White,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Black,
                                            letterSpacing = 0.5.sp,
                                            maxLines = 1
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.11f))
                                            .clickable {
                                                SonifyComedyHub.clearHubCache()
                                                ComedyLiveJokeEngine.clearSeen()
                                                scope.launch {
                                                    isLoadingHub = true
                                                    val eff = if (selectedTabIndex == 0) -1 else selectedTabIndex
                                                    hubData = SonifyComedyHub.loadComedyClubHub(eff, state.settings, vm.repo, forceRefresh = true)
                                                    isLoadingHub = false
                                                }
                                                scope.launch {
                                                    isLoadingJokes = true
                                                    liveJokes = ComedyLiveJokeEngine.fetchLiveJokesBatch(isEn = isEn, offlineMode = state.settings.offlineMode)
                                                    jokeIndex = 0
                                                    revealPunchline = false
                                                    isLoadingJokes = false
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Refresh, null, tint = Color.White, modifier = Modifier.size(20.dp))
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.11f))
                                            .clickable {
                                                val shareUrl = "sonify://category/Comedy"
                                                runCatching {
                                                    context.startActivity(
                                                        Intent.createChooser(
                                                            Intent(Intent.ACTION_SEND).apply {
                                                                type = "text/plain"
                                                                putExtra(Intent.EXTRA_TEXT, "OmniBeat Comedy Club: $shareUrl")
                                                            },
                                                            if (isEn) "Share Comedy Club" else "שתף מועדון קומדיה"
                                                        )
                                                    )
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Share, null, tint = Color.White, modifier = Modifier.size(19.dp))
                                    }
                                }
                            }

                            // Stage Marquee Hero Card with Surprise Comedy Roulette button!
                            Surface(
                                color = Color.White.copy(alpha = 0.06f),
                                shape = RoundedCornerShape(24.dp),
                                border = BorderStroke(1.2.dp, Brush.linearGradient(listOf(stageGold, stageMagenta))),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            Brush.linearGradient(
                                                listOf(
                                                    stageMagenta.copy(alpha = 0.28f),
                                                    stageGold.copy(alpha = 0.16f),
                                                    Color(0xFF170B22)
                                                )
                                            )
                                        )
                                        .padding(18.dp)
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = if (isEn) "Comedy & Stand-Up Stage" else "קומדיה וסטנדאפ",
                                            color = Color.White,
                                            fontSize = 27.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                        Text(
                                            text = if (isEn) {
                                                "Apple Comedy RSS • Comedy Central • Dry Bar • Israeli Stand-Up & Archive Classics"
                                            } else {
                                                "סטנדאפ ישראלי • Apple Comedy RSS • Comedy Central • Dry Bar • מערכונים וקלאסיקות"
                                            },
                                            color = Color.White.copy(alpha = 0.78f),
                                            fontSize = 12.sp,
                                            lineHeight = 17.sp
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Button(
                                                onClick = {
                                                    val clips = data?.featuredClips.orEmpty()
                                                    if (clips.isNotEmpty()) {
                                                        val sh = clips.shuffled()
                                                        playComedyTrackAndOpenStage(sh.first(), sh)
                                                    } else {
                                                        vm.notifyStatus(if (isEn) "Loading comedy stage..." else "טוען קטעי קומדיה...")
                                                    }
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = stageGold, contentColor = Color.Black),
                                                shape = RoundedCornerShape(50),
                                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                                modifier = Modifier.height(42.dp)
                                            ) {
                                                Icon(Icons.Rounded.Casino, null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = if (isEn) "Surprise Laugh!" else "הפתע אותי!",
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 12.5.sp,
                                                    maxLines = 1
                                                )
                                            }
                                            if (state.currentTrack != null && ComedyClubController.isActiveComedySession.value) {
                                                OutlinedButton(
                                                    onClick = { ComedyClubController.openPlayer() },
                                                    border = BorderStroke(1.dp, stageGold),
                                                    shape = RoundedCornerShape(50),
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                                    modifier = Modifier.height(42.dp)
                                                ) {
                                                    Icon(Icons.Rounded.GraphicEq, null, tint = stageGold, modifier = Modifier.size(17.dp))
                                                    Spacer(Modifier.width(5.dp))
                                                    Text(
                                                        text = if (isEn) "Stage Player" else "נגן הבמה",
                                                        color = Color.White,
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 12.sp,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 1B. DEDICATED COMEDY SEARCH BAR (SEARCHES STAND-UP, SKETCHES, PODCASTS & CLUBS)
                    item(key = "cmd_search_bar") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    color = Color.White.copy(alpha = 0.09f),
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (activeSearchQuery.isNotBlank() || searchQuery.isNotBlank()) stageGold.copy(alpha = 0.8f)
                                        else Color.White.copy(alpha = 0.16f)
                                    ),
                                    modifier = Modifier.weight(1f).height(46.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Rounded.Search, null, tint = stageGold, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                            if (searchQuery.isEmpty()) {
                                                Text(
                                                    text = if (isEn) "Search stand-up, comedian or podcast..." else "חפש סטנדאפיסט, מערכון או פודקאסט קומדיה...",
                                                    color = Color.White.copy(alpha = 0.55f),
                                                    fontSize = 13.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            BasicTextField(
                                                value = searchQuery,
                                                onValueChange = { next ->
                                                    searchQuery = next
                                                    if (next.isBlank()) {
                                                        activeSearchQuery = ""
                                                        searchResult = null
                                                        isSearchingComedy = false
                                                    }
                                                },
                                                singleLine = true,
                                                textStyle = TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                                                cursorBrush = SolidColor(stageGold),
                                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                                keyboardActions = KeyboardActions(onSearch = { runComedySearch(searchQuery) }),
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                        if (searchQuery.isNotEmpty() || activeSearchQuery.isNotEmpty()) {
                                            Box(
                                                modifier = Modifier
                                                    .size(26.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.White.copy(alpha = 0.14f))
                                                    .clickable { runComedySearch("") },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                            }
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .height(46.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(if (searchQuery.isNotBlank()) stageGold else Color.White.copy(alpha = 0.12f))
                                        .clickable(enabled = searchQuery.isNotBlank()) { runComedySearch(searchQuery) }
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (isEn) "Search" else "חפש",
                                        color = if (searchQuery.isNotBlank()) Color.Black else Color.White.copy(alpha = 0.6f),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }

                            // Quick 1-tap Comedy Search Suggestions
                            val quickChips = if (isEn) SonifyComedyHub.quickSearchChipsEn else SonifyComedyHub.quickSearchChipsHe
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                items(quickChips, key = { "qchip_$it" }) { chip ->
                                    val isCurrentQ = activeSearchQuery.equals(chip, ignoreCase = true)
                                    Surface(
                                        color = if (isCurrentQ) stageMagenta.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.07f),
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, if (isCurrentQ) stageMagenta else Color.White.copy(alpha = 0.11f)),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .clickable { runComedySearch(chip) }
                                    ) {
                                        Text(
                                            text = chip,
                                            color = Color.White.copy(alpha = 0.90f),
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // ACTIVE COMEDY SEARCH RESULTS VIEW
                    if (activeSearchQuery.isNotBlank()) {
                        item(key = "cmd_search_hdr") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isEn) "Comedy results: \"$activeSearchQuery\"" else "תוצאות קומדיה: \"$activeSearchQuery\"",
                                        color = Color.White,
                                        fontSize = 16.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = if (isEn) "Back to Club" else "חזרה למועדון",
                                        color = stageGold,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(stageGold.copy(alpha = 0.15f))
                                            .clickable { runComedySearch("") }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }

                                val res = searchResult
                                val tabs = listOf(
                                    0 to (if (isEn) "All" else "הכל"),
                                    1 to (if (isEn) "Clips (${res?.clips?.size ?: 0})" else "קטעי סטנדאפ (${res?.clips?.size ?: 0})"),
                                    2 to (if (isEn) "Shows (${res?.shows?.size ?: 0})" else "מופעים ופודקאסטים (${res?.shows?.size ?: 0})")
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(tabs) { (tIdx, tLbl) ->
                                        val sel = searchFilterTab == tIdx
                                        Surface(
                                            color = if (sel) stageGold else Color.White.copy(alpha = 0.09f),
                                            shape = RoundedCornerShape(50),
                                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { searchFilterTab = tIdx }
                                        ) {
                                            Text(
                                                text = tLbl,
                                                color = if (sel) Color.Black else Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (isSearchingComedy) {
                            item(key = "cmd_search_loading") {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(color = stageGold)
                                    Text(
                                        text = if (isEn) "Searching stand-up, podcasts & clubs..." else "מחפש סטנדאפ, מערכונים ופודקאסטים...",
                                        color = Color.White.copy(alpha = 0.72f),
                                        fontSize = 12.5.sp
                                    )
                                }
                            }
                        } else {
                            val res = searchResult
                            val matchedComedians = res?.matchingComedians.orEmpty()
                            val matchedShows = res?.shows.orEmpty()
                            val matchedClips = res?.clips.orEmpty()

                            if (matchedComedians.isEmpty() && matchedShows.isEmpty() && matchedClips.isEmpty()) {
                                item(key = "cmd_search_empty") {
                                    Text(
                                        text = if (isEn) "No comedy matches found for \"$activeSearchQuery\"." else "לא נמצאו קטעי קומדיה עבור \"$activeSearchQuery\".",
                                        color = Color.White.copy(alpha = 0.65f),
                                        fontSize = 13.5.sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth().padding(28.dp)
                                    )
                                }
                            } else {
                                if (searchFilterTab == 0 && matchedComedians.isNotEmpty()) {
                                    item(key = "cmd_search_comedians") {
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 16.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            items(matchedComedians, key = { "scom_${it.id}" }) { com ->
                                                val comName = if (isEn) com.nameEn else com.nameHe
                                                val comTag = if (isEn) com.tagEn else com.tagHe
                                                Column(
                                                    modifier = Modifier
                                                        .width(86.dp)
                                                        .clickable {
                                                            val plId = SonifyComedyHub.getComedianPlaylistId(com)
                                                            openComedyShow(plId, comName, comTag, com.avatarUrl)
                                                        },
                                                    horizontalAlignment = Alignment.CenterHorizontally
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(72.dp)
                                                            .clip(CircleShape)
                                                            .border(2.dp, Color(com.accentHex), CircleShape)
                                                    ) {
                                                        ArtistPortraitCircle(comName, com.avatarUrl, size = 72.dp, targetSizePx = 160)
                                                    }
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(comName, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                        }
                                    }
                                }

                                if ((searchFilterTab == 0 || searchFilterTab == 2) && matchedShows.isNotEmpty()) {
                                    item(key = "cmd_search_shows") {
                                        ComedyShowShelf(
                                            title = if (isEn) "Comedy Podcasts & Shows" else "מופעים ופודקאסטים תואמים",
                                            shows = matchedShows,
                                            accent = stageMagenta,
                                            onOpenShow = { card -> openComedyShow(card.playlistId, card.title, card.subtitle, card.artworkUrl) }
                                        )
                                    }
                                }

                                if ((searchFilterTab == 0 || searchFilterTab == 1) && matchedClips.isNotEmpty()) {
                                    item(key = "cmd_search_clips_hdr") {
                                        Text(
                                            text = if (isEn) "Stand-Up & Sketch Clips" else "קטעי סטנדאפ ומערכונים",
                                            color = Color.White,
                                            fontSize = 17.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            modifier = Modifier.padding(horizontal = 16.dp)
                                        )
                                    }
                                    itemsIndexed(matchedClips, key = { idx, t -> "sc_${idx}_${t.id}" }) { _, trk ->
                                        Box(modifier = Modifier.padding(horizontal = 10.dp)) {
                                            TrackRowItem(
                                                track = trk,
                                                isOffline = trk.id in state.offlineTrackIds,
                                                isDownloading = trk.id in state.downloadingIds,
                                                downloadPct = state.downloadProgress[trk.id],
                                                isPlayingCurrent = state.currentTrack?.id == trk.id,
                                                isAudioPlaying = state.isPlaying,
                                                onClick = { playComedyTrackAndOpenStage(trk, matchedClips, activeSearchQuery) },
                                                onDownloadClick = { vm.downloadOffline(trk) },
                                                onMoreClick = { vm.openTrackOptions(trk) },
                                                isLiked = state.likedTracks.any { it.id == trk.id },
                                                onLikeClick = { vm.toggleLike(trk) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                    // 2. SUB-CATEGORY FILTER PILLS
                    item(key = "cmd_sub_tabs") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(SonifyComedyHub.subTabs) { idx, tab ->
                                val sel = selectedTabIndex == idx
                                Surface(
                                    color = if (sel) stageGold else Color.White.copy(alpha = 0.09f),
                                    shape = RoundedCornerShape(50),
                                    border = if (sel) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable { selectedTabIndex = idx }
                                ) {
                                    Text(
                                        text = if (isEn) tab.labelEn else tab.labelHe,
                                        color = if (sel) Color.Black else Color.White,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 3. LIVE STREAMED STAGE JOKE CARD ("בדיחת הבמה" ממקורות בדיחות ידועים)
                    item(key = "cmd_joke_card") {
                        val currentJoke = liveJokes.getOrNull(jokeIndex)
                        val hasTwoParts = currentJoke != null && currentJoke.punchline.isNotBlank()
                        Surface(
                            color = Color.White.copy(alpha = 0.06f),
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, stageMagenta.copy(alpha = 0.42f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .animateContentSize()
                                .clickable {
                                    if (hasTwoParts) {
                                        revealPunchline = !revealPunchline
                                        if (revealPunchline) ComedyClubSoundboardEngine.playSfx(context, ComedySfxType.BADUM_TSS)
                                    }
                                }
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.AutoAwesome, null, tint = stageGold, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = if (isEn) "Live Joke" else "בדיחה חיה",
                                            color = stageGold,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                        if (currentJoke != null && currentJoke.sourceName.isNotBlank()) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color.White.copy(alpha = 0.10f))
                                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = currentJoke.sourceName,
                                                    color = Color.White.copy(alpha = 0.80f),
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (hasTwoParts) {
                                            Text(
                                                text = if (revealPunchline) (if (isEn) "Hide" else "הסתר") else (if (isEn) "Punchline!" else "גלה פאנץ'!"),
                                                color = stageMagenta,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(stageMagenta.copy(alpha = 0.16f))
                                                    .clickable {
                                                        revealPunchline = !revealPunchline
                                                        if (revealPunchline) ComedyClubSoundboardEngine.playSfx(context, ComedySfxType.BADUM_TSS)
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                        Text(
                                            text = if (isLoadingJokes) "..." else (if (isEn) "Next Joke" else "עוד בדיחה"),
                                            color = Color.White,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(Color.White.copy(alpha = 0.13f))
                                                .clickable(enabled = !isLoadingJokes) { advanceToNextLiveJoke() }
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                if (isLoadingJokes && currentJoke == null) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(vertical = 6.dp)
                                    ) {
                                        CircularProgressIndicator(color = stageGold, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = if (isEn) "Streaming fresh jokes from JokeAPI & DadJokes..." else "מזרים בדיחות בעברית מאתר הבדיחות, יויו ובא-במייל...",
                                            color = Color.White.copy(alpha = 0.72f),
                                            fontSize = 12.sp
                                        )
                                    }
                                } else if (currentJoke != null) {
                                    Text(
                                        text = currentJoke.setup,
                                        color = Color.White,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        lineHeight = 19.sp
                                    )
                                    if (hasTwoParts && revealPunchline) {
                                        Text(
                                            text = currentJoke.punchline,
                                            color = stageGold,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            lineHeight = 19.sp
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .clickable {
                                                    val fullJoke = if (currentJoke.punchline.isNotBlank()) {
                                                        "${currentJoke.setup}\n${currentJoke.punchline}"
                                                    } else currentJoke.setup
                                                    runCatching {
                                                        context.startActivity(
                                                            Intent.createChooser(
                                                                Intent(Intent.ACTION_SEND).apply {
                                                                    type = "text/plain"
                                                                    putExtra(Intent.EXTRA_TEXT, "$fullJoke\n\n— ${currentJoke.sourceName} via OmniBeat")
                                                                },
                                                                if (isEn) "Share Joke" else "שתף בדיחה"
                                                            )
                                                        )
                                                    }
                                                }
                                                .padding(horizontal = 8.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Rounded.Share, null, tint = Color.White.copy(alpha = 0.62f), modifier = Modifier.size(13.dp))
                                            Text(if (isEn) "Share" else "שתף בדיחה", color = Color.White.copy(alpha = 0.62f), fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. FEATURED COMEDIANS SPOTLIGHT CAROUSEL
                    val spotlights = data?.spotlights.orEmpty()
                    if (spotlights.isNotEmpty()) {
                        item(key = "cmd_comedians_row") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = if (isEn) "Headliners on Stage" else "סטנדאפיסטים וכוכבים על הבמה",
                                    color = Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(spotlights, key = { "com_${it.id}" }) { com ->
                                        val comName = if (isEn) com.nameEn else com.nameHe
                                        val comTag = if (isEn) com.tagEn else com.tagHe
                                        Column(
                                            modifier = Modifier
                                                .width(88.dp)
                                                .clickable {
                                                    val plId = SonifyComedyHub.getComedianPlaylistId(com)
                                                    openComedyShow(plId, comName, comTag, com.avatarUrl)
                                                },
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(78.dp)
                                                    .clip(CircleShape)
                                                    .border(2.dp, Color(com.accentHex), CircleShape)
                                            ) {
                                                ArtistPortraitCircle(
                                                    artistName = comName,
                                                    portraitUrl = com.avatarUrl,
                                                    size = 78.dp,
                                                    targetSizePx = 180
                                                )
                                            }
                                            Spacer(Modifier.height(5.dp))
                                            Text(comName, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(comTag, color = Color(com.accentHex), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isLoadingHub && data == null) {
                        item(key = "cmd_hub_loading") {
                            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = stageGold)
                            }
                        }
                    }

                    // 5. ISRAELI STAND-UP & SKETCHES SHELF
                    val ilShows = data?.israeliStandupShows.orEmpty()
                    if (ilShows.isNotEmpty()) {
                        item(key = "cmd_shelf_il") {
                            ComedyShowShelf(
                                title = if (isEn) "Israeli Stand-Up & Satire Sets" else "סטנדאפ ומערכונים ישראליים נבחרים",
                                shows = ilShows,
                                accent = stageGold,
                                onOpenShow = { card -> openComedyShow(card.playlistId, card.title, card.subtitle, card.artworkUrl) }
                            )
                        }
                    }

                    // 6. APPLE COMEDY PODCASTS (DIRECT RSS MP3)
                    val rssPods = data?.comedyPodcastsRss.orEmpty()
                    if (rssPods.isNotEmpty()) {
                        item(key = "cmd_shelf_rss") {
                            ComedyShowShelf(
                                title = if (isEn) "Top Comedy Podcasts (Direct RSS)" else "פודקאסטים מצחיקים מובילים • Apple Comedy (RSS)",
                                shows = rssPods,
                                accent = stageMagenta,
                                onOpenShow = { card -> openComedyShow(card.playlistId, card.title, card.subtitle, card.artworkUrl) }
                            )
                        }
                    }

                    // 7. GLOBAL COMEDY CLUBS (COMEDY CENTRAL / DRY BAR / LAUGH FACTORY)
                    val globalClubs = data?.globalClubShows.orEmpty()
                    if (globalClubs.isNotEmpty()) {
                        item(key = "cmd_shelf_global") {
                            ComedyShowShelf(
                                title = if (isEn) "Famous Comedy Clubs (Comedy Central / Dry Bar)" else "מועדוני קומדיה עולמיים (Comedy Central / Dry Bar)",
                                shows = globalClubs,
                                accent = Color(0xFF38BDF8),
                                onOpenShow = { card -> openComedyShow(card.playlistId, card.title, card.subtitle, card.artworkUrl) }
                            )
                        }
                    }

                    // 8. ARCHIVE.ORG CLASSIC COMEDY RADIO
                    val classics = data?.archiveClassics.orEmpty()
                    if (classics.isNotEmpty()) {
                        item(key = "cmd_shelf_archive") {
                            ComedyShowShelf(
                                title = if (isEn) "Classic Comedy & Radio Archives (Archive.org)" else "קלאסיקות קומדיה ורדיו (Archive.org)",
                                shows = classics,
                                accent = omniBeatGlassSafeColor(Color(0xFF4ADE80)),
                                onOpenShow = { card -> openComedyShow(card.playlistId, card.title, card.subtitle, card.artworkUrl) }
                            )
                        }
                    }

                    // 9. FEATURED PLAY-NOW COMEDY CLIPS
                    val clips = data?.featuredClips.orEmpty()
                    if (clips.isNotEmpty()) {
                        item(key = "cmd_clips_hdr") {
                            Text(
                                text = if (isEn) "Hot Stand-Up Clips • Tap to Laugh" else "קטעי סטנדאפ וקומדיה חמים • לחץ להפעלה",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                        itemsIndexed(clips, key = { idx, t -> "cmdclip_${idx}_${t.id}" }) { _, trk ->
                            Box(modifier = Modifier.padding(horizontal = 10.dp)) {
                                TrackRowItem(
                                    track = trk,
                                    isOffline = trk.id in state.offlineTrackIds,
                                    isDownloading = trk.id in state.downloadingIds,
                                    downloadPct = state.downloadProgress[trk.id],
                                    isPlayingCurrent = state.currentTrack?.id == trk.id,
                                    isAudioPlaying = state.isPlaying,
                                    onClick = { playComedyTrackAndOpenStage(trk, clips) },
                                    onDownloadClick = { vm.downloadOffline(trk) },
                                    onMoreClick = { vm.openTrackOptions(trk) },
                                    isLiked = state.likedTracks.any { it.id == trk.id },
                                    onLikeClick = { vm.toggleLike(trk) }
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

@Composable
private fun ComedyShowShelf(
    title: String,
    shows: List<ComedyShowCard>,
    accent: Color,
    onOpenShow: (ComedyShowCard) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 17.5.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(shows, key = { "cshow_${it.playlistId}" }) { card ->
                Surface(
                    color = Color.White.copy(alpha = 0.06f),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                    modifier = Modifier
                        .width(158.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onOpenShow(card) }
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Box(modifier = Modifier.size(142.dp).clip(RoundedCornerShape(13.dp))) {
                            ArtworkImage(card.artworkUrl, card.title, Modifier.fillMaxSize(), targetSizePx = 260)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .border(0.8.dp, accent.copy(alpha = 0.75f), RoundedCornerShape(50))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(card.sourceTag, color = accent, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                            }
                        }
                        Spacer(Modifier.height(7.dp))
                        Text(card.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
                        Spacer(Modifier.height(2.dp))
                        Text(card.subtitle, color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

// =========================================================================
// 6. SPECIAL COMEDY STAGE NOW PLAYING SCREEN (ALL SYSTEMS WORKING!)
// =========================================================================
@Composable
fun ComedyNowPlayingScreen(
    vm: AppViewModel,
    state: UiState,
    track: Track,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isEn = state.strings.isEn
    val session by ComedySessionStore.state.collectAsState()

    val loadingSfxSet by ComedyClubSoundboardEngine.loadingSfx.collectAsState()
    val readySfxSet by ComedyClubSoundboardEngine.readySfx.collectAsState()

    LaunchedEffect(Unit) {
        ComedySessionStore.ensureLoaded(context)
        ComedyClubSoundboardEngine.prewarmAll(context)
    }

    val comedyMeta = remember(track.id) { SonifyComedyHub.getTrackMeta(track.id) }
    val isDirectAudioOnly = SonifyComedyHub.isDirectComedyTrack(track)
    val canWatchVideo = !isDirectAudioOnly && track.source == StreamSource.YOUTUBE && !state.settings.offlineMode

    var activeTab by remember { mutableIntStateOf(0) } // 0 = Soundboard & Laughs, 1 = Punchlines, 2 = Lineup Queue
    var customPunchlineNote by remember { mutableStateOf("") }
    var lastPlayedSfx by remember { mutableStateOf<ComedySfxType?>(null) }

    val durMs = state.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)
    var draggingSlider by remember(track.id) { mutableStateOf(false) }
    var sliderDragMs by remember(track.id) { mutableFloatStateOf(state.positionMs.toFloat()) }
    val displayPosMs = if (draggingSlider) sliderDragMs.toLong() else state.positionMs.coerceIn(0L, durMs)

    val isLiked = state.likedTracks.any { it.id == track.id }
    val isOffline = track.id in state.offlineTrackIds || track.source == StreamSource.LOCAL
    val isDownloading = track.id in state.downloadingIds
    val downloadPct = state.downloadProgress[track.id]
    val trackLaughCount = session.trackLaughs[track.id] ?: 0

    val stageGold = Color(0xFFF59E0B)
    val stageMagenta = Color(0xFFEC4899)
    val glowScale by rememberInfiniteTransition(label = "cmd_glow").animateFloat(
        initialValue = 0.988f,
        targetValue = 1.018f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), ComposeRepeatMode.Reverse),
        label = "cmd_art_scale"
    )

    val bgBrush = remember {
        Brush.verticalGradient(
            listOf(
                Color(0xFF341033),
                Color(0xFF190B21),
                Color(0xFF0A070F)
            )
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0A070F)) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. TOP COMEDY STAGE HEADER
            item(key = "cmd_np_top") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.11f))
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Color.White, modifier = Modifier.size(26.dp))
                    }

                    Surface(
                        color = stageMagenta.copy(alpha = 0.20f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, stageGold.copy(alpha = 0.65f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Mic, null, tint = stageGold, modifier = Modifier.size(15.dp))
                            Text(
                                text = comedyMeta?.sourceBadge ?: if (isEn) "COMEDY STAGE" else "במת הקומדיה",
                                color = Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            color = Color.White.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { ComedyClubController.openStandardPlayerOnce(vm) }
                        ) {
                            Text(
                                text = if (isEn) "Standard" else "נגן רגיל",
                                color = Color.White.copy(alpha = 0.90f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                        IconButton(
                            onClick = { vm.openTrackOptions(track) },
                            modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                        ) {
                            Icon(Icons.Rounded.MoreVert, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }

            // 2. SPOTLIGHT STAGE ARTWORK + QUICK ACTION CHIPS
            item(key = "cmd_np_hero") {
                Surface(
                    color = Color.White.copy(alpha = 0.06f),
                    shape = RoundedCornerShape(26.dp),
                    border = BorderStroke(1.dp, stageGold.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(96.dp)
                                    .scale(if (state.isPlaying && !state.isBusyLoading) glowScale else 1f)
                                    .clip(RoundedCornerShape(20.dp))
                                    .border(2.dp, Brush.linearGradient(listOf(stageGold, stageMagenta)), RoundedCornerShape(20.dp))
                            ) {
                                ArtworkImage(
                                    url = track.artworkUrl,
                                    contentDescription = track.title,
                                    trackId = track.id,
                                    targetSizePx = 320,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(stageGold.copy(alpha = 0.22f))
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = if (isEn) (comedyMeta?.comedyStyleEn ?: "Stand-Up") else (comedyMeta?.comedyStyleHe ?: "סטנדאפ"),
                                        color = stageGold,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                                Text(
                                    text = track.title,
                                    color = Color.White,
                                    fontSize = 17.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    lineHeight = 22.sp
                                )
                                Text(
                                    text = track.artist,
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Action Chips Row
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Laugh Reaction + Instant Punchline Pin!
                            item(key = "cchip_laugh") {
                                Surface(
                                    color = stageMagenta.copy(alpha = 0.26f),
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, stageMagenta),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable {
                                            ComedySessionStore.recordLaughAndBookmark(context, track, state.positionMs)
                                            ComedyClubSoundboardEngine.playSfx(context, ComedySfxType.LAUGH)
                                            vm.notifyStatus(
                                                if (isEn) "Punchline bookmarked at ${formatComedyMs(state.positionMs)}!"
                                                else "רגע קורע נשמר ב-${formatComedyMs(state.positionMs)}!"
                                            )
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(Icons.Rounded.BookmarkAdded, null, tint = stageGold, modifier = Modifier.size(15.dp))
                                        Text(
                                            text = if (isEn) "Funny! ($trackLaughCount)" else "קרע אותי! ($trackLaughCount)",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                            }

                            // Watch Stand-Up Video toggle (switches to Standard player in Video Mode seamlessly!)
                            if (canWatchVideo) {
                                item(key = "cchip_vid") {
                                    Surface(
                                        color = if (state.isVideoMode) stageGold.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.10f),
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .clickable {
                                                if (!state.isVideoMode) vm.toggleVideoClipMode()
                                                ComedyClubController.openStandardPlayerOnce(vm)
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Icon(Icons.Rounded.OndemandVideo, null, tint = stageGold, modifier = Modifier.size(15.dp))
                                            Text(
                                                text = if (isEn) "Watch Clip" else "צפה בקליפ",
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }

                            // Like
                            item(key = "cchip_like") {
                                Surface(
                                    color = if (isLiked) omniBeatGlassSafeColor(Color(0xFF1DB954)).copy(alpha = 0.24f) else Color.White.copy(alpha = 0.10f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { vm.toggleLike(track) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                            null,
                                            tint = if (isLiked) omniBeatGlassSafeColor(Color(0xFF4ADE80)) else Color.White,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(if (isLiked) (if (isEn) "Liked" else "אהוב") else (if (isEn) "Like" else "אהבתי"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            // Download Offline
                            item(key = "cchip_dl") {
                                Surface(
                                    color = if (isOffline) omniBeatGlassSafeColor(Color(0xFF10B981)).copy(alpha = 0.24f) else Color.White.copy(alpha = 0.10f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                        if (track.source != StreamSource.LOCAL) vm.downloadOffline(track)
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        if (isDownloading) {
                                            CircularProgressIndicator(color = stageGold, strokeWidth = 2.dp, modifier = Modifier.size(13.dp))
                                        } else {
                                            Icon(
                                                if (isOffline) Icons.Rounded.DownloadDone else Icons.Rounded.DownloadForOffline,
                                                null,
                                                tint = if (isOffline) omniBeatGlassSafeColor(Color(0xFF4ADE80)) else Color.White,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                        Text(
                                            text = when {
                                                isDownloading -> "${downloadPct ?: 0}%"
                                                isOffline -> if (isEn) "Offline" else "באופליין"
                                                else -> if (isEn) "Download" else "הורד"
                                            },
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            // Sleep Timer Quick Cycle (great for falling asleep to comedy podcasts!)
                            item(key = "cchip_sleep") {
                                val sleepActive = state.sleepMinutesLeft != null || state.sleepEndOfTrack
                                Surface(
                                    color = if (sleepActive) Color(0xFF38BDF8).copy(alpha = 0.24f) else Color.White.copy(alpha = 0.10f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                        when {
                                            state.sleepEndOfTrack -> vm.setSleepTimer(0)
                                            state.sleepMinutesLeft == null -> vm.setSleepTimer(15)
                                            state.sleepMinutesLeft == 15 -> vm.setSleepTimer(30)
                                            state.sleepMinutesLeft == 30 -> vm.setSleepEndOfTrack()
                                            else -> vm.setSleepTimer(0)
                                        }
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(Icons.Rounded.Timer, null, tint = if (sleepActive) Color(0xFF38BDF8) else Color.White, modifier = Modifier.size(15.dp))
                                        Text(
                                            text = when {
                                                state.sleepEndOfTrack -> if (isEn) "End of Clip" else "בסוף הקטע"
                                                state.sleepMinutesLeft != null -> "${state.sleepMinutesLeft}m"
                                                else -> if (isEn) "Sleep" else "טיימר"
                                            },
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            // Share Current Funny Timestamp
                            item(key = "cchip_share") {
                                Surface(
                                    color = Color.White.copy(alpha = 0.10f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                        val link = SonifyShareLinks.trackUrl(track, state.positionMs)
                                        val txt = if (isEn) {
                                            "Listen to this hilarious moment in ${track.title} (${formatComedyMs(state.positionMs)}):\n$link"
                                        } else {
                                            "שמע את הקטע הקורע הזה ב-\"${track.title}\" (${formatComedyMs(state.positionMs)}):\n$link"
                                        }
                                        runCatching {
                                            context.startActivity(
                                                Intent.createChooser(
                                                    Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(Intent.EXTRA_TEXT, txt)
                                                    },
                                                    if (isEn) "Share Funny Moment" else "שתף קטע מצחיק"
                                                )
                                            )
                                        }
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(Icons.Rounded.Share, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                        Text(if (isEn) "Share Joke" else "שתף רגע", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. SCRUBBER + THEATER TRANSPORT + VOICE CLARITY & SPEED
            item(key = "cmd_np_controls") {
                Surface(
                    color = Color.White.copy(alpha = 0.06f),
                    shape = RoundedCornerShape(26.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column {
                            Slider(
                                value = displayPosMs.toFloat().coerceIn(0f, durMs.toFloat()),
                                onValueChange = {
                                    draggingSlider = true
                                    sliderDragMs = it
                                },
                                onValueChangeFinished = {
                                    draggingSlider = false
                                    vm.seekTo(sliderDragMs.toLong())
                                },
                                valueRange = 0f..durMs.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = stageGold,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                                )
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(formatComedyMs(displayPosMs), color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                if (state.isBusyLoading) {
                                    Text(if (isEn) "Loading show..." else "טוען מופע...", color = stageGold, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(formatComedyMs(durMs), color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        // Main Transport Controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { vm.cycleShuffleMode() },
                                modifier = Modifier.size(44.dp).clip(CircleShape).background(if (state.shuffleEnabled) stageGold.copy(alpha = 0.22f) else Color.Transparent)
                            ) {
                                Icon(Icons.Rounded.Shuffle, null, tint = if (state.shuffleEnabled) stageGold else Color.White.copy(alpha = 0.65f), modifier = Modifier.size(22.dp))
                            }

                            IconButton(
                                onClick = { vm.skipPrevious() },
                                modifier = Modifier.size(54.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                            ) {
                                Icon(Icons.Rounded.SkipPrevious, null, tint = Color.White, modifier = Modifier.size(32.dp))
                            }

                            Box(
                                modifier = Modifier
                                    .size(74.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(stageGold, stageMagenta)))
                                    .clickable { vm.togglePlayPause() },
                                contentAlignment = Alignment.Center
                            ) {
                                if (state.isBusyLoading) {
                                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                                } else {
                                    Icon(
                                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        null,
                                        tint = Color.White,
                                        modifier = Modifier.size(40.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = { vm.skipNext() },
                                modifier = Modifier.size(54.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                            ) {
                                Icon(Icons.Rounded.SkipNext, null, tint = Color.White, modifier = Modifier.size(32.dp))
                            }

                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(if (state.repeatMode != RepeatMode.OFF) stageGold.copy(alpha = 0.22f) else Color.Transparent)
                                    .clickable { vm.cycleRepeatMode() },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.Rounded.Sync, null, tint = if (state.repeatMode != RepeatMode.OFF) stageGold else Color.White.copy(alpha = 0.65f), modifier = Modifier.size(21.dp))
                                    if (state.repeatMode == RepeatMode.ONE) {
                                        Text("1", color = stageGold, fontSize = 9.sp, fontWeight = FontWeight.Black)
                                    }
                                }
                            }
                        }

                        // Comedy Quick Strip: Missed Joke (-10s), Skip Intro (+30s), Voice Clarity EQ, Refresh Stream
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ComedyControlPill(
                                icon = Icons.Rounded.Replay10,
                                label = if (isEn) "-10s Joke" else "-10ש' בדיחה",
                                active = false,
                                accent = stageGold,
                                modifier = Modifier.weight(1.1f),
                                onClick = { vm.skipByDelta(-10_000L) }
                            )
                            ComedyControlPill(
                                icon = Icons.Rounded.Forward30,
                                label = "+30s",
                                active = false,
                                accent = stageGold,
                                modifier = Modifier.weight(0.85f),
                                onClick = { vm.skipByDelta(30_000L) }
                            )
                            ComedyControlPill(
                                icon = Icons.Rounded.Mic,
                                label = if (isEn) "Clear Voice" else "קול ברור",
                                active = session.voiceClarityOn,
                                accent = stageGold,
                                modifier = Modifier.weight(1.15f),
                                onClick = { ComedySessionStore.toggleVoiceClarityEq(vm, isEn) }
                            )
                            ComedyControlPill(
                                icon = Icons.Rounded.Refresh,
                                label = if (isEn) "Reload" else "רענן",
                                active = false,
                                accent = stageMagenta,
                                modifier = Modifier.weight(0.85f),
                                onClick = { vm.forceReloadCurrentStreamAtPosition(silent = false) }
                            )
                        }

                        // Comedy Podcast / Stand-Up Playback Speed Bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isEn) "Speed:" else "מהירות:",
                                color = Color.White.copy(alpha = 0.68f),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            listOf(0.85f, 1.0f, 1.15f, 1.25f, 1.5f).forEach { spd ->
                                val sel = abs(state.settings.playbackSpeed - spd) < 0.03f
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (sel) stageGold else Color.White.copy(alpha = 0.09f))
                                        .clickable {
                                            vm.updateSettings(state.settings.copy(playbackSpeed = spd))
                                            vm.notifyStatus(if (isEn) "Playback speed: ${spd}x" else "מהירות השמעה: ${spd}x")
                                        }
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${spd}x",
                                        color = if (sel) Color.Black else Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. 3-TAB COMEDY DECK SWITCHER
            item(key = "cmd_np_tabs") {
                val trackBookmarksCount = session.bookmarks.count { it.trackId == track.id }
                val tabs = listOf(
                    Triple(0, Icons.Rounded.GraphicEq, if (isEn) "Soundboard" else "סאונדבורד קהל"),
                    Triple(1, Icons.Rounded.BookmarkAdded, if (isEn) "Funny ($trackBookmarksCount)" else "רגעים ($trackBookmarksCount)"),
                    Triple(2, Icons.Rounded.QueueMusic, if (isEn) "Lineup (${state.queue.size})" else "מופע (${state.queue.size})")
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    tabs.forEach { (idx, icon, label) ->
                        val sel = activeTab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (sel) stageGold else Color.Transparent)
                                .clickable { activeTab = idx }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(icon, null, tint = if (sel) Color.Black else Color.White, modifier = Modifier.size(15.dp))
                                Text(label, color = if (sel) Color.Black else Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // 5. DECK CONTENT
            when (activeTab) {
                0 -> {
                    item(key = "cmd_deck_sfx") {
                        Surface(
                            color = Color.White.copy(alpha = 0.06f),
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = if (isEn) "Live Comedy Soundboard (Real SFX)" else "סאונדבורד קהל חי (אפקטים מוקלטים)",
                                            color = Color.White,
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                        Text(
                                            text = if (isEn) "Total laughs logged: ${session.totalLaughs}" else "סה״כ צחוקים שנשמרו: ${session.totalLaughs}",
                                            color = stageGold,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            ComedySessionStore.recordLaughAndBookmark(context, track, state.positionMs)
                                            ComedyClubSoundboardEngine.playSfx(context, ComedySfxType.APPLAUSE)
                                            vm.notifyStatus(if (isEn) "Saved laugh at ${formatComedyMs(state.positionMs)}!" else "נשמר רגע מצחיק ב-${formatComedyMs(state.positionMs)}!")
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = stageMagenta, contentColor = Color.White),
                                        shape = RoundedCornerShape(50),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.height(36.dp)
                                    ) {
                                        Text(if (isEn) "+1 Laugh" else "+1 קרע אותי", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                }

                                // 2x3 Grid of Real Studio-Recorded Comedy SFX Buttons
                                ComedySfxType.entries.chunked(2).forEach { pair ->
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        pair.forEach { sfx ->
                                            val col = Color(sfx.accentHex)
                                            val isLast = lastPlayedSfx == sfx
                                            val isLoadingThis = sfx in loadingSfxSet
                                            val isCachedReady = sfx in readySfxSet
                                            Surface(
                                                color = col.copy(alpha = if (isLast) 0.30f else 0.16f),
                                                shape = RoundedCornerShape(16.dp),
                                                border = BorderStroke(1.dp, col.copy(alpha = if (isLast) 0.95f else 0.55f)),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(58.dp)
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .clickable {
                                                        lastPlayedSfx = sfx
                                                        ComedyClubSoundboardEngine.playSfx(context, sfx) { err ->
                                                            vm.notifyStatus(err)
                                                        }
                                                    }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = if (isEn) sfx.labelEn else sfx.labelHe,
                                                            color = Color.White,
                                                            fontSize = 12.5.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = if (isCachedReady) "${sfx.badgeHe} • HD" else sfx.badgeHe,
                                                            color = col,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                    if (isLoadingThis) {
                                                        CircularProgressIndicator(color = col, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                                    } else {
                                                        Icon(Icons.Rounded.PlayArrow, null, tint = col, modifier = Modifier.size(20.dp))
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

                1 -> {
                    item(key = "cmd_deck_pin_input") {
                        Surface(
                            color = Color.White.copy(alpha = 0.06f),
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = if (isEn) "Save Punchline at ${formatComedyMs(state.positionMs)}" else "שמור פאנץ' ב-${formatComedyMs(state.positionMs)}",
                                    color = stageGold,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = customPunchlineNote,
                                        onValueChange = { customPunchlineNote = it },
                                        placeholder = { Text(if (isEn) "e.g. Best crowd joke..." else "למשל: בדיחה על הטיסה...", fontSize = 12.sp) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        onClick = {
                                            ComedySessionStore.recordLaughAndBookmark(context, track, state.positionMs, customPunchlineNote)
                                            customPunchlineNote = ""
                                            vm.notifyStatus(if (isEn) "Punchline saved!" else "הפאנץ' נשמר!")
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = stageGold, contentColor = Color.Black),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.height(52.dp)
                                    ) {
                                        Icon(Icons.Rounded.BookmarkAdd, null, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }

                    val trackPins = session.bookmarks.filter { it.trackId == track.id }
                    val shownPins = trackPins.ifEmpty { session.bookmarks.take(10) }
                    if (shownPins.isEmpty()) {
                        item(key = "cmd_pins_empty") {
                            Text(
                                text = if (isEn) "Tap 'Funny!' whenever a joke hits — we'll save the exact second so you can replay or share it!" else "לחץ על 'קרע אותי!' בכל רגע מצחיק — נשמור את השנייה המדויקת כדי שתוכל לחזור אליה או לשתף!",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 12.5.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(18.dp)
                            )
                        }
                    } else {
                        items(shownPins, key = { it.id }) { pin ->
                            val isThisTrack = pin.trackId == track.id
                            Surface(
                                color = Color.White.copy(alpha = 0.06f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        if (isThisTrack) {
                                            vm.seekTo(pin.positionMs)
                                            if (!state.isPlaying) vm.setPlayingExplicit(true)
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(stageGold.copy(alpha = 0.22f))
                                            .padding(horizontal = 9.dp, vertical = 6.dp)
                                    ) {
                                        Text(formatComedyMs(pin.positionMs), color = stageGold, fontSize = 12.sp, fontWeight = FontWeight.Black)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = pin.note.ifBlank { if (isEn) "Hilarious Punchline" else "רגע קורע מצחוק" },
                                            color = Color.White,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text("${pin.comedian} • ${pin.trackTitle}", color = Color.White.copy(alpha = 0.62f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    IconButton(
                                        onClick = { ComedySessionStore.deleteBookmark(context, pin.id) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    item(key = "cmd_q_hdr") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(if (isEn) "Comedy Show Lineup" else "ליינאפ המופע", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                            OutlinedButton(
                                onClick = { vm.shuffleUpcomingQueue() },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, stageGold.copy(alpha = 0.7f)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.Shuffle, null, tint = stageGold, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(if (isEn) "Shuffle Lineup" else "ערבב מופע", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    itemsIndexed(state.queue, key = { idx, t -> "cmdq_${idx}_${t.id}" }) { idx, qTrack ->
                        val isCur = qTrack.id == track.id && idx == state.currentIndex
                        Surface(
                            color = if (isCur) stageGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                            shape = RoundedCornerShape(14.dp),
                            border = if (isCur) BorderStroke(1.dp, stageGold) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { vm.playTrack(qTrack, state.queue, autoPlay = true) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ArtworkImage(qTrack.artworkUrl, qTrack.title, Modifier.size(44.dp), trackId = qTrack.id, targetSizePx = 128)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(qTrack.title, color = if (isCur) stageGold else Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(qTrack.artist, color = Color.White.copy(alpha = 0.68f), fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (!isCur) {
                                    IconButton(onClick = { vm.removeFromQueue(idx) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(18.dp))
                                    }
                                } else {
                                    Icon(Icons.Rounded.Mic, null, tint = stageGold, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(22.dp)) }
        }
    }
}

@Composable
private fun ComedyControlPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = if (active) accent else Color.White.copy(alpha = 0.10f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, null, tint = if (active) Color.Black else Color.White, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, color = if (active) Color.Black else Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun formatComedyMs(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(sec / 60L, sec % 60L)
}

// OmniBeat — Every Sound. One Place.
