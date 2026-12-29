@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint as AndroidPaint
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.SoundPool
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// =====================================================================
// ARCADE 3D ROYAL CHECKERS — NANO BANANA MARBLE SPRITES + REAL AUDIO
// Identical menu, safe-area layout, themes, 3D camera, hints & SoundPool
// downloader architecture as ArcadeChess3DGame.kt.
// Israeli/International 8x8 Rules: Flying King + Multi-Jump Chains + AI.
// =====================================================================

@Composable
fun Checkers3DGameDialog(
    isEn: Boolean = false,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { win ->
                win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                win.setGravity(Gravity.FILL)
                win.setDimAmount(0f)
                win.clearFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
                win.setBackgroundDrawableResource(android.R.color.transparent)
            }
        }
        ArcadeCheckers3DScreen(isEn = isEn, onClose = onDismiss)
    }
}

internal enum class CheckersPieceType(val absCode: Int, val symbol: String) {
    MAN(1, "●"),
    KING(2, "♛");

    companion object {
        fun fromCode(absCode: Int): CheckersPieceType? = when (absCode) {
            1 -> MAN
            2 -> KING
            else -> null
        }
    }
}

private data class CheckersMove(
    val from: Int,
    val to: Int,
    val piece: Int,
    val capturedSq: Int = -1,
    val capturedPiece: Int = 0,
    val promotes: Boolean = false
)

private enum class CheckersStatus {
    PLAYING,
    WHITE_WINS,
    BLACK_WINS,
    DRAW_NO_PROGRESS,
    DRAW_REPETITION
}

private enum class CheckersDifficulty(val labelHe: String, val labelEn: String, val depth: Int, val randomTop: Int) {
    EASY("קל", "Easy", 2, 4),
    MEDIUM("בינוני", "Medium", 4, 2),
    HARD("מאסטר", "Master", 6, 1)
}

private enum class CheckersCameraMode(val label: String, val tiltDeg: Float) {
    TABLETOP_3D("3D", 28f),
    CLASSIC_25D("2.5D", 16f),
    FLAT_2D("2D", 0f)
}

private enum class CheckersBoardTheme(
    val labelHe: String,
    val labelEn: String,
    val lightSq: Color,
    val darkSq: Color,
    val frameTop: Color,
    val frameFront: Color,
    val frameBottom: Color,
    val trimGold: Color
) {
    ROYAL_WALNUT(
        "אגוז וזהב", "Royal Walnut",
        Color(0xFFE7D3B1), Color(0xFF7B5033),
        Color(0xFF3E2617), Color(0xFF2A180D), Color(0xFF170C06), Color(0xFFD9AE5F)
    ),
    EMERALD_MARBLE(
        "שיש מלכותי", "Royal Marble",
        Color(0xFFEAECE4), Color(0xFF38594B),
        Color(0xFF1D2F28), Color(0xFF13201B), Color(0xFF0A120F), Color(0xFFD4B26A)
    ),
    MIDNIGHT_OBSIDIAN(
        "לילה כהה", "Obsidian",
        Color(0xFFC8D0DC), Color(0xFF3A4457),
        Color(0xFF1A202D), Color(0xFF11151E), Color(0xFF090B11), Color(0xFF8AA8D6)
    )
}

private data class CheckersGameState(
    val board: IntArray, // 0=empty, 1=White Man, 2=White King, -1=Black Man, -2=Black King
    val whiteToMove: Boolean = true,
    val forcedJumpFrom: Int = -1,
    val noProgressPlies: Int = 0,
    val lastMove: CheckersMove? = null,
    val capturedByWhite: List<Int> = emptyList(),
    val capturedByBlack: List<Int> = emptyList(),
    val positionCounts: Map<Long, Int> = emptyMap(),
    val status: CheckersStatus = CheckersStatus.PLAYING
) {
    companion object {
        fun initial(): CheckersGameState {
            val b = IntArray(64)
            for (r in 0..7) {
                for (c in 0..7) {
                    if ((r + c) % 2 == 1) {
                        when {
                            r <= 2 -> b[r * 8 + c] = -1
                            r >= 5 -> b[r * 8 + c] = 1
                        }
                    }
                }
            }
            val base = CheckersGameState(board = b)
            val hash = ArcadeCheckersEngine.computePositionHash(base)
            return base.copy(positionCounts = mapOf(hash to 1))
        }
    }
}

// =====================================================================
// CHECKERS ENGINE (ISRAELI / INTERNATIONAL 8x8 FLYING-KING RULES + AI)
// =====================================================================

private object ArcadeCheckersEngine {
    private val ALL_DIAG = arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)

    fun computePositionHash(state: CheckersGameState): Long {
        var h = 1469598103934665603L
        for (i in 0..63) {
            h = h * 31L + (state.board[i] + 7)
        }
        h = h * 31L + (if (state.whiteToMove) 1 else 2)
        h = h * 31L + (state.forcedJumpFrom + 2)
        return h
    }

    fun generateLegalMoves(state: CheckersGameState): List<CheckersMove> {
        val b = state.board
        val white = state.whiteToMove

        if (state.forcedJumpFrom >= 0) {
            return generateCapturesForSquare(b, state.forcedJumpFrom, white)
        }

        val captures = ArrayList<CheckersMove>(16)
        for (sq in 0..63) {
            val p = b[sq]
            if (p == 0 || (p > 0) != white) continue
            captures.addAll(generateCapturesForSquare(b, sq, white))
        }
        if (captures.isNotEmpty()) return captures

        val quiet = ArrayList<CheckersMove>(24)
        for (sq in 0..63) {
            val p = b[sq]
            if (p == 0 || (p > 0) != white) continue
            addQuietMovesForSquare(b, sq, p, white, quiet)
        }
        return quiet
    }

    private fun generateCapturesForSquare(b: IntArray, sq: Int, white: Boolean): List<CheckersMove> {
        val p = b[sq]
        if (p == 0 || (p > 0) != white) return emptyList()
        val r = sq / 8
        val c = sq % 8
        val isKing = abs(p) == 2
        val promoRow = if (white) 0 else 7
        val out = ArrayList<CheckersMove>(8)

        if (!isKing) {
            for ((dr, dc) in ALL_DIAG) {
                val mr = r + dr
                val mc = c + dc
                val lr = r + dr * 2
                val lc = c + dc * 2
                if (lr !in 0..7 || lc !in 0..7) continue
                val midSq = mr * 8 + mc
                val landSq = lr * 8 + lc
                val midP = b[midSq]
                if (midP != 0 && (midP > 0) != white && b[landSq] == 0) {
                    out.add(
                        CheckersMove(
                            from = sq,
                            to = landSq,
                            piece = p,
                            capturedSq = midSq,
                            capturedPiece = midP,
                            promotes = (lr == promoRow)
                        )
                    )
                }
            }
        } else {
            for ((dr, dc) in ALL_DIAG) {
                var nr = r + dr
                var nc = c + dc
                var enemySq = -1
                var enemyPiece = 0
                while (nr in 0..7 && nc in 0..7) {
                    val curSq = nr * 8 + nc
                    val curP = b[curSq]
                    if (curP != 0) {
                        if ((curP > 0) != white) {
                            enemySq = curSq
                            enemyPiece = curP
                        }
                        break
                    }
                    nr += dr; nc += dc
                }
                if (enemySq < 0) continue

                val rayLandings = ArrayList<CheckersMove>(6)
                var lr = (enemySq / 8) + dr
                var lc = (enemySq % 8) + dc
                while (lr in 0..7 && lc in 0..7) {
                    val landSq = lr * 8 + lc
                    if (b[landSq] != 0) break
                    rayLandings.add(
                        CheckersMove(
                            from = sq,
                            to = landSq,
                            piece = p,
                            capturedSq = enemySq,
                            capturedPiece = enemyPiece,
                            promotes = false
                        )
                    )
                    lr += dr; lc += dc
                }
                if (rayLandings.isNotEmpty()) {
                    val withContinuation = rayLandings.filter { cand ->
                        val tmp = b.copyOf()
                        tmp[cand.from] = 0
                        tmp[cand.capturedSq] = 0
                        tmp[cand.to] = cand.piece
                        hasAnyCaptureFromSquare(tmp, cand.to, white)
                    }
                    out.addAll(withContinuation.ifEmpty { rayLandings })
                }
            }
        }
        return out
    }

    private fun hasAnyCaptureFromSquare(b: IntArray, sq: Int, white: Boolean): Boolean {
        val p = b[sq]
        if (p == 0 || (p > 0) != white) return false
        val r = sq / 8
        val c = sq % 8
        val isKing = abs(p) == 2
        if (!isKing) {
            for ((dr, dc) in ALL_DIAG) {
                val lr = r + dr * 2; val lc = c + dc * 2
                if (lr !in 0..7 || lc !in 0..7) continue
                val midP = b[(r + dr) * 8 + (c + dc)]
                if (midP != 0 && (midP > 0) != white && b[lr * 8 + lc] == 0) return true
            }
            return false
        } else {
            for ((dr, dc) in ALL_DIAG) {
                var nr = r + dr; var nc = c + dc
                while (nr in 0..7 && nc in 0..7) {
                    val curP = b[nr * 8 + nc]
                    if (curP != 0) {
                        if ((curP > 0) != white) {
                            val br = nr + dr; val bc = nc + dc
                            if (br in 0..7 && bc in 0..7 && b[br * 8 + bc] == 0) return true
                        }
                        break
                    }
                    nr += dr; nc += dc
                }
            }
            return false
        }
    }

    private fun addQuietMovesForSquare(
        b: IntArray,
        sq: Int,
        piece: Int,
        white: Boolean,
        out: MutableList<CheckersMove>
    ) {
        val r = sq / 8
        val c = sq % 8
        val isKing = abs(piece) == 2
        if (!isKing) {
            val dr = if (white) -1 else 1
            val promoRow = if (white) 0 else 7
            val nr = r + dr
            if (nr in 0..7) {
                for (dc in intArrayOf(-1, 1)) {
                    val nc = c + dc
                    if (nc in 0..7 && b[nr * 8 + nc] == 0) {
                        out.add(CheckersMove(from = sq, to = nr * 8 + nc, piece = piece, promotes = (nr == promoRow)))
                    }
                }
            }
        } else {
            for ((dr, dc) in ALL_DIAG) {
                var nr = r + dr; var nc = c + dc
                while (nr in 0..7 && nc in 0..7) {
                    val dst = nr * 8 + nc
                    if (b[dst] != 0) break
                    out.add(CheckersMove(from = sq, to = dst, piece = piece))
                    nr += dr; nc += dc
                }
            }
        }
    }

    fun applyMove(state: CheckersGameState, m: CheckersMove): CheckersGameState {
        val nextBoard = state.board.copyOf()
        val white = state.whiteToMove
        val sign = if (white) 1 else -1
        nextBoard[m.from] = 0
        if (m.capturedSq >= 0) {
            nextBoard[m.capturedSq] = 0
        }
        val placedPiece = if (m.promotes) sign * 2 else m.piece
        nextBoard[m.to] = placedPiece

        val capW = if (m.capturedPiece < 0) (state.capturedByWhite + abs(m.capturedPiece)).sortedDescending() else state.capturedByWhite
        val capB = if (m.capturedPiece > 0) (state.capturedByBlack + abs(m.capturedPiece)).sortedDescending() else state.capturedByBlack

        val canContinueJump = m.capturedSq >= 0 && hasAnyCaptureFromSquare(nextBoard, m.to, white)
        val nextWhiteToMove = if (canContinueJump) white else !white
        val nextForcedFrom = if (canContinueJump) m.to else -1
        val nextNoProgress = if (m.capturedSq >= 0 || abs(m.piece) == 1) 0 else state.noProgressPlies + 1

        val rawNext = CheckersGameState(
            board = nextBoard,
            whiteToMove = nextWhiteToMove,
            forcedJumpFrom = nextForcedFrom,
            noProgressPlies = nextNoProgress,
            lastMove = m,
            capturedByWhite = capW,
            capturedByBlack = capB
        )

        val nextCounts = if (canContinueJump) {
            state.positionCounts
        } else {
            val h = computePositionHash(rawNext)
            val mut = state.positionCounts.toMutableMap()
            mut[h] = (mut[h] ?: 0) + 1
            mut
        }

        val repCount = if (canContinueJump) 1 else (nextCounts[computePositionHash(rawNext)] ?: 1)
        val nextLegal = generateLegalMoves(rawNext)
        val status = when {
            nextLegal.isEmpty() -> if (rawNext.whiteToMove) CheckersStatus.BLACK_WINS else CheckersStatus.WHITE_WINS
            nextNoProgress >= 60 -> CheckersStatus.DRAW_NO_PROGRESS
            repCount >= 3 -> CheckersStatus.DRAW_REPETITION
            else -> CheckersStatus.PLAYING
        }
        return rawNext.copy(positionCounts = nextCounts, status = status)
    }

    fun applyMoveFast(state: CheckersGameState, m: CheckersMove): CheckersGameState {
        val nextBoard = state.board.copyOf()
        val white = state.whiteToMove
        val sign = if (white) 1 else -1
        nextBoard[m.from] = 0
        if (m.capturedSq >= 0) nextBoard[m.capturedSq] = 0
        nextBoard[m.to] = if (m.promotes) sign * 2 else m.piece
        val canContinue = m.capturedSq >= 0 && hasAnyCaptureFromSquare(nextBoard, m.to, white)
        return CheckersGameState(
            board = nextBoard,
            whiteToMove = if (canContinue) white else !white,
            forcedJumpFrom = if (canContinue) m.to else -1
        )
    }

    fun materialAdvantageWhite(b: IntArray): Int {
        var score = 0
        for (p in b) {
            score += when (p) {
                1 -> 1; 2 -> 3; -1 -> -1; -2 -> -3; else -> 0
            }
        }
        return score
    }

    fun evaluateBasic(state: CheckersGameState): Int {
        var whiteScore = 0
        var blackScore = 0
        val b = state.board
        for (sq in 0..63) {
            val p = b[sq]
            if (p == 0) continue
            val r = sq / 8
            val c = sq % 8
            val centerBonus = if (c in 2..5 && r in 2..5) 18 else if (c in 1..6) 7 else 2
            when (p) {
                1 -> {
                    val advance = (7 - r) * 9
                    val backGuard = if (r == 7) 14 else 0
                    whiteScore += 100 + advance + centerBonus + backGuard
                }
                2 -> {
                    val mainDiag = if (r == c || r + c == 7) 22 else 0
                    whiteScore += 335 + centerBonus * 2 + mainDiag
                }
                -1 -> {
                    val advance = r * 9
                    val backGuard = if (r == 0) 14 else 0
                    blackScore += 100 + advance + centerBonus + backGuard
                }
                -2 -> {
                    val mainDiag = if (r == c || r + c == 7) 22 else 0
                    blackScore += 335 + centerBonus * 2 + mainDiag
                }
            }
        }
        val diff = whiteScore - blackScore
        return if (state.whiteToMove) diff else -diff
    }

    fun orderMoves(moves: List<CheckersMove>): List<CheckersMove> {
        return moves.sortedByDescending { m ->
            var s = 0
            if (m.capturedSq >= 0) s += 500 + abs(m.capturedPiece) * 180
            if (m.promotes) s += 320
            val tc = m.to % 8
            if (tc in 2..5) s += 16
            s
        }
    }

    fun findBestMove(state: CheckersGameState, difficulty: CheckersDifficulty): CheckersMove? {
        return CheckersAiEngines.forDifficulty(difficulty).chooseMove(state)
    }
}

