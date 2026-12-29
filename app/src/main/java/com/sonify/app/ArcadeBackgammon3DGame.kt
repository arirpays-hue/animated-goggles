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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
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
import kotlinx.coroutines.Job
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
// ARCADE 3D ROYAL BACKGAMMON — 3D MARBLE STONES + SPRITE DICE ROLL
// Full official Backgammon rules:
// - 24 points, central Bar hitting & re-entry, Doubles (4 moves)
// - Strict max-dice & higher-die enforcement via DFS lookahead
// - Bearing-off with exact & highest-point overshoot rules
// - Gammon (Mars x2) & Backgammon (Turkish Mars x3) detection
// - Real 3D sprite tumbling dice animation + SoundPool SFX downloader
// - Identical safe-area layout & menu as Chess / Checkers / Connect 4
// =====================================================================

@Composable
fun Backgammon3DGameDialog(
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
        ArcadeBackgammon3DScreen(isEn = isEn, onClose = onDismiss)
    }
}

private const val BG_BAR_FROM = -2
private const val BG_BEAR_OFF_TO = -3

private data class BackgammonMove(
    val from: Int, // 0..23 or BG_BAR_FROM
    val to: Int,   // 0..23 or BG_BEAR_OFF_TO
    val die: Int,  // 1..6
    val isHit: Boolean = false
)

private enum class BackgammonTurnPhase {
    NEED_ROLL,
    ROLLING,
    MOVING,
    GAME_OVER
}

private enum class BackgammonWinKind {
    NONE,
    WHITE_NORMAL,
    WHITE_MARS,
    WHITE_TURKISH_MARS,
    BLACK_NORMAL,
    BLACK_MARS,
    BLACK_TURKISH_MARS
}

private enum class BackgammonDifficulty(val labelHe: String, val labelEn: String, val randomTop: Int) {
    EASY("קל", "Easy", 5),
    MEDIUM("בינוני", "Medium", 2),
    HARD("מאסטר", "Master", 1)
}

private enum class BackgammonCameraMode(val label: String, val tiltDeg: Float) {
    TABLETOP_3D("3D", 25f),
    CLASSIC_25D("2.5D", 13f),
    FLAT_2D("2D", 0f)
}

private enum class BackgammonBoardTheme(
    val labelHe: String,
    val labelEn: String,
    val feltTop: Color,
    val feltBottom: Color,
    val pointLight: Color,
    val pointDark: Color,
    val frameTop: Color,
    val frameFront: Color,
    val frameBottom: Color,
    val barColor: Color,
    val trimGold: Color
) {
    ROYAL_WALNUT(
        "אגוז וזהב", "Royal Walnut",
        Color(0xFFDFC7A0), Color(0xFFC9AC7E),
        Color(0xFF9E3024), Color(0xFF2B211B),
        Color(0xFF472A18), Color(0xFF2F1B0E), Color(0xFF190E06),
        Color(0xFF392113), Color(0xFFDCAE5E)
    ),
    EMERALD_FELT(
        "קזינו אזמרגד", "Emerald Club",
        Color(0xFF1A513E), Color(0xFF123C2D),
        Color(0xFFE8D8B8), Color(0xFF7D2421),
        Color(0xFF2D1C12), Color(0xFF1E120B), Color(0xFF100905),
        Color(0xFF25170F), Color(0xFFE0B969)
    ),
    MIDNIGHT_SLATE(
        "לילה כהה", "Midnight Slate",
        Color(0xFF212B3D), Color(0xFF161D2A),
        Color(0xFFC8D2E3), Color(0xFF3E4C66),
        Color(0xFF151A25), Color(0xFF0E121B), Color(0xFF07090F),
        Color(0xFF121722), Color(0xFF8FB0E0)
    )
}

private data class BackgammonState(
    val points: IntArray, // idx 0..23 = points 1..24; >0 White, <0 Black
    val whiteBar: Int = 0,
    val blackBar: Int = 0,
    val whiteOff: Int = 0,
    val blackOff: Int = 0,
    val whiteToMove: Boolean = true,
    val phase: BackgammonTurnPhase = BackgammonTurnPhase.NEED_ROLL,
    val rolledDice: Pair<Int, Int>? = null,
    val remainingDice: List<Int> = emptyList(),
    val lastMove: BackgammonMove? = null,
    val winKind: BackgammonWinKind = BackgammonWinKind.NONE
) {
    companion object {
        fun initial(): BackgammonState {
            val p = IntArray(24)
            // White moves 23 -> 0 (home 0..5)
            p[23] = 2
            p[12] = 5
            p[7] = 3
            p[5] = 5
            // Black moves 0 -> 23 (home 18..23)
            p[0] = -2
            p[11] = -5
            p[16] = -3
            p[18] = -5
            return BackgammonState(points = p)
        }
    }
}

// =====================================================================
// OFFICIAL BACKGAMMON RULES ENGINE + FULL-TURN SEQUENCE AI
// =====================================================================

private object ArcadeBackgammonEngine {

    fun allInHomeBoard(state: BackgammonState, white: Boolean): Boolean {
        if (white) {
            if (state.whiteBar > 0) return false
            for (i in 6..23) if (state.points[i] > 0) return false
            return true
        } else {
            if (state.blackBar > 0) return false
            for (i in 0..17) if (state.points[i] < 0) return false
            return true
        }
    }

    fun pipCount(state: BackgammonState, white: Boolean): Int {
        var total = 0
        if (white) {
            total += state.whiteBar * 25
            for (i in 0..23) {
                val c = state.points[i]
                if (c > 0) total += c * (i + 1)
            }
        } else {
            total += state.blackBar * 25
            for (i in 0..23) {
                val c = state.points[i]
                if (c < 0) total += (-c) * (24 - i)
            }
        }
        return total
    }

    fun generateSingleDieMoves(state: BackgammonState, die: Int): List<BackgammonMove> {
        val white = state.whiteToMove
        val pts = state.points
        val out = ArrayList<BackgammonMove>(10)

        if (white) {
            if (state.whiteBar > 0) {
                val dest = 24 - die
                if (dest in 18..23 && pts[dest] >= -1) {
                    out.add(BackgammonMove(BG_BAR_FROM, dest, die, isHit = (pts[dest] == -1)))
                }
                return out
            }
            val canBearOff = allInHomeBoard(state, true)
            for (i in 23 downTo 0) {
                if (pts[i] <= 0) continue
                val dest = i - die
                if (dest >= 0) {
                    if (pts[dest] >= -1) {
                        out.add(BackgammonMove(i, dest, die, isHit = (pts[dest] == -1)))
                    }
                } else if (canBearOff) {
                    if (dest == -1) {
                        out.add(BackgammonMove(i, BG_BEAR_OFF_TO, die, isHit = false))
                    } else {
                        var hasHigher = false
                        for (h in (i + 1)..5) {
                            if (pts[h] > 0) {
                                hasHigher = true
                                break
                            }
                        }
                        if (!hasHigher) {
                            out.add(BackgammonMove(i, BG_BEAR_OFF_TO, die, isHit = false))
                        }
                    }
                }
            }
        } else {
            if (state.blackBar > 0) {
                val dest = die - 1
                if (dest in 0..5 && pts[dest] <= 1) {
                    out.add(BackgammonMove(BG_BAR_FROM, dest, die, isHit = (pts[dest] == 1)))
                }
                return out
            }
            val canBearOff = allInHomeBoard(state, false)
            for (i in 0..23) {
                if (pts[i] >= 0) continue
                val dest = i + die
                if (dest <= 23) {
                    if (pts[dest] <= 1) {
                        out.add(BackgammonMove(i, dest, die, isHit = (pts[dest] == 1)))
                    }
                } else if (canBearOff) {
                    if (dest == 24) {
                        out.add(BackgammonMove(i, BG_BEAR_OFF_TO, die, isHit = false))
                    } else {
                        var hasFarther = false
                        for (h in 18 until i) {
                            if (pts[h] < 0) {
                                hasFarther = true
                                break
                            }
                        }
                        if (!hasFarther) {
                            out.add(BackgammonMove(i, BG_BEAR_OFF_TO, die, isHit = false))
                        }
                    }
                }
            }
        }
        return out
    }

    fun applySingleMove(state: BackgammonState, move: BackgammonMove): BackgammonState {
        val pts = state.points.copyOf()
        var wBar = state.whiteBar
        var bBar = state.blackBar
        var wOff = state.whiteOff
        var bOff = state.blackOff

        if (state.whiteToMove) {
            if (move.from == BG_BAR_FROM) wBar = (wBar - 1).coerceAtLeast(0)
            else pts[move.from] -= 1

            if (move.to == BG_BEAR_OFF_TO) {
                wOff += 1
            } else {
                if (pts[move.to] == -1) {
                    pts[move.to] = 1
                    bBar += 1
                } else {
                    pts[move.to] += 1
                }
            }
        } else {
            if (move.from == BG_BAR_FROM) bBar = (bBar - 1).coerceAtLeast(0)
            else pts[move.from] += 1

            if (move.to == BG_BEAR_OFF_TO) {
                bOff += 1
            } else {
                if (pts[move.to] == 1) {
                    pts[move.to] = -1
                    wBar += 1
                } else {
                    pts[move.to] -= 1
                }
            }
        }

        val nextDice = state.remainingDice.toMutableList()
        val dIdx = nextDice.indexOf(move.die)
        if (dIdx >= 0) nextDice.removeAt(dIdx)

        val winKind = computeWinKind(pts, wBar, bBar, wOff, bOff)
        val nextPhase = if (winKind != BackgammonWinKind.NONE) BackgammonTurnPhase.GAME_OVER else state.phase

        return state.copy(
            points = pts,
            whiteBar = wBar,
            blackBar = bBar,
            whiteOff = wOff,
            blackOff = bOff,
            remainingDice = nextDice,
            lastMove = move,
            winKind = winKind,
            phase = nextPhase
        )
    }

    private fun computeWinKind(
        pts: IntArray,
        wBar: Int,
        bBar: Int,
        wOff: Int,
        bOff: Int
    ): BackgammonWinKind {
        if (wOff >= 15) {
            if (bOff > 0) return BackgammonWinKind.WHITE_NORMAL
            val blackInWhiteHome = bBar > 0 || (0..5).any { pts[it] < 0 }
            return if (blackInWhiteHome) BackgammonWinKind.WHITE_TURKISH_MARS else BackgammonWinKind.WHITE_MARS
        }
        if (bOff >= 15) {
            if (wOff > 0) return BackgammonWinKind.BLACK_NORMAL
            val whiteInBlackHome = wBar > 0 || (18..23).any { pts[it] > 0 }
            return if (whiteInBlackHome) BackgammonWinKind.BLACK_TURKISH_MARS else BackgammonWinKind.BLACK_MARS
        }
        return BackgammonWinKind.NONE
    }

    private fun boardSignature(state: BackgammonState): Long {
        var h = 1125899906842597L
        for (i in 0..23) h = h * 31L + (state.points[i] + 20)
        h = h * 31L + state.whiteBar
        h = h * 31L + state.blackBar
        h = h * 31L + state.whiteOff
        h = h * 31L + state.blackOff
        return h
    }

    private fun maxDiceUsedFrom(state: BackgammonState, memo: HashMap<Long, Int>): Int {
        if (state.remainingDice.isEmpty() || state.winKind != BackgammonWinKind.NONE) return 0
        val key = boardSignature(state) * 131L + state.remainingDice.hashCode()
        memo[key]?.let { return it }

        val uniqueDice = state.remainingDice.distinct()
        var best = 0
        for (d in uniqueDice) {
            val moves = generateSingleDieMoves(state, d)
            for (m in moves) {
                val next = applySingleMove(state, m)
                val used = 1 + maxDiceUsedFrom(next, memo)
                if (used > best) best = used
                if (best == state.remainingDice.size) {
                    memo[key] = best
                    return best
                }
            }
        }
        memo[key] = best
        return best
    }

    /**
     * Returns all strictly legal next single moves respecting Backgammon's mandatory
     * max-dice rule and higher-die rule when only one die can be played.
     */
    fun getLegalNextMoves(state: BackgammonState): List<BackgammonMove> {
        if (state.remainingDice.isEmpty() || state.winKind != BackgammonWinKind.NONE) return emptyList()
        val uniqueDice = state.remainingDice.distinct().sortedDescending()
        val memo = HashMap<Long, Int>(64)

        val candidates = ArrayList<Pair<BackgammonMove, Int>>(24)
        var maxTotal = 0
        for (d in uniqueDice) {
            val moves = generateSingleDieMoves(state, d)
            for (m in moves) {
                val next = applySingleMove(state, m)
                val totalUsed = 1 + maxDiceUsedFrom(next, memo)
                if (totalUsed > maxTotal) maxTotal = totalUsed
                candidates.add(m to totalUsed)
            }
        }
        if (maxTotal == 0) return emptyList()

        var filtered = candidates.filter { it.second == maxTotal }.map { it.first }

        // If 2 distinct dice remain and only 1 die can be played, must play the higher die!
        if (maxTotal == 1 && uniqueDice.size == 2) {
            val hi = uniqueDice.first()
            val hiMoves = filtered.filter { it.die == hi }
            if (hiMoves.isNotEmpty()) filtered = hiMoves
        }

        // Deduplicate (from, to) preferring exact/smallest die if two dice map to the same bear-off
        val dedup = LinkedHashMap<Pair<Int, Int>, BackgammonMove>()
        for (m in filtered.sortedBy { it.die }) {
            dedup.putIfAbsent(m.from to m.to, m)
        }
        return dedup.values.toList()
    }

    data class TurnPlan(
        val moves: List<BackgammonMove>,
        val endState: BackgammonState
    )

