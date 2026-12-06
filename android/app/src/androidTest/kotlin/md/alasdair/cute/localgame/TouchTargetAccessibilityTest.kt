package md.alasdair.cute.localgame

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.apps.common.testing.accessibility.framework.integrations.espresso.AccessibilityViewCheckException
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The board-square exemption must never hide an undersized control elsewhere. */
@RunWith(AndroidJUnit4::class)
class TouchTargetAccessibilityTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val board = BoardHarness(rule)

    @Before
    fun checkAccessibility() = board.enableAccessibilityChecks()

    @After
    fun cleanUp() = board.cleanUp()

    @Test
    fun anUndersizedGameActionFailsTheAccessibilityCheck() {
        showSmallControl("Take")

        assertThrows(AccessibilityViewCheckException::class.java) {
            rule.onNodeWithTag("Take").performClick()
        }
    }

    @Test
    fun anUndersizedBoardSquareIsExempt() {
        showSmallControl("square-a1")

        rule.onNodeWithTag("square-a1").performClick()
    }

    @Test
    fun aTagThatOnlyStartsLikeASquareIsNotExempt() {
        showSmallControl("square-actions")

        assertThrows(AccessibilityViewCheckException::class.java) {
            rule.onNodeWithTag("square-actions").performClick()
        }
    }

    private fun showSmallControl(tag: String) {
        rule.setContent {
            val configuration = LocalViewConfiguration.current
            CompositionLocalProvider(
                LocalViewConfiguration provides object : ViewConfiguration by configuration {
                    override val minimumTouchTargetSize = DpSize(24.dp, 24.dp)
                }
            ) {
                Box(
                    Modifier.size(24.dp).testTag(tag).clickable { }
                        .semantics { contentDescription = "Test control" }
                )
            }
        }
    }
}