// =====================================================================
// DEDICATED PER-DIFFICULTY CHECKERS AI ENGINES (EASY / MEDIUM / MASTER)
// =====================================================================

private interface CheckersAiEngine {
    fun chooseMove(state: CheckersGameState): CheckersMove?
}

private object CheckersAiEngines {
    fun forDifficulty(difficulty: CheckersDifficulty): CheckersAiEngine = when (difficulty) {
        CheckersDifficulty.EASY -> EasyCheckersAiEngine
        CheckersDifficulty.MEDIUM -> MediumCheckersAiEngine
        CheckersDifficulty.HARD -> MasterCheckersAiEngine
    }
}

/**
 * EASY CHECKERS AI:
 * - Zero lookahead search tree! Pure 1-ply reactive beginner.
 * - Respects mandatory captures (official rules), prefers crowning if obvious,
 *   but mostly advances casually with heavy randomness and only avoids walking into
 *   a 1-move opponent jump ~35% of the time.
 */
private object EasyCheckersAiEngine : CheckersAiEngine {
    override fun chooseMove(state: CheckersGameState): CheckersMove? {
        val legal = ArcadeCheckersEngine.generateLegalMoves(state)
        if (legal.isEmpty()) return null
        if (legal.size == 1) return legal.first()

        // 30% pure casual random legal move
        if (Random.nextFloat() < 0.30f) {
            return legal.random(Random)
        }

        val scored = legal.map { m ->
            var s = Random.nextInt(-85, 86)
            if (m.capturedSq >= 0) s += 110 + abs(m.capturedPiece) * 40
            if (m.promotes) s += 160
            // Slight forward encouragement
            val r = m.to / 8
            s += if (state.whiteToMove) (7 - r) * 6 else r * 6
            // Only checks immediate recapture blunder 35% of the time
            if (Random.nextFloat() < 0.35f) {
                val next = ArcadeCheckersEngine.applyMoveFast(state, m)
                if (next.whiteToMove != state.whiteToMove) {
                    val oppMoves = ArcadeCheckersEngine.generateLegalMoves(next)
                    if (oppMoves.any { it.capturedSq >= 0 }) s -= 70
                }
            }
            m to s
        }.sortedByDescending { it.second }

        return scored.take(min(4, scored.size)).random(Random).first
    }
}

/**
 * MEDIUM CHECKERS AI:
 * - Dedicated 3-ply Alpha-Beta Negamax with basic positional heuristics.
 * - Spots 1-2 move tactical traps and protects back row decently, with slight variety.
 */
private object MediumCheckersAiEngine : CheckersAiEngine {
    private fun negamax(
        state: CheckersGameState,
        depth: Int,
        alphaIn: Int,
        beta: Int,
        deadlineMs: Long,
        chainGuard: Int = 0
    ): Int {
        if (System.currentTimeMillis() > deadlineMs) return ArcadeCheckersEngine.evaluateBasic(state)
        val moves = ArcadeCheckersEngine.orderMoves(ArcadeCheckersEngine.generateLegalMoves(state))
        if (moves.isEmpty()) return -100_000 - depth * 12
        if (depth <= 0 && state.forcedJumpFrom < 0) return ArcadeCheckersEngine.evaluateBasic(state)
        if (chainGuard > 6) return ArcadeCheckersEngine.evaluateBasic(state)

        var alpha = alphaIn
        for (m in moves) {
            val next = ArcadeCheckersEngine.applyMoveFast(state, m)
            val sameSide = next.whiteToMove == state.whiteToMove
            val score = if (sameSide) {
                negamax(next, depth, alpha, beta, deadlineMs, chainGuard + 1)
            } else {
                -negamax(next, depth - 1, -beta, -alpha, deadlineMs, 0)
            }
            if (score >= beta) return beta
            if (score > alpha) alpha = score
        }
        return alpha
    }

    override fun chooseMove(state: CheckersGameState): CheckersMove? {
        val legal = ArcadeCheckersEngine.orderMoves(ArcadeCheckersEngine.generateLegalMoves(state))
        if (legal.isEmpty()) return null
        if (legal.size == 1) return legal.first()

        val deadline = System.currentTimeMillis() + 650L
        val scored = ArrayList<Pair<CheckersMove, Int>>(legal.size)
        for (m in legal) {
            val next = ArcadeCheckersEngine.applyMoveFast(state, m)
            val sameSide = next.whiteToMove == state.whiteToMove
            val score = if (sameSide) {
                negamax(next, 3, -1_000_000, 1_000_000, deadline, 1)
            } else {
                -negamax(next, 2, -1_000_000, 1_000_000, deadline, 0)
            }
            scored.add(m to score)
        }
        val sorted = scored.sortedByDescending { it.second }
        val best = sorted.first().second
        val nearBest = sorted.take(2).filter { it.second >= best - 24 }
        return (nearBest.ifEmpty { listOf(sorted.first()) }).random(Random).first
    }
}

/**
 * MASTER CHECKERS AI:
 * - Iterative Deepening Alpha-Beta (Depth 1 -> 9 within 1.35s budget)
 * - Transposition Table with exact/lower/upper bounds & best-move ordering
 * - Full Capture-Chain Quiescence (never stops evaluating mid-exchange!)
 * - Grandmaster Checkers Positional Eval:
 *   Back-row golden bridge preservation, protected diagonal clusters, runaway promotion races,
 *   central king dominance, double-corner control, and Endgame King-Chasing Distance trap!
 */
private object MasterCheckersAiEngine : CheckersAiEngine {
    private const val TT_EXACT = 0
    private const val TT_LOWER = 1
    private const val TT_UPPER = 2
    private const val WIN_SCORE = 100_000

    private data class TTEntry(val depth: Int, val score: Int, val flag: Int, val bestMoveKey: Int)

    private val tt = HashMap<Long, TTEntry>(32768)

    private fun moveKey(m: CheckersMove): Int = (m.from shl 7) or m.to

