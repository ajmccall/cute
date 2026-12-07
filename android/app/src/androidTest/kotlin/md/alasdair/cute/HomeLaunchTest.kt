package md.alasdair.cute

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeLaunchTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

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
        rule.onNodeWithText("Invite").assertExists()
        rule.onNodeWithText("Up").performClick()
        rule.onNodeWithText("Join game").assertExists()
        rule.onNodeWithText("Up").performClick()
        rule.onNodeWithText("Pass-and-play").assertExists()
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
        rule.onNodeWithText("Invite").assertExists()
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
    fun foregroundRetainsJoinFormAndNativeBackDismissesItOneLevel() {
        rule.onNodeWithText("Online play").performClick()
        rule.onNodeWithText("Join game").performClick()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.onNodeWithText("Invite").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Join game").assertExists()
        rule.onNodeWithText("Pass-and-play").assertDoesNotExist()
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
    fun localBoardUpReturnsHome() {
        rule.onNodeWithText("Pass-and-play").performClick()
        rule.onNodeWithText("Up").performClick()
        rule.onNodeWithText("Pass-and-play").assertExists()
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
