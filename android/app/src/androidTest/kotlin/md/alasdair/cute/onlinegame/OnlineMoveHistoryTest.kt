package md.alasdair.cute.onlinegame

import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.ui.theme.CuteColors
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The running online board over a stand-in service: the last move's mark, and stepping through
 * this game's moves (online-game#C77 to C84). The game played is the contract's own, which has
 * captures, both castlings, en passant and a promotion ([PLIES]).
 */
@RunWith(AndroidJUnit4::class)
class OnlineMoveHistoryTest {
    /** The system's animation scale, which Remove animations sets to 0. */
    private val motion = object : MotionDurationScale {
        @Volatile override var scaleFactor = 1f
    }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>(effectContext = motion)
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

    /** Black's bishop to g7 came while White was away; White's to e2 is Black's to see. */
    @Test
    fun c77_theLastMovesTwoSquaresAreMarked_whoeverMadeIt() {
        launch(after(8))
        assertMarked("f8", "g7")

        show(after(7))
        assertMarked("f1", "e2")

        show(after(8, seat = Side.Black))
        assertMarked("f8", "g7")
    }

    /** Both squares are washed with ink at 10% (Design values, Board marks). */
    @Test
    fun c77_theMarkIsAnInkWashOverBothSquares() {
        launch(after(8))
        val wash = CuteColors().ink.copy(alpha = 0.1f)

        val shown = squareColours()

        assertColour("f8", wash.compositeOver(CuteColors().boardDark), shown.getValue("f8"))
        assertColour("g7", wash.compositeOver(CuteColors().boardDark), shown.getValue("g7"))
        assertColour("d8", CuteColors().boardDark, shown.getValue("d8"))
    }

    @Test
    fun c77_castlingMarksTheKingsTwoSquares_andTheOpeningPositionNone() {
        launch(after(0))
        assertMarked()

        show(after(9))
        assertMarked("e1", "g1")

        show(after(12))
        assertMarked("e8", "g8")
    }

    @Test
    fun c77_anUnconfirmedMoveIsNotMarkedAsTheLastMove() {
        launch(after(8, legal = listOf("e1g1"))) { after(9) }
        holdReply()

        board.tap("e1", "g1")

        board.awaitStatus("Checking your action…")
        assertShows(9)
        board.assertSquare("g1", "g1, White king", "Not confirmed")
        assertMarked("f8", "g7")

        service.mayAnswer.countDown()
        board.awaitStatus("Black to move.")
        assertMarked("e1", "g1")
    }

    /** Through captures, both castlings, en passant and a promotion with capture. */
    @Test
    fun c78_eachTapStepsOneMove_backToTheOpeningPosition_andForwardToTheLatest() {
        launch(after(15))
        assertShows(15)

        for (ply in 14 downTo 0) {
            previous().performClick()
            assertShows(ply)
        }
        assertMarked()
        previous().assertIsNotEnabled()

        for (ply in 1..15) {
            next().performClick()
            assertShows(ply)
        }
        assertMarked("b7", "a8")
        next().assertIsNotEnabled()
        previous().assertIsEnabled()
    }

    @Test
    fun c77_whileLookingBackTheMarkAndCheckAreTheEarlierPositions() {
        launch(after(13))
        previous().performClick()
        assertMarked("e8", "g8")
        previous().performClick()
        assertMarked("d5", "c6")
    }

    /**
     * A piece that could move, an empty square, the cube, a strip, the headline and the empty
     * space at the bottom.
     */
    @Test
    fun c80_aQuickTapThatIsntOnAButtonReturns_andDoesNothingElse() {
        launch(after(8, legal = listOf("e1g1")))
        val screen = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val places =
            listOf("square-e1", "square-e4", "cube", "strip-White", "strip-Black", "status")
                .associateWith { board.centreOf(it) } +
                ("empty space" to Offset(screen.center.x, screen.bottom - px(8f)))

        for ((name, point) in places) {
            previous().performClick()
            assertShows(7)
            rule.onRoot().performTouchInput { click(point) }
            assertEquals(name, PLIES[8].placement, board.placement())
            board.assertSquare("e1", "e1, White king")
            next().assertIsNotEnabled()
        }
        assertNothingSent()

        board.tap("e1")
        board.assertSquare("e1", "e1, White king", "Selected")
    }

    /** The first tap returns, so the double-tap that follows it needs two taps of its own. */
    @Test
    fun c80_theTapOnTheCubeThatReturnsIsNotTheFirstHalfOfADoubleTap() {
        launch(after(8))
        previous().performClick()

        board.cube().performClick()
        assertShows(8)
        board.cube().performClick()
        assertNothingSent()

        board.cube().performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { service.posted.isNotEmpty() }
        assertEquals("offerDouble", service.posted.single().getString("kind"))
    }

