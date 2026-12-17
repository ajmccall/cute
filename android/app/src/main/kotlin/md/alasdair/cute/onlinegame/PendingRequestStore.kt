package md.alasdair.cute.onlinegame

import java.io.File
import java.util.UUID
import org.json.JSONObject

enum class PendingRequestKind { Join, Cancel }

/** A join or cancellation saved before sending it, usable only under [playerToken]. */
data class PendingRequest(
    val playerToken: String,
    val baseUrl: String,
    val kind: PendingRequestKind,
    val requestId: String
)

interface PendingRequestStore {
    /** Throws for an unreadable record; only a confirmed absence returns null. */
    fun load(): PendingRequest?

    /** Returns only after the record is committed. Never replaces this Player's other request. */
    fun save(request: PendingRequest)

    /** Returns only after the matching request is cleared. */
    fun clear(request: PendingRequest)
}

/** A Player-scoped pending join or cancellation, encrypted in no-backup storage. */
class SecurePendingRequestStore(file: File, alias: String) : PendingRequestStore {
    private val record = SecureRecordFile(file, alias)

    @Synchronized
    override fun load(): PendingRequest? {
        val json = record.read() ?: return null
        check(json.has("playerToken") && json.has("baseUrl") && json.has("kind"))
        check(json.has("requestId"))
        return PendingRequest(
            json.getString("playerToken"),
            json.getString("baseUrl"),
            when (json.getString("kind")) {
                "join" -> PendingRequestKind.Join
                "cancel" -> PendingRequestKind.Cancel
                else -> error("Unknown pending request kind")
            },
            json.getString("requestId")
        ).also(::validate)
    }

    @Synchronized
    override fun save(request: PendingRequest) {
        val existing = load() // Never replace an unreadable record.
        check(
            existing == null ||
                existing == request ||
                existing.playerToken != request.playerToken
        )
        validate(request)
        record.write(
            JSONObject()
                .put("playerToken", request.playerToken)
                .put("baseUrl", request.baseUrl)
                .put("kind", request.kind.name.lowercase())
                .put("requestId", request.requestId)
        )
        check(load() == request) { "Pending request was not committed" }
    }

    @Synchronized
    override fun clear(request: PendingRequest) {
        val existing = load() ?: return
        check(existing == request) { "Another pending request is saved" }
        record.delete()
        check(load() == null) { "Pending request was not cleared" }
    }

    private fun validate(request: PendingRequest) {
        OnlineServiceClient(request.baseUrl)
        require(request.playerToken.isNotBlank())
        require(UUID.fromString(request.requestId).toString() == request.requestId)
    }
}
