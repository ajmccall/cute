package md.alasdair.cute.game

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Piece
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square

/**
 * The piece off its square on one board (online-game, Dragging a piece): held by the finger that
 * lifted it, on its way back, or let go on its new square until the board shows it there.
 */
internal class PieceDrag(private val scope: CoroutineScope) {
    /** The square of the piece that is off it, until it is back or has moved. */
    var from by mutableStateOf<Square?>(null)
        private set

    /** The new square of a piece whose move is being played. */
    var landed by mutableStateOf<Square?>(null)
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

    /**
     * The square of the piece to draw off it, or null once the board shows every piece where it
     * is. The move of a piece let go on its new square is still being played for as long as its
     * old square is the [selection].
     */
    fun liftedFrom(selection: Square?): Square? = from.takeIf { landed == null || it == selection }

    /** Whether [square] is drawn empty: the piece off its square, or the one it takes, is there. */
    fun empties(square: Square, selection: Square?): Boolean =
        liftedFrom(selection) != null && (square == from || square == landed)

    fun lift(square: Square) {
        goingBack?.cancel()
        from = square
        landed = null
        held = 1f
    }

    fun follow(finger: Offset, over: Square?) {
        this.finger = finger
        this.over = over
    }

    /** The piece is on its new square at once, also while its move is being saved. */
    fun land(square: Square) {
        over = null
        landed = square
        held = 0f
    }

    /** The board shows every piece where it is. */
    fun settle() {
        over = null
        from = null
        landed = null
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

/** The drag on a board with [selection], over once the move of a piece let go is played. */
@Composable
internal fun rememberPieceDrag(selection: Square?): PieceDrag {
    val scope = rememberCoroutineScope()
    val drag = remember { PieceDrag(scope) }
    LaunchedEffect(drag.landed, selection) {
        if (drag.landed != null && drag.from != selection) drag.settle()
    }
    return drag
}

/**
 * Lets a finger drag a piece of [position] with legal moves, [movesFrom] its square, drawn with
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
    movesFrom: (Square) -> List<Move>,
    onSquareTapped: (Square) -> Unit,
    onSelectionCleared: () -> Unit
): Modifier {
    val moves by rememberUpdatedState(movesFrom)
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
            val legal = moves(from)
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
                        drag.follow(change.position, legal.firstOrNull { it.to == square }?.to)
                        // A touch the system cancels, as for a back swipe, ends without this.
                        if (change.changedToUp()) letGoOn = square
                        // Any other finger's too, so that it can't select or move another piece.
                        touches.forEach { it.consume() }
                    }
                } while (change.pressed)
            } finally {
                val move = legal.firstOrNull { it.to == letGoOn }
                when {
                    !lifted -> Unit
                    move != null -> {
                        // A pawn waits on its old square for its promotion to be chosen.
                        if (move.promotion != null) drag.settle() else drag.land(move.to)
                        tapped(move.to)
                    }
                    else -> {
                        drag.goBack()
                        if (letGoOn != from) cleared()
                    }
                }
            }
        }
    }
}

/**
 * The [piece] off its square: twice its size and centred one square above the finger while it
 * is held, then its own size on its old square or its new one. Each square is [square] wide.
 */
@Composable
internal fun DraggedPiece(drag: PieceDrag, piece: Piece, bottomSide: Side, square: Dp) {
    val home = drag.landed ?: drag.from ?: return
    PieceImage(
        piece,
        Modifier
            .size(square * PIECE_SIZE * 2)
            .graphicsLayer {
                val side = square.toPx()
                val rest = centreOf(home, bottomSide, side)
                val centre = lerp(rest, drag.finger - Offset(0f, side), drag.held)
                translationX = centre.x - size.width / 2
                translationY = centre.y - size.height / 2
                scaleX = (1 + drag.held) / 2
                scaleY = scaleX
            }
            .testTag("dragged-piece")
    )
}

/** The square at [column] from the left and [row] from the top, with [bottom] at the bottom. */
internal fun squareAt(column: Int, row: Int, bottom: Side): Square =
    if (bottom == Side.White) Square(column, 7 - row) else Square(7 - column, row)

/** The centre of [square] on a board with [bottom] at the bottom and squares [side] px wide. */
internal fun centreOf(square: Square, bottom: Side, side: Float): Offset {
    val (column, row) = if (bottom == Side.White) {
        square.file to 7 - square.rank
    } else {
        7 - square.file to square.rank
    }
    return Offset((column + 0.5f) * side, (row + 0.5f) * side)
}
