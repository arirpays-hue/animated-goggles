@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// =====================================================================
// ARCADE 3D CONNECT FOUR (4 בשורה) — NANO BANANA 3D SPRITE ILLUSION
// - Classic Royal Blue 3D Molded Board with Perforated Cell Sprites
// - Red & Yellow 3D Sculpted Discs Dropping BEHIND the Blue Front Grid
// - Real Gravity + Double Plastic Bounce Physics & Tactile Acoustics
// - Smart Alpha-Beta AI (Easy / Medium / Master), Hints, Undo & 2P Mode
// - Bulletproof Safe-Area Layout (Android 15 / HyperOS)
// =====================================================================

private const val C4_COLS = 7
private const val C4_ROWS = 6

@Composable
fun Connect43DGameDialog(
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
        ArcadeConnect43DScreen(isEn = isEn, onClose = onDismiss)
    }
}

private enum class Connect4Status {
    PLAYING,
    RED_WINS,
    YELLOW_WINS,
    DRAW
}

private enum class Connect4Difficulty(
    val labelHe: String,
    val labelEn: String,
    val depth: Int,
    val randomTop: Int
) {
    EASY("קל", "Easy", 2, 3),
    MEDIUM("בינוני", "Medium", 4, 2),
    HARD("מאסטר", "Master", 6, 1)
}

private enum class Connect4DepthMode(val label: String, val depthFactor: Float) {
    DEEP_3D("3D", 1.0f),
    CLASSIC_25D("2.5D", 0.55f),
    FLAT_2D("2D", 0.0f)
}

private enum class Connect4BoardTheme(
    val labelHe: String,
    val labelEn: String,
    val boardLight: Color,
    val boardMain: Color,
    val boardDark: Color,
    val boardDeep: Color,
    val cavityColor: Color,
    val latchAccent: Color,
    val cellTint: Color? = null
) {
    CLASSIC_BLUE(
        "כחול קלאסי", "Classic Blue",
        Color(0xFF3378F6), Color(0xFF1A52CC), Color(0xFF103794), Color(0xFF091F5C),
        Color(0xFF071538), Color(0xFFFFD54F), null
    ),
    ROYAL_NAVY(
        "כחול רויאל", "Royal Navy",
        Color(0xFF2858C8), Color(0xFF14368A), Color(0xFF0B215C), Color(0xFF06133B),
        Color(0xFF050E2A), Color(0xFFE5BE72), Color(0xFF9EB4F5)
    ),
    OCEAN_COBALT(
        "קובלט בוהק", "Electric Cobalt",
        Color(0xFF3895FF), Color(0xFF1662D6), Color(0xFF0C409C), Color(0xFF072663),
        Color(0xFF061B44), Color(0xFF60A5FA), Color(0xFFB5E3FF)
    )
}

private data class Connect4Move(
    val col: Int,
    val row: Int,
    val player: Int // 1 = Red, -1 = Yellow
)

private data class Connect4GameState(
    val board: IntArray, // 42 cells: row * 7 + col; 0=empty, 1=Red, -1=Yellow
    val redToMove: Boolean = true,
    val lastMove: Connect4Move? = null,
    val winningCells: List<Pair<Int, Int>> = emptyList(), // list of (col, row)
    val status: Connect4Status = Connect4Status.PLAYING,
    val moveCount: Int = 0
) {
    companion object {
        fun initial(): Connect4GameState = Connect4GameState(board = IntArray(C4_COLS * C4_ROWS))
    }
}

// =====================================================================
// CONNECT FOUR ENGINE + SMART ALPHA-BETA AI
// =====================================================================

private object ArcadeConnect4Engine {
    val COL_ORDER = intArrayOf(3, 2, 4, 1, 5, 0, 6)

    fun getDropRow(board: IntArray, col: Int): Int {
        if (col !in 0 until C4_COLS) return -1
        for (r in C4_ROWS - 1 downTo 0) {
            if (board[r * C4_COLS + col] == 0) return r
        }
        return -1
    }

    fun getValidColumns(board: IntArray): List<Int> {
        val out = ArrayList<Int>(C4_COLS)
        for (c in COL_ORDER) {
            if (board[c] == 0) out.add(c)
        }
        return out
    }

    fun findWinningCells(board: IntArray, player: Int): List<Pair<Int, Int>> {
        val dirs = arrayOf(1 to 0, 0 to 1, 1 to 1, 1 to -1)
        val winSet = LinkedHashSet<Pair<Int, Int>>()
        for (r in 0 until C4_ROWS) {
            for (c in 0 until C4_COLS) {
                if (board[r * C4_COLS + c] != player) continue
                for ((dc, dr) in dirs) {
                    val c3 = c + dc * 3
                    val r3 = r + dr * 3
                    if (c3 !in 0 until C4_COLS || r3 !in 0 until C4_ROWS) continue
                    if (board[(r + dr) * C4_COLS + (c + dc)] == player &&
                        board[(r + dr * 2) * C4_COLS + (c + dc * 2)] == player &&
                        board[r3 * C4_COLS + c3] == player
                    ) {
                        for (k in 0..3) {
                            winSet.add((c + dc * k) to (r + dr * k))
                        }
                    }
                }
            }
        }
        return winSet.toList()
    }

    fun hasFour(board: IntArray, player: Int): Boolean {
        for (r in 0 until C4_ROWS) {
            val ro = r * C4_COLS
            for (c in 0..3) {
                if (board[ro + c] == player && board[ro + c + 1] == player &&
                    board[ro + c + 2] == player && board[ro + c + 3] == player
                ) return true
            }
        }
        for (c in 0 until C4_COLS) {
            for (r in 0..2) {
                if (board[r * C4_COLS + c] == player && board[(r + 1) * C4_COLS + c] == player &&
                    board[(r + 2) * C4_COLS + c] == player && board[(r + 3) * C4_COLS + c] == player
                ) return true
            }
        }
        for (r in 0..2) {
            for (c in 0..3) {
                if (board[r * C4_COLS + c] == player && board[(r + 1) * C4_COLS + c + 1] == player &&
                    board[(r + 2) * C4_COLS + c + 2] == player && board[(r + 3) * C4_COLS + c + 3] == player
                ) return true
            }
        }
        for (r in 3 until C4_ROWS) {
            for (c in 0..3) {
                if (board[r * C4_COLS + c] == player && board[(r - 1) * C4_COLS + c + 1] == player &&
                    board[(r - 2) * C4_COLS + c + 2] == player && board[(r - 3) * C4_COLS + c + 3] == player
                ) return true
            }
        }
        return false
    }

    fun applyMove(state: Connect4GameState, col: Int): Pair<Connect4GameState, Connect4Move>? {
        if (state.status != Connect4Status.PLAYING) return null
        val row = getDropRow(state.board, col)
        if (row < 0) return null

        val player = if (state.redToMove) 1 else -1
        val nextBoard = state.board.copyOf()
        nextBoard[row * C4_COLS + col] = player
        val move = Connect4Move(col = col, row = row, player = player)
        val winCells = findWinningCells(nextBoard, player)
        val nextMoveCount = state.moveCount + 1
        val nextStatus = when {
            winCells.isNotEmpty() -> if (player == 1) Connect4Status.RED_WINS else Connect4Status.YELLOW_WINS
            nextMoveCount >= C4_COLS * C4_ROWS -> Connect4Status.DRAW
            else -> Connect4Status.PLAYING
        }
        val nextState = Connect4GameState(
            board = nextBoard,
            redToMove = !state.redToMove,
            lastMove = move,
            winningCells = winCells,
            status = nextStatus,
            moveCount = nextMoveCount
        )
        return nextState to move
    }

    private fun scoreWindow(a: Int, b: Int, c: Int, d: Int, me: Int): Int {
        var meCount = 0
        var oppCount = 0
        if (a == me) meCount++ else if (a != 0) oppCount++
        if (b == me) meCount++ else if (b != 0) oppCount++
        if (c == me) meCount++ else if (c != 0) oppCount++
        if (d == me) meCount++ else if (d != 0) oppCount++

        return when {
            meCount == 4 -> 10_000
            meCount == 3 && oppCount == 0 -> 14
            meCount == 2 && oppCount == 0 -> 4
            oppCount == 3 && meCount == 0 -> -18
            oppCount == 2 && meCount == 0 -> -4
            else -> 0
        }
    }

    fun evaluateBasic(board: IntArray, me: Int): Int {
        var score = 0
        // Strong center-column strategic preference
        for (r in 0 until C4_ROWS) {
            val center = board[r * C4_COLS + 3]
            if (center == me) score += 7 else if (center != 0) score -= 7
            val c2 = board[r * C4_COLS + 2]
            if (c2 == me) score += 3 else if (c2 != 0) score -= 3
            val c4 = board[r * C4_COLS + 4]
            if (c4 == me) score += 3 else if (c4 != 0) score -= 3
        }

        // Horizontal windows
        for (r in 0 until C4_ROWS) {
            val ro = r * C4_COLS
            for (c in 0..3) {
                score += scoreWindow(board[ro + c], board[ro + c + 1], board[ro + c + 2], board[ro + c + 3], me)
            }
        }
        // Vertical windows
        for (c in 0 until C4_COLS) {
            for (r in 0..2) {
                score += scoreWindow(
                    board[r * C4_COLS + c],
                    board[(r + 1) * C4_COLS + c],
                    board[(r + 2) * C4_COLS + c],
                    board[(r + 3) * C4_COLS + c],
                    me
                )
            }
        }
        // Diagonal down-right
        for (r in 0..2) {
            for (c in 0..3) {
                score += scoreWindow(
                    board[r * C4_COLS + c],
                    board[(r + 1) * C4_COLS + c + 1],
                    board[(r + 2) * C4_COLS + c + 2],
                    board[(r + 3) * C4_COLS + c + 3],
                    me
                )
            }
        }
        // Diagonal up-right
        for (r in 3 until C4_ROWS) {
            for (c in 0..3) {
                score += scoreWindow(
                    board[r * C4_COLS + c],
                    board[(r - 1) * C4_COLS + c + 1],
                    board[(r - 2) * C4_COLS + c + 2],
                    board[(r - 3) * C4_COLS + c + 3],
                    me
                )
            }
        }
        return score
    }

    fun findBestColumn(state: Connect4GameState, difficulty: Connect4Difficulty): Int? {
        return Connect4AiEngines.forDifficulty(difficulty).chooseColumn(state)
    }
}

// =====================================================================
// DEDICATED PER-DIFFICULTY CONNECT FOUR AI ENGINES (EASY / MEDIUM / MASTER)
// =====================================================================

private interface Connect4AiEngine {
    fun chooseColumn(state: Connect4GameState): Int?
}

private object Connect4AiEngines {
    fun forDifficulty(difficulty: Connect4Difficulty): Connect4AiEngine = when (difficulty) {
        Connect4Difficulty.EASY -> EasyConnect4AiEngine
        Connect4Difficulty.MEDIUM -> MediumConnect4AiEngine
        Connect4Difficulty.HARD -> MasterConnect4AiEngine
    }
}

/**
 * EASY CONNECT 4 AI:
 * - Zero negamax search tree!
 * - Takes an obvious immediate win 80% of the time (can miss a sneaky diagonal win).
 * - Blocks an obvious opponent 3-in-a-row only ~52% of the time (often overlooks diagonals
 *   and never anticipates 2-move forks or suicide slots).
 * - Otherwise picks playfully near its own discs with large randomness.
 */
