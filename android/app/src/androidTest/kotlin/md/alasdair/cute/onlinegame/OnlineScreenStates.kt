package md.alasdair.cute.onlinegame

import kotlin.time.Duration.Companion.ZERO
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.game.Took
import md.alasdair.cute.localgame.ShortPhoneTest
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.MatchScore

/** The online game screen's states, from White's phone, as the service sends them. */
internal object OnlineScreenStates {
    fun game(
        state: Snapshot.State = Snapshot.State.Playing,
        position: Position = Position.Opening,
        stake: Int = 1,
        legalMoves: List<Move> = emptyList(),
        inCheck: Boolean = false,
        nextDoubler: Side? = null,
        pendingDouble: PendingDouble? = null,
        result: GameResult? = null,
        pendingAutomatic: PendingAutomatic? = null,
        automaticOutcome: AutomaticOutcome? = null,
        match: OnlineMatch = MATCH.copy(
            ready = MatchReadiness(white = false, black = false)
                .takeIf { state == Snapshot.State.BetweenGames }
        ),
        pendingDraw: PendingDraw? = null,
        // As the service says: on White's turn while playing, until this turn's offer is used.
        offerDrawAvailable: Boolean =
            state == Snapshot.State.Playing && position.sideToMove == Side.White,
        drawDeclined: Boolean = false
    ) = OnlineGameState(
        game = Snapshot(
            "game", match, 1, state, position, inCheck, stake, nextDoubler, CAPTURES,
            legalMoves, pendingDouble, result = result, pendingAutomatic = pendingAutomatic,
            automaticOutcome = automaticOutcome, names = SeatNames("Ada", "Grace"),
            pendingDraw = pendingDraw, offerDrawAvailable = offerDrawAvailable,
            drawDeclined = drawDeclined
        ),
        seat = Side.White,
        connection = Connection.Current
    )

    fun yourMove(stake: Int = 1) = game(stake = stake, legalMoves = OPENING_MOVES)

    fun theirMove() = game(position = AFTER_E4)

    fun youDoubled() = game(
        state = Snapshot.State.AwaitingDouble,
        pendingDouble = PendingDouble(Side.White, Side.Black)
    )

    fun theyDoubled() = game(
        state = Snapshot.State.AwaitingDouble,
        position = AFTER_E4,
        pendingDouble = PendingDouble(Side.Black, Side.White)
    )

    /** Black's double at 32, the longest double to answer. */
    fun doubledTo64() = game(
        state = Snapshot.State.AwaitingDouble,
        position = AFTER_E4,
        stake = 32,
        pendingDouble = PendingDouble(Side.Black, Side.White)
    )

    fun declined() = game(
        state = Snapshot.State.BetweenGames,
        position = AFTER_E4,
        result = GameResult(Side.Black, EndReason.DoubleDeclined)
    )

    /** You declined a double that took Black to 15: the match is over. */
    fun declinedEndingTheMatch() = game(
        state = Snapshot.State.MatchOver,
        position = AFTER_E4,
        result = GameResult(Side.Black, EndReason.DoubleDeclined),
        match = MATCH.copy(
            score = MatchScore(whiteHalves = 4, blackHalves = 30),
            result = MatchResult(Side.Black, MatchResult.Reason.TargetReached)
        )
    )

    fun automatic(answer: AutomaticAnswer?) = game(
        state = Snapshot.State.AwaitingAutomatic,
        position = AFTER_E4,
        pendingAutomatic = PendingAutomatic("decision", 1, 2, answer)
    )

    /** An automatic double from 32, the longest there is. */
    fun automaticAt32(answer: AutomaticAnswer?) = game(
        state = Snapshot.State.AwaitingAutomatic,
        position = AFTER_E4,
        stake = 32,
        pendingAutomatic = PendingAutomatic("decision", 32, 64, answer)
    )

    fun bothContinued() = game(
        position = AFTER_E4,
        stake = 2,
        automaticOutcome = AutomaticOutcome(
            2,
            AutomaticAnswer.Continue,
            AutomaticAnswer.Continue,
            AutomaticOutcome.Outcome.BothContinued
        )
    )

