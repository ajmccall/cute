package md.alasdair.cute.onlinegame

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.util.Xml
import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser

/** A preassigned seat and the exact action that has not yet been resolved. */
data class OnlineSeat(
    val baseUrl: String,
    val gameId: String,
    val credential: String,
    val pending: MoveAction? = null
)

interface OnlineSeatStore {
    /** Throws for an unreadable record; only a confirmed absence returns null. */
    fun load(): OnlineSeat?

    /** Returns only after the single record is committed to disk. */
    fun save(seat: OnlineSeat)

    /**
     * Discards the Seat with this address and credential, and its pending action with it.
     * Throws when a different Seat is saved; does nothing when none is.
     */
    fun clearRemoved(baseUrl: String, credential: String)
}

/** Private key/value storage. Encryption of credentials is a deferred security gate. */
class PreferencesOnlineSeatStore(
    private val preferences: SharedPreferences,
    private val backingFile: File
) : OnlineSeatStore {
    /** Import a debug test-install seat without replacing an existing or unreadable seat. */
    @Synchronized
    fun importPreassigned(file: File): OnlineSeat? {
        val existing = load()
        if (existing != null) return existing
        if (Files.notExists(file.toPath())) return null
        val input = JSONObject(file.readText())
        val seat =
            OnlineSeat(
                input.getString("baseUrl"),
                input.getString("gameId"),
                input.getString("credential")
            )
        require(seat.gameId.isNotBlank() && seat.credential.isNotBlank())
        OnlineServiceClient(seat.baseUrl)
        save(seat)
        check(file.delete()) { "Could not remove provisioning input" }
        return seat
    }

    @Synchronized
    override fun load(): OnlineSeat? {
        val saved = readDiskRecord() ?: return null
        if (saved == REMOVED) return null
        val json = JSONObject(saved)
        check(json.has("pending")) { "Online action status is missing" }
        val pending = if (json.isNull("pending")) {
            null
        } else {
            json.getJSONObject("pending").let {
                check(it.has("promotion")) { "Online promotion status is missing" }
                MoveAction(
                    it.getString("actionId"),
                    it.getLong("expectedRevision"),
                    it.getString("from"),
                    it.getString("to"),
                    if (it.isNull("promotion")) null else it.getString("promotion"),
                    it.optString("kind", "move")
                )
            }
        }
        return OnlineSeat(
            json.getString("baseUrl"),
            json.getString("gameId"),
            json.getString("credential"),
            pending
        ).also(::validate)
    }

    // The KTX helper discards commit's Boolean, which we must check before sending an action.
    @SuppressLint("UseKtx")
    @Synchronized
    override fun save(seat: OnlineSeat) {
        // Never replace a damaged record, including one cached by SharedPreferences in memory.
        readDiskRecord()?.let { load() }
        validate(seat)
        val json = JSONObject().put("baseUrl", seat.baseUrl).put("gameId", seat.gameId)
            .put("credential", seat.credential)
        val pending = seat.pending?.let {
            JSONObject().put("actionId", it.actionId).put("expectedRevision", it.expectedRevision)
                .put("kind", it.kind).put("from", it.from).put("to", it.to).put(
                    "promotion",
                    it.promotion ?: JSONObject.NULL
                )
        }
        json.put("pending", pending ?: JSONObject.NULL)
        check(preferences.edit().putString(KEY, json.toString()).commit()) {
            "Could not save online seat"
        }
    }

    /** Clear only the seat identified by the server-confirmed removed pending claim. */
    @SuppressLint("UseKtx")
    @Synchronized
    override fun clearRemoved(baseUrl: String, credential: String) {
        val seat = load() ?: return
        check(seat.baseUrl == baseUrl && seat.credential == credential) {
            "Saved seat does not match the removed claim"
        }
        check(preferences.edit().putString(KEY, REMOVED).commit()) {
            "Could not clear the removed seat"
        }
        check(readDiskRecord() == REMOVED) { "Removed seat status was not committed" }
    }

    private fun readDiskRecord(): String? {
        if (Files.notExists(backingFile.toPath())) {
            check(!preferences.contains(KEY)) { "Online seat file is missing" }
            return null
        }
        return backingFile.inputStream().use { input ->
            val parser = Xml.newPullParser()
            parser.setInput(input, "UTF-8")
            check(parser.nextTag() == XmlPullParser.START_TAG && parser.name == "map")
            var record: String? = null
            while (parser.nextTag() == XmlPullParser.START_TAG) {
                check(
                    parser.name == "string" &&
                        parser.getAttributeValue(null, "name") == KEY &&
                        record == null
                )
                record = parser.nextText()
            }
            check(parser.name == "map")
            check(parser.next() == XmlPullParser.END_DOCUMENT)
            checkNotNull(record) { "Online seat record is missing" }
        }
    }

    private fun validate(seat: OnlineSeat) {
        require(seat.gameId.isNotBlank() && seat.credential.isNotBlank())
        OnlineServiceClient(seat.baseUrl)
    }

    companion object {
        private const val KEY = "seat"
        private const val REMOVED = "confirmed-removed"
    }
}
