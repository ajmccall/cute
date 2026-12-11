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
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.CapturesLine
import md.alasdair.cute.localgame.ChessBoard
import md.alasdair.cute.localgame.data.GameRecord

/** Displays a confirmed server position and submits only an intent, never a speculative board. */
@Composable
fun OnlineBoard(game: Snapshot, seat: Side, enabled: Boolean, onMove: (Move) -> Unit) {
    val position = game.position ?: return
    val canMove = enabled && game.state == Snapshot.State.Playing && position.sideToMove == seat
    var selection by remember(game.id, game.revision, enabled) { mutableStateOf<Square?>(null) }
    var promotion by remember(game.id, game.revision, enabled) {
        mutableStateOf<List<Move>>(emptyList())
    }
    val moves = game.legalMoves.filter { it.from == selection }
    val record = GameRecord(position = position, result = null, captures = game.captures)
    Column {
        CapturesLine(record, seat.opponent)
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
        val award = game.award
        if (game.state == Snapshot.State.Finished && result != null && award != null) {
            val reason = stringResource(
                when (result.reason) {
                    EndReason.Checkmate -> R.string.reason_checkmate
                    EndReason.Stalemate -> R.string.reason_stalemate
                    EndReason.InsufficientMaterial -> R.string.reason_insufficient_material
                    EndReason.Resignation -> R.string.reason_resignation
                    EndReason.DoubleDeclined -> R.string.reason_double_declined
                    EndReason.Agreement -> R.string.reason_agreement
                    EndReason.OpponentStopped -> R.string.reason_opponent_stopped
                    EndReason.BothStopped -> R.string.reason_both_stopped
                }
            )
            val winner = result.winner?.let {
                stringResource(if (it == Side.White) R.string.side_white else R.string.side_black)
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
                Side.Black
            ) {
                award.blackHalves
            } else {
                award.whiteHalves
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
            val shownAward = if (winner ==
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
            Text(shownAward, Modifier.semantics { contentDescription = spokenAward })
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
        CapturesLine(record, seat)
    }
    if (promotion.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { promotion = emptyList() },
            title = { Text(stringResource(R.string.promotion)) },
            text = {
                Column {
                    promotion.forEach { move ->
                        val label = when (move.promotion) {
                            PieceType.Queen -> R.string.queen
                            PieceType.Rook -> R.string.rook
                            PieceType.Bishop -> R.string.bishop
                            PieceType.Knight -> R.string.knight
                            PieceType.King, PieceType.Pawn, null -> null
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
