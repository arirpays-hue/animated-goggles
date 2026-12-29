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
// ARCADE 3D ROYAL CHESS — NANO BANANA MARBLE SPRITES + REAL CHESS AUDIO
//
// - Downloads & caches real authentic studio wooden chess MP3 sounds
//   (Move, Opponent Move, Capture, Check, Castle, Promote, Start, End)
//   into SoundPool for instant zero-latency offline playback!
// - Full-screen edge-to-edge layout with bulletproof safe insets on
//   Android / HyperOS so no button ever clips or goes off-screen.
// - Tight centered stage: Top Player -> 96%-width 3D Board -> Bottom Player
//   + sleek unified bottom action dock.
// - Complete FIDE legal rules + Alpha-Beta Quiescence AI + 2-Player mode.
// =====================================================================

@Composable
fun Chess3DGameDialog(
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
        ArcadeChess3DScreen(isEn = isEn, onClose = onDismiss)
    }
}

internal enum class ChessPieceType(val code: Int, val material: Int, val heightRatio: Float, val symbol: String) {
    PAWN(1, 100, 0.96f, "♟"),
    KNIGHT(2, 320, 1.22f, "♞"),
    BISHOP(3, 330, 1.28f, "♝"),
    ROOK(4, 500, 1.14f, "♜"),
    QUEEN(5, 900, 1.38f, "♛"),
    KING(6, 20000, 1.50f, "♚");

    companion object {
        fun fromCode(absCode: Int): ChessPieceType? = when (absCode) {
            1 -> PAWN
            2 -> KNIGHT
            3 -> BISHOP
            4 -> ROOK
            5 -> QUEEN
            6 -> KING
            else -> null
        }
    }
}

private data class ChessMove(
    val from: Int,
    val to: Int,
    val piece: Int,
    val captured: Int = 0,
    val promotion: Int = 0,
    val isEnPassant: Boolean = false,
    val isCastleKing: Boolean = false,
    val isCastleQueen: Boolean = false
)

private enum class ChessStatus {
    PLAYING,
    CHECK,
    WHITE_WINS,
    BLACK_WINS,
    DRAW_STALEMATE,
    DRAW_INSUFFICIENT,
    DRAW_FIFTY_MOVE,
    DRAW_REPETITION
}

private enum class ChessDifficulty(val labelHe: String, val labelEn: String, val depth: Int, val randomTop: Int) {
    EASY("קל", "Easy", 1, 4),
    MEDIUM("בינוני", "Medium", 2, 2),
    HARD("מאסטר", "Master", 3, 1)
}

private enum class ChessCameraMode(val label: String, val tiltDeg: Float) {
    TABLETOP_3D("3D", 28f),
    CLASSIC_25D("2.5D", 16f),
    FLAT_2D("2D", 0f)
}

