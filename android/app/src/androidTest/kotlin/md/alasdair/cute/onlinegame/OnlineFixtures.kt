package md.alasdair.cute.onlinegame

import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import md.alasdair.cute.onlinegame.data.ClientOnlineGameService
import md.alasdair.cute.onlinegame.data.GoogleSignIn
import md.alasdair.cute.onlinegame.data.GoogleSignInResult
import md.alasdair.cute.onlinegame.data.OnlinePlayerRepository
import md.alasdair.cute.onlinegame.data.OnlineStatus
import md.alasdair.cute.onlinegame.data.ServerAddressSource
import md.alasdair.cute.onlinegame.data.SignedInGame

/** Player-scoped records in memory, for tests of what is shown rather than of what reaches disk. */
internal class MemorySignInStore(var saved: PlayerSignIn? = null) : PlayerSignInStore {
    override fun load(): PlayerSignIn? = saved

    override fun save(value: PlayerSignIn) {
        saved = value
    }

    override fun clear() {
        saved = null
    }
}

internal class MemoryRequestStore(var saved: PendingRequest? = null) : PendingRequestStore {
    override fun load(): PendingRequest? = saved

    override fun save(value: PendingRequest) {
        saved = value
    }

    override fun clear(request: PendingRequest) {
        saved = null
    }
}

internal class MemoryPendingActionStore(var saved: SavedPendingAction? = null) :
    PendingActionStore {
    override fun load(): SavedPendingAction? = saved

    override fun save(value: SavedPendingAction) {
        saved = value
    }

    override fun clear(pending: SavedPendingAction) {
        saved = null
    }
}

internal class FakeGoogleSignIn(var result: GoogleSignInResult = GoogleSignInResult.Failed) :
    GoogleSignIn {
    var signsOut = 0
    var calls = 0

    override suspend fun signIn(nonce: String): GoogleSignInResult {
        calls++
        return result
    }

    override suspend fun signOut() {
        signsOut++
    }
}

internal const val TEST_PLAYER_KEY = "fixture-new-player"

/** A Google ID token carrying [subject] in its payload, as the repository reads it locally. */
internal fun googleIdToken(subject: String = TEST_PLAYER_KEY): String {
    fun part(json: String) = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(json.toByteArray(Charsets.UTF_8))
    return "${part("{\"alg\":\"none\"}")}.${part("{\"sub\":\"$subject\"}")}.sig"
}

internal val TestAddress = ServerAddressSource { "https://example.test" }

/** As a release build: there is no server address, so no sign-in can start. */
internal val NoServerAddress = ServerAddressSource { error("No server address") }

internal val Unreachable = ServiceTransport { _, _, _, _ -> throw IOException("unreachable") }

internal fun signedInPlayer(
    baseUrl: String = "https://example.test",
    playerKey: String = TEST_PLAYER_KEY,
    playerToken: String = "player-token",
    name: String? = "Ada",
    suggestedName: String? = null
) = PlayerSignIn(baseUrl, playerKey, playerToken, name, suggestedName)

/** The repository as the app builds it, over the adapters a test chooses. */
internal fun onlinePlayerRepository(
    signIns: PlayerSignInStore = MemorySignInStore(signedInPlayer()),
    requests: PendingRequestStore = MemoryRequestStore(),
    actions: PendingActionStore = MemoryPendingActionStore(),
    transport: ServiceTransport = Unreachable,
    address: ServerAddressSource = TestAddress,
    google: GoogleSignIn = FakeGoogleSignIn()
) = OnlinePlayerRepository(
    signIns,
    requests,
    actions,
    ClientOnlineGameService(transport),
    address,
    google,
    Dispatchers.IO
)

/**
 * The ViewModel of the Online game the saved Player's lookup confirms, opened as the game
 * destination opens it: after the repository has read the saved sign-in and its game.
 */
internal fun onlineGameViewModel(
    signIns: PlayerSignInStore = MemorySignInStore(signedInPlayer()),
    transport: ServiceTransport = Unreachable,
    requests: PendingRequestStore = MemoryRequestStore(),
    actions: PendingActionStore = MemoryPendingActionStore()
): OnlineGameViewModel {
    val repository = onlinePlayerRepository(signIns, requests, actions, transport)
    runBlocking { repository.load() }
    val status = repository.status.value
    val active = (status as? OnlineStatus.SignedIn)?.game as? SignedInGame.Active
    return OnlineGameViewModel(active?.snapshot?.id ?: "game-example", repository)
}

internal fun onlineGameViewModel(repository: OnlinePlayerRepository): OnlineGameViewModel {
    runBlocking { repository.load() }
    val status = repository.status.value as OnlineStatus.SignedIn
    val active = status.game as SignedInGame.Active
    return OnlineGameViewModel(active.snapshot.id, repository)
}
