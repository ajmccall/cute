package md.alasdair.cute.onlinegame

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.security.KeyStore
import java.util.UUID
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerSignInStoreTest {
    @Test
    fun signedInPlayerReopensWithoutSecretsOnDiskAndDamageIsPreserved() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "sign-in-test-${UUID.randomUUID()}"
        val file = context.noBackupFilesDir.resolve(name)
        try {
            val store = SecurePlayerSignInStore(file, name)
            assertNull(store.load())
            val signIn = PlayerSignIn(
                "https://example.test",
                "google-subject",
                "private-player-token",
                "Ada",
                "Ada"
            )
            store.save(signIn)
            val bytes = file.readBytes()
            assertFalse(bytes.toString(Charsets.ISO_8859_1).contains("private-player-token"))
            assertFalse(bytes.toString(Charsets.ISO_8859_1).contains("google-subject"))
            assertFalse(bytes.toString(Charsets.ISO_8859_1).contains("Ada"))
            assertEquals(signIn, SecurePlayerSignInStore(file, name).load())

            SecurePlayerSignInStore(file, name).clear()
            assertNull(store.load())

            store.save(signIn)
            val valid = file.readBytes()
            file.writeBytes(valid.copyOf(valid.size - 1))
            val damaged = file.readBytes()
            assertThrows(Exception::class.java) { store.load() }
            assertThrows(Exception::class.java) { store.save(signIn) }
            assertArrayEquals(damaged, file.readBytes())
        } finally {
            file.delete()
            KeyStore.getInstance("AndroidKeyStore").apply {
                load(null)
                deleteEntry(name)
            }
        }
    }
}
