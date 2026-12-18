package md.alasdair.cute.onlinegame

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import md.alasdair.cute.MainActivity
import md.alasdair.cute.localgame.boardAccessibilityValidator
import md.alasdair.cute.onlinegame.data.OnlineStoreModule
import org.json.JSONObject
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in lost-join check against the isolated HTTPS service and its reply-dropping proxy. */
@RunWith(AndroidJUnit4::class)
class LostJoinReplyTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun retryRecoversTheCommittedJoin() {
        val baseUrl = InstrumentationRegistry.getArguments().getString("lostJoinEndpoint")
        assumeNotNull(baseUrl)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val endpoint = context.filesDir.resolve("online-endpoint.json")
        check(
            !endpoint.exists() &&
                !context.noBackupFilesDir
                    .resolve(OnlineStoreModule.SIGN_IN_FILE).exists() &&
                !context.noBackupFilesDir
                    .resolve(OnlineStoreModule.PENDING_REQUEST_FILE).exists() &&
                !context.noBackupFilesDir
                    .resolve(OnlineStoreModule.PENDING_ACTION_FILE).exists()
        ) { "Lost join check requires fresh app data" }
        endpoint.writeText(JSONObject().put("baseUrl", baseUrl).toString())

        rule.enableAccessibilityChecks(boardAccessibilityValidator())
        rule.onNodeWithText("Online play").performClick()
        rule.onNodeWithText("Sign in with Google").waitUntilVisible().performClick()
        rule.onNodeWithText("Save name").waitUntilVisible().performClick()
        rule.onNodeWithText("Join match").waitUntilVisible().performClick()
        rule.onNodeWithText("Couldn’t reach the online game service.").waitUntilVisible()
        rule.onNodeWithText("Waiting for an opponent").assertDoesNotExist()
        rule.onNodeWithText("Join match").assertDoesNotExist()
        rule.onNodeWithText("Retry").performClick()
        assertConfirmedWaitingGame()
        rule.activityRule.scenario.recreate()
        assertConfirmedWaitingGame()
    }

    private fun assertConfirmedWaitingGame() {
        rule.onNodeWithText("Waiting for an opponent").waitUntilVisible()
        rule.onNodeWithText("Cancel waiting").waitUntilVisible()
    }

    private fun SemanticsNodeInteraction.waitUntilVisible(): SemanticsNodeInteraction {
        rule.waitUntil(20_000) { isDisplayed() }
        return this
    }
}
