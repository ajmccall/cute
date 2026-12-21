package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.security.KeyStore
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Production screens and native navigation over disposable save/request fixtures. */
@RunWith(AndroidJUnit4::class)
class HomeOnlinePreservationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val tag = UUID.randomUUID().toString()
    private val folder = target.cacheDir.resolve("home-online-$tag").apply { mkdirs() }
    private val signInAlias = "home-online-sign-in-$tag"
    private val requestAlias = "home-online-request-$tag"
    private val actionAlias = "home-online-action-$tag"
    private val signIns = SecurePlayerSignInStore(
        folder.resolve(OnlineStoreModule.SIGN_IN_FILE),
        signInAlias
    )
    private val requests = SecurePendingRequestStore(
        folder.resolve(OnlineStoreModule.PENDING_REQUEST_FILE),
        requestAlias
    )
    private val actions = SecurePendingActionStore(
        folder.resolve(OnlineStoreModule.PENDING_ACTION_FILE),
        actionAlias
    )
    private val google = FakeGoogleSignIn()
    private val offline = AtomicBoolean(false)
    private val response = AtomicReference(fixtureResponse("lookup-playing.json"))
    private val joinResponse = fixtureResponse("join-waiting.json")
    private var transport = defaultTransport()
    private val repository by lazy {
        onlinePlayerRepository(
            signIns,
            requests,
            actions,
            ServiceTransport { method, url, credential, body ->
                transport.request(method, url, credential, body)
            },
            TestAddress,
            google
        )
    }

    @After fun cleanup() {
        folder.deleteRecursively()
        for (alias in listOf(signInAlias, requestAlias, actionAlias)) {
            KeyStore.getInstance("AndroidKeyStore").apply {
                load(null)
                deleteEntry(alias)
            }
        }
        board.cleanUp()
    }

    private fun defaultTransport() = ServiceTransport { method, url, _, _ ->
        if (offline.get()) throw IOException("fixture disconnected")
        if (method == "POST" && url.endsWith("/v1/me/joins")) {
            response.set(joinResponse)
            HttpResponse(200, joinResponse.toString())
        } else {
            HttpResponse(200, response.get().toString())
        }
    }

    private fun fixtureResponse(name: String): JSONObject = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open(name)
            .bufferedReader().use { it.readText() }
    ).getJSONObject("response")

    private fun launch(pendingAction: OnlineAction? = null, pendingJoin: Boolean = false) {
        board.enableAccessibilityChecks()
        board.saveWithCaptures(
            "4k3/8/8/8/4P3/8/8/4K2R b K - 0 1",
            "p",
            "none",
            6,
            10
        )
        signIns.save(signedInPlayer())
        if (pendingJoin) {
            requests.save(
                PendingRequest(
                    TEST_PLAYER_KEY,
                    "https://example.test",
                    PendingRequestKind.Join,
                    "00000000-0000-4000-8000-000000000001",
                    OnlineTarget.Fifteen
                )
            )
        }
        if (pendingAction != null) {
            actions.save(SavedPendingAction(TEST_PLAYER_KEY, pendingAction))
        }
        rule.setContent {
            CuteTheme {
                CuteNavigation(
                    local = {
                        BoardRoute(
                            viewModel = remember {
                                LocalGameViewModel(
                                    FileGameRepository(board.gameFile, Dispatchers.IO)
                                )
                            },
                            onHome = {}
                        )
                    },
                    online = { resume, chooseName, up ->
                        val entry = remember { OnlineEntryViewModel(repository) }
                        OnlineEntryRoute(resume, chooseName, entry, up)
                    },
                    name = { done ->
                        val model = remember { OnlineNameViewModel(repository) }
                        OnlineNameRoute(done, model)
                    },
                    game = { _, _ ->
                        val destination = remember { OnlineGameSeatViewModel(repository) }
                        val state by destination.uiState.collectAsStateWithLifecycle()
                        val matchId = (state as? OnlineEntryState.Ready)?.matchId
                        if (matchId != null) {
                            val model =
                                remember(matchId) { OnlineGameViewModel(matchId, repository) }
                            OnlineGameScreen(
                                model,
                                onCancel = destination::cancelWaiting,
                                onPlayAgain = {},
                                onHome = {}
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

    private fun await(text: String) {
        rule.waitUntil(10_000) {
            rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openGame() {
        rule.onNodeWithText("Online play").performClick()
        await("Resume online match")
        rule.onNodeWithText("Resume online match").performClick()
    }

    private fun back() {
        nativeBackGesture()
        rule.waitForIdle()
    }

    private fun homeViaEntry() {
        rule.onNodeWithText("Up").assertDoesNotExist()
        rule.onNodeWithContentDescription("Navigate up").performClick()
        await("Resume online match")
        rule.onNodeWithText("Pass-and-play").assertDoesNotExist()
        rule.onNodeWithContentDescription("Navigate up").performClick()
        rule.onNodeWithText("Pass-and-play").assertExists()
    }

    private fun visitLocal() {
        rule.onNodeWithText("Pass-and-play").performClick()
        await("Black to move")
        rule.onNodeWithTag("matchScore").assertTextEquals("Match to 15 · White 3 · Black 5")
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
        response.set(fixtureResponse("lookup-waiting.json"))
        roundTrip("Waiting for an opponent")
        rule.onNodeWithText("We’ll keep looking for up to 24 hours, even if you leave.")
            .assertExists()
        rule.onNodeWithTag("title").assertTextEquals("Match to 15")
        rule.onNodeWithText("You are White").assertDoesNotExist()
    }

    @Test fun liveSeatSurvivesHomeAndForegroundRefresh() {
        roundTrip("Your move")
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        response.set(fixtureResponse("move-accepted.json"))
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        await("Black to move")
        rule.onNodeWithTag("square-e4").assertContentDescriptionEquals("e4, White pawn")
        rule.onNodeWithText("Pass-and-play").assertDoesNotExist()
    }

    @Test fun finalBoardSurvivesHomeWithoutNewGameOrAwardChanges() {
        val json = fixtureResponse("lookup-playing.json")
        json.getJSONObject("game").put(
            "result",
            JSONObject().put("winner", "white").put("reason", "doubleDeclined")
                .put("awardHalfPoints", JSONObject().put("white", 2).put("black", 0))
        )
        response.set(json.withFirstGameAward())
        roundTrip("You win 1 point")
        rule.onNodeWithTag("status")
            .assertContentDescriptionEquals(
                "Game over. You win 1 point. Black declined your double. " +
                    "Grace not ready, Ada not ready."
            )
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
    }

    /** "{side} took {stake}" stays under the turn through Home and back, until the next move. */
    @Test fun tookCaptionSurvivesHomeUntilTheNextMove() {
        val offered = fixtureResponse("lookup-playing.json")
        offered.getJSONObject("game").put("state", "awaitingDouble").put("revision", 2).put(
            "pendingDouble",
            JSONObject().put("offerer", "white").put("responder", "black")
        )
        val taken = JSONObject(offered.toString())
        taken.getJSONObject("game").put("state", "playing").put("revision", 3).put("stake", 2)
            .put("nextDoubler", "black").put("pendingDouble", JSONObject.NULL)
        response.set(offered)
        launch()
        openGame()
        board.awaitStatus("Waiting for Black. You doubled to 2.")
        response.set(taken)
        rule.waitUntil(10_000) {
            runCatching { board.status().assertContentDescriptionEquals(TOOK) }.isSuccess
        }

        homeViaEntry()
        visitLocal()
        openGame()
        board.awaitStatus(TOOK)

        val moved = fixtureResponse("move-accepted.json")
        moved.getJSONObject("game").put("revision", 4).put("stake", 2).put("nextDoubler", "black")
        response.set(moved)
        rule.waitUntil(10_000) {
            runCatching { board.status().assertContentDescriptionEquals("Black to move.") }
                .isSuccess
        }
    }

    @Test fun pendingDoubleSurvivesUpAndBackWithoutAnswering() {
        val json = fixtureResponse("lookup-playing.json")
        json.getJSONObject("game").put("seat", "black")
        json.getJSONObject("game").put("state", "awaitingDouble").put(
            "pendingDouble",
            JSONObject().put("offerer", "white").put("responder", "black")
        )
        response.set(json)
        roundTrip("White doubles to 2.")
        rule.onNodeWithText("Take").assertExists()
        rule.onNodeWithText("Decline").assertExists()
        rule.onNodeWithTag("cube").assertContentDescriptionEquals(
            "Doubling cube at 2, in the middle of the board, offered."
        )
    }

    @Test fun unresolvedActionSurvivesHomeAndChecksOriginalRequestOnReturn() {
        val submitted = mutableListOf<String?>()
        transport = ServiceTransport { method, url, _, body ->
            if (offline.get()) throw IOException("offline")
            if (method == "POST" && url.endsWith("/v1/me/game/actions")) {
                submitted += body
                if (submitted.size == 1) throw IOException("reply lost")
                HttpResponse(200, fixtureResponse("lost-reply-retry.json").toString())
            } else {
                HttpResponse(200, response.get().toString())
            }
        }
        launch()
        openGame()
        await("Your move")
        rule.onNodeWithTag("square-e2").performClick()
        rule.onNodeWithTag("square-e4").performClick()
        await("Retry")
        rule.onNodeWithTag("status")
            .assert(hasContentDescription("Last confirmed position", substring = true))
        homeViaEntry()
        visitLocal()
        offline.set(true)
        rule.onNodeWithText("Online play").performClick()
        await("Couldn’t reach the online game service.")
        rule.onNodeWithText("Play").assertDoesNotExist()
        offline.set(false)
        rule.onNodeWithText("Retry").performClick()
        await("Resume online match")
        rule.onNodeWithText("Resume online match").performClick()
        await("Black to move")
        rule.onNodeWithTag("square-e4").assertContentDescriptionEquals("e4, White pawn")
        assertTrue(submitted.size == 2 && submitted[0] == submitted[1])
    }

    @Test fun disconnectedReturnKeepsSeatAndAllowsRetry() {
        launch()
        openGame()
        await("Your move")
        homeViaEntry()
        offline.set(true)
        rule.onNodeWithText("Online play").performClick()
        await("Couldn’t reach the online game service.")
        rule.onNodeWithText("Play").assertDoesNotExist()
        rule.onNodeWithText("Sign in with Google").assertDoesNotExist()
        offline.set(false)
        rule.onNodeWithText("Retry").performClick()
        await("Resume online match")
        rule.onNodeWithText("Resume online match").performClick()
        await("Your move")
        rule.onNodeWithTag("cube").assertHasClickAction()
    }

    @Test fun pendingAutomaticDecisionSurvivesHomeAndLocalPlay() {
        response.set(fixtureResponse("automatic-triggered.json"))
        roundTrip("Automatic double")
        rule.onNodeWithText("Both continue: play for 2 points").assertExists()
        rule.onNodeWithText("Continue").assertExists()
        rule.onNodeWithText("Stop").assertExists()
        rule.onNodeWithTag("cube")
            .assertContentDescriptionEquals(
                "Doubling cube at 1, free, about to double automatically."
            )
        rule.onNodeWithText("Play again").assertDoesNotExist()
        back()
        await("Resume online match")
        rule.onNodeWithText("Play").assertDoesNotExist()
    }

    @Test fun theLocalAutomaticDoublesSwitchLeavesTheOnlineDecisionAlone() {
        response.set(fixtureResponse("automatic-triggered.json"))
        launch()
        openGame()
        await("Automatic double")
        homeViaEntry()
        rule.onNodeWithText("Pass-and-play").performClick()
        await("Black to move")
        rule.onNodeWithText("More").performScrollTo().performClick()
        rule.onNodeWithText("Automatic doubles").performClick()
        rule.onNodeWithText("Automatic doubles").assertIsOn()
        rule.onNodeWithText("Done").performClick()
        rule.onNodeWithContentDescription("Navigate up").performClick()
        openGame()
        await("Automatic double")
        rule.onNodeWithText("Continue").assertExists()
        rule.onNodeWithTag("cube")
            .assertContentDescriptionEquals(
                "Doubling cube at 1, free, about to double automatically."
            )
    }

    @Test fun ownConfirmedAnswerSurvivesHomeWithoutRevealingTheOpponent() {
        val answered = fixtureResponse("automatic-triggered.json")
        answered.getJSONObject("game").put("revision", 12)
        answered.getJSONObject("game").getJSONObject("pendingAutomatic")
            .put("yourAnswer", "stop")
        response.set(answered)

        roundTrip("Waiting for Black")
        rule.onNodeWithTag("status").assertContentDescriptionEquals(
            "Your choice is private. Waiting for Black. You chose Stop. " +
                "If only one of you continues, they win 1 point."
        )
        rule.onNodeWithText("White chose Continue.").assertDoesNotExist()
        rule.onNodeWithText("Continue").assertDoesNotExist()
    }

    @Test fun automaticResolutionSurvivesHomeAndReturn() {
        val resolved = fixtureResponse("automatic-triggered.json")
        resolved.getJSONObject("game").put("revision", 13)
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
        response.set(resolved.withFirstGameAward())

        roundTrip("You win 1 point")
        rule.onNodeWithTag("status").assertContentDescriptionEquals(
            "Game over. You win 1 point. Automatic double: you continued, Black stopped. " +
                "Grace not ready, Ada not ready."
        )
    }

    @Test fun aDecisionLeftInTheBackgroundPicksUpTheOtherAnswerOnReturn() {
        response.set(fixtureResponse("automatic-triggered.json"))
        launch()
        openGame()
        await("Automatic double")
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        val continued = fixtureResponse("automatic-triggered.json")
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
        response.set(continued)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        await("Black to move")
        rule.onNodeWithTag(
            "status"
        ).assertContentDescriptionEquals("Black to move. Both continued.")
        rule.onNodeWithTag("cube").assertContentDescriptionEquals("Doubling cube at 2, free.")
    }

    @Test fun pendingJoinSurvivesHomeWithoutAskingForInviteAgain() {
        response.set(fixtureResponse("lookup-absent.json"))
        launch(pendingJoin = true)
        repeat(2) {
            rule.onNodeWithText("Online play").performClick()
            await("Resume online match")
            rule.onNodeWithText("Play").assertDoesNotExist()
            rule.onNodeWithText("Invite").assertDoesNotExist()
            assertTrue(requests.load() != null)
            back()
            rule.onNodeWithText("Pass-and-play").assertExists()
            visitLocal()
        }
        rule.onNodeWithText("Online play").performClick()
        await("Resume online match")
        rule.onNodeWithText("Resume online match").performClick()
        await("Waiting for an opponent")
        rule.onNodeWithText("Cancel waiting").assertExists()
    }

    private companion object {
        const val TOOK = "Your move. Black took 2."
    }
}