    private fun evaluateMaster(state: CheckersGameState): Int {
        val b = state.board
        var wMen = 0; var bMen = 0
        var wKings = 0; var bKings = 0
        var wScore = 0; var bScore = 0

        val wKingSqs = IntArray(12); var wKingN = 0
        val bKingSqs = IntArray(12); var bKingN = 0
        val wPieceSqs = IntArray(12); var wPieceN = 0
        val bPieceSqs = IntArray(12); var bPieceN = 0

        for (sq in 0..63) {
            val p = b[sq]
            if (p == 0) continue
            val r = sq / 8
            val c = sq % 8
            val center = when {
                r in 2..5 && c in 2..5 -> 24
                r in 1..6 && c in 1..6 -> 11
                else -> 3
            }
            val edgeSafety = if (c == 0 || c == 7) 10 else 0

            when (p) {
                1 -> {
                    wMen++
                    if (wPieceN < 12) wPieceSqs[wPieceN++] = sq
                    val adv = (7 - r) * 11
                    val nearCrown = if (r == 1) 42 else if (r == 2) 18 else 0
                    val backRow = if (r == 7) (if (c == 2 || c == 6) 28 else 18) else 0
                    // Diagonal protection from behind
                    var prot = 0
                    if (r < 7 && c > 0 && b[(r + 1) * 8 + (c - 1)] > 0) prot += 9
                    if (r < 7 && c < 7 && b[(r + 1) * 8 + (c + 1)] > 0) prot += 9
                    wScore += 100 + adv + nearCrown + center + edgeSafety + backRow + prot
                }
                2 -> {
                    wKings++
                    if (wKingN < 12) wKingSqs[wKingN++] = sq
                    if (wPieceN < 12) wPieceSqs[wPieceN++] = sq
                    val mainDiag = if (r == c || r + c == 7) 26 else 0
                    wScore += 365 + center * 2 + mainDiag
                }
                -1 -> {
                    bMen++
                    if (bPieceN < 12) bPieceSqs[bPieceN++] = sq
                    val adv = r * 11
                    val nearCrown = if (r == 6) 42 else if (r == 5) 18 else 0
                    val backRow = if (r == 0) (if (c == 1 || c == 5) 28 else 18) else 0
                    var prot = 0
                    if (r > 0 && c > 0 && b[(r - 1) * 8 + (c - 1)] < 0) prot += 9
                    if (r > 0 && c < 7 && b[(r - 1) * 8 + (c + 1)] < 0) prot += 9
                    bScore += 100 + adv + nearCrown + center + edgeSafety + backRow + prot
                }
                -2 -> {
                    bKings++
                    if (bKingN < 12) bKingSqs[bKingN++] = sq
                    if (bPieceN < 12) bPieceSqs[bPieceN++] = sq
                    val mainDiag = if (r == c || r + c == 7) 26 else 0
                    bScore += 365 + center * 2 + mainDiag
                }
            }
        }

        if (wPieceN == 0) return if (state.whiteToMove) -WIN_SCORE else WIN_SCORE
        if (bPieceN == 0) return if (state.whiteToMove) WIN_SCORE else -WIN_SCORE

        // Material ratio bonus: simplify & trade pieces when ahead!
        val totalPieces = wPieceN + bPieceN
        val matDiff = (wMen * 100 + wKings * 365) - (bMen * 100 + bKings * 365)
        if (matDiff > 60) wScore += (24 - totalPieces) * 8
        else if (matDiff < -60) bScore += (24 - totalPieces) * 8

        // Endgame King-Chasing & Corner-Trapping heuristic!
        if (totalPieces <= 8) {
            if (matDiff > 80 && wKingN > 0 && bPieceN > 0) {
                var distSum = 0
                for (i in 0 until wKingN) {
                    val wr = wKingSqs[i] / 8; val wc = wKingSqs[i] % 8
                    var minD = 14
                    for (j in 0 until bPieceN) {
                        val d = abs(wr - bPieceSqs[j] / 8) + abs(wc - bPieceSqs[j] % 8)
                        if (d < minD) minD = d
                    }
                    distSum += minD
                }
                wScore += (14 * wKingN - distSum) * 9
            } else if (matDiff < -80 && bKingN > 0 && wPieceN > 0) {
                var distSum = 0
                for (i in 0 until bKingN) {
                    val br = bKingSqs[i] / 8; val bc = bKingSqs[i] % 8
                    var minD = 14
                    for (j in 0 until wPieceN) {
                        val d = abs(br - wPieceSqs[j] / 8) + abs(bc - wPieceSqs[j] % 8)
                        if (d < minD) minD = d
                    }
                    distSum += minD
                }
                bScore += (14 * bKingN - distSum) * 9
            }
        }

        val diff = wScore - bScore
        return (if (state.whiteToMove) diff else -diff) + 8
    }

    private fun orderMasterMoves(moves: List<CheckersMove>, ttBestKey: Int): List<CheckersMove> {
        return moves.sortedByDescending { m ->
            when {
                moveKey(m) == ttBestKey -> 1_000_000
                m.capturedSq >= 0 -> 500_000 + abs(m.capturedPiece) * 200 + (if (m.promotes) 120 else 0)
                m.promotes -> 350_000
                else -> {
                    val c = m.to % 8
                    if (c in 2..5) 40 else 10
                }
            }
        }
    }

    private fun negamax(
        state: CheckersGameState,
        depth: Int,
        alphaIn: Int,
        betaIn: Int,
        ply: Int,
        deadlineMs: Long,
        chainGuard: Int = 0
    ): Int {
        if (System.currentTimeMillis() > deadlineMs) return evaluateMaster(state)

        val rawMoves = ArcadeCheckersEngine.generateLegalMoves(state)
        if (rawMoves.isEmpty()) return -WIN_SCORE + ply * 14

        val hasCapture = rawMoves.first().capturedSq >= 0
        // Quiescence: never stop evaluating while captures are forced!
        if (depth <= 0 && !hasCapture && state.forcedJumpFrom < 0) {
            return evaluateMaster(state)
        }
        if (chainGuard > 10 || ply > 24) return evaluateMaster(state)

        val hash = ArcadeCheckersEngine.computePositionHash(state) xor (state.forcedJumpFrom.toLong() shl 48)
        var alpha = alphaIn
        var beta = betaIn
        var ttBestKey = -1

        val cached = tt[hash]
        if (cached != null) {
            ttBestKey = cached.bestMoveKey
            if (cached.depth >= depth) {
                when (cached.flag) {
                    TT_EXACT -> return cached.score
                    TT_LOWER -> if (cached.score > alpha) alpha = cached.score
                    TT_UPPER -> if (cached.score < beta) beta = cached.score
                }
                if (alpha >= beta) return cached.score
            }
        }

        val moves = orderMasterMoves(rawMoves, ttBestKey)
        var bestScore = -1_000_000
        var bestKey = moveKey(moves.first())
        val origAlpha = alpha

        for (m in moves) {
            val next = ArcadeCheckersEngine.applyMoveFast(state, m)
            val sameSide = next.whiteToMove == state.whiteToMove
            val nextDepth = when {
                sameSide -> depth
                depth <= 0 -> 0 // capture quiescence
                else -> depth - 1
            }
            val score = if (sameSide) {
                negamax(next, nextDepth, alpha, beta, ply + 1, deadlineMs, chainGuard + 1)
            } else {
                -negamax(next, nextDepth, -beta, -alpha, ply + 1, deadlineMs, 0)
            }
            if (score > bestScore) {
                bestScore = score
                bestKey = moveKey(m)
            }
            if (score > alpha) alpha = score
            if (alpha >= beta) break
            if (System.currentTimeMillis() > deadlineMs) break
        }

        if (tt.size > 48000) tt.clear()
        val flag = when {
            bestScore <= origAlpha -> TT_UPPER
            bestScore >= beta -> TT_LOWER
            else -> TT_EXACT
        }
        tt[hash] = TTEntry(depth, bestScore, flag, bestKey)
        return bestScore
    }

    override fun chooseMove(state: CheckersGameState): CheckersMove? {
        val legal = ArcadeCheckersEngine.generateLegalMoves(state)
        if (legal.isEmpty()) return null
        if (legal.size == 1) return legal.first()

        val deadline = System.currentTimeMillis() + 1350L
        var bestOverall = ArcadeCheckersEngine.orderMoves(legal).first()
        var bestKey = moveKey(bestOverall)

        // Iterative Deepening (Depth 1 -> 9)
        for (iterDepth in 1..9) {
            if (iterDepth > 2 && System.currentTimeMillis() > deadline - 100L) break
            val ordered = orderMasterMoves(legal, bestKey)
            var alpha = -1_000_000
            val beta = 1_000_000
            var iterBest = ordered.first()
            var iterBestScore = -1_000_000
            var completed = true

            for (m in ordered) {
                if (iterDepth > 2 && System.currentTimeMillis() > deadline) {
                    completed = false
                    break
                }
                val next = ArcadeCheckersEngine.applyMoveFast(state, m)
                val sameSide = next.whiteToMove == state.whiteToMove
                val score = if (sameSide) {
                    negamax(next, iterDepth, alpha, beta, 1, deadline, 1)
                } else {
                    -negamax(next, iterDepth - 1, -beta, -alpha, 1, deadline, 0)
                }
                if (score > iterBestScore) {
                    iterBestScore = score
                    iterBest = m
                }
                if (score > alpha) alpha = score
            }
            if (completed || iterDepth <= 2) {
                bestOverall = iterBest
                bestKey = moveKey(iterBest)
                if (iterBestScore > WIN_SCORE - 500) break
            }
        }
        return bestOverall
    }
}

// =====================================================================
// NANO BANANA 3D CHECKERS SPRITE ATLAS (AUTO 2-PIECE SLICER + TINT GUARD)
// =====================================================================

internal data class CheckersSpriteSlice(
    val bitmap: ImageBitmap,
    val aspectRatio: Float
)

