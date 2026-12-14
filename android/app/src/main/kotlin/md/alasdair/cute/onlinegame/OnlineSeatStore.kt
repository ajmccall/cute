package md.alasdair.cute.onlinegame

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Xml
import java.io.File
import java.nio.file.Files
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser

/** A preassigned seat and the exact action that has not yet been resolved. */
data class OnlineSeat(
    val baseUrl: String,
    val gameId: String,
    val credential: String,
    val pending: MoveAction? = null,
    val cancelId: String? = null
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

/** An authenticated encrypted record; legacy plaintext is migrated only after validation. */
class PreferencesOnlineSeatStore(
    private val preferences: SharedPreferences,
    private val backingFile: File
) : OnlineSeatStore {
    @Synchronized
    override fun load(): OnlineSeat? {
        val saved = readDiskRecord() ?: return null
        if (saved == REMOVED) return null
        val legacy = !saved.startsWith(ENCRYPTED)
        val json = JSONObject(if (legacy) saved else decrypt(saved))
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
                    it.optString("kind", "move"),
                    if (!it.has("decisionId") || it.isNull("decisionId")) {
                        null
                    } else {
                        it.getString("decisionId")
                    },
                    if (!it.has("answer") || it.isNull("answer")) {
                        null
                    } else {
                        it.getString("answer")
                    }
                )
            }
        }
        val seat = OnlineSeat(
            json.getString("baseUrl"),
            json.getString("gameId"),
            json.getString("credential"),
            pending,
            if (!json.has("cancelId") ||
                json.isNull("cancelId")
            ) {
                null
            } else {
                json.getString("cancelId")
            }
        ).also(::validate)
        if (legacy) writeEncrypted(saved)
        return seat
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
                .put("decisionId", it.decisionId ?: JSONObject.NULL)
                .put("answer", it.answer ?: JSONObject.NULL)
        }
        json.put("pending", pending ?: JSONObject.NULL)
        json.put("cancelId", seat.cancelId ?: JSONObject.NULL)
        writeEncrypted(json.toString())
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

    @SuppressLint("UseKtx")
    private fun writeEncrypted(plain: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        val encoded = ENCRYPTED + Base64.getEncoder().encodeToString(
            cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        )
        check(preferences.edit().putString(KEY, encoded).commit()) { "Could not save online seat" }
        check(readDiskRecord() == encoded && decrypt(encoded) == plain) {
            "Online seat was not committed"
        }
    }

    private fun decrypt(record: String): String {
        val bytes = Base64.getDecoder().decode(record.removePrefix(ENCRYPTED))
        require(bytes.size > 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(false),
            GCMParameterSpec(128, bytes.copyOfRange(0, 12))
        )
        return String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
    }

    private fun key(create: Boolean): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keys.getKey(KEY_ALIAS, null)
        if (existing != null) return existing as SecretKey
        check(create) { "Online seat key is unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
            )
            generateKey()
        }
    }

    private fun validate(seat: OnlineSeat) {
        require(seat.gameId.isNotBlank() && seat.credential.isNotBlank())
        seat.cancelId?.let { require(java.util.UUID.fromString(it).toString() == it) }
        seat.pending?.decisionId?.let { require(java.util.UUID.fromString(it).toString() == it) }
        OnlineServiceClient(seat.baseUrl)
    }

    companion object {
        private const val KEY = "seat"
        private const val KEY_ALIAS = "cute-online-seat"
        private const val ENCRYPTED = "encrypted-v1:"
        private const val REMOVED = "confirmed-removed"
    }
}