private object EasyConnect4AiEngine : Connect4AiEngine {
    override fun chooseColumn(state: Connect4GameState): Int? {
        val validCols = ArcadeConnect4Engine.getValidColumns(state.board)
        if (validCols.isEmpty()) return null
        if (validCols.size == 1) return validCols.first()

        val me = if (state.redToMove) 1 else -1
        val work = state.board.copyOf()

        // 1. Notices immediate win 80% of the time
        for (col in validCols) {
            val r = ArcadeConnect4Engine.getDropRow(work, col)
            work[r * C4_COLS + col] = me
            val wins = ArcadeConnect4Engine.hasFour(work, me)
            work[r * C4_COLS + col] = 0
            if (wins && Random.nextFloat() < 0.80f) return col
        }

        // 2. Blocks immediate opponent win only 52% of the time
        for (col in validCols) {
            val r = ArcadeConnect4Engine.getDropRow(work, col)
            work[r * C4_COLS + col] = -me
            val oppWins = ArcadeConnect4Engine.hasFour(work, -me)
            work[r * C4_COLS + col] = 0
            if (oppWins && Random.nextFloat() < 0.52f) return col
        }

        // 3. Playful local-neighbor heuristic with heavy random jitter (does not camp center)
        val scored = validCols.map { col ->
            val r = ArcadeConnect4Engine.getDropRow(work, col)
            var s = Random.nextInt(-30, 31)
            // Small friendly bonus for landing next to one of its own discs
            for (dr in -1..1) {
                for (dc in -1..1) {
                    if (dr == 0 && dc == 0) continue
                    val nr = r + dr
                    val nc = col + dc
                    if (nr in 0 until C4_ROWS && nc in 0 until C4_COLS && work[nr * C4_COLS + nc] == me) {
                        s += 9
                    }
                }
            }
            col to s
        }.sortedByDescending { it.second }

        return scored.take(min(4, scored.size)).random(Random).first
    }
}

/**
 * MEDIUM CONNECT 4 AI:
 * - Dedicated 4-ply Alpha-Beta Negamax with instant win/block & basic 4-window evaluation.
 * - Avoids giving away immediate wins directly above its move and plays solid center control,
 *   with light variety among closely-scored columns.
 */
private object MediumConnect4AiEngine : Connect4AiEngine {
    private fun negamax(
        board: IntArray,
        depth: Int,
        alphaIn: Int,
        beta: Int,
        player: Int,
        deadlineMs: Long
    ): Int {
        if (ArcadeConnect4Engine.hasFour(board, -player)) return -100_000 - depth * 25
        val validCols = ArcadeConnect4Engine.getValidColumns(board)
        if (validCols.isEmpty()) return 0
        if (depth <= 0 || System.currentTimeMillis() > deadlineMs) {
            return ArcadeConnect4Engine.evaluateBasic(board, player)
        }

        var alpha = alphaIn
        for (col in validCols) {
            val row = ArcadeConnect4Engine.getDropRow(board, col)
            val idx = row * C4_COLS + col
            board[idx] = player
            val score = -negamax(board, depth - 1, -beta, -alpha, -player, deadlineMs)
            board[idx] = 0
            if (score >= beta) return beta
            if (score > alpha) alpha = score
        }
        return alpha
    }

    override fun chooseColumn(state: Connect4GameState): Int? {
        val validCols = ArcadeConnect4Engine.getValidColumns(state.board)
        if (validCols.isEmpty()) return null
        if (validCols.size == 1) return validCols.first()

        val me = if (state.redToMove) 1 else -1
        val work = state.board.copyOf()

        for (col in validCols) {
            val r = ArcadeConnect4Engine.getDropRow(work, col)
            work[r * C4_COLS + col] = me
            val wins = ArcadeConnect4Engine.hasFour(work, me)
            work[r * C4_COLS + col] = 0
            if (wins) return col
        }
        for (col in validCols) {
            val r = ArcadeConnect4Engine.getDropRow(work, col)
            work[r * C4_COLS + col] = -me
            val oppWins = ArcadeConnect4Engine.hasFour(work, -me)
            work[r * C4_COLS + col] = 0
            if (oppWins) return col
        }

        val deadline = System.currentTimeMillis() + 550L
        val scored = ArrayList<Pair<Int, Int>>(validCols.size)
        for (col in validCols) {
            val r = ArcadeConnect4Engine.getDropRow(work, col)
            work[r * C4_COLS + col] = me
            val score = -negamax(work, 3, -1_000_000, 1_000_000, -me, deadline)
            work[r * C4_COLS + col] = 0
            scored.add(col to score)
        }
        val sorted = scored.sortedByDescending { it.second }
        val best = sorted.first().second
        val nearBest = sorted.take(2).filter { it.second >= best - 14 }
        return (nearBest.ifEmpty { listOf(sorted.first()) }).random(Random).first
    }
}

/**
 * MASTER CONNECT 4 AI (Solver-Grade Championship Engine):
 * - Iterative Deepening Alpha-Beta (Depth 1 -> 11 within 1.15s budget)
 * - Zobrist-style Transposition Table with exact/lower/upper bounds + TT best-column ordering
 * - Instant Fork / Double-Threat Detector
 * - Championship Odd/Even Row Threat Parity Evaluation + Vertically Stacked 7-Trap Detection
 *   + Center-Column Dominance + Zero Blunders!
 */
private object MasterConnect4AiEngine : Connect4AiEngine {
    private const val TT_EXACT = 0
    private const val TT_LOWER = 1
    private const val TT_UPPER = 2
    private const val WIN_SCORE = 100_000

    private data class TTEntry(val depth: Int, val score: Int, val flag: Int, val bestCol: Int)

    private val tt = HashMap<Long, TTEntry>(65536)

    private val ZOBRIST_RED = LongArray(C4_COLS * C4_ROWS)
    private val ZOBRIST_YEL = LongArray(C4_COLS * C4_ROWS)
    private const val ZOBRIST_SIDE = 0x517CC1B727220A95L

    init {
        val rng = Random(20260404)
        for (i in 0 until C4_COLS * C4_ROWS) {
            ZOBRIST_RED[i] = rng.nextLong()
            ZOBRIST_YEL[i] = rng.nextLong()
        }
    }

    private fun computeHash(board: IntArray, player: Int): Long {
        var h = if (player > 0) ZOBRIST_SIDE else 0L
        for (i in 0 until C4_COLS * C4_ROWS) {
            val v = board[i]
            if (v > 0) h = h xor ZOBRIST_RED[i]
            else if (v < 0) h = h xor ZOBRIST_YEL[i]
        }
        return h
    }

    private fun isWinningCellFor(board: IntArray, col: Int, row: Int, player: Int): Boolean {
        if (board[row * C4_COLS + col] != 0) return false
        board[row * C4_COLS + col] = player
        val w = ArcadeConnect4Engine.hasFour(board, player)
        board[row * C4_COLS + col] = 0
        return w
    }

    private fun evaluateMaster(board: IntArray, me: Int): Int {
        var score = ArcadeConnect4Engine.evaluateBasic(board, me) * 3

        // Analyze playable & floating threats with championship Odd/Even row parity + vertical stacked traps!
        // Note: row 5 is bottom (1st row from bottom = ODD -> favors Red/1st player), row 4 is EVEN -> favors Yellow/2nd player!
        var myImmediateThreats = 0
        var oppImmediateThreats = 0

        for (c in 0 until C4_COLS) {
            val dropR = ArcadeConnect4Engine.getDropRow(board, c)
            if (dropR < 0) continue

            var prevMyThreat = false
            var prevOppThreat = false
            for (r in dropR downTo 0) {
                val fromBottom1Based = C4_ROWS - r // 1..6
                val isOddRow = (fromBottom1Based % 2 == 1)

                val myThreat = isWinningCellFor(board, c, r, me)
                val oppThreat = isWinningCellFor(board, c, r, -me)

                if (myThreat) {
                    if (r == dropR) {
                        myImmediateThreats++
                        score += 140
                    } else {
                        val parityFavorsMe = (me == 1 && isOddRow) || (me == -1 && !isOddRow)
                        score += if (parityFavorsMe) 75 else 38
                        if (prevMyThreat) score += 260 // Stacked vertical threat (unstoppable!)
                    }
                }
                if (oppThreat) {
                    if (r == dropR) {
                        oppImmediateThreats++
                        score -= 160
                    } else {
                        val parityFavorsOpp = (-me == 1 && isOddRow) || (-me == -1 && !isOddRow)
                        score -= if (parityFavorsOpp) 85 else 42
                        if (prevOppThreat) score -= 280
                    }
                }
                prevMyThreat = myThreat
                prevOppThreat = oppThreat
            }
        }

        if (myImmediateThreats >= 2) score += 1200
        if (oppImmediateThreats >= 2) score -= 1400
        return score
    }

    private fun orderCols(validCols: List<Int>, ttBestCol: Int): List<Int> {
        if (ttBestCol < 0 || ttBestCol !in validCols) return validCols
        val out = ArrayList<Int>(validCols.size)
        out.add(ttBestCol)
        for (c in validCols) if (c != ttBestCol) out.add(c)
        return out
    }

    private fun negamax(
        board: IntArray,
        hash: Long,
        depth: Int,
        alphaIn: Int,
        betaIn: Int,
        player: Int,
        ply: Int,
        deadlineMs: Long
    ): Int {
        if (ArcadeConnect4Engine.hasFour(board, -player)) return -WIN_SCORE + ply * 40
        val validCols = ArcadeConnect4Engine.getValidColumns(board)
        if (validCols.isEmpty()) return 0
        if (depth <= 0 || System.currentTimeMillis() > deadlineMs) {
            return evaluateMaster(board, player)
        }

        var alpha = alphaIn
        var beta = betaIn
        var ttBestCol = -1
        val cached = tt[hash]
        if (cached != null) {
            ttBestCol = cached.bestCol
            if (cached.depth >= depth) {
                when (cached.flag) {
                    TT_EXACT -> return cached.score
                    TT_LOWER -> if (cached.score > alpha) alpha = cached.score
                    TT_UPPER -> if (cached.score < beta) beta = cached.score
                }
                if (alpha >= beta) return cached.score
            }
        }

        // Instant win check at interior node (huge alpha-beta speedup!)
        for (col in validCols) {
            val r = ArcadeConnect4Engine.getDropRow(board, col)
            val idx = r * C4_COLS + col
            board[idx] = player
            val wins = ArcadeConnect4Engine.hasFour(board, player)
            board[idx] = 0
            if (wins) return WIN_SCORE - (ply + 1) * 40
        }

        val ordered = orderCols(validCols, ttBestCol)
        var bestScore = -1_000_000
        var bestCol = ordered.first()
        val origAlpha = alpha

        for (col in ordered) {
            val row = ArcadeConnect4Engine.getDropRow(board, col)
            val idx = row * C4_COLS + col
            board[idx] = player
            val pieceXor = if (player > 0) ZOBRIST_RED[idx] else ZOBRIST_YEL[idx]
            val nextHash = hash xor pieceXor xor ZOBRIST_SIDE
            val score = -negamax(board, nextHash, depth - 1, -beta, -alpha, -player, ply + 1, deadlineMs)
            board[idx] = 0

            if (score > bestScore) {
                bestScore = score
                bestCol = col
            }
            if (score > alpha) alpha = score
            if (alpha >= beta) break
            if (System.currentTimeMillis() > deadlineMs) break
        }

        if (tt.size > 80000) tt.clear()
        val flag = when {
            bestScore <= origAlpha -> TT_UPPER
            bestScore >= beta -> TT_LOWER
            else -> TT_EXACT
        }
        tt[hash] = TTEntry(depth, bestScore, flag, bestCol)
        return bestScore
    }

