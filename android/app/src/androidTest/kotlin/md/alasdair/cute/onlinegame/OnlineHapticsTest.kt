package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.BoardHarness
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The haptics the running online board gives, over a stand-in service that answers as the
 * contract says: one for each move, double, take and decline, and none for anything else
 * (online-game#C76, C86).
 */
@RunWith(AndroidJUnit4::class)
class OnlineHapticsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)
    private val service = StandInService()
    private lateinit var model: OnlineGameViewModel
    private var open by mutableStateOf(true)

    @Before fun enableAccessibilityChecks() = board.enableAccessibilityChecks()

    @After
    fun cleanUp() {
        service.mayAnswer.countDown()
        board.cleanUp()
    }

    @Test
    fun c86_aTappedMoveGivesOneAsItsSquareIsChosen_andNoneWhenItIsConfirmed() {
        launch(playing()) { playing("e2e4") }
        holdReply()

        board.tap("e2")
        assertHaptics(0)
        board.tap("e4")
        assertHaptics(1)
        board.awaitStatus("Checking your action…")

        service.mayAnswer.countDown()
        awaitGame()
        assertHaptics(1)
    }

    @Test
    fun c76_c86_aDraggedMoveGivesOneAsItIsLetGo_andLiftingCarryingAndPuttingBackNone() {
        launch(playing()) { playing("e2e4") }
        holdReply()

        for (elsewhere in listOf("e5", "d2", "e2")) board.dragPiece("e2", to = elsewhere)
        board.dragPiece("e2", board.centreOf("strip-White"))
        board.holdPiece("e2", over = "e4")
        assertHaptics(0)
        board.letGo()
        assertHaptics(1)

        service.mayAnswer.countDown()
        awaitGame()
        assertHaptics(1)
    }

    @Test
    fun c86_aPromotionGivesOneAsItsPieceIsChosen_andNoneAsTheChoiceOpensOrIsCancelled() {
        launch(promoting())
        holdReply()

        board.tap("a7", "a8")
        board.awaitStatus("Promote pawn.")
        assertHaptics(0)
        board.tapText("Cancel: keep the pawn on a7")
        board.dragPiece("a7", to = "a8")
        board.awaitStatus("Promote pawn.")
        assertHaptics(0)

        rule.onNodeWithContentDescription("Knight").performClick()
        assertHaptics(1)
    }

    @Test
    fun c86_aMoveMadeWithAScreenReaderGivesOne() {
        launch(playing())
        holdReply()

        activate("e2")
        assertHaptics(0)
        activate("e4")
        assertHaptics(1)
    }

    /** The connection drops as the square is tapped, before the board shows it. */
    @Test
    fun c86_aMoveThatIsNotAcceptedGivesNone() {
        launch(playing())
        board.tap("e2")
        val e4 = board.square("e4").fetchSemanticsNode().config[SemanticsActions.OnClick].action

        rule.runOnUiThread {
            model.retry()
            checkNotNull(e4).invoke()
        }

        awaitGame()
        assertEquals(emptyList<JSONObject>(), service.posted.toList())
        assertHaptics(0)
    }

    @Test
    fun c86_aRejectedMoveGivesNoMore() {
        launch(playing()) { null }

        board.tap("e2", "e4")
        board.awaitStatus("Action not applied.")

        assertHaptics(1)
    }

    @Test
    fun c86_aRetriedMoveGivesNoMore() {
        launch(playing()) { playing("e2e4") }
        loseReply { board.tap("e2", "e4") }
        assertHaptics(1)

        board.tapText("Retry")
        awaitGame()

        assertHaptics(1)
    }

    /** Retry on the open board isn't a return, so what it brings has just happened. */
    @Test
    fun c86_aRetryThatBringsTheOpponentsMoveTooGivesOneForTheirs() {
        launch(playing()) { playing("e2e4", "e7e5") }
        loseReply { board.tap("e2", "e4") }
        assertHaptics(1)

        board.tapText("Retry")
        awaitGame()

        assertHaptics(2)
    }

    @Test
    fun c86_theOpponentsMoveGivesOneAsItArrives() {
        launch(playing("e2e4"))
        assertHaptics(0)
        arrive(playing("e2e4", "e7e5"))
        assertHaptics(1)
        arrive(playing("e2e4", "e7e5"))
        assertHaptics(1)
    }

    @Test
    fun c86_theOpponentsMoveThatEndsTheGameGivesOne() {
        launch(playing("f2f3", "e7e5", "g2g4"))

        arrive(playing("f2f3", "e7e5", "g2g4", "d8h4").wonBy("black", "checkmate"))

        assertHaptics(1)
    }

    /** The answers are private until both are in, so a haptic says nothing of theirs (C86). */
    @Test
    fun c86_aMoveThatTriggersAnAutomaticDoubleGivesOne_andNeitherAnswerGivesAny() {
        val decision = fixture("automatic-opponent-read")
        val answered = JSONObject(decision.toString())
        answered.getJSONObject("pendingAutomatic").put("yourAnswer", "continue")
        launch(beforeTheMilestone(decision)) { answered }

        arrive(decision)
        assertHaptics(1)
        rule.onNodeWithText("Continue").performScrollTo().performClick()
        awaitGame()
        assertHaptics(1)
        arrive(bothContinued(decision))
        assertHaptics(1)
    }

    @Test
    fun c86_theOpponentsMoveGivesOneWhileLookingBack_andTheArrowsNone() {
        launch(playing("e2e4", "e7e5", "g1f3"))
        repeat(2) { rule.onNodeWithContentDescription("Previous move").performClick() }
        rule.onNodeWithContentDescription("Next move").performClick()
        assertHaptics(0)

        arrive(playing("e2e4", "e7e5", "g1f3", "b8c6"))

        assertHaptics(1)
        board.assertSquare("b8", "b8, Black knight")
    }

    @Test
    fun c86_theOpponentsDoubleGivesOneAsItArrives() {
        launch(playing("e2e4", seat = Side.Black))

        arrive(playing("e2e4", "e7e5", seat = Side.Black).doubledBy("white"))

        assertHaptics(1)
    }

    @Test
    fun c86_theOpponentsTakeOfYourDoubleGivesOneAsItArrives() {
        launch(playing().doubledBy("white"))

        arrive(playing().takenBy("black"))
        assertHaptics(1)
        arrive(playing().takenBy("black"))
        assertHaptics(1)
    }

    @Test
    fun c86_theOpponentsDeclineOfYourDoubleGivesOneAsItArrives() {
        launch(playing().doubledBy("white"))

        arrive(playing().wonBy("white", "doubleDeclined"))
        assertHaptics(1)
        arrive(playing().wonBy("white", "doubleDeclined").readyFor("black"))
        assertHaptics(1)
    }

    @Test
    fun c86_theOpponentLeavingWhileYourDoubleWaitsGivesNone() {
        launch(playing().doubledBy("white"))

        arrive(playing().concededTo("white"))

        assertHaptics(0)
    }

    /** One for the gesture, and one for the opponent's take, which comes with the retry. */
    @Test
    fun c86_aRetriedDoubleGivesNoMore_untilTheOpponentsTakeComesWithIt() {
        launch(playing()) { playing().takenBy("black") }
        loseReply { board.doubleTapCube() }
        assertHaptics(1)

        board.tapText("Retry")
        awaitGame()

        assertHaptics(2)
    }

    @Test
    fun c86_theNextGameGivesNoneAsItStarts_andOneForItsFirstMove() {
        launch(playing("f2f3", "e7e5", "g2g4", "d8h4").wonBy("black", "checkmate"))

        arrive(playing(seat = Side.Black).put("id", NEXT_GAME))
        assertHaptics(0)
        arrive(playing("e2e4", seat = Side.Black).put("id", NEXT_GAME))
        assertHaptics(1)
    }

    /** The colours swap, and the opponent, now White, can have moved by the first update. */
    @Test
    fun c86_theNextGameThatComesWithTheOpponentsFirstMoveGivesOne() {
        launch(playing("f2f3", "e7e5", "g2g4", "d8h4").wonBy("black", "checkmate"))

        arrive(playing("e2e4", seat = Side.Black).put("id", NEXT_GAME))

        assertHaptics(1)
    }

    /** The board opens with that update, so it is where the board starts from. */
    @Test
    fun c86_theBoardThatFollowsTheWaitForAnOpponentGivesNone() {
        launch(playing(seat = Side.Black).put("state", "waiting"))
        arrive(playing("e2e4", seat = Side.Black))
        assertHaptics(0)
    }

    @Test
    fun c86_returningToTheAppGivesNoneForAMoveMadeWhileAway_andOneForTheNext() {
        launch(playing("e2e4", seat = Side.Black).put("legalMoves", moves("e7e5"))) {
            playing("e2e4", "e7e5", seat = Side.Black)
        }
        board.dragPiece("e7", to = "e5")
        awaitGame()
        board.haptics.clear()

        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        service.game = playing("e2e4", "e7e5", "g1f3", seat = Side.Black)
            .put("revision", 10).put("legalMoves", moves("b8c6"))
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        awaitGame()
        assertHaptics(0)

        // Your own reply, and theirs to it.
        answer { playing("e2e4", "e7e5", "g1f3", "b8c6", seat = Side.Black) }
        board.dragPiece("b8", to = "c6")
        awaitGame()
        assertHaptics(1)
        arrive(playing("e2e4", "e7e5", "g1f3", "b8c6", "f1b5", seat = Side.Black))
        assertHaptics(2)
    }

    @Test
    fun c86_openingTheBoardAgainGivesNoneForAMoveMadeWhileAway_andRepeatsNone() {
        launch(playing("e2e4"))
        rule.runOnIdle { open = false }
        service.game = playing("e2e4", "e7e5").put("revision", 10)
        rule.runOnIdle { open = true }
        awaitGame()
        assertHaptics(0)

        arrive(playing("e2e4", "e7e5").doubledBy("white"))
        arrive(playing("e2e4", "e7e5").takenBy("black"))
        assertHaptics(1)
        rule.runOnIdle { open = false }
        service.game = playing("e2e4", "e7e5").takenBy("black").put("revision", 20)
        rule.runOnIdle { open = true }
        awaitGame()
        assertHaptics(1)
    }

    /** A move whose reply was lost before the app closed, which is sent again on entry. */
    @Test
    fun c86_aSavedMoveSentAgainOnEntryGivesNone() {
        val saved = OnlineAction("action-1", 1, "e2", "e4", gameId = FIXTURE_GAME_ID)
        launch(
            playing(),
            MemoryPendingActionStore(SavedPendingAction(TEST_PLAYER_KEY, saved))
        ) { playing("e2e4", "e7e5") }

        assertEquals(1, service.posted.size)
        assertHaptics(0)
    }

    /** Your move's reply brings theirs too, while something else is over the app. */
    @Test
    fun c86_anUpdateThatCameWhileTheAppWasAwayIsNotGivenLater() {
        launch(playing()) { playing("e2e4", "e7e5") }
        holdReply()
        board.tap("e2", "e4")
        assertHaptics(1)

        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        service.mayAnswer.countDown()
        awaitGame()
        service.game = playing("e2e4", "e7e5").put("revision", 20)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        awaitGame()

        assertHaptics(1)
    }

    @Test
    fun c86_buttonsAndADrawOfferGiveNone_norDoesADeclineOrAResignation() {
        launch(playing()) { playing().offeringDraw("white") }
        rule.onNodeWithText("Offer draw").performClick()
        awaitGame()
        arrive(playing().put("offerDrawAvailable", false).put("drawDeclined", true))
        board.openMore()
        board.closeMore()
        board.tapText("Resign")
        board.keepPlaying()

        arrive(playing("e2e4").offeringDraw("black"))
        answer { playing("e2e4") }
        rule.onNodeWithText("Decline draw").performScrollTo().performClick()
        awaitGame()
        arrive(playing("e2e4").wonBy("white", "resignation"))
        answer { playing("e2e4").wonBy("white", "resignation").readyFor("white") }
        rule.onNodeWithText("Next game").performScrollTo().performClick()
        awaitGame()

        assertHaptics(0)
    }

    @Test
    fun c86_aLossOnTimeGivesNone() {
        launch(playing("e2e4"))

        arrive(playing("e2e4").wonBy("white", "outOfTime"))

        assertHaptics(0)
    }

    /** The answer buttons give none (local-game#C29), and nor does what they did. */
    @Test
    fun c86_takingWithTheButtonGivesNone_whenItIsConfirmedToo() {
        launch(playing("e2e4").doubledBy("black")) { playing("e2e4").takenBy("white") }

        rule.onNodeWithText("Take").performScrollTo().performClick()
        awaitGame()

        assertHaptics(0)
    }

    /** That the board has given [count] haptics since it opened, each the cube's own. */
    private fun assertHaptics(count: Int) {
        rule.waitForIdle()
        assertEquals(List(count) { HapticFeedbackType.Confirm }, board.haptics)
    }

    /** Opens the board on [game], where each action gets what [react] answers. */
    private fun launch(
        game: JSONObject,
        actions: PendingActionStore = MemoryPendingActionStore(),
        react: (JSONObject) -> JSONObject? = { null }
    ) {
        service.game = game
        answer(react)
        model = onlineGameViewModel(transport = service, actions = actions)
        board.show { if (open) OnlineGameScreen(model, onHome = {}) }
        awaitGame()
    }

    /** Answers each action from now with what [react] makes of it, as the game's next revision. */
    private fun answer(react: (JSONObject) -> JSONObject?) {
        service.react = { react(it)?.put("revision", service.game.getLong("revision") + 1) }
    }

    /** The service's game is [game] now, which an update brings to the open board. */
    private fun arrive(game: JSONObject) {
        service.game = game.put("revision", service.game.getLong("revision") + 1)
        rule.runOnUiThread { model.retry() }
        awaitGame()
    }

    /** Waits, at most five seconds, for the board to have the service's game. */
    private fun awaitGame() {
        rule.waitUntil(BoardHarness.TIMEOUT) {
            val shown = model.uiState.value
            shown.connection == Connection.Current &&
                shown.game?.id == service.game.getString("id") &&
                shown.game?.revision == service.game.getLong("revision")
        }
        rule.waitForIdle()
        board.read()
    }

    /** The next action's reply waits until the service may answer. */
    private fun holdReply() {
        service.mayAnswer = CountDownLatch(1)
    }

    /** Loses the reply to what [act] sends, and leaves the board to be retried. */
    private fun loseReply(act: () -> Unit) {
        service.offline = true
        act()
        board.awaitStatus("Last confirmed position. Can’t reach the game.")
        service.offline = false
    }

    /** Activates [square] as a screen reader does, without touching it. */
    private fun activate(square: String) =
        board.square(square).performSemanticsAction(SemanticsActions.OnClick)

    /** The game after [moves] from the opening position, such as `e2e4`, on [seat]'s phone. */
    private fun playing(vararg moves: String, seat: Side = Side.White): JSONObject =
        openingGame(seat)
            .put("revision", moves.size + 1L)
            .put("fen", POSITIONS.getValue(moves.joinToString(" ")))
            .put("moveHistory", moves(*moves))
            .also { if (moves.isNotEmpty()) it.put("legalMoves", JSONArray()) }

    private fun promoting() = playing().put("fen", "7k/P7/8/8/8/8/8/7K w - - 0 1")
        .put("legalMoves", moves("a7a8queen", "a7a8rook", "a7a8bishop", "a7a8knight"))

    /** This game with a double from [offerer] waiting for its answer. */
    private fun JSONObject.doubledBy(offerer: String) = put("state", "awaitingDouble")
        .put("legalMoves", JSONArray())
        .put("pendingDouble", between(offerer))

    /** This game after [taker] took the double at a stake of one. */
    private fun JSONObject.takenBy(taker: String) = put("stake", 2).put("nextDoubler", taker)

    /** This game with a draw offer from [offerer] open. */
    private fun JSONObject.offeringDraw(offerer: String) = put("offerDrawAvailable", false)
        .put("pendingDraw", between(offerer).put("offerId", FIXTURE_OFFER_ID))

    private fun between(offerer: String) = JSONObject().put("offerer", offerer)
        .put("responder", if (offerer == "white") "black" else "white")

    /** This game over, [winner] having won its point by [reason]. */
    private fun JSONObject.wonBy(winner: String, reason: String) = apply {
        val points = JSONObject().put("white", 0).put("black", 0).put(winner, 2)
        put("state", "betweenGames").put("legalMoves", JSONArray())
        put("offerDrawAvailable", false)
        put(
            "result",
            JSONObject().put("winner", winner).put("reason", reason)
                .put("awardHalfPoints", points)
        )
        getJSONObject("match").put("scoreHalfPoints", points)
            .put("ready", JSONObject().put("white", false).put("black", false))
    }

    private fun JSONObject.readyFor(side: String) =
        apply { getJSONObject("match").getJSONObject("ready").put(side, true) }

    /** This game left unfinished by [winner]'s opponent, who conceded the match. */
    private fun JSONObject.concededTo(winner: String) = apply {
        put("state", "matchOver").put("legalMoves", JSONArray()).put("offerDrawAvailable", false)
        getJSONObject("match")
            .put("result", JSONObject().put("winner", winner).put("reason", "concession"))
    }

    /** Black's phone just before White's move triggered the automatic [decision]. */
    private fun beforeTheMilestone(decision: JSONObject) = JSONObject(decision.toString())
        .put("revision", decision.getLong("revision") - 1)
        .put("state", "playing")
        .put("fen", "r1bqkb1r/1ppppp2/p1n2npp/6B1/8/2NPPN2/PPP2PPP/R2QKB1R w KQkq - 0 6")
        .put("pendingAutomatic", JSONObject.NULL)
        .also { game -> game.getJSONArray("moveHistory").let { it.remove(it.length() - 1) } }

    /** Black's phone once both chose Continue at the automatic [decision]. */
    private fun bothContinued(decision: JSONObject) = JSONObject(decision.toString())
        .put("state", "playing")
        .put("stake", 2)
        .put("pendingAutomatic", JSONObject.NULL)
        .put(
            "automaticOutcome",
            JSONObject()
                .put("decisionId", "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90")
                .put("currentStake", 1)
                .put("proposedStake", 2)
                .put("choices", JSONObject().put("white", "continue").put("black", "continue"))
                .put("outcome", "bothContinued")
        )

    /** The game in the contract's reply [name]. */
    private fun fixture(name: String): JSONObject = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open("$name.json")
            .bufferedReader().use { it.readText() }
    ).getJSONObject("response").getJSONObject("game")

    /** [moves], such as `e2e4` and `a7a8queen`, as the contract writes them. */
    private fun moves(vararg moves: String) = JSONArray(
        moves.map { move ->
            JSONObject().put("from", move.substring(0, 2)).put("to", move.substring(2, 4))
                .apply { if (move.length > 4) put("promotion", move.substring(4)) }
        }
    )

    private companion object {
        const val NEXT_GAME = "00000000-0000-4000-8000-000000000102"

        /** The positions these games reach, by their moves. */
        val POSITIONS = mapOf(
            "" to "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
            "e2e4" to "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1",
            "e2e4 e7e5" to "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2",
            "e2e4 e7e5 g1f3" to
                "rnbqkbnr/pppp1ppp/8/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2",
            "e2e4 e7e5 g1f3 b8c6" to
                "r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3",
            "e2e4 e7e5 g1f3 b8c6 f1b5" to
                "r1bqkbnr/pppp1ppp/2n5/1B2p3/4P3/5N2/PPPP1PPP/RNBQK2R b KQkq - 3 3",
            "f2f3 e7e5 g2g4" to
                "rnbqkbnr/pppp1ppp/8/4p3/6P1/5P2/PPPPP2P/RNBQKBNR b KQkq - 0 2",
            "f2f3 e7e5 g2g4 d8h4" to
                "rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3"
        )
    }
}
