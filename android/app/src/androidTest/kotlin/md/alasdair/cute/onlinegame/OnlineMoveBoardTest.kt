package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.ui.theme.CuteColors
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Moving a piece on the running online board, over a stand-in service that answers each action
 * as the contract says: a move waiting for its reply (online-game#C38), and dragging a piece to
 * move it (online-game#C74 to C76).
 */
@RunWith(AndroidJUnit4::class)
class OnlineMoveBoardTest {
    /** The system's animation scale, which Remove animations sets to 0. */
    private val motion = object : MotionDurationScale {
        @Volatile override var scaleFactor = 1f
    }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>(effectContext = motion)
    private val board = BoardHarness(rule)
    private val haptics = Collections.synchronizedList(mutableListOf<HapticFeedbackType>())
    private val posted = Collections.synchronizedList(mutableListOf<JSONObject>())
    private lateinit var model: OnlineGameViewModel

    /** What a read of the game gives, or an exception while the phone is offline. */
    @Volatile private var current = JSONObject()

    @Volatile private var offline = false

    /** Counted down once the service may answer an action. */
    @Volatile private var mayAnswer = CountDownLatch(0)

    @Before fun enableAccessibilityChecks() = board.enableAccessibilityChecks()

    @After
    fun cleanUp() {
        mayAnswer.countDown()
        board.cleanUp()
    }

    @Test
    fun c38_aMoveWaitsOnItsNewSquareMarkedNotConfirmed_untilTheReply() {
        launch(playing()) { moved(AFTER_E4) }

        holdReply()
        board.tap("e2", "e4")

        board.awaitStatus("Checking your action…")
        board.assertSquare("e2", "e2, Empty")
        board.assertSquare("e4", "e4, White pawn", "Not confirmed")
        assertSummary(
            "Board, White at the bottom. Checking your action…. White pawn on e4; " +
                "every other piece on its starting square."
        )

        mayAnswer.countDown()
        board.awaitStatus("Black to move.")
        board.assertSquare("e4", "e4, White pawn")
        assertMovedOnce("e2", "e4")
    }

    @Test
    fun c38_aCaptureShowsWhileItWaits_withCapturesAndMaterialAsLastConfirmed() {
        launch(capture()) { moved(AFTER_CAPTURE, whiteCaptured = "pawn") }

        holdReply()
        board.tap("e4", "d5")

        board.awaitStatus("Checking your action…")
        board.assertSquare("e4", "e4, Empty")
        board.assertSquare("d5", "d5, White pawn", "Not confirmed")
        assertCaptured("Captured by White: none", ahead = null)

        mayAnswer.countDown()
        board.awaitStatus("Black to move.")
        assertCaptured("Captured by White: 1 pawn", ahead = "White ahead by 1 in material")
    }

    @Test
    fun c38_castlingEnPassantAndPromotionShowWholeWhileTheyWait() {
        launch(castling())
        holdReply()
        board.tap("e1", "g1")
        board.awaitStatus("Checking your action…")
        board.assertSquare("e1", "e1, Empty")
        board.assertSquare("g1", "g1, White king", "Not confirmed")
        board.assertSquare("f1", "f1, White rook")
        board.assertSquare("h1", "h1, Empty")
        reject()

        show(enPassant())
        holdReply()
        board.tap("e5", "d6")
        board.awaitStatus("Checking your action…")
        board.assertSquare("e5", "e5, Empty")
        board.assertSquare("d5", "d5, Empty")
        board.assertSquare("d6", "d6, White pawn", "Not confirmed")
        reject()

        show(promotion())
        holdReply()
        board.tap("a7", "a8")
        rule.onNodeWithContentDescription("Knight").performClick()
        board.awaitStatus("Checking your action…")
        board.assertSquare("a7", "a7, Empty")
        board.assertSquare("a8", "a8, White knight", "Not confirmed")
        assertEquals("knight", posted.last().getString("promotion"))
    }

    /** Neither the king that was in check nor the one it now attacks is marked (C38). */
    @Test
    fun c38_noKingIsMarkedInCheckUntilTheReply() {
        launch(inCheck()) { moved("4R1k1/8/8/8/8/8/8/4K3 b - - 0 1", inCheck = true) }
        board.assertSquare("e1", "e1, White king", "In check")

        holdReply()
        board.tap("a8", "e8")

        board.awaitStatus("Checking your action…")
        board.assertSquare("e1", "e1, White king")
        board.assertSquare("g8", "g8, Black king")
        board.assertSquare("e8", "e8, White rook", "Not confirmed")

        mayAnswer.countDown()
        board.awaitStatus("Black to move. Check.")
        board.assertSquare("g8", "g8, Black king", "In check")
    }

    @Test
    fun c38_aRejectedMoveGoesBackToTheLastConfirmedPosition() {
        launch(playing())
        holdReply()
        board.tap("e2", "e4")
        board.awaitStatus("Checking your action…")
        board.assertSquare("e4", "e4, White pawn", "Not confirmed")

        reject()

        board.assertSquare("e2", "e2, White pawn")
        board.assertSquare("e4", "e4, Empty")
    }

    @Test
    fun c38_offlineTheBoardShowsTheLastConfirmedPosition_withTheNewSquareMarked_andRetryPlaysIt() {
        launch(playing()) { moved(AFTER_E4) }
        holdReply()
        offline = true
        board.tap("e2", "e4")
        board.awaitStatus("Checking your action…")
        board.assertSquare("e4", "e4, White pawn", "Not confirmed")

        mayAnswer.countDown()
        board.awaitStatus(OFFLINE)
        board.assertSquare("e2", "e2, White pawn")
        board.assertSquare("e4", "e4, Empty", "Not confirmed")
        assertSummary(
            "Board, White at the bottom. Couldn’t confirm the latest game state. " +
                "Every piece on its starting square."
        )

        offline = false
        board.tapText("Retry")
        board.awaitStatus("Black to move.")
        board.assertSquare("e2", "e2, Empty")
        board.assertSquare("e4", "e4, White pawn")
        assertEquals("the same request again", posted[0].toString(), posted[1].toString())
    }

    @Test
    fun c74_aPieceLetGoOnALegalDestinationMovesAtOnce() {
        launch(playing()) { moved(AFTER_E4) }

        board.dragPiece("e2", "e4")

        board.awaitStatus("Black to move.")
        board.assertSquare("e2", "e2, Empty")
        board.assertSquare("e4", "e4, White pawn")
        assertMovedOnce("e2", "e4")
    }

    @Test
    fun c38_c74_aDraggedMoveWaitsOnItsNewSquare() {
        launch(playing()) { moved(AFTER_E4) }
        holdReply()

        board.dragPiece("e2", "e4")

        board.awaitStatus("Checking your action…")
        board.assertSquare("e2", "e2, Empty")
        board.assertSquare("e4", "e4, White pawn", "Not confirmed")
        assertMovedOnce("e2", "e4")
    }

    /** So that a good drop never looks like a cancelled one, not even for a frame (#283). */
    @Test
    fun c74_aPieceLetGoIsOnItsNewSquareFromTheNextFrame() {
        launch(playing()) { moved(AFTER_E4) }
        holdReply()
        board.holdPiece("e2", over = "e4")
        rule.mainClock.autoAdvance = false

        board.letGo()

        repeat(5) {
            rule.mainClock.advanceTimeByFrame()
            board.assertSquare("e2", "e2, Empty")
            board.assertSquare("e4", "e4, White pawn", "Not confirmed")
        }
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun c74_liftingSelectsThePieceInPlaceOfAnother_andShowsItsLegalDestinations() {
        launch(playing())
        board.tap("g1")
        board.assertSquare("g1", "g1, White knight", "Selected")
        board.assertSquare("f3", "f3, Empty", "Legal destination")

        board.holdPiece("e2", over = "e3")

        board.assertSquare("g1", "g1, White knight")
        board.assertSquare("f3", "f3, Empty")
        board.assertSquare("e2", "e2, White pawn", "Selected")
        board.assertSquare("e3", "e3, Empty", "Legal destination")
        board.assertSquare("e4", "e4, Empty", "Legal destination")
    }

    @Test
    fun c74_aCaptureIsDragged() = assertDragged(
        capture(),
        "e4" to "d5",
        AFTER_CAPTURE,
        "e4, Empty",
        "d5, White pawn"
    )

    @Test
    fun c74_castlingIsDragged() = assertDragged(
        castling(),
        "e1" to "c1",
        "4k3/8/8/8/8/8/8/2KR3R b - - 1 1",
        "e1, Empty",
        "c1, White king",
        "d1, White rook",
        "a1, Empty"
    )

    @Test
    fun c74_enPassantIsDragged() = assertDragged(
        enPassant(),
        "e5" to "d6",
        "4k3/8/3P4/8/8/8/8/4K3 b - - 0 2",
        "e5, Empty",
        "d5, Empty",
        "d6, White pawn"
    )

    @Test
    fun c74_aPawnLetGoOnTheLastRankAsksWhatItBecomes_whichCanBeCancelled() {
        launch(promotion()) { moved("N6k/8/8/8/8/8/8/7K b - - 0 1") }

        board.dragPiece("a7", "a8")
        board.awaitStatus("Promote pawn.")
        rule.onNodeWithTag("promotion").assertExists()
        board.tapText("Cancel: keep the pawn on a7")
        assertPawnStillChosen()
        assertNothingSent()

        board.dragPiece("a7", "a8")
        rule.onNodeWithContentDescription("Knight").performClick()
        board.awaitStatus("Black to move.")
        board.assertSquare("a8", "a8, White knight")
        assertMovedOnce("a7", "a8", promotion = "knight")
    }

    /** On Black's phone the board is drawn the other way round, with Black at the bottom. */
    @Test
    fun c74_withBlackAtTheBottomAPieceIsDraggedToTheSquareUnderTheFinger() {
        launch(at(AFTER_E4, "b8c6", "b8a6", "e7e5", "e7e6").put("seat", "black")) {
            moved("r1bqkbnr/pppppppp/2n5/8/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 1 2")
        }
        assertTrue("Black's side is lower", top("square-b8") > top("square-c6"))

        board.holdPiece("b8", over = "c6")
        assertTrue("the square under the finger is ringed", isRinged("c6"))
        board.letGo()

        board.awaitStatus("White to move.")
        board.assertSquare("b8", "b8, Empty")
        board.assertSquare("c6", "c6, Black knight")
        assertMovedOnce("b8", "c6")
    }

    /** Local game's choosing promotion, Cancel, which online play shares. */
    @Test
    fun c5_aCancelledPromotionKeepsThePawnSelected_andATapAsksAgain() {
        launch(promotion()) { moved("N6k/8/8/8/8/8/8/7K b - - 0 1") }

        board.tap("a7", "a8")
        board.awaitStatus("Promote pawn.")
        board.tapText("Cancel: keep the pawn on a7")
        assertPawnStillChosen()
        assertNothingSent()

        board.tap("a8")
        rule.onNodeWithContentDescription("Knight").performClick()
        board.awaitStatus("Black to move.")
        board.assertSquare("a7", "a7, Empty")
        board.assertSquare("a8", "a8, White knight")
        assertMovedOnce("a7", "a8", promotion = "knight")
    }

    /** The other finger taps c2, whose pawn can go to c3 too. */
    @Test
    fun c74_anotherFingerOnTheBoardChangesNothing_andThePieceHeldIsTheOneThatMoves() {
        launch(playing()) { moved(AFTER_NC3) }

        board.holdPiece("b1", over = "c3")
        board.square("c2").performTouchInput {
            down(1, center)
            up(1)
        }
        board.letGo()

        board.awaitStatus("Black to move.")
        assertMovedOnce("b1", "c3")
    }

    /** An opponent's piece, a pinned piece and an empty square. */
    @Test
    fun c74_nothingElseLifts() {
        launch(at("4r1k1/8/8/8/8/8/4B3/4K3 w - - 0 1", "e1d1", "e1d2", "e1f1", "e1f2"))
        val before = picture("board")

        for (from in listOf("e8", "e2", "c4")) {
            board.holdPiece(from, over = "d3")
            assertTrue("$from is where it was", before.contentEquals(picture("board")))
            board.letGo()
            rule.waitForIdle()
        }

        assertNothingSent()
        assertTrue("nothing changed", before.contentEquals(picture("board")))
    }

    @Test
    fun c74_nothingLiftsOnTheOpponentsTurn() {
        launch(moved(AFTER_E4, from = playing()), headline = "Black to move")
        val before = picture("board")

        board.holdPiece("d2", over = "d4")
        assertTrue("it is where it was", before.contentEquals(picture("board")))
        board.letGo()
        rule.waitForIdle()

        assertNothingSent()
    }

    @Test
    fun c75_letGoAnywhereElseThePieceGoesBackAndNothingIsSelectedOrSent() {
        launch(playing()) { moved(AFTER_E4) }
        val before = picture("board")
        val elsewhere = mapOf(
            "an illegal square" to board.centreOf("square-e5"),
            "another of your pieces" to board.centreOf("square-d2"),
            "off the board" to board.centreOf("strip-White")
        )

        for ((name, point) in elsewhere) {
            board.dragPiece("e2", point)
            rule.waitForIdle()
            assertTrue("$name: as it was", before.contentEquals(picture("board")))
            board.assertSquare("e2", "e2, White pawn")
            board.assertSquare("e4", "e4, Empty")
            board.awaitStatus("Your move.")
            assertNothingSent()
        }

        board.dragPiece("e2", "e4")
        board.awaitStatus("Black to move.")
        assertMovedOnce("e2", "e4")
    }

    @Test
    fun c75_letGoOnItsOwnSquareThePieceStaysSelected_andATapMovesIt() {
        launch(playing()) { moved(AFTER_E4) }

        board.dragPiece("e2", board.centreOf("square-e2") + Offset(px(10f), px(10f)))
        rule.waitForIdle()

        board.assertSquare("e2", "e2, White pawn", "Selected")
        board.assertSquare("e4", "e4, Empty", "Legal destination")
        rule.onNodeWithTag("dragged-piece").assertDoesNotExist()
        assertNothingSent()

        board.tap("e4")
        board.awaitStatus("Black to move.")
        assertMovedOnce("e2", "e4")
    }

    @Test
    fun c75_whenTheConnectionDropsMidDragThePieceGoesBack_andTheNextDragWorks() {
        launch(playing()) { moved(AFTER_E4) }

        board.holdPiece("e2", over = "e4")
        offline = true
        rule.runOnUiThread { model.retry() }
        board.awaitStatus(OFFLINE)
        rule.waitForIdle()
        val interrupted = picture("board")
        board.assertSquare("e2", "e2, White pawn")
        board.letGo()
        rule.waitForIdle()
        assertNothingSent()
        assertTrue("already back", interrupted.contentEquals(picture("board")))

        offline = false
        rule.runOnUiThread { model.retry() }
        board.awaitStatus("Your move.")
        board.assertSquare("e2", "e2, White pawn")
        board.dragPiece("e2", "e4")
        board.awaitStatus("Black to move.")
        assertMovedOnce("e2", "e4")
    }

    /** As when Android takes the touch for a back swipe, or shows something over the app. */
    @Test
    fun c75_whenAndroidCancelsTheTouchThePieceGoesBack_andTheNextDragWorks() {
        launch(playing()) { moved(AFTER_E4) }
        val before = picture("board")

        board.holdPiece("e2", over = "e4")
        rule.onNodeWithTag("board").performTouchInput { cancel() }
        rule.waitForIdle()

        assertTrue("as it was", before.contentEquals(picture("board")))
        assertNothingSent()

        board.dragPiece("e2", "e4")
        board.awaitStatus("Black to move.")
        assertMovedOnce("e2", "e4")
    }

    /**
     * The approved look (#283): twice its size and centred one square above the finger, its own
     * square empty and ringed, and the square under the finger ringed only where letting go
     * would make a move.
     */
    @Test
    fun c76_aHeldPieceIsLargerAndClearOfTheFinger_andOnlyALegalDestinationIsRingedUnderIt() {
        launch(playing())
        val square = bounds("square-e4")

        board.holdPiece("e2", over = "e4")

        val held = bounds("dragged-piece")
        assertEquals("twice its size", square.width * 0.9f * 2, held.width, px(1f))
        assertEquals("over the finger", square.center.x, held.center.x, px(1f))
        assertEquals("one square above", square.center.y - square.height, held.center.y, px(1f))
        assertTrue("clear of the finger", held.bottom < square.center.y)
        assertEquals("its own square is empty", CuteColors().boardLight, centre("square-e2"))
        assertTrue("and ringed", isRinged("e2"))
        assertTrue("the square under the finger is ringed", isRinged("e4"))
        assertFalse("a destination it isn't over is not", isRinged("e3"))

        board.moveHeldPiece("d5")
        assertFalse("nor is an illegal square under it", isRinged("d5"))
        assertFalse(isRinged("e4"))
        assertTrue("its own square still is", isRinged("e2"))
        board.letGo()
    }

    @Test
    fun c76_aHeldPieceIsDrawnOverTheStripsAndTheCube() {
        launch(playing())
        val square = Offset(0f, bounds("square-e4").height)
        val strip = picture("strip-Black")
        val numeral = inkInTheMiddle("cube")
        assertTrue("the cube's 1", numeral.isNotEmpty())

        board.holdPiece("e2", over = "e4")
        board.moveHeldPiece(board.centreOf("strip-Black") + square)
        assertFalse("over the strip", strip.contentEquals(picture("strip-Black")))
        board.moveHeldPiece(board.centreOf("cube") + square)
        val left = numeral.intersect(inkInTheMiddle("cube"))
        assertTrue("over the cube's 1", left.size < numeral.size / 2)
        board.letGo()
    }

    /** The square under the finger counts, not the one under the piece drawn above it. */
    @Test
    fun c74_theSquareUnderTheFingerDecides() {
        launch(playing()) { moved(AFTER_E3) }

        board.dragPiece("e2", "e3")

        board.awaitStatus("Black to move.")
        assertMovedOnce("e2", "e3")
    }

    @Test
    fun c76_aPieceGoesBackInAFifthOfASecond_orAtOnceWithRemoveAnimations() {
        launch(playing())
        board.holdPiece("e2", over = "e5")
        val held = bounds("dragged-piece")
        rule.mainClock.autoAdvance = false

        board.letGo()
        rule.mainClock.advanceTimeBy(100)
        val halfway = bounds("dragged-piece")
        assertTrue("smaller and lower", halfway.width < held.width && halfway.top > held.top)
        rule.mainClock.advanceTimeBy(150)
        rule.onNodeWithTag("dragged-piece").assertDoesNotExist()

        rule.mainClock.autoAdvance = true
        motion.scaleFactor = 0f
        board.holdPiece("e2", over = "e5")
        rule.mainClock.autoAdvance = false
        board.letGo()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        rule.onNodeWithTag("dragged-piece").assertDoesNotExist()
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun c76_draggingAPieceGivesNoHaptic() {
        launch(playing()) { moved(AFTER_E4) }

        board.dragPiece("d2", "d6")
        board.dragPiece("e2", "e4")
        board.awaitStatus("Black to move.")

        assertEquals(emptyList<HapticFeedbackType>(), haptics.toList())
    }

    /** On a short phone, where the bands stack below the board and the screen scrolls. */
    @Test
    fun c76_whereTheScreenScrolls_onlyADragFromAPieceThatCanLiftMovesAPiece() {
        launch(playing(), viewport = OnlineScreenStates.SHORT_PHONE) { moved(AFTER_E4) }
        val atTop = top("board")

        for (from in listOf("e4", "e1", "d7")) {
            board.holdPiece(from, board.centreOf("square-$from") - Offset(0f, px(40f)))
            val scrolled = top("board")
            board.letGo()
            assertTrue("dragging $from scrolls", scrolled < atTop - px(20f))
            rule.onNodeWithTag("strip-Black").performScrollTo()
            assertEquals("scrolled back", atTop, top("board"), 1f)
        }
        assertNothingSent()

        board.holdPiece("e2", over = "e4")
        val held = top("board")
        board.letGo()
        assertEquals("a held piece doesn't scroll", atTop, held, 1f)
        board.awaitStatus("Black to move.")
        assertMovedOnce("e2", "e4")
    }

    /** The system's own edge gesture, from both edges, starting on a piece that can lift. */
    @Test
    fun c76_theBackSwipeFromEitherEdgeWinsOverADrag_andTheNextDragWorks() {
        launch(playing()) { moved(AFTER_E4) }
        val before = picture("board")
        val backs = countBacks()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val inward = px(10f)

        for ((count, square) in listOf("a2", "h2").withIndex()) {
            val row = onScreen(square).y.toInt()
            val edge = if (square == "a2") inward else device.displayWidth - inward
            device.swipe(edge.toInt(), row, device.displayWidth / 2, row, 40)
            rule.waitUntil(BoardHarness.TIMEOUT) { backs.get() == count + 1 }
            rule.waitForIdle()
            assertTrue("$square is back", before.contentEquals(picture("board")))
        }
        assertNothingSent()

        board.dragPiece("e2", "e4")
        board.awaitStatus("Black to move.")
        assertMovedOnce("e2", "e4")
    }

    @Test
    fun c76_draggingAPieceAcrossTheBoardNeverGoesBack() {
        launch(at("4k3/8/8/8/1R6/8/8/4K3 w - - 0 1", "b4g4", "b4b5")) {
            moved("4k3/8/8/8/6R1/8/8/4K3 b - - 1 1")
        }
        val backs = countBacks()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val from = onScreen("b4")
        val to = onScreen("g4")

        device.swipe(from.x.toInt(), from.y.toInt(), to.x.toInt(), to.y.toInt(), 20)

        board.awaitStatus("Black to move.")
        assertMovedOnce("b4", "g4")
        assertEquals(0, backs.get())
    }

    /** Counts each Back that reaches the screen, which stays open. */
    private fun countBacks(): AtomicInteger {
        val backs = AtomicInteger()
        rule.runOnUiThread {
            rule.activity.onBackPressedDispatcher.addCallback(
                object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        backs.incrementAndGet()
                    }
                }
            )
        }
        return backs
    }

    private fun onScreen(square: String): Offset = board.square(square).fetchSemanticsNode().let {
        it.positionOnScreen + Offset(it.size.width / 2f, it.size.height / 2f)
    }

    private fun bounds(tag: String): Rect =
        rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    /** The top of the element tagged [tag] in the root, also when it is scrolled out of view. */
    private fun top(tag: String): Float =
        rule.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.y

    /** Where ink is drawn in the middle of the element tagged [tag], or of what is over it. */
    private fun inkInTheMiddle(tag: String): Set<Pair<Int, Int>> {
        val shown = rule.onNodeWithTag(tag).captureToImage().toPixelMap()
        val columns = shown.width / 3 until shown.width * 2 / 3
        val rows = shown.height / 3 until shown.height * 2 / 3
        return columns.flatMap { x -> rows.map { y -> x to y } }
            .filter { (x, y) -> shown[x, y] == CuteColors().ink }.toSet()
    }

    /** The colour in the middle of the element tagged [tag], or of what is over it. */
    private fun centre(tag: String): Color = rule.onNodeWithTag(tag).captureToImage().toPixelMap()
        .let { it[it.width / 2, it.height / 2] }

    /** Whether [square] has the selected piece's ring, 3 dp of ink inside its edge. */
    private fun isRinged(square: String): Boolean {
        val shown = board.square(square).captureToImage().toPixelMap()
        val inset = px(1.5f).toInt()
        // Below the finger, where the piece drawn above it covers nothing.
        val low = shown.height * 3 / 4
        val edges = listOf(
            shown[inset, low],
            shown[shown.width - 1 - inset, low],
            shown[shown.width / 2, shown.height - 1 - inset]
        )
        return edges.all { it == CuteColors().ink }
    }

    /** Drags [move] in [game], and checks it is sent once and shown as [squares] at [after]. */
    private fun assertDragged(
        game: JSONObject,
        move: Pair<String, String>,
        after: String,
        vararg squares: String
    ) {
        launch(game) { moved(after) }

        board.dragPiece(move.first, move.second)

        board.awaitStatus("Black to move.")
        for (square in squares) board.assertSquare(square.take(2), square)
        assertMovedOnce(move.first, move.second)
    }

    /** The pawn on a7 is as it was before its promotion was asked about. */
    private fun assertPawnStillChosen() {
        board.awaitStatus("Your move.")
        board.assertSquare("a7", "a7, White pawn", "Selected")
        board.assertSquare("a8", "a8, Empty", "Legal destination")
    }

    private fun assertNothingSent() = assertEquals(emptyList<JSONObject>(), posted.toList())

    private fun px(dp: Float) = with(rule.density) { dp.dp.toPx() }

    /** What is drawn where the element tagged [tag] is, including anything over it. */
    private fun picture(tag: String): IntArray =
        rule.onNodeWithTag(tag).captureToImage().toPixelMap().buffer

    /** Opens the board on [game], where each action gets what [react] answers. */
    private fun launch(
        game: JSONObject,
        headline: String = "Your move",
        viewport: DpSize? = null,
        react: (JSONObject) -> JSONObject? = { null }
    ) {
        current = game
        val transport = ServiceTransport { method, _, _, body ->
            if (method == "POST") {
                val action = JSONObject(checkNotNull(body))
                posted += action
                mayAnswer.await(BoardHarness.TIMEOUT, TimeUnit.MILLISECONDS)
                if (offline) throw IOException("reply lost")
                val after = react(action)
                    ?: return@ServiceTransport HttpResponse(409, "{\"error\":\"staleRevision\"}")
                current = after
                HttpResponse(
                    200,
                    JSONObject().put("seat", after.getString("seat"))
                        .put("acceptedRevision", after.getLong("revision"))
                        .put("game", after).toString()
                )
            } else {
                if (offline) throw IOException("offline")
                HttpResponse(200, JSONObject().put("game", current).toString())
            }
        }
        model = onlineGameViewModel(transport = transport)
        val recorder = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                haptics += hapticFeedbackType
            }
        }
        rule.setContent {
            CuteTheme {
                CompositionLocalProvider(LocalHapticFeedback provides recorder) {
                    Box(if (viewport == null) Modifier else Modifier.requiredSize(viewport)) {
                        OnlineGameScreen(model, onHome = {})
                    }
                }
            }
        }
        rule.waitUntil(BoardHarness.TIMEOUT) { model.uiState.value.game != null }
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(hasTestTag("status") and hasText(headline))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** The next action's reply waits until [mayAnswer] is counted down. */
    private fun holdReply() {
        mayAnswer = CountDownLatch(1)
    }

    /** Lets the service answer the action it holds, which it rejects. */
    private fun reject() {
        mayAnswer.countDown()
        board.awaitStatus("Action not applied.")
    }

    /** The service's game is [game] now, which the phone reads. */
    private fun show(game: JSONObject) {
        current = game.put("revision", current.getLong("revision") + 1)
        rule.runOnUiThread { model.retry() }
        board.awaitStatus("Your move.")
    }

    /** What White's strip says it has captured, and which side is [ahead] in material. */
    private fun assertCaptured(captured: String, ahead: String?) {
        rule.onNodeWithTag("captures-White").assertContentDescriptionEquals(captured)
        val advantage = rule.onNodeWithTag("advantage-White")
        if (ahead == null) {
            advantage.assertDoesNotExist()
        } else {
            advantage.assertContentDescriptionEquals(ahead)
        }
    }

    private fun assertMovedOnce(from: String, to: String, promotion: String? = null) {
        val action = posted.single()
        assertEquals("move", action.getString("kind"))
        assertEquals(from, action.getString("from"))
        assertEquals(to, action.getString("to"))
        assertEquals(promotion, action.optString("promotion").ifEmpty { null })
    }

    private fun assertSummary(spoken: String) = assertEquals(
        listOf(spoken),
        rule.onNodeWithTag("board").fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription]
    )

    /** The contract's opening position, White to move on White's phone, with every legal move. */
    private fun playing(): JSONObject = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open("lookup-playing.json")
            .bufferedReader().use { it.readText() }
    ).getJSONObject("response").getJSONObject("game")

    /** White to move at [fen], where the service lists [moves], such as `e2e4` and `a7a8queen`. */
    private fun at(fen: String, vararg moves: String) = playing()
        .put("fen", fen)
        .put(
            "legalMoves",
            JSONArray(
                moves.map { move ->
                    JSONObject().put("from", move.substring(0, 2)).put("to", move.substring(2, 4))
                        .apply { if (move.length > 4) put("promotion", move.substring(4)) }
                }
            )
        )

    private fun capture() = at("4k3/8/8/3p4/4P3/8/8/4K3 w - - 0 1", "e4d5", "e4e5", "e1e2")

    private fun castling() = at("4k3/8/8/8/8/8/8/R3K2R w KQ - 0 1", "e1g1", "e1c1", "e1e2")

    private fun enPassant() = at("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 2", "e5d6", "e5e6")

    private fun promotion() = at(
        "7k/P7/8/8/8/8/8/7K w - - 0 1",
        "a7a8queen",
        "a7a8rook",
        "a7a8bishop",
        "a7a8knight"
    )

    private fun inCheck() =
        at("R3r1k1/8/8/8/8/8/8/4K3 w - - 0 1", "a8e8", "e1d1", "e1f1").put("inCheck", true)

    /** The game after White's move, at [fen], Black to move, White having [whiteCaptured]. */
    private fun moved(
        fen: String,
        inCheck: Boolean = false,
        whiteCaptured: String? = null,
        from: JSONObject = current
    ) = JSONObject(from.toString())
        .put("revision", from.getLong("revision") + 1)
        .put("fen", fen)
        .put("inCheck", inCheck)
        .put("legalMoves", JSONArray())
        .put("offerDrawAvailable", false)
        .put(
            "captures",
            JSONObject().put("white", JSONArray(listOfNotNull(whiteCaptured)))
                .put("black", JSONArray())
        )

    private companion object {
        const val AFTER_E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1"
        const val AFTER_E3 = "rnbqkbnr/pppppppp/8/8/8/4P3/PPPP1PPP/RNBQKBNR b KQkq - 0 1"
        const val AFTER_NC3 = "rnbqkbnr/pppppppp/8/8/8/2N5/PPPPPPPP/R1BQKBNR b KQkq - 1 1"
        const val AFTER_CAPTURE = "4k3/8/8/3P4/8/8/8/4K3 b - - 0 1"
        const val OFFLINE =
            "Last confirmed position. Couldn’t confirm the latest game state."
    }
}
