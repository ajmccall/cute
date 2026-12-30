package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.test.hasText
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
    fun onlineEntryGameAndNameKeepOneLevelBackTowardsHome() {
        rule.setContent {
            CuteTheme {
                CuteNavigation(
                    local = { Text("Local board") },
                    online = { resume, chooseName, _ ->
                        Column {
                            Button(onClick = resume) { Text("Resume online match") }
                            Button(onClick = chooseName) { Text("Change name") }
                        }
                    },
                    name = { done -> Button(onClick = done) { Text("Name destination") } },
                    game = { _, _, _ -> Text("Online board") }
                )
            }
        }
        rule.onNodeWithText("Online play").performClick()
        rule.onNodeWithText("Resume online match").performClick()
        await("Online board")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        await("Resume online match")
        rule.onNodeWithText("Change name").performClick()
        await("Name destination")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        await("Resume online match")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        await("Online play")
    }

    private fun await(text: String) {
        rule.waitUntil(5000) {
            rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
