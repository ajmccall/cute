package md.alasdair.cute.localgame

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The doubling cube on the running board, one or more checks per criterion C5 to C9, with
 * accessibility checks on every action (BoardHarness.enableAccessibilityChecks). Saved games
 * with a stake are seeded as version-2 files, and games from before the cube as version-1.
 */
@RunWith(AndroidJUnit4::class)
class DoublingCubeBoardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val board = BoardHarness(rule)

    @Before
    fun checkAccessibility() = board.enableAccessibilityChecks()

    @After
    fun cleanUp() = board.cleanUp()

    @Test
    fun c6_aFreshGameIsForOnePointAndEitherSideCanOffer_includingOnTheOpeningTurn() {
        board.launch()
        board.awaitText("White to move")

        cube().assertContentDescriptionEquals("Doubling cube at 1, free.")
        assertCubeOn("White")
        board.assertCubeAction("Offer double")
    }

    @Test
    fun c6_onlyTheHolderOfTheRightCanOffer_andNoOneAt64Points() {
        board.gameFile.writeText("cute-game 2\n$OPENING\nplaying\n4\nBlack\nanswered\n")
        board.launch()
        board.awaitText("White to move")

        cube().assertContentDescriptionEquals("Doubling cube at 4, on Black's side.")
        assertCubeOn("Black")
        board.assertCubeAction("Offer double", present = false)

        board.gameFile.writeText("cute-game 2\n$OPENING\nplaying\n64\nWhite\nanswered\n")
        board.relaunch()
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(hasContentDescription("Doubling cube at 64, on White's side."))
                .fetchSemanticsNodes().isNotEmpty()
        }
        board.assertCubeAction("Offer double", present = false)
    }

    @Test
    fun c6_aSideInCheckCanOffer() {
        board.seed("4k3/8/8/8/8/8/8/4K2R w K - 0 1")
        board.launch()
        board.awaitText("White to move")
        board.tap("h1", "h8")
        board.awaitStatus("Black to move. Check.")

        board.assertCubeAction("Offer double")
    }

    @Test
    fun c6_anOngoingGameSavedBeforeTheCubeGoesOnAtOnePoint() {
        board.gameFile.writeText("cute-game 1\n$AFTER_E4\nplaying\n")
        board.launch()
        board.awaitText("Black to move")

        board.assertSquare("e4", "e4, White pawn")
        cube().assertContentDescriptionEquals("Doubling cube at 1, free.")
        board.assertCubeAction("Offer double")
    }

    @Test
    fun c7_doublingWithTheCubeMakesTheOfferAtOnce_withNothingToConfirm() {
        board.launch()
        board.awaitText("White to move")
        board.tap("g1")

        board.offer()

        board.awaitText("White doubles to 2.")
        rule.onNodeWithTag("confirmation").assertDoesNotExist()
        cube().assertContentDescriptionEquals(
            "Doubling cube at 2, in the middle of the board, offered."
        )
        board.assertSquare("g1", "g1, White knight")
        board.assertSquare("f3", "f3, Empty")
    }

    @Test
    fun c7_anOfferFacesTheResponderWithOnlyTakeOrDecline_andSurvivesReopening() {
        board.launch()
        board.awaitText("White to move")
        board.tap("e2", "e4")
        board.awaitText("Black to move")

        board.offer()

        assertAwaitingWhite()
        board.relaunch()
        assertAwaitingWhite()
    }

    @Test
    fun c7_theResponderSeesTheUnchangedPositionAndThePointsAtStake() {
        board.launch()
        board.awaitText("White to move")

        board.offer()

        board.awaitStatus(
            "Black to answer. White doubles to 2. Take: play for 2 points. " +
                "Decline: White wins 1 point."
        )
        assertBottomLeft("h8", topRight = "a1")
        board.assertSquare("e2", "e2, White pawn")
        board.assertSquare("e4", "e4, Empty")
        board.square("e7").assertIsNotEnabled()
        rule.onNodeWithText("Play for 2 points").assertIsDisplayed()
        rule.onNodeWithText("White wins 1 point").assertIsDisplayed()
        listOf("New match", "Next game", "Resign", "Agree draw", "More").forEach {
            rule.onNodeWithText(it).assertDoesNotExist()
        }
        board.relaunch()
        board.awaitText("White doubles to 2.")
        assertBottomLeft("h8", topRight = "a1")
    }

    @Test
    fun c8_takingReturnsTheBoardToTheOffererAtTwiceTheStake_andGivesTheTakerTheRight() {
        board.launch()
        board.awaitText("White to move")
        board.offer()
        board.awaitText("White doubles to 2.")

        board.tapText("Take")

        board.awaitText("White to move")
        assertBottomLeft("a1", topRight = "h8")
        cube().assertContentDescriptionEquals("Doubling cube at 2, on Black's side.")
        board.assertCubeAction("Offer double", present = false)
        board.tap("e2", "e4")
        board.awaitText("Black to move")
        board.assertCubeAction("Offer double")
        board.relaunch()
        board.awaitText("Black to move")
        cube().assertContentDescriptionEquals("Doubling cube at 2, on Black's side.")
    }

    @Test
    fun c9_decliningEndsTheGameForTheOffererAtTheOldStake() {
        board.launch()
        board.awaitText("White to move")
        board.offer()
        board.awaitText("White doubles to 2.")

        board.tapText("Decline")

        board.awaitStatus(
            "Game over. White wins 1 point. Black declined the double. White reaches 1 of 15."
        )
        cube().assertContentDescriptionEquals("Final stake 1, to White.")
        board.assertSquare("e2", "e2, White pawn")
        board.square("e2").assertIsNotEnabled()
        board.assertCubeAction("Offer double", present = false)
        board.relaunch()
        board.awaitText("White wins 1 point")
    }

    @Test
    fun c9_aWinAfterATakeIsAwardedTheDoubledStake() {
        board.gameFile.writeText("cute-game 2\n$OPENING\nplaying\n2\nWhite\nanswered\n")
        board.launch()
        board.awaitText("White to move")

        board.tapText("Resign")
        rule.onNodeWithText("Black wins 2 points and the game.").assertIsDisplayed()
        board.confirm()

        board.awaitStatus(
            "Game over. Black wins 2 points. White resigned. Black reaches 2 of 15."
        )
        cube().assertContentDescriptionEquals("Final stake 2, to Black.")
    }

    @Test
    fun c9_aDrawSplitsTheStake_includingHalfAPointEachAtOnePoint() {
        board.launch()
        board.awaitText("White to move")

        board.tapText("Agree draw")
        board.confirm()

        board.awaitText("Draw: ½ point each")
        status().assertTextEquals("Draw: ½ point each")
        status().assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.ContentDescription,
                listOf("Game over. Draw: half a point each. Draw agreed.")
            )
        )
        cube().assertContentDescriptionEquals("Final stake 1, shared: half a point each.")

        board.gameFile.writeText("cute-game 2\n$OPENING\nplaying\n4\nWhite\nanswered\n")
        board.relaunch()
        board.awaitText("White to move")
        board.tapText("Agree draw")
        board.confirm()
        board.awaitText("Draw: 2 points each")
    }

    @Test
    fun c9_aFinishedGameSavedBeforeTheCubeShowsItsResultWithoutAnAward() {
        board.gameFile.writeText("cute-game 1\n$AFTER_E4\nBlack Resignation\n")
        board.launch()

        board.awaitStatus("Game over. Black wins. White resigned.")
        status().assertTextEquals("Black wins")
        cube().assertDoesNotExist()
    }

    @Test
    fun c5_anOfferOrAnAnswerThatCantBeSavedIsReported_andRetrySavesIt() {
        board.launch()
        board.awaitText("White to move")
        board.folder.setWritable(false)

        board.offer()
        board.awaitText("Change not saved.")
        cube().assertContentDescriptionEquals("Doubling cube at 1, free.")
        rule.onNodeWithText("Resign").assertDoesNotExist()

        board.folder.setWritable(true)
        board.tapText("Retry")
        board.awaitText("White doubles to 2.")
        board.folder.setWritable(false)

        board.tapText("Take")
        board.awaitText("Change not saved.")
        cube().assertContentDescriptionEquals(
            "Doubling cube at 2, in the middle of the board, offered."
        )
        rule.onNodeWithText("Take").assertDoesNotExist()

        board.folder.setWritable(true)
        board.tapText("Retry")
        board.awaitText("White to move")
        board.relaunch()
        board.awaitText("White to move")
        cube().assertContentDescriptionEquals("Doubling cube at 2, on Black's side.")
    }

    /** Black, to move after 1.e4, has offered: White answers, with White's pieces at the bottom. */
    private fun assertAwaitingWhite() {
        board.awaitText("Black doubles to 2.")
        assertBottomLeft("a1", topRight = "h8")
        board.assertSquare("e4", "e4, White pawn")
        board.square("e7").assertIsNotEnabled()
        rule.onNodeWithText("Play for 2 points").assertIsDisplayed()
        rule.onNodeWithText("Black wins 1 point").assertIsDisplayed()
        rule.onNodeWithText("Take").assertIsEnabled()
        rule.onNodeWithText("Decline").assertIsEnabled()
    }

    private fun status() = board.status()

    private fun cube() = rule.onNodeWithTag("cube")

    /** The cube sits on [side]'s strip. */
    private fun assertCubeOn(side: String) {
        val cube = cube().fetchSemanticsNode().boundsInRoot
        val strip = rule.onNodeWithTag("strip-$side").fetchSemanticsNode().boundsInRoot
        assertTrue("cube on $side's strip", cube.top >= strip.top && cube.bottom <= strip.bottom)
    }

    private fun assertBottomLeft(bottomLeft: String, topRight: String) {
        val low = board.square(bottomLeft).fetchSemanticsNode().boundsInRoot
        val high = board.square(topRight).fetchSemanticsNode().boundsInRoot
        assertTrue("$bottomLeft is below $topRight", low.top > high.top)
        assertTrue("$bottomLeft is left of $topRight", low.left < high.left)
    }

    companion object {
        const val OPENING = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        const val AFTER_E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"
    }
}
