package md.alasdair.cute.onlinegame

import java.io.File
import java.util.UUID
import org.json.JSONObject

enum class PendingRequestKind { Join, Cancel }

/**
 * A join or cancellation saved before sending it, usable only under [playerKey]. A join keeps
 * its chosen [target], so every retry and replay seeks the same target (online-game#C4, C61); a
 * cancellation has none.
 */
data class PendingRequest(
    val playerKey: String,
    val baseUrl: String,
    val kind: PendingRequestKind,
    val requestId: String,
    val target: OnlineTarget? = null
) {
    init {
        require(kind != PendingRequestKind.Join || target != null) { "A join saves its target" }
        require(kind != PendingRequestKind.Cancel || target == null) {
            "A cancellation has no target"
        }
    }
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
        val kind = when (json.getString("kind")) {
            "join" -> PendingRequestKind.Join
            "cancel" -> PendingRequestKind.Cancel
            else -> error("Unknown pending request kind")
        }
        val target = if (json.has("target")) {
            OnlineTarget.of(json.getInt("target")) ?: error("Unknown pending request target")
        } else {
            null
        }
        return PendingRequest(
            json.getString("playerKey"),
            json.getString("baseUrl"),
            kind,
            json.getString("requestId"),
            target
        )
    }

    override fun encode(value: PendingRequest): JSONObject = JSONObject()
        .put("playerKey", value.playerKey)
        .put("baseUrl", value.baseUrl)
        .put("kind", value.kind.name.lowercase())
        .put("requestId", value.requestId)
        .also { json -> value.target?.let { json.put("target", it.points) } }

    override fun validate(value: PendingRequest) {
        OnlineServiceClient(value.baseUrl)
        require(value.playerKey.isNotBlank())
        require(UUID.fromString(value.requestId).toString() == value.requestId)
    }
}
