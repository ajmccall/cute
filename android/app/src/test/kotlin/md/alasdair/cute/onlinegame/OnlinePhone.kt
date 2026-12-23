package md.alasdair.cute.onlinegame

import java.util.Base64
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineDispatcher
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.MatchScore
import md.alasdair.cute.onlinegame.data.GoogleSignIn
import md.alasdair.cute.onlinegame.data.GoogleSignInResult
import md.alasdair.cute.onlinegame.data.OnlineGameService
import md.alasdair.cute.onlinegame.data.OnlinePlayerRepository
import md.alasdair.cute.onlinegame.data.ServerAddressSource

/**
 * One phone's Player sign-in, pending requests, pending action and route to the online game
 * service, all in memory. [launch] opens them again as a relaunch does.
 */
class OnlinePhone(private val dispatcher: CoroutineDispatcher) {
    val signIns = InMemorySignInStore()
    val requests = InMemoryRequestStore()
    val actions = InMemoryPendingActionStore()
    val service = InMemoryService()
    val google = FakeGoogleSignIn()
    var address = ServerAddressSource { ADDRESS }

    fun launch() = OnlinePlayerRepository(
        signIns,
        requests,
        actions,
        service,
        address,
        google,
        dispatcher
    )

    companion object {
        const val ADDRESS = "https://play.example"
    }
}

class FakeGoogleSignIn : GoogleSignIn {
    var result: GoogleSignInResult = GoogleSignInResult.Failed
    var signsOut = 0
    val nonces = mutableListOf<String>()

    override suspend fun signIn(nonce: String): GoogleSignInResult {
        nonces += nonce
        return result
    }

    override suspend fun signOut() {
        signsOut++
    }
}

class InMemorySignInStore : PlayerSignInStore {
    var saved: PlayerSignIn? = null
    var unreadable = false
    var failsSaves = false
    var failsClears = false

    /** Runs when a write has just happened, before the store returns to its caller. */
    var afterWrite: () -> Unit = {}

    override fun load(): PlayerSignIn? {
        check(!unreadable) { "Unreadable Player sign-in record" }
        return saved
    }

    override fun save(value: PlayerSignIn) {
        check(!unreadable && !failsSaves) { "Could not save the Player sign-in" }
        saved = value
        afterWrite()
    }

    override fun clear() {
        check(!failsClears) { "Could not clear the Player sign-in" }
        saved = null
        afterWrite()
    }
}

class InMemoryRequestStore : PendingRequestStore {
    var saved: PendingRequest? = null
    var unreadable = false
    var failsSaves = false
    var failsClears = false
    var afterWrite: () -> Unit = {}

    override fun load(): PendingRequest? {
        check(!unreadable) { "Unreadable pending request record" }
        return saved
    }

    override fun save(value: PendingRequest) {
        check(!unreadable && !failsSaves) { "Could not save the pending request" }
        val existing = saved
        check(
            existing == null ||
                existing == value ||
                existing.playerKey != value.playerKey
        ) { "Another pending request is saved" }
        saved = value
        afterWrite()
    }

    override fun clear(request: PendingRequest) {
        check(!unreadable && !failsClears) { "Could not clear the pending request" }
        val existing = saved ?: return
        check(existing == request) { "Another pending request is saved" }
        saved = null
        afterWrite()
    }
}

class InMemoryPendingActionStore : PendingActionStore {
    var saved: SavedPendingAction? = null
    var unreadable = false
    var failsSaves = false
    var failsClears = false
    var afterWrite: () -> Unit = {}

    override fun load(): SavedPendingAction? {
        check(!unreadable) { "Unreadable pending action record" }
        return saved
    }

    override fun save(value: SavedPendingAction) {
        check(!unreadable && !failsSaves) { "Could not save the pending action" }
        val existing = saved
        check(
            existing == null ||
                existing == value ||
                existing.playerKey != value.playerKey
        ) { "Another pending action is saved" }
        saved = value
        afterWrite()
    }

    override fun clear(pending: SavedPendingAction) {
        check(!unreadable && !failsClears) { "Could not clear the pending action" }
        val existing = saved ?: return
        check(existing == pending) { "Another pending action is saved" }
        saved = null
        afterWrite()
    }
}

data class ExchangeCall(val baseUrl: String, val idToken: String, val nonce: String)

data class NameCall(val baseUrl: String, val playerToken: String, val name: String)

data class JoinCall(
    val baseUrl: String,
    val playerToken: String,
    val joinId: String,
    val target: OnlineTarget
)

data class CancelCall(val baseUrl: String, val playerToken: String, val cancelId: String)

data class ActCall(val baseUrl: String, val playerToken: String, val action: OnlineAction)

