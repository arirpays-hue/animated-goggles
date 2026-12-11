@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// =====================================================================
// SONIFY SECRET ARCADE & EASTER EGGS PACK (5,000+ PROCEDURAL STAGES!)
//
// Search Keywords:
//   - "תווי השיר" / "magic tiles"                 -> Magic Tiles Studio
//   - "פקמן" / "פאקמן" / "pacman" / "pac-man"      -> Neon Pac-Man (5,000 Stages)
//   - "הטבעת ספינות" / "צוללות" / "battleship"     -> Naval Battleship Deep Radar (5,000 Campaigns)
//   - "שולה מוקשים" / "מוקשים" / "minesweeper"     -> Quantum Minesweeper (5,000 Grids)
//   - "שובר לבנים" / "ארקנויד" / "brick breaker"   -> Neon Brick Breaker (5,000 Constellations)
//   - "מטריקס" / "matrix" / "קוד סודי"            -> Interactive Matrix Digital Rain Secret
//   - "כוח משיכה" / "עשה גלגול" / "barrel roll"    -> 360° Barrel Roll & Zero-G Gravity Lab
//   - "סודות" / "הסודות" / "משחקים" / "arcade"     -> Secret Arcade Vault Hub
// =====================================================================

const val ARCADE_MAX_STAGES = 5000

enum class SearchSecretTarget {
    MAGIC_TILES,
    PACMAN,
    BATTLESHIP,
    MINESWEEPER,
    BRICK_BREAKER,
    SECRET_MATRIX,
    SECRET_GRAVITY,
    SECRET_VAULT
}

fun resolveSearchSecretTarget(rawQuery: String): SearchSecretTarget? {
    val q = rawQuery.trim().lowercase().replace(Regex("\\s+"), " ")
    if (q.isEmpty()) return null
    return when (q) {
        "תווי השיר", "magic tiles" -> SearchSecretTarget.MAGIC_TILES
        "פקמן", "פאקמן", "pacman", "pac-man", "pac man" -> SearchSecretTarget.PACMAN
        "הטבעת ספינות", "ספינות", "צוללות", "battleship", "battle ship" -> SearchSecretTarget.BATTLESHIP
        "שולה מוקשים", "מוקשים", "minesweeper", "mine sweeper" -> SearchSecretTarget.MINESWEEPER
        "שובר לבנים", "ארקנויד", "לבנים", "arkanoid", "brick breaker", "breakout" -> SearchSecretTarget.BRICK_BREAKER
        "מטריקס", "matrix", "קוד סודי" -> SearchSecretTarget.SECRET_MATRIX
        "כוח משיכה", "אפס כבידה", "גלגול", "עשה גלגול", "do a barrel roll", "barrel roll", "gravity" -> SearchSecretTarget.SECRET_GRAVITY
        "סודות", "הסודות", "משחקים", "ארקייד", "secrets", "arcade", "games" -> SearchSecretTarget.SECRET_VAULT
        else -> null
    }
}

// =====================================================================
// PERSISTENT 5,000-STAGE PROGRESS & HIGH SCORE STORE
// =====================================================================

private object ArcadeProgressStore {
    private const val PREF = "sonify_arcade_secrets_v1"

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun getStage(ctx: Context, gameKey: String): Int =
        prefs(ctx).getInt("${gameKey}_stage", 1).coerceIn(1, ARCADE_MAX_STAGES)

    fun getBestScore(ctx: Context, gameKey: String): Int =
        prefs(ctx).getInt("${gameKey}_best", 0)

    fun getWins(ctx: Context, gameKey: String): Int =
        prefs(ctx).getInt("${gameKey}_wins", 0)

    fun recordWin(ctx: Context, gameKey: String, clearedStage: Int, score: Int) {
        val p = prefs(ctx)
        val nextStage = (clearedStage + 1).coerceAtMost(ARCADE_MAX_STAGES)
        val prevStage = p.getInt("${gameKey}_stage", 1)
        val prevBest = p.getInt("${gameKey}_best", 0)
        val prevWins = p.getInt("${gameKey}_wins", 0)
        p.edit()
            .putInt("${gameKey}_stage", max(prevStage, nextStage))
            .putInt("${gameKey}_best", max(prevBest, score))
            .putInt("${gameKey}_wins", prevWins + 1)
            .apply()
    }

    fun updateBestScore(ctx: Context, gameKey: String, score: Int): Int {
        val p = prefs(ctx)
        val prev = p.getInt("${gameKey}_best", 0)
        if (score > prev) {
            p.edit().putInt("${gameKey}_best", score).apply()
            return score
        }
        return prev
    }
}

// =====================================================================
// PROCEDURAL RETRO-MODERN ARCADE SOUND SYNTHESIZER
// =====================================================================

private object ArcadeSfx {
    private const val SR = 22050
    @Volatile var enabled: Boolean = true

