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
    // A Game with no status to report, such as one paused for an automatic decision, still shows its
    // position, captures and material; there is simply no turn or result line above them.
    val status = game.status(seat)
    val canMove = enabled &&
        when (game.state) {
            Snapshot.State.Playing -> position.sideToMove == seat
            Snapshot.State.AwaitingDraw ->
                game.pendingDraw?.offerer == seat &&
                    game.queuedMove == null &&
                    game.legalMoves.isNotEmpty()
            else -> false
        }
    var selection by remember(game.id, game.revision, enabled) { mutableStateOf<Square?>(null) }
    var promotion by remember(game.id, game.revision, enabled) {
        mutableStateOf<List<Move>>(emptyList())
    }
    val moves = game.legalMoves.filter { it.from == selection }
    val advantage = position.materialAdvantage()
    Column {
        CapturesLine(game.captures, advantage, seat.opponent)
        if (status != null) GameStatus(status, award = game.award)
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
