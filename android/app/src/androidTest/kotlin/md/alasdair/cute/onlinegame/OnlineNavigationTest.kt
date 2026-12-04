package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import md.alasdair.cute.CuteNavigation
import md.alasdair.cute.ui.theme.CuteTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnlineNavigationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun onlineEntryAndBackKeepTheLocalBoardDestination() {
        rule.setContent {
            CuteTheme {
                CuteNavigation(
                    local = { open -> Button(onClick = open) { Text("Online play") } },
                    online = { resume -> Button(onClick = resume) { Text("Resume online game") } },
                    game = { Text("Online board") }
                )
            }
        }
        rule.onNodeWithText("Online play").performClick()
        rule.onNodeWithText("Resume online game").performClick()
        rule.onNodeWithText("Online board").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Resume online game").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Online play").assertExists()
    }
}
