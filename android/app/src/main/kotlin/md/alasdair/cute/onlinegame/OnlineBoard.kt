package md.alasdair.cute.onlinegame

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.BoardStatus
import md.alasdair.cute.localgame.CapturesLine
import md.alasdair.cute.localgame.ChessBoard
import md.alasdair.cute.localgame.GameStatus
import md.alasdair.cute.localgame.PromotionDialog
import md.alasdair.cute.localgame.data.materialAdvantage

/**
 * Displays a confirmed server position and submits only an intent, never a speculative board,
 * with the pass-and-play board's status, captures and promotion choice.
 */
@Composable
fun OnlineBoard(game: Snapshot, seat: Side, enabled: Boolean, onMove: (Move) -> Unit) {
    val position = game.position ?: return
    val status = game.status(seat) ?: return
    val canMove = enabled && game.state == Snapshot.State.Playing && position.sideToMove == seat
    var selection by remember(game.id, game.revision, enabled) { mutableStateOf<Square?>(null) }
    var promotion by remember(game.id, game.revision, enabled) {
        mutableStateOf<List<Move>>(emptyList())
    }
    val moves = game.legalMoves.filter { it.from == selection }
    val advantage = position.materialAdvantage()
    Column {
        CapturesLine(game.captures, advantage, seat.opponent)
        GameStatus(status, award = game.award)
        ChessBoard(
            position = position,
            bottomSide = seat,
            selection = selection,
            destinations = moves.map { it.to }.toSet(),
            enabled = canMove,
            onSquareTapped = { square ->
                val selectedMoves = moves.filter { it.to == square }
                if (selectedMoves.isNotEmpty()) {
                    selection = null
                    if (selectedMoves.any { it.promotion != null }) {
                        promotion = selectedMoves.filter { it.promotion != null }
                    } else {
                        onMove(selectedMoves.first())
                    }
                } else {
                    selection = if (game.legalMoves.any { it.from == square }) square else null
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        CapturesLine(game.captures, advantage, seat)
    }
    if (promotion.isNotEmpty()) {
        PromotionDialog(
            onChosen = { type ->
                val move = promotion.firstOrNull { it.promotion == type }
                promotion = emptyList()
                move?.let(onMove)
            },
            onCancelled = { promotion = emptyList() }
        )
    }
}

/**
 * What the board's status line reports to [seat], once the Game has a position. While a double
 * waits for its answer, the offerer is told it waits for the responder and the responder is
 * asked to answer. Check is what the service says.
 */
internal fun Snapshot.status(seat: Side): BoardStatus? {
    val position = position ?: return null
    val offer = pendingDouble?.takeIf { state == Snapshot.State.AwaitingDouble }
    val result = result?.takeIf { state == Snapshot.State.Finished }
    return when {
        offer != null && seat == offer.offerer -> BoardStatus.WaitingForAnswer(offer.responder)
        offer != null -> BoardStatus.AnswerDouble(offer.responder)
        result != null -> BoardStatus.Finished(result)
        else -> BoardStatus.ToMove(position.sideToMove, inCheck = inCheck == true)
    }
}
