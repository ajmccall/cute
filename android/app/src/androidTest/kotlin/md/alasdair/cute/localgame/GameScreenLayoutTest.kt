package md.alasdair.cute.localgame

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The game screen's layout and how screen readers get it (local-game#C5, C30, C31, C36 to
 * C39), on the running board with accessibility checks on every action.
 */
@RunWith(AndroidJUnit4::class)
class GameScreenLayoutTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val board = BoardHarness(rule)

    @Before
    fun checkAccessibility() = board.enableAccessibilityChecks()

    @After
    fun cleanUp() = board.cleanUp()

    @Test
    fun c30_theBoardKeepsItsPlaceAndSizeInEveryState() {
        board.seed(PROMOTION)
        board.launch()
        board.awaitText("White to move")
        val place = place()

        board.tap("b7")
        place.assertSame("a piece selected")
        board.tap("b8")
        rule.onNodeWithText("Promote pawn").assertIsDisplayed()
        place.assertSame("promotion")
        val picker = bounds(rule.onNodeWithTag("promotion"))
        val file = bounds(board.square("b8"))
        assertTrue("the choice is on the board", bounds(boardNode()).contains(picker.center))
        assertTrue("over the promotion file", picker.center.x in file.left..file.right)
        rule.onNodeWithText("Cancel: keep the pawn on b7").assertIsDisplayed()
        board.tapText("Cancel: keep the pawn on b7")

        board.tapText("Resign")
        place.assertSame("a confirmation")
        val panel = bounds(rule.onNodeWithTag("confirmation"))
        assertTrue("the confirmation opens over the board", panel.overlaps(bounds(boardNode())))
        board.keepPlaying()

        board.openMore()
        place.assertSame("More")
        board.closeMore()

        board.tapText("Offer double")
        board.awaitText("White doubles to 2.")
        place.assertSame("a pending decision")

        board.tapText("Decline")
        board.awaitText("White wins 1 point")
        place.assertSame("a finished game")
    }

    @Test
    fun c30_anAutomaticPromptAndMatchOverChangeOnlyTheBands() {
        board.gameFile.writeText(
            "cute-game 4\n4k3/8/8/8/8/8/4P3/4K2R w K - 0 1\n" +
                "playing\n1\nEither\nanswered\n0\n28\nnone\nnone\n"
        )
        board.launch()
        board.awaitText("White to move")
        val place = place()
        board.openMore()
        board.automaticDoubles().performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) {
            runCatching { board.automaticDoubles().assertIsOn() }.isSuccess
        }
        board.closeMore()

        board.tap("e2", "e4")
        board.awaitText("Automatic double")
        place.assertSame("the first automatic prompt")
        board.tapText("Stop")
        board.awaitStatus(
            "Black, choose privately. Automatic double. " +
                "If only one of you continues, they win 1 point. " +
                "Continue: both continue: play for 2 points. " +
                "Stop: both stop: draw, half a point each."
        )
        place.assertSame("the second automatic prompt")
        board.tapText("Continue")
        board.awaitText("Black wins the match")
        place.assertSame("match over")
    }

    @Test
    fun c31_theBandBelowHoldsOneRow_andMoreWaitsDuringADecision() {
        board.launch()
        board.awaitText("White to move")
        val row = listOf("Agree draw", "Resign", "More").map { bounds(rule.onNodeWithText(it)) }
        assertTrue("one row", row.all { it.top == row.first().top })
        assertTrue("left to right", row.zipWithNext().all { (a, b) -> a.right <= b.left })
        assertTrue("under the bottom strip", row.first().top >= bounds(strip("White")).bottom)

        board.tapText("Offer double")
        board.awaitText("White doubles to 2.")
        rule.onNodeWithText("More").assertDoesNotExist()
        assertFalse(
            "Back still goes Home during a decision",
            rule.runOnIdle { rule.activity.onBackPressedDispatcher.hasEnabledCallbacks() }
        )

        board.tapText("Decline")
        board.awaitText("White wins 1 point")
        val steps = listOf("Next game", "New match", "More").map {
            bounds(rule.onNodeWithText(it))
        }
        assertTrue("one row after a game", steps.all { it.top == steps.first().top })
        board.openMore()
        board.automaticDoubles().performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) {
            runCatching { board.automaticDoubles().assertIsOn() }.isSuccess
        }
        board.closeMore()
        rule.onNodeWithText("Next game").assertIsDisplayed()
    }

    @Test
    fun c36_aScreenReadsBandAboveThenStripsAndBoardThenActions_andAPromptTakesFocus() {
        board.launch()
        board.awaitText("White to move")
        val order = listOf(
            board.status(),
            rule.onNodeWithTag("matchScore"),
            strip("Black"),
            boardNode(),
            strip("White"),
            rule.onNodeWithText("Agree draw")
        ).map { bounds(it) }
        assertTrue("top to bottom", order.zipWithNext().all { (a, b) -> a.bottom <= b.top })
        board.status()
            .assert(isHeading())
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
            )

        board.tapText("Offer double")
        board.awaitStatus(
            "Black to answer. White doubles to 2. Take: play for 2 points. " +
                "Decline: White wins 1 point."
        )
        rule.waitUntil(BoardHarness.TIMEOUT) {
            runCatching { board.status().assertIsFocused() }.isSuccess
        }
        board.status().assertTextEquals("White doubles to 2.")
    }

    @Test
    fun c37_theBoardGivesOneSummaryOfThePosition_thenEachSquare() {
        board.launch()
        board.awaitText("White to move")
        boardNode().assertContentDescriptionEquals(
            "Board, White at the bottom. White to move. Every piece on its starting square."
        )

        board.tap("e2", "e4")
        board.awaitText("Black to move")
        boardNode().assertContentDescriptionEquals(
            "Board, Black at the bottom. Black to move. " +
                "White pawn on e4; every other piece on its starting square."
        )
        board.assertSquare("e4", "e4, White pawn")

        board.saveWithCaptures("4k3/8/8/3p4/4P3/8/8/4K3 w - - 0 1", white = "q", black = "q")
        board.relaunch()
        board.awaitText("White to move")
        boardNode().assertContentDescriptionEquals(
            "Board, White at the bottom. White to move. " +
                "White king on e1; White pawn on e4; Black king on e8; Black pawn on d5."
        )
    }

    @Test
    fun c38_checkIsShownUnderTheTurn_andTheKingsSquareIsMarked() {
        board.seed("4k3/8/8/8/8/8/8/4K2R w K - 0 1")
        board.launch()
        board.awaitText("White to move")
        board.assertSquare("e8", "e8, Black king")

        board.tap("h1", "h8")

        board.awaitStatus("Black to move. Check.")
        board.status().assertTextEquals("Black to move")
        board.assertSquare("e8", "e8, Black king", "In check")
        board.tap("e8", "e7")
        board.awaitText("White to move")
        board.assertSquare("e7", "e7, Black king")
    }

    @Test
    fun c39_aFinishedGameShowsTheResultReasonAndFinalCube_onABoardThatCantBePlayed() {
        board.launch()
        board.awaitText("White to move")
        board.tapText("Offer double")
        board.awaitText("White doubles to 2.")

        board.tapText("Decline")

        board.awaitStatus(
            "Game over. White wins 1 point. Black declined the double. White reaches 1 of 15."
        )
        board.status().assertTextEquals("White wins 1 point")
        rule.onNodeWithContentDescription("Final stake 1, to White.").assertIsDisplayed()
        val cube = bounds(rule.onNodeWithTag("cube"))
        val winner = bounds(strip("White"))
        assertTrue("on the winner's strip", cube.top >= winner.top && cube.bottom <= winner.bottom)
        boardNode().assertIsDisplayed()
        board.square("e2").assertIsNotEnabled()
    }

    @Test
    fun c5_anUnreadableGamesNewMatchAsksFirst_thenStartsAFreshMatch() {
        board.gameFile.writeText("damaged")
        board.launch()
        board.awaitText("Couldn’t open the saved game.")
        boardNode().assertDoesNotExist()

        board.tapText("New match")
        rule.onNodeWithText("Replace this match?").assertIsDisplayed()
        board.keepPlaying()
        rule.onNodeWithText("Replace this match?").assertDoesNotExist()
        board.status().assertTextEquals("Couldn’t open the saved game.")
        assertEquals("damaged", board.gameFile.readText())

        board.tapText("New match")
        board.confirm()
        board.awaitText("White to move")
        rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 0 · Black 0")
    }

    /** Where the board and both strips are, to compare with later states. */
    private data class Place(val board: Rect, val top: Rect, val bottom: Rect)

    private fun place(): Place {
        val strips = listOf(strip("White"), strip("Black")).map { bounds(it) }.sortedBy { it.top }
        return Place(bounds(boardNode()), strips[0], strips[1])
    }

    private fun Place.assertSame(state: String) {
        val now = place()
        assertEquals("the board in $state", board, now.board)
        assertEquals("the top strip in $state", top, now.top)
        assertEquals("the bottom strip in $state", bottom, now.bottom)
    }

    private fun boardNode() = rule.onNodeWithTag("board")

    private fun strip(side: String) = rule.onNodeWithTag("strip-$side")

    private fun bounds(node: SemanticsNodeInteraction): Rect =
        node.fetchSemanticsNode().boundsInRoot

    companion object {
        /** White's pawn on b7 can promote. */
        const val PROMOTION = "4k3/1P5p/8/8/8/8/8/4K3 w - - 0 1"
    }
}