    @Test
    fun c80_aButtonDoesItsOwnJob_andAPausedOneNothing() {
        launch(after(7)) { null }
        repeat(7) { previous().performClick() }
        assertShows(0)

        // Offer draw waits for your turn, and Previous move has nothing to go back to.
        rule.onNodeWithText("Offer draw").assertIsNotEnabled().performClick()
        assertShows(0)
        previous().assertIsNotEnabled().performClick()
        assertShows(0)

        board.openMore()
        board.closeMore()
        assertShows(0)
        board.tapText("Resign")
        board.keepPlaying()
        assertShows(0)
        assertNothingSent()
    }

    @Test
    fun c80_aDragAScrollAndALongPressDoNotReturn() {
        launch(after(8, legal = listOf("e1g1")), OnlineScreenStates.SHORT_PHONE)
        previous().performScrollTo().performClick()
        rule.onNodeWithTag("strip-Black").performScrollTo()

        board.holdPiece("e1", over = "g1")
        rule.onNodeWithTag("dragged-piece").assertDoesNotExist()
        board.letGo()
        assertShows(7)

        board.square("e4").performTouchInput { longClick() }
        assertShows(7)

        val top = rule.onNodeWithTag("board").fetchSemanticsNode().positionInRoot.y
        board.square("e4").performTouchInput { swipeUp() }
        rule.waitForIdle()
        val scrolled = rule.onNodeWithTag("board").fetchSemanticsNode().positionInRoot.y
        assertTrue("it scrolls", scrolled < top)
        assertShows(7)
        assertNothingSent()
    }

    @Test
    fun c81_theBoardOpensAtTheLatestPosition_afterSwitchingAppsAndLeavingTheScreen() {
        launch(after(8))
        previous().performClick()
        assertShows(7)

        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        awaitGame()
        assertShows(8)
        next().assertIsNotEnabled()

        previous().performClick()
        assertShows(7)
        rule.runOnIdle { open = false }
        rule.runOnIdle { open = true }
        awaitGame()
        assertShows(8)
    }

    /** A new process has only what the last one saved, which holds nothing of looking back. */
    @Test
    fun c81_c84_reopenedAfterTheAppIsClosed_theBoardIsAtTheLatestPosition_withEveryMove() {
        service.game = after(8)
        model = onlineGameViewModel(transport = service)
        val app = StateRestorationTester(rule)
        app.setContent { CuteTheme { OnlineGameScreen(model, onHome = {}) } }
        awaitGame()
        previous().performClick()
        assertShows(7)

        model = onlineGameViewModel(transport = service)
        app.emulateSavedInstanceStateRestore()
        awaitGame()

        assertAtTheLatest(8)
        for (ply in 7 downTo 0) {
            previous().performClick()
            assertShows(ply)
        }
    }

    /** At the end of the row after More, 48 dp square, joined, in the design's widths. */
    @Test
    fun c36_theArrowsEndTheActionsRow_andKeepTheirPlaceOnceTheGameIsOver() {
        launch(after(8))
        val offer = bounds(action("Offer draw"))
        val resign = bounds(action("Resign"))
        val more = bounds(action("More"))
        val arrows = listOf(bounds(previous()), bounds(next()))
        val (back, forward) = arrows
        val row = listOf(offer, resign, more, back, forward)

        row.forEach { assertEquals("one row", offer.top, it.top, 1f) }
        row.forEach { assertEquals("one height", px(48f), it.height, 1f) }
        assertEquals("a gap of 8", px(8f), resign.left - offer.right, 2f)
        assertEquals(px(8f), more.left - resign.right, 2f)
        assertEquals(px(8f), back.left - more.right, 2f)
        assertEquals("joined", back.right, forward.left, 1f)
        assertEquals("48 wide", px(48f), back.width, 1f)
        assertEquals(px(48f), forward.width, 1f)
        val triangle = rule.onNodeWithContentDescription("Next move", useUnmergedTree = true)
        assertEquals("a triangle of 16", px(16f), bounds(triangle).width, 1f)
        assertEquals("More is 52 wide", px(52f), more.width, 1f)
        assertEquals("3 to 2", 1.5f, offer.width / resign.width, 0.02f)
        val screen = rule.onRoot().fetchSemanticsNode().boundsInRoot
        assertEquals("12 from the edge", screen.right - px(12f), forward.right, 1f)
        assertEquals("under your strip", px(8f), offer.top - bounds("strip-White").bottom, 2f)

        show(won(after(8)))
        assertOnlyTheArrowsAreLeft(arrows)

        show(won(after(8), matchOver = true))
        assertOnlyTheArrowsAreLeft(arrows)

        show(after(0).put("id", NEXT_GAME))
        action("Offer draw").assertIsEnabled()
        action("Resign").assertIsEnabled()
        assertEquals(arrows, listOf(bounds(previous()), bounds(next())))
    }

