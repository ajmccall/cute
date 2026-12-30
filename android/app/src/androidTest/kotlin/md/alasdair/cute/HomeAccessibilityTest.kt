package md.alasdair.cute

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import md.alasdair.cute.onlinegame.OnlineEntryScreen
import md.alasdair.cute.onlinegame.OnlineEntryState
import md.alasdair.cute.ui.theme.CuteTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Home as a person meets it (home#C2, C6, C11, C12) on the design's small reference phone,
 * 360 × 640: the lockup heading, the two choices, the one fixed theme and Back below Home.
 * HomeLargeTextTest has the largest font scale (home#C7).
 */
@RunWith(AndroidJUnit4::class)
class HomeAccessibilityTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private var night by mutableStateOf(false)

    @Test fun lockupHeadingThenTwoChoicesInOrder() {
        show(fontScale = 1f)
        val lockup = lockup().assertIsDisplayed()
        rule.onNodeWithText("Cute", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Chess Up To Eleven", ignoreCase = true).assertDoesNotExist()
        rule.onNode(hasContentDescription("Cute", substring = true)).assertDoesNotExist()
        val (local, online) = choices()
        local.assertTextEquals(
            "Pass-and-play",
            "Two players on one phone. Play a match to 15 points."
        )
        online.assertTextEquals(
            "Online play",
            "Two players on separate phones using the same Wi-Fi."
        )
        val list = rule.onNodeWithContentDescription("Choose how to play").getBoundsInRoot()
        assertTrue(lockup.getBoundsInRoot().bottom <= list.top)
        assertTrue(list.top <= local.getBoundsInRoot().top)
        assertTrue(local.getBoundsInRoot().bottom <= online.getBoundsInRoot().top)
        assertTrue(online.getBoundsInRoot().bottom <= list.bottom)
    }

    @Test fun homeAndScreensBelowItLookTheSameInDarkAppearance() {
        show(fontScale = 1f)
        val lockup = lockup().captureToImage().toPixelMap()
        assertEquals(PAPER, lockup[lockup.width - 2, 2])
        assertLooksTheSameInBothAppearances()
        rule.onNodeWithText("Pass-and-play").performClick()
        rule.onNodeWithText("Local destination").assertIsDisplayed()
        assertLooksTheSameInBothAppearances()
    }

    @Test fun everyScreenBelowHomeHasAnInkUpArrowThatGoesUpOneLevel() {
        show(fontScale = 2f)
        rule.onNodeWithContentDescription("Navigate up").assertDoesNotExist()
        for (choice in listOf("Pass-and-play", "Online play")) {
            rule.onNodeWithText(choice).performScrollTo().performClick()
            rule.onNodeWithText("Up").assertDoesNotExist()
            val up = rule.onNodeWithContentDescription("Navigate up")
                .assertIsDisplayed()
                .assertHasClickAction()
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
            assertEquals(INK, up.captureToImage().darkest())
            up.performClick()
            lockup().assertIsDisplayed()
            rule.onNodeWithContentDescription("Navigate up").assertDoesNotExist()
        }
    }

    private fun show(fontScale: Float) {
        rule.enableAccessibilityChecks()
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale)
            ) {
                HomeOnSmallPhone(night)
            }
        }
    }

    private fun lockup() = rule.onNode(isHeading() and hasContentDescription(TITLE))

    private fun choices(): Pair<SemanticsNodeInteraction, SemanticsNodeInteraction> {
        val local = rule.onNodeWithText("Pass-and-play")
        val online = rule.onNodeWithText("Online play")
        for (node in listOf(local, online)) {
            node.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ToggleableState))
                .assertHasClickAction()
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
        }
        return local to online
    }

    private fun assertLooksTheSameInBothAppearances() {
        night = false
        rule.waitForIdle()
        val light = rule.onRoot().captureToImage().toPixelMap()
        night = true
        rule.waitForIdle()
        val dark = rule.onRoot().captureToImage().toPixelMap()
        night = false
        rule.waitForIdle()
        assertEquals(light.width, dark.width)
        assertEquals(light.height, dark.height)
        for (y in 0 until light.height step 3) {
            for (x in 0 until light.width step 3) {
                assertEquals("pixel $x, $y", light[x, y], dark[x, y])
            }
        }
    }

    private fun ImageBitmap.darkest(): Color {
        val pixels = toPixelMap()
        var darkest = Color.White
        for (y in 0 until pixels.height) {
            for (x in 0 until pixels.width) {
                val pixel = pixels[x, y]
                if (pixel.luminance() < darkest.luminance()) darkest = pixel
            }
        }
        return darkest
    }

    private fun Color.luminance() = red + green + blue

    private companion object {
        const val TITLE = "Chess Up to 11"
        val PAPER = Color(0xFFF7F6F2)
        val INK = Color(0xFF111111)
    }
}

/**
 * Home and its two destinations, stand-ins for the boards, on the design's small reference
 * phone, 360 × 640, in the light or dark [night] appearance.
 */
@Composable
internal fun HomeOnSmallPhone(night: Boolean = false) {
    val configuration = Configuration(LocalConfiguration.current).apply {
        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    }
    CompositionLocalProvider(LocalConfiguration provides configuration) {
        Box(Modifier.requiredSize(360.dp, 640.dp)) {
            CuteTheme {
                CuteNavigation(
                    local = { Text("Local destination") },
                    online = { _, _, up ->
                        OnlineEntryScreen(OnlineEntryState.SignedOut(), onUp = up)
                    },
                    name = {},
                    game = { _, _, _ -> }
                )
            }
        }
    }
}