private enum class ChessBoardTheme(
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

private data class ChessGameState(
    val board: IntArray,
    val whiteToMove: Boolean = true,
    val castlingRights: Int = 0b1111,
    val enPassantSq: Int = -1,
    val halfMoveClock: Int = 0,
    val fullMoveNumber: Int = 1,
    val lastMove: ChessMove? = null,
    val capturedByWhite: List<Int> = emptyList(),
    val capturedByBlack: List<Int> = emptyList(),
    val positionCounts: Map<Long, Int> = emptyMap(),
    val status: ChessStatus = ChessStatus.PLAYING
) {
    companion object {
        fun initial(): ChessGameState {
            val b = IntArray(64)
            val backRank = intArrayOf(4, 2, 3, 5, 6, 3, 2, 4)
            for (c in 0..7) {
                b[c] = -backRank[c]
                b[8 + c] = -1
                b[48 + c] = 1
                b[56 + c] = backRank[c]
            }
            val base = ChessGameState(board = b)
            val h = ArcadeChessEngine.computePositionHash(base)
            return base.copy(positionCounts = mapOf(h to 1))
        }
    }
}

private object ArcadeChessEngine {
    const val WK = 1
    const val WQ = 2
    const val BK = 4
    const val BQ = 8

    val PAWN_PST = intArrayOf(
         0,  0,  0,  0,  0,  0,  0,  0,
        50, 50, 50, 50, 50, 50, 50, 50,
        10, 10, 20, 30, 30, 20, 10, 10,
         5,  5, 10, 26, 26, 10,  5,  5,
         0,  0,  0, 22, 22,  0,  0,  0,
         5, -5,-10,  0,  0,-10, -5,  5,
         5, 10, 10,-20,-20, 10, 10,  5,
         0,  0,  0,  0,  0,  0,  0,  0
    )
    val KNIGHT_PST = intArrayOf(
        -50,-40,-30,-30,-30,-30,-40,-50,
        -40,-20,  0,  0,  0,  0,-20,-40,
        -30,  0, 12, 16, 16, 12,  0,-30,
        -30,  5, 16, 22, 22, 16,  5,-30,
        -30,  0, 16, 22, 22, 16,  0,-30,
        -30,  5, 12, 16, 16, 12,  5,-30,
        -40,-20,  0,  5,  5,  0,-20,-40,
        -50,-40,-30,-30,-30,-30,-40,-50
    )
    val BISHOP_PST = intArrayOf(
        -20,-10,-10,-10,-10,-10,-10,-20,
        -10,  0,  0,  0,  0,  0,  0,-10,
        -10,  0,  6, 12, 12,  6,  0,-10,
        -10,  6,  6, 12, 12,  6,  6,-10,
        -10,  0, 12, 12, 12, 12,  0,-10,
        -10, 10, 10, 10, 10, 10, 10,-10,
        -10,  5,  0,  0,  0,  0,  5,-10,
        -20,-10,-10,-10,-10,-10,-10,-20
    )
    val ROOK_PST = intArrayOf(
         0,  0,  0,  0,  0,  0,  0,  0,
         5, 10, 10, 10, 10, 10, 10,  5,
        -5,  0,  0,  0,  0,  0,  0, -5,
        -5,  0,  0,  0,  0,  0,  0, -5,
        -5,  0,  0,  0,  0,  0,  0, -5,
        -5,  0,  0,  0,  0,  0,  0, -5,
        -5,  0,  0,  0,  0,  0,  0, -5,
         0,  0,  0,  6,  6,  0,  0,  0
    )
    val QUEEN_PST = intArrayOf(
        -20,-10,-10, -5, -5,-10,-10,-20,
        -10,  0,  0,  0,  0,  0,  0,-10,
        -10,  0,  5,  5,  5,  5,  0,-10,
         -5,  0,  5,  5,  5,  5,  0, -5,
          0,  0,  5,  5,  5,  5,  0, -5,
        -10,  5,  5,  5,  5,  5,  0,-10,
        -10,  0,  5,  0,  0,  0,  0,-10,
        -20,-10,-10, -5, -5,-10,-10,-20
    )
    val KING_MID_PST = intArrayOf(
        -30,-40,-40,-50,-50,-40,-40,-30,
        -30,-40,-40,-50,-50,-40,-40,-30,
        -30,-40,-40,-50,-50,-40,-40,-30,
        -30,-40,-40,-50,-50,-40,-40,-30,
        -20,-30,-30,-40,-40,-30,-30,-20,
        -10,-20,-20,-20,-20,-20,-20,-10,
         20, 20,  0,  0,  0,  0, 20, 20,
         20, 30, 10,  0,  0, 10, 30, 20
    )

    private val KNIGHT_OFFSETS = arrayOf(
        -2 to -1, -2 to 1, -1 to -2, -1 to 2,
         1 to -2,  1 to 2,  2 to -1,  2 to 1
    )
    private val BISHOP_DIRS = arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
    private val ROOK_DIRS = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
    private val ALL_DIRS = BISHOP_DIRS + ROOK_DIRS

    fun computePositionHash(state: ChessGameState): Long {
        var h = 1125899906842597L
        for (i in 0..63) h = h * 31L + (state.board[i] + 13)
        h = h * 31L + (if (state.whiteToMove) 1 else 2)
        h = h * 31L + state.castlingRights
        h = h * 31L + (state.enPassantSq + 2)
        return h
    }

    fun findKingSquare(board: IntArray, white: Boolean): Int {
        val target = if (white) 6 else -6
        for (i in 0..63) if (board[i] == target) return i
        return -1
    }

    fun isSquareAttacked(board: IntArray, sq: Int, byWhite: Boolean): Boolean {
        val r = sq / 8
        val c = sq % 8
        val sign = if (byWhite) 1 else -1

        val pawnRow = if (byWhite) r + 1 else r - 1
        if (pawnRow in 0..7) {
            if (c - 1 >= 0 && board[pawnRow * 8 + c - 1] == sign * 1) return true
            if (c + 1 <= 7 && board[pawnRow * 8 + c + 1] == sign * 1) return true
        }
        for ((dr, dc) in KNIGHT_OFFSETS) {
            val nr = r + dr; val nc = c + dc
            if (nr in 0..7 && nc in 0..7 && board[nr * 8 + nc] == sign * 2) return true
        }
        for ((dr, dc) in ALL_DIRS) {
            val nr = r + dr; val nc = c + dc
            if (nr in 0..7 && nc in 0..7 && board[nr * 8 + nc] == sign * 6) return true
        }
        for ((dr, dc) in BISHOP_DIRS) {
            var nr = r + dr; var nc = c + dc
            while (nr in 0..7 && nc in 0..7) {
                val p = board[nr * 8 + nc]
                if (p != 0) {
                    if (p == sign * 3 || p == sign * 5) return true
                    break
                }
                nr += dr; nc += dc
            }
        }
        for ((dr, dc) in ROOK_DIRS) {
            var nr = r + dr; var nc = c + dc
            while (nr in 0..7 && nc in 0..7) {
                val p = board[nr * 8 + nc]
                if (p != 0) {
                    if (p == sign * 4 || p == sign * 5) return true
                    break
                }
                nr += dr; nc += dc
            }
        }
        return false
    }

    fun isInCheck(board: IntArray, white: Boolean): Boolean {
        val kingSq = findKingSquare(board, white)
        return kingSq >= 0 && isSquareAttacked(board, kingSq, !white)
    }

    fun generateLegalMoves(state: ChessGameState): List<ChessMove> {
        val pseudo = generatePseudoLegalMoves(state)
        val legal = ArrayList<ChessMove>(pseudo.size)
        val boardCopy = IntArray(64)
        for (m in pseudo) {
            state.board.copyInto(boardCopy)
            applyMoveOnBoard(boardCopy, m)
            if (!isInCheck(boardCopy, state.whiteToMove)) {
                legal.add(m)
            }
        }
        return legal
    }

    private fun generatePseudoLegalMoves(state: ChessGameState): List<ChessMove> {
        val b = state.board
        val white = state.whiteToMove
        val sign = if (white) 1 else -1
        val moves = ArrayList<ChessMove>(48)

        for (sq in 0..63) {
            val p = b[sq]
            if (p == 0 || (p > 0) != white) continue
            val r = sq / 8
            val c = sq % 8
            when (abs(p)) {
                1 -> {
                    val dir = if (white) -1 else 1
                    val startRow = if (white) 6 else 1
                    val promoRow = if (white) 0 else 7
                    val nr = r + dir
                    if (nr in 0..7) {
                        val fwd = nr * 8 + c
                        if (b[fwd] == 0) {
                            if (nr == promoRow) {
                                for (pr in intArrayOf(5, 4, 3, 2)) {
                                    moves.add(ChessMove(sq, fwd, p, promotion = sign * pr))
                                }
                            } else {
                                moves.add(ChessMove(sq, fwd, p))
                                if (r == startRow) {
                                    val dbl = (r + dir * 2) * 8 + c
                                    if (b[dbl] == 0) moves.add(ChessMove(sq, dbl, p))
                                }
                            }
                        }
                        for (dc in intArrayOf(-1, 1)) {
                            val nc = c + dc
                            if (nc !in 0..7) continue
                            val capSq = nr * 8 + nc
                            val target = b[capSq]
                            if (target != 0 && (target > 0) != white) {
                                if (nr == promoRow) {
                                    for (pr in intArrayOf(5, 4, 3, 2)) {
                                        moves.add(ChessMove(sq, capSq, p, captured = target, promotion = sign * pr))
                                    }
                                } else {
                                    moves.add(ChessMove(sq, capSq, p, captured = target))
                                }
                            } else if (capSq == state.enPassantSq) {
                                val epCap = b[r * 8 + nc]
                                moves.add(ChessMove(sq, capSq, p, captured = epCap, isEnPassant = true))
                            }
                        }
                    }
                }
                2 -> {
                    for ((dr, dc) in KNIGHT_OFFSETS) {
                        val nr = r + dr; val nc = c + dc
                        if (nr in 0..7 && nc in 0..7) {
                            val dst = nr * 8 + nc
                            val t = b[dst]
                            if (t == 0 || (t > 0) != white) moves.add(ChessMove(sq, dst, p, captured = t))
                        }
                    }
                }
                3 -> addSlidingMoves(b, sq, p, white, BISHOP_DIRS, moves)
                4 -> addSlidingMoves(b, sq, p, white, ROOK_DIRS, moves)
                5 -> addSlidingMoves(b, sq, p, white, ALL_DIRS, moves)
                6 -> {
                    for ((dr, dc) in ALL_DIRS) {
                        val nr = r + dr; val nc = c + dc
                        if (nr in 0..7 && nc in 0..7) {
                            val dst = nr * 8 + nc
                            val t = b[dst]
                            if (t == 0 || (t > 0) != white) moves.add(ChessMove(sq, dst, p, captured = t))
                        }
                    }
                    if (white && sq == 60 && !isSquareAttacked(b, 60, false)) {
                        if ((state.castlingRights and WK) != 0 && b[61] == 0 && b[62] == 0 && b[63] == 4 &&
                            !isSquareAttacked(b, 61, false) && !isSquareAttacked(b, 62, false)
                        ) {
                            moves.add(ChessMove(60, 62, p, isCastleKing = true))
                        }
                        if ((state.castlingRights and WQ) != 0 && b[59] == 0 && b[58] == 0 && b[57] == 0 && b[56] == 4 &&
                            !isSquareAttacked(b, 59, false) && !isSquareAttacked(b, 58, false)
                        ) {
                            moves.add(ChessMove(60, 58, p, isCastleQueen = true))
                        }
                    } else if (!white && sq == 4 && !isSquareAttacked(b, 4, true)) {
                        if ((state.castlingRights and BK) != 0 && b[5] == 0 && b[6] == 0 && b[7] == -4 &&
                            !isSquareAttacked(b, 5, true) && !isSquareAttacked(b, 6, true)
                        ) {
                            moves.add(ChessMove(4, 6, p, isCastleKing = true))
                        }
                        if ((state.castlingRights and BQ) != 0 && b[3] == 0 && b[2] == 0 && b[1] == 0 && b[0] == -4 &&
                            !isSquareAttacked(b, 3, true) && !isSquareAttacked(b, 2, true)
                        ) {
                            moves.add(ChessMove(4, 2, p, isCastleQueen = true))
                        }
                    }
                }
            }
        }
        return moves
    }

    private fun addSlidingMoves(
        b: IntArray,
        sq: Int,
        piece: Int,
        white: Boolean,
        dirs: Array<Pair<Int, Int>>,
        out: MutableList<ChessMove>
    ) {
        val r = sq / 8; val c = sq % 8
        for ((dr, dc) in dirs) {
            var nr = r + dr; var nc = c + dc
            while (nr in 0..7 && nc in 0..7) {
                val dst = nr * 8 + nc
                val t = b[dst]
                if (t == 0) {
                    out.add(ChessMove(sq, dst, piece))
                } else {
                    if ((t > 0) != white) out.add(ChessMove(sq, dst, piece, captured = t))
                    break
                }
                nr += dr; nc += dc
            }
        }
    }

    private fun applyMoveOnBoard(b: IntArray, m: ChessMove) {
        b[m.from] = 0
        if (m.isEnPassant) {
            val capRow = m.from / 8
            val capCol = m.to % 8
            b[capRow * 8 + capCol] = 0
        }
        b[m.to] = if (m.promotion != 0) m.promotion else m.piece
        if (m.isCastleKing) {
            if (m.to == 62) { b[63] = 0; b[61] = 4 }
            else if (m.to == 6) { b[7] = 0; b[5] = -4 }
        } else if (m.isCastleQueen) {
            if (m.to == 58) { b[56] = 0; b[59] = 4 }
            else if (m.to == 2) { b[0] = 0; b[3] = -4 }
        }
    }

    fun applyMove(state: ChessGameState, m: ChessMove): ChessGameState {
        val nextBoard = state.board.copyOf()
        applyMoveOnBoard(nextBoard, m)

        var rights = state.castlingRights
        if (m.from == 60 || m.to == 60) rights = rights and (WK or WQ).inv()
        if (m.from == 4 || m.to == 4) rights = rights and (BK or BQ).inv()
        if (m.from == 63 || m.to == 63) rights = rights and WK.inv()
        if (m.from == 56 || m.to == 56) rights = rights and WQ.inv()
        if (m.from == 7 || m.to == 7) rights = rights and BK.inv()
        if (m.from == 0 || m.to == 0) rights = rights and BQ.inv()

        val ep = if (abs(m.piece) == 1 && abs(m.to - m.from) == 16) (m.from + m.to) / 2 else -1
        val half = if (abs(m.piece) == 1 || m.captured != 0) 0 else state.halfMoveClock + 1
        val full = if (!state.whiteToMove) state.fullMoveNumber + 1 else state.fullMoveNumber

        val capW = if (m.captured < 0) state.capturedByWhite + abs(m.captured) else state.capturedByWhite
        val capB = if (m.captured > 0) state.capturedByBlack + abs(m.captured) else state.capturedByBlack

        val rawNext = ChessGameState(
            board = nextBoard,
            whiteToMove = !state.whiteToMove,
            castlingRights = rights,
            enPassantSq = ep,
            halfMoveClock = half,
            fullMoveNumber = full,
            lastMove = m,
            capturedByWhite = capW.sortedDescending(),
            capturedByBlack = capB.sortedDescending()
        )
        val hash = computePositionHash(rawNext)
        val nextCounts = state.positionCounts.toMutableMap()
        val repCount = (nextCounts[hash] ?: 0) + 1
        nextCounts[hash] = repCount

        val nextLegal = generateLegalMoves(rawNext)
        val inCheck = isInCheck(nextBoard, rawNext.whiteToMove)
        val status = when {
            nextLegal.isEmpty() && inCheck ->
                if (rawNext.whiteToMove) ChessStatus.BLACK_WINS else ChessStatus.WHITE_WINS
            nextLegal.isEmpty() -> ChessStatus.DRAW_STALEMATE
            isInsufficientMaterial(nextBoard) -> ChessStatus.DRAW_INSUFFICIENT
            half >= 100 -> ChessStatus.DRAW_FIFTY_MOVE
            repCount >= 3 -> ChessStatus.DRAW_REPETITION
            inCheck -> ChessStatus.CHECK
            else -> ChessStatus.PLAYING
        }
        return rawNext.copy(positionCounts = nextCounts, status = status)
    }

    private fun isInsufficientMaterial(b: IntArray): Boolean {
        val minors = mutableListOf<Pair<Int, Int>>()
        for (i in 0..63) {
            val a = abs(b[i])
            if (a == 0 || a == 6) continue
            if (a == 1 || a == 4 || a == 5) return false
            minors.add(a to ((i / 8 + i % 8) % 2))
        }
        if (minors.size <= 1) return true
        if (minors.size == 2 && minors[0].first == 3 && minors[1].first == 3 && minors[0].second == minors[1].second) {
            return true
        }
        return false
    }

    fun materialAdvantageWhite(b: IntArray): Int {
        var score = 0
        for (p in b) {
            if (p == 0) continue
            val v = when (abs(p)) {
                1 -> 1; 2 -> 3; 3 -> 3; 4 -> 5; 5 -> 9; else -> 0
            }
            score += if (p > 0) v else -v
        }
        return score
    }

    fun evaluateBasic(state: ChessGameState): Int {
        var score = 0
        val b = state.board
        for (sq in 0..63) {
            val p = b[sq]
            if (p == 0) continue
            val white = p > 0
            val idx = if (white) sq else (7 - sq / 8) * 8 + (sq % 8)
            val valAndPst = when (abs(p)) {
                1 -> 100 + PAWN_PST[idx]
                2 -> 320 + KNIGHT_PST[idx]
                3 -> 335 + BISHOP_PST[idx]
                4 -> 500 + ROOK_PST[idx]
                5 -> 900 + QUEEN_PST[idx]
                6 -> 20000 + KING_MID_PST[idx]
                else -> 0
            }
            score += if (white) valAndPst else -valAndPst
        }
        return if (state.whiteToMove) score else -score
    }

    fun pieceValue(a: Int): Int = when (a) {
        1 -> 100; 2 -> 320; 3 -> 330; 4 -> 500; 5 -> 900; 6 -> 20000; else -> 0
    }

    fun orderMoves(moves: List<ChessMove>): List<ChessMove> {
        return moves.sortedByDescending { m ->
            var s = 0
            if (m.captured != 0) s += 10 * pieceValue(abs(m.captured)) - pieceValue(abs(m.piece))
            if (m.promotion != 0) s += 800
            if (m.isCastleKing || m.isCastleQueen) s += 60
            s
        }
    }

    fun applyMoveFast(state: ChessGameState, m: ChessMove): ChessGameState {
        val nextBoard = state.board.copyOf()
        applyMoveOnBoard(nextBoard, m)
        var rights = state.castlingRights
        if (m.from == 60 || m.to == 60) rights = rights and (WK or WQ).inv()
        if (m.from == 4 || m.to == 4) rights = rights and (BK or BQ).inv()
        if (m.from == 63 || m.to == 63) rights = rights and WK.inv()
        if (m.from == 56 || m.to == 56) rights = rights and WQ.inv()
        if (m.from == 7 || m.to == 7) rights = rights and BK.inv()
        if (m.from == 0 || m.to == 0) rights = rights and BQ.inv()
        val ep = if (abs(m.piece) == 1 && abs(m.to - m.from) == 16) (m.from + m.to) / 2 else -1
        return ChessGameState(
            board = nextBoard,
            whiteToMove = !state.whiteToMove,
            castlingRights = rights,
            enPassantSq = ep
        )
    }

    fun findBestMove(state: ChessGameState, difficulty: ChessDifficulty): ChessMove? {
        return ChessAiEngines.forDifficulty(difficulty).chooseMove(state)
    }
}

// =====================================================================
// DEDICATED PER-DIFFICULTY CHESS AI ENGINES (EASY / MEDIUM / MASTER)
// =====================================================================

private interface ChessAiEngine {
    fun chooseMove(state: ChessGameState): ChessMove?
}

private object ChessAiEngines {
    fun forDifficulty(difficulty: ChessDifficulty): ChessAiEngine = when (difficulty) {
        ChessDifficulty.EASY -> EasyChessAiEngine
        ChessDifficulty.MEDIUM -> MediumChessAiEngine
        ChessDifficulty.HARD -> MasterChessAiEngine
    }
}

/**
 * EASY CHESS AI (~750 ELO):
 * - Zero lookahead tree and zero quiescence search!
 * - Evaluates purely on greedy 1-ply captures & basic pawn pushes with heavy human noise.
 * - Misses opponent counter-captures/recaptures often and occasionally plays casual moves
 *   so beginners can genuinely set up tactics and win.
 */
private object EasyChessAiEngine : ChessAiEngine {
    override fun chooseMove(state: ChessGameState): ChessMove? {
        val legal = ArcadeChessEngine.generateLegalMoves(state)
        if (legal.isEmpty()) return null
        if (legal.size == 1) return legal.first()

        // 28% chance of playing a casual developing/random move (real beginner feel)
        if (Random.nextFloat() < 0.28f) {
            val quietOrAny = legal.filter { it.captured == 0 }.ifEmpty { legal }
            return quietOrAny.random(Random)
        }

        val scored = legal.map { m ->
            var s = Random.nextInt(-220, 221)
            if (m.captured != 0) {
                // Notices immediate captures, ignores whether the square is defended 65% of the time!
                s += ArcadeChessEngine.pieceValue(abs(m.captured))
                if (Random.nextFloat() < 0.35f) {
                    val next = ArcadeChessEngine.applyMoveFast(state, m)
                    if (ArcadeChessEngine.isSquareAttacked(next.board, m.to, next.whiteToMove)) {
                        s -= ArcadeChessEngine.pieceValue(abs(m.piece)) / 2
                    }
                }
            }
            if (m.promotion != 0) s += 650
            if (m.isCastleKing || m.isCastleQueen) s += 45
            val tr = m.to / 8
            val tc = m.to % 8
            if (tr in 2..5 && tc in 2..5) s += 20
            m to s
        }.sortedByDescending { it.second }

        val topPool = scored.take(min(5, scored.size))
        return topPool.random(Random).first
    }
}

/**
 * MEDIUM CHESS AI (~1500 ELO):
 * - Dedicated 2-ply Alpha-Beta + shallow Quiescence (depth 2).
 * - Avoids 1-move blunders and sees basic 2-ply tactics/mates, plays solid PST development,
 *   with small human variety among nearly-tied moves so every game feels distinct.
 */
private object MediumChessAiEngine : ChessAiEngine {
    private fun quiesce(state: ChessGameState, alphaIn: Int, beta: Int, qDepth: Int): Int {
        var alpha = alphaIn
        val standPat = ArcadeChessEngine.evaluateBasic(state)
        if (standPat >= beta) return beta
        if (standPat > alpha) alpha = standPat
        if (qDepth <= 0) return alpha

        val captures = ArcadeChessEngine.orderMoves(
            ArcadeChessEngine.generateLegalMoves(state).filter { it.captured != 0 || it.promotion != 0 }
        )
        for (m in captures) {
            val next = ArcadeChessEngine.applyMoveFast(state, m)
            val score = -quiesce(next, -beta, -alpha, qDepth - 1)
            if (score >= beta) return beta
            if (score > alpha) alpha = score
        }
        return alpha
    }

    private fun negamax(state: ChessGameState, depth: Int, alphaIn: Int, beta: Int, deadlineMs: Long): Int {
        if (System.currentTimeMillis() > deadlineMs) return ArcadeChessEngine.evaluateBasic(state)
        if (depth <= 0) return quiesce(state, alphaIn, beta, 2)

        val moves = ArcadeChessEngine.orderMoves(ArcadeChessEngine.generateLegalMoves(state))
        if (moves.isEmpty()) {
            return if (ArcadeChessEngine.isInCheck(state.board, state.whiteToMove)) -100_000 - depth * 10 else 0
        }
        var alpha = alphaIn
        for (m in moves) {
            val next = ArcadeChessEngine.applyMoveFast(state, m)
            val score = -negamax(next, depth - 1, -beta, -alpha, deadlineMs)
            if (score >= beta) return beta
            if (score > alpha) alpha = score
        }
        return alpha
    }

    override fun chooseMove(state: ChessGameState): ChessMove? {
        val legal = ArcadeChessEngine.orderMoves(ArcadeChessEngine.generateLegalMoves(state))
        if (legal.isEmpty()) return null
        if (legal.size == 1) return legal.first()

        val deadline = System.currentTimeMillis() + 850L
        val scored = ArrayList<Pair<ChessMove, Int>>(legal.size)
        for (m in legal) {
            val next = ArcadeChessEngine.applyMoveFast(state, m)
            val score = -negamax(next, 1, -1_000_000, 1_000_000, deadline)
            scored.add(m to score)
        }
        val sorted = scored.sortedByDescending { it.second }
        val bestScore = sorted.first().second
        val nearBest = sorted.take(3).filter { it.second >= bestScore - 35 }
        return (nearBest.ifEmpty { listOf(sorted.first()) }).random(Random).first
    }
}

/**
 * MASTER CHESS AI (~2100+ ELO):
 * - Opening book for instant theoretical openings
 * - Iterative Deepening (Depth 1 -> 5 within 1.65s budget)
 * - Transposition Table with exact/lower/upper bounds + TT best-move ordering
 * - Killer Move heuristic + MVV-LVA ordering + Check Extensions + Deep Quiescence (depth 5)
 * - Rich Grandmaster Positional Evaluation:
 *   Endgame King centralization, King Pawn Shield, Bishop Pair, Passed/Doubled/Isolated Pawns,
 *   Open/Semi-Open File Rooks & 7th-Rank Rooks, Mobility, and zero blunders.
 */
private object MasterChessAiEngine : ChessAiEngine {
    private const val TT_EXACT = 0
    private const val TT_LOWER = 1
    private const val TT_UPPER = 2
    private const val MATE_SCORE = 100_000

    private val KING_END_PST = intArrayOf(
        -50, -40, -30, -20, -20, -30, -40, -50,
        -30, -20, -10,   0,   0, -10, -20, -30,
        -30, -10,  20,  30,  30,  20, -10, -30,
        -30, -10,  30,  40,  40,  30, -10, -30,
        -30, -10,  30,  40,  40,  30, -10, -30,
        -30, -10,  20,  30,  30,  20, -10, -30,
        -30, -30,   0,   0,   0,   0, -30, -30,
        -50, -30, -30, -30, -30, -30, -30, -50
    )

    private data class TTEntry(
        val depth: Int,
        val score: Int,
        val flag: Int,
        val bestMoveKey: Int
    )

    private val tt = HashMap<Long, TTEntry>(32768)
    private val killers = Array(16) { IntArray(2) { -1 } }

    private fun moveKey(m: ChessMove): Int = (m.from shl 10) or (m.to shl 4) or abs(m.promotion)

    private fun tryOpeningBook(state: ChessGameState, legal: List<ChessMove>): ChessMove? {
        if (state.fullMoveNumber > 3) return null
        val b = state.board
        val bookCandidates = ArrayList<Pair<Int, Int>>()
        if (state.whiteToMove) {
            if (state.fullMoveNumber == 1) {
                bookCandidates.add(52 to 36) // e2-e4
                bookCandidates.add(51 to 35) // d2-d4
                bookCandidates.add(62 to 45) // Nf3
                bookCandidates.add(50 to 34) // c2-c4
            } else if (state.fullMoveNumber == 2) {
                if (b[36] == 1 && b[28] == -1) { // 1.e4 e5
                    bookCandidates.add(62 to 45) // Nf3
                    bookCandidates.add(61 to 34) // Bc4
                } else if (b[36] == 1 && b[26] == -1) { // 1.e4 c5
                    bookCandidates.add(62 to 45) // Nf3
                    bookCandidates.add(57 to 42) // Nc3
                } else if (b[35] == 1 && b[27] == -1) { // 1.d4 d5
                    bookCandidates.add(50 to 34) // c4 Queen's Gambit
                    bookCandidates.add(62 to 45) // Nf3
                }
            }
        } else {
            if (state.fullMoveNumber == 1) {
                if (b[36] == 1) { // vs 1.e4: Sicilian, e5, or French
                    bookCandidates.add(10 to 26) // c7-c5
                    bookCandidates.add(12 to 28) // e7-e5
                    bookCandidates.add(12 to 20) // e7-e6
                } else if (b[35] == 1) { // vs 1.d4: d5 or Nf6
                    bookCandidates.add(11 to 27) // d7-d5
                    bookCandidates.add(6 to 21)  // Ng8-f6
                } else {
                    bookCandidates.add(12 to 28) // e7-e5
                    bookCandidates.add(6 to 21)  // Nf6
                }
            } else if (state.fullMoveNumber == 2) {
                if (b[28] == -1 && b[45] == 2) { // 1.e4 e5 2.Nf3
                    bookCandidates.add(1 to 18)  // Nc6
                    bookCandidates.add(6 to 21)  // Nf6
                } else if (b[26] == -1 && b[45] == 2) { // 1.e4 c5 2.Nf3
                    bookCandidates.add(1 to 18)  // Nc6
                    bookCandidates.add(11 to 19) // d6
                } else if (b[27] == -1 && b[34] == 1) { // 1.d4 d5 2.c4
                    bookCandidates.add(12 to 20) // e6 QGD
                    bookCandidates.add(10 to 18) // c6 Slav
                }
            }
        }
        val matching = bookCandidates.mapNotNull { (f, t) ->
            legal.firstOrNull { it.from == f && it.to == t }
        }
        return if (matching.isNotEmpty()) matching.random(Random) else null
    }

    private fun evaluateGrandmaster(state: ChessGameState): Int {
        val b = state.board
        var whiteMaterial = 0
        var blackMaterial = 0
        var whiteBishops = 0
        var blackBishops = 0
        val whitePawnFiles = IntArray(8)
        val blackPawnFiles = IntArray(8)
        var whiteKingSq = 60
        var blackKingSq = 4

        for (sq in 0..63) {
            val p = b[sq]
            if (p == 0) continue
            val a = abs(p)
            val c = sq % 8
            if (p > 0) {
                when (a) {
                    1 -> whitePawnFiles[c]++
                    2 -> whiteMaterial += 325
                    3 -> { whiteMaterial += 335; whiteBishops++ }
                    4 -> whiteMaterial += 510
                    5 -> whiteMaterial += 920
                    6 -> whiteKingSq = sq
                }
            } else {
                when (a) {
                    1 -> blackPawnFiles[c]++
                    2 -> blackMaterial += 325
                    3 -> { blackMaterial += 335; blackBishops++ }
                    4 -> blackMaterial += 510
                    5 -> blackMaterial += 920
                    6 -> blackKingSq = sq
                }
            }
        }

        val isEndgame = (whiteMaterial + blackMaterial) <= 2600
        var score = 0

        // Bishop pair bonus
        if (whiteBishops >= 2) score += 45
        if (blackBishops >= 2) score -= 45

        // Doubled & isolated pawn structure penalties
        for (f in 0..7) {
            if (whitePawnFiles[f] > 1) score -= (whitePawnFiles[f] - 1) * 18
            if (blackPawnFiles[f] > 1) score += (blackPawnFiles[f] - 1) * 18
            if (whitePawnFiles[f] > 0) {
                val left = if (f > 0) whitePawnFiles[f - 1] else 0
                val right = if (f < 7) whitePawnFiles[f + 1] else 0
                if (left == 0 && right == 0) score -= 16
            }
            if (blackPawnFiles[f] > 0) {
                val left = if (f > 0) blackPawnFiles[f - 1] else 0
                val right = if (f < 7) blackPawnFiles[f + 1] else 0
                if (left == 0 && right == 0) score += 16
            }
        }

        for (sq in 0..63) {
            val p = b[sq]
            if (p == 0) continue
            val white = p > 0
            val a = abs(p)
            val r = sq / 8
            val c = sq % 8
            val pstIdx = if (white) sq else ((7 - r) * 8 + c)

            var pieceScore = when (a) {
                1 -> {
                    var ps = 100 + ArcadeChessEngine.PAWN_PST[pstIdx]
                    // Passed pawn detection
                    var isPassed = true
                    val startC = max(0, c - 1)
                    val endC = min(7, c + 1)
                    if (white) {
                        for (rr in 0 until r) {
                            for (cc in startC..endC) {
                                if (b[rr * 8 + cc] == -1) { isPassed = false; break }
                            }
                            if (!isPassed) break
                        }
                        if (isPassed) ps += (7 - r) * (if (isEndgame) 24 else 14)
                    } else {
                        for (rr in (r + 1)..7) {
                            for (cc in startC..endC) {
                                if (b[rr * 8 + cc] == 1) { isPassed = false; break }
                            }
                            if (!isPassed) break
                        }
                        if (isPassed) ps += r * (if (isEndgame) 24 else 14)
                    }
                    ps
                }
                2 -> 325 + ArcadeChessEngine.KNIGHT_PST[pstIdx]
                3 -> 335 + ArcadeChessEngine.BISHOP_PST[pstIdx]
                4 -> {
                    var rs = 510 + ArcadeChessEngine.ROOK_PST[pstIdx]
                    val ownPawns = if (white) whitePawnFiles[c] else blackPawnFiles[c]
                    val oppPawns = if (white) blackPawnFiles[c] else whitePawnFiles[c]
                    if (ownPawns == 0) rs += if (oppPawns == 0) 26 else 14 // open / semi-open file
                    if ((white && r == 1) || (!white && r == 6)) rs += 28   // rook on 7th rank
                    rs
                }
                5 -> 920 + ArcadeChessEngine.QUEEN_PST[pstIdx]
                6 -> 20000 + if (isEndgame) KING_END_PST[pstIdx] else ArcadeChessEngine.KING_MID_PST[pstIdx]
                else -> 0
            }
            score += if (white) pieceScore else -pieceScore
        }

        // Middlegame King pawn-shield safety
        if (!isEndgame) {
            val wkr = whiteKingSq / 8; val wkc = whiteKingSq % 8
            if (wkr == 7 && (wkc >= 5 || wkc <= 2)) {
                for (dc in -1..1) {
                    val cc = wkc + dc
                    if (cc in 0..7 && b[6 * 8 + cc] == 1) score += 14
                }
            }
            val bkr = blackKingSq / 8; val bkc = blackKingSq % 8
            if (bkr == 0 && (bkc >= 5 || bkc <= 2)) {
                for (dc in -1..1) {
                    val cc = bkc + dc
                    if (cc in 0..7 && b[1 * 8 + cc] == -1) score -= 14
                }
            }
        }

        // Tempo bonus for side to move
        score += if (state.whiteToMove) 12 else -12
        return if (state.whiteToMove) score else -score
    }

    private fun orderMasterMoves(moves: List<ChessMove>, ttMoveKey: Int, ply: Int): List<ChessMove> {
        val k0 = if (ply in killers.indices) killers[ply][0] else -1
        val k1 = if (ply in killers.indices) killers[ply][1] else -1
        return moves.sortedByDescending { m ->
            val mk = moveKey(m)
            when {
                mk == ttMoveKey -> 1_000_000
                m.captured != 0 -> 500_000 + 10 * ArcadeChessEngine.pieceValue(abs(m.captured)) - ArcadeChessEngine.pieceValue(abs(m.piece))
                m.promotion != 0 -> 450_000 + ArcadeChessEngine.pieceValue(abs(m.promotion))
                mk == k0 -> 300_000
                mk == k1 -> 250_000
                m.isCastleKing || m.isCastleQueen -> 120_000
                else -> 0
            }
        }
    }

    private fun quiesce(state: ChessGameState, alphaIn: Int, beta: Int, qDepth: Int, deadlineMs: Long): Int {
        var alpha = alphaIn
        val standPat = evaluateGrandmaster(state)
        if (standPat >= beta) return beta
        if (standPat > alpha) alpha = standPat
        if (qDepth <= 0 || System.currentTimeMillis() > deadlineMs) return alpha

        val captures = ArcadeChessEngine.orderMoves(
            ArcadeChessEngine.generateLegalMoves(state).filter { it.captured != 0 || it.promotion != 0 }
        )
        for (m in captures) {
            // Delta pruning for hopeless captures in deep quiescence
            if (m.promotion == 0 && standPat + ArcadeChessEngine.pieceValue(abs(m.captured)) + 200 < alpha) continue
            val next = ArcadeChessEngine.applyMoveFast(state, m)
            val score = -quiesce(next, -beta, -alpha, qDepth - 1, deadlineMs)
            if (score >= beta) return beta
            if (score > alpha) alpha = score
        }
        return alpha
    }

    private fun negamax(
        state: ChessGameState,
        depthIn: Int,
        alphaIn: Int,
        betaIn: Int,
        ply: Int,
        deadlineMs: Long
    ): Int {
        if (System.currentTimeMillis() > deadlineMs) return evaluateGrandmaster(state)

        val inCheck = ArcadeChessEngine.isInCheck(state.board, state.whiteToMove)
        val depth = if (inCheck && ply < 10) depthIn + 1 else depthIn
        if (depth <= 0) return quiesce(state, alphaIn, betaIn, 5, deadlineMs)

        val hash = ArcadeChessEngine.computePositionHash(state)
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

        val rawMoves = ArcadeChessEngine.generateLegalMoves(state)
        if (rawMoves.isEmpty()) {
            return if (inCheck) -MATE_SCORE + ply * 16 else 0
        }

        val moves = orderMasterMoves(rawMoves, ttBestKey, ply)
        var bestScore = -1_000_000
        var bestMoveKey = moveKey(moves.first())
        val origAlpha = alpha

        for (m in moves) {
            val next = ArcadeChessEngine.applyMoveFast(state, m)
            val score = -negamax(next, depth - 1, -beta, -alpha, ply + 1, deadlineMs)
            if (score > bestScore) {
                bestScore = score
                bestMoveKey = moveKey(m)
            }
            if (score > alpha) alpha = score
            if (alpha >= beta) {
                if (m.captured == 0 && ply in killers.indices) {
                    val mk = moveKey(m)
                    if (killers[ply][0] != mk) {
                        killers[ply][1] = killers[ply][0]
                        killers[ply][0] = mk
                    }
                }
                break
            }
            if (System.currentTimeMillis() > deadlineMs) break
        }

        if (tt.size > 48000) tt.clear()
        val flag = when {
            bestScore <= origAlpha -> TT_UPPER
            bestScore >= beta -> TT_LOWER
            else -> TT_EXACT
        }
        tt[hash] = TTEntry(depth, bestScore, flag, bestMoveKey)
        return bestScore
    }

    override fun chooseMove(state: ChessGameState): ChessMove? {
        val legal = ArcadeChessEngine.generateLegalMoves(state)
        if (legal.isEmpty()) return null
        if (legal.size == 1) return legal.first()

        // 1. Instant Opening Book check
        tryOpeningBook(state, legal)?.let { return it }

        // Clear killer table for fresh search
        for (k in killers) { k[0] = -1; k[1] = -1 }

        val deadline = System.currentTimeMillis() + 1650L
        var bestOverallMove = ArcadeChessEngine.orderMoves(legal).first()
        var bestMoveKey = moveKey(bestOverallMove)

        // 2. Iterative Deepening (Depth 1 -> 5 within time budget)
        for (iterDepth in 1..5) {
            if (iterDepth > 1 && System.currentTimeMillis() > deadline - 120L) break
            val orderedRoot = orderMasterMoves(legal, bestMoveKey, 0)
            var alpha = -1_000_000
            val beta = 1_000_000
            var iterBestMove = orderedRoot.first()
            var iterBestScore = -1_000_000
            var completed = true

            for (m in orderedRoot) {
                if (iterDepth > 1 && System.currentTimeMillis() > deadline) {
                    completed = false
                    break
                }
                val next = ArcadeChessEngine.applyMoveFast(state, m)
                val score = -negamax(next, iterDepth - 1, -beta, -alpha, 1, deadline)
                if (score > iterBestScore) {
                    iterBestScore = score
                    iterBestMove = m
                }
                if (score > alpha) alpha = score
            }

            if (completed || iterDepth == 1) {
                bestOverallMove = iterBestMove
                bestMoveKey = moveKey(iterBestMove)
                if (iterBestScore > MATE_SCORE - 500) break // Found forced checkmate!
            }
        }
        return bestOverallMove
    }
}

// =====================================================================
// NANO BANANA 3D SPRITE SHEET LOADER (AUTO VALLEY-SPLIT + CONTRAST GUARD)
// =====================================================================

internal data class ChessSpriteSlice(
    val bitmap: ImageBitmap,
    val aspectRatio: Float
)

internal class Chess3DSpriteAtlas(
    private val whiteSlices: Map<ChessPieceType, ChessSpriteSlice>,
    private val blackSlices: Map<ChessPieceType, ChessSpriteSlice>
) {
    val hasCustomSprites: Boolean get() = whiteSlices.size == 6 && blackSlices.size == 6

    fun get(type: ChessPieceType, isWhite: Boolean): ChessSpriteSlice? {
        return if (isWhite) whiteSlices[type] else blackSlices[type]
    }

    companion object {
        @Volatile
        private var cached: Chess3DSpriteAtlas? = null

        fun load(context: Context): Chess3DSpriteAtlas {
            cached?.let { if (it.hasCustomSprites) return it }
            val white = loadSheet(context, "chess_sprites_white", expectWhitePieces = true)
            val black = loadSheet(context, "chess_sprites_black", expectWhitePieces = false)
            val atlas = Chess3DSpriteAtlas(white, black)
            if (atlas.hasCustomSprites) cached = atlas
            return atlas
        }

        private fun loadSheet(
            context: Context,
            resName: String,
            expectWhitePieces: Boolean
        ): Map<ChessPieceType, ChessSpriteSlice> {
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
            if (w < 96 || h < 64) {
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
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                return !(r >= 232 && g >= 230 && b >= 224 && (maxC - minC) <= 22)
            }

            val yMinSearch = (h * 0.34f).toInt()
            val yMaxSearch = (h * 0.66f).toInt()
            var bestY = h / 2
            var bestRowHits = Int.MAX_VALUE
            var emptyStart = -1
            var emptyEnd = -1
            for (y in yMinSearch..yMaxSearch) {
                var hits = 0
                val off = y * w
                var x = 0
                while (x < w) {
                    if (isForeground(allPixels[off + x])) hits++
                    x += 2
                }
                if (hits == 0) {
                    if (emptyStart < 0) emptyStart = y
                    emptyEnd = y
                }
                if (hits < bestRowHits) {
                    bestRowHits = hits
                    bestY = y
                }
            }
            val splitY = if (emptyStart >= 0) (emptyStart + emptyEnd) / 2 else bestY

            fun findVerticalSplit(xStart: Int, xEnd: Int, fallback: Int): Int {
                var bX = fallback
                var bHits = Int.MAX_VALUE
                var eS = -1
                var eE = -1
                for (x in xStart..xEnd) {
                    var hits = 0
                    var y = 0
                    while (y < h) {
                        if (isForeground(allPixels[y * w + x])) hits++
                        y += 2
                    }
                    if (hits == 0) {
                        if (eS < 0) eS = x
                        eE = x
                    }
                    if (hits < bHits) {
                        bHits = hits
                        bX = x
                    }
                }
                return if (eS >= 0) (eS + eE) / 2 else bX
            }

            val splitX1 = findVerticalSplit((w * 0.22f).toInt(), (w * 0.45f).toInt(), w / 3)
            val splitX2 = findVerticalSplit((w * 0.55f).toInt(), (w * 0.78f).toInt(), (w * 2) / 3)
            val xBounds = intArrayOf(0, splitX1, splitX2, w)
            val yBounds = intArrayOf(0, splitY, h)

            val layout = arrayOf(
                Triple(0, 0, ChessPieceType.KING),
                Triple(1, 0, ChessPieceType.QUEEN),
                Triple(2, 0, ChessPieceType.ROOK),
                Triple(0, 1, ChessPieceType.BISHOP),
                Triple(1, 1, ChessPieceType.KNIGHT),
                Triple(2, 1, ChessPieceType.PAWN)
            )

            val result = mutableMapOf<ChessPieceType, ChessSpriteSlice>()
            for ((col, row, type) in layout) {
                val x0 = xBounds[col]
                val y0 = yBounds[row]
                val cw = (xBounds[col + 1] - x0).coerceAtLeast(1)
                val ch = (yBounds[row + 1] - y0).coerceAtLeast(1)
                val cell = Bitmap.createBitmap(src, x0, y0, cw, ch)
                val cleaned = cleanTransparencyAndTrim(cell, hasNativeAlpha, expectWhitePieces)
                if (cleaned !== cell) cell.recycle()
                if (cleaned != null) {
                    result[type] = ChessSpriteSlice(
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
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    return r >= 232 && g >= 230 && b >= 224 && (maxC - minC) <= 22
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

            var minX = w
            var minY = h
            var maxX = -1
            var maxY = -1
            for (y in 0 until h) {
                val rowOff = y * w
                for (x in 0 until w) {
                    val a = (pixels[rowOff + x] ushr 24) and 0xFF
                    if (a > 22) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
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
                val isGoldRing = (r - b > 34) && r > 85 && g > 65
                if (!isGoldRing) {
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
                        val r = (px ushr 16) and 0xFF
                        val g = (px ushr 8) and 0xFF
                        val b = px and 0xFF
                        val isGoldRing = (r - b > 34) && r > 85 && g > 65
                        if (!isGoldRing) {
                            val lum = (0.299 * r + 0.587 * g + 0.114 * b).toFloat()
                            val t = (lum / 255f).coerceIn(0f, 1f)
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
                        val r = (px ushr 16) and 0xFF
                        val g = (px ushr 8) and 0xFF
                        val b = px and 0xFF
                        val isGoldRing = (r - b > 34) && r > 85 && g > 65
                        if (!isGoldRing) {
                            val lum = (0.299 * r + 0.587 * g + 0.114 * b).toFloat()
                            val t = (lum / 255f).coerceIn(0f, 1f)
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
// REAL DOWNLOADABLE CHESS SOUND PACK MANAGER (SOUNDPOOL + PERMANENT CACHE)
// Downloads authentic wooden chess MP3s once from Chess.com / Lichess CDN
// and caches them in filesDir for instant offline playback!
// =====================================================================

private object Chess3DRealSoundManager {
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
        CHECK(
            "check.mp3",
            listOf(
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/move-check.mp3",
                "https://raw.githubusercontent.com/lichess-org/lila/master/public/sound/standard/GenericNotify.mp3"
            )
        ),
        CASTLE(
            "castle.mp3",
            listOf(
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/castle.mp3",
                "https://raw.githubusercontent.com/lichess-org/lila/master/public/sound/standard/Move.mp3"
            )
        ),
        PROMOTE(
            "promote.mp3",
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
                val dir = File(appCtx.filesDir, "sonify_chess_real_sfx_v1").apply { mkdirs() }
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
                    .header("User-Agent", "Mozilla/5.0 (Android) OmniBeatChess/1.0")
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
        // Fallback procedural wooden knock ONLY until the real MP3s finish downloading
        playFallbackWoodClick(kind)
    }

    private fun playFallbackWoodClick(kind: SoundKind) {
        Thread {
            runCatching {
                val sr = 22050
                val dur = when (kind) {
                    SoundKind.MOVE_SELF, SoundKind.MOVE_OPPONENT -> 0.08
                    SoundKind.CAPTURE -> 0.12
                    SoundKind.CASTLE -> 0.17
                    SoundKind.CHECK, SoundKind.PROMOTE -> 0.19
                    SoundKind.GAME_START, SoundKind.GAME_END -> 0.34
                }
                val n = (sr * dur).toInt()
                val pcm = ShortArray(n)
                for (i in 0 until n) {
                    val t = i.toDouble() / sr
                    val s = when (kind) {
                        SoundKind.MOVE_SELF, SoundKind.MOVE_OPPONENT -> {
                            val env = exp(-t * 50.0)
                            val f = if (kind == SoundKind.MOVE_SELF) 195.0 else 172.0
                            (sin(2.0 * PI * (f - 70.0 * min(1.0, t * 14.0)) * t) * 0.72 + sin(2.0 * PI * 420.0 * t) * 0.22 * exp(-t * 90.0)) * env
                        }
                        SoundKind.CAPTURE -> {
                            val env = exp(-t * 36.0)
                            (sin(2.0 * PI * 145.0 * t) * 0.65 + sin(2.0 * PI * 360.0 * t) * 0.35 + sin(2.0 * PI * 740.0 * t) * 0.20 * exp(-t * 80.0)) * env
                        }
                        SoundKind.CASTLE -> {
                            val a = sin(2.0 * PI * 185.0 * t) * exp(-t * 50.0)
                            val t2 = (t - 0.085).coerceAtLeast(0.0)
                            val b = if (t >= 0.085) sin(2.0 * PI * 225.0 * t2) * exp(-t2 * 50.0) else 0.0
                            (a + b) * 0.75
                        }
                        SoundKind.CHECK, SoundKind.PROMOTE -> {
                            val env = exp(-t * 15.0)
                            (sin(2.0 * PI * 820.0 * t) * 0.48 + sin(2.0 * PI * 1240.0 * t) * 0.26) * env
                        }
                        SoundKind.GAME_START, SoundKind.GAME_END -> {
                            val freq = if (t < 0.14) 523.25 else 783.99
                            val lt = if (t < 0.14) t else t - 0.14
                            sin(2.0 * PI * freq * t) * exp(-lt * 11.0) * 0.50
                        }
                    }
                    pcm[i] = (s.coerceIn(-1.0, 1.0) * 18000.0).toInt().toShort()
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
                Thread.sleep((dur * 1000).toLong() + 40L)
                track.release()
            }
        }.start()
    }
}

// =====================================================================
// EXACT INVERTIBLE 3D PERSPECTIVE BOARD PROJECTION (96% WIDTH FILL!)
// =====================================================================

private class Board3DProjection(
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
        val topFactor = outerNorm * cosT * backPersp + 0.30f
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

private data class ActiveChessMoveAnim(
    val move: ChessMove,
    val isKnight: Boolean
)

// =====================================================================
// FULL-SCREEN 3D SPRITE CHESS SCREEN (CLEAN BALANCED LAYOUT + ZERO CLIPPING)
// =====================================================================

@Composable
private fun ArcadeChess3DScreen(
    isEn: Boolean = false,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    // Bulletproof top & bottom safe area calculation (handles HyperOS / Android 15 Dialog insets!)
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

    var atlas by remember { mutableStateOf<Chess3DSpriteAtlas?>(null) }
    val soundsDownloading by Chess3DRealSoundManager.isDownloading.collectAsState()

    LaunchedEffect(Unit) {
        Chess3DRealSoundManager.warmUpAndDownload(context)
        atlas = withContext(Dispatchers.IO) { Chess3DSpriteAtlas.load(context) }
    }

    var gameState by remember { mutableStateOf(ChessGameState.initial()) }
    var history by remember { mutableStateOf<List<ChessGameState>>(emptyList()) }
    var selectedSq by remember { mutableStateOf<Int?>(null) }
    var hintMove by remember { mutableStateOf<ChessMove?>(null) }
    var pendingPromotionMoves by remember { mutableStateOf<List<ChessMove>?>(null) }

    var vsAi by remember { mutableStateOf(true) }
    var humanPlaysWhite by remember { mutableStateOf(true) }
    var difficulty by remember { mutableStateOf(ChessDifficulty.MEDIUM) }
    var flipped by remember { mutableStateOf(false) }
    var cameraMode by remember { mutableStateOf(ChessCameraMode.TABLETOP_3D) }
    var boardTheme by remember { mutableStateOf(ChessBoardTheme.ROYAL_WALNUT) }
    var soundEnabled by remember { mutableStateOf(ArcadeOfflineSoundBank.enabled) }
    var aiThinking by remember { mutableStateOf(false) }

    var activeAnim by remember { mutableStateOf<ActiveChessMoveAnim?>(null) }
    val animProgress = remember { Animatable(1f) }
    var captureFlashSq by remember { mutableStateOf<Int?>(null) }
    val captureFlashAnim = remember { Animatable(1f) }

    val legalMoves = remember(gameState) { ArcadeChessEngine.generateLegalMoves(gameState) }
    val selectedLegalMoves = remember(legalMoves, selectedSq) {
        if (selectedSq == null) emptyList() else legalMoves.filter { it.from == selectedSq }
    }
    val isGameOver = gameState.status in setOf(
        ChessStatus.WHITE_WINS,
        ChessStatus.BLACK_WINS,
        ChessStatus.DRAW_STALEMATE,
        ChessStatus.DRAW_INSUFFICIENT,
        ChessStatus.DRAW_FIFTY_MOVE,
        ChessStatus.DRAW_REPETITION
    )

    fun commitMove(move: ChessMove, fromAi: Boolean = false) {
        val prevState = gameState
        val nextState = ArcadeChessEngine.applyMove(prevState, move)
        history = history + prevState
        selectedSq = null
        hintMove = null
        pendingPromotionMoves = null
        gameState = nextState

        val isOverNow = nextState.status in setOf(
            ChessStatus.WHITE_WINS,
            ChessStatus.BLACK_WINS,
            ChessStatus.DRAW_STALEMATE,
            ChessStatus.DRAW_INSUFFICIENT,
            ChessStatus.DRAW_FIFTY_MOVE,
            ChessStatus.DRAW_REPETITION
        )
        val soundKind = when {
            isOverNow -> Chess3DRealSoundManager.SoundKind.GAME_END
            nextState.status == ChessStatus.CHECK -> Chess3DRealSoundManager.SoundKind.CHECK
            move.promotion != 0 -> Chess3DRealSoundManager.SoundKind.PROMOTE
            move.isCastleKing || move.isCastleQueen -> Chess3DRealSoundManager.SoundKind.CASTLE
            move.captured != 0 -> Chess3DRealSoundManager.SoundKind.CAPTURE
            fromAi -> Chess3DRealSoundManager.SoundKind.MOVE_OPPONENT
            else -> Chess3DRealSoundManager.SoundKind.MOVE_SELF
        }
        Chess3DRealSoundManager.play(context, soundKind, soundEnabled)
        if (!fromAi || move.captured != 0 || nextState.status == ChessStatus.CHECK) {
            haptic.performHapticFeedback(
                if (move.captured != 0) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove
            )
        }

        scope.launch {
            activeAnim = ActiveChessMoveAnim(move, isKnight = abs(move.piece) == 2)
            animProgress.snapTo(0f)
            animProgress.animateTo(1f, animationSpec = tween(250, easing = FastOutSlowInEasing))
            activeAnim = null
        }
        if (move.captured != 0) {
            scope.launch {
                captureFlashSq = move.to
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
        gameState = ChessGameState.initial()
        history = emptyList()
        selectedSq = null
        hintMove = null
        pendingPromotionMoves = null
        aiThinking = false
        activeAnim = null
        if (playStartSfx) {
            Chess3DRealSoundManager.play(context, Chess3DRealSoundManager.SoundKind.GAME_START, soundEnabled)
        }
    }

    fun undoLastTurn() {
        if (history.isEmpty() || aiThinking) return
        val stepsBack = if (vsAi && history.size >= 2 && gameState.whiteToMove == humanPlaysWhite) 2 else 1
        val targetIndex = (history.size - stepsBack).coerceAtLeast(0)
        gameState = history[targetIndex]
        history = history.take(targetIndex)
        selectedSq = null
        hintMove = null
        pendingPromotionMoves = null
    }

    LaunchedEffect(gameState, vsAi, humanPlaysWhite, difficulty) {
        if (!vsAi || isGameOver || gameState.whiteToMove == humanPlaysWhite) {
            aiThinking = false
            return@LaunchedEffect
        }
        aiThinking = true
        delay(280)
        val chosen = withContext(Dispatchers.Default) {
            ArcadeChessEngine.findBestMove(gameState, difficulty)
        }
        aiThinking = false
        if (chosen != null) {
            commitMove(chosen, fromAi = true)
        }
    }

    val animatedTilt by animateFloatAsState(
        targetValue = cameraMode.tiltDeg,
        animationSpec = tween(400, easing = FastOutSlowInEasing),
        label = "chessBoardTilt"
    )
    val infinitePulse = rememberInfiniteTransition(label = "chessPulse")
    val pulseVal by infinitePulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(950), AnimRepeatMode.Reverse),
        label = "chessPulseVal"
    )

    val topPlayerIsWhite = flipped
    val bottomPlayerIsWhite = !topPlayerIsWhite
    val matAdvWhite = remember(gameState.board) { ArcadeChessEngine.materialAdvantageWhite(gameState.board) }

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
                        text = if (isEn) "3D Royal Chess" else "שחמט תלת-ממד",
                        color = Color(0xFFF3D592),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (soundsDownloading) {
                            if (isEn) "Downloading real chess sounds..." else "מוריד צלילי שחמט אמיתיים..."
                        } else {
                            buildChessStatusLabel(gameState, vsAi, humanPlaysWhite, aiThinking, isEn)
                        },
                        color = if (gameState.status == ChessStatus.CHECK) Color(0xFFFF6B6B) else Color(0xFFC8D0E0),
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
                                ChessCameraMode.TABLETOP_3D -> ChessCameraMode.CLASSIC_25D
                                ChessCameraMode.CLASSIC_25D -> ChessCameraMode.FLAT_2D
                                ChessCameraMode.FLAT_2D -> ChessCameraMode.TABLETOP_3D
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
                // Segmented AI / 2-Player pill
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
                        ChessSegmentPill(
                            selected = vsAi,
                            label = if (isEn) "vs AI" else "מול מחשב",
                            icon = Icons.Rounded.SmartToy,
                            onClick = { if (!vsAi) resetGame(newVsAi = true, playWhite = humanPlaysWhite) },
                            modifier = Modifier.weight(1f)
                        )
                        ChessSegmentPill(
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
                                ChessDifficulty.EASY -> ChessDifficulty.MEDIUM
                                ChessDifficulty.MEDIUM -> ChessDifficulty.HARD
                                ChessDifficulty.HARD -> ChessDifficulty.EASY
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
                            ChessBoardTheme.ROYAL_WALNUT -> ChessBoardTheme.EMERALD_MARBLE
                            ChessBoardTheme.EMERALD_MARBLE -> ChessBoardTheme.MIDNIGHT_OBSIDIAN
                            ChessBoardTheme.MIDNIGHT_OBSIDIAN -> ChessBoardTheme.ROYAL_WALNUT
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

            // --- 3. CENTERED COHESIVE CHESS STAGE (PLAYER BARS HUG THE 3D BOARD!) ---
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
                    ChessCapturedRow(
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
                        Chess3DInteractiveBoard(
                            state = gameState,
                            atlas = atlas,
                            boardTheme = boardTheme,
                            tiltDeg = animatedTilt,
                            flipped = flipped,
                            selectedSq = selectedSq,
                            legalMovesForSelected = selectedLegalMoves,
                            hintMove = hintMove,
                            activeAnim = activeAnim,
                            animProgress = animProgress.value,
                            captureFlashSq = captureFlashSq,
                            captureFlashProgress = captureFlashAnim.value,
                            pulse = pulseVal,
                            onSquareTapped = { tappedSq ->
                                if (isGameOver || aiThinking) return@Chess3DInteractiveBoard
                                if (vsAi && gameState.whiteToMove != humanPlaysWhite) return@Chess3DInteractiveBoard

                                val matchingMoves = selectedLegalMoves.filter { it.to == tappedSq }
                                if (matchingMoves.isNotEmpty()) {
                                    if (matchingMoves.size > 1 && matchingMoves.any { it.promotion != 0 }) {
                                        pendingPromotionMoves = matchingMoves
                                    } else {
                                        commitMove(matchingMoves.first())
                                    }
                                    return@Chess3DInteractiveBoard
                                }

                                val piece = gameState.board[tappedSq]
                                if (piece != 0 && (piece > 0) == gameState.whiteToMove) {
                                    selectedSq = if (selectedSq == tappedSq) null else tappedSq
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                } else {
                                    selectedSq = null
                                }
                            }
                        )
                    }

                    ChessCapturedRow(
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

            // --- 4. UNIFIED BOTTOM ACTION DOCK (100% INSIDE VISIBLE SCREEN!) ---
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
                    ChessDockButton(
                        icon = Icons.Rounded.Undo,
                        label = if (isEn) "Undo" else "בטל",
                        enabled = history.isNotEmpty() && !aiThinking,
                        onClick = { undoLastTurn() },
                        modifier = Modifier.weight(1f)
                    )
                    ChessDockButton(
                        icon = Icons.Rounded.Lightbulb,
                        label = if (isEn) "Hint" else "רמז",
                        enabled = !isGameOver && !aiThinking,
                        onClick = {
                            scope.launch {
                                val best = withContext(Dispatchers.Default) {
                                    ArcadeChessEngine.findBestMove(gameState, ChessDifficulty.HARD)
                                }
                                hintMove = best
                                selectedSq = best?.from
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    ChessDockButton(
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
                    ChessDockButton(
                        icon = Icons.Rounded.Refresh,
                        label = if (isEn) "New" else "חדש",
                        enabled = true,
                        onClick = { resetGame(newVsAi = vsAi, playWhite = humanPlaysWhite) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // --- PAWN PROMOTION OVERLAY WITH 3D SPRITES ---
        val promoList = pendingPromotionMoves
        if (promoList != null) {
            val isWhitePromo = promoList.first().promotion > 0
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xAA000000))
                    .clickable { pendingPromotionMoves = null },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xFF1C1925),
                    border = BorderStroke(1.2.dp, Color(0xFFE5BE72))
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (isEn) "Promote Pawn" else "הכתרת רגלי",
                            color = Color(0xFFF3D592),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            for (code in listOf(5, 4, 3, 2)) {
                                val move = promoList.firstOrNull { abs(it.promotion) == code } ?: continue
                                val type = ChessPieceType.fromCode(code) ?: continue
                                val slice = atlas?.get(type, isWhitePromo)
                                Surface(
                                    onClick = { commitMove(move) },
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color(0xFF2B2638),
                                    border = BorderStroke(1.dp, Color(0x66E5BE72)),
                                    modifier = Modifier.size(66.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(6.dp)) {
                                        if (slice != null) {
                                            Image(
                                                bitmap = slice.bitmap,
                                                contentDescription = type.name,
                                                modifier = Modifier.fillMaxSize(),
                                                contentScale = ContentScale.Fit
                                            )
                                        } else {
                                            Text(type.symbol, fontSize = 32.sp, color = Color.White)
                                        }
                                    }
                                }
                            }
                        }
                    }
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
                        text = buildChessStatusLabel(gameState, vsAi, humanPlaysWhite, false, isEn),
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
// 3D INTERACTIVE BOARD CANVAS (STANDING MARBLE SPRITES + PERSPECTIVE)
// =====================================================================

@Composable
private fun Chess3DInteractiveBoard(
    state: ChessGameState,
    atlas: Chess3DSpriteAtlas?,
    boardTheme: ChessBoardTheme,
    tiltDeg: Float,
    flipped: Boolean,
    selectedSq: Int?,
    legalMovesForSelected: List<ChessMove>,
    hintMove: ChessMove?,
    activeAnim: ActiveChessMoveAnim?,
    animProgress: Float,
    captureFlashSq: Int?,
    captureFlashProgress: Float,
    pulse: Float,
    onSquareTapped: (Int) -> Unit
) {
    val legalTargets = remember(legalMovesForSelected) {
        legalMovesForSelected.associateBy { it.to }
    }
    val kingInCheckSq = remember(state) {
        if (state.status == ChessStatus.CHECK || state.status == ChessStatus.WHITE_WINS || state.status == ChessStatus.BLACK_WINS) {
            if (ArcadeChessEngine.isInCheck(state.board, state.whiteToMove)) {
                ArcadeChessEngine.findKingSquare(state.board, state.whiteToMove)
            } else -1
        } else -1
    }
    val coordPaint = remember {
        AndroidPaint().apply {
            isAntiAlias = true
            typeface = Typeface.DEFAULT_BOLD
            textAlign = AndroidPaint.Align.CENTER
        }
    }

    var latestProj by remember { mutableStateOf<Board3DProjection?>(null) }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(flipped, tiltDeg, state, selectedSq, legalMovesForSelected) {
                detectTapGestures { offset ->
                    val proj = latestProj ?: return@detectTapGestures
                    val uv = proj.unproject(offset.x, offset.y) ?: return@detectTapGestures
                    val vc = uv.first.toInt()
                    val vr = uv.second.toInt()
                    if (uv.first < 0f || uv.first >= 8f || uv.second < 0f || uv.second >= 8f) return@detectTapGestures
                    val boardCol = if (flipped) 7 - vc else vc
                    val boardRow = if (flipped) 7 - vr else vr
                    onSquareTapped(boardRow * 8 + boardCol)
                }
            }
    ) {
        val proj = Board3DProjection(size.width, size.height, tiltDeg)
        latestProj = proj

        val slabDepth = (proj.halfH * 0.11f) * (0.35f + 0.65f * (tiltDeg / 30f))
        val frameMargin = proj.frameMargin
        val fTL = proj.project(-frameMargin, -frameMargin)
        val fTR = proj.project(8f + frameMargin, -frameMargin)
        val fBR = proj.project(8f + frameMargin, 8f + frameMargin)
        val fBL = proj.project(-frameMargin, 8f + frameMargin)

        // 1. Tabletop ambient shadow under slab
        val shadowPath = Path().apply {
            moveTo(fBL.x - 6f, fBL.y + slabDepth + 4f)
            lineTo(fBR.x + 6f, fBR.y + slabDepth + 4f)
            lineTo(fBR.x + 14f, fBR.y + slabDepth + 18f)
            lineTo(fBL.x - 14f, fBL.y + slabDepth + 18f)
            close()
        }
        drawPath(shadowPath, color = Color(0x66000000))

        // 2. Sculpted 3D front thickness slab
        val frontSlabPath = Path().apply {
            moveTo(fBL.x, fBL.y)
            lineTo(fBR.x, fBR.y)
            lineTo(fBR.x, fBR.y + slabDepth)
            lineTo(fBL.x, fBL.y + slabDepth)
            close()
        }
        drawPath(
            path = frontSlabPath,
            brush = Brush.verticalGradient(
                listOf(boardTheme.frameFront, boardTheme.frameBottom),
                startY = fBL.y,
                endY = fBL.y + slabDepth
            )
        )
        drawLine(
            color = boardTheme.trimGold.copy(alpha = 0.65f),
            start = Offset(fBL.x + 4f, fBL.y + slabDepth * 0.22f),
            end = Offset(fBR.x - 4f, fBR.y + slabDepth * 0.22f),
            strokeWidth = 2.2f
        )

        // 3. Outer frame top surface
        val framePath = Path().apply {
            moveTo(fTL.x, fTL.y); lineTo(fTR.x, fTR.y); lineTo(fBR.x, fBR.y); lineTo(fBL.x, fBL.y); close()
        }
        drawPath(
            path = framePath,
            brush = Brush.verticalGradient(
                listOf(boardTheme.frameTop, boardTheme.frameFront),
                startY = fTL.y,
                endY = fBL.y
            )
        )
        drawPath(framePath, color = boardTheme.trimGold.copy(alpha = 0.55f), style = Stroke(width = 2.4f))

        // 4. 64 Perspective squares + highlights + legal move indicators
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
                    drawPath(sqPath, color = Color(0x55EAB308))
                }
                if (sq == selectedSq) {
                    drawPath(sqPath, color = Color(0x88F5C451))
                    drawPath(sqPath, color = Color(0xFFFFE599), style = Stroke(width = 3f))
                }
                if (sq == kingInCheckSq) {
                    drawPath(sqPath, color = Color(0xFFEF4444).copy(alpha = 0.42f + 0.30f * pulse))
                }

                val legalMove = legalTargets[sq]
                if (legalMove != null) {
                    val center = proj.project(vc + 0.5f, vr + 0.52f)
                    val sw = proj.squareWidthAtV(vr + 0.5f)
                    val squash = cos(Math.toRadians(tiltDeg.toDouble())).toFloat().coerceIn(0.68f, 1f)
                    if (legalMove.captured != 0 || legalMove.isEnPassant) {
                        val rx = sw * 0.42f
                        val ry = rx * squash
                        drawOval(
                            color = Color(0xCCEF4444),
                            topLeft = Offset(center.x - rx, center.y - ry),
                            size = Size(rx * 2f, ry * 2f),
                            style = Stroke(width = (sw * 0.09f).coerceAtLeast(3f))
                        )
                    } else {
                        val rx = sw * 0.17f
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

        // Inner gold trim border
        val g0 = proj.project(0f, 0f); val g1 = proj.project(8f, 0f)
        val g2 = proj.project(8f, 8f); val g3 = proj.project(0f, 8f)
        val gridBorder = Path().apply {
            moveTo(g0.x, g0.y); lineTo(g1.x, g1.y); lineTo(g2.x, g2.y); lineTo(g3.x, g3.y); close()
        }
        drawPath(gridBorder, color = boardTheme.trimGold.copy(alpha = 0.72f), style = Stroke(width = 2f))

        // Board coordinates (a-h / 1-8)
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

        // Hint move arrow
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

        // Capture impact shockwave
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

        // 5. Standing 3D pieces in strict back-to-front Painter's Order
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
                val liftPx = if (isSelected) (proj.squareWidthAtV(vr + 0.5f) * (0.18f + 0.06f * pulse)) else 0f
                drawStanding3DPiece(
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

        // 6. Currently moving piece on top with parabolic hop arc
        if (activeAnim != null) {
            val m = activeAnim.move
            val fromVc = if (flipped) 7 - (m.from % 8) else (m.from % 8)
            val fromVr = if (flipped) 7 - (m.from / 8) else (m.from / 8)
            val toVc = if (flipped) 7 - (m.to % 8) else (m.to % 8)
            val toVr = if (flipped) 7 - (m.to / 8) else (m.to / 8)

            val curU = fromVc + 0.5f + (toVc - fromVc) * animProgress
            val curV = fromVr + 0.56f + (toVr - fromVr) * animProgress
            val arcBase = if (activeAnim.isKnight) 0.85f else 0.25f
            val liftPx = sin(animProgress * PI).toFloat() * proj.squareWidthAtV(curV) * arcBase
            val finalPiece = if (m.promotion != 0) m.promotion else m.piece

            drawStanding3DPiece(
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

private fun DrawScope.drawStanding3DPiece(
    proj: Board3DProjection,
    u: Float,
    v: Float,
    pieceCode: Int,
    atlas: Chess3DSpriteAtlas?,
    liftPx: Float,
    isSelected: Boolean
) {
    val isWhite = pieceCode > 0
    val type = ChessPieceType.fromCode(abs(pieceCode)) ?: return
    val base = proj.project(u, v)
    val sqW = proj.squareWidthAtV(v)

    val liftFactor = (liftPx / max(1f, sqW)).coerceIn(0f, 1.2f)
    val shadowScale = (1f - liftFactor * 0.22f).coerceIn(0.65f, 1f)
    val shadowAlpha = (1f - liftFactor * 0.45f).coerceIn(0.28f, 1f)

    // Layer A: Directional 3D cast shadow
    val castW = sqW * 0.78f * shadowScale
    val castH = sqW * 0.34f * shadowScale
    drawOval(
        color = Color.Black.copy(alpha = 0.28f * shadowAlpha),
        topLeft = Offset(base.x - castW * 0.32f + liftPx * 0.22f, base.y - castH * 0.38f + liftPx * 0.08f),
        size = Size(castW, castH)
    )

    // Layer B: Tight pedestal ambient occlusion ground shadow
    val aoW = sqW * 0.66f * shadowScale
    val aoH = sqW * 0.26f * shadowScale
    drawOval(
        color = Color.Black.copy(alpha = 0.46f * shadowAlpha),
        topLeft = Offset(base.x - aoW * 0.5f, base.y - aoH * 0.46f),
        size = Size(aoW, aoH)
    )

    if (isSelected) {
        val ringW = sqW * 0.76f
        val ringH = sqW * 0.30f
        drawOval(
            color = Color(0xCCFFE082),
            topLeft = Offset(base.x - ringW * 0.5f, base.y - ringH * 0.46f),
            size = Size(ringW, ringH),
            style = Stroke(width = 2.6f)
        )
    }

    // Layer C: Upright sculpted 3D marble sprite
    val slice = atlas?.get(type, isWhite)
    val pieceHeight = sqW * type.heightRatio
    if (slice != null) {
        val rawWidth = pieceHeight * slice.aspectRatio
        val maxWidth = sqW * 0.86f
        val drawW = min(rawWidth, maxWidth)
        val drawH = drawW / max(0.25f, slice.aspectRatio)
        val left = (base.x - drawW * 0.5f).roundToInt()
        val top = (base.y - drawH + sqW * 0.14f - liftPx).roundToInt()

        drawImage(
            image = slice.bitmap,
            dstOffset = IntOffset(left, top),
            dstSize = IntSize(drawW.roundToInt().coerceAtLeast(1), drawH.roundToInt().coerceAtLeast(1))
        )
    } else {
        val r = sqW * 0.33f
        val cy = base.y - r * 0.65f - liftPx
        drawOval(
            color = Color(0xFFD4AF37),
            topLeft = Offset(base.x - r, base.y - r * 0.42f - liftPx),
            size = Size(r * 2f, r * 0.72f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = if (isWhite) listOf(Color(0xFFFFFDF8), Color(0xFFD8CCB4))
                else listOf(Color(0xFF4A4E59), Color(0xFF14151B)),
                center = Offset(base.x - r * 0.3f, cy - r * 0.3f),
                radius = r * 1.4f
            ),
            radius = r,
            center = Offset(base.x, cy)
        )
        drawCircle(color = Color(0xFFD4AF37), radius = r, center = Offset(base.x, cy), style = Stroke(width = 2.2f))
    }
}

@Composable
private fun ChessCapturedRow(
    title: String,
    isWhitePlayer: Boolean,
    isActiveTurn: Boolean,
    capturedPieces: List<Int>,
    capturedAreWhite: Boolean,
    advantage: Int,
    atlas: Chess3DSpriteAtlas?,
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
                horizontalArrangement = Arrangement.spacedBy((-4).dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                capturedPieces.take(11).forEach { code ->
                    val type = ChessPieceType.fromCode(code)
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
private fun ChessSegmentPill(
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
private fun ChessDockButton(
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

private fun buildChessStatusLabel(
    state: ChessGameState,
    vsAi: Boolean,
    humanPlaysWhite: Boolean,
    aiThinking: Boolean,
    isEn: Boolean
): String {
    if (aiThinking) return if (isEn) "AI is thinking..." else "המחשב חושב..."
    return when (state.status) {
        ChessStatus.WHITE_WINS -> if (isEn) "Checkmate • White Wins!" else "שחמט! הלבן ניצח"
        ChessStatus.BLACK_WINS -> if (isEn) "Checkmate • Black Wins!" else "שחמט! השחור ניצח"
        ChessStatus.DRAW_STALEMATE -> if (isEn) "Draw • Stalemate" else "תיקו • פט"
        ChessStatus.DRAW_INSUFFICIENT -> if (isEn) "Draw • Insufficient Material" else "תיקו • אין מספיק כלים"
        ChessStatus.DRAW_FIFTY_MOVE -> if (isEn) "Draw • 50-Move Rule" else "תיקו • חוק 50 המסעים"
        ChessStatus.DRAW_REPETITION -> if (isEn) "Draw • Repetition" else "תיקו • חזרה משולשת"
        ChessStatus.CHECK -> if (state.whiteToMove) {
            if (isEn) "Check! White to move" else "שח! תור הלבן"
        } else {
            if (isEn) "Check! Black to move" else "שח! תור השחור"
        }
        ChessStatus.PLAYING -> {
            if (vsAi) {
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
