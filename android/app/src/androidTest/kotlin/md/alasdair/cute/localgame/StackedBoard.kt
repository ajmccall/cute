package md.alasdair.cute.localgame

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlin.math.abs
import md.alasdair.cute.onlinegame.textLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/**
 * The board in its stacked layout (local-game#C35), at the largest text size or on a short
 * phone: what a player sees on the first screen and below it, read from the running board.
 */
class StackedBoard(
    private val rule: BoardRule,
    private val board: BoardHarness,
    private val viewport: DpSize? = null
) {
    /** The game actions, top to bottom or left to right. */
    private val actions = listOf("Agree draw", "Resign", "More")

    /** Where the board, both strips and the game actions are: none of them ever move. */
    data class Place(
        val board: Rect,
        val top: Rect,
        val bottom: Rect,
        val agreeDraw: Rect,
        val resign: Rect
    )

    fun place(): Place {
        val strips = listOf("White", "Black").map { bounds(strip(it)) }.sortedBy { it.top }
        return Place(
            bounds(boardNode()),
            strips[0],
            strips[1],
            bounds(action("Agree draw")),
            bounds(action("Resign"))
        )
    }

    /** Nothing scrolled or moved since [before]: everything is where it was, to the pixel. */
    fun assertInPlace(before: Place, state: String) = assertEquals(state, before, place())

    /**
     * The board's whole width runs across the screen under the top strip, with your strip, then
     * the game actions right under it, as [columns] of full-width buttons or one row; then the
     * band above's headline and the match score, below the game actions.
     */
    fun assertStacked(columns: Boolean) {
        val width = viewport().width
        val top = bounds(strip(sideAtTop()))
        val frame = bounds(boardNode())
        val bottom = bounds(strip(sideAtBottom()))
        assertEquals("the top strip opens the screen", 0f, top.top, 1f)
        assertTrue("the board under the top strip", frame.top >= top.bottom)
        assertEquals("the board is never shrunk", width, frame.width + 2 * frameEdge(), 1f)
        assertTrue("your strip under the board", bottom.top >= frame.bottom)
        val buttons = actions.map { bounds(action(it)) }
        assertTrue(
            "the game actions right under your strip",
            buttons.first().top - bottom.bottom in 0f..dp(12f)
        )
        if (columns) {
            assertTrue(
                "full width, one under another",
                buttons.zipWithNext().all { (a, b) -> b.top >= a.bottom } &&
                    buttons.all { abs(it.width - buttons.first().width) < 1f } &&
                    buttons.first().width >= width - dp(2 * 12f + 1f)
            )
        } else {
            assertTrue(
                "one row",
                buttons.all { it.top == buttons.first().top } &&
                    buttons.zipWithNext().all { (a, b) -> a.right <= b.left }
            )
        }
        val status = bounds(board.status())
        val ledger = bounds(rule.onNodeWithTag("matchScore"))
        assertTrue(
            "the band above, $status, under the game actions, $buttons",
            status.top >= buttons.last().bottom
        )
        assertTrue("the match score, $ledger, under the headline", ledger.top >= status.bottom)
    }

    /**
     * A prompt has come below the first screen: the board shows it as locked, with the cube in
     * its centre for a double ([cubeInCentre]), on the first screen; Agree draw and Resign wait in place and More is gone
     * (local-game#C31); its headline has focus and is read first (local-game#C36); and
     * [answers] come after the band above, as [columns] or one row.
     */
    fun assertPromptBelow(answers: List<String>, columns: Boolean, cubeInCentre: Boolean = true) {
        val frame = bounds(boardNode())
        assertTrue("the board on the first screen", frame.bottom <= viewport().height)
        val cube = bounds(board.cube())
        if (cubeInCentre) {
            assertTrue(
                "the cube in the board's centre",
                abs(cube.center.x - frame.center.x) < 1f &&
                    abs(cube.center.y - frame.center.y) < 1f
            )
        }
        board.square("e1").assertIsNotEnabled()
        action("Agree draw").assertIsNotEnabled()
        action("Resign").assertIsNotEnabled()
        rule.onNodeWithText("More").assertDoesNotExist()
        rule.waitUntil(BoardHarness.TIMEOUT) {
            runCatching { board.status().assertIsFocused() }.isSuccess
        }
        board.status().assert(readFirst())
        rule.onNodeWithTag("matchScore").assert(readFirst())
        val status = bounds(board.status())
        val ledger = bounds(rule.onNodeWithTag("matchScore"))
        val buttons = answers.map { bounds(answer(it)) }
        assertTrue("the answers after the band above", buttons.first().top >= ledger.bottom)
        assertTrue(
            "the headline under the game actions",
            status.top >= bounds(action("Resign")).bottom
        )
        if (columns) {
            assertTrue(
                "full width, one under another",
                buttons.zipWithNext().all { (a, b) -> b.top >= a.bottom }
            )
        } else {
            assertTrue("one row", buttons.all { it.top == buttons.first().top })
        }
        answers.forEach { answer(it).assertIsEnabled() }
    }

    /** Scrolls back to the first screen, as a player does, the top strip at the top. */
    fun scrollToTop() {
        strip(sideAtBottom()).performScrollTo()
        strip(sideAtTop()).performScrollTo()
    }

    /**
     * Each of [texts], scrolled to, laid out whole: none is cut off. Only text that is placed
     * counts: the bands' templates are measured, never placed.
     */
    fun assertWhollyShown(vararg texts: String) {
        val placed = SemanticsMatcher("placed") { it.layoutInfo.isPlaced }
        for (text in texts) {
            val node = rule.onNode(hasText(text) and placed, useUnmergedTree = true)
            node.performScrollTo()
            val layout = node.textLayout()
            assertEquals(text, text.length, layout.getLineEnd(layout.lineCount - 1))
            assertFalse(text, layout.didOverflowHeight)
            for (line in 0 until layout.lineCount) {
                assertFalse(text, layout.isLineEllipsized(line))
                // A centred line is placed in the width it was offered, so compare its width.
                val width = layout.getLineRight(line) - layout.getLineLeft(line)
                assertTrue(
                    "$text: line $line $width in ${layout.size.width}",
                    width <= layout.size.width + 1f
                )
            }
        }
    }

    private fun readFirst() = hasAnyAncestor(
        SemanticsMatcher("read before the strips and the board") {
            it.config.getOrElse(SemanticsProperties.TraversalIndex) { 0f } < 0f
        }
    )

    private fun action(text: String) = rule.onNodeWithText(text)

    private fun answer(label: String) = rule.onNode(hasText(label, substring = true))

    private fun boardNode() = rule.onNodeWithTag("board")

    private fun strip(side: String) = rule.onNodeWithTag("strip-$side")

    /** The side at the top: the board's summary names the side at the bottom. */
    private fun sideAtTop() = if (sideAtBottom() == "White") "Black" else "White"

    private fun sideAtBottom(): String {
        val summary = boardNode().fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].first()
        return if (summary.startsWith("Board, White")) "White" else "Black"
    }

    /** Where [node] is laid out in the root, whether or not it is scrolled out of view. */
    private fun bounds(node: SemanticsNodeInteraction): Rect = node.fetchSemanticsNode().let {
        Rect(it.positionInRoot, it.size.toSize())
    }

    private fun frameEdge() = dp(6f)

    private fun dp(value: Float) = with(rule.density) { value.dp.toPx() }

    /** The first screen's size: the [viewport] the board was opened in, or the whole root. */
    private fun viewport(): Size = viewport?.let {
        with(rule.density) { Size(it.width.toPx(), it.height.toPx()) }
    } ?: rule.onRoot().fetchSemanticsNode().size.toSize()
}