    private fun assertOnlyTheArrowsAreLeft(arrows: List<Rect>) {
        for (label in listOf("Offer draw", "Resign", "More")) action(label).assertDoesNotExist()
        assertEquals("in the same place", arrows, listOf(bounds(previous()), bounds(next())))
    }

    /** On a 360 dp wide phone too, whether or not your draw offer is open. */
    @Test
    fun c36_onTheNarrowestPhoneTheRowStillHoldsEveryAction() {
        launch(after(8), OnlineScreenStates.SHORT_PHONE)
        val before = rowAt360()

        show(
            after(8).put("offerDrawAvailable", false).put(
                "pendingDraw",
                JSONObject().put("offerId", FIXTURE_OFFER_ID).put("offerer", "white")
                    .put("responder", "black")
            )
        )
        action("Draw offered").assertIsNotEnabled()
        assertEquals("nothing moves", before, rowAt360("Draw offered"))
    }

    private fun rowAt360(offer: String = "Offer draw"): List<Rect> {
        val row = listOf(action(offer), action("Resign"), action("More"), previous(), next())
            .onEach { it.performScrollTo() }.map(::bounds)
        row.forEach { assertEquals("one row, one line", px(48f), it.height, 1f) }
        assertTrue(row.zipWithNext().all { (left, right) -> right.left >= left.right - 1f })
        assertEquals(px(348f), row.last().right, 1f)
        return row
    }

    /** With More open as the game ends, Done has no More button to go back to (C33). */
    @Test
    fun c36_moreClosesAfterTheGameHasEndedUnderIt() {
        launch(after(8))
        board.openMore()
        service.game = won(after(8)).put("revision", 20)
        rule.runOnUiThread { model.retry() }
        awaitGame()

        board.closeMore()
        rule.onNodeWithTag("more").assertDoesNotExist()
        previous().assertIsEnabled()
    }

    @Test
    fun c79_onlyTheBoardGoesBack_andEverythingRoundItStaysCurrent() {
        launch(after(14))
        val around = around()
        assertEquals("Captured by White: 3 pawns", around["captures-White"])

        repeat(12) { previous().performClick() }

        assertShows(2)
        assertMarked("d7", "d5")
        assertEquals(around, around())
        action("Offer draw").assertIsEnabled()
        action("Resign").assertIsEnabled()
        action("More").assertIsEnabled()
        // The board is dimmed: paper at 30% over every square.
        assertColour(
            "h4",
            CuteColors().boardDim.compositeOver(CuteColors().boardDark),
            squareColours().getValue("h4")
        )
    }

    /** What the screen says beside the board, by where it says it. */
    private fun around(): Map<String, String> = listOf(
        "status",
        "clock-White",
        "clock-Black",
        "captures-White",
        "captures-Black",
        "advantage-White",
        "score-White",
        "score-Black",
        "cube"
    ).associateWith { tag ->
        val config = rule.onNodeWithTag(tag).fetchSemanticsNode().config
        val words = config.getOrNull(SemanticsProperties.ContentDescription)
            ?: config[SemanticsProperties.Text]
        words.joinToString(" ")
    }

    /** The way forward stands out while there is one (design: MoveArrows). */
    @Test
    fun c79_nextMoveIsFilledWhileLookingBack_andOnlyThen() {
        val colors = CuteColors()
        launch(after(8))
        assertDrawn(previous(), fill = colors.paper, triangle = colors.ink)
        assertDrawn(next(), fill = colors.paper, triangle = colors.disabledInk)

        previous().performClick()
        assertDrawn(previous(), fill = colors.paper, triangle = colors.ink)
        assertDrawn(next(), fill = colors.ink, triangle = colors.onInk)

        next().performClick()
        assertDrawn(next(), fill = colors.paper, triangle = colors.disabledInk)
    }

    /** That [arrow] has these colours, once a tap's own shade has faded. */
    private fun assertDrawn(arrow: SemanticsNodeInteraction, fill: Color, triangle: Color) {
        val drawn = {
            val image = arrow.captureToImage().toPixelMap()
            val inside = px(8f).toInt()
            listOf(image[inside, inside], image[image.width / 2, image.height / 2])
        }
        runCatching { rule.waitUntil(BoardHarness.TIMEOUT) { drawn() == listOf(fill, triangle) } }
        assertEquals(listOf(fill, triangle), drawn())
    }

    /** The king in check in an earlier position is marked there, and nowhere else. */
    @Test
    fun c79_theCheckMarkIsTheShownPositions() {
        // 1 e4 f6 2 Qh5+ g6
        launch(
            openingGame().put("revision", 4)
                .put("fen", "rnbqkbnr/ppppp2p/5pp1/7Q/4P3/8/PPPP1PPP/RNB1KBNR w KQkq - 0 3")
                .put("moveHistory", moves(listOf("e2e4", "f7f6", "d1h5", "g7g6")))
        )
        board.assertSquare("e8", "e8, Black king")

        previous().performClick()
        board.assertSquare("e8", "e8, Black king", "In check")

        previous().performClick()
        board.assertSquare("e8", "e8, Black king")
    }