internal class Checkers3DSpriteAtlas(
    private val whiteSlices: Map<CheckersPieceType, CheckersSpriteSlice>,
    private val blackSlices: Map<CheckersPieceType, CheckersSpriteSlice>
) {
    val hasCustomSprites: Boolean get() = whiteSlices.size == 2 && blackSlices.size == 2

    fun get(type: CheckersPieceType, isWhite: Boolean): CheckersSpriteSlice? =
        if (isWhite) whiteSlices[type] else blackSlices[type]

    companion object {
        @Volatile
        private var cached: Checkers3DSpriteAtlas? = null

        fun load(context: Context): Checkers3DSpriteAtlas {
            cached?.let { if (it.hasCustomSprites) return it }
            val white = loadSheet(context, "checkers_sprites_white", expectWhitePieces = true)
            val black = loadSheet(context, "checkers_sprites_black", expectWhitePieces = false)
            val atlas = Checkers3DSpriteAtlas(white, black)
            if (atlas.hasCustomSprites) cached = atlas
            return atlas
        }

        private fun loadSheet(
            context: Context,
            resName: String,
            expectWhitePieces: Boolean
        ): Map<CheckersPieceType, CheckersSpriteSlice> {
            val resId = context.resources.getIdentifier(resName, "drawable", context.packageName)
            if (resId == 0) return emptyMap()
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = runCatching { BitmapFactory.decodeResource(context.resources, resId, opts) }.getOrNull()
                ?: return emptyMap()
            val src = if (raw.config == Bitmap.Config.ARGB_8888) raw else raw.copy(Bitmap.Config.ARGB_8888, false)
            if (src !== raw) raw.recycle()

            val w = src.width
            val h = src.height
            if (w < 64 || h < 48) {
                src.recycle()
                return emptyMap()
            }

            val allPixels = IntArray(w * h)
            src.getPixels(allPixels, 0, w, 0, 0, w, h)
            val corners = intArrayOf(allPixels[0], allPixels[w - 1], allPixels[(h - 1) * w], allPixels[h * w - 1])
            val hasNativeAlpha = corners.count { ((it ushr 24) and 0xFF) < 28 } >= 3

            fun isForeground(px: Int): Boolean {
                val a = (px ushr 24) and 0xFF
                if (hasNativeAlpha) return a > 24
                if (a < 24) return false
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                return !(r >= 232 && g >= 230 && b >= 224 && (max(r, max(g, b)) - min(r, min(g, b))) <= 22)
            }

            val xStart = (w * 0.35f).toInt()
            val xEnd = (w * 0.65f).toInt()
            var bestX = w / 2
            var bestHits = Int.MAX_VALUE
            var emptyStart = -1
            var emptyEnd = -1
            for (x in xStart..xEnd) {
                var hits = 0
                var y = 0
                while (y < h) {
                    if (isForeground(allPixels[y * w + x])) hits++
                    y += 2
                }
                if (hits == 0) {
                    if (emptyStart < 0) emptyStart = x
                    emptyEnd = x
                }
                if (hits < bestHits) {
                    bestHits = hits
                    bestX = x
                }
            }
            val splitX = if (emptyStart >= 0) (emptyStart + emptyEnd) / 2 else bestX

            val halves = arrayOf(
                Triple(0, splitX, CheckersPieceType.MAN),
                Triple(splitX, w - splitX, CheckersPieceType.KING)
            )
            val result = mutableMapOf<CheckersPieceType, CheckersSpriteSlice>()
            for ((x0, cw, type) in halves) {
                if (cw < 16) continue
                val cell = Bitmap.createBitmap(src, x0, 0, cw, h)
                val cleaned = cleanTransparencyAndTrim(cell, hasNativeAlpha, expectWhitePieces)
                if (cleaned !== cell) cell.recycle()
                if (cleaned != null) {
                    result[type] = CheckersSpriteSlice(
                        bitmap = cleaned.asImageBitmap(),
                        aspectRatio = cleaned.width.toFloat() / max(1, cleaned.height).toFloat()
                    )
                }
            }
            src.recycle()
            return result
        }

        private fun cleanTransparencyAndTrim(
            cell: Bitmap,
            hasNativeAlpha: Boolean,
            expectWhitePieces: Boolean
        ): Bitmap? {
            val w = cell.width
            val h = cell.height
            val pixels = IntArray(w * h)
            cell.getPixels(pixels, 0, w, 0, 0, w, h)

            if (!hasNativeAlpha) {
                val visited = BooleanArray(w * h)
                val queue = ArrayDeque<Int>()
                fun isBgCandidate(px: Int): Boolean {
                    val a = (px ushr 24) and 0xFF
                    if (a < 24) return true
                    val r = (px ushr 16) and 0xFF
                    val g = (px ushr 8) and 0xFF
                    val b = px and 0xFF
                    return r >= 232 && g >= 230 && b >= 224 && (max(r, max(g, b)) - min(r, min(g, b))) <= 22
                }
                fun enqueue(idx: Int) {
                    if (!visited[idx] && isBgCandidate(pixels[idx])) {
                        visited[idx] = true
                        queue.add(idx)
                    }
                }
                for (x in 0 until w) {
                    enqueue(x)
                    enqueue((h - 1) * w + x)
                }
                for (y in 1 until h - 1) {
                    enqueue(y * w)
                    enqueue(y * w + (w - 1))
                }
                while (queue.isNotEmpty()) {
                    val idx = queue.removeFirst()
                    pixels[idx] = 0x00000000
                    val x = idx % w
                    val y = idx / w
                    if (x > 0) enqueue(idx - 1)
                    if (x < w - 1) enqueue(idx + 1)
                    if (y > 0) enqueue(idx - w)
                    if (y < h - 1) enqueue(idx + w)
                }
            }

            var minX = w; var minY = h; var maxX = -1; var maxY = -1
            for (y in 0 until h) {
                val rowOff = y * w
                for (x in 0 until w) {
                    if (((pixels[rowOff + x] ushr 24) and 0xFF) > 22) {
                        if (x < minX) minX = x; if (x > maxX) maxX = x
                        if (y < minY) minY = y; if (y > maxY) maxY = y
                    }
                }
            }
            if (maxX < minX || maxY < minY) return null

            val pad = 2
            val tx = (minX - pad).coerceAtLeast(0)
            val ty = (minY - pad).coerceAtLeast(0)
            val tw = (maxX - minX + 1 + pad * 2).coerceAtMost(w - tx)
            val th = (maxY - minY + 1 + pad * 2).coerceAtMost(h - ty)

            val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
            val outPixels = IntArray(tw * th)
            for (y in 0 until th) {
                System.arraycopy(pixels, (ty + y) * w + tx, outPixels, y * tw, tw)
            }

            var lumSum = 0.0
            var lumCount = 0
            for (px in outPixels) {
                val a = (px ushr 24) and 0xFF
                if (a < 180) continue
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val isGold = (r - b > 34) && r > 85 && g > 65
                if (!isGold) {
                    lumSum += 0.299 * r + 0.587 * g + 0.114 * b
                    lumCount++
                }
            }
            if (lumCount > 24) {
                val avgLum = lumSum / lumCount
                if (expectWhitePieces && avgLum < 118.0) {
                    for (idx in outPixels.indices) {
                        val px = outPixels[idx]
                        val a = (px ushr 24) and 0xFF
                        if (a < 12) continue
                        val r = (px ushr 16) and 0xFF; val g = (px ushr 8) and 0xFF; val b = px and 0xFF
                        if (!((r - b > 34) && r > 85 && g > 65)) {
                            val t = ((0.299 * r + 0.587 * g + 0.114 * b) / 255.0).toFloat().coerceIn(0f, 1f)
                            val nr = (158f + t * 94f).roundToInt().coerceIn(0, 255)
                            val ng = (148f + t * 97f).roundToInt().coerceIn(0, 255)
                            val nb = (130f + t * 96f).roundToInt().coerceIn(0, 255)
                            outPixels[idx] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
                        }
                    }
                } else if (!expectWhitePieces && avgLum > 135.0) {
                    for (idx in outPixels.indices) {
                        val px = outPixels[idx]
                        val a = (px ushr 24) and 0xFF
                        if (a < 12) continue
                        val r = (px ushr 16) and 0xFF; val g = (px ushr 8) and 0xFF; val b = px and 0xFF
                        if (!((r - b > 34) && r > 85 && g > 65)) {
                            val t = ((0.299 * r + 0.587 * g + 0.114 * b) / 255.0).toFloat().coerceIn(0f, 1f)
                            val nr = (18f + t * 72f).roundToInt().coerceIn(0, 255)
                            val ng = (20f + t * 74f).roundToInt().coerceIn(0, 255)
                            val nb = (26f + t * 80f).roundToInt().coerceIn(0, 255)
                            outPixels[idx] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
                        }
                    }
                }
            }
            out.setPixels(outPixels, 0, tw, 0, 0, tw, th)
            return out
        }
    }
}

// =====================================================================
// REAL DOWNLOADABLE CHECKERS SOUND PACK (SOUNDPOOL + PERMANENT CACHE)
// =====================================================================

private object Checkers3DRealSoundManager {
    enum class SoundKind(val fileName: String, val urls: List<String>) {
        MOVE_SELF(
            "move_self.mp3",
            listOf(
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/move-self.mp3",
                "https://raw.githubusercontent.com/lichess-org/lila/master/public/sound/standard/Move.mp3"
            )
        ),
        MOVE_OPPONENT(
            "move_opponent.mp3",
            listOf(
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/move-opponent.mp3",
                "https://raw.githubusercontent.com/lichess-org/lila/master/public/sound/standard/Move.mp3"
            )
        ),
        CAPTURE(
            "capture.mp3",
            listOf(
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/capture.mp3",
                "https://raw.githubusercontent.com/lichess-org/lila/master/public/sound/standard/Capture.mp3"
            )
        ),
        CROWN(
            "crown.mp3",
            listOf(
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/promote.mp3",
                "https://raw.githubusercontent.com/lichess-org/lila/master/public/sound/standard/GenericNotify.mp3"
            )
        ),
        GAME_START(
            "game_start.mp3",
            listOf(
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/game-start.mp3",
                "https://raw.githubusercontent.com/lichess-org/lila/master/public/sound/standard/GenericNotify.mp3"
            )
        ),
        GAME_END(
            "game_end.mp3",
            listOf(
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/game-end.mp3",
                "https://raw.githubusercontent.com/lichess-org/lila/master/public/sound/standard/Victory.mp3"
            )
        )
    }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    @Volatile private var soundPool: SoundPool? = null
    @Volatile private var warmingUp = false
    private val sampleIds = ConcurrentHashMap<SoundKind, Int>()
    private val readySamples = ConcurrentHashMap<Int, Boolean>()

    private val _isDownloading = MutableStateFlow(false)
    val isDownloading: StateFlow<Boolean> = _isDownloading.asStateFlow()

    private val _realSoundsReady = MutableStateFlow(false)
    val realSoundsReady: StateFlow<Boolean> = _realSoundsReady.asStateFlow()

