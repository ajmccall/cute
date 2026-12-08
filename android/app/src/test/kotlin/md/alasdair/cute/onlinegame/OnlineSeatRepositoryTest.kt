package md.alasdair.cute.onlinegame

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnlineSeatRepositoryTest {
    private fun TestScope.phone() = OnlinePhone(StandardTestDispatcher(testScheduler))

    @Test
    fun `a phone with nothing saved has no Seat`() = runTest {
        val online = phone().launch()

        online.load()

        assertEquals(OnlineSeatStatus.NoSeat, online.status.value)
    }

    @Test
    fun `a saved Seat is this phone's Seat when the app opens`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT

        val online = phone.launch()
        online.load()

        assertEquals(OnlineSeatStatus.Seat(SEAT), online.status.value)
    }

    @Test
    fun `a Seat record that cannot be read is not treated as absent`() = runTest {
        val phone = phone()
        phone.seats.unreadable = true

        val online = phone.launch()
        online.load()

        assertEquals(OnlineSeatStatus.CannotRead, online.status.value)
    }

    @Test
    fun `a join is saved as a Pending join before it is sent`() = runTest {
        val phone = phone()
        val savedWhenSent = mutableListOf<PendingJoin?>()
        phone.service.answer = {
            savedWhenSent += phone.pendingJoins.saved
            JoinResult.NoAnswer
        }

        phone.launch().join(" invite-1 ")

        val sent = phone.service.joins.single()
        assertEquals(OnlinePhone.ADDRESS, sent.baseUrl)
        assertEquals("invite-1", sent.invite)
        assertEquals(listOf<PendingJoin?>(sent), savedWhenSent)
    }

    @Test
    fun `each join carries a new credential of 32 random bytes in unpadded URL-safe base64`() =
        runTest {
            val phone = phone()

            phone.launch().join("invite-1")
            phone.pendingJoins.saved = null
            phone.launch().join("invite-2")

            val (first, second) = phone.service.joins.map { it.credential }
            assertTrue(Regex("[A-Za-z0-9_-]{43}").matches(first))
            assertTrue(Regex("[A-Za-z0-9_-]{43}").matches(second))
            assertNotEquals(first, second)
        }

    @Test
    fun `a join whose Pending join cannot be saved is not sent`() = runTest {
        val phone = phone()
        phone.pendingJoins.failsSaves = true

        val online = phone.launch()
        online.join("invite-1")

        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.NotSaved), online.status.value)
        assertEquals(emptyList<PendingJoin>(), phone.service.joins)
        assertNull(phone.pendingJoins.saved)
    }

    @Test
    fun `a build without a server address saves and sends nothing for a join`() = runTest {
        val phone = phone()
        phone.address = ServerAddressSource { error("This build has no server address") }

        val online = phone.launch()
        online.join("invite-1")

        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.NotSaved), online.status.value)
        assertEquals(emptyList<PendingJoin>(), phone.service.joins)
        assertNull(phone.pendingJoins.saved)
    }

    @Test
    fun `a confirmed join saves the Seat and clears the Pending join`() = runTest {
        val phone = phone()
        phone.service.answer = ::joined

        val online = phone.launch()
        online.join("invite-1")

        val seat = seatFor(phone.service.joins.single())
        assertEquals(OnlineSeatStatus.Seat(seat, JOIN_REPLY), online.status.value)
        assertEquals(seat, phone.seats.saved)
        assertNull(phone.pendingJoins.saved)
    }

    @Test
    fun `a confirmed join whose Seat cannot be saved keeps its Pending join`() = runTest {
        val phone = phone()
        phone.service.answer = ::joined
        phone.seats.failsSaves = true

        val online = phone.launch()
        online.join("invite-1")

        assertEquals(OnlineSeatStatus.CannotRead, online.status.value)
        assertEquals(phone.service.joins.single(), phone.pendingJoins.saved)
        assertNull(phone.seats.saved)
    }

    @Test
    fun `a confirmed join has its Seat saved before its Pending join is cleared`() = runTest {
        val phone = phone()
        phone.service.answer = ::joined
        phone.pendingJoins.failsClears = true

        val online = phone.launch()
        online.join("invite-1")

        val sent = phone.service.joins.single()
        assertEquals(OnlineSeatStatus.CannotRead, online.status.value)
        assertEquals(seatFor(sent), phone.seats.saved)
        assertEquals(sent, phone.pendingJoins.saved)
    }

    @Test
    fun `a refused Invite clears the Pending join`() = runTest {
        val phone = phone()
        phone.service.answer = { JoinResult.Refused }

        val online = phone.launch()
        online.join("invite-1")

        assertEquals(OnlineSeatStatus.InviteRefused, online.status.value)
        assertNull(phone.pendingJoins.saved)
        assertNull(phone.seats.saved)
    }

    @Test
    fun `a join without an answer keeps its Pending join`() = runTest {
        val phone = phone()
        phone.service.answer = { JoinResult.NoAnswer }

        val online = phone.launch()
        online.join("invite-1")

        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.NoAnswer), online.status.value)
        assertEquals(phone.service.joins.single(), phone.pendingJoins.saved)
    }

    @Test
    fun `a join answered with a removed Game keeps its Pending join`() = runTest {
        val phone = phone()
        phone.service.answer = { JoinResult.Removed }

        val online = phone.launch()
        online.join("invite-1")

        assertEquals(OnlineSeatStatus.GameRemoved, online.status.value)
        assertEquals(phone.service.joins.single(), phone.pendingJoins.saved)
    }

    @Test
    fun `a Pending join found after relaunch waits for the player and is not sent`() = runTest {
        val phone = phone()
        phone.launch().join("invite-1")

        val relaunched = phone.launch()
        relaunched.load()

        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.Waiting), relaunched.status.value)
        assertEquals(1, phone.service.joins.size)
    }

    @Test
    fun `resuming a Pending join after relaunch sends the same request again`() = runTest {
        val phone = phone()
        phone.launch().join("invite-1")
        val relaunched = phone.launch()
        relaunched.load()
        phone.service.answer = ::joined

        relaunched.resume()

        val (first, second) = phone.service.joins
        assertEquals(first, second)
        val seat = seatFor(first)
        assertEquals(OnlineSeatStatus.Seat(seat, JOIN_REPLY), relaunched.status.value)
        assertEquals(seat, phone.seats.saved)
        assertNull(phone.pendingJoins.saved)
    }

    @Test
    fun `a Pending join record that cannot be read is not treated as absent`() = runTest {
        val phone = phone()
        phone.pendingJoins.unreadable = true
        val online = phone.launch()

        online.load()
        assertEquals(OnlineSeatStatus.CannotRead, online.status.value)

        online.resume()
        assertEquals(OnlineSeatStatus.CannotRead, online.status.value)

        online.join("invite-1")
        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.NotSaved), online.status.value)
        assertEquals(emptyList<PendingJoin>(), phone.service.joins)
    }

    @Test
    fun `a join is not saved or sent while a Seat record cannot be read`() = runTest {
        val phone = phone()
        phone.seats.unreadable = true

        val online = phone.launch()
        online.join("invite-1")

        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.NotSaved), online.status.value)
        assertEquals(emptyList<PendingJoin>(), phone.service.joins)
        assertNull(phone.pendingJoins.saved)
    }

    @Test
    fun `a join is not saved or sent while this phone has a Seat`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT

        val online = phone.launch()
        online.join("invite-1")

        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.NotSaved), online.status.value)
        assertEquals(emptyList<PendingJoin>(), phone.service.joins)
        assertNull(phone.pendingJoins.saved)
        assertEquals(SEAT, phone.seats.saved)
    }

    @Test
    fun `a second join never replaces a Pending join`() = runTest {
        val phone = phone()
        val online = phone.launch()
        online.join("invite-1")
        val kept = phone.pendingJoins.saved

        online.join("invite-2")

        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.NotSaved), online.status.value)
        assertEquals(listOf(kept), phone.service.joins)
        assertEquals(kept, phone.pendingJoins.saved)
    }

    @Test
    fun `a removed Game's Pending join and Seat are discarded only when Join game is selected`() =
        runTest {
            val phone = phone()
            val pending = PendingJoin(OnlinePhone.ADDRESS, "invite-1", "seat-credential")
            phone.pendingJoins.saved = pending
            phone.seats.saved = SEAT
            phone.service.answer = { JoinResult.Removed }
            val online = phone.launch()

            online.resume()

            assertEquals(OnlineSeatStatus.GameRemoved, online.status.value)
            assertEquals(pending, phone.pendingJoins.saved)
            assertEquals(SEAT, phone.seats.saved)

            online.startNewJoin()

            assertEquals(OnlineSeatStatus.NoSeat, online.status.value)
            assertNull(phone.pendingJoins.saved)
            assertNull(phone.seats.saved)
        }

    @Test
    fun `starting a new join keeps a Seat that is not the removed Game's`() = runTest {
        val phone = phone()
        val pending = PendingJoin(OnlinePhone.ADDRESS, "invite-1", "another-credential")
        phone.pendingJoins.saved = pending
        phone.seats.saved = SEAT
        phone.service.answer = { JoinResult.Removed }
        val online = phone.launch()
        online.resume()

        online.startNewJoin()

        assertEquals(OnlineSeatStatus.CannotRead, online.status.value)
        assertEquals(pending, phone.pendingJoins.saved)
        assertEquals(SEAT, phone.seats.saved)
    }

    @Test
    fun `a Seat whose Game was removed is discarded when Join game is selected`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        val online = phone.launch()
        online.load()

        online.removeSeat(SEAT)

        assertEquals(OnlineSeatStatus.NoSeat, online.status.value)
        assertNull(phone.seats.saved)
    }

    @Test
    fun `a Seat that cannot be discarded is still this phone's saved Seat`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        val online = phone.launch()
        online.load()

        online.removeSeat(SEAT.copy(credential = "another-credential"))

        assertEquals(OnlineSeatStatus.CannotRead, online.status.value)
        assertEquals(SEAT, phone.seats.saved)
    }

    @Test
    fun `the Online game is given the join reply once`() = runTest {
        val phone = phone()
        phone.service.answer = ::joined
        val online = phone.launch()
        online.join("invite-1")

        assertEquals(JOIN_REPLY, online.openGame("game-1").joinReply)
        assertNull(online.openGame("game-1").joinReply)
    }

    @Test
    fun `an Online game's pending action is saved with its Seat and found after relaunch`() =
        runTest {
            val phone = phone()
            phone.seats.saved = SEAT
            val online = phone.launch()
            online.load()

            online.openGame("game-1").savePendingAction(ACTION)

            val relaunched = phone.launch()
            relaunched.load()
            assertEquals(ACTION, relaunched.openGame("game-1").seat.pending)
            assertEquals(ACTION, online.openGame("game-1").seat.pending)

            relaunched.openGame("game-1").savePendingAction(null)

            assertEquals(SEAT, phone.seats.saved)
        }

    @Test
    fun `a pending action that cannot be saved is reported to the Online game`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        val online = phone.launch()
        online.load()
        phone.seats.failsSaves = true

        val game = online.openGame("game-1")
        val failure = runCatching { game.savePendingAction(ACTION) }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertNull(online.openGame("game-1").seat.pending)
    }

    @Test
    fun `removing the Seat removes its Online game's pending action`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        val online = phone.launch()
        online.load()
        online.openGame("game-1").savePendingAction(ACTION)

        online.removeSeat(SEAT)

        val relaunched = phone.launch()
        relaunched.load()
        assertEquals(OnlineSeatStatus.NoSeat, relaunched.status.value)
        assertNull(phone.seats.saved)
    }

    @Test
    fun `the Online game reaches the service as its Seat`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        phone.service.game = JOIN_REPLY
        val online = phone.launch()
        online.load()
        val game = online.openGame("game-1")

        assertEquals(JOIN_REPLY, game.fetch())
        assertEquals(JOIN_REPLY, game.send(ACTION))
        assertEquals(listOf(SEAT), phone.service.seats.distinct())
        assertEquals(listOf(ACTION), phone.service.actions)
    }

    @Test
    fun `an operator's preassigned Seat is saved and its input removed`() = runTest {
        val phone = phone()
        phone.preassigned.waiting = SEAT

        val online = phone.launch()
        online.load()

        assertEquals(OnlineSeatStatus.Seat(SEAT), online.status.value)
        assertEquals(SEAT, phone.seats.saved)
        assertNull(phone.preassigned.waiting)
    }

    @Test
    fun `a preassigned Seat that cannot be saved keeps its input`() = runTest {
        val phone = phone()
        phone.preassigned.waiting = SEAT
        phone.seats.failsSaves = true

        val online = phone.launch()
        online.load()

        assertEquals(OnlineSeatStatus.CannotRead, online.status.value)
        assertEquals(SEAT, phone.preassigned.waiting)
    }

    @Test
    fun `a preassigned Seat never replaces a saved Seat, an unreadable one or a Pending join`() =
        runTest {
            val other = OnlineSeat(OnlinePhone.ADDRESS, "game-2", "other-credential")
            val pending = PendingJoin(OnlinePhone.ADDRESS, "invite-1", "seat-credential")

            val seated = phone().apply { seats.saved = other }
            val unreadable = phone().apply { seats.unreadable = true }
            val joining = phone().apply { pendingJoins.saved = pending }
            val statuses = listOf(seated, unreadable, joining).map { phone ->
                phone.preassigned.waiting = SEAT
                phone.launch().also { it.load() }.status.value
            }

            assertEquals(
                listOf(
                    OnlineSeatStatus.Seat(other),
                    OnlineSeatStatus.CannotRead,
                    OnlineSeatStatus.PendingJoin(JoinStep.Waiting)
                ),
                statuses
            )
            assertEquals(other, seated.seats.saved)
            assertNull(joining.seats.saved)
            assertEquals(
                listOf(SEAT, SEAT, SEAT),
                listOf(seated, unreadable, joining).map { it.preassigned.waiting }
            )
        }

    @Test
    fun `trying again once the Seat record can be read finds the Seat`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        phone.seats.unreadable = true
        val online = phone.launch()
        online.load()

        phone.seats.unreadable = false
        online.resume()

        assertEquals(OnlineSeatStatus.Seat(SEAT), online.status.value)
        assertEquals(emptyList<PendingJoin>(), phone.service.joins)
    }

    @Test
    fun `the status says checking while a resumed join is sent`() = runTest {
        val phone = phone()
        phone.pendingJoins.saved = PendingJoin(OnlinePhone.ADDRESS, "invite-1", "seat-credential")
        phone.service.answer = ::joined
        val online = phone.launch()
        online.load()
        val seen = mutableListOf<OnlineSeatStatus>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            online.status.toList(seen)
        }

        online.resume()

        assertEquals(
            listOf(
                OnlineSeatStatus.PendingJoin(JoinStep.Waiting),
                OnlineSeatStatus.Checking,
                OnlineSeatStatus.PendingJoin(JoinStep.Checking),
                OnlineSeatStatus.Seat(SEAT, JOIN_REPLY)
            ),
            seen
        )
    }

    @Test
    fun `a join whose caller leaves before the answer is kept as a Pending join`() = runTest {
        val phone = phone()
        val online = phone.launch()
        lateinit var caller: Job
        phone.service.answer = {
            caller.cancel()
            joined(it)
        }

        caller = launch { online.join("invite-1") }
        caller.join()

        assertEquals(phone.service.joins.single(), phone.pendingJoins.saved)
        assertNull(phone.seats.saved)

        val relaunched = phone.launch()
        relaunched.load()
        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.Waiting), relaunched.status.value)
    }

    private fun joined(pending: PendingJoin) = JoinResult.Joined(seatFor(pending), JOIN_REPLY)

    /** The Seat the service gives for [pending]: in `game-1`, under the join's own credential. */
    private fun seatFor(pending: PendingJoin) =
        OnlineSeat(OnlinePhone.ADDRESS, "game-1", pending.credential)

    private companion object {
        val SEAT = OnlineSeat(OnlinePhone.ADDRESS, "game-1", "seat-credential")
        val ACTION = MoveAction("action-1", 1, "e2", "e4")
        val JOIN_REPLY = ServiceReply.Game(
            "black",
            Snapshot(
                "game-1", 1, "playing",
                "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", false, 1, null,
                emptyList(), emptyList(), emptyList()
            ),
            null
        )
    }
}
