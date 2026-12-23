package md.alasdair.cute.onlinegame

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.MainDispatcherRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

/**
 * The Clocks one phone keeps between replies, and what it shows once the service has decided a
 * loss on time (online-game#C67, C69).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineClocksTest {
    @get:Rule val main = MainDispatcherRule()

    private val phone = OnlinePhone(StandardTestDispatcher(main.dispatcher.scheduler))
    private val time = TestTimeSource()

    @Test
    fun `each confirmed reply sets both Clocks again, even at the same revision`() = runTest {
        val game = open(white(9.minutes, revision = 4))
        time += 10.seconds
        assertEquals(530.seconds, game.whiteLeft())

        phone.service.lookupAnswer = { _, _ -> white(529.seconds, revision = 4) }
        game.refresh()
        advanceUntilIdle()

        assertEquals(529.seconds, game.whiteLeft())
    }

    @Test
    fun `an older reply never sets the Clocks back`() = runTest {
        val game = open(white(5.minutes, revision = 4))

        phone.service.lookupAnswer = { _, _ -> white(9.minutes, revision = 3) }
        game.refresh()
        advanceUntilIdle()

        assertEquals(5.minutes, game.whiteLeft())
    }

    @Test
    fun `an action that was too late shows the loss on time, not that it wasn't applied`() {
        for (error in listOf(
            ServiceReply.Error(409, "staleRevision"),
            ServiceReply.Error(422, "actionNotAllowed")
        )) {
            runTest {
                val game = open(white(1.seconds, revision = 4))
                phone.service.actAnswer = { error }
                phone.service.lookupAnswer = { _, _ -> lostOnTime(revision = 5) }

                game.move(Move(Square.of("e2"), Square.of("e4")))
                advanceUntilIdle()

                val shown = game.uiState.value
                assertEquals(EndReason.OutOfTime, shown.game?.result?.reason)
                assertFalse(shown.actionRejected)
                assertEquals(Connection.Current, shown.connection)
            }
        }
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

    private fun OnlineGameViewModel.whiteLeft() = uiState.value.game?.clocks?.left(Side.White)

    /** White to move with their Clock running, [left] to go. */
    private fun white(left: Duration, revision: Long) = gameReply(revision = revision).let {
        it.copy(
            game = it.game.copy(
                clocks = Clocks(left, 8.minutes, Clocks.Counting(Side.White, time.markNow()))
            )
        )
    }

    private fun lostOnTime(revision: Long) =
        gameReply(state = Snapshot.State.BetweenGames, revision = revision).let {
            it.copy(game = it.game.copy(result = GameResult(Side.Black, EndReason.OutOfTime)))
        }
}
