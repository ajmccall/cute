package md.alasdair.cute.onlinegame.data

import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import md.alasdair.cute.localgame.data.IoDispatcher
import md.alasdair.cute.onlinegame.CancelReply
import md.alasdair.cute.onlinegame.MatchmakingJoin
import md.alasdair.cute.onlinegame.MatchmakingRecord
import md.alasdair.cute.onlinegame.MatchmakingStore
import md.alasdair.cute.onlinegame.MoveAction
import md.alasdair.cute.onlinegame.OnlineSeat
import md.alasdair.cute.onlinegame.OnlineSeatStore
import md.alasdair.cute.onlinegame.PendingJoin
import md.alasdair.cute.onlinegame.PendingJoinStore
import md.alasdair.cute.onlinegame.ServiceReply

/** Where a new join is sent. */
fun interface ServerAddressSource {
    /** The online game service's address. Throws when this build has none or it can't be read. */
    fun read(): String
}

/** A Seat an operator assigned to this phone outside the app. Only a debug build has one. */
interface PreassignedSeatSource {
    /** The Seat waiting to be imported, or null. Throws when its input can't be read. */
    fun read(): OnlineSeat?

    /** Removes the input, once the Seat is saved. */
    fun discard()
}

/** What this phone holds online. */
sealed interface OnlineSeatStatus {
    /** Reading what is saved, or changing it. */
    data object Checking : OnlineSeatStatus

    data object NoSeat : OnlineSeatStatus

    data object CancellationConfirmed : OnlineSeatStatus
    data object WaitingExpired : OnlineSeatStatus
    data object SeatRemoved : OnlineSeatStatus

    data class PendingJoin(val step: JoinStep) : OnlineSeatStatus

    data class PendingCancellation(val step: JoinStep) : OnlineSeatStatus

    /** The service refused the Invite. The Pending join is gone. */
    data object InviteRefused : OnlineSeatStatus

    /** The service said the joined Game was removed. The Pending join is kept until Join game. */
    data object GameRemoved : OnlineSeatStatus
    data object JoinExpired : OnlineSeatStatus

    /** [joinReply] is the service's answer to the join, until the Online game takes it. */
    data class Seat(val seat: OnlineSeat, val joinReply: ServiceReply.Game? = null) :
        OnlineSeatStatus

    /** A record couldn't be read, or a change to one couldn't be saved. Nothing is assumed. */
    data object CannotRead : OnlineSeatStatus
}

enum class JoinStep {
    /** Saved before the app last opened, and not sent again since: the player resumes it. */
    Waiting,

    /** Sent, and the answer is awaited. */
    Checking,

    /** Sent without an answer that settles it. It is kept, and resuming sends it again. */
    NoAnswer,

    /** It couldn't be saved, so there is none and nothing was sent. */
    NotSaved
}

/**
 * The one owner of this phone's Seat and Pending join.
 *
 * Each step runs for its caller and ends with it. What a step saves, [status] holds: the status
 * is set where the write is made, so a caller that leaves as the write happens loses neither. A
 * caller that leaves earlier can leave a status that still says checking, so only a held Seat
 * can be shown without reading again.
 */
