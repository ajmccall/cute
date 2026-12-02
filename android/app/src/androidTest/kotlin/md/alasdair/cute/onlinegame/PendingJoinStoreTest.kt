package md.alasdair.cute.onlinegame

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.security.KeyStore
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PendingJoinStoreTest {
    @Test
    fun pendingJoinSurvivesReopenWithoutSecretsOnDiskAndDamageIsPreserved() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "pending-test-${UUID.randomUUID()}"
        val file = context.noBackupFilesDir.resolve(name)
        val alias = name
        try {
            val store = SecurePendingJoinStore(file, alias)
            assertNull(store.load())
            val pending =
                PendingJoin("https://example.test", "private-invite", "private-credential")
            store.save(pending)
            val bytes = file.readBytes()
            assertFalse(bytes.toString(Charsets.ISO_8859_1).contains("private-invite"))
            assertFalse(bytes.toString(Charsets.ISO_8859_1).contains("private-credential"))
            assertEquals(pending, SecurePendingJoinStore(file, alias).load())
            assertThrows(Exception::class.java) { store.save(pending.copy(invite = "different")) }
            org.junit.Assert.assertArrayEquals(bytes, file.readBytes())
            file.writeBytes(bytes.copyOf(bytes.size - 1))
            val damaged = file.readBytes()
            assertThrows(Exception::class.java) { store.load() }
            assertThrows(Exception::class.java) { store.save(pending) }
            org.junit.Assert.assertArrayEquals(damaged, file.readBytes())
        } finally {
            file.delete()
            KeyStore.getInstance("AndroidKeyStore").apply {
                load(null)
                deleteEntry(alias)
            }
        }
    }
}