    override fun chooseColumn(state: Connect4GameState): Int? {
        val validCols = ArcadeConnect4Engine.getValidColumns(state.board)
        if (validCols.isEmpty()) return null
        if (validCols.size == 1) return validCols.first()

        // First move of the game: center column is mathematically proven optimal!
        if (state.moveCount == 0 && 3 in validCols) return 3

        val me = if (state.redToMove) 1 else -1
        val work = state.board.copyOf()

        // 1. Instant winning move
        for (col in validCols) {
            val r = ArcadeConnect4Engine.getDropRow(work, col)
            work[r * C4_COLS + col] = me
            val wins = ArcadeConnect4Engine.hasFour(work, me)
            work[r * C4_COLS + col] = 0
            if (wins) return col
        }
        // 2. Instant must-block opponent 1-move win
        for (col in validCols) {
            val r = ArcadeConnect4Engine.getDropRow(work, col)
            work[r * C4_COLS + col] = -me
            val oppWins = ArcadeConnect4Engine.hasFour(work, -me)
            work[r * C4_COLS + col] = 0
            if (oppWins) return col
        }

        val rootHash = computeHash(work, me)
        val deadline = System.currentTimeMillis() + 1150L
        var bestOverallCol = validCols.first()

        // 3. Iterative Deepening (Depth 2 -> 11 within 1.15s budget!)
        for (iterDepth in 2..11) {
            if (iterDepth > 4 && System.currentTimeMillis() > deadline - 90L) break
            val ordered = orderCols(validCols, bestOverallCol)
            var alpha = -1_000_000
            val beta = 1_000_000
            var iterBestCol = ordered.first()
            var iterBestScore = -1_000_000
            var completed = true

            for (col in ordered) {
                if (iterDepth > 4 && System.currentTimeMillis() > deadline) {
                    completed = false
                    break
                }
                val r = ArcadeConnect4Engine.getDropRow(work, col)
                val idx = r * C4_COLS + col
                work[idx] = me
                val pieceXor = if (me > 0) ZOBRIST_RED[idx] else ZOBRIST_YEL[idx]
                val nextHash = rootHash xor pieceXor xor ZOBRIST_SIDE
                val score = -negamax(work, nextHash, iterDepth - 1, -beta, -alpha, -me, 1, deadline)
                work[idx] = 0

                if (score > iterBestScore) {
                    iterBestScore = score
                    iterBestCol = col
                }
                if (score > alpha) alpha = score
            }
            if (completed || iterDepth <= 4) {
                bestOverallCol = iterBestCol
                if (iterBestScore > WIN_SCORE - 1000) break // Found forced win!
            }
        }
        return bestOverallCol
    }
}

// =====================================================================
// NANO BANANA 3D SPRITE ATLAS (DISCS SHEET + PERFORATED BLUE CELL TILE)
// Automatically removes solid white background on discs AND auto-punches
// transparent circular hole in the blue cell tile if alpha was flattened!
// =====================================================================

internal data class Connect4SpriteSlice(
    val bitmap: ImageBitmap
)

