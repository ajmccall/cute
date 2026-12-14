package md.alasdair.cute.onlinegame

import android.net.Uri
import androidx.core.net.toUri
import java.io.IOException
import java.net.URL
import javax.inject.Inject
import javax.net.ssl.HttpsURLConnection
import md.alasdair.cute.chess.Side
import org.json.JSONException
import org.json.JSONObject

/** Synchronous wire client. Call on an IO dispatcher, never the main thread. */
class OnlineServiceClient(
    baseUrl: String,
    private val transport: ServiceTransport = HttpsServiceTransport()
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

    fun join(invite: String, credential: String): ServiceReply = execute {
        val body = JSONObject().put("invite", invite.trim()).toString()
        transport.request("POST", "$base/v1/game-joins", credential, body)
    }

    fun matchmake(installation: String, joinId: String, credential: String): ServiceReply =
        execute {
            val body = JSONObject().put("joinId", joinId).put("credential", credential).toString()
            transport.request("POST", "$base/v1/matchmaking/joins", installation, body)
        }

    fun associate(id: String, credential: String, installation: String): ServiceReply = execute {
        val body = JSONObject().put("installation", installation).toString()
        transport.request("POST", "$base/v1/games/${Uri.encode(id)}/associate", credential, body)
    }

    fun cancelWaiting(id: String, credential: String, cancelId: String): CancelReply = try {
        val body = JSONObject().put("cancelId", cancelId).toString()
        val response = transport.request(
            "POST",
            "$base/v1/games/${Uri.encode(id)}/cancel-waiting",
            credential,
            body
        )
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

    fun getGame(id: String, credential: String?): ServiceReply =
        execute { transport.request("GET", "$base/v1/games/${Uri.encode(id)}", credential, null) }

    fun move(id: String, credential: String, action: MoveAction): ServiceReply {
        val body = JSONObject().put(
            "actionId",
            action.actionId
        ).put("expectedRevision", action.expectedRevision).put("kind", action.kind)
        if (action.kind == "move") {
            body.put("from", action.from).put("to", action.to)
            if (action.promotion != null) body.put("promotion", action.promotion)
        }
        if (action.kind == "answerAutomatic") {
            body.put("decisionId", checkNotNull(action.decisionId))
            body.put("answer", checkNotNull(action.answer))
        }
        return execute {
            transport.request(
                "POST",
                "$base/v1/games/${Uri.encode(id)}/actions",
                credential,
                body.toString()
            )
        }
    }

    private inline fun execute(request: () -> HttpResponse): ServiceReply = try {
        decode(request())
    } catch (_: IOException) {
        ServiceReply.Uncertain
    } catch (_: JSONException) {
        ServiceReply.Uncertain
    } catch (_: UntranslatableReplyException) {
        ServiceReply.Uncertain
    }

    private fun decode(response: HttpResponse): ServiceReply {
        if (response.status >= 500) return ServiceReply.Uncertain
        val json = JSONObject(response.body)
        if (response.status !=
            200
        ) {
            return ServiceReply.Error(response.status, json.getString("error"))
        }
        val game = json.getJSONObject("game")
        val moves = game.getJSONArray("legalMoves")
        return OnlineReply.game(
            json.getString("seat"),
            WireGame(
                game.getString("id"), game.getLong("revision"), game.getString("state"),
                if (game.isNull("fen")) null else game.getString("fen"),
                if (game.isNull("inCheck")) null else game.getBoolean("inCheck"),
                game.getInt("stake"),
                if (game.isNull("nextDoubler")) null else game.getString("nextDoubler"),
                captureList(game, "white"),
                captureList(game, "black"),
                (0 until moves.length()).map {
                    val move = moves.getJSONObject(it)
                    WireMove(
                        move.getString("from"),
                        move.getString("to"),
                        move.optString("promotion").ifEmpty {
                            null
                        }
                    )
                },
                game.optJSONObject("pendingDouble")?.let {
                    WireDouble(it.getString("offerer"), it.getString("responder"))
                },
                game.optJSONObject("result")?.let {
                    val awards = it.getJSONObject("awardHalfPoints")
                    WireResult(
                        if (it.isNull("winner")) null else it.getString("winner"),
                        it.getString("reason"),
                        awards.getInt("white"),
                        awards.getInt("black")
                    )
                },
                game.optJSONObject("pendingAutomatic")?.let {
                    WireAutomatic(
                        it.getString("decisionId"),
                        it.getInt("currentStake"),
                        it.getInt("proposedStake"),
                        if (it.isNull("yourAnswer")) null else it.getString("yourAnswer")
                    )
                },
                game.optJSONObject("automaticOutcome")?.let {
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

    private fun captureList(game: JSONObject, colour: String): List<String> {
        val captures = game.getJSONObject("captures").getJSONArray(colour)
        return (0 until captures.length()).map { captures.getString(it) }
    }
}

data class MoveAction(
    val actionId: String,
    val expectedRevision: Long,
    val from: String = "",
    val to: String = "",
    val promotion: String? = null,
    val kind: String = "move",
    val decisionId: String? = null,
    val answer: String? = null
)
sealed interface ServiceReply {
    data class Game(val seat: Side, val game: Snapshot, val acceptedRevision: Long?) :
        ServiceReply
    data class Error(val status: Int, val code: String) : ServiceReply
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
            if (credential !=
                null
            ) {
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
