@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// =====================================================================
// GAME 1: ARCHITECTURAL 3D PAC-MAN — 10 UNLOCKABLE GHOSTS & EPIC BOSSES!
// - 10 Distinct Evolving Ghost Classes unlocking across stages:
//     1. Hunter (Stage 1)       6. Frost Warden (Stage 8)
//     2. Ambusher (Stage 1)     7. Magma Bomber (Stage 12 — Lava Mines!)
//     3. Flanker (Stage 1)      8. Storm Magnet (Stage 16 — Gravity Pull!)
//     4. Sprinter (Stage 3)     9. Shadow Mirage (Stage 20 — Hologram Clones!)
//     5. Phantom (Stage 5)     10. Chrono Warden (Stage 25 — Time Warp!)
// - 4 Colossal Multi-HP Temple Bosses every 5 stages (Crimson Overlord,
//   Glacial Leviathan, Magma Colossus, Abyssal Phantom King) with
//   telegraphed special attacks, Boss Breaker Relics & Health Bar!
// - Active Phase Dash (invulnerable sonic burst), Streak Combo ×8,
//   Speed Boost Pads, Warp Portals & Interactive Ghost Bestiary Drawer!
// =====================================================================

private enum class PacGhostType(
    val nameHe: String,
    val nameEn: String,
    val powerHe: String,
    val powerEn: String,
    val color: Color,
    val unlockStage: Int
) {
    HUNTER("צייד", "Hunter", "מרדף ישיר מהיר", "Relentless direct pursuit", Color(0xFFE53935), 1),
    AMBUSHER("אורב", "Ambusher", "חוסם 3.5 משבצות קדימה", "Cuts corners 3.5 tiles ahead", Color(0xFFEC407A), 1),
    FLANKER("אגפן", "Flanker", "איגוף טקטי מהצד", "Flanking side pincer movement", Color(0xFF00ACC1), 1),
    SPRINTER("ספרינטר", "Sprinter", "טורבו ברק ×1.75 כל כמה שניות", "Triggers ×1.75 lightning dash", Color(0xFFFF9800), 3),
    PHANTOM("פאנטום", "Phantom", "התגנבות שקופה למחצה", "Phases into 22% stealth cloak", Color(0xFFAB47BC), 5),
    FROST_WARDEN("שומר כפור", "Warden", "הילת כפור שמאטה סביבו", "Chilling 2.3-tile frost slow aura", Color(0xFF26A69A), 8),
    MAGMA_BOMBER("מפציץ מגמה", "Magma", "מטיל מוקשי לבה בצמתים", "Drops timed lava mines at junctions", Color(0xFFFF5722), 12),
    STORM_MAGNET("מגנט סערה", "Magnet", "שדה משיכה חשמלי", "Pulls Pac-Man with arc tethers", Color(0xFF2979FF), 16),
    SHADOW_MIRAGE("משכפל צל", "Mirage", "יוצר כפיל הולוגרמה מטעה", "Spawns holographic decoy clone", omniBeatGlassSafeColor(Color(0xFF00E676)), 20),
    CHRONO_WARDEN("אדון הזמן", "Chrono", "גל עיוות זמן שמאיץ רוחות", "Temporal pulse boosting ghost squad", Color(0xFFE040FB), 25);

    fun label(isEn: Boolean) = if (isEn) nameEn else nameHe
    fun power(isEn: Boolean) = if (isEn) powerEn else powerHe
}

private enum class PacBossType(
    val nameHe: String,
    val nameEn: String,
    val subtitleHe: String,
    val subtitleEn: String,
    val primaryColor: Color,
    val accentColor: Color
) {
    CRIMSON_OVERLORD(
        "הקיסר הארגמני", "Crimson Overlord",
        "יורה מטחי פלזמה לאורך המסדרונות", "Fires corridor plasma bolts",
        Color(0xFFD50000), Color(0xFFFFD54F)
    ),
    GLACIAL_LEVIATHAN(
        "לווייתן הכפור", "Glacial Leviathan",
        "מקפיא משבצות רצפה בגבישי קרח", "Freezes floor tiles with ice novas",
        Color(0xFF00B8D4), Color(0xFF84FFFF)
    ),
    MAGMA_COLOSSUS(
        "טיטאן המגמה", "Magma Colossus",
        "ממטיר מטאורים בוערים על המקדש", "Summons 3-tile meteor fire strikes",
        Color(0xFFFF3D00), Color(0xFFFFAB40)
    ),
    PHANTOM_KING(
        "מלך הצללים", "Abyssal King",
        "משתגר בשערים ומשגר גלי הדף", "Teleports & unleashes shadow waves",
        Color(0xFFAA00FF), Color(0xFFEA80FC)
    );

    fun title(isEn: Boolean) = if (isEn) nameEn else nameHe
    fun subtitle(isEn: Boolean) = if (isEn) subtitleEn else subtitleHe
}

private class PacBossEntity(
    val bossType: PacBossType,
    var x: Float,
    var y: Float,
    var dirX: Int,
    var dirY: Int,
    var hp: Int,
    val maxHp: Int,
    var stunSec: Float = 0f,
    var attackCooldownSec: Float = 4.2f,
    var telegraphSec: Float = 0f,
    var telegraphTargetX: Float = 7f,
    var telegraphTargetY: Float = 13f
)

private class PacFloorHazard(
    val col: Int,
    val row: Int,
    val kind: Int, // 0 = Lava Mine (Magma Bomber / Colossus), 1 = Ice Crystal Trap (Glacial Leviathan)
    var fuseSec: Float,
    var activeSec: Float
)

private class PacDecoyClone(
    var x: Float,
    var y: Float,
    var dirX: Int,
    var dirY: Int,
    val color: Color,
    var lifeSec: Float
)

private class PacProjectileBolt(
    var x: Float,
    var y: Float,
    val vx: Float,
    val vy: Float,
    val color: Color,
    var lifeSec: Float = 2.6f
)

private class PacFloatingScore(
    val x: Float,
    val y: Float,
    val text: String,
    val color: Color,
    var progress: Float = 0f
)

private object PacMazeGenerator {
    const val COLS = 15
    const val ROWS = 17

    data class PacMazeData(
        val walls: Array<BooleanArray>,
        val pellets: Array<IntArray>,
        val boostPads: Array<IntArray>, // 0=none, 1=Right, 2=Left, 3=Up, 4=Down
        val totalPellets: Int
    )

