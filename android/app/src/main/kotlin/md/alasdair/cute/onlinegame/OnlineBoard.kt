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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import md.alasdair.cute.R
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.localgame.CapturesLine
import md.alasdair.cute.localgame.ChessBoard
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.GameRecord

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
    val record = GameRecord(
        position = position,
        result = null,
        captures = Captures(
            game.whiteCaptures.mapNotNull { name ->
                PieceType.entries.find { it.name.equals(name, true) }
            },
            game.blackCaptures.mapNotNull { name ->
                PieceType.entries.find { it.name.equals(name, true) }
            }
        )
    )
    Column {
        CapturesLine(record, bottom.opponent)
        val sideName = stringResource(
            if (position.sideToMove ==
                Side.White
            ) {
                R.string.side_white
            } else {
                R.string.side_black
            }
        )
        val result = game.result
        if (game.state == "finished" && result != null) {
            val reason = stringResource(
                when (result.reason) {
                    "checkmate" -> R.string.reason_checkmate
                    "stalemate" -> R.string.reason_stalemate
                    "insufficientMaterial" -> R.string.reason_insufficient_material
                    "resignation" -> R.string.reason_resignation
                    "opponentStopped" -> R.string.reason_opponent_stopped
                    "bothStopped" -> R.string.reason_both_stopped
                    else -> R.string.reason_double_declined
                }
            )
            val winner = result.winner?.let {
                stringResource(if (it == "white") R.string.side_white else R.string.side_black)
            }
            Text(
                if (winner ==
                    null
                ) {
                    stringResource(R.string.draw, reason)
                } else {
                    stringResource(R.string.win, winner, reason)
                }
            )
            val halves = if (result.winner ==
                "black"
            ) {
                result.blackAwardHalfPoints
            } else {
                result.whiteAwardHalfPoints
            }
            val amount = if (halves == 1) {
                stringResource(R.string.half_point)
            } else {
                androidx.compose.ui.res.pluralStringResource(
                    R.plurals.points,
                    halves / 2,
                    halves / 2
                )
            }
            val spokenAmount = if (halves ==
                1
            ) {
                stringResource(R.string.half_point_spoken)
            } else {
                amount
            }
            val award = if (winner ==
                null
            ) {
                stringResource(R.string.draw_award, amount)
            } else {
                stringResource(R.string.win_award, winner, amount)
            }
            val spokenAward = if (winner ==
                null
            ) {
                stringResource(R.string.draw_award, spokenAmount)
            } else {
                stringResource(R.string.win_award, winner, spokenAmount)
            }
            Text(award, Modifier.semantics { contentDescription = spokenAward })
        } else {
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
        }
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
        CapturesLine(record, bottom)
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
