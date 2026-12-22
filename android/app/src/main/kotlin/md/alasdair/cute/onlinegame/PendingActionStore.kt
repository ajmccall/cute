package md.alasdair.cute.onlinegame

import java.io.File
import org.json.JSONObject

/** The last submitted, unresolved action, usable only under [playerKey]. */
data class SavedPendingAction(val playerKey: String, val action: OnlineAction)

interface PendingActionStore {
    /** Throws for an unreadable record; only a confirmed absence returns null. */
    fun load(): SavedPendingAction?

    /** Returns only after the record is committed. Never replaces this Player's other action. */
    fun save(value: SavedPendingAction)

    /** Returns only after the matching action is cleared. */
    fun clear(pending: SavedPendingAction)
}

/** A Player-scoped unresolved action, encrypted in no-backup storage. */
class SecurePendingActionStore(file: File, alias: String) :
    SecureJsonRecord<SavedPendingAction>(file, alias, "pending action"),
    PendingActionStore {

    @Synchronized
    override fun clear(pending: SavedPendingAction) = super.clearMatching(pending)

    override fun checkCanSave(existing: SavedPendingAction?, value: SavedPendingAction) {
        check(
            existing == null ||
                existing == value ||
                existing.playerKey != value.playerKey
        )
    }

    override fun decode(json: JSONObject): SavedPendingAction {
        check(
            json.has("playerKey") &&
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
            json.getString("playerKey"),
            OnlineAction(
                json.getString("actionId"),
                json.getLong("expectedRevision"),
                json.getString("from"),
                json.getString("to"),
                if (json.isNull("promotion")) null else json.getString("promotion"),
                json.getString("kind"),
                if (json.isNull("decisionId")) null else json.getString("decisionId"),
                if (json.isNull("answer")) null else json.getString("answer"),
                json.getString("gameId"),
                // Absent from a record saved before draw answers named their offer.
                if (json.isNull("offerId")) null else json.getString("offerId")
            )
        )
    }

    override fun encode(value: SavedPendingAction): JSONObject {
        val action = value.action
        return JSONObject()
            .put("playerKey", value.playerKey)
            .put("gameId", action.gameId)
            .put("actionId", action.actionId)
            .put("expectedRevision", action.expectedRevision)
            .put("kind", action.kind)
            .put("from", action.from)
            .put("to", action.to)
            .put("promotion", action.promotion ?: JSONObject.NULL)
            .put("decisionId", action.decisionId ?: JSONObject.NULL)
            .put("answer", action.answer ?: JSONObject.NULL)
            .put("offerId", action.offerId ?: JSONObject.NULL)
    }

    override fun validate(value: SavedPendingAction) {
        require(value.playerKey.isNotBlank() && value.action.gameId.isNotBlank())
        val action = value.action
        require(action.actionId.isNotBlank() && action.expectedRevision >= 0)
        require(
            action.kind in setOf(
                "move",
                "offerDouble",
                "take",
                "decline",
                "resign",
                "answerAutomatic",
                "nextGame",
                "leaveMatch",
                "offerDraw",
                "acceptDraw",
                "declineDraw"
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
        if (action.kind == "acceptDraw" || action.kind == "declineDraw") {
            require(!action.offerId.isNullOrBlank())
        }
    }
}
