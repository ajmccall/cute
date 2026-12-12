package md.alasdair.cute.onlinegame

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import md.alasdair.cute.CuteNavigation
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.localgame.BoardRoute
import md.alasdair.cute.localgame.LocalGameViewModel
import md.alasdair.cute.localgame.data.FileGameRepository
import md.alasdair.cute.nativeBackGesture
import md.alasdair.cute.onlinegame.data.OnlineStoreModule
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Production screens and native navigation over disposable save/request fixtures. */
@RunWith(AndroidJUnit4::class)
class HomeOnlinePreservationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "home-online-${UUID.randomUUID()}"
    private val store = PreferencesOnlineSeatStore(
        target.getSharedPreferences(name, Context.MODE_PRIVATE),
        target.dataDir.resolve("shared_prefs/$name.xml")
    )
    private val pendingJoins = SecurePendingJoinStore(
        board.folder.resolve("pending-join"),
        OnlineStoreModule.PENDING_JOIN_KEY
    )
    private val offline = AtomicBoolean(false)
    private val response = AtomicReference(fixture("preassigned-seat.json"))

    /** The fixture game's service. A Pending join's own address is never reached. */
    private val repository = onlineSeatRepository(
        store,
        pendingJoins,
        ServiceTransport { _, url, _, _ ->
            if (offline.get() || !url.startsWith("https://example.test/")) {
                throw IOException("fixture disconnected")
            }
            HttpResponse(200, response.get())
        }
    )

    @After fun cleanup() {
        target.deleteSharedPreferences(name)
        board.cleanUp()
    }

    private fun fixture(name: String): String = automatic(name).toString()

    private fun automatic(name: String = "automatic-triggered.json") = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open(name)
            .bufferedReader().use { it.readText() }
    ).getJSONObject("response")

    private fun launch(pending: MoveAction? = null, pendingJoin: Boolean = false) {
        board.enableAccessibilityChecks()
        board.saveWithCaptures(
            "4k3/8/8/8/4P3/8/8/4K2R b K - 0 1",
            "p",
            "none",
            6,
            10
        )
        if (pendingJoin) {
            pendingJoins.save(PendingJoin("https://127.0.0.1:9", "fixture", "candidate"))
        } else {
            store.save(OnlineSeat("https://example.test", "game-example", "seat", pending))
        }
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
                        val entry = remember { OnlineEntryViewModel(repository) }
                        OnlineEntryRoute(resume, entry, up)
                    },
                    game = {
                        val model = remember {
                            OnlineGameViewModel(requireNotNull(store.load()).gameId, repository)
                        }
                        OnlineGameScreen(model)
                    }
                )
            }
        }
    }

    private fun await(text: String) {
        rule.waitUntil(10_000) {
            rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openGame() {
        rule.onNodeWithText("Online play").performClick()
        await("Resume online game")
        rule.onNodeWithText("Resume online game").performClick()
    }

    private fun back() {
        nativeBackGesture()
        rule.waitForIdle()
    }

    private fun homeViaEntry() {
        rule.onNodeWithText("Up").assertDoesNotExist()
        rule.onNodeWithContentDescription("Navigate up").performClick()
        await("Resume online game")
        rule.onNodeWithText("Pass-and-play").assertDoesNotExist()
        rule.onNodeWithContentDescription("Navigate up").performClick()
        rule.onNodeWithText("Pass-and-play").assertExists()
    }

    private fun visitLocal() {
        rule.onNodeWithText("Pass-and-play").performClick()
        await("Black to move")
        rule.onNodeWithText("White 3 points · Black 5 points · first to 15 points").assertExists()
        rule.onNodeWithTag("square-e4").assertContentDescriptionEquals("e4, White pawn")
        rule.onNodeWithContentDescription("Navigate up").performClick()
    }

    private fun roundTrip(expected: String) {
        launch()
        openGame()
        await(expected)
        homeViaEntry()
        visitLocal()
        openGame()
        await(expected)
        rule.onNodeWithText("New match").assertDoesNotExist()
    }

    @Test fun waitingSeatSurvivesHomeAndLocalPlay() {
        val json = JSONObject(response.get())
        json.getJSONObject("game").put("state", "waiting").put("fen", JSONObject.NULL)
        response.set(json.toString())
        roundTrip("Waiting for an opponent")
    }

    @Test fun liveSeatSurvivesHomeAndForegroundRefresh() {
        roundTrip("White to move")
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        response.set(fixture("move-accepted.json"))
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        await("Black to move")
        rule.onNodeWithTag("square-e4").assertContentDescriptionEquals("e4, White pawn")
        rule.onNodeWithText("Pass-and-play").assertDoesNotExist()
    }

    @Test fun finalBoardSurvivesHomeWithoutNewGameOrAwardChanges() {
        val json = JSONObject(response.get())
        json.getJSONObject("game").put("state", "finished").put(
            "result",
            JSONObject().put("winner", "white").put("reason", "doubleDeclined")
                .put("awardHalfPoints", JSONObject().put("white", 2).put("black", 0))
        )
        response.set(json.toString())
        roundTrip("White wins · Double declined")
        rule.onNodeWithText("White earns 1 point.").assertExists()
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
    }

    @Test fun pendingDoubleSurvivesUpAndBackWithoutAnswering() {
        val json = JSONObject(response.get()).put("seat", "black")
        json.getJSONObject("game").put("state", "awaitingDouble").put(
            "pendingDouble",
            JSONObject().put("offerer", "white").put("responder", "black")
        )
        response.set(json.toString())
        roundTrip("Black, answer the double")
        rule.onNodeWithText("Take").assertExists()
        rule.onNodeWithText("Decline").assertExists()
        rule.onNodeWithText("Stake: 1 point").assertExists()
    }

    @Test fun unresolvedActionSurvivesHomeAndChecksOriginalRequestOnReturn() {
        offline.set(true)
        launch(MoveAction(UUID.randomUUID().toString(), 0, "e2", "e4"))
        openGame()
        await("Couldn’t confirm the latest game state.")
        rule.onNodeWithText("Black to move").assertDoesNotExist()
        homeViaEntry()
        visitLocal()
        openGame()
        await("Couldn’t confirm the latest game state.")
        response.set(fixture("move-accepted.json"))
        offline.set(false)
        rule.onNodeWithText("Retry").performScrollTo().performClick()
        await("Black to move")
        rule.onNodeWithTag("square-e4").assertContentDescriptionEquals("e4, White pawn")
    }

    @Test fun disconnectedReturnKeepsSeatAndAllowsRetry() {
        launch()
        openGame()
        await("White to move")
        homeViaEntry()
        offline.set(true)
        openGame()
        await("Couldn’t confirm the latest game state.")
        offline.set(false)
        rule.onNodeWithText("Retry").performScrollTo().performClick()
        await("White to move")
        rule.onNodeWithText("Offer double").assertExists()
    }

    @Test fun pendingAutomaticDecisionSurvivesHomeAndLocalPlay() {
        response.set(automatic().toString())
        roundTrip("Automatic double")
        rule.onNodeWithText("Continue for 2 points?").assertExists()
        rule.onNodeWithText("Continue").assertExists()
        rule.onNodeWithText("Stop").assertExists()
        rule.onNodeWithText("Offer double").assertDoesNotExist()
        rule.onNodeWithText("Join game").assertDoesNotExist()
        back()
        await("Resume online game")
        rule.onNodeWithText("Join game").assertDoesNotExist()
    }

    @Test fun theLocalAutomaticDoublesSwitchLeavesTheOnlineDecisionAlone() {
        response.set(automatic().toString())
        launch()
        openGame()
        await("Automatic double")
        homeViaEntry()
        rule.onNodeWithText("Pass-and-play").performClick()
        await("Black to move")
        rule.onNodeWithText("Automatic doubles").performScrollTo().performClick()
        rule.onNodeWithText("Automatic doubles").performScrollTo().assertIsOn()
        rule.onNodeWithContentDescription("Navigate up").performClick()
        openGame()
        await("Automatic double")
        rule.onNodeWithText("Continue").assertExists()
        rule.onNodeWithText("Stake: 1 point").assertExists()
    }

    @Test fun ownConfirmedAnswerSurvivesHomeWithoutRevealingTheOpponent() {
        val answered = automatic()
        answered.getJSONObject("game").put("revision", 12)
        answered.getJSONObject("game").getJSONObject("pendingAutomatic")
            .put("yourAnswer", "stop")
        response.set(answered.toString())

        roundTrip("You chose Stop.")
        rule.onNodeWithText("Waiting for your opponent to answer.").assertExists()
        rule.onNodeWithText("White chose Continue.").assertDoesNotExist()
        rule.onNodeWithText("Continue").assertDoesNotExist()
    }

    @Test fun automaticResolutionSurvivesHomeAndReturn() {
        val resolved = automatic()
        resolved.getJSONObject("game").put("state", "finished").put("revision", 13)
            .put("pendingAutomatic", JSONObject.NULL)
            .put(
                "result",
                JSONObject().put("winner", "white").put("reason", "opponentStopped")
                    .put("awardHalfPoints", JSONObject().put("white", 2).put("black", 0))
            )
            .put(
                "automaticOutcome",
                JSONObject().put("decisionId", "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90")
                    .put("currentStake", 1).put("proposedStake", 2)
                    .put("choices", JSONObject().put("white", "continue").put("black", "stop"))
                    .put("outcome", "whiteContinued")
            )
        response.set(resolved.toString())

        roundTrip("White chose Continue. Black chose Stop.")
        rule.onNodeWithText("White wins · Opponent stopped at automatic double").assertExists()
        rule.onNodeWithText("White earns 1 point.").assertExists()
    }

    @Test fun aDecisionLeftInTheBackgroundPicksUpTheOtherAnswerOnReturn() {
        response.set(automatic().toString())
        launch()
        openGame()
        await("Automatic double")
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        val continued = automatic()
        continued.getJSONObject("game").put("state", "playing").put("stake", 2)
            .put("revision", 13).put("pendingAutomatic", JSONObject.NULL)
            .put(
                "automaticOutcome",
                JSONObject().put("decisionId", "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90")
                    .put("currentStake", 1).put("proposedStake", 2)
                    .put(
                        "choices",
                        JSONObject().put("white", "continue").put("black", "continue")
                    )
                    .put("outcome", "bothContinued")
            )
        response.set(continued.toString())
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        await("White chose Continue. Black chose Continue.")
        rule.onNodeWithText("Play continues for 2 points.").assertExists()
        rule.onNodeWithText("Stake: 2 points").assertExists()
    }

    @Test fun pendingJoinSurvivesHomeWithoutAskingForInviteAgain() {
        launch(pendingJoin = true)
        repeat(2) {
            rule.onNodeWithText("Online play").performClick()
            await("Resume online game")
            rule.onNodeWithText("Resume online game").performClick()
            await("Couldn’t confirm the latest game state.")
            rule.onNodeWithText("Invite").assertDoesNotExist()
            rule.onNodeWithText("Join game").assertDoesNotExist()
            back()
            rule.onNodeWithText("Pass-and-play").assertExists()
            visitLocal()
        }
    }
}