    fun generate(stage: Int): PacMazeData {
        val rng = Random(stage.toLong() * 104729L + 31337L)
        val walls = Array(ROWS) { BooleanArray(COLS) }

        for (r in 0 until ROWS) { walls[r][0] = true; walls[r][COLS - 1] = true }
        for (c in 0 until COLS) { walls[0][c] = true; walls[ROWS - 1][c] = true }
        walls[8][0] = false; walls[8][COLS - 1] = false
        walls[8][1] = false; walls[8][COLS - 2] = false

        val archetype = (stage - 1).coerceAtLeast(0) % 8
        val candidateBlocks = arrayOf(
            2 to 2, 2 to 3, 2 to 5, 2 to 6,
            3 to 2, 3 to 3, 3 to 5, 3 to 6,
            4 to 2, 4 to 3, 4 to 5, 4 to 6,
            6 to 2, 6 to 3,
            7 to 2, 7 to 3,
            9 to 2, 9 to 3,
            11 to 2, 11 to 3, 11 to 5, 11 to 6,
            12 to 2, 12 to 3, 12 to 5, 12 to 6,
            14 to 2, 14 to 3, 14 to 5, 14 to 6
        )

        for ((r, c) in candidateBlocks) {
            val keepOpen = when (archetype) {
                0 -> (r == 4 || r == 12) && (c == 3 || c == 5)
                1 -> (r == 3 && (c == 2 || c == 6)) || (r == 11 && c == 5)
                2 -> (r == 2 || r == 14) && c == 3
                3 -> c == 3 && (r == 3 || r == 7 || r == 12)
                4 -> (r == 4 || r == 11) && c == 2
                5 -> c == 5 && (r == 2 || r == 12)
                6 -> (r == 3 || r == 14) && c == 6
                else -> (r == 6 || r == 9) && c == 3
            }
            if (keepOpen) continue
            val prob = if (r % 2 == 0 && (c == 2 || c == 3 || c == 5 || c == 6)) 0.62 else 0.42
            if (rng.nextDouble() < prob) {
                walls[r][c] = true
                walls[r][COLS - 1 - c] = true
            }
        }

        for (r in intArrayOf(2, 3, 4, 11, 12, 14)) {
            if (rng.nextDouble() < 0.52) walls[r][7] = true
        }
        for (c in intArrayOf(0, 1, 2, 3, 4, 10, 11, 12, 13, 14)) walls[8][c] = false

        for (r in 5..10) for (c in 4..10) walls[r][c] = false
        for (r in 6..9) for (c in 5..9) walls[r][c] = (r == 6 || r == 9 || c == 5 || c == 9)
        walls[6][7] = false

        for (c in 1 until COLS - 1) { walls[1][c] = false; walls[ROWS - 2][c] = false }
        for (r in 1 until ROWS - 1) { walls[r][1] = false; walls[r][COLS - 2] = false }
        for (c in 4..10) walls[13][c] = false

        val dirs = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
        fun bfsFromSpawn(): Array<BooleanArray> {
            val vis = Array(ROWS) { BooleanArray(COLS) }
            val q = ArrayDeque<Pair<Int, Int>>()
            vis[13][7] = true
            q.add(7 to 13)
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

        repeat(40) {
            val vis = bfsFromSpawn()
            var bridgeC = -1; var bridgeR = -1
            outer@ for (r in 1 until ROWS - 1) for (c in 1 until COLS - 1) {
                if (walls[r][c] && !(r in 6..9 && c in 5..9)) {
                    var hasVis = false; var hasUnvis = false
                    for ((dx, dy) in dirs) {
                        val nx = c + dx; val ny = r + dy
                        if (ny in 0 until ROWS && nx in 0 until COLS && !walls[ny][nx]) {
                            if (vis[ny][nx]) hasVis = true else hasUnvis = true
                        }
                    }
                    if (hasVis && hasUnvis) { bridgeC = c; bridgeR = r; break@outer }
                }
            }
            if (bridgeC >= 0) {
                walls[bridgeR][bridgeC] = false
                walls[bridgeR][COLS - 1 - bridgeC] = false
            } else {
                var filled = false
                for (r in 1 until ROWS - 1) for (c in 1 until COLS - 1) {
                    if (!walls[r][c] && !vis[r][c] && !(r in 6..9 && c in 5..9)) {
                        walls[r][c] = true; walls[r][COLS - 1 - c] = true; filled = true
                    }
                }
                if (!filled) return@repeat
            }
        }

        repeat(40) {
            var fixedAny = false
            for (r in 1 until ROWS - 1) for (c in 1 until COLS - 1) {
                if (walls[r][c] || (r in 6..9 && c in 5..9)) continue
                var deg = 0
                val wallNbrs = ArrayList<Pair<Int, Int>>(4)
                for ((dx, dy) in dirs) {
                    val nx = (c + dx + COLS) % COLS
                    val ny = r + dy
                    if (ny in 0 until ROWS) {
                        if (!walls[ny][nx]) deg++
                        else if (nx in 1 until COLS - 1 && ny in 1 until ROWS - 1 && !(ny in 6..9 && nx in 5..9)) wallNbrs.add(nx to ny)
                    }
                }
                if (deg <= 1 && wallNbrs.isNotEmpty()) {
                    var best = wallNbrs[0]
                    for ((wx, wy) in wallNbrs) {
                        var openAdj = 0
                        for ((dx, dy) in dirs) {
                            val ax = wx + dx; val ay = wy + dy
                            if (ay in 0 until ROWS && ax in 0 until COLS && !walls[ay][ax]) openAdj++
                        }
                        if (openAdj >= 2) { best = wx to wy; break }
                    }
                    walls[best.second][best.first] = false
                    walls[best.second][COLS - 1 - best.first] = false
                    fixedAny = true
                }
            }
            if (!fixedAny) return@repeat
        }

        val finalVis = bfsFromSpawn()
        val pellets = Array(ROWS) { IntArray(COLS) }
        val boostPads = Array(ROWS) { IntArray(COLS) }
        var total = 0
        for (r in 1 until ROWS - 1) for (c in 1 until COLS - 1) {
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

        // Add symmetrical Golden Speed-Boost Pads on Stages 4+!
        if (stage >= 4) {
            if (!walls[1][4] && !walls[1][5]) boostPads[1][4] = 1
            if (!walls[1][10] && !walls[1][9]) boostPads[1][10] = 2
            if (!walls[ROWS - 2][4] && !walls[ROWS - 2][5]) boostPads[ROWS - 2][4] = 1
            if (!walls[ROWS - 2][10] && !walls[ROWS - 2][9]) boostPads[ROWS - 2][10] = 2
        }

        return PacMazeData(walls, pellets, boostPads, total)
    }
}

private class PacGhost(
    val id: Int,
    val ghostType: PacGhostType,
    var x: Float,
    var y: Float,
    var dirX: Int,
    var dirY: Int,
    var releaseDelaySec: Float,
    var eatenRespawnSec: Float = 0f,
    var abilityCooldownSec: Float = 3.5f,
    var abilityActiveSec: Float = 0f
)

private class PacSim60Fps {
    var elapsedSec: Float = 0f
    var pacX: Float = 7f
    var pacY: Float = 13f
    var pacDirX: Int = 1
    var pacDirY: Int = 0
    var desiredDirX: Int = 1
    var desiredDirY: Int = 0
    var smoothPacAngle: Float = 0f
    var frightenedTimer: Float = 0f
    var ghostEatCombo: Int = 0
    var pearlComboTimer: Float = 0f
    var dashEnergy: Float = 1.0f
    var dashActiveSec: Float = 0f
    var speedPadBoostSec: Float = 0f
    var bossRelicRespawnSec: Float = 0f
    var bonusGemActive: Boolean = false
    var bonusGemCollected: Boolean = false
    var bossRelicActive: Boolean = false
    var chompAlt: Boolean = false
    var shakeMag: Float = 0f
    var shakeX: Float = 0f
    var shakeY: Float = 0f
    var zoomPunch: Float = 0f
}

@Composable
fun NeonPacmanGameDialog(
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { ArcadeOfflineSoundBank.warmUp(ctx) }

    var stage by remember { mutableIntStateOf(ArcadeProgressStore.getStage(ctx, "pacman")) }
    var bestScore by remember { mutableIntStateOf(ArcadeProgressStore.getBestScore(ctx, "pacman")) }
    var sfxOn by remember { mutableStateOf(ArcadeOfflineSoundBank.enabled) }
    var showBestiary by remember { mutableStateOf(false) }

    var score by remember { mutableIntStateOf(0) }
    var lives by remember { mutableIntStateOf(3) }
    var status by remember { mutableStateOf("PLAYING") }
    var pelletsLeft by remember { mutableIntStateOf(1) }
    var pearlCombo by remember { mutableIntStateOf(0) }
    var dashPercentUi by remember { mutableIntStateOf(100) }
    var unlockToastText by remember { mutableStateOf<String?>(null) }

    // Non-Compose 60fps simulation holder (eliminates 60Hz full-dialog recompositions!)
    val sim = remember { PacSim60Fps() }
    var frameTick by remember { mutableLongStateOf(0L) }
    var maze by remember { mutableStateOf(PacMazeGenerator.generate(stage)) }

    var activeBoss by remember { mutableStateOf<PacBossEntity?>(null) }
    val ghosts = remember { mutableListOf<PacGhost>() }
    val hazards = remember { mutableListOf<PacFloorHazard>() }
    val decoys = remember { mutableListOf<PacDecoyClone>() }
    val bolts = remember { mutableListOf<PacProjectileBolt>() }
    val floatingScores = remember { mutableListOf<PacFloatingScore>() }
    val dashTrails = remember { mutableListOf<Triple<Float, Float, Float>>() } // x, y, life
    val sparks = remember { mutableListOf<ArcadeSpark>() }
    val ripples = remember { mutableListOf<ArcadeRipple>() }

    val shakeX = remember { Animatable(0f) }
    var boardW by remember { mutableFloatStateOf(1f) }
    var boardH by remember { mutableFloatStateOf(1f) }

    val biome = remember(stage) { biomeForStage(stage) }
    val scorePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) } }

    fun spawnPacSparks(gx: Float, gy: Float, color: Color, count: Int) {
        val cell = min(boardW / PacMazeGenerator.COLS, boardH / PacMazeGenerator.ROWS)
        val ox = (boardW - cell * PacMazeGenerator.COLS) * 0.5f
        val oy = (boardH - cell * PacMazeGenerator.ROWS) * 0.5f
        val px = ox + (gx + 0.5f) * cell
        val py = oy + (gy + 0.5f) * cell
        for (i in 0 until count) {
            val a = Random.nextDouble(0.0, 2.0 * PI)
            val sp = Random.nextFloat() * 260f + 70f
            sparks.add(ArcadeSpark(px, py, (cos(a) * sp).toFloat(), (sin(a) * sp).toFloat(), 1f, Random.nextFloat() * 3.6f + 1.8f, if (i % 3 == 0) Color.White else color))
        }
        ripples.add(ArcadeRipple(px, py, 0f, cell * 2.2f, color))
        if (sparks.size > 160) sparks.subList(0, sparks.size - 160).clear()
    }

    fun addFloatingScore(gx: Float, gy: Float, label: String, color: Color) {
        floatingScores.add(PacFloatingScore(gx, gy, label, color, 0f))
        if (floatingScores.size > 18) floatingScores.removeAt(0)
    }

    fun ghostRosterForStage(lvl: Int): List<PacGhostType> {
        val unlocked = PacGhostType.entries.filter { it.unlockStage <= lvl }
        if (lvl < 3) return listOf(PacGhostType.HUNTER, PacGhostType.AMBUSHER, PacGhostType.FLANKER)
        val newest = unlocked.last()
        val pool = unlocked.dropLast(1).shuffled(Random(lvl * 991L))
        return (listOf(newest) + pool.take(3)).distinct()
    }

    fun isBossStage(lvl: Int): Boolean = (lvl % 5 == 0)

    fun bossForStage(lvl: Int): PacBossEntity {
        val bosses = PacBossType.entries
        val bType = bosses[((lvl / 5 - 1).coerceAtLeast(0)) % bosses.size]
        val maxHp = (3 + (lvl / 10)).coerceIn(3, 6)
        return PacBossEntity(
            bossType = bType,
            x = 7f,
            y = 4f,
            dirX = 1,
            dirY = 0,
            hp = maxHp,
            maxHp = maxHp,
            attackCooldownSec = 3.6f
        )
    }

    fun resetPositionsOnly() {
        sim.pacX = 7f; sim.pacY = 13f
        sim.pacDirX = 1; sim.pacDirY = 0
        sim.desiredDirX = 1; sim.desiredDirY = 0
        sim.smoothPacAngle = 0f
        sim.frightenedTimer = 0f; sim.ghostEatCombo = 0
        sim.dashActiveSec = 0f; sim.speedPadBoostSec = 0f
        hazards.clear(); decoys.clear(); bolts.clear(); dashTrails.clear()
        ghosts.clear()
        val roster = ghostRosterForStage(stage)
        for (i in roster.indices) {
            ghosts.add(
                PacGhost(
                    id = i,
                    ghostType = roster[i],
                    x = (6 + (i % 3)).toFloat(),
                    y = if (i == 0) 5f else 7.5f,
                    dirX = if (i % 2 == 0) 1 else -1,
                    dirY = 0,
                    releaseDelaySec = i * 1.35f,
                    abilityCooldownSec = 2.4f + i * 1.0f
                )
            )
        }
        activeBoss?.let { b ->
            b.x = 7f; b.y = 4f; b.stunSec = 1.2f; b.telegraphSec = 0f
        }
    }

    fun loadStage(newStage: Int, resetScoreAndLives: Boolean) {
        stage = newStage.coerceIn(1, ARCADE_MAX_STAGES)
        val generated = PacMazeGenerator.generate(stage)
        maze = generated
        pelletsLeft = generated.totalPellets
        sim.bonusGemActive = false; sim.bonusGemCollected = false
        pearlCombo = 0; sim.pearlComboTimer = 0f
        if (resetScoreAndLives) { score = 0; lives = 3; sim.dashEnergy = 1.0f }
        else sim.dashEnergy = (sim.dashEnergy + 0.45f).coerceAtMost(1.0f)
        dashPercentUi = (sim.dashEnergy * 100f).roundToInt()

        sparks.clear(); ripples.clear(); floatingScores.clear()
        if (isBossStage(stage)) {
            val boss = bossForStage(stage)
            activeBoss = boss
            sim.bossRelicActive = true
            sim.bossRelicRespawnSec = 0f
            unlockToastText = if (isEn) "BOSS STAGE: ${boss.bossType.title(true).uppercase()}!" else "קרב בוס: ${boss.bossType.title(false)}!"
            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_BOSS_ROAR, volume = 0.85f)
        } else {
            activeBoss = null
            sim.bossRelicActive = false
            val newlyUnlocked = PacGhostType.entries.firstOrNull { it.unlockStage == stage }
            if (newlyUnlocked != null) {
                unlockToastText = if (isEn) "NEW GHOST UNLOCKED: ${newlyUnlocked.label(true).uppercase()}!" else "רוח רפאים חדשה נפתחה: ${newlyUnlocked.label(false)}!"
                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_UNLOCK_CHIME, volume = 0.85f)
            } else {
                unlockToastText = null
            }
        }
        resetPositionsOnly()
        status = "PLAYING"
    }

    LaunchedEffect(Unit) { loadStage(stage, resetScoreAndLives = true) }

    fun triggerPhaseDash() {
        if (status != "PLAYING" || sim.dashEnergy < 1.0f || sim.dashActiveSec > 0f) return
        sim.dashEnergy = 0f
        dashPercentUi = 0
        sim.dashActiveSec = 0.58f
        sim.zoomPunch = 0.035f
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_DASH, volume = 0.82f, rate = 1.25f)
        spawnPacSparks(sim.pacX, sim.pacY, Color(0xFF38E8FF), 18)
        addFloatingScore(sim.pacX, sim.pacY, if (isEn) "SONIC DASH!" else "טורבו!", Color(0xFF38E8FF))
    }

    fun isWalkable(col: Int, row: Int, allowGhostGate: Boolean): Boolean {
        if (row !in 0 until PacMazeGenerator.ROWS) return false
        val wc = (col + PacMazeGenerator.COLS) % PacMazeGenerator.COLS
        if (!allowGhostGate && row == 6 && wc == 7) return false
        return !maze.walls[row][wc]
    }

    fun steer(dx: Int, dy: Int) {
        sim.desiredDirX = dx; sim.desiredDirY = dy
        if (dx == -sim.pacDirX && dy == -sim.pacDirY) { sim.pacDirX = dx; sim.pacDirY = dy }
    }

    fun damagePacMan() {
        if (sim.dashActiveSec > 0f) return // Invulnerable during Phase Dash!
        lives--
        pearlCombo = 0; sim.pearlComboTimer = 0f
        sim.shakeMag = 16f; sim.zoomPunch = 0.04f
        spawnPacSparks(sim.pacX, sim.pacY, Color(0xFFFF3D71), 30)
        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_DEATH, volume = 0.90f)
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch { shakeX.snapTo(-14f); shakeX.animateTo(14f, tween(45)); shakeX.animateTo(0f, spring(0.5f, 450f)) }
        if (lives <= 0) status = "GAME_OVER" else resetPositionsOnly()
    }

    LaunchedEffect(status, stage) {
        if (status != "PLAYING") return@LaunchedEffect
        var lastNs = 0L
        while (status == "PLAYING") {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
                lastNs = nowNs
                sim.elapsedSec += dt
                val targetAngle = when { sim.pacDirX > 0 -> 0f; sim.pacDirX < 0 -> 180f; sim.pacDirY > 0 -> 90f; else -> 270f }
                var angDiff = (targetAngle - sim.smoothPacAngle) % 360f
                if (angDiff > 180f) angDiff -= 360f
                if (angDiff < -180f) angDiff += 360f
                sim.smoothPacAngle += angDiff * (dt * 22f).coerceAtMost(1f)
                if (sim.shakeMag > 0.1f) {
                    sim.shakeMag *= exp(-dt * 12f)
                    sim.shakeX = sin(sim.elapsedSec * 58f) * sim.shakeMag
                    sim.shakeY = cos(sim.elapsedSec * 49f) * sim.shakeMag * 0.65f
                } else { sim.shakeMag = 0f; sim.shakeX = 0f; sim.shakeY = 0f }
                if (sim.zoomPunch > 0.001f) sim.zoomPunch *= exp(-dt * 10f) else sim.zoomPunch = 0f

                if (sim.frightenedTimer > 0f) {
                    sim.frightenedTimer = (sim.frightenedTimer - dt).coerceAtLeast(0f)
                    if (sim.frightenedTimer <= 0f) sim.ghostEatCombo = 0
                }
                if (sim.pearlComboTimer > 0f) {
                    sim.pearlComboTimer = (sim.pearlComboTimer - dt).coerceAtLeast(0f)
                    if (sim.pearlComboTimer <= 0f) pearlCombo = 0
                }
                if (sim.dashActiveSec > 0f) {
                    sim.dashActiveSec = (sim.dashActiveSec - dt).coerceAtLeast(0f)
                    dashTrails.add(Triple(sim.pacX, sim.pacY, 1f))
                } else {
                    sim.dashEnergy = (sim.dashEnergy + dt * 0.065f).coerceAtMost(1.0f)
                }
                if (sim.speedPadBoostSec > 0f) sim.speedPadBoostSec = (sim.speedPadBoostSec - dt).coerceAtLeast(0f)

                // Boss Relic respawn on Boss Stages
                if (activeBoss != null && !sim.bossRelicActive) {
                    sim.bossRelicRespawnSec -= dt
                    if (sim.bossRelicRespawnSec <= 0f) {
                        sim.bossRelicActive = true
                        spawnPacSparks(7f, 10f, Color(0xFFFFD54F), 16)
                    }
                }

                // Check Frost Warden Chill & Ice Trap Slow
                val chilledByWarden = sim.frightenedTimer <= 0f && sim.dashActiveSec <= 0f && ghosts.any { g ->
                    g.ghostType == PacGhostType.FROST_WARDEN && g.eatenRespawnSec <= 0f && hypot(g.x - sim.pacX, g.y - sim.pacY) < 2.30f
                }
                val chilledByIceTrap = sim.dashActiveSec <= 0f && hazards.any { hz ->
                    hz.kind == 1 && hz.fuseSec <= 0f && hypot(hz.col - sim.pacX, hz.row - sim.pacY) < 0.85f
                }

                // Storm Magnet Electromagnetic Pull!
                if (sim.frightenedTimer <= 0f && sim.dashActiveSec <= 0f) {
                    for (g in ghosts) {
                        if (g.ghostType == PacGhostType.STORM_MAGNET && g.eatenRespawnSec <= 0f && g.releaseDelaySec <= 0f) {
                            val d = hypot(g.x - sim.pacX, g.y - sim.pacY)
                            if (d in 0.75f..3.2f) {
                                val pullX = ((g.x - sim.pacX) / d) * 1.35f * dt
                                val pullY = ((g.y - sim.pacY) / d) * 1.35f * dt
                                if (isWalkable((sim.pacX + pullX).roundToInt(), sim.pacY.roundToInt(), false)) sim.pacX += pullX
                                if (isWalkable(sim.pacX.roundToInt(), (sim.pacY + pullY).roundToInt(), false)) sim.pacY += pullY
                            }
                        }
                    }
                }

                val stageFactor = min(1f, (stage - 1) / 45f)
                val speedBoostMult = when {
                    sim.dashActiveSec > 0f -> 1.95f
                    sim.speedPadBoostSec > 0f -> 1.48f
                    chilledByWarden || chilledByIceTrap -> 0.72f
                    else -> 1.0f
                }
                val pacSpeed = (5.4f + stageFactor * 1.5f) * speedBoostMult
                val ghostBaseSpeed = 3.7f + stageFactor * 2.0f

                val cx = sim.pacX.roundToInt(); val cy = sim.pacY.roundToInt()
                val nearCenter = abs(sim.pacX - cx) < 0.16f && abs(sim.pacY - cy) < 0.16f
                if (nearCenter) {
                    if ((sim.desiredDirX != 0 || sim.desiredDirY != 0) && isWalkable(cx + sim.desiredDirX, cy + sim.desiredDirY, allowGhostGate = false)) {
                        if (sim.desiredDirX != sim.pacDirX || sim.desiredDirY != sim.pacDirY) { sim.pacX = cx.toFloat(); sim.pacY = cy.toFloat() }
                        sim.pacDirX = sim.desiredDirX; sim.pacDirY = sim.desiredDirY
                    }
                    if (!isWalkable(cx + sim.pacDirX, cy + sim.pacDirY, allowGhostGate = false)) { sim.pacX = cx.toFloat(); sim.pacY = cy.toFloat() }
                }
                if (isWalkable(cx + sim.pacDirX, cy + sim.pacDirY, allowGhostGate = false) || !nearCenter) {
                    sim.pacX += sim.pacDirX * pacSpeed * dt; sim.pacY += sim.pacDirY * pacSpeed * dt
                    if (sim.pacX < -0.45f) sim.pacX = PacMazeGenerator.COLS - 0.55f
                    if (sim.pacX > PacMazeGenerator.COLS - 0.55f) sim.pacX = -0.45f
                    if (sim.pacDirX != 0) sim.pacY += (cy - sim.pacY) * (dt * 18f).coerceAtMost(1f)
                    if (sim.pacDirY != 0) sim.pacX += (cx - sim.pacX) * (dt * 18f).coerceAtMost(1f)
                }

                val eatC = (sim.pacX.roundToInt() + PacMazeGenerator.COLS) % PacMazeGenerator.COLS
                val eatR = sim.pacY.roundToInt().coerceIn(0, PacMazeGenerator.ROWS - 1)

                // Speed Boost Pad trigger
                val padDir = maze.boostPads[eatR][eatC]
                if (padDir > 0 && sim.speedPadBoostSec <= 0.1f) {
                    sim.speedPadBoostSec = 1.15f
                    when (padDir) {
                        1 -> { sim.pacDirX = 1; sim.pacDirY = 0; sim.desiredDirX = 1; sim.desiredDirY = 0 }
                        2 -> { sim.pacDirX = -1; sim.pacDirY = 0; sim.desiredDirX = -1; sim.desiredDirY = 0 }
                        3 -> { sim.pacDirX = 0; sim.pacDirY = -1; sim.desiredDirX = 0; sim.desiredDirY = -1 }
                        4 -> { sim.pacDirX = 0; sim.pacDirY = 1; sim.desiredDirX = 0; sim.desiredDirY = 1 }
                    }
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_DASH, volume = 0.50f, rate = 1.35f)
                    spawnPacSparks(eatC.toFloat(), eatR.toFloat(), Color(0xFFFFD54F), 10)
                }

                // Eat Pearls & Power Crystals
                val pVal = maze.pellets[eatR][eatC]
                if (pVal > 0) {
                    maze.pellets[eatR][eatC] = 0
                    pelletsLeft = (pelletsLeft - 1).coerceAtLeast(0)
                    pearlCombo = (pearlCombo + 1).coerceAtMost(8)
                    sim.pearlComboTimer = 1.55f
                    sim.dashEnergy = (sim.dashEnergy + 0.032f).coerceAtMost(1.0f)

                    if (pVal == 2) {
                        score += 50 * pearlCombo
                        sim.frightenedTimer = (7.2f - stageFactor * 2.5f).coerceAtLeast(4.0f)
                        sim.ghostEatCombo = 0
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_POWER, volume = 0.85f)
                        spawnPacSparks(eatC.toFloat(), eatR.toFloat(), Color(0xFF38E8FF), 22)
                        addFloatingScore(eatC.toFloat(), eatR.toFloat(), if (isEn) "POWER!" else "כוח על!", Color(0xFF38E8FF))
                    } else {
                        val pts = 10 * max(1, pearlCombo / 2)
                        score += pts
                        sim.chompAlt = !sim.chompAlt
                        val pitchRate = (0.95f + pearlCombo * 0.035f).coerceAtMost(1.30f)
                        ArcadeOfflineSoundBank.play(ctx, if (sim.chompAlt) ArcadeSoundId.PAC_WAKA_1 else ArcadeSoundId.PAC_WAKA_2, volume = 0.50f, rate = pitchRate)
                        spawnPacSparks(eatC.toFloat(), eatR.toFloat(), Color(0xFFFFD54F), 3)
                    }
                    if (!sim.bonusGemCollected && pelletsLeft <= maze.totalPellets / 2) sim.bonusGemActive = true
                    if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)

                    // On non-boss stages, clearing all pearls clears the stage!
                    if (pelletsLeft <= 0 && activeBoss == null) {
                        status = "STAGE_CLEAR"
                        ArcadeProgressStore.recordWin(ctx, "pacman", stage, score)
                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.VICTORY, volume = 0.90f)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }

                // Collect Royal Bonus Gem
                if (sim.bonusGemActive && !sim.bonusGemCollected && hypot(sim.pacX - 7f, sim.pacY - 10f) < 0.68f) {
                    sim.bonusGemCollected = true; sim.bonusGemActive = false
                    val gPts = 300 + stage * 8
                    score += gPts
                    sim.dashEnergy = 1.0f
                    if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_EAT_GHOST, volume = 0.85f, rate = 1.15f)
                    spawnPacSparks(7f, 10f, Color(0xFFFF52B5), 24)
                    addFloatingScore(7f, 10f, "+$gPts", Color(0xFFFF52B5))
                }

                // Collect Boss Breaker Relic (Supercharges Pac-Man to strike the Boss!)
                if (activeBoss != null && sim.bossRelicActive && hypot(sim.pacX - 7f, sim.pacY - 10f) < 0.72f) {
                    sim.bossRelicActive = false
                    sim.bossRelicRespawnSec = 6.5f
                    sim.frightenedTimer = 6.8f
                    sim.dashEnergy = 1.0f
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_POWER, volume = 0.90f, rate = 1.12f)
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    spawnPacSparks(7f, 10f, Color(0xFFFFD54F), 28)
                    addFloatingScore(7f, 10f, if (isEn) "SMASH BOSS!" else "הכה בבוס!", Color(0xFFFFD54F))
                }

                // Update Boss Entity AI, Telegraph Attacks & Collision!
                val boss = activeBoss
                if (boss != null && status == "PLAYING") {
                    if (boss.stunSec > 0f) {
                        boss.stunSec = (boss.stunSec - dt).coerceAtLeast(0f)
                    } else {
                        val bSpeed = (ghostBaseSpeed * (if (sim.frightenedTimer > 0f) 0.72f else 0.88f))
                        val bcx = boss.x.roundToInt(); val bcy = boss.y.roundToInt()
                        if (abs(boss.x - bcx) < 0.14f && abs(boss.y - bcy) < 0.14f) {
                            val bDirs = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
                            val valid = bDirs.filter { (dx, dy) -> !(dx == -boss.dirX && dy == -boss.dirY) && isWalkable(bcx + dx, bcy + dy, allowGhostGate = false) }
                            val choices = valid.ifEmpty { bDirs.filter { (dx, dy) -> isWalkable(bcx + dx, bcy + dy, allowGhostGate = false) } }
                            if (choices.isNotEmpty()) {
                                val chosen = if (sim.frightenedTimer > 0f) {
                                    choices.maxByOrNull { (dx, dy) -> hypot((bcx + dx - sim.pacX).toDouble(), (bcy + dy - sim.pacY).toDouble()) } ?: choices.first()
                                } else {
                                    choices.minByOrNull { (dx, dy) -> hypot((bcx + dx - sim.pacX).toDouble(), (bcy + dy - sim.pacY).toDouble()) } ?: choices.first()
                                }
                                if (chosen.first != boss.dirX || chosen.second != boss.dirY) { boss.x = bcx.toFloat(); boss.y = bcy.toFloat() }
                                boss.dirX = chosen.first; boss.dirY = chosen.second
                            }
                        }
                        boss.x += boss.dirX * bSpeed * dt; boss.y += boss.dirY * bSpeed * dt
                        if (boss.x < 1f) { boss.x = 1f; boss.dirX = 1 }
                        if (boss.x > PacMazeGenerator.COLS - 2f) { boss.x = PacMazeGenerator.COLS - 2f; boss.dirX = -1 }

                        // Boss Signature Attack Trigger!
                        if (sim.frightenedTimer <= 0f) {
                            boss.attackCooldownSec -= dt
                            if (boss.attackCooldownSec <= 0f) {
                                boss.attackCooldownSec = 4.6f
                                when (boss.bossType) {
                                    PacBossType.CRIMSON_OVERLORD -> {
                                        // Fires plasma bolt toward Pac-Man's direction
                                        val ang = atan2((sim.pacY - boss.y).toDouble(), (sim.pacX - boss.x).toDouble())
                                        bolts.add(PacProjectileBolt(boss.x, boss.y, (cos(ang) * 5.2).toFloat(), (sin(ang) * 5.2).toFloat(), Color(0xFFFF1744)))
                                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_DASH, volume = 0.65f, rate = 0.85f)
                                    }
                                    PacBossType.GLACIAL_LEVIATHAN -> {
                                        // Freezes 3 tiles around Pac-Man's path with ice crystal traps
                                        for (k in -1..1) {
                                            val hc = (sim.pacX.roundToInt() + sim.pacDirX * (2 + k)).coerceIn(1, PacMazeGenerator.COLS - 2)
                                            val hr = (sim.pacY.roundToInt() + sim.pacDirY * (2 + k)).coerceIn(1, PacMazeGenerator.ROWS - 2)
                                            if (!maze.walls[hr][hc]) hazards.add(PacFloorHazard(hc, hr, kind = 1, fuseSec = 0.7f, activeSec = 4.5f))
                                        }
                                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_POWER, volume = 0.55f, rate = 0.75f)
                                    }
                                    PacBossType.MAGMA_COLOSSUS -> {
                                        // Drops 3 telegraphed meteor lava craters
                                        repeat(3) {
                                            val mc = Random.nextInt(2, PacMazeGenerator.COLS - 2)
                                            val mr = Random.nextInt(2, PacMazeGenerator.ROWS - 2)
                                            if (!maze.walls[mr][mc] && hypot(mc - sim.pacX, mr - sim.pacY) > 1.5f) {
                                                hazards.add(PacFloorHazard(mc, mr, kind = 0, fuseSec = 1.25f, activeSec = 2.6f))
                                            }
                                        }
                                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_BOSS_ROAR, volume = 0.55f, rate = 1.15f)
                                    }
                                    PacBossType.PHANTOM_KING -> {
                                        // Teleports to opposite side of arena with shockwave
                                        spawnPacSparks(boss.x, boss.y, Color(0xFFE040FB), 18)
                                        boss.x = (PacMazeGenerator.COLS - 1 - boss.x.roundToInt()).coerceIn(2, PacMazeGenerator.COLS - 3).toFloat()
                                        boss.y = if (sim.pacY > 8f) 3f else 13f
                                        spawnPacSparks(boss.x, boss.y, Color(0xFFE040FB), 18)
                                        decoys.add(PacDecoyClone(7f, 5f, 1, 0, Color(0xFFE040FB), 4.0f))
                                    }
                                }
                            }
                        }
                    }

                    // Check Pac-Man vs Boss Collision!
                    if (hypot(boss.x - sim.pacX, boss.y - sim.pacY) < 0.88f) {
                        if (sim.frightenedTimer > 0f) {
                            boss.hp--
                            boss.stunSec = 2.4f
                            boss.x = 7f; boss.y = 4f
                            sim.frightenedTimer = 0f
                            val hitPts = 500 + stage * 20
                            score += hitPts
                            if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)
                            spawnPacSparks(boss.x, boss.y, Color(0xFFFFD54F), 36)
                            addFloatingScore(sim.pacX, sim.pacY, "-1 HP! +$hitPts", Color(0xFFFFD54F))
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_BOSS_ROAR, volume = 0.92f, rate = 1.25f)
                            scope.launch { shakeX.snapTo(-18f); shakeX.animateTo(18f, tween(45)); shakeX.animateTo(0f, spring(0.45f, 440f)) }

                            if (boss.hp <= 0) {
                                val bossBonus = 1500 + stage * 40
                                score += bossBonus
                                if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)
                                activeBoss = null
                                status = "STAGE_CLEAR"
                                ArcadeProgressStore.recordWin(ctx, "pacman", stage, score)
                                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.VICTORY, volume = 0.95f)
                            } else {
                                sim.bossRelicActive = true
                            }
                        } else if (boss.stunSec <= 0f) {
                            damagePacMan()
                        }
                    }
                }

                // Chrono Warden temporal speedup aura check
                val chronoBoostActive = ghosts.any { it.ghostType == PacGhostType.CHRONO_WARDEN && it.abilityActiveSec > 0f && it.eatenRespawnSec <= 0f }

                // Update 10 Ghost Classes & Their Signature Powers!
                val allDirs = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
                for (g in ghosts) {
                    if (g.releaseDelaySec > 0f) { g.releaseDelaySec = (g.releaseDelaySec - dt).coerceAtLeast(0f); continue }
                    if (g.eatenRespawnSec > 0f) {
                        g.eatenRespawnSec = (g.eatenRespawnSec - dt).coerceAtLeast(0f)
                        if (g.eatenRespawnSec <= 0f) { g.x = 7f; g.y = 5f }
                        continue
                    }
                    if (g.y in 6.0f..8.8f && g.x in 5.2f..8.8f) {
                        g.x += (7f - g.x) * (dt * 6f).coerceAtMost(1f)
                        g.y -= 3.2f * dt
                        if (g.y <= 5.1f) { g.y = 5f; g.x = 7f; g.dirX = if (g.id % 2 == 0) 1 else -1; g.dirY = 0 }
                        continue
                    }

                    if (sim.frightenedTimer <= 0f) {
                        if (g.abilityActiveSec > 0f) {
                            g.abilityActiveSec = (g.abilityActiveSec - dt).coerceAtLeast(0f)
                        } else {
                            g.abilityCooldownSec -= dt
                            if (g.abilityCooldownSec <= 0f) {
                                when (g.ghostType) {
                                    PacGhostType.SPRINTER -> {
                                        g.abilityActiveSec = 1.5f; g.abilityCooldownSec = 4.5f
                                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_DASH, volume = 0.42f)
                                        spawnPacSparks(g.x, g.y, Color(0xFFFFB74D), 8)
                                    }
                                    PacGhostType.PHANTOM -> {
                                        g.abilityActiveSec = 2.2f; g.abilityCooldownSec = 5.0f
                                        spawnPacSparks(g.x, g.y, Color(0xFFCE93D8), 8)
                                    }
                                    PacGhostType.MAGMA_BOMBER -> {
                                        g.abilityCooldownSec = 5.4f
                                        val hc = g.x.roundToInt().coerceIn(1, PacMazeGenerator.COLS - 2)
                                        val hr = g.y.roundToInt().coerceIn(1, PacMazeGenerator.ROWS - 2)
                                        if (!maze.walls[hr][hc] && hazards.size < 6) {
                                            hazards.add(PacFloorHazard(hc, hr, kind = 0, fuseSec = 1.1f, activeSec = 3.2f))
                                        }
                                    }
                                    PacGhostType.SHADOW_MIRAGE -> {
                                        g.abilityCooldownSec = 6.2f
                                        if (decoys.size < 3) {
                                            decoys.add(PacDecoyClone(g.x, g.y, -g.dirX, -g.dirY, g.ghostType.color, 4.5f))
                                            spawnPacSparks(g.x, g.y, omniBeatGlassSafeColor(Color(0xFF00E676)), 10)
                                        }
                                    }
                                    PacGhostType.CHRONO_WARDEN -> {
                                        g.abilityActiveSec = 2.0f; g.abilityCooldownSec = 6.0f
                                        spawnPacSparks(g.x, g.y, Color(0xFFE040FB), 14)
                                    }
                                    else -> { g.abilityCooldownSec = 99f }
                                }
                            }
                        }
                    } else {
                        g.abilityActiveSec = 0f
                    }

                    val speedMult = when {
                        sim.frightenedTimer > 0f -> 0.60f
                        g.ghostType == PacGhostType.SPRINTER && g.abilityActiveSec > 0f -> 1.75f
                        g.ghostType == PacGhostType.PHANTOM && g.abilityActiveSec > 0f -> 1.25f
                        g.ghostType == PacGhostType.FROST_WARDEN -> 0.92f
                        chronoBoostActive -> 1.24f
                        else -> 0.95f + g.id * 0.03f
                    }
                    val gSpeed = ghostBaseSpeed * speedMult

                    val gcx = g.x.roundToInt(); val gcy = g.y.roundToInt()
                    val gCenter = abs(g.x - gcx) < 0.14f && abs(g.y - gcy) < 0.14f
                    if (gCenter) {
                        val valid = allDirs.filter { (dx, dy) -> !(dx == -g.dirX && dy == -g.dirY) && isWalkable(gcx + dx, gcy + dy, allowGhostGate = false) }
                        val choices = valid.ifEmpty { allDirs.filter { (dx, dy) -> isWalkable(gcx + dx, gcy + dy, allowGhostGate = false) } }
                        if (choices.isNotEmpty()) {
                            val chaseChance = (0.56f + stageFactor * 0.34f).coerceAtMost(0.92f)
                            val chosen = if (sim.frightenedTimer > 0f) {
                                choices.maxByOrNull { (dx, dy) -> hypot((gcx + dx - sim.pacX).toDouble(), (gcy + dy - sim.pacY).toDouble()) } ?: choices.first()
                            } else if (Random.nextFloat() < chaseChance) {
                                val (tx, ty) = when (g.ghostType) {
                                    PacGhostType.AMBUSHER -> (sim.pacX + sim.pacDirX * 3.5f) to (sim.pacY + sim.pacDirY * 3.5f)
                                    PacGhostType.FLANKER -> (sim.pacX - sim.pacDirY * 2.5f) to (sim.pacY + sim.pacDirX * 2.5f)
                                    else -> sim.pacX to sim.pacY
                                }
                                choices.minByOrNull { (dx, dy) -> hypot((gcx + dx - tx).toDouble(), (gcy + dy - ty).toDouble()) } ?: choices.first()
                            } else {
                                choices[Random.nextInt(choices.size)]
                            }
                            if (chosen.first != g.dirX || chosen.second != g.dirY) { g.x = gcx.toFloat(); g.y = gcy.toFloat() }
                            g.dirX = chosen.first; g.dirY = chosen.second
                        }
                    }
                    g.x += g.dirX * gSpeed * dt; g.y += g.dirY * gSpeed * dt
                    if (g.x < -0.45f) g.x = PacMazeGenerator.COLS - 0.55f
                    if (g.x > PacMazeGenerator.COLS - 0.55f) g.x = -0.45f

                    if (hypot(g.x - sim.pacX, g.y - sim.pacY) < 0.62f) {
                        if (sim.frightenedTimer > 0f) {
                            sim.ghostEatCombo++
                            val pts = 200 * (1 shl (sim.ghostEatCombo - 1).coerceAtMost(3))
                            score += pts
                            sim.dashEnergy = (sim.dashEnergy + 0.25f).coerceAtMost(1.0f)
                            if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)
                            spawnPacSparks(g.x, g.y, Color(0xFF38E8FF), 26)
                            addFloatingScore(g.x, g.y, "+$pts", Color(0xFF38E8FF))
                            g.eatenRespawnSec = 3.2f
                            g.x = 7f; g.y = 7.5f
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_EAT_GHOST, volume = 0.90f)
                        } else if (sim.dashActiveSec <= 0f) {
                            damagePacMan()
                            break
                        }
                    }
                }

                // Update Floor Hazards (Lava Mines & Ice Crystals)
                val hzIt = hazards.iterator()
                while (hzIt.hasNext()) {
                    val hz = hzIt.next()
                    if (hz.fuseSec > 0f) {
                        hz.fuseSec = (hz.fuseSec - dt).coerceAtLeast(0f)
                    } else {
                        hz.activeSec -= dt
                        if (hz.kind == 0 && sim.dashActiveSec <= 0f && hypot(hz.col - sim.pacX, hz.row - sim.pacY) < 0.65f) {
                            hzIt.remove()
                            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_HAZARD_BLAST, volume = 0.85f)
                            damagePacMan()
                            break
                        }
                        if (hz.activeSec <= 0f) hzIt.remove()
                    }
                }

                // Update Shadow Mirage Decoy Clones
                val dcIt = decoys.iterator()
                while (dcIt.hasNext()) {
                    val dc = dcIt.next()
                    dc.lifeSec -= dt
                    val dcx = dc.x.roundToInt(); val dcy = dc.y.roundToInt()
                    if (!isWalkable(dcx + dc.dirX, dcy + dc.dirY, false)) {
                        dc.dirX = -dc.dirX; dc.dirY = -dc.dirY
                    }
                    dc.x += dc.dirX * ghostBaseSpeed * 0.9f * dt
                    dc.y += dc.dirY * ghostBaseSpeed * 0.9f * dt
                    if (dc.lifeSec <= 0f) dcIt.remove()
                }

                // Update Boss Plasma Bolts
                val blIt = bolts.iterator()
                while (blIt.hasNext()) {
                    val b = blIt.next()
                    b.x += b.vx * dt; b.y += b.vy * dt; b.lifeSec -= dt
                    if (b.x < 0.5f || b.x > PacMazeGenerator.COLS - 1.5f || b.y < 0.5f || b.y > PacMazeGenerator.ROWS - 1.5f || b.lifeSec <= 0f) {
                        blIt.remove()
                    } else if (sim.dashActiveSec <= 0f && hypot(b.x - sim.pacX, b.y - sim.pacY) < 0.52f) {
                        blIt.remove()
                        damagePacMan()
                        break
                    }
                }

                val dtIt = dashTrails.iterator()
                while (dtIt.hasNext()) {
                    val tr = dtIt.next()
                    val nl = tr.third - dt * 3.8f
                    if (nl <= 0f) dtIt.remove() else dashTrails[dashTrails.indexOf(tr)] = Triple(tr.first, tr.second, nl)
                }

                val fsIt = floatingScores.iterator(); while (fsIt.hasNext()) { val fs = fsIt.next(); fs.progress += dt * 1.15f; if (fs.progress >= 1f) fsIt.remove() }
                val sIt = sparks.iterator(); while (sIt.hasNext()) { val p = sIt.next(); p.x += p.vx * dt; p.y += p.vy * dt; p.life -= dt * 2.4f; if (p.life <= 0f) sIt.remove() }
                val rIt = ripples.iterator(); while (rIt.hasNext()) { val r = rIt.next(); r.progress += dt * 3.2f; if (r.progress >= 1f) rIt.remove() }
                val newDashPct = (sim.dashEnergy * 100f).roundToInt().coerceIn(0, 100)
                if (newDashPct != dashPercentUi) dashPercentUi = newDashPct
                frameTick = nowNs
            }
        }
    }

    val activeRoster = remember(stage) { ghostRosterForStage(stage) }
    val unlockedCount = remember(stage) { PacGhostType.entries.count { it.unlockStage <= stage } }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(biome.bgTop, biome.bgBottom)))
                .statusBarsPadding()
                .navigationBarsPadding()
                .graphicsLayer { translationX = shakeX.value }
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Bar: Close + Locked Stage Pill + Bestiary Roster Button + Sound
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.48f))) {
                        Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    LockedStagePill(stage = stage, accent = Color(0xFFFFD54F), isEn = isEn)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFFC084FC).copy(alpha = 0.22f))
                                .border(1.dp, Color(0xFFC084FC).copy(alpha = 0.60f), RoundedCornerShape(50))
                                .clickable { showBestiary = true }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = if (isEn) "Ghosts $unlockedCount/10" else "רוחות $unlockedCount/10",
                                color = Color(0xFFE9D5FF),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                        IconButton(onClick = { sfxOn = !sfxOn; ArcadeOfflineSoundBank.enabled = sfxOn }, modifier = Modifier.size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.48f))) {
                            Icon(if (sfxOn) Icons.Rounded.VolumeUp else Icons.Rounded.DoNotDisturbOn, null, tint = if (sfxOn) Color(0xFFFFD54F) else SpotifySubtle, modifier = Modifier.size(17.dp))
                        }
                    }
                }

                // Boss Health Bar OR Score + Combo + Active Ghosts Strip
                val curBoss = activeBoss
                if (curBoss != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(curBoss.bossType.primaryColor.copy(alpha = 0.18f))
                            .border(1.dp, curBoss.bossType.accentColor.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("BOSS: ${curBoss.bossType.title(isEn)}", color = curBoss.bossType.accentColor, fontSize = 12.sp, fontWeight = FontWeight.Black)
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                repeat(3) { i -> Icon(if (i < lives) Icons.Rounded.Favorite else Icons.Rounded.HeartBroken, null, tint = if (i < lives) Color(0xFFFF4D6D) else Color.White.copy(alpha = 0.22f), modifier = Modifier.size(15.dp)) }
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(modifier = Modifier.weight(1f).height(8.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f))) {
                                val hpFrac = (curBoss.hp.toFloat() / curBoss.maxHp.toFloat()).coerceIn(0f, 1f)
                                Box(modifier = Modifier.fillMaxWidth(hpFrac).fillMaxHeight().background(Brush.horizontalGradient(listOf(curBoss.bossType.primaryColor, curBoss.bossType.accentColor))))
                            }
                            Text("${curBoss.hp}/${curBoss.maxHp} HP", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("$score", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)
                                if (pearlCombo >= 2) {
                                    Box(modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFFF9800).copy(alpha = 0.25f)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                        Text("×$pearlCombo", color = Color(0xFFFFD54F), fontSize = 10.sp, fontWeight = FontWeight.Black)
                                    }
                                }
                            }
                            Text("${biome.name(isEn)} • ${if (isEn) "Left" else "נותרו"}: $pelletsLeft", color = biome.wallHighlight, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            activeRoster.forEach { gt ->
                                Row(
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(gt.color.copy(alpha = 0.18f)).border(1.dp, gt.color.copy(alpha = 0.55f), RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Box(Modifier.size(7.dp).clip(CircleShape).background(gt.color))
                                    Text(gt.label(isEn), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            repeat(3) { i ->
                                Icon(if (i < lives) Icons.Rounded.Favorite else Icons.Rounded.HeartBroken, null, tint = if (i < lives) Color(0xFFFF4D6D) else Color.White.copy(alpha = 0.22f), modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                // Unlock / Boss Toast Banner
                unlockToastText?.let { toast ->
                    Text(
                        text = toast,
                        color = Color(0xFFFFE082),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 1.dp)
                    )
                }

                // Architectural 3D Temple Labyrinth Canvas
                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp)) {
                    var dragAccumX by remember { mutableFloatStateOf(0f) }
                    var dragAccumY by remember { mutableFloatStateOf(0f) }
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { boardW = it.width.toFloat().coerceAtLeast(1f); boardH = it.height.toFloat().coerceAtLeast(1f) }
                            .pointerInput(Unit) {
                                detectTapGestures(onDoubleTap = { triggerPhaseDash() })
                            }
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { dragAccumX = 0f; dragAccumY = 0f },
                                    onDrag = { _, dragAmount ->
                                        dragAccumX += dragAmount.x; dragAccumY += dragAmount.y
                                        if (hypot(dragAccumX, dragAccumY) > 20f) {
                                            if (abs(dragAccumX) > abs(dragAccumY)) steer(if (dragAccumX > 0f) 1 else -1, 0)
                                            else steer(0, if (dragAccumY > 0f) 1 else -1)
                                            dragAccumX = 0f; dragAccumY = 0f
                                        }
                                    }
                                )
                            }
                    ) {
                        @Suppress("UNUSED_VARIABLE") val tick = frameTick
                        withTransform({
                            val z = 1f + sim.zoomPunch
                            if (z > 1.0005f) scale(z, z, Offset(size.width * 0.5f, size.height * 0.5f))
                            if (sim.shakeX != 0f || sim.shakeY != 0f) translate(sim.shakeX, sim.shakeY)
                        }) {
                        val cell = min(size.width / PacMazeGenerator.COLS, size.height / PacMazeGenerator.ROWS)
                        val ox = (size.width - cell * PacMazeGenerator.COLS) * 0.5f
                        val oy = (size.height - cell * PacMazeGenerator.ROWS) * 0.5f
                        val ppx = ox + (sim.pacX + 0.5f) * cell
                        val ppy = oy + (sim.pacY + 0.5f) * cell

                        // 1. Carved Stone Temple Floor with Diagonal Checkered Marble Tiles
                        drawRoundRect(
                            brush = Brush.verticalGradient(listOf(Color(0xFF0A0F1D), Color(0xFF050812))),
                            topLeft = Offset(ox, oy),
                            size = Size(cell * PacMazeGenerator.COLS, cell * PacMazeGenerator.ROWS),
                            cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
                        )
                        for (r in 1 until PacMazeGenerator.ROWS - 1) for (c in 1 until PacMazeGenerator.COLS - 1) {
                            if (!maze.walls[r][c] && (r + c) % 2 == 0) {
                                drawRect(Color.White.copy(alpha = 0.022f), Offset(ox + c * cell, oy + r * cell), Size(cell, cell))
                            }
                        }

                        // Warp Tunnel Swirling Portals (Row 8 Left & Right!)
                        val portalPulse = 0.75f + 0.25f * sin(sim.elapsedSec * 6f)
                        for (pxPortal in floatArrayOf(ox + 0.5f * cell, ox + (PacMazeGenerator.COLS - 0.5f) * cell)) {
                            val pyPortal = oy + 8.5f * cell
                            drawCircle(Brush.radialGradient(listOf(Color(0xFF38E8FF).copy(alpha = 0.55f * portalPulse), Color.Transparent), Offset(pxPortal, pyPortal), cell * 0.65f), cell * 0.65f, Offset(pxPortal, pyPortal))
                            drawCircle(Color(0xFF38E8FF), cell * 0.34f * portalPulse, Offset(pxPortal, pyPortal), style = Stroke(2.dp.toPx()))
                        }

                        // Golden Speed Boost Pads
                        for (r in 1 until PacMazeGenerator.ROWS - 1) for (c in 1 until PacMazeGenerator.COLS - 1) {
                            val pDir = maze.boostPads[r][c]
                            if (pDir == 0) continue
                            val bx = ox + (c + 0.5f) * cell; val by = oy + (r + 0.5f) * cell
                            val rot = when (pDir) { 1 -> 0f; 2 -> 180f; 3 -> 270f; else -> 90f }
                            rotate(degrees = rot, pivot = Offset(bx, by)) {
                                val chev = Path().apply {
                                    moveTo(bx - cell * 0.22f, by - cell * 0.22f); lineTo(bx + cell * 0.22f, by); lineTo(bx - cell * 0.22f, by + cell * 0.22f)
                                }
                                drawPath(chev, Color(0xFFFFD54F).copy(alpha = 0.85f), style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round))
                            }
                        }

                        // Dynamic Directional Spotlight Cone in front of Pac-Man
                        val baseAngle = sim.smoothPacAngle
                        drawArc(
                            brush = Brush.radialGradient(listOf((if (sim.dashActiveSec > 0f) Color(0xFF38E8FF) else Color(0xFFFFE082)).copy(alpha = 0.25f), Color.Transparent), Offset(ppx, ppy), cell * 3.8f),
                            startAngle = baseAngle - 34f, sweepAngle = 68f, useCenter = true,
                            topLeft = Offset(ppx - cell * 3.8f, ppy - cell * 3.8f), size = Size(cell * 7.6f, cell * 7.6f)
                        )

                        fun isWallAt(r: Int, c: Int): Boolean =
                            r in 0 until PacMazeGenerator.ROWS && c in 0 until PacMazeGenerator.COLS && maze.walls[r][c]

                        // 2. Sculpted 3D Architectural Temple Walls
                        for (r in 0 until PacMazeGenerator.ROWS) for (c in 0 until PacMazeGenerator.COLS) {
                            if (!maze.walls[r][c]) continue
                            drawRect(Color.Black.copy(alpha = 0.60f), Offset(ox + c * cell + cell * 0.14f, oy + r * cell + cell * 0.18f), Size(cell + 0.5f, cell + 0.5f))
                        }
                        val inset = cell * 0.11f
                        for (r in 0 until PacMazeGenerator.ROWS) for (c in 0 until PacMazeGenerator.COLS) {
                            if (!maze.walls[r][c]) continue
                            val nUp = isWallAt(r - 1, c); val nDown = isWallAt(r + 1, c)
                            val nLeft = isWallAt(r, c - 1); val nRight = isWallAt(r, c + 1)
                            val leftX = ox + c * cell + (if (nLeft) 0f else inset)
                            val rightX = ox + (c + 1) * cell - (if (nRight) 0f else inset)
                            val topY = oy + r * cell + (if (nUp) 0f else inset)
                            val botY = oy + (r + 1) * cell - (if (nDown) 0f else inset)
                            val rw = (rightX - leftX).coerceAtLeast(2f); val rh = (botY - topY).coerceAtLeast(2f)

                            drawRect(Brush.linearGradient(listOf(lerp(biome.wallBody, biome.wallHighlight, 0.30f), biome.wallBody, biome.wallShadow), Offset(leftX, topY), Offset(rightX, botY)), Offset(leftX, topY), Size(rw, rh))
                            val midX = ox + (c + 0.5f) * cell; val midY = oy + (r + 0.5f) * cell
                            val conduitPulse = 0.36f + 0.36f * sin(sim.elapsedSec * 3.8f - (r + c) * 0.45f)
                            val conduitCol = biome.wallPiping.copy(alpha = conduitPulse); val cw = 2.dp.toPx()
                            if (nUp) drawLine(conduitCol, Offset(midX, midY), Offset(midX, oy + r * cell), cw)
                            if (nDown) drawLine(conduitCol, Offset(midX, midY), Offset(midX, oy + (r + 1) * cell), cw)
                            if (nLeft) drawLine(conduitCol, Offset(midX, midY), Offset(ox + c * cell, midY), cw)
                            if (nRight) drawLine(conduitCol, Offset(midX, midY), Offset(ox + (c + 1) * cell, midY), cw)
                            if (!nUp && !nDown && !nLeft && !nRight) drawCircle(biome.wallHighlight, cell * 0.14f, Offset(midX, midY))

                            val bevelW = (cell * 0.11f).coerceAtLeast(1.8f)
                            if (!nUp) drawLine(biome.wallHighlight.copy(alpha = 0.88f), Offset(leftX, topY + bevelW * 0.5f), Offset(rightX, topY + bevelW * 0.5f), bevelW)
                            if (!nLeft) drawLine(biome.wallHighlight.copy(alpha = 0.68f), Offset(leftX + bevelW * 0.5f, topY), Offset(leftX + bevelW * 0.5f, botY), bevelW)
                            if (!nDown) drawLine(biome.wallShadow.copy(alpha = 0.95f), Offset(leftX, botY - bevelW * 0.5f), Offset(rightX, botY - bevelW * 0.5f), bevelW)
                            if (!nRight) drawLine(biome.wallShadow.copy(alpha = 0.90f), Offset(rightX - bevelW * 0.5f, topY), Offset(rightX - bevelW * 0.5f, botY), bevelW)
                        }

                        drawLine(Color(0xFFFF52B5).copy(alpha = 0.94f), Offset(ox + 7f * cell + 2f, oy + 6.5f * cell), Offset(ox + 8f * cell - 2f, oy + 6.5f * cell), 3.2.dp.toPx(), StrokeCap.Round)

                        // 3. Floor Hazards (Lava Mines & Ice Traps)
                        for (hz in hazards) {
                            val hx = ox + (hz.col + 0.5f) * cell; val hy = oy + (hz.row + 0.5f) * cell
                            val col = if (hz.kind == 0) Color(0xFFFF5722) else Color(0xFF00E5FF)
                            if (hz.fuseSec > 0f) {
                                drawCircle(col.copy(alpha = 0.30f), cell * 0.44f, Offset(hx, hy))
                                drawCircle(col, cell * 0.44f, Offset(hx, hy), style = Stroke(1.5.dp.toPx()))
                            } else {
                                drawCircle(Brush.radialGradient(listOf(Color.White, col, Color.Transparent), Offset(hx, hy), cell * 0.48f), cell * 0.48f, Offset(hx, hy))
                            }
                        }

                        // 4. Pearls, Power Crystals, Bonus Gem & Boss Breaker Relic
                        val orbPulse = 0.84f + 0.22f * sin(sim.elapsedSec * 7.2f)
                        for (r in 0 until PacMazeGenerator.ROWS) for (c in 0 until PacMazeGenerator.COLS) {
                            val pv = maze.pellets[r][c]
                            if (pv == 0) continue
                            val px = ox + (c + 0.5f) * cell; val py = oy + (r + 0.5f) * cell
                            if (pv == 1) {
                                val pr = cell * 0.145f
                                drawCircle(Color.Black.copy(alpha = 0.45f), pr, Offset(px + 1.2f, py + 1.6f))
                                drawCircle(Brush.radialGradient(listOf(Color(0xFFFFFDE7), Color(0xFFFFCA28), Color(0xFFB26A00)), Offset(px - pr * 0.35f, py - pr * 0.35f), pr * 1.4f), pr, Offset(px, py))
                            } else {
                                val cr = cell * 0.34f * orbPulse
                                drawCircle(Brush.radialGradient(listOf(Color(0xFF38E8FF).copy(alpha = 0.45f), Color.Transparent), Offset(px, py), cell * 0.85f * orbPulse), cell * 0.85f * orbPulse, Offset(px, py))
                                val crystal = Path().apply { moveTo(px, py - cr); lineTo(px + cr * 0.85f, py); lineTo(px, py + cr); lineTo(px - cr * 0.85f, py); close() }
                                drawPath(crystal, Brush.linearGradient(listOf(Color.White, Color(0xFF40C4FF), Color(0xFF006064)), Offset(px - cr, py - cr), Offset(px + cr, py + cr)))
                                drawPath(crystal, Color.White.copy(alpha = 0.90f), style = Stroke(1.3.dp.toPx()))
                            }
                        }

                        if (sim.bonusGemActive && !sim.bonusGemCollected) {
                            val gx = ox + 7.5f * cell; val gy = oy + 10.5f * cell + sin(sim.elapsedSec * 5.5f) * 2.5f; val gr = cell * 0.38f
                            drawCircle(Color(0xFFFF52B5).copy(alpha = 0.32f), gr * 1.8f, Offset(gx, gy))
                            val gem = Path().apply { moveTo(gx, gy - gr); lineTo(gx + gr, gy); lineTo(gx, gy + gr); lineTo(gx - gr, gy); close() }
                            drawPath(gem, Brush.linearGradient(listOf(Color(0xFFFFD1E8), Color(0xFFE91E63), Color(0xFF6A0036)), Offset(gx - gr, gy - gr), Offset(gx + gr, gy + gr)))
                            drawPath(gem, Color.White.copy(alpha = 0.9f), style = Stroke(1.4.dp.toPx()))
                        }

                        if (activeBoss != null && sim.bossRelicActive) {
                            val rx = ox + 7.5f * cell; val ry = oy + 10.5f * cell + sin(sim.elapsedSec * 6.5f) * 3f; val rr = cell * 0.42f * orbPulse
                            drawCircle(Brush.radialGradient(listOf(Color(0xFFFFD54F).copy(alpha = 0.55f), Color.Transparent), Offset(rx, ry), rr * 2.1f), rr * 2.1f, Offset(rx, ry))
                            val star = Path().apply { moveTo(rx, ry - rr); lineTo(rx + rr * 0.85f, ry); lineTo(rx, ry + rr); lineTo(rx - rr * 0.85f, ry); close() }
                            drawPath(star, Brush.radialGradient(listOf(Color.White, Color(0xFFFFD54F), Color(0xFFFF6F00)), Offset(rx, ry), rr))
                            drawPath(star, Color.White, style = Stroke(1.6.dp.toPx()))
                        }

                        // 5. Phase Dash Afterimages + 3D Glossy Pac-Man
                        val pacR = cell * 0.45f
                        for ((tx, ty, tl) in dashTrails) {
                            drawCircle(Color(0xFF38E8FF).copy(alpha = tl.coerceIn(0f, 1f) * 0.38f), pacR * 0.92f, Offset(ox + (tx + 0.5f) * cell, oy + (ty + 0.5f) * cell))
                        }
                        val mouthDeg = 6f + 33f * abs(sin(sim.elapsedSec * 14f))
                        drawOval(Color.Black.copy(alpha = 0.50f), Offset(ppx - pacR * 0.85f, ppy + pacR * 0.55f), Size(pacR * 1.7f, pacR * 0.55f))
                        if (sim.dashActiveSec > 0f) {
                            drawCircle(Color(0xFF38E8FF).copy(alpha = 0.42f), pacR * 1.45f, Offset(ppx, ppy))
                        }
                        drawArc(
                            brush = Brush.radialGradient(0f to Color(0xFFFFF9C4), 0.42f to (if (sim.dashActiveSec > 0f) Color(0xFF38E8FF) else Color(0xFFFFCA28)), 0.82f to Color(0xFFEF6C00), 1f to Color(0xFF8C3B00), center = Offset(ppx - pacR * 0.30f, ppy - pacR * 0.32f), radius = pacR * 1.35f),
                            startAngle = baseAngle + mouthDeg, sweepAngle = 360f - mouthDeg * 2f, useCenter = true,
                            topLeft = Offset(ppx - pacR, ppy - pacR), size = Size(pacR * 2f, pacR * 2f)
                        )
                        val eyeAngleRad = ((baseAngle - 52f) * PI / 180.0)
                        val eyeX = ppx + (cos(eyeAngleRad) * pacR * 0.44f).toFloat(); val eyeY = ppy + (sin(eyeAngleRad) * pacR * 0.44f).toFloat()
                        drawCircle(Color(0xFF1A1205), pacR * 0.14f, Offset(eyeX, eyeY))
                        drawCircle(Color.White.copy(alpha = 0.85f), pacR * 0.05f, Offset(eyeX - pacR * 0.04f, eyeY - pacR * 0.04f))

                        // 6. Helper lambda to render any 3D Ghost Archetype (plus Mirage Decoys!)
                        fun draw3DGhostSprite(gx: Float, gy: Float, gr: Float, gType: PacGhostType, dirX: Int, dirY: Int, idSeed: Int, alphaMult: Float, activeAbility: Boolean) {
                            val isFright = sim.frightenedTimer > 0f
                            val flashWhite = isFright && sim.frightenedTimer < 2.0f && (sin(sim.elapsedSec * 22f) > 0f)
                            val coreCol = when { flashWhite -> Color(0xFFE3F2FD); isFright -> Color(0xFF1E88E5); else -> gType.color }
                            val darkCol = lerp(coreCol, Color(0xFF060812), 0.52f)
                            val hiCol = lerp(coreCol, Color.White, 0.58f)

                            if (!isFright && gType == PacGhostType.FROST_WARDEN) {
                                val frostR = cell * 2.25f
                                drawCircle(Brush.radialGradient(listOf(Color(0xFF80CBC4).copy(alpha = 0.18f), Color.Transparent), Offset(gx, gy), frostR), frostR, Offset(gx, gy))
                                drawCircle(Color(0xFF80CBC4).copy(alpha = 0.36f), frostR, Offset(gx, gy), style = Stroke(1.2.dp.toPx()))
                            }
                            if (!isFright && gType == PacGhostType.STORM_MAGNET) {
                                val distToPac = hypot(gx - ppx, gy - ppy)
                                if (distToPac < cell * 3.3f) {
                                    drawLine(Color(0xFF82B1FF).copy(alpha = 0.55f), Offset(gx, gy), Offset(ppx, ppy), 1.6.dp.toPx(), StrokeCap.Round)
                                }
                            }
                            if (!isFright && gType == PacGhostType.SPRINTER && activeAbility) {
                                for (st in -1..1) {
                                    drawLine(Color(0xFFFFE082).copy(alpha = 0.80f), Offset(gx - dirX * gr * 0.8f + dirY * st * gr * 0.4f, gy - dirY * gr * 0.8f + dirX * st * gr * 0.4f), Offset(gx - dirX * gr * 2.1f + dirY * st * gr * 0.4f, gy - dirY * gr * 2.1f + dirX * st * gr * 0.4f), 2.dp.toPx(), StrokeCap.Round)
                                }
                            }

                            drawOval(Color.Black.copy(alpha = 0.42f * alphaMult), Offset(gx - gr * 0.75f, gy + gr * 0.68f), Size(gr * 1.5f, gr * 0.45f))
                            drawCircle(coreCol.copy(alpha = 0.22f * alphaMult), gr * 1.42f, Offset(gx, gy))

                            val gp = Path().apply {
                                moveTo(gx - gr, gy + gr * 0.82f); lineTo(gx - gr, gy - gr * 0.12f)
                                quadraticTo(gx - gr, gy - gr, gx, gy - gr); quadraticTo(gx + gr, gy - gr, gx + gr, gy - gr * 0.12f)
                                lineTo(gx + gr, gy + gr * 0.82f)
                                val wave = sin(sim.elapsedSec * 12f + idSeed) * gr * 0.14f
                                lineTo(gx + gr * 0.52f, gy + gr * 0.54f + wave); lineTo(gx, gy + gr * 0.86f - wave); lineTo(gx - gr * 0.52f, gy + gr * 0.54f + wave); close()
                            }
                            drawPath(gp, Brush.radialGradient(listOf(hiCol.copy(alpha = alphaMult), coreCol.copy(alpha = alphaMult), darkCol.copy(alpha = alphaMult)), Offset(gx - gr * 0.30f, gy - gr * 0.42f), gr * 1.55f))

                            if (!isFright) {
                                when (gType) {
                                    PacGhostType.SPRINTER -> {
                                        val finL = Path().apply { moveTo(gx - gr * 0.9f, gy - gr * 0.2f); lineTo(gx - gr * 1.35f, gy - gr * 0.65f); lineTo(gx - gr * 0.7f, gy - gr * 0.55f); close() }
                                        val finR = Path().apply { moveTo(gx + gr * 0.9f, gy - gr * 0.2f); lineTo(gx + gr * 1.35f, gy - gr * 0.65f); lineTo(gx + gr * 0.7f, gy - gr * 0.55f); close() }
                                        drawPath(finL, Color(0xFFFFD54F)); drawPath(finR, Color(0xFFFFD54F))
                                    }
                                    PacGhostType.PHANTOM -> {
                                        val hornL = Path().apply { moveTo(gx - gr * 0.55f, gy - gr * 0.82f); lineTo(gx - gr * 0.72f, gy - gr * 1.30f); lineTo(gx - gr * 0.22f, gy - gr * 0.92f); close() }
                                        val hornR = Path().apply { moveTo(gx + gr * 0.55f, gy - gr * 0.82f); lineTo(gx + gr * 0.72f, gy - gr * 1.30f); lineTo(gx + gr * 0.22f, gy - gr * 0.92f); close() }
                                        drawPath(hornL, Color(0xFFE1BEE7).copy(alpha = alphaMult)); drawPath(hornR, Color(0xFFE1BEE7).copy(alpha = alphaMult))
                                    }
                                    PacGhostType.FROST_WARDEN -> {
                                        val crown = Path().apply { moveTo(gx - gr * 0.55f, gy - gr * 0.85f); lineTo(gx - gr * 0.45f, gy - gr * 1.28f); lineTo(gx - gr * 0.18f, gy - gr * 0.98f); lineTo(gx, gy - gr * 1.38f); lineTo(gx + gr * 0.18f, gy - gr * 0.98f); lineTo(gx + gr * 0.45f, gy - gr * 1.28f); lineTo(gx + gr * 0.55f, gy - gr * 0.85f); close() }
                                        drawPath(crown, Color(0xFF80CBC4))
                                    }
                                    PacGhostType.MAGMA_BOMBER -> {
                                        drawCircle(Color(0xFFFFD54F), gr * 0.24f, Offset(gx, gy - gr * 0.92f))
                                    }
                                    PacGhostType.CHRONO_WARDEN -> {
                                        drawCircle(Color(0xFFFFD54F), gr * 1.12f, Offset(gx, gy), style = Stroke(1.5.dp.toPx()))
                                    }
                                    else -> Unit
                                }
                            }

                            val eyeOx = dirX * gr * 0.11f; val eyeOy = dirY * gr * 0.11f
                            for (side in floatArrayOf(-0.30f, 0.30f)) {
                                val ex = gx + gr * side; val ey = gy - gr * 0.18f
                                drawCircle(Color(0xFFCFD8DC).copy(alpha = max(0.45f, alphaMult)), gr * 0.23f, Offset(ex, ey))
                                drawCircle(Color.White.copy(alpha = max(0.55f, alphaMult)), gr * 0.20f, Offset(ex - 0.8f, ey - 0.8f))
                                drawCircle(if (isFright) Color(0xFFFF1744) else Color(0xFF0D1B3E), gr * 0.11f, Offset(ex + eyeOx, ey + eyeOy))
                            }
                        }

                        for (dc in decoys) {
                            draw3DGhostSprite(ox + (dc.x + 0.5f) * cell, oy + (dc.y + 0.5f) * cell, cell * 0.42f, PacGhostType.SHADOW_MIRAGE, dc.dirX, dc.dirY, 99, 0.42f, false)
                        }
                        for (g in ghosts) {
                            if (g.eatenRespawnSec > 0f) continue
                            val isStealth = (sim.frightenedTimer <= 0f && g.ghostType == PacGhostType.PHANTOM && g.abilityActiveSec > 0f)
                            val gHover = sin(sim.elapsedSec * 6.2f + g.id * 1.4f) * cell * 0.07f
                            draw3DGhostSprite(ox + (g.x + 0.5f) * cell, oy + (g.y + 0.5f) * cell + gHover, cell * 0.44f, g.ghostType, g.dirX, g.dirY, g.id, if (isStealth) 0.22f else 1.0f, g.abilityActiveSec > 0f)
                        }

                        // 7. Render COLOSSAL 3D TEMPLE BOSS (When Active!)
                        activeBoss?.let { b ->
                            val bx = ox + (b.x + 0.5f) * cell; val by = oy + (b.y + 0.5f) * cell + sin(sim.elapsedSec * 4.5f) * cell * 0.09f
                            val br = cell * 0.74f
                            val vuln = sim.frightenedTimer > 0f
                            val bCore = if (vuln) Color(0xFF1E88E5) else b.bossType.primaryColor
                            val bAcc = if (vuln) Color(0xFF80D8FF) else b.bossType.accentColor

                            drawCircle(Brush.radialGradient(listOf(bCore.copy(alpha = 0.36f), Color.Transparent), Offset(bx, by), br * 1.75f), br * 1.75f, Offset(bx, by))
                            val bp = Path().apply {
                                moveTo(bx - br, by + br * 0.85f); lineTo(bx - br, by - br * 0.15f)
                                quadraticTo(bx - br, by - br, bx, by - br); quadraticTo(bx + br, by - br, bx + br, by - br * 0.15f)
                                lineTo(bx + br, by + br * 0.85f)
                                val wv = sin(sim.elapsedSec * 10f) * br * 0.14f
                                lineTo(bx + br * 0.5f, by + br * 0.55f + wv); lineTo(bx, by + br * 0.88f - wv); lineTo(bx - br * 0.5f, by + br * 0.55f + wv); close()
                            }
                            drawPath(bp, Brush.radialGradient(listOf(lerp(bCore, Color.White, 0.45f), bCore, Color(0xFF0A0410)), Offset(bx - br * 0.3f, by - br * 0.4f), br * 1.6f))
                            drawPath(bp, bAcc, style = Stroke(2.2.dp.toPx()))

                            // Royal 3-Horn Boss Crown
                            val crown = Path().apply {
                                moveTo(bx - br * 0.75f, by - br * 0.72f); lineTo(bx - br * 0.90f, by - br * 1.38f); lineTo(bx - br * 0.30f, by - br * 0.92f)
                                lineTo(bx, by - br * 1.52f); lineTo(bx + br * 0.30f, by - br * 0.92f); lineTo(bx + br * 0.90f, by - br * 1.38f); lineTo(bx + br * 0.75f, by - br * 0.72f); close()
                            }
                            drawPath(crown, bAcc)

                            // Glowing Boss Visor Eyes
                            for (side in floatArrayOf(-0.32f, 0.32f)) {
                                drawCircle(Color.White, br * 0.22f, Offset(bx + br * side, by - br * 0.18f))
                                drawCircle(if (vuln) Color(0xFFFF1744) else bAcc, br * 0.12f, Offset(bx + br * side + b.dirX * 3f, by - br * 0.18f + b.dirY * 3f))
                            }
                        }

                        // 8. Boss Plasma Bolts, Ripples, Sparks & Floating Scores!
                        for (bolt in bolts) {
                            val bpx = ox + (bolt.x + 0.5f) * cell; val bpy = oy + (bolt.y + 0.5f) * cell
                            drawCircle(bolt.color.copy(alpha = 0.42f), cell * 0.34f, Offset(bpx, bpy))
                            drawCircle(Color.White, cell * 0.16f, Offset(bpx, bpy))
                        }
                        for (r in ripples) { val p = r.progress.coerceIn(0f, 1f); drawCircle(r.color.copy(alpha = (1f - p) * 0.75f), r.maxRadius * p, Offset(r.x, r.y), style = Stroke(2.2.dp.toPx() * (1f - p))) }
                        for (s in sparks) drawCircle(s.color.copy(alpha = s.life.coerceIn(0f, 1f)), s.radius * s.life.coerceIn(0.2f, 1f), Offset(s.x, s.y))

                        scorePaint.textSize = (cell * 0.46f).coerceIn(18f, 34f)
                        for (fs in floatingScores) {
                            val p = fs.progress.coerceIn(0f, 1f)
                            val fx = ox + (fs.x + 0.5f) * cell
                            val fy = oy + (fs.y + 0.2f - p * 1.1f) * cell
                            scorePaint.color = fs.color.copy(alpha = (1f - p).coerceIn(0f, 1f)).toArgb()
                            drawContext.canvas.nativeCanvas.drawText(fs.text, fx, fy, scorePaint)
                        }
                        } // end Pac-Man 60fps withTransform
                    }

                    if (status != "PLAYING") {
                        Card(modifier = Modifier.align(Alignment.Center).fillMaxWidth(0.84f).border(1.5.dp, biome.wallHighlight, RoundedCornerShape(24.dp)), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color(0xEE0A0F22))) {
                            Column(modifier = Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(if (status == "STAGE_CLEAR") Icons.Rounded.EmojiEvents else Icons.Rounded.WarningAmber, null, tint = if (status == "STAGE_CLEAR") Color(0xFFFFD54F) else Color(0xFFFF4D6D), modifier = Modifier.size(44.dp))
                                Text(if (status == "STAGE_CLEAR") (if (isEn) "STAGE $stage CLEARED!" else "שלב $stage הושלם!") else (if (isEn) "GAME OVER" else "המשחק נגמר!"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                                Text("${if (isEn) "Score" else "ניקוד"}: $score", color = Color(0xFFFFD54F), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                                Button(
                                    onClick = {
                                        if (status == "STAGE_CLEAR") loadStage((stage + 1).coerceAtMost(ARCADE_MAX_STAGES), resetScoreAndLives = false)
                                        else loadStage(stage, resetScoreAndLives = true)
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD54F), contentColor = Color(0xFF060914)),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.fillMaxWidth().height(46.dp)
                                ) { Text(if (status == "STAGE_CLEAR") (if (isEn) "Next Stage (${stage + 1})" else "לשלב הבא (${stage + 1})") else (if (isEn) "Play Again" else "שחק שוב"), fontWeight = FontWeight.Black) }
                            }
                        }
                    }
                }

                // Bottom Control Bar: 4 Directional Buttons + Active Phase Dash Button!
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val btnMod = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.11f))
                            .border(1.2.dp, biome.wallHighlight.copy(alpha = 0.55f), CircleShape)

                        Box(modifier = btnMod.clickable { steer(-1, 0); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.ChevronLeft, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        Box(modifier = btnMod.clickable { steer(0, -1); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.KeyboardArrowUp, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        }

                        // Center Phase Dash Tactical Button
                        val dashReady = dashPercentUi >= 99
                        Box(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (dashReady) Brush.horizontalGradient(listOf(Color(0xFF38E8FF), Color(0xFFFFD54F))) else Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.10f))))
                                .border(1.2.dp, if (dashReady) Color.White else Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                                .clickable(enabled = dashReady) { triggerPhaseDash() }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Rounded.Bolt, null, tint = if (dashReady) Color(0xFF041016) else Color(0xFF38E8FF), modifier = Modifier.size(18.dp))
                                Text(
                                    text = if (dashReady) (if (isEn) "DASH" else "טורבו") else "${dashPercentUi}%",
                                    color = if (dashReady) Color(0xFF041016) else Color.White,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                        }

                        Box(modifier = btnMod.clickable { steer(0, 1); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.ExpandMore, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        Box(modifier = btnMod.clickable { steer(1, 0); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.ChevronRight, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                    }
                }
            }

            // Interactive Ghost Bestiary & Boss Progression Modal Overlay
            if (showBestiary) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.82f))
                        .clickable { showBestiary = false }
                        .padding(18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.5.dp, Color(0xFFC084FC), RoundedCornerShape(24.dp))
                            .clickable(enabled = false) {},
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0B1024))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(if (isEn) "GHOST ROSTER & BOSSES ($unlockedCount/10)" else "ספר הרוחות והבוסים ($unlockedCount/10)", color = Color(0xFFFFD54F), fontSize = 16.sp, fontWeight = FontWeight.Black)
                                IconButton(onClick = { showBestiary = false }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Rounded.Close, null, tint = Color.White)
                                }
                            }
                            Text(
                                text = if (isEn) "A colossal Temple Boss appears every 5 stages (5, 10, 15, 20...)!" else "בוס ענק מופיע בכל שלב 5 (שלבים 5, 10, 15, 20...)!",
                                color = Color(0xFF38E8FF),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            PacGhostType.entries.forEach { gt ->
                                val isUnlocked = gt.unlockStage <= stage
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (isUnlocked) gt.color.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f))
                                        .border(1.dp, if (isUnlocked) gt.color.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                                        Box(Modifier.size(11.dp).clip(CircleShape).background(if (isUnlocked) gt.color else Color.Gray))
                                        Column {
                                            Text(
                                                text = if (isUnlocked) gt.label(isEn) else (if (isEn) "??? (Stage ${gt.unlockStage})" else "??? (נפתח בשלב ${gt.unlockStage})"),
                                                color = if (isUnlocked) Color.White else SpotifySubtle,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Black
                                            )
                                            Text(
                                                text = if (isUnlocked) gt.power(isEn) else (if (isEn) "Reach Stage ${gt.unlockStage} to unlock" else "הגע לשלב ${gt.unlockStage} כדי לפתוח"),
                                                color = Color(0xFFBBD6FA),
                                                fontSize = 10.sp
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (isUnlocked) (if (isEn) "UNLOCKED" else "פתוח") else "LVL ${gt.unlockStage}",
                                        color = if (isUnlocked) omniBeatGlassSafeColor(Color(0xFF2EE6A6)) else Color(0xFFFFD54F),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black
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
