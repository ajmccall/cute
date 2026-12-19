package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.MatchScore
import md.alasdair.cute.onlinegame.data.PendingStep
import md.alasdair.cute.onlinegame.data.PendingUi
import md.alasdair.cute.onlinegame.data.SignedInGame
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The online screens outside a game as the design draws them (Screens outside a game, 12.2) on
 * the small reference phone, 360 × 640, and the Player names they and the board show
 * (online-game#C32).
 */
@RunWith(AndroidJUnit4::class)
class OnlineScreensOutsideAGameTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)

    @Before fun enableAccessibilityChecks() = board.enableAccessibilityChecks()

    @After fun cleanup() = board.cleanUp()

    private fun fixture(name: String): JSONObject = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open("$name.json")
            .bufferedReader().use { it.readText() }
    ).getJSONObject("response")

    private fun gameScreen(response: JSONObject, fontScale: Float = 1f) {
        val model = onlineGameViewModel(
            transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, response.toString()) }
        )
        rule.setContent { SmallPhone(fontScale) { OnlineGameScreen(model, onHome = {}) } }
    }

    private fun entry(state: OnlineEntryState) {
        rule.setContent { SmallPhone { OnlineEntryScreen(state) } }
    }

    private fun await(matcher: SemanticsMatcher) = rule.waitUntil(5_000) {
        rule.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun c32_waitingShowsOneHeadlineAndYourCapturedNameAndColourAboveCancelWaiting() {
        val response = fixture("lookup-waiting")
        response.getJSONObject("game").put("seat", "black")
            .put("names", JSONObject().put("white", JSONObject.NULL).put("black", "Grace"))
        gameScreen(response)
        await(hasText("You are Black · Grace"))

        val headline = rule.onNode(isHeading() and hasText("Waiting for an opponent"))
            .assertIsDisplayed()
        val seat = rule.onNodeWithText("You are Black · Grace").assertIsDisplayed()
        val cancel = rule.onNodeWithText("Cancel waiting").assertIsDisplayed().assertIsButton()
        assertTrue(headline.top() < seat.top())
        assertTrue(seat.bottom() <= cancel.top())
        rule.onNodeWithText("Grace is Black").assertDoesNotExist()
    }

    @Test fun c32_aLongNameOnTheWaitingScreenWrapsAndIsNeverCutShort() {
        val response = fixture("lookup-waiting")
        response.getJSONObject("game")
            .put("names", JSONObject().put("white", LONG_NAME).put("black", JSONObject.NULL))
        gameScreen(response, fontScale = 2f)
        val seat = "You are White · $LONG_NAME"
        await(hasText(seat))

        val layout = rule.onNodeWithText(seat, useUnmergedTree = true).textLayout()
        layout.assertWhollyShown(seat)
        assertTrue("$seat wraps", layout.lineCount > 1)
    }

    @Test fun c32_theOpponentsNameIsOnTheirStripAboveTheBoardAndYouOnYoursBelowIt() {
        gameScreen(fixture("lookup-playing"))
        await(hasContentDescription("Grace is Black, 0 points"))

        val opponent =
            rule.onNodeWithContentDescription("Grace is Black, 0 points").assertIsDisplayed()
        val you = rule.onNodeWithContentDescription("You, White, 0 points").assertIsDisplayed()
        val boardBounds = rule.onNodeWithTag("board").getBoundsInRoot()
        assertTrue(opponent.bottom() <= boardBounds.top)
        assertTrue(you.top() >= boardBounds.bottom)
        // Turn text names the opponent by colour: the strip is the one place their name is.
        rule.onAllNodesWithText("Grace", substring = true, ignoreCase = true).assertCountEquals(1)
    }

    @Test fun c32_aLongOpponentNameWrapsOntoTheStripsSecondLineAndIsNeverCutShort() {
        val response = fixture("lookup-playing")
        response.getJSONObject("game")
            .put("names", JSONObject().put("white", "Ada").put("black", LONG_NAME))
        gameScreen(response, fontScale = 2f)
        val name = "$LONG_NAME is Black, 0 points"
        await(hasContentDescription(name))

        val strip = rule.onNode(hasContentDescription(name), useUnmergedTree = true)
        val layout = strip.textLayout()
        layout.assertWhollyShown(layout.layoutInput.text.text)
        assertEquals("$name wraps onto the strip's second line", 2, layout.lineCount)
        // The match total starts the strip's second line, so the name has the first to itself.
        val score = rule.onNodeWithTag("score-Black", useUnmergedTree = true)
        val captures = rule.onNodeWithTag("captures-Black", useUnmergedTree = true)
        assertTrue(score.top() >= strip.bottom())
        assertTrue(score.getBoundsInRoot().left <= captures.getBoundsInRoot().left)
        assertTrue(score.bottom() <= rule.onNodeWithTag("board").getBoundsInRoot().top)
    }

    @Test fun signedInEntryHasOneHeadlineTheAccountActionsAndJoinGameAtTheBottom() {
        entry(OnlineEntryState.SignedIn("Ada", SignedInGame.None))

        rule.onNode(isHeading() and hasText("Online play")).assertIsDisplayed()
        val change = rule.onNodeWithText("Change name").assertIsButton()
        val signOut = rule.onNodeWithText("Sign out").assertIsButton()
        val join = rule.onNodeWithText("Join match").assertIsButton().assertIsEnabled()
        assertTrue(change.bottom() <= signOut.top())
        assertTrue(signOut.bottom() < join.top())
        assertTrue(join.bottom() > 640.dp * 0.8f)
    }

    @Test fun joiningPausesJoinGameInPlaceWithTheCheckingStatusOnIt() {
        entry(
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.None,
                PendingUi.Join(PendingStep.Checking)
            )
        )

        rule.onNode(hasText("Join match") and hasStateDescription("Checking join…"))
            .assertIsDisplayed()
            .assertIsNotEnabled()
    }

    @Test fun signingInPausesSignInWithGoogleWithItsStatus() {
        entry(OnlineEntryState.SigningIn)

        rule.onNode(hasText("Sign in with Google") and hasStateDescription("Signing in…"))
            .assertIsDisplayed()
            .assertIsNotEnabled()
    }

    @Test fun aJoinWithoutAnAnswerIsAWhiteNoticeWithRetryAsTheOneNextStep() {
        entry(
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.None,
                PendingUi.Join(PendingStep.NoAnswer)
            )
        )

        rule.onNodeWithText("Couldn’t reach the online game service.")
            .assertIsDisplayed()
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
            )
        rule.onNodeWithText("Retry").assertIsButton().assertIsEnabled()
        rule.onNodeWithText("Join match").assertDoesNotExist()
    }

    /** Resume words the game as the board does, naming this phone's player as You (C32). */
    @Test fun resumeShowsTheGameAndResumeOnlineGameAsTheNextStep() {
        val playing = Snapshot(
            "game", MATCH, 1, Snapshot.State.Playing, positionFromFen(START), false, 1, null,
            Captures.None, emptyList()
        )
        entry(OnlineEntryState.SignedIn("Ada", SignedInGame.Active(playing, Side.White)))

        rule.onNode(isHeading() and hasText("Online play")).assertIsDisplayed()
        rule.onNodeWithText("Your move").assertIsDisplayed()
        rule.onNodeWithText("White", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Resume online match").assertIsButton().performClick()
    }

    @Test fun resumeNamesTheOpponentByColourAndTheResultFromYourSeat() {
        val offered = Snapshot(
            "game", MATCH, 2, Snapshot.State.AwaitingDouble, positionFromFen(START), false, 1, null,
            Captures.None, emptyList(), pendingDouble = PendingDouble(Side.White, Side.Black)
        )
        entry(OnlineEntryState.SignedIn("Ada", SignedInGame.Active(offered, Side.Black)))
        rule.onNodeWithText("White doubles to 2.").assertIsDisplayed()
    }

    @Test fun resumeShowsAFinishedGameAsYouWin() {
        val won = Snapshot(
            "game", MATCH, 3, Snapshot.State.BetweenGames, positionFromFen(START), false, 2, null,
            Captures.None, emptyList(), result = GameResult(Side.Black, EndReason.Resignation)
        )
        entry(OnlineEntryState.SignedIn("Ada", SignedInGame.Active(won, Side.Black)))
        rule.onNodeWithText("You win 2 points").assertIsDisplayed()
        rule.onNodeWithText("Black", substring = true).assertDoesNotExist()
    }

    @Test fun nameScreenHasItsHeadlineALabelledFieldTheRulesAndAnAnnouncedError() {
        rule.setContent {
            SmallPhone {
                OnlineNameScreen(
                    OnlineNameState(
                        firstSignIn = true,
                        name = "Grace",
                        error = NameFieldError.Taken
                    ),
                    {},
                    {},
                    {}
                )
            }
        }

        rule.onNode(isHeading() and hasText("Choose your name")).assertIsDisplayed()
        rule.onNode(hasSetTextAction() and hasText("Name")).assertIsDisplayed()
        rule.onNodeWithText(NAME_RULES).assertIsDisplayed()
        rule.onNodeWithText("That name is taken.")
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.LiveRegion,
                    LiveRegionMode.Assertive
                )
            )
        rule.onNodeWithText("Save name").assertIsButton().assertIsEnabled()
    }

    private fun SemanticsNodeInteraction.assertIsButton(): SemanticsNodeInteraction =
        assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)

    private fun hasStateDescription(value: String) =
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

    private fun SemanticsNodeInteraction.top() = getBoundsInRoot().top

    private fun SemanticsNodeInteraction.bottom() = getBoundsInRoot().bottom

    private companion object {
        /** Twenty characters, the longest name the naming rules allow. */
        const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

        const val LONG_NAME = "Bartholomew Ashworth"
        const val NAME_RULES = "Use 1–20 characters, including at least one letter or number. " +
            "Spaces, hyphens, apostrophes and full stops are allowed."
    }
}

/**
 * [content] on the design's small reference phone, 360 × 640, at [fontScale], or at the
 * device's own font scale, with its nonlinear sizes, when that is null.
 */
@Composable
internal fun SmallPhone(fontScale: Float? = 1f, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides
            if (fontScale == null) density else Density(density.density, fontScale)
    ) {
        Box(Modifier.requiredSize(360.dp, 640.dp)) { CuteTheme(content) }
    }
}

internal fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
    val results = mutableListOf<TextLayoutResult>()
    fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
    return results.single()
}

/** Every character laid out, no line ellipsized, and every line inside the text's box. */
internal fun TextLayoutResult.assertWhollyShown(text: String) {
    assertEquals(text, text.length, getLineEnd(lineCount - 1))
    assertFalse(text, didOverflowHeight)
    for (line in 0 until lineCount) {
        assertFalse(text, isLineEllipsized(line))
        assertTrue(
            "$text: line $line ${getLineLeft(line)}..${getLineRight(line)} in ${size.width}",
            getLineLeft(line) >= 0f && getLineRight(line) <= size.width
        )
    }
}

private val MATCH = OnlineMatch("match", MatchScore.TARGET, MatchScore.Zero, null, null)
