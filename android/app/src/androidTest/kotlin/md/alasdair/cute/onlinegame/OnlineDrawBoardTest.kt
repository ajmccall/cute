package md.alasdair.cute.onlinegame

import android.view.View
import android.view.accessibility.AccessibilityEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The online draw offer over the shared contract's own fixtures, driven through the board: Offer
 * draw in the actions row, the offer and its answers in the band above and the answer row, and
 * play going on beside it (online-game#C51 to C58, C72, C73).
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
     * The recipient sees the offer over whose turn it is, and Accept draw and Decline draw with
     * what each earns in the answer row, on the offerer's turn and then on their own, where they
     * can move and double too (online-game#C52, C72).
     */
    @Test
    fun recipientSeesTheOfferAndAnswersBeforeAndAfterTheOffererMoves() {
        val service = Service("draw-recipient-read")
        val model = show(service)
        board.awaitStatus(WHITE_OFFERS)
        captions().assertContentDescriptionEquals(
            "White to move. Answer now, or wait for your move."
        )
        assertCanAnswer()
        rule.onNodeWithTag("square-e7").assertIsNotEnabled()
        board.assertCubeAction("Offer double", present = false)

        service.reads("draw-recipient-read-after-move")
        refresh(model)
        board.assertSquare("f3", "f3, White knight")
        board.status().assertContentDescriptionEquals(WHITE_OFFERED_AND_MOVED)
        captions().assertContentDescriptionEquals(YOUR_TURN)
        assertCanAnswer()
        rule.onNodeWithTag("square-e7").assertIsEnabled()
        board.assertCubeAction("Offer double", present = true)
    }

    private fun assertCanAnswer() {
        answer("Accept draw").assert(hasText("Draw: ½ point each")).assertIsEnabled()
        answer("Decline draw").assert(hasText("Play on")).assertIsEnabled()
        action("Offer draw").assertIsNotEnabled()
        action("Resign").assertIsEnabled()
        action("More").assertIsEnabled()
    }

    /** An answer names the offer on the screen, and accepts it on the current board (C54). */
    @Test
    fun acceptingSendsTheShownOfferAndEndsTheGameOnTheCurrentBoard() {
        val service = Service("draw-recipient-read-after-move", "draw-accepted")
        show(service)
        board.awaitStatus(WHITE_OFFERED_AND_MOVED)
        answer("Accept draw").performClick()

        val body = service.awaitSent()
        assertEquals("acceptDraw", body.getString("kind"))
        assertEquals(FIXTURE_OFFER_ID, body.getString("offerId"))
        assertEquals(FIXTURE_GAME_ID, body.getString("gameId"))
        awaitHeadline("Draw: ½ point each")
        board.status().assert(hasContentDescription("Draw agreed.", substring = true))
        board.assertSquare("f3", "f3, White knight")
    }

    @Test
    fun decliningSendsTheShownOfferAndPlaysOn() {
        val service = Service("draw-recipient-read-after-move", "draw-declined")
        show(service)
        board.awaitStatus(WHITE_OFFERED_AND_MOVED)
        answer("Decline draw").performClick()

        val body = service.awaitSent()
        assertEquals("declineDraw", body.getString("kind"))
        assertEquals(FIXTURE_OFFER_ID, body.getString("offerId"))
        board.awaitStatus("Your move.")
        captions().assertDoesNotExist()
        rule.onAllNodes(hasText("Accept draw", substring = true)).assertCountEquals(0)
        action("Offer draw").assertIsEnabled()
    }

    /** The recipient's own move goes to the service as any move, and declines (C55). */
    @Test
    fun recipientsMoveIsSentAtOnceAndClosesTheOffer() {
        val service = Service("draw-recipient-read-after-move", "draw-declined-by-move")
        show(service)
        board.awaitStatus(WHITE_OFFERED_AND_MOVED)
        board.tap("e7", "e5")

        assertEquals("move", service.awaitSent().getString("kind"))
        board.awaitStatus("White to move.")
        rule.onAllNodes(hasText("Accept draw", substring = true)).assertCountEquals(0)
    }

    /** An answer to an offer that has closed changes nothing, and says so (C38, C57). */
    @Test
    fun anAnswerToAClosedOfferShowsWhatHappenedInstead() {
        val service = Service("draw-recipient-read-after-move", "draw-answer-too-late")
        service.readsOnceSent("draw-closed-by-automatic")
        show(service)
        board.awaitStatus(WHITE_OFFERED_AND_MOVED)
        answer("Accept draw").performClick()

        awaitHeadline("Automatic double")
        board.status().assert(hasContentDescription("Action not applied.", substring = true))
        rule.onAllNodes(hasText("Accept draw", substring = true)).assertCountEquals(0)
        assertEquals(1, service.sent.size)
    }

    private fun leaveMatchFromMore() {
        action("More").performClick()
        rule.onNode(hasText("Leave match") and hasAnyAncestor(hasTestTag("more"))).performClick()
    }

    private fun answer(label: String) =
        rule.onNode(hasText(label, substring = true) and hasAnyAncestor(hasTestTag("answers")))

    /**
     * The offerer plays on: their move is sent at once, never asked about or held back, and
     * their offer stays open under the turn. They can resign but not double (C35, C52, C72).
     */
    @Test
    fun offererMovesAsUsualAndTheirOfferStaysOpen() {
        val service = Service("draw-offered", "draw-offer-moved")
        show(service)
        board.awaitStatus(YOU_OFFERED)
        rule.onAllNodes(hasText("Accept draw", substring = true)).assertCountEquals(0)
        rule.onAllNodes(hasText("Offer draw")).assertCountEquals(0)
        action("Draw offered").assertIsNotEnabled()
        action("Resign").assertIsEnabled()
        action("More").assertIsEnabled()
        board.assertCubeAction("Offer double", present = false)

        board.tap("g1", "f3")
        val body = service.awaitSent()
        assertEquals("move", body.getString("kind"))
        assertEquals("g1", body.getString("from"))
        assertEquals("f3", body.getString("to"))
        assertEquals(false, body.has("offerId"))
        rule.onNodeWithTag("confirmation").assertDoesNotExist()
        board.awaitStatus(
            "Black to move. You offered a draw. If Black moves instead, that declines it."
        )
        board.assertSquare("f3", "f3, White knight")
        action("Draw offered").assertIsNotEnabled()
        action("Resign").assertIsEnabled()
    }

    /**
     * A decline that arrives while the offerer chooses a piece's square, or a promotion, leaves
     * the choice open, and the move they then make is sent (online-game#C55).
     */
    @Test
    fun aDeclineKeepsThePieceAndThePromotionTheOffererIsChoosing() {
        val offered = promotionOffered()
        val declined = JSONObject(offered.toString()).apply {
            getJSONObject("game").put("revision", 3).put("pendingDraw", JSONObject.NULL)
                .put("drawDeclined", true)
        }
        val service = Service("draw-offered", "draw-offer-moved")
        service.reads(offered)
        val model = show(service)
        board.awaitStatus(YOU_OFFERED)

        board.tap("a7")
        service.reads(declined)
        refresh(model)
        board.awaitStatus(
            "Your move. Draw declined. You can offer again on your next turn."
        )
        action("Offer draw").assertIsNotEnabled()
        board.assertSquare("a7", "a7, White pawn", "Selected")
        board.assertSquare("a8", "a8, Empty", "Legal destination")

        service.reads(offered)
        val again = show(service)
        board.awaitStatus(YOU_OFFERED)
        board.tap("a7", "a8")
        rule.onNodeWithTag("promotion").assertExists()
        service.reads(declined)
        refresh(again)
        rule.onNodeWithTag("promotion").assertExists()
        board.awaitStatus("Promote pawn.")
        rule.onNodeWithContentDescription("Knight").performClick()
        val body = service.awaitSent()
        assertEquals("move", body.getString("kind"))
        assertEquals("knight", body.getString("promotion"))
        assertEquals(3, body.getInt("expectedRevision"))
    }

    /** Cancel takes the answer row while the recipient chooses a promotion (C36). */
    @Test
    fun choosingAPromotionTakesTheAnswerRowUntilItIsCancelled() {
        val offered = promotionOffered()
        offered.getJSONObject("game").put("seat", "white").getJSONObject("pendingDraw")
            .put("offerer", "black").put("responder", "white")
        val service = Service("draw-offered")
        service.reads(offered)
        show(service)
        awaitHeadline("Black offered a draw.")

        board.tap("a7", "a8")
        rule.onNodeWithTag("promotion").assertExists()
        rule.onAllNodes(hasText("Accept draw", substring = true)).assertCountEquals(0)
        rule.onAllNodes(hasText("Decline draw", substring = true)).assertCountEquals(0)
        board.awaitStatus("Promote pawn. Choosing a piece declines the draw.")
        action("Resign").assertIsNotEnabled()
        board.tapText("Cancel: keep the pawn on a7")
        rule.onNodeWithTag("promotion").assertDoesNotExist()
        answer("Accept draw").assertIsEnabled()
        answer("Decline draw").assertIsEnabled()
        assertEquals(0, service.sent.size)
    }

    /** White's pawn can promote on a8 while White's own offer is open. */
    private fun promotionOffered(): JSONObject = response("draw-offered").apply {
        val moves = JSONArray()
        for (piece in listOf("queen", "rook", "bishop", "knight")) {
            moves.put(JSONObject().put("from", "a7").put("to", "a8").put("promotion", piece))
        }
        getJSONObject("game").put("fen", "7k/P7/8/8/8/8/8/7K w - - 0 1")
            .put("legalMoves", moves)
    }

    /**
     * An offer is announced once, with its choices, as it arrives, and only the turn when that
     * changes under it; neither takes focus from the board (online-game#C58).
     */
    @Test
    fun anOfferIsAnnouncedOnceAndLeavesFocusWhereItIs() {
        val before = response("draw-recipient-read")
        before.getJSONObject("game").put("revision", 1).put("pendingDraw", JSONObject.NULL)
        val service = Service("draw-recipient-read")
        service.reads(before)
        val model = showToAScreenReader(service)
        board.awaitStatus("White to move.")

        service.reads("draw-recipient-read")
        val arrival = announcedDuring {
            refresh(model)
            board.awaitStatus(WHITE_OFFERS)
        }
        assertEquals(listOf(WHITE_OFFERS), arrival)
        board.status().assertIsNotFocused()

        service.reads("draw-recipient-read-after-move")
        val turn = announcedDuring {
            refresh(model)
            rule.waitUntil(BoardHarness.TIMEOUT) {
                rule.onAllNodes(hasTestTag("status-captions") and hasContentDescription(YOUR_TURN))
                    .fetchSemanticsNodes().isNotEmpty()
            }
        }
        assertEquals(listOf(YOUR_TURN), turn)
        board.status().assertContentDescriptionEquals(WHITE_OFFERED_AND_MOVED)
        board.status().assertIsNotFocused()

        // Coming back to it from anything else says only the turn.
        val back = announcedDuring {
            service.fails = true
            refresh(model)
            awaitHeadline("Couldn’t confirm the latest game state.")
            service.fails = false
            refresh(model)
            board.awaitStatus(WHITE_OFFERED_AND_MOVED)
        }
        assertEquals(
            listOf(
                "Last confirmed position. Couldn’t confirm the latest game state.",
                YOUR_TURN
            ),
            back
        )
    }

    /** A rejected action is still said, over an offer already announced (C38). */
    @Test
    fun aRejectedActionIsAnnouncedOverAnOfferAlreadyAnnounced() {
        val service = Service("draw-recipient-read-after-move", "draw-answer-too-late")
        showToAScreenReader(service)
        board.awaitStatus(WHITE_OFFERED_AND_MOVED)

        val said = announcedDuring {
            board.tap("e7", "e5")
            rule.waitUntil(BoardHarness.TIMEOUT) {
                rule.onAllNodes(hasContentDescription("Action not applied.", substring = true))
                    .fetchSemanticsNodes().isNotEmpty()
            }
        }
        assertEquals("Action not applied. $YOUR_TURN", said.last())
        assertEquals(emptyList<String>(), said.filter { "offered a draw" in it })
    }

    /**
     * Opens the game over [service] with a screen reader on before the game is first shown, so
     * every change after that is told against what came before.
     */
    @OptIn(ExperimentalComposeUiApi::class)
    private fun showToAScreenReader(service: Service): OnlineGameViewModel {
        // Connecting it switches the device's accessibility on.
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        service.fails = true
        val model = show(service)
        automation.waitForIdle(IDLE_MILLIS, BoardHarness.TIMEOUT)
        val root = checkNotNull(rule.onRoot().fetchSemanticsNode().root)
        rule.runOnUiThread { root.forceAccessibilityForTesting(true) }
        service.fails = false
        refresh(model)
        return model
    }

    /**
     * What a screen reader is told to say while [change] happens: the words of each live region
     * that a change is reported for, once for each time they change.
     */
    private fun announcedDuring(change: () -> Unit): List<String> {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.waitForIdle(IDLE_MILLIS, BoardHarness.TIMEOUT)
        val said = CopyOnWriteArrayList<String>()
        automation.setOnAccessibilityEventListener { event ->
            val source = event.source
                .takeIf { event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED }
            if (source != null && source.liveRegion != View.ACCESSIBILITY_LIVE_REGION_NONE) {
                val words = source.contentDescription?.toString()
                if (words != null && words != said.lastOrNull()) said += words
            }
        }
        try {
            change()
            automation.waitForIdle(IDLE_MILLIS, BoardHarness.TIMEOUT)
        } finally {
            automation.setOnAccessibilityEventListener(null)
        }
        return said.toList()
    }

    /** An agreed draw awards half the stake to each, between games (online-game#C54). */
    @Test
    fun acceptedDrawAwardsHalfAPointToEachAndShowsBetweenGames() {
        val accepted = response("draw-accepted")
        show(ServiceTransport { _, _, _, _ -> HttpResponse(200, accepted.toString()) })
        awaitHeadline("Draw: ½ point each")

        board.status().assertContentDescriptionEquals(
            "Game over. Draw: half a point each. Draw agreed. Ada not ready, Grace not ready."
        )
        rule.assertTotal(Side.Black, "½", "You, Black, half a point")
        rule.assertTotal(Side.White, "½", "Ada is White, half a point")
        answer("Next game").assertIsEnabled()
        rule.onAllNodes(hasText("Play again")).assertCountEquals(0)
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
        awaitHeadline("You lost the match")

        board.status().assert(hasContentDescription("Draw agreed.", substring = true))
        rule.assertTotal(Side.White, "15", "Ada is White, 15 points")
        rule.assertTotal(Side.Black, "1½", "You, Black, 1 and a half points")
        answer("Play again").assertIsEnabled()
        rule.onAllNodes(hasText("Next game")).assertCountEquals(0)
        rule.onNodeWithTag("square-e2").assertIsNotEnabled()
    }

    /**
     * However the offer was declined, the offerer is told under their turn until they next move
     * (online-game#C55).
     */
    @Test
    fun theOffererIsToldOfADeclineUntilTheyMove() {
        val moved = response("move-accepted")
        moved.getJSONObject("game").put("revision", 5)
        val service = Service("draw-declined-offerer-read")
        service.answers(moved)
        val model = show(service)
        board.awaitStatus(
            "Black to move. Draw declined. You can offer again on your next turn."
        )
        action("Offer draw").assertIsNotEnabled()

        service.reads("draw-declined-by-move-offerer-read")
        refresh(model)
        board.awaitStatus("Your move. Draw declined.")
        action("Offer draw").assertIsEnabled()
        board.assertCubeAction("Offer double", present = true)

        board.tap("e2", "e4")
        assertEquals("move", service.awaitSent().getString("kind"))
        awaitHeadline("Black to move")
        board.status().assertContentDescriptionEquals("Black to move.")
    }

    /**
     * A double that declined the offer shows its own message, then the take shows its own, and
     * only once Black has moved does the offerer see the decline (online-game#C55).
     */
    @Test
    fun aDoubleAndThenATakeShowTheirOwnMessagesBeforeTheDecline() {
        val taken = response("draw-declined-by-double-offerer-read")
        taken.put("acceptedRevision", 5).getJSONObject("game")
            .put("revision", 5).put("state", "playing").put("stake", 2)
            .put("nextDoubler", "white").put("pendingDouble", JSONObject.NULL)
        val moved = response("draw-declined-by-move-offerer-read")
        moved.getJSONObject("game").put("revision", 6).put("stake", 2).put("nextDoubler", "white")
        val service = Service("draw-declined-by-double-offerer-read")
        service.answers(taken)
        val model = show(service)
        awaitHeadline("Black doubles to 2.")
        rule.onAllNodes(hasContentDescription("Draw declined", substring = true))
            .assertCountEquals(0)

        answer("Take").performClick()
        board.awaitStatus("Black to move. You took 2.")

        service.reads(moved)
        refresh(model)
        board.awaitStatus("Your move. Draw declined.")
    }

    /** The automatic decision replaces every draw message, on both phones (C73). */
    @Test
    fun aMoveThatTriggersAnAutomaticDoubleShowsOnlyThatDecision() {
        for ((offer, seat) in listOf(
            "draw-offer-moved" to "white",
            "draw-recipient-read-after-move" to "black"
        )) {
            val automatic = response("draw-closed-by-automatic")
            automatic.getJSONObject("game").put("seat", seat)
            val service = Service(offer)
            val model = show(service)
            rule.waitUntil(BoardHarness.TIMEOUT) {
                rule.onAllNodes(
                    hasContentDescription("offered a draw", substring = true)
                ).fetchSemanticsNodes().isNotEmpty()
            }
            service.reads(automatic)
            refresh(model)
            awaitHeadline("Automatic double")
            answer("Continue").assertIsEnabled()
            answer("Stop").assertIsEnabled()
            for (text in listOf("Draw declined", "offered a draw", "Accept draw")) {
                rule.onAllNodes(hasText(text, substring = true, ignoreCase = true))
                    .assertCountEquals(0)
                rule.onAllNodes(hasContentDescription(text, substring = true, ignoreCase = true))
                    .assertCountEquals(0)
            }
        }
    }

    /**
     * Leave match from More while an offer is open asks first; Keep playing changes nothing, and
     * confirming concedes without a game result (online-game#C56).
     */
    @Test
    fun eitherSeatCanLeaveTheMatchWhileAnOfferIsOpen() {
        for ((offer, seat, headline) in listOf(
            Triple("draw-offered", "white", "Your move"),
            Triple("draw-recipient-read", "black", "White offered a draw.")
        )) {
            val conceded = response("draw-concession")
            conceded.getJSONObject("game").put("seat", seat).getJSONObject("match")
                .getJSONObject("result").put("winner", if (seat == "white") "black" else "white")
            val service = Service(offer)
            service.answers(conceded)
            show(service)
            awaitHeadline(headline)

            leaveMatchFromMore()
            rule.onNodeWithText("Leave this match?").assertExists()
            board.keepPlaying()
            awaitHeadline(headline)
            assertEquals(0, service.sent.size)

            leaveMatchFromMore()
            rule.onNodeWithTag("confirm-action").performClick()
            assertEquals("leaveMatch", service.awaitSent().getString("kind"))
            awaitHeadline("You conceded the match")
            rule.onAllNodes(hasText("Draw agreed", substring = true)).assertCountEquals(0)
            rule.onAllNodes(hasText("offered a draw", substring = true)).assertCountEquals(0)
            answer("Play again").assertExists()
        }
    }

    /** Leaving the backgrounded app and coming back keeps the offer open. */
    @Test
    fun backgroundAndReturnKeepTheOpenOffer() {
        show(Service("draw-recipient-read"))
        board.awaitStatus(WHITE_OFFERS)

        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        board.awaitStatus(WHITE_OFFERS)
        assertCanAnswer()
    }

    /**
     * The service as the contract's fixtures answer it: each read replies with the latest set by
     * [reads], and each action with [answers].
     */
    private inner class Service(read: String, answer: String? = null) : ServiceTransport {
        val sent = CopyOnWriteArrayList<JSONObject>()

        @Volatile private var read: JSONObject = response(read)

        @Volatile private var answer: HttpResponse? = answer?.let {
            val status = JSONObject(fixture(it)).optInt("status", 200)
            HttpResponse(status, response(it).toString())
        }

        /** While true, reads get no reply. */
        @Volatile var fails = false

        @Volatile private var readOnceSent: JSONObject? = null

        fun reads(name: String) = reads(response(name))

        fun reads(reply: JSONObject) {
            read = reply
        }

        fun readsOnceSent(name: String) {
            readOnceSent = response(name)
        }

        fun answers(reply: JSONObject) {
            answer = HttpResponse(200, reply.toString())
        }

        /** Waits for the first action sent. */
        fun awaitSent(): JSONObject {
            rule.waitUntil(BoardHarness.TIMEOUT) { sent.isNotEmpty() }
            return sent.first()
        }

        override fun request(
            method: String,
            url: String,
            credential: String?,
            body: String?
        ): HttpResponse {
            if (method == "GET") {
                if (fails) throw IOException("no reply")
                return HttpResponse(200, read.toString())
            }
            sent += JSONObject(checkNotNull(body))
            readOnceSent?.let { read = it }
            return checkNotNull(answer)
        }
    }

    /** Reads the service now, as the next two-second refresh would. */
    private fun refresh(model: OnlineGameViewModel) {
        runBlocking { model.refresh() }
        rule.waitForIdle()
    }

    /** The captions under a draw offer to answer, which are read and announced by themselves. */
    private fun captions() = rule.onNodeWithTag("status-captions")

    private fun action(label: String) =
        rule.onNode(hasText(label) and hasAnyAncestor(hasTestTag("actions")))

    /** Waits for the band above's headline to read [text]. */
    private fun awaitHeadline(text: String) = rule.waitUntil(BoardHarness.TIMEOUT) {
        rule.onAllNodes(hasTestTag("status") and hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private var shown by mutableStateOf<OnlineGameViewModel?>(null)

    /** Opens the game over [transport], in place of any game open before it. */
    private fun show(transport: ServiceTransport): OnlineGameViewModel {
        val model = onlineGameViewModel(transport = transport)
        val first = shown == null
        rule.runOnUiThread { shown = model }
        if (first) {
            rule.setContent {
                CuteTheme { shown?.let { key(it) { OnlineGameScreen(it, onHome = {}) } } }
            }
        }
        return model
    }

    private fun response(name: String): JSONObject =
        JSONObject(fixture(name)).getJSONObject("response")

    private fun fixture(name: String): String =
        InstrumentationRegistry.getInstrumentation().context.assets.open("$name.json")
            .bufferedReader().use { it.readText() }

    private companion object {
        /** The offer as Black's phone announces it, before White moves and after (C58). */
        const val WHITE_OFFERS = "White offered a draw. White to move. " +
            "Accept draw: half a point each. Decline draw: play on. " +
            "A move or a double also declines it."
        const val WHITE_OFFERED_AND_MOVED = "White offered a draw. Your move. " +
            "Accept draw: half a point each. Decline draw: play on. " +
            "A move or a double also declines it."
        const val YOU_OFFERED =
            "Your move. You offered a draw. It stands until Black answers or moves."
        const val YOUR_TURN = "Your move. Or play on: a move or a double declines it."
        const val IDLE_MILLIS = 500L
    }
}