    private fun ensurePool(): SoundPool {
        soundPool?.let { return it }
        val pool = SoundPool.Builder()
            .setMaxStreams(6)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                readySamples[sampleId] = true
                if (readySamples.size >= 3) _realSoundsReady.value = true
            }
        }
        soundPool = pool
        return pool
    }

    fun warmUpAndDownload(context: Context) {
        if (_realSoundsReady.value && sampleIds.size >= SoundKind.entries.size) return
        if (warmingUp) return
        warmingUp = true
        val appCtx = context.applicationContext
        val pool = ensurePool()

        Thread {
            try {
                val dir = File(appCtx.filesDir, "sonify_checkers_real_sfx_v1").apply { mkdirs() }
                val missingAny = SoundKind.entries.any { k ->
                    val f = File(dir, k.fileName)
                    !f.exists() || f.length() < 512L
                }
                if (missingAny) _isDownloading.value = true

                for (kind in SoundKind.entries) {
                    val file = File(dir, kind.fileName)
                    if (!file.exists() || file.length() < 512L) {
                        downloadFile(kind.urls, file)
                    }
                    if (file.exists() && file.length() >= 512L && !sampleIds.containsKey(kind)) {
                        val spId = runCatching { pool.load(file.absolutePath, 1) }.getOrDefault(0)
                        if (spId > 0) sampleIds[kind] = spId
                    }
                }
                if (sampleIds.size >= 3) _realSoundsReady.value = true
            } finally {
                _isDownloading.value = false
                warmingUp = false
            }
        }.start()
    }

    private fun downloadFile(urls: List<String>, target: File): Boolean {
        for (url in urls) {
            val ok = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Android) OmniBeatCheckers/1.0")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val bytes = resp.body?.bytes() ?: return@use false
                    if (bytes.size < 512) return@use false
                    val tmp = File(target.parentFile, "${target.name}.tmp")
                    FileOutputStream(tmp).use { it.write(bytes) }
                    if (target.exists()) target.delete()
                    tmp.renameTo(target)
                }
            }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }

    fun play(context: Context, kind: SoundKind, enabled: Boolean) {
        if (!enabled) return
        val pool = soundPool
        val spId = sampleIds[kind]
        if (pool != null && spId != null && readySamples[spId] == true) {
            pool.play(spId, 0.92f, 0.92f, 1, 0, 1.0f)
            return
        }
        if (!warmingUp && !sampleIds.containsKey(kind)) {
            warmUpAndDownload(context)
        }
        playFallbackWoodClick(kind)
    }

    private fun playFallbackWoodClick(kind: SoundKind) {
        Thread {
            runCatching {
                val sr = 22050
                val dur = when (kind) {
                    SoundKind.MOVE_SELF, SoundKind.MOVE_OPPONENT -> 0.08
                    SoundKind.CAPTURE -> 0.12
                    SoundKind.CROWN -> 0.22
                    SoundKind.GAME_START -> 0.20
                    SoundKind.GAME_END -> 0.40
                }
                val n = (sr * dur).toInt()
                val pcm = ShortArray(n)
                for (i in 0 until n) {
                    val t = i.toDouble() / sr
                    val s = when (kind) {
                        SoundKind.MOVE_SELF, SoundKind.MOVE_OPPONENT -> {
                            val f = if (kind == SoundKind.MOVE_SELF) 205.0 else 175.0
                            (sin(2.0 * PI * f * t) * 0.72 + sin(2.0 * PI * 440.0 * t) * 0.22 * exp(-t * 90.0)) * exp(-t * 48.0)
                        }
                        SoundKind.CAPTURE -> {
                            (sin(2.0 * PI * 140.0 * t) * 0.65 + sin(2.0 * PI * 360.0 * t) * 0.35 + sin(2.0 * PI * 720.0 * t) * 0.2 * exp(-t * 80.0)) * exp(-t * 36.0)
                        }
                        SoundKind.CROWN -> {
                            val f = if (t < 0.10) 587.33 else 880.0
                            sin(2.0 * PI * f * t) * exp(-t * 12.0) * 0.62
                        }
                        SoundKind.GAME_START -> sin(2.0 * PI * 440.0 * t) * exp(-t * 16.0) * 0.48
                        SoundKind.GAME_END -> {
                            val freq = when {
                                t < 0.12 -> 523.25
                                t < 0.24 -> 659.25
                                else -> 783.99
                            }
                            sin(2.0 * PI * freq * t) * exp(-t * 8.0) * 0.55
                        }
                    }
                    pcm[i] = (s.coerceIn(-1.0, 1.0) * 18500.0).toInt().toShort()
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(sr)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep((dur * 1000).toLong() + 45L)
                track.release()
            }
        }.start()
    }
}

// =====================================================================
// EXACT INVERTIBLE 3D PERSPECTIVE BOARD PROJECTION (96% WIDTH FILL!)
// =====================================================================

private class CheckersBoard3DProjection(
    canvasWidth: Float,
    canvasHeight: Float,
    val tiltDeg: Float,
    val cameraD: Float = 3.6f
) {
    private val rad = Math.toRadians(tiltDeg.toDouble())
    private val cosT = cos(rad).toFloat()
    private val sinT = sin(rad).toFloat()
    private val frontPersp = cameraD / (cameraD - sinT)
    private val backPersp = cameraD / (cameraD + sinT)

    val frameMargin = 0.30f
    val halfW: Float
    val halfH: Float
    val centerX: Float
    val centerY: Float

    init {
        val outerNorm = 1f + frameMargin / 4f
        val usableW = canvasWidth * 0.96f
        val maxHalfWByWidth = (usableW * 0.5f) / (outerNorm * frontPersp)
        val topFactor = outerNorm * cosT * backPersp + 0.22f
        val botFactor = outerNorm * cosT * frontPersp + 0.13f
        val maxHalfWByHeight = (canvasHeight * 0.97f) / (topFactor + botFactor)
        val baseHalf = min(maxHalfWByWidth, maxHalfWByHeight).coerceAtLeast(40f)
        halfW = baseHalf
        halfH = baseHalf
        centerX = canvasWidth * 0.5f
        val topNeed = baseHalf * topFactor
        val botNeed = baseHalf * botFactor
        centerY = (canvasHeight - (topNeed + botNeed)) * 0.5f + topNeed
    }

    fun project(u: Float, v: Float): Offset {
        val nx = (u - 4f) / 4f
        val ny = (v - 4f) / 4f
        val y3 = ny * cosT
        val z3 = ny * sinT
        val persp = cameraD / (cameraD - z3)
        return Offset(centerX + nx * halfW * persp, centerY + y3 * halfH * persp)
    }

    fun perspectiveScaleAtV(v: Float): Float {
        val ny = (v - 4f) / 4f
        return cameraD / (cameraD - ny * sinT)
    }

    fun squareWidthAtV(v: Float): Float = (halfW / 4f) * perspectiveScaleAtV(v)

    fun unproject(px: Float, py: Float): Pair<Float, Float>? {
        val sy = (py - centerY) / halfH
        val denom = cosT * cameraD + sy * sinT
        if (abs(denom) < 1e-5f) return null
        val ny = (sy * cameraD) / denom
        val persp = cameraD / (cameraD - ny * sinT)
        val nx = ((px - centerX) / halfW) / persp
        val u = (nx + 1f) * 4f
        val v = (ny + 1f) * 4f
        return u to v
    }
}

private data class ActiveCheckersMoveAnim(
    val move: CheckersMove,
    val isJump: Boolean
)

// =====================================================================
// FULL-SCREEN 3D SPRITE CHECKERS SCREEN (IDENTICAL MENU TO 3D CHESS)
// =====================================================================

