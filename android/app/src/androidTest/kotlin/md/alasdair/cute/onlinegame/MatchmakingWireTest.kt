package md.alasdair.cute.onlinegame

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MatchmakingWireTest {
    @Test
    fun associationUsesSeatCredentialAndInstallationSecret() {
        var request = ""
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport {
                        method,
                        url,
                        secret,
                        body
                    ->
                    request = "$method $url $secret ${JSONObject(body!!).getString("installation")}"
                    HttpResponse(410, "{\"error\":\"gameRemoved\"}")
                }
            )

        val reply = client.associate("game-id", "seat-secret", "installation-secret")

        assertEquals(
            "POST https://example.test/v1/games/game-id/associate seat-secret installation-secret",
            request
        )
        assertEquals(ServiceReply.Error(410, "gameRemoved"), reply)
    }

    @Test
    fun cancellationUsesSeatCredentialAndPersistentCancelId() {
        var request = ""
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport {
                        method,
                        url,
                        secret,
                        body
                    ->
                    request = "$method $url $secret ${JSONObject(body!!).getString("cancelId")}"
                    HttpResponse(200, "{\"outcome\":\"cancelled\"}")
                }
            )

        val reply = client.cancelWaiting("game-id", "seat-secret", "cancel-id")

        assertEquals(
            "POST https://example.test/v1/games/game-id/cancel-waiting seat-secret cancel-id",
            request
        )
        assertEquals(CancelReply.Cancelled, reply)
    }

    @Test
    fun malformedCancellationOutcomeRemainsUncertain() {
        val client = OnlineServiceClient(
            "https://example.test",
            ServiceTransport { _, _, _, _ ->
                HttpResponse(
                    200,
                    """{"outcome":"unknown","seat":"white","game":{
                "id":"g","revision":1,"state":"playing","fen":null,"inCheck":null,
                "stake":1,"nextDoubler":null,"captures":{"white":[],"black":[]},"legalMoves":[]
            }}"""
                )
            }
        )

        assertEquals(
            CancelReply.Other(ServiceReply.Uncertain),
            client.cancelWaiting("game-id", "seat-secret", "cancel-id")
        )
    }

    @Test
    fun matchmakingUsesInstallationSecretAndPersistedJoinDetails() {
        var request = ""
        val client =
            OnlineServiceClient(
                "https://example.test",
                ServiceTransport {
                        method,
                        url,
                        secret,
                        body
                    ->
                    val json = JSONObject(body!!)
                    request =
                        "$method $url $secret ${json.getString(
                            "joinId"
                        )} ${json.getString("credential")}"
                    HttpResponse(410, "{\"error\":\"gameExpired\"}")
                }
            )

        val reply = client.matchmake("installation", "join-id", "seat-secret")

        assertEquals(
            "POST https://example.test/v1/matchmaking/joins installation join-id seat-secret",
            request
        )
        assertEquals(ServiceReply.Error(410, "gameExpired"), reply)
    }
}
