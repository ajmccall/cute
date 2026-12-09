package md.alasdair.cute.onlinegame

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import md.alasdair.cute.localgame.MainDispatcherRule
import md.alasdair.cute.onlinegame.data.JoinResult
import md.alasdair.cute.onlinegame.data.ServerAddressSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** What the Online play screen shows for each thing this phone can hold, as it showed before. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineEntryViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val phone = OnlinePhone(StandardTestDispatcher(main.dispatcher.scheduler))

    @Test
    fun `opening Online play checks first, then offers Join game when nothing is saved`() =
        runTest {
            val entry = OnlineEntryViewModel(phone.launch())
            assertEquals(OnlineEntryState.Checking, entry.uiState.value)

            advanceUntilIdle()

            assertEquals(OnlineEntryState.NoSeat, entry.uiState.value)
        }

    @Test
    fun `a saved Seat offers Resume`() = runTest {
        phone.seats.saved = SEAT

        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()

        assertEquals(OnlineEntryState.Ready(SEAT), entry.uiState.value)
    }

    @Test
    fun `a record that cannot be read offers Retry, which reads again`() = runTest {
        phone.seats.saved = SEAT
        phone.seats.unreadable = true
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        assertEquals(OnlineEntryState.Unreadable, entry.uiState.value)

        phone.seats.unreadable = false
        entry.retry()
        advanceUntilIdle()

        assertEquals(OnlineEntryState.Ready(SEAT), entry.uiState.value)
    }

    @Test
    fun `a Pending join found on opening waits for Resume, which sends it and opens the game`() =
        runTest {
            phone.pendingJoins.saved = PENDING
            phone.service.answer = ::joined
            val entry = OnlineEntryViewModel(phone.launch())
            advanceUntilIdle()
            assertEquals(OnlineEntryState.PendingJoin, entry.uiState.value)
            assertEquals(emptyList<PendingJoin>(), phone.service.joins)

            entry.retry()
            assertEquals(OnlineEntryState.Checking, entry.uiState.value)
            advanceUntilIdle()

            assertEquals(listOf(PENDING), phone.service.joins)
            assertEquals(OnlineEntryState.Joined(SEAT), entry.uiState.value)

            entry.gameOpened()

            assertEquals(OnlineEntryState.Ready(SEAT), entry.uiState.value)
        }

    @Test
    fun `a join shows checking, then opens the game once the service confirms it`() = runTest {
        phone.service.answer = ::joined
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()

        entry.join("invite-1")
        assertEquals(OnlineEntryState.JoinChecking, entry.uiState.value)
        advanceUntilIdle()

        val seat = seatFor(phone.service.joins.single())
        assertEquals(OnlineEntryState.Joined(seat), entry.uiState.value)
    }

    @Test
    fun `a join whose Pending join cannot be saved shows the cannot-read screen`() = runTest {
        phone.pendingJoins.failsSaves = true
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()

        entry.join("invite-1")
        advanceUntilIdle()

        assertEquals(OnlineEntryState.Unreadable, entry.uiState.value)
        assertEquals(emptyList<PendingJoin>(), phone.service.joins)
    }

    @Test
    fun `a join in a build without a server address shows the cannot-read screen`() = runTest {
        phone.address = ServerAddressSource { error("This build has no server address") }
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()

        entry.join("invite-1")
        advanceUntilIdle()

        assertEquals(OnlineEntryState.Unreadable, entry.uiState.value)
        assertEquals(emptyList<PendingJoin>(), phone.service.joins)
        assertNull(phone.pendingJoins.saved)
    }

    @Test
    fun `a refused Invite is explained, and another can be tried`() = runTest {
        phone.service.answer = { JoinResult.Refused }
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        entry.join("old-invite")
        advanceUntilIdle()
        assertEquals(OnlineEntryState.InvalidInvite, entry.uiState.value)

        phone.service.answer = ::joined
        entry.join("invite-1")
        advanceUntilIdle()

        assertEquals(listOf("old-invite", "invite-1"), phone.service.joins.map { it.invite })
        val seat = seatFor(phone.service.joins.last())
        assertEquals(OnlineEntryState.Joined(seat), entry.uiState.value)
    }

    @Test
    fun `a join without an answer offers Retry, which sends the same join`() = runTest {
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        entry.join("invite-1")
        advanceUntilIdle()
        assertEquals(OnlineEntryState.JoinDisconnected, entry.uiState.value)

        entry.retry()
        advanceUntilIdle()

        assertEquals(OnlineEntryState.JoinDisconnected, entry.uiState.value)
        val (first, second) = phone.service.joins
        assertEquals(first, second)
    }

    @Test
    fun `a removed Game is explained, and Join game then clears it`() = runTest {
        phone.pendingJoins.saved = PENDING
        phone.seats.saved = SEAT
        phone.service.answer = { JoinResult.Removed }
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        entry.retry()
        advanceUntilIdle()
        assertEquals(OnlineEntryState.GameRemoved, entry.uiState.value)
        assertEquals(PENDING, phone.pendingJoins.saved)
        assertEquals(SEAT, phone.seats.saved)

        entry.retry()
        advanceUntilIdle()

        assertEquals(OnlineEntryState.NoSeat, entry.uiState.value)
        assertNull(phone.pendingJoins.saved)
        assertNull(phone.seats.saved)
        assertEquals(1, phone.service.joins.size)
    }

    @Test
    fun `a join is only started from Join game, with an Invite`() = runTest {
        phone.seats.saved = SEAT
        val seated = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        seated.join("invite-1")
        advanceUntilIdle()
        assertEquals(OnlineEntryState.Ready(SEAT), seated.uiState.value)

        phone.seats.saved = null
        val unseated = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        unseated.join("   ")
        advanceUntilIdle()

        assertEquals(OnlineEntryState.NoSeat, unseated.uiState.value)
        assertEquals(emptyList<PendingJoin>(), phone.service.joins)
        assertNull(phone.pendingJoins.saved)
    }

    @Test
    fun `a second Retry while the first is running sends the join once`() = runTest {
        phone.pendingJoins.saved = PENDING
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()

        entry.retry()
        entry.retry()
        advanceUntilIdle()

        assertEquals(listOf(PENDING), phone.service.joins)
    }

    @Test
    fun `returning to a screen that shows a Seat reads again`() = runTest {
        phone.seats.saved = SEAT
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        phone.seats.saved = null

        entry.refreshOnReturn()
        assertEquals(OnlineEntryState.Checking, entry.uiState.value)
        advanceUntilIdle()

        assertEquals(OnlineEntryState.NoSeat, entry.uiState.value)
    }

    @Test
    fun `returning to a screen that shows no Seat reads nothing`() = runTest {
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        entry.join("invite-1")
        advanceUntilIdle()
        phone.pendingJoins.saved = null

        entry.refreshOnReturn()
        advanceUntilIdle()

        assertEquals(OnlineEntryState.JoinDisconnected, entry.uiState.value)
    }

    @Test
    fun `the screen under an open Online game keeps its Seat until it returns, then reads again`() =
        runTest {
            phone.seats.saved = SEAT
            val online = phone.launch()
            val entry = OnlineEntryViewModel(online)
            advanceUntilIdle()
            entry.gameOpened()
            val game = OnlineGameSeatViewModel(online)

            game.removeConfirmedSeat(SEAT)
            advanceUntilIdle()
            game.join("invite-1")
            advanceUntilIdle()

            assertEquals(OnlineEntryState.JoinDisconnected, game.uiState.value)
            assertEquals(OnlineEntryState.Ready(SEAT), entry.uiState.value)

            entry.refreshOnReturn()
            assertEquals(OnlineEntryState.Checking, entry.uiState.value)
            advanceUntilIdle()

            assertEquals(OnlineEntryState.PendingJoin, entry.uiState.value)
            assertEquals(1, phone.service.joins.size)
        }

    @Test
    fun `returning from an Online game opened while the screen was reading reads again`() =
        runTest {
            phone.seats.saved = SEAT
            val entry = OnlineEntryViewModel(phone.launch())
            advanceUntilIdle()

            entry.refreshOnReturn()
            entry.gameOpened()
            advanceUntilIdle()
            phone.seats.saved = SEAT.copy(pending = ACTION)
            entry.refreshOnReturn()
            assertEquals(OnlineEntryState.Checking, entry.uiState.value)
            advanceUntilIdle()

            assertEquals(OnlineEntryState.Ready(SEAT.copy(pending = ACTION)), entry.uiState.value)
        }
}