    @Test
    fun c79_noPieceMoves_andTheCubeDoesNotDouble() {
        launch(after(8, legal = listOf("e1g1")))
        board.assertCubeAction("Offer double")
        previous().performClick()

        for (square in listOf("e1", "f8", "e4")) board.square(square).assertIsNotEnabled()
        board.assertCubeAction("Offer double", present = false)
        board.dragCube(board.centreOf("square-d4"))

        assertShows(7)
        assertNothingSent()
        assertEquals(emptyList<HapticFeedbackType>(), board.haptics)
    }

    /** Counted from the start of the game, the position stays as moves and offers arrive. */
    @Test
    fun c79_aMoveOrADrawOfferThatArrivesLeavesTheBoardWhereItIs() {
        launch(after(7, legal = emptyList()))
        previous().performClick()
        previous().performClick()
        assertShows(5)

        show(after(8, legal = listOf("e1g1")))
        board.awaitStatus("Your move.")
        assertShows(5)
        assertMarked("g1", "f3")

        show(after(8).put("offerDrawAvailable", false).put("pendingDraw", blacksOffer()))
        board.status().assertTextEquals("Black offered a draw.")
        assertShows(5)

        for (ply in 6..8) {
            next().performClick()
            assertShows(ply)
        }
        next().assertIsNotEnabled()
    }

    @Test
    fun c79_decliningOrOfferingADrawLeavesTheBoardWhereItIs() {
        launch(after(8).put("offerDrawAvailable", false).put("pendingDraw", blacksOffer())) {
            after(8).put("revision", 20)
        }
        previous().performClick()

        rule.onNodeWithText("Decline draw").performScrollTo().performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { service.posted.size == 1 }
        awaitGame()
        assertEquals("declineDraw", service.posted.last().getString("kind"))
        assertShows(7)

        service.react = { after(8).put("revision", 21).put("offerDrawAvailable", false) }
        action("Offer draw").performScrollTo().performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { service.posted.size == 2 }
        awaitGame()
        assertEquals("offerDraw", service.posted.last().getString("kind"))
        assertShows(7)
        previous().assertIsEnabled()
    }

