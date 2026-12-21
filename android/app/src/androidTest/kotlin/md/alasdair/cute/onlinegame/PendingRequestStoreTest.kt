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
class PendingRequestStoreTest {
    @Test
    fun pendingJoinSurvivesReopenAndNeverCrossesPlayersOrDiscardsDamage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "request-test-${UUID.randomUUID()}"
        val file = context.noBackupFilesDir.resolve(name)
        try {
            val store = SecurePendingRequestStore(file, name)
            assertNull(store.load())
            val first = PendingRequest(
                "player-key-a",
                "https://example.test",
                PendingRequestKind.Join,
                UUID.fromString("00000000-0000-4000-8000-000000000001").toString(),
                OnlineTarget.Seven
            )
            store.save(first)
            val bytes = file.readBytes()
            assertFalse(bytes.toString(Charsets.ISO_8859_1).contains("player-key-a"))
            assertEquals(first, SecurePendingRequestStore(file, name).load())
            assertEquals(OnlineTarget.Seven, store.load()?.target)
            assertThrows(Exception::class.java) {
                store.save(first.copy(kind = PendingRequestKind.Cancel))
            }
            val otherPlayer = first.copy(playerKey = "player-key-b")
            store.save(otherPlayer)
            assertEquals(otherPlayer, store.load())
            store.clear(otherPlayer)
            assertNull(store.load())

            val cancel = PendingRequest(
                "player-key-a",
                "https://example.test",
                PendingRequestKind.Cancel,
                UUID.fromString("00000000-0000-4000-8000-000000000002").toString()
            )
            store.save(cancel)
            assertEquals(cancel, SecurePendingRequestStore(file, name).load())
            assertEquals(null, store.load()?.target)
            store.clear(cancel)
            assertNull(store.load())

            store.save(first)
            file.writeBytes(bytes.copyOf(bytes.size - 1))
            val damaged = file.readBytes()
            assertThrows(Exception::class.java) { store.load() }
            assertThrows(Exception::class.java) { store.save(otherPlayer) }
        } finally {
            file.delete()
            KeyStore.getInstance("AndroidKeyStore").apply {
                load(null)
                deleteEntry(name)
            }
        }
    }

    @Test
    fun aPendingJoinRequiresATargetAndACancellationHasNone() {
        val id = UUID.fromString("00000000-0000-4000-8000-000000000003").toString()
        assertThrows(IllegalArgumentException::class.java) {
            PendingRequest("player-key", "https://example.test", PendingRequestKind.Join, id)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PendingRequest(
                "player-key",
                "https://example.test",
                PendingRequestKind.Cancel,
                id,
                OnlineTarget.Fifteen
            )
        }
    }
}
