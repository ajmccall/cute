package md.alasdair.cute.onlinegame

import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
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

/** The draw offer and queued move as the reply seam's own values. */
class OnlineReplyDrawTest {
    @Test
    fun `an awaiting draw game keeps its shared offer and private queue`() {
        val offered = OnlineReply.snapshot(
            base.copy(
                state = "awaitingDraw",
                pendingDraw = WireDraw("white", "black"),
                queuedMove = WireMove("g1", "f3", null),
                legalMoves = listOf(WireMove("g1", "f3", null)),
                offerDrawAvailable = false
            )
        )

        assertEquals(Snapshot.State.AwaitingDraw, offered.state)
        assertEquals(PendingDraw(Side.White, Side.Black), offered.pendingDraw)
        assertEquals(Move(Square.of("g1"), Square.of("f3")), offered.queuedMove)
        assertFalse(offered.offerDrawAvailable)
        assertTrue(offered.canLeaveMatch)
    }

    @Test
    fun `an awaiting draw game without a queue has no queued move`() {
        val offered = OnlineReply.snapshot(
            base.copy(
                state = "awaitingDraw",
                pendingDraw = WireDraw("black", "white"),
                queuedMove = null,
                offerDrawAvailable = false
            )
        )

        assertEquals(PendingDraw(Side.Black, Side.White), offered.pendingDraw)
        assertNull(offered.queuedMove)
    }

    @Test
    fun `a queued promotion keeps its chosen piece`() {
        val queued = OnlineReply.snapshot(
            base.copy(
                state = "awaitingDraw",
                pendingDraw = WireDraw("white", "black"),
                queuedMove = WireMove("a7", "a8", "knight")
            )
        )

        assertEquals(
            Move(Square.of("a7"), Square.of("a8"), PieceType.Knight),
            queued.queuedMove
        )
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
            base.copy(state = "awaitingDraw", pendingDraw = WireDraw("red", "black"))
        )
    }

    @Test(expected = UntranslatableReplyException::class)
    fun `a queued move from no square is untranslatable`() {
        OnlineReply.snapshot(
            base.copy(
                state = "awaitingDraw",
                pendingDraw = WireDraw("white", "black"),
                queuedMove = WireMove("z9", "a8", null)
            )
        )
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
