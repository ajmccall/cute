package md.alasdair.cute.onlinegame

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.game.Took
import md.alasdair.cute.onlinegame.data.OnlinePlayerRepository

/**
 * Only confirmed snapshots are rendered. An unresolved action is saved before it is sent. The
 * repository gives this Game its Seat, its route to the service and the storage for that action.
 */
@HiltViewModel(assistedFactory = OnlineGameViewModel.Factory::class)
class OnlineGameViewModel @AssistedInject constructor(
    @Assisted gameId: String,
    repository: OnlinePlayerRepository
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(gameId: String): OnlineGameViewModel
    }

    private val online = repository.openGame(gameId)

    private val state = MutableStateFlow(
        online.initialGame?.let { OnlineGameState(game = it.game, seat = it.seat) }
            ?: OnlineGameState()
    )
    val uiState = state.asStateFlow()
    private var generation = 0L
    private var pending: MoveAction? = null
        set(value) {
            field = value
            state.update { it.copy(unconfirmedMove = value?.asMove()) }
        }

    /**
     * The revision a rejected action was first said over: it is said until the game moves on
     * from there (online-game#C38).
     */
    private var rejectedAt: Long? = null

    init {
        pending = online.pendingAction
        if (pending != null) sendPending()
    }

    /**
     * The board is visible and active for as long as this runs: it refreshes on entry, then
     * every two seconds, until the caller's scope cancels it. The screen calls it inside its
     * `repeatOnLifecycle(RESUMED)`. It runs on the caller's dispatcher, whose scheduler also
     * drives the delay, so a test injects both by calling it from a test dispatcher (rule 2.10).
     */
    suspend fun refreshWhileVisible() {
        onForeground()
        while (true) {
            delay(2.seconds)
            refresh()
        }
    }

    private suspend fun onForeground() {
        if (state.value.connection in
            setOf(
                Connection.Removed,
                Connection.Expired,
                Connection.Cancelled,
                Connection.SignedOut
            )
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
            setOf(
                Connection.Removed,
                Connection.Expired,
                Connection.Cancelled,
                Connection.SignedOut
            )
        ) {
            return
        }
        val started = generation
        val reply = online.fetch()
        if (started != generation || pending != null || !online.isCurrent()) return
        when (reply) {
            is ServiceReply.Game -> accept(reply)
            ServiceReply.NoGame -> state.update { it.copy(connection = Connection.Disconnected) }
            is ServiceReply.Error -> when {
                reply.status == 401 && reply.code == "invalidCredential" ->
                    signedOut(started)
                reply.status == 410 &&
                    reply.code in setOf("gameRemoved", "gameExpired", "gameCancelled") ->
                    gone(reply.code, started)
                else -> state.update { it.copy(connection = Connection.Disconnected) }
            }
            ServiceReply.Uncertain -> state.update { it.copy(connection = Connection.Disconnected) }
        }
    }

    private suspend fun gone(code: String, started: Long) {
        if (started != generation) return
        generation++
        val connection = when (code) {
            "gameExpired" -> Connection.Expired
            "gameCancelled" -> Connection.Cancelled
            else -> Connection.Removed
        }
        state.update { it.copy(connection = connection, game = null) }
        online.confirmGone(code)
    }

    private suspend fun signedOut(started: Long) {
        if (started != generation) return
        generation++
        pending = null
        state.update { it.copy(connection = Connection.SignedOut, game = null) }
        online.invalidateSignIn()
    }

    fun move(move: Move) {
        val current = state.value
        val game = current.game ?: return
        if (pending != null ||
            current.connection != Connection.Current ||
            game.state != Snapshot.State.Playing ||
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
        rejected(false)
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

    /**
     * Answers the live automatic decision with this Seat's own choice. The decision's identity is
     * sent with it, so a delayed answer can never answer a later decision.
     */
    fun answerAutomatic(continuePlay: Boolean) {
        val current = state.value
        val game = current.game ?: return
        val decision = game.pendingAutomatic ?: return
        if (pending != null ||
            current.connection != Connection.Current ||
            game.state != Snapshot.State.AwaitingAutomatic ||
            decision.yourAnswer != null
        ) {
            return
        }
        pending = MoveAction(
            actionId = UUID.randomUUID().toString(),
            expectedRevision = game.revision,
            kind = "answerAutomatic",
            decisionId = decision.decisionId,
            answer = if (continuePlay) "continue" else "stop"
        )
        rejected(false)
        generation++
        sendPending()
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
        rejected(false)
        generation++
        sendPending()
    }

    fun retry() {
        if (pending != null) {
            sendPending()
        } else {
            viewModelScope.launch {
                state.update { it.copy(connection = Connection.Checking) }
                refresh()
            }
        }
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
                if (!online.isCurrent()) return@launch
                when (reply) {
                    is ServiceReply.Game -> {
                        if (reply.game.id != online.gameId) {
                            state.update { it.copy(connection = Connection.Disconnected) }
                        } else {
                            online.savePendingAction(null)
                            pending = null
                            accept(reply)
                        }
                    }
                    ServiceReply.NoGame -> state.update {
                        it.copy(connection = Connection.Disconnected)
                    }
                    is ServiceReply.Error -> {
                        when {
                            reply.status == 401 && reply.code == "invalidCredential" ->
                                signedOut(generation)
                            reply.status == 410 &&
                                reply.code in setOf(
                                    "gameRemoved",
                                    "gameExpired",
                                    "gameCancelled"
                                ) ->
                                gone(reply.code, generation)
                            reply.code == "staleRevision" ||
                                reply.code == "actionNotAllowed" ||
                                reply.code == "actionIdReused" -> {
                                online.savePendingAction(null)
                                pending = null
                                // Said over the position as it was, while the game is checked.
                                rejected(true)
                                state.update { it.copy(connection = Connection.Checking) }
                                refresh()
                            }
                            else -> state.update {
                                it.copy(connection = Connection.Disconnected)
                            }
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

    private fun rejected(rejected: Boolean) {
        rejectedAt = null
        state.update { it.copy(actionRejected = rejected) }
    }

    private fun accept(reply: ServiceReply.Game) {
        if (!online.isCurrent()) return
        if (reply.game.id != online.gameId) {
            state.update { it.copy(connection = Connection.Disconnected) }
            return
        }
        if (state.value.actionRejected) {
            val at = rejectedAt
            when {
                at == null -> rejectedAt = reply.game.revision
                reply.game.revision > at -> rejected(false)
            }
        }
        state.update { old ->
            if (old.game != null && reply.game.revision < old.game.revision) {
                old.copy(connection = Connection.Disconnected)
            } else {
                old.copy(
                    game = reply.game,
                    seat = reply.seat,
                    connection = Connection.Current,
                    took = tookAfter(old, reply.game)
                )
            }
        }
    }

    /**
     * Who took the last double once [game] replaces what [old] showed: a take this phone saw
     * happen, from an offer to the same position at twice the stake, kept until the position
     * changes.
     */
    private fun tookAfter(old: OnlineGameState, game: Snapshot): Took? {
        val previous = old.game ?: return null
        val taker = game.nextDoubler
        if (game.state != Snapshot.State.Playing || game.position != previous.position) {
            return null
        }
        return if (previous.state == Snapshot.State.AwaitingDouble &&
            taker != null &&
            game.stake == previous.stake * 2
        ) {
            Took(taker, game.stake)
        } else {
            old.took?.takeIf { it.stake == game.stake }
        }
    }
}

data class OnlineGameState(
    val game: Snapshot? = null,
    val seat: Side? = null,
    val connection: Connection = Connection.Checking,
    val actionRejected: Boolean = false,
    /**
     * The move this phone sent that the service hasn't confirmed: marked on the board as not
     * confirmed, never shown as played (online-game#C38).
     */
    val unconfirmedMove: Move? = null,
    /**
     * Who took the last double and at what stake, from the take this phone saw until the next
     * move (online-game#C10). Not saved: a phone that didn't see the take doesn't show it.
     */
    val took: Took? = null
) {
    /** Whether there is a board to show: a confirmed position and this phone's Seat. */
    val hasBoard: Boolean get() = game?.position != null && seat != null
}

enum class Connection {
    Checking,
    Current,
    ActionPending,
    Disconnected,
    Removed,
    Expired,
    Cancelled,
    SignedOut
}

/** The move this action sends, or null for any other action. */
private fun MoveAction.asMove(): Move? =
    if (kind == "move") Move(Square.of(from), Square.of(to)) else null
