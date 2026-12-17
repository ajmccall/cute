package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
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
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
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

        board.awaitText("Automatic double")
        rule.onNodeWithText("Continue for 2 points?").assertExists()
        rule.onNodeWithText("Stake: 1 point").assertExists()
        rule.onNodeWithText(EFFECTS).assertExists()
        rule.onNodeWithText("Continue").assertIsEnabled()
        rule.onNodeWithText("Stop").performScrollTo().assertIsEnabled()
        rule.onNodeWithText("Offer double").assertDoesNotExist()
        rule.onNodeWithText("Resign game").assertDoesNotExist()
        rule.onNodeWithText("Leave match").assertExists()
        // Neither seat may offer, so the board advertises no right to offer beside the decision.
        rule.onNodeWithText("Either player can offer").assertDoesNotExist()
        // No move is legal while the decision waits, so TalkBack is told no turn or check.
        rule.onNodeWithText("Black to move").assertDoesNotExist()
        rule.onNodeWithText("Join match").assertDoesNotExist()
        rule.onNodeWithTag("square-e7").assertIsNotEnabled()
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
        board.awaitText("Automatic double")

        rule.onNodeWithText("Continue").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }

        val body = JSONObject(submitted.get()!!)
        assertEquals("answerAutomatic", body.getString("kind"))
        assertEquals(DECISION, body.getString("decisionId"))
        assertEquals("continue", body.getString("answer"))
        assertEquals(12, body.getInt("expectedRevision"))
        board.awaitText("Retry")
        rule.onNodeWithText("Continue").assertIsNotEnabled()
        rule.onNodeWithText("You chose Continue.").assertDoesNotExist()
    }

    @Test
    fun answeredSeatSeesOnlyItsOwnChoiceAndWaits() {
        val answered = automatic()
        answered.getJSONObject("game").getJSONObject("pendingAutomatic")
            .put("yourAnswer", "continue")

        show(answered.toString())

        board.awaitText("You chose Continue.")
        rule.onNodeWithText("Waiting for your opponent to answer.").assertExists()
        // The confirmed answer replaces the question, and the consequences keep the proposed stake.
        rule.onNodeWithText("Continue for 2 points?").assertDoesNotExist()
        rule.onNodeWithText(EFFECTS).assertExists()
        rule.onNodeWithText("Either player can offer").assertDoesNotExist()
        rule.onNodeWithText("Black chose Continue.").assertDoesNotExist()
        rule.onNodeWithText("White chose Continue.").assertDoesNotExist()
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

        board.awaitText("You chose Stop.")
        rule.onNodeWithText("Waiting for your opponent to answer.").assertExists()
        rule.onNodeWithText("Stake: 1 point").assertExists()
        rule.onNodeWithText("White wins · Opponent stopped at automatic double")
            .assertDoesNotExist()
        rule.onNodeWithText("Join match").assertDoesNotExist()
    }

    @Test
    fun bothContinuingShowsBothChoicesAndTheRaisedStakeOnTheResumedBoard() {
        val continued = automatic().also { it.getJSONObject("game").put("seat", "black") }
        continued.getJSONObject("game").put("state", "playing").put("stake", 2)
            .put("revision", 13).put("pendingAutomatic", JSONObject.NULL)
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

        board.awaitText("White chose Continue. Black chose Continue.")
        rule.onNodeWithText("Play continues for 2 points.").assertExists()
        rule.onNodeWithText("Stake: 2 points").assertExists()
        rule.onNodeWithText("Either player can offer").assertExists()
        rule.onNodeWithTag("square-e7").assertIsEnabled()
        rule.onNodeWithText("Automatic double").assertDoesNotExist()
    }

    @Test
    fun stoppingFinishesAtTheOldStakeWithBothChoicesAndTheAward() {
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

        board.awaitText("White chose Continue. Black chose Stop.")
        rule.onNodeWithText("White wins · Opponent stopped at automatic double").assertExists()
        rule.onNodeWithText("White earns 1 point.").assertExists()
        rule.onNodeWithText("Stake: 1 point").assertExists()
        // The resolved Game is finished, so its board advertises no right to offer.
        rule.onNodeWithText("Either player can offer").assertDoesNotExist()
        rule.onNodeWithTag("square-e7").assertIsNotEnabled()
        rule.onNodeWithText("Join another match").assertDoesNotExist()
    }

    @Test
    fun bothStoppingDrawsAtTheOldStakeWithBothChoices() {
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

        board.awaitText("White chose Stop. Black chose Stop.")
        rule.onNodeWithText("Draw · Both stopped at automatic double").assertExists()
        // One status element says the result and speaks the award, with the half in words (rule 8.4).
        rule.onNodeWithText("Each player earns ½ point.").assertContentDescriptionEquals(
            "Draw · Both stopped at automatic double. Each player earns half a point."
        )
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

        board.awaitText("You chose Stop.")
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
        board.awaitText("Automatic double")

        latest.set(answered.toString())
        rule.runOnIdle { model.retry() }
        board.awaitText("You chose Continue.")
        latest.set(automatic().toString())
        rule.runOnIdle { model.retry() }
        board.awaitText("Couldn’t confirm the latest game state.")

        rule.onNodeWithText("You chose Continue.").assertExists()
        rule.onNodeWithText("Waiting for your opponent to answer.").assertExists()
        rule.onNodeWithText("Continue").assertDoesNotExist()
        rule.onNodeWithText("Stop").assertDoesNotExist()
    }

    private fun show(response: String) =
        show(ServiceTransport { _, _, _, _ -> HttpResponse(200, response) })

    private fun show(transport: ServiceTransport): OnlineGameViewModel {
        val model = onlineGameViewModel(transport = transport)
        rule.setContent { CuteTheme { OnlineGameScreen(model) } }
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(hasText("Stake: 1 point")).fetchSemanticsNodes().isNotEmpty() ||
                rule.onAllNodes(hasText("Stake: 2 points")).fetchSemanticsNodes().isNotEmpty()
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
        const val EFFECTS =
            "If both continue, play for 2 points. If only one continues, they win 1 point. " +
                "If both stop, it’s a draw and each earns ½ point."
    }
}
