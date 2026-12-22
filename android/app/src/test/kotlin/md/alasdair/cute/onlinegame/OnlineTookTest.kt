package md.alasdair.cute.onlinegame

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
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

    /** The take's message ends for good when the offer opens (online-game#C10, C55). */
    @Test
    fun `a draw offer ends the take, so its decline is what the offerer sees`() = runTest {
        val game = open(offered(Side.White))
        val offer = PendingDraw("offer-1", offerer = Side.White, responder = Side.Black)

        val replies = listOf(
            taken(Side.White) to OnlineLine.Took(Side.Black, 2),
            taken(Side.White) { it.copy(pendingDraw = offer) } to
                OnlineLine.DrawCaption(listOf(OnlineLine.YouOfferedDraw)),
            taken(Side.White) { it.copy(drawDeclined = true) } to
                OnlineLine.DrawCaption(listOf(OnlineLine.DrawDeclined))
        )
        for ((reply, message) in replies) {
            assertEquals(message, game.shows(reply))
        }
    }

    /** A double that declined the offer, then its take, come before the decline (C55). */
    @Test
    fun `a take after the decline shows until the next move, then the decline returns`() = runTest {
        val declined = { game: Snapshot -> game.copy(drawDeclined = true) }
        val game = open(offered(Side.Black, declined))

        assertEquals(OnlineLine.YouTook(2), game.shows(taken(Side.Black, change = declined)))
        assertEquals(
            OnlineLine.DrawCaption(listOf(OnlineLine.DrawDeclined)),
            game.shows(taken(Side.Black, AFTER_E4, declined))
        )
    }

    /** The first line under the headline once a refresh brings [reply]. */
    private suspend fun OnlineGameViewModel.shows(reply: ServiceReply.Game): OnlineLine {
        phone.service.lookupAnswer = { _, _ -> reply }
        refresh()
        return checkNotNull(OnlineBoardView.of(uiState.value)).above.lines.first()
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
    private fun offered(seat: Side, change: (Snapshot) -> Snapshot = { it }) = reply(
        seat,
        Snapshot.State.AwaitingDouble,
        Position.Opening,
        stake = 1,
        nextDoubler = null,
        pendingDouble = PendingDouble(Side.White, Side.Black),
        change = change
    )

    /** Black took White's double: two points, White still to move at [position]. */
    private fun taken(
        seat: Side,
        position: Position = Position.Opening,
        change: (Snapshot) -> Snapshot = { it }
    ) = reply(
        seat,
        Snapshot.State.Playing,
        position,
        stake = 2,
        nextDoubler = Side.Black,
        change = change
    )

    private var revision = 1L

    private fun reply(
        seat: Side,
        state: Snapshot.State,
        position: Position,
        stake: Int,
        nextDoubler: Side?,
        pendingDouble: PendingDouble? = null,
        change: (Snapshot) -> Snapshot
    ) = ServiceReply.Game(
        seat,
        change(
            Snapshot(
                "game-1", openingMatch("game-1"), revision++, state, position, false, stake,
                nextDoubler, Captures.None,
                emptyList(), pendingDouble, names = SeatNames("Ada", "Grace")
            )
        ),
        null
    )
}
