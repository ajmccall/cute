package md.alasdair.cute.onlinegame

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlin.math.abs
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.localgame.DisplaySettings
import md.alasdair.cute.onlinegame.OnlineScreenStates.RESIGNATION_SENT
import md.alasdair.cute.onlinegame.OnlineScreenStates.SHORT_PHONE
import md.alasdair.cute.onlinegame.OnlineScreenStates.automatic
import md.alasdair.cute.onlinegame.OnlineScreenStates.drawDeclined
import md.alasdair.cute.onlinegame.OnlineScreenStates.drawDeclinedInCheck
import md.alasdair.cute.onlinegame.OnlineScreenStates.theirMove
import md.alasdair.cute.onlinegame.OnlineScreenStates.theyDoubled
import md.alasdair.cute.onlinegame.OnlineScreenStates.theyOfferedDraw
import md.alasdair.cute.onlinegame.OnlineScreenStates.theyOfferedDrawThenChecked
import md.alasdair.cute.onlinegame.OnlineScreenStates.youOfferedDraw
import md.alasdair.cute.onlinegame.OnlineScreenStates.youOfferedDrawThenChecked
import md.alasdair.cute.onlinegame.OnlineScreenStates.yourMove
import md.alasdair.cute.ui.theme.CuteTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/**
 * The online game screen at Android's largest font scale, 200%, set on the device so the
 * platform's own nonlinear sizes apply (local-game#C35 through online-game#C40): the bands
 * stack below the full-width board with the move arrows and then Offer draw, Resign and More as
 * full-width buttons, the strips keep two lines, a prompt that arrives below the first screen
 * moves nothing, and every text is wholly shown.
 */
class OnlineGameLargeTextTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)
    private var state by mutableStateOf(OnlineGameState())

    @get:Rule val chain: RuleChain = RuleChain.outerRule(DisplaySettings(2f)).around(rule)

    @Before fun awaitFontScale() {
        val deadline = SystemClock.uptimeMillis() + 30_000
        while (rule.activity.resources.configuration.fontScale != 2f) {
            check(SystemClock.uptimeMillis() < deadline) { "Activity not at font scale 2" }
            SystemClock.sleep(100)
        }
        board.enableAccessibilityChecks()
    }

    @After fun cleanUp() = board.cleanUp()

    @Test
    fun c35_theBandsStackBelowTheBoard_withTheGameActionsAsFullWidthButtonsUnderYourStrip() {
        launch(yourMove())
        board.awaitStatus("Your move.")

        assertStacked(width = rule.onRoot().fetchSemanticsNode().size.width.toFloat())
        assertWhollyShown("Offer draw", "Resign", "More")
    }

    /** They grow by one from 16, not as text of that size does (design: Largest text sizes). */
    @Test
    fun c36_theArrowsTrianglesAre17Wide() {
        launch(yourMove())

        for (arrow in listOf("Previous move", "Next move")) {
            val triangle = bounds(
                rule.onNodeWithContentDescription(arrow, useUnmergedTree = true)
            )
            assertEquals(arrow, px(17f), triangle.width, 1f)
            assertEquals(arrow, px(17f), triangle.height, 1f)
        }
    }

    @Test
    fun c35_onAShortPhone_aDoubleArrivesBelowTheFirstScreen_andNothingMovesOrScrolls() {
        launch(theirMove(), SHORT_PHONE)
        assertStacked(width = px(SHORT_PHONE.width.value))
        val before = place()

        show(theyDoubled())
        board.awaitStatus(
            "Black doubles to 2. Take: play for 2 points. Decline: lose 1 point."
        )

        assertEquals("nothing moves or scrolls", before, place())
        assertTrue(
            "the board on the first screen",
            bounds(rule.onNodeWithTag("board")).bottom <= px(SHORT_PHONE.height.value)
        )
        action("Resign").assertIsNotEnabled()
        action("More").assertIsEnabled()
        board.status().assert(readFirst())
        val status = bounds(board.status())
        val take = bounds(rule.onNode(hasText("Take", substring = true)))
        val decline = bounds(rule.onNode(hasText("Decline", substring = true)))
        assertTrue("after the band above", take.top >= status.bottom)
        assertTrue("full width, one under another", decline.top >= take.bottom)
        assertWhollyShown("Take", "Play for 2 points", "Decline", "Lose 1 point")
    }

    @Test
    fun c35_onAShortPhone_anAutomaticDoublesChoicesAreWhollyShownBelowTheBand() {
        launch(yourMove(), SHORT_PHONE)
        val before = place()

        show(automatic(answer = null))
        board.awaitStatus(
            "Your choice is private. Automatic double. If only one of you continues, they win " +
                "1 point. Continue: both continue: play for 2 points. Stop: both stop: draw, " +
                "half a point each."
        )

        assertEquals(before, place())
        assertWhollyShown("Continue", "Both continue: play for 2 points", "Stop")
    }

    @Test
    fun c37_moreIsReadableAtTheLargestText() {
        launch(yourMove(), SHORT_PHONE)

        rule.onNodeWithText("More").performScrollTo().performClick()

        val placed = SemanticsMatcher("placed") { it.layoutInfo.isPlaced }
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(hasText("Always on in online games.") and placed, true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertWhollyShown(
            "Automatic doubles",
            "Always on in online games.",
            "ALWAYS ON",
            "THIS MATCH",
            "Leave match",
            "Asks first. You lose the match.",
            "About Chess Up to 11",
            within = hasAnyAncestor(hasTestTag("more"))
        )
    }

    /**
     * A draw offer to answer, on a short phone, on the opponent's turn and then on yours in
     * check: nothing moves, the offer is read first, and Accept draw and Decline draw, with what
     * each earns, are wholly shown (online-game#C58).
     */
    @Test
    fun c58_onAShortPhone_aDrawOfferAndItsAnswersAreWhollyShown() {
        launch(theirMove(), SHORT_PHONE)
        val before = place()

        show(theyOfferedDraw())
        board.awaitStatus(
            "Black offered a draw. Black to move. Accept draw: half a point each. " +
                "Decline draw: play on. A move or a double also declines it."
        )
        assertEquals("nothing moves or scrolls", before, place())
        board.status().assert(readFirst())
        assertDrawOfferShown("BLACK TO MOVE", "Answer now, or wait for your move.")

        show(theyOfferedDrawThenChecked())
        board.awaitStatus("Your move. Check.")
        rule.onNodeWithTag("status-apart").assertContentDescriptionEquals(
            "Black offered a draw. Or play on: a move or a double declines it."
        )
        assertDrawOfferShown("YOUR MOVE · CHECK", "Or play on: a move or a double declines it.")
    }

    private fun assertDrawOfferShown(caption: String, hint: String) {
        // Captions are shown in capitals.
        assertStatusShown("Black offered a draw.", caption)
        assertWhollyShown(hint, within = hasAnyAncestor(hasTestTag("status-apart")))
        assertWhollyShown(
            "Accept draw",
            "Draw: ½ point each",
            "Decline draw",
            "Play on",
            "Offer draw",
            "Resign"
        )
    }

    /** What the offerer is told, before and after a decline, is wholly shown (C52, C55, C58). */
    @Test
    fun c58_onAShortPhone_yourOfferAndItsDeclineAreWhollyShown() {
        launch(youOfferedDraw(), SHORT_PHONE)
        board.awaitStatus(
            "Your move. You offered a draw. It stands until Black answers or moves."
        )
        assertStatusShown(
            "Your move",
            "YOU OFFERED A DRAW",
            "It stands until Black answers or moves."
        )
        assertWhollyShown("Draw offered")

        show(youOfferedDrawThenChecked())
        board.awaitStatus("Black to move. Check.")
        rule.onNodeWithTag("status-apart").assertContentDescriptionEquals(
            "You offered a draw. If Black moves instead, that declines it."
        )
        assertStatusShown("Black to move", "CHECK · YOU OFFERED A DRAW")
        assertWhollyShown(
            "If Black moves instead, that declines it.",
            within = hasAnyAncestor(hasTestTag("status-apart"))
        )

        show(drawDeclined())
        board.awaitStatus("Your move. Draw declined. You can offer again on your next turn.")
        assertStatusShown(
            "Your move",
            "DRAW DECLINED.",
            "You can offer again on your next turn."
        )
        assertWhollyShown("Offer draw")

        show(drawDeclinedInCheck())
        board.awaitStatus("Your move. Check. Draw declined.")
        assertStatusShown("Your move", "CHECK · DRAW DECLINED.")
    }

    /**
     * Each Clock is at the right of its strip's second line, wholly shown, and Not confirmed is
     * left out when it doesn't fit beside yours, as the headline says it (C38, C71).
     */
    @Test
    fun c71_eachClockIsWhollyShownOnItsStripsSecondLine() {
        launch(yourMove(), SHORT_PHONE)
        for (side in Side.entries) {
            val clock = rule.onNodeWithTag("clock-${side.name}")
            val strip = bounds(strip(side))
            val bounds = bounds(clock)
            assertEquals("at the right", strip.right, bounds.right, 1f)
            assertEquals("on the second line", strip.bottom, bounds.bottom, 1f)
            assertEquals("the second line's height", px(40f), bounds.height, 1f)
            assertEquals("as wide as 10:00 needs", px(103f), bounds.width, px(2f))
            clock.assertTextEquals("10:00")
        }
        val before = place()

        show(
            yourMove().copy(
                connection = Connection.ActionPending,
                unconfirmedAction = RESIGNATION_SENT
            )
        )
        board.awaitStatus("Checking your action…")
        val placed = SemanticsMatcher("placed") { it.layoutInfo.isPlaced }
        rule.onNode(
            hasContentDescription("Not confirmed") and
                hasAnyAncestor(hasTestTag("strip-White")) and
                placed
        ).assertDoesNotExist()
        assertEquals("nothing moves", before, place())
    }

    private fun assertStatusShown(vararg texts: String) =
        assertWhollyShown(*texts, within = hasAnyAncestor(hasTestTag("status")))

    /**
     * The opponent's strip opens the screen, the board's whole width under it, your strip under
     * the board, then right under it the move arrows side by side in a row of their own, then
     * Offer draw, Resign and More as full-width buttons as tall as the arrows, then the band
     * above (online-game#C36).
     */
    private fun assertStacked(width: Float) {
        val top = bounds(strip(Side.Black))
        val frame = bounds(rule.onNodeWithTag("board"))
        val bottom = bounds(strip(Side.White))
        val (offer, resign, more) = listOf("Offer draw", "Resign", "More").map {
            bounds(action(it))
        }
        assertEquals("the top strip opens the screen", 0f, top.top, 1f)
        assertEquals("the board is never shrunk", width, frame.width + 2 * px(6f), 1f)
        assertTrue("your strip under the board", bottom.top >= frame.bottom)
        val (previous, next) = listOf("Previous move", "Next move").map {
            bounds(rule.onNodeWithContentDescription(it))
        }
        assertTrue("the arrows under your strip", previous.top - bottom.bottom in 0f..px(12f))
        assertEquals("side by side", previous.top, next.top, 1f)
        assertEquals("joined", previous.right, next.left, 1f)
        assertEquals("half the row each", offer.width / 2, previous.width, 1f)
        assertEquals(offer.width / 2, next.width, 1f)
        assertEquals("as tall as the other actions", resign.height, previous.height, 1f)
        assertTrue("the actions under the arrows", offer.top - previous.bottom in 0f..px(12f))
        assertTrue(
            "full width, one under another",
            resign.top >= offer.bottom &&
                more.top >= resign.bottom &&
                listOf(resign, more).all { abs(it.width - offer.width) < 1f } &&
                offer.width >= width - px(2 * 12f + 1f)
        )
        assertTrue("the band above under the actions", bounds(board.status()).top >= more.bottom)
    }

    private fun assertWhollyShown(
        vararg texts: String,
        within: SemanticsMatcher = SemanticsMatcher("anywhere") { true }
    ) {
        val placed = SemanticsMatcher("placed") { it.layoutInfo.isPlaced }
        for (text in texts) {
            val node = rule.onNode(hasText(text) and placed and within, useUnmergedTree = true)
            node.performScrollTo()
            val layout = node.textLayout()
            assertEquals(text, text.length, layout.getLineEnd(layout.lineCount - 1))
            assertFalse(text, layout.didOverflowHeight)
            for (line in 0 until layout.lineCount) {
                assertFalse(text, layout.isLineEllipsized(line))
                val lineWidth = layout.getLineRight(line) - layout.getLineLeft(line)
                assertTrue("$text: line $line", lineWidth <= layout.size.width + 1f)
            }
        }
    }

    private fun launch(initial: OnlineGameState, viewport: DpSize? = null) {
        state = initial
        rule.setContent {
            CuteTheme {
                val size = if (viewport == null) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.requiredSize(viewport)
                }
                Box(size) { OnlineBoardScreen(state, OnlineActions(onHome = {})) }
            }
        }
        rule.waitForIdle()
    }

    private fun show(next: OnlineGameState) {
        rule.runOnUiThread { state = next }
        rule.waitForIdle()
    }

    private fun place() = listOf(
        bounds(rule.onNodeWithTag("board")),
        bounds(strip(Side.Black)),
        bounds(strip(Side.White)),
        bounds(action("Resign")),
        bounds(action("More"))
    )

    private fun action(label: String) =
        rule.onNode(hasText(label) and hasAnyAncestor(hasTestTag("actions")))

    private fun strip(side: Side) = rule.onNodeWithTag("strip-${side.name}")

    private fun bounds(node: SemanticsNodeInteraction): Rect = node.fetchSemanticsNode().let {
        Rect(it.positionInRoot, it.size.toSize())
    }

    private fun readFirst() = hasAnyAncestor(
        SemanticsMatcher("read before the strips and the board") {
            it.config.getOrElse(SemanticsProperties.TraversalIndex) { 0f } < 0f
        }
    )

    private fun px(dp: Float) = with(rule.density) { dp.dp.toPx() }
}
