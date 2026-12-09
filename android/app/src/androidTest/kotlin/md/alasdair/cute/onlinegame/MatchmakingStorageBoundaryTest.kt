package md.alasdair.cute.onlinegame

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.security.KeyStore
import java.util.UUID
import kotlinx.coroutines.runBlocking
import md.alasdair.cute.onlinegame.data.JoinStep
import md.alasdair.cute.onlinegame.data.OnlineSeatStatus
import md.alasdair.cute.onlinegame.data.ServerAddressSource
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MatchmakingStorageBoundaryTest {
    @Test fun failedPendingSaveSendsNothing() = withStores { store, seats, _, _ ->
        val failing = object : MatchmakingStore by store {
            override fun save(record: MatchmakingRecord) {
                error("injected save failure")
            }
        }
        var sent = 0
        val repository = onlineSeatRepository(
            seats,
            transport = ServiceTransport { _, _, _, _ ->
                sent++
                error("must not send")
            },
            address = ServerAddressSource { "https://example.test" },
            matchmaking = failing
        )
        runBlocking { repository.matchmake() }
        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.NotSaved), repository.status.value)
        assertEquals(0, sent)
        assertNull(store.load())
    }

    @Test fun failedSeatSaveKeepsEncryptedRequestForRestartRetry() = withStores {
            store,
            seats,
            reopen,
            _
        ->
        val failing = object : OnlineSeatStore by seats {
            override fun save(seat: OnlineSeat) {
                error("injected seat save failure")
            }
        }
        val requests = mutableListOf<Pair<String, String>>()
        val transport = ServiceTransport { _, _, secret, body ->
            requests += secret!! to body!!
            val response = JSONObject(
                InstrumentationRegistry.getInstrumentation().context.assets.open(
                    "preassigned-seat.json"
                )
                    .bufferedReader().use { it.readText() }
            ).getJSONObject("response").put("seat", "white")
            HttpResponse(200, response.toString())
        }
        val first = onlineSeatRepository(
            failing,
            transport = transport,
            address = ServerAddressSource { "https://example.test" },
            matchmaking = store
        )
        runBlocking { first.matchmake() }
        assertEquals(OnlineSeatStatus.CannotRead, first.status.value)
        val pending = store.load()!!.pending!!
        assertNull(seats.load())
        val restartedStore = reopen()
        assertEquals(pending, restartedStore.load()!!.pending)
        val restarted =
            onlineSeatRepository(seats, transport = transport, matchmaking = restartedStore)
        runBlocking { restarted.load() }
        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.Waiting), restarted.status.value)
        assertEquals(1, requests.size)
        runBlocking { restarted.resume() }
        assertEquals(2, requests.size)
        assertEquals(requests[0], requests[1])
        assertTrue(restarted.status.value is OnlineSeatStatus.Seat)
        assertEquals(pending.credential, seats.load()!!.credential)
        assertNull(restartedStore.load()!!.pending)
    }

    @Test fun unreadableRecordIsNotOverwrittenOrSent() = withStores { store, seats, reopen, file ->
        val installation = "A".repeat(43)
        val pending = MatchmakingJoin(
            "https://example.test",
            installation,
            UUID.randomUUID().toString(),
            "B".repeat(43)
        )
        store.save(MatchmakingRecord(installation, pending))
        file.writeBytes(
            file.readBytes().also {
                it[it.lastIndex] =
                    (it.last().toInt() xor 1).toByte()
            }
        )
        val damaged = file.readBytes()
        var sent = 0
        val repository = onlineSeatRepository(
            seats,
            transport = ServiceTransport { _, _, _, _ ->
                sent++
                error("must not send")
            },
            address = ServerAddressSource { "https://example.test" },
            matchmaking = reopen()
        )
        runBlocking { repository.load() }
        assertEquals(OnlineSeatStatus.CannotRead, repository.status.value)
        runBlocking { repository.resume() }
        assertEquals(OnlineSeatStatus.CannotRead, repository.status.value)
        runBlocking { repository.matchmake() }
        assertEquals(OnlineSeatStatus.PendingJoin(JoinStep.NotSaved), repository.status.value)
        assertEquals(0, sent)
        assertArrayEquals(damaged, file.readBytes())
        assertNull(seats.load())
    }

    private fun withStores(
        block: (
            SecureMatchmakingStore,
            OnlineSeatStore,
            () -> SecureMatchmakingStore,
            java.io.File
        ) -> Unit
    ) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "matchmaking-boundary-${UUID.randomUUID()}"
        val file = context.noBackupFilesDir.resolve(name)
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val seats =
            PreferencesOnlineSeatStore(prefs, context.dataDir.resolve("shared_prefs/$name.xml"))
        val reopen = { SecureMatchmakingStore(file, name) }
        try {
            block(reopen(), seats, reopen, file)
        } finally {
            file.delete()
            context.deleteSharedPreferences(name)
            KeyStore.getInstance("AndroidKeyStore").apply {
                load(null)
                deleteEntry(name)
            }
        }
    }
}
