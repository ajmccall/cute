package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The online draw offer and private queued move over the shared contract's own fixtures, driven
 * through the real board.
 */
@RunWith(AndroidJUnit4::class)
class OnlineDrawBoardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)

    @Before fun enableAccessibilityChecks() = board.enableAccessibilityChecks()

    @After fun cleanup() = board.cleanUp()

    @Test
    fun eligibleSeatOffersDrawImmediatelyWithoutChangingTheBoard() {
        val submitted = AtomicReference<String?>()
        val transport = ServiceTransport { method, _, _, body ->
            if (method == "POST") {
                submitted.set(body)
                throw IOException("reply lost")
            }
            HttpResponse(200, response("lookup-playing").toString())
        }
        show(transport)
        board.awaitText("White to move")
        rule.onNodeWithText("Offer draw").assertIsEnabled().performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }

        val body = JSONObject(submitted.get()!!)
        assertEquals("offerDraw", body.getString("kind"))
        assertEquals(1, body.getInt("expectedRevision"))
        assertEquals(FIXTURE_GAME_ID, body.getString("gameId"))
        // While the reply is unresolved the committed board and turn stay as they were.
        board.awaitText("Couldn’t confirm the latest game state.")
        board.awaitText("Last confirmed position")
        rule.onNodeWithText("White to move").assertExists()
        rule.onNodeWithTag("square-e2").assertContentDescriptionEquals("e2, White pawn")
        rule.onNodeWithText("Offer draw").assertIsNotEnabled()
    }

    @Test
    fun offerDrawIsNotShownWhenThisSeatCannotOffer() {
        val fixture = response("lookup-playing")
        fixture.getJSONObject("game").put("offerDrawAvailable", false)
        show(ServiceTransport { _, _, _, _ -> HttpResponse(200, fixture.toString()) })
        board.awaitText("White to move")

        rule.onNodeWithText("Offer draw").assertDoesNotExist()
        rule.onNodeWithText("Offer double").assertExists()
    }

    @Test
    fun pendingDoubleAndAutomaticDecisionNeverOfferADraw() {
        val awaitedDouble = response("lookup-playing")
        awaitedDouble.getJSONObject("game").put("state", "awaitingDouble")
            .put("pendingDouble", JSONObject().put("offerer", "white").put("responder", "black"))
            .put("offerDrawAvailable", false)
        val awaitedAutomatic = response("automatic-triggered")
        var current by mutableStateOf(awaitedDouble.toString())
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, current) }
        show(transport)
        board.awaitText("Waiting for Black to answer the double")
        rule.onNodeWithText("Offer draw").assertDoesNotExist()

        rule.runOnIdle { current = awaitedAutomatic.toString() }
        board.awaitText("Automatic double")
        rule.onNodeWithText("Offer draw").assertDoesNotExist()
    }

    @Test
    fun offererSeesWaitingStatusAndQueuesOnePrivateMoveAfterConfirmation() {
        val offered = response("draw-offered")
        val queued = response("draw-queued")
        val submitted = AtomicReference<String?>()
        val transport = ServiceTransport { method, _, _, body ->
            if (method == "POST") {
                submitted.set(body)
                HttpResponse(200, queued.toString())
            } else {
                HttpResponse(200, offered.toString())
            }
        }
        show(transport)
        board.awaitText("Waiting for your opponent to answer the draw offer.")

        rule.onNodeWithText("Stake: 1 point").assertExists()
        rule.onNodeWithText("Accept draw").assertDoesNotExist()
        rule.onNodeWithText("Decline draw").assertDoesNotExist()
        rule.onNodeWithText("Offer double").assertDoesNotExist()
        rule.onNodeWithText("Resign game").assertDoesNotExist()
        rule.onNodeWithText("Offer draw").assertDoesNotExist()
        rule.onNodeWithText("Leave match").performScrollTo().assertIsEnabled()
        rule.onNodeWithText("Move queued:").assertDoesNotExist()

        rule.onNodeWithTag("square-g1").performClick()
        rule.onNodeWithTag("square-f3").performClick()
        rule.onNodeWithText(
            "Queue this move? It will play if your opponent declines the draw. " +
                "You can’t change it after queuing."
        ).assertExists()
        rule.onNodeWithText("g1 to f3").assertExists()
        rule.onNodeWithText("Queue move").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        assertNull(submitted.get())
        rule.onNodeWithText("g1 to f3").assertDoesNotExist()
        rule.onNodeWithText("Waiting for your opponent to answer the draw offer.").assertExists()

        rule.onNodeWithTag("square-g1").performClick()
        rule.onNodeWithTag("square-f3").performClick()
        rule.onNodeWithText("Queue move").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }

        val body = JSONObject(submitted.get()!!)
        assertEquals("queueMove", body.getString("kind"))
        assertEquals("g1", body.getString("from"))
        assertEquals("f3", body.getString("to"))
        assertEquals(false, body.has("promotion"))
        assertEquals(2, body.getInt("expectedRevision"))
        assertEquals(FIXTURE_GAME_ID, body.getString("gameId"))
        board.awaitText("Move queued: g1 to f3.")
        rule.onNodeWithText("Waiting for your opponent to answer the draw offer.").assertExists()
        rule.onNodeWithTag("square-g1").assertIsNotEnabled()
        rule.onNodeWithTag("square-f3").assertIsNotEnabled()
        rule.onNodeWithText("Queue move").assertDoesNotExist()
        rule.onNodeWithText("Stake: 1 point").assertExists()
    }

    @Test
    fun offererQueuesAPromotionOnlyAfterChoosingItAndConfirming() {
        val offered = response("draw-offered")
        val game = offered.getJSONObject("game")
        game.put("fen", "7k/P7/8/8/8/8/8/7K w - - 0 1")
        game.put("inCheck", false)
        game.put(
            "legalMoves",
            JSONArray().apply {
                for (piece in listOf("queen", "rook", "bishop", "knight")) {
                    put(
                        JSONObject().put("from", "a7").put("to", "a8")
                            .put("promotion", piece)
                    )
                }
            }
        )
        val queued = response("draw-queued")
        val queuedGame = queued.getJSONObject("game").put(
            "fen",
            "7k/P7/8/8/8/8/8/7K w - - 0 1"
        ).put(
            "queuedMove",
            JSONObject().put("from", "a7").put("to", "a8")
                .put("promotion", "knight")
        )
        assertEquals("a7", queuedGame.getJSONObject("queuedMove").getString("from"))
        val submitted = AtomicReference<String?>()
        val transport = ServiceTransport { method, _, _, body ->
            if (method == "POST") {
                submitted.set(body)
                HttpResponse(200, queued.toString())
            } else {
                HttpResponse(200, offered.toString())
            }
        }
        show(transport)
        board.awaitText("Waiting for your opponent to answer the draw offer.")

        rule.onNodeWithTag("square-a7").performClick()
        rule.onNodeWithTag("square-a8").performClick()
        rule.onNodeWithText("Promote pawn").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        assertNull(submitted.get())
        rule.onNodeWithText("a7 to a8").assertDoesNotExist()

        rule.onNodeWithTag("square-a7").performClick()
        rule.onNodeWithTag("square-a8").performClick()
        rule.onNodeWithText("Knight").performClick()
        rule.onNodeWithText("a7 to a8, Knight").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        assertNull(submitted.get())

        rule.onNodeWithTag("square-a7").performClick()
        rule.onNodeWithTag("square-a8").performClick()
        rule.onNodeWithText("Knight").performClick()
        rule.onNodeWithText("Queue move").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }

        val body = JSONObject(submitted.get()!!)
        assertEquals("queueMove", body.getString("kind"))
        assertEquals("a7", body.getString("from"))
        assertEquals("a8", body.getString("to"))
        assertEquals("knight", body.getString("promotion"))
        board.awaitText("Move queued: a7 to a8, Knight.")
    }

    @Test
    fun recipientSeesTheAwardAndAnswersFromThePreQueueViewWithoutQueueDetails() {
        val recipient = response("draw-recipient-read")
        val accepted = response("draw-accepted")
        accepted.getJSONObject("game").put("seat", "black")
        val submitted = AtomicReference<String?>()
        val transport = ServiceTransport { method, _, _, body ->
            if (method == "POST") {
                submitted.set(body)
                HttpResponse(200, accepted.toString())
            } else {
                HttpResponse(200, recipient.toString())
            }
        }
        show(transport)
        board.awaitText("White offered a draw.")

        rule.onNodeWithTag("drawOffer")
            .assertContentDescriptionEquals(
                "White offered a draw. Each player earns half a point."
            )
        rule.onNodeWithText("Each player earns ½ point.").assertExists()
        rule.onNodeWithText("Accept draw").performScrollTo().assertIsEnabled()
        rule.onNodeWithText("Decline draw").performScrollTo().assertIsEnabled()
        rule.onNodeWithText("Leave match").performScrollTo().assertIsEnabled()
        rule.onNodeWithText("Waiting for your opponent to answer the draw offer.")
            .assertDoesNotExist()
        rule.onNodeWithText("Move queued:").assertDoesNotExist()
        rule.onNodeWithText("Offer double").assertDoesNotExist()
        rule.onNodeWithText("Resign game").assertDoesNotExist()
        rule.onNodeWithText("Offer draw").assertDoesNotExist()
        rule.onNodeWithTag("square-e7").assertIsNotEnabled()

        rule.onNodeWithText("Accept draw").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }
        val body = JSONObject(submitted.get()!!)
        assertEquals("acceptDraw", body.getString("kind"))
        assertEquals(2, body.getInt("expectedRevision"))
        assertEquals(FIXTURE_GAME_ID, body.getString("gameId"))
        board.awaitText("Draw · Agreed draw")
    }

    @Test
    fun responderDeclineSendsTheAnswerAndPlaysTheQueuedMoveOnce() {
        val declined = response("draw-declined")
        val submitted = AtomicReference<String?>()
        val transport = ServiceTransport { method, _, _, body ->
            if (method == "POST") {
                submitted.set(body)
                HttpResponse(200, declined.toString())
            } else {
                HttpResponse(200, response("draw-recipient-read").toString())
            }
        }
        show(transport)
        board.awaitText("White offered a draw.")
        rule.onNodeWithText("Decline draw").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }

        assertEquals("declineDraw", JSONObject(submitted.get()!!).getString("kind"))
        board.awaitText("Black to move")
        rule.onNodeWithTag("square-f3").assertContentDescriptionEquals("f3, White knight")
        rule.onNodeWithText("Move queued:").assertDoesNotExist()
        rule.onNodeWithText("White offered a draw.").assertDoesNotExist()
        rule.onNodeWithText("Draw declined.").assertDoesNotExist()
        rule.onNodeWithText("Offer draw").assertExists()
    }

    @Test
    fun acceptedDrawAwardsHalfAPointToEachAndShowsBetweenGames() {
        val accepted = response("draw-accepted")
        show(ServiceTransport { _, _, _, _ -> HttpResponse(200, accepted.toString()) })
        board.awaitText("Draw · Agreed draw")

        rule.onNodeWithText("Each player earns ½ point.").assertExists()
        rule.onNodeWithTag("status").assertContentDescriptionEquals(
            "Draw · Agreed draw. Each player earns half a point."
        )
        rule.onNodeWithText("You ½ point · Opponent ½ point · First to 15")
            .assertContentDescriptionEquals(
                "You half a point · Opponent half a point · First to 15"
            )
        rule.onNodeWithText("Next game").performScrollTo().assertExists()
        rule.onNodeWithText("Ada not ready").assertExists()
        rule.onNodeWithText("Grace not ready").assertExists()
        rule.onNodeWithText("Join another match").assertDoesNotExist()
        rule.onNodeWithText("Offer draw").assertDoesNotExist()
        rule.onNodeWithText("Offer double").assertDoesNotExist()
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
    }

    @Test
    fun acceptedDrawThatReachesTheTargetShowsTheMatchResult() {
        val accepted = response("draw-accepted")
        val game = accepted.getJSONObject("game").put("state", "matchOver")
        val match = game.getJSONObject("match")
            .put("ready", JSONObject.NULL)
            .put("scoreHalfPoints", JSONObject().put("white", 30).put("black", 3))
            .put(
                "result",
                JSONObject().put("winner", "white").put("reason", "targetReached")
            )
        assertEquals("targetReached", match.getJSONObject("result").getString("reason"))
        show(ServiceTransport { _, _, _, _ -> HttpResponse(200, accepted.toString()) })
        board.awaitText("You won the match")

        rule.onNodeWithText("Draw · Agreed draw").assertExists()
        rule.onNodeWithText("Each player earns ½ point.").assertExists()
        rule.onNodeWithText("You 15 points · Opponent 1½ points · First to 15").assertExists()
        rule.onNodeWithText("Join another match").performScrollTo().assertExists()
        rule.onNodeWithText("Next game").assertDoesNotExist()
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
    }

    @Test
    fun declineWithoutAQueueLeavesTheOffererOnMoveWithADeclinedNotice() {
        val declined = response("lookup-playing")
        declined.getJSONObject("game")
            .put("revision", 3)
            .put("offerDrawAvailable", false)
            .put("pendingDraw", JSONObject.NULL)
            .put("queuedMove", JSONObject.NULL)
        val acceptedMove = response("move-accepted")
        acceptedMove.getJSONObject("game")
            .put("revision", 4)
            .put("offerDrawAvailable", false)
        val submitted = AtomicReference<String?>()
        val transport = ServiceTransport { method, _, _, body ->
            if (method == "POST") {
                submitted.set(body)
                HttpResponse(200, acceptedMove.toString())
            } else {
                HttpResponse(200, declined.toString())
            }
        }
        show(transport)
        board.awaitText("Draw declined.")

        rule.onNodeWithText("Offer draw").assertDoesNotExist()
        rule.onNodeWithText("Offer double").assertExists()
        rule.onNodeWithTag("square-e2").assertIsEnabled().performClick()
        rule.onNodeWithTag("square-e4").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }
        assertEquals("move", JSONObject(submitted.get()!!).getString("kind"))
        board.awaitText("Black to move")
        rule.onNodeWithText("Draw declined.").assertDoesNotExist()
        rule.onNodeWithTag("square-e4").assertContentDescriptionEquals("e4, White pawn")
    }

    @Test
    fun declineWithAQueuedMoveShowsTheMovedBoardAndAsksNoDrawDismissal() {
        val declined = response("draw-declined")
        val automatic = response("automatic-triggered")
        val offered = response("draw-queued")
        var current by mutableStateOf(offered.toString())
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, current) }
        val model = onlineGameViewModel(transport = transport)
        rule.setContent { CuteTheme { OnlineGameScreen(model) } }
        board.awaitText("Move queued: g1 to f3.")

        rule.runOnIdle { current = declined.toString() }
        rule.runOnIdle { model.retry() }
        board.awaitText("Black to move")
        rule.onNodeWithTag("square-f3").assertContentDescriptionEquals("f3, White knight")
        rule.onNodeWithText("Draw declined.").assertDoesNotExist()
        rule.onNodeWithText("Move queued:").assertDoesNotExist()
        rule.onNodeWithText("Accept draw").assertDoesNotExist()

        rule.runOnIdle { current = automatic.toString() }
        rule.runOnIdle { model.retry() }
        board.awaitText("Automatic double")
        rule.onNodeWithText("Continue").performScrollTo().assertIsEnabled()
        rule.onNodeWithText("Stop").performScrollTo().assertIsEnabled()
        rule.onNodeWithText("Draw declined.").assertDoesNotExist()
        rule.onNodeWithText("Leave match").performScrollTo().assertIsEnabled()
        rule.onNodeWithText("Accept draw").assertDoesNotExist()
        rule.onNodeWithText("Decline draw").assertDoesNotExist()
        rule.onNodeWithTag("square-e7").assertIsNotEnabled()
    }

    @Test
    fun confirmingLeaveMatchWhileDrawWaitsConcedesWithoutRevealingOrPlayingTheQueue() {
        val conceded = response("draw-concession")
        conceded.getJSONObject("game").put("seat", "white")
        conceded.getJSONObject("game").getJSONObject("match")
            .getJSONObject("result").put("winner", "black")
        val submitted = AtomicReference<String?>()
        val transport = ServiceTransport { method, _, _, body ->
            if (method == "POST") {
                submitted.set(body)
                HttpResponse(200, conceded.toString())
            } else {
                HttpResponse(200, response("draw-queued").toString())
            }
        }
        show(transport)
        board.awaitText("Move queued: g1 to f3.")

        rule.onNodeWithText("Leave match").performScrollTo().performClick()
        rule.onNodeWithText(
            "Leave this match? You will lose the match. " +
                "No points are awarded for an unfinished game."
        ).assertExists()
        rule.onNodeWithText("Cancel").performClick()
        assertNull(submitted.get())
        rule.onNodeWithText("Move queued: g1 to f3.").assertExists()

        rule.onNodeWithText("Leave match").performScrollTo().performClick()
        rule.onNodeWithText("Confirm").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }
        assertEquals("leaveMatch", JSONObject(submitted.get()!!).getString("kind"))
        board.awaitText("You conceded the match")
        rule.onNodeWithText("Move queued:").assertDoesNotExist()
        rule.onNodeWithText("Draw · Agreed draw").assertDoesNotExist()
        rule.onNodeWithText("You 0 points · Opponent 0 points · First to 15").assertExists()
        rule.onNodeWithTag("square-e2").assertContentDescriptionEquals("e2, White pawn")
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
        rule.onNodeWithText("Join another match").performScrollTo().assertExists()
    }

    @Test
    fun responderCanLeaveTheMatchDuringADrawOffer() {
        val conceded = response("draw-concession")
        val submitted = AtomicReference<String?>()
        val transport = ServiceTransport { method, _, _, body ->
            if (method == "POST") {
                submitted.set(body)
                HttpResponse(200, conceded.toString())
            } else {
                HttpResponse(200, response("draw-recipient-read").toString())
            }
        }
        show(transport)
        board.awaitText("White offered a draw.")
        rule.onNodeWithText("Leave match").performScrollTo().performClick()
        rule.onNodeWithText("Confirm").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }
        assertEquals("leaveMatch", JSONObject(submitted.get()!!).getString("kind"))
        board.awaitText("You conceded the match")
        rule.onNodeWithText("White offered a draw.").assertDoesNotExist()
        rule.onNodeWithText("Move queued:").assertDoesNotExist()
        rule.onNodeWithText("Join another match").performScrollTo().assertExists()
    }

    @Test
    fun backgroundAndReturnKeepTheOpenOfferAndPrivateQueue() {
        val fixture = response("draw-queued").toString()
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, fixture) }
        show(transport)
        board.awaitText("Move queued: g1 to f3.")

        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        board.awaitText("Move queued: g1 to f3.")
        rule.onNodeWithText("Waiting for your opponent to answer the draw offer.").assertExists()
        rule.onNodeWithText("Stake: 1 point").assertExists()
        rule.onNodeWithTag("square-g1").assertContentDescriptionEquals("g1, White knight")
    }

    @Test
    fun lateQueueAfterDeclineExplainsTheMoveWasNotPlayed() {
        val declined = response("lookup-playing")
        declined.getJSONObject("game")
            .put("revision", 3)
            .put("offerDrawAvailable", false)
            .put("pendingDraw", JSONObject.NULL)
            .put("queuedMove", JSONObject.NULL)
        val submitted = AtomicReference<String?>()
        var closed = false
        val transport = ServiceTransport { method, _, _, body ->
            if (method == "POST") {
                submitted.set(body)
                closed = true
                HttpResponse(409, "{\"error\":\"staleRevision\"}")
            } else {
                HttpResponse(
                    200,
                    (if (closed) declined else response("draw-offered")).toString()
                )
            }
        }
        show(transport)
        board.awaitText("Waiting for your opponent to answer the draw offer.")
        rule.onNodeWithTag("square-g1").performClick()
        rule.onNodeWithTag("square-f3").performClick()
        rule.onNodeWithText("Queue move").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }

        board.awaitText("Draw declined. Your move wasn’t played.")
        assertEquals("queueMove", JSONObject(submitted.get()!!).getString("kind"))
        rule.onNodeWithText("Move queued:").assertDoesNotExist()
        rule.onNodeWithText("Action not applied.").assertDoesNotExist()
        rule.onNodeWithTag("square-e2").assertIsEnabled()
        rule.onNodeWithText("Offer draw").assertDoesNotExist()
    }

    @Test
    fun lateQueueAfterAcceptedDrawShowsTheRejectionAndAgreedResult() {
        val accepted = response("draw-accepted")
        val submitted = AtomicReference<String?>()
        var closed = false
        val transport = ServiceTransport { method, _, _, body ->
            if (method == "POST") {
                submitted.set(body)
                closed = true
                HttpResponse(409, "{\"error\":\"staleRevision\"}")
            } else {
                HttpResponse(
                    200,
                    (if (closed) accepted else response("draw-offered")).toString()
                )
            }
        }
        show(transport)
        board.awaitText("Waiting for your opponent to answer the draw offer.")
        rule.onNodeWithTag("square-g1").performClick()
        rule.onNodeWithTag("square-f3").performClick()
        rule.onNodeWithText("Queue move").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }

        board.awaitText("Action not applied.")
        board.awaitText("Draw · Agreed draw")
        rule.onNodeWithText("Draw declined. Your move wasn’t played.").assertDoesNotExist()
        rule.onNodeWithText("Move queued:").assertDoesNotExist()
        rule.onNodeWithText("Each player earns ½ point.").assertExists()
    }

    @Test
    fun drawOfferStatusAndControlsAreReadableAtTheLargestTextSize() {
        val current = AtomicReference(response("draw-recipient-read").toString())
        val transport = ServiceTransport { _, _, _, _ -> HttpResponse(200, current.get()) }
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, 2f)
            ) {
                CuteTheme(darkTheme = true) {
                    OnlineGameScreen(onlineGameViewModel(transport = transport))
                }
            }
        }
        board.awaitText("White offered a draw.")
        rule.onNodeWithTag("drawOffer")
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.LiveRegion,
                    LiveRegionMode.Polite
                )
            )
            .performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithText("Each player earns ½ point.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Accept draw").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Decline draw").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Leave match").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun privateQueuedMoveIsReadableAtTheLargestTextSize() {
        val fixture = response("draw-queued").toString()
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, 2f)
            ) {
                CuteTheme(darkTheme = true) {
                    OnlineGameScreen(
                        onlineGameViewModel(
                            transport = ServiceTransport { _, _, _, _ ->
                                HttpResponse(200, fixture)
                            }
                        )
                    )
                }
            }
        }
        board.awaitText("Move queued: g1 to f3.")
        rule.onNodeWithTag("drawOffer")
            .performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithText("Waiting for your opponent to answer the draw offer.")
            .performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithText("Leave match").performScrollTo().assertIsDisplayed()
    }

    private fun show(transport: ServiceTransport): OnlineGameViewModel {
        val model = onlineGameViewModel(transport = transport)
        rule.setContent { CuteTheme { OnlineGameScreen(model) } }
        return model
    }

    private fun response(name: String): JSONObject =
        JSONObject(fixture(name)).getJSONObject("response")

    private fun fixture(name: String): String =
        InstrumentationRegistry.getInstrumentation().context.assets.open("$name.json")
            .bufferedReader().use { it.readText() }
}