    fun playTone(startHz: Double, endHz: Double, durationMs: Int, gain: Double = 0.22, waveSquare: Boolean = false) {
        if (!enabled) return
        val n = (SR * durationMs) / 1000
        if (n < 32) return
        val pcm = ShortArray(n)
        val dt = 1.0 / SR.toDouble()
        var phase = 0.0
        for (i in 0 until n) {
            val u = i.toDouble() / n.toDouble()
            val f = startHz + (endHz - startHz) * u
            phase += 2.0 * PI * f * dt
            val env = min(1.0, u / 0.06) * (1.0 - u).pow(1.4)
            val s = if (waveSquare) {
                val raw = sin(phase) + 0.33 * sin(3.0 * phase)
                raw * 0.78
            } else {
                sin(phase) + 0.22 * sin(2.0 * phase)
            }
            pcm[i] = (s * env * gain * Short.MAX_VALUE).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        emitPcm(pcm, durationMs)
    }

    fun playExplosion(heavy: Boolean) {
        if (!enabled) return
        val durationMs = if (heavy) 380 else 210
        val n = (SR * durationMs) / 1000
        val pcm = ShortArray(n)
        var seed = (System.nanoTime() and 0x7FFFFFFFL).toInt()
        var lp = 0.0
        var phase = 0.0
        val dt = 1.0 / SR.toDouble()
        for (i in 0 until n) {
            val u = i.toDouble() / n.toDouble()
            seed = seed * 1664525 + 1013904223
            val white = ((seed ushr 16) and 0xFFFF) / 32768.0 - 1.0
            lp += (0.14 + 0.10 * (1.0 - u)) * (white - lp)
            val f = (if (heavy) 115.0 else 140.0) * (1.0 - 0.65 * u)
            phase += 2.0 * PI * f * dt
            val env = min(1.0, u / 0.03) * (1.0 - u).pow(if (heavy) 1.35 else 1.8)
            val s = (0.58 * lp * 2.2 + 0.42 * sin(phase)) * env * (if (heavy) 0.42 else 0.30)
            pcm[i] = (s * Short.MAX_VALUE).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        emitPcm(pcm, durationMs)
    }

    fun playWaterSplash() {
        if (!enabled) return
        val durationMs = 190
        val n = (SR * durationMs) / 1000
        val pcm = ShortArray(n)
        var seed = (System.nanoTime() and 0x7FFFFFFFL).toInt()
        var lp = 0.0
        for (i in 0 until n) {
            val u = i.toDouble() / n.toDouble()
            seed = seed * 1664525 + 1013904223
            val white = ((seed ushr 16) and 0xFFFF) / 32768.0 - 1.0
            lp += 0.32 * (white - lp)
            val env = min(1.0, u / 0.12) * (1.0 - u).pow(2.0)
            pcm[i] = (lp * env * 0.24 * Short.MAX_VALUE).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        emitPcm(pcm, durationMs)
    }

    fun playVictoryChord() {
        if (!enabled) return
        val durationMs = 460
        val n = (SR * durationMs) / 1000
        val pcm = ShortArray(n)
        val dt = 1.0 / SR.toDouble()
        val freqs = doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
        for (i in 0 until n) {
            val u = i.toDouble() / n.toDouble()
            val t = i * dt
            var sum = 0.0
            for (k in freqs.indices) {
                val startU = k * 0.09
                if (u >= startU) {
                    val lu = ((u - startU) / (1.0 - startU)).coerceIn(0.0, 1.0)
                    val env = min(1.0, lu / 0.04) * (1.0 - lu).pow(1.4)
                    sum += sin(2.0 * PI * freqs[k] * t) * env * 0.24
                }
            }
            pcm[i] = (sum * 0.34 * Short.MAX_VALUE).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        emitPcm(pcm, durationMs)
    }

    private fun emitPcm(pcm: ShortArray, durationMs: Int) {
        Thread {
            runCatching {
                val minBuf = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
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
                            .setSampleRate(SR)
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

private data class ArcadeBiomePalette(
    val nameHe: String,
    val nameEn: String,
    val bgTop: Color,
    val bgBottom: Color,
    val wallPrimary: Color,
    val wallGlow: Color,
    val accent: Color
) {
    fun name(isEn: Boolean) = if (isEn) nameEn else nameHe
}

private val ARCADE_BIOMES = listOf(
    ArcadeBiomePalette("ניאון סייבר", "Cyber Neon", Color(0xFF060C1E), Color(0xFF030510), Color(0xFF1F7BFF), Color(0xFF38E8FF), Color(0xFF38C6FF)),
    ArcadeBiomePalette("ליבת מגמה", "Magma Core", Color(0xFF1E0810), Color(0xFF090308), Color(0xFFFF4D6D), Color(0xFFFF9E44), Color(0xFFFF6E40)),
    ArcadeBiomePalette("מטריצת אמרלד", "Emerald Matrix", Color(0xFF051A14), Color(0xFF020B08), Color(0xFF00D68F), Color(0xFF72FFCC), Color(0xFF2EE6A6)),
    ArcadeBiomePalette("מקדש זהב", "Golden Temple", Color(0xFF1C1406), Color(0xFF0A0703), Color(0xFFE6A21E), Color(0xFFFFE57F), Color(0xFFFFD54F)),
    ArcadeBiomePalette("חלל סגול", "Void Amethyst", Color(0xFF160826), Color(0xFF06030E), Color(0xFF9C4DFF), Color(0xFFE08AFF), Color(0xFFC084FC)),
    ArcadeBiomePalette("פריזמה ארקטית", "Arctic Prism", Color(0xFF061A26), Color(0xFF030A12), Color(0xFF00B8D4), Color(0xFF84FFFF), Color(0xFF40C4FF)),
    ArcadeBiomePalette("דופק ארגמן", "Crimson Pulse", Color(0xFF210618), Color(0xFF0B0208), Color(0xFFFF2A85), Color(0xFFFF80AB), Color(0xFFFF52B5)),
    ArcadeBiomePalette("אופק סולארי", "Solar Flare", Color(0xFF1F1006), Color(0xFF0A0502), Color(0xFFFF7043), Color(0xFFFFCC80), Color(0xFFFFAB40)),
    ArcadeBiomePalette("מעמקי אוקיינוס", "Deep Abyss", Color(0xFF041424), Color(0xFF020710), Color(0xFF2979FF), Color(0xFF80D8FF), Color(0xFF00E5FF)),
    ArcadeBiomePalette("היפר-נובה", "Hyper Nova", Color(0xFF140B29), Color(0xFF050310), Color(0xFF00E676), Color(0xFF69F0AE), Color(0xFFFFEA00))
)

private fun biomeForStage(stage: Int): ArcadeBiomePalette =
    ARCADE_BIOMES[((stage - 1).coerceAtLeast(0) / 3) % ARCADE_BIOMES.size]

private class ArcadeSpark(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var life: Float,
    var radius: Float,
    val color: Color
)

private class ArcadeRipple(
    val x: Float,
    val y: Float,
    var progress: Float,
    val maxRadius: Float,
    val color: Color
)

// Reusable sleek 5,000-stage switcher chip bar!
@Composable
private fun StageSelectorStrip(
    stage: Int,
    highestUnlocked: Int,
    accent: Color,
    isEn: Boolean,
    onSelectStage: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.52f))
            .border(1.dp, accent.copy(alpha = 0.50f), RoundedCornerShape(50))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        IconButton(
            onClick = { onSelectStage((stage - 1).coerceAtLeast(1)) },
            enabled = stage > 1,
            modifier = Modifier.size(26.dp)
        ) {
            Icon(Icons.Rounded.ChevronLeft, null, tint = if (stage > 1) Color.White else Color.White.copy(alpha = 0.25f), modifier = Modifier.size(17.dp))
        }
        Text(
            text = if (isEn) "STAGE $stage / $ARCADE_MAX_STAGES" else "שלב $stage / $ARCADE_MAX_STAGES",
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        IconButton(
            onClick = { onSelectStage((stage + 1).coerceAtMost(ARCADE_MAX_STAGES)) },
            enabled = stage < ARCADE_MAX_STAGES,
            modifier = Modifier.size(26.dp)
        ) {
            Icon(Icons.Rounded.ChevronRight, null, tint = if (stage < ARCADE_MAX_STAGES) Color.White else Color.White.copy(alpha = 0.25f), modifier = Modifier.size(17.dp))
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(accent.copy(alpha = 0.22f))
                .clickable {
                    val jumpTarget = when {
                        stage < 10 -> 10
                        stage < 100 -> stage + 25
                        stage < 1000 -> stage + 100
                        else -> (stage + 500).coerceAtMost(ARCADE_MAX_STAGES)
                    }
                    onSelectStage(jumpTarget)
                }
                .padding(horizontal = 7.dp, vertical = 3.dp)
        ) {
            Text(
                text = if (isEn) "+JUMP" else "+דלג",
                color = Color.White,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
        if (highestUnlocked > 1 && stage != highestUnlocked) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.14f))
                    .clickable { onSelectStage(highestUnlocked) }
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            ) {
                Text("#$highestUnlocked", color = Color(0xFFFFD54F), fontSize = 9.5.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

// =====================================================================
// MASTER SEARCH ROUTER CARD FOR ALL ARCADE GAMES & SECRETS
// =====================================================================

@Composable
fun SearchArcadeSecretHostCard(
    target: SearchSecretTarget,
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    var activeLaunch by remember(target, state.searchQuery) { mutableStateOf<SearchSecretTarget?>(null) }

    when (target) {
        SearchSecretTarget.PACMAN -> ArcadeHeroLaunchCard(
            title = state.strings.t("פקמן ניאון Pro • 5,000 שלבים", "Neon Pac-Man Pro • 5,000 Stages"),
            subtitle = state.strings.t("מבוכים פרוצדורליים, 10 עולמות ניאון, רוחות חכמות וג׳ויסטיק חלק!", "5,000 procedural neon labyrinths, 10 worlds, smart ghosts & warp tunnels!"),
            badgeText = state.strings.t("שלב ${ArcadeProgressStore.getStage(LocalContext.current, "pacman")} / 5,000", "Stage ${ArcadeProgressStore.getStage(LocalContext.current, "pacman")} / 5,000"),
            accent = Color(0xFFFFD54F),
            secondary = Color(0xFF38C6FF),
            previewKind = SearchSecretTarget.PACMAN,
            isEn = state.strings.isEn,
            modifier = modifier,
            onPlay = { activeLaunch = SearchSecretTarget.PACMAN }
        )
        SearchSecretTarget.BATTLESHIP -> ArcadeHeroLaunchCard(
            title = state.strings.t("הטבעת ספינות • רדאר עומק", "Naval Battleship • Deep Radar"),
            subtitle = state.strings.t("5,000 קרבות ים טקטיים, רדאר סונאר חי, פיצוצי טורפדו ומטחי טילים!", "5,000 tactical sea campaigns, live sonar radar, torpedoes & airstrikes!"),
            badgeText = state.strings.t("קרב ${ArcadeProgressStore.getStage(LocalContext.current, "battleship")} / 5,000", "Battle ${ArcadeProgressStore.getStage(LocalContext.current, "battleship")} / 5,000"),
            accent = Color(0xFF2EE6A6),
            secondary = Color(0xFF00B8D4),
            previewKind = SearchSecretTarget.BATTLESHIP,
            isEn = state.strings.isEn,
            modifier = modifier,
            onPlay = { activeLaunch = SearchSecretTarget.BATTLESHIP }
        )
        SearchSecretTarget.MINESWEEPER -> ArcadeHeroLaunchCard(
            title = state.strings.t("שולה מוקשים קוונטי • 5,000 שלבים", "Quantum Minesweeper • 5,000 Grids"),
            subtitle = state.strings.t("לוח זכוכית תלת-ממדי, פתיחה בטוחה תמיד, סורק לייזר ופיצוצי שרשרת!", "3D obsidian-glass grids, guaranteed safe first tap, quantum scanner & chord blasts!"),
            badgeText = state.strings.t("לוח ${ArcadeProgressStore.getStage(LocalContext.current, "minesweeper")} / 5,000", "Grid ${ArcadeProgressStore.getStage(LocalContext.current, "minesweeper")} / 5,000"),
            accent = Color(0xFFFF5286),
            secondary = Color(0xFFC084FC),
            previewKind = SearchSecretTarget.MINESWEEPER,
            isEn = state.strings.isEn,
            modifier = modifier,
            onPlay = { activeLaunch = SearchSecretTarget.MINESWEEPER }
        )
        SearchSecretTarget.BRICK_BREAKER -> ArcadeHeroLaunchCard(
            title = state.strings.t("שובר לבנים ניאון • 5,000 קונסטלציות", "Neon Brick Breaker • 5,000 Stages"),
            subtitle = state.strings.t("כדורי אש, ריבוי כדורים, לבנים מתפוצצות ומבנים גאומטריים עוצרי נשימה!", "Fireballs, multi-ball frenzy, explosive plasma bricks & 5,000 neon formations!"),
            badgeText = state.strings.t("שלב ${ArcadeProgressStore.getStage(LocalContext.current, "brick")} / 5,000", "Stage ${ArcadeProgressStore.getStage(LocalContext.current, "brick")} / 5,000"),
            accent = Color(0xFFC084FC),
            secondary = Color(0xFF38C6FF),
            previewKind = SearchSecretTarget.BRICK_BREAKER,
            isEn = state.strings.isEn,
            modifier = modifier,
            onPlay = { activeLaunch = SearchSecretTarget.BRICK_BREAKER }
        )
        SearchSecretTarget.SECRET_MATRIX -> ArcadeHeroLaunchCard(
            title = state.strings.t("סוד המטריקס • גשם קוד אינטראקטיבי", "Matrix Secret • Interactive Code Rain"),
            subtitle = state.strings.t("גילית קוד סודי! גע במסך כדי לעקם ולפוצץ גלי קוד ירוקים בזמן אמת.", "Secret unlocked! Touch & drag to bend and shatter live digital code rain."),
            badgeText = state.strings.t("סוד נסתר ★", "SECRET ★"),
            accent = Color(0xFF00E676),
            secondary = Color(0xFF00B8D4),
            previewKind = SearchSecretTarget.SECRET_MATRIX,
            isEn = state.strings.isEn,
            modifier = modifier,
            onPlay = { activeLaunch = SearchSecretTarget.SECRET_MATRIX }
        )
        SearchSecretTarget.SECRET_GRAVITY -> BarrelRollSecretCard(
            isEn = state.strings.isEn,
            modifier = modifier,
            onOpenZeroG = { activeLaunch = SearchSecretTarget.SECRET_GRAVITY }
        )
        SearchSecretTarget.SECRET_VAULT -> SecretVaultHubCard(
            state = state,
            modifier = modifier,
            onLaunch = { activeLaunch = it }
        )
        SearchSecretTarget.MAGIC_TILES -> Unit
    }

    when (activeLaunch) {
        SearchSecretTarget.MAGIC_TILES -> MagicTilesLikedSongsDialog(
            state = state,
            vm = vm,
            onDismiss = { activeLaunch = null }
        )
        SearchSecretTarget.PACMAN -> NeonPacmanGameDialog(
            isEn = state.strings.isEn,
            onDismiss = { activeLaunch = null }
        )
        SearchSecretTarget.BATTLESHIP -> NavalBattleshipGameDialog(
            isEn = state.strings.isEn,
            onDismiss = { activeLaunch = null }
        )
        SearchSecretTarget.MINESWEEPER -> QuantumMinesweeperGameDialog(
            isEn = state.strings.isEn,
            onDismiss = { activeLaunch = null }
        )
        SearchSecretTarget.BRICK_BREAKER -> NeonBrickBreakerGameDialog(
            isEn = state.strings.isEn,
            onDismiss = { activeLaunch = null }
        )
        SearchSecretTarget.SECRET_MATRIX -> MatrixDigitalRainSecretDialog(
            isEn = state.strings.isEn,
            onDismiss = { activeLaunch = null }
        )
        SearchSecretTarget.SECRET_GRAVITY -> ZeroGravitySecretPlaygroundDialog(
            isEn = state.strings.isEn,
            onDismiss = { activeLaunch = null }
        )
        else -> Unit
    }
}

@Composable
private fun ArcadeHeroLaunchCard(
    title: String,
    subtitle: String,
    badgeText: String,
    accent: Color,
    secondary: Color,
    previewKind: SearchSecretTarget,
    isEn: Boolean,
    modifier: Modifier = Modifier,
    onPlay: () -> Unit
) {
    val lg = LocalLiquidGlass.current
    val pulse by rememberInfiniteTransition(label = "arc_card_p").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200), AnimRepeatMode.Reverse),
        label = "arc_f"
    )

    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.SportsEsports, null, tint = accent, modifier = Modifier.size(18.dp))
                Text(
                    text = if (isEn) "Hidden Arcade Secret" else "משחק סודי בחיפוש",
                    color = SpotifyWhite,
                    fontWeight = FontWeight.Black,
                    fontSize = 14.5.sp
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(accent.copy(alpha = 0.18f))
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(50))
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text(badgeText, color = accent, fontSize = 10.5.sp, fontWeight = FontWeight.Black)
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 24.dp, tintColor = accent, tintStrength = 0.24f, activeGlow = true)
                    else Modifier
                )
                .clickable { onPlay() },
            shape = RoundedCornerShape(if (lg.isActive) 24.dp else 20.dp),
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else Color(0xFF0C1224))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                lerp(Color(0xFF0E1834), accent.copy(alpha = 0.30f), 0.25f + 0.18f * pulse),
                                Color(0xFF0D0B22),
                                lerp(Color(0xFF0B1C2E), secondary.copy(alpha = 0.32f), 0.22f + 0.18f * pulse)
                            )
                        )
                    )
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Custom live vector Canvas thumbnail per game!
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF070B18))
                            .border(1.5.dp, Brush.linearGradient(listOf(accent, secondary)), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize().padding(7.dp)) {
                            val w = size.width
                            val h = size.height
                            when (previewKind) {
                                SearchSecretTarget.PACMAN -> {
                                    // Glowing Pac-Man chomping energy dots!
                                    val mouth = 26f + 16f * pulse
                                    drawArc(
                                        color = Color(0xFFFFD54F),
                                        startAngle = mouth,
                                        sweepAngle = 360f - mouth * 2f,
                                        useCenter = true,
                                        topLeft = Offset(w * 0.06f, h * 0.18f),
                                        size = Size(w * 0.56f, h * 0.64f)
                                    )
                                    drawCircle(Color(0xFF070B18), radius = 2.6.dp.toPx(), center = Offset(w * 0.36f, h * 0.34f))
                                    drawCircle(Color(0xFF38E8FF), radius = 3.dp.toPx(), center = Offset(w * 0.72f, h * 0.50f))
                                    drawCircle(Color(0xFFFF5286), radius = 4.5.dp.toPx(), center = Offset(w * 0.89f, h * 0.50f))
                                }
                                SearchSecretTarget.BATTLESHIP -> {
                                    // Glowing sonar rings + rotating radar beam!
                                    val c = Offset(w / 2f, h / 2f)
                                    drawCircle(Color(0xFF2EE6A6).copy(alpha = 0.28f), w * 0.48f, c, style = Stroke(1.3.dp.toPx()))
                                    drawCircle(Color(0xFF2EE6A6).copy(alpha = 0.42f), w * 0.28f, c, style = Stroke(1.2.dp.toPx()))
                                    val ang = pulse * 2f * PI.toFloat()
                                    drawLine(Color(0xFF2EE6A6), c, Offset(c.x + cos(ang) * w * 0.46f, c.y + sin(ang) * h * 0.46f), 2.2.dp.toPx(), StrokeCap.Round)
                                    drawCircle(Color(0xFFFF5252), 3.6.dp.toPx(), Offset(w * 0.68f, h * 0.32f))
                                }
                                SearchSecretTarget.MINESWEEPER -> {
                                    // Spiked plasma quantum mine!
                                    val c = Offset(w / 2f, h / 2f)
                                    for (k in 0 until 8) {
                                        val a = (k * PI / 4.0).toFloat()
                                        drawLine(
                                            Color(0xFFFF5286),
                                            Offset(c.x + cos(a) * w * 0.18f, c.y + sin(a) * h * 0.18f),
                                            Offset(c.x + cos(a) * w * 0.46f, c.y + sin(a) * h * 0.46f),
                                            2.4.dp.toPx(),
                                            StrokeCap.Round
                                        )
                                    }
                                    drawCircle(Color(0xFFFF5286), w * 0.28f, c)
                                    drawCircle(Color.White.copy(alpha = 0.85f), w * 0.09f, Offset(c.x - w * 0.08f, c.y - h * 0.08f))
                                }
                                SearchSecretTarget.BRICK_BREAKER -> {
                                    val colors = listOf(Color(0xFFFF5286), Color(0xFFFFD54F), Color(0xFF2EE6A6))
                                    for (r in 0..2) {
                                        for (c in 0..2) {
                                            drawRoundRect(
                                                color = colors[r],
                                                topLeft = Offset(c * (w / 3f) + 2f, r * (h * 0.18f) + 2f),
                                                size = Size(w / 3f - 4f, h * 0.14f),
                                                cornerRadius = CornerRadius(3f, 3f)
                                            )
                                        }
                                    }
                                    drawCircle(Color.White, 3.5.dp.toPx(), Offset(w * (0.35f + 0.30f * pulse), h * 0.68f))
                                    drawRoundRect(Color(0xFF38C6FF), Offset(w * 0.22f, h * 0.84f), Size(w * 0.56f, h * 0.12f), CornerRadius(6f, 6f))
                                }
                                else -> {
                                    for (col in 0..4) {
                                        val x = (col + 0.5f) * (w / 5f)
                                        val yStart = ((pulse + col * 0.23f) % 1f) * h * 0.4f
                                        drawLine(
                                            Brush.verticalGradient(listOf(Color.Transparent, Color(0xFF00E676), Color.White)),
                                            Offset(x, yStart),
                                            Offset(x, (yStart + h * 0.58f).coerceAtMost(h)),
                                            2.5.dp.toPx(),
                                            StrokeCap.Round
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 15.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(3.dp))
                        Text(subtitle, color = Color(0xFFC4DAFA), fontSize = 11.8.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Brush.linearGradient(listOf(accent, secondary)))
                            .padding(horizontal = 13.dp, vertical = 9.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFF050812), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(if (isEn) "Play" else "שחק", color = Color(0xFF050812), fontWeight = FontWeight.Black, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BarrelRollSecretCard(
    isEn: Boolean,
    modifier: Modifier = Modifier,
    onOpenZeroG: () -> Unit
) {
    val spinDeg = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        spinDeg.snapTo(0f)
        spinDeg.animateTo(360f, tween(durationMillis = 950))
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { rotationZ = spinDeg.value }
    ) {
        ArcadeHeroLaunchCard(
            title = if (isEn) "360° Barrel Roll & Zero-Gravity Lab!" else "גלגול 360° • מעבדת אפס כבידה!",
            subtitle = if (isEn) "Secret triggered! Tap to enter the Zero-G Physics Playground or spin again!" else "הפעלת סוד נסתר! היכנס למגרש כוח המשיכה או לחץ להסתובב שוב.",
            badgeText = if (isEn) "360° SECRET ★" else "סוד 360° ★",
            accent = Color(0xFF38C6FF),
            secondary = Color(0xFFFF52B5),
            previewKind = SearchSecretTarget.BRICK_BREAKER,
            isEn = isEn,
            onPlay = {
                scope.launch {
                    spinDeg.snapTo(0f)
                    spinDeg.animateTo(360f, tween(650))
                    onOpenZeroG()
                }
            }
        )
    }
}

@Composable
private fun SecretVaultHubCard(
    state: UiState,
    modifier: Modifier = Modifier,
    onLaunch: (SearchSecretTarget) -> Unit
) {
    val ctx = LocalContext.current
    val isEn = state.strings.isEn
    val lg = LocalLiquidGlass.current

    data class VaultEntry(
        val target: SearchSecretTarget,
        val titleHe: String,
        val titleEn: String,
        val keyHint: String,
        val statText: String,
        val color: Color
    )

    val entries = listOf(
        VaultEntry(SearchSecretTarget.PACMAN, "פקמן ניאון", "Neon Pac-Man", "פקמן", "${ArcadeProgressStore.getStage(ctx, "pacman")}/5000", Color(0xFFFFD54F)),
        VaultEntry(SearchSecretTarget.BATTLESHIP, "הטבעת ספינות", "Battleship Radar", "הטבעת ספינות", "${ArcadeProgressStore.getStage(ctx, "battleship")}/5000", Color(0xFF2EE6A6)),
        VaultEntry(SearchSecretTarget.MINESWEEPER, "שולה מוקשים", "Quantum Mines", "שולה מוקשים", "${ArcadeProgressStore.getStage(ctx, "minesweeper")}/5000", Color(0xFFFF5286)),
        VaultEntry(SearchSecretTarget.BRICK_BREAKER, "שובר לבנים", "Brick Breaker", "שובר לבנים", "${ArcadeProgressStore.getStage(ctx, "brick")}/5000", Color(0xFFC084FC)),
        VaultEntry(SearchSecretTarget.MAGIC_TILES, "אריחי קסם", "Magic Tiles", "תווי השיר", "HD", Color(0xFF38C6FF)),
        VaultEntry(SearchSecretTarget.SECRET_MATRIX, "סוד המטריקס", "Matrix Rain", "מטריקס", "LIVE", Color(0xFF00E676)),
        VaultEntry(SearchSecretTarget.SECRET_GRAVITY, "אפס כבידה", "Zero-G Lab", "כוח משיכה", "360°", Color(0xFFFF80AB))
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .then(
                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 24.dp, tintColor = Color(0xFFC084FC), tintStrength = 0.22f, activeGlow = true)
                else Modifier
            ),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else Color(0xFF0B1022))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0xFF141032), Color(0xFF090D1D))))
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = Color(0xFFFFD54F), modifier = Modifier.size(20.dp))
                Text(
                    text = if (isEn) "Sonify Secret Arcade Vault" else "כספת הסודות והמשחקים של Sonify",
                    color = SpotifyWhite,
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (isEn) "Tap any hidden game or secret (each arcade game has 5,000 procedural stages!)"
                else "כל משחקי הארקייד (5,000 שלבים לכל משחק!) והסודות הנסתרים בחיפוש:",
                color = Color(0xFFB5CCEF),
                fontSize = 12.sp
            )
            Spacer(Modifier.height(12.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(entries.size) { idx ->
                    val item = entries[idx]
                    Column(
                        modifier = Modifier
                            .width(126.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(item.color.copy(alpha = 0.14f))
                            .border(1.2.dp, item.color.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                            .clickable { onLaunch(item.target) }
                            .padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(item.color.copy(alpha = 0.25f))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(item.statText, color = item.color, fontSize = 10.sp, fontWeight = FontWeight.Black)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (isEn) item.titleEn else item.titleHe,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "\"${item.keyHint}\"",
                            color = SpotifySubtle,
                            fontSize = 10.5.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

// =====================================================================
// GAME 1: NEON PAC-MAN PRO — 5,000 PROCEDURAL CYBER-LABYRINTH STAGES!
// =====================================================================

private object PacMazeGenerator {
    const val COLS = 15
    const val ROWS = 17

    data class PacMazeData(
        val walls: Array<BooleanArray>,    // [row][col]
        val pellets: Array<IntArray>,      // 0=empty, 1=dot, 2=power orb
        val totalPellets: Int
    )

    fun generate(stage: Int): PacMazeData {
        val rng = Random(stage.toLong() * 7919L + 1337L)
        val walls = Array(ROWS) { BooleanArray(COLS) }

        for (r in 0 until ROWS) {
            walls[r][0] = true
            walls[r][COLS - 1] = true
        }
        for (c in 0 until COLS) {
            walls[0][c] = true
            walls[ROWS - 1][c] = true
        }
        // Horizontal wrap-around warp tunnel at row 8
        walls[8][0] = false
        walls[8][COLS - 1] = false
        walls[8][1] = false
        walls[8][COLS - 2] = false

        // Symmetric procedural walls
        val density = (0.30 + ((stage % 15) * 0.008)).coerceIn(0.28, 0.42)
        for (r in 2 until ROWS - 2) {
            for (c in 2..6) {
                if (r in 5..10 && c in 4..10) continue
                if (r == 13 && c in 5..9) continue
                if ((r % 2 == 0 && c % 2 == 0) || (rng.nextDouble() < density && (r % 2 == 0 || c % 2 == 0))) {
                    walls[r][c] = true
                    walls[r][COLS - 1 - c] = true
                }
            }
        }
        for (r in intArrayOf(2, 3, 11, 14)) {
            if (rng.nextDouble() < 0.62) walls[r][7] = true
        }

        // Central Ghost House (rows 6..9, cols 5..9)
        for (r in 6..9) {
            for (c in 5..9) {
                walls[r][c] = (r == 6 || r == 9 || c == 5 || c == 9)
            }
        }
        walls[6][7] = false // Laser ghost gate

        // Guaranteed open spawn, corridors & power orb corners
        val mustOpen = arrayOf(7 to 13, 6 to 13, 8 to 13, 1 to 1, 13 to 1, 1 to 15, 13 to 15, 7 to 5, 7 to 7, 7 to 8)
        for ((c, r) in mustOpen) walls[r][c] = false

        // BFS flood-fill from Pac-Man spawn (7, 13) to guarantee 100% solvability on ALL 5,000 stages!
        fun reachableSet(): Array<BooleanArray> {
            val vis = Array(ROWS) { BooleanArray(COLS) }
            val q = ArrayDeque<Pair<Int, Int>>()
            vis[13][7] = true
            q.add(7 to 13)
            val dirs = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
            while (q.isNotEmpty()) {
                val (cx, cy) = q.removeFirst()
                for ((dx, dy) in dirs) {
                    val nx = (cx + dx + COLS) % COLS
                    val ny = cy + dy
                    if (ny in 0 until ROWS && !walls[ny][nx] && !vis[ny][nx]) {
                        vis[ny][nx] = true
                        q.add(nx to ny)
                    }
                }
            }
            return vis
        }

        repeat(32) {
            val vis = reachableSet()
            var isoC = -1
            var isoR = -1
            outer@ for (r in 1 until ROWS - 1) {
                for (c in 1 until COLS - 1) {
                    if (!walls[r][c] && !vis[r][c]) {
                        isoC = c; isoR = r; break@outer
                    }
                }
            }
            if (isoC < 0) return@repeat
            var bestW: Pair<Int, Int>? = null
            var bestDist = 999
            for ((dx, dy) in arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                val wx = isoC + dx
                val wy = isoR + dy
                if (wx in 1 until COLS - 1 && wy in 1 until ROWS - 1 && walls[wy][wx]) {
                    if (!(wy in 6..9 && wx in 5..9)) {
                        val d = abs(wx - 7) + abs(wy - 8)
                        if (d < bestDist) {
                            bestDist = d
                            bestW = wx to wy
                        }
                    }
                }
            }
            if (bestW != null) {
                walls[bestW.second][bestW.first] = false
                walls[bestW.second][COLS - 1 - bestW.first] = false
            } else {
                walls[isoR][isoC] = true
                walls[isoR][COLS - 1 - isoC] = true
            }
        }

        val finalVis = reachableSet()
        val pellets = Array(ROWS) { IntArray(COLS) }
        var total = 0
        for (r in 1 until ROWS - 1) {
            for (c in 1 until COLS - 1) {
                if (!walls[r][c] && finalVis[r][c]) {
                    val inHouse = r in 6..9 && c in 5..9
                    val isSpawn = (r == 13 && c == 7)
                    if (!inHouse && !isSpawn) {
                        val isCornerOrb = (r == 1 || r == ROWS - 2) && (c == 1 || c == COLS - 2)
                        pellets[r][c] = if (isCornerOrb) 2 else 1
                        total++
                    }
                }
            }
        }
        return PacMazeData(walls, pellets, total)
    }
}

private class PacGhost(
    val id: Int,
    var x: Float,
    var y: Float,
    var dirX: Int,
    var dirY: Int,
    val baseColor: Color,
    var releaseDelaySec: Float,
    var eatenRespawnSec: Float = 0f
)

@Composable
fun NeonPacmanGameDialog(
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var stage by remember { mutableIntStateOf(ArcadeProgressStore.getStage(ctx, "pacman")) }
    var highestUnlocked by remember { mutableIntStateOf(ArcadeProgressStore.getStage(ctx, "pacman")) }
    var bestScore by remember { mutableIntStateOf(ArcadeProgressStore.getBestScore(ctx, "pacman")) }
    var sfxOn by remember { mutableStateOf(ArcadeSfx.enabled) }

    var score by remember { mutableIntStateOf(0) }
    var lives by remember { mutableIntStateOf(3) }
    var status by remember { mutableStateOf("PLAYING") } // PLAYING, STAGE_CLEAR, GAME_OVER
    var pelletsLeft by remember { mutableIntStateOf(1) }
    var frightenedTimer by remember { mutableFloatStateOf(0f) }
    var ghostEatCombo by remember { mutableIntStateOf(0) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var chompAlt by remember { mutableStateOf(false) }

    var maze by remember { mutableStateOf(PacMazeGenerator.generate(stage)) }
    var pacX by remember { mutableFloatStateOf(7f) }
    var pacY by remember { mutableFloatStateOf(13f) }
    var pacDirX by remember { mutableIntStateOf(1) }
    var pacDirY by remember { mutableIntStateOf(0) }
    var desiredDirX by remember { mutableIntStateOf(1) }
    var desiredDirY by remember { mutableIntStateOf(0) }
    var bonusGemActive by remember { mutableStateOf(false) }
    var bonusGemCollected by remember { mutableStateOf(false) }

    val ghosts = remember { mutableListOf<PacGhost>() }
    val sparks = remember { mutableListOf<ArcadeSpark>() }
    val ripples = remember { mutableListOf<ArcadeRipple>() }
    val shakeX = remember { Animatable(0f) }
    var boardW by remember { mutableFloatStateOf(1f) }
    var boardH by remember { mutableFloatStateOf(1f) }

    val biome = remember(stage) { biomeForStage(stage) }

    fun spawnPacSparks(gx: Float, gy: Float, color: Color, count: Int) {
        val cell = min(boardW / PacMazeGenerator.COLS, boardH / PacMazeGenerator.ROWS)
        val ox = (boardW - cell * PacMazeGenerator.COLS) * 0.5f
        val oy = (boardH - cell * PacMazeGenerator.ROWS) * 0.5f
        val px = ox + (gx + 0.5f) * cell
        val py = oy + (gy + 0.5f) * cell
        for (i in 0 until count) {
            val a = Random.nextDouble(0.0, 2.0 * PI)
            val sp = Random.nextFloat() * 280f + 70f
            sparks.add(ArcadeSpark(px, py, (cos(a) * sp).toFloat(), (sin(a) * sp).toFloat(), 1f, Random.nextFloat() * 3.8f + 1.8f, if (i % 3 == 0) Color.White else color))
        }
        ripples.add(ArcadeRipple(px, py, 0f, cell * 2.2f, color))
        if (sparks.size > 140) sparks.subList(0, sparks.size - 140).clear()
    }

    fun resetPositionsOnly() {
        pacX = 7f
        pacY = 13f
        pacDirX = 1; pacDirY = 0
        desiredDirX = 1; desiredDirY = 0
        frightenedTimer = 0f
        ghostEatCombo = 0
        ghosts.clear()
        val ghostColors = listOf(Color(0xFFFF3D71), Color(0xFFFF70D9), Color(0xFF00E5FF), Color(0xFFFF9F1C))
        val ghostCount = if (stage <= 3) 3 else 4
        for (i in 0 until ghostCount) {
            ghosts.add(
                PacGhost(
                    id = i,
                    x = (6 + (i % 3)).toFloat(),
                    y = if (i == 0) 5f else 7.5f,
                    dirX = if (i % 2 == 0) 1 else -1,
                    dirY = 0,
                    baseColor = ghostColors[i],
                    releaseDelaySec = i * 1.4f
                )
            )
        }
    }

    fun loadStage(newStage: Int, resetScoreAndLives: Boolean) {
        stage = newStage.coerceIn(1, ARCADE_MAX_STAGES)
        val generated = PacMazeGenerator.generate(stage)
        maze = generated
        pelletsLeft = generated.totalPellets
        bonusGemActive = false
        bonusGemCollected = false
        if (resetScoreAndLives) {
            score = 0
            lives = 3
        }
        sparks.clear()
        ripples.clear()
        resetPositionsOnly()
        status = "PLAYING"
    }

    LaunchedEffect(Unit) {
        loadStage(stage, resetScoreAndLives = true)
    }

    fun isWalkable(col: Int, row: Int, allowGhostGate: Boolean): Boolean {
        if (row !in 0 until PacMazeGenerator.ROWS) return false
        val wc = (col + PacMazeGenerator.COLS) % PacMazeGenerator.COLS
        if (!allowGhostGate && row == 6 && wc == 7) return false
        return !maze.walls[row][wc]
    }

    fun steer(dx: Int, dy: Int) {
        desiredDirX = dx
        desiredDirY = dy
        // Instant 180-degree reversal is always allowed!
        if (dx == -pacDirX && dy == -pacDirY) {
            pacDirX = dx
            pacDirY = dy
        }
    }

    // 60 FPS Smooth Arcade Pac-Man Game Loop
    LaunchedEffect(status, stage) {
        if (status != "PLAYING") return@LaunchedEffect
        var lastNs = 0L
        while (status == "PLAYING") {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.045f)
                lastNs = nowNs
                elapsedSec += dt

                if (frightenedTimer > 0f) {
                    frightenedTimer = (frightenedTimer - dt).coerceAtLeast(0f)
                    if (frightenedTimer <= 0f) ghostEatCombo = 0
                }

                // Speed scales gracefully across 5,000 stages
                val stageFactor = min(1f, (stage - 1) / 40f)
                val pacSpeed = 5.4f + stageFactor * 1.6f
                val ghostBaseSpeed = 3.8f + stageFactor * 2.1f

                // Move Pac-Man with smooth center-snap turning
                val cx = pacX.roundToInt()
                val cy = pacY.roundToInt()
                val nearCenter = abs(pacX - cx) < 0.16f && abs(pacY - cy) < 0.16f
                if (nearCenter) {
                    if ((desiredDirX != 0 || desiredDirY != 0) && isWalkable(cx + desiredDirX, cy + desiredDirY, allowGhostGate = false)) {
                        if (desiredDirX != pacDirX || desiredDirY != pacDirY) {
                            pacX = cx.toFloat()
                            pacY = cy.toFloat()
                        }
                        pacDirX = desiredDirX
                        pacDirY = desiredDirY
                    }
                    if (!isWalkable(cx + pacDirX, cy + pacDirY, allowGhostGate = false)) {
                        pacX = cx.toFloat()
                        pacY = cy.toFloat()
                    }
                }
                if (isWalkable(cx + pacDirX, cy + pacDirY, allowGhostGate = false) || !nearCenter) {
                    pacX += pacDirX * pacSpeed * dt
                    pacY += pacDirY * pacSpeed * dt
                    // Warp tunnel wrap-around!
                    if (pacX < -0.45f) pacX = PacMazeGenerator.COLS - 0.55f
                    if (pacX > PacMazeGenerator.COLS - 0.55f) pacX = -0.45f
                    if (pacDirX != 0) pacY += (cy - pacY) * (dt * 18f).coerceAtMost(1f)
                    if (pacDirY != 0) pacX += (cx - pacX) * (dt * 18f).coerceAtMost(1f)
                }

                // Eat pellets & power orbs
                val eatC = (pacX.roundToInt() + PacMazeGenerator.COLS) % PacMazeGenerator.COLS
                val eatR = pacY.roundToInt().coerceIn(0, PacMazeGenerator.ROWS - 1)
                val pVal = maze.pellets[eatR][eatC]
                if (pVal > 0) {
                    maze.pellets[eatR][eatC] = 0
                    pelletsLeft = (pelletsLeft - 1).coerceAtLeast(0)
                    if (pVal == 2) {
                        score += 50
                        frightenedTimer = (6.8f - stageFactor * 2.6f).coerceAtLeast(3.6f)
                        ghostEatCombo = 0
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        ArcadeSfx.playTone(320.0, 960.0, 170, gain = 0.24)
                        spawnPacSparks(eatC.toFloat(), eatR.toFloat(), Color(0xFF38E8FF), 18)
                    } else {
                        score += 10
                        chompAlt = !chompAlt
                        ArcadeSfx.playTone(if (chompAlt) 380.0 else 460.0, if (chompAlt) 510.0 else 320.0, 42, gain = 0.11)
                        spawnPacSparks(eatC.toFloat(), eatR.toFloat(), Color(0xFFFFD54F), 3)
                    }
                    if (!bonusGemCollected && pelletsLeft <= maze.totalPellets / 2) {
                        bonusGemActive = true
                    }
                    if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)

                    if (pelletsLeft <= 0) {
                        status = "STAGE_CLEAR"
                        ArcadeProgressStore.recordWin(ctx, "pacman", stage, score)
                        highestUnlocked = ArcadeProgressStore.getStage(ctx, "pacman")
                        ArcadeSfx.playVictoryChord()
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }

                // Eat bonus gem at (7, 10)
                if (bonusGemActive && !bonusGemCollected && hypot(pacX - 7f, pacY - 10f) < 0.65f) {
                    bonusGemCollected = true
                    bonusGemActive = false
                    score += 300 + stage * 5
                    if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)
                    ArcadeSfx.playTone(540.0, 1280.0, 210, gain = 0.24)
                    spawnPacSparks(7f, 10f, Color(0xFFFF52B5), 24)
                }

                // Update Ghosts AI
                val allDirs = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
                for (g in ghosts) {
                    if (g.releaseDelaySec > 0f) {
                        g.releaseDelaySec = (g.releaseDelaySec - dt).coerceAtLeast(0f)
                        continue
                    }
                    if (g.eatenRespawnSec > 0f) {
                        g.eatenRespawnSec = (g.eatenRespawnSec - dt).coerceAtLeast(0f)
                        if (g.eatenRespawnSec <= 0f) { g.x = 7f; g.y = 5f }
                        continue
                    }
                    // Smooth exit from Ghost House
                    if (g.y in 6.0f..8.8f && g.x in 5.2f..8.8f) {
                        g.x += (7f - g.x) * (dt * 6f).coerceAtMost(1f)
                        g.y -= 3.2f * dt
                        if (g.y <= 5.1f) { g.y = 5f; g.x = 7f; g.dirX = if (g.id % 2 == 0) 1 else -1; g.dirY = 0 }
                        continue
                    }

                    val gSpeed = if (frightenedTimer > 0f) ghostBaseSpeed * 0.64f else ghostBaseSpeed * (0.94f + g.id * 0.04f)
                    val gcx = g.x.roundToInt()
                    val gcy = g.y.roundToInt()
                    val gCenter = abs(g.x - gcx) < 0.14f && abs(g.y - gcy) < 0.14f
                    if (gCenter) {
                        val valid = allDirs.filter { (dx, dy) ->
                            val isReverse = (dx == -g.dirX && dy == -g.dirY)
                            !isReverse && isWalkable(gcx + dx, gcy + dy, allowGhostGate = false)
                        }
                        val choices = valid.ifEmpty { allDirs.filter { (dx, dy) -> isWalkable(gcx + dx, gcy + dy, allowGhostGate = false) } }
                        if (choices.isNotEmpty()) {
                            val chaseChance = (0.55f + stageFactor * 0.35f).coerceAtMost(0.92f)
                            val chosen = if (frightenedTimer > 0f) {
                                // Flee from Pac-Man!
                                choices.maxByOrNull { (dx, dy) -> hypot((gcx + dx - pacX).toDouble(), (gcy + dy - pacY).toDouble()) } ?: choices.first()
                            } else if (Random.nextFloat() < chaseChance) {
                                // Target Pac-Man (Ghost 1 aims 3 tiles ahead like Pinky!)
                                val tx = if (g.id == 1) pacX + pacDirX * 3f else pacX
                                val ty = if (g.id == 1) pacY + pacDirY * 3f else pacY
                                choices.minByOrNull { (dx, dy) -> hypot((gcx + dx - tx).toDouble(), (gcy + dy - ty).toDouble()) } ?: choices.first()
                            } else {
                                choices[Random.nextInt(choices.size)]
                            }
                            if (chosen.first != g.dirX || chosen.second != g.dirY) {
                                g.x = gcx.toFloat()
                                g.y = gcy.toFloat()
                            }
                            g.dirX = chosen.first
                            g.dirY = chosen.second
                        }
                    }
                    g.x += g.dirX * gSpeed * dt
                    g.y += g.dirY * gSpeed * dt
                    if (g.x < -0.45f) g.x = PacMazeGenerator.COLS - 0.55f
                    if (g.x > PacMazeGenerator.COLS - 0.55f) g.x = -0.45f

                    // Collision with Pac-Man!
                    if (hypot(g.x - pacX, g.y - pacY) < 0.62f) {
                        if (frightenedTimer > 0f) {
                            ghostEatCombo++
                            val pts = 200 * (1 shl (ghostEatCombo - 1).coerceAtMost(3))
                            score += pts
                            if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)
                            spawnPacSparks(g.x, g.y, Color(0xFF38E8FF), 26)
                            g.eatenRespawnSec = 3.2f
                            g.x = 7f; g.y = 7.5f
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            ArcadeSfx.playTone(420.0, 1400.0, 190, gain = 0.25)
                        } else {
                            lives--
                            spawnPacSparks(pacX, pacY, Color(0xFFFF3D71), 28)
                            ArcadeSfx.playExplosion(heavy = true)
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            scope.launch {
                                shakeX.snapTo(-14f); shakeX.animateTo(14f, tween(45)); shakeX.animateTo(0f, spring(0.5f, 450f))
                            }
                            if (lives <= 0) {
                                status = "GAME_OVER"
                            } else {
                                resetPositionsOnly()
                            }
                            break
                        }
                    }
                }

                // Update particles & ripples
                val sIt = sparks.iterator()
                while (sIt.hasNext()) {
                    val p = sIt.next()
                    p.x += p.vx * dt; p.y += p.vy * dt; p.life -= dt * 2.4f
                    if (p.life <= 0f) sIt.remove()
                }
                val rIt = ripples.iterator()
                while (rIt.hasNext()) {
                    val r = rIt.next()
                    r.progress += dt * 3.2f
                    if (r.progress >= 1f) rIt.remove()
                }

                frameTick = nowNs
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(biome.bgTop, biome.bgBottom)))
                .statusBarsPadding()
                .navigationBarsPadding()
                .graphicsLayer { translationX = shakeX.value }
        ) {
            // Top HUD
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.48f))
                ) { Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(19.dp)) }

                StageSelectorStrip(
                    stage = stage,
                    highestUnlocked = highestUnlocked,
                    accent = Color(0xFFFFD54F),
                    isEn = isEn,
                    onSelectStage = { loadStage(it, resetScoreAndLives = false) }
                )

                IconButton(
                    onClick = { sfxOn = !sfxOn; ArcadeSfx.enabled = sfxOn },
                    modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.48f))
                ) { Icon(if (sfxOn) Icons.Rounded.VolumeUp else Icons.Rounded.DoNotDisturbOn, null, tint = if (sfxOn) Color(0xFFFFD54F) else SpotifySubtle, modifier = Modifier.size(18.dp)) }
            }

            // Score, World Biome & Lives Strip
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("$score", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black)
                    Text("${biome.name(isEn)} • ${if (isEn) "Best" else "שיא"}: $bestScore", color = biome.wallGlow, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    repeat(3) { i ->
                        Icon(
                            if (i < lives) Icons.Rounded.Favorite else Icons.Rounded.HeartBroken,
                            null,
                            tint = if (i < lives) Color(0xFFFF4D6D) else Color.White.copy(alpha = 0.22f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Main Neon Labyrinth Canvas (LTR-locked + Full Swipe Controls!)
            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp)) {
                var dragAccumX by remember { mutableFloatStateOf(0f) }
                var dragAccumY by remember { mutableFloatStateOf(0f) }
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { boardW = it.width.toFloat().coerceAtLeast(1f); boardH = it.height.toFloat().coerceAtLeast(1f) }
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { dragAccumX = 0f; dragAccumY = 0f },
                                onDrag = { _, dragAmount ->
                                    dragAccumX += dragAmount.x
                                    dragAccumY += dragAmount.y
                                    if (hypot(dragAccumX, dragAccumY) > 22f) {
                                        if (abs(dragAccumX) > abs(dragAccumY)) {
                                            steer(if (dragAccumX > 0f) 1 else -1, 0)
                                        } else {
                                            steer(0, if (dragAccumY > 0f) 1 else -1)
                                        }
                                        dragAccumX = 0f; dragAccumY = 0f
                                    }
                                }
                            )
                        }
                ) {
                    @Suppress("UNUSED_VARIABLE")
                    val tick = frameTick
                    val cell = min(size.width / PacMazeGenerator.COLS, size.height / PacMazeGenerator.ROWS)
                    val ox = (size.width - cell * PacMazeGenerator.COLS) * 0.5f
                    val oy = (size.height - cell * PacMazeGenerator.ROWS) * 0.5f

                    // Subtle cyber floor grid
                    drawRoundRect(
                        color = Color(0xFF040712),
                        topLeft = Offset(ox - 4f, oy - 4f),
                        size = Size(cell * PacMazeGenerator.COLS + 8f, cell * PacMazeGenerator.ROWS + 8f),
                        cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx())
                    )

                    // 1. Render Glowing Neon Labyrinth Walls
                    for (r in 0 until PacMazeGenerator.ROWS) {
                        for (c in 0 until PacMazeGenerator.COLS) {
                            if (maze.walls[r][c]) {
                                val wx = ox + c * cell + 1.5f
                                val wy = oy + r * cell + 1.5f
                                val ws = (cell - 3f).coerceAtLeast(2f)
                                drawRoundRect(
                                    color = biome.wallPrimary.copy(alpha = 0.24f),
                                    topLeft = Offset(wx, wy),
                                    size = Size(ws, ws),
                                    cornerRadius = CornerRadius(cell * 0.22f, cell * 0.22f)
                                )
                                drawRoundRect(
                                    brush = Brush.linearGradient(listOf(biome.wallGlow.copy(alpha = 0.90f), biome.wallPrimary.copy(alpha = 0.78f))),
                                    topLeft = Offset(wx + 1f, wy + 1f),
                                    size = Size((ws - 2f).coerceAtLeast(1f), (ws - 2f).coerceAtLeast(1f)),
                                    cornerRadius = CornerRadius(cell * 0.20f, cell * 0.20f),
                                    style = Stroke(width = 1.6.dp.toPx())
                                )
                            }
                        }
                    }

                    // Laser ghost house gate
                    drawLine(
                        color = Color(0xFFFF52B5).copy(alpha = 0.85f),
                        start = Offset(ox + 7f * cell + 2f, oy + 6.5f * cell),
                        end = Offset(ox + 8f * cell - 2f, oy + 6.5f * cell),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round
                    )

                    // 2. Render Shimmering Energy Pellets & Power Orbs
                    val orbPulse = 0.80f + 0.26f * sin(elapsedSec * 7.5f)
                    for (r in 0 until PacMazeGenerator.ROWS) {
                        for (c in 0 until PacMazeGenerator.COLS) {
                            val pv = maze.pellets[r][c]
                            if (pv == 0) continue
                            val px = ox + (c + 0.5f) * cell
                            val py = oy + (r + 0.5f) * cell
                            if (pv == 1) {
                                drawCircle(Color(0xFFFFE57F).copy(alpha = 0.90f), radius = cell * 0.13f, center = Offset(px, py))
                            } else {
                                drawCircle(
                                    brush = Brush.radialGradient(listOf(Color.White, Color(0xFF38E8FF), Color.Transparent), Offset(px, py), cell * 0.48f * orbPulse),
                                    radius = cell * 0.48f * orbPulse,
                                    center = Offset(px, py)
                                )
                                drawCircle(Color.White, radius = cell * 0.22f * orbPulse, center = Offset(px, py))
                            }
                        }
                    }

                    // Bonus Neon Diamond Gem
                    if (bonusGemActive && !bonusGemCollected) {
                        val gx = ox + 7.5f * cell
                        val gy = oy + 10.5f * cell + sin(elapsedSec * 6f) * 3f
                        val gr = cell * 0.36f
                        val gem = Path().apply {
                            moveTo(gx, gy - gr)
                            lineTo(gx + gr, gy)
                            lineTo(gx, gy + gr)
                            lineTo(gx - gr, gy)
                            close()
                        }
                        drawPath(gem, Brush.verticalGradient(listOf(Color.White, Color(0xFFFF52B5), Color(0xFFC084FC))))
                        drawPath(gem, Color.White, style = Stroke(1.5.dp.toPx()))
                    }

                    // 3. Render Pac-Man with Golden Aura & Smooth Chomping Mouth!
                    val ppx = ox + (pacX + 0.5f) * cell
                    val ppy = oy + (pacY + 0.5f) * cell
                    val pacR = cell * 0.44f
                    val baseAngle = when {
                        pacDirX > 0 -> 0f
                        pacDirX < 0 -> 180f
                        pacDirY > 0 -> 90f
                        else -> 270f
                    }
                    val mouthDeg = 6f + 34f * abs(sin(elapsedSec * 14f))
                    drawCircle(
                        brush = Brush.radialGradient(listOf(Color(0xFFFFD54F).copy(alpha = 0.36f), Color.Transparent), Offset(ppx, ppy), pacR * 1.75f),
                        radius = pacR * 1.75f,
                        center = Offset(ppx, ppy)
                    )
                    drawArc(
                        brush = Brush.radialGradient(listOf(Color(0xFFFFF59D), Color(0xFFFFCA28), Color(0xFFFF8F00)), Offset(ppx - pacR * 0.2f, ppy - pacR * 0.2f), pacR * 1.2f),
                        startAngle = baseAngle + mouthDeg,
                        sweepAngle = 360f - mouthDeg * 2f,
                        useCenter = true,
                        topLeft = Offset(ppx - pacR, ppy - pacR),
                        size = Size(pacR * 2f, pacR * 2f)
                    )

                    // 4. Render Expressive Neon Ghosts with Moving Eyes & Wavy Skirts!
                    for (g in ghosts) {
                        if (g.eatenRespawnSec > 0f) continue
                        val gx = ox + (g.x + 0.5f) * cell
                        val gy = oy + (g.y + 0.5f) * cell
                        val gr = cell * 0.43f
                        val isFright = frightenedTimer > 0f
                        val flashWhite = isFright && frightenedTimer < 2.0f && (sin(elapsedSec * 22f) > 0f)
                        val bodyCol = when {
                            flashWhite -> Color.White
                            isFright -> Color(0xFF2962FF)
                            else -> g.baseColor
                        }
                        // Outer aura
                        drawCircle(bodyCol.copy(alpha = 0.28f), gr * 1.45f, Offset(gx, gy))
                        // Ghost dome + wavy bottom
                        val gp = Path().apply {
                            moveTo(gx - gr, gy + gr * 0.85f)
                            lineTo(gx - gr, gy - gr * 0.1f)
                            quadraticTo(gx - gr, gy - gr, gx, gy - gr)
                            quadraticTo(gx + gr, gy - gr, gx + gr, gy - gr * 0.1f)
                            lineTo(gx + gr, gy + gr * 0.85f)
                            val wave = sin(elapsedSec * 12f + g.id) * gr * 0.15f
                            lineTo(gx + gr * 0.5f, gy + gr * 0.55f + wave)
                            lineTo(gx, gy + gr * 0.88f - wave)
                            lineTo(gx - gr * 0.5f, gy + gr * 0.55f + wave)
                            close()
                        }
                        drawPath(gp, bodyCol)
                        // Expressive eyes looking in movement direction
                        val eyeOx = g.dirX * gr * 0.12f
                        val eyeOy = g.dirY * gr * 0.12f
                        drawCircle(Color.White, gr * 0.22f, Offset(gx - gr * 0.30f, gy - gr * 0.18f))
                        drawCircle(Color.White, gr * 0.22f, Offset(gx + gr * 0.30f, gy - gr * 0.18f))
                        drawCircle(if (isFright) Color(0xFFFF5252) else Color(0xFF0A1026), gr * 0.11f, Offset(gx - gr * 0.30f + eyeOx, gy - gr * 0.18f + eyeOy))
                        drawCircle(if (isFright) Color(0xFFFF5252) else Color(0xFF0A1026), gr * 0.11f, Offset(gx + gr * 0.30f + eyeOx, gy - gr * 0.18f + eyeOy))
                    }

                    // 5. Shockwaves & Sparks
                    for (r in ripples) {
                        val p = r.progress.coerceIn(0f, 1f)
                        drawCircle(r.color.copy(alpha = (1f - p) * 0.78f), r.maxRadius * p, Offset(r.x, r.y), style = Stroke(2.4.dp.toPx() * (1f - p)))
                    }
                    for (s in sparks) {
                        drawCircle(s.color.copy(alpha = s.life.coerceIn(0f, 1f)), s.radius * s.life.coerceIn(0.2f, 1f), Offset(s.x, s.y))
                    }
                }

                // Stage Clear / Game Over Glass Overlay
                if (status != "PLAYING") {
                    Card(
                        modifier = Modifier.align(Alignment.Center).fillMaxWidth(0.84f).border(1.5.dp, biome.wallGlow, RoundedCornerShape(24.dp)),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xEE0A0F22))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                if (status == "STAGE_CLEAR") Icons.Rounded.EmojiEvents else Icons.Rounded.WarningAmber,
                                null,
                                tint = if (status == "STAGE_CLEAR") Color(0xFFFFD54F) else Color(0xFFFF4D6D),
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = if (status == "STAGE_CLEAR") (if (isEn) "STAGE $stage CLEARED!" else "שלב $stage הושלם!")
                                else (if (isEn) "GAME OVER" else "המשחק נגמר!"),
                                color = Color.White,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text("${if (isEn) "Score" else "ניקוד"}: $score", color = Color(0xFFFFD54F), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            Button(
                                onClick = {
                                    if (status == "STAGE_CLEAR") loadStage((stage + 1).coerceAtMost(ARCADE_MAX_STAGES), resetScoreAndLives = false)
                                    else loadStage(stage, resetScoreAndLives = true)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD54F), contentColor = Color(0xFF060914)),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                Text(
                                    text = if (status == "STAGE_CLEAR") (if (isEn) "Next Stage (${stage + 1})" else "לשלב הבא (${stage + 1})")
                                    else (if (isEn) "Play Again" else "שחק שוב"),
                                    fontWeight = FontWeight.Black
                                )
                            }
                        }
                    }
                }
            }

            // Sleek LTR-Locked Liquid-Glass D-Pad Control Deck
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val dpadBtnMod = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.09f))
                        .border(1.dp, biome.wallGlow.copy(alpha = 0.45f), CircleShape)

                    Box(modifier = dpadBtnMod.clickable { steer(-1, 0); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.ChevronLeft, null, tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(modifier = dpadBtnMod.clickable { steer(0, -1); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.KeyboardArrowUp, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        Box(modifier = dpadBtnMod.clickable { steer(0, 1); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.ExpandMore, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Box(modifier = dpadBtnMod.clickable { steer(1, 0); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.ChevronRight, null, tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                }
            }
        }
    }
}

// =====================================================================
// GAME 2: NAVAL BATTLESHIP DEEP RADAR — 5,000 TACTICAL SEA CAMPAIGNS!
// =====================================================================

private data class NavalShip(
    val id: Int,
    val nameHe: String,
    val nameEn: String,
    val length: Int,
    val cells: List<Pair<Int, Int>>, // (col, row)
    val horizontal: Boolean
)

private object BattleshipGenerator {
    fun gridSizeForStage(stage: Int): Int = when {
        stage <= 4 -> 7
        stage <= 14 -> 8
        else -> 9
    }

    fun fleetSpecForStage(stage: Int): List<Triple<String, String, Int>> = when {
        stage <= 4 -> listOf(
            Triple("משחתת", "Destroyer", 4),
            Triple("צוללת", "Submarine", 3),
            Triple("ספינת טילים", "Corvette", 2),
            Triple("סיור", "Patrol", 2)
        )
        stage <= 14 -> listOf(
            Triple("נושאת מטוסים", "Carrier", 4),
            Triple("משחתת", "Destroyer", 3),
            Triple("צוללת", "Submarine", 3),
            Triple("ספינת טילים", "Corvette", 2),
            Triple("סיור", "Patrol", 2)
        )
        else -> listOf(
            Triple("נושאת מטוסים", "Carrier", 5),
            Triple("אוניית קרב", "Battleship", 4),
            Triple("משחתת", "Destroyer", 3),
            Triple("צוללת", "Submarine", 3),
            Triple("ספינת טילים", "Corvette", 2)
        )
    }

    fun placeFleet(gridSize: Int, specs: List<Triple<String, String, Int>>, seed: Long): List<NavalShip> {
        val rng = Random(seed)
        val occupied = Array(gridSize) { BooleanArray(gridSize) }
        val ships = mutableListOf<NavalShip>()

        for ((idx, spec) in specs.withIndex()) {
            val (he, en, len) = spec
            var placed = false
            for (attempt in 0 until 240) {
                val horiz = rng.nextBoolean()
                val c0 = rng.nextInt(if (horiz) gridSize - len + 1 else gridSize)
                val r0 = rng.nextInt(if (horiz) gridSize else gridSize - len + 1)
                var ok = true
                val cells = mutableListOf<Pair<Int, Int>>()
                for (k in 0 until len) {
                    val c = if (horiz) c0 + k else c0
                    val r = if (horiz) r0 else r0 + k
                    if (occupied[r][c]) { ok = false; break }
                    // Keep ships cleanly spaced on first 140 attempts for prettier visual silhouettes!
                    if (attempt < 140) {
                        for (dr in -1..1) for (dc in -1..1) {
                            val nr = r + dr; val nc = c + dc
                            if (nr in 0 until gridSize && nc in 0 until gridSize && occupied[nr][nc]) ok = false
                        }
                    }
                    cells.add(c to r)
                }
                if (ok) {
                    for ((c, r) in cells) occupied[r][c] = true
                    ships.add(NavalShip(idx, he, en, len, cells, horiz))
                    placed = true
                    break
                }
            }
            if (!placed) {
                // Guaranteed linear fallback
                outer@ for (r in 0 until gridSize) {
                    for (c in 0..(gridSize - len)) {
                        if ((0 until len).all { !occupied[r][c + it] }) {
                            val cells = (0 until len).map { (c + it) to r }
                            cells.forEach { (cc, rr) -> occupied[rr][cc] = true }
                            ships.add(NavalShip(idx, he, en, len, cells, true))
                            break@outer
                        }
                    }
                }
            }
        }
        return ships
    }
}

@Composable
fun NavalBattleshipGameDialog(
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var stage by remember { mutableIntStateOf(ArcadeProgressStore.getStage(ctx, "battleship")) }
    var highestUnlocked by remember { mutableIntStateOf(ArcadeProgressStore.getStage(ctx, "battleship")) }
    var sfxOn by remember { mutableStateOf(ArcadeSfx.enabled) }

    var gridSize by remember { mutableIntStateOf(BattleshipGenerator.gridSizeForStage(stage)) }
    var enemyShips by remember { mutableStateOf<List<NavalShip>>(emptyList()) }
    var playerShips by remember { mutableStateOf<List<NavalShip>>(emptyList()) }

    // 0=unknown, 1=miss(water), 2=hit, 3=sonar_blip
    var enemyFog by remember { mutableStateOf(Array(9) { IntArray(9) }) }
    var playerHits by remember { mutableStateOf(Array(9) { IntArray(9) }) }
    var showPlayerBoard by remember { mutableStateOf(false) }

    var sonarCharges by remember { mutableIntStateOf(1) }
    var sonarArmed by remember { mutableStateOf(false) }
    var salvoCharges by remember { mutableIntStateOf(0) }
    var salvoArmed by remember { mutableStateOf(false) }
    var hitStreak by remember { mutableIntStateOf(0) }
    var shotsFired by remember { mutableIntStateOf(0) }
    var playerTurn by remember { mutableStateOf(true) }
    var battleStatus by remember { mutableStateOf("PLAYING") } // PLAYING, VICTORY, DEFEAT
    var bannerMsg by remember { mutableStateOf("") }

    val aiTargetQueue = remember { ArrayDeque<Pair<Int, Int>>() }
    val sparks = remember { mutableListOf<ArcadeSpark>() }
    val ripples = remember { mutableListOf<ArcadeRipple>() }
    val shakeX = remember { Animatable(0f) }
    var radarTimeSec by remember { mutableFloatStateOf(0f) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var boardW by remember { mutableFloatStateOf(1f) }
    var boardH by remember { mutableFloatStateOf(1f) }

    fun spawnSeaFx(c: Int, r: Int, isHit: Boolean, isSink: Boolean) {
        val cell = min(boardW, boardH) / gridSize.toFloat()
        val ox = (boardW - cell * gridSize) * 0.5f
        val oy = (boardH - cell * gridSize) * 0.5f
        val px = ox + (c + 0.5f) * cell
        val py = oy + (r + 0.5f) * cell
        if (isHit) {
            val cnt = if (isSink) 34 else 18
            for (i in 0 until cnt) {
                val a = Random.nextDouble(0.0, 2.0 * PI)
                val sp = Random.nextFloat() * (if (isSink) 340f else 220f) + 60f
                val col = when (i % 3) { 0 -> Color(0xFFFFEA00); 1 -> Color(0xFFFF5722); else -> Color(0xFFFF1744) }
                sparks.add(ArcadeSpark(px, py, (cos(a) * sp).toFloat(), (sin(a) * sp).toFloat(), 1f, Random.nextFloat() * 4.5f + 2f, col))
            }
            ripples.add(ArcadeRipple(px, py, 0f, cell * (if (isSink) 3.0f else 1.8f), Color(0xFFFF5252)))
        } else {
            ripples.add(ArcadeRipple(px, py, 0f, cell * 1.5f, Color(0xFF80D8FF)))
        }
    }

    fun initCampaign(newStage: Int, fleetSeedOffset: Long = 0L) {
        stage = newStage.coerceIn(1, ARCADE_MAX_STAGES)
        val n = BattleshipGenerator.gridSizeForStage(stage)
        val specs = BattleshipGenerator.fleetSpecForStage(stage)
        gridSize = n
        enemyShips = BattleshipGenerator.placeFleet(n, specs, stage.toLong() * 31337L + 77L)
        playerShips = BattleshipGenerator.placeFleet(n, specs, stage.toLong() * 9973L + 555L + fleetSeedOffset)
        enemyFog = Array(n) { IntArray(n) }
        playerHits = Array(n) { IntArray(n) }
        aiTargetQueue.clear()
        sparks.clear()
        ripples.clear()
        sonarCharges = 1
        sonarArmed = false
        salvoCharges = 0
        salvoArmed = false
        hitStreak = 0
        shotsFired = 0
        playerTurn = true
        showPlayerBoard = false
        battleStatus = "PLAYING"
        bannerMsg = if (isEn) "Tap enemy radar to launch torpedoes!" else "הקש על רדאר האויב לשיגור טורפדו!"
    }

    LaunchedEffect(Unit) { initCampaign(stage) }

    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = nowNs
                radarTimeSec += dt
                val sIt = sparks.iterator()
                while (sIt.hasNext()) {
                    val p = sIt.next()
                    p.x += p.vx * dt; p.y += p.vy * dt; p.life -= dt * 2.1f
                    if (p.life <= 0f) sIt.remove()
                }
                val rIt = ripples.iterator()
                while (rIt.hasNext()) {
                    val r = rIt.next()
                    r.progress += dt * 2.4f
                    if (r.progress >= 1f) rIt.remove()
                }
                frameTick = nowNs
            }
        }
    }

    fun isShipSunk(ship: NavalShip, board: Array<IntArray>): Boolean =
        ship.cells.all { (c, r) -> board[r][c] == 2 }

    fun runEnemyCounterStrike() {
        scope.launch {
            delay(460L)
            if (battleStatus != "PLAYING") return@launch
            val n = gridSize
            var pick: Pair<Int, Int>? = null
            while (aiTargetQueue.isNotEmpty() && pick == null) {
                val cand = aiTargetQueue.removeFirst()
                if (cand.first in 0 until n && cand.second in 0 until n && playerHits[cand.second][cand.first] == 0) {
                    pick = cand
                }
            }
            if (pick == null) {
                // Checkerboard parity hunt (smarter on higher stages!)
                val unknowns = mutableListOf<Pair<Int, Int>>()
                for (r in 0 until n) for (c in 0 until n) if (playerHits[r][c] == 0) unknowns.add(c to r)
                val parity = if (stage >= 5) unknowns.filter { (c, r) -> (c + r) % 2 == 0 } else unknowns
                val pool = parity.ifEmpty { unknowns }
                if (pool.isNotEmpty()) pick = pool[Random.nextInt(pool.size)]
            }
            if (pick == null) { playerTurn = true; return@launch }

            val (tc, tr) = pick
            val hitShip = playerShips.firstOrNull { s -> s.cells.any { it.first == tc && it.second == tr } }
            val nextBoard = Array(n) { r -> playerHits[r].clone() }
            if (hitShip != null) {
                nextBoard[tr][tc] = 2
                playerHits = nextBoard
                val sunk = isShipSunk(hitShip, nextBoard)
                ArcadeSfx.playExplosion(heavy = sunk)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                for ((dc, dr) in arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                    aiTargetQueue.addFirst((tc + dc) to (tr + dr))
                }
                bannerMsg = if (sunk) {
                    if (isEn) "Enemy sunk your ${hitShip.nameEn}!" else "האויב הטביע את ה${hitShip.nameHe} שלך!"
                } else {
                    if (isEn) "Enemy hit your fleet!" else "האויב פגע בספינה שלך!"
                }
                if (playerShips.all { isShipSunk(it, nextBoard) }) {
                    battleStatus = "DEFEAT"
                }
            } else {
                nextBoard[tr][tc] = 1
                playerHits = nextBoard
                ArcadeSfx.playWaterSplash()
            }
            playerTurn = true
        }
    }

    fun fireAtEnemy(c: Int, r: Int) {
        if (battleStatus != "PLAYING" || !playerTurn || showPlayerBoard) return
        val n = gridSize
        if (c !in 0 until n || r !in 0 until n) return

        val nextFog = Array(n) { row -> enemyFog[row].clone() }

        // 1. Tactical 3x3 Sonar Ping!
        if (sonarArmed && sonarCharges > 0) {
            sonarArmed = false
            sonarCharges--
            var detectedCount = 0
            for (dr in -1..1) for (dc in -1..1) {
                val nc = c + dc; val nr = r + dr
                if (nc in 0 until n && nr in 0 until n && nextFog[nr][nc] == 0) {
                    val hasShip = enemyShips.any { s -> s.cells.any { it.first == nc && it.second == nr } }
                    if (hasShip) {
                        nextFog[nr][nc] = 3
                        detectedCount++
                    } else {
                        nextFog[nr][nc] = 1
                    }
                }
            }
            enemyFog = nextFog
            ArcadeSfx.playTone(720.0, 1480.0, 220, gain = 0.22)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            bannerMsg = if (isEn) "Sonar detected $detectedCount ship signatures!" else "הסונאר זיהה $detectedCount חתימות ספינה!"
            return
        }

        // 2. Normal Shot OR 5-Cell Cross Salvo Strike!
        val targets = if (salvoArmed && salvoCharges > 0) {
            salvoArmed = false
            salvoCharges--
            listOf(c to r, (c - 1) to r, (c + 1) to r, c to (r - 1), c to (r + 1))
                .filter { (tc, tr) -> tc in 0 until n && tr in 0 until n && (nextFog[tr][tc] == 0 || nextFog[tr][tc] == 3) }
        } else {
            if (nextFog[r][c] == 1 || nextFog[r][c] == 2) return
            listOf(c to r)
        }
        if (targets.isEmpty()) return

        shotsFired++
        var anyHit = false
        var sunkShip: NavalShip? = null
        for ((tc, tr) in targets) {
            val hitShip = enemyShips.firstOrNull { s -> s.cells.any { it.first == tc && it.second == tr } }
            if (hitShip != null) {
                nextFog[tr][tc] = 2
                anyHit = true
                val sunk = isShipSunk(hitShip, nextFog)
                if (sunk) sunkShip = hitShip
                spawnSeaFx(tc, tr, isHit = true, isSink = sunk)
            } else {
                nextFog[tr][tc] = 1
                spawnSeaFx(tc, tr, isHit = false, isSink = false)
            }
        }
        enemyFog = nextFog

        if (anyHit) {
            hitStreak++
            if (hitStreak == 3) {
                salvoCharges++
                bannerMsg = if (isEn) "3-HIT STREAK! AIR SALVO READY!" else "רצף 3 פגיעות! מטח טילים מוכן!"
            } else if (hitStreak % 2 == 0) {
                sonarCharges = (sonarCharges + 1).coerceAtMost(3)
            }
            ArcadeSfx.playExplosion(heavy = sunkShip != null)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch {
                shakeX.snapTo(-12f); shakeX.animateTo(12f, tween(45)); shakeX.animateTo(0f, spring(0.5f, 460f))
            }
            if (sunkShip != null) {
                bannerMsg = if (isEn) "DIRECT HIT! SUNK ${sunkShip.nameEn.uppercase()}!" else "בול פגיעה! הטבעת ${sunkShip.nameHe}!"
            } else if (hitStreak != 3) {
                bannerMsg = if (isEn) "DIRECT HIT! Fire again!" else "פגיעה ישירה! תור נוסף שלך!"
            }
            if (enemyShips.all { isShipSunk(it, nextFog) }) {
                battleStatus = "VICTORY"
                val finalScore = max(200, (1200 - shotsFired * 12) + stage * 25)
                ArcadeProgressStore.recordWin(ctx, "battleship", stage, finalScore)
                highestUnlocked = ArcadeProgressStore.getStage(ctx, "battleship")
                ArcadeSfx.playVictoryChord()
            }
        } else {
            hitStreak = 0
            ArcadeSfx.playWaterSplash()
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            bannerMsg = if (isEn) "Splash! Enemy returning fire..." else "החטאה במים! האויב משיב אש..."
            playerTurn = false
            runEnemyCounterStrike()
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF03141E), Color(0xFF020912), Color(0xFF031018))))
                .statusBarsPadding()
                .navigationBarsPadding()
                .graphicsLayer { translationX = shakeX.value }
        ) {
            // Top Bar
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))
                ) { Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(19.dp)) }

                StageSelectorStrip(
                    stage = stage,
                    highestUnlocked = highestUnlocked,
                    accent = Color(0xFF2EE6A6),
                    isEn = isEn,
                    onSelectStage = { initCampaign(it) }
                )

                IconButton(
                    onClick = { sfxOn = !sfxOn; ArcadeSfx.enabled = sfxOn },
                    modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))
                ) { Icon(if (sfxOn) Icons.Rounded.VolumeUp else Icons.Rounded.DoNotDisturbOn, null, tint = if (sfxOn) Color(0xFF2EE6A6) else SpotifySubtle, modifier = Modifier.size(18.dp)) }
            }

            // Enemy vs My Fleet Tab Switcher + Live Ship Counter
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val enemyAlive = enemyShips.count { !isShipSunk(it, enemyFog) }
                val playerAlive = playerShips.count { !isShipSunk(it, playerHits) }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (!showPlayerBoard) Color(0xFF2EE6A6) else Color.White.copy(alpha = 0.08f))
                        .clickable { showPlayerBoard = false }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isEn) "ENEMY RADAR ($enemyAlive left)" else "רדאר אויב ($enemyAlive נותרו)",
                        color = if (!showPlayerBoard) Color(0xFF041016) else Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (showPlayerBoard) Color(0xFF38C6FF) else Color.White.copy(alpha = 0.08f))
                        .clickable { showPlayerBoard = true }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isEn) "MY FLEET ($playerAlive intact)" else "הצי שלי ($playerAlive שלמות)",
                        color = if (showPlayerBoard) Color(0xFF041016) else Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp
                    )
                }
            }

            Text(
                text = bannerMsg,
                color = Color(0xFF9BF6FF),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            )

            // Deep Ocean Sonar Grid Canvas
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { boardW = it.width.toFloat().coerceAtLeast(1f); boardH = it.height.toFloat().coerceAtLeast(1f) }
                            .pointerInput(gridSize, showPlayerBoard, sonarArmed, salvoArmed, playerTurn, battleStatus) {
                                detectTapGestures { offset ->
                                    if (showPlayerBoard) return@detectTapGestures
                                    val cell = min(boardW, boardH) / gridSize.toFloat()
                                    val ox = (boardW - cell * gridSize) * 0.5f
                                    val oy = (boardH - cell * gridSize) * 0.5f
                                    val c = ((offset.x - ox) / cell).toInt()
                                    val r = ((offset.y - oy) / cell).toInt()
                                    fireAtEnemy(c, r)
                                }
                            }
                    ) {
                        @Suppress("UNUSED_VARIABLE")
                        val tick = frameTick
                        val n = gridSize
                        val boardSide = min(size.width, size.height)
                        val cell = boardSide / n.toFloat()
                        val ox = (size.width - boardSide) * 0.5f
                        val oy = (size.height - boardSide) * 0.5f
                        val center = Offset(ox + boardSide * 0.5f, oy + boardSide * 0.5f)
                        val radarCol = if (showPlayerBoard) Color(0xFF38C6FF) else Color(0xFF2EE6A6)

                        // Deep ocean sonar backdrop
                        drawRoundRect(
                            brush = Brush.radialGradient(listOf(Color(0xFF072536), Color(0xFF03101A)), center, boardSide * 0.72f),
                            topLeft = Offset(ox, oy),
                            size = Size(boardSide, boardSide),
                            cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx())
                        )

                        // Live sweeping sonar radar cone!
                        val sweepAngle = (radarTimeSec * 68f) % 360f
                        drawArc(
                            brush = Brush.sweepGradient(
                                0f to Color.Transparent,
                                0.80f to Color.Transparent,
                                1f to radarCol.copy(alpha = 0.22f),
                                center = center
                            ),
                            startAngle = sweepAngle - 55f,
                            sweepAngle = 55f,
                            useCenter = true,
                            topLeft = Offset(ox, oy),
                            size = Size(boardSide, boardSide)
                        )
                        drawCircle(radarCol.copy(alpha = 0.14f), boardSide * 0.22f, center, style = Stroke(1.dp.toPx()))
                        drawCircle(radarCol.copy(alpha = 0.14f), boardSide * 0.42f, center, style = Stroke(1.dp.toPx()))

                        // Grid lines
                        for (i in 0..n) {
                            val pos = i * cell
                            drawLine(radarCol.copy(alpha = 0.20f), Offset(ox + pos, oy), Offset(ox + pos, oy + boardSide), 1.dp.toPx())
                            drawLine(radarCol.copy(alpha = 0.20f), Offset(ox, oy + pos), Offset(ox + boardSide, oy + pos), 1.dp.toPx())
                        }

                        // Draw visible metallic warships (Player's ships on My Fleet tab, OR Sunk enemy ships on Radar tab!)
                        val shipsToDraw = if (showPlayerBoard) playerShips else enemyShips.filter { isShipSunk(it, enemyFog) || battleStatus != "PLAYING" }
                        for (ship in shipsToDraw) {
                            val minC = ship.cells.minOf { it.first }
                            val minR = ship.cells.minOf { it.second }
                            val sx = ox + minC * cell + cell * 0.14f
                            val sy = oy + minR * cell + cell * 0.14f
                            val sw = (if (ship.horizontal) ship.length * cell else cell) - cell * 0.28f
                            val sh = (if (ship.horizontal) cell else ship.length * cell) - cell * 0.28f
                            val sunk = isShipSunk(ship, if (showPlayerBoard) playerHits else enemyFog)
                            drawRoundRect(
                                brush = Brush.linearGradient(
                                    if (sunk) listOf(Color(0xFF7A1C24), Color(0xFF3A0C12))
                                    else listOf(Color(0xFF546E7A), Color(0xFF263238))
                                ),
                                topLeft = Offset(sx, sy),
                                size = Size(sw, sh),
                                cornerRadius = CornerRadius(cell * 0.36f, cell * 0.36f)
                            )
                            drawRoundRect(
                                color = if (sunk) Color(0xFFFF5252) else Color(0xFF90CAF9).copy(alpha = 0.80f),
                                topLeft = Offset(sx, sy),
                                size = Size(sw, sh),
                                cornerRadius = CornerRadius(cell * 0.36f, cell * 0.36f),
                                style = Stroke(1.6.dp.toPx())
                            )
                            // Draw metallic turrets along hull
                            for ((sc, sr) in ship.cells) {
                                drawCircle(Color.White.copy(alpha = 0.25f), cell * 0.12f, Offset(ox + (sc + 0.5f) * cell, oy + (sr + 0.5f) * cell))
                            }
                        }

                        // Draw cell states (Water Splash, Flaming Hit, Sonar Blip)
                        val activeGrid = if (showPlayerBoard) playerHits else enemyFog
                        for (r in 0 until n) {
                            for (c in 0 until n) {
                                val st = activeGrid[r][c]
                                if (st == 0) continue
                                val cx = ox + (c + 0.5f) * cell
                                val cy = oy + (r + 0.5f) * cell
                                when (st) {
                                    1 -> { // Water miss ripple
                                        drawCircle(Color(0xFF80D8FF).copy(alpha = 0.38f), cell * 0.24f, Offset(cx, cy), style = Stroke(1.6.dp.toPx()))
                                        drawCircle(Color(0xFF80D8FF).copy(alpha = 0.65f), cell * 0.08f, Offset(cx, cy))
                                    }
                                    2 -> { // Animated fiery explosion marker!
                                        val fl = 0.85f + 0.20f * sin(radarTimeSec * 12f + c + r)
                                        drawCircle(
                                            brush = Brush.radialGradient(listOf(Color(0xFFFFEA00), Color(0xFFFF5722), Color(0xAAFF1744), Color.Transparent), Offset(cx, cy), cell * 0.44f * fl),
                                            radius = cell * 0.44f * fl,
                                            center = Offset(cx, cy)
                                        )
                                        drawLine(Color.White, Offset(cx - cell * 0.18f, cy - cell * 0.18f), Offset(cx + cell * 0.18f, cy + cell * 0.18f), 2.2.dp.toPx(), StrokeCap.Round)
                                        drawLine(Color.White, Offset(cx + cell * 0.18f, cy - cell * 0.18f), Offset(cx - cell * 0.18f, cy + cell * 0.18f), 2.2.dp.toPx(), StrokeCap.Round)
                                    }
                                    3 -> { // Sonar Ping heat blip!
                                        val bp = 0.65f + 0.35f * sin(radarTimeSec * 8f)
                                        drawCircle(Color(0xFFFFD54F).copy(alpha = 0.34f * bp), cell * 0.38f, Offset(cx, cy))
                                        drawCircle(Color(0xFFFFD54F), cell * 0.16f, Offset(cx, cy))
                                    }
                                }
                            }
                        }

                        // Border frame
                        drawRoundRect(
                            color = radarCol.copy(alpha = 0.72f),
                            topLeft = Offset(ox, oy),
                            size = Size(boardSide, boardSide),
                            cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
                            style = Stroke(2.dp.toPx())
                        )

                        // Explosions & ripples
                        for (rp in ripples) {
                            val p = rp.progress.coerceIn(0f, 1f)
                            drawCircle(rp.color.copy(alpha = (1f - p) * 0.82f), rp.maxRadius * p, Offset(rp.x, rp.y), style = Stroke(2.5.dp.toPx() * (1f - p)))
                        }
                        for (sp in sparks) {
                            drawCircle(sp.color.copy(alpha = sp.life.coerceIn(0f, 1f)), sp.radius * sp.life.coerceIn(0.2f, 1f), Offset(sp.x, sp.y))
                        }
                    }
                }

                // Victory / Defeat Card
                if (battleStatus != "PLAYING") {
                    Card(
                        modifier = Modifier.fillMaxWidth(0.84f).border(1.5.dp, Color(0xFF2EE6A6), RoundedCornerShape(24.dp)),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xEE071724))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                if (battleStatus == "VICTORY") Icons.Rounded.EmojiEvents else Icons.Rounded.WarningAmber,
                                null,
                                tint = if (battleStatus == "VICTORY") Color(0xFFFFD54F) else Color(0xFFFF5252),
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = if (battleStatus == "VICTORY") (if (isEn) "FLEET DESTROYED!" else "ניצחון ימי מוחץ!")
                                else (if (isEn) "FLEET LOST!" else "הצי שלך טובע!"),
                                color = Color.White,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text(
                                text = if (isEn) "Campaign #$stage • $shotsFired torpedoes" else "קרב #$stage • $shotsFired שיגורים",
                                color = Color(0xFF2EE6A6),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Button(
                                onClick = {
                                    if (battleStatus == "VICTORY") initCampaign((stage + 1).coerceAtMost(ARCADE_MAX_STAGES))
                                    else initCampaign(stage, fleetSeedOffset = System.nanoTime())
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2EE6A6), contentColor = Color(0xFF041016)),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                Text(
                                    text = if (battleStatus == "VICTORY") (if (isEn) "Next Campaign (${stage + 1})" else "לקרב הבא (${stage + 1})")
                                    else (if (isEn) "Retry Battle" else "נסה שוב"),
                                    fontWeight = FontWeight.Black
                                )
                            }
                        }
                    }
                }
            }

            // Tactical Bottom Action Bar (Sonar 3x3, Salvo Strike, Shuffle Fleet)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        if (sonarCharges > 0) {
                            sonarArmed = !sonarArmed
                            salvoArmed = false
                            showPlayerBoard = false
                        }
                    },
                    enabled = sonarCharges > 0 && battleStatus == "PLAYING",
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (sonarArmed) Color(0xFFFFD54F) else Color(0xFF0F2D3A),
                        contentColor = if (sonarArmed) Color(0xFF041016) else Color(0xFF2EE6A6)
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.Rounded.MyLocation, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (isEn) "Sonar ($sonarCharges)" else "סונאר ($sonarCharges)", fontSize = 12.sp, fontWeight = FontWeight.Black, maxLines = 1)
                }

                Button(
                    onClick = {
                        if (salvoCharges > 0) {
                            salvoArmed = !salvoArmed
                            sonarArmed = false
                            showPlayerBoard = false
                        }
                    },
                    enabled = salvoCharges > 0 && battleStatus == "PLAYING",
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (salvoArmed) Color(0xFFFF5252) else Color(0xFF2A1424),
                        contentColor = if (salvoArmed) Color.White else Color(0xFFFF80AB)
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.Rounded.Bolt, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isEn) "Salvo ($salvoCharges)" else "מטח ($salvoCharges)", fontSize = 12.sp, fontWeight = FontWeight.Black, maxLines = 1)
                }

                if (shotsFired == 0) {
                    OutlinedButton(
                        onClick = { initCampaign(stage, fleetSeedOffset = System.nanoTime()) },
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color(0xFF38C6FF).copy(alpha = 0.55f)),
                        modifier = Modifier.height(46.dp)
                    ) {
                        Icon(Icons.Rounded.Shuffle, null, tint = Color(0xFF38C6FF), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

// =====================================================================
// GAME 3: QUANTUM MINESWEEPER — 5,000 CRYSTAL OBSIDIAN GRIDS!
// =====================================================================

private data class MineStageSpec(val cols: Int, val rows: Int, val mines: Int)

private object QuantumMinesSpec {
    fun forStage(stage: Int): MineStageSpec = when {
        stage <= 4 -> MineStageSpec(7, 9, 8 + stage)
        stage <= 15 -> MineStageSpec(8, 10, 12 + (stage % 6))
        stage <= 60 -> MineStageSpec(9, 12, 16 + (stage % 8))
        else -> MineStageSpec(10, 13, 21 + (stage % 10))
    }
}

@Composable
fun QuantumMinesweeperGameDialog(
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var stage by remember { mutableIntStateOf(ArcadeProgressStore.getStage(ctx, "minesweeper")) }
    var highestUnlocked by remember { mutableIntStateOf(ArcadeProgressStore.getStage(ctx, "minesweeper")) }
    var sfxOn by remember { mutableStateOf(ArcadeSfx.enabled) }

    var spec by remember { mutableStateOf(QuantumMinesSpec.forStage(stage)) }
    var mines by remember { mutableStateOf(Array(13) { BooleanArray(10) }) }
    var adjCounts by remember { mutableStateOf(Array(13) { IntArray(10) }) }
    var revealed by remember { mutableStateOf(Array(13) { BooleanArray(10) }) }
    var flagged by remember { mutableStateOf(Array(13) { BooleanArray(10) }) }
    var minesGenerated by remember { mutableStateOf(false) }

    var flagMode by remember { mutableStateOf(false) }
    var hintsLeft by remember { mutableIntStateOf(1) }
    var hintCell by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var gameStatus by remember { mutableStateOf("PLAYING") } // PLAYING, WON, LOST
    var boardVersion by remember { mutableIntStateOf(0) }

    val sparks = remember { mutableListOf<ArcadeSpark>() }
    val ripples = remember { mutableListOf<ArcadeRipple>() }
    val shakeX = remember { Animatable(0f) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var boardW by remember { mutableFloatStateOf(1f) }
    var boardH by remember { mutableFloatStateOf(1f) }

    val biome = remember(stage) { biomeForStage(stage + 4) }

    fun spawnMineSparks(c: Int, r: Int, color: Color, count: Int) {
        val cell = min(boardW / spec.cols, boardH / spec.rows)
        val ox = (boardW - cell * spec.cols) * 0.5f
        val oy = (boardH - cell * spec.rows) * 0.5f
        val px = ox + (c + 0.5f) * cell
        val py = oy + (r + 0.5f) * cell
        for (i in 0 until count) {
            val a = Random.nextDouble(0.0, 2.0 * PI)
            val sp = Random.nextFloat() * 280f + 70f
            sparks.add(ArcadeSpark(px, py, (cos(a) * sp).toFloat(), (sin(a) * sp).toFloat(), 1f, Random.nextFloat() * 4f + 1.8f, if (i % 3 == 0) Color.White else color))
        }
        ripples.add(ArcadeRipple(px, py, 0f, cell * 2.4f, color))
        if (sparks.size > 160) sparks.subList(0, sparks.size - 160).clear()
    }

    fun startStage(newStage: Int) {
        stage = newStage.coerceIn(1, ARCADE_MAX_STAGES)
        val sp = QuantumMinesSpec.forStage(stage)
        spec = sp
        mines = Array(sp.rows) { BooleanArray(sp.cols) }
        adjCounts = Array(sp.rows) { IntArray(sp.cols) }
        revealed = Array(sp.rows) { BooleanArray(sp.cols) }
        flagged = Array(sp.rows) { BooleanArray(sp.cols) }
        minesGenerated = false
        flagMode = false
        hintsLeft = 1
        hintCell = null
        elapsedSec = 0f
        gameStatus = "PLAYING"
        sparks.clear()
        ripples.clear()
        boardVersion++
    }

    LaunchedEffect(Unit) { startStage(stage) }

    LaunchedEffect(gameStatus, minesGenerated) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = nowNs
                if (gameStatus == "PLAYING" && minesGenerated) elapsedSec += dt
                val sIt = sparks.iterator()
                while (sIt.hasNext()) {
                    val p = sIt.next()
                    p.x += p.vx * dt; p.y += p.vy * dt; p.life -= dt * 2.3f
                    if (p.life <= 0f) sIt.remove()
                }
                val rIt = ripples.iterator()
                while (rIt.hasNext()) {
                    val r = rIt.next()
                    r.progress += dt * 2.8f
                    if (r.progress >= 1f) rIt.remove()
                }
                frameTick = nowNs
            }
        }
    }

    fun placeMinesSafely(safeC: Int, safeR: Int) {
        val rng = Random(stage.toLong() * 54121L + safeR * 97L + safeC * 31L)
        val mGrid = Array(spec.rows) { BooleanArray(spec.cols) }
        val candidates = mutableListOf<Pair<Int, Int>>()
        for (r in 0 until spec.rows) {
            for (c in 0 until spec.cols) {
                if (abs(c - safeC) > 1 || abs(r - safeR) > 1) candidates.add(c to r)
            }
        }
        candidates.shuffle(rng)
        val count = min(spec.mines, candidates.size)
        for (i in 0 until count) {
            val (mc, mr) = candidates[i]
            mGrid[mr][mc] = true
        }
        val adj = Array(spec.rows) { IntArray(spec.cols) }
        for (r in 0 until spec.rows) {
            for (c in 0 until spec.cols) {
                var sum = 0
                for (dr in -1..1) for (dc in -1..1) {
                    val nr = r + dr; val nc = c + dc
                    if (nr in 0 until spec.rows && nc in 0 until spec.cols && mGrid[nr][nc]) sum++
                }
                adj[r][c] = sum
            }
        }
        mines = mGrid
        adjCounts = adj
        minesGenerated = true
    }

    fun checkVictory() {
        var safeUnrevealed = 0
        for (r in 0 until spec.rows) for (c in 0 until spec.cols) {
            if (!mines[r][c] && !revealed[r][c]) safeUnrevealed++
        }
        if (safeUnrevealed == 0) {
            gameStatus = "WON"
            val score = max(300, 1500 - elapsedSec.roundToInt() * 6 + stage * 20)
            ArcadeProgressStore.recordWin(ctx, "minesweeper", stage, score)
            highestUnlocked = ArcadeProgressStore.getStage(ctx, "minesweeper")
            ArcadeSfx.playVictoryChord()
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            spawnMineSparks(spec.cols / 2, spec.rows / 2, Color(0xFF2EE6A6), 36)
        }
    }

    fun revealCell(startC: Int, startR: Int) {
        if (gameStatus != "PLAYING") return
        if (startC !in 0 until spec.cols || startR !in 0 until spec.rows) return
        if (flagged[startR][startC]) return

        if (!minesGenerated) {
            placeMinesSafely(startC, startR)
        }

        // Smart Chord Reveal when tapping an already revealed number whose adjacent flags match!
        if (revealed[startR][startC]) {
            val needed = adjCounts[startR][startC]
            if (needed > 0) {
                var adjFlagged = 0
                for (dr in -1..1) for (dc in -1..1) {
                    val nr = startR + dr; val nc = startC + dc
                    if (nr in 0 until spec.rows && nc in 0 until spec.cols && flagged[nr][nc]) adjFlagged++
                }
                if (adjFlagged == needed) {
                    for (dr in -1..1) for (dc in -1..1) {
                        val nr = startR + dr; val nc = startC + dc
                        if (nr in 0 until spec.rows && nc in 0 until spec.cols && !revealed[nr][nc] && !flagged[nr][nc]) {
                            revealCell(nc, nr)
                        }
                    }
                }
            }
            return
        }

        if (mines[startR][startC]) {
            revealed[startR][startC] = true
            gameStatus = "LOST"
            boardVersion++
            ArcadeSfx.playExplosion(heavy = true)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            spawnMineSparks(startC, startR, Color(0xFFFF1744), 38)
            scope.launch { shakeX.snapTo(-16f); shakeX.animateTo(16f, tween(45)); shakeX.animateTo(0f, spring(0.45f, 440f)) }
            return
        }

        // BFS flood-fill zero clearing!
        val q = ArrayDeque<Pair<Int, Int>>()
        q.add(startC to startR)
        revealed[startR][startC] = true
        var opened = 0
        while (q.isNotEmpty()) {
            val (cx, cy) = q.removeFirst()
            opened++
            if (adjCounts[cy][cx] == 0) {
                for (dr in -1..1) for (dc in -1..1) {
                    val nx = cx + dc; val ny = cy + dr
                    if (nx in 0 until spec.cols && ny in 0 until spec.rows && !revealed[ny][nx] && !flagged[ny][nx] && !mines[ny][nx]) {
                        revealed[ny][nx] = true
                        q.add(nx to ny)
                    }
                }
            }
        }
        hintCell = null
        boardVersion++
        ArcadeSfx.playTone(520.0 + min(opened, 12) * 35.0, 880.0 + min(opened, 12) * 40.0, 65, gain = 0.14)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        spawnMineSparks(startC, startR, biome.wallGlow, min(20, 6 + opened))
        checkVictory()
    }

    fun toggleFlag(c: Int, r: Int) {
        if (gameStatus != "PLAYING") return
        if (c !in 0 until spec.cols || r !in 0 until spec.rows) return
        if (revealed[r][c]) return
        flagged[r][c] = !flagged[r][c]
        boardVersion++
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        ArcadeSfx.playTone(if (flagged[r][c]) 680.0 else 440.0, if (flagged[r][c]) 920.0 else 320.0, 55, gain = 0.14)
    }

    val flagsPlaced = remember(boardVersion) {
        var cnt = 0
        for (r in 0 until spec.rows) for (c in 0 until spec.cols) if (flagged[r][c]) cnt++
        cnt
    }

    val numPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(biome.bgTop, Color(0xFF040611))))
                .statusBarsPadding()
                .navigationBarsPadding()
                .graphicsLayer { translationX = shakeX.value }
        ) {
            // Top Bar
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))
                ) { Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(19.dp)) }

                StageSelectorStrip(
                    stage = stage,
                    highestUnlocked = highestUnlocked,
                    accent = Color(0xFFFF5286),
                    isEn = isEn,
                    onSelectStage = { startStage(it) }
                )

                IconButton(
                    onClick = { sfxOn = !sfxOn; ArcadeSfx.enabled = sfxOn },
                    modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))
                ) { Icon(if (sfxOn) Icons.Rounded.VolumeUp else Icons.Rounded.DoNotDisturbOn, null, tint = if (sfxOn) Color(0xFFFF5286) else SpotifySubtle, modifier = Modifier.size(18.dp)) }
            }

            // Mine Counter, Timer & Mode Controls
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Rounded.WarningAmber, null, tint = Color(0xFFFF5286), modifier = Modifier.size(16.dp))
                    Text("${(spec.mines - flagsPlaced).coerceAtLeast(0)}", color = Color.White, fontWeight = FontWeight.Black, fontSize = 15.sp)
                }

                Text(
                    text = "${elapsedSec.roundToInt()}s • ${spec.cols}×${spec.rows}",
                    color = Color(0xFFBBD6FA),
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (hintsLeft > 0) Color(0xFF2EE6A6).copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                            .border(1.dp, if (hintsLeft > 0) Color(0xFF2EE6A6) else Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                            .clickable(enabled = hintsLeft > 0 && gameStatus == "PLAYING") {
                                if (!minesGenerated) {
                                    revealCell(spec.cols / 2, spec.rows / 2)
                                } else {
                                    // Find a guaranteed unrevealed safe cell adjacent to a revealed tile
                                    var found: Pair<Int, Int>? = null
                                    for (r in 0 until spec.rows) for (c in 0 until spec.cols) {
                                        if (!mines[r][c] && !revealed[r][c]) {
                                            found = c to r
                                            break
                                        }
                                    }
                                    if (found != null) {
                                        hintsLeft--
                                        hintCell = found
                                        revealCell(found.first, found.second)
                                    }
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(if (isEn) "Scan ($hintsLeft)" else "סורק ($hintsLeft)", color = if (hintsLeft > 0) Color(0xFF2EE6A6) else SpotifySubtle, fontSize = 11.sp, fontWeight = FontWeight.Black)
                    }
                }
            }

            // 3D Crystal Obsidian Minesweeper Grid
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { boardW = it.width.toFloat().coerceAtLeast(1f); boardH = it.height.toFloat().coerceAtLeast(1f) }
                            .pointerInput(spec, flagMode, gameStatus) {
                                detectTapGestures(
                                    onTap = { off ->
                                        val cell = min(boardW / spec.cols, boardH / spec.rows)
                                        val ox = (boardW - cell * spec.cols) * 0.5f
                                        val oy = (boardH - cell * spec.rows) * 0.5f
                                        val c = ((off.x - ox) / cell).toInt()
                                        val r = ((off.y - oy) / cell).toInt()
                                        if (flagMode) toggleFlag(c, r) else revealCell(c, r)
                                    },
                                    onLongPress = { off ->
                                        val cell = min(boardW / spec.cols, boardH / spec.rows)
                                        val ox = (boardW - cell * spec.cols) * 0.5f
                                        val oy = (boardH - cell * spec.rows) * 0.5f
                                        val c = ((off.x - ox) / cell).toInt()
                                        val r = ((off.y - oy) / cell).toInt()
                                        toggleFlag(c, r)
                                    }
                                )
                            }
                    ) {
                        @Suppress("UNUSED_VARIABLE")
                        val tick = frameTick
                        @Suppress("UNUSED_VARIABLE")
                        val ver = boardVersion
                        val cell = min(size.width / spec.cols, size.height / spec.rows)
                        val ox = (size.width - cell * spec.cols) * 0.5f
                        val oy = (size.height - cell * spec.rows) * 0.5f
                        val pad = (cell * 0.06f).coerceAtLeast(1.5f)
                        val rad = CornerRadius(cell * 0.18f, cell * 0.18f)

                        numPaint.textSize = cell * 0.54f
                        val numColors = intArrayOf(
                            Color.Transparent.toArgb(),
                            Color(0xFF38E8FF).toArgb(),
                            Color(0xFF2EE6A6).toArgb(),
                            Color(0xFFFF5286).toArgb(),
                            Color(0xFFC084FC).toArgb(),
                            Color(0xFFFFD54F).toArgb(),
                            Color(0xFF00E5FF).toArgb(),
                            Color(0xFFFF80AB).toArgb(),
                            Color.White.toArgb()
                        )

                        for (r in 0 until spec.rows) {
                            for (c in 0 until spec.cols) {
                                val x = ox + c * cell + pad
                                val y = oy + r * cell + pad
                                val s = (cell - pad * 2f).coerceAtLeast(4f)
                                val isRev = revealed[r][c]
                                val isFlag = flagged[r][c]
                                val isMine = mines[r][c]

                                if (isRev || (gameStatus == "LOST" && isMine)) {
                                    drawRoundRect(
                                        color = if (isMine) Color(0xFF3D0C18) else Color(0xFF0B1124),
                                        topLeft = Offset(x, y),
                                        size = Size(s, s),
                                        cornerRadius = rad
                                    )
                                    drawRoundRect(
                                        color = if (isMine) Color(0xFFFF5286).copy(alpha = 0.7f) else Color.White.copy(alpha = 0.08f),
                                        topLeft = Offset(x, y),
                                        size = Size(s, s),
                                        cornerRadius = rad,
                                        style = Stroke(1.dp.toPx())
                                    )
                                    if (isMine) {
                                        val cx = x + s * 0.5f; val cy = y + s * 0.5f
                                        for (k in 0 until 8) {
                                            val a = (k * PI / 4.0).toFloat()
                                            drawLine(
                                                Color(0xFFFF5286),
                                                Offset(cx + cos(a) * s * 0.14f, cy + sin(a) * s * 0.14f),
                                                Offset(cx + cos(a) * s * 0.36f, cy + sin(a) * s * 0.36f),
                                                2.dp.toPx(),
                                                StrokeCap.Round
                                            )
                                        }
                                        drawCircle(Color(0xFFFF1744), s * 0.22f, Offset(cx, cy))
                                        drawCircle(Color.White, s * 0.07f, Offset(cx - s * 0.06f, cy - s * 0.06f))
                                    } else {
                                        val cnt = adjCounts[r][c]
                                        if (cnt > 0) {
                                            numPaint.color = numColors[cnt.coerceIn(1, 8)]
                                            drawContext.canvas.nativeCanvas.drawText(
                                                cnt.toString(),
                                                x + s * 0.5f,
                                                y + s * 0.69f,
                                                numPaint
                                            )
                                        }
                                    }
                                } else {
                                    // Unrevealed 3D Frosted Obsidian Crystal Tile
                                    drawRoundRect(
                                        brush = Brush.verticalGradient(
                                            listOf(
                                                lerp(Color(0xFF1D2948), biome.wallPrimary, 0.28f),
                                                Color(0xFF0E162B)
                                            ),
                                            startY = y,
                                            endY = y + s
                                        ),
                                        topLeft = Offset(x, y),
                                        size = Size(s, s),
                                        cornerRadius = rad
                                    )
                                    // Top glass specular glint
                                    drawRoundRect(
                                        color = Color.White.copy(alpha = 0.22f),
                                        topLeft = Offset(x + 1.5f, y + 1.5f),
                                        size = Size((s - 3f).coerceAtLeast(2f), s * 0.30f),
                                        cornerRadius = CornerRadius(cell * 0.14f, cell * 0.14f)
                                    )
                                    drawRoundRect(
                                        color = if (isFlag) Color(0xFFFFD54F) else biome.wallGlow.copy(alpha = 0.35f),
                                        topLeft = Offset(x, y),
                                        size = Size(s, s),
                                        cornerRadius = rad,
                                        style = Stroke(1.2.dp.toPx())
                                    )
                                    if (isFlag) {
                                        val cx = x + s * 0.5f; val cy = y + s * 0.5f
                                        drawLine(Color.White, Offset(cx - s * 0.12f, cy + s * 0.24f), Offset(cx - s * 0.12f, cy - s * 0.24f), 2.dp.toPx(), StrokeCap.Round)
                                        val flagP = Path().apply {
                                            moveTo(cx - s * 0.10f, cy - s * 0.24f)
                                            lineTo(cx + s * 0.24f, cy - s * 0.10f)
                                            lineTo(cx - s * 0.10f, cy + s * 0.04f)
                                            close()
                                        }
                                        drawPath(flagP, Color(0xFFFFD54F))
                                    }
                                }
                            }
                        }

                        for (rp in ripples) {
                            val p = rp.progress.coerceIn(0f, 1f)
                            drawCircle(rp.color.copy(alpha = (1f - p) * 0.78f), rp.maxRadius * p, Offset(rp.x, rp.y), style = Stroke(2.4.dp.toPx() * (1f - p)))
                        }
                        for (sp in sparks) {
                            drawCircle(sp.color.copy(alpha = sp.life.coerceIn(0f, 1f)), sp.radius * sp.life.coerceIn(0.2f, 1f), Offset(sp.x, sp.y))
                        }
                    }
                }

                if (gameStatus != "PLAYING") {
                    Card(
                        modifier = Modifier.fillMaxWidth(0.84f).border(1.5.dp, if (gameStatus == "WON") Color(0xFF2EE6A6) else Color(0xFFFF5286), RoundedCornerShape(24.dp)),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xEE0B1024))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                if (gameStatus == "WON") Icons.Rounded.EmojiEvents else Icons.Rounded.WarningAmber,
                                null,
                                tint = if (gameStatus == "WON") Color(0xFFFFD54F) else Color(0xFFFF5286),
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = if (gameStatus == "WON") (if (isEn) "GRID #$stage CLEARED!" else "לוח #$stage פוצח בהצלחה!")
                                else (if (isEn) "PLASMA MINE DETONATED!" else "מוקש פלזמה התפוצץ!"),
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Black,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = {
                                    if (gameStatus == "WON") startStage((stage + 1).coerceAtMost(ARCADE_MAX_STAGES))
                                    else startStage(stage)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = if (gameStatus == "WON") Color(0xFF2EE6A6) else Color(0xFFFF5286), contentColor = Color(0xFF050812)),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                Text(
                                    text = if (gameStatus == "WON") (if (isEn) "Next Grid (${stage + 1})" else "לשלב הבא (${stage + 1})")
                                    else (if (isEn) "Try Again" else "נסה שוב"),
                                    fontWeight = FontWeight.Black
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Dig vs Flag Mode Toggle
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { flagMode = false },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (!flagMode) Color(0xFF38C6FF) else Color.White.copy(alpha = 0.08f),
                        contentColor = if (!flagMode) Color(0xFF050812) else Color.White
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.Rounded.GridView, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isEn) "Reveal" else "חשוף משבצת", fontWeight = FontWeight.Black)
                }
                Button(
                    onClick = { flagMode = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (flagMode) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.08f),
                        contentColor = if (flagMode) Color(0xFF050812) else Color.White
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.Rounded.PushPin, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isEn) "Place Flag" else "סמן דגל", fontWeight = FontWeight.Black)
                }
            }
        }
    }
}

