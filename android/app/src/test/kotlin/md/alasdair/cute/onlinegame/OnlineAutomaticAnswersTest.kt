package md.alasdair.cute.onlinegame

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.localgame.MainDispatcherRule
import md.alasdair.cute.localgame.data.Captures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** This Seat's own automatic-double answer: what it sends, what it keeps, and what it blocks. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineAutomaticAnswersTest {
    @get:Rule val main = MainDispatcherRule()

    private val phone = OnlinePhone(StandardTestDispatcher(main.dispatcher.scheduler))

    @Test
    fun `answering sends the displayed decision with this seat's own choice`() = runTest {
        val game = openAnswering()

        game.answerAutomatic(true)
        advanceUntilIdle()

        val sent = phone.service.actions.single()
        assertEquals("answerAutomatic", sent.kind)
        assertEquals(DECISION, sent.decisionId)
        assertEquals("continue", sent.answer)
        assertEquals(REVISION, sent.expectedRevision)
    }

    @Test
    fun `a confirmed answer shows only this seat's own choice while it waits`() = runTest {
        val game = openAnswering()
        phone.service.game = awaited().answered(AutomaticAnswer.Continue)

        game.answerAutomatic(true)
        advanceUntilIdle()

        assertEquals(
            PendingAutomatic(DECISION, 1, 2, AutomaticAnswer.Continue),
            game.uiState.value.game?.pendingAutomatic
        )
        assertEquals(Snapshot.State.AwaitingAutomatic, game.uiState.value.game?.state)
        assertNull(game.uiState.value.game?.automaticOutcome)
        assertEquals(1, phone.service.actions.size)
    }

    @Test
    fun `a seat that has already answered cannot answer again`() = runTest {
        phone.service.game = awaited().answered(AutomaticAnswer.Stop)
        val game = open()

        game.answerAutomatic(true)
        advanceUntilIdle()

        assertEquals(emptyList<MoveAction>(), phone.service.actions)
    }

    @Test
    fun `no move offer resignation or voluntary answer is possible while the decision waits`() =
        runTest {
            val game = openAnswering()

            game.move(Move(Square.of("e2"), Square.of("e4")))
            game.offerDouble()
            game.resign()
            game.answerDouble(true)
            game.answerDouble(false)
            advanceUntilIdle()

            assertEquals(emptyList<MoveAction>(), phone.service.actions)
        }

    @Test
    fun `an unresolved answer is sent again only as the same request`() = runTest {
        val game = openAnswering()
        phone.service.game = ServiceReply.Uncertain

        game.answerAutomatic(false)
        advanceUntilIdle()
        game.answerAutomatic(true)
        advanceUntilIdle()

        assertEquals(listOf("stop"), phone.service.actions.map { it.answer })
        assertEquals(1, phone.service.actions.map { it.actionId }.distinct().size)
    }

    @Test
    fun `an answer saved before the app closed is sent again exactly as saved`() = runTest {
        val saved = answerAction()
        phone.seats.saved = SEAT.copy(pending = saved)
        phone.service.game = awaited().answered(AutomaticAnswer.Continue)

        val game = OnlineGameViewModel("game-1", phone.launch().also { it.load() })
        assertEquals(Connection.ActionPending, game.uiState.value.connection)
        advanceUntilIdle()

        assertEquals(listOf(saved), phone.service.actions)
        assertNull(phone.seats.saved?.pending)
        assertEquals(Connection.Current, game.uiState.value.connection)
    }

    @Test
    fun `a rejected answer is dropped rather than sent against a newer view`() = runTest {
        val game = openAnswering()
        phone.service.game = ServiceReply.Error(409, "staleRevision")

        game.answerAutomatic(true)
        advanceUntilIdle()

        assertNull(phone.seats.saved?.pending)
        assertEquals(1, phone.service.actions.size)
        phone.service.game = awaited()
        game.retry()
        advanceUntilIdle()
        assertEquals(1, phone.service.actions.size)
    }

    /** The Game opened, with whatever the service currently answers already read. */
    private suspend fun TestScope.open(): OnlineGameViewModel {
        phone.seats.saved = SEAT
        val online = phone.launch()
        online.load()
        return OnlineGameViewModel("game-1", online).also {
            it.refresh()
            advanceUntilIdle()
        }
    }

    /** A Game whose displayed decision this seat has not answered. */
    private suspend fun TestScope.openAnswering(): OnlineGameViewModel {
        phone.service.game = awaited()
        return open()
    }

    private fun awaited() = ServiceReply.Game(
        Side.Black,
        Snapshot(
            "game-1", REVISION, Snapshot.State.AwaitingAutomatic,
            positionFromFen("r1bqkb1r/1ppppp2/p1n2npp/6B1/8/2NPPN2/PPP1BPPP/R2QK2R b KQkq - 1 6"),
            false, 1, null, Captures.None, emptyList(),
            pendingAutomatic = PendingAutomatic(DECISION, 1, 2, null)
        ),
        null
    )

    private fun ServiceReply.Game.answered(answer: AutomaticAnswer) = copy(
        game = game.copy(pendingAutomatic = game.pendingAutomatic?.copy(yourAnswer = answer))
    )

    private fun answerAction() = MoveAction(
        "saved-answer",
        REVISION,
        kind = "answerAutomatic",
        decisionId = DECISION,
        answer = "stop"
    )

    private companion object {
        const val DECISION = "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90"
        const val REVISION = 11L
    }
}
