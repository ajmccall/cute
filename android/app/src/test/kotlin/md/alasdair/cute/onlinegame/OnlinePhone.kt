package md.alasdair.cute.onlinegame

import kotlinx.coroutines.CoroutineDispatcher

/**
 * One phone's online storage and its route to the online game service, all in memory.
 * [launch] opens them again as a relaunch does: a new repository over what was saved.
 */
class OnlinePhone(private val dispatcher: CoroutineDispatcher) {
    val seats = InMemorySeatStore()
    val pendingJoins = InMemoryPendingJoinStore()
    val service = InMemoryService()
    var address = ServerAddressSource { ADDRESS }
    val preassigned = InMemoryPreassignedSeat()

    fun launch() =
        OnlineSeatRepository(seats, pendingJoins, service, address, preassigned, dispatcher)

    companion object {
        const val ADDRESS = "https://play.example"
    }
}

class InMemorySeatStore : OnlineSeatStore {
    var saved: OnlineSeat? = null
    var unreadable = false
    var failsSaves = false

    override fun load(): OnlineSeat? {
        check(!unreadable) { "Unreadable Seat record" }
        return saved
    }

    override fun save(seat: OnlineSeat) {
        check(!unreadable && !failsSaves) { "Could not save the Seat" }
        saved = seat
    }

    override fun clearRemoved(baseUrl: String, credential: String) {
        val seat = load() ?: return
        check(seat.baseUrl == baseUrl && seat.credential == credential) { "Another Seat is saved" }
        saved = null
    }
}

class InMemoryPendingJoinStore : PendingJoinStore {
    var saved: PendingJoin? = null
    var unreadable = false
    var failsSaves = false
    var failsClears = false

    override fun load(): PendingJoin? {
        check(!unreadable) { "Unreadable Pending join record" }
        return saved
    }

    override fun save(pending: PendingJoin) {
        check(!unreadable && !failsSaves) { "Could not save the Pending join" }
        saved = pending
    }

    override fun clear() {
        check(!unreadable && !failsClears) { "Could not clear the Pending join" }
        saved = null
    }
}

/** The online game service as a phone meets it: [answer] decides each join it receives. */
class InMemoryService : OnlineGameService {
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
