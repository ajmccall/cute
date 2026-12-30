package md.alasdair.cute.onlinegame

import androidx.core.net.toUri
import java.io.IOException
import java.net.URL
import javax.inject.Inject
import javax.net.ssl.HttpsURLConnection
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.data.MatchScore
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Synchronous wire client. Call on an IO dispatcher, never the main thread. */
class OnlineServiceClient(
    baseUrl: String,
    private val transport: ServiceTransport = HttpsServiceTransport(),
    private val time: TimeSource = PhoneTime
) {
    private val base = baseUrl.trimEnd('/')

    init {
        val uri = base.toUri()
        require(
            uri.scheme == "https" &&
                !uri.host.isNullOrBlank() &&
                uri.userInfo == null &&
                uri.query == null &&
                uri.fragment == null
        )
    }

    fun session(idToken: String, nonce: String): SessionReply = try {
        val body = JSONObject().put("idToken", idToken).put("nonce", nonce).toString()
        val response = transport.request("POST", "$base/v1/sessions", null, body)
        when {
            response.status >= 500 -> SessionReply.Uncertain
            response.status == 200 -> {
                val json = JSONObject(response.body)
                val player = json.getJSONObject("player")
                val token = json.getString("playerToken")
                check(token.isNotBlank())
                SessionReply.SignedIn(
                    token,
                    if (player.isNull("name")) null else player.getString("name"),
                    if (json.isNull("suggestedName")) null else json.getString("suggestedName")
                )
            }
            else -> SessionReply.Error(response.status, errorCode(response))
        }
    } catch (_: IOException) {
        SessionReply.Uncertain
    } catch (_: JSONException) {
        SessionReply.Uncertain
    } catch (_: IllegalStateException) {
        SessionReply.Uncertain
    }

    fun signOut(playerToken: String) {
        try {
            transport.request("DELETE", "$base/v1/session", playerToken, null)
        } catch (_: IOException) {
            // Local sign-out already cleared the saved sign-in; the service token expires when
            // another phone signs in or a later sign-out clears it.
        }
    }

    fun lookup(playerToken: String): ServiceReply = execute(allowAbsentGame = true) {
        transport.request("GET", "$base/v1/me/game", playerToken, null)
    }

    fun setName(playerToken: String, name: String): NameReply = try {
        val body = JSONObject().put("name", name).toString()
        val response = transport.request("PUT", "$base/v1/me/name", playerToken, body)
        when {
            response.status >= 500 -> NameReply.Uncertain
            response.status == 200 -> {
                val json = JSONObject(response.body)
                NameReply.Saved(json.getJSONObject("player").getString("name"))
            }
            else -> NameReply.Error(response.status, errorCode(response))
        }
    } catch (_: IOException) {
        NameReply.Uncertain
    } catch (_: JSONException) {
        NameReply.Uncertain
    }

    fun matchmake(playerToken: String, joinId: String, target: OnlineTarget): ServiceReply =
        execute {
            val body = JSONObject().put("joinId", joinId).put("target", target.points).toString()
            transport.request("POST", "$base/v1/me/joins", playerToken, body)
        }

    fun cancelWaiting(playerToken: String, cancelId: String): CancelReply = try {
        val body = JSONObject().put("cancelId", cancelId).toString()
        val response =
            transport.request("POST", "$base/v1/me/cancel-waiting", playerToken, body)
        if (response.status != 200) {
            CancelReply.Other(decode(response))
        } else {
            when (JSONObject(response.body).optString("outcome")) {
                "cancelled" -> CancelReply.Cancelled
                "matched" -> CancelReply.Other(decode(response))
                else -> CancelReply.Other(ServiceReply.Uncertain)
            }
        }
    } catch (_: IOException) {
        CancelReply.Other(ServiceReply.Uncertain)
    } catch (_: JSONException) {
        CancelReply.Other(ServiceReply.Uncertain)
    } catch (_: UntranslatableReplyException) {
        CancelReply.Other(ServiceReply.Uncertain)
    }

    fun move(playerToken: String, action: OnlineAction): ServiceReply {
        val body = JSONObject()
            .put("actionId", action.actionId)
            .put("gameId", action.gameId)
            .put("expectedRevision", action.expectedRevision)
            .put("kind", action.kind)
        if (action.kind == "move") {
            body.put("from", action.from).put("to", action.to)
            if (action.promotion != null) body.put("promotion", action.promotion)
        }
        if (action.kind == "answerAutomatic") {
            body.put("decisionId", checkNotNull(action.decisionId))
            body.put("answer", checkNotNull(action.answer))
        }
        if (action.kind == "acceptDraw" || action.kind == "declineDraw") {
            body.put("offerId", checkNotNull(action.offerId))
        }
        return execute {
            transport.request("POST", "$base/v1/me/game/actions", playerToken, body.toString())
        }
    }

    private inline fun execute(
        allowAbsentGame: Boolean = false,
        request: () -> HttpResponse
    ): ServiceReply = try {
        decode(request(), allowAbsentGame)
    } catch (_: IOException) {
        ServiceReply.Uncertain
    } catch (_: JSONException) {
        ServiceReply.Uncertain
    } catch (_: UntranslatableReplyException) {
        ServiceReply.Uncertain
    }

    private fun decode(response: HttpResponse, allowAbsentGame: Boolean = false): ServiceReply {
        val arrived = time.markNow()
        if (response.status >= 500) return ServiceReply.Uncertain
        val json = JSONObject(response.body)
        if (response.status != 200) {
            return ServiceReply.Error(response.status, json.getString("error"))
        }
        if (allowAbsentGame && json.isNull("game")) return ServiceReply.NoGame
        val game = json.getJSONObject("game")
        val names = game.getJSONObject("names")
        return OnlineReply.game(
            game.getString("seat"),
            WireGame(
                game.getString("id"),
                game.getLong("revision"),
                game.getString("state"),
                if (game.isNull("fen")) null else game.getString("fen"),
                if (game.isNull("inCheck")) null else game.getBoolean("inCheck"),
                game.getInt("stake"),
                if (game.isNull("nextDoubler")) null else game.getString("nextDoubler"),
                captureList(game, "white"),
                captureList(game, "black"),
                wireMoves(game.getJSONArray("legalMoves")),
                wireMoves(game.getJSONArray("moveHistory")),
                names = WireNames(
                    if (names.isNull("white")) null else names.getString("white"),
                    if (names.isNull("black")) null else names.getString("black")
                ),
                pendingDouble = game.optJSONObject("pendingDouble")?.let {
                    WireDouble(it.getString("offerer"), it.getString("responder"))
                },
                pendingDraw = game.optJSONObject("pendingDraw")?.let {
                    WireDraw(
                        it.getString("offerId"),
                        it.getString("offerer"),
                        it.getString("responder")
                    )
                },
                offerDrawAvailable = game.getBoolean("offerDrawAvailable"),
                drawDeclined = game.getBoolean("drawDeclined"),
                result = game.optJSONObject("result")?.let {
                    val awards = it.getJSONObject("awardHalfPoints")
                    WireResult(
                        if (it.isNull("winner")) null else it.getString("winner"),
                        it.getString("reason"),
                        awards.getInt("white"),
                        awards.getInt("black")
                    )
                },
                pendingAutomatic = game.optJSONObject("pendingAutomatic")?.let {
                    WireAutomatic(
                        it.getString("decisionId"),
                        it.getInt("currentStake"),
                        it.getInt("proposedStake"),
                        if (it.isNull("yourAnswer")) null else it.getString("yourAnswer")
                    )
                },
                clocks = clocks(game.getJSONObject("clocks"), arrived),
                match = match(game.getJSONObject("match")),
                automaticOutcome = game.optJSONObject("automaticOutcome")?.let {
                    val choices = it.getJSONObject("choices")
                    WireOutcome(
                        it.getString("decisionId"),
                        it.getInt("currentStake"),
                        it.getInt("proposedStake"),
                        WireChoices(choices.getString("white"), choices.getString("black")),
                        it.getString("outcome")
                    )
                }
            ),
            if (json.has("acceptedRevision")) json.getLong("acceptedRevision") else null
        )
    }

    private fun wireMoves(json: JSONArray) =
        (0 until json.length()).map { wireMove(json.getJSONObject(it)) }

    private fun wireMove(json: JSONObject) = WireMove(
        json.getString("from"),
        json.getString("to"),
        if (!json.has("promotion") || json.isNull("promotion")) {
            null
        } else {
            json.getString("promotion")
        }
    )

    private fun clocks(json: JSONObject, arrived: TimeMark): WireClocks {
        val left = json.getJSONObject("remainingMs")
        return WireClocks(
            left.getLong("white"),
            left.getLong("black"),
            if (json.isNull("running")) null else json.getString("running"),
            arrived
        )
    }

    private fun match(json: JSONObject): OnlineMatch {
        val score = json.getJSONObject("scoreHalfPoints")
        val white = score.getInt("white")
        val black = score.getInt("black")
        if (white < 0 || black < 0) throw JSONException("Negative match score")
        val ready = if (json.isNull("ready")) {
            null
        } else {
            json.getJSONObject("ready").let {
                MatchReadiness(it.getBoolean("white"), it.getBoolean("black"))
            }
        }
        val result = if (json.isNull("result")) null else json.getJSONObject("result")
        return OnlineReply.match(
            json.getString("id"),
            json.getInt("target"),
            MatchScore(white, black),
            ready,
            result?.takeUnless { it.isNull("winner") }?.getString("winner"),
            result?.getString("reason")
        )
    }

    private fun errorCode(response: HttpResponse): String = try {
        JSONObject(response.body).getString("error")
    } catch (_: JSONException) {
        "unknown"
    }

    private fun captureList(game: JSONObject, colour: String): List<String> {
        val captures = game.getJSONObject("captures").getJSONArray(colour)
        return (0 until captures.length()).map { captures.getString(it) }
    }
}

