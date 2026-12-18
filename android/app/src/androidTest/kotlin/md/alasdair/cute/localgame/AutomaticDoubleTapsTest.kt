package md.alasdair.cute.localgame

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import md.alasdair.cute.Fingers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The automatic double's two private prompts in Pass-and-play, and the tap safeguard that keeps
 * White's taps from answering for Black (local-game#C22, C32), driven by fingers landing and
 * lifting at chosen times on the running board.
 */
@RunWith(AndroidJUnit4::class)
class AutomaticDoubleTapsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)
    private val fingers = Fingers(rule)

    @Before fun checkAccessibility() = board.enableAccessibilityChecks()

    @After fun cleanUp() = board.cleanUp()

    @Test
    fun c22_blacksPromptComesStraightAfterWhitesAnswer_inTheSamePlace_withNothingToConfirm() {
        startAtWhitesPrompt()
        val whites = answers()

        rule.onNodeWithText("Stop").performClick()

        board.awaitAutomaticChoice("Black", proposed = 2)
        rule.onNodeWithTag("confirmation").assertDoesNotExist()
        rule.onNodeWithText("Keep playing").assertDoesNotExist()
        assertEquals("Black's answers are where White's were", whites, answers())
        assertEquals(
            "Black's prompt offers only Continue and Stop",
            listOf("Continue", "Stop"),
            bandBelowButtons()
        )
    }

    @Test
    fun c22_blacksPromptLooksAndIsAnnouncedTheSame_whicheverAnswerWhiteGave() {
        startAtWhitesPrompt()
        rule.onNodeWithText("Continue").performClick()
        board.awaitAutomaticChoice("Black", proposed = 2)
        val afterContinue = blacksPrompt()

        board.seed(MILESTONE)
        board.relaunch()
        board.awaitText("White to move")
        board.tap("e2", "e4")
        board.awaitAutomaticChoice("White", proposed = 2)
        rule.onNodeWithText("Stop").performClick()
        board.awaitAutomaticChoice("Black", proposed = 2)
        val afterStop = blacksPrompt()

        assertEquals(afterContinue.spoken, afterStop.spoken)
        assertEquals(afterContinue.answers, afterStop.answers)
        assertTrue(
            "Black's prompt looks the same after White's Stop as after White's Continue",
            afterContinue.screen.sameAs(afterStop.screen)
        )
        board.status().assertContentDescriptionEquals(
            "Black, choose privately. Automatic double. " +
                "If only one of you continues, they win 1 point. " +
                "Continue: both continue: play for 2 points. " +
                "Stop: both stop: draw, half a point each."
        )
    }

    @Test
    fun c32_whitesFastDoubleTapOnContinue_leavesBlacksChoiceToBlack() {
        startAtWhitesPrompt()
        val continueAt = centreOf("Continue")
        val first = fingers.now()

        fingers.tap(continueAt, first)
        board.awaitAutomaticChoice("Black", proposed = 2)
        fingers.tap(continueAt + Offset(3f, 2f), first + Fingers.TAP_MILLIS + 120)

        assertStillBlacksChoice()
        fingers.tap(centreOf("Stop"))
        board.awaitStatus(
            "Game over. White wins 1 point. Automatic double: White continued, Black stopped. " +
                "White reaches 1 of 15."
        )
        board.relaunch()
        board.awaitText("White wins 1 point")
    }

    @Test
    fun c32_blacksOwnFirstTapActsAtOnce_evenStraightAfterWhitesAnswer() {
        startAtWhitesPrompt()
        val first = fingers.now()

        fingers.tap(centreOf("Continue"), first)
        board.awaitAutomaticChoice("Black", proposed = 2)
        fingers.tap(centreOf("Stop"), first + Fingers.TAP_MILLIS + 120)

        board.awaitStatus(
            "Game over. White wins 1 point. Automatic double: White continued, Black stopped. " +
                "White reaches 1 of 15."
        )
    }

    @Test
    fun c32_aTapInTheSamePlaceOnceTheDoubleTapTimeHasPassed_answersForBlack() {
        startAtWhitesPrompt()
        val continueAt = centreOf("Continue")
        val first = fingers.now()

        fingers.tap(continueAt, first)
        board.awaitAutomaticChoice("Black", proposed = 2)
        fingers.tap(continueAt, maxOf(fingers.now(), first + Fingers.TAP_MILLIS + 400))

        board.awaitText("Black to move")
        board.cube().assertContentDescriptionEquals("Doubling cube at 2, free.")
    }

    @Test
    fun c32_aTouchAlreadyDownWhenBlacksPromptAppears_doesNotActWhenItLifts() {
        startAtWhitesPrompt()
        val held = fingers.now()

        fingers.down(0, centreOf("Stop"), held)
        fingers.down(1, centreOf("Continue"), held + 20)
        fingers.up(1, held + 20 + Fingers.TAP_MILLIS)
        board.awaitAutomaticChoice("Black", proposed = 2)
        fingers.up(0, held + 600)

        assertStillBlacksChoice()
    }

    @Test
    fun c32_aFastDoubleTapOnNextGame_doesNotActOnTheNewGamesActions() {
        board.launch()
        board.awaitText("White to move")
        val agreeDraw = boundsOf("Agree draw")
        board.offer()
        board.awaitText("White doubles to 2.")
        board.tapText("Decline")
        board.awaitText("White wins 1 point")
        val shared = boundsOf("Next game").intersect(agreeDraw)
        assertTrue("Next game and Agree draw share a place", shared.width > 0 && shared.height > 0)
        val first = fingers.now()

        fingers.tap(shared.center, first)
        board.awaitText("White to move")
        fingers.tap(shared.center + Offset(2f, 1f), first + Fingers.TAP_MILLIS + 120)

        rule.onNodeWithTag("confirmation").assertDoesNotExist()
        board.status().assertTextEquals("White to move")
    }

    /** A fresh game one move from the opening milestone, with Automatic doubles on. */
    private fun startAtWhitesPrompt() {
        board.seed(MILESTONE)
        board.launch()
        board.awaitText("White to move")
        board.turnOnAutomaticDoubles()
        board.tap("e2", "e4")
        board.awaitAutomaticChoice("White", proposed = 2)
    }

    /** Black's prompt still waits for Black's own answer, also once the board is reopened. */
    private fun assertStillBlacksChoice() {
        Thread.sleep(SETTLE_MILLIS)
        rule.waitForIdle()
        board.awaitAutomaticChoice("Black", proposed = 2)
        board.relaunch()
        board.awaitAutomaticChoice("Black", proposed = 2)
    }

    private data class Answers(val continueAt: Rect, val stopAt: Rect)

    private fun answers() = Answers(
        rule.onNodeWithText("Continue").fetchSemanticsNode().boundsInRoot,
        rule.onNodeWithText("Stop").fetchSemanticsNode().boundsInRoot
    )

    private data class Prompt(val spoken: List<String>, val answers: Answers, val screen: Bitmap)

    private fun blacksPrompt(): Prompt {
        rule.waitForIdle()
        return Prompt(
            board.status().fetchSemanticsNode().config[SemanticsProperties.ContentDescription],
            answers(),
            settledScreen()
        )
    }

    /**
     * The screen once nothing on it is still changing. The platform's highlight on the last
     * square tapped fades on its own clock, in real time, not the test's, so it can still be
     * fading when the prompt arrives; a player never sees it once it has gone. Captures are
     * taken a little apart until two in a row match, within the harness's timeout.
     */
    private fun settledScreen(): Bitmap {
        val deadline = SystemClock.uptimeMillis() + BoardHarness.TIMEOUT
        var last = rule.onRoot().captureToImage().asAndroidBitmap()
        while (SystemClock.uptimeMillis() < deadline) {
            Thread.sleep(SETTLE_STEP_MILLIS)
            rule.waitForIdle()
            val next = rule.onRoot().captureToImage().asAndroidBitmap()
            if (next.sameAs(last)) return next
            last = next
        }
        return last
    }

    /** The labels of the buttons below the bottom strip, left to right. */
    private fun bandBelowButtons(): List<String> {
        val strips = rule.onAllNodesWithTag("strip-White").fetchSemanticsNodes() +
            rule.onAllNodesWithTag("strip-Black").fetchSemanticsNodes()
        val below = strips.maxOf { it.boundsInRoot.bottom }
        return rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
            .filter { it.boundsInRoot.top >= below }
            .sortedBy { it.boundsInRoot.left }
            .map { node ->
                node.config.getOrElse(SemanticsProperties.Text) { emptyList() }
                    .firstOrNull()?.text.orEmpty()
            }
    }

    private fun boundsOf(text: String): Rect =
        rule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot

    private fun centreOf(text: String): Offset = boundsOf(text).center

    companion object {
        /** No knight or bishop is left, so White's first move reaches the opening milestone. */
        const val MILESTONE = "4k3/8/8/8/8/8/4P3/4K2R w K - 0 1"

        /** Long enough for a tap that got through to have saved and shown its answer. */
        const val SETTLE_MILLIS = 600L

        /** Between two captures of a screen that may still be changing. */
        const val SETTLE_STEP_MILLIS = 250L
    }
}