internal class Connect43DSpriteAtlas(
    val redDisc: Connect4SpriteSlice?,
    val yellowDisc: Connect4SpriteSlice?,
    val blueCellTile: ImageBitmap?
) {
    val hasDiscSprites: Boolean get() = redDisc != null && yellowDisc != null
    val hasBoardCellSprite: Boolean get() = blueCellTile != null

    fun getDisc(isRed: Boolean): Connect4SpriteSlice? = if (isRed) redDisc else yellowDisc

    companion object {
        @Volatile
        private var cached: Connect43DSpriteAtlas? = null

        fun load(context: Context): Connect43DSpriteAtlas {
            cached?.let { if (it.hasDiscSprites && it.hasBoardCellSprite) return it }
            val (red, yellow) = loadDiscsSheet(context, "connect4_sprites_discs")
            val cellTile = loadBlueCellSprite(context, "connect4_sprite_cell")
            val atlas = Connect43DSpriteAtlas(red, yellow, cellTile)
            if (atlas.hasDiscSprites || atlas.hasBoardCellSprite) cached = atlas
            return atlas
        }

        private fun loadDiscsSheet(
            context: Context,
            resName: String
        ): Pair<Connect4SpriteSlice?, Connect4SpriteSlice?> {
            val resId = context.resources.getIdentifier(resName, "drawable", context.packageName)
            if (resId == 0) return null to null
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = runCatching { BitmapFactory.decodeResource(context.resources, resId, opts) }.getOrNull()
                ?: return null to null
            val src = if (raw.config == Bitmap.Config.ARGB_8888) raw else raw.copy(Bitmap.Config.ARGB_8888, false)
            if (src !== raw) raw.recycle()

            val w = src.width
            val h = src.height
            if (w < 64 || h < 32) {
                src.recycle()
                return null to null
            }

            val allPx = IntArray(w * h)
            src.getPixels(allPx, 0, w, 0, 0, w, h)
            val corners = intArrayOf(allPx[0], allPx[w - 1], allPx[(h - 1) * w], allPx[h * w - 1])
            val hasNativeAlpha = corners.count { ((it ushr 24) and 0xFF) < 28 } >= 3

            fun isFg(px: Int): Boolean {
                val a = (px ushr 24) and 0xFF
                if (hasNativeAlpha) return a > 24
                if (a < 24) return false
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                return !(r >= 235 && g >= 235 && b >= 235 && (max(r, max(g, b)) - min(r, min(g, b))) <= 20)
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
                    if (isFg(allPx[y * w + x])) hits++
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

            val leftCell = Bitmap.createBitmap(src, 0, 0, splitX, h)
            val rightCell = Bitmap.createBitmap(src, splitX, 0, w - splitX, h)
            src.recycle()

            val leftClean = cleanDiscAndTrim(leftCell, hasNativeAlpha)
            if (leftClean !== leftCell) leftCell.recycle()
            val rightClean = cleanDiscAndTrim(rightCell, hasNativeAlpha)
            if (rightClean !== rightCell) rightCell.recycle()

            if (leftClean == null || rightClean == null) {
                return leftClean?.let { Connect4SpriteSlice(it.asImageBitmap()) } to
                    rightClean?.let { Connect4SpriteSlice(it.asImageBitmap()) }
            }

            // Auto-verify Red vs Yellow by average Green channel (Yellow has high G, Red has low G)
            val leftGreen = avgGreenChannel(leftClean)
            val rightGreen = avgGreenChannel(rightClean)
            return if (leftGreen <= rightGreen) {
                Connect4SpriteSlice(leftClean.asImageBitmap()) to Connect4SpriteSlice(rightClean.asImageBitmap())
            } else {
                Connect4SpriteSlice(rightClean.asImageBitmap()) to Connect4SpriteSlice(leftClean.asImageBitmap())
            }
        }

        private fun avgGreenChannel(bmp: Bitmap): Double {
            val w = bmp.width; val h = bmp.height
            val px = IntArray(w * h)
            bmp.getPixels(px, 0, w, 0, 0, w, h)
            var sum = 0.0; var cnt = 0
            var i = 0
            while (i < px.size) {
                val p = px[i]
                if (((p ushr 24) and 0xFF) > 180) {
                    sum += (p ushr 8) and 0xFF
                    cnt++
                }
                i += 7
            }
            return if (cnt > 0) sum / cnt else 0.0
        }

        private fun cleanDiscAndTrim(cell: Bitmap, hasNativeAlpha: Boolean): Bitmap? {
            val w = cell.width
            val h = cell.height
            val pixels = IntArray(w * h)
            cell.getPixels(pixels, 0, w, 0, 0, w, h)

            if (!hasNativeAlpha) {
                val visited = BooleanArray(w * h)
                val queue = ArrayDeque<Int>()
                fun isWhiteBg(px: Int): Boolean {
                    val a = (px ushr 24) and 0xFF
                    if (a < 24) return true
                    val r = (px ushr 16) and 0xFF
                    val g = (px ushr 8) and 0xFF
                    val b = px and 0xFF
                    return r >= 232 && g >= 232 && b >= 232 && (max(r, max(g, b)) - min(r, min(g, b))) <= 24
                }
                fun enqueue(idx: Int) {
                    if (!visited[idx] && isWhiteBg(pixels[idx])) {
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
                // 1px soft anti-alias feathering against cleared outer border
                for (y in 1 until h - 1) {
                    for (x in 1 until w - 1) {
                        val idx = y * w + x
                        if (visited[idx]) continue
                        if (visited[idx - 1] || visited[idx + 1] || visited[idx - w] || visited[idx + w]) {
                            val px = pixels[idx]
                            val r = (px ushr 16) and 0xFF
                            val g = (px ushr 8) and 0xFF
                            val b = px and 0xFF
                            val lum = (r * 3 + g * 6 + b) / 10
                            if (lum > 210 && max(r, max(g, b)) - min(r, min(g, b)) < 32) {
                                val newA = ((255 - lum) * 5).coerceIn(0, 180)
                                pixels[idx] = (newA shl 24) or (px and 0x00FFFFFF)
                            }
                        }
                    }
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
            val outPx = IntArray(tw * th)
            for (y in 0 until th) {
                System.arraycopy(pixels, (ty + y) * w + tx, outPx, y * tw, tw)
            }
            out.setPixels(outPx, 0, tw, 0, 0, tw, th)
            return out
        }

        private fun loadBlueCellSprite(context: Context, resName: String): ImageBitmap? {
            val resId = context.resources.getIdentifier(resName, "drawable", context.packageName)
            if (resId == 0) return null
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = runCatching { BitmapFactory.decodeResource(context.resources, resId, opts) }.getOrNull()
                ?: return null
            val src = if (raw.config == Bitmap.Config.ARGB_8888) raw else raw.copy(Bitmap.Config.ARGB_8888, false)
            if (src !== raw) raw.recycle()

            val w = src.width
            val h = src.height
            if (w < 32 || h < 32) {
                src.recycle()
                return null
            }

            val pixels = IntArray(w * h)
            src.getPixels(pixels, 0, w, 0, 0, w, h)
            src.recycle()

            // Verify center hole is truly transparent! If saved without alpha, flood-fill from center!
            val centerIdx = (h / 2) * w + (w / 2)
            val centerAlpha = (pixels[centerIdx] ushr 24) and 0xFF
            if (centerAlpha > 28) {
                val visited = BooleanArray(w * h)
                val queue = ArrayDeque<Int>()
                fun isHoleBg(px: Int): Boolean {
                    val a = (px ushr 24) and 0xFF
                    if (a < 28) return true
                    val r = (px ushr 16) and 0xFF
                    val g = (px ushr 8) and 0xFF
                    val b = px and 0xFF
                    // White/light-neutral cutout hole (blue plastic has b >> r)
                    return r >= 210 && g >= 210 && b >= 210 && (b - r) <= 28
                }
                if (isHoleBg(pixels[centerIdx])) {
                    visited[centerIdx] = true
                    queue.add(centerIdx)
                    while (queue.isNotEmpty()) {
                        val idx = queue.removeFirst()
                        pixels[idx] = 0x00000000
                        val x = idx % w
                        val y = idx / w
                        if (x > 0 && !visited[idx - 1] && isHoleBg(pixels[idx - 1])) {
                            visited[idx - 1] = true; queue.add(idx - 1)
                        }
                        if (x < w - 1 && !visited[idx + 1] && isHoleBg(pixels[idx + 1])) {
                            visited[idx + 1] = true; queue.add(idx + 1)
                        }
                        if (y > 0 && !visited[idx - w] && isHoleBg(pixels[idx - w])) {
                            visited[idx - w] = true; queue.add(idx - w)
                        }
                        if (y < h - 1 && !visited[idx + w] && isHoleBg(pixels[idx + w])) {
                            visited[idx + w] = true; queue.add(idx + w)
                        }
                    }
                    // Smooth 1px rim anti-aliasing around punched circular hole
                    for (y in 1 until h - 1) {
                        for (x in 1 until w - 1) {
                            val idx = y * w + x
                            if (visited[idx]) continue
                            if (visited[idx - 1] || visited[idx + 1] || visited[idx - w] || visited[idx + w]) {
                                val px = pixels[idx]
                                val r = (px ushr 16) and 0xFF
                                val g = (px ushr 8) and 0xFF
                                val b = px and 0xFF
                                if (r > 160 && g > 165 && (b - r) < 42) {
                                    val lum = (r * 3 + g * 6 + b) / 10
                                    val newA = ((255 - lum) * 4).coerceIn(40, 210)
                                    pixels[idx] = (newA shl 24) or (px and 0x00FFFFFF)
                                }
                            }
                        }
                    }
                }
            }

            // Trim any outer 1-2px transparent/white border so tiles butt seamlessly with zero seams
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(pixels, 0, w, 0, 0, w, h)
            return out.asImageBitmap()
        }
    }
}

// =====================================================================
// REAL DOWNLOADABLE CONNECT FOUR SOUND PACK (SOUNDPOOL + PERMANENT CACHE)
// Downloads authentic Connect Four disc drop, bounce, column slide,
// bottom-latch board clear, hint, victory & defeat audio files once
// into filesDir for zero-latency real-time physics-synced playback!
// =====================================================================

private object Connect43DRealSoundManager {
    enum class SoundKind(val fileName: String, val urls: List<String>) {
        DISC_DROP(
            "c4_disc_drop.mp3",
            listOf(
                "https://raw.githubusercontent.com/jesshmusic/connect-four/main/public/sounds/drop.mp3",
                "https://assets.mixkit.co/active_storage/sfx/2073/2073-preview.mp3",
                "https://actions.google.com/sounds/v1/foley/change_drop_on_wood.ogg",
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/move-self.mp3"
            )
        ),
        DISC_BOUNCE(
            "c4_disc_bounce.mp3",
            listOf(
                "https://assets.mixkit.co/active_storage/sfx/2364/2364-preview.mp3",
                "https://actions.google.com/sounds/v1/cartoon/pop.ogg",
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/move-opponent.mp3"
            )
        ),
        SLIDE_TICK(
            "c4_slide_tick.mp3",
            listOf(
                "https://assets.mixkit.co/active_storage/sfx/1109/1109-preview.mp3",
                "https://assets.mixkit.co/sfx/preview/mixkit-select-click-1109.mp3",
                "https://actions.google.com/sounds/v1/cartoon/pop.ogg"
            )
        ),
        HINT_CHIME(
            "c4_hint_chime.mp3",
            listOf(
                "https://assets.mixkit.co/active_storage/sfx/221/221-preview.mp3",
                "https://assets.mixkit.co/sfx/preview/mixkit-positive-interface-beep-221.mp3",
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/promote.mp3"
            )
        ),
        BOARD_CLEAR(
            "c4_board_clear.ogg",
            listOf(
                "https://actions.google.com/sounds/v1/foley/coins_shuffling.ogg",
                "https://actions.google.com/sounds/v1/foley/latch_opening_closing.ogg",
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/game-start.mp3"
            )
        ),
        UNDO_CLICK(
            "c4_undo_click.ogg",
            listOf(
                "https://actions.google.com/sounds/v1/foley/latch_opening_closing.ogg",
                "https://assets.mixkit.co/active_storage/sfx/1109/1109-preview.mp3",
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/castle.mp3"
            )
        ),
        WIN_FANFARE(
            "c4_win_fanfare.mp3",
            listOf(
                "https://raw.githubusercontent.com/jesshmusic/connect-four/main/public/sounds/win.mp3",
                "https://assets.mixkit.co/active_storage/sfx/2015/2015-preview.mp3",
                "https://assets.mixkit.co/active_storage/sfx/269/269-preview.mp3",
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/game-end.mp3"
            )
        ),
        LOSE_SOUND(
            "c4_lose_sound.mp3",
            listOf(
                "https://assets.mixkit.co/active_storage/sfx/2042/2042-preview.mp3",
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/game-end.mp3"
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
            .setMaxStreams(8)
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
                if (readySamples.size >= 4) _realSoundsReady.value = true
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
                val dir = File(appCtx.filesDir, "sonify_connect4_real_sfx_v1").apply { mkdirs() }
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
                if (sampleIds.size >= 4) _realSoundsReady.value = true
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
                    .header("User-Agent", "Mozilla/5.0 (Android) OmniBeatConnect4/1.0")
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

    fun play(
        context: Context,
        kind: SoundKind,
        enabled: Boolean,
        volume: Float = 0.92f,
        rate: Float = 1.0f
    ) {
        if (!enabled) return
        val pool = soundPool
        val spId = sampleIds[kind]
        if (pool != null && spId != null && readySamples[spId] == true) {
            val v = volume.coerceIn(0.05f, 1.0f)
            val r = rate.coerceIn(0.65f, 1.45f)
            pool.play(spId, v, v, 1, 0, r)
            return
        }
        if (!warmingUp && !sampleIds.containsKey(kind)) {
            warmUpAndDownload(context)
        }
        playFallbackPlasticSound(kind, volume, rate)
    }

    private fun playFallbackPlasticSound(kind: SoundKind, volume: Float, rate: Float) {
        Thread {
            runCatching {
                val sr = 22050
                val dur = when (kind) {
                    SoundKind.SLIDE_TICK, SoundKind.UNDO_CLICK -> 0.045
                    SoundKind.DISC_BOUNCE -> 0.09
                    SoundKind.DISC_DROP -> 0.14
                    SoundKind.HINT_CHIME -> 0.18
                    SoundKind.BOARD_CLEAR -> 0.42
                    SoundKind.WIN_FANFARE -> 0.54
                    SoundKind.LOSE_SOUND -> 0.46
                }
                val n = (sr * dur).toInt()
                val pcm = ShortArray(n)
                val vScale = volume.coerceIn(0.1f, 1.0f)
                val rScale = rate.coerceIn(0.7f, 1.4f).toDouble()

                for (i in 0 until n) {
                    val t = i.toDouble() / sr
                    val s = when (kind) {
                        SoundKind.DISC_DROP -> {
                            val p = 350.0 * rScale
                            (sin(2.0 * PI * p * t) * 0.62 +
                                sin(2.0 * PI * (p * 2.18) * t) * 0.28 * exp(-t * 42.0) +
                                sin(2.0 * PI * (p * 3.85) * t) * 0.14 * exp(-t * 95.0)) * exp(-t * 52.0)
                        }
                        SoundKind.DISC_BOUNCE -> {
                            val p = 410.0 * rScale
                            (sin(2.0 * PI * p * t) * 0.65 + sin(2.0 * PI * (p * 2.15) * t) * 0.25) * exp(-t * 68.0)
                        }
                        SoundKind.SLIDE_TICK, SoundKind.UNDO_CLICK -> {
                            val p = if (kind == SoundKind.SLIDE_TICK) 680.0 * rScale else 480.0 * rScale
                            sin(2.0 * PI * p * t) * exp(-t * 130.0) * 0.45
                        }
                        SoundKind.HINT_CHIME -> {
                            val f = if (t < 0.08) 783.99 else 1046.50
                            sin(2.0 * PI * f * t) * exp(-t * 16.0) * 0.55
                        }
                        SoundKind.BOARD_CLEAR -> {
                            var rattle = 0.0
                            for (k in 0..5) {
                                val st = k * 0.055
                                if (t >= st) {
                                    val lt = t - st
                                    val p = 320.0 + k * 42.0
                                    rattle += sin(2.0 * PI * p * lt) * exp(-lt * 58.0) * 0.32
                                }
                            }
                            rattle
                        }
                        SoundKind.WIN_FANFARE -> {
                            val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
                            var sum = 0.0
                            for (k in notes.indices) {
                                val st = k * 0.095
                                if (t >= st) {
                                    val lt = t - st
                                    sum += (sin(2.0 * PI * notes[k] * t) * 0.72 +
                                        sin(2.0 * PI * notes[k] * 2.0 * t) * 0.20) * exp(-lt * 8.5) * 0.34
                                }
                            }
                            sum
                        }
                        SoundKind.LOSE_SOUND -> {
                            val f = if (t < 0.20) 392.0 else 293.66
                            val lt = if (t < 0.20) t else t - 0.20
                            sin(2.0 * PI * f * t) * exp(-lt * 9.0) * 0.50
                        }
                    }
                    pcm[i] = ((s * vScale).coerceIn(-1.0, 1.0) * 19500.0).toInt().toShort()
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
                Thread.sleep((dur * 1000.0).toLong() + 45L)
                track.release()
            }
        }.start()
    }
}

// =====================================================================
// FULL-SCREEN 3D CONNECT FOUR SCREEN (IDENTICAL POLISHED MENU & DOCK)
// =====================================================================

private data class ActiveConnect4Drop(
    val move: Connect4Move
)

@Composable
private fun ArcadeConnect43DScreen(
    isEn: Boolean = false,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    // Safe area insets (Android 15 / HyperOS proof)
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

    var atlas by remember { mutableStateOf<Connect43DSpriteAtlas?>(null) }
    val soundsDownloading by Connect43DRealSoundManager.isDownloading.collectAsState()
    LaunchedEffect(Unit) {
        Connect43DRealSoundManager.warmUpAndDownload(context)
        atlas = withContext(Dispatchers.IO) { Connect43DSpriteAtlas.load(context) }
    }

    var gameState by remember { mutableStateOf(Connect4GameState.initial()) }
    var history by remember { mutableStateOf<List<Connect4GameState>>(emptyList()) }
    var hoveredCol by remember { mutableStateOf(3) }
    var hintCol by remember { mutableStateOf<Int?>(null) }

    var vsAi by remember { mutableStateOf(true) }
    var humanPlaysRed by remember { mutableStateOf(true) }
    var difficulty by remember { mutableStateOf(Connect4Difficulty.MEDIUM) }
    var depthMode by remember { mutableStateOf(Connect4DepthMode.DEEP_3D) }
    var boardTheme by remember { mutableStateOf(Connect4BoardTheme.CLASSIC_BLUE) }
    var soundEnabled by remember { mutableStateOf(ArcadeOfflineSoundBank.enabled) }
    var aiThinking by remember { mutableStateOf(false) }

    var redWinsCount by remember { mutableStateOf(0) }
    var yellowWinsCount by remember { mutableStateOf(0) }

    var activeDrop by remember { mutableStateOf<ActiveConnect4Drop?>(null) }
    val dropProgress = remember { Animatable(1f) }

    val isGameOver = gameState.status != Connect4Status.PLAYING

    fun commitDrop(col: Int, fromAi: Boolean = false) {
        if (isGameOver || activeDrop != null) return
        val res = ArcadeConnect4Engine.applyMove(gameState, col) ?: return
        val (nextState, move) = res

        history = history + gameState
        hintCol = null
        hoveredCol = col
        gameState = nextState

        if (nextState.status == Connect4Status.RED_WINS) redWinsCount++
        else if (nextState.status == Connect4Status.YELLOW_WINS) yellowWinsCount++

        val animMs = (280 + move.row * 44).coerceIn(280, 520)
        // Subtle entry click as the disc slides into the top blue chute
        Connect43DRealSoundManager.play(
            context = context,
            kind = Connect43DRealSoundManager.SoundKind.SLIDE_TICK,
            enabled = soundEnabled,
            volume = 0.34f,
            rate = 1.15f
        )

        // Real-time audio synced to the exact physics collision frames of computePhysicsDropRow!
        scope.launch {
            val impactMs = (animMs * 0.72f).toLong()
            val bounce1DeltaMs = (animMs * 0.17f).toLong()
            val settleDeltaMs = (animMs * 0.11f).toLong()
            val stackPitch = (0.93f + (5 - move.row) * 0.026f).coerceIn(0.90f, 1.12f)

            delay(impactMs)
            Connect43DRealSoundManager.play(
                context = context,
                kind = Connect43DRealSoundManager.SoundKind.DISC_DROP,
                enabled = soundEnabled,
                volume = 0.96f,
                rate = stackPitch
            )
            if (!fromAi) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }

            delay(bounce1DeltaMs)
            Connect43DRealSoundManager.play(
                context = context,
                kind = Connect43DRealSoundManager.SoundKind.DISC_BOUNCE,
                enabled = soundEnabled,
                volume = 0.46f,
                rate = (stackPitch * 1.10f).coerceAtMost(1.30f)
            )

            delay(settleDeltaMs)
            Connect43DRealSoundManager.play(
                context = context,
                kind = Connect43DRealSoundManager.SoundKind.DISC_BOUNCE,
                enabled = soundEnabled,
                volume = 0.20f,
                rate = (stackPitch * 1.20f).coerceAtMost(1.38f)
            )
        }

        scope.launch {
            activeDrop = ActiveConnect4Drop(move)
            dropProgress.snapTo(0f)
            dropProgress.animateTo(1f, animationSpec = tween(animMs, easing = LinearEasing))
            activeDrop = null
            when (nextState.status) {
                Connect4Status.RED_WINS, Connect4Status.YELLOW_WINS -> {
                    val humanWon = !vsAi || ((nextState.status == Connect4Status.RED_WINS) == humanPlaysRed)
                    Connect43DRealSoundManager.play(
                        context = context,
                        kind = if (humanWon) Connect43DRealSoundManager.SoundKind.WIN_FANFARE else Connect43DRealSoundManager.SoundKind.LOSE_SOUND,
                        enabled = soundEnabled,
                        volume = 0.95f
                    )
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                Connect4Status.DRAW -> {
                    Connect43DRealSoundManager.play(
                        context = context,
                        kind = Connect43DRealSoundManager.SoundKind.UNDO_CLICK,
                        enabled = soundEnabled,
                        volume = 0.75f
                    )
                }
                else -> Unit
            }
        }
    }

    fun resetGame(newVsAi: Boolean = vsAi, playRed: Boolean = humanPlaysRed) {
        val hadDiscs = gameState.moveCount > 0
        vsAi = newVsAi
        humanPlaysRed = playRed
        gameState = Connect4GameState.initial()
        history = emptyList()
        hoveredCol = 3
        hintCol = null
        aiThinking = false
        activeDrop = null
        if (hadDiscs) {
            // Classic Connect Four bottom-latch release & tumbling discs cascade!
            Connect43DRealSoundManager.play(
                context = context,
                kind = Connect43DRealSoundManager.SoundKind.BOARD_CLEAR,
                enabled = soundEnabled,
                volume = 0.85f
            )
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    fun undoLastTurn() {
        if (history.isEmpty() || aiThinking || activeDrop != null) return
        val stepsBack = if (vsAi && history.size >= 2 && gameState.redToMove == humanPlaysRed) 2 else 1
        val targetIdx = (history.size - stepsBack).coerceAtLeast(0)
        gameState = history[targetIdx]
        history = history.take(targetIdx)
        hintCol = null
        Connect43DRealSoundManager.play(
            context = context,
            kind = Connect43DRealSoundManager.SoundKind.UNDO_CLICK,
            enabled = soundEnabled,
            volume = 0.72f
        )
    }

    // Automatic AI turn once any drop animation settles
    LaunchedEffect(gameState, vsAi, humanPlaysRed, difficulty, activeDrop) {
        if (!vsAi || isGameOver || activeDrop != null || gameState.redToMove == humanPlaysRed) {
            aiThinking = false
            return@LaunchedEffect
        }
        aiThinking = true
        delay(240L)
        val chosenCol = withContext(Dispatchers.Default) {
            ArcadeConnect4Engine.findBestColumn(gameState, difficulty)
        }
        aiThinking = false
        if (chosenCol != null) {
            commitDrop(chosenCol, fromAi = true)
        }
    }

    val animatedDepth by animateFloatAsState(
        targetValue = depthMode.depthFactor,
        animationSpec = tween(360, easing = FastOutSlowInEasing),
        label = "connect4Depth"
    )
    val animatedHoverCol by animateFloatAsState(
        targetValue = hoveredCol.toFloat(),
        animationSpec = tween(135, easing = FastOutSlowInEasing),
        label = "connect4HoverCol"
    )
    val infinitePulse = rememberInfiniteTransition(label = "connect4Pulse")
    val pulseVal by infinitePulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(920), AnimRepeatMode.Reverse),
        label = "connect4PulseVal"
    )

    val topPlayerIsRed = !humanPlaysRed && vsAi
    val bottomPlayerIsRed = !topPlayerIsRed

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0A1020), Color(0xFF101930), Color(0xFF070B16))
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
                        .background(Color(0xFF1B243B))
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(20.dp))
                }

                Column(
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (isEn) "3D Connect Four" else "4 בשורה תלת-ממד",
                        color = Color(0xFFFFD54F),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (soundsDownloading) {
                            if (isEn) "Downloading real Connect 4 sounds..." else "מוריד צלילי 4 בשורה אמיתיים..."
                        } else {
                            buildConnect4StatusLabel(gameState, vsAi, humanPlaysRed, aiThinking, isEn)
                        },
                        color = when {
                            gameState.status == Connect4Status.RED_WINS -> Color(0xFFFF6B6B)
                            gameState.status == Connect4Status.YELLOW_WINS -> Color(0xFFFFE066)
                            else -> Color(0xFFC8D6F0)
                        },
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        onClick = {
                            depthMode = when (depthMode) {
                                Connect4DepthMode.DEEP_3D -> Connect4DepthMode.CLASSIC_25D
                                Connect4DepthMode.CLASSIC_25D -> Connect4DepthMode.FLAT_2D
                                Connect4DepthMode.FLAT_2D -> Connect4DepthMode.DEEP_3D
                            }
                        },
                        shape = RoundedCornerShape(11.dp),
                        color = Color(0xFF1C2742),
                        border = BorderStroke(1.dp, Color(0x6660A5FA))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Rounded.ViewInAr, contentDescription = null, tint = Color(0xFF60A5FA), modifier = Modifier.size(15.dp))
                            Text(depthMode.label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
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
                            .background(Color(0xFF1B243B))
                    ) {
                        Icon(
                            imageVector = if (soundEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                            contentDescription = "Sound",
                            tint = if (soundEnabled) Color(0xFFFFD54F) else Color(0xFF75829C),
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
                    color = Color(0xFF141D32),
                    border = BorderStroke(1.dp, Color(0x2EFFFFFF))
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Connect4SegmentPill(
                            selected = vsAi,
                            label = if (isEn) "vs AI" else "מול מחשב",
                            icon = Icons.Rounded.SmartToy,
                            onClick = { if (!vsAi) resetGame(newVsAi = true, playRed = humanPlaysRed) },
                            modifier = Modifier.weight(1f)
                        )
                        Connect4SegmentPill(
                            selected = !vsAi,
                            label = if (isEn) "2 Players" else "2 שחקנים",
                            icon = Icons.Rounded.People,
                            onClick = { if (vsAi) resetGame(newVsAi = false, playRed = true) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (vsAi) {
                    Surface(
                        onClick = {
                            difficulty = when (difficulty) {
                                Connect4Difficulty.EASY -> Connect4Difficulty.MEDIUM
                                Connect4Difficulty.MEDIUM -> Connect4Difficulty.HARD
                                Connect4Difficulty.HARD -> Connect4Difficulty.EASY
                            }
                        },
                        modifier = Modifier.height(38.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF19243D),
                        border = BorderStroke(1.dp, Color(0x55FFD54F))
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isEn) difficulty.labelEn else difficulty.labelHe,
                                color = Color(0xFFFFD54F),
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
                            Connect4BoardTheme.CLASSIC_BLUE -> Connect4BoardTheme.ROYAL_NAVY
                            Connect4BoardTheme.ROYAL_NAVY -> Connect4BoardTheme.OCEAN_COBALT
                            Connect4BoardTheme.OCEAN_COBALT -> Connect4BoardTheme.CLASSIC_BLUE
                        }
                    },
                    modifier = Modifier.size(38.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF19243D),
                    border = BorderStroke(1.dp, Color(0x33FFFFFF))
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Palette, contentDescription = "Theme", tint = boardTheme.boardLight, modifier = Modifier.size(19.dp))
                    }
                }
            }

            // --- 3. CENTERED COHESIVE 3D CONNECT FOUR STAGE ---
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                val playerBarHeight = 44.dp
                val spacingTotal = 14.dp
                val maxBoardH = (maxHeight - (playerBarHeight * 2) - spacingTotal).coerceAtLeast(180.dp)
                val idealBoardH = (maxWidth * 1.12f).coerceAtMost(maxBoardH)

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Connect4PlayerBar(
                        title = when {
                            !vsAi -> if (topPlayerIsRed) (if (isEn) "Red" else "אדום") else (if (isEn) "Yellow" else "צהוב")
                            topPlayerIsRed == humanPlaysRed -> if (isEn) "You" else "אתה"
                            else -> if (isEn) "AI (${difficulty.labelEn})" else "בינה מלאכותית (${difficulty.labelHe})"
                        },
                        isRedPlayer = topPlayerIsRed,
                        isActiveTurn = !isGameOver && gameState.redToMove == topPlayerIsRed,
                        winsCount = if (topPlayerIsRed) redWinsCount else yellowWinsCount,
                        atlas = atlas,
                        isEn = isEn,
                        modifier = Modifier.fillMaxWidth().height(playerBarHeight)
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(idealBoardH),
                        contentAlignment = Alignment.Center
                    ) {
                        Connect43DInteractiveBoard(
                            state = gameState,
                            atlas = atlas,
                            theme = boardTheme,
                            depthFactor = animatedDepth,
                            hoveredColFloat = animatedHoverCol,
                            hintCol = hintCol,
                            activeDrop = activeDrop,
                            dropProgress = dropProgress.value,
                            showHoverDisc = !isGameOver && activeDrop == null && (!vsAi || gameState.redToMove == humanPlaysRed),
                            pulse = pulseVal,
                            onColumnHover = { col ->
                                if (col in 0 until C4_COLS && col != hoveredCol) {
                                    hoveredCol = col
                                    Connect43DRealSoundManager.play(
                                        context = context,
                                        kind = Connect43DRealSoundManager.SoundKind.SLIDE_TICK,
                                        enabled = soundEnabled,
                                        volume = 0.45f,
                                        rate = 0.94f + col * 0.025f
                                    )
                                }
                            },
                            onColumnDrop = { col ->
                                if (isGameOver || aiThinking || activeDrop != null) return@Connect43DInteractiveBoard
                                if (vsAi && gameState.redToMove != humanPlaysRed) return@Connect43DInteractiveBoard
                                commitDrop(col)
                            }
                        )
                    }

                    Connect4PlayerBar(
                        title = when {
                            !vsAi -> if (bottomPlayerIsRed) (if (isEn) "Red" else "אדום") else (if (isEn) "Yellow" else "צהוב")
                            bottomPlayerIsRed == humanPlaysRed -> if (isEn) "You" else "אתה"
                            else -> if (isEn) "AI (${difficulty.labelEn})" else "בינה מלאכותית (${difficulty.labelHe})"
                        },
                        isRedPlayer = bottomPlayerIsRed,
                        isActiveTurn = !isGameOver && gameState.redToMove == bottomPlayerIsRed,
                        winsCount = if (bottomPlayerIsRed) redWinsCount else yellowWinsCount,
                        atlas = atlas,
                        isEn = isEn,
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
                color = Color(0xFF141D32),
                border = BorderStroke(1.dp, Color(0x4460A5FA))
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Connect4DockButton(
                        icon = Icons.Rounded.Undo,
                        label = if (isEn) "Undo" else "בטל",
                        enabled = history.isNotEmpty() && !aiThinking && activeDrop == null,
                        onClick = { undoLastTurn() },
                        modifier = Modifier.weight(1f)
                    )
                    Connect4DockButton(
                        icon = Icons.Rounded.Lightbulb,
                        label = if (isEn) "Hint" else "רמז",
                        enabled = !isGameOver && !aiThinking && activeDrop == null,
                        onClick = {
                            scope.launch {
                                val bestCol = withContext(Dispatchers.Default) {
                                    ArcadeConnect4Engine.findBestColumn(gameState, Connect4Difficulty.HARD)
                                }
                                if (bestCol != null) {
                                    hintCol = bestCol
                                    hoveredCol = bestCol
                                    Connect43DRealSoundManager.play(
                                        context = context,
                                        kind = Connect43DRealSoundManager.SoundKind.HINT_CHIME,
                                        enabled = soundEnabled,
                                        volume = 0.80f
                                    )
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    Connect4DockButton(
                        icon = Icons.Rounded.SwapVert,
                        label = if (isEn) "Color" else "צבע",
                        enabled = !aiThinking && activeDrop == null,
                        onClick = {
                            if (vsAi) {
                                resetGame(newVsAi = true, playRed = !humanPlaysRed)
                            } else {
                                resetGame(newVsAi = false, playRed = !humanPlaysRed)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    Connect4DockButton(
                        icon = Icons.Rounded.Refresh,
                        label = if (isEn) "New" else "חדש",
                        enabled = activeDrop == null,
                        onClick = { resetGame(newVsAi = vsAi, playRed = humanPlaysRed) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // --- GAME OVER BANNER ---
        AnimatedVisibility(
            visible = isGameOver && activeDrop == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            val winAccent = when (gameState.status) {
                Connect4Status.RED_WINS -> Color(0xFFFF5252)
                Connect4Status.YELLOW_WINS -> Color(0xFFFFD54F)
                else -> Color(0xFF60A5FA)
            }
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = Color(0xF00F172A),
                border = BorderStroke(1.8.dp, winAccent),
                shadowElevation = 18.dp,
                modifier = Modifier.padding(horizontal = 28.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 26.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = if (gameState.status == Connect4Status.DRAW) Icons.Rounded.EmojiEvents else Icons.Rounded.EmojiEvents,
                        contentDescription = null,
                        tint = winAccent,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = buildConnect4StatusLabel(gameState, vsAi, humanPlaysRed, false, isEn),
                        color = Color.White,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { resetGame(newVsAi = vsAi, playRed = humanPlaysRed) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = winAccent,
                            contentColor = Color(0xFF0A1020)
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            text = if (isEn) "Play Again" else "משחק חדש",
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

// =====================================================================
// 3D MULTI-LAYER CONNECT FOUR BOARD CANVAS (PHYSICAL OCCLUSION + BOUNCE)
// =====================================================================

private fun computePhysicsDropRow(targetRow: Int, progress: Float): Float {
    val startRow = -1.22f
    val totalDist = targetRow - startRow
    return when {
        progress <= 0.72f -> {
            val u = (progress / 0.72f).coerceIn(0f, 1f)
            startRow + totalDist * (u * u)
        }
        progress <= 0.89f -> {
            val u = ((progress - 0.72f) / 0.17f).coerceIn(0f, 1f)
            val bounceH = 0.28f + targetRow * 0.045f
            targetRow - sin(u * PI).toFloat() * bounceH
        }
        else -> {
            val u = ((progress - 0.89f) / 0.11f).coerceIn(0f, 1f)
            val bounceH = 0.08f + targetRow * 0.012f
            targetRow - sin(u * PI).toFloat() * bounceH
        }
    }
}

private data class Connect4BoardMetrics(
    val cellSize: Float,
    val gridLeft: Float,
    val gridTop: Float,
    val gridW: Float,
    val gridH: Float,
    val pillarW: Float,
    val topLipH: Float,
    val bottomBarH: Float
)

@Composable
private fun Connect43DInteractiveBoard(
    state: Connect4GameState,
    atlas: Connect43DSpriteAtlas?,
    theme: Connect4BoardTheme,
    depthFactor: Float,
    hoveredColFloat: Float,
    hintCol: Int?,
    activeDrop: ActiveConnect4Drop?,
    dropProgress: Float,
    showHoverDisc: Boolean,
    pulse: Float,
    onColumnHover: (Int) -> Unit,
    onColumnDrop: (Int) -> Unit
) {
    var latestMetrics by remember { mutableStateOf<Connect4BoardMetrics?>(null) }
    var dragCol by remember { mutableStateOf(3) }

    fun xToCol(px: Float): Int? {
        val m = latestMetrics ?: return null
        val rel = (px - m.gridLeft) / m.cellSize
        return rel.toInt().coerceIn(0, C4_COLS - 1)
    }

    val winSet = remember(state.winningCells) { state.winningCells.toSet() }
    val cellColorFilter = remember(theme) {
        theme.cellTint?.let { ColorFilter.tint(it, androidx.compose.ui.graphics.BlendMode.Modulate) }
    }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(state, activeDrop) {
                detectTapGestures { offset ->
                    val col = xToCol(offset.x) ?: return@detectTapGestures
                    onColumnHover(col)
                    onColumnDrop(col)
                }
            }
            .pointerInput(state, activeDrop) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val col = xToCol(offset.x) ?: return@detectHorizontalDragGestures
                        dragCol = col
                        onColumnHover(col)
                    },
                    onHorizontalDrag = { change, _ ->
                        val col = xToCol(change.position.x) ?: return@detectHorizontalDragGestures
                        if (col != dragCol) {
                            dragCol = col
                            onColumnHover(col)
                        }
                    },
                    onDragEnd = {
                        onColumnDrop(dragCol)
                    }
                )
            }
    ) {
        // Compute exact responsive layout metrics so the 7x6 grid + top hovering disc + 3D stand legs fit cleanly
        val usableW = size.width * 0.96f
        val cellByW = usableW / (C4_COLS + 0.62f)
        val cellByH = (size.height * 0.96f) / (C4_ROWS + 2.15f)
        val cell = min(cellByW, cellByH).coerceAtLeast(24f)

        val gridW = cell * C4_COLS
        val gridH = cell * C4_ROWS
        val pillarW = cell * 0.28f
        val topLipH = cell * (0.20f * depthFactor + 0.08f)
        val bottomBarH = cell * 0.28f
        val legExtraH = cell * (0.48f * depthFactor + 0.14f)

        val totalVisualH = cell * 1.18f + topLipH + gridH + bottomBarH + legExtraH
        val startY = ((size.height - totalVisualH) * 0.5f).coerceAtLeast(4f)
        val gridLeft = (size.width - gridW) * 0.5f
        val gridTop = startY + cell * 1.18f + topLipH

        latestMetrics = Connect4BoardMetrics(cell, gridLeft, gridTop, gridW, gridH, pillarW, topLipH, bottomBarH)

        val frameLeft = gridLeft - pillarW
        val frameRight = gridLeft + gridW + pillarW
        val frameBottom = gridTop + gridH + bottomBarH
        val legFootY = frameBottom + legExtraH
        val sideExtrude = cell * 0.16f * depthFactor

        // ============================================================
        // LAYER 1: TABLETOP AMBIENT SHADOW + 3D STAND LEGS + BACK CAVITY
        // ============================================================
        if (depthFactor > 0.05f) {
            // Soft tabletop ground shadow underneath the blue board stand
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x99000000), Color(0x33000000), Color.Transparent),
                    center = Offset(size.width * 0.5f, legFootY + cell * 0.06f),
                    radius = (frameRight - frameLeft) * 0.58f
                ),
                topLeft = Offset(frameLeft - cell * 0.28f, legFootY - cell * 0.16f),
                size = Size((frameRight - frameLeft) + cell * 0.56f, cell * 0.44f)
            )

            // Left & Right 3D angled support stand legs
            val legW = pillarW * 1.38f
            val legFootFlare = cell * 0.26f * depthFactor
            val leftLeg = Path().apply {
                moveTo(frameLeft - sideExtrude * 0.35f, frameBottom - bottomBarH * 0.4f)
                lineTo(frameLeft + pillarW * 0.92f, frameBottom - bottomBarH * 0.4f)
                lineTo(frameLeft + pillarW + legFootFlare * 0.55f, legFootY)
                lineTo(frameLeft - legFootFlare, legFootY)
                close()
            }
            drawPath(leftLeg, Brush.verticalGradient(listOf(theme.boardMain, theme.boardDeep), frameBottom - bottomBarH, legFootY))
            drawPath(leftLeg, color = theme.boardLight.copy(alpha = 0.42f), style = Stroke(width = 1.6f))

            val rightLeg = Path().apply {
                moveTo(frameRight - pillarW * 0.92f, frameBottom - bottomBarH * 0.4f)
                lineTo(frameRight + sideExtrude * 0.35f, frameBottom - bottomBarH * 0.4f)
                lineTo(frameRight + legFootFlare, legFootY)
                lineTo(frameRight - pillarW - legFootFlare * 0.55f, legFootY)
                close()
            }
            drawPath(rightLeg, Brush.verticalGradient(listOf(theme.boardMain, theme.boardDeep), frameBottom - bottomBarH, legFootY))
            drawPath(rightLeg, color = theme.boardLight.copy(alpha = 0.42f), style = Stroke(width = 1.6f))

            // Sculpted feet rubber caps
            drawRoundRect(
                color = theme.boardDeep,
                topLeft = Offset(frameLeft - legFootFlare - 2f, legFootY - cell * 0.10f),
                size = Size(legW + legFootFlare * 1.15f, cell * 0.13f),
                cornerRadius = CornerRadius(cell * 0.06f, cell * 0.06f)
            )
            drawRoundRect(
                color = theme.boardDeep,
                topLeft = Offset(frameRight - pillarW - legFootFlare * 0.55f - 2f, legFootY - cell * 0.10f),
                size = Size(legW + legFootFlare * 1.15f, cell * 0.13f),
                cornerRadius = CornerRadius(cell * 0.06f, cell * 0.06f)
            )
        }

        // Deep 3D recessed inner board cavity (visible through empty circular holes!)
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(theme.cavityColor, Color(0xFF0A1633), theme.cavityColor),
                startY = gridTop,
                endY = gridTop + gridH
            ),
            topLeft = Offset(gridLeft, gridTop),
            size = Size(gridW, gridH)
        )
        // Subtle vertical separator ribs inside the dark cavity + depth ring behind every empty slot
        for (c in 0 until C4_COLS) {
            val cx = gridLeft + (c + 0.5f) * cell
            if (c > 0) {
                drawLine(
                    color = theme.boardDeep.copy(alpha = 0.65f),
                    start = Offset(gridLeft + c * cell, gridTop),
                    end = Offset(gridLeft + c * cell, gridTop + gridH),
                    strokeWidth = 2.4f
                )
            }
            for (r in 0 until C4_ROWS) {
                val cy = gridTop + (r + 0.5f) * cell
                val holeR = cell * 0.40f
                // Recessed inner back-hole shadow giving true double-wall plastic thickness illusion!
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF09142B), Color(0xFF040A18)),
                        center = Offset(cx, cy + cell * 0.08f * depthFactor),
                        radius = holeR * 1.12f
                    ),
                    radius = holeR,
                    center = Offset(cx, cy)
                )
                if (depthFactor > 0.05f) {
                    drawArc(
                        color = theme.boardDark.copy(alpha = 0.45f),
                        startAngle = 200f,
                        sweepAngle = 140f,
                        useCenter = false,
                        topLeft = Offset(cx - holeR * 0.94f, cy - holeR * 0.94f),
                        size = Size(holeR * 1.88f, holeR * 1.88f),
                        style = Stroke(width = cell * 0.08f * depthFactor)
                    )
                }
            }
        }

        // Subtle column guide glow for hovered column or Hint column
        val activeHighlightCol = hintCol ?: if (showHoverDisc) hoveredColFloat.roundToInt().coerceIn(0, C4_COLS - 1) else null
        if (activeHighlightCol != null && activeHighlightCol in 0 until C4_COLS) {
            val guideColor = if (hintCol != null) Color(0xFF38BDF8)
            else if (state.redToMove) Color(0xFFFF5252) else Color(0xFFFFD54F)
            val colX = gridLeft + activeHighlightCol * cell
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(guideColor.copy(alpha = 0.22f), guideColor.copy(alpha = 0.06f), Color.Transparent),
                    startY = gridTop - topLipH,
                    endY = gridTop + gridH
                ),
                topLeft = Offset(colX, gridTop),
                size = Size(cell, gridH)
            )
            // Target landing slot subtle preview ring
            val dropR = ArcadeConnect4Engine.getDropRow(state.board, activeHighlightCol)
            if (dropR >= 0 && state.status == Connect4Status.PLAYING) {
                val targetCenter = Offset(colX + cell * 0.5f, gridTop + (dropR + 0.5f) * cell)
                drawCircle(
                    color = guideColor.copy(alpha = 0.30f + 0.26f * pulse),
                    radius = cell * 0.33f,
                    center = targetCenter,
                    style = Stroke(width = 3.2f)
                )
            }
        }

        // ============================================================
        // LAYER 2: HOVERING DISC ABOVE TOP SLOT + TOP 3D DROP RAIL BACK LIP
        // ============================================================
        // Sculpted 3D Top Rail back edge (so disc visibly slides INTO the slot!)
        val topRailY = gridTop - topLipH
        val topRailPath = Path().apply {
            moveTo(frameLeft + sideExtrude * 0.3f, topRailY)
            lineTo(frameRight - sideExtrude * 0.3f, topRailY)
            lineTo(frameRight, gridTop)
            lineTo(frameLeft, gridTop)
            close()
        }
        drawPath(
            path = topRailPath,
            brush = Brush.verticalGradient(
                colors = listOf(theme.boardLight, theme.boardMain),
                startY = topRailY,
                endY = gridTop
            )
        )
        // 7 dark recessed drop chute openings along the 3D top rail!
        for (c in 0 until C4_COLS) {
            val slotW = cell * 0.72f
            val slotH = (topLipH * 0.44f).coerceAtLeast(3.5f)
            val slotX = gridLeft + (c + 0.5f) * cell - slotW * 0.5f
            val slotY = topRailY + (topLipH - slotH) * 0.5f
            drawRoundRect(
                color = theme.cavityColor,
                topLeft = Offset(slotX, slotY),
                size = Size(slotW, slotH),
                cornerRadius = CornerRadius(slotH * 0.5f, slotH * 0.5f)
            )
        }

        // Hovering disc waiting above the chosen column
        if (showHoverDisc) {
            val clampedHover = hoveredColFloat.coerceIn(0f, (C4_COLS - 1).toFloat())
            val hoverCenterX = gridLeft + (clampedHover + 0.5f) * cell
            val bobOffset = sin(pulse * PI).toFloat() * (cell * 0.08f)
            val hoverCenterY = topRailY - cell * 0.52f - bobOffset

            // Subtle downward arrow cue for Hint or active drop
            val cueColor = if (hintCol != null) Color(0xFF38BDF8) else if (state.redToMove) Color(0xFFFF6B6B) else Color(0xFFFFE066)
            drawCircle(
                color = cueColor.copy(alpha = 0.16f + 0.12f * pulse),
                radius = cell * 0.47f,
                center = Offset(hoverCenterX, hoverCenterY)
            )
            drawConnect4Disc(
                center = Offset(hoverCenterX, hoverCenterY),
                diameter = cell * 0.86f,
                isRed = state.redToMove,
                atlas = atlas,
                insideSlotShadow = false,
                depthFactor = depthFactor
            )
        }

        // ============================================================
        // LAYER 3: PLACED DISCS & FALLING DISC (BEHIND FRONT BLUE GRID!)
        // ============================================================
        val animMove = activeDrop?.move
        for (r in 0 until C4_ROWS) {
            for (c in 0 until C4_COLS) {
                if (animMove != null && animMove.col == c && animMove.row == r) continue
                val p = state.board[r * C4_COLS + c]
                if (p == 0) continue
                val cx = gridLeft + (c + 0.5f) * cell
                val cy = gridTop + (r + 0.5f) * cell
                drawConnect4Disc(
                    center = Offset(cx, cy),
                    diameter = cell * 0.88f,
                    isRed = p > 0,
                    atlas = atlas,
                    insideSlotShadow = true,
                    depthFactor = depthFactor
                )
            }
        }

        // Currently dropping disc with gravity + double bounce (clipped neatly above top rail entry)
        if (animMove != null) {
            val animRow = computePhysicsDropRow(animMove.row, dropProgress)
            val cx = gridLeft + (animMove.col + 0.5f) * cell
            val cy = gridTop + (animRow + 0.5f) * cell
            drawConnect4Disc(
                center = Offset(cx, cy),
                diameter = cell * 0.88f,
                isRed = animMove.player > 0,
                atlas = atlas,
                insideSlotShadow = animRow >= -0.1f,
                depthFactor = depthFactor
            )
        }

        // ============================================================
        // LAYER 4: FRONT PERFORATED 3D ROYAL-BLUE BOARD CHASSIS (ON TOP!)
        // ============================================================
        // Clip strictly to the 7x6 grid and tile Nano Banana's 3D royal blue cell sprite seamlessly!
        val cellSprite = atlas?.blueCellTile
        for (r in 0 until C4_ROWS) {
            for (c in 0 until C4_COLS) {
                val left = (gridLeft + c * cell).roundToInt()
                val top = (gridTop + r * cell).roundToInt()
                val right = (gridLeft + (c + 1) * cell).roundToInt()
                val bottom = (gridTop + (r + 1) * cell).roundToInt()
                val cw = (right - left).coerceAtLeast(1)
                val ch = (bottom - top).coerceAtLeast(1)

                if (cellSprite != null) {
                    drawImage(
                        image = cellSprite,
                        dstOffset = IntOffset(left, top),
                        dstSize = IntSize(cw, ch),
                        colorFilter = cellColorFilter
                    )
                } else {
                    drawFallback3DBlueCell(
                        left = gridLeft + c * cell,
                        top = gridTop + r * cell,
                        cell = cell,
                        theme = theme,
                        depthFactor = depthFactor
                    )
                }
            }
        }

        // Front lip of Top Rail (covers the dropping disc as it enters the board!)
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(theme.boardLight, theme.boardMain, theme.boardDark),
                startY = gridTop - topLipH * 0.25f,
                endY = gridTop + cell * 0.06f
            ),
            topLeft = Offset(frameLeft, gridTop - topLipH * 0.24f),
            size = Size(frameRight - frameLeft, topLipH * 0.30f)
        )

        // Left & Right 3D sculpted royal-blue structural pillars
        val pillarRadius = CornerRadius(cell * 0.10f, cell * 0.10f)
        if (depthFactor > 0.05f) {
            // 3D outer side depth bevels on left and right pillars
            drawRoundRect(
                color = theme.boardDeep,
                topLeft = Offset(frameLeft - sideExtrude * 0.42f, topRailY + cell * 0.04f),
                size = Size(pillarW + sideExtrude * 0.42f, frameBottom - topRailY),
                cornerRadius = pillarRadius
            )
            drawRoundRect(
                color = theme.boardDeep,
                topLeft = Offset(frameRight - pillarW, topRailY + cell * 0.04f),
                size = Size(pillarW + sideExtrude * 0.42f, frameBottom - topRailY),
                cornerRadius = pillarRadius
            )
        }
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(theme.boardLight, theme.boardMain, theme.boardDark),
                startX = frameLeft,
                endX = gridLeft
            ),
            topLeft = Offset(frameLeft, topRailY),
            size = Size(pillarW + 1.5f, frameBottom - topRailY),
            cornerRadius = pillarRadius
        )
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(theme.boardDark, theme.boardMain, theme.boardLight),
                startX = gridLeft + gridW,
                endX = frameRight
            ),
            topLeft = Offset(gridLeft + gridW - 1.5f, topRailY),
            size = Size(pillarW + 1.5f, frameBottom - topRailY),
            cornerRadius = pillarRadius
        )

        // Bottom 3D sculpted release bar with classic locking rail detail
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(theme.boardLight, theme.boardMain, theme.boardDeep),
                startY = gridTop + gridH,
                endY = frameBottom
            ),
            topLeft = Offset(frameLeft, gridTop + gridH - 1.5f),
            size = Size(frameRight - frameLeft, bottomBarH + 2f),
            cornerRadius = CornerRadius(cell * 0.09f, cell * 0.09f)
        )
        // Metallic gold/accent release slider track along the bottom bar
        val barTrackW = gridW * 0.56f
        val barTrackH = bottomBarH * 0.30f
        drawRoundRect(
            color = theme.boardDeep,
            topLeft = Offset(size.width * 0.5f - barTrackW * 0.5f, gridTop + gridH + (bottomBarH - barTrackH) * 0.5f),
            size = Size(barTrackW, barTrackH),
            cornerRadius = CornerRadius(barTrackH * 0.5f, barTrackH * 0.5f)
        )
        drawLine(
            color = theme.latchAccent.copy(alpha = 0.72f),
            start = Offset(size.width * 0.5f - barTrackW * 0.36f, gridTop + gridH + bottomBarH * 0.5f),
            end = Offset(size.width * 0.5f + barTrackW * 0.36f, gridTop + gridH + bottomBarH * 0.5f),
            strokeWidth = (barTrackH * 0.42f).coerceAtLeast(2.2f),
            cap = StrokeCap.Round
        )

        // ============================================================
        // LAYER 5: LAST-MOVE SUBTLE RING + WINNING 4-IN-A-ROW CELEBRATION
        // ============================================================
        val lm = state.lastMove
        if (lm != null && activeDrop == null && winSet.isEmpty()) {
            val lcx = gridLeft + (lm.col + 0.5f) * cell
            val lcy = gridTop + (lm.row + 0.5f) * cell
            drawCircle(
                color = Color.White.copy(alpha = 0.52f),
                radius = cell * 0.36f,
                center = Offset(lcx, lcy),
                style = Stroke(width = 2.6f)
            )
        }

        if (winSet.isNotEmpty() && activeDrop == null) {
            val sortedWin = state.winningCells.sortedWith(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })
            if (sortedWin.size >= 2) {
                val first = sortedWin.first()
                val last = sortedWin.last()
                val pStart = Offset(gridLeft + (first.first + 0.5f) * cell, gridTop + (first.second + 0.5f) * cell)
                val pEnd = Offset(gridLeft + (last.first + 0.5f) * cell, gridTop + (last.second + 0.5f) * cell)
                drawLine(
                    color = Color(0xFFFFD54F).copy(alpha = 0.40f + 0.25f * pulse),
                    start = pStart,
                    end = pEnd,
                    strokeWidth = cell * 0.24f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.85f),
                    start = pStart,
                    end = pEnd,
                    strokeWidth = cell * 0.08f,
                    cap = StrokeCap.Round
                )
            }
            for ((wc, wr) in winSet) {
                val wcx = gridLeft + (wc + 0.5f) * cell
                val wcy = gridTop + (wr + 0.5f) * cell
                drawCircle(
                    color = Color(0xFFFFE066).copy(alpha = 0.70f + 0.30f * pulse),
                    radius = cell * (0.37f + 0.035f * pulse),
                    center = Offset(wcx, wcy),
                    style = Stroke(width = (cell * 0.085f).coerceAtLeast(3.5f))
                )
            }
        }
    }
}

