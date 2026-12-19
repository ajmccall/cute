package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The online draw offer and private queued move over the shared contract's own fixtures, driven
 * through the redesigned board: Offer draw in the actions row, the offer and its answers in the
 * band above and the answer row, and Queue move asked over the board (online-game#C51 to C58).
 */
@RunWith(AndroidJUnit4::class)
class OnlineDrawBoardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)

    @Before fun enableAccessibilityChecks() = board.enableAccessibilityChecks()

    @After fun cleanup() = board.cleanUp()

    @Test
    fun eligibleSeatOffersDrawImmediatelyWithoutChangingTheBoard() {
        val submitted = AtomicReference<String?>()
        val transport = ServiceTransport { method, _, _, body ->
            if (method == "POST") {
                submitted.set(body)
                throw IOException("reply lost")
            }
            HttpResponse(200, response("lookup-playing").toString())
        }
        show(transport)
        awaitHeadline("Your move")
        action("Offer draw").assertIsEnabled().performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }

        val body = JSONObject(submitted.get()!!)
        assertEquals("offerDraw", body.getString("kind"))
        assertEquals(1, body.getInt("expectedRevision"))
        assertEquals(FIXTURE_GAME_ID, body.getString("gameId"))
        // While the reply is unresolved the committed board and turn stay as they were.
        board.awaitStatus("Last confirmed position. Couldn’t confirm the latest game state.")
        board.assertSquare("e2", "e2, White pawn")
        action("Offer draw").assertIsNotEnabled()
        action("Resign").assertIsNotEnabled()
    }

    /** Offer draw keeps its place when this turn's offer is used, paused (online-game#C36). */
    @Test
    fun offerDrawPausesInPlaceWhenThisSeatCannotOffer() {
        val fixture = response("lookup-playing")
        fixture.getJSONObject("game").put("offerDrawAvailable", false)
        show(ServiceTransport { _, _, _, _ -> HttpResponse(200, fixture.toString()) })
        awaitHeadline("Your move")

        action("Offer draw").assertIsNotEnabled()
        action("Resign").assertIsEnabled()
        board.assertCubeAction("Offer double", present = true)
    }

    @Test
    fun pendingDoubleAndAutomaticDecisionNeverOfferADraw() {
        val awaitedDouble = response("lookup-playing")
        awaitedDouble.getJSONObject("game").put("state", "awaitingDouble")
            .put("pendingDouble", JSONObject().put("offerer", "white").put("responder", "black"))
            .put("offerDrawAvailable", false)
        val awaitedAutomatic = response("automatic-triggered")
        var current by mutableStateOf(awaitedDouble.toString())
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, current) }
        val model = show(transport)
        awaitHeadline("Waiting for Black")
        action("Offer draw").assertIsNotEnabled()

        rule.runOnIdle { current = awaitedAutomatic.toString() }
        rule.runOnIdle { model.retry() }
        awaitHeadline("Automatic double")
        action("Offer draw").assertIsNotEnabled()
    }

    private fun action(label: String) =
        rule.onNode(hasText(label) and hasAnyAncestor(hasTestTag("actions")))

    /** Waits for the band above's headline to read [text]. */
    private fun awaitHeadline(text: String) = rule.waitUntil(BoardHarness.TIMEOUT) {
        rule.onAllNodes(hasTestTag("status") and hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun show(transport: ServiceTransport): OnlineGameViewModel {
        val model = onlineGameViewModel(transport = transport)
        rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
        return model
    }

    private fun response(name: String): JSONObject =
        JSONObject(fixture(name)).getJSONObject("response")

    private fun fixture(name: String): String =
        InstrumentationRegistry.getInstrumentation().context.assets.open("$name.json")
            .bufferedReader().use { it.readText() }
}
