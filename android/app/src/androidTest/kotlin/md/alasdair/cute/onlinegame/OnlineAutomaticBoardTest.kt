package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.ui.theme.CuteColors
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
 * The automatic-double decision and its resolution as both seats see them, over the shared
 * contract's own fixtures. Nothing here is a service stand-in: the fixtures are the contract.
 */
@RunWith(AndroidJUnit4::class)
class OnlineAutomaticBoardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)

    @Before fun enableAccessibilityChecks() = board.enableAccessibilityChecks()

    @After fun cleanup() = board.cleanUp()

    @Test
    fun decisionShowsTitleStakesConsequencesAndBothChoicesWithoutOtherActions() {
        val awaiting = automatic().toString()

        show(awaiting)

        awaitHeadline("Automatic double")
        board.status().assert(
            hasContentDescription(
                "Your choice is private. Automatic double. " +
                    "If only one of you continues, they win 1 point.",
                substring = true
            )
        )
        rule.onNodeWithText("Both continue: play for 2 points").assertExists()
        rule.onNodeWithText("Both stop: draw, ½ point each").assertExists()
        rule.onNodeWithText("Continue").assertIsEnabled()
        rule.onNodeWithText("Stop").performScrollTo().assertIsEnabled()
        // The cube rings on its strip and can't be offered while the decision waits.
        board.cube().assertContentDescriptionEquals(
            "Doubling cube at 1, free, about to double automatically."
        )
        board.assertCubeAction("Offer double", present = false)
        rule.onNodeWithText("Resign").assertIsNotEnabled()
        rule.onNodeWithText("Offer draw").assertIsNotEnabled()
        // No move is legal while the decision waits, so TalkBack is told no turn.
        rule.onNodeWithText("Black to move").assertDoesNotExist()
        rule.onNodeWithText("Play again").assertDoesNotExist()
        rule.onNodeWithTag("square-e7").assertIsNotEnabled()
        // Leave match stays in More while the decision waits (online-game#C47).
        rule.onNodeWithText("More").assertIsEnabled().performClick()
        rule.onNode(hasText("Leave match") and hasAnyAncestor(hasTestTag("more")))
            .assertIsEnabled()
    }

    @Test
    fun answeringSendsTheDisplayedDecisionAndChoiceWithoutShowingItCommitted() {
        val submitted = AtomicReference<String?>()
        val transport = ServiceTransport { method, _, _, body ->
            if (method == "POST") {
                submitted.set(body)
                throw IOException("reply lost")
            }
            HttpResponse(200, automatic().toString())
        }
        show(transport)
        awaitHeadline("Automatic double")

        rule.onNodeWithText("Continue").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }

        val body = JSONObject(submitted.get()!!)
        assertEquals("answerAutomatic", body.getString("kind"))
        assertEquals(DECISION, body.getString("decisionId"))
        assertEquals("continue", body.getString("answer"))
        assertEquals(12, body.getInt("expectedRevision"))
        board.awaitText("Retry")
        rule.onNodeWithText("Continue").assertDoesNotExist()
        rule.onAllNodes(hasContentDescription("You chose", substring = true))
            .assertCountEquals(0)
    }

    @Test
    fun answeredSeatSeesOnlyItsOwnChoiceAndWaits() {
        val answered = automatic()
        answered.getJSONObject("game").getJSONObject("pendingAutomatic")
            .put("yourAnswer", "continue")

        show(answered.toString())

        board.awaitStatus(
            "Your choice is private. Waiting for Black. You chose Continue. " +
                "If only one of you continues, they win 1 point."
        )
        rule.onAllNodes(hasContentDescription("Black chose", substring = true))
            .assertCountEquals(0)
        rule.onNodeWithText("Continue").assertDoesNotExist()
        rule.onNodeWithText("Stop").assertDoesNotExist()
        rule.onNodeWithTag("square-e7").assertIsNotEnabled()
    }

    @Test
    fun aFirstStopStaysPendingWithoutAChoiceOrAnOutcome() {
        val stopped = automatic()
        stopped.getJSONObject("game").put("state", "awaitingAutomatic")
            .put("result", JSONObject.NULL)
        stopped.getJSONObject("game").getJSONObject("pendingAutomatic")
            .put("yourAnswer", "stop")

        show(stopped.toString())

        board.awaitStatus(
            "Your choice is private. Waiting for Black. You chose Stop. " +
                "If only one of you continues, they win 1 point."
        )
        board.cube().assertContentDescriptionEquals(
            "Doubling cube at 1, free, about to double automatically."
        )
        rule.onNodeWithText("Play again").assertDoesNotExist()
    }

    @Test
    fun bothContinuingShowsTheRaisedStakeOnTheResumedBoard() {
        val continued = automatic().also { it.getJSONObject("game").put("seat", "black") }
        // Black's turn's draw offer is unused, as the service says once play resumes.
        continued.getJSONObject("game").put("state", "playing").put("stake", 2)
            .put("revision", 13).put("pendingAutomatic", JSONObject.NULL)
            .put("offerDrawAvailable", true)
            .put(
                "legalMoves",
                org.json.JSONArray().put(JSONObject().put("from", "e7").put("to", "e5"))
            )
            .put(
                "automaticOutcome",
                JSONObject().put("decisionId", DECISION).put("currentStake", 1)
                    .put("proposedStake", 2)
                    .put(
                        "choices",
                        JSONObject().put("white", "continue").put("black", "continue")
                    )
                    .put("outcome", "bothContinued")
            )

        show(continued.toString())

        board.awaitStatus("Your move. Both continued.")
        board.cube().assertContentDescriptionEquals("Doubling cube at 2, free.")
        board.assertCubeAction("Offer double")
        rule.onNodeWithTag("square-e7").assertIsEnabled()
    }

    @Test
    fun stoppingFinishesAtTheOldStakeWithTheAward() {
        val stopped = automatic().also { it.getJSONObject("game").put("seat", "black") }
        stopped.getJSONObject("game").put("revision", 13)
            .put("pendingAutomatic", JSONObject.NULL)
            .put(
                "result",
                JSONObject().put("winner", "white").put("reason", "opponentStopped")
                    .put("awardHalfPoints", JSONObject().put("white", 2).put("black", 0))
            )
            .put(
                "automaticOutcome",
                JSONObject().put("decisionId", DECISION).put("currentStake", 1)
                    .put("proposedStake", 2)
                    .put("choices", JSONObject().put("white", "continue").put("black", "stop"))
                    .put("outcome", "whiteContinued")
            )

        show(stopped.withFirstGameAward().toString())

        board.awaitStatus(
            "Game over. White wins 1 point. Automatic double: you stopped, White continued. " +
                "Ada not ready, Grace not ready."
        )
        board.cube().assertContentDescriptionEquals("Final stake 1, to White.")
        board.assertCubeAction("Offer double", present = false)
        rule.onNodeWithTag("square-e7").assertIsNotEnabled()
        rule.onNodeWithText("Next game").performScrollTo().assertExists()
        rule.onNodeWithText("Play again").assertDoesNotExist()
    }

    @Test
    fun bothStoppingDrawsAtTheOldStake() {
        val stopped = automatic().also { it.getJSONObject("game").put("seat", "black") }
        stopped.getJSONObject("game").put("revision", 13)
            .put("pendingAutomatic", JSONObject.NULL)
            .put(
                "result",
                JSONObject().put("winner", JSONObject.NULL).put("reason", "bothStopped")
                    .put("awardHalfPoints", JSONObject().put("white", 1).put("black", 1))
            )
            .put(
                "automaticOutcome",
                JSONObject().put("decisionId", DECISION).put("currentStake", 1)
                    .put("proposedStake", 2)
                    .put("choices", JSONObject().put("white", "stop").put("black", "stop"))
                    .put("outcome", "bothStopped")
            )

        show(stopped.withFirstGameAward().toString())

        // One heading says the result and speaks the award, with the half in words (rule 8.4).
        board.awaitStatus(
            "Game over. Draw: half a point each. Automatic double: you both stopped. " +
                "Ada not ready, Grace not ready."
        )
        board.status().assertTextEquals("Draw: ½ point each")
        rule.onNodeWithTag("square-e7").assertIsNotEnabled()
    }

    @Test
    fun theSeatThatAnsweredKeepsItsOwnColourAndCapturesWhileItWaits() {
        val answered = automatic().also { it.getJSONObject("game").put("seat", "black") }
        answered.getJSONObject("game")
            .put("fen", "r1bqk2r/1ppppp2/p1n2npp/6B1/8/2NPPN2/PPP1BPPP/R2QK2R b KQkq - 1 6")
            .put(
                "captures",
                JSONObject().put("white", org.json.JSONArray().put("bishop"))
                    .put("black", org.json.JSONArray().put("pawn").put("pawn"))
            )
        answered.getJSONObject("game").getJSONObject("pendingAutomatic")
            .put("yourAnswer", "stop")

        show(answered.toString())

        board.awaitStatus(
            "Your choice is private. Waiting for White. You chose Stop. " +
                "If only one of you continues, they win 1 point."
        )
        rule.onNodeWithTag("captures-White")
            .assertContentDescriptionEquals("Captured by White: 1 bishop")
        rule.onNodeWithTag("captures-Black")
            .assertContentDescriptionEquals("Captured by Black: 2 pawns")
        rule.onNodeWithTag("advantage-White")
            .assertContentDescriptionEquals("White ahead by 3 in material")
        rule.onNodeWithTag("square-e7").assertIsNotEnabled()
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
    }

    @Test
    fun anOlderReplyNeverReplacesTheAnsweredView() {
        val answered = automatic()
        answered.getJSONObject("game").put("revision", 13)
        answered.getJSONObject("game").getJSONObject("pendingAutomatic")
            .put("yourAnswer", "continue")
        val latest = AtomicReference(automatic().toString())
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, latest.get()) }
        val model = show(transport)
        awaitHeadline("Automatic double")

        latest.set(answered.toString())
        rule.runOnIdle { model.retry() }
        awaitHeadline("Waiting for Black")
        latest.set(automatic().toString())
        rule.runOnIdle { model.retry() }
        awaitHeadline("Couldn’t confirm the latest game state.")

        assertEquals(
            AutomaticAnswer.Continue,
            model.uiState.value.game?.pendingAutomatic?.yourAnswer
        )
        rule.onNodeWithText("Continue").assertDoesNotExist()
        rule.onNodeWithText("Stop").assertDoesNotExist()
    }

    @Test
    fun theSignalSquareIsBesideYourPrivateChoiceBeforeAndAfterYouAnswerButNotOnAnOldBoard() {
        val answered = automatic()
        answered.getJSONObject("game").put("revision", 13)
        answered.getJSONObject("game").getJSONObject("pendingAutomatic")
            .put("yourAnswer", "continue")
        val latest = AtomicReference(automatic().toString())
        val model = show(ServiceTransport { _, _, _, _ -> HttpResponse(200, latest.get()) })
        awaitHeadline("Automatic double")
        assertSignalSquare(shown = true)

        latest.set(answered.toString())
        rule.runOnIdle { model.retry() }
        awaitHeadline("Waiting for Black")
        assertSignalSquare(shown = true)

        latest.set(automatic().toString())
        rule.runOnIdle { model.retry() }
        awaitHeadline("Couldn’t confirm the latest game state.")
        assertSignalSquare(shown = false)
    }

    /**
     * The band above starts with the design's signal square, 10 dp with its ink border, or has
     * none of its colour at all.
     */
    private fun assertSignalSquare(shown: Boolean) {
        val pixels = board.status().captureToImage().toPixelMap()
        val signal = CuteColors().signal
        val columns = (0 until pixels.width)
            .filter { x -> (0 until pixels.height).any { y -> pixels[x, y] == signal } }
        val rows = (0 until pixels.height)
            .filter { y -> (0 until pixels.width).any { x -> pixels[x, y] == signal } }
        if (!shown) {
            assertEquals("signal colour", emptyList<Int>(), columns)
            return
        }
        // Inside the 1.5 dp border, give or take a pixel.
        val inside = 7 * rule.density.density
        assertEquals("the square's width", inside, columns.size.toFloat(), 2f)
        assertEquals("the square's height", inside, rows.size.toFloat(), 2f)
        assertTrue("first in the band", columns.last() < 10 * rule.density.density)
    }

    /** Waits, at most five seconds, for the band above's headline to read [text]. */
    private fun awaitHeadline(text: String) = rule.waitUntil(BoardHarness.TIMEOUT) {
        rule.onAllNodes(hasTestTag("status") and hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun show(response: String) =
        show(ServiceTransport { _, _, _, _ -> HttpResponse(200, response) })

    private fun show(transport: ServiceTransport): OnlineGameViewModel {
        val model = onlineGameViewModel(transport = transport)
        rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(hasTestTag("status")).fetchSemanticsNodes().isNotEmpty()
        }
        return model
    }

    private fun automatic(): JSONObject = JSONObject(fixture("automatic-triggered.json"))
        .getJSONObject("response")

    private fun fixture(name: String): String =
        InstrumentationRegistry.getInstrumentation().context.assets.open(name)
            .bufferedReader().use { it.readText() }

    private companion object {
        const val DECISION = "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90"
    }
}
