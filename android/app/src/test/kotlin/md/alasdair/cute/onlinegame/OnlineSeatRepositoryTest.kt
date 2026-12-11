package md.alasdair.cute.onlinegame

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import md.alasdair.cute.onlinegame.data.JoinResult
import md.alasdair.cute.onlinegame.data.JoinStep
import md.alasdair.cute.onlinegame.data.OnlineSeatStatus
import md.alasdair.cute.onlinegame.data.ServerAddressSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnlineSeatRepositoryTest {
    private fun TestScope.phone() = OnlinePhone(StandardTestDispatcher(testScheduler))

    @Test
    fun `removing a legacy seat retries uncertain association with the saved installation`() =
        runTest {
            val phone = phone()
            phone.seats.saved = SEAT.copy(pending = ACTION)
            phone.service.associationAnswer = { _, _ -> ServiceReply.Uncertain }
            val online = phone.launch()
            online.load()
            online.removeSeat(SEAT)
            val installation = phone.matchmaking.installation
            assertTrue(installation != null)
            assertEquals(SEAT.copy(pending = ACTION), phone.seats.saved)
            assertEquals(
                listOf(SEAT.copy(pending = ACTION) to installation),
                phone.service.associations
            )
            phone.service.associationAnswer = { _, _ -> ServiceReply.Error(410, "gameRemoved") }
            phone.launch().removeSeat(SEAT)
            assertEquals(
                listOf(installation, installation),
                phone.service.associations.map {
                    it.second
                }
            )
            assertNull(phone.seats.saved)
        }

    @Test
    fun `finished legacy seat is associated before joining another game`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        val finished = JOIN_REPLY.copy(game = JOIN_REPLY.game.copy(state = Snapshot.State.Finished))
        phone.service.associationAnswer = { _, _ -> finished }
        val online = phone.launch()
        online.load()
        online.removeSeat(SEAT)
        assertNull(phone.seats.saved)
        assertEquals(OnlineSeatStatus.NoSeat, online.status.value)
        online.matchmake()
        assertEquals(
            phone.service.associations.single().second,
            phone.service.matches.single().installation
        )
    }

    @Test
    fun `active associated seat cannot be replaced by matchmaking`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        phone.service.associationAnswer = { _, _ -> JOIN_REPLY }
        val online = phone.launch()
        online.load()

        online.removeSeat(SEAT)
        online.matchmake()

        assertEquals(SEAT, phone.seats.saved)
        assertTrue(online.status.value is OnlineSeatStatus.Seat)
        assertTrue(phone.service.matches.isEmpty())
    }

    @Test
    fun `confirmed cancellation retains legacy seat until association resolves across restart`() =
        runTest {
            val phone = phone()
            phone.seats.saved = SEAT
            phone.service.cancelAnswer = { _, _ -> CancelReply.Cancelled }
            phone.service.associationAnswer = { _, _ -> ServiceReply.Uncertain }
            val online = phone.launch()
            online.load()
            online.cancelWaiting()
            val cancelId = phone.seats.saved?.cancelId
            val installation = phone.matchmaking.installation
            assertTrue(cancelId != null && installation != null)
            assertEquals(OnlineSeatStatus.CannotRead, online.status.value)
            assertTrue(phone.service.matches.isEmpty())
            phone.service.associationAnswer = { _, _ -> ServiceReply.Error(410, "gameCancelled") }
            val reopened = phone.launch()
            reopened.resume()
            assertEquals(listOf(cancelId, cancelId), phone.service.cancellations)
            assertEquals(
                listOf(installation, installation),
                phone.service.associations.map {
                    it.second
                }
            )
            assertNull(phone.seats.saved)
            reopened.matchmake()
            assertEquals(installation, phone.service.matches.single().installation)
        }

    @Test
    fun `removed legacy pending join retains saved seat until association is resolved`() = runTest {
        val phone = phone()
        phone.pendingJoins.saved = PENDING
        phone.seats.saved = SEAT
        phone.service.answer = { JoinResult.Removed }
        phone.service.associationAnswer = { _, _ -> ServiceReply.Uncertain }
        val online = phone.launch()
        online.resume()
        online.discardRemovedJoin()
        assertEquals(SEAT, phone.seats.saved)
        assertEquals(PENDING, phone.pendingJoins.saved)
        val installation = phone.matchmaking.installation
        assertTrue(installation != null)
        phone.service.associationAnswer = { _, _ -> ServiceReply.Error(410, "gameRemoved") }
        phone.launch().discardRemovedJoin()
        assertNull(phone.seats.saved)
        assertNull(phone.pendingJoins.saved)
        assertEquals(
            listOf(installation, installation),
            phone.service.associations.map {
                it.second
            }
        )
    }

    @Test
    fun `uncertain cancellation is reported separately from a join and retried after reopening`() =
        runTest {
            val phone = phone()
            phone.seats.saved = SEAT
            val online = phone.launch()
            online.load()
            online.cancelWaiting()
            assertEquals(
                OnlineSeatStatus.PendingCancellation(JoinStep.NoAnswer),
                online.status.value
            )
            val id = phone.seats.saved?.cancelId
            val reopened = phone.launch()
            reopened.load()
            assertEquals(
                OnlineSeatStatus.PendingCancellation(JoinStep.Waiting),
                reopened.status.value
            )
            reopened.resume()
            assertEquals(listOf(id, id), phone.service.cancellations)
        }

    @Test
    fun `failed removal after confirmation keeps the cancellation for an identical retry`() =
        runTest {
            val phone = phone()
            phone.seats.saved = SEAT
            phone.seats.failsClears = true
            phone.service.cancelAnswer = { _, _ -> CancelReply.Cancelled }
            val online = phone.launch()
            online.load()
            online.cancelWaiting()
            val id = phone.seats.saved?.cancelId
            assertTrue(id != null)
            assertEquals(OnlineSeatStatus.CannotRead, online.status.value)
            phone.seats.failsClears = false
            phone.launch().resume()
            assertEquals(listOf(id, id), phone.service.cancellations)
            assertNull(phone.seats.saved)
        }

    @Test
    fun `confirmed cancellation removes the saved seat only after confirmation`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        phone.service.cancelAnswer = { _, _ ->
            assertTrue(phone.seats.saved?.cancelId != null)
            CancelReply.Cancelled
        }
        val online = phone.launch()
        online.load()
        online.cancelWaiting()
        assertNull(phone.seats.saved)
        assertEquals(OnlineSeatStatus.CancellationConfirmed, online.status.value)
    }

    @Test
    fun `expired waiting game during cancellation is explained and the seat released`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        phone.service.cancelAnswer =
            { _, _ -> CancelReply.Other(ServiceReply.Error(410, "gameExpired")) }
        val online = phone.launch()
        online.load()
        online.cancelWaiting()
        assertNull(phone.seats.saved)
        assertEquals(OnlineSeatStatus.WaitingExpired, online.status.value)
    }

    @Test
    fun `matching wins cancellation and preserves the started game`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        phone.service.cancelAnswer = { _, _ -> CancelReply.Other(JOIN_REPLY) }
        val online = phone.launch()
        online.load()
        online.cancelWaiting()
        assertEquals(SEAT, phone.seats.saved)
        assertEquals(OnlineSeatStatus.Seat(SEAT, JOIN_REPLY), online.status.value)
    }

    @Test
    fun `failed cancellation save never sends or discards the seat`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        phone.seats.failsSaves = true
        val online = phone.launch()
        online.load()
        online.cancelWaiting()
        assertTrue(phone.service.cancellations.isEmpty())
        assertEquals(SEAT, phone.seats.saved)
        assertEquals(OnlineSeatStatus.CannotRead, online.status.value)
    }

    @Test
    fun `unrelated matched game cannot clear a pending cancellation`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        phone.service.cancelAnswer = { _, _ -> CancelReply.Other(gameReply("another")) }
        val online = phone.launch()
        online.load()
        online.cancelWaiting()
        assertTrue(phone.seats.saved?.cancelId != null)
        assertEquals(OnlineSeatStatus.PendingCancellation(JoinStep.NoAnswer), online.status.value)
    }

    @Test
    fun `cancellation is saved before send and retried unchanged after restart`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        phone.service.cancelAnswer = { seat, id ->
            assertEquals(id, phone.seats.saved?.cancelId)
            assertEquals(SEAT.gameId, seat.gameId)
            CancelReply.Other(ServiceReply.Uncertain)
        }
        val online = phone.launch()
        online.load()
        online.cancelWaiting()
        val id = phone.seats.saved?.cancelId
        assertTrue(id != null)
        phone.launch().resume()
        assertEquals(listOf(id, id), phone.service.cancellations)
    }

    @Test
    fun `expired accepted matchmaking retry explains expiry without losing pending join`() =
        runTest {
            val phone = phone()
            phone.service.matchAnswer = { JoinResult.Expired }
            val online = phone.launch()
            online.matchmake()
            assertEquals(OnlineSeatStatus.JoinExpired, online.status.value)
            assertTrue(phone.matchmaking.pending != null)
            online.discardRemovedJoin()
            assertEquals(OnlineSeatStatus.NoSeat, online.status.value)
        }

    @Test
    fun `concurrent matchmaking requests do not replace the pending request`() = runTest {
        val phone = phone()
        val online = phone.launch()
        val first = launch { online.matchmake() }
        val second = launch { online.matchmake() }
        first.join()
        second.join()
        assertEquals(1, phone.service.matches.size)
        assertEquals(phone.service.matches.single(), phone.matchmaking.pending)
        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.NoAnswer), online.status.value)
    }

    @Test
    fun `loading while a matchmaking request is in flight cannot replace its status`() = runTest {
        val phone = OnlinePhone(kotlinx.coroutines.Dispatchers.IO)
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        phone.service.matchAnswer = {
            entered.countDown()
            check(release.await(5, java.util.concurrent.TimeUnit.SECONDS))
            JoinResult.NoAnswer
        }
        val online = phone.launch()
        val joining = launch(kotlinx.coroutines.Dispatchers.IO) { online.matchmake() }
        check(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
        val loading = launch(kotlinx.coroutines.Dispatchers.IO) { online.load() }
        kotlinx.coroutines.delay(100)
        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.Checking), online.status.value)
        release.countDown()
        joining.join()
        loading.join()
    }

    @Test
    fun `matchmaking saves the installation and exact join before sending`() = runTest {
        val phone = phone()
        phone.service.matchAnswer = { pending ->
            assertEquals(pending, phone.matchmaking.pending)
            assertEquals(pending.installation, phone.matchmaking.installation)
            JoinResult.NoAnswer
        }
        phone.launch().matchmake()
        assertEquals(1, phone.service.matches.size)
    }

    @Test
    fun `a matchmaking join that cannot be saved is never sent`() = runTest {
        val phone = phone()
        phone.matchmaking.failsSaves = true
        val online = phone.launch()
        online.matchmake()
        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.NotSaved), online.status.value)
        assertTrue(phone.service.matches.isEmpty())
    }

    @Test
    fun `a mismatched reply cannot replace an unrelated saved seat`() = runTest {
        val phone = phone()
        phone.launch().matchmake()
        phone.seats.saved = SEAT
        phone.service.matchAnswer = { pending ->
            JoinResult.Joined(
                OnlineSeat(pending.baseUrl, "another", pending.credential),
                gameReply("another")
            )
        }
        val online = phone.launch()
        online.resume()
        assertEquals(SEAT, phone.seats.saved)
        assertEquals(OnlineSeatStatus.CannotRead, online.status.value)
        assertEquals(phone.service.matches.first(), phone.matchmaking.pending)
    }

    @Test
    fun `an uncertain matchmaking join retries exactly after restart and saves the seat`() =
        runTest {
            val phone = phone()
            phone.launch().matchmake()
            val original = phone.service.matches.single()
            assertTrue(Regex("[A-Za-z0-9_-]{43}").matches(original.installation))
            assertTrue(Regex("[A-Za-z0-9_-]{43}").matches(original.credential))
            assertNotEquals(original.installation, original.credential)
            assertEquals(original.joinId, java.util.UUID.fromString(original.joinId).toString())
            phone.service.matchAnswer = { pending ->
                JoinResult.Joined(
                    OnlineSeat(pending.baseUrl, "game-1", pending.credential),
                    gameReply()
                )
            }
            val restarted = phone.launch()
            restarted.load()
            assertEquals(1, phone.service.matches.size)
            assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.Waiting), restarted.status.value)
            restarted.resume()
            assertEquals(listOf(original, original), phone.service.matches)
            assertEquals(
                OnlineSeat(original.baseUrl, "game-1", original.credential),
                phone.seats.saved
            )
            assertNull(phone.matchmaking.pending)
            assertEquals(original.installation, phone.matchmaking.installation)
            assertEquals(
                OnlineSeatStatus.Seat(phone.seats.saved!!, gameReply()),
                restarted.status.value
            )
        }

    @Test
    fun `a matchmaking reply whose seat cannot be saved leaves the exact join pending`() = runTest {
        val phone = phone()
        phone.seats.failsSaves = true
        phone.service.matchAnswer = { pending ->
            JoinResult.Joined(
                OnlineSeat(pending.baseUrl, "game-1", pending.credential),
                gameReply()
            )
        }
        val online = phone.launch()
        online.matchmake()
        assertEquals(phone.service.matches.single(), phone.matchmaking.pending)
        assertNull(phone.seats.saved)
        assertEquals(OnlineSeatStatus.CannotRead, online.status.value)
    }

    @Test
    fun `failure clearing a confirmed matchmaking join leaves the saved seat and request`() =
        runTest {
            val phone = phone()
            phone.service.matchAnswer = { pending ->
                phone.matchmaking.failsSaves = true
                JoinResult.Joined(
                    OnlineSeat(pending.baseUrl, "game-1", pending.credential),
                    gameReply()
                )
            }
            val online = phone.launch()
            online.matchmake()
            assertEquals(phone.service.matches.single(), phone.matchmaking.pending)
            assertEquals(phone.service.matches.single().credential, phone.seats.saved?.credential)
            assertEquals(OnlineSeatStatus.CannotRead, online.status.value)
            phone.matchmaking.failsSaves = false
            phone.service.matchAnswer = { pending ->
                JoinResult.Joined(
                    OnlineSeat(pending.baseUrl, "game-1", pending.credential),
                    gameReply()
                )
            }
            phone.launch().resume()
            assertNull(phone.matchmaking.pending)
        }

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
            phone.pendingJoins.saved = PENDING
            phone.seats.saved = SEAT
            phone.service.answer = { JoinResult.Removed }
            val online = phone.launch()

            online.resume()

            assertEquals(OnlineSeatStatus.GameRemoved, online.status.value)
            assertEquals(PENDING, phone.pendingJoins.saved)
            assertEquals(SEAT, phone.seats.saved)

            online.discardRemovedJoin()

            assertEquals(OnlineSeatStatus.NoSeat, online.status.value)
            assertNull(phone.pendingJoins.saved)
            assertNull(phone.seats.saved)
        }

    @Test
    fun `discarding a removed join keeps a Seat that is not the removed Game's`() = runTest {
        val phone = phone()
        val pending = PendingJoin(OnlinePhone.ADDRESS, "invite-1", "another-credential")
        phone.pendingJoins.saved = pending
        phone.seats.saved = SEAT
        phone.service.answer = { JoinResult.Removed }
        val online = phone.launch()
        online.resume()

        online.discardRemovedJoin()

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
            val seated = phone().apply { seats.saved = other }
            val unreadable = phone().apply { seats.unreadable = true }
            val joining = phone().apply { pendingJoins.saved = PENDING }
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
        phone.pendingJoins.saved = PENDING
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

    @Test
    fun `a confirmed join whose caller leaves as its Seat is saved is held as that Seat`() =
        runTest {
            val phone = phone()
            phone.pendingJoins.saved = PENDING
            phone.service.answer = ::joined
            val online = phone.launch()

            leavingWhen({ phone.seats.afterWrite = it }) { online.resume() }

            assertEquals(SEAT, phone.seats.saved)
            assertNull(phone.pendingJoins.saved)
            assertEquals(OnlineSeatStatus.Seat(SEAT, JOIN_REPLY), online.status.value)
            assertEquals(OnlineSeatStatus.Seat(SEAT), phone.relaunched())
        }

    @Test
    fun `a refused Invite whose caller leaves as its Pending join is cleared is held as refused`() =
        runTest {
            val phone = phone()
            phone.pendingJoins.saved = PENDING
            phone.service.answer = { JoinResult.Refused }
            val online = phone.launch()

            leavingWhen({ phone.pendingJoins.afterWrite = it }) { online.resume() }

            assertNull(phone.pendingJoins.saved)
            assertNull(phone.seats.saved)
            assertEquals(OnlineSeatStatus.InviteRefused, online.status.value)
            assertEquals(OnlineSeatStatus.NoSeat, phone.relaunched())
        }

    @Test
    fun `a removed join discarded as its caller leaves is held as no Seat`() = runTest {
        val phone = phone()
        phone.pendingJoins.saved = PENDING
        phone.seats.saved = SEAT
        phone.service.answer = { JoinResult.Removed }
        val online = phone.launch()
        online.resume()

        leavingWhen({ phone.seats.afterWrite = it }) { online.discardRemovedJoin() }

        assertNull(phone.seats.saved)
        assertNull(phone.pendingJoins.saved)
        assertEquals(OnlineSeatStatus.NoSeat, online.status.value)
        assertEquals(OnlineSeatStatus.NoSeat, phone.relaunched())
    }

    @Test
    fun `a Seat removed as its caller leaves is held as no Seat`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        val online = phone.launch()
        online.load()

        leavingWhen({ phone.seats.afterWrite = it }) { online.removeSeat(SEAT) }

        assertNull(phone.seats.saved)
        assertEquals(OnlineSeatStatus.NoSeat, online.status.value)
        assertEquals(OnlineSeatStatus.NoSeat, phone.relaunched())
    }

    @Test
    fun `a preassigned Seat saved as its caller leaves is held as the Seat`() = runTest {
        val phone = phone()
        phone.preassigned.waiting = SEAT
        val online = phone.launch()

        leavingWhen({ phone.seats.afterWrite = it }) { online.load() }

        assertEquals(SEAT, phone.seats.saved)
        assertNull(phone.preassigned.waiting)
        assertEquals(OnlineSeatStatus.Seat(SEAT), online.status.value)
        assertEquals(OnlineSeatStatus.Seat(SEAT), phone.relaunched())
    }

    @Test
    fun `a pending action saved as its caller leaves is held with the Seat`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT
        val online = phone.launch()
        online.load()
        val game = online.openGame("game-1")
        val acting = SEAT.copy(pending = ACTION)

        leavingWhen({ phone.seats.afterWrite = it }) { game.savePendingAction(ACTION) }

        assertEquals(acting, phone.seats.saved)
        assertEquals(OnlineSeatStatus.Seat(acting), online.status.value)
        assertEquals(ACTION, online.openGame("game-1").seat.pending)
        assertEquals(OnlineSeatStatus.Seat(acting), phone.relaunched())
    }

    @Test
    fun `a pending action cleared as its caller leaves is held as cleared`() = runTest {
        val phone = phone()
        phone.seats.saved = SEAT.copy(pending = ACTION)
        val online = phone.launch()
        online.load()
        val game = online.openGame("game-1")

        leavingWhen({ phone.seats.afterWrite = it }) { game.savePendingAction(null) }

        assertEquals(SEAT, phone.seats.saved)
        assertEquals(OnlineSeatStatus.Seat(SEAT), online.status.value)
        assertEquals(OnlineSeatStatus.Seat(SEAT), phone.relaunched())
    }

    @Test
    fun `a join whose caller leaves as its Pending join is saved is held as a Pending join`() =
        runTest {
            val phone = phone()
            val online = phone.launch()

            leavingWhen({ phone.pendingJoins.afterWrite = it }) { online.join("invite-1") }

            assertEquals("invite-1", phone.pendingJoins.saved?.invite)
            assertEquals(emptyList<PendingJoin>(), phone.service.joins)
            assertTrue(online.status.value is OnlineSeatStatus.PendingJoin)
            assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.Waiting), phone.relaunched())
        }

    /**
     * Runs [step] for a caller that leaves at the moment [arm]'s hook runs: just after a write
     * has happened, and before the repository's `withContext` returns to the caller.
     */
    private suspend fun TestScope.leavingWhen(
        arm: (leave: () -> Unit) -> Unit,
        step: suspend () -> Unit
    ) {
        lateinit var caller: Job
        arm { caller.cancel() }
        caller = launch { step() }
        caller.join()
        assertTrue(caller.isCancelled)
    }

    /** What a new repository over the same stores holds once it has read them. */
    private suspend fun OnlinePhone.relaunched() = launch().also { it.load() }.status.value
}
