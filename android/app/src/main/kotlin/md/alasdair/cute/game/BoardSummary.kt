package md.alasdair.cute.game

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import md.alasdair.cute.R
import md.alasdair.cute.chess.Piece
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square

/** The board's summary (`boardSummary`): who is at the bottom, the headline and the pieces. */
@Composable
internal fun boardSummary(bottom: Side, headline: String, position: Position): String {
    val listed = boardPieces(position)
    val named = listed.pieces.map { (piece, square) ->
        stringResource(R.string.piece_on, stringResource(piece.nameRes), square.name)
    }
    val separator = stringResource(R.string.pieces_separator)
    val pieces = when {
        listed is BoardPieces.All -> named.joinToString(separator)
        named.isEmpty() -> stringResource(R.string.every_piece)
        else -> (named + stringResource(R.string.every_other_piece)).joinToString(separator)
    }
    return stringResource(R.string.board_summary, sideName(bottom), headline, pieces)
}

/** A piece and the square it stands on. */
data class PlacedPiece(val piece: Piece, val square: Square)

/**
 * The pieces the board's summary names (`boardSummary`): while no piece has been captured or
 * promoted, those [Moved] off a starting square of their colour and kind; after that, [All] of
 * them. Each list is White's then Black's, by kind from the king, then by square.
 */
sealed interface BoardPieces {
    val pieces: List<PlacedPiece>

    data class Moved(override val pieces: List<PlacedPiece>) : BoardPieces

    data class All(override val pieces: List<PlacedPiece>) : BoardPieces
}

fun boardPieces(position: Position): BoardPieces {
    val placed = position.board.map { (square, piece) -> PlacedPiece(piece, square) }
        .sortedWith(
            compareBy<PlacedPiece>(
                { it.piece.side },
                { it.piece.type },
                { it.square.rank },
                { it.square.file }
            )
        )
    val counts = position.board.values.groupingBy { it }.eachCount()
    return if (counts == openingCounts) {
        BoardPieces.Moved(placed.filter { Position.Opening[it.square] != it.piece })
    } else {
        BoardPieces.All(placed)
    }
}

private val openingCounts = Position.Opening.board.values.groupingBy { it }.eachCount()
