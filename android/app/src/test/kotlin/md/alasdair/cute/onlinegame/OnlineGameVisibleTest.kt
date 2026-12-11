package md.alasdair.cute.onlinegame

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import md.alasdair.cute.localgame.MainDispatcherRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The Online game's board while it is visible and active, in virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineGameVisibleTest {
    @get:Rule val main = MainDispatcherRule()

    private val phone = OnlinePhone(StandardTestDispatcher(main.dispatcher.scheduler))

    @Test
    fun `a visible board refreshes on entry, then every two seconds, and not once it is hidden`() =
        runTest {
            phone.seats.saved = SEAT
            phone.service.game = gameReply()
            val online = phone.launch()
            online.load()
            val game = OnlineGameViewModel("game-1", online)
            val dispatcher = StandardTestDispatcher(testScheduler)
            val reads = phone.service.seats

            val visible = launch { game.refreshWhileVisible(dispatcher) }
            runCurrent()
            assertEquals("refreshed on entry, before any time passes", 1, reads.size)
            assertEquals(Connection.Current, game.uiState.value.connection)
            for (expected in 2..3) {
                advanceTimeBy(1_999)
                runCurrent()
                assertEquals("still waiting just before two seconds", expected - 1, reads.size)
                advanceTimeBy(1)
                runCurrent()
                assertEquals(expected, reads.size)
            }

            visible.cancel()
            advanceTimeBy(10_000)
            runCurrent()
            assertEquals("no refresh once the board is hidden", 3, reads.size)

            val returned = launch { game.refreshWhileVisible(dispatcher) }
            runCurrent()
            assertEquals("refreshed again on return", 4, reads.size)
            returned.cancel()
            advanceTimeBy(10_000)
            runCurrent()
            assertEquals(4, reads.size)
        }
}
