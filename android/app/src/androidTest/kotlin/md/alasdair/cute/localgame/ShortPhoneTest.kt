package md.alasdair.cute.localgame

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pass-and-play on a short phone at the default text size (local-game#C35): a 360 × 640 phone
 * leaves the board 536 under its status bar and the top app bar, too little for the bands round
 * the full-width board, so both stack below it.
 */
@RunWith(AndroidJUnit4::class)
class ShortPhoneTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val board = BoardHarness(rule)
    private val stacked = StackedBoard(rule, board, SHORT_PHONE)

    @Before
    fun checkAccessibility() = board.enableAccessibilityChecks()

    @After
    fun cleanUp() = board.cleanUp()

    @Test
    fun c35_theBandsStackBelowTheFullWidthBoard_withTheActionsRightUnderYourStrip() {
        board.launch(SHORT_PHONE)
        board.awaitText("White to move")

        stacked.assertStacked(columns = false)
        stacked.assertWhollyShown("Agree draw", "Resign", "More")
    }

    @Test
    fun c35_aDoubleArrivesBelowTheFirstScreen_andNothingMovesOrScrolls() {
        board.launch(SHORT_PHONE)
        board.awaitText("White to move")
        val place = stacked.place()

        board.offer()
        board.awaitStatus(
            "Black to answer. White doubles to 2. Take: play for 2 points. " +
                "Decline: White wins 1 point."
        )

        stacked.assertInPlace(place, "a double to answer")
        stacked.assertPromptBelow(listOf("Take", "Decline"), columns = false)
        stacked.assertWhollyShown("Take", "Play for 2 points", "Decline", "White wins 1 point")
    }

    @Test
    fun c35_theFirstCaptureNeverPushesTheBoardOrTheActions() {
        board.seed("4k3/8/8/3p4/4P3/8/8/4K3 w - - 0 1")
        board.launch(SHORT_PHONE)
        board.awaitText("White to move")
        val place = stacked.place()

        board.tap("e4", "d5")
        board.awaitText("Black to move")

        stacked.assertInPlace(place, "after the first capture")
    }

    companion object {
        /** What a 360 × 640 phone leaves under its status bar, the top app bar and gesture bar. */
        val SHORT_PHONE = DpSize(360.dp, 536.dp)
    }
}
