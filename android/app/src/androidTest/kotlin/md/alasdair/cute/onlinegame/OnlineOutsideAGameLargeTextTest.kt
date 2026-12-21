package md.alasdair.cute.onlinegame

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import md.alasdair.cute.DestinationWithUp
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.localgame.DisplaySettings
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.MatchScore
import md.alasdair.cute.onlinegame.data.PendingStep
import md.alasdair.cute.onlinegame.data.PendingUi
import md.alasdair.cute.onlinegame.data.SignedInGame
import md.alasdair.cute.onlinegame.data.SignedOutReason
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/**
 * The online screens outside a game at Android's largest font scale, 200%, set on the device
 * so the platform's own nonlinear sizes apply, on the small reference phone, 360 × 640: every
 * text is wholly shown, and every button can be scrolled to and used (rule 5.4).
 */
class OnlineOutsideAGameLargeTextTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)

    @get:Rule val chain: RuleChain = RuleChain.outerRule(DisplaySettings(2f)).around(rule)

    @Before fun awaitFontScale() {
        val deadline = SystemClock.uptimeMillis() + 30_000
        while (rule.activity.resources.configuration.fontScale != 2f) {
            check(SystemClock.uptimeMillis() < deadline) { "Activity not at font scale 2" }
            SystemClock.sleep(100)
        }
        board.enableAccessibilityChecks()
    }

    @After fun cleanup() = board.cleanUp()

    @Test fun everyOnlinePlayStateIsReadableAndItsButtonsReachable() {
        var state by mutableStateOf<OnlineEntryState>(OnlineEntryState.SignedOut())
        rule.setContent { SmallPhone(fontScale = null) { OnlineEntryScreen(state) } }
        val finished = Snapshot(
            "game",
            OnlineMatch(
                "match",
                MatchScore.TARGET,
                MatchScore.Zero,
                null,
                MatchResult(Side.White, MatchResult.Reason.Concession)
            ),
            1, Snapshot.State.MatchOver, positionFromFen(START), false, 1, null,
            Captures.None, emptyList()
        )
        for (shown in listOf(
            OnlineEntryState.SignedOut(SignedOutReason.Invalidated),
            OnlineEntryState.SigningIn,
            OnlineEntryState.SignedIn("Ada", SignedInGame.None),
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.None,
                target = OnlineTarget.One
            ),
            OnlineEntryState.SignedIn("Ada", SignedInGame.Expired),
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.None,
                PendingUi.Join(PendingStep.Checking)
            ),
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.None,
                PendingUi.Join(PendingStep.NoAnswer)
            ),
            OnlineEntryState.SignedIn("Ada", SignedInGame.Active(finished, Side.White))
        )) {
            state = shown
            rule.waitForIdle()
            assertReadableAndReachable()
        }
    }

    @Test fun theNameScreenIsReadableWithItsErrorAndSaveNameReachable() {
        var state by mutableStateOf(OnlineNameState(firstSignIn = true, name = "Grace"))
        rule.setContent { SmallPhone(fontScale = null) { OnlineNameScreen(state, {}, {}, {}) } }
        assertReadableAndReachable()
        state = state.copy(error = NameFieldError.Taken)
        rule.waitForIdle()
        assertReadableAndReachable()
        state = state.copy(error = NameFieldError.Unreachable)
        rule.waitForIdle()
        assertReadableAndReachable()
    }

    @Test fun waitingShowsItsConfirmedTargetExplanationAndCancelWaitingAt200Percent() {
        val response = JSONObject(
            InstrumentationRegistry.getInstrumentation().context.assets.open("lookup-waiting.json")
                .bufferedReader().use { it.readText() }
        ).getJSONObject("response")
        response.getJSONObject("game")
            .put("names", JSONObject().put("white", LONG_NAME).put("black", JSONObject.NULL))
            .getJSONObject("match").put("target", 7)
        val model = onlineGameViewModel(
            transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, response.toString()) }
        )
        rule.setContent {
            SmallPhone(fontScale = null) {
                DestinationWithUp(
                    onUp = {},
                    content = { OnlineGameScreen(model, onHome = {}) }
                )
            }
        }
        rule.waitUntil(5_000) {
            rule.onAllNodes(hasText("Cancel waiting") and isEnabled()).fetchSemanticsNodes()
                .isNotEmpty()
        }
        rule.onNodeWithText(
            "We’ll keep looking for up to 24 hours, even if you leave."
        ).assertIsDisplayed()
        rule.onNodeWithText("Match to 7").assertIsDisplayed()
        assertEquals(
            "the title scales with the largest text and wraps rather than truncating",
            2,
            rule.onNodeWithTag("title").textLayout().lineCount
        )
        rule.onNodeWithText(LONG_NAME, substring = true).assertDoesNotExist()
        assertReadableAndReachable()
    }

    /** Every text laid out whole, and every button scrolled into view and actionable. */
    private fun assertReadableAndReachable() {
        val headings = rule.onAllNodes(isHeading())
        assertTrue("the screen has a heading", headings.fetchSemanticsNodes().isNotEmpty())
        for (index in headings.fetchSemanticsNodes().indices) {
            headings[index].assertIsDisplayed()
        }
        val texts = rule.onAllNodes(
            SemanticsMatcher("has text") {
                it.config.getOrNull(SemanticsProperties.Text) != null &&
                    it.config.getOrNull(SemanticsProperties.EditableText) == null
            },
            useUnmergedTree = true
        )
        for (index in texts.fetchSemanticsNodes().indices) {
            val node = texts[index]
            val layout = node.textLayout()
            layout.assertWhollyShown(layout.layoutInput.text.text)
        }
        val buttons = rule.onAllNodes(hasClickAction())
        for (index in buttons.fetchSemanticsNodes().indices) {
            val button = buttons[index]
            // The top bar's up arrow is outside the scrolling column; the rest scroll to view.
            runCatching { button.performScrollTo() }
            button.assertIsDisplayed().assertHasClickAction()
        }
    }

    private fun isEnabled() = SemanticsMatcher.keyNotDefined(SemanticsProperties.Disabled)

    private companion object {
        const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        const val LONG_NAME = "Bartholomew Ashworth"
    }
}