    fun enumerateCompleteTurnPlans(state: BackgammonState): List<TurnPlan> {
        val resultMap = LinkedHashMap<Long, TurnPlan>()
        var bestDiceUsed = 0
        val visited = HashSet<Long>(256)

        fun record(endSt: BackgammonState, path: List<BackgammonMove>) {
            if (path.isEmpty()) return
            val used = path.size
            if (used > bestDiceUsed) {
                bestDiceUsed = used
                resultMap.clear()
            }
            if (used == bestDiceUsed) {
                val endSig = boardSignature(endSt)
                resultMap.putIfAbsent(endSig, TurnPlan(path, endSt))
            }
        }

        fun dfs(cur: BackgammonState, path: List<BackgammonMove>) {
            val sig = boardSignature(cur) * 31L + cur.remainingDice.size
            if (!visited.add(sig)) return

            if (cur.remainingDice.isEmpty() || cur.winKind != BackgammonWinKind.NONE) {
                record(cur, path)
                return
            }
            val uniqueDice = cur.remainingDice.distinct()
            var moved = false
            for (d in uniqueDice) {
                val stepMoves = generateSingleDieMoves(cur, d)
                for (m in stepMoves) {
                    moved = true
                    dfs(applySingleMove(cur, m), path + m)
                    if (resultMap.size > 160) return
                }
            }
            if (!moved) {
                record(cur, path)
            }
        }

        dfs(state, emptyList())
        val plans = resultMap.values.toList()
        if (bestDiceUsed == 1 && state.remainingDice.distinct().size == 2) {
            val hi = state.remainingDice.max()
            val hiPlans = plans.filter { it.moves.first().die == hi }
            if (hiPlans.isNotEmpty()) return hiPlans
        }
        return plans
    }

    fun evaluatePositional(state: BackgammonState, white: Boolean): Double {
        if (state.winKind != BackgammonWinKind.NONE) {
            val whiteWon = state.winKind in setOf(
                BackgammonWinKind.WHITE_NORMAL, BackgammonWinKind.WHITE_MARS, BackgammonWinKind.WHITE_TURKISH_MARS
            )
            return if (whiteWon == white) 100_000.0 else -100_000.0
        }

        val pts = state.points
        val sign = if (white) 1 else -1
        val myBar = if (white) state.whiteBar else state.blackBar
        val oppBar = if (white) state.blackBar else state.whiteBar
        val myOff = if (white) state.whiteOff else state.blackOff
        val oppOff = if (white) state.blackOff else state.whiteOff

        val myPips = pipCount(state, white)
        val oppPips = pipCount(state, !white)

        var score = (oppPips - myPips) * 1.45 + (myOff - oppOff) * 26.0
        score -= myBar * 68.0
        score += oppBar * 56.0

        // Count home-board points for trap multiplier
        var myHomeMade = 0
        var oppHomeMade = 0
        for (i in 0..5) {
            if (pts[i] >= 2) {
                if (white) myHomeMade++ else oppHomeMade++
            }
            if (pts[23 - i] <= -2) {
                if (!white) myHomeMade++ else oppHomeMade++
            }
        }
        score += oppBar * myHomeMade * 11.0
        score -= myBar * oppHomeMade * 12.0

        // Contact check: is any of my checkers still behind any opponent checker?
        var myBack = if (white) -1 else 24
        var oppFront = if (white) 24 else -1
        for (i in 0..23) {
            val c = pts[i] * sign
            if (c > 0) {
                if (white) myBack = max(myBack, i) else myBack = min(myBack, i)
            } else if (c < 0) {
                if (white) oppFront = min(oppFront, i) else oppFront = max(oppFront, i)
            }
        }
        val hasContact = if (white) (myBar > 0 || oppBar > 0 || myBack > oppFront)
        else (myBar > 0 || oppBar > 0 || myBack < oppFront)

        // Point structure, primes, anchors, and blot safety
        var curPrime = 0
        var maxPrime = 0
        for (pos in 0..23) {
            // Walk from home (0) outward (23) in player's own numbering
            val boardIdx = if (white) pos else (23 - pos)
            val cnt = pts[boardIdx] * sign
            if (cnt >= 2) {
                curPrime++
                if (curPrime > maxPrime) maxPrime = curPrime
                // Strategic point weights: 5-pt (pos=4), 4-pt (3), 7-pt bar (6), 6-pt (5), golden anchor (19)
                val ptBonus = when (pos) {
                    4 -> 26.0
                    3, 5, 6 -> 21.0
                    2, 7 -> 15.0
                    18, 19, 20 -> 17.0 // Defensive anchor in opponent's home!
                    else -> 8.0
                }
                score += ptBonus
                if (cnt > 5) score -= (cnt - 5) * 4.5 // Avoid over-stacking candlesticks
            } else {
                curPrime = 0
                if (cnt == 1 && hasContact) {
                    // Check if opponent can actually hit this blot
                    val threatened = isBlotThreatened(state, boardIdx, white)
                    val basePen = when {
                        pos <= 5 -> 18.0
                        pos <= 11 -> 24.0
                        else -> 14.0
                    }
                    score -= if (threatened) basePen * 1.65 else basePen * 0.45
                }
            }
        }
        if (maxPrime >= 3) {
            score += maxPrime * maxPrime * 4.2
        }

        // Pure race / bear-off optimization: reward clearing highest points cleanly
        if (!hasContact && allInHomeBoard(state, white)) {
            score += myOff * 38.0
            for (pos in 0..5) {
                val idx = if (white) pos else (23 - pos)
                val cnt = pts[idx] * sign
                if (cnt > 0) score -= pos * cnt * 3.5
            }
        }
        return score
    }

    private fun isBlotThreatened(state: BackgammonState, sq: Int, blotIsWhite: Boolean): Boolean {
        val pts = state.points
        if (blotIsWhite) {
            if (state.blackBar > 0 && sq in 0..5) return true
            val start = (sq - 6).coerceAtLeast(0)
            for (i in start until sq) if (pts[i] < 0) return true
            return false
        } else {
            if (state.whiteBar > 0 && sq in 18..23) return true
            val end = (sq + 6).coerceAtMost(23)
            for (i in (sq + 1)..end) if (pts[i] > 0) return true
            return false
        }
    }

    fun findBestTurnSequence(state: BackgammonState, difficulty: BackgammonDifficulty): List<BackgammonMove> {
        return BackgammonAiEngines.forDifficulty(difficulty).chooseTurnSequence(state)
    }
}

// =====================================================================
// DEDICATED PER-DIFFICULTY BACKGAMMON AI ENGINES (EASY / MEDIUM / MASTER)
// =====================================================================

private interface BackgammonAiEngine {
    fun chooseTurnSequence(state: BackgammonState): List<BackgammonMove>
}

private object BackgammonAiEngines {
    fun forDifficulty(difficulty: BackgammonDifficulty): BackgammonAiEngine = when (difficulty) {
        BackgammonDifficulty.EASY -> EasyBackgammonAiEngine
        BackgammonDifficulty.MEDIUM -> MediumBackgammonAiEngine
        BackgammonDifficulty.HARD -> MasterBackgammonAiEngine
    }
}

/**
 * EASY BACKGAMMON AI:
 * - Beginner "push checkers forward" heuristic that ignores primes, anchors, and shot math!
 * - Frequently leaves exposed blots, stacks points awkwardly, and chooses randomly
 *   from a wide pool of legal turn plans so casual players can genuinely win.
 */
private object EasyBackgammonAiEngine : BackgammonAiEngine {
    private fun evaluateBeginner(endState: BackgammonState, white: Boolean): Double {
        if (endState.winKind != BackgammonWinKind.NONE) {
            val whiteWon = endState.winKind in setOf(
                BackgammonWinKind.WHITE_NORMAL, BackgammonWinKind.WHITE_MARS, BackgammonWinKind.WHITE_TURKISH_MARS
            )
            return if (whiteWon == white) 10_000.0 else -10_000.0
        }
        val myOff = if (white) endState.whiteOff else endState.blackOff
        val oppBar = if (white) endState.blackBar else endState.whiteBar
        val myPips = ArcadeBackgammonEngine.pipCount(endState, white)
        // Beginner cares mainly about bearing off, occasional hits, and advancing randomly — ignores safety/primes!
        return myOff * 30.0 + oppBar * 18.0 - myPips * 0.4 + Random.nextDouble(-75.0, 75.0)
    }

    override fun chooseTurnSequence(state: BackgammonState): List<BackgammonMove> {
        val plans = ArcadeBackgammonEngine.enumerateCompleteTurnPlans(state)
        if (plans.isEmpty()) return emptyList()
        if (plans.size == 1) return plans.first().moves

        // 30% pure random legal move sequence
        if (Random.nextFloat() < 0.30f) {
            return plans.random(Random).moves
        }

        val scored = plans.map { plan ->
            plan to evaluateBeginner(plan.endState, state.whiteToMove)
        }.sortedByDescending { it.second }

        val topCount = max(3, (scored.size * 2) / 5).coerceAtMost(scored.size)
        return scored.take(topCount).random(Random).first.moves
    }
}

/**
 * MEDIUM BACKGAMMON AI:
 * - Solid 1-ply Positional Club Engine (pips, bar traps, key home points, prime length,
 *   basic blot threat detection, and clean bear-off).
 */
private object MediumBackgammonAiEngine : BackgammonAiEngine {
    override fun chooseTurnSequence(state: BackgammonState): List<BackgammonMove> {
        val plans = ArcadeBackgammonEngine.enumerateCompleteTurnPlans(state)
        if (plans.isEmpty()) return emptyList()
        if (plans.size == 1) return plans.first().moves

        val scored = plans.map { plan ->
            plan to ArcadeBackgammonEngine.evaluatePositional(plan.endState, state.whiteToMove)
        }.sortedByDescending { it.second }

        val best = scored.first().second
        val nearBest = scored.take(2).filter { it.second >= best - 14.0 }
        return (nearBest.ifEmpty { listOf(scored.first()) }).random(Random).first.moves
    }
}

/**
 * MASTER BACKGAMMON AI (2-Ply Expectimax + Exact 36-Roll Shot Probability Engine):
 * - Computes exact out-of-36 hitting combinations (direct 1..6 AND indirect 2-die 7..12 shots
 *   accounting for blocked intermediate points and bar entry!).
 * - Evaluates 4/5/6-Prime Blockade traps (counting opponent checkers trapped behind a prime),
 *   Gammon (Mars x2) / Backgammon (x3) equity, and wastage-free bear-off distributions.
 * - Runs a TRUE 2-ply Expectimax lookahead across all 21 distinct opponent dice rolls
 *   (weighted by exact 1/36 & 2/36 probabilities) on the top 8 candidate turn plans!
 */
private object MasterBackgammonAiEngine : BackgammonAiEngine {
    // All 21 unique dice rolls with their exact weights out of 36 (1 for doubles, 2 for non-doubles)
    private val ALL_21_ROLLS: List<Triple<Int, Int, Int>> = buildList {
        for (d1 in 1..6) {
            for (d2 in d1..6) {
                add(Triple(d1, d2, if (d1 == d2) 1 else 2))
            }
        }
    }

    /**
     * Exact count (0..36) of opponent dice rolls that can hit the blot at `blotSq`.
     */
    private fun exactShotRollsOutOf36(state: BackgammonState, blotSq: Int, blotIsWhite: Boolean): Int {
        val pts = state.points
        val oppSign = if (blotIsWhite) -1 else 1
        val oppBar = if (blotIsWhite) state.blackBar else state.whiteBar

        // If opponent is on the bar, they MUST enter on blotSq directly (or combine from bar)
        if (oppBar > 0) {
            val needDie = if (blotIsWhite) (blotSq + 1) else (24 - blotSq)
            if (needDie in 1..6) {
                // Any roll containing needDie hits (11 out of 36 rolls)
                return 11
            }
            return 0
        }

        var hitRolls = 0
        for ((d1, d2, weight) in ALL_21_ROLLS) {
            var canHit = false
            // Direct single-die hit with d1 or d2
            val src1 = if (blotIsWhite) blotSq - d1 else blotSq + d1
            if (src1 in 0..23 && pts[src1] * oppSign > 0) canHit = true
            if (!canHit && d2 != d1) {
                val src2 = if (blotIsWhite) blotSq - d2 else blotSq + d2
                if (src2 in 0..23 && pts[src2] * oppSign > 0) canHit = true
            }
            // Combined 2-die hit (d1 + d2) with unblocked intermediate point
            if (!canHit) {
                val sumD = d1 + d2
                val srcSum = if (blotIsWhite) blotSq - sumD else blotSq + sumD
                if (srcSum in 0..23 && pts[srcSum] * oppSign > 0) {
                    val mid1 = if (blotIsWhite) srcSum + d1 else srcSum - d1
                    val mid2 = if (blotIsWhite) srcSum + d2 else srcSum - d2
                    val mid1Open = mid1 in 0..23 && (pts[mid1] * (-oppSign) < 2)
                    val mid2Open = mid2 in 0..23 && (pts[mid2] * (-oppSign) < 2)
                    if (mid1Open || mid2Open) canHit = true
                }
            }
            // Doubles 3x / 4x reach
            if (!canHit && d1 == d2) {
                for (mult in 3..4) {
                    val dist = d1 * mult
                    val srcM = if (blotIsWhite) blotSq - dist else blotSq + dist
                    if (srcM in 0..23 && pts[srcM] * oppSign > 0) {
                        var pathOpen = true
                        for (step in 1 until mult) {
                            val mid = if (blotIsWhite) srcM + d1 * step else srcM - d1 * step
                            if (mid !in 0..23 || pts[mid] * (-oppSign) >= 2) {
                                pathOpen = false
                                break
                            }
                        }
                        if (pathOpen) {
                            canHit = true
                            break
                        }
                    }
                }
            }
            if (canHit) hitRolls += weight
        }
        return hitRolls
    }

