package md.alasdair.cute.onlinegame

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.nio.file.Files
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

data class MatchmakingJoin(
    val baseUrl: String,
    val installation: String,
    val joinId: String,
    val credential: String
)

data class MatchmakingRecord(val installation: String, val pending: MatchmakingJoin?)

interface MatchmakingStore {
    /** Null means confirmed absence; an unreadable record throws. */
    fun load(): MatchmakingRecord?

    /** Commits and verifies the complete record before returning. */
    fun save(record: MatchmakingRecord)
}

/** Installation identity and its pending request, encrypted together in no-backup storage. */
class SecureMatchmakingStore(private val file: File, private val alias: String) : MatchmakingStore {
    private val atomic = AtomicFile(file)

    @Synchronized
    override fun load(): MatchmakingRecord? {
        if (Files.notExists(file.toPath()) && Files.notExists(File(file.path + ".bak").toPath())) {
            return null
        }
        val bytes = atomic.readFully()
        require(bytes.size > 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(false),
            GCMParameterSpec(128, bytes.copyOfRange(0, 12))
        )
        val json =
            JSONObject(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
        val installation = json.getString("installation")
        check(json.has("pending"))
        val pending = if (json.isNull("pending")) {
            null
        } else {
            json.getJSONObject("pending").let {
                MatchmakingJoin(
                    it.getString("baseUrl"),
                    installation,
                    it.getString("joinId"),
                    it.getString("credential")
                )
            }
        }
        return MatchmakingRecord(installation, pending).also(::validate)
    }

    @Synchronized
    override fun save(record: MatchmakingRecord) {
        val existing = load()
        check(existing == null || existing.installation == record.installation)
        check(
            existing?.pending == null ||
                record.pending == null ||
                existing.pending == record.pending
        )
        validate(record)
        val pending = record.pending?.let {
            JSONObject().put(
                "baseUrl",
                it.baseUrl
            ).put("joinId", it.joinId).put("credential", it.credential)
        }
        val json = JSONObject().put("installation", record.installation).put(
            "pending",
            pending ?: JSONObject.NULL
        )
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        val bytes = cipher.iv + cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        val output = atomic.startWrite()
        try {
            output.write(bytes)
            output.fd.sync()
            atomic.finishWrite(output)
        } catch (e: Exception) {
            atomic.failWrite(output)
            throw e
        }
        check(load() == record) { "Matchmaking record was not committed" }
    }

    private fun validate(record: MatchmakingRecord) {
        val secret = Regex("[A-Za-z0-9_-]{43}")
        require(secret.matches(record.installation))
        record.pending?.let {
            require(it.installation == record.installation && secret.matches(it.credential))
            require(it.credential != it.installation)
            require(UUID.fromString(it.joinId).toString() == it.joinId)
            OnlineServiceClient(it.baseUrl)
        }
    }

    private fun key(create: Boolean): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keys.getKey(alias, null)
        if (existing != null) return existing as SecretKey
        check(create) { "Matchmaking key is unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
            )
            generateKey()
        }
    }
}
