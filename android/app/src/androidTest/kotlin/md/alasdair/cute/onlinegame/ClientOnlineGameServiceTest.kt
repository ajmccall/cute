package md.alasdair.cute.onlinegame

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import md.alasdair.cute.chess.Side
import md.alasdair.cute.onlinegame.data.ClientOnlineGameService
import md.alasdair.cute.onlinegame.data.JoinResult
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The service's HTTP answers as the join results the app acts on. */
@RunWith(AndroidJUnit4::class)
class ClientOnlineGameServiceTest {
    private val pending = PendingJoin("https://example.test", "private-invite", "candidate")
    private val requests = mutableListOf<String>()

    private fun service(status: Int, body: JSONObject) = ClientOnlineGameService(
        ServiceTransport { method, url, credential, _ ->
            requests += "$method $url as $credential"
            HttpResponse(status, body.toString())
        }
    )

    private fun game(seat: String, id: String = "game-example") = JSONObject(
        InstrumentationRegistry.getInstrumentation().context.assets.open("preassigned-seat.json")
            .bufferedReader().use { it.readText() }
    ).getJSONObject("response").put("seat", seat).also { it.getJSONObject("game").put("id", id) }

    private fun error(code: String) = JSONObject().put("error", code)

    @Test
    fun aJoinAnsweredWithBlacksGameIsJoinedWithTheSeatAndTheReply() {
        val result = service(200, game("black")).join(pending) as JoinResult.Joined

        assertEquals(OnlineSeat("https://example.test", "game-example", "candidate"), result.seat)
        assertEquals(Side.Black, result.reply.seat)
        assertEquals("game-example", result.reply.game.id)
        assertEquals(listOf("POST https://example.test/v1/game-joins as candidate"), requests)
    }

    @Test
    fun anUnavailableInviteIsRefused() {
        assertEquals(
            JoinResult.Refused,
            service(403, error("inviteUnavailable")).join(pending)
        )
    }

    @Test
    fun aRemovedGameIsRemoved() {
        assertEquals(JoinResult.Removed, service(410, error("gameRemoved")).join(pending))
    }

    @Test
    fun anythingThatDoesNotSettleTheJoinIsNoAnswer() {
        val unsettled = listOf(
            service(200, game("white")),
            service(200, game("black", id = " ")),
            service(401, error("invalidCredential")),
            service(403, error("gameRemoved")),
            service(410, error("inviteUnavailable")),
            service(500, JSONObject()),
            ClientOnlineGameService(ServiceTransport { _, _, _, _ -> throw IOException("offline") })
        )

        assertEquals(unsettled.map { JoinResult.NoAnswer }, unsettled.map { it.join(pending) })
    }

    @Test
    fun matchmakingUsesInstallationBearerAndKeepsTheSeatCredentialForBothColours() {
        val pending =
            MatchmakingJoin("https://example.test", "installation", "join-id", "seat-secret")
        for ((colour, side) in listOf("white" to Side.White, "black" to Side.Black)) {
            var sentBody: JSONObject? = null
            val client = ClientOnlineGameService(
                ServiceTransport { method, url, credential, body ->
                    assertEquals("POST", method)
                    assertEquals("https://example.test/v1/matchmaking/joins", url)
                    assertEquals("installation", credential)
                    sentBody = JSONObject(body!!)
                    HttpResponse(200, game(colour).toString())
                }
            )
            val result = client.matchmake(pending) as JoinResult.Joined
            assertEquals("join-id", sentBody!!.getString("joinId"))
            assertEquals("seat-secret", sentBody!!.getString("credential"))
            assertEquals(2, sentBody!!.length())
            assertEquals(
                OnlineSeat("https://example.test", "game-example", "seat-secret"),
                result.seat
            )
            assertEquals(side, result.reply.seat)
        }
    }

    @Test
    fun matchmakingRetainsUncertainAndOnlyAcceptsAuthenticatedRemovalErrors() {
        val pending = MatchmakingJoin("https://example.test", "installation", "join-id", "seat")
        assertEquals(JoinResult.Expired, service(410, error("gameExpired")).matchmake(pending))
        for (code in listOf("gameRemoved", "gameCancelled")) {
            assertEquals(JoinResult.Removed, service(410, error(code)).matchmake(pending))
        }
        assertEquals(JoinResult.NoAnswer, service(409, error("activeGame")).matchmake(pending))
        assertEquals(JoinResult.NoAnswer, service(500, JSONObject()).matchmake(pending))
        assertEquals(JoinResult.NoAnswer, service(200, game("spectator")).matchmake(pending))
    }

    @Test
    fun aGameIsReadAndActedOnAtItsSeatsAddressWithItsCredential() {
        val seat = OnlineSeat("https://seat.example", "game-example", "private-seat")
        val service = service(200, game("white"))

        val read = service.game(seat) as ServiceReply.Game
        val acted = service.act(seat, MoveAction("action-1", 0, "e2", "e4")) as ServiceReply.Game

        assertEquals(Side.White, read.seat)
        assertEquals(Side.White, acted.seat)
        assertEquals(
            listOf(
                "GET https://seat.example/v1/games/game-example as private-seat",
                "POST https://seat.example/v1/games/game-example/actions as private-seat"
            ),
            requests
        )
    }
}
