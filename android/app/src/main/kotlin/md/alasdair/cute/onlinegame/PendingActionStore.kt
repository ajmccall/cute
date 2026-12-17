package md.alasdair.cute.onlinegame

import java.io.File
import org.json.JSONObject

/** The last submitted, unresolved action, usable only under [playerToken] in [gameId]. */
data class SavedPendingAction(val playerToken: String, val gameId: String, val action: MoveAction)

interface PendingActionStore {
    /** Throws for an unreadable record; only a confirmed absence returns null. */
    fun load(): SavedPendingAction?

    /** Returns only after the record is committed. Never replaces this Player's other action. */
    fun save(pending: SavedPendingAction)

    /** Returns only after the matching action is cleared. */
    fun clear(pending: SavedPendingAction)
}

/** A Player-scoped unresolved action, encrypted in no-backup storage. */
class SecurePendingActionStore(file: File, alias: String) : PendingActionStore {
    private val record = SecureRecordFile(file, alias)

    @Synchronized
    override fun load(): SavedPendingAction? {
        val json = record.read() ?: return null
        check(
            json.has("playerToken") &&
                json.has("gameId") &&
                json.has("actionId") &&
                json.has("expectedRevision") &&
                json.has("kind") &&
                json.has("from") &&
                json.has("to") &&
                json.has("promotion") &&
                json.has("decisionId") &&
                json.has("answer")
        )
        return SavedPendingAction(
            json.getString("playerToken"),
            json.getString("gameId"),
            MoveAction(
                json.getString("actionId"),
                json.getLong("expectedRevision"),
                json.getString("from"),
                json.getString("to"),
                if (json.isNull("promotion")) null else json.getString("promotion"),
                json.getString("kind"),
                if (json.isNull("decisionId")) null else json.getString("decisionId"),
                if (json.isNull("answer")) null else json.getString("answer")
            )
        ).also(::validate)
    }

    @Synchronized
    override fun save(pending: SavedPendingAction) {
        val existing = load() // Never replace an unreadable record.
        check(
            existing == null ||
                existing == pending ||
                existing.playerToken != pending.playerToken
        )
        validate(pending)
        val action = pending.action
        record.write(
            JSONObject()
                .put("playerToken", pending.playerToken)
                .put("gameId", pending.gameId)
                .put("actionId", action.actionId)
                .put("expectedRevision", action.expectedRevision)
                .put("kind", action.kind)
                .put("from", action.from)
                .put("to", action.to)
                .put("promotion", action.promotion ?: JSONObject.NULL)
                .put("decisionId", action.decisionId ?: JSONObject.NULL)
                .put("answer", action.answer ?: JSONObject.NULL)
        )
        check(load() == pending) { "Pending action was not committed" }
    }

    @Synchronized
    override fun clear(pending: SavedPendingAction) {
        val existing = load() ?: return
        check(existing == pending) { "Another pending action is saved" }
        record.delete()
        check(load() == null) { "Pending action was not cleared" }
    }

    private fun validate(pending: SavedPendingAction) {
        require(pending.playerToken.isNotBlank() && pending.gameId.isNotBlank())
        val action = pending.action
        require(action.actionId.isNotBlank() && action.expectedRevision >= 0)
        require(
            action.kind in setOf(
                "move",
                "offerDouble",
                "take",
                "decline",
                "resign",
                "answerAutomatic"
            )
        )
        if (action.kind == "move") {
            require(Regex("[a-h][1-8]").matches(action.from))
            require(Regex("[a-h][1-8]").matches(action.to))
            action.promotion?.let {
                require(it in setOf("queen", "rook", "bishop", "knight"))
            }
        }
        if (action.kind == "answerAutomatic") {
            require(!action.decisionId.isNullOrBlank())
            require(action.answer in setOf("continue", "stop"))
        }
    }
}