@Composable
private fun ArcadeCheckers3DScreen(
    isEn: Boolean = false,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val topInsetDp = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val bottomInsetDp = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
    val sysStatusBarDp = remember(context, density) {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        if (id > 0) with(density) { context.resources.getDimensionPixelSize(id).toDp() } else 28.dp
    }
    val sysNavBarDp = remember(context, density) {
        val id = context.resources.getIdentifier("navigation_bar_height", "dimen", "android")
        if (id > 0) with(density) { context.resources.getDimensionPixelSize(id).toDp() } else 28.dp
    }
    val safeTopPad = maxOf(topInsetDp, sysStatusBarDp).coerceIn(24.dp, 56.dp) + 6.dp
    val safeBottomPad = maxOf(bottomInsetDp, sysNavBarDp.coerceIn(24.dp, 48.dp)) + 10.dp

    var atlas by remember { mutableStateOf<Checkers3DSpriteAtlas?>(null) }
    val soundsDownloading by Checkers3DRealSoundManager.isDownloading.collectAsState()

    LaunchedEffect(Unit) {
        Checkers3DRealSoundManager.warmUpAndDownload(context)
        atlas = withContext(Dispatchers.IO) { Checkers3DSpriteAtlas.load(context) }
    }

    var gameState by remember { mutableStateOf(CheckersGameState.initial()) }
    var history by remember { mutableStateOf<List<CheckersGameState>>(emptyList()) }
    var selectedSq by remember { mutableStateOf<Int?>(null) }
    var hintMove by remember { mutableStateOf<CheckersMove?>(null) }

    var vsAi by remember { mutableStateOf(true) }
    var humanPlaysWhite by remember { mutableStateOf(true) }
    var difficulty by remember { mutableStateOf(CheckersDifficulty.MEDIUM) }
    var flipped by remember { mutableStateOf(false) }
    var cameraMode by remember { mutableStateOf(CheckersCameraMode.TABLETOP_3D) }
    var boardTheme by remember { mutableStateOf(CheckersBoardTheme.ROYAL_WALNUT) }
    var soundEnabled by remember { mutableStateOf(ArcadeOfflineSoundBank.enabled) }
    var aiThinking by remember { mutableStateOf(false) }

    var activeAnim by remember { mutableStateOf<ActiveCheckersMoveAnim?>(null) }
    val animProgress = remember { Animatable(1f) }
    var captureFlashSq by remember { mutableStateOf<Int?>(null) }
    val captureFlashAnim = remember { Animatable(1f) }

    val legalMoves = remember(gameState) { ArcadeCheckersEngine.generateLegalMoves(gameState) }
    val mustCaptureNow = remember(legalMoves) { legalMoves.isNotEmpty() && legalMoves.first().capturedSq >= 0 }
    val forcedCaptureSources = remember(legalMoves, mustCaptureNow) {
        if (!mustCaptureNow) emptySet() else legalMoves.map { it.from }.toSet()
    }

    LaunchedEffect(gameState.forcedJumpFrom, gameState.whiteToMove, vsAi, humanPlaysWhite) {
        if (gameState.forcedJumpFrom >= 0 && (!vsAi || gameState.whiteToMove == humanPlaysWhite)) {
            selectedSq = gameState.forcedJumpFrom
        }
    }

    val selectedLegalMoves = remember(legalMoves, selectedSq) {
        if (selectedSq == null) emptyList() else legalMoves.filter { it.from == selectedSq }
    }

    val isGameOver = gameState.status in setOf(
        CheckersStatus.WHITE_WINS,
        CheckersStatus.BLACK_WINS,
        CheckersStatus.DRAW_NO_PROGRESS,
        CheckersStatus.DRAW_REPETITION
    )

    fun commitMove(move: CheckersMove, fromAi: Boolean = false) {
        val prevState = gameState
        val nextState = ArcadeCheckersEngine.applyMove(prevState, move)
        if (prevState.forcedJumpFrom < 0) {
            history = history + prevState
        }
        selectedSq = if (nextState.forcedJumpFrom >= 0 && (!vsAi || nextState.whiteToMove == humanPlaysWhite)) {
            nextState.forcedJumpFrom
        } else null
        hintMove = null
        gameState = nextState

        val isOverNow = nextState.status != CheckersStatus.PLAYING
        val soundKind = when {
            isOverNow -> Checkers3DRealSoundManager.SoundKind.GAME_END
            move.promotes -> Checkers3DRealSoundManager.SoundKind.CROWN
            move.capturedSq >= 0 -> Checkers3DRealSoundManager.SoundKind.CAPTURE
            fromAi -> Checkers3DRealSoundManager.SoundKind.MOVE_OPPONENT
            else -> Checkers3DRealSoundManager.SoundKind.MOVE_SELF
        }
        Checkers3DRealSoundManager.play(context, soundKind, soundEnabled)
        if (!fromAi || move.capturedSq >= 0 || move.promotes) {
            haptic.performHapticFeedback(
                if (move.capturedSq >= 0 || move.promotes) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove
            )
        }

        scope.launch {
            activeAnim = ActiveCheckersMoveAnim(move, isJump = move.capturedSq >= 0)
            animProgress.snapTo(0f)
            animProgress.animateTo(1f, animationSpec = tween(255, easing = FastOutSlowInEasing))
            activeAnim = null
        }
        if (move.capturedSq >= 0) {
            scope.launch {
                captureFlashSq = move.capturedSq
                captureFlashAnim.snapTo(0f)
                captureFlashAnim.animateTo(1f, animationSpec = tween(350))
                captureFlashSq = null
            }
        }
    }

    fun resetGame(newVsAi: Boolean = vsAi, playWhite: Boolean = humanPlaysWhite, playStartSfx: Boolean = true) {
        vsAi = newVsAi
        humanPlaysWhite = playWhite
        flipped = newVsAi && !playWhite
        gameState = CheckersGameState.initial()
        history = emptyList()
        selectedSq = null
        hintMove = null
        aiThinking = false
        activeAnim = null
        if (playStartSfx) {
            Checkers3DRealSoundManager.play(context, Checkers3DRealSoundManager.SoundKind.GAME_START, soundEnabled)
        }
    }

    fun undoLastTurn() {
        if (history.isEmpty() || aiThinking) return
        val stepsBack = if (vsAi && history.size >= 2 && gameState.whiteToMove == humanPlaysWhite && gameState.forcedJumpFrom < 0) 2 else 1
        val targetIndex = (history.size - stepsBack).coerceAtLeast(0)
        gameState = history[targetIndex]
        history = history.take(targetIndex)
        selectedSq = null
        hintMove = null
    }

    LaunchedEffect(gameState, vsAi, humanPlaysWhite, difficulty) {
        if (!vsAi || isGameOver || gameState.whiteToMove == humanPlaysWhite) {
            aiThinking = false
            return@LaunchedEffect
        }
        aiThinking = true
        delay(if (gameState.forcedJumpFrom >= 0) 310L else 280L)
        val chosen = withContext(Dispatchers.Default) {
            ArcadeCheckersEngine.findBestMove(gameState, difficulty)
        }
        aiThinking = false
        if (chosen != null) {
            commitMove(chosen, fromAi = true)
        }
    }

    val animatedTilt by animateFloatAsState(
        targetValue = cameraMode.tiltDeg,
        animationSpec = tween(400, easing = FastOutSlowInEasing),
        label = "checkersBoardTilt"
    )
    val infinitePulse = rememberInfiniteTransition(label = "checkersPulse")
    val pulseVal by infinitePulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(950), AnimRepeatMode.Reverse),
        label = "checkersPulseVal"
    )

    val topPlayerIsWhite = flipped
    val bottomPlayerIsWhite = !topPlayerIsWhite
    val matAdvWhite = remember(gameState.board) { ArcadeCheckersEngine.materialAdvantageWhite(gameState.board) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0E0D14), Color(0xFF171421), Color(0xFF0A090F))
                )
            )
            .padding(top = safeTopPad, bottom = safeBottomPad)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // --- 1. COMPACT TOP HEADER ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF23202E))
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(20.dp))
                }

                Column(
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (isEn) "3D Royal Checkers" else "דמקה תלת-ממד",
                        color = Color(0xFFF3D592),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (soundsDownloading) {
                            if (isEn) "Downloading real board sounds..." else "מוריד צלילי דמקה אמיתיים..."
                        } else {
                            buildCheckersStatusLabel(gameState, vsAi, humanPlaysWhite, aiThinking, mustCaptureNow, isEn)
                        },
                        color = if (mustCaptureNow && !isGameOver && !aiThinking) Color(0xFFFFB74D) else Color(0xFFC8D0E0),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        onClick = {
                            cameraMode = when (cameraMode) {
                                CheckersCameraMode.TABLETOP_3D -> CheckersCameraMode.CLASSIC_25D
                                CheckersCameraMode.CLASSIC_25D -> CheckersCameraMode.FLAT_2D
                                CheckersCameraMode.FLAT_2D -> CheckersCameraMode.TABLETOP_3D
                            }
                        },
                        shape = RoundedCornerShape(11.dp),
                        color = Color(0xFF262233),
                        border = BorderStroke(1.dp, Color(0x66E5BE72))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Rounded.ViewInAr, contentDescription = null, tint = Color(0xFFE5BE72), modifier = Modifier.size(15.dp))
                            Text(cameraMode.label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }

                    IconButton(
                        onClick = {
                            soundEnabled = !soundEnabled
                            ArcadeOfflineSoundBank.enabled = soundEnabled
                        },
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF23202E))
                    ) {
                        Icon(
                            imageVector = if (soundEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                            contentDescription = "Sound",
                            tint = if (soundEnabled) Color(0xFFE5BE72) else Color(0xFF777D8E),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // --- 2. SLEEK UNIFIED MODE / DIFFICULTY / THEME STRIP ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.weight(1f).height(38.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF1D1A28),
                    border = BorderStroke(1.dp, Color(0x2AFFFFFF))
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        CheckersSegmentPill(
                            selected = vsAi,
                            label = if (isEn) "vs AI" else "מול מחשב",
                            icon = Icons.Rounded.SmartToy,
                            onClick = { if (!vsAi) resetGame(newVsAi = true, playWhite = humanPlaysWhite) },
                            modifier = Modifier.weight(1f)
                        )
                        CheckersSegmentPill(
                            selected = !vsAi,
                            label = if (isEn) "2 Players" else "2 שחקנים",
                            icon = Icons.Rounded.People,
                            onClick = { if (vsAi) resetGame(newVsAi = false, playWhite = true) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (vsAi) {
                    Surface(
                        onClick = {
                            difficulty = when (difficulty) {
                                CheckersDifficulty.EASY -> CheckersDifficulty.MEDIUM
                                CheckersDifficulty.MEDIUM -> CheckersDifficulty.HARD
                                CheckersDifficulty.HARD -> CheckersDifficulty.EASY
                            }
                        },
                        modifier = Modifier.height(38.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF242031),
                        border = BorderStroke(1.dp, Color(0x55E5BE72))
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isEn) difficulty.labelEn else difficulty.labelHe,
                                color = Color(0xFFF3D592),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }

                Surface(
                    onClick = {
                        boardTheme = when (boardTheme) {
                            CheckersBoardTheme.ROYAL_WALNUT -> CheckersBoardTheme.EMERALD_MARBLE
                            CheckersBoardTheme.EMERALD_MARBLE -> CheckersBoardTheme.MIDNIGHT_OBSIDIAN
                            CheckersBoardTheme.MIDNIGHT_OBSIDIAN -> CheckersBoardTheme.ROYAL_WALNUT
                        }
                    },
                    modifier = Modifier.size(38.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF242031),
                    border = BorderStroke(1.dp, Color(0x33FFFFFF))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Palette, contentDescription = "Theme", tint = boardTheme.trimGold, modifier = Modifier.size(19.dp))
                    }
                }
            }

            // --- 3. CENTERED COHESIVE CHECKERS STAGE ---
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                val playerBarHeight = 42.dp
                val spacingTotal = 14.dp
                val maxBoardH = (maxHeight - (playerBarHeight * 2) - spacingTotal).coerceAtLeast(180.dp)
                val idealBoardH = (maxWidth * 1.04f).coerceAtMost(maxBoardH)

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    CheckersCapturedRow(
                        title = when {
                            !vsAi -> if (topPlayerIsWhite) (if (isEn) "White" else "לבן") else (if (isEn) "Black" else "שחור")
                            topPlayerIsWhite == humanPlaysWhite -> if (isEn) "You" else "אתה"
                            else -> if (isEn) "AI (${difficulty.labelEn})" else "בינה מלאכותית (${difficulty.labelHe})"
                        },
                        isWhitePlayer = topPlayerIsWhite,
                        isActiveTurn = !isGameOver && gameState.whiteToMove == topPlayerIsWhite,
                        capturedPieces = if (topPlayerIsWhite) gameState.capturedByWhite else gameState.capturedByBlack,
                        capturedAreWhite = !topPlayerIsWhite,
                        advantage = if (topPlayerIsWhite) matAdvWhite else -matAdvWhite,
                        atlas = atlas,
                        modifier = Modifier.fillMaxWidth().height(playerBarHeight)
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(idealBoardH),
                        contentAlignment = Alignment.Center
                    ) {
                        Checkers3DInteractiveBoard(
                            state = gameState,
                            atlas = atlas,
                            boardTheme = boardTheme,
                            tiltDeg = animatedTilt,
                            flipped = flipped,
                            selectedSq = selectedSq,
                            legalMovesForSelected = selectedLegalMoves,
                            forcedCaptureSources = if (!isGameOver && !aiThinking && (!vsAi || gameState.whiteToMove == humanPlaysWhite)) forcedCaptureSources else emptySet(),
                            hintMove = hintMove,
                            activeAnim = activeAnim,
                            animProgress = animProgress.value,
                            captureFlashSq = captureFlashSq,
                            captureFlashProgress = captureFlashAnim.value,
                            pulse = pulseVal,
                            onSquareTapped = { tappedSq ->
                                if (isGameOver || aiThinking) return@Checkers3DInteractiveBoard
                                if (vsAi && gameState.whiteToMove != humanPlaysWhite) return@Checkers3DInteractiveBoard

                                val matchingMove = selectedLegalMoves.firstOrNull { it.to == tappedSq }
                                if (matchingMove != null) {
                                    commitMove(matchingMove)
                                    return@Checkers3DInteractiveBoard
                                }

                                if (gameState.forcedJumpFrom >= 0) {
                                    selectedSq = gameState.forcedJumpFrom
                                    return@Checkers3DInteractiveBoard
                                }

                                val piece = gameState.board[tappedSq]
                                if (piece != 0 && (piece > 0) == gameState.whiteToMove) {
                                    val canMoveThis = legalMoves.any { it.from == tappedSq }
                                    if (canMoveThis) {
                                        selectedSq = if (selectedSq == tappedSq) null else tappedSq
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    } else if (forcedCaptureSources.isNotEmpty()) {
                                        selectedSq = forcedCaptureSources.first()
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                } else {
                                    selectedSq = null
                                }
                            }
                        )
                    }

                    CheckersCapturedRow(
                        title = when {
                            !vsAi -> if (bottomPlayerIsWhite) (if (isEn) "White" else "לבן") else (if (isEn) "Black" else "שחור")
                            bottomPlayerIsWhite == humanPlaysWhite -> if (isEn) "You" else "אתה"
                            else -> if (isEn) "AI (${difficulty.labelEn})" else "בינה מלאכותית (${difficulty.labelHe})"
                        },
                        isWhitePlayer = bottomPlayerIsWhite,
                        isActiveTurn = !isGameOver && gameState.whiteToMove == bottomPlayerIsWhite,
                        capturedPieces = if (bottomPlayerIsWhite) gameState.capturedByWhite else gameState.capturedByBlack,
                        capturedAreWhite = !bottomPlayerIsWhite,
                        advantage = if (bottomPlayerIsWhite) matAdvWhite else -matAdvWhite,
                        atlas = atlas,
                        modifier = Modifier.fillMaxWidth().height(playerBarHeight)
                    )
                }
            }

            // --- 4. UNIFIED BOTTOM ACTION DOCK ---
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF1C1927),
                border = BorderStroke(1.dp, Color(0x44E5BE72))
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CheckersDockButton(
                        icon = Icons.Rounded.Undo,
                        label = if (isEn) "Undo" else "בטל",
                        enabled = history.isNotEmpty() && !aiThinking,
                        onClick = { undoLastTurn() },
                        modifier = Modifier.weight(1f)
                    )
                    CheckersDockButton(
                        icon = Icons.Rounded.Lightbulb,
                        label = if (isEn) "Hint" else "רמז",
                        enabled = !isGameOver && !aiThinking,
                        onClick = {
                            scope.launch {
                                val best = withContext(Dispatchers.Default) {
                                    ArcadeCheckersEngine.findBestMove(gameState, CheckersDifficulty.HARD)
                                }
                                hintMove = best
                                selectedSq = best?.from
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    CheckersDockButton(
                        icon = Icons.Rounded.SwapVert,
                        label = if (isEn) "Flip" else "הפוך",
                        enabled = true,
                        onClick = {
                            if (vsAi && history.isEmpty()) {
                                resetGame(newVsAi = true, playWhite = !humanPlaysWhite, playStartSfx = false)
                            } else {
                                flipped = !flipped
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    CheckersDockButton(
                        icon = Icons.Rounded.Refresh,
                        label = if (isEn) "New" else "חדש",
                        enabled = true,
                        onClick = { resetGame(newVsAi = vsAi, playWhite = humanPlaysWhite) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // --- GAME OVER BANNER ---
        AnimatedVisibility(
            visible = isGameOver,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = Color(0xF0171420),
                border = BorderStroke(1.5.dp, Color(0xFFE5BE72)),
                shadowElevation = 16.dp,
                modifier = Modifier.padding(horizontal = 28.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 26.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.EmojiEvents,
                        contentDescription = null,
                        tint = Color(0xFFE5BE72),
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = buildCheckersStatusLabel(gameState, vsAi, humanPlaysWhite, false, false, isEn),
                        color = Color.White,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { resetGame(newVsAi = vsAi, playWhite = humanPlaysWhite) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFE5BE72),
                            contentColor = Color(0xFF1A1308)
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            text = if (isEn) "Play Again" else "משחק חדש",
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

// =====================================================================
// 3D INTERACTIVE CHECKERS BOARD CANVAS
// =====================================================================

@Composable
private fun Checkers3DInteractiveBoard(
    state: CheckersGameState,
    atlas: Checkers3DSpriteAtlas?,
    boardTheme: CheckersBoardTheme,
    tiltDeg: Float,
    flipped: Boolean,
    selectedSq: Int?,
    legalMovesForSelected: List<CheckersMove>,
    forcedCaptureSources: Set<Int>,
    hintMove: CheckersMove?,
    activeAnim: ActiveCheckersMoveAnim?,
    animProgress: Float,
    captureFlashSq: Int?,
    captureFlashProgress: Float,
    pulse: Float,
    onSquareTapped: (Int) -> Unit
) {
    val legalTargets = remember(legalMovesForSelected) {
        legalMovesForSelected.associateBy { it.to }
    }
    val coordPaint = remember {
        AndroidPaint().apply {
            isAntiAlias = true
            typeface = Typeface.DEFAULT_BOLD
            textAlign = AndroidPaint.Align.CENTER
        }
    }
    var latestProj by remember { mutableStateOf<CheckersBoard3DProjection?>(null) }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(flipped, tiltDeg, state, selectedSq, legalMovesForSelected) {
                detectTapGestures { offset ->
                    val proj = latestProj ?: return@detectTapGestures
                    val uv = proj.unproject(offset.x, offset.y) ?: return@detectTapGestures
                    if (uv.first < 0f || uv.first >= 8f || uv.second < 0f || uv.second >= 8f) return@detectTapGestures
                    val vc = uv.first.toInt()
                    val vr = uv.second.toInt()
                    val br = if (flipped) 7 - vr else vr
                    val bc = if (flipped) 7 - vc else vc
                    onSquareTapped(br * 8 + bc)
                }
            }
    ) {
        val proj = CheckersBoard3DProjection(size.width, size.height, tiltDeg)
        latestProj = proj

        val slabDepth = (proj.halfH * 0.11f) * (0.35f + 0.65f * (tiltDeg / 30f))
        val frameMargin = proj.frameMargin
        val fTL = proj.project(-frameMargin, -frameMargin)
        val fTR = proj.project(8f + frameMargin, -frameMargin)
        val fBR = proj.project(8f + frameMargin, 8f + frameMargin)
        val fBL = proj.project(-frameMargin, 8f + frameMargin)

        // Tabletop ambient drop shadow
        val shadowPath = Path().apply {
            moveTo(fBL.x - 6f, fBL.y + slabDepth + 4f)
            lineTo(fBR.x + 6f, fBR.y + slabDepth + 4f)
            lineTo(fBR.x + 14f, fBR.y + slabDepth + 18f)
            lineTo(fBL.x - 14f, fBL.y + slabDepth + 18f)
            close()
        }
        drawPath(shadowPath, color = Color(0x66000000))

        // 3D sculpted front slab
        val frontSlabPath = Path().apply {
            moveTo(fBL.x, fBL.y); lineTo(fBR.x, fBR.y)
            lineTo(fBR.x, fBR.y + slabDepth); lineTo(fBL.x, fBL.y + slabDepth); close()
        }
        drawPath(
            path = frontSlabPath,
            brush = Brush.verticalGradient(
                listOf(boardTheme.frameFront, boardTheme.frameBottom),
                startY = fBL.y, endY = fBL.y + slabDepth
            )
        )
        drawLine(
            color = boardTheme.trimGold.copy(alpha = 0.65f),
            start = Offset(fBL.x + 4f, fBL.y + slabDepth * 0.22f),
            end = Offset(fBR.x - 4f, fBR.y + slabDepth * 0.22f),
            strokeWidth = 2.2f
        )

        // Outer frame surface
        val framePath = Path().apply {
            moveTo(fTL.x, fTL.y); lineTo(fTR.x, fTR.y); lineTo(fBR.x, fBR.y); lineTo(fBL.x, fBL.y); close()
        }
        drawPath(
            path = framePath,
            brush = Brush.verticalGradient(listOf(boardTheme.frameTop, boardTheme.frameFront), startY = fTL.y, endY = fBL.y)
        )
        drawPath(framePath, color = boardTheme.trimGold.copy(alpha = 0.55f), style = Stroke(width = 2.4f))

        // 64 Perspective Squares
        for (vr in 0..7) {
            for (vc in 0..7) {
                val br = if (flipped) 7 - vr else vr
                val bc = if (flipped) 7 - vc else vc
                val sq = br * 8 + bc
                val isLight = (br + bc) % 2 == 0

                val p0 = proj.project(vc.toFloat(), vr.toFloat())
                val p1 = proj.project(vc + 1f, vr.toFloat())
                val p2 = proj.project(vc + 1f, vr + 1f)
                val p3 = proj.project(vc.toFloat(), vr + 1f)
                val sqPath = Path().apply {
                    moveTo(p0.x, p0.y); lineTo(p1.x, p1.y); lineTo(p2.x, p2.y); lineTo(p3.x, p3.y); close()
                }
                drawPath(sqPath, color = if (isLight) boardTheme.lightSq else boardTheme.darkSq)

                val depthShade = ((7 - vr) / 7f) * 0.09f
                if (depthShade > 0.005f) drawPath(sqPath, color = Color.Black.copy(alpha = depthShade))

                val lm = state.lastMove
                if (lm != null && (sq == lm.from || sq == lm.to)) {
                    drawPath(sqPath, color = Color(0x4CEAB308))
                }
                if (sq in forcedCaptureSources && sq != selectedSq) {
                    drawPath(sqPath, color = Color(0xFFF59E0B).copy(alpha = 0.25f + 0.22f * pulse))
                }
                if (sq == selectedSq) {
                    drawPath(sqPath, color = Color(0x80F5C451))
                    drawPath(sqPath, color = Color(0xFFFFE599), style = Stroke(width = 3f))
                }

                val legalMove = legalTargets[sq]
                if (legalMove != null) {
                    val center = proj.project(vc + 0.5f, vr + 0.52f)
                    val sw = proj.squareWidthAtV(vr + 0.5f)
                    val squash = cos(Math.toRadians(tiltDeg.toDouble())).toFloat().coerceIn(0.68f, 1f)
                    if (legalMove.capturedSq >= 0) {
                        val rx = sw * 0.40f
                        val ry = rx * squash
                        drawOval(
                            color = Color(0xDCEF4444),
                            topLeft = Offset(center.x - rx, center.y - ry),
                            size = Size(rx * 2f, ry * 2f),
                            style = Stroke(width = (sw * 0.09f).coerceAtLeast(3f))
                        )
                    } else {
                        val rx = sw * 0.18f
                        val ry = rx * squash
                        drawOval(
                            color = Color(0xDD1A1510),
                            topLeft = Offset(center.x - rx, center.y - ry + 2f),
                            size = Size(rx * 2f, ry * 2f)
                        )
                        drawOval(
                            color = Color(0xEEF6D37B),
                            topLeft = Offset(center.x - rx * 0.86f, center.y - ry * 0.86f),
                            size = Size(rx * 1.72f, ry * 1.72f)
                        )
                    }
                }
            }
        }

        // Inner gold border
        val g0 = proj.project(0f, 0f); val g1 = proj.project(8f, 0f)
        val g2 = proj.project(8f, 8f); val g3 = proj.project(0f, 8f)
        val gridBorder = Path().apply {
            moveTo(g0.x, g0.y); lineTo(g1.x, g1.y); lineTo(g2.x, g2.y); lineTo(g3.x, g3.y); close()
        }
        drawPath(gridBorder, color = boardTheme.trimGold.copy(alpha = 0.72f), style = Stroke(width = 2f))

        // Coordinates a-h & 1-8
        coordPaint.color = android.graphics.Color.argb(195, 232, 200, 134)
        coordPaint.textSize = (proj.halfW * 0.062f).coerceIn(17f, 28f)
        for (vc in 0..7) {
            val fileChar = ('a' + (if (flipped) 7 - vc else vc)).toString()
            val pos = proj.project(vc + 0.5f, 8.19f)
            drawContext.canvas.nativeCanvas.drawText(fileChar, pos.x, pos.y + coordPaint.textSize * 0.32f, coordPaint)
        }
        for (vr in 0..7) {
            val rankChar = (if (flipped) vr + 1 else 8 - vr).toString()
            val pos = proj.project(-0.17f, vr + 0.54f)
            drawContext.canvas.nativeCanvas.drawText(rankChar, pos.x, pos.y + coordPaint.textSize * 0.34f, coordPaint)
        }

        // Cyan Hint arrow
        if (hintMove != null) {
            val fVc = if (flipped) 7 - (hintMove.from % 8) else (hintMove.from % 8)
            val fVr = if (flipped) 7 - (hintMove.from / 8) else (hintMove.from / 8)
            val tVc = if (flipped) 7 - (hintMove.to % 8) else (hintMove.to % 8)
            val tVr = if (flipped) 7 - (hintMove.to / 8) else (hintMove.to / 8)
            val start = proj.project(fVc + 0.5f, fVr + 0.5f)
            val end = proj.project(tVc + 0.5f, tVr + 0.5f)
            drawLine(color = Color(0xDD38BDF8), start = start, end = end, strokeWidth = 9f, cap = StrokeCap.Round)
            drawCircle(color = Color(0xFF7DD3FC), radius = 11f, center = end)
        }

        // Capture golden impact ring
        if (captureFlashSq != null && captureFlashProgress < 1f) {
            val vc = if (flipped) 7 - (captureFlashSq % 8) else (captureFlashSq % 8)
            val vr = if (flipped) 7 - (captureFlashSq / 8) else (captureFlashSq / 8)
            val c = proj.project(vc + 0.5f, vr + 0.52f)
            val sw = proj.squareWidthAtV(vr + 0.5f)
            val r = sw * (0.25f + 0.65f * captureFlashProgress)
            drawCircle(
                color = Color(0xFFFBBF24).copy(alpha = (1f - captureFlashProgress) * 0.85f),
                radius = r,
                center = c,
                style = Stroke(width = 5f * (1f - captureFlashProgress))
            )
        }

        // Draw all standing 3D marble checkers in strict Back-to-Front Painter's Order
        val animToSq = activeAnim?.move?.to
        for (vr in 0..7) {
            for (vc in 0..7) {
                val br = if (flipped) 7 - vr else vr
                val bc = if (flipped) 7 - vc else vc
                val sq = br * 8 + bc
                if (sq == animToSq && activeAnim != null) continue
                val piece = state.board[sq]
                if (piece == 0) continue

                val isSelected = (sq == selectedSq)
                val liftPx = if (isSelected) (proj.squareWidthAtV(vr + 0.5f) * (0.16f + 0.05f * pulse)) else 0f
                drawStanding3DChecker(
                    proj = proj,
                    u = vc + 0.5f,
                    v = vr + 0.56f,
                    pieceCode = piece,
                    atlas = atlas,
                    liftPx = liftPx,
                    isSelected = isSelected
                )
            }
        }

        // Draw moving/jumping checker on top with smooth 3D parabolic hop arc!
        if (activeAnim != null) {
            val m = activeAnim.move
            val fromVc = if (flipped) 7 - (m.from % 8) else (m.from % 8)
            val fromVr = if (flipped) 7 - (m.from / 8) else (m.from / 8)
            val toVc = if (flipped) 7 - (m.to % 8) else (m.to % 8)
            val toVr = if (flipped) 7 - (m.to / 8) else (m.to / 8)

            val curU = fromVc + 0.5f + (toVc - fromVc) * animProgress
            val curV = fromVr + 0.56f + (toVr - fromVr) * animProgress
            val arcBase = if (activeAnim.isJump) 0.92f else 0.24f
            val liftPx = sin(animProgress * PI).toFloat() * proj.squareWidthAtV(curV) * arcBase
            val finalPiece = if (m.promotes) (if (m.piece > 0) 2 else -2) else m.piece

            drawStanding3DChecker(
                proj = proj,
                u = curU,
                v = curV,
                pieceCode = finalPiece,
                atlas = atlas,
                liftPx = liftPx,
                isSelected = false
            )
        }
    }
}

private fun DrawScope.drawStanding3DChecker(
    proj: CheckersBoard3DProjection,
    u: Float,
    v: Float,
    pieceCode: Int,
    atlas: Checkers3DSpriteAtlas?,
    liftPx: Float,
    isSelected: Boolean
) {
    val isWhite = pieceCode > 0
    val type = CheckersPieceType.fromCode(abs(pieceCode)) ?: return
    val base = proj.project(u, v)
    val sqW = proj.squareWidthAtV(v)

    val liftFactor = (liftPx / max(1f, sqW)).coerceIn(0f, 1.2f)
    val shadowScale = (1f - liftFactor * 0.22f).coerceIn(0.65f, 1f)
    val shadowAlpha = (1f - liftFactor * 0.45f).coerceIn(0.28f, 1f)

    // Layer A: Directional 3D cast shadow
    val castW = sqW * 0.86f * shadowScale
    val castH = sqW * 0.40f * shadowScale
    drawOval(
        color = Color.Black.copy(alpha = 0.28f * shadowAlpha),
        topLeft = Offset(base.x - castW * 0.38f + liftPx * 0.20f, base.y - castH * 0.36f + liftPx * 0.08f),
        size = Size(castW, castH)
    )

    // Layer B: Tight ambient occlusion base shadow
    val aoW = sqW * 0.78f * shadowScale
    val aoH = sqW * 0.34f * shadowScale
    drawOval(
        color = Color.Black.copy(alpha = 0.48f * shadowAlpha),
        topLeft = Offset(base.x - aoW * 0.5f, base.y - aoH * 0.44f),
        size = Size(aoW, aoH)
    )

    if (isSelected) {
        val ringW = sqW * 0.88f
        val ringH = sqW * 0.38f
        drawOval(
            color = Color(0xCCFFE082),
            topLeft = Offset(base.x - ringW * 0.5f, base.y - ringH * 0.44f),
            size = Size(ringW, ringH),
            style = Stroke(width = 2.6f)
        )
    }

    // Layer C: Nano Banana 3D Marble Checker Sprite
    val slice = atlas?.get(type, isWhite)
    if (slice != null) {
        val drawW = sqW * 0.85f
        val drawH = drawW / max(0.35f, slice.aspectRatio)
        val left = (base.x - drawW * 0.5f).roundToInt()
        val top = (base.y - drawH + sqW * 0.20f - liftPx).roundToInt()

        drawImage(
            image = slice.bitmap,
            dstOffset = IntOffset(left, top),
            dstSize = IntSize(drawW.roundToInt().coerceAtLeast(1), drawH.roundToInt().coerceAtLeast(1))
        )
    } else {
        val rx = sqW * 0.39f
        val ry = rx * 0.62f
        val layers = if (type == CheckersPieceType.KING) 2 else 1
        for (layer in 0 until layers) {
            val yOff = base.y - liftPx - layer * (rx * 0.44f)
            drawOval(
                color = Color(0xFFD4AF37),
                topLeft = Offset(base.x - rx, yOff - ry * 0.55f),
                size = Size(rx * 2f, ry * 1.15f)
            )
            drawOval(
                color = if (isWhite) Color(0xFFD8CCB4) else Color(0xFF1A1D24),
                topLeft = Offset(base.x - rx, yOff - ry * 0.72f),
                size = Size(rx * 2f, ry * 1.15f)
            )
            drawOval(
                brush = Brush.radialGradient(
                    colors = if (isWhite) listOf(Color(0xFFFFFDF8), Color(0xFFDCD0BA))
                    else listOf(Color(0xFF474C58), Color(0xFF12141A)),
                    center = Offset(base.x - rx * 0.25f, yOff - ry * 0.85f),
                    radius = rx * 1.3f
                ),
                topLeft = Offset(base.x - rx * 0.96f, yOff - ry * 1.04f),
                size = Size(rx * 1.92f, ry * 1.05f)
            )
            drawOval(
                color = Color(0xFFD4AF37),
                topLeft = Offset(base.x - rx * 0.65f, yOff - ry * 0.86f),
                size = Size(rx * 1.30f, ry * 0.68f),
                style = Stroke(width = 1.6f)
            )
        }
        if (type == CheckersPieceType.KING) {
            val crownY = base.y - liftPx - rx * 0.92f
            drawCircle(color = Color(0xFFF3D592), radius = rx * 0.26f, center = Offset(base.x, crownY))
        }
    }
}

// =====================================================================
// IDENTICAL UI SUBCOMPONENTS
// =====================================================================

@Composable
private fun CheckersCapturedRow(
    title: String,
    isWhitePlayer: Boolean,
    isActiveTurn: Boolean,
    capturedPieces: List<Int>,
    capturedAreWhite: Boolean,
    advantage: Int,
    atlas: Checkers3DSpriteAtlas?,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(13.dp),
        color = if (isActiveTurn) Color(0xFF262133) else Color(0xFF171521),
        border = BorderStroke(
            width = if (isActiveTurn) 1.2.dp else 0.7.dp,
            color = if (isActiveTurn) Color(0xFFE5BE72) else Color(0x28FFFFFF)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(if (isWhitePlayer) Color(0xFFF6EFE0) else Color(0xFF232630))
                    .border(1.2.dp, Color(0xFFE5BE72), CircleShape)
            )
            Text(
                text = title,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy((-5).dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                capturedPieces.take(12).forEach { code ->
                    val type = CheckersPieceType.fromCode(code)
                    val slice = type?.let { atlas?.get(it, capturedAreWhite) }
                    if (slice != null) {
                        Image(
                            bitmap = slice.bitmap,
                            contentDescription = null,
                            modifier = Modifier.size(21.dp),
                            contentScale = ContentScale.Fit
                        )
                    } else if (type != null) {
                        Text(type.symbol, fontSize = 14.sp, color = Color(0xFFD5DCE8))
                    }
                }
            }
            if (advantage > 0) {
                Surface(shape = RoundedCornerShape(7.dp), color = Color(0x33E5BE72)) {
                    Text(
                        text = "+$advantage",
                        color = Color(0xFFF3D592),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CheckersSegmentPill(
    selected: Boolean,
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) Color(0xFFE5BE72) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) Color(0xFF1A140B) else Color(0xFFC5CDDC),
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                color = if (selected) Color(0xFF1A140B) else Color.White,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CheckersDockButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 5.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) Color(0xFFF3D592) else Color(0xFF565B69),
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = if (enabled) Color.White else Color(0xFF5E6473),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun buildCheckersStatusLabel(
    state: CheckersGameState,
    vsAi: Boolean,
    humanPlaysWhite: Boolean,
    aiThinking: Boolean,
    mustCaptureNow: Boolean,
    isEn: Boolean
): String {
    if (aiThinking) return if (isEn) "AI is thinking..." else "המחשב חושב..."
    return when (state.status) {
        CheckersStatus.WHITE_WINS -> if (isEn) "Victory • White Wins!" else "ניצחון! הלבן ניצח"
        CheckersStatus.BLACK_WINS -> if (isEn) "Victory • Black Wins!" else "ניצחון! השחור ניצח"
        CheckersStatus.DRAW_NO_PROGRESS -> if (isEn) "Draw • No Progress" else "תיקו • ללא התקדמות"
        CheckersStatus.DRAW_REPETITION -> if (isEn) "Draw • Repetition" else "תיקו • חזרה משולשת"
        CheckersStatus.PLAYING -> {
            if (state.forcedJumpFrom >= 0) {
                if (isEn) "Multi-Jump! Capture again" else "אכילה נוספת! המשך לקפוץ"
            } else if (mustCaptureNow) {
                if (isEn) "Mandatory Capture!" else "חובת אכילה!"
            } else if (vsAi) {
                if (state.whiteToMove == humanPlaysWhite) {
                    if (isEn) "Your turn" else "תורך לשחק"
                } else {
                    if (isEn) "AI's turn" else "תור המחשב"
                }
            } else {
                if (state.whiteToMove) {
                    if (isEn) "White to move" else "תור הלבן"
                } else {
                    if (isEn) "Black to move" else "תור השחור"
                }
            }
        }
    }
}
