package md.alasdair.cute.onlinegame

import java.io.File
import java.util.UUID
import org.json.JSONObject

/**
 * A join or cancellation saved before sending it, usable only under [playerKey]. A join carries
 * its chosen target, so every retry and replay seeks the same target (online-game#C4, C61); a
 * cancellation carries none.
 */
sealed interface PendingRequest {
    val playerKey: String
    val baseUrl: String
    val requestId: String

    data class Join(
        override val playerKey: String,
        override val baseUrl: String,
        override val requestId: String,
        val target: OnlineTarget
    ) : PendingRequest

    data class Cancel(
        override val playerKey: String,
        override val baseUrl: String,
        override val requestId: String
    ) : PendingRequest
}

interface PendingRequestStore {
    /** Throws for an unreadable record; only a confirmed absence returns null. */
    fun load(): PendingRequest?

    /** Returns only after the record is committed. Never replaces this Player's other request. */
    fun save(value: PendingRequest)

    /** Returns only after the matching request is cleared. */
    fun clear(request: PendingRequest)
}

/** A Player-scoped pending join or cancellation, encrypted in no-backup storage. */
class SecurePendingRequestStore(file: File, alias: String) :
    SecureJsonRecord<PendingRequest>(file, alias, "pending request"),
    PendingRequestStore {

    @Synchronized
    override fun clear(request: PendingRequest) = super.clearMatching(request)

    override fun checkCanSave(existing: PendingRequest?, value: PendingRequest) {
        check(
            existing == null ||
                existing == value ||
                existing.playerKey != value.playerKey
        )
    }

    override fun decode(json: JSONObject): PendingRequest {
        check(json.has("playerKey") && json.has("baseUrl") && json.has("kind"))
        check(json.has("requestId"))
        val playerKey = json.getString("playerKey")
        val baseUrl = json.getString("baseUrl")
        val requestId = json.getString("requestId")
        return when (json.getString("kind")) {
            "join" -> PendingRequest.Join(
                playerKey,
                baseUrl,
                requestId,
                OnlineTarget.of(json.getInt("target")) ?: error("Unknown pending request target")
            )
            "cancel" -> {
                check(!json.has("target")) { "A cancellation has no target" }
                PendingRequest.Cancel(playerKey, baseUrl, requestId)
            }
            else -> error("Unknown pending request kind")
        }
    }

    override fun encode(value: PendingRequest): JSONObject {
        val json = JSONObject()
            .put("playerKey", value.playerKey)
            .put("baseUrl", value.baseUrl)
            .put("requestId", value.requestId)
        return when (value) {
            is PendingRequest.Join -> json.put("kind", "join").put("target", value.target.points)
            is PendingRequest.Cancel -> json.put("kind", "cancel")
        }
    }

    override fun validate(value: PendingRequest) {
        OnlineServiceClient(value.baseUrl)
        require(value.playerKey.isNotBlank())
        require(UUID.fromString(value.requestId).toString() == value.requestId)
    }
}