    private fun evaluateMaster(state: BackgammonState, white: Boolean): Double {
        if (state.winKind != BackgammonWinKind.NONE) {
            return when (state.winKind) {
                BackgammonWinKind.WHITE_TURKISH_MARS -> if (white) 160_000.0 else -160_000.0
                BackgammonWinKind.WHITE_MARS -> if (white) 130_000.0 else -130_000.0
                BackgammonWinKind.WHITE_NORMAL -> if (white) 100_000.0 else -100_000.0
                BackgammonWinKind.BLACK_TURKISH_MARS -> if (!white) 160_000.0 else -160_000.0
                BackgammonWinKind.BLACK_MARS -> if (!white) 130_000.0 else -130_000.0
                BackgammonWinKind.BLACK_NORMAL -> if (!white) 100_000.0 else -100_000.0
                BackgammonWinKind.NONE -> 0.0
            }
        }

        val pts = state.points
        val sign = if (white) 1 else -1
        val myBar = if (white) state.whiteBar else state.blackBar
        val oppBar = if (white) state.blackBar else state.whiteBar
        val myOff = if (white) state.whiteOff else state.blackOff
        val oppOff = if (white) state.blackOff else state.whiteOff

        val myPips = ArcadeBackgammonEngine.pipCount(state, white)
        val oppPips = ArcadeBackgammonEngine.pipCount(state, !white)

        var score = (oppPips - myPips) * 1.55 + (myOff - oppOff) * 32.0

        // Count home-board points made by each side
        var myHomeMade = 0
        var oppHomeMade = 0
        for (i in 0..5) {
            if (pts[i] >= 2) {
                if (white) myHomeMade++ else oppHomeMade++
            }
            if (pts[23 - i] <= -2) {
                if (!white) myHomeMade++ else oppHomeMade++
            }
        }

        // Bar entry difficulty scales quadratically with closed home board points!
        score -= myBar * (55.0 + oppHomeMade * oppHomeMade * 8.5)
        score += oppBar * (48.0 + myHomeMade * myHomeMade * 8.0)

        // Contact detection
        var myBack = if (white) -1 else 24
        var oppFront = if (white) 24 else -1
        for (i in 0..23) {
            val c = pts[i] * sign
            if (c > 0) {
                if (white) myBack = max(myBack, i) else myBack = min(myBack, i)
            } else if (c < 0) {
                if (white) oppFront = min(oppFront, i) else oppFront = max(oppFront, i)
            }
        }
        val hasContact = if (white) (myBar > 0 || oppBar > 0 || myBack > oppFront)
        else (myBar > 0 || oppBar > 0 || myBack < oppFront)

        // Prime blockade & trapped enemy checkers + exact 36-roll blot vulnerability
        var curPrime = 0
        var maxPrime = 0
        var primeEndPos = -1
        var oppCheckersBehindPrime = 0
        var anchorsMade = 0

        for (pos in 0..23) {
            val boardIdx = if (white) pos else (23 - pos)
            val cnt = pts[boardIdx] * sign
            if (cnt >= 2) {
                curPrime++
                if (curPrime >= maxPrime) {
                    maxPrime = curPrime
                    primeEndPos = pos
                }
                val ptBonus = when (pos) {
                    4 -> 32.0        // Golden 5-point!
                    3, 5, 6 -> 25.0  // 4-point, 6-point, bar-point
                    2, 7 -> 18.0
                    18, 19, 20 -> {
                        anchorsMade++
                        22.0         // High defensive anchor
                    }
                    else -> 9.0
                }
                score += ptBonus
                if (cnt > 4) score -= (cnt - 4) * 5.2 // Penalize heavy candlesticks
            } else {
                curPrime = 0
                if (cnt == 1 && hasContact) {
                    val shots = exactShotRollsOutOf36(state, boardIdx, white)
                    if (shots > 0) {
                        val hitProb = shots / 36.0
                        // Value of being sent to bar depends on how far we already raced + opponent's home strength!
                        val lostPipsValue = (24 - pos) * 1.45 + oppHomeMade * 11.5
                        score -= hitProb * (34.0 + lostPipsValue * 1.35)
                    } else {
                        // Safe builder blot is actually a tiny asset in prime building!
                        score += if (pos in 3..9) 3.5 else -3.0
                    }
                }
            }
        }

        // Count how many opponent checkers are trapped behind our prime!
        if (maxPrime >= 4 && primeEndPos >= 3) {
            for (pos in 0 until (primeEndPos - maxPrime + 1).coerceAtLeast(0)) {
                val idx = if (white) pos else (23 - pos)
                val oppCnt = -(pts[idx] * sign)
                if (oppCnt > 0) oppCheckersBehindPrime += oppCnt
            }
            val primePower = when (maxPrime) {
                4 -> 42.0
                5 -> 95.0
                else -> 175.0 // 6-prime total blockade!
            }
            score += primePower + oppCheckersBehindPrime * maxPrime * 8.5
        }
        if (anchorsMade >= 2 && oppHomeMade >= 3) score += 22.0

        // Gammon (Mars x2) threat bonus when ahead and opponent has 0 borne off
        if (myOff >= 3 && oppOff == 0) {
            score += myOff * 9.0
        }

        // Pure Race & Wastage-Free Bear-Off Optimization
        if (!hasContact) {
            score += (oppPips - myPips) * 1.20 // Pure race multiplies pip lead!
            if (ArcadeBackgammonEngine.allInHomeBoard(state, white)) {
                score += myOff * 46.0
                var emptyGaps = 0
                for (pos in 0..5) {
                    val idx = if (white) pos else (23 - pos)
                    val cnt = pts[idx] * sign
                    if (cnt == 0) emptyGaps++
                    else {
                        score -= pos * cnt * 3.8
                        if (cnt > 4) score -= (cnt - 4) * 5.0
                    }
                }
                score -= emptyGaps * 4.5
            }
        }

        return score
    }

    /**
     * Fast 1-ply opponent reply evaluator used inside 2-ply Expectimax over all 21 rolls.
     */
    private fun opponentBestEquityForRoll(
        afterMyMove: BackgammonState,
        myWhite: Boolean,
        d1: Int,
        d2: Int
    ): Double {
        val oppState = afterMyMove.copy(
            whiteToMove = !myWhite,
            remainingDice = if (d1 == d2) listOf(d1, d1, d1, d1) else listOf(d1, d2)
        )
        val oppPlans = ArcadeBackgammonEngine.enumerateCompleteTurnPlans(oppState)
        if (oppPlans.isEmpty()) {
            // Opponent danced / blocked — huge win for us!
            return evaluateMaster(afterMyMove, myWhite) + 28.0
        }
        // Opponent picks the reply that minimizes our equity (maximizes theirs)
        var worstForMe = Double.POSITIVE_INFINITY
        val limit = min(oppPlans.size, 24)
        for (i in 0 until limit) {
            val eqForMe = evaluateMaster(oppPlans[i].endState, myWhite)
            if (eqForMe < worstForMe) worstForMe = eqForMe
        }
        return worstForMe
    }

    override fun chooseTurnSequence(state: BackgammonState): List<BackgammonMove> {
        val plans = ArcadeBackgammonEngine.enumerateCompleteTurnPlans(state)
        if (plans.isEmpty()) return emptyList()
        if (plans.size == 1) return plans.first().moves

        val meWhite = state.whiteToMove
        // Step 1: 1-ply Master screening over all legal turn plans
        val screened = plans.map { plan ->
            plan to evaluateMaster(plan.endState, meWhite)
        }.sortedByDescending { it.second }

        // If a winning bear-off exists immediately, play it!
        if (screened.first().second >= 90_000.0) {
            return screened.first().first.moves
        }

        // Step 2: True 2-Ply Expectimax over all 21 opponent dice rolls for the top 8 candidates!
        val topCandidates = screened.take(min(8, screened.size))
        val deadline = System.currentTimeMillis() + 1150L

        var bestPlan = topCandidates.first().first
        var bestExpected = Double.NEGATIVE_INFINITY

        for ((plan, staticScore) in topCandidates) {
            if (System.currentTimeMillis() > deadline) {
                if (staticScore > bestExpected && bestExpected == Double.NEGATIVE_INFINITY) {
                    bestPlan = plan
                }
                break
            }
            var weightedSum = 0.0
            var totalWeight = 0
            for ((d1, d2, w) in ALL_21_ROLLS) {
                if (System.currentTimeMillis() > deadline) break
                val replyEq = opponentBestEquityForRoll(plan.endState, meWhite, d1, d2)
                weightedSum += replyEq * w
                totalWeight += w
            }
            val expectedEq = if (totalWeight == 36) {
                weightedSum / 36.0
            } else if (totalWeight > 0) {
                (weightedSum / totalWeight) * 0.7 + staticScore * 0.3
            } else {
                staticScore
            }
            if (expectedEq > bestExpected) {
                bestExpected = expectedEq
                bestPlan = plan
            }
        }
        return bestPlan.moves
    }
}

// =====================================================================
// 3D SPRITE ATLAS (CHECKERS + 6 LANDED DICE + 6 MID-AIR TUMBLING DICE)
// =====================================================================

internal data class BackgammonSpriteSlice(
    val bitmap: ImageBitmap,
    val aspectRatio: Float
)

