package md.alasdair.cute.onlinegame

import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.toFen
import md.alasdair.cute.localgame.data.MatchScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The draw offer and its decline as the reply seam's own values. */
class OnlineReplyDrawTest {
    @Test
    fun `an open draw offer keeps its identity and both seats while the game is played`() {
        val offered = OnlineReply.snapshot(
            base.copy(
                state = "playing",
                pendingDraw = WireDraw("offer-1", "white", "black"),
                legalMoves = listOf(WireMove("g1", "f3", null)),
                offerDrawAvailable = false
            )
        )

        assertEquals(Snapshot.State.Playing, offered.state)
        assertEquals(PendingDraw("offer-1", Side.White, Side.Black), offered.pendingDraw)
        assertEquals(listOf(Move(Square.of("g1"), Square.of("f3"))), offered.legalMoves)
        assertFalse(offered.offerDrawAvailable)
        assertFalse(offered.drawDeclined)
        assertTrue(offered.canLeaveMatch)
    }

    @Test
    fun `a declined offer is translated apart from offer availability`() {
        val declined = OnlineReply.snapshot(
            base.copy(drawDeclined = true, offerDrawAvailable = true)
        )

        assertTrue(declined.drawDeclined)
        assertTrue(declined.offerDrawAvailable)
        assertNull(declined.pendingDraw)
    }

    @Test
    fun `an agreed draw is a drawn game with half the stake to each side`() {
        val ended = OnlineReply.snapshot(
            base.copy(
                state = "betweenGames",
                result = WireResult(null, "agreedDraw", 1, 1),
                offerDrawAvailable = false
            )
        )

        assertEquals(GameResult(null, EndReason.AgreedDraw), ended.result)
        assertEquals(MatchScore(1, 1), ended.award)
    }

    @Test
    fun `offer availability is translated`() {
        assertTrue(OnlineReply.snapshot(base.copy(offerDrawAvailable = true)).offerDrawAvailable)
        assertFalse(OnlineReply.snapshot(base.copy(offerDrawAvailable = false)).offerDrawAvailable)
    }

    @Test(expected = UntranslatableReplyException::class)
    fun `an unknown draw offerer is untranslatable`() {
        OnlineReply.snapshot(
            base.copy(pendingDraw = WireDraw("offer-1", "red", "black"))
        )
    }

    @Test(expected = UntranslatableReplyException::class)
    fun `an open offer without its identity is untranslatable`() {
        OnlineReply.snapshot(base.copy(pendingDraw = WireDraw(" ", "white", "black")))
    }

    /** The state before contract 6.0.0, when an offer stopped play. */
    @Test(expected = UntranslatableReplyException::class)
    fun `a game awaiting a draw answer is no longer a state`() {
        OnlineReply.snapshot(base.copy(state = "awaitingDraw"))
    }

    @Test(expected = UntranslatableReplyException::class)
    fun `an agreed draw with a winner is untranslatable`() {
        OnlineReply.snapshot(
            base.copy(
                state = "betweenGames",
                result = WireResult("white", "agreedDraw", 2, 0)
            )
        )
    }

    private companion object {
        val base = WireGame(
            id = "game-1",
            revision = 2,
            state = "playing",
            fen = Position.Opening.toFen(),
            inCheck = false,
            stake = 1,
            nextDoubler = null,
            whiteCaptures = emptyList(),
            blackCaptures = emptyList(),
            legalMoves = emptyList(),
            match = openingMatch("match-1")
        )
    }
}
