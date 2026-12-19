package md.alasdair.cute.localgame

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * More, the sheet over the board (local-game#C33, C19, C13), on the running board with
 * accessibility checks on every action.
 */
@RunWith(AndroidJUnit4::class)
class MoreSheetTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val board = BoardHarness(rule)

    @Before
    fun checkAccessibility() = board.enableAccessibilityChecks()

    @After
    fun cleanUp() = board.cleanUp()

    @Test
    fun c33_moreOpensOverTheBoardWithItsSectionsInOrder_aboutNearestTheBottomEdge() {
        board.launch()
        board.awaitText("White to move")

        board.openMore()
        title().assertTextEquals("More").assert(isHeading())
        val sheet = screenBounds(rule.onNodeWithTag("more"))
        assertTrue(
            "the sheet opens over the board",
            sheet.overlaps(screenBounds(rule.onNodeWithTag("board")))
        )
        val order = listOf(
            "SETTINGS",
            "Automatic doubles",
            "THIS MATCH",
            "New match",
            "HELP",
            "About Chess Up to 11"
        ).map { screenBounds(inSheet(it)) }
        assertTrue(
            "Settings, This match and Help, in order, About last",
            order.zipWithNext().all { (above, below) -> above.top < below.top }
        )
        inSheet("Automatic doubles").assert(
            hasText(
                "At set points in a game you both choose privately: continue at twice the " +
                    "stake, or stop."
            )
        )
        inSheet("New match").assert(hasText("Asks first, then clears the score."))
        assertTrue("Done is beside the title", screenBounds(done()).top < order.first().top)
    }

    @Test
    fun c33_doneAndBackCloseMoreWithoutChangingAnything_andFocusReturnsToMore() {
        board.launch()
        board.awaitText("White to move")
        board.tap("e2", "e4")
        board.awaitText("Black to move")

        board.openMore()
        title().assertIsFocused()
        board.closeMore()
        rule.onNodeWithTag("more").assertDoesNotExist()
        moreButton().assertIsFocused()
        board.status().assertTextEquals("Black to move")
        board.assertSquare("e4", "e4, White pawn")

        board.openMore()
        title().assertIsFocused()
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressBack()
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, "more"))
                .fetchSemanticsNodes().isEmpty()
        }
        assertEquals("Back closes More and stays on the board", 0, board.homeTaps)
        moreButton().assertIsFocused()
        board.status().assertTextEquals("Black to move")
        board.assertSquare("e4", "e4, White pawn")
        board.openMore()
        board.automaticDoubles().assertIsOff()
    }

    /** Only Done and Back close More: a tap on the wash above the sheet does nothing (C33). */
    @Test
    fun c33_aTapOnTheWashLeavesMoreOpen() {
        board.launch()
        board.awaitText("White to move")

        board.openMore()
        val sheet = screenBounds(rule.onNodeWithTag("more"))
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            .click(sheet.center.x.toInt(), (sheet.top / 2).toInt())
        board.read()

        rule.onNodeWithTag("more").assertExists()
        title().assertIsFocused()
        board.closeMore()
        board.status().assertTextEquals("White to move")
    }

    @Test
    fun c33_c19_theSwitchIsInMoreOnly_withItsNameAndState() {
        board.launch()
        board.awaitText("White to move")
        rule.onNodeWithText("Automatic doubles").assertDoesNotExist()

        board.openMore()
        board.automaticDoubles()
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off"))
            .assertIsOff()
            .performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(hasText("Automatic doubles") and isOn()).fetchSemanticsNodes()
                .isNotEmpty()
        }
        board.automaticDoubles()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "On"))
        board.closeMore()
        rule.onNodeWithText("Automatic doubles").assertDoesNotExist()
        board.relaunch()
        board.awaitText("White to move")
        board.openMore()
        board.automaticDoubles().assertIsOn()
    }

    @Test
    fun c13_newMatchInMoreAsksFirst_andKeepPlayingChangesNothing() {
        board.launch()
        board.awaitText("White to move")
        board.tap("e2", "e4")
        board.awaitText("Black to move")

        board.newMatchFromMore()
        rule.onNodeWithTag("more").assertDoesNotExist()
        rule.onNodeWithText("Replace this match?").assertIsDisplayed()
        board.keepPlaying()
        board.status().assertTextEquals("Black to move")
        board.assertSquare("e4", "e4, White pawn")

        board.newMatchFromMore()
        board.confirm()
        board.awaitText("White to move")
        board.assertSquare("e4", "e4, Empty")
    }

    private fun title() = rule.onNodeWithTag("more-title")

    private fun inSheet(text: String) =
        rule.onNode(hasText(text) and hasAnyAncestor(hasTestTag("more")))

    private fun done() = rule.onNodeWithText("Done")

    private fun moreButton() = rule.onNodeWithText("More")

    /** Where a node is on the screen, so nodes in the sheet and on the board can be compared. */
    private fun screenBounds(node: SemanticsNodeInteraction): Rect {
        val semantics = node.fetchSemanticsNode()
        return Rect(
            semantics.positionOnScreen,
            Size(semantics.size.width.toFloat(), semantics.size.height.toFloat())
        )
    }
}