internal class Backgammon3DSpriteAtlas(
    val whiteChecker: BackgammonSpriteSlice?,
    val blackChecker: BackgammonSpriteSlice?,
    val diceFaces: List<BackgammonSpriteSlice>, // 6 items: index 0..5 = die 1..6
    val diceRollFrames: List<BackgammonSpriteSlice> // 6 mid-air tumbling animation frames
) {
    val hasCheckerSprites: Boolean get() = whiteChecker != null && blackChecker != null
    val hasDiceSprites: Boolean get() = diceFaces.size == 6
    val hasRollSprites: Boolean get() = diceRollFrames.size == 6

    companion object {
        @Volatile
        private var cached: Backgammon3DSpriteAtlas? = null

        fun load(context: Context): Backgammon3DSpriteAtlas {
            cached?.let { if (it.hasCheckerSprites && it.hasDiceSprites) return it }
            val (wChk, bChk) = loadCheckersSheet(context, "backgammon_sprites_checkers")
            val faces = loadGrid3x2Sheet(context, "backgammon_sprites_dice")
            val rollFrames = loadGrid3x2Sheet(context, "backgammon_sprites_dice_roll")
            val atlas = Backgammon3DSpriteAtlas(
                whiteChecker = wChk,
                blackChecker = bChk,
                diceFaces = faces,
                diceRollFrames = rollFrames
            )
            if (atlas.hasCheckerSprites || atlas.hasDiceSprites) cached = atlas
            return atlas
        }

        private fun loadCheckersSheet(
            context: Context,
            resName: String
        ): Pair<BackgammonSpriteSlice?, BackgammonSpriteSlice?> {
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
            if (w < 64 || h < 40) {
                src.recycle()
                return null to null
            }

            val splitX = w / 2
            val leftCell = Bitmap.createBitmap(src, 0, 0, splitX, h)
            val rightCell = Bitmap.createBitmap(src, splitX, 0, w - splitX, h)
            src.recycle()

            val cleanW = cleanAndTrim(leftCell)
            val cleanB = cleanAndTrim(rightCell)
            if (cleanW !== leftCell) leftCell.recycle()
            if (cleanB !== rightCell) rightCell.recycle()

            val wSlice = cleanW?.let {
                BackgammonSpriteSlice(it.asImageBitmap(), it.width.toFloat() / max(1, it.height).toFloat())
            }
            val bSlice = cleanB?.let {
                BackgammonSpriteSlice(it.asImageBitmap(), it.width.toFloat() / max(1, it.height).toFloat())
            }
            return wSlice to bSlice
        }

        private fun loadGrid3x2Sheet(context: Context, resName: String): List<BackgammonSpriteSlice> {
            val resId = context.resources.getIdentifier(resName, "drawable", context.packageName)
            if (resId == 0) return emptyList()
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = runCatching { BitmapFactory.decodeResource(context.resources, resId, opts) }.getOrNull()
                ?: return emptyList()
            val src = if (raw.config == Bitmap.Config.ARGB_8888) raw else raw.copy(Bitmap.Config.ARGB_8888, false)
            if (src !== raw) raw.recycle()

            val w = src.width
            val h = src.height
            if (w < 96 || h < 64) {
                src.recycle()
                return emptyList()
            }

            val cellW = w / 3
            val cellH = h / 2
            val out = ArrayList<BackgammonSpriteSlice>(6)
            for (row in 0..1) {
                for (col in 0..2) {
                    val x0 = col * cellW
                    val y0 = row * cellH
                    val cw = if (col == 2) w - x0 else cellW
                    val ch = if (row == 1) h - y0 else cellH
                    val cell = Bitmap.createBitmap(src, x0, y0, cw, ch)
                    val cleaned = cleanAndTrim(cell)
                    if (cleaned !== cell) cell.recycle()
                    if (cleaned != null) {
                        out.add(
                            BackgammonSpriteSlice(
                                bitmap = cleaned.asImageBitmap(),
                                aspectRatio = cleaned.width.toFloat() / max(1, cleaned.height).toFloat()
                            )
                        )
                    }
                }
            }
            src.recycle()
            return out
        }

        private fun cleanAndTrim(cell: Bitmap): Bitmap? {
            val w = cell.width
            val h = cell.height
            val pixels = IntArray(w * h)
            cell.getPixels(pixels, 0, w, 0, 0, w, h)

            val corners = intArrayOf(pixels[0], pixels[w - 1], pixels[(h - 1) * w], pixels[h * w - 1])
            val hasNativeAlpha = corners.count { ((it ushr 24) and 0xFF) < 28 } >= 3

            if (!hasNativeAlpha) {
                val visited = BooleanArray(w * h)
                val queue = ArrayDeque<Int>()
                fun isBg(px: Int): Boolean {
                    val a = (px ushr 24) and 0xFF
                    if (a < 24) return true
                    val r = (px ushr 16) and 0xFF
                    val g = (px ushr 8) and 0xFF
                    val b = px and 0xFF
                    return r >= 235 && g >= 233 && b >= 228 && (max(r, max(g, b)) - min(r, min(g, b))) <= 20
                }
                fun enq(idx: Int) {
                    if (!visited[idx] && isBg(pixels[idx])) {
                        visited[idx] = true
                        queue.add(idx)
                    }
                }
                for (x in 0 until w) {
                    enq(x)
                    enq((h - 1) * w + x)
                }
                for (y in 1 until h - 1) {
                    enq(y * w)
                    enq(y * w + (w - 1))
                }
                while (queue.isNotEmpty()) {
                    val idx = queue.removeFirst()
                    pixels[idx] = 0x00000000
                    val x = idx % w
                    val y = idx / w
                    if (x > 0) enq(idx - 1)
                    if (x < w - 1) enq(idx + 1)
                    if (y > 0) enq(idx - w)
                    if (y < h - 1) enq(idx + w)
                }
            }

            var minX = w; var minY = h; var maxX = -1; var maxY = -1
            for (y in 0 until h) {
                val rowOff = y * w
                for (x in 0 until w) {
                    if (((pixels[rowOff + x] ushr 24) and 0xFF) > 20) {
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
            out.setPixels(outPixels, 0, tw, 0, 0, tw, th)
            return out
        }
    }
}

// =====================================================================
// REAL DOWNLOADABLE BACKGAMMON AUDIO (DICE SHAKE/ROLL + WOOD CHECKERS)
// =====================================================================

private object Backgammon3DRealSoundManager {
    enum class SoundKind(val fileName: String, val urls: List<String>) {
        DICE_ROLL(
            "dice_roll.mp3",
            listOf(
                "https://cdn.pixabay.com/audio/2022/03/15/audio_9228397a0e.mp3",
                "https://actions.google.com/sounds/v1/foley/wooden_blocks_tumble.ogg"
            )
        ),
        DICE_BOUNCE(
            "dice_bounce.mp3",
            listOf(
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/move-self.mp3",
                "https://raw.githubusercontent.com/lichess-org/lila/master/public/sound/standard/Move.mp3"
            )
        ),
        CHECKER_MOVE(
            "checker_move.mp3",
            listOf(
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/move-opponent.mp3",
                "https://raw.githubusercontent.com/lichess-org/lila/master/public/sound/standard/Move.mp3"
            )
        ),
        CHECKER_HIT(
            "checker_hit.mp3",
            listOf(
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/capture.mp3",
                "https://raw.githubusercontent.com/lichess-org/lila/master/public/sound/standard/Capture.mp3"
            )
        ),
        BEAR_OFF(
            "bear_off.mp3",
            listOf(
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/castle.mp3",
                "https://raw.githubusercontent.com/lichess-org/lila/master/public/sound/standard/GenericNotify.mp3"
            )
        ),
        BLOCKED(
            "blocked.mp3",
            listOf(
                "https://images.chesscomfiles.com/chess-themes/sounds/_MP3_/default/illegal.mp3",
                "https://raw.githubusercontent.com/lichess-org/lila/master/public/sound/standard/Error.mp3"
            )
        ),
        WIN(
            "game_win.mp3",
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
                val dir = File(appCtx.filesDir, "sonify_backgammon_real_sfx_v1").apply { mkdirs() }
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
                    .header("User-Agent", "Mozilla/5.0 (Android) OmniBeatBackgammon/1.0")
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
            pool.play(spId, volume, volume, 1, 0, rate.coerceIn(0.65f, 1.55f))
            return
        }
        if (!warmingUp && !sampleIds.containsKey(kind)) {
            warmUpAndDownload(context)
        }
        playFallbackSynth(kind, volume, rate)
    }

    private fun playFallbackSynth(kind: SoundKind, volume: Float, rate: Float) {
        Thread {
            runCatching {
                val sr = 22050
                val dur = when (kind) {
                    SoundKind.DICE_ROLL -> 0.42
                    SoundKind.DICE_BOUNCE -> 0.065
                    SoundKind.CHECKER_MOVE -> 0.085
                    SoundKind.CHECKER_HIT -> 0.13
                    SoundKind.BEAR_OFF -> 0.16
                    SoundKind.BLOCKED -> 0.18
                    SoundKind.WIN -> 0.45
                }
                val n = (sr * dur).toInt()
                val pcm = ShortArray(n)
                val rng = Random(System.nanoTime())
                for (i in 0 until n) {
                    val t = i.toDouble() / sr
                    val s = when (kind) {
                        SoundKind.DICE_ROLL -> {
                            // Crisp multi-clatter wooden dice rattle
                            val hits = doubleArrayOf(0.0, 0.055, 0.105, 0.165, 0.23, 0.30, 0.36)
                            var acc = 0.0
                            for ((k, ht) in hits.withIndex()) {
                                val dt = t - ht
                                if (dt >= 0.0 && dt < 0.05) {
                                    val freq = (820.0 + (k % 3) * 210.0) * rate
                                    val env = exp(-dt * 95.0) * (1.0 - k * 0.09)
                                    acc += (sin(2.0 * PI * freq * dt) * 0.65 + (rng.nextDouble() * 2.0 - 1.0) * 0.25) * env
                                }
                            }
                            acc * 0.85
                        }
                        SoundKind.DICE_BOUNCE -> {
                            val f = 960.0 * rate
                            (sin(2.0 * PI * f * t) * 0.62 + sin(2.0 * PI * f * 1.62 * t) * 0.30) * exp(-t * 82.0)
                        }
                        SoundKind.CHECKER_MOVE -> {
                            val f = 225.0 * rate
                            (sin(2.0 * PI * f * t) * 0.72 + sin(2.0 * PI * 540.0 * t) * 0.24 * exp(-t * 90.0)) * exp(-t * 48.0)
                        }
                        SoundKind.CHECKER_HIT -> {
                            (sin(2.0 * PI * 145.0 * t) * 0.68 + sin(2.0 * PI * 420.0 * t) * 0.36) * exp(-t * 36.0)
                        }
                        SoundKind.BEAR_OFF -> {
                            val f = if (t < 0.07) 340.0 else 520.0
                            sin(2.0 * PI * f * t) * exp(-t * 18.0) * 0.65
                        }
                        SoundKind.BLOCKED -> {
                            sin(2.0 * PI * 190.0 * t) * exp(-t * 18.0) * 0.55
                        }
                        SoundKind.WIN -> {
                            val freq = when {
                                t < 0.13 -> 523.25
                                t < 0.26 -> 659.25
                                else -> 783.99
                            }
                            sin(2.0 * PI * freq * t) * exp(-t * 7.0) * 0.58
                        }
                    }
                    pcm[i] = (s.coerceIn(-1.0, 1.0) * 18500.0 * volume).toInt().toShort()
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
// 3D PERSPECTIVE BACKGAMMON BOARD PROJECTION (EXACT INVERTIBLE HOMOGRAPHY)
// Coordinate Space:
//   u in [0.0 .. 14.6]:
//     Left quad:   [0.0 .. 6.0]   (6 points, width 1.0 each)
//     Center bar:  [6.0 .. 7.2]   (bar width 1.2)
//     Right quad:  [7.2 .. 13.2]  (6 points, width 1.0 each)
//     Bear-off:    [13.2 .. 14.6] (tray width 1.4)
//   v in [0.0 .. 10.6]:
//     Top points:    v = 0.0 -> 4.6
//     Center felt:   v = 4.6 -> 6.0  (dice landing lane!)
//     Bottom points: v = 10.6 -> 6.0
// =====================================================================

private class BackgammonBoard3DProjection(
    canvasWidth: Float,
    canvasHeight: Float,
    val tiltDeg: Float,
    val cameraD: Float = 3.85f
) {
    companion object {
        const val U_TOTAL = 14.6f
        const val V_TOTAL = 10.6f
        const val U_HALF = U_TOTAL / 2f
        const val V_HALF = V_TOTAL / 2f
    }

    private val rad = Math.toRadians(tiltDeg.toDouble())
    private val cosT = cos(rad).toFloat()
    private val sinT = sin(rad).toFloat()
    private val frontPersp = cameraD / (cameraD - sinT)
    private val backPersp = cameraD / (cameraD + sinT)

    val halfW: Float
    val halfH: Float
    val centerX: Float
    val centerY: Float

    init {
        val aspect = U_TOTAL / V_TOTAL
        val usableW = canvasWidth * 0.96f
        val maxHalfWByWidth = (usableW * 0.5f) / frontPersp
        val verticalFactor = ((cosT * backPersp) + (cosT * frontPersp) + 0.30f) / aspect
        val maxHalfWByHeight = (canvasHeight * 0.93f) / verticalFactor
        val chosenHalfW = min(maxHalfWByWidth, maxHalfWByHeight).coerceAtLeast(48f)
        halfW = chosenHalfW
        halfH = chosenHalfW / aspect
        centerX = canvasWidth * 0.5f

        val topNeed = halfH * (cosT * backPersp + 0.14f)
        val bottomNeed = halfH * (cosT * frontPersp + 0.18f)
        val totalSpan = topNeed + bottomNeed
        centerY = (canvasHeight - totalSpan) * 0.5f + topNeed
    }

    fun project(u: Float, v: Float): Offset {
        val nx = (u - U_HALF) / U_HALF
        val ny = (v - V_HALF) / V_HALF
        val y3 = ny * cosT
        val z3 = ny * sinT
        val persp = cameraD / (cameraD - z3)
        return Offset(centerX + nx * halfW * persp, centerY + y3 * halfH * persp)
    }

    fun perspectiveScaleAtV(v: Float): Float {
        val ny = (v - V_HALF) / V_HALF
        return cameraD / (cameraD - ny * sinT)
    }

    fun unitWidthAtV(v: Float): Float = (halfW / U_HALF) * perspectiveScaleAtV(v)

    fun unproject(px: Float, py: Float): Pair<Float, Float>? {
        val sy = (py - centerY) / halfH
        val denom = cosT * cameraD + sy * sinT
        if (abs(denom) < 1e-5f) return null
        val ny = (sy * cameraD) / denom
        val persp = cameraD / (cameraD - ny * sinT)
        val nx = ((px - centerX) / halfW) / persp
        val u = (nx + 1f) * U_HALF
        val v = (ny + 1f) * V_HALF
        return u to v
    }

    fun pointCenterU(pointIdx: Int): Float {
        return when (pointIdx) {
            in 12..17 -> (pointIdx - 12) + 0.5f
            in 18..23 -> 7.2f + (pointIdx - 18) + 0.5f
            in 6..11 -> (11 - pointIdx) + 0.5f
            in 0..5 -> 7.2f + (5 - pointIdx) + 0.5f
            else -> 6.6f
        }
    }

    fun pointIsTop(pointIdx: Int): Boolean = pointIdx in 12..23

    fun checkerUV(pointIdx: Int, stackIndex: Int, totalCount: Int): Pair<Float, Float> {
        val u = pointCenterU(pointIdx)
        val top = pointIsTop(pointIdx)
        val visibleSlot = stackIndex.coerceAtMost(4)
        val step = if (totalCount <= 5) 0.78f else 0.74f
        val v = if (top) (0.56f + visibleSlot * step) else (V_TOTAL - 0.56f - visibleSlot * step)
        return u to v
    }

    fun barCheckerUV(isWhite: Boolean, index: Int): Pair<Float, Float> {
        val u = 6.6f
        val clamped = index.coerceAtMost(3)
        val v = if (isWhite) (4.25f - clamped * 0.62f) else (6.35f + clamped * 0.62f)
        return u to v
    }

    fun bearOffUV(isWhite: Boolean): Pair<Float, Float> {
        return 13.9f to (if (isWhite) 8.2f else 2.4f)
    }
}

// =====================================================================
// ACTIVE ANIMATION MODELS (3D DICE ROLL + CHECKER FLIGHT)
// =====================================================================

private data class ActiveDiceRollAnim(
    val d1: Int,
    val d2: Int,
    val fromRightSide: Boolean,
    val seed: Int,
    val endU1: Float,
    val endV1: Float,
    val endU2: Float,
    val endV2: Float
)

private data class ActiveCheckerFlightAnim(
    val move: BackgammonMove,
    val isWhite: Boolean,
    val fromStackIdx: Int,
    val toStackIdx: Int
)

private sealed class BoardTapTarget {
    data class Point(val index: Int) : BoardTapTarget()
    data object Bar : BoardTapTarget()
    data object BearOff : BoardTapTarget()
    data object DiceArea : BoardTapTarget()
}

// =====================================================================
// FULL-SCREEN 3D SPRITE BACKGAMMON EXPERIENCE
// =====================================================================

@Composable
private fun ArcadeBackgammon3DScreen(
    isEn: Boolean = false,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    // Bulletproof safe-area insets (Android 15 / HyperOS)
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
    val dialogShiftedByStatusBar = topInsetDp < 4.dp
    val safeTopPad = if (dialogShiftedByStatusBar) 8.dp else (topInsetDp + 6.dp)
    val safeBottomPad = if (dialogShiftedByStatusBar) {
        sysStatusBarDp.coerceIn(28.dp, 52.dp) + maxOf(bottomInsetDp, 22.dp) + 14.dp
    } else {
        maxOf(bottomInsetDp, sysNavBarDp.coerceIn(24.dp, 48.dp)) + 12.dp
    }

    var atlas by remember { mutableStateOf<Backgammon3DSpriteAtlas?>(null) }
    val soundsDownloading by Backgammon3DRealSoundManager.isDownloading.collectAsState()

    LaunchedEffect(Unit) {
        Backgammon3DRealSoundManager.warmUpAndDownload(context)
        atlas = withContext(Dispatchers.IO) { Backgammon3DSpriteAtlas.load(context) }
    }

    var gameState by remember { mutableStateOf(BackgammonState.initial()) }
    var turnUndoStack by remember { mutableStateOf<List<BackgammonState>>(emptyList()) }
    var selectedFrom by remember { mutableStateOf<Int?>(null) }
    var hintMove by remember { mutableStateOf<BackgammonMove?>(null) }
    var statusBannerText by remember { mutableStateOf<String?>(null) }

    var vsAi by remember { mutableStateOf(true) }
    var difficulty by remember { mutableStateOf(BackgammonDifficulty.MEDIUM) }
    var cameraMode by remember { mutableStateOf(BackgammonCameraMode.TABLETOP_3D) }
    var boardTheme by remember { mutableStateOf(BackgammonBoardTheme.ROYAL_WALNUT) }
    var soundEnabled by remember { mutableStateOf(ArcadeOfflineSoundBank.enabled) }
    var aiBusy by remember { mutableStateOf(false) }
    var gameSessionId by remember { mutableIntStateOf(0) }
    var humanTurnJob by remember { mutableStateOf<Job?>(null) }

    // 3D Sprite Dice Roll Animation State
    var diceAnim by remember { mutableStateOf<ActiveDiceRollAnim?>(null) }
    val diceAnimProgress = remember { Animatable(1f) }

    // Checker Flight Animation State
    var checkerAnim by remember { mutableStateOf<ActiveCheckerFlightAnim?>(null) }
    val checkerAnimProgress = remember { Animatable(1f) }
    var hitFlashPoint by remember { mutableStateOf<Int?>(null) }
    val hitFlashAnim = remember { Animatable(1f) }

    val legalMoves = remember(gameState) {
        if (gameState.phase == BackgammonTurnPhase.MOVING) {
            ArcadeBackgammonEngine.getLegalNextMoves(gameState)
        } else emptyList()
    }
    val movableSources = remember(legalMoves) { legalMoves.map { it.from }.toSet() }
    val selectedMoves = remember(legalMoves, selectedFrom) {
        if (selectedFrom == null) emptyList() else legalMoves.filter { it.from == selectedFrom }
    }

    val isGameOver = gameState.phase == BackgammonTurnPhase.GAME_OVER || gameState.winKind != BackgammonWinKind.NONE
    val isHumanTurn = !vsAi || gameState.whiteToMove

    fun endTurnSwitchPlayer(fromState: BackgammonState) {
        turnUndoStack = emptyList()
        selectedFrom = null
        hintMove = null
        gameState = fromState.copy(
            whiteToMove = !fromState.whiteToMove,
            phase = BackgammonTurnPhase.NEED_ROLL,
            remainingDice = emptyList()
        )
    }

    suspend fun performAnimatedDiceRoll(forWhite: Boolean) {
        val d1 = Random.nextInt(1, 7)
        val d2 = Random.nextInt(1, 7)
        val diceList = if (d1 == d2) listOf(d1, d1, d1, d1) else listOf(d1, d2)

        // Pick clean non-overlapping landing spots inside the active side's board lane
        val baseU = if (forWhite) 9.4f else 2.2f
        val endU1 = baseU + Random.nextFloat() * 0.7f
        val endU2 = endU1 + 1.55f + Random.nextFloat() * 0.45f
        val endV1 = 5.15f + (Random.nextFloat() - 0.5f) * 0.65f
        val endV2 = 5.45f + (Random.nextFloat() - 0.5f) * 0.65f

        val rollSpec = ActiveDiceRollAnim(
            d1 = d1,
            d2 = d2,
            fromRightSide = forWhite,
            seed = Random.nextInt(0, 1000),
            endU1 = endU1,
            endV1 = endV1,
            endU2 = endU2,
            endV2 = endV2
        )

        selectedFrom = null
        hintMove = null
        turnUndoStack = emptyList()
        diceAnim = rollSpec
        gameState = gameState.copy(
            phase = BackgammonTurnPhase.ROLLING,
            rolledDice = d1 to d2,
            remainingDice = emptyList()
        )

        // Play initial dice rattle sound + synced bounce clacks!
        Backgammon3DRealSoundManager.play(context, Backgammon3DRealSoundManager.SoundKind.DICE_ROLL, soundEnabled, volume = 0.90f)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)

        val bounceJob = scope.launch {
            delay(360L)
            Backgammon3DRealSoundManager.play(context, Backgammon3DRealSoundManager.SoundKind.DICE_BOUNCE, soundEnabled, volume = 0.85f, rate = 1.18f)
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            delay(215L)
            Backgammon3DRealSoundManager.play(context, Backgammon3DRealSoundManager.SoundKind.DICE_BOUNCE, soundEnabled, volume = 0.55f, rate = 1.32f)
        }

        try {
            diceAnimProgress.snapTo(0f)
            diceAnimProgress.animateTo(1f, animationSpec = tween(760, easing = LinearEasing))
        } finally {
            bounceJob.cancel()
        }

        val movingState = gameState.copy(
            phase = BackgammonTurnPhase.MOVING,
            rolledDice = d1 to d2,
            remainingDice = diceList
        )
        gameState = movingState

        // Check immediately if player is blocked (no legal moves)
        val nextLegal = ArcadeBackgammonEngine.getLegalNextMoves(movingState)
        if (nextLegal.isEmpty()) {
            Backgammon3DRealSoundManager.play(context, Backgammon3DRealSoundManager.SoundKind.BLOCKED, soundEnabled)
            statusBannerText = if (isEn) "No legal moves — turn passes" else "אין מהלך חוקי — התור עובר"
            delay(1150L)
            statusBannerText = null
            endTurnSwitchPlayer(movingState)
        } else if (movingState.whiteToMove && movingState.whiteBar > 0) {
            selectedFrom = BG_BAR_FROM
        } else if (!movingState.whiteToMove && !vsAi && movingState.blackBar > 0) {
            selectedFrom = BG_BAR_FROM
        }
    }

    suspend fun performAnimatedMove(move: BackgammonMove, recordUndo: Boolean) {
        val prev = gameState
        if (recordUndo) {
            turnUndoStack = turnUndoStack + prev
        }

        val fromStackIdx = when {
            move.from == BG_BAR_FROM -> if (prev.whiteToMove) (prev.whiteBar - 1).coerceAtLeast(0) else (prev.blackBar - 1).coerceAtLeast(0)
            else -> (abs(prev.points[move.from]) - 1).coerceAtLeast(0)
        }
        val toStackIdx = when {
            move.to == BG_BEAR_OFF_TO -> 0
            move.isHit -> 0
            else -> abs(prev.points[move.to])
        }

        val nextState = ArcadeBackgammonEngine.applySingleMove(prev, move)
        selectedFrom = null
        hintMove = null
        checkerAnim = ActiveCheckerFlightAnim(move, prev.whiteToMove, fromStackIdx, toStackIdx)
        gameState = nextState

        try {
            checkerAnimProgress.snapTo(0f)
            checkerAnimProgress.animateTo(1f, animationSpec = tween(235, easing = FastOutSlowInEasing))
        } finally {
            checkerAnim = null
        }

        val sfx = when {
            nextState.winKind != BackgammonWinKind.NONE -> Backgammon3DRealSoundManager.SoundKind.WIN
            move.to == BG_BEAR_OFF_TO -> Backgammon3DRealSoundManager.SoundKind.BEAR_OFF
            move.isHit -> Backgammon3DRealSoundManager.SoundKind.CHECKER_HIT
            else -> Backgammon3DRealSoundManager.SoundKind.CHECKER_MOVE
        }
        Backgammon3DRealSoundManager.play(context, sfx, soundEnabled)
        if (move.isHit || move.to == BG_BEAR_OFF_TO || nextState.winKind != BackgammonWinKind.NONE) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        } else {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }

        if (move.isHit && move.to in 0..23) {
            scope.launch {
                hitFlashPoint = move.to
                hitFlashAnim.snapTo(0f)
                hitFlashAnim.animateTo(1f, animationSpec = tween(360))
                hitFlashPoint = null
            }
        }

        if (nextState.winKind != BackgammonWinKind.NONE) {
            return
        }

        // Check if turn is complete or remaining dice have no legal moves
        if (nextState.remainingDice.isEmpty()) {
            delay(180L)
            endTurnSwitchPlayer(nextState)
        } else {
            val furtherLegal = ArcadeBackgammonEngine.getLegalNextMoves(nextState)
            if (furtherLegal.isEmpty()) {
                Backgammon3DRealSoundManager.play(context, Backgammon3DRealSoundManager.SoundKind.BLOCKED, soundEnabled)
                statusBannerText = if (isEn) "No more moves — turn passes" else "אין עוד מהלכים — התור עובר"
                delay(900L)
                statusBannerText = null
                endTurnSwitchPlayer(nextState)
            } else if ((nextState.whiteToMove && nextState.whiteBar > 0) || (!nextState.whiteToMove && !vsAi && nextState.blackBar > 0)) {
                selectedFrom = BG_BAR_FROM
            }
        }
    }

    fun triggerHumanRoll() {
        if (isGameOver || aiBusy || humanTurnJob?.isActive == true || gameState.phase != BackgammonTurnPhase.NEED_ROLL) return
        if (vsAi && !gameState.whiteToMove) return
        humanTurnJob = scope.launch {
            performAnimatedDiceRoll(forWhite = gameState.whiteToMove)
        }
    }

    fun resetGame(newVsAi: Boolean = vsAi) {
        humanTurnJob?.cancel()
        humanTurnJob = null
        vsAi = newVsAi
        gameSessionId += 1
        gameState = BackgammonState.initial()
        turnUndoStack = emptyList()
        selectedFrom = null
        hintMove = null
        statusBannerText = null
        diceAnim = null
        checkerAnim = null
        aiBusy = false
    }

    // Automatic AI turn: keyed ONLY on turn owner, mode & session so phase transitions
    // (NEED_ROLL -> ROLLING -> MOVING) NEVER self-cancel the 3D dice roll animation!
    LaunchedEffect(gameState.whiteToMove, vsAi, gameSessionId) {
        if (!vsAi || gameState.whiteToMove || isGameOver) return@LaunchedEffect
        if (gameState.phase != BackgammonTurnPhase.NEED_ROLL) return@LaunchedEffect

        aiBusy = true
        try {
            delay(420L)
            performAnimatedDiceRoll(forWhite = false)
            if (gameState.phase != BackgammonTurnPhase.MOVING || gameState.whiteToMove || isGameOver) {
                return@LaunchedEffect
            }
            delay(360L)
            val plan = withContext(Dispatchers.Default) {
                ArcadeBackgammonEngine.findBestTurnSequence(gameState, difficulty)
            }
            for (stepMove in plan) {
                if (gameState.whiteToMove || gameState.phase != BackgammonTurnPhase.MOVING) break
                performAnimatedMove(stepMove, recordUndo = false)
                delay(240L)
            }
            // Safety catch if anything remained playable
            while (!gameState.whiteToMove && gameState.phase == BackgammonTurnPhase.MOVING) {
                val fallback = ArcadeBackgammonEngine.getLegalNextMoves(gameState).firstOrNull() ?: break
                performAnimatedMove(fallback, recordUndo = false)
                delay(220L)
            }
        } finally {
            aiBusy = false
        }
    }

    val animatedTilt by animateFloatAsState(
        targetValue = cameraMode.tiltDeg,
        animationSpec = tween(400, easing = FastOutSlowInEasing),
        label = "bgBoardTilt"
    )
    val infinitePulse = rememberInfiniteTransition(label = "bgPulse")
    val pulseVal by infinitePulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), AnimRepeatMode.Reverse),
        label = "bgPulseVal"
    )

    val whitePips = remember(gameState) { ArcadeBackgammonEngine.pipCount(gameState, true) }
    val blackPips = remember(gameState) { ArcadeBackgammonEngine.pipCount(gameState, false) }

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
                .padding(horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // --- 1. TOP HEADER BAR ---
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
                        text = if (isEn) "3D Royal Backgammon" else "שש-בש תלת-ממד",
                        color = Color(0xFFF3D592),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            soundsDownloading -> if (isEn) "Downloading backgammon sounds..." else "מוריד צלילי שש-בש אמיתיים..."
                            statusBannerText != null -> statusBannerText!!
                            else -> buildBackgammonStatusLabel(gameState, vsAi, aiBusy, isEn)
                        },
                        color = if (statusBannerText != null) Color(0xFFFFB74D) else Color(0xFFC8D0E0),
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
                                BackgammonCameraMode.TABLETOP_3D -> BackgammonCameraMode.CLASSIC_25D
                                BackgammonCameraMode.CLASSIC_25D -> BackgammonCameraMode.FLAT_2D
                                BackgammonCameraMode.FLAT_2D -> BackgammonCameraMode.TABLETOP_3D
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

            Spacer(Modifier.height(7.dp))

            // --- 2. MODE / DIFFICULTY / THEME STRIP ---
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
                        BackgammonSegmentPill(
                            selected = vsAi,
                            label = if (isEn) "vs AI" else "מול מחשב",
                            icon = Icons.Rounded.SmartToy,
                            onClick = { if (!vsAi) resetGame(newVsAi = true) },
                            modifier = Modifier.weight(1f)
                        )
                        BackgammonSegmentPill(
                            selected = !vsAi,
                            label = if (isEn) "2 Players" else "2 שחקנים",
                            icon = Icons.Rounded.People,
                            onClick = { if (vsAi) resetGame(newVsAi = false) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (vsAi) {
                    Surface(
                        onClick = {
                            difficulty = when (difficulty) {
                                BackgammonDifficulty.EASY -> BackgammonDifficulty.MEDIUM
                                BackgammonDifficulty.MEDIUM -> BackgammonDifficulty.HARD
                                BackgammonDifficulty.HARD -> BackgammonDifficulty.EASY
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
                            BackgammonBoardTheme.ROYAL_WALNUT -> BackgammonBoardTheme.EMERALD_FELT
                            BackgammonBoardTheme.EMERALD_FELT -> BackgammonBoardTheme.MIDNIGHT_SLATE
                            BackgammonBoardTheme.MIDNIGHT_SLATE -> BackgammonBoardTheme.ROYAL_WALNUT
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

            // --- 3. COHESIVE CENTER STAGE (PLAYER BARS + 3D BOARD + FLOATING DICE ROLL TRIGGER) ---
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
                val idealBoardH = (maxWidth * 0.90f).coerceAtMost(maxBoardH)

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    // TOP PLAYER (Black / AI)
                    BackgammonPlayerHudRow(
                        title = if (vsAi) (if (isEn) "AI (${difficulty.labelEn})" else "בינה מלאכותית (${difficulty.labelHe})")
                        else (if (isEn) "Black" else "שחור"),
                        isWhitePlayer = false,
                        isActiveTurn = !isGameOver && !gameState.whiteToMove,
                        pipCount = blackPips,
                        borneOff = gameState.blackOff,
                        onBar = gameState.blackBar,
                        isEn = isEn,
                        modifier = Modifier.fillMaxWidth().height(playerBarHeight)
                    )

                    // 3D INTERACTIVE BACKGAMMON BOARD
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(idealBoardH),
                        contentAlignment = Alignment.Center
                    ) {
                        Backgammon3DInteractiveBoard(
                            state = gameState,
                            atlas = atlas,
                            boardTheme = boardTheme,
                            tiltDeg = animatedTilt,
                            selectedFrom = selectedFrom,
                            movableSources = if (isHumanTurn && !aiBusy && gameState.phase == BackgammonTurnPhase.MOVING) movableSources else emptySet(),
                            selectedMoves = selectedMoves,
                            hintMove = hintMove,
                            diceAnim = diceAnim,
                            diceAnimProgress = diceAnimProgress.value,
                            checkerAnim = checkerAnim,
                            checkerAnimProgress = checkerAnimProgress.value,
                            hitFlashPoint = hitFlashPoint,
                            hitFlashProgress = hitFlashAnim.value,
                            pulse = pulseVal,
                            onBoardTapped = { target ->
                                if (isGameOver || aiBusy || !isHumanTurn) return@Backgammon3DInteractiveBoard
                                if (gameState.phase == BackgammonTurnPhase.NEED_ROLL) {
                                    triggerHumanRoll()
                                    return@Backgammon3DInteractiveBoard
                                }
                                if (gameState.phase != BackgammonTurnPhase.MOVING || checkerAnim != null || humanTurnJob?.isActive == true) return@Backgammon3DInteractiveBoard

                                when (target) {
                                    is BoardTapTarget.BearOff -> {
                                        val bearMove = selectedMoves.firstOrNull { it.to == BG_BEAR_OFF_TO }
                                            ?: legalMoves.firstOrNull { it.to == BG_BEAR_OFF_TO }
                                        if (bearMove != null) {
                                            humanTurnJob = scope.launch { performAnimatedMove(bearMove, recordUndo = true) }
                                        }
                                    }
                                    is BoardTapTarget.Bar -> {
                                        if (BG_BAR_FROM in movableSources) {
                                            val barMoves = legalMoves.filter { it.from == BG_BAR_FROM }
                                            if (selectedFrom == BG_BAR_FROM && barMoves.size == 1) {
                                                humanTurnJob = scope.launch { performAnimatedMove(barMoves.first(), recordUndo = true) }
                                            } else {
                                                selectedFrom = BG_BAR_FROM
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                    }
                                    is BoardTapTarget.Point -> {
                                        val pt = target.index
                                        // 1) If user tapped a valid destination for the currently selected piece -> move!
                                        val destMove = selectedMoves.firstOrNull { it.to == pt }
                                        if (destMove != null) {
                                            humanTurnJob = scope.launch { performAnimatedMove(destMove, recordUndo = true) }
                                            return@Backgammon3DInteractiveBoard
                                        }
                                        // 2) If user double-tapped the same movable source -> quick-play its best/highest die move!
                                        if (selectedFrom == pt && selectedMoves.isNotEmpty()) {
                                            val quick = selectedMoves.maxByOrNull { it.die } ?: selectedMoves.first()
                                            humanTurnJob = scope.launch { performAnimatedMove(quick, recordUndo = true) }
                                            return@Backgammon3DInteractiveBoard
                                        }
                                        // 3) Otherwise select this point if it has legal moves
                                        if (pt in movableSources) {
                                            selectedFrom = pt
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        } else {
                                            selectedFrom = null
                                        }
                                    }
                                    is BoardTapTarget.DiceArea -> {
                                        selectedFrom = null
                                    }
                                }
                            }
                        )

                        // Sleek center "Roll Dice" floating trigger when waiting for human roll
                        androidx.compose.animation.AnimatedVisibility(
                            visible = !isGameOver && isHumanTurn && !aiBusy && gameState.phase == BackgammonTurnPhase.NEED_ROLL,
                            enter = fadeIn(),
                            exit = fadeOut()
                        ) {
                            Surface(
                                onClick = { triggerHumanRoll() },
                                shape = RoundedCornerShape(22.dp),
                                color = Color(0xF01C1610),
                                border = BorderStroke(1.6.dp, Color(0xFFF3D592)),
                                shadowElevation = 14.dp
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    val previewDie = atlas?.diceFaces?.getOrNull(4)
                                    if (previewDie != null) {
                                        Image(
                                            bitmap = previewDie.bitmap,
                                            contentDescription = null,
                                            modifier = Modifier.size(28.dp),
                                            contentScale = ContentScale.Fit
                                        )
                                    } else {
                                        Icon(Icons.Rounded.Casino, contentDescription = null, tint = Color(0xFFF3D592), modifier = Modifier.size(22.dp))
                                    }
                                    Text(
                                        text = if (isEn) "Roll Dice" else "זרוק קוביות",
                                        color = Color(0xFFFFF4D2),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }

                    // BOTTOM PLAYER (White / You)
                    BackgammonPlayerHudRow(
                        title = if (vsAi) (if (isEn) "You (White)" else "אתה (לבן)") else (if (isEn) "White" else "לבן"),
                        isWhitePlayer = true,
                        isActiveTurn = !isGameOver && gameState.whiteToMove,
                        pipCount = whitePips,
                        borneOff = gameState.whiteOff,
                        onBar = gameState.whiteBar,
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
                color = Color(0xFF1C1927),
                border = BorderStroke(1.dp, Color(0x44E5BE72))
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BackgammonDockButton(
                        icon = Icons.Rounded.Undo,
                        label = if (isEn) "Undo" else "בטל",
                        enabled = turnUndoStack.isNotEmpty() && !aiBusy && gameState.phase == BackgammonTurnPhase.MOVING,
                        onClick = {
                            if (turnUndoStack.isNotEmpty()) {
                                gameState = turnUndoStack.last()
                                turnUndoStack = turnUndoStack.dropLast(1)
                                selectedFrom = null
                                hintMove = null
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    BackgammonDockButton(
                        icon = Icons.Rounded.Lightbulb,
                        label = if (isEn) "Hint" else "רמז",
                        enabled = !isGameOver && !aiBusy && isHumanTurn && gameState.phase == BackgammonTurnPhase.MOVING,
                        onClick = {
                            scope.launch {
                                val bestSeq = withContext(Dispatchers.Default) {
                                    ArcadeBackgammonEngine.findBestTurnSequence(gameState, BackgammonDifficulty.HARD)
                                }
                                val bestFirst = bestSeq.firstOrNull()
                                hintMove = bestFirst
                                selectedFrom = bestFirst?.from
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    BackgammonDockButton(
                        icon = Icons.Rounded.Casino,
                        label = if (isEn) "Roll" else "זרוק",
                        enabled = !isGameOver && !aiBusy && isHumanTurn && gameState.phase == BackgammonTurnPhase.NEED_ROLL,
                        highlight = !isGameOver && !aiBusy && isHumanTurn && gameState.phase == BackgammonTurnPhase.NEED_ROLL,
                        onClick = { triggerHumanRoll() },
                        modifier = Modifier.weight(1f)
                    )
                    BackgammonDockButton(
                        icon = Icons.Rounded.Refresh,
                        label = if (isEn) "New" else "חדש",
                        enabled = true,
                        onClick = { resetGame(newVsAi = vsAi) },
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
                color = Color(0xF2171420),
                border = BorderStroke(1.5.dp, Color(0xFFE5BE72)),
                shadowElevation = 18.dp,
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
                        text = buildBackgammonStatusLabel(gameState, vsAi, false, isEn),
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { resetGame(newVsAi = vsAi) },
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
// 3D INTERACTIVE BACKGAMMON CANVAS (BOARD + CHECKERS + 3D SPRITE DICE!)
// =====================================================================

@Composable
private fun Backgammon3DInteractiveBoard(
    state: BackgammonState,
    atlas: Backgammon3DSpriteAtlas?,
    boardTheme: BackgammonBoardTheme,
    tiltDeg: Float,
    selectedFrom: Int?,
    movableSources: Set<Int>,
    selectedMoves: List<BackgammonMove>,
    hintMove: BackgammonMove?,
    diceAnim: ActiveDiceRollAnim?,
    diceAnimProgress: Float,
    checkerAnim: ActiveCheckerFlightAnim?,
    checkerAnimProgress: Float,
    hitFlashPoint: Int?,
    hitFlashProgress: Float,
    pulse: Float,
    onBoardTapped: (BoardTapTarget) -> Unit
) {
    val destMap = remember(selectedMoves) { selectedMoves.associateBy { it.to } }
    val countPaint = remember {
        AndroidPaint().apply {
            isAntiAlias = true
            typeface = Typeface.DEFAULT_BOLD
            textAlign = AndroidPaint.Align.CENTER
        }
    }
    var latestProj by remember { mutableStateOf<BackgammonBoard3DProjection?>(null) }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(state, tiltDeg, selectedFrom, movableSources, selectedMoves) {
                detectTapGestures { offset ->
                    val proj = latestProj ?: return@detectTapGestures
                    val uv = proj.unproject(offset.x, offset.y) ?: return@detectTapGestures
                    val u = uv.first
                    val v = uv.second
                    if (u < -0.4f || u > BackgammonBoard3DProjection.U_TOTAL + 0.4f ||
                        v < -0.4f || v > BackgammonBoard3DProjection.V_TOTAL + 0.4f
                    ) return@detectTapGestures

                    // Bear-off tray on the right
                    if (u >= 13.15f) {
                        onBoardTapped(BoardTapTarget.BearOff)
                        return@detectTapGestures
                    }
                    // Center bar
                    if (u in 5.95f..7.25f) {
                        onBoardTapped(BoardTapTarget.Bar)
                        return@detectTapGestures
                    }
                    val isTop = v < (BackgammonBoard3DProjection.V_TOTAL * 0.5f)
                    val ptIdx = if (u < 6.0f) {
                        val col = u.toInt().coerceIn(0, 5)
                        if (isTop) 12 + col else 11 - col
                    } else {
                        val col = (u - 7.2f).toInt().coerceIn(0, 5)
                        if (isTop) 18 + col else 5 - col
                    }
                    onBoardTapped(BoardTapTarget.Point(ptIdx))
                }
            }
    ) {
        val proj = BackgammonBoard3DProjection(size.width, size.height, tiltDeg)
        latestProj = proj

        val uMax = BackgammonBoard3DProjection.U_TOTAL
        val vMax = BackgammonBoard3DProjection.V_TOTAL
        val framePad = 0.48f
        val slabDepth = (proj.halfH * 0.16f) * (0.35f + 0.65f * (tiltDeg / 25f))

        val fTL = proj.project(-framePad, -framePad)
        val fTR = proj.project(uMax + framePad, -framePad)
        val fBR = proj.project(uMax + framePad, vMax + framePad)
        val fBL = proj.project(-framePad, vMax + framePad)

        // 1. Soft Tabletop Shadow
        val shadowPath = Path().apply {
            moveTo(fBL.x - 10f, fBL.y + slabDepth + 6f)
            lineTo(fBR.x + 10f, fBR.y + slabDepth + 6f)
            lineTo(fBR.x + 22f, fBR.y + slabDepth + 24f)
            lineTo(fBL.x - 22f, fBL.y + slabDepth + 24f)
            close()
        }
        drawPath(shadowPath, color = Color(0x68000000))

        // 2. 3D Wooden Front Thickness Slab + Metallic Gold Bevel
        val frontSlab = Path().apply {
            moveTo(fBL.x, fBL.y); lineTo(fBR.x, fBR.y)
            lineTo(fBR.x, fBR.y + slabDepth); lineTo(fBL.x, fBL.y + slabDepth); close()
        }
        drawPath(
            frontSlab,
            brush = Brush.verticalGradient(listOf(boardTheme.frameFront, boardTheme.frameBottom), fBL.y, fBL.y + slabDepth)
        )
        drawLine(
            color = boardTheme.trimGold.copy(alpha = 0.65f),
            start = Offset(fBL.x + 4f, fBL.y + slabDepth * 0.25f),
            end = Offset(fBR.x - 4f, fBR.y + slabDepth * 0.25f),
            strokeWidth = 2.2f
        )

        // 3. Outer Wooden Case Frame
        val framePath = Path().apply {
            moveTo(fTL.x, fTL.y); lineTo(fTR.x, fTR.y); lineTo(fBR.x, fBR.y); lineTo(fBL.x, fBL.y); close()
        }
        drawPath(
            framePath,
            brush = Brush.verticalGradient(listOf(boardTheme.frameTop, boardTheme.frameFront), fTL.y, fBL.y)
        )
        drawPath(framePath, color = boardTheme.trimGold.copy(alpha = 0.60f), style = Stroke(width = 2.2f))

        // 4. Inner Playing Fields (Left Quad 0..6, Right Quad 7.2..13.2)
        fun drawQuad(u0: Float, u1: Float, v0: Float, v1: Float, topCol: Color, botCol: Color) {
            val q0 = proj.project(u0, v0); val q1 = proj.project(u1, v0)
            val q2 = proj.project(u1, v1); val q3 = proj.project(u0, v1)
            val p = Path().apply { moveTo(q0.x, q0.y); lineTo(q1.x, q1.y); lineTo(q2.x, q2.y); lineTo(q3.x, q3.y); close() }
            drawPath(p, brush = Brush.verticalGradient(listOf(topCol, botCol), q0.y, q3.y))
            drawPath(p, color = boardTheme.trimGold.copy(alpha = 0.42f), style = Stroke(width = 1.5f))
        }
        drawQuad(0f, 6f, 0f, vMax, boardTheme.feltTop, boardTheme.feltBottom)
        drawQuad(7.2f, 13.2f, 0f, vMax, boardTheme.feltTop, boardTheme.feltBottom)

        // Center Wooden Bar + Brass Hinges
        drawQuad(6f, 7.2f, 0f, vMax, boardTheme.barColor, boardTheme.frameBottom)
        val barLineTop = proj.project(6.6f, 0f)
        val barLineBot = proj.project(6.6f, vMax)
        drawLine(boardTheme.trimGold.copy(alpha = 0.35f), barLineTop, barLineBot, strokeWidth = 1.6f)
        for (hingeV in floatArrayOf(1.6f, vMax - 1.6f)) {
            val h0 = proj.project(6.35f, hingeV - 0.32f)
            val h1 = proj.project(6.85f, hingeV - 0.32f)
            val h2 = proj.project(6.85f, hingeV + 0.32f)
            val h3 = proj.project(6.35f, hingeV + 0.32f)
            val hp = Path().apply { moveTo(h0.x, h0.y); lineTo(h1.x, h1.y); lineTo(h2.x, h2.y); lineTo(h3.x, h3.y); close() }
            drawPath(hp, brush = Brush.horizontalGradient(listOf(Color(0xFF9E7B34), Color(0xFFF3D592), Color(0xFF8C6826)), h0.x, h1.x))
        }

        // Right-side Bear-off Tray (Top half = Black, Bottom half = White)
        drawQuad(13.38f, uMax, 0.08f, vMax * 0.47f, Color(0xFF17110C), Color(0xFF241B14))
        drawQuad(13.38f, uMax, vMax * 0.53f, vMax - 0.08f, Color(0xFF17110C), Color(0xFF241B14))

        // Highlight Bear-Off Tray if bearing off is a legal destination for selected stone!
        val canBearOffNow = destMap.containsKey(BG_BEAR_OFF_TO)
        if (canBearOffNow) {
            val v0 = if (state.whiteToMove) vMax * 0.53f else 0.08f
            val v1 = if (state.whiteToMove) vMax - 0.08f else vMax * 0.47f
            val b0 = proj.project(13.38f, v0); val b1 = proj.project(uMax, v0)
            val b2 = proj.project(uMax, v1); val b3 = proj.project(13.38f, v1)
            val bp = Path().apply { moveTo(b0.x, b0.y); lineTo(b1.x, b1.y); lineTo(b2.x, b2.y); lineTo(b3.x, b3.y); close() }
            drawPath(bp, color = Color(0xFFF3D592).copy(alpha = 0.24f + 0.22f * pulse))
            drawPath(bp, color = Color(0xFFFFE599), style = Stroke(width = 3f))
        }

        // Draw Borne-Off Stacked Side-Edge Chips inside the trays
        drawBearOffStack(proj, count = state.blackOff, isWhite = false, vStart = 0.26f, vEnd = vMax * 0.45f)
        drawBearOffStack(proj, count = state.whiteOff, isWhite = true, vStart = vMax - 0.26f, vEnd = vMax * 0.55f)

        // 5. Draw 24 Alternating Inlaid Triangular Points + Selection / Legal Target Glows
        for (pt in 0..23) {
            val isTop = proj.pointIsTop(pt)
            val uCenter = proj.pointCenterU(pt)
            val uLeft = uCenter - 0.48f
            val uRight = uCenter + 0.48f
            val vBase = if (isTop) 0.02f else vMax - 0.02f
            val vTip = if (isTop) 4.35f else vMax - 4.35f

            val pL = proj.project(uLeft, vBase)
            val pR = proj.project(uRight, vBase)
            val pTip = proj.project(uCenter, vTip)
            val tri = Path().apply { moveTo(pL.x, pL.y); lineTo(pR.x, pR.y); lineTo(pTip.x, pTip.y); close() }

            val baseTriCol = if (pt % 2 == 0) boardTheme.pointDark else boardTheme.pointLight
            drawPath(tri, color = baseTriCol)
            drawPath(tri, color = Color.Black.copy(alpha = 0.25f), style = Stroke(width = 1.2f))

            if (pt == selectedFrom) {
                drawPath(tri, color = Color(0x78F5C451))
                drawPath(tri, color = Color(0xFFFFE599), style = Stroke(width = 2.8f))
            } else if (pt in movableSources && selectedFrom == null) {
                drawPath(tri, color = Color(0xFFF3D592).copy(alpha = 0.16f + 0.16f * pulse))
            }

            // Target destination glow & golden orb
            val destMove = destMap[pt]
            if (destMove != null) {
                val glowColor = if (destMove.isHit) Color(0xFFEF4444) else Color(0xFF34D399)
                drawPath(tri, color = glowColor.copy(alpha = 0.34f + 0.22f * pulse))
                drawPath(tri, color = glowColor.copy(alpha = 0.90f), style = Stroke(width = 2.6f))

                val tipOrb = proj.project(uCenter, if (isTop) 4.10f else vMax - 4.10f)
                val sw = proj.unitWidthAtV(if (isTop) 4.10f else vMax - 4.10f)
                drawCircle(color = Color(0xDD111319), radius = sw * 0.28f, center = tipOrb)
                drawCircle(color = glowColor, radius = sw * 0.24f, center = tipOrb)
                countPaint.color = android.graphics.Color.WHITE
                countPaint.textSize = (sw * 0.30f).coerceIn(16f, 28f)
                drawContext.canvas.nativeCanvas.drawText(
                    destMove.die.toString(),
                    tipOrb.x,
                    tipOrb.y + countPaint.textSize * 0.35f,
                    countPaint
                )
            }
        }

        // Hint arrow
        if (hintMove != null) {
            val startUV = if (hintMove.from == BG_BAR_FROM) proj.barCheckerUV(state.whiteToMove, 0)
            else proj.checkerUV(hintMove.from, 0, 1)
            val endUV = if (hintMove.to == BG_BEAR_OFF_TO) proj.bearOffUV(state.whiteToMove)
            else proj.checkerUV(hintMove.to, 0, 1)
            val sPt = proj.project(startUV.first, startUV.second)
            val ePt = proj.project(endUV.first, endUV.second)
            drawLine(Color(0xDD38BDF8), sPt, ePt, strokeWidth = 8f, cap = StrokeCap.Round)
            drawCircle(Color(0xFF7DD3FC), radius = 10f, center = ePt)
        }

        // Hit blot golden explosion ring
        if (hitFlashPoint != null && hitFlashProgress < 1f) {
            val uv = proj.checkerUV(hitFlashPoint, 0, 1)
            val c = proj.project(uv.first, uv.second)
            val sw = proj.unitWidthAtV(uv.second)
            drawCircle(
                color = Color(0xFFFBBF24).copy(alpha = (1f - hitFlashProgress) * 0.9f),
                radius = sw * (0.35f + 0.75f * hitFlashProgress),
                center = c,
                style = Stroke(width = 5f * (1f - hitFlashProgress))
            )
        }

        // 6. Draw All Standing 3D Marble Checkers (Top row back-to-front, then Bar, then Bottom row!)
        val hideDestPt = if (checkerAnim != null && checkerAnim.move.to in 0..23) checkerAnim.move.to else -1

        // Top points (12..23)
        for (pt in 12..23) {
            val raw = state.points[pt]
            if (raw == 0) continue
            val isWhite = raw > 0
            val count = abs(raw)
            val drawCount = if (pt == hideDestPt) (count - 1).coerceAtLeast(0) else count
            val visibleCount = drawCount.coerceAtMost(5)
            for (slot in 0 until visibleCount) {
                val (u, v) = proj.checkerUV(pt, slot, drawCount)
                val isTopSelected = (pt == selectedFrom && slot == visibleCount - 1)
                val liftPx = if (isTopSelected) proj.unitWidthAtV(v) * (0.20f + 0.06f * pulse) else 0f
                drawBackgammon3DChecker(proj, u, v, isWhite, atlas, liftPx, isTopSelected)
            }
            if (drawCount > 5) {
                val (u, v) = proj.checkerUV(pt, 4, drawCount)
                drawStackBadge(proj, u, v, drawCount, countPaint)
            }
        }

        // Center Bar Checkers
        for (i in 0 until state.whiteBar.coerceAtMost(4)) {
            val (u, v) = proj.barCheckerUV(true, i)
            val isSel = (selectedFrom == BG_BAR_FROM && state.whiteToMove && i == state.whiteBar.coerceAtMost(4) - 1)
            val liftPx = if (isSel) proj.unitWidthAtV(v) * (0.20f + 0.06f * pulse) else 0f
            drawBackgammon3DChecker(proj, u, v, true, atlas, liftPx, isSel)
        }
        if (state.whiteBar > 1) {
            val (u, v) = proj.barCheckerUV(true, (state.whiteBar - 1).coerceAtMost(3))
            drawStackBadge(proj, u, v, state.whiteBar, countPaint)
        }
        for (i in 0 until state.blackBar.coerceAtMost(4)) {
            val (u, v) = proj.barCheckerUV(false, i)
            val isSel = (selectedFrom == BG_BAR_FROM && !state.whiteToMove && i == state.blackBar.coerceAtMost(4) - 1)
            val liftPx = if (isSel) proj.unitWidthAtV(v) * (0.20f + 0.06f * pulse) else 0f
            drawBackgammon3DChecker(proj, u, v, false, atlas, liftPx, isSel)
        }
        if (state.blackBar > 1) {
            val (u, v) = proj.barCheckerUV(false, (state.blackBar - 1).coerceAtMost(3))
            drawStackBadge(proj, u, v, state.blackBar, countPaint)
        }

        // Bottom points (0..11) — draw from tip toward bottom edge for proper 3D overlap!
        for (pt in 0..11) {
            val raw = state.points[pt]
            if (raw == 0) continue
            val isWhite = raw > 0
            val count = abs(raw)
            val drawCount = if (pt == hideDestPt) (count - 1).coerceAtLeast(0) else count
            val visibleCount = drawCount.coerceAtMost(5)
            for (slot in (visibleCount - 1) downTo 0) {
                val (u, v) = proj.checkerUV(pt, slot, drawCount)
                val isTopSelected = (pt == selectedFrom && slot == visibleCount - 1)
                val liftPx = if (isTopSelected) proj.unitWidthAtV(v) * (0.20f + 0.06f * pulse) else 0f
                drawBackgammon3DChecker(proj, u, v, isWhite, atlas, liftPx, isTopSelected)
            }
            if (drawCount > 5) {
                val (u, v) = proj.checkerUV(pt, 4, drawCount)
                drawStackBadge(proj, u, v, drawCount, countPaint)
            }
        }

        // 7. DRAW 3D SPRITE DICE ON BOARD (WITH REALISTIC MULTI-BOUNCE TUMBLING SPRITE ANIMATION!)
        if (diceAnim != null && state.rolledDice != null &&
            (state.phase == BackgammonTurnPhase.ROLLING || state.phase == BackgammonTurnPhase.MOVING)
        ) {
            draw3DSpriteDicePair(
                proj = proj,
                roll = diceAnim,
                progress = diceAnimProgress,
                remainingDice = state.remainingDice,
                isRolling = (state.phase == BackgammonTurnPhase.ROLLING),
                atlas = atlas,
                countPaint = countPaint
            )
        }

        // 8. Draw Flying Checker Animation on Top of Everything!
        if (checkerAnim != null) {
            val m = checkerAnim.move
            val startUV = if (m.from == BG_BAR_FROM) proj.barCheckerUV(checkerAnim.isWhite, checkerAnim.fromStackIdx)
            else proj.checkerUV(m.from, checkerAnim.fromStackIdx, checkerAnim.fromStackIdx + 1)
            val endUV = if (m.to == BG_BEAR_OFF_TO) proj.bearOffUV(checkerAnim.isWhite)
            else proj.checkerUV(m.to, checkerAnim.toStackIdx, checkerAnim.toStackIdx + 1)

            val curU = startUV.first + (endUV.first - startUV.first) * checkerAnimProgress
            val curV = startUV.second + (endUV.second - startUV.second) * checkerAnimProgress
            val liftPx = sin(checkerAnimProgress * PI).toFloat() * proj.unitWidthAtV(curV) * 1.15f
            drawBackgammon3DChecker(proj, curU, curV, checkerAnim.isWhite, atlas, liftPx, isSelected = false)
        }
    }
}

private fun DrawScope.drawBearOffStack(
    proj: BackgammonBoard3DProjection,
    count: Int,
    isWhite: Boolean,
    vStart: Float,
    vEnd: Float
) {
    if (count <= 0) return
    val step = (vEnd - vStart) / 15.5f
    val chipFill = if (isWhite) Color(0xFFF2E6CE) else Color(0xFF20242E)
    val chipRim = Color(0xFFD9B25E)
    for (i in 0 until count.coerceAtMost(15)) {
        val v0 = vStart + i * step
        val v1 = v0 + step * 0.72f
        val p0 = proj.project(13.52f, v0); val p1 = proj.project(14.46f, v0)
        val p2 = proj.project(14.46f, v1); val p3 = proj.project(13.52f, v1)
        val path = Path().apply { moveTo(p0.x, p0.y); lineTo(p1.x, p1.y); lineTo(p2.x, p2.y); lineTo(p3.x, p3.y); close() }
        drawPath(path, color = chipFill)
        drawPath(path, color = chipRim.copy(alpha = 0.75f), style = Stroke(width = 1.1f))
    }
}

private fun DrawScope.drawBackgammon3DChecker(
    proj: BackgammonBoard3DProjection,
    u: Float,
    v: Float,
    isWhite: Boolean,
    atlas: Backgammon3DSpriteAtlas?,
    liftPx: Float,
    isSelected: Boolean
) {
    val base = proj.project(u, v)
    val uw = proj.unitWidthAtV(v)
    val liftFactor = (liftPx / max(1f, uw)).coerceIn(0f, 1.4f)
    val shadowScale = (1f - liftFactor * 0.18f).coerceIn(0.65f, 1f)
    val shadowAlpha = (1f - liftFactor * 0.42f).coerceIn(0.25f, 1f)

    // Cast & AO Shadow
    val shW = uw * 0.96f * shadowScale
    val shH = uw * 0.62f * shadowScale
    drawOval(
        color = Color.Black.copy(alpha = 0.42f * shadowAlpha),
        topLeft = Offset(base.x - shW * 0.46f + liftPx * 0.16f, base.y - shH * 0.42f + liftPx * 0.10f),
        size = Size(shW, shH)
    )

    if (isSelected) {
        drawOval(
            color = Color(0xEEFFE082),
            topLeft = Offset(base.x - uw * 0.52f, base.y - uw * 0.36f),
            size = Size(uw * 1.04f, uw * 0.74f),
            style = Stroke(width = 2.8f)
        )
    }

    val slice = if (isWhite) atlas?.whiteChecker else atlas?.blackChecker
    if (slice != null) {
        val drawW = uw * 0.94f
        val drawH = drawW / max(0.55f, slice.aspectRatio)
        val left = (base.x - drawW * 0.5f).roundToInt()
        val top = (base.y - drawH * 0.54f - liftPx).roundToInt()
        drawImage(
            image = slice.bitmap,
            dstOffset = IntOffset(left, top),
            dstSize = IntSize(drawW.roundToInt().coerceAtLeast(1), drawH.roundToInt().coerceAtLeast(1))
        )
    } else {
        // Fallback sculpted 3D marble checker disc
        val rx = uw * 0.44f
        val ry = rx * 0.72f
        val cy = base.y - liftPx
        drawOval(Color(0xFFD4AF37), Offset(base.x - rx, cy - ry * 0.45f), Size(rx * 2f, ry * 1.15f))
        drawOval(
            color = if (isWhite) Color(0xFFD8CCB4) else Color(0xFF1A1E26),
            topLeft = Offset(base.x - rx, cy - ry * 0.65f),
            size = Size(rx * 2f, ry * 1.15f)
        )
        drawOval(
            brush = Brush.radialGradient(
                colors = if (isWhite) listOf(Color(0xFFFFFDF8), Color(0xFFD5C7AE))
                else listOf(Color(0xFF474C58), Color(0xFF111319)),
                center = Offset(base.x - rx * 0.25f, cy - ry * 0.75f),
                radius = rx * 1.3f
            ),
            topLeft = Offset(base.x - rx * 0.95f, cy - ry * 0.96f),
            size = Size(rx * 1.90f, ry * 1.06f)
        )
        drawOval(
            color = Color(0xFFD4AF37),
            topLeft = Offset(base.x - rx * 0.58f, cy - ry * 0.76f),
            size = Size(rx * 1.16f, ry * 0.64f),
            style = Stroke(width = 1.5f)
        )
    }
}

private fun DrawScope.drawStackBadge(
    proj: BackgammonBoard3DProjection,
    u: Float,
    v: Float,
    count: Int,
    paint: AndroidPaint
) {
    val c = proj.project(u, v)
    val uw = proj.unitWidthAtV(v)
    val r = (uw * 0.26f).coerceIn(11f, 22f)
    drawCircle(Color(0xE6141118), r, c)
    drawCircle(Color(0xFFF3D592), r, c, style = Stroke(width = 1.8f))
    paint.color = android.graphics.Color.rgb(255, 240, 198)
    paint.textSize = r * 1.25f
    drawContext.canvas.nativeCanvas.drawText(count.toString(), c.x, c.y + paint.textSize * 0.35f, paint)
}

private fun DrawScope.draw3DSpriteDicePair(
    proj: BackgammonBoard3DProjection,
    roll: ActiveDiceRollAnim,
    progress: Float,
    remainingDice: List<Int>,
    isRolling: Boolean,
    atlas: Backgammon3DSpriteAtlas?,
    countPaint: AndroidPaint
) {
    val isDouble = roll.d1 == roll.d2
    val d1Remaining: Boolean
    val d2Remaining: Boolean
    if (isRolling) {
        d1Remaining = true
        d2Remaining = true
    } else if (isDouble) {
        d1Remaining = remainingDice.isNotEmpty()
        d2Remaining = remainingDice.size >= 2
    } else {
        d1Remaining = roll.d1 in remainingDice
        d2Remaining = roll.d2 in remainingDice
    }

    val startU1 = if (roll.fromRightSide) 13.8f else -0.6f
    val startU2 = if (roll.fromRightSide) 14.3f else -1.1f
    val startV1 = 6.2f
    val startV2 = 4.6f

    drawSingleAnimated3DDie(
        proj = proj,
        dieValue = roll.d1,
        startU = startU1, startV = startV1,
        endU = roll.endU1, endV = roll.endV1,
        tRaw = progress,
        dieSeed = roll.seed,
        isRolling = isRolling,
        isActive = d1Remaining,
        atlas = atlas
    )
    drawSingleAnimated3DDie(
        proj = proj,
        dieValue = roll.d2,
        startU = startU2, startV = startV2,
        endU = roll.endU2, endV = roll.endV2,
        tRaw = (progress * 1.06f - 0.06f).coerceIn(0f, 1f),
        dieSeed = roll.seed + 37,
        isRolling = isRolling,
        isActive = d2Remaining,
        atlas = atlas
    )

    // On doubles, show remaining uses badge (x4, x3, x2, x1) right beneath the dice pair
    if (!isRolling && isDouble && remainingDice.isNotEmpty()) {
        val midPos = proj.project((roll.endU1 + roll.endU2) * 0.5f, max(roll.endV1, roll.endV2) + 0.95f)
        val pillW = proj.unitWidthAtV(5.5f) * 1.55f
        val pillH = pillW * 0.44f
        drawRoundRect(
            color = Color(0xE618130E),
            topLeft = Offset(midPos.x - pillW * 0.5f, midPos.y - pillH * 0.5f),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(pillH * 0.5f, pillH * 0.5f)
        )
        drawRoundRect(
            color = Color(0xFFF3D592),
            topLeft = Offset(midPos.x - pillW * 0.5f, midPos.y - pillH * 0.5f),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(pillH * 0.5f, pillH * 0.5f),
            style = Stroke(width = 1.8f)
        )
        countPaint.color = android.graphics.Color.rgb(255, 232, 168)
        countPaint.textSize = (pillH * 0.62f).coerceIn(16f, 28f)
        drawContext.canvas.nativeCanvas.drawText(
            "×${remainingDice.size}",
            midPos.x,
            midPos.y + countPaint.textSize * 0.34f,
            countPaint
        )
    }
}

private fun DrawScope.drawSingleAnimated3DDie(
    proj: BackgammonBoard3DProjection,
    dieValue: Int,
    startU: Float,
    startV: Float,
    endU: Float,
    endV: Float,
    tRaw: Float,
    dieSeed: Int,
    isRolling: Boolean,
    isActive: Boolean,
    atlas: Backgammon3DSpriteAtlas?
) {
    val t = tRaw.coerceIn(0f, 1f)
    // Smooth cubic ease-out for horizontal travel across the wooden board
    val travel = 1f - (1f - t) * (1f - t) * (1f - t)
    val curU = startU + (endU - startU) * travel
    val curV = startV + (endV - startV) * travel + sin(t * PI).toFloat() * 0.35f * (if (dieSeed % 2 == 0) 1f else -1f)

    // Realistic 3-arc gravity bounce height curve!
    val bounceHeight = when {
        !isRolling || t >= 0.96f -> 0f
        t < 0.48f -> sin((t / 0.48f) * PI).toFloat() * 1.00f
        t < 0.76f -> sin(((t - 0.48f) / 0.28f) * PI).toFloat() * 0.44f
        else -> sin(((t - 0.76f) / 0.20f) * PI).toFloat() * 0.14f
    }

    val groundPos = proj.project(curU, curV)
    val uw = proj.unitWidthAtV(curV)
    val liftPx = bounceHeight * uw * 1.75f
    val heightScale = 1f + bounceHeight * 0.24f
    val dieSize = uw * 1.24f * heightScale
    val alpha = if (isRolling || isActive) 1f else 0.38f

    // 1. Dynamic Cast Shadow (shrinks, softens & offsets as die arcs high in the air!)
    val shScale = (1f - bounceHeight * 0.30f).coerceIn(0.55f, 1f)
    val shAlpha = (0.48f - bounceHeight * 0.24f).coerceIn(0.14f, 0.50f) * alpha
    val shW = dieSize * 0.86f * shScale
    val shH = dieSize * 0.48f * shScale
    drawOval(
        color = Color.Black.copy(alpha = shAlpha),
        topLeft = Offset(groundPos.x - shW * 0.46f + liftPx * 0.28f, groundPos.y - shH * 0.20f + liftPx * 0.14f),
        size = Size(shW, shH)
    )

    // Subtle golden glow under active playable landed die
    if (!isRolling && isActive) {
        drawOval(
            color = Color(0x66F3D592),
            topLeft = Offset(groundPos.x - dieSize * 0.54f, groundPos.y - dieSize * 0.24f),
            size = Size(dieSize * 1.08f, dieSize * 0.62f),
            style = Stroke(width = 2.2f)
        )
    }

    // 2. Pick Mid-Air Tumbling Sprite Frame OR Landed 1..6 Sprite!
    val showTumble = isRolling && t < 0.85f
    val slice: BackgammonSpriteSlice? = if (showTumble && atlas != null && atlas.hasRollSprites) {
        // Fast tumble at launch, slowing smoothly into final bounce
        val tumblePhase = ((t * 14.5f) + (dieSeed % 6)).toInt() % atlas.diceRollFrames.size
        atlas.diceRollFrames[tumblePhase]
    } else if (atlas != null && atlas.hasDiceSprites) {
        val faceIdx = if (showTumble) ((t * 16f + dieSeed).toInt() % 6) else (dieValue - 1).coerceIn(0, 5)
        atlas.diceFaces[faceIdx]
    } else null

    // Spin rotation while airborne, damped micro-wobble on final settle
    val spinDeg = when {
        showTumble -> {
            val dir = if (dieSeed % 2 == 0) 1f else -1f
            dir * (1f - t) * 420f
        }
        isRolling && t >= 0.85f -> {
            val settleT = (t - 0.85f) / 0.15f
            sin(settleT * PI * 2.0).toFloat() * (1f - settleT) * 14f
        }
        else -> 0f
    }

    val dieCenter = Offset(groundPos.x, groundPos.y - dieSize * 0.18f - liftPx)

    if (slice != null) {
        val drawW = dieSize
        val drawH = drawW / max(0.6f, slice.aspectRatio)
        val left = (dieCenter.x - drawW * 0.5f).roundToInt()
        val top = (dieCenter.y - drawH * 0.5f).roundToInt()
        rotate(degrees = spinDeg, pivot = dieCenter) {
            drawImage(
                image = slice.bitmap,
                dstOffset = IntOffset(left, top),
                dstSize = IntSize(drawW.roundToInt().coerceAtLeast(1), drawH.roundToInt().coerceAtLeast(1)),
                alpha = alpha
            )
        }
    } else {
        // Fallback sculpted 3D ivory die if drawables aren't placed yet
        val displayVal = if (showTumble) (((t * 15f + dieSeed).toInt() % 6) + 1) else dieValue
        rotate(degrees = spinDeg, pivot = dieCenter) {
            val half = dieSize * 0.42f
            drawRoundRect(
                brush = Brush.linearGradient(
                    listOf(Color(0xFFFFFBF0).copy(alpha = alpha), Color(0xFFD9CBAE).copy(alpha = alpha)),
                    Offset(dieCenter.x - half, dieCenter.y - half),
                    Offset(dieCenter.x + half, dieCenter.y + half)
                ),
                topLeft = Offset(dieCenter.x - half, dieCenter.y - half),
                size = Size(half * 2f, half * 2f),
                cornerRadius = CornerRadius(half * 0.34f, half * 0.34f)
            )
            drawRoundRect(
                color = Color(0xFFCFA752).copy(alpha = 0.8f * alpha),
                topLeft = Offset(dieCenter.x - half, dieCenter.y - half),
                size = Size(half * 2f, half * 2f),
                cornerRadius = CornerRadius(half * 0.34f, half * 0.34f),
                style = Stroke(width = 2f)
            )
            val pipR = half * (if (displayVal == 1) 0.24f else 0.17f)
            val pipCol = if (displayVal == 1) Color(0xFFB71C1C).copy(alpha = alpha) else Color(0xFF15171F).copy(alpha = alpha)
            val offsets = when (displayVal) {
                1 -> listOf(0f to 0f)
                2 -> listOf(-0.46f to -0.46f, 0.46f to 0.46f)
                3 -> listOf(-0.48f to -0.48f, 0f to 0f, 0.48f to 0.48f)
                4 -> listOf(-0.46f to -0.46f, 0.46f to -0.46f, -0.46f to 0.46f, 0.46f to 0.46f)
                5 -> listOf(-0.48f to -0.48f, 0.48f to -0.48f, 0f to 0f, -0.48f to 0.48f, 0.48f to 0.48f)
                else -> listOf(-0.46f to -0.50f, 0.46f to -0.50f, -0.46f to 0f, 0.46f to 0f, -0.46f to 0.50f, 0.46f to 0.50f)
            }
            for ((ox, oy) in offsets) {
                drawCircle(pipCol, pipR, Offset(dieCenter.x + ox * half, dieCenter.y + oy * half))
            }
        }
    }
}

// =====================================================================
// UI SUBCOMPONENTS (IDENTICAL DESIGN SYSTEM TO CHESS / CHECKERS)
// =====================================================================

@Composable
private fun BackgammonPlayerHudRow(
    title: String,
    isWhitePlayer: Boolean,
    isActiveTurn: Boolean,
    pipCount: Int,
    borneOff: Int,
    onBar: Int,
    isEn: Boolean,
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
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(if (isWhitePlayer) Color(0xFFF6EFE0) else Color(0xFF232630))
                    .border(1.3.dp, Color(0xFFE5BE72), CircleShape)
            )
            Text(
                text = title,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (onBar > 0) {
                Surface(shape = RoundedCornerShape(7.dp), color = Color(0x38EF4444)) {
                    Text(
                        text = if (isEn) "Bar: $onBar" else "בבר: $onBar",
                        color = Color(0xFFFCA5A5),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Surface(shape = RoundedCornerShape(7.dp), color = Color(0x22FFFFFF)) {
                Text(
                    text = if (isEn) "Out $borneOff/15" else "בחוץ $borneOff/15",
                    color = Color(0xFFD5DCEB),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            Surface(shape = RoundedCornerShape(7.dp), color = Color(0x30E5BE72)) {
                Text(
                    text = if (isEn) "Pips $pipCount" else "פיפס $pipCount",
                    color = Color(0xFFF3D592),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun BackgammonSegmentPill(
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
private fun BackgammonDockButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    highlight: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = 3.dp, horizontal = 2.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (highlight) Color(0x33E5BE72) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 3.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = when {
                highlight -> Color(0xFFFFE599)
                enabled -> Color(0xFFF3D592)
                else -> Color(0xFF565B69)
            },
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = if (enabled) Color.White else Color(0xFF5E6473),
            fontSize = 11.sp,
            fontWeight = if (highlight) FontWeight.ExtraBold else FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun buildBackgammonStatusLabel(
    state: BackgammonState,
    vsAi: Boolean,
    aiBusy: Boolean,
    isEn: Boolean
): String {
    when (state.winKind) {
        BackgammonWinKind.WHITE_NORMAL -> return if (isEn) "White Wins!" else "ניצחון ללבן!"
        BackgammonWinKind.WHITE_MARS -> return if (isEn) "Gammon! White Wins (×2)" else "מארס! ניצחון כפול ללבן (×2)"
        BackgammonWinKind.WHITE_TURKISH_MARS -> return if (isEn) "Backgammon! White Wins (×3)" else "מארס טורקי! ניצחון משולש ללבן (×3)"
        BackgammonWinKind.BLACK_NORMAL -> return if (isEn) "Black Wins!" else "ניצחון לשחור!"
        BackgammonWinKind.BLACK_MARS -> return if (isEn) "Gammon! Black Wins (×2)" else "מארס! ניצחון כפול לשחור (×2)"
        BackgammonWinKind.BLACK_TURKISH_MARS -> return if (isEn) "Backgammon! Black Wins (×3)" else "מארס טורקי! ניצחון משולש לשחור (×3)"
        BackgammonWinKind.NONE -> Unit
    }

    if (state.phase == BackgammonTurnPhase.ROLLING) {
        return if (state.whiteToMove) {
            if (isEn) "Rolling dice..." else "זורק קוביות..."
        } else {
            if (isEn) "Opponent rolling..." else "היריב זורק קוביות..."
        }
    }
    if (vsAi && !state.whiteToMove && aiBusy) {
        return if (isEn) "AI is playing..." else "המחשב משחק..."
    }
    if (state.phase == BackgammonTurnPhase.NEED_ROLL) {
        return if (vsAi) {
            if (state.whiteToMove) (if (isEn) "Your turn • Tap to roll" else "תורך • לחץ לזריקת קוביות")
            else (if (isEn) "AI's turn..." else "תור המחשב...")
        } else {
            if (state.whiteToMove) (if (isEn) "White • Tap to roll" else "תור הלבן • זרוק קוביות")
            else (if (isEn) "Black • Tap to roll" else "תור השחור • זרוק קוביות")
        }
    }
    val diceTxt = state.remainingDice.joinToString(" • ")
    val prefix = when {
        vsAi && state.whiteToMove -> if (isEn) "Your turn" else "תורך"
        vsAi -> if (isEn) "AI" else "המחשב"
        state.whiteToMove -> if (isEn) "White" else "לבן"
        else -> if (isEn) "Black" else "שחור"
    }
    return if (diceTxt.isNotEmpty()) "$prefix • [$diceTxt]" else prefix
}
