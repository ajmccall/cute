package md.alasdair.cute.onlinegame

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.MainDispatcherRule
import md.alasdair.cute.onlinegame.data.GoogleSignInResult
import md.alasdair.cute.onlinegame.data.OnlineStatus
import md.alasdair.cute.onlinegame.data.PendingStep
import md.alasdair.cute.onlinegame.data.PendingUi
import md.alasdair.cute.onlinegame.data.SignedInGame
import md.alasdair.cute.onlinegame.data.SignedOutReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnlineEntryViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val phone = OnlinePhone(StandardTestDispatcher(main.dispatcher.scheduler))

    private fun OnlineEntryViewModel.comeBack() {
        screenLeft()
        refreshOnReturn()
    }

    @Test
    fun `opening Online play checks first, then offers Sign in with Google when signed out`() =
        runTest {
            val entry = OnlineEntryViewModel(phone.launch())
            assertEquals(OnlineEntryState.Checking, entry.uiState.value)

            advanceUntilIdle()

            assertEquals(OnlineEntryState.SignedOut(), entry.uiState.value)
        }

    @Test
    fun `Online play checks once as it opens and again each time it comes back`() = runTest {
        phone.signIns.saved = SIGN_IN
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        entry.refreshOnReturn()
        advanceUntilIdle()
        assertEquals(1, phone.service.lookups.size)

        entry.comeBack()
        advanceUntilIdle()
        assertEquals(2, phone.service.lookups.size)

        // Back before the name screen has finished opening, so this one never stopped.
        entry.nameOpened()
        entry.refreshOnReturn()
        advanceUntilIdle()
        assertEquals(3, phone.service.lookups.size)
    }

    @Test
    fun `a saved sign-in with no game offers Join game`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()

        assertEquals(
            OnlineEntryState.SignedIn("Ada", SignedInGame.None),
            entry.uiState.value
        )
    }

    @Test
    fun `a saved active game offers Resume and does not start another join`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        assertEquals(
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.Active(GAME_REPLY.game, Side.White)
            ),
            entry.uiState.value
        )

        entry.matchmake()
        advanceUntilIdle()

        assertTrue(phone.service.matches.isEmpty())
    }

    @Test
    fun `a finished game offers both Resume and another Join game`() = runTest {
        val finished = gameReply(state = Snapshot.State.MatchOver)
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> finished }
        phone.service.matchAnswer =
            { gameReply(gameId = "game-2", state = Snapshot.State.Waiting, revision = 0) }
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()

        entry.matchmake()
        advanceUntilIdle()

        assertEquals(1, phone.service.matches.size)
        assertEquals(OnlineEntryState.Joined("game-2"), entry.uiState.value)
    }

    @Test
    fun `Join game opens the confirmed game and reports it handled`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
        phone.service.matchAnswer = { gameReply(state = Snapshot.State.Waiting, revision = 0) }
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()

        entry.matchmake()
        assertEquals(OnlineEntryState.SignedIn("Ada", SignedInGame.None), entry.uiState.value)
        advanceUntilIdle()

        assertEquals(OnlineEntryState.Joined("game-1"), entry.uiState.value)
        entry.gameOpened("game-1")
        assertEquals(OnlineEntryState.Ready("game-1"), entry.uiState.value)
    }

    @Test
    fun `leaving the app while a join is being checked still opens its match`() = runTest {
        phone.signIns.saved = SIGN_IN
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        phone.service.matchAnswer = {
            entry.comeBack()
            gameReply(state = Snapshot.State.Waiting, revision = 0)
        }

        entry.matchmake()
        advanceUntilIdle()

        assertEquals(OnlineEntryState.Joined("game-1"), entry.uiState.value)

        // Confirmed while the app was away, before the screen could open it.
        entry.comeBack()
        advanceUntilIdle()
        assertEquals(OnlineEntryState.Joined("game-1"), entry.uiState.value)
    }

    @Test
    fun `a pending join waits for Resume, which sends it and opens the game`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.requests.saved = PendingRequest.Join(
            PLAYER_KEY,
            OnlinePhone.ADDRESS,
            "00000000-0000-4000-8000-000000000001",
            OnlineTarget.Fifteen
        )
        phone.service.matchAnswer = { gameReply(state = Snapshot.State.Waiting, revision = 0) }
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        assertEquals(
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.None,
                PendingUi.Join(PendingStep.Waiting)
            ),
            entry.uiState.value
        )
        assertTrue(phone.service.matches.isEmpty())

        entry.resume()
        assertEquals(OnlineEntryState.Checking, entry.uiState.value)
        advanceUntilIdle()

        assertEquals(1, phone.service.matches.size)
        assertEquals(OnlineEntryState.Joined("game-1"), entry.uiState.value)
        entry.gameOpened("game-1")
        assertEquals(OnlineEntryState.Ready("game-1"), entry.uiState.value)
    }

    @Test
    fun `a pending cancellation Retry resolves the same request and opens a matched game`() =
        runTest {
            phone.signIns.saved = SIGN_IN
            phone.requests.saved = PendingRequest.Cancel(
                PLAYER_KEY,
                OnlinePhone.ADDRESS,
                "00000000-0000-4000-8000-000000000002"
            )
            phone.service.cancelAnswer = { CancelReply.Other(gameReply()) }
            val entry = OnlineEntryViewModel(phone.launch())
            advanceUntilIdle()
            assertEquals(
                OnlineEntryState.SignedIn(
                    "Ada",
                    SignedInGame.None,
                    PendingUi.Cancel(PendingStep.Waiting)
                ),
                entry.uiState.value
            )

            entry.retry()
            advanceUntilIdle()

            assertEquals(OnlineEntryState.Joined("game-1"), entry.uiState.value)
            assertEquals(1, phone.service.cancels.size)
        }

    @Test
    fun `a lookup outage offers Retry, which reads again without treating it as sign-out`() =
        runTest {
            phone.signIns.saved = SIGN_IN
            phone.service.lookupAnswer = { _, _ -> ServiceReply.Uncertain }
            val entry = OnlineEntryViewModel(phone.launch())
            advanceUntilIdle()
            assertEquals(
                OnlineEntryState.SignedIn("Ada", SignedInGame.Unreachable),
                entry.uiState.value
            )

            phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
            entry.retry()
            advanceUntilIdle()

            assertEquals(
                OnlineEntryState.SignedIn(
                    "Ada",
                    SignedInGame.Active(GAME_REPLY.game, Side.White)
                ),
                entry.uiState.value
            )
            assertEquals(SIGN_IN, phone.signIns.saved)
        }

    @Test
    fun `a confirmed invalid saved sign-in shows the signed-out message`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.Error(401, "invalidCredential") }
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()

        assertEquals(
            OnlineEntryState.SignedOut(SignedOutReason.Invalidated),
            entry.uiState.value
        )
        assertNull(phone.signIns.saved)
    }

    @Test
    fun `Sign in with Google cancelled or failed returns to the signed-out entry`() = runTest {
        phone.google.result = GoogleSignInResult.Cancelled
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()

        entry.signIn()
        advanceUntilIdle()
        assertEquals(OnlineEntryState.SignedOut(), entry.uiState.value)
        assertEquals(1, phone.google.nonces.size)

        phone.google.result = GoogleSignInResult.Failed
        entry.signIn()
        advanceUntilIdle()
        assertEquals(
            OnlineEntryState.SignedOut(SignedOutReason.SignInFailed),
            entry.uiState.value
        )
    }

    @Test
    fun `leaving the app after a sign-in outage keeps its Retry`() = runTest {
        phone.google.result = GoogleSignInResult.SignedIn(googleIdToken())
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        entry.signIn()
        advanceUntilIdle()
        assertEquals(OnlineEntryState.SignInUnreachable, entry.uiState.value)

        entry.comeBack()
        advanceUntilIdle()

        assertEquals(OnlineEntryState.SignInUnreachable, entry.uiState.value)

        phone.service.exchangeAnswer = { SessionReply.SignedIn("player-token", "Ada", null) }
        entry.retry()
        advanceUntilIdle()
        assertEquals(OnlineEntryState.SignedIn("Ada", SignedInGame.None), entry.uiState.value)
        assertEquals("Retry doesn't go through Google again", 1, phone.google.nonces.size)
    }

    @Test
    fun `a first sign-in without a name opens the name screen once and returns after saving`() =
        runTest {
            phone.google.result = GoogleSignInResult.SignedIn(googleIdToken())
            phone.service.exchangeAnswer = { SessionReply.SignedIn("player-token", null, "Ada") }
            val repository = phone.launch()
            val entry = OnlineEntryViewModel(repository)
            advanceUntilIdle()

            entry.signIn()
            advanceUntilIdle()
            assertEquals(OnlineEntryState.ChoosingName("Ada", open = true), entry.uiState.value)

            entry.nameOpened()
            assertEquals(OnlineEntryState.ChoosingName("Ada", open = false), entry.uiState.value)
            val name = OnlineNameViewModel(repository)
            assertEquals("Ada", name.uiState.value.name)
            phone.service.nameAnswer = { NameReply.Saved(it.name) }
            phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
            name.save()
            advanceUntilIdle()
            assertEquals(true, name.uiState.value.done)

            entry.comeBack()
            advanceUntilIdle()
            assertEquals(
                OnlineEntryState.SignedIn("Ada", SignedInGame.None),
                entry.uiState.value
            )
        }

    @Test
    fun `backing out of first-time name choice returns signed out before the name clears`() =
        runTest {
            phone.google.result = GoogleSignInResult.SignedIn(googleIdToken())
            phone.service.exchangeAnswer = { SessionReply.SignedIn("player-token", null, "Ada") }
            val repository = phone.launch()
            val entry = OnlineEntryViewModel(repository)
            advanceUntilIdle()
            entry.signIn()
            advanceUntilIdle()
            entry.nameOpened()

            entry.comeBack()
            advanceUntilIdle()

            assertEquals(OnlineEntryState.SignedOut(), entry.uiState.value)
            assertNull(phone.signIns.saved)
        }

    @Test
    fun `a record that cannot be read offers Retry, which reads again`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.signIns.unreadable = true
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        assertEquals(OnlineEntryState.UnreadableSignIn, entry.uiState.value)

        phone.signIns.unreadable = false
        entry.retry()
        advanceUntilIdle()

        assertTrue(entry.uiState.value is OnlineEntryState.SignedIn)
    }

    @Test
    fun `Sign out from Online play clears the saved sign-in and hides the game`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()

        entry.signOut()
        advanceUntilIdle()

        assertEquals(OnlineEntryState.SignedOut(), entry.uiState.value)
        assertNull(phone.signIns.saved)
    }

    @Test
    fun `Sign out while the game is being checked signs out and ignores the answer`() = runTest {
        phone.signIns.saved = SIGN_IN
        val entry = OnlineEntryViewModel(phone.launch())
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY.also { entry.signOut() } }
        advanceUntilIdle()

        assertEquals(OnlineEntryState.SignedOut(), entry.uiState.value)
        assertNull(phone.signIns.saved)
    }

    @Test
    fun `Sign out while a join is being checked keeps the join for that Player`() = runTest {
        phone.signIns.saved = SIGN_IN
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        phone.service.matchAnswer = { GAME_REPLY.also { entry.signOut() } }

        entry.matchmake()
        advanceUntilIdle()

        assertEquals(OnlineEntryState.SignedOut(), entry.uiState.value)
        assertNull(phone.signIns.saved)
        assertEquals(PLAYER_KEY, phone.requests.saved?.playerKey)
    }

    @Test
    fun `returning to the entry after a game reads the latest confirmed state`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        entry.gameOpened("game-1")
        phone.service.lookupAnswer = { _, _ ->
            gameReply(state = Snapshot.State.MatchOver, revision = 4)
        }

        entry.comeBack()
        assertEquals(OnlineEntryState.Checking, entry.uiState.value)
        advanceUntilIdle()

        assertEquals(
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.Active(
                    gameReply(state = Snapshot.State.MatchOver, revision = 4).game,
                    Side.White
                )
            ),
            entry.uiState.value
        )
    }

    @Test
    fun `a fresh choice selects 15 and selecting another target does not submit`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        assertEquals(
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.None,
                target = OnlineTarget.Fifteen
            ),
            entry.uiState.value
        )

        entry.selectTarget(OnlineTarget.Seven)

        assertEquals(
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.None,
                target = OnlineTarget.Seven
            ),
            entry.uiState.value
        )
        assertTrue(phone.service.matches.isEmpty())
    }

    @Test
    fun `Play submits only the selected target`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
        phone.service.matchAnswer = {
            assertEquals(OnlineTarget.Seven, it.target)
            gameReply(state = Snapshot.State.Waiting, revision = 0, target = 7)
        }
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        entry.selectTarget(OnlineTarget.Seven)

        entry.matchmake()
        advanceUntilIdle()

        assertEquals(listOf(OnlineTarget.Seven), phone.service.matches.map { it.target })
        assertEquals(OnlineEntryState.Joined("game-1"), entry.uiState.value)
    }

    @Test
    fun `a target cannot be changed while a match is active or the lookup is unreachable`() =
        runTest {
            phone.signIns.saved = SIGN_IN
            phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
            val entry = OnlineEntryViewModel(phone.launch())
            advanceUntilIdle()
            val active = OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.Active(GAME_REPLY.game, Side.White)
            )

            entry.selectTarget(OnlineTarget.Seven)
            assertEquals(active, entry.uiState.value)

            phone.service.lookupAnswer = { _, _ -> ServiceReply.Uncertain }
            entry.retry()
            advanceUntilIdle()
            val unreachable = OnlineEntryState.SignedIn("Ada", SignedInGame.Unreachable)
            entry.selectTarget(OnlineTarget.Three)
            assertEquals(unreachable, entry.uiState.value)
            entry.matchmake()
            advanceUntilIdle()
            assertTrue(phone.service.matches.isEmpty())
        }

    @Test
    fun `Resume replays the saved pending join and its target, ignoring the selection`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
        phone.requests.saved = PendingRequest.Join(
            PLAYER_KEY,
            OnlinePhone.ADDRESS,
            "00000000-0000-4000-8000-000000000006",
            OnlineTarget.Three
        )
        phone.service.matchAnswer =
            { gameReply(state = Snapshot.State.Waiting, revision = 0, target = 3) }
        val entry = OnlineEntryViewModel(phone.launch())
        advanceUntilIdle()
        assertEquals(
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.None,
                PendingUi.Join(PendingStep.Waiting)
            ),
            entry.uiState.value
        )

        entry.selectTarget(OnlineTarget.Seven)
        entry.resume()
        advanceUntilIdle()

        assertEquals(OnlineTarget.Three, phone.service.matches.single().target)
        assertEquals(OnlineEntryState.Joined("game-1"), entry.uiState.value)
    }

    @Test
    fun `leaving before submission discards the choice and a fresh choice offers 15 again`() =
        runTest {
            phone.signIns.saved = SIGN_IN
            phone.service.lookupAnswer = { _, _ -> ServiceReply.Error(410, "gameCancelled") }
            val entry = OnlineEntryViewModel(phone.launch())
            advanceUntilIdle()
            entry.selectTarget(OnlineTarget.One)
            assertEquals(
                OnlineTarget.One,
                (entry.uiState.value as OnlineEntryState.SignedIn).target
            )

            entry.comeBack()
            advanceUntilIdle()

            assertEquals(
                OnlineEntryState.SignedIn("Ada", SignedInGame.Cancelled),
                entry.uiState.value
            )
            assertEquals(
                OnlineTarget.Fifteen,
                (entry.uiState.value as OnlineEntryState.SignedIn).target
            )
        }

    @Test
    fun `a finished match offers a fresh 15 point choice and Play sends the new target`() =
        runTest {
            phone.signIns.saved = SIGN_IN
            phone.service.lookupAnswer =
                { _, _ -> gameReply(state = Snapshot.State.MatchOver, revision = 4) }
            phone.service.matchAnswer =
                {
                    gameReply(
                        gameId = "game-2",
                        state = Snapshot.State.Waiting,
                        revision = 0,
                        target = 3
                    )
                }
            val entry = OnlineEntryViewModel(phone.launch())
            advanceUntilIdle()
            assertEquals(
                OnlineTarget.Fifteen,
                (entry.uiState.value as OnlineEntryState.SignedIn).target
            )

            entry.selectTarget(OnlineTarget.Three)
            entry.matchmake()
            advanceUntilIdle()

            assertEquals(OnlineTarget.Three, phone.service.matches.single().target)
            assertEquals(OnlineEntryState.Joined("game-2"), entry.uiState.value)
        }

    @Test
    fun `opening Online play after an invalid sign-out keeps its message until sign-in starts`() =
        runTest {
            phone.signIns.saved = SIGN_IN
            phone.service.lookupAnswer = { _, _ -> ServiceReply.Error(401, "invalidCredential") }
            val online = phone.launch()
            online.load()
            assertEquals(
                OnlineStatus.SignedOut(SignedOutReason.Invalidated),
                online.status.value
            )

            val entry = OnlineEntryViewModel(online)
            advanceUntilIdle()
            assertEquals(
                OnlineEntryState.SignedOut(SignedOutReason.Invalidated),
                entry.uiState.value
            )
        }
}
