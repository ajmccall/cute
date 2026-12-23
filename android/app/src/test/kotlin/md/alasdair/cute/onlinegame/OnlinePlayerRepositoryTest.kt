package md.alasdair.cute.onlinegame

import java.util.UUID
import java.util.concurrent.CountDownLatch
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import md.alasdair.cute.chess.Side
import md.alasdair.cute.onlinegame.data.GoogleSignInResult
import md.alasdair.cute.onlinegame.data.NameError
import md.alasdair.cute.onlinegame.data.NameSaveResult
import md.alasdair.cute.onlinegame.data.OnlineStatus
import md.alasdair.cute.onlinegame.data.PendingStep
import md.alasdair.cute.onlinegame.data.PendingUi
import md.alasdair.cute.onlinegame.data.ServerAddressSource
import md.alasdair.cute.onlinegame.data.SignedInGame
import md.alasdair.cute.onlinegame.data.SignedOutReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnlinePlayerRepositoryTest {
    private fun TestScope.phone() = OnlinePhone(StandardTestDispatcher(testScheduler))

    @Test
    fun `no saved sign-in starts signed out without calling the service`() = runTest {
        val phone = phone()
        val online = phone.launch()

        online.load()

        assertEquals(OnlineStatus.SignedOut(), online.status.value)
        assertTrue(phone.service.lookups.isEmpty())
    }

    @Test
    fun `Google cancellation returns to signed out without an exchange`() = runTest {
        val phone = phone()
        phone.google.result = GoogleSignInResult.Cancelled
        val online = phone.launch()

        online.signIn()

        assertEquals(OnlineStatus.SignedOut(), online.status.value)
        assertTrue(phone.service.exchanges.isEmpty())
        assertNull(phone.signIns.saved)
    }

    @Test
    fun `Google failure explains that sign-in failed`() = runTest {
        val phone = phone()
        phone.google.result = GoogleSignInResult.Failed
        val online = phone.launch()

        online.signIn()

        assertEquals(OnlineStatus.SignedOut(SignedOutReason.SignInFailed), online.status.value)
        assertNull(phone.signIns.saved)
    }

    @Test
    fun `Google ID token without a Player subject fails sign-in without an exchange`() = runTest {
        val phone = phone()
        phone.google.result = GoogleSignInResult.SignedIn("not-a-jwt")
        val online = phone.launch()

        online.signIn()

        assertEquals(OnlineStatus.SignedOut(SignedOutReason.SignInFailed), online.status.value)
        assertTrue(phone.service.exchanges.isEmpty())
        assertNull(phone.signIns.saved)
    }

    @Test
    fun `first sign-in saves Player token and suggestion and opens choosing name`() = runTest {
        val phone = phone()
        phone.google.result = GoogleSignInResult.SignedIn(googleIdToken())
        phone.service.exchangeAnswer = {
            SessionReply.SignedIn("new-player-token", null, "Ada")
        }
        val online = phone.launch()

        online.signIn()

        assertEquals(OnlineStatus.ChoosingName("Ada"), online.status.value)
        assertEquals(
            PlayerSignIn(OnlinePhone.ADDRESS, PLAYER_KEY, "new-player-token", null, "Ada"),
            phone.signIns.saved
        )
        assertEquals(1, phone.service.exchanges.size)
        assertTrue(phone.service.exchanges.single().nonce.isNotBlank())
        assertEquals(googleIdToken(), phone.service.exchanges.single().idToken)
        assertTrue(phone.service.lookups.isEmpty())
    }

    @Test
    fun `fresh sign-in of an existing named Player opens the lookup and its game`() = runTest {
        val phone = phone()
        phone.google.result = GoogleSignInResult.SignedIn(googleIdToken())
        phone.service.exchangeAnswer = {
            SessionReply.SignedIn("player-token", "Ada", null)
        }
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        val online = phone.launch()

        online.signIn()

        assertEquals(
            OnlineStatus.SignedIn("Ada", SignedInGame.Active(GAME_REPLY.game, Side.White)),
            online.status.value
        )
        assertEquals(listOf(OnlinePhone.ADDRESS to "player-token"), phone.service.lookups)
    }

    @Test
    fun `sign-in exchange retry resends the same ID token and nonce after an outage`() = runTest {
        val phone = phone()
        phone.google.result = GoogleSignInResult.SignedIn(googleIdToken())
        phone.service.exchangeAnswer = { SessionReply.Uncertain }
        val online = phone.launch()
        online.signIn()
        assertEquals(OnlineStatus.SignInUnreachable, online.status.value)
        assertNull(phone.signIns.saved)

        phone.service.exchangeAnswer = {
            SessionReply.SignedIn("player-token", "Ada", null)
        }
        online.retry()

        assertEquals(2, phone.service.exchanges.size)
        assertEquals(phone.service.exchanges[0], phone.service.exchanges[1])
        assertEquals(SIGN_IN, phone.signIns.saved)
        assertTrue(online.status.value is OnlineStatus.SignedIn)
    }

    @Test
    fun `a rejected exchange shows sign-in failed and stores nothing`() = runTest {
        val phone = phone()
        phone.google.result = GoogleSignInResult.SignedIn(googleIdToken("invalid-subject"))
        phone.service.exchangeAnswer = { SessionReply.Error(401, "invalidCredential") }
        val online = phone.launch()

        online.signIn()

        assertEquals(OnlineStatus.SignedOut(SignedOutReason.SignInFailed), online.status.value)
        assertNull(phone.signIns.saved)
    }

    @Test
    fun `saved sign-in with a confirmed name looks up the Player's game`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        val online = phone.launch()

        online.load()

        assertEquals(
            OnlineStatus.SignedIn("Ada", SignedInGame.Active(GAME_REPLY.game, Side.White)),
            online.status.value
        )
        assertEquals(listOf(OnlinePhone.ADDRESS to "player-token"), phone.service.lookups)
    }

    @Test
    fun `confirmed absence offers Join and does not assume a removal`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
        val online = phone.launch()

        online.load()

        assertEquals(
            OnlineStatus.SignedIn("Ada", SignedInGame.None),
            online.status.value
        )
    }

    @Test
    fun `service outage during lookup keeps the saved sign-in and offers Retry`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.Uncertain }
        val online = phone.launch()

        online.load()
        assertEquals(
            OnlineStatus.SignedIn("Ada", SignedInGame.Unreachable),
            online.status.value
        )
        assertEquals(SIGN_IN, phone.signIns.saved)

        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        online.retry()
        assertEquals(
            OnlineStatus.SignedIn("Ada", SignedInGame.Active(GAME_REPLY.game, Side.White)),
            online.status.value
        )
    }

    @Test
    fun `confirmed invalid saved sign-in clears the sign-in and hides game data`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.requests.saved = joinRequest("old-join")
        phone.actions.saved = SavedPendingAction(PLAYER_KEY, ACTION)
        phone.service.lookupAnswer = { _, _ -> ServiceReply.Error(401, "invalidCredential") }
        val online = phone.launch()

        online.load()

        assertEquals(OnlineStatus.SignedOut(SignedOutReason.Invalidated), online.status.value)
        assertNull(phone.signIns.saved)
        assertEquals(joinRequest("old-join"), phone.requests.saved)
        assertEquals(SavedPendingAction(PLAYER_KEY, ACTION), phone.actions.saved)
    }

    @Test
    fun `an unreadable saved sign-in is not discarded and offers Retry`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.signIns.unreadable = true
        val online = phone.launch()

        online.load()
        assertEquals(OnlineStatus.CannotReadSignIn, online.status.value)
        assertEquals(SIGN_IN, phone.signIns.saved)

        phone.signIns.unreadable = false
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        online.retry()
        assertTrue(online.status.value is OnlineStatus.SignedIn)
    }

    @Test
    fun `saved sign-in without a name opens choosing name with its stored suggestion`() = runTest {
        val phone = phone()
        phone.signIns.saved = NAMELESS_SIGN_IN
        val online = phone.launch()

        online.load()

        assertEquals(OnlineStatus.ChoosingName("Ada"), online.status.value)
        assertTrue(phone.service.lookups.isEmpty())
    }

    @Test
    fun `name save stores the confirmed name and returns to the game lookup`() = runTest {
        val phone = phone()
        phone.signIns.saved = NAMELESS_SIGN_IN
        phone.service.nameAnswer = { NameReply.Saved(it.name) }
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        val online = phone.launch()
        online.load()

        val result = online.saveName("Ada")

        assertEquals(NameSaveResult.Saved, result)
        assertEquals(
            PlayerSignIn(OnlinePhone.ADDRESS, PLAYER_KEY, "player-token", "Ada", null),
            phone.signIns.saved
        )
        assertEquals(
            OnlineStatus.SignedIn("Ada", SignedInGame.Active(GAME_REPLY.game, Side.White)),
            online.status.value
        )
        assertEquals(
            NameCall(OnlinePhone.ADDRESS, "player-token", "Ada"),
            phone.service.names.single()
        )
    }

    @Test
    fun `taken and invalid names reject with their own errors and keep the Player unnamed`() =
        runTest {
            for ((code, expected) in listOf(
                "nameTaken" to NameError.Taken,
                "invalidName" to NameError.Invalid
            )) {
                val phone = phone()
                phone.signIns.saved = NAMELESS_SIGN_IN
                phone.service.nameAnswer =
                    { NameReply.Error(if (code == "nameTaken") 409 else 422, code) }
                val online = phone.launch()
                online.load()

                assertEquals(NameSaveResult.Rejected(expected), online.saveName("bad"))
                assertEquals(OnlineStatus.ChoosingName("Ada"), online.status.value)
                assertEquals(NAMELESS_SIGN_IN, phone.signIns.saved)
            }
        }

    @Test
    fun `name save outage reports unreachable and keeps the sign-in for Retry`() = runTest {
        val phone = phone()
        phone.signIns.saved = NAMELESS_SIGN_IN
        phone.service.nameAnswer = { NameReply.Uncertain }
        val online = phone.launch()
        online.load()

        assertEquals(NameSaveResult.Unreachable, online.saveName("Ada"))
        assertEquals(OnlineStatus.ChoosingName("Ada"), online.status.value)
        assertEquals(NAMELESS_SIGN_IN, phone.signIns.saved)

        phone.service.nameAnswer = { NameReply.Saved(it.name) }
        phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
        assertEquals(NameSaveResult.Saved, online.saveName("Ada"))
        assertEquals(OnlineStatus.SignedIn("Ada", SignedInGame.None), online.status.value)
    }

    @Test
    fun `a rename accepted by the service keeps captured Seat names unchanged`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        phone.service.nameAnswer = { NameReply.Saved(it.name) }
        val online = phone.launch()
        online.load()

        assertEquals(NameSaveResult.Saved, online.saveName("Ada Lovelace"))
        val status = online.status.value as OnlineStatus.SignedIn
        assertEquals("Ada Lovelace", status.name)
        assertEquals(SeatNames("Ada", "Grace"), (status.game as SignedInGame.Active).snapshot.names)
        assertEquals(
            PlayerSignIn(OnlinePhone.ADDRESS, PLAYER_KEY, "player-token", "Ada Lovelace"),
            phone.signIns.saved
        )
        assertEquals(1, phone.service.lookups.size)
    }

    @Test
    fun `name save with an invalid sign-in clears it and signs out`() = runTest {
        val phone = phone()
        phone.signIns.saved = NAMELESS_SIGN_IN
        phone.service.nameAnswer = { NameReply.Error(401, "invalidCredential") }
        val online = phone.launch()
        online.load()

        assertEquals(NameSaveResult.SignedOut, online.saveName("Ada"))
        assertEquals(OnlineStatus.SignedOut(SignedOutReason.Invalidated), online.status.value)
        assertNull(phone.signIns.saved)
    }

    @Test
    fun `sign out clears the saved sign-in offline and keeps hiding Player data`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        val online = phone.launch()
        online.load()

        online.signOut()
        advanceUntilIdle()

        assertEquals(OnlineStatus.SignedOut(), online.status.value)
        assertNull(phone.signIns.saved)
        assertEquals(listOf(OnlinePhone.ADDRESS to "player-token"), phone.service.signOuts)
        assertEquals(1, phone.google.signsOut)
    }

    @Test
    fun `sign out doesn't wait for the answer to a check given up`() = runBlocking {
        val phone = OnlinePhone(Dispatchers.IO)
        val asked = CountDownLatch(1)
        val answer = CountDownLatch(1)
        val answered = CountDownLatch(1)
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ ->
            asked.countDown()
            answer.await()
            answered.countDown()
            GAME_REPLY
        }
        val online = phone.launch()
        try {
            val check = launch(Dispatchers.IO) { online.load() }
            withContext(Dispatchers.IO) { asked.await() }
            check.cancel()

            withTimeout(5.seconds) { online.signOut() }
            answer.countDown()
            withContext(Dispatchers.IO) { answered.await() }
            check.join()

            assertEquals(OnlineStatus.SignedOut(), online.status.value)
            assertNull(phone.signIns.saved)
        } finally {
            answer.countDown()
        }
    }

    @Test
    fun `a board that comes back checks at once while its last check waits`() = runBlocking {
        val phone = OnlinePhone(Dispatchers.IO)
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        val online = phone.launch()
        online.load()
        val board = online.openGame("game-1")
        val asked = CountDownLatch(1)
        val answer = CountDownLatch(1)
        phone.service.lookupAnswer = { _, _ ->
            if (asked.count > 0) {
                asked.countDown()
                answer.await()
            }
            GAME_REPLY
        }
        try {
            val check = launch(Dispatchers.IO) { board.fetch() }
            withContext(Dispatchers.IO) { asked.await() }

            withTimeout(5.seconds) {
                check.cancelAndJoin()
                assertEquals(GAME_REPLY, board.fetch())
            }
        } finally {
            answer.countDown()
        }
    }

    @Test
    fun `abandoning first-time name choice returns to the signed-out entry`() = runTest {
        val phone = phone()
        phone.signIns.saved = NAMELESS_SIGN_IN
        val online = phone.launch()
        online.load()
        assertEquals(OnlineStatus.ChoosingName("Ada"), online.status.value)

        online.abandonFirstNameChoice()
        advanceUntilIdle()

        assertEquals(OnlineStatus.SignedOut(), online.status.value)
        assertNull(phone.signIns.saved)
    }

    @Test
    fun `join saves one durable join id before sending and clears it on confirmation`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
        phone.service.matchAnswer = {
            assertEquals(phone.requests.saved?.requestId, it.joinId)
            assertTrue(phone.requests.saved is PendingRequest.Join)
            gameReply(state = Snapshot.State.Waiting, revision = 0)
        }
        val online = phone.launch()
        online.load()

        online.matchmake(OnlineTarget.Fifteen)

        val call = phone.service.matches.single()
        assertEquals("player-token", call.playerToken)
        assertEquals(call.joinId, UUID.fromString(call.joinId).toString())
        assertNull(phone.requests.saved)
        assertEquals(
            OnlineStatus.SignedIn(
                "Ada",
                SignedInGame.Active(
                    gameReply(state = Snapshot.State.Waiting, revision = 0).game,
                    Side.White
                )
            ),
            online.status.value
        )
    }

    @Test
    fun `join saves its chosen target before sending and retries that exact target`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
        var savedTarget: OnlineTarget? = null
        phone.service.matchAnswer = {
            savedTarget = (phone.requests.saved as? PendingRequest.Join)?.target
            ServiceReply.Uncertain
        }
        val online = phone.launch()
        online.load()

        online.matchmake(OnlineTarget.Seven)

        val request = checkNotNull(phone.requests.saved) as PendingRequest.Join
        assertEquals(OnlineTarget.Seven, request.target)
        assertEquals(OnlineTarget.Seven, savedTarget)
        val sent = phone.service.matches.single()
        assertEquals(OnlineTarget.Seven, sent.target)

        // A later selection never replaces the saved target for a retry or reopen.
        phone.service.matchAnswer = {
            gameReply(state = Snapshot.State.Waiting, revision = 0, target = 7)
        }
        online.matchmake(OnlineTarget.Three)
        assertEquals(1, phone.service.matches.size)
        val reopened = phone.launch()
        reopened.load()
        assertEquals(
            PendingUi.Join(PendingStep.Waiting),
            (reopened.status.value as OnlineStatus.SignedIn).pending
        )
        reopened.resume()

        assertEquals(listOf(sent, sent), phone.service.matches)
        assertEquals(OnlineTarget.Seven, phone.service.matches.last().target)
        assertNull(phone.requests.saved)
        val active = (reopened.status.value as OnlineStatus.SignedIn).game as SignedInGame.Active
        assertEquals(7, active.snapshot.match.target)
    }

    @Test
    fun `a joinIdReused refusal keeps the saved request and target for the identical retry`() =
        runTest {
            val phone = phone()
            phone.signIns.saved = SIGN_IN
            phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
            phone.service.matchAnswer = { ServiceReply.Error(409, "joinIdReused") }
            val online = phone.launch()
            online.load()

            online.matchmake(OnlineTarget.One)

            val sent = phone.service.matches.single()
            assertEquals(OnlineTarget.One, sent.target)
            assertEquals(
                PendingUi.Join(PendingStep.NoAnswer),
                (online.status.value as OnlineStatus.SignedIn).pending
            )
            assertEquals(OnlineTarget.One, (phone.requests.saved as? PendingRequest.Join)?.target)

            phone.service.matchAnswer = {
                gameReply(state = Snapshot.State.Waiting, revision = 0, target = 1)
            }
            online.retry()

            assertEquals(listOf(sent, sent), phone.service.matches)
            assertNull(phone.requests.saved)
            assertEquals(
                1,
                ((online.status.value as OnlineStatus.SignedIn).game as SignedInGame.Active)
                    .snapshot.match.target
            )
        }

    @Test
    fun `a join that cannot be saved securely is never sent`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
        phone.requests.failsSaves = true
        val online = phone.launch()
        online.load()

        online.matchmake(OnlineTarget.Fifteen)

        assertTrue(phone.service.matches.isEmpty())
        assertEquals(
            OnlineStatus.SignedIn(
                "Ada",
                SignedInGame.None,
                PendingUi.Join(PendingStep.NotSaved)
            ),
            online.status.value
        )
    }

    @Test
    fun `a previous removed expired or cancelled match does not settle a dropped requeue`() =
        runTest {
            for ((code, gone) in listOf(
                "gameRemoved" to SignedInGame.Removed,
                "gameExpired" to SignedInGame.Expired,
                "gameCancelled" to SignedInGame.Cancelled
            )) {
                val phone = phone()
                phone.signIns.saved = SIGN_IN
                phone.service.lookupAnswer = { _, _ -> ServiceReply.Error(410, code) }
                phone.service.matchAnswer = { ServiceReply.Uncertain }
                val online = phone.launch()
                online.load()
                online.matchmake(OnlineTarget.Fifteen)
                val original = phone.service.matches.single()

                val reopened = phone.launch()
                reopened.load()
                assertEquals(
                    OnlineStatus.SignedIn("Ada", gone, PendingUi.Join(PendingStep.Waiting)),
                    reopened.status.value
                )

                val waiting = gameReply(state = Snapshot.State.Waiting, revision = 0)
                phone.service.matchAnswer = { waiting }
                reopened.retry()
                assertEquals(listOf(original, original), phone.service.matches)
                assertEquals(
                    OnlineStatus.SignedIn("Ada", SignedInGame.Active(waiting.game, Side.White)),
                    reopened.status.value
                )
            }
        }

    @Test
    fun `confirmed expiry of the original join allows a fresh join id`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.requests.saved = joinRequest("saved-join")
        val expired = ServiceReply.Error(410, "gameExpired")
        phone.service.lookupAnswer = { _, _ -> expired }
        phone.service.matchAnswer = { expired }
        val online = phone.launch()

        online.load()
        online.resume()

        assertEquals("saved-join", phone.service.matches.single().joinId)
        assertEquals(OnlineStatus.SignedIn("Ada", SignedInGame.Expired), online.status.value)

        phone.service.matchAnswer = { gameReply(state = Snapshot.State.Waiting, revision = 0) }
        online.matchmake(OnlineTarget.Fifteen)
        assertEquals(2, phone.service.matches.size)
        assertNotEquals("saved-join", phone.service.matches.last().joinId)
    }

    @Test
    fun `a terminal join receipt does not replace the current match found on reopen`() = runTest {
        val phone = phone()
        val current = gameReply(gameId = "game-2", matchId = "match-2")
        phone.signIns.saved = SIGN_IN
        phone.requests.saved = joinRequest("saved-join")
        phone.service.lookupAnswer = { _, _ -> current }
        phone.service.matchAnswer = { gameReply(state = Snapshot.State.MatchOver) }
        val online = phone.launch()

        online.load()
        assertEquals(
            OnlineStatus.SignedIn(
                "Ada",
                SignedInGame.Active(current.game, Side.White),
                PendingUi.Join(PendingStep.Waiting)
            ),
            online.status.value
        )
        online.resume()

        assertEquals("saved-join", phone.service.matches.single().joinId)
        assertEquals(
            OnlineStatus.SignedIn("Ada", SignedInGame.Active(current.game, Side.White)),
            online.status.value
        )
    }

    @Test
    fun `an unanswered join stays pending and Resume sends the identical request`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
        phone.service.matchAnswer = { ServiceReply.Uncertain }
        val online = phone.launch()
        online.load()
        online.matchmake(OnlineTarget.Fifteen)
        val request = phone.requests.saved
        assertTrue(request != null)
        assertEquals(
            PendingUi.Join(PendingStep.NoAnswer),
            (online.status.value as OnlineStatus.SignedIn).pending
        )

        val reopened = phone.launch()
        reopened.load()
        assertEquals(
            PendingUi.Join(PendingStep.Waiting),
            (reopened.status.value as OnlineStatus.SignedIn).pending
        )
        assertEquals(1, phone.service.matches.size)

        phone.service.matchAnswer = { gameReply() }
        reopened.resume()
        assertEquals(2, phone.service.matches.size)
        assertEquals(phone.service.matches[0], phone.service.matches[1])
        assertNull(phone.requests.saved)
        assertTrue((reopened.status.value as OnlineStatus.SignedIn).game is SignedInGame.Active)
    }

    @Test
    fun `reopening does not resend a pending join before Resume`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.requests.saved = joinRequest("saved-join")
        val online = phone.launch()

        online.load()

        assertEquals(0, phone.service.matches.size)
        assertEquals(
            PendingUi.Join(PendingStep.Waiting),
            (online.status.value as OnlineStatus.SignedIn).pending
        )
        assertEquals(1, phone.service.lookups.size)
    }

    @Test
    fun `an active game refusal on join clears the request and shows the current game`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        var lookups = 0
        phone.service.lookupAnswer = { _, _ ->
            if (lookups++ == 0) ServiceReply.NoGame else GAME_REPLY
        }
        phone.service.matchAnswer = { ServiceReply.Error(409, "activeGame") }
        val online = phone.launch()
        online.load()

        online.matchmake(OnlineTarget.Fifteen)

        assertNull(phone.requests.saved)
        assertEquals(
            OnlineStatus.SignedIn(
                "Ada",
                SignedInGame.Active(GAME_REPLY.game, Side.White)
            ),
            online.status.value
        )
    }

    @Test
    fun `join expiry clears the pending request and allows another join`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
        phone.service.matchAnswer = { ServiceReply.Error(410, "gameExpired") }
        val online = phone.launch()
        online.load()

        online.matchmake(OnlineTarget.Fifteen)

        assertEquals(OnlineStatus.SignedIn("Ada", SignedInGame.Expired), online.status.value)
        assertNull(phone.requests.saved)

        phone.service.matchAnswer = { gameReply(state = Snapshot.State.Waiting, revision = 0) }
        online.matchmake(OnlineTarget.Fifteen)
        assertEquals(2, phone.service.matches.size)
        assertEquals(
            OnlineStatus.SignedIn(
                "Ada",
                SignedInGame.Active(
                    gameReply(state = Snapshot.State.Waiting, revision = 0).game,
                    Side.White
                )
            ),
            online.status.value
        )
    }

    @Test
    fun `lookup reports expiry and the Player can join again`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.Error(410, "gameExpired") }
        phone.service.matchAnswer = { gameReply(state = Snapshot.State.Waiting, revision = 0) }
        val online = phone.launch()
        online.load()
        assertEquals(OnlineStatus.SignedIn("Ada", SignedInGame.Expired), online.status.value)

        online.matchmake(OnlineTarget.Fifteen)

        assertEquals(1, phone.service.matches.size)
        assertNotEquals("game-1", phone.service.matches.single().joinId)
    }

    @Test
    fun `confirmed removal is explained and allows joining a fresh game`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.Error(410, "gameRemoved") }
        phone.service.matchAnswer =
            { gameReply(gameId = "game-2", state = Snapshot.State.Waiting, revision = 0) }
        val online = phone.launch()
        online.load()
        assertEquals(OnlineStatus.SignedIn("Ada", SignedInGame.Removed), online.status.value)

        online.matchmake(OnlineTarget.Fifteen)

        assertEquals(
            OnlineStatus.SignedIn(
                "Ada",
                SignedInGame.Active(
                    gameReply(gameId = "game-2", state = Snapshot.State.Waiting, revision = 0).game,
                    Side.White
                )
            ),
            online.status.value
        )
    }

    @Test
    fun `a requeue dropped before commit is still pending when reopen finds the previous match`() =
        runTest {
            val phone = phone()
            val previous = gameReply(state = Snapshot.State.MatchOver)
            phone.signIns.saved = SIGN_IN
            phone.service.lookupAnswer = { _, _ -> previous }
            phone.service.matchAnswer = { ServiceReply.Uncertain }
            val online = phone.launch()
            online.load()
            online.matchmake(OnlineTarget.Fifteen)
            val original = phone.service.matches.single()

            val reopened = phone.launch()
            reopened.load()
            assertEquals(
                OnlineStatus.SignedIn(
                    "Ada",
                    SignedInGame.Active(previous.game, Side.White),
                    PendingUi.Join(PendingStep.Waiting)
                ),
                reopened.status.value
            )
            reopened.matchmake(OnlineTarget.Fifteen)
            assertEquals(listOf(original), phone.service.matches)

            val waiting = gameReply(
                gameId = "game-2",
                matchId = "match-2",
                state = Snapshot.State.Waiting,
                revision = 0
            )
            phone.service.matchAnswer = { waiting }
            reopened.resume()
            assertEquals(listOf(original, original), phone.service.matches)
            assertEquals(
                OnlineStatus.SignedIn("Ada", SignedInGame.Active(waiting.game, Side.White)),
                reopened.status.value
            )
        }

    @Test
    fun `finished game keeps its final board and allows joining another`() = runTest {
        val phone = phone()
        val finished = gameReply(state = Snapshot.State.MatchOver)
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> finished }
        phone.service.matchAnswer =
            { gameReply(gameId = "game-2", state = Snapshot.State.Waiting, revision = 0) }
        val online = phone.launch()
        online.load()

        online.matchmake(OnlineTarget.Fifteen)

        assertEquals(1, phone.service.matches.size)
        assertEquals(
            "game-2",
            ((online.status.value as OnlineStatus.SignedIn).game as SignedInGame.Active).snapshot.id
        )
    }

    @Test
    fun `an unfinished game blocks another join`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        val online = phone.launch()
        online.load()

        online.matchmake(OnlineTarget.Fifteen)

        assertTrue(phone.service.matches.isEmpty())
        assertNull(phone.requests.saved)
    }

    @Test
    fun `cancellation saves its id before sending and confirms matched or cancelled`() = runTest {
        val waiting = gameReply(state = Snapshot.State.Waiting, revision = 0)
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> waiting }
        phone.service.cancelAnswer = {
            assertEquals(phone.requests.saved?.requestId, it.cancelId)
            assertTrue(phone.requests.saved is PendingRequest.Cancel)
            CancelReply.Cancelled
        }
        val online = phone.launch()
        online.load()

        online.cancelWaiting()

        assertNull(phone.requests.saved)
        assertEquals(OnlineStatus.SignedIn("Ada", SignedInGame.Cancelled), online.status.value)
        assertEquals(1, phone.service.cancels.size)

        val matchedPhone = phone()
        matchedPhone.signIns.saved = SIGN_IN
        matchedPhone.service.lookupAnswer = { _, _ -> waiting }
        matchedPhone.service.cancelAnswer = {
            CancelReply.Other(gameReply(state = Snapshot.State.Playing))
        }
        val matched = matchedPhone.launch()
        matched.load()
        matched.cancelWaiting()
        assertEquals(
            OnlineStatus.SignedIn(
                "Ada",
                SignedInGame.Active(gameReply().game, Side.White)
            ),
            matched.status.value
        )
    }

    @Test
    fun `uncertain cancellation stays pending and retries the same id`() = runTest {
        val waiting = gameReply(state = Snapshot.State.Waiting, revision = 0)
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> waiting }
        phone.service.cancelAnswer = { CancelReply.Other(ServiceReply.Uncertain) }
        val online = phone.launch()
        online.load()

        online.cancelWaiting()
        val saved = phone.requests.saved
        assertTrue(saved is PendingRequest.Cancel)
        assertEquals(
            PendingUi.Cancel(PendingStep.NoAnswer),
            (online.status.value as OnlineStatus.SignedIn).pending
        )

        phone.service.cancelAnswer = { CancelReply.Cancelled }
        online.retry()

        assertEquals(2, phone.service.cancels.size)
        assertEquals(phone.service.cancels[0], phone.service.cancels[1])
        assertNull(phone.requests.saved)
    }

    @Test
    fun `a cancellation that cannot be saved is never sent`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer =
            { _, _ -> gameReply(state = Snapshot.State.Waiting, revision = 0) }
        phone.requests.failsSaves = true
        val online = phone.launch()
        online.load()

        online.cancelWaiting()

        assertTrue(phone.service.cancels.isEmpty())
        assertEquals(
            PendingUi.Cancel(PendingStep.NotSaved),
            (online.status.value as OnlineStatus.SignedIn).pending
        )
    }

    @Test
    fun `pending action is saved with Player and game and found after relaunch`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        val online = phone.launch()
        online.load()
        val game = online.openGame("game-1")

        game.savePendingAction(ACTION)

        assertEquals(
            SavedPendingAction(PLAYER_KEY, ACTION),
            phone.actions.saved
        )
        val relaunched = phone.launch()
        relaunched.load()
        assertEquals(ACTION, relaunched.openGame("game-1").pendingAction)
        relaunched.openGame("game-1").savePendingAction(null)
        assertNull(phone.actions.saved)
    }

    @Test
    fun `once no match is under way a pending action is dropped and Play joins`() = runTest {
        for (answer in listOf(
            ServiceReply.NoGame,
            ServiceReply.Error(410, "gameRemoved"),
            ServiceReply.Error(410, "gameExpired"),
            ServiceReply.Error(410, "gameCancelled"),
            gameReply(state = Snapshot.State.MatchOver)
        )) {
            val phone = phone()
            phone.signIns.saved = SIGN_IN
            phone.actions.saved = SavedPendingAction(PLAYER_KEY, ACTION)
            phone.service.lookupAnswer = { _, _ -> answer }
            val waiting =
                gameReply(gameId = "game-2", state = Snapshot.State.Waiting, revision = 0)
            phone.service.matchAnswer = { waiting }
            val online = phone.launch()
            online.load()

            online.matchmake(OnlineTarget.Fifteen)

            assertEquals("$answer", 1, phone.service.matches.size)
            assertNull(phone.actions.saved)
            assertEquals(
                OnlineStatus.SignedIn("Ada", SignedInGame.Active(waiting.game, Side.White)),
                online.status.value
            )
            assertNull(online.openGame("game-2").pendingAction)
        }
    }

    @Test
    fun `a lookup that confirms nothing keeps the pending action and joins nothing`() = runTest {
        for (answer in listOf(ServiceReply.Uncertain, ServiceReply.Error(500, "internal"))) {
            val phone = phone()
            phone.signIns.saved = SIGN_IN
            phone.actions.saved = SavedPendingAction(PLAYER_KEY, ACTION)
            phone.service.lookupAnswer = { _, _ -> answer }
            val online = phone.launch()
            online.load()

            online.matchmake(OnlineTarget.Fifteen)

            assertTrue("$answer", phone.service.matches.isEmpty())
            assertEquals(SavedPendingAction(PLAYER_KEY, ACTION), phone.actions.saved)
        }
    }

    @Test
    fun `Play says so when a pending action can't be dropped, and Retry offers Play again`() =
        runTest {
            val phone = phone()
            phone.signIns.saved = SIGN_IN
            phone.actions.saved = SavedPendingAction(PLAYER_KEY, ACTION)
            phone.actions.failsClears = true
            phone.service.lookupAnswer = { _, _ -> ServiceReply.Error(410, "gameRemoved") }
            val online = phone.launch()
            online.load()

            online.matchmake(OnlineTarget.Fifteen)

            assertTrue(phone.service.matches.isEmpty())
            assertNull(phone.requests.saved)
            assertEquals(
                OnlineStatus.SignedIn(
                    "Ada",
                    SignedInGame.Removed,
                    PendingUi.Join(PendingStep.NotSaved)
                ),
                online.status.value
            )

            online.retry()

            assertEquals(OnlineStatus.SignedIn("Ada", SignedInGame.Removed), online.status.value)
        }

    @Test
    fun `a pending action from another Player is never shown or reused`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.actions.saved = SavedPendingAction(OTHER_PLAYER_KEY, ACTION)
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        val online = phone.launch()
        online.load()

        assertNull(online.openGame("game-1").pendingAction)
        assertEquals(
            SavedPendingAction(OTHER_PLAYER_KEY, ACTION),
            phone.actions.saved
        )
    }

    @Test
    fun `a pending request from another Player is ignored and never replayed`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.requests.saved = joinRequest("other-players-join", playerKey = OTHER_PLAYER_KEY)
        phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
        phone.service.matchAnswer = { gameReply(state = Snapshot.State.Waiting, revision = 0) }
        val online = phone.launch()
        online.load()
        assertEquals(
            OnlineStatus.SignedIn("Ada", SignedInGame.None),
            online.status.value
        )

        online.matchmake(OnlineTarget.Fifteen)

        val sent = phone.service.matches.single()
        assertNotEquals("other-players-join", sent.joinId)
        assertEquals("player-token", sent.playerToken)
    }

    @Test
    fun `a pending action that cannot be saved is reported and not sent`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        val online = phone.launch()
        online.load()
        val game = online.openGame("game-1")
        phone.actions.failsSaves = true

        val failure = runCatching { game.savePendingAction(ACTION) }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertNull(phone.actions.saved)
    }

    @Test
    fun `a game session reaches lookup and actions with the Player token`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        phone.service.actAnswer = { GAME_REPLY }
        val online = phone.launch()
        online.load()
        val game = online.openGame("game-1")

        assertEquals(GAME_REPLY, game.fetch())
        assertEquals(GAME_REPLY, game.send(ACTION))

        assertEquals(
            listOf(OnlinePhone.ADDRESS to "player-token"),
            phone.service.lookups.distinct()
        )
        assertEquals(
            ActCall(OnlinePhone.ADDRESS, "player-token", ACTION),
            phone.service.acts.single()
        )
    }

    @Test
    fun `invalidating a session clears the sign-in and view but keeps its pending action`() =
        runTest {
            val phone = phone()
            phone.signIns.saved = SIGN_IN
            phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
            val online = phone.launch()
            online.load()
            val game = online.openGame("game-1")
            game.savePendingAction(ACTION)

            game.invalidateSignIn()

            assertEquals(OnlineStatus.SignedOut(SignedOutReason.Invalidated), online.status.value)
            assertNull(phone.signIns.saved)
            assertEquals(
                SavedPendingAction(PLAYER_KEY, ACTION),
                phone.actions.saved
            )
            assertTrue(!game.isCurrent())
        }

    @Test
    fun `a build without a server address signs in nowhere and keeps Retry`() = runTest {
        val phone = phone()
        phone.google.result = GoogleSignInResult.SignedIn(googleIdToken())
        phone.address = ServerAddressSource { error("This build has no server address") }
        val online = phone.launch()

        online.signIn()

        assertEquals(OnlineStatus.SignInUnreachable, online.status.value)
        assertTrue(phone.service.exchanges.isEmpty())
        assertNull(phone.signIns.saved)
    }

    @Test
    fun `same Player's newer sign-in keeps pending join and sends it with the new token`() =
        runTest {
            val phone = phone()
            phone.signIns.saved = SIGN_IN
            phone.requests.saved = joinRequest("saved-join")
            phone.service.lookupAnswer = { _, _ -> ServiceReply.Error(401, "invalidCredential") }
            val online = phone.launch()
            online.load()
            assertEquals(
                OnlineStatus.SignedOut(SignedOutReason.Invalidated),
                online.status.value
            )
            assertEquals(joinRequest("saved-join"), phone.requests.saved)

            phone.google.result = GoogleSignInResult.SignedIn(googleIdToken(PLAYER_KEY))
            phone.service.exchangeAnswer = {
                SessionReply.SignedIn("new-player-token", "Ada", null)
            }
            phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
            online.signIn()

            assertEquals(
                OnlineStatus.SignedIn(
                    "Ada",
                    SignedInGame.None,
                    PendingUi.Join(PendingStep.Waiting)
                ),
                online.status.value
            )
            phone.service.matchAnswer = { gameReply(state = Snapshot.State.Waiting, revision = 0) }
            online.resume()

            val sent = phone.service.matches.single()
            assertEquals("saved-join", sent.joinId)
            assertEquals("new-player-token", sent.playerToken)
            assertNull(phone.requests.saved)
        }

    @Test
    fun `same Player's newer sign-in keeps pending action for the current token`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.actions.saved = SavedPendingAction(PLAYER_KEY, ACTION)
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        val online = phone.launch()
        online.load()
        online.signOut()
        advanceUntilIdle()
        assertEquals(ACTION, phone.actions.saved?.action)

        phone.google.result = GoogleSignInResult.SignedIn(googleIdToken(PLAYER_KEY))
        phone.service.exchangeAnswer = {
            SessionReply.SignedIn("new-player-token", "Ada", null)
        }
        phone.service.actAnswer = { GAME_REPLY }
        online.signIn()

        val game = online.openGame("game-1")
        assertEquals(ACTION, game.pendingAction)
        assertEquals(GAME_REPLY, game.send(ACTION))
        assertEquals("new-player-token", phone.service.acts.single().playerToken)
    }

    @Test
    fun `invalidation keeps pending records scoped to the Player and hides them from another`() =
        runTest {
            val phone = phone()
            phone.signIns.saved = SIGN_IN
            phone.requests.saved = joinRequest("old-join")
            phone.actions.saved = SavedPendingAction(PLAYER_KEY, ACTION)
            phone.service.lookupAnswer = { _, _ -> ServiceReply.Error(401, "invalidCredential") }
            val online = phone.launch()
            online.load()
            assertEquals(
                OnlineStatus.SignedOut(SignedOutReason.Invalidated),
                online.status.value
            )
            assertNull(phone.signIns.saved)
            assertEquals(joinRequest("old-join"), phone.requests.saved)
            assertEquals(SavedPendingAction(PLAYER_KEY, ACTION), phone.actions.saved)

            phone.google.result = GoogleSignInResult.SignedIn(googleIdToken(OTHER_PLAYER_KEY))
            phone.service.exchangeAnswer = {
                SessionReply.SignedIn("other-player-token", "Grace", null)
            }
            phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
            online.signIn()

            val status = online.status.value as OnlineStatus.SignedIn
            assertEquals("Grace", status.name)
            assertEquals(OTHER_PLAYER_KEY, phone.signIns.saved?.playerKey)
            assertEquals("other-player-token", phone.signIns.saved?.playerToken)
            assertNull(status.pending)
            assertNull(phone.requests.saved)
            assertNull(phone.actions.saved)
            assertTrue(phone.service.matches.isEmpty())
        }

    @Test
    fun `signing out then in as another Player clears old pending records`() = runTest {
        val phone = phone()
        phone.signIns.saved = SIGN_IN
        phone.requests.saved = joinRequest("old-join")
        phone.actions.saved = SavedPendingAction(PLAYER_KEY, ACTION)
        phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
        val online = phone.launch()
        online.load()
        online.signOut()

        phone.google.result = GoogleSignInResult.SignedIn(googleIdToken(OTHER_PLAYER_KEY))
        phone.service.exchangeAnswer = {
            SessionReply.SignedIn("new-player-token", "Grace", null)
        }
        online.signIn()

        val status = online.status.value as OnlineStatus.SignedIn
        assertEquals("Grace", status.name)
        assertEquals("new-player-token", phone.signIns.saved?.playerToken)
        assertEquals(OTHER_PLAYER_KEY, phone.signIns.saved?.playerKey)
        assertNull(status.pending)
        assertNull(phone.requests.saved)
        assertNull(phone.actions.saved)
        assertTrue(phone.service.matches.isEmpty())
    }

    private fun joinRequest(
        requestId: String,
        playerKey: String = PLAYER_KEY,
        target: OnlineTarget = OnlineTarget.Fifteen
    ) = PendingRequest.Join(
        playerKey,
        OnlinePhone.ADDRESS,
        requestId,
        target
    )
}
