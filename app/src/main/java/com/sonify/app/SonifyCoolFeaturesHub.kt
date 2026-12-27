package com.sonify.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode as ComposeRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// =========================================================================
// SONIFY POWER LAB — CONTROLLER & NAVIGATION BRIDGE
// =========================================================================
enum class CoolLabTool(
    val titleHe: String,
    val titleEn: String,
    val subtitleHe: String,
    val subtitleEn: String,
    val icon: ImageVector,
    val gradStart: Long,
    val gradEnd: Long
) {
    WORKOUT_COACH(
        titleHe = "מאמן אימון מוזיקלי",
        titleEn = "Workout Beat Coach",
        subtitleHe = "HIIT / Tabata / שכיבות סמיכה מסונכרן למוזיקה + מונה חזרות",
        subtitleEn = "HIIT / Tabata / Strength synced to music + Rep Counter",
        icon = Icons.Rounded.Timer,
        gradStart = 0xFFF97316,
        gradEnd = 0xFFDC2626
    ),
    FOCUS_MIXER(
        titleHe = "מיקסר רעש וריכוז",
        titleEn = "Focus Soundscape",
        subtitleHe = "גשם, רעש חום, גלים ובינאורל 40Hz חיים ברקע מעל המוזיקה",
        subtitleEn = "Live Rain, Brown Noise, Waves & 40Hz Binaural over music",
        icon = Icons.Rounded.GraphicEq,
        gradStart = 0xFF06B6D4,
        gradEnd = 0xFF2563EB
    ),
    GUESS_SONG(
        titleHe = "זהה את השיר שלך",
        titleEn = "Guess Your Song",
        subtitleHe = "טריוויה מוזיקלית חיה מתוך השירים והפלייליסטים שלך",
        subtitleEn = "Live audio trivia straight from your own library",
        icon = Icons.Rounded.SportsEsports,
        gradStart = 0xFF10B981,
        gradEnd = 0xFF047857
    ),
    BPM_MATCHER(
        titleHe = "מד BPM והתאמת קצב",
        titleEn = "Live BPM & Tempo",
        subtitleHe = "מדידת קצב בהקשה + סינכרון מהירות שיר לריצה / Nightcore",
        subtitleEn = "Tap-to-measure BPM + lock song tempo or Nightcore vibe",
        icon = Icons.Rounded.Bolt,
        gradStart = 0xFF8B5CF6,
        gradEnd = 0xFF6D28D9
    ),
    QUOTE_CARDS(
        titleHe = "יוצר כרטיסיות ציטוט",
        titleEn = "Quote Card Studio",
        subtitleHe = "עיצוב ושיתוף כרטיסיית מילים מעוצבת (PNG) לסטורי ולוואטסאפ",
        subtitleEn = "Design & share high-res lyric quote cards as PNG",
        icon = Icons.Rounded.Palette,
        gradStart = 0xFFEC4899,
        gradEnd = 0xFFBE185D
    ),
    DRIVE_MODE(
        titleHe = "מצב נהיגה (כפתורי ענק)",
        titleEn = "Drive Mode HUD",
        subtitleHe = "כפתורי שליטה ענקיים, שעון חי והשארת מסך דולק ללא הסחות",
        subtitleEn = "Giant distraction-free controls, live clock & keep-awake screen",
        icon = Icons.Rounded.DirectionsCar,
        gradStart = 0xFF0EA5E9,
        gradEnd = 0xFF0369A1
    ),
    STUDY_POMODORO(
        titleHe = "טיימר לימודים פומודורו",
        titleEn = "Study Pomodoro + Audio",
        subtitleHe = "25/5 או 45/10 עם הפעלה אוטומטית של רעש חום / פלייליסט ריכוז",
        subtitleEn = "25/5 or 45/10 study blocks with automatic focus audio & breaks",
        icon = Icons.Rounded.AccessTime,
        gradStart = 0xFF14B8A6,
        gradEnd = 0xFF0F766E
    ),
    TIMESTAMP_NOTES(
        titleHe = "סימניות והערות זמן",
        titleEn = "Timestamp Bookmarks",
        subtitleHe = "שמירת רגעים מדויקים + הערות בשירים ופודקאסטים וקפיצה מיידית",
        subtitleEn = "Save exact moments & study notes in songs or podcasts",
        icon = Icons.Rounded.BookmarkAdded,
        gradStart = 0xFF6366F1,
        gradEnd = 0xFF4338CA
    ),
    AUDIO_TEST_LAB(
        titleHe = "בודק אוזניות וניקוי רמקול",
        titleEn = "Headphone & Speaker Lab",
        subtitleHe = "בדיקת שמאל/ימין, סריקת באס ותדרים + פולס 165Hz להוצאת מים",
        subtitleEn = "L/R stereo balance, sub-bass sweep & 165Hz speaker water eject",
        icon = Icons.Rounded.Headphones,
        gradStart = 0xFFF59E0B,
        gradEnd = 0xFFB45309
    ),
    LIBRARY_ANALYZER(
        titleHe = "מנתח ספרייה ומיקסים חכמים",
        titleEn = "Library Insights & Mixes",
        subtitleHe = "סטטיסטיקות, ניקוי הורדות כבדות + מיקס שירים ששכחת ואופליין",
        subtitleEn = "Top artists, storage cleaner & 1-tap Forgotten Gems / Offline mixes",
        icon = Icons.Rounded.AutoAwesome,
        gradStart = 0xFF22C55E,
        gradEnd = 0xFF15803D
    )
}

object SonifyCoolLabController {
    private val _isOpen = MutableStateFlow(false)
    val isOpen: StateFlow<Boolean> = _isOpen.asStateFlow()

    private val _selectedTool = MutableStateFlow<CoolLabTool?>(null)
    val selectedTool: StateFlow<CoolLabTool?> = _selectedTool.asStateFlow()

    private val _seedTrackForQuote = MutableStateFlow<Track?>(null)
    val seedTrackForQuote: StateFlow<Track?> = _seedTrackForQuote.asStateFlow()

    private val _activeHostTag = MutableStateFlow<String?>(null)

    fun openHub(tool: CoolLabTool? = null, seedTrack: Track? = null) {
        _seedTrackForQuote.value = seedTrack
        _selectedTool.value = tool
        _isOpen.value = true
    }

    fun selectTool(tool: CoolLabTool?) {
        _selectedTool.value = tool
    }

    fun close() {
        _isOpen.value = false
        _selectedTool.value = null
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

@Composable
fun SonifyCoolLabHost(
    vm: AppViewModel,
    state: UiState,
    hostTag: String
) {
    val isOpen by SonifyCoolLabController.isOpen.collectAsState()
    DisposableEffect(hostTag, isOpen) {
        if (isOpen) SonifyCoolLabController.claimHost(hostTag)
        onDispose { SonifyCoolLabController.releaseHost(hostTag) }
    }
    if (isOpen && SonifyCoolLabController.claimHost(hostTag)) {
        Dialog(
            onDismissRequest = { SonifyCoolLabController.close() },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            SonifyCoolLabDialogScreen(
                vm = vm,
                state = state,
                onDismiss = { SonifyCoolLabController.close() }
            )
        }
    }
}

@Composable
fun SonifyCreateHubCoolLabCard(
    isEn: Boolean,
    onClick: () -> Unit
) {
    val mixerState by ProceduralSoundscapeEngine.state.collectAsState()
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF1D4ED8), Color(0xFF7C3AED), Color(0xFFDB2777))
                )
            )
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(Color.White.copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isEn) "OmniBeat Power Lab" else "מעבדת הפיצ'רים של OmniBeat",
                        color = Color.White,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    if (mixerState.isRunning) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .omniBeatGlassSafeBackground(Color(0xFF4ADE80))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (isEn) "LIVE" else "פעיל",
                                color = Color.Black,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (isEn) "10 tools: Drive HUD • Pomodoro • Bookmarks • Speaker Test • Workout & more"
                    else "10 כלים: מצב נהיגה • פומודורו • סימניות • ניקוי רמקול • אימון • מיקסר ועוד",
                    color = Color.White.copy(alpha = 0.86f),
                    fontSize = 11.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = if (isEn) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft,
                contentDescription = null,
                tint = Color.White
            )
        }
    }
}

// =========================================================================
// REAL-TIME PROCEDURAL STEREO SOUNDSCAPE & BINAURAL ENGINE (100% OFFLINE PCM)
// =========================================================================
data class ProceduralSoundscapeState(
    val isRunning: Boolean = false,
    val masterVolume: Float = 0.55f,
    val rainLevel: Float = 0.45f,
    val brownNoiseLevel: Float = 0.30f,
    val oceanLevel: Float = 0.0f,
    val binauralLevel: Float = 0.25f,
    val crackleLevel: Float = 0.0f,
    val binauralHz: Float = 40f // 10Hz Alpha, 18Hz Beta, 40Hz Gamma
)

object ProceduralSoundscapeEngine {
    private const val SAMPLE_RATE = 22_050
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var synthJob: Job? = null

    private val _state = MutableStateFlow(ProceduralSoundscapeState())
    val state: StateFlow<ProceduralSoundscapeState> = _state.asStateFlow()

    fun update(transform: (ProceduralSoundscapeState) -> ProceduralSoundscapeState) {
        _state.update(transform)
    }

    fun applyPreset(presetId: String) {
        val next = when (presetId) {
            "STUDY" -> ProceduralSoundscapeState(
                isRunning = true, masterVolume = 0.55f,
                rainLevel = 0.22f, brownNoiseLevel = 0.52f, oceanLevel = 0f, binauralLevel = 0.34f, crackleLevel = 0f, binauralHz = 40f
            )
            "SLEEP" -> ProceduralSoundscapeState(
                isRunning = true, masterVolume = 0.50f,
                rainLevel = 0.48f, brownNoiseLevel = 0.36f, oceanLevel = 0.42f, binauralLevel = 0.14f, crackleLevel = 0.15f, binauralHz = 6f
            )
            "CODE" -> ProceduralSoundscapeState(
                isRunning = true, masterVolume = 0.55f,
                rainLevel = 0.35f, brownNoiseLevel = 0.40f, oceanLevel = 0f, binauralLevel = 0.30f, crackleLevel = 0.22f, binauralHz = 18f
            )
            else -> ProceduralSoundscapeState(
                isRunning = true, masterVolume = 0.50f,
                rainLevel = 0.62f, brownNoiseLevel = 0.18f, oceanLevel = 0.20f, binauralLevel = 0f, crackleLevel = 0.18f, binauralHz = 10f
            )
        }
        _state.value = next
        ensureRunning()
    }

