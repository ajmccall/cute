package md.alasdair.cute.onlinegame

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.MainDispatcherRule
import md.alasdair.cute.localgame.data.Captures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * What one phone shows of its own action until the service settles it (online-game#C8, C38):
 * the move it sent, not confirmed over the last confirmed game, and a rejected action, said over
 * the position as it was until the game moves on.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineActionOutcomeTest {
    @get:Rule val main = MainDispatcherRule()

    private val phone = OnlinePhone(StandardTestDispatcher(main.dispatcher.scheduler))

    @Test
    fun `the move sent is unconfirmed, over the last confirmed game, until the service replies`() =
        runTest {
            val game = open(playing(Position.Opening))
            phone.service.actAnswer = { ServiceReply.Uncertain }

            game.move(E2_E4)
            advanceUntilIdle()

            assertEquals(E2_E4, game.uiState.value.unconfirmedMove)
            assertTrue(game.uiState.value.actionUnconfirmed)
            assertEquals(Connection.Disconnected, game.uiState.value.connection)
            assertEquals(Position.Opening, game.uiState.value.game?.position)

            phone.service.actAnswer = { playing(AFTER_E4) }
            game.retry()
            advanceUntilIdle()

            assertNull(game.uiState.value.unconfirmedMove)
            assertFalse(game.uiState.value.actionUnconfirmed)
            assertEquals(AFTER_E4, game.uiState.value.game?.position)
        }

    @Test
    fun `a rejected action is said, while the game is checked again, until the game moves on`() =
        runTest {
            val game = open(playing(Position.Opening))
            phone.service.actAnswer = {
                ServiceReply.Error(409, "staleRevision")
            }
            val checks = mutableListOf<Connection>()
            phone.service.lookupAnswer = { _, _ ->
                checks += game.uiState.value.connection
                playing(Position.Opening, revision = 1)
            }

            game.move(E2_E4)
            advanceUntilIdle()

            // The service said no: the phone checks the game again, it isn't offline.
            assertEquals(listOf(Connection.Checking), checks)
            assertTrue(game.uiState.value.actionRejected)
            assertEquals(Connection.Current, game.uiState.value.connection)
            assertNull(game.uiState.value.unconfirmedMove)
            assertFalse(game.uiState.value.actionUnconfirmed)

            game.refresh()
            advanceUntilIdle()
            assertTrue("still said on the same game", game.uiState.value.actionRejected)

            phone.service.lookupAnswer = { _, _ -> playing(AFTER_E4, revision = 2) }
            game.refresh()
            advanceUntilIdle()
            assertFalse("gone once the game moves on", game.uiState.value.actionRejected)
        }

    /** Resigning moves no piece, so only the strip can say that it waits (online-game#C38). */
    @Test
    fun `any action sent is unconfirmed until the service answers, offline too`() = runTest {
        val game = open(playing(Position.Opening))
        phone.service.actAnswer = { ServiceReply.Uncertain }

        game.resign()
        advanceUntilIdle()

        assertTrue(game.uiState.value.actionUnconfirmed)
        assertNull(game.uiState.value.unconfirmedMove)
        assertEquals(Connection.Disconnected, game.uiState.value.connection)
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

    private fun playing(position: Position, revision: Long = 1) = ServiceReply.Game(
        Side.White,
        Snapshot(
            "game-1", openingMatch("game-1"), revision, Snapshot.State.Playing, position, false, 1,
            null, Captures.None,
            if (position == Position.Opening) listOf(E2_E4) else emptyList(),
            names = SeatNames("Ada", "Grace")
        ),
        null
    )

    private companion object {
        val E2_E4 = Move(Square.of("e2"), Square.of("e4"))
    }
}
