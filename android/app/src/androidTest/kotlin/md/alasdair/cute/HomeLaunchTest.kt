package md.alasdair.cute

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
        context.filesDir.resolve("online-seat.json").delete()
        context.filesDir.resolve("online-endpoint.json").delete()
        context.noBackupFilesDir.resolve(OnlineStoreModule.PENDING_JOIN_FILE).delete()
        context.deleteSharedPreferences(OnlineStoreModule.PREFERENCES_NAME)
    }

    @Test
    fun localBoardReturnsHome() {
        rule.onNodeWithText("Pass-and-play").performClick()
        rule.onNodeWithText("White to move").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Pass-and-play").assertExists()
    }

    @Test
    fun onlineJoinUpReturnsThroughEntryToHome() {
        rule.onNodeWithText("Online play").performClick()
        rule.onNodeWithText("Join game").performClick()
        rule.waitUntil(5000) {
            rule.onAllNodes(
                hasText("Couldn’t open your saved seat.")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Invite").assertDoesNotExist()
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
        rule.onNodeWithText("White to move").assertExists()
        rule.activityRule.scenario.recreate()
        rule.onNodeWithText("White to move").assertExists()
        rule.onNodeWithText("Pass-and-play").assertDoesNotExist()
    }

    @Test
    fun sameProcessRecreationRetainsOnlineJoinDestination() {
        rule.onNodeWithText("Online play").performClick()
        rule.onNodeWithText("Join game").performClick()
        rule.activityRule.scenario.recreate()
        rule.waitUntil(5000) {
            rule.onAllNodes(hasText("Retry")).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Invite").assertDoesNotExist()
        rule.onNodeWithText("Pass-and-play").assertDoesNotExist()
    }

    @Test
    fun foregroundRetainsHome() {
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.onNodeWithText("Pass-and-play").assertExists()
        rule.onNodeWithText("Chess Up To Eleven").assertExists()
    }

    @Test
    fun foregroundRetainsFailedJoinAndNativeBackReturnsHome() {
        rule.onNodeWithText("Online play").performClick()
        rule.onNodeWithText("Join game").performClick()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitUntil(5000) {
            rule.onAllNodes(
                hasText("Couldn’t open your saved seat.")
            ).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Invite").assertDoesNotExist()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Pass-and-play").assertExists()
    }

    @Test
    fun foregroundRetainsOnlineEntry() {
        rule.onNodeWithText("Online play").performClick()
        rule.onNodeWithText("Join game").assertExists()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.onNodeWithText("Join game").assertExists()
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
        rule.onNodeWithText("Offer double").performScrollTo().performClick()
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
        rule.onNodeWithText("Cute").assertExists()
        rule.onNodeWithText("Chess Up To Eleven").assertExists()
        rule.onNodeWithText("Pass-and-play").assertExists()
        rule.onNodeWithText("Two players on one phone. Play a match to 15 points.").assertExists()
        rule.onNodeWithText("Online play").assertExists()
        rule.onNodeWithText("Two players on separate phones using the same Wi-Fi.").assertExists()
        val title = rule.onNodeWithText("Cute").getBoundsInRoot()
        val subtitle = rule.onNodeWithText("Chess Up To Eleven").getBoundsInRoot()
        val local = rule.onNodeWithText("Pass-and-play")
        val online = rule.onNodeWithText("Online play")
        local.assertHasClickAction()
        online.assertHasClickAction()
        assertTrue(title.top < subtitle.top)
        assertTrue(subtitle.top < local.getBoundsInRoot().top)
        assertTrue(local.getBoundsInRoot().top < online.getBoundsInRoot().top)
    }
}
