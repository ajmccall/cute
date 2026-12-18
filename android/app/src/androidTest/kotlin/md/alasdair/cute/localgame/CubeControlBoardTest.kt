package md.alasdair.cute.localgame

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The cube as the only doubling control in Pass-and-play (local-game#C6 to C9, C26 to C29),
 * driven with a finger, by its screen-reader actions and by the answer buttons, with every
 * haptic the board gives recorded and accessibility checks on every action.
 */
@RunWith(AndroidJUnit4::class)
class CubeControlBoardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val board = BoardHarness(rule)

    @Before
    fun checkAccessibility() = board.enableAccessibilityChecks()

    @After
    fun cleanUp() = board.cleanUp()

    @Test
    fun c26_c6_aFreshMatchHasTheCubeFreeAndLiveOnWhitesStrip_andNoOfferDoubleButton() {
        launchFresh()

        board.cube().assertContentDescriptionEquals("Doubling cube at 1, free.")
        assertCubeOn("White")
        board.cube().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        board.assertCubeAction("Offer double")
        rule.onNodeWithText("Offer double").assertDoesNotExist()
        rule.onAllNodes(hasText("Stake", substring = true)).assertCountEquals(0)
        rule.onAllNodes(hasText("can offer", substring = true)).assertCountEquals(0)
        listOf("Agree draw", "Resign", "More").forEach {
            rule.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test
    fun c26_aSingleTapOnTheCubeDoesNothing_evenTwiceFarApart() {
        launchFresh()

        board.cube().performTouchInput { click() }
        rule.mainClock.advanceTimeBy(1_000)
        board.cube().performTouchInput { click() }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()

        board.awaitStatus("White to move.")
        board.cube().assertContentDescriptionEquals("Doubling cube at 1, free.")
        assertEquals(emptyList<HapticFeedbackType>(), board.haptics)
    }

    @Test
    fun c26_c29_aDragLetGoOnItsOwnStripOrOffTheBoardPutsTheCubeBack_withNoHaptic() {
        launchFresh()
        val home = board.cube().fetchSemanticsNode().boundsInRoot

        val strip = rule.onNodeWithTag("strip-White").fetchSemanticsNode().boundsInRoot
        board.dragCube(Offset(strip.left + 40f, strip.center.y))
        rule.waitForIdle()
        board.dragCube(board.centreOf("status"))
        rule.waitForIdle()

        board.awaitStatus("White to move.")
        board.cube().assertContentDescriptionEquals("Doubling cube at 1, free.")
        assertEquals(home, board.cube().fetchSemanticsNode().boundsInRoot)
        assertEquals(emptyList<HapticFeedbackType>(), board.haptics)
    }

    @Test
    fun c26_c7_c29_doubleTappingTheCubeDoublesAtOnce_withOneHaptic() {
        launchFresh()
        board.tap("g1")

        board.doubleTapCube()

        assertOfferedToBlack()
        board.square("g1").assertContentDescriptionEquals("g1, White knight")
        rule.onNodeWithTag("confirmation").assertDoesNotExist()
        assertEquals(listOf(HapticFeedbackType.Confirm), board.haptics)
    }

    @Test
    fun c26_c7_c29_draggingTheCubeOntoTheBoardDoubles_withOneHaptic() {
        launchFresh()

        board.dragCube(board.centreOf("board"))

        assertOfferedToBlack()
        assertEquals(listOf(HapticFeedbackType.Confirm), board.haptics)
    }

    @Test
    fun c26_c8_c29_doubleTappingTheCentreCubeTakes_andTheTakeIsToldUntilTheNextMove() {
        offerFromAFreshMatch()

        board.doubleTapCube()

        assertTakenByBlack()
        assertEquals(listOf(HapticFeedbackType.Confirm), board.haptics)
        board.tap("e2", "e4")
        board.awaitStatus("Black to move.")
        board.cube().assertContentDescriptionEquals("Doubling cube at 2, on Black's side.")
        assertCubeOn("Black")
        board.assertCubeAction("Offer double")
    }

    @Test
    fun c26_c8_c29_draggingTheCentreCubeToTheRespondersStripTakes() {
        offerFromAFreshMatch()

        board.dragCube(board.centreOf("strip-Black"))

        assertTakenByBlack()
        assertEquals(listOf(HapticFeedbackType.Confirm), board.haptics)
    }

    @Test
    fun c26_c8_aDragLetGoJustPastTheRespondersStripStillTakes() {
        offerFromAFreshMatch()
        val strip = rule.onNodeWithTag("strip-Black").fetchSemanticsNode().boundsInRoot
        val near = with(rule.density) { 20.dp.toPx() }

        board.dragCube(Offset(strip.center.x, strip.bottom + near))

        assertTakenByBlack()
    }

    @Test
    fun c26_c9_c29_draggingTheCentreCubeBackToTheOfferersStripDeclines() {
        offerFromAFreshMatch()

        board.dragCube(board.centreOf("strip-White"))

        board.awaitStatus(
            "Game over. White wins 1 point. Black declined the double. White reaches 1 of 15."
        )
        board.cube().assertContentDescriptionEquals("Final stake 1, to White.")
        assertEquals(listOf(HapticFeedbackType.Confirm), board.haptics)
    }

    @Test
    fun c26_c29_theCentreCubeLetGoElsewhereOnTheBoardReturns_andTheOfferStillWaits() {
        offerFromAFreshMatch()
        val home = board.cube().fetchSemanticsNode().boundsInRoot

        board.dragCube(board.centreOf("square-a5"))
        rule.waitForIdle()

        board.awaitText("White doubles to 2.")
        assertEquals(home, board.cube().fetchSemanticsNode().boundsInRoot)
        board.cube().assertContentDescriptionEquals(
            "Doubling cube at 2, in the middle of the board, offered."
        )
        assertEquals(emptyList<HapticFeedbackType>(), board.haptics)
    }

    @Test
    fun c27_c29_theCubesScreenReaderActionsOfferAndTake_withNoHaptic() {
        launchFresh()

        board.performCubeAction("Offer double")
        assertOfferedToBlack()
        board.assertCubeAction("Offer double", present = false)
        board.assertCubeAction("Take")
        board.assertCubeAction("Decline")
        board.performCubeAction("Take")

        assertTakenByBlack()
        board.assertCubeAction("Take", present = false)
        board.assertCubeAction("Decline", present = false)
        board.assertCubeAction("Offer double", present = false)
        board.cube().assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        assertEquals(emptyList<HapticFeedbackType>(), board.haptics)
    }

    @Test
    fun c27_activatingTheCubeOffersWhileLive_andTakesWhileAnswering() {
        launchFresh()

        board.cube().performSemanticsAction(SemanticsActions.OnClick)
        assertOfferedToBlack()
        board.cube().performSemanticsAction(SemanticsActions.OnClick)

        assertTakenByBlack()
        assertEquals(emptyList<HapticFeedbackType>(), board.haptics)
    }

    @Test
    fun c27_c29_theCubesDeclineActionDeclines_withNoHaptic() {
        offerFromAFreshMatch()

        board.performCubeAction("Decline")

        board.awaitText("White wins 1 point")
        assertEquals(emptyList<HapticFeedbackType>(), board.haptics)
    }

    @Test
    fun c7_c29_theAnswerButtonsTakeAndDecline_withNoHaptic() {
        offerFromAFreshMatch()
        rule.onNodeWithText("Take").performScrollTo().performClick()
        assertTakenByBlack()
        assertEquals(emptyList<HapticFeedbackType>(), board.haptics)

        board.tap("e2", "e4")
        board.awaitStatus("Black to move.")
        board.offer()
        board.awaitText("Black doubles to 4.")
        board.haptics.clear()
        rule.onNodeWithText("Decline").performScrollTo().performClick()

        board.awaitText("Black wins 2 points")
        assertEquals(emptyList<HapticFeedbackType>(), board.haptics)
    }

    @Test
    fun c28_c6_atSixtyFourTheCubeIsNeverLive_andNoGestureActs() {
        board.gameFile.writeText("cute-game 2\n$OPENING\nplaying\n64\nWhite\nanswered\n")
        board.launch()
        board.awaitStatus("White to move.")

        board.cube().assertContentDescriptionEquals("Doubling cube at 64, on White's side.")
        board.assertCubeAction("Offer double", present = false)
        board.cube().assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        board.doubleTapCube()
        board.dragCube(board.centreOf("board"))
        rule.waitForIdle()

        board.awaitStatus("White to move.")
        board.cube().assertContentDescriptionEquals("Doubling cube at 64, on White's side.")
        assertEquals(emptyList<HapticFeedbackType>(), board.haptics)
    }

    @Test
    fun c6_c26_aHeldCubeDoesNothing_andTheTakerHoldsTheRight() {
        board.gameFile.writeText("cute-game 2\n$OPENING\nplaying\n4\nBlack\nanswered\n")
        board.launch()
        board.awaitStatus("White to move.")

        assertCubeOn("Black")
        board.assertCubeAction("Offer double", present = false)
        board.doubleTapCube()
        rule.waitForIdle()

        board.awaitStatus("White to move.")
        assertEquals(emptyList<HapticFeedbackType>(), board.haptics)
    }

    @Test
    fun c6_aSideInCheckMayDoubleWithTheCube() {
        board.seed("4k3/8/8/8/8/8/8/4K2R w K - 0 1")
        board.launch()
        board.awaitStatus("White to move.")
        board.tap("h1", "h8")
        board.awaitStatus("Black to move. Check.")

        board.doubleTapCube()

        board.awaitText("Black doubles to 2.")
    }

    private fun launchFresh() {
        board.launch()
        board.awaitStatus("White to move.")
    }

    private fun offerFromAFreshMatch() {
        launchFresh()
        board.offer()
        assertOfferedToBlack()
        board.haptics.clear()
    }

    /** White has doubled to 2 from the opening: Black answers, with Black at the bottom. */
    private fun assertOfferedToBlack() {
        board.awaitStatus(
            "Black to answer. White doubles to 2. Take: play for 2 points. " +
                "Decline: White wins 1 point."
        )
        board.cube().assertContentDescriptionEquals(
            "Doubling cube at 2, in the middle of the board, offered."
        )
        assertCubeInTheCentre()
        assertBottom("Black")
        rule.onNodeWithText("Play for 2 points").assertIsDisplayed()
        rule.onNodeWithText("White wins 1 point").assertIsDisplayed()
        listOf("More", "Resign", "Agree draw", "Offer double").forEach {
            rule.onNodeWithText(it).assertDoesNotExist()
        }
    }

    /** Black took White's double to 2: White moves on, with the cube on Black's strip. */
    private fun assertTakenByBlack() {
        board.awaitStatus("White to move. Black took 2.")
        board.cube().assertContentDescriptionEquals("Doubling cube at 2, on Black's side.")
        assertCubeOn("Black")
        assertBottom("White")
        board.assertCubeAction("Offer double", present = false)
    }

    private fun assertCubeOn(side: String) {
        val cube = board.cube().fetchSemanticsNode().boundsInRoot
        val strip = rule.onNodeWithTag("strip-$side").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "cube on $side's strip",
            cube.center.y > strip.top && cube.center.y < strip.bottom && cube.left > strip.center.x
        )
    }

    private fun assertCubeInTheCentre() {
        val cube = board.cube().fetchSemanticsNode().boundsInRoot.center
        val centre = board.centreOf("board")
        assertTrue("cube in the centre", (cube - centre).getDistance() < 2f)
    }

    /** [side]'s strip is the one below the board. */
    private fun assertBottom(side: String) {
        val strip = rule.onNodeWithTag("strip-$side").fetchSemanticsNode().boundsInRoot
        val boardBounds = rule.onNodeWithTag("board").fetchSemanticsNode().boundsInRoot
        assertTrue("$side at the bottom", strip.top >= boardBounds.bottom)
    }

    companion object {
        const val OPENING = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
    }
}
