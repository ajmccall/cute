package md.alasdair.cute.onlinegame

import androidx.compose.ui.semantics.SemanticsProperties
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.BoardHarness

/** One [move] of a game, as the contract writes it, as it is [spoken], and the pieces after it. */
internal class Ply(val move: String, val spoken: String, val placement: String)

/**
 * The opening position, then each move of the contract's own game (`move-history-*`), which has
 * captures, both castlings, en passant and a promotion with capture.
 */
internal val PLIES = """
    -          | Opening position.       | rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR
    e2e4       | White pawn, e2 to e4.   | rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR
    d7d5       | Black pawn, d7 to d5.   | rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR
    e4d5       | White pawn, e4 to d5.   | rnbqkbnr/ppp1pppp/8/3P4/8/8/PPPP1PPP/RNBQKBNR
    g8f6       | Black knight, g8 to f6. | rnbqkb1r/ppp1pppp/5n2/3P4/8/8/PPPP1PPP/RNBQKBNR
    g1f3       | White knight, g1 to f3. | rnbqkb1r/ppp1pppp/5n2/3P4/8/5N2/PPPP1PPP/RNBQKB1R
    g7g6       | Black pawn, g7 to g6.   | rnbqkb1r/ppp1pp1p/5np1/3P4/8/5N2/PPPP1PPP/RNBQKB1R
    f1e2       | White bishop, f1 to e2. | rnbqkb1r/ppp1pp1p/5np1/3P4/8/5N2/PPPPBPPP/RNBQK2R
    f8g7       | Black bishop, f8 to g7. | rnbqk2r/ppp1ppbp/5np1/3P4/8/5N2/PPPPBPPP/RNBQK2R
    e1g1       | White king, e1 to g1.   | rnbqk2r/ppp1ppbp/5np1/3P4/8/5N2/PPPPBPPP/RNBQ1RK1
    c7c5       | Black pawn, c7 to c5.   | rnbqk2r/pp2ppbp/5np1/2pP4/8/5N2/PPPPBPPP/RNBQ1RK1
    d5c6       | White pawn, d5 to c6.   | rnbqk2r/pp2ppbp/2P2np1/8/8/5N2/PPPPBPPP/RNBQ1RK1
    e8g8       | Black king, e8 to g8.   | rnbq1rk1/pp2ppbp/2P2np1/8/8/5N2/PPPPBPPP/RNBQ1RK1
    c6b7       | White pawn, c6 to b7.   | rnbq1rk1/pP2ppbp/5np1/8/8/5N2/PPPPBPPP/RNBQ1RK1
    h7h6       | Black pawn, h7 to h6.   | rnbq1rk1/pP2ppb1/5npp/8/8/5N2/PPPPBPPP/RNBQ1RK1
    b7a8knight | White pawn, b7 to a8.   | Nnbq1rk1/p3ppb1/5npp/8/8/5N2/PPPPBPPP/RNBQ1RK1
""".trim().lines().map { line ->
    val (move, spoken, placement) = line.split("|").map(String::trim)
    Ply(move, spoken, placement)
}

/** The pieces on the board as its squares are read, as a FEN writes them. */
internal fun BoardHarness.placement(): String = (7 downTo 0).joinToString("/") { rank ->
    (0..7).joinToString("") { file ->
        val name = Square(file, rank).name
        val spoken = square(name).fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].single().removePrefix("$name, ")
        when (spoken) {
            "Empty" -> "1"
            "White knight" -> "N"
            "Black knight" -> "n"
            else -> spoken.substringAfter(' ').take(1).let {
                if (spoken.startsWith("White")) it.uppercase() else it
            }
        }
    }.replace(Regex("1+")) { "${it.value.length}" }
}
