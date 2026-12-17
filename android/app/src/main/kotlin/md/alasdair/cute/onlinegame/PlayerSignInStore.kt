package md.alasdair.cute.onlinegame

import java.io.File
import org.json.JSONObject

/**
 * The signed-in Player kept on this phone: the service address, the Player token, the confirmed
 * chosen name and, while no name is confirmed, the creation-only suggestion.
 */
data class PlayerSignIn(
    val baseUrl: String,
    val playerToken: String,
    val name: String?,
    val suggestedName: String? = null
)

interface PlayerSignInStore {
    /** Throws for an unreadable record; only a confirmed absence returns null. */
    fun load(): PlayerSignIn?

    /** Returns only after the record is committed to disk. A newer sign-in replaces the old one. */
    fun save(signIn: PlayerSignIn)

    /** Returns only after no record is left. */
    fun clear()
}

/** The Player's saved sign-in, encrypted in no-backup storage with an Android Keystore key. */
class SecurePlayerSignInStore(file: File, alias: String) : PlayerSignInStore {
    private val record = SecureRecordFile(file, alias)

    @Synchronized
    override fun load(): PlayerSignIn? {
        val json = record.read() ?: return null
        check(json.has("baseUrl") && json.has("playerToken") && json.has("name"))
        check(json.has("suggestedName"))
        return PlayerSignIn(
            json.getString("baseUrl"),
            json.getString("playerToken"),
            if (json.isNull("name")) null else json.getString("name"),
            if (json.isNull("suggestedName")) null else json.getString("suggestedName")
        ).also(::validate)
    }

    @Synchronized
    override fun save(signIn: PlayerSignIn) {
        load() // Never replace an unreadable record.
        validate(signIn)
        record.write(
            JSONObject()
                .put("baseUrl", signIn.baseUrl)
                .put("playerToken", signIn.playerToken)
                .put("name", signIn.name ?: JSONObject.NULL)
                .put("suggestedName", signIn.suggestedName ?: JSONObject.NULL)
        )
        check(load() == signIn) { "Player sign-in was not committed" }
    }

    @Synchronized
    override fun clear() {
        record.delete()
        check(load() == null) { "Player sign-in was not cleared" }
    }

    private fun validate(signIn: PlayerSignIn) {
        OnlineServiceClient(signIn.baseUrl)
        require(signIn.playerToken.isNotBlank())
        signIn.name?.let { require(it.isNotBlank()) }
        signIn.suggestedName?.let { require(it.isNotBlank()) }
    }
}
