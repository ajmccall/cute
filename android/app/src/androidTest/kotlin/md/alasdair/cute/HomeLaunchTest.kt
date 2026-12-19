package md.alasdair.cute

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import md.alasdair.cute.localgame.boardAccessibilityValidator
import md.alasdair.cute.localgame.data.FileGameRepository
import md.alasdair.cute.localgame.data.GameRecord
import md.alasdair.cute.onlinegame.data.OnlineStoreModule
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeLaunchTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    // This class drives production launch on the session's disposable emulator. Other
    // scenarios use their own fixture folders; don't inherit the external process fixtures.
    @Before fun seedFreshMatch() = runBlocking {
        clearFixtures()
        rule.enableAccessibilityChecks(boardAccessibilityValidator())
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = FileGameRepository(
            context.filesDir.resolve(FileGameRepository.FILE_NAME),
            Dispatchers.IO
        )
        repository.save(GameRecord.New)
        repository.saveAutomaticDoubles(false)
    }

    @After fun clearFixtures() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.filesDir.resolve(FileGameRepository.FILE_NAME).delete()
        context.filesDir.resolve("automatic-doubles.txt").delete()
        context.filesDir.resolve("online-endpoint.json").delete()
        context.noBackupFilesDir.resolve(OnlineStoreModule.SIGN_IN_FILE).delete()
        context.noBackupFilesDir.resolve(OnlineStoreModule.PENDING_REQUEST_FILE).delete()
        context.noBackupFilesDir.resolve(OnlineStoreModule.PENDING_ACTION_FILE).delete()
    }

    @Test
    fun localBoardReturnsHome() {
        rule.onNodeWithText("Pass-and-play").performClick()
        awaitText("White to move")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        awaitText("Pass-and-play")
    }

    @Test
    fun onlineEntryUpReturnsThroughEntryToHome() {
        rule.onNodeWithText("Online play").performClick()
        rule.onNodeWithText("Sign in with Google").assertExists()
        rule.onNodeWithText("Up").assertDoesNotExist()
        rule.onNodeWithText("Navigate up").assertDoesNotExist()
        rule.onNodeWithContentDescription("Navigate up")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        rule.onNodeWithText("Pass-and-play").assertExists()
        rule.onNodeWithContentDescription("Navigate up").assertDoesNotExist()
    }

    @Test
    fun sameProcessRecreationRetainsLocalDestination() {
        rule.onNodeWithText("Pass-and-play").performClick()
        awaitText("White to move")
        rule.activityRule.scenario.recreate()
        awaitText("White to move")
        // Still the board, titled Pass-and-play, not Home's Pass-and-play button.
        rule.onNodeWithTag("title").assertTextEquals("Pass-and-play")
        rule.onNode(hasText("Pass-and-play") and hasClickAction()).assertDoesNotExist()
    }

    @Test
    fun sameProcessRecreationRetainsOnlineEntryDestination() {
        rule.onNodeWithText("Online play").performClick()
        rule.onNodeWithText("Sign in with Google").assertExists()
        rule.activityRule.scenario.recreate()
        rule.onNodeWithText("Sign in with Google").assertExists()
        rule.onNodeWithText("Pass-and-play").assertDoesNotExist()
    }

    @Test
    fun foregroundRetainsHome() {
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.onNodeWithText("Pass-and-play").assertExists()
        rule.onNode(isHeading() and hasContentDescription("Chess Up to 11")).assertExists()
    }

    @Test
    fun foregroundRetainsSignInFailureAndNativeBackReturnsHome() {
        rule.onNodeWithText("Online play").performClick()
        rule.onNodeWithText("Sign in with Google").performClick()
        rule.waitUntil(5000) {
            rule.onAllNodes(
                hasText("Couldn’t sign in with Google. Try again.")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.onNodeWithText("Couldn’t sign in with Google. Try again.").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Pass-and-play").assertExists()
    }

    @Test
    fun foregroundRetainsOnlineEntry() {
        rule.onNodeWithText("Online play").performClick()
        rule.onNodeWithText("Sign in with Google").assertExists()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.onNodeWithText("Sign in with Google").assertExists()
        rule.onNodeWithText("Pass-and-play").assertDoesNotExist()
    }

    @Test
    fun foregroundRetainsLocalBoard() {
        rule.onNodeWithText("Pass-and-play").performClick()
        rule.onNodeWithText("White to move").assertExists()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.onNodeWithText("White to move").assertExists()
    }

    @Test
    fun backDuringPendingDoubleLeavesDecisionUnanswered() {
        rule.onNodeWithText("Pass-and-play").performClick()
        rule.onNodeWithTag("cube").performScrollTo().performTouchInput { doubleClick() }
        rule.waitUntil(5000) { rule.onAllNodes(hasText("Take")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Take").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Pass-and-play").performClick()
        rule.waitUntil(5000) { rule.onAllNodes(hasText("Take")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Take").assertExists()
        rule.onNodeWithText("Decline").assertExists()
        rule.onNodeWithText("Take").performScrollTo().performClick()
    }

    @Test
    fun localBoardUpIsAccessibleIconAndReturnsHome() {
        rule.onNodeWithContentDescription("Navigate up").assertDoesNotExist()
        rule.onNodeWithText("Pass-and-play").performClick()
        rule.onNodeWithText("Up").assertDoesNotExist()
        rule.onNodeWithContentDescription("Navigate up")
            .assertIsDisplayed()
            .assertHasClickAction()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        rule.onNodeWithText("Pass-and-play").assertExists()
        rule.onNodeWithContentDescription("Navigate up").assertDoesNotExist()
    }

    @Test
    fun localBoardDoesNotOfferOnlinePlay() {
        rule.onNodeWithText("Pass-and-play").performClick()
        rule.onNodeWithText("Online play").assertDoesNotExist()
    }

    @Test
    fun freshLaunchShowsBothModeChoices() {
        val lockup = rule.onNode(isHeading() and hasContentDescription("Chess Up to 11"))
        lockup.assertExists()
        rule.onNodeWithText("Pass-and-play").assertExists()
        rule.onNodeWithText("Two players on one phone. Play a match to 15 points.").assertExists()
        rule.onNodeWithText("Online play").assertExists()
        rule.onNodeWithText("Two players on separate phones using the same Wi-Fi.").assertExists()
        val title = lockup.getBoundsInRoot()
        val local = rule.onNodeWithText("Pass-and-play")
        val online = rule.onNodeWithText("Online play")
        local.assertHasClickAction()
        online.assertHasClickAction()
        assertTrue(title.bottom < local.getBoundsInRoot().top)
        assertTrue(local.getBoundsInRoot().top < online.getBoundsInRoot().top)
    }

    /**
     * Waits, at most five seconds, for [text]: the saved game is read off the main thread,
     * which the test doesn't wait for, and the board draws nothing until it has been.
     */
    private fun awaitText(text: String) {
        rule.waitUntil(5_000) {
            rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
