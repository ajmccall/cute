package md.alasdair.cute.onlinegame

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import md.alasdair.cute.ui.theme.CuteTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in real service test; runs against a disposable preassigned game, never a player's game. */
@RunWith(AndroidJUnit4::class)
class OnlineRealServiceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun confirmedMoveSurvivesLostReplyAndWrongTurnIsRejected() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realServiceBoard") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = context.filesDir.resolve("online-real-service-test.json")
        assertTrue("Provision the private real-service test file", file.isFile)
        val contents = try {
            file.readText()
        } finally {
            check(file.delete())
        }
        val config = try {
            val json = JSONObject(contents)
            Pair(
                OnlineSeat(
                    json.getString("baseUrl"),
                    json.getString("gameId"),
                    json.getString("credential")
                ),
                json.getString("blackCredential")
            )
        } catch (_: Exception) {
            org.junit.Assert.fail("Invalid private real-service test configuration")
            return
        }
        val (seat, blackCredential) = config
        val name = "online-real-test-${UUID.randomUUID()}"
        val store =
            PreferencesOnlineSeatStore(
                context.getSharedPreferences(name, android.content.Context.MODE_PRIVATE),
                context.dataDir.resolve("shared_prefs/$name.xml")
            )
        val real = HttpsServiceTransport()
        val drop = AtomicBoolean(true)
        val client =
            OnlineServiceClient(
                seat.baseUrl,
                ServiceTransport { method, url, credential, body ->
                    val reply = real.request(method, url, credential, body)
                    if (method == "POST" &&
                        drop.getAndSet(false)
                    ) {
                        throw IOException("reply deliberately dropped")
                    }
                    reply
                }
            )
        try {
            store.save(seat)
            val model = OnlineGameViewModel(client, seat, store)
            rule.setContent { CuteTheme { OnlineGameScreen(model) } }
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("White to move")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("square-e2").performClick()
            rule.onNodeWithTag("square-e4").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Retry")).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Retry").performClick()
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("Black to move")).fetchSemanticsNodes().isNotEmpty()
            }
            val current = client.getGame(seat.gameId, seat.credential) as ServiceReply.Game
            assertEquals(1L, current.game.revision)
            val wrong = client.move(
                seat.gameId,
                seat.credential,
                MoveAction(UUID.randomUUID().toString(), 1, "e7", "e5")
            )
            assertTrue(wrong is ServiceReply.Error && wrong.status == 422)
            val black = client.getGame(seat.gameId, blackCredential) as ServiceReply.Game
            assertEquals("black", black.seat)
            val reply = client.move(
                seat.gameId,
                blackCredential,
                MoveAction(UUID.randomUUID().toString(), 1, "e7", "e5")
            )
            assertTrue(reply is ServiceReply.Game && reply.game.revision == 2L)
            rule.waitUntil(10000) {
                rule.onAllNodes(hasText("White to move")).fetchSemanticsNodes().isNotEmpty()
            }
            val white = client.getGame(seat.gameId, seat.credential) as ServiceReply.Game
            assertEquals(2L, white.game.revision)
            assertEquals(null, store.load()?.pending)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
