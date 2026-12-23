package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.CountDownLatch
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.ui.theme.CuteColors
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The running online board over a stand-in service: the last move's mark, and stepping through
 * this game's moves (online-game#C77 to C84). The game played is the contract's own, which has
 * captures, both castlings, en passant and a promotion ([PLIES]).
 */
@RunWith(AndroidJUnit4::class)
class OnlineMoveHistoryTest {
    /** The system's animation scale, which Remove animations sets to 0. */
    private val motion = object : MotionDurationScale {
        @Volatile override var scaleFactor = 1f
    }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>(effectContext = motion)
    private val board = BoardHarness(rule)
    private val service = StandInService()
    private lateinit var model: OnlineGameViewModel

    @Before fun enableAccessibilityChecks() = board.enableAccessibilityChecks()

    @After
    fun cleanUp() {
        service.mayAnswer.countDown()
        board.cleanUp()
    }

    /** Black's bishop to g7 came while White was away; White's to e2 is Black's to see. */
    @Test
    fun c77_theLastMovesTwoSquaresAreMarked_whoeverMadeIt() {
        launch(after(8))
        assertMarked("f8", "g7")

        show(after(7))
        assertMarked("f1", "e2")

        show(after(8, seat = Side.Black))
        assertMarked("f8", "g7")
    }

    /** Both squares are washed with ink at 10% (Design values, Board marks). */
    @Test
    fun c77_theMarkIsAnInkWashOverBothSquares() {
        launch(after(8))
        val wash = CuteColors().ink.copy(alpha = 0.1f)

        val shown = squareColours()

        assertColour("f8", wash.compositeOver(CuteColors().boardDark), shown.getValue("f8"))
        assertColour("g7", wash.compositeOver(CuteColors().boardDark), shown.getValue("g7"))
        assertColour("d8", CuteColors().boardDark, shown.getValue("d8"))
    }

    @Test
    fun c77_castlingMarksTheKingsTwoSquares_andTheOpeningPositionNone() {
        launch(after(0))
        assertMarked()

        show(after(9))
        assertMarked("e1", "g1")

        show(after(12))
        assertMarked("e8", "g8")
    }

    @Test
    fun c77_anUnconfirmedMoveIsNotMarkedAsTheLastMove() {
        launch(after(8, legal = listOf("e1g1"))) { after(9) }
        holdReply()

        board.tap("e1", "g1")

        board.awaitStatus("Checking your action…")
        assertShows(9)
        board.assertSquare("g1", "g1, White king", "Not confirmed")
        assertMarked("f8", "g7")

        service.mayAnswer.countDown()
        board.awaitStatus("Black to move.")
        assertMarked("e1", "g1")
    }

    /** The board shows the position after [ply] of the game's moves. */
    private fun assertShows(ply: Int) = assertEquals(PLIES[ply].placement, placement())

