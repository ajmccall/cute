package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.atomic.AtomicReference
import md.alasdair.cute.CuteNavigation
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.onlinegame.data.OnlinePlayerRepository
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Online play → board → Play again → fresh target choice flow over the real screens and
 * native navigation, with the service contract's own snapshots (online-game#C48, C59, C61).
 */
@RunWith(AndroidJUnit4::class)
class OnlineTargetFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)

    @Before fun enableAccessibilityChecks() = board.enableAccessibilityChecks()

    @After fun cleanup() = board.cleanUp()

    private fun fixtureResponse(name: String): JSONObject = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open("$name.json")
            .bufferedReader().use { it.readText() }
    ).getJSONObject("response")

    private fun await(text: String) = rule.waitUntil(10_000) {
        rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun screen(repository: OnlinePlayerRepository) {
        rule.setContent {
            CuteTheme {
                CuteNavigation(
                    local = {},
                    online = { resume, chooseName, up ->
                        val entry = remember { OnlineEntryViewModel(repository) }
                        OnlineEntryRoute(resume, chooseName, entry, up)
                    },
                    name = {},
                    game = { backToEntry, _ ->
                        val destination = remember { OnlineGameSeatViewModel(repository) }
                        val state by destination.uiState.collectAsStateWithLifecycle()
                        val matchId = (state as? OnlineEntryState.Ready)?.matchId
                        if (matchId != null) {
                            val model =
                                remember(matchId) { OnlineGameViewModel(matchId, repository) }
                            OnlineGameScreen(
                                model,
                                onHome = {},
                                onCancel = destination::cancelWaiting,
                                onPlayAgain = backToEntry
                            )
                        } else {
                            OnlineEntryScreen(
                                state = state,
                                onSignIn = { destination.signIn() },
                                onResume = destination::retry,
                                onRetry = destination::retry,
                                onJoin = destination::matchmake,
                                onSelectTarget = destination::selectTarget,
                                onSignOut = destination::signOut
                            )
                        }
                    }
                )
            }
        }
    }

    @Test
    fun playAgainReturnsToAFresh15PointChoiceWithoutJoiningAndResumeIgnoresTheSelection() {
        val matchOver = fixtureResponse("lookup-match-over").also { response ->
            response.getJSONObject("game").getJSONObject("match").put("target", 3)
        }
        val waitingAtSeven = fixtureResponse("join-seven-waiting").also { response ->
            response.getJSONObject("game").put("id", "new-game")
                .put("seat", "white")
                .put("state", "waiting")
                .getJSONObject("names").put("white", "Ada").put("black", JSONObject.NULL)
        }
        val lookup = AtomicReference(matchOver)
        val joinBodies = mutableListOf<JSONObject>()
        val transport = ServiceTransport { method, url, _, body ->
            when {
                method == "GET" && url.endsWith("/v1/me/game") ->
                    HttpResponse(200, lookup.get().toString())
                method == "POST" && url.endsWith("/v1/me/joins") -> {
                    joinBodies += JSONObject(body!!)
                    lookup.set(waitingAtSeven)
                    HttpResponse(200, waitingAtSeven.toString())
                }
                else -> HttpResponse(500, "{}")
            }
        }
        val repository = onlinePlayerRepository(transport = transport)
        screen(repository)
        rule.onNodeWithText("Online play").performClick()

        await("Resume online match")
        rule.onNodeWithText("15 points").assertIsSelected()
        rule.onNodeWithText("Play").assertExists()
        assertTrue("the entry sends no join on its own", joinBodies.isEmpty())

        // Resume opens the finished match, ignoring the selection, without joining.
        rule.onNodeWithText("7 points").performClick()
        rule.onNodeWithText("Resume online match").performClick()
        await("Play again")
        rule.onNodeWithTag("title").assertTextEquals("Match to 3")
            .assertContentDescriptionEquals("Match to 3 points")
        assertTrue(joinBodies.isEmpty())

        // Play again returns to target choice with 15 selected and no join submitted.
        rule.onNodeWithText("Play again").performScrollTo().performClick()
        await("Resume online match")
        rule.onNodeWithText("15 points").assertIsSelected()
        rule.onNodeWithText("7 points").assertIsNotSelected()
        rule.onNodeWithText("Play").assertExists()
        assertTrue(joinBodies.isEmpty())

        // Choosing 7 and Play submits target 7 and opens the confirmed waiting screen at 7.
        rule.onNodeWithText("7 points").performClick()
        rule.onNodeWithText("Play").performClick()
        await("Waiting for an opponent")

        assertEquals(1, joinBodies.size)
        assertEquals(7, joinBodies.single().getInt("target"))
        rule.onNodeWithTag("title").assertTextEquals("Match to 7")
            .assertContentDescriptionEquals("Match to 7 points")
        rule.onNodeWithText("We’ll keep looking for up to 24 hours, even if you leave.")
            .assertExists()
        rule.onAllNodes(hasText("White", substring = true)).assertCountEquals(0)
        rule.onAllNodes(hasText("Black", substring = true)).assertCountEquals(0)
        rule.onNodeWithTag("board").assertDoesNotExist()
    }
}
