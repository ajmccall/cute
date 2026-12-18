package md.alasdair.cute.localgame

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import md.alasdair.cute.BuildConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * About, from More (local-game#C34, home#C9), on the running board with accessibility checks
 * on every action.
 */
@RunWith(AndroidJUnit4::class)
class AboutTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val board = BoardHarness(rule)

    @Before
    fun checkAccessibility() = board.enableAccessibilityChecks()

    @After
    fun cleanUp() = board.cleanUp()

    @Test
    fun c34_aboutShowsTheLockupTheVersionAndARowPerFont() {
        openAbout()

        rule.onNodeWithContentDescription("Chess Up to 11").assertIsDisplayed()
            .assert(isHeading())
        rule.onNodeWithText("About").assert(isHeading())
        rule.onNodeWithContentDescription(
            "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
        ).assertIsDisplayed()
        rule.onNodeWithText("FONTS").assertIsDisplayed()
        rule.onNodeWithText("Space Grotesk").assertIsDisplayed().assert(
            hasText(
                "SIL Open Font License 1.1. Copyright 2020 The Space Grotesk Project Authors"
            )
        )
        rule.onNodeWithText("IBM Plex Mono").assertIsDisplayed().assert(
            hasText(
                "SIL Open Font License 1.1. Copyright 2017 IBM Corp., with Reserved Font " +
                    "Name “Plex”"
            )
        )
        rule.onNodeWithText("Cute", substring = true).assertDoesNotExist()
    }

    @Test
    fun c34_aRowOpensTheFullLicence_andBackReturnsToAboutThenMore() {
        openAbout()

        rule.onNodeWithText("Space Grotesk").performClick()
        for (text in listOf(
            "Copyright 2020 The Space Grotesk Project Authors",
            "SIL OPEN FONT LICENSE Version 1.1",
            "PREAMBLE",
            // A paragraph reads on across the text file's line breaks.
            "The goals of the Open Font License (OFL) are to stimulate worldwide development " +
                "of collaborative font projects",
            "THE FONT SOFTWARE IS PROVIDED \"AS IS\""
        )) {
            licence(text).assertExists()
        }
        rule.onNodeWithText("Space Grotesk").assert(isHeading())
        back()
        rule.onNodeWithTag("licence").assertDoesNotExist()
        rule.onNodeWithText("FONTS").assertIsDisplayed()

        rule.onNodeWithText("IBM Plex Mono").performClick()
        licence("Copyright © 2017 IBM Corp.").assertExists()
        rule.onNodeWithContentDescription("Navigate up").performClick()
        rule.onNodeWithText("FONTS").assertIsDisplayed()

        back()
        rule.onNodeWithText("FONTS").assertDoesNotExist()
        rule.onNodeWithTag("more-title").assertIsDisplayed()
        rule.onNode(hasText("Automatic doubles") and hasAnyAncestor(hasTestTag("more")))
            .assertIsDisplayed()

        rule.onNodeWithText("About Chess Up to 11").performClick()
        rule.onNodeWithContentDescription("Navigate up").performClick()
        rule.onNodeWithTag("more-title").assertIsDisplayed()

        back()
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(hasTestTag("more")).fetchSemanticsNodes().isEmpty()
        }
        assertEquals("Back never leaves the board from About", 0, board.homeTaps)
        board.status().assertTextContains("White to move")
    }

    private fun openAbout() {
        board.launch()
        board.awaitText("White to move")
        board.openMore()
        rule.onNodeWithText("About Chess Up to 11").performClick()
    }

    /** The open licence's text that holds [text]. */
    private fun licence(text: String) =
        rule.onNode(hasText(text, substring = true) and hasAnyAncestor(hasTestTag("licence")))

    private fun back() {
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressBack()
        rule.waitForIdle()
    }
}