    /** Both continued earlier; now Black took White's double while White is in check. */
    fun tookInCheckAfterBothContinued() = inCheck().let {
        it.copy(
            game = it.game?.copy(
                stake = 4,
                nextDoubler = Side.Black,
                automaticOutcome = bothContinued().game?.automaticOutcome
            ),
            took = Took(Side.Black, 4)
        )
    }

    fun stopped() = game(
        state = Snapshot.State.BetweenGames,
        position = AFTER_E4,
        result = GameResult(Side.White, EndReason.OpponentStopped),
        automaticOutcome = AutomaticOutcome(
            2,
            AutomaticAnswer.Continue,
            AutomaticAnswer.Stop,
            AutomaticOutcome.Outcome.WhiteContinued
        )
    )

    /** Black alone continued at 32: the longest result, with Black's Next game as given. */
    fun stoppedAlone(theyAreReady: Boolean) = game(
        state = Snapshot.State.BetweenGames,
        position = AFTER_E4,
        stake = 32,
        result = GameResult(Side.Black, EndReason.OpponentStopped),
        match = MATCH.copy(ready = MatchReadiness(white = false, black = theyAreReady))
    )

    fun inCheck() = game(
        position = positionFromFen("4r1k1/8/8/8/8/8/8/4K3 w - - 0 1"),
        inCheck = true,
        legalMoves = listOf(Move(Square.of("e1"), Square.of("d1")))
    )

    /** White, at the bottom, mated on the back rank: Black wins. */
    fun mated() = game(
        state = Snapshot.State.BetweenGames,
        position = positionFromFen("6k1/8/8/8/8/8/5PPP/r5K1 w - - 0 1"),
        inCheck = true,
        result = GameResult(Side.Black, EndReason.Checkmate)
    )

    /** White offered a draw on its own turn and hasn't moved yet. */
    fun youOfferedDraw() = game(
        legalMoves = OPENING_MOVES,
        pendingDraw = WHITES_OFFER,
        offerDrawAvailable = false
    )

    /** White offered a draw, then moved, giving check: Black is on move. */
    fun youOfferedDrawThenChecked() = game(
        position = BLACK_IN_CHECK,
        inCheck = true,
        pendingDraw = WHITES_OFFER
    )

    /** Black offered a draw on its own turn; White can answer. */
    fun theyOfferedDraw() = game(position = AFTER_E4, pendingDraw = BLACKS_OFFER)

    /** Black offered a draw, then moved, giving check: White is on move and can answer. */
    fun theyOfferedDrawThenChecked() = inCheck().let {
        it.copy(game = it.game?.copy(pendingDraw = BLACKS_OFFER, offerDrawAvailable = false))
    }

    /** Black declined White's draw offer before White moved: White is still on move. */
    fun drawDeclined() =
        game(legalMoves = OPENING_MOVES, offerDrawAvailable = false, drawDeclined = true)

    /** Black declined White's draw offer with a move that gives check. */
    fun drawDeclinedInCheck() = inCheck().let {
        it.copy(game = it.game?.copy(drawDeclined = true))
    }

    /** Between games, White's Next game confirmed and Black's not: White waits. */
    fun youAreReady() = game(
        state = Snapshot.State.BetweenGames,
        position = AFTER_E4,
        result = GameResult(Side.Black, EndReason.DoubleDeclined),
        match = MATCH.copy(ready = MatchReadiness(white = true, black = false))
    )

    /** White won the match: Black resigned a game that took White to 15. */
    fun matchWon() = game(
        state = Snapshot.State.MatchOver,
        position = AFTER_E4,
        result = GameResult(Side.White, EndReason.Resignation),
        match = MATCH.copy(
            score = MatchScore(whiteHalves = 30, blackHalves = 29),
            result = MatchResult(Side.White, MatchResult.Reason.TargetReached)
        )
    )

    /** Black left the match: White wins it by concession, with no game result. */
    fun wonByConcession() = game(
        state = Snapshot.State.MatchOver,
        position = AFTER_E4,
        match = MATCH.copy(result = MatchResult(Side.White, MatchResult.Reason.Concession))
    )

