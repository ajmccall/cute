package md.alasdair.cute

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import md.alasdair.cute.localgame.DisplaySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/**
 * Home at Android's largest font scale, 200%, set on the device so the platform's own
 * nonlinear sizes apply (home#C7), on the design's small reference phone, 360 × 640.
 */
class HomeLargeTextTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val chain: RuleChain = RuleChain.outerRule(DisplaySettings(2f)).around(rule)

    @Before fun awaitFontScale() {
        val deadline = SystemClock.uptimeMillis() + 30_000
        while (rule.activity.resources.configuration.fontScale != 2f) {
            check(SystemClock.uptimeMillis() < deadline) { "Activity not at font scale 2" }
            SystemClock.sleep(100)
        }
        rule.enableAccessibilityChecks()
        rule.setContent { HomeOnSmallPhone() }
    }

    @Test fun lockupKeepsItsSizeAndEveryChoiceIsReadableInOrderAndActionable() {
        val lockup = rule.onNode(isHeading() and hasContentDescription("Chess Up to 11"))
            .assertWidthIsEqualTo(250.99.dp)
            .assertHeightIsEqualTo(162.84.dp)
        for (text in TEXTS) {
            rule.onNodeWithText(text, useUnmergedTree = true).textLayout().assertWhollyShown(text)
        }
        val local = rule.onNodeWithText("Pass-and-play")
        val online = rule.onNodeWithText("Online play")
        assertTrue(lockup.getBoundsInRoot().bottom <= local.getBoundsInRoot().top)
        assertTrue(local.getBoundsInRoot().bottom <= online.getBoundsInRoot().top)
        local.performScrollTo().assertIsDisplayed().assertHasClickAction().performClick()
        rule.onNodeWithText("Local destination").assertIsDisplayed()
        rule.onNodeWithContentDescription("Navigate up").performClick()
        online.performScrollTo().assertIsDisplayed().assertHasClickAction().performClick()
        rule.onNodeWithText("Sign in with Google").assertIsDisplayed()
    }

    private fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single()
    }

    /** Every character laid out, no line ellipsized, and every line inside the text's box. */
    private fun TextLayoutResult.assertWhollyShown(text: String) {
        assertEquals(text, text.length, getLineEnd(lineCount - 1))
        assertFalse(text, didOverflowHeight)
        for (line in 0 until lineCount) {
            assertFalse(text, isLineEllipsized(line))
            assertTrue(text, getLineLeft(line) >= 0f && getLineRight(line) <= size.width)
        }
    }

    private companion object {
        val TEXTS = listOf(
            "Pass-and-play",
            "Two players on one phone. Play a match to 15 points.",
            "Online play",
            "Two players on separate phones using the same Wi-Fi."
        )
    }
}
