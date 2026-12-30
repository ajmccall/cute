package md.alasdair.cute.onlinegame

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.MainDispatcherRule
import md.alasdair.cute.onlinegame.data.OnlinePlayerRepository
import md.alasdair.cute.onlinegame.data.OnlineStatus
import md.alasdair.cute.onlinegame.data.PendingStep
import md.alasdair.cute.onlinegame.data.PendingUi
import md.alasdair.cute.onlinegame.data.SignedInGame
import md.alasdair.cute.onlinegame.data.SignedOutReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The Online game destination: the Player's game, its pending action, and what stands in. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineGameDestinationTest {
    @get:Rule val main = MainDispatcherRule()

    private val phone = OnlinePhone(StandardTestDispatcher(main.dispatcher.scheduler))

    private suspend fun TestScope.open(): OnlinePlayerRepository {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }
        return phone.launch().also { it.load() }
    }

    @Test
    fun `the destination shows the confirmed game at once without reading again`() = runTest {
        val online = open()
        val reads = phone.service.lookups.size

        val destination = OnlineGameSeatViewModel(online)
        assertEquals(OnlineEntryState.Ready("game-1"), destination.uiState.value)
        advanceUntilIdle()

        assertEquals(OnlineEntryState.Ready("game-1"), destination.uiState.value)
        assertEquals(reads, phone.service.lookups.size)
    }

    @Test
    fun `a destination that finds no active game reads the saved state`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }

        val destination = OnlineGameSeatViewModel(phone.launch())
        assertEquals(OnlineEntryState.Checking, destination.uiState.value)
        advanceUntilIdle()

        assertEquals(OnlineEntryState.Ready("game-1"), destination.uiState.value)
    }

    @Test
    fun `a destination opened after a pending join offers Resume without sending it`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.requests.saved = PendingRequest.Join(
            PLAYER_KEY,
            OnlinePhone.ADDRESS,
            "00000000-0000-4000-8000-000000000003",
            OnlineTarget.Fifteen
        )
        val online = phone.launch()
        online.load()
        val destination = OnlineGameSeatViewModel(online)
        advanceUntilIdle()

        assertEquals(
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.None,
                PendingUi.Join(PendingStep.Waiting)
            ),
            destination.uiState.value
        )
        assertTrue(phone.service.matches.isEmpty())
    }

    @Test
    fun `a destination after a removed game explains it and offers Join game`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.Error(410, "gameRemoved") }
        val online = phone.launch()
        online.load()

        val destination = OnlineGameSeatViewModel(online)
        advanceUntilIdle()

        assertEquals(
            OnlineEntryState.SignedIn("Ada", SignedInGame.Removed),
            destination.uiState.value
        )
    }

    @Test
    fun `coming back to the app after a lost game looks for the Player's game again`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.Error(410, "gameRemoved") }
        val online = phone.launch()
        online.load()
        val destination = OnlineGameSeatViewModel(online)
        advanceUntilIdle()
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY }

        destination.refreshOnReturn()
        advanceUntilIdle()

        assertEquals(OnlineEntryState.Ready("game-1"), destination.uiState.value)
    }

    @Test
    fun `Sign out while a lost game is being checked signs out and ignores the answer`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.Error(410, "gameRemoved") }
        val online = phone.launch()
        online.load()
        val destination = OnlineGameSeatViewModel(online)
        advanceUntilIdle()
        phone.service.lookupAnswer = { _, _ -> GAME_REPLY.also { destination.signOut() } }

        destination.refreshOnReturn()
        advanceUntilIdle()

        assertEquals(OnlineEntryState.SignedOut(), destination.uiState.value)
        assertNull(phone.signIns.saved)
    }

    @Test
    fun `coming back to the app on a game leaves the check to its board`() = runTest {
        val online = open()
        val destination = OnlineGameSeatViewModel(online)
        val reads = phone.service.lookups.size

        destination.refreshOnReturn()
        advanceUntilIdle()

        assertEquals(OnlineEntryState.Ready("game-1"), destination.uiState.value)
        assertEquals(reads, phone.service.lookups.size)
    }

    @Test
    fun `Play on the destination entry starts matchmaking at the selected target`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.Error(410, "gameRemoved") }
        phone.service.matchAnswer =
            {
                gameReply(
                    gameId = "game-2",
                    state = Snapshot.State.Waiting,
                    revision = 0,
                    target = 7
                )
            }
        val online = phone.launch()
        online.load()
        val entry = OnlineGameSeatViewModel(online)
        advanceUntilIdle()
        assertEquals(
            OnlineEntryState.SignedIn("Ada", SignedInGame.Removed),
            entry.uiState.value
        )

        entry.selectTarget(OnlineTarget.Seven)
        assertEquals(
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.Removed,
                target = OnlineTarget.Seven
            ),
            entry.uiState.value
        )
        entry.matchmake()
        advanceUntilIdle()

        assertEquals(1, phone.service.matches.size)
        assertEquals(OnlineTarget.Seven, phone.service.matches.single().target)
        assertEquals(OnlineEntryState.Ready("game-2"), entry.uiState.value)
    }

    @Test
    fun `an unfinished active game cannot start another join from its board`() = runTest {
        val online = open()
        val destination = OnlineGameSeatViewModel(online)

        destination.matchmake()
        advanceUntilIdle()

        assertTrue(phone.service.matches.isEmpty())
        assertEquals(OnlineEntryState.Ready("game-1"), destination.uiState.value)
    }

    @Test
    fun `failed pending join persistence sends no matchmaking request`() = runTest {
        phone.signIns.saved = SIGN_IN
        phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }
        phone.requests.failsSaves = true
        val online = phone.launch()
        online.load()
        val destination = OnlineGameSeatViewModel(online)
        advanceUntilIdle()

        destination.matchmake()
        advanceUntilIdle()

        assertTrue(phone.service.matches.isEmpty())
        assertEquals(
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.None,
                PendingUi.Join(PendingStep.NotSaved)
            ),
            destination.uiState.value
        )
    }

    @Test
    fun `an action left unresolved is sent again when the game opens, then cleared`() = runTest {
        val online = open()
        val game = OnlineGameViewModel("game-1", online)
        online.openGame("game-1").savePendingAction(ACTION)
        phone.service.actAnswer = { GAME_REPLY }
        val reopened = OnlineGameViewModel("game-1", online)

        assertEquals(Connection.ActionPending, reopened.uiState.value.connection)
        advanceUntilIdle()

        assertEquals(listOf(ACTION), phone.service.acts.map { it.action })
        assertNull(phone.actions.saved)
        assertEquals(Connection.Current, reopened.uiState.value.connection)
        assertEquals(game.uiState.value.seat, reopened.uiState.value.seat)
    }

    @Test
    fun `an unresolved readiness reply is retried after a colour swap on reopen`() = runTest {
        val online = open()
        val readiness = ACTION.copy(kind = "nextGame", expectedRevision = 14)
        online.openGame("game-1").savePendingAction(readiness)
        val nextGame = gameReply(
            gameId = "game-2",
            matchId = "game-1",
            seat = Side.Black,
            revision = 16
        )
        phone.service.lookupAnswer = { _, _ -> nextGame }
        phone.service.actAnswer = { nextGame.copy(acceptedRevision = 15) }
        val reopened = phone.launch().also { it.load() }
        val board = OnlineGameViewModel("game-1", reopened)
        advanceUntilIdle()

        assertEquals(listOf(readiness), phone.service.acts.map { it.action })
        assertNull(phone.actions.saved)
        assertEquals(Connection.Current, board.uiState.value.connection)
        assertEquals("game-2", board.uiState.value.game?.id)
        assertEquals(Side.Black, board.uiState.value.seat)
    }

    @Test
    fun `retrying a previous match receipt cannot replace the confirmed current match`() = runTest {
        val online = open()
        val concession = ACTION.copy(kind = "leaveMatch", expectedRevision = 14)
        online.openGame("game-1").savePendingAction(concession)
        val current = gameReply(gameId = "game-2", state = Snapshot.State.Waiting, revision = 0)
        phone.service.lookupAnswer = { _, _ -> current }
        phone.service.actAnswer = {
            gameReply(state = Snapshot.State.MatchOver, revision = 15).copy(acceptedRevision = 15)
        }
        val reopened = phone.launch().also { it.load() }
        val board = OnlineGameViewModel("game-2", reopened)
        advanceUntilIdle()

        assertEquals(listOf(concession), phone.service.acts.map { it.action })
        assertNull(phone.actions.saved)
        assertEquals(current.game, board.uiState.value.game)
        assertEquals(Connection.Current, board.uiState.value.connection)
        assertEquals(
            OnlineEntryState.Ready("game-2"),
            OnlineGameSeatViewModel(reopened).uiState.value
        )
    }

    @Test
    fun `expiry while retrying an action is explained and clears the pending action`() = runTest {
        val online = open()
        online.openGame("game-1").savePendingAction(ACTION)
        phone.service.actAnswer = { ServiceReply.Error(410, "gameExpired") }

        val game = OnlineGameViewModel("game-1", online)
        advanceUntilIdle()

        assertEquals(Connection.Expired, game.uiState.value.connection)
        assertNull(phone.actions.saved)
        assertEquals(
            OnlineStatus.SignedIn("Ada", SignedInGame.Expired),
            online.status.value
        )
    }

    @Test
    fun `an action that cannot be saved is not sent`() = runTest {
        val online = open()
        val game = OnlineGameViewModel("game-1", online)
        game.refresh()
        advanceUntilIdle()
        assertEquals(Connection.Current, game.uiState.value.connection)
        phone.actions.failsSaves = true

        game.move(Move(Square.of("e2"), Square.of("e4")))
        advanceUntilIdle()

        assertTrue(phone.service.acts.isEmpty())
        assertEquals(Connection.Disconnected, game.uiState.value.connection)
    }

    @Test
    fun `confirmed absence during board refresh is disconnected and never reported as removal`() =
        runTest {
            val online = open()
            val game = OnlineGameViewModel("game-1", online)
            phone.service.lookupAnswer = { _, _ -> ServiceReply.NoGame }

            game.refresh()
            advanceUntilIdle()

            assertEquals(Connection.Disconnected, game.uiState.value.connection)
            assertNotEquals(Connection.Removed, game.uiState.value.connection)
            assertEquals(GAME_REPLY.game, game.uiState.value.game)
            assertEquals(
                OnlineStatus.SignedIn(
                    "Ada",
                    SignedInGame.Active(GAME_REPLY.game, Side.White)
                ),
                online.status.value
            )
        }

    @Test
    fun `confirmed absence answering an action stays pending and is not removal`() = runTest {
        val online = open()
        online.openGame("game-1").savePendingAction(ACTION)
        phone.service.actAnswer = { ServiceReply.NoGame }

        val game = OnlineGameViewModel("game-1", online)
        advanceUntilIdle()

        assertEquals(Connection.Disconnected, game.uiState.value.connection)
        assertNotEquals(Connection.Removed, game.uiState.value.connection)
        assertEquals(ACTION, phone.actions.saved?.action)
        assertEquals(
            OnlineStatus.SignedIn(
                "Ada",
                SignedInGame.Active(GAME_REPLY.game, Side.White)
            ),
            online.status.value
        )
    }

    @Test
    fun `an invalid sign-in during the board refresh signs out and hides the game`() = runTest {
        val online = open()
        val game = OnlineGameViewModel("game-1", online)
        phone.service.lookupAnswer = { _, _ -> ServiceReply.Error(401, "invalidCredential") }

        game.refresh()
        advanceUntilIdle()

        assertEquals(Connection.SignedOut, game.uiState.value.connection)
        assertNull(game.uiState.value.game)
        assertNull(phone.signIns.saved)
        assertEquals(
            OnlineStatus.SignedOut(SignedOutReason.Invalidated),
            online.status.value
        )
    }

    @Test
    fun `the game opens on the snapshot its lookup already confirmed`() = runTest {
        val online = open()

        val game = OnlineGameViewModel("game-1", online).uiState.value

        assertEquals(GAME_REPLY.game, game.game)
        assertEquals(Side.White, game.seat)
    }
}
