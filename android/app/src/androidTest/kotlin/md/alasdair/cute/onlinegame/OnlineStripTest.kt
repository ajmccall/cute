package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.onlinegame.OnlineScreenStates.ALL_PIECES
import md.alasdair.cute.onlinegame.OnlineScreenStates.LONG_BLACK
import md.alasdair.cute.onlinegame.OnlineScreenStates.crowded
import md.alasdair.cute.ui.theme.CuteTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What gives way on a crowded strip, so that captures never move the board or run under anything:
 * the pieces tighten to the room there is (online-game#C6), and on the opponent's strip the colour
 * beside their name goes first and the captures last (online-game#C32). A full strip's second line
 * holds it all at the largest text sizes, so the captures need no line of their own (C40).
 */
@RunWith(AndroidJUnit4::class)
class OnlineStripTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)
    private var state by mutableStateOf(OnlineGameState())
    private var phone by mutableStateOf(DpSize(390.dp, 844.dp))
    private var fontScale by mutableStateOf(1f)

    @Before fun checkAccessibility() = board.enableAccessibilityChecks()

    @After fun cleanUp() = board.cleanUp()

    @Test
    fun c6_c32_atDefaultText_capturesNeverMoveTheBoardOrRunUnderAnything_whateverTheName() {
        launch(crowded(Side.Black, "Koa"))
        for (width in listOf(360, 390, 411)) {
            for (name in listOf(LONG_BLACK, WIDEST_NAME, "Koa", "J")) {
                for (side in Side.entries) {
                    show(crowded(side, name, count = 0), DpSize(width.dp, 844.dp))
                    val before = place()
                    assertEquals("$name, $side, $width", px(48f), bounds(strip(side)).height, 1f)
                    for (count in listOf(1, 8, 9, ALL_PIECES.size)) {
                        val case = "$name, $side, $width, $count captures"
                        show(crowded(side, name, count))
                        assertEquals(case, before, place())
                        assertNameWhollyShown(name)
                        // Yours are always shown, with no tag beside them (C38).
                        if (side == Side.White || isShown(captures(side))) {
                            assertCapturesClear(case, side, count)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun c32_onTheOpponentsStrip_theColourGivesWay_thenThePieces_thenTheNamesLine() {
        launch(crowded(Side.Black, "Koa", count = 1))
        name("Koa").assertTextEquals("KOA IS BLACK")
        assertEquals("at normal spacing", px(22f), bounds(captures(Side.Black)).width, 1f)

        show(crowded(Side.Black, "Koa"))
        name("Koa").assertTextEquals("KOA")
        assertEquals("on one line", 1, name("Koa").textLayout().lineCount)
        assertCapturesClear("tightened", Side.Black, ALL_PIECES.size)
        assertTrue("tightened", bounds(captures(Side.Black)).width < fullWidth())

        show(crowded(Side.Black, LONG_BLACK, count = 1))
        name(LONG_BLACK).assertTextEquals("BARTHOLOMEW ASHWORTH")
        assertEquals("on two lines", 2, name(LONG_BLACK).textLayout().lineCount)
        assertEquals("at normal spacing", px(22f), bounds(captures(Side.Black)).width, 1f)

        show(crowded(Side.Black, LONG_BLACK))
        captures(Side.Black).assertIsNotDisplayed()
        rule.onNodeWithTag("advantage-Black").assertIsNotDisplayed()
        name(LONG_BLACK).assertTextEquals("BARTHOLOMEW ASHWORTH")
    }

    @Test
    fun c40_atLargeText_aFullStripFitsOnItsSecondLine_soCapturesNeverMoveTheBoard() {
        launch(crowded(Side.Black, "Koa"))
        for (width in listOf(360, 390, 411)) {
            for (scale in listOf(1.3f, 1.5f, 1.8f, 2f)) {
                for (side in Side.entries) {
                    show(crowded(side, LONG_BLACK, count = 0), DpSize(width.dp, 844.dp), scale)
                    val before = place()
                    for (count in listOf(1, 8, ALL_PIECES.size)) {
                        val case = "$side, $width at $scale, $count captures"
                        show(crowded(side, LONG_BLACK, count))
                        assertEquals(case, before, place())
                        assertCapturesClear(case, side, count)
                    }
                }
            }
        }
    }

    /**
     * [side]'s [count] pieces are whole and on the Clock's line, none past the captures' own
     * bounds, and those, the lead and the Clock follow each other without touching.
     */
    private fun assertCapturesClear(case: String, side: Side, count: Int) {
        val captured = bounds(captures(side).assertIsDisplayed())
        val lead = bounds(rule.onNodeWithTag("advantage-${side.name}").assertIsDisplayed())
        val clock = bounds(rule.onNodeWithTag("clock-${side.name}"))
        assertTrue("$case: before the lead", captured.right <= lead.left)
        assertTrue("$case: before the Clock", lead.right <= clock.left)
        assertTrue("$case: on its line", captured.top > clock.top && captured.bottom < clock.bottom)

        val pieces = rule.onNodeWithTag("captures-${side.name}", useUnmergedTree = true)
            .onChildren().fetchSemanticsNodes().map { Rect(it.positionInRoot, it.size.toSize()) }
        assertEquals(case, count, pieces.size)
        for (piece in pieces) {
            assertEquals("$case: whole", px(if (count > 8) 16f else 22f), piece.width, 1f)
            assertTrue("$case: $piece in $captured", piece.left >= captured.left)
            // Offsets and sizes each round to a pixel.
            assertTrue("$case: $piece in $captured", piece.right <= captured.right + 1f)
        }
    }

    private fun assertNameWhollyShown(name: String) {
        val layout = name(name).textLayout()
        layout.assertWhollyShown(layout.layoutInput.text.text)
    }

    private fun launch(initial: OnlineGameState) {
        state = initial
        rule.setContent {
            val density = Density(LocalDensity.current.density, fontScale)
            CompositionLocalProvider(LocalDensity provides density) {
                CuteTheme {
                    Box(Modifier.requiredSize(phone)) {
                        OnlineBoardScreen(state, OnlineActions(onHome = {}))
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun show(next: OnlineGameState, size: DpSize = phone, scale: Float = fontScale) {
        rule.runOnUiThread {
            state = next
            phone = size
            fontScale = scale
        }
        rule.waitForIdle()
    }

    private fun place() = listOf(
        rule.onNodeWithTag("board"),
        strip(Side.Black),
        strip(Side.White),
        rule.onNodeWithTag("actions")
    ).map { bounds(it) }

    private fun strip(side: Side) = rule.onNodeWithTag("strip-${side.name}")

    private fun isShown(node: SemanticsNodeInteraction) =
        node.fetchSemanticsNode().layoutInfo.isPlaced

    private fun captures(side: Side) = rule.onNodeWithTag("captures-${side.name}")

    /** The opponent's name as shown, by what a screen reader reads: always with the colour. */
    private fun name(name: String) = rule.onNode(
        hasContentDescription("$name is Black", substring = true) and
            hasAnyAncestor(hasTestTag("strip-Black"))
    )

    private fun bounds(node: SemanticsNodeInteraction): Rect = node.fetchSemanticsNode().let {
        Rect(it.positionInRoot, it.size.toSize())
    }

    private fun px(dp: Float) = with(rule.density) { dp.dp.toPx() }

    /** All fifteen pieces at their normal spacing. */
    private fun fullWidth() = px(159.3f)

    private companion object {
        /** Twenty letters, the most a name has, each two wide in capitals. */
        val WIDEST_NAME = "ß".repeat(20)
    }
}
