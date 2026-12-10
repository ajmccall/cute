package md.alasdair.cute.onlinegame

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.security.KeyStore
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MatchmakingStoreTest {
    @Test
    fun encryptedRequestReopensAndRetainsIdentityAfterClearing() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "matchmaking-test-${UUID.randomUUID()}"
        val file = context.noBackupFilesDir.resolve(name)
        val alias = name
        val installation = "A".repeat(43)
        val credential = "B".repeat(43)
        val pending =
            MatchmakingJoin(
                "https://example.test",
                installation,
                UUID.randomUUID().toString(),
                credential
            )
        try {
            SecureMatchmakingStore(file, alias).save(MatchmakingRecord(installation, pending))
            val bytes = file.readBytes().toString(Charsets.ISO_8859_1)
            assertFalse(bytes.contains(installation))
            assertFalse(bytes.contains(credential))
            assertEquals(
                MatchmakingRecord(installation, pending),
                SecureMatchmakingStore(file, alias).load()
            )
            SecureMatchmakingStore(file, alias).save(MatchmakingRecord(installation, null))
            assertEquals(
                MatchmakingRecord(installation, null),
                SecureMatchmakingStore(file, alias).load()
            )
            file.writeBytes(
                file.readBytes().also {
                    it[it.lastIndex] =
                        (it.last().toInt() xor 1).toByte()
                }
            )
            assertThrows(Exception::class.java) { SecureMatchmakingStore(file, alias).load() }
            assertThrows(Exception::class.java) {
                SecureMatchmakingStore(file, alias).save(MatchmakingRecord(installation, null))
            }
        } finally {
            file.delete()
            KeyStore.getInstance("AndroidKeyStore").apply {
                load(null)
                deleteEntry(alias)
            }
        }
    }
}
