package md.alasdair.cute.localgame

import android.app.UiAutomation
import android.content.res.Configuration
import android.content.res.Resources
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import md.alasdair.cute.BuildConfig
import md.alasdair.cute.onlinegame.assertWhollyShown
import md.alasdair.cute.onlinegame.textLayout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain

/**
 * The board's dialogs at the largest font scale, 200%, in portrait (rule 5.4). The font scale is
 * set before the activity starts; the rotation is locked once the activity is in front, and each
 * test waits, at most 30
 * seconds, until the activity runs at that scale and orientation. Accessibility checks run on
 * every action (BoardHarness.enableAccessibilityChecks).
 */
class LargeTextTest {
    private val orientation = Configuration.ORIENTATION_PORTRAIT
    private val rule = createAndroidComposeRule<ComponentActivity>()
    private val display = DisplaySettings(FONT_SCALE)

    @get:Rule val chain: RuleChain = RuleChain.outerRule(display).around(rule)

    private val board = BoardHarness(rule)

    @Before
    fun checkDisplayAndAccessibility() {
        // A phone's home screen holds portrait, and the rotation lock was lost while the test
        // activity started (API 36 emulator), so lock it now, again until the activity turns.
        val deadline = SystemClock.uptimeMillis() + DISPLAY_TIMEOUT_MS
        var configuration = activityConfiguration()
        while (configuration.fontScale != FONT_SCALE || configuration.orientation != orientation) {
            check(SystemClock.uptimeMillis() < deadline) {
                "Activity not at font scale $FONT_SCALE and orientation $orientation after " +
                    "$DISPLAY_TIMEOUT_MS ms: it has ${configuration.fontScale} and " +
                    "${configuration.orientation}"
            }
            display.lockRotation(orientation)
            SystemClock.sleep(POLL_MS)
            configuration = activityConfiguration()
        }
        assertEquals(FONT_SCALE, configuration.fontScale)
        assertEquals(orientation, configuration.orientation)
        board.enableAccessibilityChecks()
    }

    @After
    fun cleanUp() = board.cleanUp()

    private fun activityConfiguration(): Configuration {
        var configuration = Configuration()
        rule.activityRule.scenario.onActivity {
            configuration = Configuration(it.resources.configuration)
        }
        return configuration
    }

    @Test
    fun c2_everyPromotionChoiceCanBeReachedAndChosen() {
        board.seed("4k3/1P5p/8/8/8/8/8/4K3 w - - 0 1")
        board.launch()
        board.awaitText("White to move")
        // Keep both ranks reachable at large font scale.
        board.square("b8").performScrollTo()
        board.square("b7").performScrollTo()
        board.tap("b7", "b8")

        for (choice in listOf("Queen", "Rook", "Bishop", "Knight")) {
            rule.onNodeWithContentDescription(choice).performScrollTo().assertIsDisplayed()
        }
        rule.onNodeWithText("Cancel: keep the pawn on b7").performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("Knight").performScrollTo().performClick()

        board.awaitText("Black to move")
        board.assertSquare("b8", "b8, White knight")
    }

    @Test
    fun c4_everyConfirmationShowsItsActionAndKeepPlaying() {
        board.launch()
        board.awaitText("White to move")

        for (action in listOf("Resign", "Agree draw", "New match")) {
            if (action == "New match") {
                rule.onNodeWithText("More").performScrollTo()
                board.newMatchFromMore()
            } else {
                rule.onNodeWithText(action).performScrollTo()
                board.tapText(action)
            }
            rule.onNodeWithTag("confirm-action").performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("Keep playing").performScrollTo().assertIsDisplayed()
            board.keepPlaying()
        }
    }

