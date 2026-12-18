package md.alasdair.cute.localgame

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A match to 15 points on the running board, one or more checks per criterion C10 to C15, with
 * accessibility checks on every action (BoardHarness.enableAccessibilityChecks). Matches under
 * way are seeded as version-3 files, with totals in half points, and saves from before matches
 * as version-1 and version-2 files.
 */
@RunWith(AndroidJUnit4::class)
class MatchBoardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val board = BoardHarness(rule)

    @Before
    fun checkAccessibility() = board.enableAccessibilityChecks()

    @After
    fun cleanUp() = board.cleanUp()

    @Test
    fun c10_theMatchScoreAndTargetShowInPlay_duringADoubleResponse_andAfterTheEnd_andReopen() {
        board.launch()
        board.awaitText("White to move")
        matchScore().assertTextEquals("Match to 15 · White 0 · Black 0")

        offer()
        board.awaitStatus(
            "Black to answer. White doubles to 2. Take: play for 2 points. " +
                "Decline: White wins 1 point."
        )
        matchScore().assertTextEquals("Match to 15 · White 0 · Black 0")

        board.tapText("Decline")
        board.awaitStatus(
            "Game over. White wins 1 point. Black declined the double. White reaches 1 of 15."
        )
        matchScore().assertTextEquals("Match to 15 · White 1 · Black 0")

        board.relaunch()
        board.awaitText("White wins 1 point")
        matchScore().assertTextEquals("Match to 15 · White 1 · Black 0")
    }

    @Test
    fun c10_halfPointsShowAsHalf_andAreSpokenAndAHalf() {
        board.launch()
        board.awaitText("White to move")

        board.tapText("Agree draw")
        board.confirm()

        board.awaitText("Draw: ½ point each")
        matchScore().assertTextEquals("Match to 15 · White ½ · Black ½")
        assertSpoken(
            matchScore(),
            "Match to 15 points. White half a point, Black half a point."
        )

        board.save("playing", white = 9, black = 3)
        board.relaunch()
        board.awaitText("White to move")
        matchScore().assertTextEquals("Match to 15 · White 4½ · Black 1½")
        assertSpoken(
            matchScore(),
            "Match to 15 points. White 4 and a half points, Black 1 and a half points."
        )
    }

    @Test
    fun c11_aFinishedGameBelow15OffersNextGame_whichStartsAtOnceAndKeepsTheMatchScore() {
        board.save("playing", stake = "4", nextDoubler = "Black", white = 6, black = 10)
        board.launch()
        board.awaitText("White to move")

        board.tapText("Resign")
        board.confirm()
        board.awaitStatus(
            "Game over. Black wins 4 points. White resigned. Black reaches 9 of 15."
        )
        matchScore().assertTextEquals("Match to 15 · White 3 · Black 9")
        listOf("Resign", "Agree draw", "Offer double").forEach {
            rule.onNodeWithText(it).assertDoesNotExist()
        }
        rule.onNodeWithText("New match").assertExists()
        rule.onNodeWithText("More").assertExists()

        nextGame()

        board.awaitText("White to move")
        rule.onNodeWithText("Replace this match?").assertDoesNotExist()
        assertBottomLeft("a1", topRight = "h8")
        board.assertSquare("e2", "e2, White pawn")
        board.assertSquare("e4", "e4, Empty")
        cube().assertContentDescriptionEquals("Doubling cube at 1, free.")
        matchScore().assertTextEquals("Match to 15 · White 3 · Black 9")
        rule.onNodeWithText("Next game").assertDoesNotExist()
        board.relaunch()
        board.awaitText("White to move")
        matchScore().assertTextEquals("Match to 15 · White 3 · Black 9")
    }

    @Test
    fun c12_aGameTaking15ShowsTheMatchResult_andOnlyNewMatch_whichStartsAtOnce() {
        board.save("playing", AFTER_E4, stake = "2", nextDoubler = "White", white = 26, black = 10)
        board.launch()
        board.awaitText("Black to move")

        board.tapText("Resign")
        board.confirm()

        board.awaitStatus("Game over. White wins the match. Black resigned. White reaches 15.")
        matchScore().assertTextEquals("Match to 15 · White 15 · Black 5")
        board.square("e7").assertIsNotEnabled()
        listOf("Next game", "Resign", "Agree draw", "Offer double", "More").forEach {
            rule.onNodeWithText(it).assertDoesNotExist()
        }
        rule.onNodeWithText("Home").assertIsDisplayed()
        board.tapText("Home")
        assertEquals(1, board.homeTaps)
        board.relaunch()
        board.awaitText("White wins the match")

        newMatch()

        board.awaitText("White to move")
        rule.onNodeWithText("Replace this match?").assertDoesNotExist()
        matchScore().assertTextEquals("Match to 15 · White 0 · Black 0")
        cube().assertContentDescriptionEquals("Doubling cube at 1, free.")
        board.assertSquare("e4", "e4, Empty")
    }

    @Test
    fun c12_aSplitDrawPast15IsWonByTheHigherTotal_orDrawnWhenEqual() {
        board.save("playing", stake = "4", nextDoubler = "White", white = 29, black = 28)
        board.launch()
        board.awaitText("White to move")
        board.tapText("Agree draw")
        board.confirm()
        board.awaitText("White wins the match")
        board.awaitStatus(
            "Game over. White wins the match. Draw agreed. White reaches 16 and a half."
        )
        matchScore().assertTextEquals("Match to 15 · White 16½ · Black 16")

        board.save("playing", stake = "2", nextDoubler = "Black", white = 28, black = 28)
        board.relaunch()
        board.awaitText("White to move")
        board.tapText("Agree draw")
        board.confirm()
        board.awaitStatus("Game over. Match drawn, 15 to 15. Draw agreed.")
        rule.onNodeWithText("Next game").assertDoesNotExist()
    }

    @Test
    fun c13_newMatchAsksFirstWhileTheMatchIsUnderWay_andCancelChangesNothing() {
        board.save("playing", white = 8, black = 3)
        board.launch()
        board.awaitText("White to move")
        board.tap("e2", "e4")
        board.awaitText("Black to move")

        board.newMatchFromMore()
        rule.onNodeWithText("Replace this match?").assertIsDisplayed()
        rule.onNodeWithText(
            "This match ends without a winner, and the score of White 4, Black 1½ is cleared."
        ).assertIsDisplayed()
        board.keepPlaying()
        status().assertTextEquals("Black to move")
        board.assertSquare("e4", "e4, White pawn")
        matchScore().assertTextEquals("Match to 15 · White 4 · Black 1½")

        board.newMatchFromMore()
        board.confirm()
        board.awaitText("White to move")
        board.assertSquare("e4", "e4, Empty")
        matchScore().assertTextEquals("Match to 15 · White 0 · Black 0")
        board.relaunch()
        board.awaitText("White to move")
        matchScore().assertTextEquals("Match to 15 · White 0 · Black 0")
    }

    @Test
    fun c13_newMatchAsksFirstAfterAGameBelow15_andIsNotOfferedDuringADoubleResponse() {
        board.save("playing", white = 8, black = 3)
        board.launch()
        board.awaitText("White to move")
        board.tapText("Resign")
        board.confirm()
        board.awaitText("Black wins 1 point")

        newMatch()
        rule.onNodeWithText("Replace this match?").assertIsDisplayed()
        board.keepPlaying()
        matchScore().assertTextEquals("Match to 15 · White 4 · Black 2½")

        nextGame()
        board.awaitText("White to move")
        offer()
        board.awaitText("White doubles to 2.")
        listOf("New match", "Next game", "More").forEach {
            rule.onNodeWithText(it).assertDoesNotExist()
        }
    }

    @Test
    fun c14_theDeclineTextNamesTheMatchWhenDecliningWouldTakeTheOffererTo15() {
        board.save("playing", stake = "4", nextDoubler = "White", white = 22, black = 0)
        board.launch()
        board.awaitText("White to move")

        offer()

        board.awaitText("White doubles to 8.")
        rule.onNodeWithText("White wins 4 points and the match").assertIsDisplayed()
        rule.onNodeWithText("Play for 8 points").assertIsDisplayed()

        board.save("playing", stake = "4", nextDoubler = "White", white = 20, black = 0)
        board.relaunch()
        board.awaitText("White to move")
        offer()
        board.awaitText("White doubles to 8.")
        rule.onNodeWithText("White wins 4 points").assertIsDisplayed()
    }

    @Test
    fun c14_decliningWhenItWouldReach15EndsTheMatch() {
        board.save("playing", AFTER_E4, stake = "2", nextDoubler = "Black", white = 0, black = 26)
        board.launch()
        board.awaitText("Black to move")
        offer()
        board.awaitText("Black doubles to 4.")
        rule.onNodeWithText("Black wins 2 points and the match").assertIsDisplayed()

        board.tapText("Decline")

        board.awaitStatus(
            "Game over. Black wins the match. White declined the double. Black reaches 15."
        )
        matchScore().assertTextEquals("Match to 15 · White 0 · Black 15")
    }

    @Test
    fun c15_savesFromBeforeMatchesOpenAsTheFirstGameOfAMatch() {
        board.gameFile.writeText("cute-game 2\n$AFTER_E4\nplaying\n2\nWhite\nanswered\n")
        board.launch()
        board.awaitText("Black to move")
        matchScore().assertTextEquals("Match to 15 · White 0 · Black 0")

        board.gameFile.writeText("cute-game 2\n$AFTER_E4\nWhite Checkmate\n4\nBlack\nanswered\n")
        board.relaunch()
        board.awaitText("White wins 4 points")
        matchScore().assertTextEquals("Match to 15 · White 4 · Black 0")
        rule.onNodeWithText("Next game").assertExists()

        board.gameFile.writeText("cute-game 1\n$AFTER_E4\nWhite Resignation\n")
        board.relaunch()
        board.awaitStatus("Game over. White wins. Black resigned.")
        status().assertTextEquals("White wins")
        matchScore().assertTextEquals("Match to 15 · White 0 · Black 0")
        rule.onNodeWithText("Next game").assertExists()

        board.gameFile.writeText(
            "cute-game 2\n$AFTER_E4\nBlack DoubleDeclined\n16\nWhite\nanswered\n"
        )
        board.relaunch()
        board.awaitStatus(
            "Game over. Black wins the match. White declined the double. Black reaches 16."
        )
        matchScore().assertTextEquals("Match to 15 · White 0 · Black 16")
        rule.onNodeWithText("Next game").assertDoesNotExist()
        rule.onNodeWithText("New match").assertExists()
    }

    @Test
    fun c5_anEndingThatCantBeSavedKeepsTheGameAndMatchScore_andRetrySavesBoth() {
        board.save("playing", stake = "2", nextDoubler = "Black", white = 8, black = 26)
        board.launch()
        board.awaitText("White to move")
        board.folder.setWritable(false)

        board.tapText("Resign")
        board.confirm()

        board.awaitText("Change not saved.")
        board.assertSquare("e2", "e2, White pawn")
        matchScore().assertTextEquals("Match to 15 · White 4 · Black 13")
        board.folder.setWritable(true)
        board.tapText("Retry")
        board.awaitText("Black wins the match")
        matchScore().assertTextEquals("Match to 15 · White 4 · Black 15")
        board.relaunch()
        board.awaitText("Black wins the match")
    }

    /** Writes a version-3 save of a match, with White's and Black's totals in half points. */
    private fun BoardHarness.save(
        result: String,
        fen: String = OPENING,
        stake: String = "1",
        nextDoubler: String = "Either",
        white: Int,
        black: Int
    ) = gameFile.writeText(
        "cute-game 3\n$fen\n$result\n$stake\n$nextDoubler\nanswered\n$white\n$black\n"
    )

    private fun offer() {
        rule.onNodeWithText("Offer double").performScrollTo()
        board.tapText("Offer double")
    }

    private fun nextGame() {
        rule.onNodeWithText("Next game").performScrollTo()
        board.tapText("Next game")
    }

    private fun newMatch() {
        rule.onNodeWithText("New match").performScrollTo()
        board.tapText("New match")
    }

    private fun assertSpoken(node: SemanticsNodeInteraction, spoken: String) {
        node.assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(spoken))
        )
    }

    private fun status() = board.status()

    private fun matchScore() = rule.onNodeWithTag("matchScore")

    private fun cube() = rule.onNodeWithTag("cube")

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
