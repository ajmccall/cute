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
 * What gives way on a crowded strip, so that captures never move the board: the colour beside
 * the opponent's name, then their captures (online-game#C32), and at text sizes too large for a
 * full strip on one line, the captures' own line from the start (online-game#C40).
 */
@RunWith(AndroidJUnit4::class)
class OnlineStripTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)
    private var state by mutableStateOf(OnlineGameState())
    private var phone by mutableStateOf(DpSize.Zero)
    private var fontScale by mutableStateOf(1f)

    @Before fun checkAccessibility() = board.enableAccessibilityChecks()

    @After fun cleanUp() = board.cleanUp()

    @Test
    fun c32_atDefaultText_capturesNeverMoveTheBoardOrMakeAStripTaller_whateverTheName() {
        launch(crowded(Side.Black, "Koa"))
        for (width in listOf(360, 390, 411)) {
            for (name in listOf(LONG_BLACK, WIDEST_NAME, "Koa")) {
                for (side in Side.entries) {
                    show(crowded(side, name, count = 0), DpSize(width.dp, 844.dp))
                    val before = place()
                    assertEquals("$name, $side, $width", px(48f), bounds(strip(side)).height, 1f)
                    for (count in listOf(1, 8, 9, ALL_PIECES.size)) {
                        show(crowded(side, name, count))
                        assertEquals("$name, $side, $width, $count captures", before, place())
                    }
                }
            }
        }
    }

    @Test
    fun c32_aNameThatDoesntFitWithItsColour_isShownAlone_andReadInFull() {
        launch(crowded(Side.Black, "Koa", count = 0))
        name("Koa").assertTextEquals("KOA IS BLACK")

        // Beside all fifteen pieces and no lead, only the name is left room.
        val captured = crowded(Side.Black, "Koa", count = 0)
        show(
            captured.copy(
                game = captured.game?.copy(
                    captures = crowded(Side.Black, "Koa").game!!.captures,
                    match = OnlineScreenStates.MATCH
                )
            )
        )
        name("Koa").assertTextEquals("KOA")
        captures(Side.Black).assertIsDisplayed()

        show(crowded(Side.Black, LONG_BLACK, count = 0))
        name(LONG_BLACK).assertTextEquals("BARTHOLOMEW ASHWORTH")
    }

    @Test
    fun c32_capturesTheNameHasNoRoomBeside_areHiddenWithTheLead() {
        launch(crowded(Side.Black, LONG_BLACK, count = 1))
        captures(Side.Black).assertIsDisplayed()
        assertNameWhollyShown(LONG_BLACK)

        show(crowded(Side.Black, LONG_BLACK))
        captures(Side.Black).assertIsNotDisplayed()
        rule.onNodeWithTag("advantage-Black").assertIsNotDisplayed()
        name(LONG_BLACK).assertTextEquals("BARTHOLOMEW ASHWORTH")
        assertNameWhollyShown(LONG_BLACK)

        // However short the name, it keeps its room.
        show(crowded(Side.Black, "J"), NARROW)
        captures(Side.Black).assertIsNotDisplayed()
        assertNameWhollyShown("J")
    }

    /** At 200% on the narrowest phone, a full strip's second line can't hold it all. */
    @Test
    fun c40_atTheLargestText_theCapturesHaveALineOfTheirOwnFromTheStart() {
        launch(crowded(Side.Black, LONG_BLACK, count = 0), NARROW, scale = 2f)
        for (side in Side.entries) {
            show(crowded(side, LONG_BLACK, count = 0))
            val before = place()
            show(crowded(side, LONG_BLACK))
            assertEquals("$side: nothing moves", before, place())

            val clock = bounds(rule.onNodeWithTag("clock-${side.name}"))
            val pieces = bounds(captures(side).assertIsDisplayed())
            val lead = bounds(rule.onNodeWithTag("advantage-${side.name}").assertIsDisplayed())
            assertTrue("$side: under the Clock", pieces.top >= clock.bottom)
            assertTrue("$side: the lead after the pieces", lead.left >= pieces.right)
            assertEquals("$side: at their whole width", fullWidth(), pieces.width, px(1f))
        }
        // The name has its own line too, and further lines when it needs them.
        name(LONG_BLACK).assertTextEquals("BARTHOLOMEW ASHWORTH")
        captures(Side.White).assertIsDisplayed()
        show(crowded(Side.Black, "Koa"))
        name("Koa").assertTextEquals("KOA IS BLACK")
    }

    /** Where a full strip's second line holds it all, the captures stay on it. */
    @Test
    fun c40_whereAFullStripFits_theCapturesStayBesideTheClock() {
        launch(crowded(Side.White, "Koa"), DpSize(411.dp, 844.dp), scale = 1.3f)

        val clock = bounds(rule.onNodeWithTag("clock-White"))
        val pieces = bounds(captures(Side.White))
        val lead = bounds(rule.onNodeWithTag("advantage-White"))
        assertTrue("on the Clock's line", pieces.top > clock.top && pieces.bottom < clock.bottom)
        assertTrue("before the Clock", lead.left >= pieces.right && lead.right <= clock.left)
    }

    private fun assertNameWhollyShown(name: String) {
        val layout = name(name).textLayout()
        assertTrue("within two lines", layout.lineCount <= 2)
        layout.assertWhollyShown(layout.layoutInput.text.text)
    }

    private fun launch(initial: OnlineGameState, size: DpSize = PHONE, scale: Float = 1f) {
        state = initial
        phone = size
        fontScale = scale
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

    private fun show(next: OnlineGameState, size: DpSize = phone) {
        rule.runOnUiThread {
            state = next
            phone = size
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

    /** All fifteen pieces, overlapped as far as they go. */
    private fun fullWidth() = px(159.3f)

    private companion object {
        val PHONE = DpSize(390.dp, 844.dp)
        val NARROW = DpSize(360.dp, 640.dp)

        /** Twenty letters, the most a name has, each two wide in capitals. */
        val WIDEST_NAME = "ß".repeat(20)
    }
}
