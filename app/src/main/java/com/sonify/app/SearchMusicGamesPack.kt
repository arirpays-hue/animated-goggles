@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// =====================================================================
// MAGIC TILES — LIKED SONGS RHYTHM PIANO GAME (ONLY ON 2 SPECIFIC QUERIES)
// =====================================================================

fun isMusicGamesSearchQuery(rawQuery: String): Boolean {
    val q = rawQuery.trim().lowercase().replace(Regex("\\s+"), " ")
    return q == "תווי השיר" || q == "magic tiles"
}

private enum class TilesSpeedMode(
    val labelHe: String,
    val labelEn: String,
    val baseSpeedNorm: Float, // screen-heights per second
    val maxSpeedNorm: Float,
    val spawnBeatSec: Float
) {
    NORMAL("רגיל", "Normal", 0.56f, 0.96f, 0.44f),
    FAST("מהיר", "Fast", 0.72f, 1.18f, 0.35f),
    INSANE("מטורף", "Insane", 0.90f, 1.42f, 0.28f);

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

private enum class TilesGamePhase { READY, PLAYING, PAUSED, GAME_OVER }

private enum class TileKind { NORMAL, LONG_HOLD, GOLDEN }

private class FallingPianoTile(
    val id: Long,
    val lane: Int,            // 0..3
    var topY: Float,          // normalized 0f (top) .. 1f (bottom)
    val heightNorm: Float,    // normalized height
    val kind: TileKind,
    var isHit: Boolean = false,
    var isHolding: Boolean = false,
    var holdProgress: Float = 0f, // 0f..1f fill while holding long tile
    var hitFade: Float = 1f,      // fades out smoothly after hit
    var missed: Boolean = false
) {
    val bottomY: Float get() = topY + heightNorm
}

private class TileSparkParticle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var life: Float,
    var radius: Float,
    val color: Color
)

private class TileShockwaveRing(
    val x: Float,
    val y: Float,
    var progress: Float,
    val color: Color
)

private data class TileJudgementPopup(
    val id: Long,
    val text: String,
    val color: Color,
    val createdAtSec: Float
)

private object MagicTilesHighScoreStore {
    private const val PREF_NAME = "sonify_magic_tiles_v1"
    private const val KEY_BEST = "best_score"

    fun getBest(context: Context): Int {
        return context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_BEST, 0)
    }

    fun updateBest(context: Context, score: Int): Int {
        val prev = getBest(context)
        if (score > prev) {
            context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_BEST, score)
                .apply()
            return score
        }
        return prev
    }
}

/**
 * Ultra-subtle crystal piano accent chime played on tile taps so tapping feels crisp
 * without overpowering the user's real Liked Songs playlist!
 */
private object MagicTilesTactileChime {
    private const val SAMPLE_RATE = 22050
    private val scaleHz = doubleArrayOf(523.25, 587.33, 659.25, 783.99, 880.00, 1046.50)

    fun playTapAccent(lane: Int, isGolden: Boolean, isMiss: Boolean) {
        val freq = when {
            isMiss -> 155.56
            isGolden -> 1046.50
            else -> scaleHz[(lane + Random.nextInt(0, 2)).coerceIn(0, scaleHz.lastIndex)]
        }
        val durationMs = if (isMiss) 140 else 95
        val gain = if (isMiss) 0.22 else if (isGolden) 0.16 else 0.11
        val count = (SAMPLE_RATE * durationMs) / 1000
        if (count <= 32) return
        val pcm = ShortArray(count)
        val w1 = 2.0 * PI * freq
        val w2 = 2.0 * PI * (freq * 2.0)

        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE.toDouble()
            val p = i.toDouble() / count.toDouble()
            val env = min(1.0, p / 0.06) * (1.0 - p) * (1.0 - p)
            val s = if (isMiss) {
                (sin(w1 * t) + 0.5 * sin(w1 * 1.07 * t)) * env
            } else {
                (0.75 * sin(w1 * t) + 0.25 * sin(w2 * t)) * env
            }
            pcm[i] = (s * gain * Short.MAX_VALUE).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }

        Thread {
            runCatching {
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val trk = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(max(minBuf, pcm.size * 2))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                trk.write(pcm, 0, pcm.size)
                trk.play()
                Thread.sleep((durationMs + 40).toLong())
                trk.stop()
                trk.release()
            }
        }.start()
    }
}

// =====================================================================
// SEARCH HERO CARD FOR MAGIC TILES
// =====================================================================

