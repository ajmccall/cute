package md.alasdair.cute.onlinegame

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import md.alasdair.cute.onlinegame.data.ClientOnlineGameService
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The service's HTTP answers as the repository's own results, authenticated by Player token. */
@RunWith(AndroidJUnit4::class)
class ClientOnlineGameServiceTest {
    private val requests = mutableListOf<String>()

    private fun service(status: Int, response: JSONObject) = ClientOnlineGameService(
        ServiceTransport { method, url, credential, _ ->
            requests += "$method $url as $credential"
            HttpResponse(status, response.toString())
        }
    )

    private fun fixture(name: String): JSONObject = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open("$name.json")
            .bufferedReader().use { it.readText() }
    )

    private fun response(name: String): JSONObject = fixture(name).getJSONObject("response")

    private fun error(code: String) = JSONObject().put("error", code)

    @Test
    fun sessionExchangeUsesTheConfiguredAddressAndBearerlessBody() {
        val service = service(200, response("session-created"))

        val reply = service.exchange(
            "https://play.example",
            "google-id-token-example",
            "nonce-example"
        )

        assertEquals(SessionReply.SignedIn("player-token-example", null, "Ada"), reply)
        assertEquals(
            listOf("POST https://play.example/v1/sessions as null"),
            requests
        )
    }

    @Test
    fun lookupAndActionsUseThePlayerTokenAndMeRoutes() {
        val service = service(200, response("lookup-playing"))
        val read = service.lookup("https://play.example", "player-token") as ServiceReply.Game
        val acted = service.act(
            "https://play.example",
            "player-token",
            OnlineAction("action-1", 1, "e2", "e4", gameId = FIXTURE_GAME_ID)
        ) as ServiceReply.Game

        assertEquals(1L, read.game.revision)
        assertEquals(1L, acted.game.revision)
        assertEquals(
            listOf(
                "GET https://play.example/v1/me/game as player-token",
                "POST https://play.example/v1/me/game/actions as player-token"
            ),
            requests
        )
    }

    @Test
    fun joinCancelAndNameUseThePlayerScopedRoutes() {
        val join = service(200, response("join-waiting"))
        assertEquals(
            Snapshot.State.Waiting,
            (
                join.matchmake(
                    "https://play.example",
                    "player-token",
                    "join-id",
                    OnlineTarget.Fifteen
                ) as ServiceReply.Game
                )
                .game.state
        )
        val cancel = service(200, response("cancel-waiting"))
        assertEquals(
            CancelReply.Cancelled,
            cancel.cancelWaiting("https://play.example", "player-token", "cancel-id")
        )
        val name = service(200, response("name-accepted"))
        assertEquals(
            NameReply.Saved("Ada"),
            name.setName("https://play.example", "player-token", "Ada")
        )
        assertEquals(
            listOf(
                "POST https://play.example/v1/me/joins as player-token",
                "POST https://play.example/v1/me/cancel-waiting as player-token",
                "PUT https://play.example/v1/me/name as player-token"
            ),
            requests
        )
    }

    @Test
    fun unexpectedAndUnreachableAnswersRemainUncertain() {
        val uncertain = listOf(
            service(500, JSONObject()),
            ClientOnlineGameService(ServiceTransport { _, _, _, _ -> throw IOException("offline") })
        )
        assertEquals(
            uncertain.map { ServiceReply.Uncertain },
            uncertain.map { it.lookup("https://play.example", "player-token") }
        )
        assertEquals(
            NameReply.Uncertain,
            service(503, JSONObject()).setName("https://play.example", "player-token", "Ada")
        )
        assertEquals(
            SessionReply.Uncertain,
            service(500, JSONObject()).exchange("https://play.example", "token", "nonce")
        )
    }

    @Test
    fun stableErrorCodesReachTheRepositoryUnchanged() {
        assertEquals(
            ServiceReply.Error(409, "activeGame"),
            service(409, error("activeGame"))
                .matchmake("https://play.example", "player-token", "join-id", OnlineTarget.Fifteen)
        )
        assertEquals(
            ServiceReply.Error(410, "gameExpired"),
            service(410, error("gameExpired")).lookup("https://play.example", "player-token")
        )
        assertEquals(
            NameReply.Error(409, "nameTaken"),
            service(409, error("nameTaken")).setName("https://play.example", "player-token", "Ada")
        )
    }
}