@Singleton
class OnlineSeatRepository @Inject constructor(
    private val seats: OnlineSeatStore,
    private val pendingJoins: PendingJoinStore,
    private val service: OnlineGameService,
    private val address: ServerAddressSource,
    private val preassigned: PreassignedSeatSource,
    private val matchmaking: MatchmakingStore,
    @IoDispatcher private val dispatcher: CoroutineDispatcher
) {
    private val operations = Mutex()
    private val state = MutableStateFlow<OnlineSeatStatus>(OnlineSeatStatus.Checking)
    val status: StateFlow<OnlineSeatStatus> = state.asStateFlow()

    /** Reads what is saved. A Pending join waits for [resume]: reading never sends it. */
    suspend fun load() = operations.withLock { read(sendPendingJoin = false) }

    /** Reads what is saved, and sends a Pending join again: the same request as before. */
    suspend fun resume() = operations.withLock { read(sendPendingJoin = true) }

    private suspend fun read(sendPendingJoin: Boolean) {
        state.value = OnlineSeatStatus.Checking
        attempt {
            val seatWithCancellation =
                withContext(dispatcher) {
                    seats.load()?.takeIf {
                        it.cancelId !=
                            null
                    }
                }
            if (seatWithCancellation != null) {
                if (sendPendingJoin) {
                    sendCancellation(seatWithCancellation)
                } else {
                    state.value = OnlineSeatStatus.PendingCancellation(JoinStep.Waiting)
                }
                return@attempt
            }
            val match = withContext(dispatcher) { matchmaking.load()?.pending }
            if (match != null) {
                if (sendPendingJoin) {
                    sendMatchmaking(match)
                } else {
                    state.value = OnlineSeatStatus.PendingJoin(JoinStep.Waiting)
                }
                return@attempt
            }
            val pending = withContext(dispatcher) {
                pendingJoins.load().also { if (it == null) state.value = readSeat() }
            }
            if (pending == null) return@attempt
            if (sendPendingJoin) {
                send(pending)
            } else {
                state.value = OnlineSeatStatus.PendingJoin(JoinStep.Waiting)
            }
        }
    }

    private fun readSeat(): OnlineSeatStatus {
        val seat = seats.load() ?: importPreassigned()
        return if (seat == null) OnlineSeatStatus.NoSeat else OnlineSeatStatus.Seat(seat)
    }

    /** Saves an operator's preassigned Seat before removing its input. */
    private fun importPreassigned(): OnlineSeat? = preassigned.read()?.also {
        seats.save(it)
        preassigned.discard()
    }

    /** Starts a matchmaking join only after the identity and exact request are durable. */
    suspend fun matchmake() = operations.withLock {
        if (state.value is OnlineSeatStatus.PendingJoin ||
            state.value is OnlineSeatStatus.PendingCancellation ||
            state.value is OnlineSeatStatus.Seat
        ) {
            return@withLock
        }
        state.value = OnlineSeatStatus.PendingJoin(JoinStep.Checking)
        val pending = try {
            withContext(dispatcher) {
                check(seats.load() == null && pendingJoins.load() == null)
                val record = matchmaking.load()
                check(record?.pending == null)
                val installation = record?.installation ?: newCredential()
                MatchmakingJoin(
                    address.read(),
                    installation,
                    UUID.randomUUID().toString(),
                    newCredential()
                )
                    .also { matchmaking.save(MatchmakingRecord(installation, it)) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state.value = OnlineSeatStatus.PendingJoin(JoinStep.NotSaved)
            return@withLock
        }
        attempt { sendMatchmaking(pending) }
    }

    private suspend fun sendMatchmaking(pending: MatchmakingJoin) {
        state.value = OnlineSeatStatus.PendingJoin(JoinStep.Checking)
        when (val result = withContext(dispatcher) { service.matchmake(pending) }) {
            is JoinResult.Joined -> withContext(dispatcher) {
                check(
                    result.seat.baseUrl == pending.baseUrl &&
                        result.seat.credential == pending.credential
                )
                check(result.reply.game.id == result.seat.gameId)
                val existing = seats.load()
                check(existing == null || existing == result.seat)
                seats.save(result.seat)
                matchmaking.save(MatchmakingRecord(pending.installation, null))
                state.value = OnlineSeatStatus.Seat(result.seat, result.reply)
            }
            JoinResult.Removed -> state.value = OnlineSeatStatus.GameRemoved
            JoinResult.Expired -> state.value = OnlineSeatStatus.JoinExpired
            else -> state.value = OnlineSeatStatus.PendingJoin(JoinStep.NoAnswer)
        }
    }

    /** Persist the exact cancellation with the seat before sending it. */
    suspend fun cancelWaiting() = operations.withLock {
        state.value = OnlineSeatStatus.Checking
        attempt {
            val seat = withContext(dispatcher) {
                val saved = checkNotNull(seats.load())
                check(saved.pending == null)
                if (saved.cancelId !=
                    null
                ) {
                    saved
                } else {
                    saved.copy(cancelId = UUID.randomUUID().toString())
                        .also(seats::save)
                }
            }
            sendCancellation(seat)
        }
    }

    private suspend fun sendCancellation(seat: OnlineSeat) {
        state.value = OnlineSeatStatus.PendingCancellation(JoinStep.Checking)
        when (
            val result =
                withContext(dispatcher) { service.cancelWaiting(seat, checkNotNull(seat.cancelId)) }
        ) {
            CancelReply.Cancelled -> {
                confirmAssociation(seat)
                withContext(dispatcher) {
                    seats.clearRemoved(seat.baseUrl, seat.credential)
                    state.value = OnlineSeatStatus.CancellationConfirmed
                }
            }
            is CancelReply.Other -> {
                val reply = result.reply
                if (reply is ServiceReply.Error &&
                    reply.status == 410 &&
                    reply.code in setOf("gameExpired", "gameCancelled", "gameRemoved")
                ) {
                    confirmAssociation(seat)
                    withContext(dispatcher) {
                        seats.clearRemoved(seat.baseUrl, seat.credential)
                        state.value = when (reply.code) {
                            "gameExpired" -> OnlineSeatStatus.WaitingExpired
                            "gameCancelled" -> OnlineSeatStatus.CancellationConfirmed
                            else -> OnlineSeatStatus.SeatRemoved
                        }
                    }
                } else if (reply is ServiceReply.Game &&
                    reply.game.id == seat.gameId &&
                    reply.seat in listOf("white", "black") &&
                    reply.game.state in listOf("playing", "awaitingDouble", "finished")
                ) {
                    withContext(dispatcher) {
                        val cleared = seat.copy(cancelId = null)
                        seats.save(cleared)
                        state.value = OnlineSeatStatus.Seat(cleared, reply)
                    }
                } else {
                    state.value = OnlineSeatStatus.PendingCancellation(JoinStep.NoAnswer)
                }
            }
        }
    }

    private suspend fun confirmAssociation(seat: OnlineSeat): ServiceReply {
        val installation = withContext(dispatcher) {
            val record = matchmaking.load()
            check(record?.pending == null)
            record?.installation ?: newCredential().also {
                matchmaking.save(MatchmakingRecord(it, null))
            }
        }
        return withContext(dispatcher) { service.associate(seat, installation) }.also { reply ->
            when (reply) {
                is ServiceReply.Game -> check(
                    reply.game.id == seat.gameId && reply.seat in listOf("white", "black")
                )
                is ServiceReply.Error -> check(
                    reply.status == 410 &&
                        reply.code in setOf("gameRemoved", "gameExpired", "gameCancelled")
                )
                else -> error("Association is unresolved")
            }
        }
    }

    /** Starts a new join with [invite]: saved as a Pending join first, then sent. */
    suspend fun join(invite: String) = operations.withLock {
        state.value = OnlineSeatStatus.PendingJoin(JoinStep.Checking)
        val pending = try {
            withContext(dispatcher) {
                check(
                    seats.load() == null &&
                        pendingJoins.load() == null &&
                        matchmaking.load()?.pending == null
                )
                PendingJoin(address.read(), invite.trim(), newCredential()).also(pendingJoins::save)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state.value = OnlineSeatStatus.PendingJoin(JoinStep.NotSaved)
            return@withLock
        }
        attempt { send(pending) }
    }

    private suspend fun send(pending: PendingJoin) {
        state.value = OnlineSeatStatus.PendingJoin(JoinStep.Checking)
        when (val result = withContext(dispatcher) { service.join(pending) }) {
            is JoinResult.Joined -> withContext(dispatcher) {
                seats.save(result.seat)
                pendingJoins.clear()
                state.value = OnlineSeatStatus.Seat(result.seat, result.reply)
            }
            JoinResult.Refused -> withContext(dispatcher) {
                pendingJoins.clear()
                state.value = OnlineSeatStatus.InviteRefused
            }
            JoinResult.Removed -> state.value = OnlineSeatStatus.GameRemoved
            JoinResult.Expired -> state.value = OnlineSeatStatus.JoinExpired
            JoinResult.NoAnswer -> state.value = OnlineSeatStatus.PendingJoin(JoinStep.NoAnswer)
        }
    }

    /**
     * The player selected Join game after the service said the joined Game was removed:
     * discards that Game's Pending join, and its Seat if one was saved.
     */
    suspend fun discardRemovedJoin() = operations.withLock {
        state.value = OnlineSeatStatus.Checking
        attempt {
            val (match, pending, saved) = withContext(dispatcher) {
                Triple(matchmaking.load(), pendingJoins.load(), seats.load())
            }
            if (match?.pending == null && saved != null) {
                val legacy = checkNotNull(pending)
                check(saved.baseUrl == legacy.baseUrl && saved.credential == legacy.credential)
                val reply = confirmAssociation(saved)
                check(
                    reply is ServiceReply.Error ||
                        (reply is ServiceReply.Game && reply.game.state == "finished")
                )
            }
            withContext(dispatcher) {
                if (match?.pending != null) {
                    seats.clearRemoved(match.pending.baseUrl, match.pending.credential)
                    matchmaking.save(MatchmakingRecord(match.installation, null))
                } else {
                    val legacy = checkNotNull(pending)
                    seats.clearRemoved(legacy.baseUrl, legacy.credential)
                    pendingJoins.clear()
                }
                state.value = OnlineSeatStatus.NoSeat
            }
        }
    }

    /**
     * The player selected Join game on the board of a Game the service said was removed:
     * discards [seat], and its pending action with it.
     */
    suspend fun removeSeat(seat: OnlineSeat) = operations.withLock {
        state.value = OnlineSeatStatus.Checking
        attempt {
            val saved = withContext(dispatcher) {
                val saved = checkNotNull(seats.load())
                check(
                    saved.baseUrl == seat.baseUrl &&
                        saved.gameId == seat.gameId &&
                        saved.credential == seat.credential
                )
                val record = matchmaking.load()
                check(record?.pending == null)
                val installation = record?.installation ?: newCredential().also {
                    matchmaking.save(MatchmakingRecord(it, null))
                }
                saved to installation
            }
            when (
                val reply = withContext(dispatcher) {
                    service.associate(saved.first, saved.second)
                }
            ) {
                is ServiceReply.Error -> {
                    check(
                        reply.status == 410 &&
                            reply.code in setOf("gameRemoved", "gameExpired", "gameCancelled")
                    )
                    withContext(dispatcher) {
                        seats.clearRemoved(saved.first.baseUrl, saved.first.credential)
                        state.value = OnlineSeatStatus.NoSeat
                    }
                }
                is ServiceReply.Game -> {
                    check(
                        reply.game.id == saved.first.gameId &&
                            reply.seat in listOf("white", "black")
                    )
                    if (reply.game.state == "finished") {
                        withContext(dispatcher) {
                            seats.clearRemoved(saved.first.baseUrl, saved.first.credential)
                            state.value = OnlineSeatStatus.NoSeat
                        }
                    } else {
                        state.value = OnlineSeatStatus.Seat(saved.first, reply)
                    }
                }
                else -> error("Association is unresolved")
            }
        }
    }

    /**
     * Opens the Online game this phone's Seat is in, for the game's ViewModel. The join reply is
     * handed over once.
     */
    fun openGame(gameId: String): OnlineGameSession {
        val held = state.value as? OnlineSeatStatus.Seat
        check(held != null && held.seat.gameId == gameId) { "No Seat in this Online game" }
        if (held.joinReply != null) state.compareAndSet(held, held.copy(joinReply = null))
        return OnlineGameSession(held.seat, held.joinReply?.takeIf { it.game.id == gameId })
    }

    /** One Online game as this phone's Seat reaches it. */
    inner class OnlineGameSession internal constructor(
        /** The Seat, with the action that was unresolved when the game was opened. */
        val seat: OnlineSeat,
        /** The service's answer to the join that won the Seat, if this is its first opening. */
        val joinReply: ServiceReply.Game?
    ) {
        suspend fun fetch(): ServiceReply = withContext(dispatcher) { service.game(seat) }

        suspend fun send(action: MoveAction): ServiceReply =
            withContext(dispatcher) { service.act(seat, action) }

        /** Returns only after [action], or its absence, is saved with the Seat. */
        suspend fun savePendingAction(action: MoveAction?) = operations.withLock {
            val saved = seat.copy(pending = action)
            withContext(dispatcher) {
                seats.save(saved)
                state.update { held ->
                    if (held is OnlineSeatStatus.Seat && held.isSeat(saved)) {
                        held.copy(seat = saved)
                    } else {
                        held
                    }
                }
            }
        }

        /** Whether this holds [other], whatever action each has pending. */
        private fun OnlineSeatStatus.Seat.isSeat(other: OnlineSeat) =
            seat.copy(pending = other.pending) == other
    }

    private fun newCredential(): String {
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    /** A step that fails leaves what is saved as it was, and says it can't be read. */
    private suspend fun attempt(step: suspend () -> Unit) {
        try {
            step()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state.value = OnlineSeatStatus.CannotRead
        }
    }
}
