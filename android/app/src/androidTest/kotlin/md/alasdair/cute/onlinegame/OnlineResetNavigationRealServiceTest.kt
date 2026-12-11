package md.alasdair.cute.onlinegame

import android.content.Context
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import md.alasdair.cute.MainActivity
import md.alasdair.cute.onlinegame.data.OnlineStoreModule
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in on an isolated emulator and a disposable, already-reset service game. */
@RunWith(AndroidJUnit4::class)
class OnlineResetNavigationRealServiceTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun resetSavedBlackSeatJoinsFreshGameThroughProductionNavigation() {
        assumeTrue(
            InstrumentationRegistry.getArguments().getString("realResetNavigation") == "true"
        )
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = context.filesDir.resolve("online-real-service-test.json")
        val config = try {
            JSONObject(input.readText())
        } finally {
            check(input.delete())
        }
        val name = OnlineStoreModule.PREFERENCES_NAME
        val file = context.dataDir.resolve("shared_prefs/$name.xml")
        val endpoint = context.filesDir.resolve("online-endpoint.json")
        val pending = context.noBackupFilesDir.resolve(OnlineStoreModule.PENDING_JOIN_FILE)
        check(!file.exists() && !endpoint.exists() && !pending.exists()) {
            "Refusing to replace online data"
        }
        val store =
            PreferencesOnlineSeatStore(
                context.getSharedPreferences(name, Context.MODE_PRIVATE),
                file
            )
        try {
            val oldSeat = OnlineSeat(
                config.getString("baseUrl"),
                config.getString("oldGameId"),
                config.getString("oldBlack")
            )
            store.save(oldSeat)
            endpoint.writeText(JSONObject().put("baseUrl", oldSeat.baseUrl).toString())
            rule.onNodeWithText("Online play").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Resume online game")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Resume online game").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("This game is no longer available."))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Join game").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Join game")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Join game").performClick()
            rule.onNodeWithText("Invite").performTextInput(config.getString("invite"))
            rule.onNodeWithText("Join").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("White to move")).fetchSemanticsNodes().isNotEmpty()
            }
            val fresh = requireNotNull(store.load())
            assertEquals(config.getString("newGameId"), fresh.gameId)
            assertTrue(fresh.credential != oldSeat.credential)
            assertTrue(
                rule.onNodeWithTag("square-e8").fetchSemanticsNode().boundsInRoot.center.y >
                    rule.onNodeWithTag("square-e1").fetchSemanticsNode().boundsInRoot.center.y
            )
            val white = OnlineServiceClient(fresh.baseUrl)
                .getGame(fresh.gameId, config.getString("newWhite")) as ServiceReply.Game
            assertEquals(Snapshot.State.Playing, white.game.state)
            assertEquals(1L, white.game.revision)
        } finally {
            context.deleteSharedPreferences(name)
            endpoint.delete()
        }
    }
}