    /** White's running Clock reached zero on this phone, before the service says so. */
    fun atZero() = yourMove().withClocks(
        Clocks(ZERO, 8.minutes, Clocks.Counting(Side.White, TestTimeSource().markNow()))
    )

    /** White ran out of time: Black wins. */
    fun lostOnTime() = game(
        state = Snapshot.State.BetweenGames,
        result = GameResult(Side.Black, EndReason.OutOfTime)
    ).withClocks(Clocks(ZERO, 8.minutes))

    /** This state with [clocks]. */
    fun OnlineGameState.withClocks(clocks: Clocks) = copy(game = game?.copy(clocks = clocks))

    /** [state] with the longest names the service allows on both Seats. */
    fun withLongNames(state: OnlineGameState) =
        state.copy(game = state.game?.copy(names = SeatNames(LONG_WHITE, LONG_BLACK)))

    /**
     * [side]'s strip with the most it ever holds beside the opponent's [name]: a total of 39½, the
     * cube and the first [count] of all fifteen pieces it can capture, with a lead of 39 at once.
     */
    fun crowded(side: Side, name: String, count: Int = ALL_PIECES.size) = yourMove(stake = 4).let {
        val captures = ALL_PIECES.take(count)
        val takenBare = when (side) {
            Side.White -> "4k3/8/8/8/8/8/PPPPPPPP/RNBQKBNR w - - 0 1"
            Side.Black -> "rnbqkbnr/pppppppp/8/8/8/8/8/4K3 w - - 0 1"
        }
        it.copy(
            game = it.game?.copy(
                position = if (count > 0) positionFromFen(takenBare) else Position.Opening,
                nextDoubler = side,
                captures = Captures(
                    white = captures.takeIf { side == Side.White }.orEmpty(),
                    black = captures.takeIf { side == Side.Black }.orEmpty()
                ),
                match = MATCH.copy(score = MatchScore(whiteHalves = 79, blackHalves = 79)),
                names = SeatNames("Ada", name)
            )
        )
    }

    fun promoting() = game(
        position = positionFromFen("4k3/P7/8/8/8/8/8/4K3 w - - 0 1"),
        legalMoves = listOf(PieceType.Queen, PieceType.Rook, PieceType.Bishop, PieceType.Knight)
            .map { Move(Square.of("a7"), Square.of("a8"), it) }
    )

    /** Black's draw offer is open while White can promote on a8. */
    fun theyOfferedDrawWhilePromoting() = promoting().let {
        it.copy(game = it.game?.copy(pendingDraw = BLACKS_OFFER, offerDrawAvailable = false))
    }

    const val LONG_WHITE = "Wilhelmina Ashworth"
    const val LONG_BLACK = "Bartholomew Ashworth"
    val ALL_PIECES = List(8) { PieceType.Pawn } + List(2) { PieceType.Knight } +
        List(2) { PieceType.Bishop } + List(2) { PieceType.Rook } + PieceType.Queen
    val MATCH = OnlineMatch("match", MatchScore.TARGET, MatchScore.Zero, null, null)
    val SHORT_PHONE = ShortPhoneTest.SHORT_PHONE
    private val WHITES_OFFER = PendingDraw("offer-1", Side.White, Side.Black)
    private val BLACKS_OFFER = PendingDraw("offer-1", Side.Black, Side.White)
    val BLACK_IN_CHECK = positionFromFen("4k3/8/8/8/8/8/8/4R1K1 b - - 1 1")
    val AFTER_E4 =
        positionFromFen("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1")
    val OPENING_MOVES = listOf(
        Move(Square.of("e2"), Square.of("e3")),
        Move(Square.of("e2"), Square.of("e4"))
    )

    /** Actions of this phone's that the service hasn't confirmed. */
    val RESIGNATION_SENT = OnlineAction("action", 1, kind = "resign", gameId = "game")
    val MOVE_SENT = OnlineAction("action", 1, "e2", "e4", gameId = "game")

    val CAPTURES = Captures(white = listOf(PieceType.Pawn), black = emptyList())
}
