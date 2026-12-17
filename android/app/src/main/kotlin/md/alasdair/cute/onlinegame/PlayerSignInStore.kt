package md.alasdair.cute.onlinegame

import java.io.File
import org.json.JSONObject

/**
 * The signed-in Player kept on this phone: the service address, Google's stable subject keying
 * this Player's saved records, the current Player token, the confirmed chosen name and, while no
 * name is confirmed, the creation-only suggestion.
 */
data class PlayerSignIn(
    val baseUrl: String,
    val playerKey: String,
    val playerToken: String,
    val name: String?,
    val suggestedName: String? = null
)

interface PlayerSignInStore {
    /** Throws for an unreadable record; only a confirmed absence returns null. */
    fun load(): PlayerSignIn?

    /** Returns only after the record is committed to disk. A newer sign-in replaces the old one. */
    fun save(value: PlayerSignIn)

    /** Returns only after no record is left. */
    fun clear()
}

/** The Player's saved sign-in, encrypted in no-backup storage with an Android Keystore key. */
class SecurePlayerSignInStore(file: File, alias: String) :
    SecureJsonRecord<PlayerSignIn>(file, alias, "Player sign-in"),
    PlayerSignInStore {

    @Synchronized
    override fun clear() = super.clearAll()

    override fun decode(json: JSONObject): PlayerSignIn {
        check(json.has("baseUrl") && json.has("playerKey") && json.has("playerToken"))
        check(json.has("name") && json.has("suggestedName"))
        return PlayerSignIn(
            json.getString("baseUrl"),
            json.getString("playerKey"),
            json.getString("playerToken"),
            if (json.isNull("name")) null else json.getString("name"),
            if (json.isNull("suggestedName")) null else json.getString("suggestedName")
        )
    }

    override fun encode(value: PlayerSignIn): JSONObject = JSONObject()
        .put("baseUrl", value.baseUrl)
        .put("playerKey", value.playerKey)
        .put("playerToken", value.playerToken)
        .put("name", value.name ?: JSONObject.NULL)
        .put("suggestedName", value.suggestedName ?: JSONObject.NULL)

    override fun validate(value: PlayerSignIn) {
        OnlineServiceClient(value.baseUrl)
        require(value.playerKey.isNotBlank())
        require(value.playerToken.isNotBlank())
        value.name?.let { require(it.isNotBlank()) }
        value.suggestedName?.let { require(it.isNotBlank()) }
    }
}
