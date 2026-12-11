package md.alasdair.cute.onlinegame

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Side
import md.alasdair.cute.onlinegame.data.OnlineSeatRepository

/**
 * Only confirmed snapshots are rendered. An unresolved action is saved before it is sent. The
 * repository gives this Game its Seat, its route to the service and the storage for that action.
 */
@HiltViewModel(assistedFactory = OnlineGameViewModel.Factory::class)
class OnlineGameViewModel @AssistedInject constructor(
    @Assisted gameId: String,
    repository: OnlineSeatRepository
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(gameId: String): OnlineGameViewModel
    }

    private val online = repository.openGame(gameId)
    private val seat = online.seat

    private val state = MutableStateFlow(
        online.joinReply
            ?.takeIf { it.game.id == seat.gameId }
            ?.let { OnlineGameState(game = it.game, seat = it.seat) }
            ?: OnlineGameState()
    )
    val uiState = state.asStateFlow()
    private var generation = 0L
    private var pending: MoveAction? = seat.pending

    init {
        if (pending != null) sendPending()
    }

    /**
     * The board is visible and active for as long as this runs: it refreshes on entry, then
     * every [interval], until the caller's scope cancels it. The screen calls it inside its
     * `repeatOnLifecycle(RESUMED)`.
     */
    suspend fun refreshWhileVisible(
        dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
        interval: Duration = 2.seconds
    ) = withContext(dispatcher) {
        onForeground()
        while (true) {
            delay(interval)
            refresh()
        }
    }

    private suspend fun onForeground() {
        if (state.value.connection in
            setOf(Connection.Removed, Connection.Expired, Connection.Cancelled)
        ) {
            return
        }
        if (pending != null) {
            sendPending()
        } else {
            state.update { it.copy(connection = Connection.Checking) }
            refresh()
        }
    }

    suspend fun refresh() {
        if (pending != null ||
            state.value.connection in
            setOf(Connection.Removed, Connection.Expired, Connection.Cancelled)
        ) {
            return
        }
        val started = generation
        val reply = online.fetch()
        if (started != generation || pending != null) return
        when (reply) {
            is ServiceReply.Game -> accept(reply)
            is ServiceReply.Error -> if (reply.status == 410 &&
                reply.code in setOf("gameRemoved", "gameExpired", "gameCancelled")
            ) {
                generation++
                val connection = when (reply.code) {
                    "gameExpired" -> Connection.Expired
                    "gameCancelled" -> Connection.Cancelled
                    else -> Connection.Removed
                }
                state.update { it.copy(connection = connection, game = null) }
            } else {
                state.update { it.copy(connection = Connection.Disconnected) }
            }
            ServiceReply.Uncertain -> state.update { it.copy(connection = Connection.Disconnected) }
        }
    }

    fun move(move: Move) {
        val current = state.value
        val game = current.game ?: return
        if (pending != null ||
            current.connection != Connection.Current ||
            move !in game.legalMoves
        ) {
            return
        }
        pending =
            MoveAction(
                UUID.randomUUID().toString(),
                game.revision,
                move.from.name,
                move.to.name,
                move.promotion?.name?.lowercase()
            )
        state.update { it.copy(actionRejected = false) }
        generation++
        sendPending()
    }

    fun offerDouble() {
        val current = state.value
        val game = current.game ?: return
        val side = current.seat ?: return
        val position = game.position ?: return
        if (pending != null ||
            current.connection != Connection.Current ||
            game.state != Snapshot.State.Playing ||
            game.atMaximumStake ||
            (game.nextDoubler != null && game.nextDoubler != side) ||
            position.sideToMove != side
        ) {
            return
        }
        submitAction("offerDouble", game.revision)
    }

    fun resign() {
        val current = state.value
        val game = current.game ?: return
        val position = game.position ?: return
        if (pending != null ||
            current.connection != Connection.Current ||
            game.state != Snapshot.State.Playing ||
            position.sideToMove != current.seat
        ) {
            return
        }
        submitAction("resign", game.revision)
    }

    fun answerDouble(take: Boolean) {
        val current = state.value
        val game = current.game ?: return
        if (pending != null ||
            current.connection != Connection.Current ||
            game.state != Snapshot.State.AwaitingDouble ||
            game.pendingDouble?.responder != current.seat
        ) {
            return
        }
        submitAction(if (take) "take" else "decline", game.revision)
    }

    private fun submitAction(kind: String, revision: Long) {
        pending = MoveAction(UUID.randomUUID().toString(), revision, kind = kind)
        state.update { it.copy(actionRejected = false) }
        generation++
        sendPending()
    }

    fun retry() {
        if (pending != null) sendPending() else viewModelScope.launch { refresh() }
    }

    private fun sendPending() {
        val action = pending ?: return
        if (state.value.connection == Connection.ActionPending) return
        state.update { it.copy(connection = Connection.ActionPending) }
        viewModelScope.launch {
            try {
                // Re-save even on Retry: a previous commit or its acknowledgement can have failed.
                online.savePendingAction(action)
                val reply = online.send(action)
                when (reply) {
                    is ServiceReply.Game -> {
                        if (reply.game.id != seat.gameId) {
                            state.update { it.copy(connection = Connection.Disconnected) }
                        } else {
                            online.savePendingAction(null)
                            pending = null
                            accept(reply)
                        }
                    }
                    is ServiceReply.Error -> {
                        if (reply.status == 410 &&
                            reply.code in setOf("gameRemoved", "gameExpired", "gameCancelled")
                        ) {
                            generation++
                            val connection = when (reply.code) {
                                "gameExpired" -> Connection.Expired
                                "gameCancelled" -> Connection.Cancelled
                                else -> Connection.Removed
                            }
                            state.update { it.copy(connection = connection, game = null) }
                        } else if (reply.code == "staleRevision" ||
                            reply.code == "actionNotAllowed"
                        ) {
                            online.savePendingAction(null)
                            pending = null
                            state.update {
                                it.copy(connection = Connection.Disconnected, actionRejected = true)
                            }
                            refresh()
                        } else {
                            state.update { it.copy(connection = Connection.Disconnected) }
                        }
                    }
                    ServiceReply.Uncertain -> state.update {
                        it.copy(connection = Connection.Disconnected)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.update { it.copy(connection = Connection.Disconnected) }
            }
        }
    }

    private fun accept(reply: ServiceReply.Game) {
        if (reply.game.id != seat.gameId) {
            state.update { it.copy(connection = Connection.Disconnected) }
            return
        }
        state.update { old ->
            if (old.game != null && reply.game.revision < old.game.revision) {
                old.copy(connection = Connection.Disconnected)
            } else {
                old.copy(game = reply.game, seat = reply.seat, connection = Connection.Current)
            }
        }
    }
}

data class OnlineGameState(
    val game: Snapshot? = null,
    val seat: Side? = null,
    val connection: Connection = Connection.Checking,
    val actionRejected: Boolean = false
)

enum class Connection {
    Checking,
    Current,
    ActionPending,
    Disconnected,
    Removed,
    Expired,
    Cancelled
}
