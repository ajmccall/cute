package md.alasdair.cute.onlinegame

import androidx.annotation.StringRes
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import md.alasdair.cute.R
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.isInCheck
import md.alasdair.cute.chess.kingSquare
import md.alasdair.cute.chess.play
import md.alasdair.cute.game.BoardStep
import md.alasdair.cute.game.nameRes
import md.alasdair.cute.ui.components.LocalTapSafeguard
import md.alasdair.cute.ui.components.TapSafeguarded

/**
 * Where this phone's board is in one game's moves (online-game, Looking back): at the latest
 * position, or at an earlier one. Nothing of it is saved.
 */
@Stable
internal class LookingBack {
    /**
     * How many of the game's moves the position shown comes after, or null at the latest one.
     * Counted from the start of the game, so that a move that arrives doesn't shift it.
     */
    var movesShown by mutableStateOf<Int?>(null)
        private set

    /** The step that brought the board to the position it shows, or null when none did. */
    var lastStep by mutableStateOf<BoardStep?>(null)
        private set

    /**
     * Steps the board one move back through the game's [played] moves. At the opening position
     * it does nothing, as a tap can land on an arrow before it is drawn as paused.
     */
    fun stepBack(played: List<Move>) {
        val from = movesShown ?: played.size
        if (from == 0) return
        movesShown = from - 1
        lastStep = BoardStep(played[from - 1], back = true)
    }

    /** Steps the board one move forward, or does nothing at the latest position. */
    fun stepForward(played: List<Move>) {
        val from = movesShown ?: return
        movesShown = (from + 1).takeIf { it < played.size }
        lastStep = BoardStep(played[from], back = false)
    }

    fun returnToLatest() {
        movesShown = null
        lastStep = null
    }
}

/**
 * Calls [onTap] for each quick tap anywhere on this screen that isn't on a button, live or
 * paused, while [enabled] (online-game#C80). A drag, a scroll and a long press aren't one. The
 * screen is [TapSafeguarded], so it knows its buttons.
 */
@Composable
internal fun Modifier.onTapBesideButtons(enabled: Boolean, onTap: () -> Unit): Modifier {
    val safeguard = LocalTapSafeguard.current
    val tapped by rememberUpdatedState(onTap)
    return pointerInput(enabled, safeguard) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            // Seen before the squares see it, as even paused they take a tap.
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            awaitPointerEvent(PointerEventPass.Final)
            if (safeguard?.isOnControl(down.id) == true) return@awaitEachGesture
            val quick = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var change = down
                while (change.pressed) {
                    change = awaitPointerEvent(PointerEventPass.Initial).changes
                        .firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                    val moved = (change.position - down.position).getDistance()
                    // Taken already, it is a touch the system cancels, as for a back swipe.
                    if (change.isConsumed || moved > viewConfiguration.touchSlop) {
                        return@withTimeoutOrNull false
                    }
                }
                true
            }
            if (quick == true) tapped()
        }
    }
}

/**
 * Tells screen readers alone where each [step] brought the board (`moveShown`): the last move of
 * the position [shown], and that it is the [latest] one, or that it is the opening position.
 */
@Composable
internal fun StepNotice(step: BoardStep?, shown: ShownPosition, latest: Boolean) = Notice(
    when {
        step == null -> null
        shown.lastMove == null -> stringResource(R.string.online_opening_position)
        else -> listOfNotNull(
            moveText(R.string.online_move_shown, shown.lastMove),
            stringResource(R.string.online_latest_position).takeIf { latest }
        ).joinToString(" ")
    },
    about = step
)

/** [played] in [words] that name its piece and its two squares, for screen readers. */
@Composable
internal fun moveText(@StringRes words: Int, played: PlayedMove): String = stringResource(
    words,
    stringResource(played.piece.nameRes),
    played.move.from.name,
    played.move.to.name
)

/**
 * The position after [moves], the first of a game's: one before its latest position. Worked out
 * by the rules of chess, it is only ever shown, and nothing is decided from it.
 */
internal fun positionAfter(moves: List<Move>): ShownPosition {
    val position = moves.fold(Position.Opening, Position::play)
    return ShownPosition(
        position,
        lastMove = moves.lastOrNull()?.let { playedMove(it, position) },
        check = position.kingSquare().takeIf { position.isInCheck() }
    )
}
