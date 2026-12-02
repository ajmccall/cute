package md.alasdair.cute.onlinegame

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.ui.theme.CuteTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnlineEntryTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val board = BoardHarness(rule)

    @Before fun enableAccessibilityChecks() = board.enableAccessibilityChecks()

    @After fun cleanup() = board.cleanUp()

    @Test
    fun missingPreassignedSeatIsExplainedForThisCheckpoint() {
        rule.setContent { CuteTheme { OnlineEntryScreen(OnlineEntryState.NoSeat, {}, {}) } }
        rule.onNodeWithText("No preassigned online seat.").assertExists()
    }

    @Test
    fun privateDebugProvisioningMakesASeatAvailableForResume() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = target.cacheDir.resolve("online-entry-${UUID.randomUUID()}").apply { mkdirs() }
        val name = "online-entry-${UUID.randomUUID()}"
        val context = object : ContextWrapper(target) {
            override fun getFilesDir() = folder
        }
        try {
            folder.resolve("online-seat.json").writeText(
                """{"baseUrl":"https://example.test","gameId":"game-example","credential":"test-seat"}"""
            )
            val store =
                PreferencesOnlineSeatStore(
                    target.getSharedPreferences(name, Context.MODE_PRIVATE),
                    target.dataDir.resolve("shared_prefs/$name.xml")
                )
            val model = OnlineEntryViewModel(context, store, Dispatchers.IO)
            rule.setContent {
                val state by model.uiState.collectAsStateWithLifecycle()
                CuteTheme { OnlineEntryScreen(state, {}, model::retry) }
            }
            rule.waitUntil(5000) {
                rule.onAllNodes(
                    androidx.compose.ui.test.hasText("Resume online game")
                ).fetchSemanticsNodes().isNotEmpty()
            }
            org.junit.Assert.assertFalse(folder.resolve("online-seat.json").exists())
            org.junit.Assert.assertEquals("game-example", store.load()?.gameId)
        } finally {
            target.deleteSharedPreferences(name)
            folder.deleteRecursively()
        }
    }

    @Test
    fun unreadableSeatOffersRetryWithoutPretendingItIsAbsent() {
        var retried = false
        rule.setContent {
            CuteTheme {
                OnlineEntryScreen(OnlineEntryState.Unreadable, {}, {
                    retried =
                        true
                })
            }
        }
        rule.onNodeWithText("Couldn’t open your saved seat.").assertExists()
        rule.onNodeWithText("Retry").performClick()
        rule.runOnIdle { assertTrue(retried) }
    }

    @Test
    fun savedSeatOffersResumeWithoutShowingItsCredential() {
        var resumed = false
        val state = OnlineEntryState.Ready(
            OnlineSeat("https://example.test", "game", "private-token")
        )
        rule.setContent { CuteTheme { OnlineEntryScreen(state, { resumed = true }, {}) } }
        rule.onNodeWithText("private-token").assertDoesNotExist()
        rule.onNodeWithText("Resume online game").performClick()
        rule.runOnIdle { assertTrue(resumed) }
    }
}
