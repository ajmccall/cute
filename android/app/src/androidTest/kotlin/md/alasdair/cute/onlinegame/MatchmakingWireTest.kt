package md.alasdair.cute.onlinegame

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MatchmakingWireTest {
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