// =====================================================================
// GAME 4: NEON BRICK BREAKER — 5,000 PROCEDURAL GEOMETRIC CONSTELLATIONS!
// =====================================================================

private class NeonBrick(
    val col: Int,
    val row: Int,
    var hp: Int,
    val maxHp: Int,
    val color: Color,
    val isExplosive: Boolean = false
)

private class NeonBall(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var fireballSec: Float = 0f
)

private class PowerCapsule(
    var x: Float,
    var y: Float,
    val kind: Int // 0=Multi-Ball, 1=Wide Paddle, 2=Fireball
)

@Composable
fun NeonBrickBreakerGameDialog(
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var stage by remember { mutableIntStateOf(ArcadeProgressStore.getStage(ctx, "brick")) }
    var highestUnlocked by remember { mutableIntStateOf(ArcadeProgressStore.getStage(ctx, "brick")) }
    var bestScore by remember { mutableIntStateOf(ArcadeProgressStore.getBestScore(ctx, "brick")) }
    var sfxOn by remember { mutableStateOf(ArcadeSfx.enabled) }

    var score by remember { mutableIntStateOf(0) }
    var lives by remember { mutableIntStateOf(3) }
    var status by remember { mutableStateOf("PLAYING") } // PLAYING, CLEAR, OVER
    var paddleXNorm by remember { mutableFloatStateOf(0.5f) }
    var paddleWidthNorm by remember { mutableFloatStateOf(0.24f) }
    var wideTimerSec by remember { mutableFloatStateOf(0f) }

    val bricks = remember { mutableListOf<NeonBrick>() }
    val balls = remember { mutableListOf<NeonBall>() }
    val capsules = remember { mutableListOf<PowerCapsule>() }
    val sparks = remember { mutableListOf<ArcadeSpark>() }
    val ripples = remember { mutableListOf<ArcadeRipple>() }
    val shakeX = remember { Animatable(0f) }

    var frameTick by remember { mutableLongStateOf(0L) }
    var boardW by remember { mutableFloatStateOf(1f) }
    var boardH by remember { mutableFloatStateOf(1f) }

    val biome = remember(stage) { biomeForStage(stage + 2) }
    val brickCols = 8
    val brickRows = 8

    fun generateConstellation(lvl: Int) {
        bricks.clear()
        capsules.clear()
        val rng = Random(lvl.toLong() * 4421L + 909L)
        val pattern = lvl % 6
        val rowColors = listOf(Color(0xFFFF5286), Color(0xFFFF9E44), Color(0xFFFFD54F), Color(0xFF2EE6A6), Color(0xFF38C6FF), Color(0xFFC084FC), Color(0xFFFF52B5), Color(0xFF00E5FF))

        for (r in 0 until brickRows) {
            for (c in 0 until brickCols) {
                val dc = abs(c - 3.5f)
                val dr = abs(r - 3.5f)
                val include = when (pattern) {
                    0 -> (dc + dr) <= 4.6f // Diamond Constellation
                    1 -> r <= (7 - dc * 1.4f).toInt() // Neon Pyramid
                    2 -> (c + r) % 2 == 0 || r < 2 // Cyber Checkerboard
                    3 -> dc >= 1.2f || r in 2..5 // Twin Fortress
                    4 -> abs(dc * dc + dr * dr - 9f) <= 5.5f // Orbital Ring
                    else -> rng.nextFloat() < 0.72f
                }
                if (include) {
                    val armored = (lvl >= 3 && r < 2 && rng.nextFloat() < 0.35f)
                    val hp = if (armored) (if (lvl >= 15) 3 else 2) else 1
                    val explosive = (rng.nextFloat() < 0.08f)
                    bricks.add(NeonBrick(c, r, hp, hp, if (explosive) Color(0xFFFFEA00) else rowColors[(r + lvl) % rowColors.size], explosive))
                }
            }
        }
        if (bricks.isEmpty()) {
            for (c in 0 until brickCols) bricks.add(NeonBrick(c, 2, 1, 1, Color(0xFF38C6FF)))
        }
    }

    fun launchFreshBall() {
        balls.clear()
        val speed = 0.72f + min(0.35f, (stage - 1) * 0.01f)
        balls.add(NeonBall(x = paddleXNorm, y = 0.80f, vx = speed * 0.55f, vy = -speed))
    }

    fun loadStage(newStage: Int, resetAll: Boolean) {
        stage = newStage.coerceIn(1, ARCADE_MAX_STAGES)
        if (resetAll) { score = 0; lives = 3 }
        paddleXNorm = 0.5f
        paddleWidthNorm = 0.24f
        wideTimerSec = 0f
        sparks.clear()
        ripples.clear()
        generateConstellation(stage)
        launchFreshBall()
        status = "PLAYING"
    }

    LaunchedEffect(Unit) { loadStage(stage, resetAll = true) }

    LaunchedEffect(status, stage) {
        if (status != "PLAYING") return@LaunchedEffect
        var lastNs = 0L
        while (status == "PLAYING") {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.035f)
                lastNs = nowNs

                if (wideTimerSec > 0f) {
                    wideTimerSec = (wideTimerSec - dt).coerceAtLeast(0f)
                    paddleWidthNorm = if (wideTimerSec > 0f) 0.36f else 0.24f
                }

                val topMargin = 0.08f
                val brickZoneH = 0.38f
                val bwNorm = 1f / brickCols.toFloat()
                val bhNorm = brickZoneH / brickRows.toFloat()
                val paddleY = 0.86f

                val bIt = balls.iterator()
                while (bIt.hasNext()) {
                    val b = bIt.next()
                    if (b.fireballSec > 0f) b.fireballSec = (b.fireballSec - dt).coerceAtLeast(0f)
                    b.x += b.vx * dt
                    b.y += b.vy * dt

                    if (b.x < 0.02f) { b.x = 0.02f; b.vx = abs(b.vx); ArcadeSfx.playTone(360.0, 440.0, 35, 0.10) }
                    if (b.x > 0.98f) { b.x = 0.98f; b.vx = -abs(b.vx); ArcadeSfx.playTone(360.0, 440.0, 35, 0.10) }
                    if (b.y < 0.02f) { b.y = 0.02f; b.vy = abs(b.vy); ArcadeSfx.playTone(420.0, 520.0, 35, 0.10) }

                    // Paddle bounce
                    val halfP = paddleWidthNorm * 0.5f
                    if (b.vy > 0f && b.y in (paddleY - 0.025f)..(paddleY + 0.025f) && abs(b.x - paddleXNorm) <= halfP + 0.025f) {
                        val rel = ((b.x - paddleXNorm) / halfP).coerceIn(-1f, 1f)
                        val spd = hypot(b.vx, b.vy).coerceIn(0.68f, 1.25f)
                        val angle = rel * 1.15f
                        b.vx = sin(angle) * spd
                        b.vy = -cos(angle) * spd
                        b.y = paddleY - 0.026f
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        ArcadeSfx.playTone(440.0, 660.0, 48, 0.14)
                    }

                    // Brick collisions
                    val hitBricks = mutableListOf<NeonBrick>()
                    for (br in bricks) {
                        val bx0 = br.col * bwNorm
                        val by0 = topMargin + br.row * bhNorm
                        if (b.x in (bx0 - 0.015f)..(bx0 + bwNorm + 0.015f) && b.y in (by0 - 0.015f)..(by0 + bhNorm + 0.015f)) {
                            hitBricks.add(br)
                            if (b.fireballSec <= 0f) {
                                val dx = abs(b.x - (bx0 + bwNorm * 0.5f)) / bwNorm
                                val dy = abs(b.y - (by0 + bhNorm * 0.5f)) / bhNorm
                                if (dx > dy) b.vx = -b.vx else b.vy = -b.vy
                            }
                            break
                        }
                    }

                    for (br in hitBricks) {
                        br.hp = if (b.fireballSec > 0f) 0 else br.hp - 1
                        val px = (br.col + 0.5f) * bwNorm * boardW
                        val py = (topMargin + (br.row + 0.5f) * bhNorm) * boardH
                        if (br.hp <= 0) {
                            bricks.remove(br)
                            score += 25 * br.maxHp
                            if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "brick", score)
                            for (i in 0 until 12) {
                                val a = Random.nextDouble(0.0, 2.0 * PI)
                                val sp = Random.nextFloat() * 260f + 70f
                                sparks.add(ArcadeSpark(px, py, (cos(a) * sp).toFloat(), (sin(a) * sp).toFloat(), 1f, Random.nextFloat() * 4f + 1.8f, br.color))
                            }
                            ripples.add(ArcadeRipple(px, py, 0f, 52f, br.color))
                            if (br.isExplosive) {
                                ArcadeSfx.playExplosion(heavy = false)
                                val splash = bricks.filter { abs(it.col - br.col) <= 1 && abs(it.row - br.row) <= 1 }
                                bricks.removeAll(splash)
                                score += splash.size * 30
                                scope.launch { shakeX.snapTo(-10f); shakeX.animateTo(10f, tween(40)); shakeX.animateTo(0f, spring(0.5f, 460f)) }
                            } else {
                                ArcadeSfx.playTone(540.0 + (7 - br.row) * 55.0, 820.0 + (7 - br.row) * 55.0, 50, 0.14)
                            }
                            if (Random.nextFloat() < 0.22f && capsules.size < 4) {
                                capsules.add(PowerCapsule((br.col + 0.5f) * bwNorm, topMargin + (br.row + 0.5f) * bhNorm, Random.nextInt(3)))
                            }
                        } else {
                            ArcadeSfx.playTone(280.0, 340.0, 40, 0.12)
                        }
                    }

                    if (b.y > 1.03f) bIt.remove()
                }

                // Update falling power-up capsules
                val cIt = capsules.iterator()
                while (cIt.hasNext()) {
                    val cap = cIt.next()
                    cap.y += 0.30f * dt
                    if (cap.y in (paddleY - 0.03f)..(paddleY + 0.03f) && abs(cap.x - paddleXNorm) <= paddleWidthNorm * 0.55f) {
                        when (cap.kind) {
                            0 -> { // Multi-Ball!
                                val ref = balls.firstOrNull()
                                if (ref != null && balls.size < 5) {
                                    balls.add(NeonBall(ref.x, ref.y, -ref.vx * 1.05f, -abs(ref.vy)))
                                    balls.add(NeonBall(ref.x, ref.y, ref.vx * 0.7f, -abs(ref.vy) * 1.05f))
                                }
                            }
                            1 -> { wideTimerSec = 10f }
                            2 -> { balls.forEach { it.fireballSec = 7f } }
                        }
                        ArcadeSfx.playTone(500.0, 1200.0, 150, 0.20)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        cIt.remove()
                    } else if (cap.y > 1.05f) {
                        cIt.remove()
                    }
                }

                if (bricks.isEmpty()) {
                    status = "CLEAR"
                    ArcadeProgressStore.recordWin(ctx, "brick", stage, score)
                    highestUnlocked = ArcadeProgressStore.getStage(ctx, "brick")
                    ArcadeSfx.playVictoryChord()
                } else if (balls.isEmpty()) {
                    lives--
                    ArcadeSfx.playExplosion(heavy = false)
                    if (lives <= 0) status = "OVER" else launchFreshBall()
                }

                val sIt = sparks.iterator()
                while (sIt.hasNext()) {
                    val p = sIt.next()
                    p.x += p.vx * dt; p.y += p.vy * dt; p.life -= dt * 2.4f
                    if (p.life <= 0f) sIt.remove()
                }
                val rIt = ripples.iterator()
                while (rIt.hasNext()) {
                    val r = rIt.next()
                    r.progress += dt * 3.0f
                    if (r.progress >= 1f) rIt.remove()
                }

                frameTick = nowNs
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(biome.bgTop, Color(0xFF040610))))
                .statusBarsPadding()
                .navigationBarsPadding()
                .graphicsLayer { translationX = shakeX.value }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))) {
                    Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(19.dp))
                }
                StageSelectorStrip(stage, highestUnlocked, Color(0xFFC084FC), isEn) { loadStage(it, resetAll = false) }
                IconButton(onClick = { sfxOn = !sfxOn; ArcadeSfx.enabled = sfxOn }, modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))) {
                    Icon(if (sfxOn) Icons.Rounded.VolumeUp else Icons.Rounded.DoNotDisturbOn, null, tint = if (sfxOn) Color(0xFFC084FC) else SpotifySubtle, modifier = Modifier.size(18.dp))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("$score  •  ${if (isEn) "Best" else "שיא"}: $bestScore", color = Color.White, fontWeight = FontWeight.Black, fontSize = 16.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(3) { i -> Icon(if (i < lives) Icons.Rounded.Favorite else Icons.Rounded.HeartBroken, null, tint = if (i < lives) Color(0xFFFF4D6D) else Color.White.copy(alpha = 0.22f), modifier = Modifier.size(19.dp)) }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { boardW = it.width.toFloat().coerceAtLeast(1f); boardH = it.height.toFloat().coerceAtLeast(1f) }
                        .pointerInput(Unit) {
                            detectDragGestures { change, _ ->
                                paddleXNorm = (change.position.x / boardW.coerceAtLeast(1f)).coerceIn(paddleWidthNorm * 0.5f, 1f - paddleWidthNorm * 0.5f)
                            }
                        }
                ) {
                    @Suppress("UNUSED_VARIABLE")
                    val tick = frameTick
                    val w = size.width; val h = size.height
                    val topM = h * 0.08f
                    val bw = w / brickCols.toFloat()
                    val bh = (h * 0.38f) / brickRows.toFloat()

                    for (br in bricks) {
                        val bx = br.col * bw + 3.dp.toPx()
                        val by = topM + br.row * bh + 3.dp.toPx()
                        val sw = (bw - 6.dp.toPx()).coerceAtLeast(4f)
                        val sh = (bh - 6.dp.toPx()).coerceAtLeast(4f)
                        drawRoundRect(
                            brush = Brush.verticalGradient(listOf(br.color, br.color.copy(alpha = 0.52f)), startY = by, endY = by + sh),
                            topLeft = Offset(bx, by),
                            size = Size(sw, sh),
                            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                        )
                        if (br.hp > 1 || br.isExplosive) {
                            drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(bx, by), Size(sw, sh), CornerRadius(6.dp.toPx(), 6.dp.toPx()), style = Stroke(1.8.dp.toPx()))
                        }
                    }

                    // Power Capsules
                    for (cap in capsules) {
                        val col = when (cap.kind) { 0 -> Color(0xFF38C6FF); 1 -> Color(0xFF2EE6A6); else -> Color(0xFFFF6E40) }
                        drawRoundRect(col, Offset(cap.x * w - 16.dp.toPx(), cap.y * h - 8.dp.toPx()), Size(32.dp.toPx(), 16.dp.toPx()), CornerRadius(10.dp.toPx(), 10.dp.toPx()))
                        drawCircle(Color.White, 3.dp.toPx(), Offset(cap.x * w, cap.y * h))
                    }

                    // Glowing Laser Paddle
                    val pw = paddleWidthNorm * w
                    val px = paddleXNorm * w - pw * 0.5f
                    val py = h * 0.86f
                    drawRoundRect(Color(0xFF38C6FF).copy(alpha = 0.32f), Offset(px - 4.dp.toPx(), py - 4.dp.toPx()), Size(pw + 8.dp.toPx(), 22.dp.toPx()), CornerRadius(14.dp.toPx(), 14.dp.toPx()))
                    drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFF38C6FF), Color.White, Color(0xFFC084FC))), Offset(px, py), Size(pw, 14.dp.toPx()), CornerRadius(10.dp.toPx(), 10.dp.toPx()))

                    // Glowing Balls
                    for (b in balls) {
                        val bx = b.x * w; val by = b.y * h
                        val isFire = b.fireballSec > 0f
                        val bCol = if (isFire) Color(0xFFFF6E40) else Color(0xFF38E8FF)
                        drawCircle(bCol.copy(alpha = 0.40f), 14.dp.toPx(), Offset(bx, by))
                        drawCircle(if (isFire) Color(0xFFFFEA00) else Color.White, 7.dp.toPx(), Offset(bx, by))
                    }

                    for (rp in ripples) {
                        val p = rp.progress.coerceIn(0f, 1f)
                        drawCircle(rp.color.copy(alpha = (1f - p) * 0.75f), rp.maxRadius * p, Offset(rp.x, rp.y), style = Stroke(2.dp.toPx() * (1f - p)))
                    }
                    for (sp in sparks) {
                        drawCircle(sp.color.copy(alpha = sp.life.coerceIn(0f, 1f)), sp.radius * sp.life.coerceIn(0.2f, 1f), Offset(sp.x, sp.y))
                    }
                }

                if (status != "PLAYING") {
                    Card(
                        modifier = Modifier.align(Alignment.Center).fillMaxWidth(0.84f).border(1.5.dp, Color(0xFFC084FC), RoundedCornerShape(24.dp)),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xEE0D1024))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = if (status == "CLEAR") (if (isEn) "STAGE $stage SHATTERED!" else "שלב $stage נופץ בהצלחה!") else (if (isEn) "GAME OVER" else "המשחק נגמר!"),
                                color = Color.White,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text("${if (isEn) "Score" else "ניקוד"}: $score", color = Color(0xFFC084FC), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            Button(
                                onClick = {
                                    if (status == "CLEAR") loadStage((stage + 1).coerceAtMost(ARCADE_MAX_STAGES), resetAll = false)
                                    else loadStage(stage, resetAll = true)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC084FC), contentColor = Color(0xFF060814)),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                Text(if (status == "CLEAR") (if (isEn) "Next Stage (${stage + 1})" else "לשלב הבא (${stage + 1})") else (if (isEn) "Play Again" else "שחק שוב"), fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// SECRET EASTER EGG 1: INTERACTIVE MATRIX DIGITAL RAIN ("מטריקס" / "matrix")
// =====================================================================

@Composable
fun MatrixDigitalRainSecretDialog(
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val glyphs = "אבגדהוזחטיכלמנסעפצקרשת01アイウエオカキクケコ"
    val colCount = 24
    val dropY = remember { FloatArray(colCount) { Random.nextFloat() * 1.4f - 0.4f } }
    val dropSpeed = remember { FloatArray(colCount) { 0.25f + Random.nextFloat() * 0.45f } }
    val ripples = remember { mutableListOf<ArcadeRipple>() }
    var touchPos by remember { mutableStateOf<Offset?>(null) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }

    val glyphPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.MONOSPACE
        }
    }

    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = nowNs
                elapsedSec += dt
                for (i in 0 until colCount) {
                    dropY[i] += dropSpeed[i] * dt
                    if (dropY[i] > 1.35f) {
                        dropY[i] = -0.25f
                        dropSpeed[i] = 0.24f + Random.nextFloat() * 0.48f
                    }
                }
                val rIt = ripples.iterator()
                while (rIt.hasNext()) {
                    val r = rIt.next()
                    r.progress += dt * 1.8f
                    if (r.progress >= 1f) rIt.remove()
                }
                frameTick = nowNs
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier.fillMaxSize().background(Color(0xFF010804))) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { off ->
                                touchPos = off
                                ripples.add(ArcadeRipple(off.x, off.y, 0f, 260f, Color(0xFF00E5FF)))
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                            onDrag = { change, _ ->
                                touchPos = change.position
                                if (Random.nextFloat() < 0.25f) ripples.add(ArcadeRipple(change.position.x, change.position.y, 0f, 180f, Color(0xFF00E676)))
                            },
                            onDragEnd = { touchPos = null }
                        )
                    }
            ) {
                @Suppress("UNUSED_VARIABLE")
                val tick = frameTick
                val w = size.width; val h = size.height
                val colW = w / colCount.toFloat()
                glyphPaint.textSize = (colW * 0.86f).coerceIn(22f, 44f)

                for (c in 0 until colCount) {
                    val baseX = (c + 0.5f) * colW
                    val headY = dropY[c] * h
                    for (trail in 0 until 14) {
                        val gy = headY - trail * (glyphPaint.textSize * 1.08f)
                        if (gy < -40f || gy > h + 40f) continue
                        var drawX = baseX
                        val tp = touchPos
                        var highlightCyan = false
                        if (tp != null) {
                            val dist = hypot(baseX - tp.x, gy - tp.y)
                            if (dist < 170f) {
                                val push = (1f - dist / 170f) * 48f
                                drawX += if (baseX >= tp.x) push else -push
                                highlightCyan = true
                            }
                        }
                        val fade = ((1f - trail / 14f) * 255f).roundToInt().coerceIn(20, 255)
                        glyphPaint.color = when {
                            trail == 0 -> Color.White.toArgb()
                            highlightCyan -> Color(0xFF00E5FF).copy(alpha = fade / 255f).toArgb()
                            else -> Color(0xFF00E676).copy(alpha = fade / 255f).toArgb()
                        }
                        val chIdx = ((c * 13 + trail * 7 + (elapsedSec * 9f).toInt()) % glyphs.length + glyphs.length) % glyphs.length
                        drawContext.canvas.nativeCanvas.drawText(glyphs[chIdx].toString(), drawX, gy, glyphPaint)
                    }
                }
                for (r in ripples) {
                    val p = r.progress.coerceIn(0f, 1f)
                    drawCircle(r.color.copy(alpha = (1f - p) * 0.65f), r.maxRadius * p, Offset(r.x, r.y), style = Stroke(2.2.dp.toPx() * (1f - p)))
                }
            }

            Row(
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.60f))) {
                    Icon(Icons.Rounded.Close, null, tint = Color(0xFF00E676))
                }
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.65f)).border(1.dp, Color(0xFF00E676), RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(if (isEn) "MATRIX SECRET • DRAG TO BEND CODE" else "סוד המטריקס • גרור את האצבע על הקוד", color = Color(0xFF00E676), fontSize = 11.5.sp, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.size(38.dp))
            }
        }
    }
}

