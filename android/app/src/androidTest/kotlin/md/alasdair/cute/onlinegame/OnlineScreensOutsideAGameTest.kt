package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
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
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource
import md.alasdair.cute.DestinationWithUp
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
        rule.setContent {
            SmallPhone(fontScale) {
                DestinationWithUp(
                    onUp = {},
                    content = { OnlineGameScreen(model, onHome = {}) }
                )
            }
        }
    }

    private fun entry(state: OnlineEntryState) {
        rule.setContent { SmallPhone { OnlineEntryScreen(state) } }
    }

    private fun await(matcher: SemanticsMatcher) = rule.waitUntil(5_000) {
        rule.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    /**
     * C32: the waiting screen shows the confirmed target in the title, the waiting message,
     * the explanation and Cancel waiting, and never the board, the assigned colour or a
     * prospective opponent.
     */
    @Test fun c32_waitingShowsConfirmedTargetMessageExplanationAndCancelWithoutColourOrBoard() {
        val response = fixture("lookup-waiting")
        response.getJSONObject("game").put("seat", "black")
            .put("names", JSONObject().put("white", JSONObject.NULL).put("black", "Grace"))
            .getJSONObject("match").put("target", 1)
        gameScreen(response)
        await(hasText("Waiting for an opponent"))

        rule.onNodeWithTag("title").assertTextEquals("Match to 1")
            .assertContentDescriptionEquals("Match to 1 point").assertIsDisplayed()
        val headline = rule.onNode(isHeading() and hasText("Waiting for an opponent"))
            .assertIsDisplayed()
        val explanation = rule.onNodeWithText(
            "We’ll keep looking for up to 24 hours, even if you leave."
        ).assertIsDisplayed()
        val cancel = rule.onNodeWithText("Cancel waiting").assertIsDisplayed().assertIsButton()
        assertTrue(headline.bottom() <= explanation.top())
        assertTrue(explanation.bottom() <= cancel.top())
        rule.onNodeWithTag("board").assertDoesNotExist()
        rule.onNodeWithTag("strip-Black").assertDoesNotExist()
        rule.onAllNodesWithText("Black", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("White", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("Grace", substring = true).assertCountEquals(0)
        rule.onNodeWithText("You are Black").assertDoesNotExist()
        rule.onNodeWithText("Waiting for Black").assertDoesNotExist()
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

    @Test fun signedInEntryHasOneHeadlineTheAccountActionsAndPlayAtTheBottom() {
        entry(OnlineEntryState.SignedIn("Ada", SignedInGame.None))

        rule.onNode(isHeading() and hasText("Online play")).assertIsDisplayed()
        val change = rule.onNodeWithText("Change name").assertIsButton()
        val signOut = rule.onNodeWithText("Sign out").assertIsButton()
        val play = rule.onNodeWithText("Play").assertIsButton().assertIsEnabled()
        assertTrue(change.bottom() <= signOut.top())
        assertTrue(signOut.bottom() < play.top())
        assertTrue(play.bottom() > 640.dp * 0.8f)
    }

    /**
     * C59, C63: the target group reads “First to”, offers exactly 15, 7, 3 and 1 points in
     * order, marks the selection, lets TalkBack choose each option once and only Play submits.
     */
    @Test fun c59_c63_targetChoiceAnnouncesItsGroupPointUnitsSelectionAndOnlyPlaySubmits() {
        var selected by mutableStateOf(OnlineTarget.Fifteen)
        var played by mutableStateOf(false)
        rule.setContent {
            SmallPhone {
                OnlineEntryScreen(
                    OnlineEntryState.SignedIn("Ada", SignedInGame.None, target = selected),
                    onJoin = { played = true },
                    onSelectTarget = { selected = it }
                )
            }
        }

        rule.onNodeWithContentDescription("First to").assertIsDisplayed()
        val options = listOf("15 points", "7 points", "3 points", "1 point")
        val tops = options.map { rule.onNodeWithText(it).assertIsDisplayed().top() }
        assertEquals("15, 7, 3 and 1 in order", tops.sorted(), tops)
        for (option in options) {
            rule.onNodeWithText(option)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
                .assertHasClickAction()
                .assertHeightIsAtLeast(48.dp)
        }
        rule.onNodeWithText("15 points").assertIsSelected()
        for (other in options.drop(1)) rule.onNodeWithText(other).assertIsNotSelected()

        rule.onNodeWithText("7 points").performClick()
        rule.waitForIdle()

        rule.onNodeWithText("7 points").assertIsSelected()
        rule.onNodeWithText("15 points").assertIsNotSelected()
        assertFalse("selecting an option submits nothing", played)
        rule.onNodeWithText("Play").performClick()
        rule.waitForIdle()
        assertTrue("Play submits the choice", played)
        assertEquals(OnlineTarget.Seven, selected)
    }

    /** A finished match offers Resume for its final board and a fresh 15-point choice (C48, C59). */
    @Test fun finishedMatchOffersResumeAndAFresh15PointChoice() {
        val finished = Snapshot(
            "game", MATCH, 3, Snapshot.State.MatchOver, positionFromFen(START), false, 2, null,
            Captures.None, emptyList(), result = GameResult(Side.Black, EndReason.Resignation)
        )
        entry(
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.Active(finished, Side.Black),
                target = OnlineTarget.Fifteen
            )
        )

        rule.onNodeWithText("You win 2 points").assertIsDisplayed()
        rule.onNodeWithText("Resume online match").assertIsButton()
        rule.onNodeWithText("Play").assertIsButton().assertIsEnabled()
        rule.onNodeWithContentDescription("First to").assertIsDisplayed()
        rule.onNodeWithText("15 points").assertIsSelected()
    }

    @Test fun joiningPausesPlayInPlaceWithTheCheckingStatusOnIt() {
        entry(
            OnlineEntryState.SignedIn(
                "Ada",
                SignedInGame.None,
                PendingUi.Join(PendingStep.Checking)
            )
        )

        rule.onNode(hasText("Play") and hasStateDescription("Checking join…"))
            .assertIsDisplayed()
            .assertIsNotEnabled()
        rule.onNodeWithContentDescription("First to").assertDoesNotExist()
        rule.onNodeWithText("15 points").assertDoesNotExist()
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
        rule.onNodeWithText("Play").assertDoesNotExist()
        rule.onNodeWithContentDescription("First to").assertDoesNotExist()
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
        rule.onNodeWithContentDescription("First to").assertDoesNotExist()
        rule.onNodeWithText("Play").assertDoesNotExist()
        rule.onNodeWithText("Resume online match").assertIsButton().performClick()
    }

    /** C67: on your turn, Resume says that your Clock runs, and only yours. */
    @Test fun resumeSaysYourClockRunsOnYourTurnAlone() {
        val whiteRuns = Snapshot(
            "game", MATCH, 3, Snapshot.State.Playing, positionFromFen(START), false, 1, null,
            Captures.None, emptyList(),
            clocks = Clocks(
                9.minutes,
                8.minutes,
                Clocks.Counting(Side.White, TestTimeSource().markNow())
            )
        )
        var seat by mutableStateOf(Side.White)
        rule.setContent {
            SmallPhone {
                OnlineEntryScreen(
                    OnlineEntryState.SignedIn("Ada", SignedInGame.Active(whiteRuns, seat))
                )
            }
        }
        rule.onNodeWithText("Your move, and your clock is running.").assertIsDisplayed()

        rule.runOnUiThread { seat = Side.Black }
        rule.onNodeWithText("White to move").assertIsDisplayed()
        rule.onNodeWithText("clock is running", substring = true).assertDoesNotExist()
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
        rule.onNodeWithContentDescription("First to").assertDoesNotExist()
        rule.onNodeWithText("Play").assertDoesNotExist()
    }

    /** C32, C61: a waiting match on entry shows its target without revealing colour or board. */
    @Test fun aWaitingMatchOnEntryShowsItsConfirmedTargetWithoutColourOrBoard() {
        val waiting = Snapshot(
            "game",
            OnlineMatch("match", 7, MatchScore.Zero, null, null),
            0,
            Snapshot.State.Waiting,
            positionFromFen(START),
            false,
            1,
            null,
            Captures.None,
            emptyList(),
            names = SeatNames("Ada", null)
        )
        entry(OnlineEntryState.SignedIn("Ada", SignedInGame.Active(waiting, Side.Black)))

        rule.onNodeWithText("Waiting for an opponent").assertIsDisplayed()
        rule.onNodeWithText("Match to 7").assertIsDisplayed()
        rule.onNodeWithText("Resume online match").assertIsButton()
        rule.onNodeWithContentDescription("First to").assertDoesNotExist()
        rule.onNodeWithText("Play").assertDoesNotExist()
        rule.onNodeWithTag("board").assertDoesNotExist()
        rule.onAllNodesWithText("Black", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("White", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("Grace", substring = true).assertCountEquals(0)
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
