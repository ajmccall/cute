package md.alasdair.cute.localgame

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import md.alasdair.cute.ui.theme.CuteColors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The interaction checks in docs/scenarios.md, one or more per local-game criterion, on the
 * running board, with accessibility checks on every action
 * (BoardHarness.enableAccessibilityChecks).
 */
@RunWith(AndroidJUnit4::class)
class LocalGameBoardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val board = BoardHarness(rule)

    @Before
    fun checkAccessibility() = board.enableAccessibilityChecks()

    @After
    fun cleanUp() = board.cleanUp()

    @Test
    fun c1_openingShowsWhiteAtTheBottomToMove_andReopeningRestoresTheGame() {
        board.launch()
        board.awaitText("White to move")

        board.assertSquare("e2", "e2, White pawn")
        board.assertSquare("e4", "e4, Empty")
        board.assertSquare("d8", "d8, Black queen")
        assertBottomLeft("a1", topRight = "h8")

        board.tap("g1", "f3")
        board.awaitText("Black to move")
        board.relaunch()
        board.awaitText("Black to move")

        board.assertSquare("f3", "f3, White knight")
        board.assertSquare("g1", "g1, Empty")
        board.tap("b8")
        board.assertSquare("c6", "c6, Empty", "Legal destination")
        board.assertSquare("a6", "a6, Empty", "Legal destination")
        board.tap("c6")
        board.awaitText("White to move")
        board.assertSquare("c6", "c6, Black knight")
    }

    @Test
    fun c2_selectReselectIllegalThenLegalMove() {
        board.launch()
        board.awaitText("White to move")

        board.tap("e2")
        board.assertSquare("e2", "e2, White pawn", "Selected")
        board.assertSquare("e3", "e3, Empty", "Legal destination")
        board.assertSquare("e4", "e4, Empty", "Legal destination")
        board.assertSquare("e5", "e5, Empty")

        board.tap("g1")
        board.assertSquare("e2", "e2, White pawn")
        board.assertSquare("e3", "e3, Empty")
        board.assertSquare("g1", "g1, White knight", "Selected")
        board.assertSquare("f3", "f3, Empty", "Legal destination")
        board.assertSquare("h3", "h3, Empty", "Legal destination")

        board.tap("g3")
        status().assertTextEquals("White to move")
        board.assertSquare("g1", "g1, White knight")
        board.assertSquare("f3", "f3, Empty")
        board.assertSquare("h3", "h3, Empty")
        board.assertSquare("g3", "g3, Empty")

        board.tap("g1", "f3")
        board.awaitText("Black to move")
        board.assertSquare("f3", "f3, White knight")
    }

    @Test
    fun c2_tappingAnEmptySquareClearsTheSelection() {
        board.launch()
        board.awaitText("White to move")

        board.tap("e2", "d4")

        status().assertTextEquals("White to move")
        board.assertSquare("e2", "e2, White pawn")
        board.assertSquare("e3", "e3, Empty")
        board.assertSquare("e4", "e4, Empty")
        board.assertSquare("d4", "d4, Empty")
    }

    @Test
    fun c2_tappingAnOpponentsPieceClearsTheSelection() {
        board.launch()
        board.awaitText("White to move")

        board.tap("g1", "e7")

        status().assertTextEquals("White to move")
        board.assertSquare("g1", "g1, White knight")
        board.assertSquare("f3", "f3, Empty")
        board.assertSquare("h3", "h3, Empty")
        board.assertSquare("e7", "e7, Black pawn")
    }

    @Test
    fun c2_castlingAndEnPassantAreOfferedAndPlayed() {
        board.seed("r3k2r/8/8/8/3Pp3/8/8/R3K2R b KQkq d3 0 1")
        board.launch()
        board.awaitText("Black to move")

        board.tap("e4")
        board.assertSquare("d3", "d3, Empty", "Legal destination")
        board.tap("d3")
        board.awaitText("White to move")
        board.assertSquare("d4", "d4, Empty")
        board.assertSquare("d3", "d3, Black pawn")

        board.tap("e1")
        board.assertSquare("g1", "g1, Empty", "Legal destination")
        board.assertSquare("c1", "c1, Empty", "Legal destination")
        board.tap("g1")
        board.awaitText("Black to move")
        board.assertSquare("g1", "g1, White king")
        board.assertSquare("f1", "f1, White rook")
    }

    @Test
    fun c2_promotionNeedsAChoiceAndCancelChangesNothing() {
        board.seed("4k3/1P5p/8/8/8/8/8/4K3 w - - 0 1")
        board.launch()
        board.awaitText("White to move")

        board.tap("b7", "b8")
        rule.onNodeWithText("Promote pawn").assertIsDisplayed()
        board.tapText("Cancel: keep the pawn on b7")
        status().assertTextEquals("White to move")
        board.assertSquare("b7", "b7, White pawn", "Selected")
        board.assertSquare("b8", "b8, Empty", "Legal destination")

        board.tap("b8")
        listOf("Queen", "Rook", "Bishop").forEach {
            rule.onNodeWithContentDescription(it).assertIsDisplayed()
        }
        rule.onNodeWithContentDescription("Knight").performClick()
        board.awaitText("Black to move")
        board.assertSquare("b8", "b8, White knight")
    }

    @Test
    fun c2_dismissingPromotionWithBackKeepsThePawnSelectedAndItsLegalDestination() {
        board.seed("4k3/1P5p/8/8/8/8/8/4K3 w - - 0 1")
        board.launch()
        board.awaitText("White to move")

        board.tap("b7", "b8")
        rule.onNodeWithText("Promote pawn").assertIsDisplayed()
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressBack()
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(hasText("Promote pawn")).fetchSemanticsNodes().isEmpty()
        }

        rule.onNodeWithText("Promote pawn").assertDoesNotExist()
        status().assertTextEquals("White to move")
        board.assertSquare("b7", "b7, White pawn", "Selected")
        board.assertSquare("b8", "b8, Empty", "Legal destination")

        board.tap("b8")
        rule.onNodeWithText("Promote pawn").assertIsDisplayed()
        rule.onNodeWithContentDescription("Knight").performClick()
        board.awaitText("Black to move")
        board.assertSquare("b8", "b8, White knight")
    }

    @Test
    fun c3_theNextPlayersPiecesComeToTheBottomAndCheckIsNamed() {
        board.seed("4k3/8/8/8/8/8/8/4K2R w K - 0 1")
        board.launch()
        board.awaitText("White to move")
        assertBottomLeft("a1", topRight = "h8")

        board.tap("h1", "h8")
        board.awaitStatus("Black to move. Check.")

        assertBottomLeft("h8", topRight = "a1")
        rule.onNodeWithText("Confirm").assertDoesNotExist()
        board.tap("e8")
        board.assertSquare("e7", "e7, Empty", "Legal destination")
        board.tap("e7")
        board.awaitText("White to move")
    }

    @Test
    fun c4_foolsMateEndsAndFreezesTheBoard_thenNextGameStartsAtOnce() {
        board.launch()
        board.awaitText("White to move")

        listOf("f2" to "f3", "e7" to "e5", "g2" to "g4").forEachIndexed { i, (from, to) ->
            board.tap(from, to)
            board.awaitText(if (i % 2 == 0) "Black to move" else "White to move")
        }
        board.tap("d8", "h4")
        board.awaitStatus("Game over. Black wins 1 point. Checkmate. Black reaches 1 of 15.")

        board.square("e1").assertIsNotEnabled()
        board.assertSquare("h4", "h4, Black queen")
        rule.onNodeWithText("Resign").assertDoesNotExist()
        rule.onNodeWithText("Agree draw").assertDoesNotExist()
        board.relaunch()
        board.awaitText("Black wins 1 point")
        board.assertSquare("e1", "e1, White king", "In check")

        rule.onNodeWithText("Next game").performScrollTo()
        board.tapText("Next game")
        board.awaitText("White to move")
        rule.onNodeWithText("Replace this match?").assertDoesNotExist()
        board.assertSquare("e2", "e2, White pawn")
    }

    @Test
    fun c4_stalemateAndInsufficientMaterialEndTheGame() {
        board.seed("7k/8/6K1/8/8/8/8/5Q2 w - - 0 1")
        board.launch()
        board.awaitText("White to move")

        board.tap("f1", "f7")
        board.awaitStatus("Game over. Draw: half a point each. Stalemate.")

        board.seed("4k3/8/8/8/8/8/3p4/4K1B1 w - - 0 1")
        board.relaunch()
        board.awaitStatus("White to move. Check.")
        board.tap("e1", "d2")
        board.awaitStatus("Game over. Draw: half a point each. Insufficient material.")
    }

    @Test
    fun c4_twoKnightsAgainstAKingPlaysOn() {
        board.seed("4k3/8/8/8/8/8/3p4/4K1NN w - - 0 1")
        board.launch()
        board.awaitStatus("White to move. Check.")

        board.tap("e1", "d2")

        board.awaitText("Black to move")
    }

    @Test
    fun c4_resignationIsConfirmedOrCancelled() {
        board.launch()
        board.awaitText("White to move")

        board.tapText("Resign")
        rule.onNodeWithText("Resign as White?").assertIsDisplayed()
        rule.onNodeWithText("Black wins 1 point and the game.").assertIsDisplayed()
        board.keepPlaying()
        status().assertTextEquals("White to move")
        rule.onNodeWithText("Resign as White?").assertDoesNotExist()

        board.tapText("Resign")
        board.confirm()
        board.awaitStatus("Game over. Black wins 1 point. White resigned. Black reaches 1 of 15.")
    }

    @Test
    fun c4_agreedDrawIsConfirmedOrCancelled() {
        board.launch()
        board.awaitText("White to move")

        board.tapText("Agree draw")
        rule.onNodeWithText("Do both players agree to a draw?").assertIsDisplayed()
        rule.onNodeWithText("You each get ½ point, half the stake of 1.").assertIsDisplayed()
        board.keepPlaying()
        status().assertTextEquals("White to move")

        board.tapText("Agree draw")
        board.confirm()
        board.awaitStatus("Game over. Draw: half a point each. Draw agreed.")
    }

    @Test
    fun c13_replacingAMatchUnderWayAsksFirst() {
        board.launch()
        board.awaitText("White to move")
        board.tap("e2", "e4")
        board.awaitText("Black to move")

        board.newMatchFromMore()
        rule.onNodeWithText("Replace this match?").assertIsDisplayed()
        board.keepPlaying()
        status().assertTextEquals("Black to move")
        board.assertSquare("e4", "e4, White pawn")

        board.newMatchFromMore()
        board.confirm()
        board.awaitText("White to move")
        board.assertSquare("e2", "e2, White pawn")
        board.assertSquare("e4", "e4, Empty")
    }

    @Test
    fun c5_anUnreadableGameIsReportedWithoutAFreshBoard_andRetryOpensIt() {
        board.seed("rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq e6 0 2")
        val saved = board.gameFile.readText()
        board.gameFile.writeText("damaged")
        board.launch()

        board.awaitText("Couldn’t open the saved game.")
        rule.onNodeWithTag("board").assertDoesNotExist()
        rule.onNodeWithText("New match").assertIsDisplayed()
        assertTrue(board.gameFile.readText() == "damaged")

        board.gameFile.writeText(saved)
        board.tapText("Retry")
        board.awaitText("White to move")
        board.assertSquare("e4", "e4, White pawn")
        board.assertSquare("e5", "e5, Black pawn")
    }

    @Test
    fun c5_aMoveThatCantBeSavedIsReportedAndNotShown_andRetrySavesIt() {
        board.launch()
        board.awaitText("White to move")
        board.folder.setWritable(false)

        board.tap("e2", "e4")
        board.awaitText("Change not saved.")
        status().assertTextEquals("Change not saved.")
        board.assertSquare("e2", "e2, White pawn")
        board.assertSquare("e4", "e4, Empty")
        listOf("Resign", "Agree draw", "More").forEach {
            rule.onNodeWithText(it).assertDoesNotExist()
        }

        board.folder.setWritable(true)
        board.tapText("Retry")
        board.awaitText("Black to move")
        rule.onNodeWithText("Change not saved.").assertDoesNotExist()
        board.relaunch()
        board.awaitText("Black to move")
        board.assertSquare("e4", "e4, White pawn")
    }

    @Test
    fun interaction_pinnedPieceAndCastlingThroughCheck() {
        board.seed("4r1k1/8/8/8/8/8/4R3/4K3 w - - 0 1")
        board.launch()
        board.awaitText("White to move")
        board.tap("e2")
        board.assertSquare("d2", "d2, Empty")
        board.assertSquare("e3", "e3, Empty", "Legal destination")

        board.seed("4kr2/8/8/8/8/8/8/4K2R w K - 0 1")
        board.relaunch()
        board.awaitText("White to move")
        board.tap("e1")
        board.assertSquare("g1", "g1, Empty")
        board.assertSquare("d1", "d1, Empty", "Legal destination")
    }

    @Test
    fun interaction_enPassantRestoresAndExpires() {
        board.seed("4k3/8/8/8/3Pp3/8/8/4K3 b - d3 0 1")
        board.launch()
        board.awaitText("Black to move")
        board.relaunch()
        board.awaitText("Black to move")
        board.tap("e4")
        board.assertSquare("d3", "d3, Empty", "Legal destination")
        board.tap("e8", "f8")
        board.awaitText("White to move")
        board.tap("e1", "f1")
        board.awaitText("Black to move")
        board.tap("e4")
        board.assertSquare("d3", "d3, Empty")
    }

    /** The gesture itself is online-game#C74 to C76, checked in OnlineMoveBoardTest. */
    @Test
    fun c40_aDraggedMoveIsPlayedAndSaved_andACancelledDragChangesNothing() {
        board.launch()
        board.awaitText("White to move")

        board.dragPiece("g1", "g4")
        rule.waitForIdle()
        status().assertTextEquals("White to move")
        board.assertSquare("g1", "g1, White knight")
        board.assertSquare("f3", "f3, Empty")

        board.dragPiece("g1", "f3")
        board.awaitText("Black to move")
        board.relaunch()
        board.awaitText("Black to move")
        board.assertSquare("f3", "f3, White knight")
        board.assertSquare("g1", "g1, Empty")
    }

    /** So that a good drop never looks like a cancelled one, not even for a moment (#283). */
    /** Only the cube's gestures give one here; online, moves do too (online-game#C86). */
    @Test
    fun c29_aMoveGivesNoHaptic_tappedOrDragged() {
        board.launch()
        board.awaitText("White to move")

        board.tap("e2", "e4")
        board.awaitText("Black to move")
        board.dragPiece("e7", "e5")
        board.awaitText("White to move")

        assertTrue(board.haptics.isEmpty())
    }

    @Test
    fun c40_aPieceLetGoStaysOnItsNewSquareWhileItsMoveIsSaved() {
        board.launch()
        board.awaitText("White to move")
        board.holdSaves()

        board.dragPiece("g1", "f3")
        rule.waitForIdle()

        val piece = rule.onNodeWithTag("dragged-piece").fetchSemanticsNode().boundsInRoot
        val square = board.square("f3").fetchSemanticsNode().boundsInRoot
        assertEquals("its own size", square.width * 0.9f, piece.width, 2f)
        assertEquals(square.center.x, piece.center.x, 1f)
        assertEquals(square.center.y, piece.center.y, 1f)
        val old = board.square("g1").captureToImage().toPixelMap()
        assertEquals("g1 is empty", CuteColors().boardDark, old[old.width / 2, old.height / 2])

        board.finishSaving()
        board.awaitText("Black to move")
        board.assertSquare("f3", "f3, White knight")
        rule.onNodeWithTag("dragged-piece").assertDoesNotExist()
    }

    @Test
    fun c40_aDraggedMoveThatCantBeSavedGoesBack() {
        board.launch()
        board.awaitText("White to move")
        board.folder.setWritable(false)

        board.dragPiece("e2", "e4")
        board.awaitText("Change not saved.")
        rule.onNodeWithTag("dragged-piece").assertDoesNotExist()
        board.assertSquare("e2", "e2, White pawn")
        board.tap("e2")
        rule.onNodeWithTag("dragged-piece").assertDoesNotExist()

        board.folder.setWritable(true)
        board.dragPiece("e2", "e4")
        board.awaitText("Black to move")
        board.assertSquare("e4", "e4, White pawn")
    }

    @Test
    fun c40_noPieceLiftsWhileAPromotionIsChosen() {
        board.seed("4k3/P7/8/8/8/8/8/4K3 w - - 0 1")
        board.launch()
        board.awaitText("White to move")

        board.dragPiece("a7", "a8")
        rule.onNodeWithTag("promotion").assertExists()
        board.holdPiece("e1", over = "e2")
        rule.onNodeWithTag("dragged-piece").assertDoesNotExist()
        board.letGo()

        board.tapText("Cancel: keep the pawn on a7")
        board.dragPiece("e1", "e2")
        board.awaitText("Black to move")
        board.assertSquare("e2", "e2, White king")
        board.assertSquare("a7", "a7, White pawn")
    }

    private fun status() = board.status()

    private fun assertBottomLeft(bottomLeft: String, topRight: String) {
        val low = board.square(bottomLeft).fetchSemanticsNode().boundsInRoot
        val high = board.square(topRight).fetchSemanticsNode().boundsInRoot
        assertTrue("$bottomLeft is below $topRight", low.top > high.top)
        assertTrue("$bottomLeft is left of $topRight", low.left < high.left)
    }
}