    @Test
    fun c81_resigningOrAcceptingADrawReturnsWithTheResult() {
        launch(after(8)) { won(after(8), winner = "black").put("revision", 20) }
        previous().performClick()
        board.tapText("Resign")
        board.confirm()
        rule.waitUntil(BoardHarness.TIMEOUT) { service.posted.size == 1 }
        awaitGame()
        assertAtTheLatest(8)

        show(after(8).put("offerDrawAvailable", false).put("pendingDraw", blacksOffer()))
        previous().performClick()
        assertShows(7)
        service.react = { won(after(8), winner = null).put("revision", 40) }
        rule.onNodeWithText("Accept draw").performScrollTo().performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) { service.posted.size == 2 }
        awaitGame()
        assertAtTheLatest(8)
    }

    @Test
    fun c81_theBoardReturnsWhenADoubleOrAnAutomaticDoubleArrives() {
        val arrivals = listOf(
            after(9).put("state", "awaitingDouble").put(
                "pendingDouble",
                JSONObject().put("offerer", "black").put("responder", "white")
            ),
            after(10).put("state", "awaitingAutomatic").put(
                "pendingAutomatic",
                JSONObject().put("decisionId", "00000000-0000-4000-8000-000000000301")
                    .put("currentStake", 1).put("proposedStake", 2)
                    .put("yourAnswer", JSONObject.NULL)
            )
        )
        launch(after(9))
        for (arrival in arrivals) {
            previous().performClick()
            previous().performClick()
            assertShows(7)

            show(arrival)
            assertAtTheLatest(arrival.getJSONArray("moveHistory").length())
            previous().assertIsNotEnabled()

            show(after(9))
            assertAtTheLatest(9)
        }
    }

    /** By a move, and by the opponent leaving, also while a finished game is looked back at. */
    @Test
    fun c81_theBoardReturnsWhenTheGameEnds_whenTheMatchEnds_andWhenTheNextGameStarts() {
        launch(after(9))
        val changes = listOf(
            won(after(10)) to 10,
            won(after(10), matchOver = true) to 10,
            after(0).put("id", NEXT_GAME) to 0
        )
        for ((change, latest) in changes) {
            previous().performClick()
            assertMovesBehind()
            show(change)
            assertAtTheLatest(latest)
        }
        previous().assertIsNotEnabled()
    }

    private fun assertMovesBehind() = next().assertIsEnabled()

    private fun assertAtTheLatest(ply: Int) {
        assertShows(ply)
        next().assertIsNotEnabled()
    }

    /** Back to the opening position of this game, never into the match's game before it. */
    @Test
    fun c78_aFinishedGameCanBeSteppedThrough_andTheNextOneStartsWithNoMoves() {
        launch(won(after(15)))
        for (ply in 14 downTo 0) previous().performClick()
        assertShows(0)
        previous().assertIsNotEnabled()
        board.status().assertTextEquals("You win 1 point")
        repeat(15) { next().performClick() }
        assertAtTheLatest(15)

        show(after(0).put("id", NEXT_GAME))
        assertAtTheLatest(0)
        previous().assertIsNotEnabled()
        show(after(1).put("id", NEXT_GAME))
        previous().performClick()
        assertShows(0)
        previous().assertIsNotEnabled()
    }

    @Test
    fun c82_bothArrowsPauseWhileAPromotionPieceIsBeingChosen() {
        launch(after(14, legal = PROMOTIONS))
        previous().assertIsEnabled()

        board.tap("b7", "a8")
        board.awaitStatus("Promote pawn.")
        assertBothPaused()

        board.tapText("Cancel: keep the pawn on b7")
        previous().assertIsEnabled()
        previous().performClick()
        board.assertSquare("b7", "b7, White pawn")
        assertShows(13)
    }

    @Test
    fun c82_bothArrowsPauseWhileYourOwnMoveOrDoubleIsUnconfirmed_alsoOffline() {
        launch(after(8, legal = listOf("e1g1"))) { after(9) }
        holdReply()
        board.tap("e1", "g1")
        board.awaitStatus("Checking your action…")
        assertBothPaused()
        service.offline = true
        service.mayAnswer.countDown()
        board.awaitStatus(OFFLINE)
        assertBothPaused()
        service.offline = false
        board.tapText("Retry")
        board.awaitStatus("Black to move.")
        previous().assertIsEnabled()

        show(after(8, legal = listOf("e1g1")))
        holdReply()
        board.doubleTapCube()
        board.awaitStatus("Checking your action…")
        assertBothPaused()
    }

    /** Any other action leaves them working, as an unconfirmed draw offer does. */
    @Test
    fun c82_theArrowsWorkWhileAnotherActionIsUnconfirmed() {
        launch(after(8)) { after(8).put("revision", 20).put("offerDrawAvailable", false) }
        holdReply()
        action("Offer draw").performClick()
        board.awaitStatus("Checking your action…")

        previous().performClick()
        assertShows(7)
    }

    @Test
    fun c82_bothArrowsPauseBehindAConfirmation_andKeepPlayingGoesBackToThePositionShown() {
        launch(after(8))
        previous().performClick()
        previous().performClick()

        board.tapText("Resign")
        assertBothPaused()
        // Beside the panel nothing happens, as before.
        board.square("a8").performClick()
        assertShows(6)

        board.keepPlaying()
        assertShows(6)
        previous().assertIsEnabled()
        next().assertIsEnabled()
    }

    @Test
    fun c82_steppingBackClearsASelectedPiece_andPutsBackOneThatIsDragged() {
        launch(after(8, legal = listOf("e1g1")))
        board.tap("e1")
        board.assertSquare("g1", "g1, Empty", "Legal destination")
        previous().performClick()
        next().performClick()
        assertAtTheLatest(8)
        board.assertSquare("e1", "e1, White king")
        board.assertSquare("g1", "g1, Empty")

        board.holdPiece("e1", over = "g1")
        previous().performTouchInput {
            down(1, center)
            up(1)
        }
        rule.waitForIdle()
        assertShows(7)
        rule.onNodeWithTag("dragged-piece").assertDoesNotExist()
        board.letGo()
        rule.waitForIdle()
        assertShows(7)
        assertNothingSent()
    }

    /** Disconnected, the board stays where it is, and the moves on the phone can be stepped. */
    @Test
    fun c38_c82_offlineTheBoardStaysWhereItIs_andTheArrowsWork() {
        launch(after(8, legal = listOf("e1g1")))
        previous().performClick()

        service.offline = true
        rule.runOnUiThread { model.retry() }
        board.awaitStatus(OFFLINE)
        assertShows(7)
        previous().performClick()
        assertShows(6)
        next().performClick()
        next().performClick()
        assertAtTheLatest(8)
        previous().performClick()

        service.offline = false
        service.game = after(10)
        board.tapText("Retry")
        awaitGame()
        assertShows(7)
    }

    /** A step slides the piece in 120 ms, either way, and the board is already there (Motion). */
    @Test
    fun c78_aStepSlidesItsPiece_andTheNextTapJumpsOn() {
        launch(after(8))
        rule.mainClock.autoAdvance = false

        previous().performClick()
        rule.mainClock.advanceTimeBy(50)
        assertShows(7)
        val slid = slidingCentres().single()
        assertBetween(board.centreOf("square-g7"), board.centreOf("square-f8"), slid)

        // Mid-slide, the next tap counts at once: the bishop is home and White's slides.
        previous().performClick()
        rule.mainClock.advanceTimeBy(50)
        assertShows(6)
        assertBetween(
            board.centreOf("square-e2"),
            board.centreOf("square-f1"),
            slidingCentres().single()
        )

        rule.mainClock.advanceTimeBy(150)
        assertEquals(emptyList<Offset>(), slidingCentres())

        next().performClick()
        rule.mainClock.advanceTimeBy(50)
        assertBetween(
            board.centreOf("square-f1"),
            board.centreOf("square-e2"),
            slidingCentres().single()
        )
        // Returning doesn't slide.
        board.cube().performClick()
        rule.mainClock.advanceTimeBy(50)
        assertShows(8)
        assertEquals(emptyList<Offset>(), slidingCentres())
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun c78_castlingSlidesTheKingAndTheRook() {
        launch(after(9))
        rule.mainClock.autoAdvance = false

        previous().performClick()
        rule.mainClock.advanceTimeBy(50)

        val (king, rook) = slidingCentres()
        assertBetween(board.centreOf("square-g1"), board.centreOf("square-e1"), king)
        assertBetween(board.centreOf("square-f1"), board.centreOf("square-h1"), rook)
        rule.mainClock.autoAdvance = true
    }

    /** With Remove animations a step just shows, and a move that is played always does. */
    @Test
    fun c78_nothingSlidesWithRemoveAnimations_orWhenAMoveIsPlayed() {
        launch(after(7))
        rule.mainClock.autoAdvance = false
        service.game = after(8).put("revision", 20)
        rule.runOnUiThread { model.retry() }
        rule.waitUntil(BoardHarness.TIMEOUT) { model.uiState.value.game?.revision == 20L }
        repeat(3) {
            rule.mainClock.advanceTimeByFrame()
            assertEquals(emptyList<Offset>(), slidingCentres())
        }
        assertShows(8)

        motion.scaleFactor = 0f
        previous().performClick()
        repeat(3) {
            rule.mainClock.advanceTimeByFrame()
            assertEquals(emptyList<Offset>(), slidingCentres())
        }
        assertShows(7)
        rule.mainClock.autoAdvance = true
    }

    private fun slidingCentres(): List<Offset> =
        rule.onAllNodesWithTag("sliding-piece", useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.boundsInRoot.center }

    /** That [point] is on the line [from] a place [to] another, and at neither. */
    private fun assertBetween(from: Offset, to: Offset, point: Offset) {
        val way = (point - from).getDistance() / (to - from).getDistance()
        assertTrue("$way of the way", way in 0.05f..0.95f)
        assertTrue("on the way", (from + (to - from) * way - point).getDistance() < px(1f))
    }

    @Test
    fun c83_eachStepIsAnnounced() {
        connectScreenReader()
        launch(after(15))
        rule.turnOnScreenReader()
        // Compose takes in the whole screen at the first change after a screen reader connects,
        // and reports only the changes after it.
        step(previous())
        step(next())

        for (ply in 14 downTo 0) {
            assertEquals(
                listOf(PLIES[ply].spoken),
                announcedDuring { step(previous()) }
            )
        }
        for (ply in 1..14) {
            assertEquals(listOf(PLIES[ply].spoken), announcedDuring { step(next()) })
        }
        assertEquals(
            listOf("White pawn, b7 to a8. Latest position."),
            announcedDuring { step(next()) }
        )
    }

    /** The opponent's move is announced as before: whose turn it is, and not the move. */
    @Test
    fun c83_returningAndTheOpponentsMoveAnnounceNoStep() {
        connectScreenReader()
        launch(after(7))
        rule.turnOnScreenReader()
        step(previous())
        step(next())
        step(previous())

        assertEquals(emptyList<String>(), announcedDuring { step(board.cube()) })
        step(previous())
        val arrived = announcedDuring { show(after(8)) }
        assertEquals(listOf("Your move."), arrived.filter { "Checking game" !in it })
    }

    private fun step(arrow: SemanticsNodeInteraction) {
        arrow.performClick()
        // A change is reported to a screen reader a moment after it.
        board.read()
    }

    @Test
    fun c83_theSummaryDescribesThePositionShown_andNamesItsLastMove() {
        launch(after(15))
        assertSummaryEnds("Last move: White pawn, b7 to a8.")

        previous().performClick()
        assertSummaryEnds("Last move: Black pawn, h7 to h6.")
        assertTrue("the pawn is on b7", "b7" in summary())

        repeat(13) { previous().performClick() }
        assertSummaryEnds("Last move: White pawn, e2 to e4.")
        previous().performClick()
        assertTrue("Last move" !in summary())
    }

    /** The board is seen as the unconfirmed move leaves it, but its last move is confirmed. */
    @Test
    fun c83_anUnconfirmedMoveIsNotNamedAsTheLastMove() {
        launch(after(8, legal = listOf("e1g1"))) { after(9) }
        holdReply()
        board.tap("e1", "g1")
        board.awaitStatus("Checking your action…")

        assertSummaryEnds("Last move: Black bishop, f8 to g7.")
    }

    @Test
    fun c83_whileLookingBackTheBoardOffersGoToLatestPosition() {
        launch(after(8))
        assertEquals(emptyList<String>(), boardActions().map { it.label })

        previous().performClick()
        assertEquals(listOf("Go to latest position"), boardActions().map { it.label })
        rule.runOnUiThread { boardActions().single().action() }
        rule.waitForIdle()

        assertAtTheLatest(8)
        assertEquals(emptyList<String>(), boardActions().map { it.label })
    }

    /** A screen reader offers the actions only of what it can stop at. */
    @Test
    fun c83_aScreenReaderStopsAtTheBoardForGoToLatestPosition() {
        launch(after(8))
        previous().performClick()
        rule.waitForIdle()

        val screen = InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow
        val offering = itemsOf(screen).single { it.goToLatest() != null }
        assertTrue("$offering", offering.isScreenReaderFocusable)
        assertTrue(offering.performAction(offering.goToLatest()!!.id))
        rule.waitForIdle()

        assertAtTheLatest(8)
    }

    private fun AccessibilityNodeInfo.goToLatest() =
        actionList.singleOrNull { it.label == "Go to latest position" }

    private fun itemsOf(item: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
        listOf(item) + (0 until item.childCount).mapNotNull(item::getChild).flatMap(::itemsOf)

    private fun boardActions() = rule.onNodeWithTag("board").fetchSemanticsNode()
        .config.getOrElse(SemanticsActions.CustomActions) { emptyList() }

    private fun summary() = rule.onNodeWithTag("board").fetchSemanticsNode()
        .config[SemanticsProperties.ContentDescription].single()

    private fun assertSummaryEnds(words: String) =
        assertTrue(summary(), summary().endsWith(" $words"))

    @Test
    fun c77_c78_c83_passAndPlayHasNoMarkNoArrowsAndNoMoveInItsSummary() {
        board.launch()
        board.awaitStatus("White to move.")
        board.tap("e2", "e4")
        board.awaitStatus("Black to move.")

        assertMarked()
        previous().assertDoesNotExist()
        next().assertDoesNotExist()
        assertEquals(
            "Board, Black at the bottom. Black to move. White pawn on e4; every other piece on " +
                "its starting square.",
            summary()
        )
        assertEquals(emptyList<String>(), boardActions().map { it.label })
    }

    private fun assertBothPaused() {
        previous().assertIsNotEnabled()
        next().assertIsNotEnabled()
    }

    private fun previous() = rule.onNodeWithContentDescription("Previous move")

    private fun next() = rule.onNodeWithContentDescription("Next move")

    /** The board shows the position after [ply] of the game's moves. */
    private fun assertShows(ply: Int) = assertEquals(PLIES[ply].placement, board.placement())

    /** Only these squares have the last move's mark, once a tap's own shade has faded. */
    private fun assertMarked(vararg squares: String) {
        runCatching {
            rule.waitUntil(BoardHarness.TIMEOUT) { markedSquares() == squares.toSet() }
        }
        assertEquals(squares.toSet(), markedSquares())
    }

    private fun markedSquares(): Set<String> {
        val shown = squareColours()
        val plain = shown.entries.groupBy({ Square.of(it.key).isLight }, { it.value })
            .mapValues { (_, colours) ->
                colours.groupingBy { it }.eachCount().maxBy { it.value }.key
            }
        return shown.filter { (name, colour) -> colour != plain[Square.of(name).isLight] }.keys
    }

    /** Each square's own colour, near the corner that neither a piece nor a coordinate reaches. */
    private fun squareColours(): Map<String, Color> {
        val shown: PixelMap = rule.onNodeWithTag("board").captureToImage().toPixelMap()
        val origin = rule.onNodeWithTag("board").fetchSemanticsNode().positionInRoot
        val corner = px(1.5f)
        return Square.all.associate { square ->
            val bounds = board.square(square.name).fetchSemanticsNode().boundsInRoot
            square.name to shown[
                (bounds.right - origin.x - corner).toInt(),
                (bounds.top - origin.y + corner).toInt()
            ]
        }
    }

    /** That [actual] is [expected], to within the rounding of a colour drawn over another. */
    private fun assertColour(name: String, expected: Color, actual: Color) {
        assertEquals(name, expected.red, actual.red, 1.5f / 255)
        assertEquals(name, expected.green, actual.green, 1.5f / 255)
        assertEquals(name, expected.blue, actual.blue, 1.5f / 255)
    }

    /**
     * [game] won by [winner], or drawn, for one point; or the match over by the opponent leaving.
     */
    private fun won(
        game: JSONObject,
        winner: String? = "white",
        matchOver: Boolean = false
    ): JSONObject = game.put("offerDrawAvailable", false).put("legalMoves", JSONArray())
        .put("state", if (matchOver) "matchOver" else "betweenGames")
        .put(
            "result",
            JSONObject().put("winner", winner ?: JSONObject.NULL)
                .put("reason", if (winner == null) "agreedDraw" else "resignation")
                .put(
                    "awardHalfPoints",
                    JSONObject().put("white", halfPoints("white", winner))
                        .put("black", halfPoints("black", winner))
                )
        )
        .also {
            val match = it.getJSONObject("match")
            if (matchOver) {
                match.put(
                    "result",
                    JSONObject().put("winner", "white").put("reason", "concession")
                )
            } else {
                match.put("ready", JSONObject().put("white", false).put("black", false))
            }
        }

    private fun halfPoints(side: String, winner: String?) = when (winner) {
        null -> 1
        side -> 2
        else -> 0
    }

    private fun blacksOffer() = JSONObject().put("offerId", FIXTURE_OFFER_ID)
        .put("offerer", "black").put("responder", "white")

    private fun action(label: String) =
        rule.onNode(hasText(label) and hasAnyAncestor(hasTestTag("actions")))

    private fun bounds(tag: String): Rect = bounds(rule.onNodeWithTag(tag))

    private fun bounds(node: SemanticsNodeInteraction): Rect = node.fetchSemanticsNode().let {
        Rect(it.positionInRoot, it.size.toSize())
    }

    /** Opens the board on [game], where each action gets what [react] answers. */
    private fun launch(
        game: JSONObject,
        viewport: DpSize? = null,
        react: (JSONObject) -> JSONObject? = { null }
    ) {
        service.game = game
        service.react = react
        model = onlineGameViewModel(transport = service)
        board.show(viewport) { if (open) OnlineGameScreen(model, onHome = {}) }
        awaitGame()
    }

    /** The service's game is [game] now, which the phone reads. */
    private fun show(game: JSONObject) {
        service.game = game.put("revision", service.game.getLong("revision") + 1)
        rule.runOnUiThread { model.retry() }
        awaitGame()
    }

    private fun awaitGame() {
        rule.waitUntil(BoardHarness.TIMEOUT) {
            model.uiState.value.game?.revision == service.game.getLong("revision") &&
                model.uiState.value.connection == Connection.Current
        }
        rule.waitForIdle()
        board.read()
    }

    private fun assertNothingSent() = assertEquals(emptyList<JSONObject>(), service.posted.toList())

    private fun px(dp: Float) = with(rule.density) { dp.dp.toPx() }

    /** The next action's reply waits until the service may answer. */
    private fun holdReply() {
        service.mayAnswer = CountDownLatch(1)
    }

    /**
     * The game after its first [ply] moves, on [seat]'s phone, where the service lists the
     * [legal] moves, such as `e1g1`.
     */
    private fun after(
        ply: Int,
        seat: Side = Side.White,
        legal: List<String> = emptyList()
    ): JSONObject {
        val toMove = if (ply % 2 == 0) "w" else "b"
        return openingGame(seat)
            .put("revision", ply + 1L)
            .put("fen", "${PLIES[ply].placement} $toMove - - 0 ${ply / 2 + 1}")
            .put("moveHistory", moves(PLIES.drop(1).take(ply).map { it.move }))
            .put("legalMoves", moves(legal))
            .put(
                "captures",
                JSONObject().put("black", JSONArray())
                    .put("white", JSONArray(TAKEN.filter { it.first <= ply }.map { it.second }))
            )
    }

    /** [moves], such as `e2e4` and `b7a8knight`, as the contract writes them. */
    private fun moves(moves: List<String>) = JSONArray(
        moves.map { move ->
            JSONObject().put("from", move.substring(0, 2)).put("to", move.substring(2, 4))
                .apply { if (move.length > 4) put("promotion", move.substring(4)) }
        }
    )

    private companion object {
        const val NEXT_GAME = "00000000-0000-4000-8000-000000000102"
        const val OFFLINE =
            "Last confirmed position. Couldn’t confirm the latest game state."
        val PROMOTIONS = listOf("queen", "rook", "bishop", "knight").map { "b7a8$it" }

        /** What White takes, and the move it takes it with. */
        val TAKEN = listOf(3 to "pawn", 11 to "pawn", 13 to "pawn", 15 to "rook")
    }
}
