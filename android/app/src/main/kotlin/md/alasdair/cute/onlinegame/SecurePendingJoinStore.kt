package md.alasdair.cute.onlinegame

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.nio.file.Files
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

data class PendingJoin(val baseUrl: String, val invite: String, val credential: String)

interface PendingJoinStore {
    /** Throws for an unreadable record; only a confirmed absence returns null. */
    fun load(): PendingJoin?

    /** Returns only after the record is committed. Never replaces a different Pending join. */
    fun save(pending: PendingJoin)

    /** Returns only after no record is left. */
    fun clear()
}

/** A no-backup, authenticated encrypted record bound to this installation's Android Keystore. */
class SecurePendingJoinStore(private val file: File, private val alias: String) :
    PendingJoinStore {
    private val atomic = AtomicFile(file)

    @Synchronized
    override fun load(): PendingJoin? {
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
        return PendingJoin(
            json.getString("baseUrl"),
            json.getString("invite"),
            json.getString("credential")
        )
            .also { validate(it) }
    }

    @Synchronized
    override fun save(pending: PendingJoin) {
        val existing = load() // Never replace an unreadable or different claim.
        check(existing == null || existing == pending)
        validate(pending)
        val plain = JSONObject().put("baseUrl", pending.baseUrl).put("invite", pending.invite)
            .put("credential", pending.credential).toString().toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        val bytes = cipher.iv + cipher.doFinal(plain)
        val output = atomic.startWrite()
        try {
            output.write(bytes)
            output.fd.sync()
            atomic.finishWrite(output)
        } catch (e: Exception) {
            atomic.failWrite(output)
            throw e
        }
        check(load() == pending) { "Pending join was not committed" }
    }

    @Synchronized
    override fun clear() {
        atomic.delete()
        check(Files.notExists(file.toPath()) && Files.notExists(File(file.path + ".bak").toPath()))
    }

    private fun validate(pending: PendingJoin) {
        OnlineServiceClient(pending.baseUrl)
        require(pending.invite.isNotBlank() && pending.credential.isNotBlank())
    }

    private fun key(create: Boolean): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keys.getKey(alias, null)
        if (existing != null) return existing as SecretKey
        check(create) { "Pending join key is unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
            )
            generateKey()
        }
    }
}
