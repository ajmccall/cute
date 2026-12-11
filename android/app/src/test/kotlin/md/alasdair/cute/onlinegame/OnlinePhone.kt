package md.alasdair.cute.onlinegame

import kotlinx.coroutines.CoroutineDispatcher
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.onlinegame.data.JoinResult
import md.alasdair.cute.onlinegame.data.OnlineGameService
import md.alasdair.cute.onlinegame.data.OnlineSeatRepository
import md.alasdair.cute.onlinegame.data.PreassignedSeatSource
import md.alasdair.cute.onlinegame.data.ServerAddressSource

/**
 * One phone's online storage and its route to the online game service, all in memory.
 * [launch] opens them again as a relaunch does: a new repository over what was saved.
 */
class OnlinePhone(private val dispatcher: CoroutineDispatcher) {
    val seats = InMemorySeatStore()
    val pendingJoins = InMemoryPendingJoinStore()
    val service = InMemoryService()
    val matchmaking = InMemoryMatchmakingStore()
    var address = ServerAddressSource { ADDRESS }
    val preassigned = InMemoryPreassignedSeat()

    fun launch() = OnlineSeatRepository(
        seats,
        pendingJoins,
        service,
        address,
        preassigned,
        matchmaking,
        dispatcher
    )

    companion object {
        const val ADDRESS = "https://play.example"
    }
}

class InMemoryMatchmakingStore : MatchmakingStore {
    var record: MatchmakingRecord? = null
    var failsSaves = false
    val installation get() = record?.installation
    val pending get() = record?.pending
    override fun load() = record
    override fun save(record: MatchmakingRecord) {
        check(!failsSaves)
        this.record = record
    }
}

class InMemorySeatStore : OnlineSeatStore {
    var saved: OnlineSeat? = null
    var unreadable = false
    var failsSaves = false
    var failsClears = false

    /** Runs when a write has just happened, before the store returns to its caller. */
    var afterWrite: () -> Unit = {}

    override fun load(): OnlineSeat? {
        check(!unreadable) { "Unreadable Seat record" }
        return saved
    }

    override fun save(seat: OnlineSeat) {
        check(!unreadable && !failsSaves) { "Could not save the Seat" }
        saved = seat
        afterWrite()
    }

    override fun clearRemoved(baseUrl: String, credential: String) {
        check(!failsClears)
        val seat = load() ?: return
        check(seat.baseUrl == baseUrl && seat.credential == credential) { "Another Seat is saved" }
        saved = null
        afterWrite()
    }
}

class InMemoryPendingJoinStore : PendingJoinStore {
    var saved: PendingJoin? = null
    var unreadable = false
    var failsSaves = false
    var failsClears = false

    /** Runs when a write has just happened, before the store returns to its caller. */
    var afterWrite: () -> Unit = {}

    override fun load(): PendingJoin? {
        check(!unreadable) { "Unreadable Pending join record" }
        return saved
    }

    override fun save(pending: PendingJoin) {
        check(!unreadable && !failsSaves) { "Could not save the Pending join" }
        saved = pending
        afterWrite()
    }

    override fun clear() {
        check(!unreadable && !failsClears) { "Could not clear the Pending join" }
        saved = null
        afterWrite()
    }
}

/** The online game service as a phone meets it: [answer] decides each join it receives. */
class InMemoryService : OnlineGameService {
    val associations = mutableListOf<Pair<OnlineSeat, String>>()
    var associationAnswer: (
        OnlineSeat,
        String
    ) -> ServiceReply = { _, _ -> ServiceReply.Error(410, "gameRemoved") }
    override fun associate(seat: OnlineSeat, installation: String): ServiceReply {
        associations += seat to installation
        return associationAnswer(seat, installation)
    }

    val cancellations = mutableListOf<String>()
    var cancelAnswer: (
        OnlineSeat,
        String
    ) -> CancelReply = { _, _ -> CancelReply.Other(ServiceReply.Uncertain) }
    override fun cancelWaiting(seat: OnlineSeat, cancelId: String): CancelReply {
        cancellations += cancelId
        return cancelAnswer(seat, cancelId)
    }

    val matches = mutableListOf<MatchmakingJoin>()
    var matchAnswer: (MatchmakingJoin) -> JoinResult = { JoinResult.NoAnswer }
    override fun matchmake(pending: MatchmakingJoin): JoinResult {
        matches += pending
        return matchAnswer(pending)
    }

    val joins = mutableListOf<PendingJoin>()
    val seats = mutableListOf<OnlineSeat>()
    val actions = mutableListOf<MoveAction>()
    var answer: (PendingJoin) -> JoinResult = { JoinResult.NoAnswer }
    var game: ServiceReply = ServiceReply.Uncertain

    override fun join(pending: PendingJoin): JoinResult {
        joins += pending
        return answer(pending)
    }

    override fun game(seat: OnlineSeat): ServiceReply {
        seats += seat
        return game
    }

    override fun act(seat: OnlineSeat, action: MoveAction): ServiceReply {
        seats += seat
        actions += action
        return game
    }
}

class InMemoryPreassignedSeat : PreassignedSeatSource {
    var waiting: OnlineSeat? = null

    override fun read(): OnlineSeat? = waiting

    override fun discard() {
        waiting = null
    }
}

/** This phone's Seat in `game-1`, as [PENDING] wins it. */
val SEAT = OnlineSeat(OnlinePhone.ADDRESS, "game-1", "seat-credential")

val PENDING = PendingJoin(OnlinePhone.ADDRESS, "invite-1", "seat-credential")

val ACTION = MoveAction("action-1", 1, "e2", "e4")

/** The Game as the service confirms it to Black, with one legal move. */
fun gameReply(gameId: String = "game-1") = ServiceReply.Game(
    Side.Black,
    Snapshot(
        gameId, 1, Snapshot.State.Playing, Position.Opening, false, 1, null, Captures.None,
        listOf(Move(Square.of("e2"), Square.of("e4")))
    ),
    null
)

val JOIN_REPLY = gameReply()

/** The Seat the service gives for [pending]: in [gameId], under the join's own credential. */
fun seatFor(pending: PendingJoin, gameId: String = "game-1") =
    OnlineSeat(pending.baseUrl, gameId, pending.credential)

/** The service's answer that confirms [pending]. */
fun joined(pending: PendingJoin, gameId: String = "game-1") =
    JoinResult.Joined(seatFor(pending, gameId), gameReply(gameId))