    fun toggleRunning() {
        if (_state.value.isRunning) {
            stop()
        } else {
            _state.update { it.copy(isRunning = true) }
            ensureRunning()
        }
    }

    fun stop() {
        _state.update { it.copy(isRunning = false) }
        synthJob?.cancel()
        synthJob = null
    }

    private fun ensureRunning() {
        if (synthJob?.isActive == true) return
        synthJob = scope.launch {
            var track: AudioTrack? = null
            try {
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        PlatformAudioAttributes.Builder()
                            .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                            .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                track.play()

                val framesPerChunk = 1024
                val pcm = ShortArray(framesPerChunk * 2)

                // DSP filter states for smooth procedural textures
                var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
                var brownL = 0.0; var brownR = 0.0
                var oceanLpL = 0.0; var oceanLpR = 0.0
                var phaseL = 0.0; var phaseR = 0.0; var oceanPhase = 0.0
                var crackleDecay = 0.0; var crackleSign = 1.0
                val rng = Random(System.nanoTime())

                while (isActive && _state.value.isRunning) {
                    val cfg = _state.value
                    val master = cfg.masterVolume.coerceIn(0f, 1f).toDouble()
                    val rainG = cfg.rainLevel.coerceIn(0f, 1f).toDouble()
                    val brownG = cfg.brownNoiseLevel.coerceIn(0f, 1f).toDouble()
                    val oceanG = cfg.oceanLevel.coerceIn(0f, 1f).toDouble()
                    val binG = cfg.binauralLevel.coerceIn(0f, 1f).toDouble()
                    val crackG = cfg.crackleLevel.coerceIn(0f, 1f).toDouble()
                    val carrierHz = 196.0
                    val deltaL = 2.0 * PI * carrierHz / SAMPLE_RATE
                    val deltaR = 2.0 * PI * (carrierHz + cfg.binauralHz.coerceIn(4f, 45f)) / SAMPLE_RATE
                    val oceanStep = 2.0 * PI * 0.11 / SAMPLE_RATE

                    for (i in 0 until framesPerChunk) {
                        val w1 = rng.nextDouble() * 2.0 - 1.0
                        val w2 = rng.nextDouble() * 2.0 - 1.0

                        // Paul Kellet Pink Noise filter for natural rain texture
                        b0 = 0.99886 * b0 + w1 * 0.0555179
                        b1 = 0.99332 * b1 + w1 * 0.0750759
                        b2 = 0.96900 * b2 + w1 * 0.1538520
                        b3 = 0.86650 * b3 + w1 * 0.3104856
                        b4 = 0.55000 * b4 + w1 * 0.5329522
                        b5 = -0.7616 * b5 - w1 * 0.0168980
                        val pink = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + w1 * 0.5362) * 0.055
                        b6 = w1 * 0.115926

                        // Stereo Brown Noise (leaky integrator)
                        brownL = (brownL + w1 * 0.045) * 0.985
                        brownR = (brownR + w2 * 0.045) * 0.985

                        // Ocean waves (LFO-modulated low-pass surf)
                        oceanPhase += oceanStep
                        if (oceanPhase > 2.0 * PI) oceanPhase -= 2.0 * PI
                        val waveEnv = 0.30 + 0.70 * (0.5 + 0.5 * sin(oceanPhase))
                        oceanLpL += (w1 - oceanLpL) * (0.04 + 0.09 * waveEnv)
                        oceanLpR += (w2 - oceanLpR) * (0.04 + 0.09 * waveEnv)

                        // Binaural stereo pure tones
                        phaseL += deltaL
                        phaseR += deltaR
                        if (phaseL > 2.0 * PI) phaseL -= 2.0 * PI
                        if (phaseR > 2.0 * PI) phaseR -= 2.0 * PI
                        val binL = sin(phaseL) * 0.18
                        val binR = sin(phaseR) * 0.18

                        // Subtle fireplace / vinyl crackle
                        if (crackG > 0.01 && rng.nextDouble() < 0.0014) {
                            crackleDecay = 0.35 + rng.nextDouble() * 0.65
                            crackleSign = if (rng.nextBoolean()) 1.0 else -1.0
                        }
                        val crackleSample = crackleDecay * crackleSign * 0.25
                        crackleDecay *= 0.92

                        val mixL = (pink * rainG + brownL * brownG * 1.9 + oceanLpL * waveEnv * oceanG * 0.9 + binL * binG + crackleSample * crackG) * master
                        val mixR = (pink * rainG * 0.94 + brownR * brownG * 1.9 + oceanLpR * waveEnv * oceanG * 0.9 + binR * binG + crackleSample * crackG * 0.85) * master

                        pcm[i * 2] = (mixL.coerceIn(-0.92, 0.92) * 32767.0).toInt().toShort()
                        pcm[i * 2 + 1] = (mixR.coerceIn(-0.92, 0.92) * 32767.0).toInt().toShort()
                    }
                    track.write(pcm, 0, pcm.size)
                }
            } catch (_: Throwable) {
                _state.update { it.copy(isRunning = false) }
            } finally {
                runCatching { track?.pause() }
                runCatching { track?.flush() }
                runCatching { track?.release() }
            }
        }
    }
}

// =========================================================================
// MAIN HUB DIALOG SHELL
// =========================================================================
@Composable
private fun SonifyCoolLabDialogScreen(
    vm: AppViewModel,
    state: UiState,
    onDismiss: () -> Unit
) {
    val isEn = state.strings.isEn
    val selectedTool by SonifyCoolLabController.selectedTool.collectAsState()
    val mixerState by ProceduralSoundscapeEngine.state.collectAsState()
    val accent = Color(state.dynamicAccentColor).takeIf { state.dynamicAccentColor != 0L } ?: omniBeatGlassSafeColor(Color(0xFF1DB954))

    val bgBrush = remember(accent, selectedTool) {
        val topTint = selectedTool?.let { Color(it.gradStart).copy(alpha = 0.28f) } ?: accent.copy(alpha = 0.26f)
        Brush.verticalGradient(
            listOf(topTint, Color(0xFF0E1117), Color(0xFF080A0E))
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF080A0E)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Navigation Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = { onDismiss() }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = Color.White
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = selectedTool?.let { if (isEn) it.titleEn else it.titleHe }
                            ?: if (isEn) "OmniBeat Power Lab" else "מעבדת הפיצ'רים",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (selectedTool == null) {
                        Text(
                            text = if (isEn) "10 practical tools built for your music & daily routine" else "10 כלים שימושיים למוזיקה, לימודים, אימון ונהיגה",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 11.5.sp
                        )
                    }
                }

                if (mixerState.isRunning && selectedTool != CoolLabTool.FOCUS_MIXER) {
                    Surface(
                        color = Color(0xFF06B6D4).copy(alpha = 0.25f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { SonifyCoolLabController.selectTool(CoolLabTool.FOCUS_MIXER) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.GraphicEq, null, tint = Color(0xFF22D3EE), modifier = Modifier.size(15.dp))
                            Text(if (isEn) "Mixer" else "מיקסר", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    Spacer(Modifier.size(48.dp))
                }
            }

            // Content Area
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (selectedTool) {
                    null -> CoolLabOverviewGrid(isEn = isEn, mixerRunning = mixerState.isRunning) { tool ->
                        SonifyCoolLabController.selectTool(tool)
                    }
                    CoolLabTool.WORKOUT_COACH -> WorkoutBeatCoachPanel(vm = vm, state = state, isEn = isEn)
                    CoolLabTool.FOCUS_MIXER -> FocusSoundscapePanel(isEn = isEn)
                    CoolLabTool.GUESS_SONG -> GuessTheSongPanel(vm = vm, state = state, isEn = isEn)
                    CoolLabTool.BPM_MATCHER -> TapBpmMatcherPanel(vm = vm, state = state, isEn = isEn)
                    CoolLabTool.QUOTE_CARDS -> QuoteCardStudioPanel(vm = vm, state = state, isEn = isEn)
                    CoolLabTool.DRIVE_MODE -> DriveModeBigScreenPanel(vm = vm, state = state, isEn = isEn)
                    CoolLabTool.STUDY_POMODORO -> StudyPomodoroMusicPanel(vm = vm, state = state, isEn = isEn)
                    CoolLabTool.TIMESTAMP_NOTES -> TimestampNotesBookmarksPanel(vm = vm, state = state, isEn = isEn)
                    CoolLabTool.AUDIO_TEST_LAB -> AudioHardwareTestLabPanel(isEn = isEn)
                    CoolLabTool.LIBRARY_ANALYZER -> LibrarySmartAnalyzerPanel(vm = vm, state = state, isEn = isEn)
                }
            }
        }
    }
}

