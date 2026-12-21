package md.alasdair.cute

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.localgame.BoardRoute
import md.alasdair.cute.localgame.LocalGameViewModel
import md.alasdair.cute.localgame.data.FileGameRepository
import md.alasdair.cute.onlinegame.HttpResponse
import md.alasdair.cute.onlinegame.OnlineGameScreen
import md.alasdair.cute.onlinegame.OnlineGameViewModel
import md.alasdair.cute.onlinegame.ServiceTransport
import md.alasdair.cute.onlinegame.onlineGameViewModel
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The game screens' titles in the top app bar (design: NavBar, 2.1, 6.1 and 8.2): Pass-and-play
 * on the local board, and the match's target, Match to 15, on the online board
 * (online-game#C42), each read as the screen's heading.
 */
@RunWith(AndroidJUnit4::class)
class GameScreenTitleTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)

    @After fun cleanUp() = board.cleanUp()

    @Test
    fun thePassAndPlayBoardIsTitledPassAndPlay() {
        rule.setContent {
            CuteTheme {
                DestinationWithUp(
                    onUp = {},
                    content = {
                        BoardRoute(
                            onHome = {},
                            viewModel = remember {
                                LocalGameViewModel(
                                    FileGameRepository(board.gameFile, Dispatchers.IO)
                                )
                            }
                        )
                    }
                )
            }
        }
        board.awaitStatus("White to move.")

        title().assertTextEquals("Pass-and-play").assertIsDisplayed().assert(isHeading())
    }

    @Test
    fun theOnlineBoardIsTitledWithTheMatchsTarget() {
        fun boardAt(target: Int): OnlineGameViewModel {
            val game = JSONObject(
                InstrumentationRegistry.getInstrumentation().context.assets
                    .open("lookup-playing.json").bufferedReader().use { it.readText() }
            ).getJSONObject("response")
            game.getJSONObject("game").getJSONObject("match").put("target", target)
            val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, game.toString()) }
            return onlineGameViewModel(transport = transport)
        }
        val boards = listOf(15, 7, 3, 1).associateWith(::boardAt)
        var target by mutableStateOf(15)
        rule.setContent {
            CuteTheme {
                key(target) {
                    DestinationWithUp(
                        onUp = {},
                        content = { OnlineGameScreen(boards.getValue(target), onHome = {}) }
                    )
                }
            }
        }
        for (points in listOf(15, 7, 3, 1)) {
            rule.runOnIdle { target = points }
            board.awaitStatus("Your move.")
            val spoken = if (points == 1) "1 point" else "$points points"
            title().assertTextEquals("Match to $points").assertIsDisplayed().assert(isHeading())
                .assertContentDescriptionEquals("Match to $spoken")
        }
    }

    private fun title() = rule.onNodeWithTag("title")

    private fun isHeading() = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
}