@Composable
fun SearchGamesDiscoveryCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val str = state.strings
    val isEn = str.isEn
    val lg = LocalLiquidGlass.current
    val context = LocalContext.current
    val bestScore = remember(state.searchQuery) { MagicTilesHighScoreStore.getBest(context) }
    var showMagicTiles by remember { mutableStateOf(false) }

    val likedCount = remember(state.likedTracks) {
        state.likedTracks.count { !it.isPodcastOrAudiobook }
    }

    val auraAnim by rememberInfiniteTransition(label = "mt_card_aura").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400), AnimRepeatMode.Reverse),
        label = "mt_card_f"
    )

    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.SportsEsports, null, tint = Color(0xFF38C6FF), modifier = Modifier.size(18.dp))
                Text(
                    text = str.t("Magic Tiles • השירים שאהבת", "Magic Tiles • Your Liked Songs"),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.Black,
                    fontSize = 16.5.sp
                )
            }
            if (bestScore > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFFFFD54F).copy(alpha = 0.18f))
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text(
                        str.t("שיא: $bestScore", "Best: $bestScore"),
                        color = Color(0xFFFFD54F),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 24.dp, tintColor = Color(0xFF38C6FF), tintStrength = 0.24f, activeGlow = true)
                    else Modifier
                )
                .clickable { showMagicTiles = true },
            shape = RoundedCornerShape(if (lg.isActive) 24.dp else 20.dp),
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else Color(0xFF0C1224))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                lerp(Color(0xFF101D3E), Color(0xFF1E1348), auraAnim),
                                Color(0xFF120C2B),
                                lerp(Color(0xFF0A2438), Color(0xFF281242), auraAnim)
                            )
                        )
                    )
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Mini 4-lane Magic Tiles graphic icon
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF090D1A))
                            .border(
                                width = 1.5.dp,
                                brush = Brush.linearGradient(listOf(Color(0xFF38C6FF), Color(0xFFFF52B5))),
                                shape = RoundedCornerShape(16.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize().padding(5.dp)) {
                            val lw = size.width / 4f
                            for (i in 1..3) {
                                drawLine(
                                    color = Color.White.copy(alpha = 0.16f),
                                    start = Offset(lw * i, 0f),
                                    end = Offset(lw * i, size.height),
                                    strokeWidth = 1f
                                )
                            }
                            val tiles = listOf(
                                Triple(0, 0.56f, Color(0xFF38C6FF)),
                                Triple(2, 0.22f, Color(0xFFC084FC)),
                                Triple(1, 0.04f, Color(0xFFFF52B5)),
                                Triple(3, 0.44f, Color(0xFF2EE6A6))
                            )
                            tiles.forEach { (lane, yFrac, col) ->
                                drawRoundRect(
                                    brush = Brush.verticalGradient(listOf(col, col.copy(alpha = 0.55f))),
                                    topLeft = Offset(lane * lw + 1.5f, size.height * yFrac),
                                    size = Size(lw - 3f, size.height * 0.36f),
                                    cornerRadius = CornerRadius(4f, 4f)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = str.t("אריחי קסם • Magic Tiles", "Magic Tiles Rhythm"),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.Black,
                            fontSize = 17.sp
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (likedCount > 0) {
                                str.t(
                                    "מנגן את $likedCount השירים שאהבת • לחץ על האריחים כדי להמשיך את המוזיקה!",
                                    "Plays your $likedCount Liked Songs • Tap tiles to keep the music flowing!"
                                )
                            } else {
                                str.t(
                                    "לחץ על האריחים הנופלים בקצב המוזיקה עם אפקטים מרהיבים!",
                                    "Tap falling neon piano tiles in rhythm with dazzling effects!"
                                )
                            },
                            color = Color(0xFFC4DAFA),
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Brush.linearGradient(listOf(Color(0xFF38C6FF), Color(0xFFC084FC))))
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFF050812), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(str.t("שחק", "Play"), color = Color(0xFF050812), fontWeight = FontWeight.Black, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }

    if (showMagicTiles) {
        MagicTilesLikedSongsDialog(
            state = state,
            vm = vm,
            onDismiss = { showMagicTiles = false }
        )
    }
}

// =====================================================================
// FULL-SCREEN BREATHTAKING MAGIC TILES 3 GAME ENGINE (60 FPS + MULTI-TOUCH)
// =====================================================================

@Composable
fun MagicTilesLikedSongsDialog(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val likedPool = remember(state.likedTracks, state.recentTracks, state.trendingSongs) {
        val liked = state.likedTracks.filterNot { it.isPodcastOrAudiobook }
        if (liked.isNotEmpty()) liked
        else (state.recentTracks + state.trendingSongs).filterNot { it.isPodcastOrAudiobook }.distinctBy { it.id }
    }
    val usingLikedPlaylist = remember(state.likedTracks) {
        state.likedTracks.any { !it.isPodcastOrAudiobook }
    }

    val latestState by rememberUpdatedState(state)
    val latestPool by rememberUpdatedState(likedPool)

    var phase by remember { mutableStateOf(TilesGamePhase.READY) }
    var speedMode by remember { mutableStateOf(TilesSpeedMode.NORMAL) }
    var accentSfxEnabled by remember { mutableStateOf(true) }

    var score by remember { mutableIntStateOf(0) }
    var bestScore by remember { mutableIntStateOf(MagicTilesHighScoreStore.getBest(context)) }
    var combo by remember { mutableIntStateOf(0) }
    var maxCombo by remember { mutableIntStateOf(0) }
    var lives by remember { mutableIntStateOf(3) }
    var perfectCount by remember { mutableIntStateOf(0) }
    var greatCount by remember { mutableIntStateOf(0) }
    var missCount by remember { mutableIntStateOf(0) }
    var musicWaitingForTap by remember { mutableStateOf(false) }

    // 60 FPS Mutable Game World State (zero per-frame allocations in UI tree!)
    val tiles = remember { mutableListOf<FallingPianoTile>() }
    val particles = remember { mutableListOf<TileSparkParticle>() }
    val shockwaves = remember { mutableListOf<TileShockwaveRing>() }
    val laneFlash = remember { FloatArray(4) }
    val laneErrorFlash = remember { FloatArray(4) }
    val activePointerToTileId = remember { HashMap<Long, Long>() }

    var nextTileId by remember { mutableLongStateOf(1L) }
    var lastSpawnLane by remember { mutableIntStateOf(-1) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var spawnAccumulatorSec by remember { mutableFloatStateOf(0f) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var boardWidthPx by remember { mutableFloatStateOf(1f) }
    var boardHeightPx by remember { mutableFloatStateOf(1f) }
    var judgementPopup by remember { mutableStateOf<TileJudgementPopup?>(null) }

    val screenShakeX = remember { Animatable(0f) }
    val scorePopScale = remember { Animatable(1f) }

    val hitLineNorm = 0.78f
    val albumGlow = Color(state.dynamicAccentColor)

    val starCount = remember(score) {
        when {
            score >= 1600 -> 3
            score >= 700 -> 2
            score >= 220 -> 1
            else -> 0
        }
    }
    val crownCount = remember(score) {
        when {
            score >= 4800 -> 3
            score >= 3400 -> 2
            score >= 2400 -> 1
            else -> 0
        }
    }
    val feverLevel = when {
        combo >= 30 -> 2 // HYPER PRISM FEVER
        combo >= 15 -> 1 // ELECTRIC FEVER
        else -> 0
    }

    // Restore player volume when closing the game dialog
    DisposableEffect(Unit) {
        onDispose {
            runCatching { vm.audioEngine.player.volume = 1f }
        }
    }

    // Pause music initially when entering READY phase so tapping START visibly launches the Liked Songs!
    LaunchedEffect(Unit) {
        if (latestState.isPlaying) {
            vm.togglePlayPause()
        }
    }

    fun ensureLikedMusicPlaying() {
        val pool = latestPool
        if (pool.isEmpty()) return
        val cur = latestState.currentTrack
        val inPool = cur != null && pool.any { it.id == cur.id }
        runCatching { vm.audioEngine.player.volume = 1f }
        if (inPool) {
            if (!latestState.isPlaying) {
                vm.togglePlayPause()
            }
        } else {
            vm.playTrack(pool.first(), pool, autoPlay = true)
        }
        musicWaitingForTap = false
    }

    fun pauseLikedMusicForMissOrEnd() {
        if (latestState.isPlaying) {
            vm.togglePlayPause()
        }
    }

    fun spawnHitParticles(cx: Float, cy: Float, color: Color, count: Int) {
        for (i in 0 until count) {
            val angle = Random.nextDouble(0.0, 2.0 * PI)
            val spd = Random.nextFloat() * 440f + 120f
            particles.add(
                TileSparkParticle(
                    x = cx,
                    y = cy,
                    vx = (cos(angle) * spd).toFloat(),
                    vy = (sin(angle) * spd - 140f).toFloat(),
                    life = 1f,
                    radius = Random.nextFloat() * 4.5f + 2.2f,
                    color = if (i % 3 == 0) Color.White else color
                )
            )
        }
        shockwaves.add(TileShockwaveRing(x = cx, y = cy, progress = 0f, color = color))
        if (particles.size > 160) {
            particles.subList(0, particles.size - 160).clear()
        }
        if (shockwaves.size > 24) {
            shockwaves.subList(0, shockwaves.size - 24).clear()
        }
    }

    fun pushJudgement(label: String, color: Color) {
        judgementPopup = TileJudgementPopup(
            id = System.nanoTime(),
            text = label,
            color = color,
            createdAtSec = elapsedSec
        )
    }

    fun triggerShake() {
        scope.launch {
            screenShakeX.snapTo(-14f)
            screenShakeX.animateTo(13f, tween(55))
            screenShakeX.animateTo(-8f, tween(55))
            screenShakeX.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 480f))
        }
    }

    fun popScoreBadge() {
        scope.launch {
            scorePopScale.snapTo(1.16f)
            scorePopScale.animateTo(1f, spring(dampingRatio = 0.52f, stiffness = 500f))
        }
    }

    fun registerMistake(lane: Int, labelHe: String, labelEn: String) {
        if (phase != TilesGamePhase.PLAYING) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (accentSfxEnabled) MagicTilesTactileChime.playTapAccent(lane, isGolden = false, isMiss = true)
        if (lane in 0..3) laneErrorFlash[lane] = 1f
        combo = 0
        missCount++
        lives = (lives - 1).coerceAtLeast(0)
        triggerShake()
        pushJudgement(if (isEn) labelEn else labelHe, Color(0xFFFF5252))

        // Pause the music so the player must tap the next tile to keep music going!
        pauseLikedMusicForMissOrEnd()

        if (lives <= 0) {
            phase = TilesGamePhase.GAME_OVER
            musicWaitingForTap = false
            bestScore = MagicTilesHighScoreStore.updateBest(context, score)
        } else {
            musicWaitingForTap = true
        }
    }

    fun spawnNextTile(initialTopY: Float = -0.24f) {
        val candidateLanes = (0..3).filter { it != lastSpawnLane }
        val lane = candidateLanes.random()
        lastSpawnLane = lane

        val roll = Random.nextFloat()
        val kind = when {
            score >= 160 && roll < 0.12f -> TileKind.GOLDEN
            roll < 0.34f -> TileKind.LONG_HOLD
            else -> TileKind.NORMAL
        }
        val hNorm = when (kind) {
            TileKind.LONG_HOLD -> Random.nextFloat() * 0.14f + 0.32f
            TileKind.GOLDEN -> 0.21f
            TileKind.NORMAL -> 0.22f
        }
        tiles.add(
            FallingPianoTile(
                id = nextTileId++,
                lane = lane,
                topY = initialTopY - hNorm,
                heightNorm = hNorm,
                kind = kind
            )
        )

        // Occasional exciting 2-finger chord at higher scores
        if (score >= 550 && kind == TileKind.NORMAL && Random.nextFloat() < 0.16f) {
            val chordLane = (0..3).filter { it != lane }.random()
            tiles.add(
                FallingPianoTile(
                    id = nextTileId++,
                    lane = chordLane,
                    topY = initialTopY - hNorm,
                    heightNorm = hNorm,
                    kind = TileKind.NORMAL
                )
            )
        }
    }

    fun resetAndPrepareReady() {
        tiles.clear()
        particles.clear()
        shockwaves.clear()
        activePointerToTileId.clear()
        for (i in 0..3) {
            laneFlash[i] = 0f
            laneErrorFlash[i] = 0f
        }
        score = 0
        combo = 0
        maxCombo = 0
        lives = 3
        perfectCount = 0
        greatCount = 0
        missCount = 0
        elapsedSec = 0f
        spawnAccumulatorSec = 0f
        judgementPopup = null
        musicWaitingForTap = false
        lastSpawnLane = -1
        phase = TilesGamePhase.READY
        pauseLikedMusicForMissOrEnd()
    }

    fun startFromTap(startLane: Int) {
        tiles.clear()
        particles.clear()
        shockwaves.clear()
        activePointerToTileId.clear()
        score = 0
        combo = 0
        maxCombo = 0
        lives = 3
        perfectCount = 0
        greatCount = 0
        missCount = 0
        elapsedSec = 0f
        spawnAccumulatorSec = 0f
        lastSpawnLane = startLane

        // Seed 3 staggered upcoming tiles immediately above the start line so rhythm flows from frame 1!
        spawnNextTile(initialTopY = 0.44f)
        spawnNextTile(initialTopY = 0.16f)
        spawnNextTile(initialTopY = -0.14f)

        phase = TilesGamePhase.PLAYING
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (accentSfxEnabled) MagicTilesTactileChime.playTapAccent(startLane, isGolden = true, isMiss = false)
        val laneW = boardWidthPx / 4f
        laneFlash[startLane.coerceIn(0, 3)] = 1f
        spawnHitParticles(
            cx = (startLane + 0.5f) * laneW,
            cy = boardHeightPx * hitLineNorm,
            color = Color(0xFF38C6FF),
            count = 20
        )
        pushJudgement(if (isEn) "LET'S GO!" else "מתחילים!", Color(0xFF38C6FF))
        ensureLikedMusicPlaying()
    }

    // 60 FPS Delta-Time Physics, Spawner & Particle Loop
    LaunchedEffect(phase, speedMode) {
        if (phase != TilesGamePhase.PLAYING) return@LaunchedEffect
        var lastFrameNs = 0L
        while (phase == TilesGamePhase.PLAYING) {
            withFrameNanos { nowNs ->
                if (lastFrameNs == 0L) {
                    lastFrameNs = nowNs
                    return@withFrameNanos
                }
                val dt = ((nowNs - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastFrameNs = nowNs
                elapsedSec += dt

                // Speed smoothly ramps up as score rises (classic Magic Tiles progression)
                val ramp = (score / 3200f).coerceIn(0f, 1f)
                val currentSpeed = speedMode.baseSpeedNorm + (speedMode.maxSpeedNorm - speedMode.baseSpeedNorm) * ramp
                val beatInterval = (speedMode.spawnBeatSec * (1f - ramp * 0.28f)).coerceAtLeast(0.20f)

                spawnAccumulatorSec += dt
                val highestTopY = tiles.minOfOrNull { it.topY } ?: 1f
                if (spawnAccumulatorSec >= beatInterval && highestTopY > -0.02f) {
                    spawnAccumulatorSec = 0f
                    spawnNextTile(initialTopY = -0.02f)
                }

                // Update falling tiles
                var missedLaneThisFrame = -1
                val tileIter = tiles.iterator()
                while (tileIter.hasNext()) {
                    val t = tileIter.next()
                    t.topY += currentSpeed * dt

                    if (t.isHolding && !t.isHit) {
                        // Charge long hold tile cleanly & award continuous rhythm points!
                        t.holdProgress = (t.holdProgress + dt * (currentSpeed / t.heightNorm.coerceAtLeast(0.15f)) * 1.15f).coerceIn(0f, 1f)
                        if (Random.nextFloat() < 0.45f) {
                            val lw = boardWidthPx / 4f
                            spawnHitParticles(
                                cx = (t.lane + 0.5f) * lw,
                                cy = boardHeightPx * (t.bottomY - t.heightNorm * t.holdProgress).coerceIn(0.15f, 0.90f),
                                color = Color(0xFF38C6FF),
                                count = 2
                            )
                        }
                        if (t.holdProgress >= 0.96f || t.topY >= hitLineNorm) {
                            t.isHolding = false
                            t.isHit = true
                            val holdBonus = 30 * (1 + feverLevel)
                            score += holdBonus
                            popScoreBadge()
                            pushJudgement(if (isEn) "HOLD PERFECT! +$holdBonus" else "החזקה מושלמת! +$holdBonus", Color(0xFF2EE6A6))
                        }
                    }

                    if (t.isHit) {
                        t.hitFade = (t.hitFade - dt * 3.8f).coerceAtLeast(0f)
                        if (t.hitFade <= 0.01f || t.topY > 1.25f) {
                            tileIter.remove()
                        }
                    } else if (!t.missed && t.topY > 0.96f) {
                        // Tile slipped past the bottom without being tapped!
                        t.missed = true
                        missedLaneThisFrame = t.lane
                    } else if (t.topY > 1.22f) {
                        tileIter.remove()
                    }
                }

                if (missedLaneThisFrame >= 0) {
                    registerMistake(missedLaneThisFrame, "פספוס!", "MISS!")
                }

                // Update lane flashes
                for (i in 0..3) {
                    if (laneFlash[i] > 0f) laneFlash[i] = (laneFlash[i] - dt * 4.5f).coerceAtLeast(0f)
                    if (laneErrorFlash[i] > 0f) laneErrorFlash[i] = (laneErrorFlash[i] - dt * 2.8f).coerceAtLeast(0f)
                }

                // Update spark particles
                val pIter = particles.iterator()
                while (pIter.hasNext()) {
                    val p = pIter.next()
                    p.x += p.vx * dt
                    p.y += p.vy * dt
                    p.vy += 680f * dt
                    p.life -= dt * 2.3f
                    if (p.life <= 0f) pIter.remove()
                }

                // Update shockwave rings
                val swIter = shockwaves.iterator()
                while (swIter.hasNext()) {
                    val sw = swIter.next()
                    sw.progress += dt * 3.2f
                    if (sw.progress >= 1f) swIter.remove()
                }

                frameTick = nowNs
            }
        }
    }

    fun handleLaneTapDown(pointerId: Long, lane: Int, tapX: Float, tapY: Float) {
        if (phase == TilesGamePhase.READY) {
            startFromTap(lane)
            return
        }
        if (phase != TilesGamePhase.PLAYING) return

        val tapYNorm = (tapY / boardHeightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        // Find the lowest unhit tile in this lane within generous playable touch bounds
        val candidate = tiles
            .filter { !it.isHit && !it.missed && it.lane == lane && it.bottomY >= 0.14f && it.topY <= 1.04f }
            .maxByOrNull { it.bottomY }

        if (candidate == null) {
            registerMistake(lane, "לחיצה שגויה!", "WRONG LANE!")
            return
        }

        // Hit! Keep the user's Liked Songs music flowing!
        ensureLikedMusicPlaying()
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        laneFlash[lane] = 1f

        val tileCenterYNorm = candidate.topY + candidate.heightNorm * 0.5f
        val distToHitLine = abs(tileCenterYNorm - hitLineNorm)
        val isGolden = candidate.kind == TileKind.GOLDEN
        if (accentSfxEnabled) MagicTilesTactileChime.playTapAccent(lane, isGolden = isGolden, isMiss = false)

        val feverMult = 1 + feverLevel
        val goldMult = if (isGolden) 2 else 1

        if (candidate.kind == TileKind.LONG_HOLD) {
            candidate.isHolding = true
            candidate.holdProgress = 0.12f
            activePointerToTileId[pointerId] = candidate.id
        } else {
            candidate.isHit = true
        }

        combo++
        if (combo > maxCombo) maxCombo = combo

        val burstColor: Color
        val pts: Int
        when {
            isGolden -> {
                perfectCount++
                pts = 60 * feverMult * goldMult
                burstColor = Color(0xFFFFD54F)
                pushJudgement(if (isEn) "GOLDEN! +$pts" else "זהב! +$pts", burstColor)
            }
            distToHitLine <= 0.16f || abs(tapYNorm - tileCenterYNorm) <= 0.15f -> {
                perfectCount++
                pts = 30 * feverMult
                burstColor = Color(0xFF38C6FF)
                pushJudgement(if (isEn) "PERFECT!" else "מושלם!", burstColor)
            }
            else -> {
                greatCount++
                pts = 18 * feverMult
                burstColor = Color(0xFF2EE6A6)
                pushJudgement(if (isEn) "GREAT!" else "מעולה!", burstColor)
            }
        }

        score += pts
        if (score > bestScore) {
            bestScore = MagicTilesHighScoreStore.updateBest(context, score)
        }
        popScoreBadge()

        val laneW = boardWidthPx / 4f
        val hitPxY = (candidate.bottomY.coerceAtMost(0.92f) - min(0.08f, candidate.heightNorm * 0.35f)) * boardHeightPx
        spawnHitParticles(
            cx = (lane + 0.5f) * laneW,
            cy = hitPxY,
            color = burstColor,
            count = if (isGolden || feverLevel > 0) 22 else 14
        )
    }

    fun handlePointerRelease(pointerId: Long) {
        val heldId = activePointerToTileId.remove(pointerId) ?: return
        val tile = tiles.firstOrNull { it.id == heldId } ?: return
        if (tile.isHolding && !tile.isHit) {
            tile.isHolding = false
            tile.isHit = true
            if (tile.holdProgress >= 0.45f) {
                score += (20 * tile.holdProgress).roundToInt() * (1 + feverLevel)
            }
        }
    }

    val latestHandleDown by rememberUpdatedState<(Long, Int, Float, Float) -> Unit> { pid, ln, tx, ty ->
        handleLaneTapDown(pid, ln, tx, ty)
    }
    val latestHandleRelease by rememberUpdatedState<(Long) -> Unit> { pid ->
        handlePointerRelease(pid)
    }

    val startPulse by rememberInfiniteTransition(label = "mt_start_pulse").animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(950), AnimRepeatMode.Reverse),
        label = "mt_sp"
    )

    Dialog(
        onDismissRequest = {
            runCatching { vm.audioEngine.player.volume = 1f }
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF040712))
                .graphicsLayer { translationX = screenShakeX.value }
        ) {
            // =========================================================
            // FULL-SCREEN 60 FPS GPU CANVAS STAGE & MULTI-TOUCH HIGHWAY
            // =========================================================
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged {
                        boardWidthPx = it.width.toFloat().coerceAtLeast(1f)
                        boardHeightPx = it.height.toFloat().coerceAtLeast(1f)
                    }
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                for (change in event.changes) {
                                    when (event.type) {
                                        PointerEventType.Press -> {
                                            if (change.pressed && !change.previousPressed) {
                                                val w = boardWidthPx.coerceAtLeast(1f)
                                                val lane = ((change.position.x / w) * 4f).toInt().coerceIn(0, 3)
                                                latestHandleDown(change.id.value, lane, change.position.x, change.position.y)
                                                change.consume()
                                            }
                                        }
                                        PointerEventType.Release -> {
                                            if (!change.pressed && change.previousPressed) {
                                                latestHandleRelease(change.id.value)
                                                change.consume()
                                            }
                                        }
                                        else -> Unit
                                    }
                                }
                            }
                        }
                    }
            ) {
                // Subscribe to 60fps tick
                @Suppress("UNUSED_VARIABLE")
                val tick = frameTick
                val w = size.width
                val h = size.height
                val laneW = w / 4f
                val hitY = h * hitLineNorm
                val tSec = elapsedSec

                // 1. Living Aurora Cosmic Backdrop reactive to album color & Fever Mode
                val feverTint = when (feverLevel) {
                    2 -> Color(0xFFFF4FD8)
                    1 -> Color(0xFF38C6FF)
                    else -> lerp(Color(0xFF2878FF), albumGlow, 0.45f)
                }
                val secondaryTint = when (feverLevel) {
                    2 -> Color(0xFFFFD54F)
                    1 -> Color(0xFFC084FC)
                    else -> Color(0xFF7B52FF)
                }

                drawRect(
                    brush = Brush.verticalGradient(
                        0f to lerp(Color(0xFF0A1026), feverTint, 0.16f),
                        0.45f to Color(0xFF090B1C),
                        0.82f to lerp(Color(0xFF0C142B), secondaryTint, 0.14f),
                        1f to Color(0xFF04060E)
                    )
                )

                // Drifting ambient aurora orbs
                val orb1X = w * (0.28f + 0.16f * sin(tSec * 0.7f))
                val orb1Y = h * (0.26f + 0.06f * cos(tSec * 0.55f))
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to feverTint.copy(alpha = if (feverLevel > 0) 0.34f else 0.22f),
                        1f to Color.Transparent,
                        center = Offset(orb1X, orb1Y),
                        radius = w * 0.78f
                    ),
                    radius = w * 0.78f,
                    center = Offset(orb1X, orb1Y)
                )
                val orb2X = w * (0.76f - 0.18f * cos(tSec * 0.62f))
                val orb2Y = h * (0.64f + 0.05f * sin(tSec * 0.8f))
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to secondaryTint.copy(alpha = if (feverLevel > 0) 0.30f else 0.18f),
                        1f to Color.Transparent,
                        center = Offset(orb2X, orb2Y),
                        radius = w * 0.72f
                    ),
                    radius = w * 0.72f,
                    center = Offset(orb2X, orb2Y)
                )

                // 2. Beat-Reactive Animated Equalizer Horizon Behind Hit-Line
                val barCount = 24
                val barW = w / barCount
                for (b in 0 until barCount) {
                    val wave = 0.25f + 0.75f * abs(sin(tSec * (4.2f + feverLevel * 2.2f) + b * 0.55f))
                    val barH = (18.dp.toPx() + 56.dp.toPx() * wave) * (if (phase == TilesGamePhase.PLAYING && !musicWaitingForTap) 1f else 0.25f)
                    val bx = b * barW + barW * 0.22f
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to feverTint.copy(alpha = 0.26f),
                            1f to Color.Transparent,
                            startY = hitY - barH,
                            endY = hitY
                        ),
                        topLeft = Offset(bx, hitY - barH),
                        size = Size(barW * 0.56f, barH),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }

                // 3. 4-Lane Translucent Glass Rails + Active Tap Laser Columns
                for (lane in 0..3) {
                    val lx = lane * laneW
                    val flash = laneFlash[lane]
                    val err = laneErrorFlash[lane]
                    if (flash > 0.01f) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.45f to feverTint.copy(alpha = 0.22f * flash),
                                0.85f to Color.White.copy(alpha = 0.34f * flash),
                                1f to feverTint.copy(alpha = 0.18f * flash)
                            ),
                            topLeft = Offset(lx, 0f),
                            size = Size(laneW, h)
                        )
                    }
                    if (err > 0.01f) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.5f to Color(0xFFFF1744).copy(alpha = 0.38f * err),
                                1f to Color(0xFFFF5252).copy(alpha = 0.55f * err)
                            ),
                            topLeft = Offset(lx, 0f),
                            size = Size(laneW, h)
                        )
                    }
                    if (lane > 0) {
                        drawLine(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.25f to Color.White.copy(alpha = if (feverLevel > 0) 0.26f else 0.14f),
                                0.85f to feverTint.copy(alpha = if (feverLevel > 0) 0.44f else 0.24f),
                                1f to Color.Transparent
                            ),
                            start = Offset(lx, 0f),
                            end = Offset(lx, h),
                            strokeWidth = 1.2.dp.toPx()
                        )
                    }
                }

                // 4. Luminous Crystal Laser Hit-Line
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.5f to feverTint.copy(alpha = 0.36f),
                        1f to Color.Transparent,
                        startY = hitY - 14.dp.toPx(),
                        endY = hitY + 14.dp.toPx()
                    ),
                    topLeft = Offset(0f, hitY - 14.dp.toPx()),
                    size = Size(w, 28.dp.toPx())
                )
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            feverTint.copy(alpha = 0.45f),
                            Color.White.copy(alpha = 0.92f),
                            secondaryTint.copy(alpha = 0.95f),
                            Color.White.copy(alpha = 0.92f),
                            feverTint.copy(alpha = 0.45f)
                        )
                    ),
                    start = Offset(0f, hitY),
                    end = Offset(w, hitY),
                    strokeWidth = 2.4.dp.toPx()
                )
                // Glowing target node diamonds on each lane along the hit-line
                for (lane in 0..3) {
                    val cx = (lane + 0.5f) * laneW
                    val nodeR = (5.5f + 4.5f * laneFlash[lane]).dp.toPx()
                    drawCircle(
                        color = Color.White.copy(alpha = 0.72f + 0.28f * laneFlash[lane]),
                        radius = nodeR,
                        center = Offset(cx, hitY)
                    )
                    drawCircle(
                        color = feverTint.copy(alpha = 0.50f),
                        radius = nodeR * 1.9f,
                        center = Offset(cx, hitY),
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                }

                // 5. Render Falling 3D Glossy Piano Tiles
                val tilePadX = 5.dp.toPx()
                val tileCorner = CornerRadius(14.dp.toPx(), 14.dp.toPx())
                for (t in tiles) {
                    val alpha = if (t.isHit) t.hitFade.coerceIn(0f, 1f) else 1f
                    if (alpha <= 0.01f) continue

                    val tx = t.lane * laneW + tilePadX
                    val tw = (laneW - tilePadX * 2f).coerceAtLeast(12f)
                    val ty = t.topY * h
                    val th = (t.heightNorm * h).coerceAtLeast(28f)

                    val primaryCol: Color
                    val bottomCol: Color
                    val rimCol: Color
                    when {
                        t.missed -> {
                            primaryCol = Color(0xFF9B1C2E)
                            bottomCol = Color(0xFF4A0D18)
                            rimCol = Color(0xFFFF6B6B)
                        }
                        t.kind == TileKind.GOLDEN -> {
                            primaryCol = Color(0xFFFFEA70)
                            bottomCol = Color(0xFFC47F08)
                            rimCol = Color(0xFFFFF8D6)
                        }
                        t.kind == TileKind.LONG_HOLD -> {
                            primaryCol = if (feverLevel >= 2) Color(0xFFFF52B5) else Color(0xFF1F7BFF)
                            bottomCol = Color(0xFF0A1D4D)
                            rimCol = Color(0xFF8BE9FF)
                        }
                        else -> {
                            primaryCol = if (feverLevel >= 2) Color(0xFF281654) else Color(0xFF111C38)
                            bottomCol = Color(0xFF050914)
                            rimCol = if (feverLevel >= 1) feverTint else Color(0xFF56D4FF)
                        }
                    }

                    // Outer soft neon glow under tile
                    drawRoundRect(
                        color = rimCol.copy(alpha = (if (t.isHolding) 0.42f else 0.18f) * alpha),
                        topLeft = Offset(tx - 2.dp.toPx(), ty - 2.dp.toPx()),
                        size = Size(tw + 4.dp.toPx(), th + 4.dp.toPx()),
                        cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx())
                    )

                    // Glossy 3D tile body
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to primaryCol.copy(alpha = 0.96f * alpha),
                            0.55f to lerp(primaryCol, bottomCol, 0.55f).copy(alpha = 0.96f * alpha),
                            1f to bottomCol.copy(alpha = 0.98f * alpha),
                            startY = ty,
                            endY = ty + th
                        ),
                        topLeft = Offset(tx, ty),
                        size = Size(tw, th),
                        cornerRadius = tileCorner
                    )

                    // Upper glass specular reflection arc inside tile
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.34f * alpha),
                            0.38f to Color.White.copy(alpha = 0.05f * alpha),
                            1f to Color.Transparent,
                            startY = ty,
                            endY = ty + th * 0.45f
                        ),
                        topLeft = Offset(tx + 2.dp.toPx(), ty + 2.dp.toPx()),
                        size = Size((tw - 4.dp.toPx()).coerceAtLeast(4f), (th * 0.44f).coerceAtLeast(8f)),
                        cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
                    )

                    // Long Hold Tile vertical energy beam + circular touch head + live fill charge!
                    if (t.kind == TileKind.LONG_HOLD) {
                        val centerX = tx + tw / 2f
                        val headY = ty + th - 26.dp.toPx()
                        val tailY = ty + 18.dp.toPx()
                        // Dim track line
                        drawLine(
                            color = Color.White.copy(alpha = 0.25f * alpha),
                            start = Offset(centerX, headY),
                            end = Offset(centerX, tailY),
                            strokeWidth = 5.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        // Charged luminous beam growing upward as player holds!
                        if (t.holdProgress > 0.02f) {
                            val fillEndY = headY - (headY - tailY) * t.holdProgress.coerceIn(0f, 1f)
                            drawLine(
                                brush = Brush.verticalGradient(
                                    0f to Color.White,
                                    0.5f to Color(0xFF38C6FF),
                                    1f to Color(0xFF2EE6A6),
                                    startY = fillEndY,
                                    endY = headY
                                ),
                                start = Offset(centerX, headY),
                                end = Offset(centerX, fillEndY),
                                strokeWidth = 8.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                        // Glowing circle touch-head at bottom of long tile
                        drawCircle(
                            color = Color.White.copy(alpha = 0.90f * alpha),
                            radius = 9.dp.toPx(),
                            center = Offset(centerX, headY)
                        )
                        drawCircle(
                            color = Color(0xFF38C6FF).copy(alpha = 0.72f * alpha),
                            radius = 15.dp.toPx(),
                            center = Offset(centerX, headY),
                            style = Stroke(width = 2.dp.toPx())
                        )
                    } else {
                        // Crisp glowing inner center chevron / bar on regular & golden tiles
                        val centerX = tx + tw / 2f
                        val centerY = ty + th * 0.56f
                        drawRoundRect(
                            color = (if (t.kind == TileKind.GOLDEN) Color.White else rimCol).copy(alpha = 0.52f * alpha),
                            topLeft = Offset(centerX - tw * 0.24f, centerY - 2.dp.toPx()),
                            size = Size(tw * 0.48f, 4.dp.toPx()),
                            cornerRadius = CornerRadius(4f, 4f)
                        )
                    }

                    // Razor-crisp neon glass rim border
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.85f * alpha),
                            0.5f to rimCol.copy(alpha = 0.78f * alpha),
                            1f to rimCol.copy(alpha = 0.40f * alpha),
                            startY = ty,
                            endY = ty + th
                        ),
                        topLeft = Offset(tx, ty),
                        size = Size(tw, th),
                        cornerRadius = tileCorner,
                        style = Stroke(width = (if (t.isHolding || t.kind == TileKind.GOLDEN) 2.2f else 1.4f).dp.toPx())
                    )
                }

                // 6. Expanding Neon Shockwave Rings
                for (sw in shockwaves) {
                    val p = sw.progress.coerceIn(0f, 1f)
                    val radius = 14.dp.toPx() + 62.dp.toPx() * p
                    drawCircle(
                        color = sw.color.copy(alpha = (1f - p) * 0.78f),
                        radius = radius,
                        center = Offset(sw.x, sw.y),
                        style = Stroke(width = (3.dp.toPx() * (1f - p * 0.7f)).coerceAtLeast(0.8f))
                    )
                }

                // 7. Explosive Spark Particles
                for (pt in particles) {
                    val lf = pt.life.coerceIn(0f, 1f)
                    drawCircle(
                        color = pt.color.copy(alpha = lf),
                        radius = pt.radius * (0.45f + 0.55f * lf),
                        center = Offset(pt.x, pt.y)
                    )
                }
            }

            // =========================================================
            // FLOATING TOP HUD: LIKED SONG PILL, SCORE, STARS & HEARTS
            // =========================================================
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Close button
                    IconButton(
                        onClick = {
                            runCatching { vm.audioEngine.player.volume = 1f }
                            onDismiss()
                        },
                        modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f))
                    ) {
                        Icon(Icons.Rounded.Close, "Close", tint = SpotifyWhite, modifier = Modifier.size(20.dp))
                    }

                    // Live Currently Playing Liked Song Mini-Pill
                    val nowPlayingTrack = state.currentTrack ?: likedPool.firstOrNull()
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.48f))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (nowPlayingTrack != null) {
                            ArtworkImage(
                                url = nowPlayingTrack.artworkUrl,
                                contentDescription = nowPlayingTrack.title,
                                modifier = Modifier.size(30.dp).clip(CircleShape),
                                trackId = nowPlayingTrack.id,
                                targetSizePx = 100
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = nowPlayingTrack.title,
                                    color = SpotifyWhite,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (usingLikedPlaylist) {
                                        "${nowPlayingTrack.artist} • ${str.t("השירים שאהבתי", "Liked Songs")}"
                                    } else nowPlayingTrack.artist,
                                    color = Color(0xFF7CE8FF),
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    vm.skipNext()
                                    if (phase == TilesGamePhase.PLAYING) {
                                        ensureLikedMusicPlaying()
                                    }
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.SkipNext, str.t("שיר הבא", "Next Song"), tint = SpotifyWhite, modifier = Modifier.size(18.dp))
                            }
                        } else {
                            Text(
                                text = str.t("אין שירים ברשימת האהובים", "No Liked Songs yet"),
                                color = SpotifySubtle,
                                fontSize = 11.5.sp,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (phase == TilesGamePhase.PLAYING || phase == TilesGamePhase.PAUSED) {
                            IconButton(
                                onClick = {
                                    if (phase == TilesGamePhase.PLAYING) {
                                        phase = TilesGamePhase.PAUSED
                                        pauseLikedMusicForMissOrEnd()
                                    } else {
                                        phase = TilesGamePhase.PLAYING
                                        if (!musicWaitingForTap) ensureLikedMusicPlaying()
                                    }
                                },
                                modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f))
                            ) {
                                Icon(
                                    imageVector = if (phase == TilesGamePhase.PAUSED) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = "Pause",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = { accentSfxEnabled = !accentSfxEnabled },
                            modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f))
                        ) {
                            Icon(
                                imageVector = if (accentSfxEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                                contentDescription = "SFX",
                                tint = if (accentSfxEnabled) Color(0xFF38C6FF) else SpotifyMuted,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Magic Tiles Score + Stars/Crowns + 3 Hearts Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 3 Stars & Crowns Progress
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.42f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        repeat(3) { idx ->
                            val earnedStar = idx < starCount
                            val earnedCrown = idx < crownCount
                            Icon(
                                imageVector = if (earnedCrown) Icons.Rounded.EmojiEvents else if (earnedStar) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = null,
                                tint = when {
                                    earnedCrown -> Color(0xFFFF52B5)
                                    earnedStar -> Color(0xFFFFD54F)
                                    else -> Color.White.copy(alpha = 0.30f)
                                },
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }

                    // Big Glowing Score Counter + Combo Pill
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "$score",
                            color = Color.White,
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.graphicsLayer {
                                scaleX = scorePopScale.value
                                scaleY = scorePopScale.value
                            }
                        )
                        if (combo >= 2) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        when (feverLevel) {
                                            2 -> Brush.horizontalGradient(listOf(Color(0xFFFF52B5), Color(0xFFFFD54F)))
                                            1 -> Brush.horizontalGradient(listOf(Color(0xFF38C6FF), Color(0xFFC084FC)))
                                            else -> Brush.horizontalGradient(listOf(Color(0xFF2EE6A6), Color(0xFF38C6FF)))
                                        }
                                    )
                                    .padding(horizontal = 10.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                if (feverLevel > 0) {
                                    Icon(Icons.Rounded.LocalFireDepartment, null, tint = Color(0xFF070B14), modifier = Modifier.size(13.dp))
                                }
                                Text(
                                    text = if (feverLevel == 2) "HYPER ×$combo" else if (feverLevel == 1) "FEVER ×$combo" else "COMBO ×$combo",
                                    color = Color(0xFF070B14),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                        }
                    }

                    // 3 Glowing Lives Hearts
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.42f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(3) { idx ->
                            val alive = idx < lives
                            val hScale by animateFloatAsState(
                                targetValue = if (alive) 1f else 0.72f,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                label = "mt_heart_$idx"
                            )
                            Icon(
                                imageVector = if (alive) Icons.Rounded.Favorite else Icons.Rounded.HeartBroken,
                                contentDescription = null,
                                tint = if (alive) Color(0xFFFF4D6D) else Color.White.copy(alpha = 0.25f),
                                modifier = Modifier
                                    .size(18.dp)
                                    .graphicsLayer { scaleX = hScale; scaleY = hScale }
                            )
                        }
                    }
                }

                // Music Paused Warning Banner (after a miss, until player taps next tile!)
                AnimatedVisibility(
                    visible = phase == TilesGamePhase.PLAYING && musicWaitingForTap,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut()
                ) {
                    Row(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xCC5C1222))
                            .border(1.dp, Color(0xFFFF6B6B), RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Pause, null, tint = Color(0xFFFFD54F), modifier = Modifier.size(15.dp))
                        Text(
                            text = str.t("המוזיקה נעצרה! לחץ על האריח הבא כדי להמשיך", "Music paused! Tap the next tile to resume"),
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            // Floating Judgement Text ("מושלם!", "מעולה!", "זהב!", "פספוס!")
            val activePopup = judgementPopup
            if (activePopup != null && (elapsedSec - activePopup.createdAtSec) < 0.58f && phase == TilesGamePhase.PLAYING) {
                val age = ((elapsedSec - activePopup.createdAtSec) / 0.58f).coerceIn(0f, 1f)
                val popY = with(density) { (-38.dp * age).toPx() }
                Text(
                    text = activePopup.text,
                    color = activePopup.color.copy(alpha = (1f - age).coerceIn(0f, 1f)),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(top = 120.dp)
                        .graphicsLayer {
                            translationY = popY
                            val s = 1.18f - 0.18f * age
                            scaleX = s
                            scaleY = s
                        }
                )
            }

            // =========================================================
            // READY STATE OVERLAY (GLOWING "START / התחל" TILE + SPEED)
            // =========================================================
            if (phase == TilesGamePhase.READY) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = str.t("אריחי קסם • Magic Tiles", "Magic Tiles"),
                        color = Color.White,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (usingLikedPlaylist) {
                            str.t(
                                "מנגן את ${likedPool.size} השירים שאהבת — הקש על האריחים כדי שהמוזיקה תמשיך!",
                                "Plays your ${likedPool.size} Liked Songs — tap tiles to keep the music flowing!"
                            )
                        } else {
                            str.t(
                                "הקש על האריחים הנופלים בקצב כדי שהמוזיקה תמשיך!",
                                "Tap the falling tiles in rhythm to keep the music playing!"
                            )
                        },
                        color = Color(0xFFBBD6FA),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(16.dp))

                    // Speed Mode Selector
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TilesSpeedMode.entries.forEach { mode ->
                            val sel = speedMode == mode
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (sel) Color(0xFF38C6FF) else Color.White.copy(alpha = 0.10f))
                                    .border(1.dp, if (sel) Color.White else Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                                    .clickable { speedMode = mode }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Speed,
                                    null,
                                    tint = if (sel) Color(0xFF050812) else Color(0xFF38C6FF),
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = mode.label(isEn),
                                    color = if (sel) Color(0xFF050812) else Color.White,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(34.dp))

                    // Signature Glowing Magic Tiles 3 "START / התחל" Hero Tile
                    Box(
                        modifier = Modifier
                            .width(126.dp)
                            .height(168.dp)
                            .graphicsLayer { scaleX = startPulse; scaleY = startPulse }
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF38C6FF), Color(0xFF5D6BFF), Color(0xFFC084FC))
                                )
                            )
                            .border(2.5.dp, Color.White.copy(alpha = 0.90f), RoundedCornerShape(22.dp))
                            .clickable { startFromTap(1) },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.MusicNote, null, tint = Color(0xFF050914), modifier = Modifier.size(38.dp))
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = str.t("התחל", "START"),
                                color = Color(0xFF050914),
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text(
                                text = str.t("לחץ לנגן", "TAP TO PLAY"),
                                color = Color(0xFF050914).copy(alpha = 0.78f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }

            // =========================================================
            // PAUSED OVERLAY
            // =========================================================
            AnimatedVisibility(
                visible = phase == TilesGamePhase.PAUSED,
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth(0.78f)
                        .border(1.dp, Color(0xFF38C6FF).copy(alpha = 0.55f), RoundedCornerShape(24.dp)),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xEE0D1326))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(str.t("המשחק מושהה", "Game Paused"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                        Button(
                            onClick = {
                                phase = TilesGamePhase.PLAYING
                                if (!musicWaitingForTap) ensureLikedMusicPlaying()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38C6FF), contentColor = Color(0xFF050812)),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("המשך משחק", "Resume"), fontWeight = FontWeight.Black)
                        }
                        OutlinedButton(
                            onClick = { resetAndPrepareReady() },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            Text(str.t("התחל מחדש", "Restart"), color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // =========================================================
            // GAME OVER GLASS RESULTS CARD
            // =========================================================
            AnimatedVisibility(
                visible = phase == TilesGamePhase.GAME_OVER,
                enter = fadeIn(tween(240)) + scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)),
                exit = fadeOut() + scaleOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                val totalAttempts = (perfectCount + greatCount + missCount).coerceAtLeast(1)
                val accuracyPct = (((perfectCount + greatCount).toFloat() / totalAttempts.toFloat()) * 100f).roundToInt()
                Card(
                    modifier = Modifier
                        .fillMaxWidth(0.88f)
                        .border(
                            1.5.dp,
                            Brush.linearGradient(listOf(Color(0xFF38C6FF), Color(0xFFFF52B5), Color(0xFFFFD54F))),
                            RoundedCornerShape(26.dp)
                        ),
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xEE0D1326))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            repeat(3) { idx ->
                                val lit = idx < starCount
                                Icon(
                                    imageVector = if (lit) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    contentDescription = null,
                                    tint = if (lit) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.28f),
                                    modifier = Modifier.size(if (idx == 1) 42.dp else 32.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = str.t("סוף הסיבוב!", "Song Paused — Game Over"),
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = "$score",
                            color = Color(0xFF38C6FF),
                            fontSize = 44.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = str.t("שיא אישי: $bestScore", "All-Time Best: $bestScore"),
                            color = Color(0xFFFFD54F),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold
                        )

                        Spacer(Modifier.height(14.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .padding(vertical = 12.dp, horizontal = 10.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$maxCombo", color = Color(0xFFC084FC), fontSize = 18.sp, fontWeight = FontWeight.Black)
                                Text(str.t("רצף שיא", "Max Combo"), color = SpotifySubtle, fontSize = 11.sp)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$accuracyPct%", color = Color(0xFF2EE6A6), fontSize = 18.sp, fontWeight = FontWeight.Black)
                                Text(str.t("דיוק", "Accuracy"), color = SpotifySubtle, fontSize = 11.sp)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$perfectCount", color = Color(0xFF38C6FF), fontSize = 18.sp, fontWeight = FontWeight.Black)
                                Text(str.t("מושלם", "Perfect"), color = SpotifySubtle, fontSize = 11.sp)
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        Button(
                            onClick = { resetAndPrepareReady() },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38C6FF), contentColor = Color(0xFF050812)),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("שחק שוב!", "Play Again!"), fontWeight = FontWeight.Black, fontSize = 15.sp)
                        }

                        Spacer(Modifier.height(8.dp))

                        OutlinedButton(
                            onClick = {
                                vm.skipNext()
                                resetAndPrepareReady()
                            },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            Icon(Icons.Rounded.SkipNext, null, tint = Color.White, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(str.t("עבור לשיר הבא מהאהובים", "Switch to Next Liked Song"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}