@Composable
private fun CoolLabOverviewGrid(
    isEn: Boolean,
    mixerRunning: Boolean,
    onSelect: (CoolLabTool) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(CoolLabTool.entries) { tool ->
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color.White.copy(alpha = 0.06f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .clickable { onSelect(tool) }
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Brush.linearGradient(listOf(Color(tool.gradStart), Color(tool.gradEnd)))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(tool.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = if (isEn) tool.titleEn else tool.titleHe,
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            if (tool == CoolLabTool.FOCUS_MIXER && mixerRunning) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .omniBeatGlassSafeBackground(Color(0xFF4ADE80))
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(if (isEn) "ON" else "פועל", color = Color.Black, fontSize = 9.5.sp, fontWeight = FontWeight.Black)
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (isEn) tool.subtitleEn else tool.subtitleHe,
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp
                        )
                    }
                    Icon(
                        imageVector = if (isEn) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.55f)
                    )
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

// =========================================================================
// TOOL 1: WORKOUT HIIT & PUSH-UP BEAT COACH
// =========================================================================
private data class WorkoutPreset(
    val id: String,
    val labelHe: String,
    val labelEn: String,
    val workSec: Int,
    val restSec: Int,
    val rounds: Int
)

@Composable
private fun WorkoutBeatCoachPanel(
    vm: AppViewModel,
    state: UiState,
    isEn: Boolean
) {
    val context = LocalContext.current
    val workoutPrefs = remember { context.applicationContext.getSharedPreferences("sonify_workout_coach_v1", Context.MODE_PRIVATE) }
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    val presets = remember {
        listOf(
            WorkoutPreset("tabata", "Tabata (20/10)", "Tabata (20/10)", 20, 10, 8),
            WorkoutPreset("hiit", "HIIT (45/15)", "HIIT (45/15)", 45, 15, 6),
            WorkoutPreset("strength", "סטים כוח (60/45)", "Strength (60/45)", 60, 45, 5),
            WorkoutPreset("sprint", "ספרינטים (30/30)", "Sprints (30/30)", 30, 30, 8)
        )
    }

    var workSec by remember { mutableIntStateOf(45) }
    var restSec by remember { mutableIntStateOf(15) }
    var totalRounds by remember { mutableIntStateOf(6) }
    var currentRound by remember { mutableIntStateOf(1) }
    var isWorkPhase by remember { mutableStateOf(true) }
    var secondsLeft by remember { mutableIntStateOf(45) }
    var isRunning by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }

    var autoDuckOnRest by remember { mutableStateOf(true) }
    var voiceCoachOn by remember { mutableStateOf(true) }
    var skipSongOnWork by remember { mutableStateOf(false) }
    var savedWorkVol by remember { mutableFloatStateOf(vm.audioEngine.getSystemVolumeFraction().coerceAtLeast(0.45f)) }

    var sessionReps by remember { mutableIntStateOf(0) }
    var todayReps by remember {
        val savedDate = workoutPrefs.getString("reps_date", "")
        val initial = if (savedDate == todayKey) workoutPrefs.getInt("reps_today", 0) else 0
        mutableIntStateOf(initial)
    }
    var bestDayReps by remember { mutableIntStateOf(workoutPrefs.getInt("reps_best", 0)) }

    fun addReps(delta: Int) {
        sessionReps = (sessionReps + delta).coerceAtLeast(0)
        todayReps = (todayReps + delta).coerceAtLeast(0)
        if (todayReps > bestDayReps) bestDayReps = todayReps
        workoutPrefs.edit()
            .putString("reps_date", todayKey)
            .putInt("reps_today", todayReps)
            .putInt("reps_best", bestDayReps)
            .apply()
    }

    fun playCoachBeep(high: Boolean) {
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            tg.startTone(if (high) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP, 160)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (isRunning && autoDuckOnRest && !isWorkPhase) {
                vm.audioEngine.setSystemVolumeFraction(savedWorkVol)
            }
        }
    }

    LaunchedEffect(isRunning, isWorkPhase, currentRound) {
        if (!isRunning) return@LaunchedEffect
        while (isRunning) {
            delay(1_000L)
            if (!isRunning) break
            if (secondsLeft > 1) {
                secondsLeft--
                if (secondsLeft in 1..3) playCoachBeep(high = false)
            } else {
                if (isWorkPhase) {
                    if (currentRound >= totalRounds) {
                        isRunning = false
                        finished = true
                        secondsLeft = 0
                        playCoachBeep(high = true)
                        if (autoDuckOnRest) vm.audioEngine.setSystemVolumeFraction(savedWorkVol)
                        if (voiceCoachOn) {
                            vm.audioEngine.speakDjAnnouncement(
                                if (isEn) "Workout complete! Great job!" else "האימון הושלם! כל הכבוד!",
                                isEn,
                                forceAllow = true
                            )
                        }
                    } else {
                        isWorkPhase = false
                        secondsLeft = restSec
                        playCoachBeep(high = false)
                        if (autoDuckOnRest) {
                            savedWorkVol = vm.audioEngine.getSystemVolumeFraction().coerceAtLeast(0.35f)
                            vm.audioEngine.setSystemVolumeFraction((savedWorkVol * 0.45f).coerceIn(0.15f, 0.7f))
                        }
                        if (voiceCoachOn) {
                            vm.audioEngine.speakDjAnnouncement(
                                if (isEn) "Rest for $restSec seconds." else "מנוחה ל-$restSec שניות.",
                                isEn,
                                forceAllow = true
                            )
                        }
                    }
                } else {
                    currentRound++
                    isWorkPhase = true
                    secondsLeft = workSec
                    playCoachBeep(high = true)
                    if (autoDuckOnRest) vm.audioEngine.setSystemVolumeFraction(savedWorkVol)
                    if (skipSongOnWork && state.queue.size > 1) vm.skipNext()
                    if (voiceCoachOn) {
                        vm.audioEngine.speakDjAnnouncement(
                            if (isEn) "Round $currentRound, go!" else "סבב $currentRound, יוצאים לעבודה!",
                            isEn,
                            forceAllow = true
                        )
                    }
                }
            }
        }
    }

    val phaseTotal = (if (isWorkPhase) workSec else restSec).coerceAtLeast(1)
    val rawProgress = (secondsLeft.toFloat() / phaseTotal.toFloat()).coerceIn(0f, 1f)
    val animProgress by animateFloatAsState(targetValue = rawProgress, label = "workout_ring")
    val phaseColor = when {
        finished -> omniBeatGlassSafeColor(Color(0xFF4ADE80))
        isWorkPhase -> Color(0xFFF97316)
        else -> Color(0xFF38BDF8)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Preset Chips
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(presets) { p ->
                    val selected = workSec == p.workSec && restSec == p.restSec && totalRounds == p.rounds
                    Surface(
                        color = if (selected) Color(0xFFF97316) else Color.White.copy(alpha = 0.09f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                            isRunning = false
                            finished = false
                            workSec = p.workSec
                            restSec = p.restSec
                            totalRounds = p.rounds
                            currentRound = 1
                            isWorkPhase = true
                            secondsLeft = p.workSec
                        }
                    ) {
                        Text(
                            text = if (isEn) p.labelEn else p.labelHe,
                            color = if (selected) Color.Black else Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        // Main Circular Timer Ring Card
        item {
            Surface(
                color = Color.White.copy(alpha = 0.06f),
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(196.dp)) {
                        CircularProgressIndicator(
                            progress = { 1f },
                            color = Color.White.copy(alpha = 0.10f),
                            strokeWidth = 12.dp,
                            modifier = Modifier.fillMaxSize()
                        )
                        CircularProgressIndicator(
                            progress = { if (finished) 1f else animProgress },
                            color = phaseColor,
                            strokeWidth = 12.dp,
                            modifier = Modifier.fillMaxSize()
                        )
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = when {
                                    finished -> if (isEn) "DONE" else "הסתיים"
                                    isWorkPhase -> if (isEn) "WORK" else "עבודה"
                                    else -> if (isEn) "REST" else "מנוחה"
                                },
                                color = phaseColor,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.2.sp
                            )
                            Text(
                                text = "%02d:%02d".format(secondsLeft / 60, secondsLeft % 60),
                                color = Color.White,
                                fontSize = 42.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text(
                                text = if (isEn) "Round $currentRound / $totalRounds" else "סבב $currentRound מתוך $totalRounds",
                                color = Color.White.copy(alpha = 0.68f),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // Start / Pause & Reset buttons
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                if (finished) {
                                    finished = false
                                    currentRound = 1
                                    isWorkPhase = true
                                    secondsLeft = workSec
                                }
                                val nextRun = !isRunning
                                isRunning = nextRun
                                if (nextRun) {
                                    savedWorkVol = vm.audioEngine.getSystemVolumeFraction().coerceAtLeast(0.40f)
                                    if (!state.isPlaying && state.currentTrack != null) vm.setPlayingExplicit(true)
                                    playCoachBeep(high = true)
                                } else if (autoDuckOnRest && !isWorkPhase) {
                                    vm.audioEngine.setSystemVolumeFraction(savedWorkVol)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = phaseColor, contentColor = Color.Black),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.height(48.dp).weight(1f)
                        ) {
                            Icon(if (isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isRunning) (if (isEn) "Pause" else "השהה")
                                else (if (isEn) "Start Workout" else "התחל אימון"),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp
                            )
                        }
                        FilledTonalIconButton(
                            onClick = {
                                isRunning = false
                                finished = false
                                currentRound = 1
                                isWorkPhase = true
                                secondsLeft = workSec
                                if (autoDuckOnRest) vm.audioEngine.setSystemVolumeFraction(savedWorkVol)
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, null, tint = Color.White)
                        }
                    }

                    // Fine-tune Work / Rest / Rounds
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        WorkoutNumberStepper(
                            label = if (isEn) "Work" else "עבודה",
                            valueText = "${workSec}s",
                            onMinus = { if (!isRunning && workSec > 10) { workSec -= 5; if (isWorkPhase) secondsLeft = workSec } },
                            onPlus = { if (!isRunning && workSec < 180) { workSec += 5; if (isWorkPhase) secondsLeft = workSec } }
                        )
                        WorkoutNumberStepper(
                            label = if (isEn) "Rest" else "מנוחה",
                            valueText = "${restSec}s",
                            onMinus = { if (!isRunning && restSec > 5) { restSec -= 5; if (!isWorkPhase) secondsLeft = restSec } },
                            onPlus = { if (!isRunning && restSec < 120) { restSec += 5; if (!isWorkPhase) secondsLeft = restSec } }
                        )
                        WorkoutNumberStepper(
                            label = if (isEn) "Rounds" else "סבבים",
                            valueText = "$totalRounds",
                            onMinus = { if (!isRunning && totalRounds > 1) totalRounds-- },
                            onPlus = { if (!isRunning && totalRounds < 20) totalRounds++ }
                        )
                    }
                }
            }
        }

        // Tactile Rep Counter Card (Push-ups / Strength Sets)
        item {
            Surface(
                color = Color.White.copy(alpha = 0.06f),
                shape = RoundedCornerShape(22.dp),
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
                                text = if (isEn) "Live Rep Counter" else "מונה חזרות חי (סטים / שכיבות סמיכה)",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isEn) "Today: $todayReps • Best Day: $bestDayReps"
                                else "היום: $todayReps • שיא יומי: $bestDayReps",
                                color = omniBeatGlassSafeColor(Color(0xFF4ADE80)),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (sessionReps > 0) {
                            TextButton(onClick = { sessionReps = 0 }) {
                                Text(if (isEn) "Reset Set" else "אפס סט", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = omniBeatGlassSafeColor(Color(0xFF1DB954)).copy(alpha = 0.22f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1.4f)
                                .height(64.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { addReps(1) }
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text("$sessionReps", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black)
                                Text(if (isEn) "Tap +1" else "הקש +1", color = omniBeatGlassSafeColor(Color(0xFF4ADE80)), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        listOf(10, 25, 50).forEach { inc ->
                            Surface(
                                color = Color.White.copy(alpha = 0.10f),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(64.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { addReps(inc) }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("+$inc", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Music Sync Settings Card
        item {
            Surface(
                color = Color.White.copy(alpha = 0.06f),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    CoolToggleRow(
                        title = if (isEn) "Auto-Duck Volume on Rest" else "הנמכת מוזיקה אוטומטית במנוחה",
                        subtitle = if (isEn) "Lowers volume during rest, boosts back on work" else "מנמיך עוצמה בזמן מנוחה ומגביר חזרה בסט",
                        checked = autoDuckOnRest,
                        onCheckedChange = { autoDuckOnRest = it }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    CoolToggleRow(
                        title = if (isEn) "Voice Coach Announcements" else "קריינות מאמן קולי במעברים",
                        subtitle = if (isEn) "Speaks round start & rest alerts" else "מכריז בקול על תחילת סבב ומנוחה",
                        checked = voiceCoachOn,
                        onCheckedChange = { voiceCoachOn = it }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    CoolToggleRow(
                        title = if (isEn) "Next Track Each Work Round" else "דלג לשיר הבא בכל סבב עבודה",
                        subtitle = if (isEn) "Fresh energy song on every new round" else "מכניס שיר חדש בתחילת כל סט",
                        checked = skipSongOnWork,
                        onCheckedChange = { skipSongOnWork = it }
                    )
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun WorkoutNumberStepper(
    label: String,
    valueText: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = Color.White.copy(alpha = 0.65f), fontSize = 11.5.sp)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).clickable(onClick = onMinus),
                contentAlignment = Alignment.Center
            ) { Text("-", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            Text(valueText, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).clickable(onClick = onPlus),
                contentAlignment = Alignment.Center
            ) { Text("+", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
        }
    }
}

// =========================================================================
// TOOL 2: LIVE FOCUS SOUNDSCAPE & BINAURAL MIXER
// =========================================================================
@Composable
private fun FocusSoundscapePanel(isEn: Boolean) {
    val st by ProceduralSoundscapeEngine.state.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Master Play / Stop Banner
        item {
            Surface(
                color = if (st.isRunning) Color(0xFF06B6D4).copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, if (st.isRunning) Color(0xFF22D3EE).copy(alpha = 0.5f) else Color.White.copy(alpha = 0.08f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(if (st.isRunning) Color(0xFF22D3EE) else Color.White.copy(alpha = 0.14f))
                            .clickable { ProceduralSoundscapeEngine.toggleRunning() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (st.isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = if (st.isRunning) Color.Black else Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (st.isRunning) {
                                if (isEn) "Live Soundscape Active" else "מיקסר האווירה פעיל ברקע"
                            } else {
                                if (isEn) "100% Offline Procedural Mixer" else "מיקסר רעש וריכוז (100% אופליין)"
                            },
                            color = Color.White,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (isEn) "Synthesizes real stereo audio live underneath your music or podcasts"
                            else "מייצר אודיו סטריאו בזמן אמת וממשיך לנגן ברקע מעל המוזיקה",
                            color = Color.White.copy(alpha = 0.70f),
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // Quick 1-Tap Mood Presets
        item {
            val presets = listOf(
                "STUDY" to if (isEn) "Deep Study" else "לימודים וריכוז",
                "SLEEP" to if (isEn) "Deep Sleep" else "שינה עמוקה",
                "CODE" to if (isEn) "Coding / Focus" else "תכנות וגיימינג",
                "RAIN" to if (isEn) "Rain + Music" else "גשם + מוזיקה"
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(presets) { (id, label) ->
                    Surface(
                        color = Color.White.copy(alpha = 0.10f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                            ProceduralSoundscapeEngine.applyPreset(id)
                        }
                    ) {
                        Text(
                            text = label,
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        // Sliders Card
        item {
            Surface(
                color = Color.White.copy(alpha = 0.06f),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MixerSliderRow(
                        label = if (isEn) "Master Volume" else "עוצמה ראשית",
                        value = st.masterVolume,
                        accent = omniBeatGlassSafeColor(Color(0xFF4ADE80)),
                        onChange = { v -> ProceduralSoundscapeEngine.update { it.copy(masterVolume = v) } }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    MixerSliderRow(
                        label = if (isEn) "Soft Rain (Pink Noise)" else "גשם עדין (רעש ורוד)",
                        value = st.rainLevel,
                        accent = Color(0xFF38BDF8),
                        onChange = { v -> ProceduralSoundscapeEngine.update { it.copy(rainLevel = v) } }
                    )
                    MixerSliderRow(
                        label = if (isEn) "Deep Brown Noise (Focus)" else "רעש חום עמוק (ריכוז)",
                        value = st.brownNoiseLevel,
                        accent = Color(0xFFF59E0B),
                        onChange = { v -> ProceduralSoundscapeEngine.update { it.copy(brownNoiseLevel = v) } }
                    )
                    MixerSliderRow(
                        label = if (isEn) "Ocean Waves" else "גלי אוקיינוס",
                        value = st.oceanLevel,
                        accent = Color(0xFF2DD4BF),
                        onChange = { v -> ProceduralSoundscapeEngine.update { it.copy(oceanLevel = v) } }
                    )
                    MixerSliderRow(
                        label = if (isEn) "Warm Crackle / Vinyl" else "מדורה / ויניל חם",
                        value = st.crackleLevel,
                        accent = Color(0xFFFB7185),
                        onChange = { v -> ProceduralSoundscapeEngine.update { it.copy(crackleLevel = v) } }
                    )
                    MixerSliderRow(
                        label = if (isEn) "Binaural Beats (${st.binauralHz.roundToInt()} Hz)" else "גלי מוח בינאורליים (${st.binauralHz.roundToInt()} Hz)",
                        value = st.binauralLevel,
                        accent = Color(0xFFA78BFA),
                        onChange = { v -> ProceduralSoundscapeEngine.update { it.copy(binauralLevel = v) } }
                    )

                    // Binaural Frequency Selector
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val freqs = listOf(
                            Triple(6f, "6Hz", if (isEn) "Theta" else "שינה"),
                            Triple(10f, "10Hz", if (isEn) "Alpha" else "רוגע"),
                            Triple(18f, "18Hz", if (isEn) "Beta" else "ערנות"),
                            Triple(40f, "40Hz", if (isEn) "Gamma" else "ריכוז חד")
                        )
                        freqs.forEach { (hz, hzLbl, desc) ->
                            val sel = abs(st.binauralHz - hz) < 1f
                            Surface(
                                color = if (sel) Color(0xFFA78BFA) else Color.White.copy(alpha = 0.09f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable {
                                    ProceduralSoundscapeEngine.update { it.copy(binauralHz = hz) }
                                }
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(hzLbl, color = if (sel) Color.Black else Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                                    Text(desc, color = if (sel) Color.Black.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.65f), fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun MixerSliderRow(
    label: String,
    value: Float,
    accent: Color,
    onChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Text("${(value * 100).roundToInt()}%", color = accent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f)
            )
        )
    }
}

// =========================================================================
// TOOL 3: GUESS THE SONG — LIVE AUDIO TRIVIA FROM USER'S OWN LIBRARY
// =========================================================================
@Composable
private fun GuessTheSongPanel(
    vm: AppViewModel,
    state: UiState,
    isEn: Boolean
) {
    val context = LocalContext.current
    val triviaPrefs = remember { context.applicationContext.getSharedPreferences("sonify_trivia_v1", Context.MODE_PRIVATE) }

    val pool = remember(state.likedTracks, state.recentTracks, state.playlists, state.settings.offlineMode, state.offlineTrackIds) {
        val raw = (state.likedTracks + state.recentTracks + state.playlists.flatMap { it.tracks })
            .filterNot { it.isPodcastOrAudiobook || SonifyEducationalHub.isDirectEducationalTrack(it) }
            .filter { trk ->
                trk.source == StreamSource.LOCAL ||
                    trk.source == StreamSource.OPENSUBSONIC ||
                    trk.id.length == 11
            }
            .distinctBy { it.id }
        if (state.settings.offlineMode) {
            raw.filter { it.id in state.offlineTrackIds || it.source == StreamSource.LOCAL }
        } else raw
    }

    // Snapshot previous playback so exiting Trivia restores cleanly!
    val restoreTrack = remember { state.currentTrack }
    val restoreQueue = remember { state.queue }
    val restorePos = remember { state.positionMs }
    val restoreWasPlaying = remember { state.isPlaying }
    var triviaStartedAnyTrack by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            if (triviaStartedAnyTrack) {
                if (restoreTrack != null) {
                    vm.playTrack(
                        track = restoreTrack,
                        list = restoreQueue.ifEmpty { listOf(restoreTrack) },
                        startAtMs = restorePos,
                        autoPlay = restoreWasPlaying
                    )
                } else {
                    vm.setPlayingExplicit(false)
                }
            }
        }
    }

    var score by remember { mutableIntStateOf(0) }
    var streak by remember { mutableIntStateOf(0) }
    var highScore by remember { mutableIntStateOf(triviaPrefs.getInt("high_score", 0)) }
    var roundNum by remember { mutableIntStateOf(0) }
    var replayNonce by remember { mutableIntStateOf(0) }
    var targetTrack by remember { mutableStateOf<Track?>(null) }
    var options by remember { mutableStateOf<List<Track>>(emptyList()) }
    var selectedOptionId by remember { mutableStateOf<String?>(null) }
    var eliminatedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var recentTargetIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var snippetStartMs by remember { mutableLongStateOf(0L) }
    var snippetSecondsLeft by remember { mutableIntStateOf(10) }
    var clipAudioStarted by remember { mutableStateOf(false) }
    var clipLoadError by remember { mutableStateOf(false) }
    var clipRetrying by remember { mutableStateOf(false) }

    // Pre-warm a batch of upcoming trivia songs in background so rounds start almost instantly
    var upcomingDeck by remember(pool) {
        val shuffled = pool.shuffled()
        mutableStateOf(shuffled)
    }

    LaunchedEffect(upcomingDeck, state.settings.offlineMode, state.settings.dataSaver) {
        if (!state.settings.offlineMode && !state.settings.dataSaver && state.settings.streamSource == StreamSource.YOUTUBE) {
            val ytIds = upcomingDeck
                .filter { it.source == StreamSource.YOUTUBE && it.id.length == 11 }
                .take(6)
                .map { it.id }
            if (ytIds.isNotEmpty()) {
                val prefKbps = vm.repo.effectiveQuality(state.settings, forDownload = false).kbps.coerceIn(48, 320)
                InnerTubeTurboStreamEngine.prewarmBrowseTracks(
                    context = context,
                    videoIds = ytIds,
                    preferredKbps = prefKbps,
                    offlineIds = state.offlineTrackIds,
                    maxTracks = 5,
                    dataSaver = state.settings.dataSaver
                )
            }
        }
    }

    fun computeSafeClipStartMs(track: Track): Long {
        val d = track.durationMs
        return when {
            d > 55_000L -> {
                val minStart = (d * 22L / 100L).coerceAtLeast(12_000L)
                val maxStart = (d * 52L / 100L).coerceAtMost(d - 18_000L).coerceAtLeast(minStart + 1_000L)
                minStart + Random.nextLong((maxStart - minStart).coerceAtLeast(1L))
            }
            d in 22_000L..55_000L -> 5_000L
            else -> 16_000L + Random.nextLong(14_000L) // Safe 16s..30s window when duration metadata is missing
        }
    }

    fun startClipPlayback(track: Track, startMs: Long) {
        // Silence previous track immediately without breaking desired play state, then launch audio-only preview
        vm.audioEngine.pauseForTrackSwitch()
        vm.playTrack(
            track = track,
            list = listOf(track),
            startAtMs = startMs,
            isSamplePreview = true,
            autoPlay = true
        )
    }

    fun startNewRound(countRound: Boolean = true) {
        if (pool.size < 4) return
        val candidates = upcomingDeck.filterNot { it.id in recentTargetIds }
            .ifEmpty { pool.filterNot { it.id == targetTrack?.id }.shuffled() }
            .ifEmpty { pool }
        val picked = candidates.first()
        upcomingDeck = (upcomingDeck.filterNot { it.id == picked.id } + picked)

        val distractors = pool.filterNot { it.id == picked.id }.shuffled().take(3)
        val allOpts = (listOf(picked) + distractors).shuffled()
        val start = computeSafeClipStartMs(picked)

        if (countRound) roundNum++ else roundNum++
        recentTargetIds = (recentTargetIds + picked.id).takeLast(pool.size.coerceAtMost(12))
        targetTrack = picked
        options = allOpts
        selectedOptionId = null
        eliminatedIds = emptySet()
        snippetStartMs = start
        snippetSecondsLeft = 10
        clipAudioStarted = false
        clipLoadError = false
        clipRetrying = false
        triviaStartedAnyTrack = true
        startClipPlayback(picked, start)
    }

    // Live playback monitor + accurate 10s countdown + automatic stall recovery watchdog
    // Always reads vm.uiState.value (NEVER stale composable state!)
    LaunchedEffect(roundNum, replayNonce, selectedOptionId) {
        val active = targetTrack ?: return@LaunchedEffect
        if (selectedOptionId != null) return@LaunchedEffect

        var playingTicksMs = 0L
        var waitingMs = 0L
        var autoRetried = false
        var lastPosMs = -1L

        while (isActive && selectedOptionId == null && targetTrack?.id == active.id) {
            delay(250L)
            val live = vm.uiState.value
            val isSameTrack = live.currentTrack?.id == active.id
            val enginePlaying = vm.audioEngine.isCurrentlyPlaying()
            val posNow = live.positionMs
            val posAdvanced = lastPosMs >= 0L && posNow > lastPosMs + 60L
            if (isSameTrack) lastPosMs = posNow

            val audioFlowing = isSameTrack &&
                !live.isResolvingStream &&
                !live.isPlayerBuffering &&
                !live.isFindingVideoClip &&
                (live.isPlaying || enginePlaying) &&
                (posAdvanced || clipAudioStarted)

            if (audioFlowing) {
                if (!clipAudioStarted) {
                    clipAudioStarted = true
                    clipRetrying = false
                    clipLoadError = false
                }
                playingTicksMs += 250L
                val remaining = (10 - (playingTicksMs / 1000L).toInt()).coerceAtLeast(0)
                if (remaining != snippetSecondsLeft) {
                    snippetSecondsLeft = remaining
                }
                if (playingTicksMs >= 10_000L) {
                    vm.setPlayingExplicit(false)
                    break
                }
            } else if (!clipAudioStarted) {
                waitingMs += 250L
                // If stream failed immediately or stalled for 5.5s, auto-evict slow client & reload fresh ONCE!
                val hardStopped = isSameTrack && !live.isResolvingStream && !live.isPlayerBuffering && !live.isPlaying && !enginePlaying && waitingMs >= 1_500L
                if (!autoRetried && (waitingMs >= 5_500L || hardStopped)) {
                    autoRetried = true
                    clipRetrying = true
                    waitingMs = 0L
                    lastPosMs = -1L
                    InnerTubeTurboStreamEngine.markStreamSlowAndEvict(active.id, live.resolvedStreams?.codecLabel)
                    vm.forceReloadCurrentStreamAtPosition(silent = true)
                } else if (autoRetried && (waitingMs >= 6_500L || hardStopped)) {
                    clipRetrying = false
                    clipLoadError = true
                    break
                }
            }
        }
    }

    val pulseAnim = rememberInfiniteTransition(label = "trivia_pulse").animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), ComposeRepeatMode.Reverse),
        label = "trivia_scale"
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Scoreboard Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TriviaStatChip(if (isEn) "Score" else "ניקוד", "$score", omniBeatGlassSafeColor(Color(0xFF4ADE80)), Modifier.weight(1f))
                TriviaStatChip(if (isEn) "Streak" else "רצף", "$streak", Color(0xFFF59E0B), Modifier.weight(1f))
                TriviaStatChip(if (isEn) "Best" else "שיא", "$highScore", Color(0xFF38BDF8), Modifier.weight(1f))
            }
        }

        if (pool.size < 4) {
            item {
                Surface(
                    color = Color.White.copy(alpha = 0.06f),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(44.dp))
                        Text(
                            text = if (isEn) "Add at least 4 songs to your library to play!"
                            else "יש צורך בלפחות 4 שירים בספרייה (או בהורדות באופליין) כדי לשחק!",
                            color = Color.White,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else if (targetTrack == null) {
            item {
                Surface(
                    color = Color.White.copy(alpha = 0.06f),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(26.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(92.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(omniBeatGlassGradientStop(Color(0xFF10B981), isEnd = false), omniBeatGlassGradientStop(Color(0xFF047857), isEnd = true)))),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.SportsEsports, null, tint = Color.White, modifier = Modifier.size(46.dp))
                        }
                        Text(
                            text = if (isEn) "How well do you know your library?" else "כמה טוב אתה מכיר את השירים שלך?",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = if (isEn) "We'll play a random 10-second chorus clip from ${pool.size} songs in your library."
                            else "ננגן קטע מפתיע של 10 שניות מתוך ${pool.size} שירים בספרייה שלך — נחש איזה שיר מתנגן!",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = { startNewRound() },
                            colors = ButtonDefaults.buttonColors(containerColor = omniBeatGlassSafeColor(Color(0xFF1DB954)), contentColor = Color.Black),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (isEn) "Start Game" else "התחל משחק", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                        }
                    }
                }
            }
        } else {
            val activeTarget = targetTrack!!
            val revealed = selectedOptionId != null
            val isLoadingClip = !revealed && !clipAudioStarted && !clipLoadError

            // Mystery Vinyl / Reveal Card
            item {
                Surface(
                    color = Color.White.copy(alpha = 0.06f),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (revealed) {
                            ArtworkImage(
                                url = activeTarget.artworkUrl,
                                contentDescription = activeTarget.title,
                                trackId = activeTarget.id,
                                modifier = Modifier.size(120.dp).clip(RoundedCornerShape(18.dp))
                            )
                            Text(activeTarget.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
                            Text(activeTarget.artist, color = omniBeatGlassSafeColor(Color(0xFF4ADE80)), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(116.dp)
                                    .scale(if (clipAudioStarted && state.isPlaying) pulseAnim.value else 1f)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(
                                            if (clipLoadError) listOf(Color(0xFFEF4444), Color(0xFF991B1B))
                                            else listOf(omniBeatGlassSafeColor(Color(0xFF10B981)), omniBeatGlassSafeColor(Color(0xFF065F46)))
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isLoadingClip) {
                                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                                } else {
                                    Icon(Icons.Rounded.Headphones, null, tint = Color.White, modifier = Modifier.size(50.dp))
                                }
                            }
                            Text(
                                text = when {
                                    clipLoadError -> if (isEn) "Couldn't stream this clip — tap Retry or Skip" else "בעיה בהזרמת הקטע — לחץ נסה שוב או החלף שיר"
                                    clipRetrying -> if (isEn) "Switching to backup audio stream..." else "עובר לזרם גיבוי מהיר..."
                                    isLoadingClip -> if (isEn) "Loading audio clip..." else "טוען קטע שמע..."
                                    snippetSecondsLeft == 0 -> if (isEn) "Clip ended • Pick your answer or Replay" else "הקטע הסתיים • בחר תשובה או נגן שוב"
                                    else -> if (isEn) "Round #$roundNum • ${snippetSecondsLeft}s left" else "סיבוב #$roundNum • נותרו ${snippetSecondsLeft} שניות"
                                },
                                color = if (clipLoadError) Color(0xFFFCA5A5) else Color.White.copy(alpha = 0.85f),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                        }

                        // Controls: Replay / Retry + 50/50 Hint + Skip on Error
                        if (!revealed) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        snippetSecondsLeft = 10
                                        clipAudioStarted = false
                                        clipLoadError = false
                                        clipRetrying = false
                                        val live = vm.uiState.value
                                        if (live.currentTrack?.id == activeTarget.id && live.resolvedStreams != null && !clipLoadError) {
                                            vm.seekTo(snippetStartMs)
                                            vm.setPlayingExplicit(true)
                                        } else {
                                            InnerTubeTurboStreamEngine.markStreamSlowAndEvict(activeTarget.id)
                                            startClipPlayback(activeTarget, snippetStartMs)
                                        }
                                        replayNonce++
                                    },
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
                                ) {
                                    Icon(Icons.Rounded.Refresh, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = if (clipLoadError) (if (isEn) "Retry" else "נסה שוב") else (if (isEn) "Replay Clip" else "נגן שוב"),
                                        color = Color.White,
                                        fontSize = 12.sp
                                    )
                                }
                                if (clipLoadError) {
                                    OutlinedButton(
                                        onClick = { startNewRound(countRound = false) },
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, omniBeatGlassSafeColor(Color(0xFF4ADE80)).copy(alpha = 0.6f))
                                    ) {
                                        Icon(Icons.Rounded.SkipNext, null, tint = omniBeatGlassSafeColor(Color(0xFF4ADE80)), modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (isEn) "Other Song" else "שיר אחר", color = omniBeatGlassSafeColor(Color(0xFF4ADE80)), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = {
                                            if (eliminatedIds.isEmpty()) {
                                                eliminatedIds = options.filter { it.id != activeTarget.id }.shuffled().take(2).map { it.id }.toSet()
                                            }
                                        },
                                        enabled = eliminatedIds.isEmpty(),
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.55f))
                                    ) {
                                        Text("50 / 50", color = Color(0xFFF59E0B), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4 Answer Buttons
            items(options, key = { "triv_opt_${roundNum}_${it.id}" }) { opt ->
                val isEliminated = opt.id in eliminatedIds && !revealed
                val isCorrect = opt.id == activeTarget.id
                val isPicked = opt.id == selectedOptionId
                val cardBg = when {
                    isEliminated -> Color.White.copy(alpha = 0.02f)
                    revealed && isCorrect -> omniBeatGlassSafeColor(Color(0xFF1DB954)).copy(alpha = 0.28f)
                    revealed && isPicked && !isCorrect -> Color(0xFFEF4444).copy(alpha = 0.28f)
                    else -> Color.White.copy(alpha = 0.08f)
                }
                val borderCol = when {
                    revealed && isCorrect -> omniBeatGlassSafeColor(Color(0xFF4ADE80))
                    revealed && isPicked && !isCorrect -> Color(0xFFF87171)
                    else -> Color.White.copy(alpha = 0.10f)
                }

                Surface(
                    color = cardBg,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.2.dp, borderCol),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = !revealed && !isEliminated) {
                            selectedOptionId = opt.id
                            if (isCorrect) {
                                val bonus = if (eliminatedIds.isEmpty()) 10 else 5
                                score += bonus
                                streak++
                                if (score > highScore) {
                                    highScore = score
                                    triviaPrefs.edit().putInt("high_score", highScore).apply()
                                }
                            } else {
                                streak = 0
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = opt.title,
                                color = if (isEliminated) Color.White.copy(alpha = 0.22f) else Color.White,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = opt.artist,
                                color = if (isEliminated) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.68f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (revealed && isCorrect) {
                            Icon(Icons.Rounded.CheckCircle, null, tint = omniBeatGlassSafeColor(Color(0xFF4ADE80)))
                        } else if (revealed && isPicked && !isCorrect) {
                            Icon(Icons.Rounded.Close, null, tint = Color(0xFFF87171))
                        }
                    }
                }
            }

            if (revealed) {
                item {
                    Button(
                        onClick = { startNewRound() },
                        colors = ButtonDefaults.buttonColors(containerColor = omniBeatGlassSafeColor(Color(0xFF1DB954)), contentColor = Color.Black),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text(if (isEn) "Next Song" else "לשיר הבא", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun TriviaStatChip(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        color = Color.White.copy(alpha = 0.07f),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, color = accent, fontSize = 20.sp, fontWeight = FontWeight.Black)
            Text(label, color = Color.White.copy(alpha = 0.68f), fontSize = 11.5.sp)
        }
    }
}

// =========================================================================
// TOOL 4: LIVE TAP-BPM & TEMPO / NIGHTCORE MATCHER
// =========================================================================
@Composable
private fun TapBpmMatcherPanel(
    vm: AppViewModel,
    state: UiState,
    isEn: Boolean
) {
    var tapTimestamps by remember { mutableStateOf<List<Long>>(emptyList()) }
    var targetBpm by remember { mutableFloatStateOf(130f) }
    var pulseTrigger by remember { mutableIntStateOf(0) }

    val measuredBpm: Int = remember(tapTimestamps) {
        if (tapTimestamps.size < 2) 0
        else {
            val diffs = tapTimestamps.zipWithNext { a, b -> b - a }.filter { it in 200L..2_000L }
            if (diffs.isEmpty()) 0 else (60_000.0 / diffs.average()).roundToInt().coerceIn(40, 240)
        }
    }

    val tempoCategory = remember(measuredBpm, isEn) {
        when {
            measuredBpm == 0 -> if (isEn) "Tap along with the beat" else "הקש בקצב השיר למדידה"
            measuredBpm < 85 -> if (isEn) "Chill / Ballad" else "איטי / בלדה"
            measuredBpm < 112 -> if (isEn) "Mid-Tempo Groove" else "גרוב מאוזן"
            measuredBpm < 132 -> if (isEn) "Pop / Dance" else "פופ / דאנס"
            measuredBpm < 155 -> if (isEn) "Running / Workout" else "ריצה / אימון"
            else -> if (isEn) "High-Intensity / Drum & Bass" else "אדרנלין גבוה / אקסטרים"
        }
    }

    val tapScale by animateFloatAsState(
        targetValue = if (pulseTrigger % 2 == 1) 1.05f else 1.0f,
        animationSpec = tween(110),
        label = "bpm_tap_scale"
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Now Playing Summary
        item {
            val cur = state.currentTrack
            Surface(
                color = Color.White.copy(alpha = 0.06f),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (cur != null) {
                        ArtworkImage(cur.artworkUrl, cur.title, Modifier.size(48.dp), trackId = cur.id, targetSizePx = 140)
                    } else {
                        Box(
                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.1f)),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.MusicNote, null, tint = Color.White) }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = cur?.title ?: if (isEn) "No track playing" else "אין שיר מתנגן כרגע",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isEn) "Current Speed: ${String.format(Locale.US, "%.2f", state.settings.playbackSpeed)}x"
                            else "מהירות ניגון נוכחית: ${String.format(Locale.US, "%.2f", state.settings.playbackSpeed)}x",
                            color = Color(0xFFA78BFA),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (cur != null) {
                        IconButton(onClick = { vm.togglePlayPause() }) {
                            Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Color.White)
                        }
                    }
                }
            }
        }

        // Giant Tactile Tap Pad
        item {
            Surface(
                color = Color.White.copy(alpha = 0.06f),
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(182.dp)
                            .scale(tapScale)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFF4F46E5))))
                            .border(3.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                            .clickable {
                                val now = System.currentTimeMillis()
                                val last = tapTimestamps.lastOrNull()
                                tapTimestamps = if (last != null && (now - last) > 2_500L) {
                                    listOf(now)
                                } else {
                                    (tapTimestamps + now).takeLast(9)
                                }
                                pulseTrigger++
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = if (measuredBpm > 0) "$measuredBpm" else "TAP",
                                color = Color.White,
                                fontSize = 44.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text(
                                text = if (measuredBpm > 0) "BPM" else if (isEn) "ON BEAT" else "בקצב",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Text(tempoCategory, color = Color(0xFFC4B5FD), fontSize = 13.5.sp, fontWeight = FontWeight.Bold)

                    if (tapTimestamps.isNotEmpty()) {
                        TextButton(onClick = { tapTimestamps = emptyList() }) {
                            Text(if (isEn) "Reset Taps" else "אפס מדידה", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Target BPM Speed Lock Card
        item {
            Surface(
                color = Color.White.copy(alpha = 0.06f),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = if (isEn) "Sync Song to Target BPM" else "נעילת קצב השיר ליעד BPM",
                            color = Color.White,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text("${targetBpm.roundToInt()} BPM", color = omniBeatGlassSafeColor(Color(0xFF4ADE80)), fontWeight = FontWeight.ExtraBold)
                    }
                    Slider(
                        value = targetBpm,
                        onValueChange = { targetBpm = it },
                        valueRange = 75f..180f,
                        colors = SliderDefaults.colors(thumbColor = Color(0xFF8B5CF6), activeTrackColor = Color(0xFF8B5CF6))
                    )
                    Button(
                        onClick = {
                            val ratio = (targetBpm / measuredBpm.toFloat()).coerceIn(0.60f, 1.85f)
                            val rounded = (ratio * 20f).roundToInt() / 20f
                            vm.updateSettings(state.settings.copy(playbackSpeed = rounded))
                            vm.notifyStatus(
                                if (isEn) "Playback speed matched to ${targetBpm.roundToInt()} BPM (${rounded}x)"
                                else "מהירות השיר הותאמה ל-${targetBpm.roundToInt()} BPM (${rounded}x)"
                            )
                        },
                        enabled = measuredBpm >= 45,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8B5CF6), contentColor = Color.White),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (measuredBpm >= 45) {
                                val previewSpd = ((targetBpm / measuredBpm.toFloat()).coerceIn(0.6f, 1.85f) * 20f).roundToInt() / 20f
                                if (isEn) "Match Speed (${previewSpd}x)" else "התאם מהירות שיר (${previewSpd}x)"
                            } else {
                                if (isEn) "Tap BPM above first" else "מדוד קודם BPM בהקשה למעלה"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // 1-Tap Audio Vibe Speed Presets
        item {
            Surface(
                color = Color.White.copy(alpha = 0.06f),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (isEn) "1-Tap Tempo Vibes" else "מצבי קצב מהירים בלחיצה",
                        color = Color.White,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val vibes = listOf(
                        0.82f to if (isEn) "Slowed" else "Slowed (0.82x)",
                        0.92f to if (isEn) "Chill" else "רגוע (0.92x)",
                        1.00f to if (isEn) "Normal" else "רגיל (1.0x)",
                        1.12f to if (isEn) "Upbeat" else "קצבי (1.12x)",
                        1.24f to if (isEn) "Nightcore" else "Nightcore (1.24x)"
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(vibes) { (spd, label) ->
                            val active = abs(state.settings.playbackSpeed - spd) < 0.03f
                            Surface(
                                color = if (active) omniBeatGlassSafeColor(Color(0xFF1DB954)) else Color.White.copy(alpha = 0.10f),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                    vm.updateSettings(state.settings.copy(playbackSpeed = spd))
                                    vm.notifyStatus(if (isEn) "Tempo: $label" else "קצב הוגדר: $label")
                                }
                            ) {
                                Text(
                                    text = label,
                                    color = if (active) Color.Black else Color.White,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

// =========================================================================
// TOOL 5: LYRICS SHEET & QUOTE CARD STUDIO (NATIVE HIGH-RES PNG GENERATOR WITH OMNIBEAT VECTOR LOGO)
// =========================================================================
private data class QuoteCardTheme(
    val id: String,
    val nameHe: String,
    val nameEn: String,
    val startColor: Long,
    val endColor: Long,
    val accentColor: Long,
    val isLight: Boolean = false
)

@Composable
private fun QuoteCardStudioPanel(
    vm: AppViewModel,
    state: UiState,
    isEn: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val seedTrack by SonifyCoolLabController.seedTrackForQuote.collectAsState()
    val activeTrack = seedTrack ?: state.currentTrack ?: state.likedTracks.firstOrNull()

    val themes = remember(state.dynamicAccentColor) {
        buildList {
            if (state.dynamicAccentColor != 0L) {
                val baseArgb = state.dynamicAccentColor.toInt()
                val hsv = FloatArray(3)
                android.graphics.Color.colorToHSV(baseArgb, hsv)
                val darkStart = android.graphics.Color.HSVToColor(
                    255,
                    floatArrayOf(hsv[0], hsv[1].coerceIn(0.32f, 0.85f), hsv[2].coerceIn(0.28f, 0.46f))
                )
                val darkEnd = android.graphics.Color.HSVToColor(
                    255,
                    floatArrayOf(hsv[0], (hsv[1] * 0.72f).coerceIn(0.18f, 0.65f), 0.08f)
                )
                val brightAcc = android.graphics.Color.HSVToColor(
                    255,
                    floatArrayOf(hsv[0], hsv[1].coerceIn(0.42f, 0.90f), 0.96f)
                )
                add(
                    QuoteCardTheme(
                        id = "song_dynamic",
                        nameHe = "צבע השיר",
                        nameEn = "Song Color",
                        startColor = darkStart.toLong() and 0xFFFFFFFFL,
                        endColor = darkEnd.toLong() and 0xFFFFFFFFL,
                        accentColor = brightAcc.toLong() and 0xFFFFFFFFL
                    )
                )
            }
            add(QuoteCardTheme("emerald", "ברקת לילה", "Midnight Emerald", 0xFF064E3B, 0xFF0A0F14, 0xFF4ADE80))
            add(QuoteCardTheme("paper", "דף מילים לבן", "Editorial White", 0xFFF8F6F1, 0xFFEAE6DC, 0xFF141418, isLight = true))
            add(QuoteCardTheme("sunset", "שקיעה", "Sunset Coral", 0xFF9A3412, 0xFF1F1016, 0xFFFB923C))
            add(QuoteCardTheme("cyber", "סייבר ניאון", "Cyber Neon", 0xFF3B0764, 0xFF090D16, 0xFFE879F9))
            add(QuoteCardTheme("ocean", "אוקיינוס", "Deep Ocean", 0xFF0C4A6E, 0xFF080D16, 0xFF38BDF8))
            add(QuoteCardTheme("gold", "זהב אובסידיאן", "Obsidian Gold", 0xFF422006, 0xFF0C0A09, 0xFFFACC15))
            add(QuoteCardTheme("rose", "ארגמן", "Crimson Rose", 0xFF881337, 0xFF14090E, 0xFFFB7185))
        }
    }

    var selectedThemeId by remember(activeTrack?.id) { mutableStateOf(themes.first().id) }
    val selectedTheme = themes.firstOrNull { it.id == selectedThemeId } ?: themes.first()
    var selectedLyricIndices by remember(activeTrack?.id) { mutableStateOf<Set<Int>>(emptySet()) }
    var quoteText by remember(activeTrack?.id) {
        val defaultLine = state.lyrics
            .firstOrNull { it.text.trim().length in 10..90 }
            ?.text
            ?.trim()
            ?: if (isEn) "Music hits different when you really feel it."
            else "יש שירים שפשוט עוצרים את הזמן."
        mutableStateOf(defaultLine)
    }
    var isRendering by remember { mutableStateOf(false) }
    var isExportingFullSheet by remember { mutableStateOf(false) }

    val hasFullLyricsForTrack = state.lyrics.isNotEmpty() && activeTrack?.id == state.currentTrack?.id
    val cardTextColor = if (selectedTheme.isLight) Color(0xFF121216) else Color.White
    val cardSubTextColor = if (selectedTheme.isLight) Color(0xFF3A3A44) else Color.White.copy(alpha = 0.76f)
    val previewMarkStyle = if (selectedTheme.isLight) OmniBeatMonoMarkStyle.SOLID_INVERTED else OmniBeatMonoMarkStyle.GLASS_OUTLINE

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Live Styled Quote / Lyrics Card Preview
        item {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = Color.Transparent,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(selectedTheme.startColor), Color(selectedTheme.endColor))
                        )
                    )
                    .border(
                        1.dp,
                        if (selectedTheme.isLight) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.14f),
                        RoundedCornerShape(26.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (activeTrack != null) {
                            ArtworkImage(
                                url = activeTrack.artworkUrl,
                                contentDescription = activeTrack.title,
                                trackId = activeTrack.id,
                                modifier = Modifier.size(54.dp).clip(RoundedCornerShape(12.dp))
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeTrack?.title ?: if (isEn) "Your Track" else "השיר שלך",
                                color = cardTextColor,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = activeTrack?.artist ?: "OmniBeat",
                                color = cardSubTextColor,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        androidx.compose.foundation.Canvas(modifier = Modifier.size(28.dp)) {
                            drawOmniBeatVectorMarkMonochrome(
                                isLightBackground = selectedTheme.isLight,
                                style = previewMarkStyle,
                                primaryColor = Color(selectedTheme.startColor),
                                secondaryColor = Color(selectedTheme.endColor),
                                accentColor = Color(selectedTheme.accentColor)
                            )
                        }
                    }

                    Text(
                        text = quoteText.ifBlank { if (isEn) "Write your quote below..." else "כתוב ציטוט או בחר שורות למטה..." },
                        color = cardTextColor,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = 29.sp
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            androidx.compose.foundation.Canvas(modifier = Modifier.size(18.dp)) {
                                drawOmniBeatVectorMarkMonochrome(
                                    isLightBackground = selectedTheme.isLight,
                                    style = previewMarkStyle,
                                    primaryColor = Color(selectedTheme.startColor),
                                    secondaryColor = Color(selectedTheme.endColor),
                                    accentColor = Color(selectedTheme.accentColor)
                                )
                            }
                            Text(
                                "OMNIBEAT",
                                color = Color(selectedTheme.accentColor),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.4.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .height(3.dp)
                                .width(42.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color(selectedTheme.accentColor))
                        )
                    }
                }
            }
        }

        // Theme Swatches
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(themes) { th ->
                    val active = selectedTheme.id == th.id
                    Surface(
                        color = Color.Transparent,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(if (active) 2.dp else 1.dp, if (active) Color.White else Color.White.copy(alpha = 0.2f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Brush.linearGradient(listOf(Color(th.startColor), Color(th.endColor))))
                            .clickable { selectedThemeId = th.id }
                    ) {
                        Text(
                            text = if (isEn) th.nameEn else th.nameHe,
                            color = if (th.isLight) Color(0xFF121216) else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        // Custom Quote Editor
        item {
            OutlinedTextField(
                value = quoteText,
                onValueChange = { if (it.length <= 240) quoteText = it },
                label = { Text(if (isEn) "Quote or Lyrics Text" else "טקסט הציטוט / המילים") },
                minLines = 2,
                maxLines = 5,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = if (selectedTheme.isLight) Color.White else Color(selectedTheme.accentColor),
                    unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Save & Share Quote Card + Export Full Lyrics Sheet Buttons
        item {
            val primaryBtnBg = if (selectedTheme.isLight) Color.White else Color(selectedTheme.accentColor)
            val primaryBtnFg = Color.Black
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        if (isRendering || isExportingFullSheet || quoteText.isBlank()) return@Button
                        isRendering = true
                        scope.launch {
                            val uri = renderAndSaveQuoteCardPng(
                                context = context,
                                track = activeTrack,
                                quote = quoteText.trim(),
                                theme = selectedTheme
                            )
                            isRendering = false
                            if (uri != null) {
                                vm.notifyStatus(if (isEn) "Saved PNG card to Gallery!" else "כרטיסיית המילים נשמרה בגלריה!")
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/png"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(shareIntent, if (isEn) "Share Lyrics Card" else "שתף כרטיסיית מילים"))
                                }
                            } else {
                                vm.notifyStatus(if (isEn) "Could not save image" else "לא ניתן היה לשמור את התמונה")
                            }
                        }
                    },
                    enabled = !isRendering && !isExportingFullSheet && quoteText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = primaryBtnBg, contentColor = primaryBtnFg),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    if (isRendering) {
                        CircularProgressIndicator(color = primaryBtnFg, strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
                    } else {
                        Icon(Icons.Rounded.Share, null, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isEn) "Save & Share Lyrics Card (PNG)" else "שמור ושתף כרטיסיית ציטוט (PNG)", fontWeight = FontWeight.ExtraBold)
                    }
                }

                if (hasFullLyricsForTrack) {
                    OutlinedButton(
                        onClick = {
                            if (isRendering || isExportingFullSheet) return@OutlinedButton
                            isExportingFullSheet = true
                            scope.launch {
                                val allLines = state.lyrics.map { it.text.trim() }.filter { it.isNotBlank() }
                                val uri = renderAndSaveFullLyricsSheetPng(
                                    context = context,
                                    track = activeTrack,
                                    lyricLines = allLines,
                                    theme = selectedTheme
                                )
                                isExportingFullSheet = false
                                if (uri != null) {
                                    vm.notifyStatus(if (isEn) "Full lyrics sheet saved to Gallery!" else "דף המילים המלא נשמר בגלריה!")
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/png"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(shareIntent, if (isEn) "Share Full Lyrics Sheet" else "שתף דף מילים מלא"))
                                    }
                                } else {
                                    vm.notifyStatus(if (isEn) "Could not export lyrics sheet" else "לא ניתן היה לייצא את דף המילים")
                                }
                            }
                        },
                        enabled = !isRendering && !isExportingFullSheet,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.2.dp, primaryBtnBg.copy(alpha = 0.72f)),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        if (isExportingFullSheet) {
                            CircularProgressIndicator(color = primaryBtnBg, strokeWidth = 2.2.dp, modifier = Modifier.size(18.dp))
                        } else {
                            Icon(Icons.Rounded.Description, null, tint = primaryBtnBg, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isEn) "Export Full Lyrics Sheet (${state.lyrics.size} lines)" else "ייצא דף מילים מלא (${state.lyrics.size} שורות)",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }

        // Pick lines directly from current track's synced lyrics (if available)
        if (hasFullLyricsForTrack) {
            item {
                Text(
                    text = if (isEn) "Tap lines from song lyrics (up to 4):" else "או בחר עד 4 שורות מתוך מילות השיר:",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            itemsIndexed(state.lyrics.take(60)) { idx, line ->
                val picked = idx in selectedLyricIndices
                Surface(
                    color = if (picked) (if (selectedTheme.isLight) Color.White.copy(alpha = 0.20f) else Color(selectedTheme.accentColor).copy(alpha = 0.22f)) else Color.White.copy(alpha = 0.05f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                        val next = if (picked) {
                            selectedLyricIndices - idx
                        } else if (selectedLyricIndices.size < 4) {
                            selectedLyricIndices + idx
                        } else selectedLyricIndices
                        selectedLyricIndices = next
                        val merged = next.sorted().mapNotNull { state.lyrics.getOrNull(it)?.text?.trim() }.joinToString("\n")
                        if (merged.isNotBlank()) quoteText = merged
                    }
                ) {
                    Text(
                        text = line.text,
                        color = if (picked) Color.White else Color.White.copy(alpha = 0.72f),
                        fontSize = 13.5.sp,
                        fontWeight = if (picked) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

private fun loadTrackArtworkForExport(context: Context, track: Track?): Bitmap? {
    return track?.let { t ->
        val localFile: File? = OfflineArtworkStore.getLocalArtworkFile(context, t.id)
        localFile?.takeIf { it.exists() && it.length() > 256L }?.let { BitmapFactory.decodeFile(it.absolutePath) }
            ?: t.artworkUrl.takeIf { it.startsWith("http") }?.let { url ->
                runCatching {
                    val conn = URL(url).openConnection().apply {
                        connectTimeout = 5_000
                        readTimeout = 6_000
                        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
                    }
                    conn.getInputStream().use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }
    }
}

private fun saveExportBitmapToGallery(context: Context, bmp: Bitmap, fileName: String): Uri? {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/OmniBeat")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
    val resolver = context.applicationContext.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
    resolver.openOutputStream(uri)?.use { out ->
        bmp.compress(Bitmap.CompressFormat.PNG, 96, out)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }
    return uri
}

private suspend fun renderAndSaveQuoteCardPng(
    context: Context,
    track: Track?,
    quote: String,
    theme: QuoteCardTheme
): Uri? = withContext(Dispatchers.IO) {
    runCatching {
        val w = 1080
        val h = 1350
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val isLight = theme.isLight
        val primaryInk = if (isLight) android.graphics.Color.rgb(18, 18, 22) else android.graphics.Color.WHITE
        val secondaryInk = if (isLight) android.graphics.Color.argb(190, 28, 28, 36) else android.graphics.Color.argb(200, 255, 255, 255)
        val markStyle = if (isLight) OmniBeatMonoMarkStyle.SOLID_INVERTED else OmniBeatMonoMarkStyle.GLASS_OUTLINE

        // 1. Sleek Gradient Background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                theme.startColor.toInt(),
                theme.endColor.toInt(),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        // 2. Subtle Elevated Glass Inner Card
        val cardRect = RectF(72f, 96f, w - 72f, h - 96f)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLight) android.graphics.Color.argb(215, 255, 255, 255) else android.graphics.Color.argb(46, 255, 255, 255)
        }
        canvas.drawRoundRect(cardRect, 56f, 56f, cardPaint)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = if (isLight) android.graphics.Color.argb(38, 16, 16, 22) else android.graphics.Color.argb(65, 255, 255, 255)
        }
        canvas.drawRoundRect(cardRect, 56f, 56f, borderPaint)

        // 3. Load Artwork Thumbnail
        val artBmp = loadTrackArtworkForExport(context, track)
        val padX = 132f
        val artTop = 166f
        val artSize = 156f
        if (artBmp != null) {
            val scaled = Bitmap.createScaledBitmap(artBmp, artSize.toInt(), artSize.toInt(), true)
            val clipPath = android.graphics.Path().apply {
                addRoundRect(RectF(padX, artTop, padX + artSize, artTop + artSize), 28f, 28f, android.graphics.Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawBitmap(scaled, padX, artTop, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
            if (scaled !== artBmp) scaled.recycle()
        }

        // 4. Track Title, Artist & Adapted Vector OmniBeat Emblem (Top-Right)
        val textLeft = if (artBmp != null) padX + artSize + 36f else padX
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
            textSize = 44f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val artistPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryInk
            textSize = 34f
        }
        val titleStr = (track?.title ?: "OmniBeat").take(28)
        val artistStr = (track?.artist ?: "").take(34)
        canvas.drawText(titleStr, textLeft, artTop + 66f, titlePaint)
        if (artistStr.isNotBlank()) {
            canvas.drawText(artistStr, textLeft, artTop + 120f, artistPaint)
        }
        drawOmniBeatVectorMarkMonochromeNative(
            canvas = canvas,
            cx = w - padX - 42f,
            cy = artTop + 76f,
            radius = 40f,
            isLightBackground = isLight,
            style = markStyle,
            primaryColorArgb = theme.startColor.toInt(),
            secondaryColorArgb = theme.endColor.toInt(),
            accentColorArgb = theme.accentColor.toInt()
        )

        // 5. Quote / Lyrics Body (StaticLayout handles RTL Hebrew & multiline cleanly!)
        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
            textSize = if (quote.length > 120) 54f else 66f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyWidth = (w - 264).coerceAtLeast(300)
        val layout = StaticLayout.Builder
            .obtain(quote, 0, quote.length, quotePaint, bodyWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(18f, 1.0f)
            .setMaxLines(8)
            .build()
        canvas.save()
        val bodyY = 430f + ((650f - layout.height).coerceAtLeast(0f) / 2f)
        canvas.translate(padX, bodyY)
        layout.draw(canvas)
        canvas.restore()

        // 6. Adapted Footer Branding with New Monochrome OmniBeat Vector Logo
        val footerCy = h - 178f
        drawOmniBeatVectorMarkMonochromeNative(
            canvas = canvas,
            cx = padX + 26f,
            cy = footerCy,
            radius = 26f,
            isLightBackground = isLight,
            style = markStyle,
            primaryColorArgb = theme.startColor.toInt(),
            secondaryColorArgb = theme.endColor.toInt(),
            accentColorArgb = theme.accentColor.toInt()
        )
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.accentColor.toInt()
            textSize = 34f
            letterSpacing = 0.14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("OMNIBEAT", padX + 70f, footerCy + 12f, accentPaint)
        val barRect = RectF(w - padX - 140f, footerCy - 6f, w - padX, footerCy + 6f)
        canvas.drawRoundRect(barRect, 6f, 6f, accentPaint)

        val uri = saveExportBitmapToGallery(context, bmp, "OmniBeat_Lyrics_Card_${System.currentTimeMillis()}.png")
        bmp.recycle()
        uri
    }.getOrNull()
}

private suspend fun renderAndSaveFullLyricsSheetPng(
    context: Context,
    track: Track?,
    lyricLines: List<String>,
    theme: QuoteCardTheme
): Uri? = withContext(Dispatchers.IO) {
    runCatching {
        if (lyricLines.isEmpty()) return@runCatching null
        val w = 1080
        val padX = 112f
        val bodyWidth = (w - (padX * 2f).toInt()).coerceAtLeast(400)
        val isLight = theme.isLight
        val primaryInk = if (isLight) android.graphics.Color.rgb(18, 18, 22) else android.graphics.Color.WHITE
        val secondaryInk = if (isLight) android.graphics.Color.argb(190, 28, 28, 36) else android.graphics.Color.argb(200, 255, 255, 255)
        val markStyle = if (isLight) OmniBeatMonoMarkStyle.SOLID_INVERTED else OmniBeatMonoMarkStyle.GLASS_OUTLINE

        val bodyText = lyricLines.take(120).joinToString("\n")
        val lyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryInk
            textSize = when {
                lyricLines.size > 65 -> 34f
                lyricLines.size > 38 -> 38f
                else -> 44f
            }
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyLayout = StaticLayout.Builder
            .obtain(bodyText, 0, bodyText.length, lyricPaint, bodyWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(16f, 1.0f)
            .build()

        val headerBottom = 380f
        val footerHeight = 190f
        val totalHeight = (headerBottom + bodyLayout.height + footerHeight).toInt().coerceIn(1350, 6400)

        val bmp = Bitmap.createBitmap(w, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        // 1. Background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), totalHeight.toFloat(),
                theme.startColor.toInt(),
                theme.endColor.toInt(),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), totalHeight.toFloat(), bgPaint)

        // 2. Crisp Sheet Card
        val cardRect = RectF(56f, 64f, w - 56f, totalHeight - 64f)
        canvas.drawRoundRect(
            cardRect, 48f, 48f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isLight) android.graphics.Color.argb(228, 255, 255, 255) else android.graphics.Color.argb(42, 255, 255, 255)
            }
        )
        canvas.drawRoundRect(
            cardRect, 48f, 48f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3f
                color = if (isLight) android.graphics.Color.argb(38, 16, 16, 22) else android.graphics.Color.argb(62, 255, 255, 255)
            }
        )

        // 3. Header: Artwork + Song Title/Artist + New Monochrome Vector OmniBeat Logo
        val artBmp = loadTrackArtworkForExport(context, track)
        val artTop = 128f
        val artSize = 148f
        if (artBmp != null) {
            val scaled = Bitmap.createScaledBitmap(artBmp, artSize.toInt(), artSize.toInt(), true)
            val clipPath = android.graphics.Path().apply {
                addRoundRect(RectF(padX, artTop, padX + artSize, artTop + artSize), 24f, 24f, android.graphics.Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawBitmap(scaled, padX, artTop, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
            if (scaled !== artBmp) scaled.recycle()
        }

        val textLeft = if (artBmp != null) padX + artSize + 32f else padX
        canvas.drawText(
            (track?.title ?: "OmniBeat").take(30),
            textLeft,
            artTop + 62f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = primaryInk
                textSize = 42f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
        )
        val artistStr = (track?.artist ?: "").take(36)
        if (artistStr.isNotBlank()) {
            canvas.drawText(
                artistStr,
                textLeft,
                artTop + 112f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = secondaryInk
                    textSize = 32f
                }
            )
        }
        drawOmniBeatVectorMarkMonochromeNative(
            canvas = canvas,
            cx = w - padX - 40f,
            cy = artTop + 74f,
            radius = 38f,
            isLightBackground = isLight,
            style = markStyle,
            primaryColorArgb = theme.startColor.toInt(),
            secondaryColorArgb = theme.endColor.toInt(),
            accentColorArgb = theme.accentColor.toInt()
        )

        // Divider line beneath header
        canvas.drawLine(
            padX, 326f, w - padX, 326f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isLight) android.graphics.Color.argb(38, 16, 16, 22) else android.graphics.Color.argb(60, 255, 255, 255)
                strokeWidth = 2.5f
            }
        )

        // 4. Full Lyrics Body
        canvas.save()
        canvas.translate(padX, headerBottom)
        bodyLayout.draw(canvas)
        canvas.restore()

        // 5. Footer with Adapted Monochrome OmniBeat Vector Logo
        val footerCy = totalHeight - 130f
        drawOmniBeatVectorMarkMonochromeNative(
            canvas = canvas,
            cx = padX + 24f,
            cy = footerCy,
            radius = 24f,
            isLightBackground = isLight,
            style = markStyle,
            primaryColorArgb = theme.startColor.toInt(),
            secondaryColorArgb = theme.endColor.toInt(),
            accentColorArgb = theme.accentColor.toInt()
        )
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.accentColor.toInt()
            textSize = 32f
            letterSpacing = 0.14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("OMNIBEAT • LYRICS", padX + 64f, footerCy + 11f, accentPaint)
        canvas.drawRoundRect(RectF(w - padX - 120f, footerCy - 5f, w - padX, footerCy + 5f), 5f, 5f, accentPaint)

        val uri = saveExportBitmapToGallery(context, bmp, "OmniBeat_Lyrics_Sheet_${System.currentTimeMillis()}.png")
        bmp.recycle()
        uri
    }.getOrNull()
}

@Composable
private fun CoolToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Color.White.copy(alpha = 0.62f), fontSize = 11.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = omniBeatGlassSafeColor(Color(0xFF4ADE80)))
        )
    }
}
