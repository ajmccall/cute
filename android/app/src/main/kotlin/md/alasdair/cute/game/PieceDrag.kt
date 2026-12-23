package md.alasdair.cute.game

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import kotlin.math.floor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import md.alasdair.cute.chess.Piece
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square

/**
 * The piece off its square on one board (online-game, Dragging a piece): held by the finger that
 * lifted it, or on its way back.
 */
internal class PieceDrag(private val scope: CoroutineScope) {
    /** The square of the piece that is off it, until it is back or has moved. */
    var from by mutableStateOf<Square?>(null)
        private set

    /** The square under the finger, only while letting go there would make a move. */
    var over by mutableStateOf<Square?>(null)
        private set

    /** Where the finger is on the board, or was when it let go. */
    var finger by mutableStateOf(Offset.Zero)
        private set

    /** How far the piece is from its square to the finger's hold: 1 while held, 0 once back. */
    var held by mutableFloatStateOf(0f)
        private set

    private var goingBack: Job? = null

    fun lift(square: Square) {
        goingBack?.cancel()
        from = square
        held = 1f
    }

    fun follow(finger: Offset, over: Square?) {
        this.finger = finger
        this.over = over
    }

    /** The piece has moved, so it is on its new square at once. */
    fun moved() {
        over = null
        from = null
    }

    fun goBack() {
        over = null
        goingBack = scope.launch {
            val ease = tween<Float>(RETURN_MILLIS, easing = FastOutSlowInEasing)
            animate(1f, 0f, animationSpec = ease) { value, _ -> held = value }
            from = null
        }
    }
}

@Composable
internal fun rememberPieceDrag(): PieceDrag {
    val scope = rememberCoroutineScope()
    return remember { PieceDrag(scope) }
}

/**
 * Lets a finger drag a piece of [position] with [destinationsFrom] its square, drawn with
 * [bottomSide] nearest the player, while the board is [enabled] (online-game#C74 to C76). The
 * piece lifts as a tap on it does, [onSquareTapped], and a let-go on a destination is a tap
 * there; one on its own square leaves it selected, and any other calls [onSelectionCleared].
 * So does a drag the system cancels, or one the board stops being playable during.
 */
@Composable
internal fun Modifier.dragsPieces(
    drag: PieceDrag,
    position: Position,
    bottomSide: Side,
    enabled: Boolean,
    destinationsFrom: (Square) -> Set<Square>,
    onSquareTapped: (Square) -> Unit,
    onSelectionCleared: () -> Unit
): Modifier {
    val destinations by rememberUpdatedState(destinationsFrom)
    val tapped by rememberUpdatedState(onSquareTapped)
    val cleared by rememberUpdatedState(onSelectionCleared)
    return pointerInput(enabled, position, bottomSide) {
        if (!enabled) return@pointerInput
        fun squareAt(point: Offset): Square? {
            val column = floor(point.x * 8 / size.width).toInt()
            val row = floor(point.y * 8 / size.height).toInt()
            if (column !in 0..7 || row !in 0..7) return null
            return squareAt(column, row, bottomSide)
        }
        awaitEachGesture {
            // Seen before the squares and the scrolling screen see it, so that neither acts on
            // a touch that drags a piece.
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            val from = squareAt(down.position) ?: return@awaitEachGesture
            val legal = destinations(from)
            if (legal.isEmpty()) return@awaitEachGesture
            var lifted = false
            var letGoOn: Square? = null
            try {
                do {
                    val touches = awaitPointerEvent(PointerEventPass.Initial).changes
                    val change = touches.firstOrNull { it.id == down.id } ?: break
                    if (!lifted &&
                        (change.position - down.position).getDistance() > DRAG_START.toPx()
                    ) {
                        lifted = true
                        drag.lift(from)
                        tapped(from)
                    }
                    if (lifted) {
                        val square = squareAt(change.position)
                        drag.follow(change.position, square.takeIf { it in legal })
                        // A touch the system cancels, as for a back swipe, ends without this.
                        if (change.changedToUp()) letGoOn = square
                        // Any other finger's too, so that it can't select or move another piece.
                        touches.forEach { it.consume() }
                    }
                } while (change.pressed)
            } finally {
                val to = letGoOn
                when {
                    !lifted -> Unit
                    to != null && to in legal -> {
                        drag.moved()
                        tapped(to)
                    }
                    else -> {
                        drag.goBack()
                        if (to != from) cleared()
                    }
                }
            }
        }
    }
}

/**
 * The [piece] off its square: twice its size and centred one square above the finger while it
 * is held, then back to its size on its square. Each square is [square] wide.
 */
@Composable
internal fun DraggedPiece(drag: PieceDrag, piece: Piece, bottomSide: Side, square: Dp) {
    val from = drag.from ?: return
    PieceImage(
        piece,
        Modifier
            .size(square * PIECE_SIZE * 2)
            .graphicsLayer {
                val side = square.toPx()
                val (column, row) = placeOf(from, bottomSide)
                val home = Offset((column + 0.5f) * side, (row + 0.5f) * side)
                val centre = lerp(home, drag.finger - Offset(0f, side), drag.held)
                translationX = centre.x - size.width / 2
                translationY = centre.y - size.height / 2
                scaleX = (1 + drag.held) / 2
                scaleY = scaleX
            }
            .testTag("dragged-piece")
    )
}

/** The square at [column] from the left and [row] from the top, with [bottom] at the bottom. */
private fun squareAt(column: Int, row: Int, bottom: Side): Square =
    if (bottom == Side.White) Square(column, 7 - row) else Square(7 - column, row)

/** The column from the left and the row from the top of [square], with [bottom] at the bottom. */
private fun placeOf(square: Square, bottom: Side): Pair<Int, Int> = if (bottom == Side.White) {
    square.file to 7 - square.rank
} else {
    7 - square.file to square.rank
}