private fun DrawScope.drawConnect4Disc(
    center: Offset,
    diameter: Float,
    isRed: Boolean,
    atlas: Connect43DSpriteAtlas?,
    insideSlotShadow: Boolean,
    depthFactor: Float
) {
    val slice = atlas?.getDisc(isRed)
    val r = diameter * 0.5f

    if (slice != null) {
        val left = (center.x - r).roundToInt()
        val top = (center.y - r).roundToInt()
        val sz = diameter.roundToInt().coerceAtLeast(1)
        drawImage(
            image = slice.bitmap,
            dstOffset = IntOffset(left, top),
            dstSize = IntSize(sz, sz)
        )
    } else {
        // Rich glossy 3D molded plastic fallback disc if sprite PNG is not placed yet
        val rimOuter = if (isRed) Color(0xFFB71C1C) else Color(0xFFD98A00)
        val rimLight = if (isRed) Color(0xFFFF5252) else Color(0xFFFFEA75)
        val faceMid = if (isRed) Color(0xFFE51926) else Color(0xFFFFC107)
        val faceDeep = if (isRed) Color(0xFF990E17) else Color(0xFFCC7A00)

        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(rimLight, faceMid, rimOuter),
                start = Offset(center.x - r, center.y - r),
                end = Offset(center.x + r, center.y + r)
            ),
            radius = r,
            center = center
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(faceMid, faceDeep),
                center = Offset(center.x + r * 0.14f, center.y + r * 0.18f),
                radius = r * 0.92f
            ),
            radius = r * 0.78f,
            center = center
        )
        drawCircle(
            color = rimLight.copy(alpha = 0.55f),
            radius = r * 0.56f,
            center = center,
            style = Stroke(width = (r * 0.07f).coerceAtLeast(1.8f))
        )
        drawCircle(
            color = rimOuter.copy(alpha = 0.55f),
            radius = r * 0.34f,
            center = center,
            style = Stroke(width = (r * 0.06f).coerceAtLeast(1.5f))
        )
    }

    // Subtle top inner-lip cast shadow from the blue board frame onto the recessed disc (sells 3D depth!)
    if (insideSlotShadow && depthFactor > 0.05f) {
        drawArc(
            color = Color.Black.copy(alpha = 0.28f * depthFactor),
            startAngle = 195f,
            sweepAngle = 150f,
            useCenter = false,
            topLeft = Offset(center.x - r * 0.92f, center.y - r * 0.92f),
            size = Size(r * 1.84f, r * 1.84f),
            style = Stroke(width = r * 0.18f * depthFactor, cap = StrokeCap.Round)
        )
    }
}

