package md.alasdair.cute.onlinegame

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import md.alasdair.cute.localgame.MainDispatcherRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** The Online game destination: the Seat's Game, and what takes its place when it is removed. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineGameDestinationTest {
    @get:Rule val main = MainDispatcherRule()

    private val phone = OnlinePhone(StandardTestDispatcher(main.dispatcher.scheduler))

    private fun joined(pending: PendingJoin) = JoinResult.Joined(
        OnlineSeat(pending.baseUrl, "game-2", pending.credential),
        reply("game-2")
    )

    @Test
    fun `the destination shows the Seat's Game at once, without reading the Seat again`() =
        runTest {
            phone.seats.saved = SEAT
            val online = phone.launch()
            online.load()
            phone.seats.unreadable = true

            val destination = OnlineGameSeatViewModel(online)
            assertEquals(OnlineEntryState.Ready(SEAT), destination.uiState.value)
            advanceUntilIdle()

            assertEquals(OnlineEntryState.Ready(SEAT), destination.uiState.value)
        }

    @Test
    fun `a destination that finds no Seat held reads what is saved`() = runTest {
        phone.seats.saved = SEAT

        val destination = OnlineGameSeatViewModel(phone.launch())
        assertEquals(OnlineEntryState.Checking, destination.uiState.value)
        advanceUntilIdle()

        assertEquals(OnlineEntryState.Ready(SEAT), destination.uiState.value)
    }

    @Test
    fun `Join game on a removed Game's board discards the Seat and offers Join game there`() =
        runTest {
            phone.seats.saved = SEAT
            val online = phone.launch()
            online.load()
            val destination = OnlineGameSeatViewModel(online)

            destination.removeConfirmedSeat(SEAT)
            assertEquals(OnlineEntryState.Checking, destination.uiState.value)
            advanceUntilIdle()

            assertEquals(OnlineEntryState.NoSeat, destination.uiState.value)
            assertNull(phone.seats.saved)
        }

    @Test
    fun `a join confirmed in the destination shows the new Game there`() = runTest {
        phone.seats.saved = SEAT
        phone.service.answer = ::joined
        val online = phone.launch()
        online.load()
        val destination = OnlineGameSeatViewModel(online)
        destination.removeConfirmedSeat(SEAT)
        advanceUntilIdle()
        val shown = mutableListOf<OnlineEntryState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            destination.uiState.toList(shown)
        }

        destination.join("invite-2")
        advanceUntilIdle()

        val seat =
            OnlineSeat(OnlinePhone.ADDRESS, "game-2", phone.service.joins.single().credential)
        assertEquals(
            listOf(
                OnlineEntryState.NoSeat,
                OnlineEntryState.JoinChecking,
                OnlineEntryState.Ready(seat)
            ),
            shown
        )
        assertEquals(reply("game-2").game, OnlineGameViewModel("game-2", online).uiState.value.game)
    }

    @Test
    fun `a Seat that cannot be discarded offers Retry, which shows its Game again`() = runTest {
        phone.seats.saved = SEAT
        val online = phone.launch()
        online.load()
        val destination = OnlineGameSeatViewModel(online)
        phone.seats.unreadable = true

        destination.removeConfirmedSeat(SEAT)
        advanceUntilIdle()
        assertEquals(OnlineEntryState.Unreadable, destination.uiState.value)

        phone.seats.unreadable = false
        destination.retry()
        advanceUntilIdle()

        assertEquals(OnlineEntryState.Ready(SEAT), destination.uiState.value)
    }

    @Test
    fun `the Online game opens on the board its join confirmed, as the Seat it won`() = runTest {
        phone.service.answer = ::joined
        val online = phone.launch()
        online.join("invite-2")

        val game = OnlineGameViewModel("game-2", online).uiState.value

        assertEquals(reply("game-2").game, game.game)
        assertEquals("black", game.seat)
    }

    @Test
    fun `an action left unresolved is sent again when the Online game opens, then cleared`() =
        runTest {
            phone.seats.saved = SEAT.copy(pending = ACTION)
            phone.service.game = reply("game-1")
            val online = phone.launch()
            online.load()

            val game = OnlineGameViewModel("game-1", online)
            assertEquals(Connection.ActionPending, game.uiState.value.connection)
            advanceUntilIdle()

            assertEquals(listOf(ACTION), phone.service.actions)
            assertEquals(SEAT, phone.seats.saved)
            assertEquals(Connection.Current, game.uiState.value.connection)
        }

    @Test
    fun `an action that cannot be saved is not sent`() = runTest {
        phone.seats.saved = SEAT
        phone.service.game = reply("game-1")
        val online = phone.launch()
        online.load()
        val game = OnlineGameViewModel("game-1", online)
        game.refresh()
        phone.seats.failsSaves = true

        game.move(LegalMove("e2", "e4", null))
        advanceUntilIdle()

        assertEquals(emptyList<MoveAction>(), phone.service.actions)
        assertEquals(Connection.Disconnected, game.uiState.value.connection)
    }

    private companion object {
        val SEAT = OnlineSeat(OnlinePhone.ADDRESS, "game-1", "seat-credential")
        val ACTION = MoveAction("action-1", 1, "e2", "e4")

        fun reply(gameId: String) = ServiceReply.Game(
            "black",
            Snapshot(
                gameId, 1, "playing",
                "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", false, 1, null,
                emptyList(), emptyList(), listOf(LegalMove("e2", "e4", null))
            ),
            null
        )
    }
}
