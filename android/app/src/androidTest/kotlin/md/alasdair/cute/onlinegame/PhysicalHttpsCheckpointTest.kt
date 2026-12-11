package md.alasdair.cute.onlinegame

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import javax.net.ssl.SSLHandshakeException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Explicitly invoked, never part of the normal fixture suite. */
@RunWith(AndroidJUnit4::class)
class PhysicalHttpsCheckpointTest {
    @Test
    fun authenticatedHttpsCheckpoint() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val stage = InstrumentationRegistry.getArguments().getString("onlineCheckpoint")
        assumeTrue("Physical checkpoint not requested", stage != null)
        assertTrue("Unknown checkpoint stage", stage == "untrusted" || stage == "trusted")

        val file = instrumentation.targetContext.filesDir.resolve("online-checkpoint.json")
        assertTrue("Provision the private checkpoint file first", file.isFile)
        val contents = try {
            file.readText()
        } catch (_: Exception) {
            fail("Cannot read checkpoint configuration")
            return
        } finally {
            assertTrue("Could not remove checkpoint configuration", file.delete())
        }
        val config = try {
            val json = JSONObject(contents)
            CheckpointConfig(
                json.getString("baseUrl"),
                json.getString("gameId"),
                json.getString("credential"),
                json.getString("seat")
            )
        } catch (_: Exception) {
            fail("Invalid checkpoint configuration")
            return
        }
        assertTrue("Invalid seat", config.seat == "white" || config.seat == "black")
        assertTrue(
            "Empty game ID or credential",
            config.gameId.isNotBlank() && config.credential.isNotBlank()
        )
        val client = OnlineServiceClient(config.baseUrl)
        if (stage == "untrusted") {
            val path = "/v1/games/${Uri.encode(config.gameId)}"
            try {
                HttpsServiceTransport().request(
                    "GET",
                    config.baseUrl.trimEnd('/') + path,
                    null,
                    null
                )
                fail("TLS unexpectedly trusted the service before installing its CA")
            } catch (_: SSLHandshakeException) {
                // Expected certificate-chain rejection. A timeout or other failure is not a pass.
            }
        } else {
            val path = "/v1/games/${Uri.encode(config.gameId)}"
            val unauthenticated = HttpsServiceTransport().request(
                "GET",
                config.baseUrl.trimEnd('/') + path,
                null,
                null
            )
            assertEquals(
                "Missing credential was not rejected with 401",
                401,
                unauthenticated.status
            )
            val reply = client.getGame(config.gameId, config.credential)
            assertTrue("Authenticated HTTPS GET failed", reply is ServiceReply.Game)
            reply as ServiceReply.Game
            assertEquals("Unexpected seat", config.seat, reply.seat.name.lowercase())
            assertTrue("Unexpected game", reply.game.id == config.gameId)
        }
    }

    private data class CheckpointConfig(
        val baseUrl: String,
        val gameId: String,
        val credential: String,
        val seat: String
    )
}