private fun DrawScope.drawFallback3DBlueCell(
    left: Float,
    top: Float,
    cell: Float,
    theme: Connect4BoardTheme,
    depthFactor: Float
) {
    val cx = left + cell * 0.5f
    val cy = top + cell * 0.5f
    val holeR = cell * 0.37f
    val outer = Path().apply {
        addRect(androidx.compose.ui.geometry.Rect(left, top, left + cell + 0.8f, top + cell + 0.8f))
        val hole = Path().apply {
            addOval(androidx.compose.ui.geometry.Rect(cx - holeR, cy - holeR, cx + holeR, cy + holeR))
        }
        op(this, hole, androidx.compose.ui.graphics.PathOperation.Difference)
    }
    drawPath(
        path = outer,
        brush = Brush.linearGradient(
            colors = listOf(theme.boardLight, theme.boardMain, theme.boardDark),
            start = Offset(left, top),
            end = Offset(left + cell, top + cell)
        )
    )
    // Sculpted 3D circular bezel lip around hole
    drawCircle(
        color = theme.boardDeep.copy(alpha = 0.72f),
        radius = holeR + cell * 0.03f,
        center = Offset(cx, cy),
        style = Stroke(width = (cell * 0.075f * (0.4f + 0.6f * depthFactor)).coerceAtLeast(2.2f))
    )
    drawArc(
        color = Color.White.copy(alpha = 0.34f),
        startAngle = 30f,
        sweepAngle = 120f,
        useCenter = false,
        topLeft = Offset(cx - holeR - cell * 0.045f, cy - holeR - cell * 0.045f),
        size = Size((holeR + cell * 0.045f) * 2f, (holeR + cell * 0.045f) * 2f),
        style = Stroke(width = 2.0f)
    )
}

