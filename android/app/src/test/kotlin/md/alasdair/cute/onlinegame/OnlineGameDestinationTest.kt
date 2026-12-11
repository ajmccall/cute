package md.alasdair.cute.onlinegame

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.MainDispatcherRule
import md.alasdair.cute.onlinegame.data.JoinResult
import md.alasdair.cute.onlinegame.data.JoinStep
import md.alasdair.cute.onlinegame.data.OnlineSeatStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** The Online game destination: the Seat's Game, and what takes its place when it is removed. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineGameDestinationTest {
    @get:Rule val main = MainDispatcherRule()

    private val phone = OnlinePhone(StandardTestDispatcher(main.dispatcher.scheduler))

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
    fun `a destination opened after a join's destination left offers Resume for the kept join`() =
        runTest {
            val online = phone.launch()
            online.load()
            val left = OnlineGameSeatViewModel(online)
            advanceUntilIdle()
            phone.service.answer = {
                left.viewModelScope.cancel()
                JoinResult.NoAnswer
            }
            left.join("invite-1")
            advanceUntilIdle()

            val destination = OnlineGameSeatViewModel(online)
            advanceUntilIdle()

            assertEquals(OnlineEntryState.PendingJoin, destination.uiState.value)
            assertEquals(phone.service.joins.single(), phone.pendingJoins.saved)
        }

    @Test
    fun `a destination opened after one left before its join was saved offers Join game`() =
        runTest {
            phone.seats.saved = SEAT
            val online = phone.launch()
            online.load()
            val left = OnlineGameSeatViewModel(online)
            left.removeConfirmedSeat(SEAT)
            advanceUntilIdle()
            left.join("invite-1")
            left.viewModelScope.cancel()

            val destination = OnlineGameSeatViewModel(online)
            advanceUntilIdle()

            assertEquals(OnlineEntryState.NoSeat, destination.uiState.value)
            assertNull(phone.pendingJoins.saved)
            assertEquals(emptyList<PendingJoin>(), phone.service.joins)
        }

    @Test
    fun `a destination opened after a refused Invite reads again and offers Join game`() = runTest {
        phone.service.answer = { JoinResult.Refused }
        val online = phone.launch()
        online.join("invite-1")
        assertEquals(OnlineSeatStatus.InviteRefused, online.status.value)

        val destination = OnlineGameSeatViewModel(online)
        advanceUntilIdle()

        assertEquals(OnlineEntryState.NoSeat, destination.uiState.value)
    }

    @Test
    fun `a destination opened after an unanswered join reads again and offers Resume`() = runTest {
        val online = phone.launch()
        online.join("invite-1")
        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.NoAnswer), online.status.value)

        val destination = OnlineGameSeatViewModel(online)
        assertEquals(OnlineEntryState.Checking, destination.uiState.value)
        advanceUntilIdle()

        assertEquals(OnlineEntryState.PendingJoin, destination.uiState.value)
        assertEquals(1, phone.service.joins.size)
    }

    @Test
    fun `a destination opened after a failed read reads again`() = runTest {
        phone.seats.saved = SEAT
        phone.seats.unreadable = true
        val online = phone.launch()
        online.load()
        assertEquals(OnlineSeatStatus.CannotRead, online.status.value)
        phone.seats.unreadable = false

        val destination = OnlineGameSeatViewModel(online)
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
    fun `one Join game tap on a removed board starts matchmaking`() = runTest {
        phone.seats.saved = SEAT
        val online = phone.launch()
        online.load()
        val destination = OnlineGameSeatViewModel(online)

        destination.joinAnother(SEAT)
        advanceUntilIdle()

        assertEquals(1, phone.service.matches.size)
        assertEquals(phone.service.matches.single(), phone.matchmaking.pending)
        assertEquals(OnlineEntryState.JoinDisconnected, destination.uiState.value)
    }

    @Test
    fun `finished and expired seats start matchmaking on one tap`() = runTest {
        for (reply in listOf(
            JOIN_REPLY.copy(game = JOIN_REPLY.game.copy(state = Snapshot.State.Finished)),
            ServiceReply.Error(410, "gameExpired")
        )) {
            val device = OnlinePhone(StandardTestDispatcher(testScheduler))
            device.seats.saved = SEAT
            device.service.associationAnswer = { _, _ -> reply }
            val online = device.launch()
            online.load()
            val destination = OnlineGameSeatViewModel(online)
            destination.joinAnother(SEAT)
            destination.joinAnother(SEAT)
            advanceUntilIdle()
            assertEquals(1, device.service.matches.size)
            assertEquals(device.service.matches.single(), device.matchmaking.pending)
        }
    }

    @Test
    fun `unknown or active association and failed seat clearing never start matchmaking`() =
        runTest {
            for (reply in listOf(
                ServiceReply.Uncertain,
                JOIN_REPLY,
                ServiceReply.Error(410, "gameRemoved")
            )) {
                val device = OnlinePhone(StandardTestDispatcher(testScheduler))
                device.seats.saved = SEAT
                device.seats.failsClears = reply is ServiceReply.Error
                device.service.associationAnswer = { _, _ -> reply }
                val online = device.launch()
                online.load()
                val destination = OnlineGameSeatViewModel(online)
                destination.joinAnother(SEAT)
                advanceUntilIdle()
                assertEquals(SEAT, device.seats.saved)
                assertEquals(0, device.service.matches.size)
            }
        }

    @Test
    fun `failed pending join persistence sends no matchmaking request`() = runTest {
        phone.seats.saved = SEAT
        phone.matchmaking.record = MatchmakingRecord("installation", null)
        phone.matchmaking.failsSaves = true
        val online = phone.launch()
        online.load()
        val destination = OnlineGameSeatViewModel(online)
        destination.joinAnother(SEAT)
        advanceUntilIdle()
        assertEquals(0, phone.service.matches.size)
        assertEquals(OnlineEntryState.Unreadable, destination.uiState.value)
    }

    @Test
    fun `a join confirmed in the destination shows the new Game there`() = runTest {
        phone.seats.saved = SEAT
        phone.service.answer = { joined(it, "game-2") }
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

        val seat = seatFor(phone.service.joins.single(), "game-2")
        assertEquals(
            listOf(
                OnlineEntryState.NoSeat,
                OnlineEntryState.JoinChecking,
                OnlineEntryState.Ready(seat)
            ),
            shown
        )
        val game = OnlineGameViewModel("game-2", online).uiState.value.game
        assertEquals(gameReply("game-2").game, game)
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
        phone.service.answer = { joined(it, "game-2") }
        val online = phone.launch()
        online.join("invite-2")

        val game = OnlineGameViewModel("game-2", online).uiState.value

        assertEquals(gameReply("game-2").game, game.game)
        assertEquals(Side.Black, game.seat)
    }

    @Test
    fun `an action left unresolved is sent again when the Online game opens, then cleared`() =
        runTest {
            phone.seats.saved = SEAT.copy(pending = ACTION)
            phone.service.game = gameReply()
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
    fun `expiry while retrying an action is explained without discarding the seat`() = runTest {
        phone.seats.saved = SEAT.copy(pending = ACTION)
        phone.service.game = ServiceReply.Error(410, "gameExpired")
        val online = phone.launch()
        online.load()

        val game = OnlineGameViewModel("game-1", online)
        advanceUntilIdle()

        assertEquals(Connection.Expired, game.uiState.value.connection)
        assertEquals(SEAT.copy(pending = ACTION), phone.seats.saved)
    }

    @Test
    fun `an action that cannot be saved is not sent`() = runTest {
        phone.seats.saved = SEAT
        phone.service.game = gameReply()
        val online = phone.launch()
        online.load()
        val game = OnlineGameViewModel("game-1", online)
        game.refresh()
        phone.seats.failsSaves = true

        game.move(Move(Square.of("e2"), Square.of("e4")))
        advanceUntilIdle()

        assertEquals(emptyList<MoveAction>(), phone.service.actions)
        assertEquals(Connection.Disconnected, game.uiState.value.connection)
    }
}
