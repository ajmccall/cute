package md.alasdair.cute.onlinegame

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.KeyStore
import java.util.UUID
import kotlinx.coroutines.runBlocking
import md.alasdair.cute.onlinegame.data.OnlinePlayerRepository
import md.alasdair.cute.onlinegame.data.OnlineStatus
import md.alasdair.cute.onlinegame.data.PendingStep
import md.alasdair.cute.onlinegame.data.PendingUi
import md.alasdair.cute.onlinegame.data.SignedInGame
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerStorageBoundaryTest {
    @Test
    fun failedPendingJoinSaveSendsNothingAndKeepsTheWarning() = withStores { stores ->
        val failing = object : PendingRequestStore by stores.requests {
            override fun save(value: PendingRequest) {
                error("injected request save failure")
            }
        }
        var sent = 0
        val repository = repository(stores, requests = failing) { method, _, _, _ ->
            if (method == "POST") sent++
            error("must not send a join")
        }
        runBlocking { repository.load() }
        runBlocking { repository.matchmake(OnlineTarget.Seven) }
        assertEquals(
            OnlineStatus.SignedIn(
                "Ada",
                SignedInGame.None,
                PendingUi.Join(PendingStep.NotSaved)
            ),
            repository.status.value
        )
        assertEquals(0, sent)
        assertNull(stores.requests.load())
    }

    @Test
    fun failedPendingActionSaveIsReportedAndNothingIsSent() = withStores { stores ->
        var sent = 0
        val failing = object : PendingActionStore by stores.actions {
            override fun save(value: SavedPendingAction) {
                error("injected action save failure")
            }
        }
        val repository = repository(stores, actions = failing, lookup = "lookup-playing") {
                method,
                _,
                _,
                _
            ->
            if (method == "POST") sent++
            error("must not send an action")
        }
        runBlocking { repository.load() }
        val game = repository.openGame(FIXTURE_MATCH_ID)
        val failure = runCatching {
            runBlocking {
                game.savePendingAction(OnlineAction("a", 1, "e2", "e4", gameId = FIXTURE_GAME_ID))
            }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertNull(stores.actions.load())
        assertEquals(0, sent)
        assertEquals(
            1L,
            ((repository.status.value as OnlineStatus.SignedIn).game as SignedInGame.Active)
                .snapshot.revision
        )
        assertTrue(game.matchId == FIXTURE_MATCH_ID)
    }

    @Test
    fun unreadablePendingRequestIsNotOverwrittenOrSent() = withStores { stores ->
        val request = PendingRequest(
            PLAYER_KEY,
            "https://example.test",
            PendingRequestKind.Join,
            UUID.randomUUID().toString(),
            OnlineTarget.Seven
        )
        stores.requests.save(request)
        val damaged = damage(stores.requestFile)
        var sent = 0
        val repository = repository(stores, requests = stores.reopenRequests()) {
                _,
                _,
                _,
                _
            ->
            sent++
            error("must not send")
        }
        runBlocking { repository.load() }
        assertEquals(OnlineStatus.CannotReadSignIn, repository.status.value)
        runBlocking { repository.resume() }
        assertEquals(OnlineStatus.CannotReadSignIn, repository.status.value)
        runBlocking { repository.matchmake(OnlineTarget.Fifteen) }
        assertEquals(OnlineStatus.CannotReadSignIn, repository.status.value)
        assertEquals(0, sent)
        assertArrayEquals(damaged, stores.requestFile.readBytes())
    }

    @Test
    fun unreadablePendingActionIsNotOverwrittenOrSent() = withStores { stores ->
        stores.actions.save(
            SavedPendingAction(
                PLAYER_KEY,
                OnlineAction("a", 1, "e2", "e4", gameId = FIXTURE_GAME_ID)
            )
        )
        val damaged = damage(stores.actionFile)
        var sent = 0
        val repository = repository(stores, actions = stores.reopenActions()) {
                _,
                _,
                _,
                _
            ->
            sent++
            HttpResponse(200, fixture("lookup-playing"))
        }
        runBlocking { repository.load() }
        assertEquals(OnlineStatus.CannotReadSignIn, repository.status.value)
        assertEquals(0, sent)
        assertArrayEquals(damaged, stores.actionFile.readBytes())
    }

    @Test
    fun unreadableSavedSignInBlocksLookupAndIsNotDiscarded() = withStores { stores ->
        stores.signIns.save(
            PlayerSignIn("https://example.test", PLAYER_KEY, "player-token", "Ada")
        )
        val damaged = damage(stores.signInFile)
        var sent = 0
        val repository = repository(stores, signIns = stores.reopenSignIns()) {
                _,
                _,
                _,
                _
            ->
            sent++
            HttpResponse(200, fixture("lookup-playing"))
        }

        runBlocking { repository.load() }

        assertEquals(OnlineStatus.CannotReadSignIn, repository.status.value)
        assertEquals(0, sent)
        assertArrayEquals(damaged, stores.signInFile.readBytes())
    }

    private class Stores(
        val alias: String,
        val signInFile: File,
        val requestFile: File,
        val actionFile: File,
        val signIns: SecurePlayerSignInStore,
        val requests: SecurePendingRequestStore,
        val actions: SecurePendingActionStore
    ) {
        fun reopenSignIns() = SecurePlayerSignInStore(signInFile, alias)
        fun reopenRequests() = SecurePendingRequestStore(requestFile, alias)
        fun reopenActions() = SecurePendingActionStore(actionFile, alias)
    }

    private fun withStores(block: (Stores) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "player-boundary-${UUID.randomUUID()}"
        val signInFile = context.noBackupFilesDir.resolve("$name-sign-in")
        val requestFile = context.noBackupFilesDir.resolve("$name-request")
        val actionFile = context.noBackupFilesDir.resolve("$name-action")
        val stores = Stores(
            name,
            signInFile,
            requestFile,
            actionFile,
            SecurePlayerSignInStore(signInFile, name),
            SecurePendingRequestStore(requestFile, name),
            SecurePendingActionStore(actionFile, name)
        )
        try {
            stores.signIns.save(
                PlayerSignIn("https://example.test", PLAYER_KEY, "player-token", "Ada")
            )
            block(stores)
        } finally {
            signInFile.delete()
            requestFile.delete()
            actionFile.delete()
            KeyStore.getInstance("AndroidKeyStore").apply {
                load(null)
                deleteEntry(name)
            }
        }
    }

    private fun repository(
        stores: Stores,
        signIns: PlayerSignInStore = stores.signIns,
        requests: PendingRequestStore = stores.requests,
        actions: PendingActionStore = stores.actions,
        lookup: String = "lookup-absent",
        transport: ServiceTransport
    ): OnlinePlayerRepository {
        val transportWithLookup = ServiceTransport { method, url, credential, body ->
            if (method == "GET" && url.endsWith("/v1/me/game")) {
                HttpResponse(200, fixture(lookup))
            } else {
                transport.request(method, url, credential, body)
            }
        }
        return OnlinePlayerRepository(
            signIns,
            requests,
            actions,
            md.alasdair.cute.onlinegame.data.ClientOnlineGameService(transportWithLookup),
            TestAddress,
            FakeGoogleSignIn(),
            kotlinx.coroutines.Dispatchers.IO
        )
    }

    private fun damage(file: File): ByteArray {
        val bytes = file.readBytes()
        file.writeBytes(bytes.copyOf(bytes.size - 1))
        return file.readBytes()
    }

    private companion object {
        const val PLAYER_KEY = "player-key"
    }

    private fun fixture(name: String): String =
        InstrumentationRegistry.getInstrumentation().context.assets.open("$name.json")
            .bufferedReader().use { it.readText() }
            .let { org.json.JSONObject(it).getJSONObject("response").toString() }
}
