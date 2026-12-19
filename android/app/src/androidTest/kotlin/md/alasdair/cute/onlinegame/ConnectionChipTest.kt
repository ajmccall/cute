package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import md.alasdair.cute.DestinationWithUp
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The connection chip at the end of the online nav bar (online-game#C38): Connected while the
 * board is current, Checking… while an action is unconfirmed, Offline once the board can't be
 * confirmed, the word always carrying the state.
 */
@RunWith(AndroidJUnit4::class)
class ConnectionChipTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)

    @Volatile private var failing = false

    private val reply = CountDownLatch(1)

    @Before fun enableAccessibilityChecks() = board.enableAccessibilityChecks()

    @After fun cleanUp() {
        reply.countDown()
        board.cleanUp()
    }

    @Test
    fun c38_connectedSitsAtTheEndOfTheNavBar_overTheBand() {
        launch()

        chip("Connected")
        val chip = bounds(rule.onNodeWithTag("connection"))
        val up = bounds(rule.onNodeWithContentDescription("Navigate up"))
        val root = rule.onRoot().fetchSemanticsNode().size.width
        assertEquals("level with Up, in the nav bar", up.center.y, chip.center.y, 2f)
        assertTrue("at the end of the bar", chip.left > root / 2f && chip.right >= root - px(28f))
        assertTrue("above the band", chip.bottom <= bounds(board.status()).top)
    }

    @Test
    fun c38_anUnconfirmedMoveIsCheckingAndItsDestinationIsMarkedNotConfirmed() {
        launch()
        chip("Connected")

        board.tap("e2", "e4")

        chip("Checking…")
        board.awaitStatus("Checking your action…")
        // The mark is on the destination only (design 2.4).
        board.assertSquare("e2", "e2, White pawn")
        board.assertSquare("e4", "e4, Empty", "Not confirmed")
    }

    @Test
    fun c38_aBoardThatCantBeConfirmedIsOffline() {
        launch()
        chip("Connected")

        failing = true
        board.tap("e2", "e4")
        reply.countDown()

        chip("Offline")
        board.awaitStatus("Last confirmed position. Couldn’t confirm the latest game state.")
    }

    /**
     * The chip is on the board and Waiting for opponent only: not on the screen that has no
     * board to show, once the game couldn't be confirmed.
     */
    @Test
    fun c38_aScreenWithNoBoardHasNoChip() {
        failing = true
        launch(awaitBoard = false)
        board.awaitText("Couldn’t confirm the latest game state.")
        rule.onNodeWithTag("connection").assertDoesNotExist()

        failing = false
        rule.onNodeWithText("Retry").performClick()
        board.awaitStatus("Your move.")
        chip("Connected")
    }

    private fun launch(awaitBoard: Boolean = true) {
        val game = JSONObject(
            InstrumentationRegistry.getInstrumentation().context.assets
                .open("lookup-playing.json").bufferedReader().use { it.readText() }
        ).getJSONObject("response").getJSONObject("game").put("seat", "white")
        val transport = ServiceTransport { method, _, _, _ ->
            if (method == "POST") {
                reply.await(BoardHarness.TIMEOUT, TimeUnit.MILLISECONDS)
                throw IOException("no reply")
            }
            if (failing) throw IOException("offline")
            HttpResponse(200, JSONObject().put("game", game).toString())
        }
        val model = onlineGameViewModel(transport = transport)
        rule.setContent {
            CuteTheme {
                DestinationWithUp(onUp = {}, content = { OnlineGameScreen(model, onHome = {}) })
            }
        }
        if (awaitBoard) board.awaitStatus("Your move.")
    }

    private fun chip(word: String) {
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(hasTestTag("connection") and hasContentDescription(word))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("connection").assertContentDescriptionEquals(word)
    }

    private fun bounds(node: SemanticsNodeInteraction): Rect = node.fetchSemanticsNode().let {
        Rect(it.positionInRoot, it.size.toSize())
    }

    private fun px(dp: Float) = with(rule.density) { dp.dp.toPx() }
}
