package md.alasdair.cute

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import md.alasdair.cute.onlinegame.OnlineEntryScreen
import md.alasdair.cute.onlinegame.OnlineEntryState
import md.alasdair.cute.ui.theme.CuteTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeAccessibilityTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun lightAtTwoHundredPercentHasMergedLabelsNativeTargetsAndActivation() = check(false)

    @Test fun darkAtTwoHundredPercentHasMergedLabelsNativeTargetsAndActivation() = check(true)

    private fun check(dark: Boolean) {
        rule.enableAccessibilityChecks()
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, 2f)
            ) {
                CuteTheme(darkTheme = dark) {
                    CuteNavigation(
                        local = { Text("Local destination") },
                        online = { _, _, up ->
                            OnlineEntryScreen(OnlineEntryState.SignedOut(), onUp = up)
                        },
                        name = {},
                        game = {}
                    )
                }
            }
        }
        rule.onNodeWithText("Cute")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Heading, Unit))
        val local = rule.onNodeWithText("Pass-and-play")
        val online = rule.onNodeWithText("Online play")
        local.assertTextEquals(
            "Pass-and-play",
            "Two players on one phone. Play a match to 15 points."
        )
        online.assertTextEquals(
            "Online play",
            "Two players on separate phones using the same Wi-Fi."
        )
        assertTrue(local.getBoundsInRoot().top < online.getBoundsInRoot().top)
        for (node in listOf(local, online)) {
            node.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ToggleableState))
                .assertHasClickAction()
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
                .performScrollTo().assertIsDisplayed()
        }
        local.performScrollTo().performClick()
        rule.onNodeWithText("Local destination").assertIsDisplayed()
        rule.onNodeWithText("Up").assertDoesNotExist()
        rule.onNodeWithContentDescription("Navigate up")
            .assertHasClickAction()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        rule.onNodeWithText("Online play").performScrollTo().performClick()
        rule.onNodeWithText("Sign in with Google").assertIsDisplayed()
        rule.onNodeWithText("Up").assertDoesNotExist()
        rule.onNodeWithContentDescription("Navigate up")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        rule.onNodeWithText("Pass-and-play").assertExists()
        rule.onNodeWithContentDescription("Navigate up").assertDoesNotExist()
    }
}
