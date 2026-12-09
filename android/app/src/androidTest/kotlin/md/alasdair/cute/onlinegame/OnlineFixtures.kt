package md.alasdair.cute.onlinegame

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import md.alasdair.cute.onlinegame.data.ClientOnlineGameService
import md.alasdair.cute.onlinegame.data.OnlineSeatRepository
import md.alasdair.cute.onlinegame.data.OnlineSeatStatus
import md.alasdair.cute.onlinegame.data.PreassignedSeatSource
import md.alasdair.cute.onlinegame.data.ServerAddressSource

/** A Seat record in memory, for a test of what is shown rather than of what reaches the disk. */
internal class MemorySeatStore(var saved: OnlineSeat? = null) : OnlineSeatStore {
    override fun load(): OnlineSeat? = saved

    override fun save(seat: OnlineSeat) {
        saved = seat
    }

    override fun clearRemoved(baseUrl: String, credential: String) {
        val seat = saved ?: return
        check(seat.baseUrl == baseUrl && seat.credential == credential) { "Another Seat is saved" }
        saved = null
    }
}

internal class MemoryPendingJoinStore(var saved: PendingJoin? = null) : PendingJoinStore {
    override fun load(): PendingJoin? = saved

    override fun save(pending: PendingJoin) {
        saved = pending
    }

    override fun clear() {
        saved = null
    }
}

/** As a release build: there is no server address, so no join can start. */
internal val NoServerAddress = ServerAddressSource { error("No server address") }

/** As a release build: no operator assigns a Seat. */
internal object NoPreassignedSeat : PreassignedSeatSource {
    override fun read(): OnlineSeat? = null

    override fun discard() = Unit
}

internal val Unreachable = ServiceTransport { _, _, _, _ -> throw IOException("unreachable") }

/** The repository as the app builds it, over the adapters a test chooses. */
internal fun onlineSeatRepository(
    seats: OnlineSeatStore,
    pendingJoins: PendingJoinStore = MemoryPendingJoinStore(),
    transport: ServiceTransport = Unreachable,
    address: ServerAddressSource = NoServerAddress,
    preassigned: PreassignedSeatSource = NoPreassignedSeat,
    matchmaking: MatchmakingStore = object : MatchmakingStore {
        private var record: MatchmakingRecord? = null
        override fun load() = record
        override fun save(record: MatchmakingRecord) {
            this.record = record
        }
    }
) = OnlineSeatRepository(
    seats,
    pendingJoins,
    ClientOnlineGameService(transport),
    address,
    preassigned,
    matchmaking,
    Dispatchers.IO
)

/**
 * The ViewModel of the Online game the saved Seat is in, opened as the game destination opens
 * it: after the repository has read the Seat. A second call over the same store is a relaunch.
 */
internal fun onlineGameViewModel(repository: OnlineSeatRepository): OnlineGameViewModel {
    runBlocking { repository.load() }
    val held = repository.status.value as OnlineSeatStatus.Seat
    return OnlineGameViewModel(held.seat.gameId, repository)
}

internal fun onlineGameViewModel(
    seats: OnlineSeatStore,
    transport: ServiceTransport = HttpsServiceTransport()
) = onlineGameViewModel(onlineSeatRepository(seats, transport = transport))
