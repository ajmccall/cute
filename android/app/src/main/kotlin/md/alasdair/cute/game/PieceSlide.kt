package md.alasdair.cute.game

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Piece
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.castlingRook

/**
 * One step of a board through a game's moves: over [move], or [back] to the position before it.
 * Each step is a new one, also over the same move again.
 */
class BoardStep(val move: Move, val back: Boolean)

/** A [piece] on its way [from] a square [to] the one the board shows it on. */
internal class SlidingPiece(val piece: Piece, val from: Square, val to: Square)

/**
 * The pieces that slide as a board steps to [position]: the one that moved and, in castling, the
 * rook. They arrive in 120 ms, ease-out (design: Motion).
 */
@Stable
internal class PieceSlide(step: BoardStep, private val position: Position) {
    private val pieces: List<SlidingPiece>
    private val progress = Animatable(0f)
    private var arrived by mutableStateOf(false)

    init {
        val moves = listOfNotNull(
            step.move,
            position[if (step.back) step.move.from else step.move.to]
                ?.let { castlingRook(it, step.move) }
        )
        pieces = moves.mapNotNull { move ->
            val (from, to) = if (step.back) move.to to move.from else move.from to move.to
            position[to]?.let { SlidingPiece(it, from, to) }
        }
    }

    /** How far the pieces are on their way: 0 where they were, 1 where they are now. */
    val way: Float get() = progress.value

    /** The pieces on their way, or none once they have arrived or the board shows [another]. */
    fun piecesOn(another: Position): List<SlidingPiece> =
        if (arrived || another != position) emptyList() else pieces

    suspend fun run() {
        progress.animateTo(1f, tween(SLIDE_MILLIS, easing = EaseOut))
        arrived = true
    }

    private companion object {
        const val SLIDE_MILLIS = 120
    }
}

/**
 * The slide of the [step] that brought the board to [position], or null without one or with
 * Remove animations. The next step ends it at once.
 */
@Composable
internal fun rememberPieceSlide(step: BoardStep?, position: Position): PieceSlide? {
    val motion = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val slide = remember(step) {
        step?.takeIf { motion?.scaleFactor != 0f }?.let { PieceSlide(it, position) }
    }
    LaunchedEffect(slide) { slide?.run() }
    return slide
}

/** A [sliding] piece on its [way], drawn over a board whose squares are [square] wide. */
@Composable
internal fun SlidingPieceImage(
    sliding: SlidingPiece,
    way: () -> Float,
    bottomSide: Side,
    square: Dp
) {
    PieceImage(
        sliding.piece,
        Modifier
            .size(square * PIECE_SIZE)
            .graphicsLayer {
                val from = centreOf(sliding.from, bottomSide, square.toPx())
                val to = centreOf(sliding.to, bottomSide, square.toPx())
                val centre = lerp(from, to, way())
                translationX = centre.x - size.width / 2
                translationY = centre.y - size.height / 2
            }
            .testTag("sliding-piece")
    )
}
