package md.alasdair.cute.onlinegame

import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.Base64
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.BoardHarness
import md.alasdair.cute.onlinegame.data.ClientOnlineGameService
import md.alasdair.cute.onlinegame.data.GoogleSignIn
import md.alasdair.cute.onlinegame.data.GoogleSignInResult
import md.alasdair.cute.onlinegame.data.OnlinePlayerRepository
import md.alasdair.cute.onlinegame.data.OnlineStatus
import md.alasdair.cute.onlinegame.data.ServerAddressSource
import md.alasdair.cute.onlinegame.data.SignedInGame
import org.json.JSONArray
import org.json.JSONObject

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

internal const val FIXTURE_GAME_ID = "00000000-0000-4000-8000-000000000101"
internal const val FIXTURE_MATCH_ID = "00000000-0000-4000-8000-000000000201"

/** The game after [FIXTURE_GAME_ID] in its match. */
internal const val FIXTURE_NEXT_GAME_ID = "00000000-0000-4000-8000-000000000102"

/** The first draw offer in the draw fixtures: White's, answered by Black. */
internal const val FIXTURE_OFFER_ID = "00000000-0000-4000-8000-000000000501"

/** What Black's phone says in full of White's offer, at a stake of one (online-game#C58). */
internal const val WHITE_OFFERS = "White offered a draw. White to move. " +
    "Accept draw: half a point each. Decline draw: play on. A move or a double also declines it."

/** The same once White has moved. */
internal const val WHITE_OFFERED_AND_MOVED = "White offered a draw. Your move. " +
    "Accept draw: half a point each. Decline draw: play on. A move or a double also declines it."

/** What White's phone says in full of its own open offer, before it moves and after. */
internal const val YOU_OFFERED =
    "Your move. You offered a draw. It stands until Black answers or moves."
internal const val YOU_OFFERED_AND_MOVED =
    "Black to move. You offered a draw. If Black moves instead, that declines it."

internal const val TEST_PLAYER_KEY = "fixture-new-player"

/**
 * A stand-in service holding [game], which every read gives. An action moves it on to the game
 * [react] answers, or is rejected as too late when that is null.
 */
internal class StandInService : ServiceTransport {
    @Volatile var game = JSONObject()

    @Volatile var react: (JSONObject) -> JSONObject? = { null }

    /** While true, no reply arrives, though an action is still sent. */
    @Volatile var offline = false

    /** Counted down once the service may answer an action. */
    @Volatile var mayAnswer = CountDownLatch(0)

    /** Each action sent, in order. */
    val posted: MutableList<JSONObject> = Collections.synchronizedList(mutableListOf())

    /** The next action's reply waits until [mayAnswer] is counted down. */
    fun holdReply() {
        mayAnswer = CountDownLatch(1)
    }

    override fun request(
        method: String,
        url: String,
        credential: String?,
        body: String?
    ): HttpResponse {
        if (method == "POST") {
            val action = JSONObject(checkNotNull(body))
            posted += action
            mayAnswer.await(BoardHarness.TIMEOUT, TimeUnit.MILLISECONDS)
            if (offline) throw IOException("reply lost")
            val after =
                react(action) ?: return HttpResponse(409, "{\"error\":\"staleRevision\"}")
            game = after
            return HttpResponse(
                200,
                JSONObject().put("seat", after.getString("seat"))
                    .put("acceptedRevision", after.getLong("revision"))
                    .put("game", after).toString()
            )
        }
        if (offline) throw IOException("offline")
        return HttpResponse(200, JSONObject().put("game", game).toString())
    }
}

/**
 * The contract's opening position, White to move at one point, as [seat]'s phone reads it: with
 * every legal move on White's.
 */
internal fun openingGame(seat: Side = Side.White): JSONObject = contractGame("lookup-playing")
    .put("seat", seat.name.lowercase())
    .also { if (seat == Side.Black) it.put("legalMoves", JSONArray()) }

/** The game in the contract's reply [name]. */
internal fun contractGame(name: String): JSONObject = JSONObject(
    InstrumentationRegistry.getInstrumentation().context.assets.open("$name.json")
        .bufferedReader().use { it.readText() }
).getJSONObject("response").getJSONObject("game")

/** [moves], such as `e2e4` and `a7a8queen`, as the contract writes them. */
internal fun contractMoves(moves: List<String>) = JSONArray(
    moves.map { move ->
        JSONObject().put("from", move.substring(0, 2)).put("to", move.substring(2, 4))
            .apply { if (move.length > 4) put("promotion", move.substring(4)) }
    }
)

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
    return OnlineGameViewModel(active?.snapshot?.match?.id ?: FIXTURE_MATCH_ID, repository)
}

internal fun onlineGameViewModel(repository: OnlinePlayerRepository): OnlineGameViewModel {
    runBlocking { repository.load() }
    val status = repository.status.value as OnlineStatus.SignedIn
    val active = status.game as SignedInGame.Active
    return OnlineGameViewModel(active.snapshot.match.id, repository)
}

/** Complete a synthetic game fixture from a zero match score, like the contract's between-games view. */
internal fun JSONObject.withFirstGameAward(): JSONObject = apply {
    val game = getJSONObject("game")
    val awards = game.getJSONObject("result").getJSONObject("awardHalfPoints")
    game.put("state", "betweenGames").put("legalMoves", JSONArray())
    game.getJSONObject("match")
        .put("ready", JSONObject().put("white", false).put("black", false))
        .put("scoreHalfPoints", awards)
}
