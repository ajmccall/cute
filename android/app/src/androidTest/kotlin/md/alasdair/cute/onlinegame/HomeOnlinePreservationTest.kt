package md.alasdair.cute.onlinegame

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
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
    private val context = object : ContextWrapper(target) {
        override fun getFilesDir() = board.folder
        override fun getNoBackupFilesDir() = board.folder
    }
    private val offline = AtomicBoolean(false)
    private val response = AtomicReference(fixture("preassigned-seat.json"))
    private val client = OnlineServiceClient(
        "https://example.test",
        ServiceTransport { _, _, _, _ ->
            if (offline.get()) throw IOException("fixture disconnected")
            HttpResponse(200, response.get())
        }
    )

    @After fun cleanup() {
        target.deleteSharedPreferences(name)
        board.cleanUp()
    }

    private fun fixture(name: String): String = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open(name)
            .bufferedReader().use { it.readText() }
    ).getJSONObject("response").toString()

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
            SecurePendingJoinStore(board.folder.resolve("pending-join"), "cute-pending-join")
                .save(PendingJoin("https://127.0.0.1:9", "fixture", "candidate"))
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
                        val entry =
                            remember { OnlineEntryViewModel(context, store, Dispatchers.IO) }
                        OnlineEntryRoute(resume, entry, up)
                    },
                    game = {
                        val model = remember {
                            OnlineGameViewModel(client, requireNotNull(store.load()), store)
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
        rule.waitForIdle()
    }

    private fun homeViaEntry() {
        back()
        await("Resume online game")
        rule.onNodeWithText("Pass-and-play").assertDoesNotExist()
        rule.onNodeWithText("Up").performClick()
        rule.onNodeWithText("Pass-and-play").assertExists()
    }

    private fun visitLocal() {
        rule.onNodeWithText("Pass-and-play").performClick()
        await("Black to move")
        rule.onNodeWithText("White 3 points · Black 5 points · first to 15 points").assertExists()
        rule.onNodeWithTag("square-e4").assertContentDescriptionEquals("e4, White pawn")
        rule.onNodeWithText("Up").performClick()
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
        roundTrip("Waiting for Black")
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

    @Test fun pendingJoinSurvivesHomeWithoutAskingForInviteAgain() {
        launch(pendingJoin = true)
        repeat(2) {
            rule.onNodeWithText("Online play").performClick()
            await("Couldn’t confirm the latest game state.")
            rule.onNodeWithText("Invite").assertDoesNotExist()
            rule.onNodeWithText("Join game").assertDoesNotExist()
            back()
            rule.onNodeWithText("Pass-and-play").assertExists()
            visitLocal()
        }
    }
}