    /** The pieces on the board as its squares are read, as a FEN writes them. */
    private fun placement(): String = (7 downTo 0).joinToString("/") { rank ->
        (0..7).joinToString("") { file ->
            val name = Square(file, rank).name
            val spoken = board.square(name).fetchSemanticsNode()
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

    /** Only these squares have the last move's mark. */
    private fun assertMarked(vararg squares: String) {
        val shown = squareColours()
        val plain = shown.entries.groupBy({ Square.of(it.key).isLight }, { it.value })
            .mapValues { (_, colours) ->
                colours.groupingBy { it }.eachCount().maxBy { it.value }.key
            }
        val marked = shown.filter { (name, colour) -> colour != plain[Square.of(name).isLight] }
        assertEquals(squares.toSet(), marked.keys)
    }

    /** Each square's own colour, near the corner that neither a piece nor a coordinate reaches. */
    private fun squareColours(): Map<String, Color> {
        val shown: PixelMap = rule.onNodeWithTag("board").captureToImage().toPixelMap()
        val origin = rule.onNodeWithTag("board").fetchSemanticsNode().positionInRoot
        val corner = with(rule.density) { 1.5.dp.toPx() }
        return Square.all.associate { square ->
            val bounds = board.square(square.name).fetchSemanticsNode().boundsInRoot
            square.name to shown[
                (bounds.right - origin.x - corner).toInt(),
                (bounds.top - origin.y + corner).toInt()
            ]
        }
    }

    /** That [actual] is [expected], to within the rounding of a colour drawn over another. */
    private fun assertColour(name: String, expected: Color, actual: Color) {
        assertEquals(name, expected.red, actual.red, 1.5f / 255)
        assertEquals(name, expected.green, actual.green, 1.5f / 255)
        assertEquals(name, expected.blue, actual.blue, 1.5f / 255)
    }

    /** Opens the board on [game], where each action gets what [react] answers. */
    private fun launch(
        game: JSONObject,
        viewport: DpSize? = null,
        react: (JSONObject) -> JSONObject? = { null }
    ) {
        service.game = game
        service.react = react
        model = onlineGameViewModel(transport = service)
        board.show(viewport) { OnlineGameScreen(model, onHome = {}) }
        awaitGame()
    }

    /** The service's game is [game] now, which the phone reads. */
    private fun show(game: JSONObject) {
        service.game = game.put("revision", service.game.getLong("revision") + 1)
        rule.runOnUiThread { model.retry() }
        awaitGame()
    }

    private fun awaitGame() {
        rule.waitUntil(BoardHarness.TIMEOUT) {
            model.uiState.value.game?.revision == service.game.getLong("revision") &&
                model.uiState.value.connection == Connection.Current
        }
        rule.waitForIdle()
        board.read()
    }

    /** The next action's reply waits until the service may answer. */
    private fun holdReply() {
        service.mayAnswer = CountDownLatch(1)
    }

    /**
     * The game after its first [ply] moves, on [seat]'s phone, where the service lists the
     * [legal] moves, such as `e1g1`.
     */
    private fun after(
        ply: Int,
        seat: Side = Side.White,
        legal: List<String> = emptyList()
    ): JSONObject {
        val toMove = if (ply % 2 == 0) "w" else "b"
        return openingGame(seat)
            .put("revision", ply + 1L)
            .put("fen", "${PLIES[ply].placement} $toMove - - 0 ${ply / 2 + 1}")
            .put("moveHistory", moves(PLIES.drop(1).take(ply).map { it.move }))
            .put("legalMoves", moves(legal))
            .put(
                "captures",
                JSONObject().put("black", JSONArray())
                    .put("white", JSONArray(TAKEN.filter { it.first <= ply }.map { it.second }))
            )
    }

    /** [moves], such as `e2e4` and `b7a8knight`, as the contract writes them. */
    private fun moves(moves: List<String>) = JSONArray(
        moves.map { move ->
            JSONObject().put("from", move.substring(0, 2)).put("to", move.substring(2, 4))
                .apply { if (move.length > 4) put("promotion", move.substring(4)) }
        }
    )

    /** One move of the game: as it is sent, as it is read out, and the pieces after it. */
    private class Ply(val move: String, val spoken: String, val placement: String)

    private companion object {
        /** The opening position, then each move of the contract's game (`move-history-*`). */
        val PLIES = """
            -         | Opening position.       | rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR
            e2e4      | White pawn, e2 to e4.   | rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR
            d7d5      | Black pawn, d7 to d5.   | rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR
            e4d5      | White pawn, e4 to d5.   | rnbqkbnr/ppp1pppp/8/3P4/8/8/PPPP1PPP/RNBQKBNR
            g8f6      | Black knight, g8 to f6. | rnbqkb1r/ppp1pppp/5n2/3P4/8/8/PPPP1PPP/RNBQKBNR
            g1f3      | White knight, g1 to f3. | rnbqkb1r/ppp1pppp/5n2/3P4/8/5N2/PPPP1PPP/RNBQKB1R
            g7g6      | Black pawn, g7 to g6.   | rnbqkb1r/ppp1pp1p/5np1/3P4/8/5N2/PPPP1PPP/RNBQKB1R
            f1e2      | White bishop, f1 to e2. | rnbqkb1r/ppp1pp1p/5np1/3P4/8/5N2/PPPPBPPP/RNBQK2R
            f8g7      | Black bishop, f8 to g7. | rnbqk2r/ppp1ppbp/5np1/3P4/8/5N2/PPPPBPPP/RNBQK2R
            e1g1      | White king, e1 to g1.   | rnbqk2r/ppp1ppbp/5np1/3P4/8/5N2/PPPPBPPP/RNBQ1RK1
            c7c5      | Black pawn, c7 to c5.   | rnbqk2r/pp2ppbp/5np1/2pP4/8/5N2/PPPPBPPP/RNBQ1RK1
            d5c6      | White pawn, d5 to c6.   | rnbqk2r/pp2ppbp/2P2np1/8/8/5N2/PPPPBPPP/RNBQ1RK1
            e8g8      | Black king, e8 to g8.   | rnbq1rk1/pp2ppbp/2P2np1/8/8/5N2/PPPPBPPP/RNBQ1RK1
            c6b7      | White pawn, c6 to b7.   | rnbq1rk1/pP2ppbp/5np1/8/8/5N2/PPPPBPPP/RNBQ1RK1
            h7h6      | Black pawn, h7 to h6.   | rnbq1rk1/pP2ppb1/5npp/8/8/5N2/PPPPBPPP/RNBQ1RK1
            b7a8knight | White pawn, b7 to a8.   | Nnbq1rk1/p3ppb1/5npp/8/8/5N2/PPPPBPPP/RNBQ1RK1
        """.trim().lines().map { line ->
            val (move, spoken, placement) = line.split("|").map(String::trim)
            Ply(move, spoken, placement)
        }

        /** What White takes, and the move it takes it with. */
        val TAKEN = listOf(3 to "pawn", 11 to "pawn", 13 to "pawn", 15 to "rook")
    }
}
