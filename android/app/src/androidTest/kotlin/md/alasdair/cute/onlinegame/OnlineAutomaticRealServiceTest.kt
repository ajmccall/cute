package md.alasdair.cute.onlinegame

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Automatic doubles against a real service started from this branch, over the shared contract.
 * Each scenario is provisioned with its own database; the harness plays the setup moves through
 * the same API the app uses, so only the app's own steps are tapped on the board.
 */
@RunWith(AndroidJUnit4::class)
class OnlineAutomaticRealServiceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val preferenceName = "online-automatic-${UUID.randomUUID()}"
    private val store = PreferencesOnlineSeatStore(
        target.getSharedPreferences(preferenceName, Context.MODE_PRIVATE),
        target.dataDir.resolve("shared_prefs/$preferenceName.xml")
    )

    private lateinit var base: String
    private lateinit var gameId: String
    private lateinit var whiteCredential: String
    private lateinit var blackCredential: String
    private lateinit var client: OnlineServiceClient
    private lateinit var seat: OnlineSeat
    private lateinit var other: String

    @After fun cleanup() {
        target.deleteSharedPreferences(preferenceName)
        board.cleanUp()
    }

    @Test
    fun bothContinuingFromTheSeatThatIsNotOnTurnResumesAtTwiceTheStake() {
        open("autoContinueBoth", "white")
        playToOpeningMilestoneMinusOne()
        show()
        triggerInTheApp()
        assertDecisionShown(1, 2)

        answer("Continue")
        assertOwnAnswerOnly("continue")

        answerAsTheOtherSeat("continue")
        await("White chose Continue. Black chose Continue.")
        rule.onNodeWithText("Play continues for 2 points.").assertExists()
        rule.onNodeWithText("Stake: 2 points").assertExists()
        val resolved = state()
        assertEquals(Snapshot.State.Playing, resolved.state)
        assertEquals(2, resolved.stake)
        assertNull(resolved.pendingAutomatic)
        assertEquals(AutomaticOutcome.Outcome.BothContinued, resolved.automaticOutcome?.outcome)
        assertNull(resolved.result)
        rule.onNodeWithText("Automatic double").assertDoesNotExist()
    }

    @Test
    fun bothStoppingDrawsAtTheOldStakeAfterAPrivateFirstStop() {
        open("autoStopBoth", "black")
        show()
        triggerByHarness()
        assertDecisionShown(1, 2)

        answer("Stop")
        assertOwnAnswerOnly("stop")
        rule.onNodeWithText("Draw · Both stopped at automatic double").assertDoesNotExist()

        answerAsTheOtherSeat("stop")
        await("Draw · Both stopped at automatic double")
        rule.onNodeWithText("White chose Stop. Black chose Stop.").assertExists()
        rule.onNodeWithText("Each player earns ½ point.").assertExists()
        val resolved = state()
        assertEquals(Snapshot.State.Finished, resolved.state)
        assertEquals(1, resolved.stake)
        assertEquals(EndReason.BothStopped, resolved.result?.reason)
    }

    @Test
    fun theSeatContinuingAloneWinsTheOldStake() {
        open("autoWhiteContinues", "white")
        playToOpeningMilestoneMinusOne()
        show()
        triggerInTheApp()
        assertDecisionShown(1, 2)

        answer("Continue")
        assertOwnAnswerOnly("continue")
        answerAsTheOtherSeat("stop")

        await("White wins · Opponent stopped at automatic double")
        rule.onNodeWithText("White chose Continue. Black chose Stop.").assertExists()
        rule.onNodeWithText("White earns 1 point.").assertExists()
        rule.onNodeWithTag("square-e7").assertIsNotEnabled()
        assertEquals(EndReason.OpponentStopped, state().result?.reason)
    }

    @Test
    fun blackContinuingAloneWinsTheOldStakeWhenBlackAnswersFirst() {
        open("autoBlackContinues", "black")
        show()
        triggerByHarness()
        assertDecisionShown(1, 2)

        answer("Continue")
        assertOwnAnswerOnly("continue")
        answerAsTheOtherSeat("stop")

        await("Black wins · Opponent stopped at automatic double")
        rule.onNodeWithText("White chose Stop. Black chose Continue.").assertExists()
        rule.onNodeWithText("Black earns 1 point.").assertExists()
    }

    @Test
    fun anAnswerAfterTheOpponentsAnswerStillCounts() {
        open("autoAnswersSecond", "white")
        playToOpeningMilestoneMinusOne()
        show()
        triggerInTheApp()
        assertDecisionShown(1, 2)

        answerAsTheOtherSeat("stop")
        rule.waitUntil(10_000) { model?.uiState?.value?.game?.revision == 12L }
        // This seat has not answered, so it still sees only its own unanswered decision.
        rule.onNodeWithText("Continue for 2 points?").assertExists()
        rule.onNodeWithText("Continue").assertExists()
        rule.onNodeWithText("Black chose Stop.").assertDoesNotExist()
        rule.onNodeWithText("Waiting for your opponent to answer.").assertDoesNotExist()
        assertNull(state(mine = false).result)

        rule.onNodeWithText("Continue").performScrollTo().performClick()
        await("White wins · Opponent stopped at automatic double")
        rule.onNodeWithText("White chose Continue. Black chose Stop.").assertExists()
    }

    @Test
    fun bothAnswersFromOneDisplayedDecisionCountWithoutRefreshing() {
        open("autoConcurrent", "white")
        playToOpeningMilestoneMinusOne()
        show()
        triggerInTheApp()
        assertDecisionShown(1, 2)

        answerAsTheOtherSeat("stop")
        // The same displayed decision still offers this seat's choice, and the answer counts.
        rule.onNodeWithText("Continue").performScrollTo().performClick()

        await("White wins · Opponent stopped at automatic double")
        val resolved = state()
        assertEquals(1, resolved.stake)
        assertEquals(13L, resolved.revision)
    }

    @Test
    fun aLostReplyToTheTriggeringMoveRetriesIntoOneDecision() {
        open("autoLostMove", "white")
        val drop = AtomicBoolean(true)
        playToOpeningMilestoneMinusOne()
        show(droppingPosts(drop))
        board.awaitText("White to move")
        tap("f1", "e2")
        board.awaitText("Retry")
        rule.onNodeWithText("Automatic double").assertDoesNotExist()

        rule.onNodeWithText("Retry").performScrollTo().performClick()
        board.awaitText("Automatic double")

        val pending = state()
        assertEquals(Snapshot.State.AwaitingAutomatic, pending.state)
        assertEquals(11L, pending.revision)
        assertEquals(1, pending.pendingAutomatic?.currentStake)
        assertEquals(2, pending.pendingAutomatic?.proposedStake)
    }

    @Test
    fun aLostReplyToTheFirstAnswerRetriesIntoExactlyOneAnswer() {
        open("autoLostAnswer", "white")
        playToOpeningMilestoneMinusOne()
        show()
        triggerInTheApp()
        val drop = AtomicBoolean(true)
        show(droppingPosts(drop), reuse = true)
        board.awaitText("Automatic double")

        rule.onNodeWithText("Continue").performScrollTo().performClick()
        board.awaitText("Retry")
        rule.onNodeWithText("You chose Continue.").assertDoesNotExist()
        rule.onNodeWithText("Continue").assertIsNotEnabled()

        rule.onNodeWithText("Retry").performScrollTo().performClick()
        board.awaitText("You chose Continue.")
        assertOwnAnswerOnly("continue")
        assertEquals(12L, state().revision)
    }

    @Test
    fun aLostReplyToTheResolvingAnswerRetriesIntoExactlyOneAward() {
        open("autoLostResolve", "white")
        playToOpeningMilestoneMinusOne()
        show()
        triggerInTheApp()
        answerAsTheOtherSeat("stop")
        rule.waitUntil(10_000) { model?.uiState?.value?.game?.revision == 12L }

        val drop = AtomicBoolean(true)
        show(droppingPosts(drop), reuse = true)
        board.awaitText("Automatic double")
        rule.onNodeWithText("Continue").performScrollTo().performClick()
        board.awaitText("Retry")
        rule.onNodeWithText("White wins · Opponent stopped at automatic double")
            .assertDoesNotExist()

        rule.onNodeWithText("Retry").performScrollTo().performClick()
        await("White wins · Opponent stopped at automatic double")
        rule.onNodeWithText("White earns 1 point.").assertExists()
        val resolved = state()
        assertEquals(13L, resolved.revision)
        assertEquals(EndReason.OpponentStopped, resolved.result?.reason)
        assertEquals(2, resolved.award?.whiteHalves)
    }

    @Test
    fun reopeningKeepsThisSeatsOwnAnswerAndNeverTheOpponents() {
        open("autoRelaunch", "white")
        playToOpeningMilestoneMinusOne()
        show()
        triggerInTheApp()
        answer("Stop")
        assertOwnAnswerOnly("stop")

        show(reuse = true)
        await("You chose Stop.")
        rule.onNodeWithText("Waiting for your opponent to answer.").assertExists()
        rule.onNodeWithText("Black chose Stop.").assertDoesNotExist()
        rule.onNodeWithText("Continue").assertDoesNotExist()
    }

    @Test
    fun anUnreachableServiceKeepsTheDecisionAndRetryShowsItAgain() {
        open("autoUnreachable", "white")
        playToOpeningMilestoneMinusOne()
        val offline = AtomicBoolean(false)
        show(
            ServiceTransport { method, url, credential, body ->
                if (offline.get()) throw IOException("unreachable")
                HttpsServiceTransport().request(method, url, credential, body)
            }
        )
        triggerInTheApp()
        assertDecisionShown(1, 2)

        offline.set(true)
        await("Couldn’t confirm the latest game state.")
        rule.onNodeWithText("Continue").assertIsNotEnabled()

        offline.set(false)
        rule.onNodeWithText("Retry").performScrollTo().performClick()
        board.awaitText("Continue for 2 points?")
        rule.onNodeWithText("Continue").performClick()
        board.awaitText("You chose Continue.")
    }

    @Test
    fun stageOneAnswersThenStopsForTheServiceToRestart() {
        open("autoRestart", "white", deleteConfig = false)
        playToOpeningMilestoneMinusOne()
        show()
        triggerInTheApp()
        answer("Stop")
        assertOwnAnswerOnly("stop")
        show(reuse = true)
        await("You chose Stop.")
    }

    @Test
    fun stageTwoReopensAnAnsweredDecisionAfterTheServiceRestarted() {
        open("autoRestart", "white", deleteConfig = false)
        show()
        await("You chose Stop.")
        rule.onNodeWithText("Waiting for your opponent to answer.").assertExists()
        rule.onNodeWithText("Black chose Stop.").assertDoesNotExist()

        answerAsTheOtherSeat("continue")
        await("Black wins · Opponent stopped at automatic double")
        rule.onNodeWithText("White chose Stop. Black chose Continue.").assertExists()
    }

    @Test
    fun atThirtyTwoTheDecisionProposesSixtyFour() {
        open("autoStake32", "white")
        raiseTheStakeTo(5)
        show()
        playTheLastClearingMoveInTheApp()

        board.awaitText("Automatic double")
        rule.onNodeWithText("Continue for 64 points?").assertExists()
        rule.onNodeWithText("Stake: 32 points").assertExists()
        assertEquals(64, state().pendingAutomatic?.proposedStake)

        answer("Continue")
        answerAsTheOtherSeat("continue")
        await("Play continues for 64 points.")
        rule.onNodeWithText("Stake: 64 points").assertExists()
        rule.onNodeWithText("Maximum stake reached").assertExists()
    }

    @Test
    fun atSixtyFourAMilestonePromptsNothing() {
        open("autoStake64", "white")
        raiseTheStakeTo(6)
        show()
        playTheLastClearingMoveInTheApp()

        board.awaitText("Black to move")
        rule.onNodeWithText("Automatic double").assertDoesNotExist()
        rule.onNodeWithText("Stake: 64 points").assertExists()
        val after = state()
        assertEquals(Snapshot.State.Playing, after.state)
        assertNull(after.pendingAutomatic)
    }

    private fun open(flag: String, appColour: String, deleteConfig: Boolean = true) {
        assumeTrue(InstrumentationRegistry.getArguments().getString(flag) == "true")
        val file = target.filesDir.resolve("online-real-service-test.json")
        val json = try {
            JSONObject(file.readText())
        } finally {
            if (deleteConfig) check(file.delete())
        }
        base = json.getString("baseUrl")
        gameId = json.getString("gameId")
        whiteCredential = json.getString("credential")
        blackCredential = json.getString("blackCredential")
        client = OnlineServiceClient(base)
        val mine = if (appColour == "white") whiteCredential else blackCredential
        other = if (appColour == "white") blackCredential else whiteCredential
        seat = OnlineSeat(base, gameId, mine)
        board.enableAccessibilityChecks()
    }

    /** The board running the app's seat, over the real service or a fault-injecting transport. */
    private var model by mutableStateOf<OnlineGameViewModel?>(null)

    private fun show(
        transport: ServiceTransport = HttpsServiceTransport(),
        reuse: Boolean = false
    ) {
        if (reuse) {
            rule.runOnIdle { model = onlineGameViewModel(store, transport) }
        } else {
            store.save(seat)
            model = onlineGameViewModel(store, transport)
            rule.setContent {
                val shown = model
                if (shown != null) CuteTheme { OnlineGameScreen(shown) }
            }
        }
    }

    private fun droppingPosts(drop: AtomicBoolean): ServiceTransport {
        val real = HttpsServiceTransport()
        return ServiceTransport { method, url, credential, body ->
            val reply = real.request(method, url, credential, body)
            if (method == "POST" && drop.compareAndSet(true, false)) {
                throw IOException("reply deliberately dropped")
            }
            reply
        }
    }

    /** The board is already open on the position one move short of the milestone. */
    private fun triggerInTheApp() {
        board.awaitText("White to move")
        playTheLastClearingMoveInTheApp()
        board.awaitText("Automatic double")
    }

    private fun playTheLastClearingMoveInTheApp() {
        tap("f1", "e2")
    }

    private fun triggerByHarness() {
        playToOpeningMilestoneMinusOne()
        move(whiteCredential, "f1", "e2")
        board.awaitText("Automatic double")
    }

    private fun tap(from: String, to: String) {
        board.square(from).performScrollTo().performClick()
        board.square(to).performScrollTo().performClick()
    }

    private fun answer(choice: String) {
        rule.onNodeWithText(choice).performScrollTo().performClick()
        board.awaitText("You chose $choice.")
    }

    private fun answerAsTheOtherSeat(choice: String) {
        act(other, "answerAutomatic", answer = choice)
    }

    private fun assertDecisionShown(current: Int, proposed: Int) {
        board.awaitText("Continue for $proposed points?")
        rule.onNodeWithText("Stake: $current point").assertExists()
        rule.onNodeWithText("Continue").assertExists()
        rule.onNodeWithText("Stop").assertExists()
        rule.onNodeWithText("Offer double").assertDoesNotExist()
        rule.onNodeWithText("Resign").assertDoesNotExist()
        val pending = state()
        assertEquals(Snapshot.State.AwaitingAutomatic, pending.state)
        assertEquals(current, pending.pendingAutomatic?.currentStake)
        assertEquals(proposed, pending.pendingAutomatic?.proposedStake)
        assertNull(pending.result)
    }

    /** The contract's text for a transmitted answer, or null when nothing is committed. */
    private fun answerNamed(answer: AutomaticAnswer?) = when (answer) {
        AutomaticAnswer.Continue -> "continue"
        AutomaticAnswer.Stop -> "stop"
        null -> null
    }

    /** This seat's own answer is public to it, and the other seat still has no answer to read. */
    private fun assertOwnAnswerOnly(choice: String) {
        board.awaitText("You chose ${choice.replaceFirstChar { it.uppercase() }}.")
        rule.onNodeWithText("Waiting for your opponent to answer.").assertExists()
        rule.onNodeWithText("Continue").assertDoesNotExist()
        val mine = state(mine = true)
        assertEquals(choice, answerNamed(mine.pendingAutomatic?.yourAnswer))
        val theirs = state(mine = false)
        assertNull(theirs.pendingAutomatic?.yourAnswer)
        assertNull(theirs.result)
        assertNull(mine.result)
    }

    private fun await(text: String) {
        rule.waitUntil(10_000) {
            rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun state(mine: Boolean = true): Snapshot {
        val credential = if (mine) seat.credential else other
        val reply = client.getGame(gameId, credential)
        assertTrue(
            "read as ${if (mine) "this seat" else "the other seat"}",
            reply is ServiceReply.Game
        )
        return (reply as ServiceReply.Game).game
    }

    private fun move(credential: String, from: String, to: String): Snapshot {
        val reply = client.move(
            gameId,
            credential,
            MoveAction(UUID.randomUUID().toString(), state().revision, from, to)
        )
        assertTrue("move $from-$to", reply is ServiceReply.Game)
        return (reply as ServiceReply.Game).game
    }

    private fun act(credential: String, kind: String, answer: String? = null): Snapshot {
        val displayed = state()
        val reply = client.move(
            gameId,
            credential,
            MoveAction(
                actionId = UUID.randomUUID().toString(),
                expectedRevision = displayed.revision,
                kind = kind,
                decisionId = if (answer == null) null else displayed.pendingAutomatic?.decisionId,
                answer = answer
            )
        )
        assertTrue("action $kind", reply is ServiceReply.Game)
        return (reply as ServiceReply.Game).game
    }

    /** Ten legal opening moves that leave one knight or bishop square still to be cleared. */
    private fun playToOpeningMilestoneMinusOne() {
        val moves = listOf(
            whiteCredential to ("e2" to "e4"),
            blackCredential to ("a7" to "a6"),
            whiteCredential to ("d2" to "d4"),
            blackCredential to ("b8" to "c6"),
            whiteCredential to ("c1" to "g5"),
            blackCredential to ("g8" to "f6"),
            whiteCredential to ("b1" to "c3"),
            blackCredential to ("h7" to "h6"),
            whiteCredential to ("g1" to "f3"),
            blackCredential to ("g7" to "g6")
        )
        moves.forEach { (credential, squares) -> move(credential, squares.first, squares.second) }
        assertEquals(Snapshot.State.Playing, state().state)
    }

    /**
     * Voluntary offer and take [takes] times, with a move between each pair so the offerer
     * alternates, and the ten opening moves played out to one move short of the milestone.
     */
    private fun raiseTheStakeTo(takes: Int) {
        val fillers = listOf(
            whiteCredential to ("a2" to "a3"),
            blackCredential to ("b7" to "b6"),
            whiteCredential to ("b2" to "b3"),
            blackCredential to ("c7" to "c5"),
            whiteCredential to ("h2" to "h3"),
            blackCredential to ("d7" to "d6")
        )
        var offerer = whiteCredential
        repeat(takes) { index ->
            val taker = if (offerer == whiteCredential) blackCredential else whiteCredential
            act(offerer, "offerDouble")
            act(taker, "take")
            // The offerer keeps the turn; their move hands the next one to the new doubler.
            move(offerer, fillers[index].second.first, fillers[index].second.second)
            offerer = taker
        }
        assertEquals(1 shl takes, state().stake)
        if (state().position?.sideToMove == Side.Black) move(blackCredential, "e7", "e6")
        assertEquals(Side.White, state().position?.sideToMove)
        playToOpeningMilestoneMinusOne()
        assertEquals(1 shl takes, state().stake)
    }
}
