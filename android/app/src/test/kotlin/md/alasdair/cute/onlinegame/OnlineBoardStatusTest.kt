package md.alasdair.cute.onlinegame

import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.localgame.BoardStatus
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.MatchScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The online board's status for this phone's Seat, from the Game the service confirmed. */
class OnlineBoardStatusTest {
    @Test
    fun `the offerer waits for the responder, who is asked to answer`() {
        val offered = snapshot(
            Snapshot.State.AwaitingDouble,
            pendingDouble = PendingDouble(offerer = Side.White, responder = Side.Black)
        )

        assertEquals(BoardStatus.WaitingForAnswer(Side.Black), offered.status(Side.White))
        assertEquals(BoardStatus.AnswerDouble(Side.Black), offered.status(Side.Black))
    }

    @Test
    fun `a finished Game gives its result to both Seats`() {
        val declined = GameResult(Side.Black, EndReason.DoubleDeclined)
        val finished = snapshot(Snapshot.State.MatchOver, result = declined)

        assertEquals(BoardStatus.Finished(declined), finished.status(Side.White))
        assertEquals(BoardStatus.Finished(declined), finished.status(Side.Black))
    }

    /** Check is what the service says, not worked out on the phone. */
    @Test
    fun `play gives the side to move and the service's check`() {
        val afterE4 =
            positionFromFen("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1")

        assertEquals(
            BoardStatus.ToMove(Side.Black, inCheck = false),
            snapshot(Snapshot.State.Playing, afterE4, inCheck = false).status(Side.White)
        )
        assertEquals(
            BoardStatus.ToMove(Side.Black, inCheck = true),
            snapshot(Snapshot.State.Playing, afterE4, inCheck = true).status(Side.White)
        )
    }

    @Test
    fun `a Game waiting for an opponent has no status`() {
        assertNull(snapshot(Snapshot.State.Waiting, position = null).status(Side.White))
    }

    /** Neither Seat can move while an automatic decision waits, so no turn or check is announced. */
    @Test
    fun `a Game paused for an automatic decision has no status`() {
        assertNull(snapshot(Snapshot.State.AwaitingAutomatic, inCheck = true).status(Side.White))
        assertNull(snapshot(Snapshot.State.AwaitingAutomatic, inCheck = true).status(Side.Black))
    }

    /** No ordinary move is legal while a draw waits, so no turn or check is announced. */
    @Test
    fun `a Game awaiting a draw answer has no turn status`() {
        val offered = snapshot(
            Snapshot.State.AwaitingDraw,
            pendingDraw = PendingDraw(Side.White, Side.Black)
        )
        assertNull(offered.status(Side.White))
        assertNull(offered.status(Side.Black))
    }

    private fun snapshot(
        state: Snapshot.State,
        position: Position? = Position.Opening,
        inCheck: Boolean? = false,
        pendingDouble: PendingDouble? = null,
        pendingDraw: PendingDraw? = null,
        result: GameResult? = null
    ) = Snapshot(
        id = "game-example",
        match = openingMatch("match-1"),
        revision = 3,
        state = state,
        position = position,
        inCheck = inCheck,
        stake = 1,
        nextDoubler = null,
        captures = Captures.None,
        legalMoves = emptyList(),
        pendingDouble = pendingDouble,
        pendingDraw = pendingDraw,
        result = result,
        award = result?.let { MatchScore(blackHalves = 2) }
    )
}
