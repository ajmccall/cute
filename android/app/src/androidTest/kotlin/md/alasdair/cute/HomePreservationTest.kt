package md.alasdair.cute

import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.localgame.BoardRoute
import md.alasdair.cute.localgame.LocalGameViewModel
import md.alasdair.cute.localgame.data.FileGameRepository
import md.alasdair.cute.onlinegame.OnlineEntryScreen
import md.alasdair.cute.onlinegame.OnlineEntryState
import md.alasdair.cute.ui.theme.CuteTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomePreservationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)

    @After fun cleanUp() = board.cleanUp()

    /** The app's one repository, as Hilt keeps it, for the whole of each test. */
    private val repository by lazy { FileGameRepository(board.gameFile, Dispatchers.IO) }

    private fun launch() {
        board.enableAccessibilityChecks()
        rule.setContent {
            CuteTheme {
                CuteNavigation(
                    local = {
                        BoardRoute(
                            viewModel = remember { LocalGameViewModel(repository) },
                            onHome = {}
                        )
                    },
                    online = { _, _, up ->
                        OnlineEntryScreen(OnlineEntryState.SignedOut(), onUp = up)
                    },
                    name = {},
                    game = { _, _, _ -> }
                )
            }
        }
    }

    private fun choose(text: String) {
        rule.onNodeWithText(text).performScrollTo().performClick()
    }

    /** The system's edge-swipe Back, the gesture itself, from the board to Home. */
    private fun nativeBack() {
        nativeBackGesture()
        board.awaitText("Pass-and-play")
    }

    /** Back through the activity's dispatcher, where the gesture isn't what's under test. */
    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        board.awaitText("Pass-and-play")
    }

    private fun visitOtherMode() {
        choose("Online play")
        board.awaitText("Sign in with Google")
        back()
        choose("Pass-and-play")
    }

    @Test fun committedMoveScoreCapturesAndSettingSurviveBothModes() {
        board.saveWithCaptures(
            "rnbqkbnr/1ppppppp/8/8/8/8/PPPPPPPP/RNB1KBNR w KQkq - 0 1",
            "p",
            "q",
            whiteHalves = 6,
            blackHalves = 10
        )
        board.folder.resolve("automatic-doubles.txt").writeText("true")
        launch()
        choose("Pass-and-play")
        board.awaitText("White to move")
        board.tap("e2", "e4")
        board.awaitText("Black to move")
        rule.onNodeWithContentDescription("Navigate up").performClick()
        visitOtherMode()
        board.awaitText("Black to move")
        board.assertSquare("e4", "e4, White pawn")
        board.assertSquare("e2", "e2, Empty")
        rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 3 · Black 5")
        rule.onNodeWithContentDescription("Doubling cube at 1, free.").assertExists()
        rule.onNodeWithTag("captures-White")
            .assertContentDescriptionEquals("Captured by White: 1 pawn")
        rule.onNodeWithTag("captures-Black")
            .assertContentDescriptionEquals("Captured by Black: 1 queen")
        board.openMore()
        board.automaticDoubles().assertIsOn()
    }

    @Test fun bothAutomaticAnswerStepsSurviveHomeWithoutRevealingFirstAnswer() {
        board.seed("4k3/8/8/8/8/8/4P3/4K2R w K - 0 1")
        board.folder.resolve("automatic-doubles.txt").writeText("true")
        launch()
        choose("Pass-and-play")
        board.awaitText("White to move")
        board.tap("e2", "e4")
        board.awaitStatus(prompt("White"))
        rule.onNodeWithContentDescription("Navigate up").performClick()
        visitOtherMode()
        board.awaitStatus(prompt("White"))
        board.assertSquare("e4", "e4, White pawn")
        choose("Stop")
        board.awaitStatus(prompt("Black"))
        nativeBack()
        visitOtherMode()
        board.awaitStatus(prompt("Black"))
        rule.onNodeWithText("White stopped", substring = true).assertDoesNotExist()
        rule.onNodeWithText("White continued", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Continue").assertExists()
        rule.onNodeWithText("Stop").assertExists()
        choose("Continue")
        board.awaitText("Black wins 1 point")
        rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 0 · Black 1")
    }

    /** The automatic double prompt as [responder] hears it, at a stake of 1. */
    private fun prompt(responder: String) = "$responder, choose privately. Automatic double. " +
        "If only one of you continues, they win 1 point. " +
        "Continue: both continue: play for 2 points. " +
        "Stop: both stop: draw, half a point each."

    @Test fun voluntaryOfferSurvivesHomeAndOtherModeUnanswered() {
        launch()
        choose("Pass-and-play")
        board.awaitText("White to move")
        board.offer()
        board.awaitText("White doubles to 2.")
        rule.onNodeWithContentDescription("Navigate up").performClick()
        visitOtherMode()
        board.awaitText("White doubles to 2.")
        rule.onNodeWithContentDescription(
            "Doubling cube at 2, in the middle of the board, offered."
        ).assertExists()
        rule.onNodeWithTag("square-e2").assertContentDescriptionEquals("e2, White pawn")
        rule.onNodeWithText("Take").assertExists()
        rule.onNodeWithText("Decline").assertExists()
        rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 0 · Black 0")
    }

    /** "{taker} took {stake}" stays under the turn through Home and back, until the next move. */
    @Test fun tookCaptionSurvivesHomeUntilTheNextMove() {
        launch()
        choose("Pass-and-play")
        board.awaitText("White to move")
        board.offer()
        board.awaitText("White doubles to 2.")
        choose("Take")
        board.awaitStatus("White to move. Black took 2.")

        rule.onNodeWithContentDescription("Navigate up").performClick()
        visitOtherMode()
        board.awaitStatus("White to move. Black took 2.")

        board.tap("e2", "e4")
        board.awaitStatus("Black to move.")
        rule.onNodeWithContentDescription("Navigate up").performClick()
        choose("Pass-and-play")
        board.awaitStatus("Black to move.")
    }

    @Test fun unreadableSaveStillFailsSafelyAfterHomeRoundTrip() {
        board.gameFile.writeText("not a saved match")
        launch()
        choose("Pass-and-play")
        board.awaitText("Couldn’t open the saved game.")
        rule.onNodeWithTag("square-e2").assertDoesNotExist()
        rule.onNodeWithContentDescription("Navigate up").performClick()
        visitOtherMode()
        board.awaitText("Couldn’t open the saved game.")
        rule.onNodeWithTag("square-e2").assertDoesNotExist()
        rule.onNodeWithText("Retry").assertExists()
    }
}