sealed interface SessionReply {
    data class SignedIn(val playerToken: String, val name: String?, val suggestedName: String?) :
        SessionReply

    data class Error(val status: Int, val code: String) : SessionReply

    data object Uncertain : SessionReply
}

sealed interface NameReply {
    data class Saved(val name: String) : NameReply

    data class Error(val status: Int, val code: String) : NameReply

    data object Uncertain : NameReply
}

data class OnlineAction(
    val actionId: String,
    val expectedRevision: Long,
    val from: String = "",
    val to: String = "",
    val promotion: String? = null,
    val kind: String = "move",
    val decisionId: String? = null,
    val answer: String? = null,
    val gameId: String,
    /** The draw offer that acceptDraw or declineDraw answers. */
    val offerId: String? = null
)

sealed interface ServiceReply {
    data class Game(val seat: Side, val game: Snapshot, val acceptedRevision: Long?) :
        ServiceReply

    data class Error(val status: Int, val code: String) : ServiceReply

    /** The authenticated Player has no retained game; confirmed absence, not a removal. */
    data object NoGame : ServiceReply

    data object Uncertain : ServiceReply
}

sealed interface CancelReply {
    data object Cancelled : CancelReply
    data class Other(val reply: ServiceReply) : CancelReply
}

data class HttpResponse(val status: Int, val body: String)
fun interface ServiceTransport {
    fun request(method: String, url: String, credential: String?, body: String?): HttpResponse
}

class HttpsServiceTransport @Inject constructor() : ServiceTransport {
    override fun request(
        method: String,
        url: String,
        credential: String?,
        body: String?
    ): HttpResponse {
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.requestMethod = method
            if (credential != null) {
                connection.setRequestProperty("Authorization", "Bearer $credential")
            }
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            return HttpResponse(status, stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            connection.disconnect()
        }
    }
}
