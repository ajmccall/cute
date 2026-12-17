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
class PendingActionStoreTest {
    @Test
    fun unresolvedActionSurvivesReopenAndNeverCrossesPlayersOrDiscardsDamage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "action-test-${UUID.randomUUID()}"
        val file = context.noBackupFilesDir.resolve(name)
        try {
            val store = SecurePendingActionStore(file, name)
            assertNull(store.load())
            val action = MoveAction(
                "saved-action",
                3,
                "e2",
                "e4",
                "queen",
                "move",
                null,
                null
            )
            val first = SavedPendingAction("player-token-a", "game-1", action)
            store.save(first)
            val bytes = file.readBytes()
            assertFalse(bytes.toString(Charsets.ISO_8859_1).contains("player-token-a"))
            assertFalse(bytes.toString(Charsets.ISO_8859_1).contains("game-1"))
            assertEquals(first, SecurePendingActionStore(file, name).load())
            assertThrows(Exception::class.java) {
                store.save(first.copy(action = action.copy(actionId = "different")))
            }
            val otherPlayer = SavedPendingAction(
                "player-token-b",
                "game-1",
                action.copy(actionId = "other-action")
            )
            store.save(otherPlayer)
            assertEquals(otherPlayer, store.load())
            store.clear(otherPlayer)
            assertNull(store.load())

            store.save(first)
            val valid = file.readBytes()
            file.writeBytes(valid.copyOf(valid.size - 1))
            val damaged = file.readBytes()
            assertThrows(Exception::class.java) { store.load() }
            assertThrows(Exception::class.java) { store.save(otherPlayer) }
            assertEquals(damaged.size, file.readBytes().size)
        } finally {
            file.delete()
            KeyStore.getInstance("AndroidKeyStore").apply {
                load(null)
                deleteEntry(name)
            }
        }
    }
}