    @Test
    fun c7_theOfferIsMadeInOneTap_andTheResponseReadAndAnswered() {
        board.launch()
        board.awaitText("White to move")

        board.offer()
        board.awaitText("White doubles to 2.")

        for (text in listOf(
            "White doubles to 2.",
            "Play for 2 points",
            "White wins 1 point",
            "Decline",
            "Take"
        )) {
            rule.onNodeWithText(text).performScrollTo().assertIsDisplayed()
        }
        rule.onNodeWithTag("cube").performScrollTo().assertIsDisplayed()
        board.tapText("Take")
        board.awaitText("White to move")
        rule.onNodeWithContentDescription("Doubling cube at 2, on Black's side.")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun c22_bothAutomaticPromptsCanBeReadAndAnsweredAtLargeText() {
        board.seed("4k3/8/8/8/8/8/4P3/4K2R w K - 0 1")
        board.launch()
        board.awaitText("White to move")
        rule.onNodeWithText("More").performScrollTo()
        board.openMore()
        board.automaticDoubles().performScrollTo().performClick()
        rule.waitUntil(BoardHarness.TIMEOUT) {
            rule.onAllNodes(hasText("Automatic doubles") and isOn())
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Done").performScrollTo()
        board.closeMore()
        board.square("e4").performScrollTo()
        board.square("e2").performScrollTo()
        board.tap("e2", "e4")
        for (side in listOf("White", "Black")) {
            board.awaitStatus(
                "$side, choose privately. Automatic double. " +
                    "If only one of you continues, they win 1 point. " +
                    "Continue: both continue: play for 2 points. " +
                    "Stop: both stop: draw, half a point each."
            )
            board.status().performScrollTo().assertIsDisplayed()
            for (text in listOf(
                "Both continue: play for 2 points",
                "Both stop: draw, ½ point each",
                "Continue",
                "Stop"
            )) {
                rule.onNodeWithText(text).performScrollTo().assertIsDisplayed()
            }
            rule.onNodeWithText("Continue").performScrollTo().performClick()
        }
        board.awaitText("Black to move")
    }

    @Test
    fun c10_c11_c12_theMatchScoreNextGameAndMatchResultCanBeReachedAndUsed() {
        board.gameFile.writeText(
            "cute-game 3\n$OPENING\nplaying\n2\nWhite\nanswered\n9\n26\n"
        )
        board.launch()
        board.awaitText("White to move")
        rule.onNodeWithText("Match to 15 · White 4½ · Black 13")
            .performScrollTo().assertIsDisplayed()

        rule.onNodeWithText("Agree draw").performScrollTo()
        board.tapText("Agree draw")
        rule.onNodeWithTag("confirm-action").performScrollTo()
        board.confirm()
        board.awaitText("Draw: 1 point each")
        rule.onNodeWithText("Next game").performScrollTo().assertIsDisplayed()
        board.tapText("Next game")
        board.awaitText("White to move")

        rule.onNodeWithText("Resign").performScrollTo()
        board.tapText("Resign")
        rule.onNodeWithTag("confirm-action").performScrollTo()
        board.confirm()
        board.awaitText("Black wins the match")
        rule.onNodeWithText("Black wins the match").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Match to 15 · White 5½ · Black 15").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithText("New match").performScrollTo().assertIsDisplayed()
        board.tapText("New match")
        board.awaitText("Match to 15 · White 0 · Black 0")
    }

    @Test
    fun c16_c17_theCapturesAndAdvantageCanBeReadWithoutCoveringTheBoard() {
        board.saveWithCaptures(
            "4k3/8/8/8/8/8/4P3/4K3 w - - 0 1",
            white = "ppnbrqpp",
            black = "none"
        )
        board.launch()
        board.awaitText("White to move")

        for (tag in listOf("captures-Black", "captures-White", "advantage-White")) {
            val node = rule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
            val bounds = node.fetchSemanticsNode().boundsInRoot
            val boardBounds = rule.onNodeWithTag("board").fetchSemanticsNode().boundsInRoot
            assertTrue("$tag clear of the board", !bounds.overlaps(boardBounds))
        }
    }

    @Test
    fun c33_c34_moreAndAboutAreWhollyShownAndUsableAtLargeText() {
        board.launch()
        board.awaitText("White to move")
        rule.onNodeWithText("More").performScrollTo()
        board.openMore()
        assertWhollyShown(
            "more",
            "More",
            "Done",
            "SETTINGS",
            "Automatic doubles",
            "At set points in a game you both choose privately: continue at twice the stake, " +
                "or stop.",
            "THIS MATCH",
            "New match",
            "Asks first, then clears the score.",
            "HELP",
            "About Chess Up to 11"
        )
        board.tapText("About Chess Up to 11")
        rule.onNodeWithContentDescription("Chess Up to 11").assertIsDisplayed()
        rule.onNodeWithText("About").assertIsDisplayed()
        assertWhollyShown(
            "about",
            "VERSION ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            "FONTS",
            "Space Grotesk",
            "SIL Open Font License 1.1. Copyright 2020 The Space Grotesk Project Authors",
            "IBM Plex Mono",
            "SIL Open Font License 1.1. Copyright 2017 IBM Corp., with Reserved Font Name " +
                "“Plex”"
        )
        board.tapText("IBM Plex Mono")
        rule.onNode(
            hasText("OTHER DEALINGS IN THE FONT SOFTWARE.", substring = true),
            useUnmergedTree = true
        ).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("Navigate up").performClick()
        rule.onNodeWithContentDescription("Navigate up").performClick()
        rule.onNodeWithText("Done").performScrollTo()
        board.closeMore()
        board.status().assertIsDisplayed()
    }

    @Test
    fun c35_theBandsStackBelowTheBoard_withTheActionsAsFullWidthButtonsUnderYourStrip() {
        board.launch()
        board.awaitText("White to move")

        StackedBoard(rule, board).run {
            assertStacked(columns = true)
            assertWhollyShown("TO MOVE", "Agree draw", "Resign", "More", "MATCH TO", "15")
        }
    }

    @Test
    fun c35_onAShortPhone_aDoubleShowsOnTheFirstScreen_andNothingMovesOrScrolls() {
        val stacked = StackedBoard(rule, board, ShortPhoneTest.SHORT_PHONE)
        board.launch(ShortPhoneTest.SHORT_PHONE)
        board.awaitText("White to move")
        stacked.assertStacked(columns = true)
        val place = stacked.place()

        board.offer()
        board.awaitStatus(
            "Black to answer. White doubles to 2. Take: play for 2 points. " +
                "Decline: White wins 1 point."
        )

        stacked.assertInPlace(place, "a double to answer")
        stacked.assertPromptBelow(listOf("Take", "Decline"), columns = true)
        stacked.assertWhollyShown(
            "Take",
            "Play for 2 points",
            "Decline",
            "White wins 1 point"
        )
    }

    @Test
    fun c35_onAShortPhone_eachAutomaticPromptShowsAsTheLockedBoard_andNothingMovesOrScrolls() {
        val stacked = StackedBoard(rule, board, ShortPhoneTest.SHORT_PHONE)
        board.seed("4k3/8/8/8/8/8/4P3/4K2R w K - 0 1")
        board.launch(ShortPhoneTest.SHORT_PHONE)
        board.awaitText("White to move")
        rule.onNodeWithText("More").performScrollTo()
        board.turnOnAutomaticDoubles()
        stacked.scrollToTop()
        val place = stacked.place()

        board.tap("e2", "e4")
        for (side in listOf("White", "Black")) {
            board.awaitAutomaticChoice(side, proposed = 2)
            stacked.assertInPlace(place, "$side's automatic prompt")
            stacked.assertPromptBelow(
                listOf("Continue", "Stop"),
                columns = true,
                cubeInCentre = false
            )
            stacked.assertWhollyShown(
                "Both continue: play for 2 points",
                "Both stop: draw, ½ point each"
            )
            rule.onNodeWithText("Continue").performScrollTo().performClick()
            stacked.scrollToTop()
        }
        board.awaitText("Black to move")
        stacked.assertInPlace(place, "after both continue")
    }

    /** Each of [texts], on the page tagged [page], scrolled to and laid out whole. */
    private fun assertWhollyShown(page: String, vararg texts: String) {
        for (text in texts) {
            val node = rule.onNode(
                hasText(text) and hasAnyAncestor(hasTestTag(page)),
                useUnmergedTree = true
            )
            node.performScrollTo().assertIsDisplayed()
            node.textLayout().assertWhollyShown(text)
        }
    }

    companion object {
        const val OPENING = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        const val FONT_SCALE = 2.0f
        const val DISPLAY_TIMEOUT_MS = 30_000L
        const val POLL_MS = 250L
    }
}

/**
 * The display settings for one test: sets the font scale, waiting until it is in effect, and
 * locks the rotation when asked. Afterwards it puts back the font scale it found (or none, if
 * none was set) and frees the rotation, even when a step fails.
 */
internal class DisplaySettings(private val fontScale: Float) : ExternalResource() {
    private val automation: UiAutomation get() =
        InstrumentationRegistry.getInstrumentation().uiAutomation
    private var previousFontScale: String? = null

    override fun before() {
        previousFontScale = shell("settings get system font_scale").trim()
            .takeIf { it.toFloatOrNull() != null }
        try {
            shell("settings put system font_scale $fontScale")
            awaitFontScale()
        } catch (e: Throwable) {
            restore()
            throw e
        }
    }

    override fun after() = restore()

    /**
     * Locks the display in [orientation]. `cmd window user-rotation` turns the display on the
     * API 36 emulator, where UiAutomation.setRotation didn't.
     */
    fun lockRotation(orientation: Int) {
        val rotation = if (orientation == Configuration.ORIENTATION_LANDSCAPE) 1 else 0
        shell("cmd window user-rotation lock $rotation")
    }

    /** Waits, at most [TIMEOUT_MS], until this process has the font scale. */
    private fun awaitFontScale() {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (Resources.getSystem().configuration.fontScale != fontScale) {
            check(SystemClock.uptimeMillis() < deadline) {
                "Font scale not $fontScale after $TIMEOUT_MS ms"
            }
            SystemClock.sleep(POLL_MS)
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    private fun restore() {
        try {
            val previous = previousFontScale
            shell(
                if (previous == null) {
                    "settings delete system font_scale"
                } else {
                    "settings put system font_scale $previous"
                }
            )
        } finally {
            try {
                shell("cmd window user-rotation lock 0")
            } finally {
                shell("cmd window user-rotation free")
            }
        }
    }

    private fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
        automation.executeShellCommand(command)
    ).bufferedReader().use { it.readText() }

    private companion object {
        const val TIMEOUT_MS = 30_000L
        const val POLL_MS = 100L
    }
}
