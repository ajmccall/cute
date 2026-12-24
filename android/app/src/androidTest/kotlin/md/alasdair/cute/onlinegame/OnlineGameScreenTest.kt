package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.util.Collections
import kotlin.math.abs
import md.alasdair.cute.Fingers
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.localgame.data.MatchScore
import md.alasdair.cute.onlinegame.OnlineScreenStates.MOVE_SENT
import md.alasdair.cute.onlinegame.OnlineScreenStates.SHORT_PHONE
import md.alasdair.cute.onlinegame.OnlineScreenStates.atZero
import md.alasdair.cute.onlinegame.OnlineScreenStates.automatic
import md.alasdair.cute.onlinegame.OnlineScreenStates.automaticAt32
import md.alasdair.cute.onlinegame.OnlineScreenStates.bothContinued
import md.alasdair.cute.onlinegame.OnlineScreenStates.declined
import md.alasdair.cute.onlinegame.OnlineScreenStates.declinedEndingTheMatch
import md.alasdair.cute.onlinegame.OnlineScreenStates.doubledTo64
import md.alasdair.cute.onlinegame.OnlineScreenStates.drawDeclined
import md.alasdair.cute.onlinegame.OnlineScreenStates.drawDeclinedInCheck
import md.alasdair.cute.onlinegame.OnlineScreenStates.inCheck
import md.alasdair.cute.onlinegame.OnlineScreenStates.lostOnTime
import md.alasdair.cute.onlinegame.OnlineScreenStates.matchWon
import md.alasdair.cute.onlinegame.OnlineScreenStates.mated
import md.alasdair.cute.onlinegame.OnlineScreenStates.promoting
import md.alasdair.cute.onlinegame.OnlineScreenStates.stopped
import md.alasdair.cute.onlinegame.OnlineScreenStates.stoppedAlone
import md.alasdair.cute.onlinegame.OnlineScreenStates.theirMove
import md.alasdair.cute.onlinegame.OnlineScreenStates.theyDoubled
import md.alasdair.cute.onlinegame.OnlineScreenStates.theyOfferedDraw
import md.alasdair.cute.onlinegame.OnlineScreenStates.theyOfferedDrawThenChecked
import md.alasdair.cute.onlinegame.OnlineScreenStates.theyOfferedDrawWhilePromoting
import md.alasdair.cute.onlinegame.OnlineScreenStates.tookInCheckAfterBothContinued
import md.alasdair.cute.onlinegame.OnlineScreenStates.wonByConcession
import md.alasdair.cute.onlinegame.OnlineScreenStates.youAreReady
import md.alasdair.cute.onlinegame.OnlineScreenStates.youDoubled
import md.alasdair.cute.onlinegame.OnlineScreenStates.youOfferedDraw
import md.alasdair.cute.onlinegame.OnlineScreenStates.youOfferedDrawThenChecked
import md.alasdair.cute.onlinegame.OnlineScreenStates.yourMove
import md.alasdair.cute.ui.theme.CuteTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The online game screen from White's phone, in each state the service and the connection can
 * put it in (online-game#C36 to C38, C40): the board that never moves (local-game#C30), the
 * stacked layout on a short phone (local-game#C35), the resign confirmation over the board,
 * More (local-game#C33, online-game#C37) and the tap safeguard (local-game#C32). The screen is
 * driven by the state it is given, with accessibility checks on every action.
 */
@RunWith(AndroidJUnit4::class)
class OnlineGameScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)
    private val fingers = Fingers(rule)
    private val calls = Collections.synchronizedList(mutableListOf<String>())
    private var state by mutableStateOf(OnlineGameState())
    private var viewport by mutableStateOf<DpSize?>(null)

    /** The names on both Seats in every state this test shows, or the states' own. */
    private var names: SeatNames? = null

    /** What the screen does when an answer to a double is sent: nothing, unless a test says. */
    private var onAnswerDouble: (Boolean) -> Unit = {}

    @Before fun checkAccessibility() = board.enableAccessibilityChecks()

    @After fun cleanUp() = board.cleanUp()

    @Test
    fun c30_theBoardKeepsItsPlaceAndSizeInEveryOnlineState() {
        launch(yourMove())
        assertBoardNeverMoves()
    }

    @Test
    fun c30_c35_onAShortPhone_theBoardKeepsItsPlaceInEveryOnlineState() {
        launch(yourMove(), SHORT_PHONE)
        assertBoardNeverMoves()
    }

    /**
     * At the shortest height that still lays the bands round the board, the band above has no
     * room to spare beyond what it reserves, so a state that needs more would move the board.
     * The longest names make the opponent's readiness its longest.
     */
    @Test
    fun c30_atTheTightestHeightThatDoesNotStack_theBoardKeepsItsPlaceInEveryOnlineState() {
        names = SeatNames(OnlineScreenStates.LONG_WHITE, OnlineScreenStates.LONG_BLACK)
        launch(yourMove(), REFERENCE_WIDTH_VIEWPORT)
        viewport = tightestUnstacked()
        assertBoardNeverMoves()
    }

    /**
     * On a 411 × 914 phone with a camera cutout, every message ends above the opponent's strip
     * and every answer row ends on the screen, with nothing scrolled (online-game#C85): the
     * longest of each, at the highest stakes and with the longest names. The move arrows share
     * the actions row in all of them (online-game#C36).
     */
    @Test
    fun c85_onA411By914Phone_everyMessageAndItsAnswersAreInViewRoundTheBoard() {
        names = SeatNames(OnlineScreenStates.LONG_WHITE, OnlineScreenStates.LONG_BLACK)
        launch(yourMove(), SMALLEST_UNSTACKED_PHONE)
        val check = { name: String, last: String ->
            val message = bounds(board.status())
            assertTrue("$name: on the screen", message.top >= 0f)
            assertTrue("$name: above the board", message.bottom <= bounds(strip(Side.Black)).top)
            val button = bounds(rule.onNode(hasText(last) and hasClickAction()))
            val room = px(SMALLEST_UNSTACKED_PHONE.height.value) - button.bottom
            assertTrue("$name: $last ends $room above the edge", room >= 0f)
            for (arrow in listOf("Previous move", "Next move")) {
                rule.onNodeWithContentDescription(arrow).assertIsDisplayed()
            }
        }

        show(tookInCheckAfterBothContinued())
        check("check, a take and both continued", "More")
        show(doubledTo64())
        check("a double to answer", "Decline")
        show(doubledTo64().copy(actionRejected = true))
        check("a rejected action over a double", "Decline")
        show(theyOfferedDrawThenChecked().copy(actionRejected = true))
        check("a rejected action over a draw offer in check", "Decline draw")
        for (rejected in listOf(false, true)) {
            show(automaticAt32(answer = null).copy(actionRejected = rejected))
            check("an automatic double, rejected $rejected", "Stop")
            show(automaticAt32(AutomaticAnswer.Continue).copy(actionRejected = rejected))
            check("an answered automatic double, rejected $rejected", "More")
            show(stoppedAlone(theyAreReady = false).copy(actionRejected = rejected))
            check("a result, rejected $rejected", "Leave match")
        }
        show(stoppedAlone(theyAreReady = true))
        check("a result with the opponent ready", "Leave match")
        show(youAreReady())
        check("waiting for the next game", "Leave match")
        show(yourMove().copy(connection = Connection.Disconnected))
        check("offline", "Retry")
    }

    /** Captions share one line in order, and a rejected action takes the eyebrow's place (C38). */
    @Test
    fun c38_c85_sharedCaptionsAndARejectedAutomaticDoubleAreShownAndReadInOrder() {
        launch(tookInCheckAfterBothContinued())
        board.awaitStatus("Your move. Check. Black took 4. Both continued.")
        assertInBand("CHECK · BLACK TOOK 4 · BOTH CONTINUED")

        show(automatic(answer = null).copy(actionRejected = true))
        board.awaitStatus(
            "Action not applied. Automatic double. If only one of you continues, they win " +
                "1 point. Continue: both continue: play for 2 points. Stop: both stop: draw, " +
                "half a point each."
        )
        assertInBand("ACTION NOT APPLIED.")
    }

    /**
     * The answers to a double and an automatic double are shown without point units and read with
     * them, after their label (online-game, Interface text). The button has no description of its
     * own, which TalkBack would read in place of the label.
     */
    @Test
    fun theAnswersAreShownWithoutPointUnitsAndReadWithThem() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val check = { label: String, shown: String, read: String ->
            answer(label).assertTextEquals(label, shown)
            // TalkBack's tree follows the screen a moment later.
            val button = device.wait(
                Until.findObject(By.clickable(true).hasDescendant(By.text(label))),
                BoardHarness.TIMEOUT
            )
            assertEquals(label, null, button.contentDescription)
            val parts = button.children.mapNotNull { it.contentDescription ?: it.text }
            assertEquals(listOf(label, read), parts)
        }

        launch(theyDoubled())
        check("Take", "Play for 2", "Play for 2 points")
        check("Decline", "Lose 1", "Lose 1 point")
        show(automatic(answer = null))
        check("Continue", "Both continue: play for 2", "Both continue: play for 2 points")
        check("Stop", "Both stop: draw, ½ each", "Both stop: draw, half a point each")
    }

    @Test
    fun c35_onAShortPhone_bothBandsStackBelowTheFullWidthBoard_theActionsRightUnderYourStrip() {
        launch(yourMove(), SHORT_PHONE)

        val top = bounds(strip(Side.Black))
        val frame = bounds(rule.onNodeWithTag("board"))
        val bottom = bounds(strip(Side.White))
        val resign = bounds(rule.onNodeWithText("Resign"))
        val more = bounds(rule.onNodeWithText("More"))
        assertEquals("the opponent's strip opens the screen", 0f, top.top, 1f)
        assertEquals(
            "the board is never shrunk",
            px(SHORT_PHONE.width.value),
            frame.width + 2 * px(6f),
            1f
        )
        assertTrue("your strip under the board", bottom.top >= frame.bottom)
        assertTrue(
            "the actions row right under your strip",
            resign.top - bottom.bottom in 0f..px(12f)
        )
        assertTrue(
            "Resign and More in one row",
            resign.top == more.top && resign.right <= more.left
        )
        assertTrue(
            "the band above under the actions row",
            bounds(board.status()).top >= resign.bottom
        )
        assertTrue("the actions on the first screen", more.bottom <= px(SHORT_PHONE.height.value))
    }

    @Test
    fun c35_c36_onAShortPhone_aDoubleArrivesBelowTheFirstScreen_lockedBoardAndCentreCubeShowIt() {
        launch(theirMove(), SHORT_PHONE)
        val before = place()

        show(theyDoubled())
        board.awaitStatus(
            "Black doubles to 2. Take: play for 2 points. Decline: lose 1 point."
        )

        assertEquals("nothing moves or scrolls", before, place())
        val frame = bounds(rule.onNodeWithTag("board"))
        assertTrue("the board on the first screen", frame.bottom <= px(SHORT_PHONE.height.value))
        val cube = bounds(board.cube())
        assertTrue(
            "the cube in the board's centre",
            abs(cube.center.x - frame.center.x) < 1f && abs(cube.center.y - frame.center.y) < 1f
        )
        rule.onNodeWithText("Resign").assertIsNotEnabled()
        rule.onNodeWithText("More").assertIsEnabled()
        rule.waitUntil(BoardHarness.TIMEOUT) {
            runCatching { board.status().assertIsFocused() }.isSuccess
        }
        board.status().assert(readFirst())
        val status = bounds(board.status())
        assertTrue(
            "the answers after the band above",
            bounds(answer("Take")).top >= status.bottom &&
                bounds(answer("Decline")).top >= status.bottom
        )
        assertEquals("nothing scrolled by itself", before, place())
    }

    @Test
    fun c35_onAShortPhone_anAutomaticDoubleShowsAsTheLockedBoard_andItsChoicesFollowTheBand() {
        launch(yourMove(), SHORT_PHONE)
        val before = place()

        show(automatic(answer = null))
        board.awaitStatus(
            "Your choice is private. Automatic double. If only one of you continues, they win " +
                "1 point. Continue: both continue: play for 2 points. Stop: both stop: draw, " +
                "half a point each."
        )

        assertEquals(before, place())
        board.cube().assertContentDescriptionEquals(
            "Doubling cube at 1, free, about to double automatically."
        )
        board.status().assert(readFirst())
        assertTrue(bounds(answer("Continue")).top >= bounds(board.status()).bottom)
        rule.onNodeWithText("Resign").assertIsNotEnabled()
    }

    @Test
    fun c30_resignAsksFirstOverTheBoard_andKeepPlayingOrBackChangesNothing() {
        launch(yourMove(stake = 2))
        val frame = bounds(rule.onNodeWithTag("board"))

        rule.onNodeWithText("Resign").performClick()

        val panel = bounds(rule.onNodeWithTag("confirmation"))
        assertEquals(
            "the confirmation's top is 104 below the frame's top",
            frame.top - px(6f) + px(104f),
            panel.top,
            px(1f)
        )
        assertEquals("inset 24 from the screen's edges", px(24f), panel.left, 1f)
        inConfirmation("RESIGN").assertIsDisplayed()
        inConfirmation("Resign as White?").assertIsDisplayed()
        inConfirmation("Black wins 2 points and the game.").assertIsDisplayed()
        rule.onNodeWithTag("confirm-action").assertTextEquals("Resign")
        // The game actions, the cube and the board wait while it is open.
        actionButton("Resign").assertIsNotEnabled()
        board.square("e2").assertIsNotEnabled()
        board.assertCubeAction("Offer double", present = false)

        board.keepPlaying()
        rule.onNodeWithTag("confirmation").assertDoesNotExist()
        rule.onNodeWithText("Resign").performClick()
        rule.onNodeWithTag("confirmation").assertIsDisplayed()
        back()
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(hasTestTag("confirmation")).fetchSemanticsNodes().isEmpty()
        }
        assertEquals(emptyList<String>(), calls.toList())
        actionButton("Resign").assertIsEnabled()

        rule.onNodeWithText("Resign").performClick()
        board.confirm()
        rule.runOnIdle { assertEquals(listOf("resign"), calls.toList()) }
        rule.onNodeWithTag("confirmation").assertDoesNotExist()
    }

    /**
     * A resignation belongs to its game: what the opponent plays, offers or answers while you
     * are asked leaves the question open, and confirming then resigns (online-game#C46).
     */
    @Test
    fun c46_theResignConfirmationStaysOpenThroughAMoveAnOfferAndAnAnswer() {
        launch(theirMove())
        actionButton("Resign").assertIsEnabled().performClick()

        for (next in listOf(
            yourMove(),
            theyOfferedDraw(),
            theyOfferedDrawThenChecked(),
            youOfferedDraw(),
            drawDeclined()
        ).mapIndexed { index, it -> it.copy(game = it.game?.copy(revision = index + 2L)) }) {
            show(next)
            inConfirmation("Resign as White?").assertIsDisplayed()
        }
        rule.runOnIdle { assertEquals(emptyList<String>(), calls.toList()) }
        board.confirm()
        rule.runOnIdle { assertEquals(listOf("resign"), calls.toList()) }
    }

    /** A decision to make, or the result, closes the question without resigning (C46). */
    @Test
    fun c46_theResignConfirmationClosesForADoubleAnAutomaticDoubleAndTheResult() {
        launch(theirMove())
        for (next in listOf(theyDoubled(), automatic(answer = null), declined())) {
            show(theirMove())
            actionButton("Resign").assertIsEnabled().performClick()
            rule.onNodeWithTag("confirmation").assertIsDisplayed()

            show(next)
            rule.onNodeWithTag("confirmation").assertDoesNotExist()
            if (next.game?.result != null) {
                actionButton("Resign").assertDoesNotExist()
            } else {
                actionButton("Resign").assertIsNotEnabled()
            }
            show(theirMove())
            rule.onNodeWithTag("confirmation").assertDoesNotExist()
        }
        rule.runOnIdle { assertEquals(emptyList<String>(), calls.toList()) }
    }

    @Test
    fun c37_c33_moreShowsAutomaticDoublesAlwaysOn_withNoSwitch_thenAbout_andFocusReturnsToMore() {
        launch(theyDoubled())

        rule.onNodeWithText("More").performClick()

        rule.onNodeWithTag("more-title").assertTextEquals("More").assertIsFocused()
        val order = listOf(
            "SETTINGS",
            "Automatic doubles",
            "THIS MATCH",
            "Leave match",
            "HELP",
            "About Chess Up to 11"
        ).map { screenBounds(inSheet(it)) }
        assertTrue(
            "Settings, then This match, then Help, with About nearest the bottom edge",
            order.zipWithNext().all { (above, below) -> above.top < below.top }
        )
        inSheet("Automatic doubles")
            .assert(hasText("Always on in online games."))
            .assert(hasText("ALWAYS ON"))
        rule.onAllNodes(isToggleable() and hasAnyAncestor(hasTestTag("more")))
            .assertCountEquals(0)
        inSheet("Leave match").assert(hasText("Asks first. You lose the match."))
        rule.onAllNodes(hasText("New match")).assertCountEquals(0)

        inSheet("About Chess Up to 11").performClick()
        rule.onNodeWithContentDescription("Chess Up to 11").assertIsDisplayed()
        back()
        rule.waitUntil(BoardHarness.TIMEOUT) {
            runCatching { rule.onNodeWithTag("more-title").assertIsDisplayed() }.isSuccess
        }
        rule.onNodeWithText("Done").performClick()

        rule.onNodeWithTag("more").assertDoesNotExist()
        actionButton("More").assertIsFocused()
        rule.onNodeWithText("Take", substring = true).assertIsEnabled()
    }

    /**
     * Leave match in More closes More and asks first over the board; Keep playing changes
     * nothing. It pauses while disconnected, and a More that is open as the match ends has no
     * This match (online-game#C36, C37, C38, C47).
     */
    @Test
    fun c37_c47_leaveMatchInMoreAsksFirstOverTheBoard_andIsGoneAtMatchOver() {
        launch(theirMove())
        val boardBefore = screenBounds(rule.onNodeWithTag("board"))

        rule.onNodeWithText("More").performClick()
        inSheet("Leave match").performClick()
        rule.onNodeWithTag("more").assertDoesNotExist()
        inConfirmation("Leave this match?").assertExists()
        assertEquals(boardBefore, screenBounds(rule.onNodeWithTag("board")))
        board.keepPlaying()
        rule.onNodeWithTag("confirmation").assertDoesNotExist()
        assertEquals(emptyList<String>(), calls.toList())

        rule.onNodeWithText("More").performClick()
        inSheet("Leave match").performClick()
        rule.onNodeWithTag("confirm-action").performClick()
        rule.runOnIdle { assertEquals(listOf("leave"), calls.toList()) }

        // Paused while the connection can't confirm it, as the game actions are (C38).
        show(theirMove().copy(connection = Connection.Disconnected))
        rule.onNodeWithText("More").performClick()
        inSheet("Leave match").assertIsNotEnabled()

        show(matchWon())
        rule.onAllNodes(hasText("THIS MATCH")).assertCountEquals(0)
        rule.onAllNodes(hasText("Leave match") and hasAnyAncestor(hasTestTag("more")))
            .assertCountEquals(0)
    }

    /** Resign names the match when the opponent's award would end it (online-game#C46). */
    @Test
    fun c46_resignSaysTheMatchWhenTheAwardWouldEndIt() {
        val nearTheEnd = yourMove(stake = 2).let { state ->
            state.copy(
                game = state.game?.copy(
                    match = state.game.match.copy(
                        score = MatchScore(whiteHalves = 0, blackHalves = 26)
                    )
                )
            )
        }
        launch(nearTheEnd)

        rule.onNodeWithText("Resign").performClick()
        inConfirmation("Resign as White?").assertIsDisplayed()
        inConfirmation("Black wins 2 points and the match.").assertIsDisplayed()
        board.keepPlaying()
        rule.runOnIdle { assertEquals(emptyList<String>(), calls.toList()) }
    }

    @Test
    fun c38_anUnconfirmedMoveIsMarkedOnItsNewSquare_andYourStripSaysNotConfirmed() {
        launch(yourMove())

        show(
            yourMove().copy(
                connection = Connection.ActionPending,
                unconfirmedAction = MOVE_SENT
            )
        )

        board.awaitStatus("Checking your action…")
        board.assertSquare("e2", "e2, Empty")
        board.assertSquare("e4", "e4, White pawn", "Not confirmed")
        board.square("d2").assertIsNotEnabled()
        rule.onNode(
            hasContentDescription("Not confirmed") and hasAnyAncestor(hasTestTag("strip-White"))
        ).assertExists()
        actionButton("Resign").assertIsNotEnabled()
    }

    @Test
    fun c38_offlineSaysTheLastConfirmedPosition_pausesEverything_andOffersRetryInTheAnswerRow() {
        launch(yourMove())

        show(yourMove().copy(connection = Connection.Disconnected))

        board.awaitStatus("Last confirmed position. Can’t reach the game.")
        rule.onNode(
            hasContentDescription("Paused") and hasAnyAncestor(hasTestTag("strip-White"))
        ).assertDoesNotExist()
        actionButton("Resign").assertIsNotEnabled()
        board.square("e2").assertIsNotEnabled()
        board.assertCubeAction("Offer double", present = false)
        assertTrue(bounds(rule.onNodeWithText("Retry")).top >= bounds(actionButton("More")).bottom)
        rule.onNodeWithText("Retry").performClick()
        rule.runOnIdle { assertEquals(listOf("retry"), calls.toList()) }
    }

    @Test
    fun c38_aRejectedActionIsSaidOverThePositionAsItWas_andPlayGoesOn() {
        launch(yourMove())

        show(yourMove().copy(actionRejected = true))

        board.awaitStatus("Action not applied.")
        board.assertSquare("e2", "e2, White pawn")
        board.square("e2").assertIsEnabled()
        actionButton("Resign").assertIsEnabled()
    }

    /**
     * The board gives screen readers one summary from your seat, your colour at the bottom and
     * the headline as the band above says it, then each square (C40, local-game#C37).
     */
    @Test
    fun c40_theBoardGivesOneSummaryFromYourSeat_thenEachSquare() {
        launch(yourMove())
        rule.onNodeWithTag("board").assertContentDescriptionEquals(
            "Board, White at the bottom. Your move. Every piece on its starting square."
        )

        show(theirMove())
        rule.onNodeWithTag("board").assertContentDescriptionEquals(
            "Board, White at the bottom. Black to move. " +
                "White pawn on e4; every other piece on its starting square."
        )
        board.assertSquare("e4", "e4, White pawn")

        show(theyDoubled())
        rule.onNodeWithTag("board").assertContentDescriptionEquals(
            "Board, White at the bottom. Black doubles to 2. " +
                "White pawn on e4; every other piece on its starting square."
        )
    }

    /**
     * Check is the caption under your turn, read with it, and the checked king's square is
     * marked and announced In check; a mated king keeps the mark on the result (C40,
     * local-game#C38).
     */
    @Test
    fun c40_checkMarksTheKingsSquare_andAMatedKingKeepsItsMark() {
        launch(inCheck())
        board.status().assertTextEquals("Your move")
        board.status().assertContentDescriptionEquals("Your move. Check.")
        board.assertSquare("e1", "e1, White king", "In check")
        board.assertSquare("e8", "e8, Black rook")

        show(yourMove())
        board.assertSquare("e1", "e1, White king")

        show(mated())
        board.status().assertTextEquals("Black wins 1 point")
        board.assertSquare("g1", "g1, White king", "In check")
    }

    /**
     * When the refresh after a rejection lands on a double to answer or on the result, that
     * keeps its headline and the rejection is said under it, and announced with it (C38).
     */
    @Test
    fun c38_aRejectionTheRefreshLandsOnADoubleOrAResultOn_isSaidUnderItsHeadline() {
        launch(yourMove())

        show(theyDoubled().copy(actionRejected = true))
        board.status().assertTextEquals("Black doubles to 2.")
        board.status().assert(hasContentDescription("Action not applied.", substring = true))
        answer("Take").assertIsEnabled()

        show(declined().copy(actionRejected = true))
        board.status().assertTextEquals("Black wins 1 point")
        board.status().assert(hasContentDescription("Action not applied.", substring = true))
    }

    @Test
    fun c32_aTouchHeldOnResignAsItComesLive_doesNotActWhenItLifts_butAFreshTapDoes() {
        launch(youDoubled())
        val held = fingers.now()

        fingers.down(0, bounds(actionButton("Resign")).center, held)
        show(yourMove())
        actionButton("Resign").assertIsEnabled()
        fingers.up(0, fingers.now())

        rule.onNodeWithTag("confirmation").assertDoesNotExist()
        // A tap of its own, once a double-tap's time has passed, acts at once.
        fingers.tap(bounds(actionButton("Resign")).center, fingers.now() + 400)
        rule.onNodeWithTag("confirmation").assertIsDisplayed()
    }

    @Test
    fun c32_theSecondTapOfADoubleTapOnDecline_doesNotActOnHomeInItsPlace() {
        launch(theyDoubled())
        // The service's reply, as the screen gets it, straight after the tap.
        onAnswerDouble = { take -> if (!take) state = declinedEndingTheMatch() }
        val decline = bounds(answer("Decline"))
        val at = Offset(decline.center.x, decline.bottom - px(12f))
        val first = fingers.now()

        fingers.tap(at, first)
        board.awaitStatus("Game over. You lost the match. You declined the double.")
        assertTrue(
            "Home is where Decline was",
            bounds(rule.onNodeWithText("Home")).contains(at)
        )
        val second = first + Fingers.TAP_MILLIS + 120
        fingers.tap(at + Offset(2f, 1f), second)

        rule.runOnIdle { assertEquals(listOf("decline"), calls.toList()) }
        // A tap of its own, once a double-tap's time has passed since the ignored tap lifted,
        // acts at once. Counted from that lift, not from now: the app can get here sooner.
        fingers.tap(at, maxOf(fingers.now(), second + Fingers.TAP_MILLIS) + 400)
        rule.runOnIdle { assertEquals(listOf("decline", "home"), calls.toList()) }
    }

    /**
     * Steps through each state the online board shows, from your move to the result, and
     * checks the board's frame is where it was, at the same size, in every one.
     */
    private fun assertBoardNeverMoves() {
        board.awaitStatus("Your move.")
        val start = place()
        val check = { name: String -> assertEquals(name, start, place()) }

        board.square("e2").performClick()
        check("a piece selected")
        show(yourMove().copy(game = yourMove().game?.copy(revision = 2)))
        show(youDoubled())
        check("you doubled, waiting")
        show(theyDoubled())
        check("a double to answer")
        show(automatic(answer = null))
        check("an automatic double")
        show(automatic(answer = AutomaticAnswer.Continue))
        check("after you answer")
        show(bothContinued())
        check("both continued")
        show(inCheck())
        check("check")
        show(promoting())
        board.square("a7").performClick()
        board.square("a8").performClick()
        rule.onNodeWithTag("promotion").assertExists()
        check("promotion")
        // Back cancels it, as Cancel does, without scrolling to Cancel below the first screen.
        back()
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(hasTestTag("promotion")).fetchSemanticsNodes().isEmpty()
        }
        show(yourMove())
        rule.onNodeWithText("Resign").performClick()
        rule.onNodeWithTag("confirmation").assertExists()
        check("the resign confirmation")
        board.keepPlaying()
        rule.onNodeWithText("More").performClick()
        rule.onNodeWithTag("more").assertExists()
        check("More")
        rule.onNodeWithText("Done").performClick()
        show(yourMove().copy(connection = Connection.Disconnected))
        check("offline")
        show(atZero().copy(connection = Connection.Disconnected))
        check("offline, with your Clock at zero")
        show(yourMove().copy(connection = Connection.Checking))
        check("checking")
        show(
            yourMove().copy(
                connection = Connection.ActionPending,
                unconfirmedAction = MOVE_SENT
            )
        )
        check("an unconfirmed move")
        show(yourMove().copy(actionRejected = true))
        check("a rejected action")
        show(theyDoubled().copy(actionRejected = true))
        check("a rejected action over a double to answer")
        show(declined().copy(actionRejected = true))
        check("a rejected action over the result")
        show(declined())
        check("a finished game")
        show(stopped())
        check("an automatic double's result")
        show(lostOnTime())
        check("a loss on time")
        show(theirMove().copy(seat = Side.Black))
        check("the first move, from Black's phone")
        show(tookInCheckAfterBothContinued())
        check("in check after a take, with both continued")
        show(youOfferedDraw())
        check("you offered a draw")
        show(youOfferedDrawThenChecked())
        check("you offered a draw, then moved")
        show(theyOfferedDraw())
        check("a draw offer to answer")
        show(theyOfferedDraw().copy(actionRejected = true))
        check("a rejected action over a draw offer to answer")
        show(theyOfferedDrawThenChecked())
        check("a draw offer to answer on your turn in check")
        show(theyOfferedDrawWhilePromoting())
        board.square("a7").performClick()
        board.square("a8").performClick()
        rule.onNodeWithTag("promotion").assertExists()
        check("promotion with a draw offer to answer")
        back()
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(hasTestTag("promotion")).fetchSemanticsNodes().isEmpty()
        }
        show(drawDeclined())
        check("your draw offer declined")
        show(drawDeclinedInCheck())
        check("in check after your draw offer was declined")
        show(drawDeclined().copy(actionRejected = true))
        check("a rejected action after your draw offer was declined")
        show(youAreReady())
        check("waiting for the opponent's Next game")
        show(youAreReady().copy(actionRejected = true))
        check("a rejected action while waiting for the opponent's Next game")
        show(stoppedAlone(theyAreReady = true))
        check("a result with the opponent ready")
        show(matchWon())
        check("match over")
        show(wonByConcession())
        check("won by concession")
    }

    private fun back() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        .pressBack()

    private fun launch(initial: OnlineGameState, size: DpSize? = null) {
        state = named(initial)
        viewport = size
        rule.setContent {
            CuteTheme {
                val viewport = viewport
                val size = if (viewport == null) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.requiredSize(viewport)
                }
                Box(size) {
                    OnlineBoardScreen(
                        state,
                        OnlineActions(
                            onMove = { calls += "move" },
                            onOfferDouble = { calls += "offer" },
                            onAnswerDouble = { take ->
                                calls += if (take) "take" else "decline"
                                onAnswerDouble(take)
                            },
                            onAnswerAutomatic = { calls += "automatic" },
                            onResign = { calls += "resign" },
                            onLeaveMatch = { calls += "leave" },
                            onRetry = { calls += "retry" },
                            onPlayAgain = { calls += "join" },
                            onHome = { calls += "home" }
                        )
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun show(next: OnlineGameState) {
        rule.runOnUiThread { state = named(next) }
        rule.waitForIdle()
    }

    /** [state] with the names this test gives both Seats, if it gives any. */
    private fun named(state: OnlineGameState): OnlineGameState {
        val names = names ?: return state
        return state.copy(game = state.game?.copy(names = names))
    }

    /**
     * The shortest viewport, as wide as the reference phone, that still lays the bands round
     * the board rather than stacking them below it, to the nearest dp.
     */
    private fun tightestUnstacked(): DpSize {
        var stacks = 300
        var fits = 2000
        while (fits - stacks > 1) {
            val middle = (stacks + fits) / 2
            rule.runOnUiThread { viewport = DpSize(REFERENCE_WIDTH, middle.dp) }
            rule.waitForIdle()
            val stacked = bounds(board.status()).top > bounds(rule.onNodeWithTag("board")).top
            if (stacked) stacks = middle else fits = middle
        }
        rule.runOnUiThread { viewport = DpSize(REFERENCE_WIDTH, fits.dp) }
        rule.waitForIdle()
        return DpSize(REFERENCE_WIDTH, fits.dp)
    }

    /** Where the board's frame is in the root, whether or not it is scrolled into view. */
    private fun place(): Rect = bounds(rule.onNodeWithTag("board"))

    private fun bounds(node: SemanticsNodeInteraction): Rect = node.fetchSemanticsNode().let {
        Rect(it.positionInRoot, it.size.toSize())
    }

    private fun screenBounds(node: SemanticsNodeInteraction): Rect =
        node.fetchSemanticsNode().let { Rect(it.positionOnScreen, it.size.toSize()) }

    private fun strip(side: Side) = rule.onNodeWithTag("strip-${side.name}")

    private fun answer(label: String) = rule.onNode(hasText(label, substring = true))

    /** The band above shows [text], in the capitals of its eyebrow and captions. */
    private fun assertInBand(text: String) = rule.onNode(
        hasText(text) and hasAnyAncestor(hasTestTag("status")),
        useUnmergedTree = true
    ).assertExists()

    private fun actionButton(label: String) =
        rule.onNode(hasText(label) and hasAnyAncestor(hasTestTag("actions")))

    private fun inSheet(text: String) =
        rule.onNode(hasText(text) and hasAnyAncestor(hasTestTag("more")))

    private fun inConfirmation(text: String) =
        rule.onNode(hasText(text) and hasAnyAncestor(hasTestTag("confirmation")))

    private fun readFirst() = hasAnyAncestor(
        SemanticsMatcher("read before the strips and the board") {
            it.config.getOrElse(SemanticsProperties.TraversalIndex) { 0f } < 0f
        }
    )

    private fun px(dp: Float) = with(rule.density) { dp.dp.toPx() }

    private companion object {
        /** The design's reference phone's width (design: Layout specification). */
        val REFERENCE_WIDTH = 390.dp
        val REFERENCE_WIDTH_VIEWPORT = DpSize(REFERENCE_WIDTH, 2000.dp)

        /**
         * What a 411 × 914 phone leaves under a 55 status bar round its camera, the 56 top app bar
         * and the 24 gesture bar.
         */
        val SMALLEST_UNSTACKED_PHONE = DpSize(411.dp, 779.dp)
    }
}
