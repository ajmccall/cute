package md.alasdair.cute.onlinegame

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import md.alasdair.cute.R
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.localgame.ChessBoard

/** Displays a confirmed server position and submits only an intent, never a speculative board. */
@Composable
fun OnlineBoard(game: Snapshot, seat: String, enabled: Boolean, onMove: (LegalMove) -> Unit) {
    val position =
        remember(game.fen) { game.fen?.let { runCatching { positionFromFen(it) }.getOrNull() } }
    if (position == null || seat !in setOf("white", "black")) {
        Text(stringResource(R.string.online_disconnected))
        return
    }
    val bottom = if (seat == "white") Side.White else Side.Black
    val canMove = enabled && game.state == "playing" && position.sideToMove == bottom
    var selection by remember(game.id, game.revision, enabled) { mutableStateOf<Square?>(null) }
    var promotion by remember(game.id, game.revision, enabled) {
        mutableStateOf<List<LegalMove>>(emptyList())
    }
    val moves = game.legalMoves.filter { it.from == selection?.name }
    Column {
        val sideName = stringResource(
            if (position.sideToMove ==
                Side.White
            ) {
                R.string.side_white
            } else {
                R.string.side_black
            }
        )
        Text(
            stringResource(
                if (game.inCheck ==
                    true
                ) {
                    R.string.turn_check
                } else {
                    R.string.turn
                },
                sideName
            )
        )
        ChessBoard(
            position = position,
            bottomSide = bottom,
            selection = selection,
            destinations = moves.mapNotNull {
                runCatching { Square.of(it.to) }.getOrNull()
            }.toSet(),
            enabled = canMove,
            onSquareTapped = { square ->
                val selectedMoves = moves.filter { it.to == square.name }
                if (selectedMoves.isNotEmpty()) {
                    selection = null
                    if (selectedMoves.any { it.promotion != null }) {
                        promotion = selectedMoves.filter { it.promotion != null }
                    } else {
                        onMove(selectedMoves.first())
                    }
                } else {
                    selection = if (game.legalMoves.any { it.from == square.name }) square else null
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
    if (promotion.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { promotion = emptyList() },
            title = { Text(stringResource(R.string.promotion)) },
            text = {
                Column {
                    promotion.forEach { move ->
                        val label = when (move.promotion) {
                            "queen" -> R.string.queen
                            "rook" -> R.string.rook
                            "bishop" -> R.string.bishop
                            "knight" -> R.string.knight
                            else -> null
                        }
                        if (label != null) {
                            TextButton(onClick = {
                                promotion = emptyList()
                                onMove(move)
                            }) { Text(stringResource(label)) }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = {
                    promotion = emptyList()
                }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}
