package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import md.alasdair.cute.chess.Side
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
 * through the redesigned board: Offer draw in the actions row, the offer and its answers in the
 * band above and the answer row, and Queue move asked over the board (online-game#C51 to C58).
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
        awaitHeadline("Your move")
        action("Offer draw").assertIsEnabled().performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }

        val body = JSONObject(submitted.get()!!)
        assertEquals("offerDraw", body.getString("kind"))
        assertEquals(1, body.getInt("expectedRevision"))
        assertEquals(FIXTURE_GAME_ID, body.getString("gameId"))
        // While the reply is unresolved the committed board and turn stay as they were.
        board.awaitStatus("Last confirmed position. Couldn’t confirm the latest game state.")
        board.assertSquare("e2", "e2, White pawn")
        action("Offer draw").assertIsNotEnabled()
        action("Resign").assertIsNotEnabled()
    }

    /** Offer draw keeps its place when this turn's offer is used, paused (online-game#C36). */
    @Test
    fun offerDrawPausesInPlaceWhenThisSeatCannotOffer() {
        val fixture = response("lookup-playing")
        fixture.getJSONObject("game").put("offerDrawAvailable", false)
        show(ServiceTransport { _, _, _, _ -> HttpResponse(200, fixture.toString()) })
        awaitHeadline("Your move")

        action("Offer draw").assertIsNotEnabled()
        action("Resign").assertIsEnabled()
        board.assertCubeAction("Offer double", present = true)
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
        val model = show(transport)
        awaitHeadline("Waiting for Black")
        action("Offer draw").assertIsNotEnabled()

        rule.runOnIdle { current = awaitedAutomatic.toString() }
        rule.runOnIdle { model.retry() }
        awaitHeadline("Automatic double")
        action("Offer draw").assertIsNotEnabled()
    }

    /**
     * The recipient sees the offer as the headline and Accept draw and Decline draw with what
     * each earns in the answer row, announced together once; nothing says whether a move is
     * queued, and no game action is live (online-game#C52, C53, C58).
     */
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
        board.awaitStatus(
            "White offered a draw. Accept draw: draw: half a point each. " +
                "Decline draw: play on."
        )

        answer("Accept draw").assert(hasText("Draw: ½ point each")).assertIsEnabled()
        answer("Decline draw").assert(hasText("Play on")).assertIsEnabled()
        rule.onAllNodes(hasText("Move queued", substring = true)).assertCountEquals(0)
        action("Offer draw").assertIsNotEnabled()
        action("Resign").assertIsNotEnabled()
        action("More").assertIsEnabled()
        board.assertCubeAction("Offer double", present = false)
        rule.onNodeWithTag("square-e7").assertIsNotEnabled()

        answer("Accept draw").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }
        val body = JSONObject(submitted.get()!!)
        assertEquals("acceptDraw", body.getString("kind"))
        assertEquals(2, body.getInt("expectedRevision"))
        assertEquals(FIXTURE_GAME_ID, body.getString("gameId"))
        awaitHeadline("Draw: ½ point each")
        board.status().assert(hasContentDescription("Draw agreed.", substring = true))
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
        awaitHeadline("White offered a draw.")
        answer("Decline draw").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }

        assertEquals("declineDraw", JSONObject(submitted.get()!!).getString("kind"))
        awaitHeadline("Your move")
        board.assertSquare("f3", "f3, White knight")
        rule.onAllNodes(hasText("Move queued", substring = true)).assertCountEquals(0)
        board.status().assert(hasContentDescription("Your move."))
        rule.onAllNodes(hasText("Accept draw", substring = true)).assertCountEquals(0)
        action("Offer draw").assertIsEnabled()
    }

    private fun leaveMatchFromMore() {
        action("More").performClick()
        rule.onNode(hasText("Leave match") and hasAnyAncestor(hasTestTag("more"))).performClick()
    }

    private fun answer(label: String) =
        rule.onNode(hasText(label, substring = true) and hasAnyAncestor(hasTestTag("answers")))

    /**
     * The offerer waits with the board still theirs to queue one move: selecting it asks first
     * over the board, Cancel sends nothing, and Queue move sends it privately; once queued the
     * move is a caption under the waiting headline and the board is done (online-game#C53).
     */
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
        board.awaitStatus("Waiting for Black. You offered a draw.")

        rule.onAllNodes(hasText("Accept draw", substring = true)).assertCountEquals(0)
        action("Offer draw").assertIsNotEnabled()
        action("Resign").assertIsNotEnabled()
        action("More").assertIsEnabled()
        board.assertCubeAction("Offer double", present = false)

        board.tap("g1", "f3")
        val question = "Queue g1 to f3?"
        rule.onNodeWithTag("confirmation")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, question))
        rule.onNodeWithText(question).assertExists()
        rule.onNodeWithText(
            "It will play if your opponent declines the draw. You can’t change it after queuing."
        ).assertExists()
        rule.onNodeWithTag("confirm-action").assert(hasText("Queue move"))
        rule.onNodeWithTag("keep-playing").assert(hasText("Cancel")).performClick()
        rule.onNodeWithTag("confirmation").assertDoesNotExist()
        assertNull(submitted.get())
        board.awaitStatus("Waiting for Black. You offered a draw.")

        board.tap("g1", "f3")
        rule.onNodeWithTag("confirm-action").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }

        val body = JSONObject(submitted.get()!!)
        assertEquals("queueMove", body.getString("kind"))
        assertEquals("g1", body.getString("from"))
        assertEquals("f3", body.getString("to"))
        assertEquals(false, body.has("promotion"))
        assertEquals(2, body.getInt("expectedRevision"))
        assertEquals(FIXTURE_GAME_ID, body.getString("gameId"))
        board.awaitStatus("Waiting for Black. You offered a draw. Move queued: g1 to f3.")
        // Private and not played: the board stays as it was, never marked.
        board.assertSquare("g1", "g1, White knight")
        board.assertSquare("f3", "f3, Empty")
        rule.onNodeWithTag("square-g1").assertIsNotEnabled()
        rule.onNodeWithTag("confirmation").assertDoesNotExist()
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
                    put(JSONObject().put("from", "a7").put("to", "a8").put("promotion", piece))
                }
            }
        )
        val queued = JSONObject(offered.toString())
        queued.getJSONObject("game").put(
            "queuedMove",
            JSONObject().put("from", "a7").put("to", "a8").put("promotion", "knight")
        ).put("legalMoves", JSONArray())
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
        board.awaitStatus("Waiting for Black. You offered a draw.")

        board.tap("a7", "a8")
        rule.onNodeWithTag("promotion").assertExists()
        board.tapText("Cancel: keep the pawn on a7")
        rule.onNodeWithTag("promotion").assertDoesNotExist()
        assertNull(submitted.get())

        board.tap("a7", "a8")
        rule.onNodeWithContentDescription("Knight").performClick()
        rule.onNodeWithText("Queue a7 to a8, Knight?").assertExists()
        rule.onNodeWithTag("keep-playing").performClick()
        assertNull(submitted.get())

        board.tap("a7", "a8")
        rule.onNodeWithContentDescription("Knight").performClick()
        rule.onNodeWithTag("confirm-action").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }

        val body = JSONObject(submitted.get()!!)
        assertEquals("queueMove", body.getString("kind"))
        assertEquals("a7", body.getString("from"))
        assertEquals("a8", body.getString("to"))
        assertEquals("knight", body.getString("promotion"))
        board.awaitStatus(
            "Waiting for Black. You offered a draw. Move queued: a7 to a8, Knight."
        )
        board.assertSquare("a7", "a7, White pawn")
    }

    /** An agreed draw awards half the stake to each, between games (online-game#C54). */
    @Test
    fun acceptedDrawAwardsHalfAPointToEachAndShowsBetweenGames() {
        val accepted = response("draw-accepted")
        show(ServiceTransport { _, _, _, _ -> HttpResponse(200, accepted.toString()) })
        awaitHeadline("Draw: ½ point each")

        board.status().assertContentDescriptionEquals(
            "Game over. Draw: half a point each. Draw agreed. Grace not ready, Ada not ready."
        )
        rule.assertTotal(Side.White, "½", "You, White, half a point")
        rule.assertTotal(Side.Black, "½", "Grace is Black, half a point")
        answer("Next game").assertIsEnabled()
        rule.onAllNodes(hasText("Join another match")).assertCountEquals(0)
        action("Offer draw").assertIsNotEnabled()
        board.assertCubeAction("Offer double", present = false)
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
    }

    /** An agreed draw that takes a Player to the target ends the match (C43, C54). */
    @Test
    fun acceptedDrawThatReachesTheTargetShowsTheMatchResult() {
        val accepted = response("draw-accepted")
        accepted.getJSONObject("game").put("state", "matchOver").getJSONObject("match")
            .put("ready", JSONObject.NULL)
            .put("scoreHalfPoints", JSONObject().put("white", 30).put("black", 3))
            .put("result", JSONObject().put("winner", "white").put("reason", "targetReached"))
        show(ServiceTransport { _, _, _, _ -> HttpResponse(200, accepted.toString()) })
        awaitHeadline("You won the match")

        board.status().assert(hasContentDescription("Draw agreed.", substring = true))
        rule.assertTotal(Side.White, "15", "You, White, 15 points")
        rule.assertTotal(Side.Black, "1½", "Grace is Black, 1 and a half points")
        answer("Join another match").assertIsEnabled()
        rule.onAllNodes(hasText("Next game")).assertCountEquals(0)
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
    }

    /**
     * Declined with nothing queued, the offerer is back on move, told under their turn until
     * they move, and can't offer again this turn (online-game#C55).
     */
    @Test
    fun declineWithoutAQueueLeavesTheOffererOnMoveWithADeclinedNotice() {
        val declined = response("lookup-playing")
        declined.getJSONObject("game")
            .put("revision", 3)
            .put("offerDrawAvailable", false)
            .put("pendingDraw", JSONObject.NULL)
            .put("queuedMove", JSONObject.NULL)
        val acceptedMove = response("move-accepted")
        acceptedMove.getJSONObject("game").put("revision", 4)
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
        board.awaitStatus("Your move. Draw declined.")

        action("Offer draw").assertIsNotEnabled()
        action("Resign").assertIsEnabled()
        board.assertCubeAction("Offer double", present = true)
        rule.onNodeWithTag("square-e2").assertIsEnabled()
        board.tap("e2", "e4")
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }
        assertEquals("move", JSONObject(submitted.get()!!).getString("kind"))
        awaitHeadline("Black to move")
        board.status().assert(hasContentDescription("Black to move."))
        board.assertSquare("e4", "e4, White pawn")
    }

    /**
     * Declined with a move queued, the queued move is played with the decline and the board
     * moves on with no draw notice to dismiss; an automatic double it triggers comes
     * separately, with Continue and Stop (online-game#C55).
     */
    @Test
    fun declineWithAQueuedMoveShowsTheMovedBoardAndAsksNoDrawDismissal() {
        val declined = response("draw-declined")
        declined.getJSONObject("game").put("seat", "white")
        val automatic = response("automatic-triggered")
        var current by mutableStateOf(response("draw-queued").toString())
        val model = show(ServiceTransport { _, _, _, _ -> HttpResponse(200, current) })
        board.awaitStatus("Waiting for Black. You offered a draw. Move queued: g1 to f3.")

        rule.runOnIdle { current = declined.toString() }
        rule.runOnIdle { model.retry() }
        awaitHeadline("Black to move")
        board.status().assert(hasContentDescription("Black to move."))
        board.assertSquare("f3", "f3, White knight")
        rule.onAllNodes(hasText("Accept draw", substring = true)).assertCountEquals(0)

        rule.runOnIdle { current = automatic.toString() }
        rule.runOnIdle { model.retry() }
        awaitHeadline("Automatic double")
        answer("Continue").assertIsEnabled()
        answer("Stop").assertIsEnabled()
        rule.onAllNodes(hasText("Draw declined", substring = true)).assertCountEquals(0)
        rule.onAllNodes(hasText("Accept draw", substring = true)).assertCountEquals(0)
    }

    /**
     * A queue that reaches the service after the decline isn't played: the offerer is told so
     * under their turn, once, and plays on normally (online-game#C57).
     */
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
                HttpResponse(200, (if (closed) declined else response("draw-offered")).toString())
            }
        }
        show(transport)
        board.awaitStatus("Waiting for Black. You offered a draw.")
        board.tap("g1", "f3")
        rule.onNodeWithTag("confirm-action").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }

        board.awaitStatus("Your move. Draw declined. Your move wasn’t played.")
        assertEquals("queueMove", JSONObject(submitted.get()!!).getString("kind"))
        rule.onAllNodes(hasText("Move queued", substring = true)).assertCountEquals(0)
        rule.onAllNodes(hasText("Action not applied.")).assertCountEquals(0)
        rule.onNodeWithTag("square-e2").assertIsEnabled()
        action("Offer draw").assertIsNotEnabled()
    }

    /**
     * A queue that reaches the service after the draw was accepted is an action not applied,
     * over the agreed draw (online-game#C38, C54, C57).
     */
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
                HttpResponse(200, (if (closed) accepted else response("draw-offered")).toString())
            }
        }
        show(transport)
        board.awaitStatus("Waiting for Black. You offered a draw.")
        board.tap("g1", "f3")
        rule.onNodeWithTag("confirm-action").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }

        awaitHeadline("Draw: ½ point each")
        board.status().assert(hasContentDescription("Action not applied.", substring = true))
        board.status().assert(hasContentDescription("Draw agreed.", substring = true))
        rule.onAllNodes(hasText("wasn’t played", substring = true)).assertCountEquals(0)
        rule.onAllNodes(hasText("Move queued", substring = true)).assertCountEquals(0)
        rule.assertTotal(Side.White, "½", "You, White, half a point")
    }

    /**
     * Leave match from More while the offer waits asks first; Keep playing changes nothing, and
     * confirming concedes without playing or revealing the queued move (online-game#C56).
     */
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
        val waiting = "Waiting for Black. You offered a draw. Move queued: g1 to f3."
        board.awaitStatus(waiting)

        leaveMatchFromMore()
        rule.onNodeWithText("Leave this match?").assertExists()
        board.keepPlaying()
        assertNull(submitted.get())
        board.awaitStatus(waiting)

        leaveMatchFromMore()
        rule.onNodeWithTag("confirm-action").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }
        assertEquals("leaveMatch", JSONObject(submitted.get()!!).getString("kind"))
        awaitHeadline("You conceded the match")
        rule.onAllNodes(hasText("Move queued", substring = true)).assertCountEquals(0)
        rule.onAllNodes(hasText("Draw agreed", substring = true)).assertCountEquals(0)
        rule.assertTotal(Side.White, "0", "You, White, 0 points")
        board.assertSquare("e2", "e2, White pawn")
        board.assertSquare("g1", "g1, White knight")
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
        answer("Join another match").assertExists()
    }

    @Test
    fun responderCanLeaveTheMatchDuringADrawOffer() {
        val submitted = AtomicReference<String?>()
        val transport = ServiceTransport { method, _, _, body ->
            if (method == "POST") {
                submitted.set(body)
                HttpResponse(200, response("draw-concession").toString())
            } else {
                HttpResponse(200, response("draw-recipient-read").toString())
            }
        }
        show(transport)
        awaitHeadline("White offered a draw.")
        leaveMatchFromMore()
        rule.onNodeWithTag("confirm-action").performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { submitted.get() != null }
        assertEquals("leaveMatch", JSONObject(submitted.get()!!).getString("kind"))
        awaitHeadline("You conceded the match")
        rule.onAllNodes(hasText("offered a draw", substring = true)).assertCountEquals(0)
        rule.onAllNodes(hasText("Accept draw", substring = true)).assertCountEquals(0)
        answer("Join another match").assertExists()
    }

    /** Leaving the backgrounded app and coming back keeps the offer and the queue. */
    @Test
    fun backgroundAndReturnKeepTheOpenOfferAndPrivateQueue() {
        val fixture = response("draw-queued").toString()
        show(ServiceTransport { _, _, _, _ -> HttpResponse(200, fixture) })
        val waiting = "Waiting for Black. You offered a draw. Move queued: g1 to f3."
        board.awaitStatus(waiting)

        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        board.awaitStatus(waiting)
        board.assertSquare("g1", "g1, White knight")
    }

    private fun action(label: String) =
        rule.onNode(hasText(label) and hasAnyAncestor(hasTestTag("actions")))

    /** Waits for the band above's headline to read [text]. */
    private fun awaitHeadline(text: String) = rule.waitUntil(BoardHarness.TIMEOUT) {
        rule.onAllNodes(hasTestTag("status") and hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun show(transport: ServiceTransport): OnlineGameViewModel {
        val model = onlineGameViewModel(transport = transport)
        rule.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
        return model
    }

    private fun response(name: String): JSONObject =
        JSONObject(fixture(name)).getJSONObject("response")

    private fun fixture(name: String): String =
        InstrumentationRegistry.getInstrumentation().context.assets.open("$name.json")
            .bufferedReader().use { it.readText() }
}
