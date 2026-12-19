package md.alasdair.cute.onlinegame

import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.positionFromFen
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
        queuedMove: Move? = null,
        // As the service says: on White's turn while playing, until this turn's offer is used.
        offerDrawAvailable: Boolean =
            state == Snapshot.State.Playing && position.sideToMove == Side.White
    ) = OnlineGameState(
        game = Snapshot(
            "game", match, 1, state, position, inCheck, stake, nextDoubler, CAPTURES,
            legalMoves, pendingDouble, result = result, pendingAutomatic = pendingAutomatic,
            automaticOutcome = automaticOutcome, names = SeatNames("Ada", "Grace"),
            pendingDraw = pendingDraw, queuedMove = queuedMove,
            offerDrawAvailable = offerDrawAvailable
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

    /** White offered a draw and may queue a move. */
    fun youOfferedDraw() = game(
        state = Snapshot.State.AwaitingDraw,
        legalMoves = OPENING_MOVES,
        pendingDraw = PendingDraw(offerer = Side.White, responder = Side.Black)
    )

    /** White offered a draw and queued g1 to f3. */
    fun youQueued() = game(
        state = Snapshot.State.AwaitingDraw,
        pendingDraw = PendingDraw(offerer = Side.White, responder = Side.Black),
        queuedMove = Move(Square.of("g1"), Square.of("f3"))
    )

    /** Black offered a draw; White answers. */
    fun theyOfferedDraw() = game(
        state = Snapshot.State.AwaitingDraw,
        position = AFTER_E4,
        pendingDraw = PendingDraw(offerer = Side.Black, responder = Side.White)
    )

    /** Black declined White's draw offer: White is on move with the offer used. */
    fun drawDeclined() = game(legalMoves = OPENING_MOVES, offerDrawAvailable = false)

    /** As [drawDeclined], after White's queue came too late. */
    fun queueTooLate() = drawDeclined().copy(queueMoveTooLate = true)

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

    /** [state] with the longest names the service allows on both Seats. */
    fun withLongNames(state: OnlineGameState) =
        state.copy(game = state.game?.copy(names = SeatNames(LONG_WHITE, LONG_BLACK)))

    fun promoting() = game(
        position = positionFromFen("4k3/P7/8/8/8/8/8/4K3 w - - 0 1"),
        legalMoves = listOf(PieceType.Queen, PieceType.Rook, PieceType.Bishop, PieceType.Knight)
            .map { Move(Square.of("a7"), Square.of("a8"), it) }
    )

    const val LONG_WHITE = "Wilhelmina Ashworth"
    const val LONG_BLACK = "Bartholomew Ashworth"
    val MATCH = OnlineMatch("match", MatchScore.TARGET, MatchScore.Zero, null, null)
    val SHORT_PHONE = ShortPhoneTest.SHORT_PHONE
    val AFTER_E4 =
        positionFromFen("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1")
    val OPENING_MOVES = listOf(
        Move(Square.of("e2"), Square.of("e3")),
        Move(Square.of("e2"), Square.of("e4"))
    )
    val CAPTURES = Captures(white = listOf(PieceType.Pawn), black = emptyList())
}