/** The online game service as a phone meets it; each answer is chosen by the test. */
class InMemoryService : OnlineGameService {
    val exchanges = mutableListOf<ExchangeCall>()
    var exchangeAnswer: (ExchangeCall) -> SessionReply = { SessionReply.Uncertain }
    val signOuts = mutableListOf<Pair<String, String>>()
    val lookups = mutableListOf<Pair<String, String>>()
    var lookupAnswer: (baseUrl: String, playerToken: String) -> ServiceReply = {
            _,
            _
        ->
        ServiceReply.NoGame
    }
    val names = mutableListOf<NameCall>()
    var nameAnswer: (NameCall) -> NameReply = { NameReply.Uncertain }
    val matches = mutableListOf<JoinCall>()
    var matchAnswer: (JoinCall) -> ServiceReply = { ServiceReply.Uncertain }
    val cancels = mutableListOf<CancelCall>()
    var cancelAnswer: (CancelCall) -> CancelReply = { CancelReply.Other(ServiceReply.Uncertain) }
    val acts = mutableListOf<ActCall>()
    var actAnswer: (ActCall) -> ServiceReply = { ServiceReply.Uncertain }

    override fun exchange(baseUrl: String, idToken: String, nonce: String): SessionReply {
        val call = ExchangeCall(baseUrl, idToken, nonce)
        exchanges += call
        return exchangeAnswer(call)
    }

    override fun signOut(baseUrl: String, playerToken: String) {
        signOuts += baseUrl to playerToken
    }

    override fun lookup(baseUrl: String, playerToken: String): ServiceReply {
        lookups += baseUrl to playerToken
        return lookupAnswer(baseUrl, playerToken)
    }

    override fun setName(baseUrl: String, playerToken: String, name: String): NameReply {
        val call = NameCall(baseUrl, playerToken, name)
        names += call
        return nameAnswer(call)
    }

    override fun matchmake(
        baseUrl: String,
        playerToken: String,
        joinId: String,
        target: OnlineTarget
    ): ServiceReply {
        val call = JoinCall(baseUrl, playerToken, joinId, target)
        matches += call
        return matchAnswer(call)
    }

    override fun cancelWaiting(
        baseUrl: String,
        playerToken: String,
        cancelId: String
    ): CancelReply {
        val call = CancelCall(baseUrl, playerToken, cancelId)
        cancels += call
        return cancelAnswer(call)
    }

    override fun act(baseUrl: String, playerToken: String, action: OnlineAction): ServiceReply {
        val call = ActCall(baseUrl, playerToken, action)
        acts += call
        return actAnswer(call)
    }
}

const val PLAYER_KEY = "player-subject"
const val OTHER_PLAYER_KEY = "other-player-subject"

/** A Google ID token carrying [subject] in its payload, as the repository reads it locally. */
fun googleIdToken(subject: String = PLAYER_KEY): String {
    fun part(json: String) = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(json.toByteArray(Charsets.UTF_8))
    return "${part("{\"alg\":\"none\"}")}.${part("{\"sub\":\"$subject\"}")}.sig"
}

/** A signed-in Player with a confirmed name. */
val SIGN_IN = PlayerSignIn(OnlinePhone.ADDRESS, PLAYER_KEY, "player-token", "Ada")

/** A saved sign-in still choosing a first name. */
val NAMELESS_SIGN_IN = PlayerSignIn(OnlinePhone.ADDRESS, PLAYER_KEY, "player-token", null, "Ada")

val ACTION = OnlineAction("action-1", 1, "e2", "e4", gameId = "game-1")

/** White has played e4: Black is on move. */
val AFTER_E4 = positionFromFen("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1")
val AFTER_E4_E5 =
    positionFromFen("rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2")
val AFTER_NF3 =
    positionFromFen("rnbqkbnr/pppp1ppp/8/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2")

/** The Game the service confirms, with captured names and one legal move. */
fun gameReply(
    gameId: String = "game-1",
    seat: Side = Side.White,
    state: Snapshot.State = Snapshot.State.Playing,
    revision: Long = 1,
    matchId: String = gameId,
    target: Int = 15
) = ServiceReply.Game(
    seat,
    Snapshot(
        gameId,
        openingMatch(matchId, target),
        revision,
        state,
        Position.Opening,
        false,
        1,
        null,
        Captures.None,
        listOf(Move(Square.of("e2"), Square.of("e4"))),
        names = SeatNames("Ada", "Grace")
    ),
    null
)

val GAME_REPLY = gameReply()

fun openingMatch(id: String, target: Int = 15) =
    OnlineMatch(id, target, MatchScore.Zero, null, null)

/** Both Clocks full and stopped, as the service writes them before the first moves. */
internal val STOPPED_CLOCKS =
    WireClocks(600_000, 600_000, null, TimeSource.Monotonic.markNow())