// =====================================================================
// SECRET EASTER EGG 2: ZERO-GRAVITY PHYSICS PLAYGROUND ("כוח משיכה" / "עשה גלגול")
// =====================================================================

private class ZeroGOrb(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val radius: Float,
    val color: Color
)

@Composable
fun ZeroGravitySecretPlaygroundDialog(
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var zeroGMode by remember { mutableStateOf(true) }
    var attractor by remember { mutableStateOf<Offset?>(null) }
    var boardW by remember { mutableFloatStateOf(1f) }
    var boardH by remember { mutableFloatStateOf(1f) }
    var frameTick by remember { mutableLongStateOf(0L) }

    val orbs = remember {
        val palette = listOf(Color(0xFF38C6FF), Color(0xFFFF52B5), Color(0xFF2EE6A6), Color(0xFFFFD54F), Color(0xFFC084FC), Color(0xFFFF6E40))
        List(26) { i ->
            ZeroGOrb(
                x = 120f + Random.nextFloat() * 700f,
                y = 200f + Random.nextFloat() * 1100f,
                vx = (Random.nextFloat() - 0.5f) * 320f,
                vy = (Random.nextFloat() - 0.5f) * 320f,
                radius = 22f + Random.nextFloat() * 34f,
                color = palette[i % palette.size]
            )
        }
    }

    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.04f)
                lastNs = nowNs
                val w = boardW.coerceAtLeast(100f)
                val h = boardH.coerceAtLeast(100f)
                val att = attractor

                for (o in orbs) {
                    if (!zeroGMode) o.vy += 1250f * dt
                    if (att != null) {
                        val dx = att.x - o.x
                        val dy = att.y - o.y
                        val dist = hypot(dx, dy).coerceAtLeast(40f)
                        val pull = 1900f / (dist * 0.015f + 1f)
                        o.vx += (dx / dist) * pull * dt
                        o.vy += (dy / dist) * pull * dt
                    }
                    o.vx *= 0.996f
                    o.vy *= 0.996f
                    o.x += o.vx * dt
                    o.y += o.vy * dt
                    if (o.x < o.radius) { o.x = o.radius; o.vx = abs(o.vx) * 0.88f }
                    if (o.x > w - o.radius) { o.x = w - o.radius; o.vx = -abs(o.vx) * 0.88f }
                    if (o.y < o.radius) { o.y = o.radius; o.vy = abs(o.vy) * 0.88f }
                    if (o.y > h - o.radius) { o.y = h - o.radius; o.vy = -abs(o.vy) * 0.88f }
                }

                // Elastic orb-to-orb collisions!
                for (i in orbs.indices) {
                    for (j in i + 1 until orbs.size) {
                        val a = orbs[i]; val b = orbs[j]
                        val dx = b.x - a.x; val dy = b.y - a.y
                        val dist = hypot(dx, dy)
                        val minD = a.radius + b.radius
                        if (dist > 0.01f && dist < minD) {
                            val nx = dx / dist; val ny = dy / dist
                            val overlap = (minD - dist) * 0.5f
                            a.x -= nx * overlap; a.y -= ny * overlap
                            b.x += nx * overlap; b.y += ny * overlap
                            val dvx = a.vx - b.vx; val dvy = a.vy - b.vy
                            val impact = dvx * nx + dvy * ny
                            if (impact > 0f) {
                                a.vx -= impact * nx * 0.92f; a.vy -= impact * ny * 0.92f
                                b.vx += impact * nx * 0.92f; b.vy += impact * ny * 0.92f
                            }
                        }
                    }
                }
                frameTick = nowNs
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF070B1E), Color(0xFF03050F))))) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { boardW = it.width.toFloat().coerceAtLeast(1f); boardH = it.height.toFloat().coerceAtLeast(1f) }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { off -> attractor = off; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                            onDrag = { change, _ -> attractor = change.position },
                            onDragEnd = { attractor = null }
                        )
                    }
            ) {
                @Suppress("UNUSED_VARIABLE")
                val tick = frameTick
                attractor?.let { att ->
                    drawCircle(
                        brush = Brush.radialGradient(listOf(Color(0xFF38C6FF).copy(alpha = 0.45f), Color.Transparent), att, 150.dp.toPx()),
                        radius = 150.dp.toPx(),
                        center = att
                    )
                }
                for (o in orbs) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(Color.White.copy(alpha = 0.90f), o.color, o.color.copy(alpha = 0.35f)),
                            Offset(o.x - o.radius * 0.3f, o.y - o.radius * 0.3f),
                            o.radius * 1.15f
                        ),
                        radius = o.radius,
                        center = Offset(o.x, o.y)
                    )
                    drawCircle(Color.White.copy(alpha = 0.65f), o.radius, Offset(o.x, o.y), style = Stroke(1.4.dp.toPx()))
                }
            }

            Row(
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))) {
                    Icon(Icons.Rounded.Close, null, tint = Color.White)
                }
                Button(
                    onClick = { zeroGMode = !zeroGMode; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                    colors = ButtonDefaults.buttonColors(containerColor = if (zeroGMode) Color(0xFF38C6FF) else Color(0xFFFF52B5), contentColor = Color(0xFF050812)),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(if (zeroGMode) (if (isEn) "Zero-G ON • Hold to Pull" else "אפס כבידה • החזק למשוך") else (if (isEn) "Earth Gravity ON" else "כבידה פעילה"), fontWeight = FontWeight.Black, fontSize = 12.sp)
                }
                Spacer(Modifier.size(38.dp))
            }
        }
    }
}
