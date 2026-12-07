package md.alasdair.cute

import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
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

    private fun launch() {
        board.enableAccessibilityChecks()
        rule.setContent {
            CuteTheme {
                CuteNavigation(
                    local = {
                        BoardRoute(
                            remember {
                                LocalGameViewModel(
                                    FileGameRepository(board.gameFile, Dispatchers.IO)
                                )
                            }
                        )
                    },
                    online = { resume, up ->
                        OnlineEntryScreen(OnlineEntryState.NoSeat, resume, {}, onUp = up)
                    },
                    game = {}
                )
            }
        }
    }

    private fun choose(text: String) {
        val node = rule.onNodeWithText(text)
        if (text != "Up") node.performScrollTo()
        node.performClick()
    }

    private fun nativeBack() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val config = Configurator.getInstance()
        val previousTimeout = config.waitForIdleTimeout
        config.setWaitForIdleTimeout(0)
        try {
            device.swipe(
                1,
                device.displayHeight / 2,
                device.displayWidth * 3 / 4,
                device.displayHeight / 2,
                60
            )
        } finally {
            config.setWaitForIdleTimeout(previousTimeout)
        }
        board.awaitText("Pass-and-play")
    }

    private fun visitOtherMode() {
        choose("Online play")
        rule.onNodeWithText("Join game").assertExists()
        nativeBack()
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
        choose("Up")
        visitOtherMode()
        board.awaitText("Black to move")
        board.assertSquare("e4", "e4, White pawn")
        board.assertSquare("e2", "e2, Empty")
        rule.onNodeWithTag("matchScore").assertTextEquals(
            "White 3 points · Black 5 points · first to 15 points"
        )
        rule.onNodeWithText("Stake: 1 point").assertExists()
        rule.onNodeWithTag("captures-White")
            .assertContentDescriptionEquals("Captured by White: 1 pawn")
        rule.onNodeWithTag("captures-Black")
            .assertContentDescriptionEquals("Captured by Black: 1 queen")
        rule.onNodeWithText("Automatic doubles").performScrollTo().assertIsOn()
    }

    @Test fun bothAutomaticAnswerStepsSurviveHomeWithoutRevealingFirstAnswer() {
        board.seed("4k3/8/8/8/8/8/4P3/4K2R w K - 0 1")
        board.folder.resolve("automatic-doubles.txt").writeText("true")
        launch()
        choose("Pass-and-play")
        board.awaitText("White to move")
        board.tap("e2", "e4")
        board.awaitText("White, continue at 2 points?")
        choose("Up")
        visitOtherMode()
        board.awaitText("White, continue at 2 points?")
        board.assertSquare("e4", "e4, White pawn")
        choose("Stop")
        board.awaitText("Black, continue at 2 points?")
        nativeBack()
        visitOtherMode()
        board.awaitText("Black, continue at 2 points?")
        rule.onNodeWithText("White stopped", substring = true).assertDoesNotExist()
        rule.onNodeWithText("White continued", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Continue").assertExists()
        rule.onNodeWithText("Stop").assertExists()
        choose("Continue")
        board.awaitText("Black wins · Opponent stopped at automatic double")
        rule.onNodeWithTag("matchScore").assertTextEquals(
            "White 0 points · Black 1 point · first to 15 points"
        )
    }

    @Test fun voluntaryOfferSurvivesHomeAndOtherModeUnanswered() {
        launch()
        choose("Pass-and-play")
        board.awaitText("White to move")
        choose("Offer double")
        board.awaitText("Black, answer the double")
        nativeBack()
        visitOtherMode()
        board.awaitText("Black, answer the double")
        rule.onNodeWithText("Stake: 1 point").assertExists()
        rule.onNodeWithTag("square-e2").assertContentDescriptionEquals("e2, White pawn")
        rule.onNodeWithText("Take").assertExists()
        rule.onNodeWithText("Decline").assertExists()
        rule.onNodeWithTag("matchScore").assertTextEquals(
            "White 0 points · Black 0 points · first to 15 points"
        )
    }

    @Test fun unreadableSaveStillFailsSafelyAfterHomeRoundTrip() {
        board.gameFile.writeText("not a saved match")
        launch()
        choose("Pass-and-play")
        board.awaitText("Couldn’t open the saved game.")
        rule.onNodeWithTag("square-e2").assertDoesNotExist()
        choose("Up")
        visitOtherMode()
        board.awaitText("Couldn’t open the saved game.")
        rule.onNodeWithTag("square-e2").assertDoesNotExist()
        rule.onNodeWithText("Retry").assertExists()
    }
}
