package md.alasdair.cute.onlinegame

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.game.Took
import md.alasdair.cute.localgame.MainDispatcherRule
import md.alasdair.cute.localgame.data.Captures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/**
 * Who took the last double, as each phone sees it from the take until the next move
 * (online-game#C10): the taker from its own answer's reply, the offerer from its next refresh.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineTookTest {
    @get:Rule val main = MainDispatcherRule()

    private val phone = OnlinePhone(StandardTestDispatcher(main.dispatcher.scheduler))

    @Test
    fun `the taker's phone shows the take from its own answer until the next move`() = runTest {
        val game = open(offered(Side.Black))
        phone.service.actAnswer = { taken(Side.Black) }

        game.answerDouble(true)
        advanceUntilIdle()
        assertEquals(Took(Side.Black, 2), game.uiState.value.took)

        phone.service.lookupAnswer = { _, _ -> taken(Side.Black) }
        game.refresh()
        advanceUntilIdle()
        assertEquals(Took(Side.Black, 2), game.uiState.value.took)

        phone.service.lookupAnswer = { _, _ -> taken(Side.Black, AFTER_E4) }
        game.refresh()
        advanceUntilIdle()
        assertNull(game.uiState.value.took)
    }

    @Test
    fun `the offerer's phone shows the take when a refresh brings it`() = runTest {
        val game = open(offered(Side.White))

        phone.service.lookupAnswer = { _, _ -> taken(Side.White) }
        game.refresh()
        advanceUntilIdle()

        assertEquals(Took(Side.Black, 2), game.uiState.value.took)
    }

    @Test
    fun `a phone that never saw the offer shows no take`() = runTest {
        val game = open(taken(Side.White))

        assertNull(game.uiState.value.took)
    }

    private suspend fun TestScope.open(reply: ServiceReply.Game): OnlineGameViewModel {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> reply }
        val online = phone.launch()
        online.load()
        return OnlineGameViewModel("game-1", online).also {
            it.refresh()
            advanceUntilIdle()
        }
    }

    /** White offered a double at one point, waiting for Black's answer, seen by [seat]. */
    private fun offered(seat: Side) = reply(
        seat,
        Snapshot.State.AwaitingDouble,
        Position.Opening,
        stake = 1,
        nextDoubler = null,
        pendingDouble = PendingDouble(Side.White, Side.Black)
    )

    /** Black took White's double: two points, White still to move at [position]. */
    private fun taken(seat: Side, position: Position = Position.Opening) =
        reply(seat, Snapshot.State.Playing, position, stake = 2, nextDoubler = Side.Black)

    private var revision = 1L

    private fun reply(
        seat: Side,
        state: Snapshot.State,
        position: Position,
        stake: Int,
        nextDoubler: Side?,
        pendingDouble: PendingDouble? = null
    ) = ServiceReply.Game(
        seat,
        Snapshot(
            "game-1", openingMatch("game-1"), revision++, state, position, false, stake,
            nextDoubler, Captures.None,
            emptyList(), pendingDouble, names = SeatNames("Ada", "Grace")
        ),
        null
    )

    private companion object {
        val AFTER_E4 =
            positionFromFen("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1")
    }
}