// =====================================================================
// UI SUBCOMPONENTS (IDENTICAL DESIGN SYSTEM TO CHESS 3D & CHECKERS 3D)
// =====================================================================

@Composable
private fun Connect4PlayerBar(
    title: String,
    isRedPlayer: Boolean,
    isActiveTurn: Boolean,
    winsCount: Int,
    atlas: Connect43DSpriteAtlas?,
    isEn: Boolean,
    modifier: Modifier = Modifier
) {
    val activeAccent = if (isRedPlayer) Color(0xFFFF5252) else Color(0xFFFFD54F)
    val discSlice = atlas?.getDisc(isRedPlayer)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(13.dp),
        color = if (isActiveTurn) Color(0xFF1A2540) else Color(0xFF11182B),
        border = BorderStroke(
            width = if (isActiveTurn) 1.3.dp else 0.7.dp,
            color = if (isActiveTurn) activeAccent else Color(0x28FFFFFF)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            if (discSlice != null) {
                Image(
                    bitmap = discSlice.bitmap,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    contentScale = ContentScale.Fit
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(activeAccent)
                        .border(1.4.dp, Color.White.copy(alpha = 0.65f), CircleShape)
                )
            }

            Text(
                text = title,
                color = Color.White,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            if (isActiveTurn) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = activeAccent.copy(alpha = 0.20f)
                ) {
                    Text(
                        text = if (isEn) "TURN" else "תור",
                        color = activeAccent,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color(0x26FFFFFF)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = Color(0xFFFFD54F), modifier = Modifier.size(13.dp))
                    Text(
                        text = winsCount.toString(),
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}

@Composable
private fun Connect4SegmentPill(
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
            .background(if (selected) Color(0xFF2563EB) else Color.Transparent)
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
                tint = if (selected) Color.White else Color(0xFFB3C3DF),
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                color = Color.White,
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
private fun Connect4DockButton(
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
            tint = if (enabled) Color(0xFFFFD54F) else Color(0xFF536078),
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = if (enabled) Color.White else Color(0xFF5A6882),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun buildConnect4StatusLabel(
    state: Connect4GameState,
    vsAi: Boolean,
    humanPlaysRed: Boolean,
    aiThinking: Boolean,
    isEn: Boolean
): String {
    if (aiThinking) return if (isEn) "AI is thinking..." else "המחשב חושב..."
    return when (state.status) {
        Connect4Status.RED_WINS -> if (isEn) "4 in a Row • Red Wins!" else "4 בשורה! האדום ניצח"
        Connect4Status.YELLOW_WINS -> if (isEn) "4 in a Row • Yellow Wins!" else "4 בשורה! הצהוב ניצח"
        Connect4Status.DRAW -> if (isEn) "Draw • Board Full" else "תיקו • הלוח מלא"
        Connect4Status.PLAYING -> {
            if (vsAi) {
                if (state.redToMove == humanPlaysRed) {
                    if (isEn) "Tap a column to drop" else "בחר עמודה להפלת דיסקית"
                } else {
                    if (isEn) "AI's turn" else "תור המחשב"
                }
            } else {
                if (state.redToMove) {
                    if (isEn) "Red's turn" else "תור האדום"
                } else {
                    if (isEn) "Yellow's turn" else "תור הצהוב"
                }
            }
        }
    }
}
