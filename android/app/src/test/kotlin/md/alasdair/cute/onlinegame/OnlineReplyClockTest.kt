package md.alasdair.cute.onlinegame

import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.toFen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each Seat's Clock and a loss on time as the reply seam's own values (contract: Clocks). */
class OnlineReplyClockTest {
    private val time = TestTimeSource()

    @Test
    fun `the running Clock counts down from the reply's arrival, and the other keeps its time`() {
        val clocks = clocksOf(white = 587_655, black = 600_000, running = "black")

        time += 10.seconds

        assertEquals(587_655.milliseconds, clocks.left(Side.White))
        assertEquals(590.seconds, clocks.left(Side.Black))
        assertFalse(clocks.ranOut)
    }

    @Test
    fun `no Clock counts down while none runs`() {
        val clocks = clocksOf(white = 600_000, black = 600_000, running = null)

        time += 20.minutes

        assertEquals(10.minutes, clocks.left(Side.White))
        assertEquals(10.minutes, clocks.left(Side.Black))
        assertFalse(clocks.ranOut)
    }

    @Test
    fun `the running Clock stops at zero`() {
        val clocks = clocksOf(white = 5_000, black = 9_000, running = "white")

        time += 4_999.milliseconds
        assertFalse(clocks.ranOut)
        time += 1.milliseconds
        assertTrue(clocks.ranOut)
        time += 1.minutes

        assertEquals(0.seconds, clocks.left(Side.White))
        assertEquals(9.seconds, clocks.left(Side.Black))
    }

    @Test
    fun `part seconds round up, so a Clock reads zero only when no time is left`() {
        // The contract's clock-black-running: White reads 9:48 beside Black's 10:00.
        val clocks = clocksOf(white = 587_655, black = 600_000, running = "black")
        assertEquals(588, clocks.secondsLeft(Side.White))
        assertEquals(600, clocks.secondsLeft(Side.Black))

        time += 1.milliseconds
        assertEquals("9:59.999 still reads 10:00", 600, clocks.secondsLeft(Side.Black))
        time += 599_998.milliseconds
        assertEquals("a millisecond left reads 0:01", 1, clocks.secondsLeft(Side.Black))
        time += 1.milliseconds
        assertEquals(0, clocks.secondsLeft(Side.Black))
    }

    @Test
    fun `a loss on time is a win for the other Seat, with its award`() {
        val ended = OnlineReply.snapshot(
            game(WireClocks(41_000, 0, null, time.markNow())).copy(
                state = "betweenGames",
                stake = 2,
                result = WireResult("white", "outOfTime", 4, 0)
            )
        )

        assertEquals(GameResult(Side.White, EndReason.OutOfTime), ended.result)
        assertEquals(0.seconds, ended.clocks.left(Side.Black))
        assertFalse("a finished game has no running Clock", ended.clocks.ranOut)
    }

    @Test(expected = UntranslatableReplyException::class)
    fun `a loss on time without a winner is untranslatable`() {
        OnlineReply.snapshot(
            game(WireClocks(0, 0, null, time.markNow())).copy(
                state = "betweenGames",
                result = WireResult(null, "outOfTime", 1, 1)
            )
        )
    }

    @Test(expected = UntranslatableReplyException::class)
    fun `a Clock running for neither Seat's colour is untranslatable`() {
        clocksOf(white = 1, black = 1, running = "red")
    }

    @Test(expected = UntranslatableReplyException::class)
    fun `a Clock below zero is untranslatable`() {
        clocksOf(white = -1, black = 1, running = null)
    }

    private fun clocksOf(white: Long, black: Long, running: String?): Clocks =
        OnlineReply.snapshot(game(WireClocks(white, black, running, time.markNow()))).clocks

    private fun game(clocks: WireClocks) = WireGame(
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
        moveHistory = emptyList(),
        clocks = clocks,
        match = openingMatch("match-1")
    )
}
