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
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.game.Took
import md.alasdair.cute.onlinegame.data.OnlinePlayerRepository

/**
 * The game is always the last confirmed snapshot. An unresolved action is saved before it is
 * sent. The repository gives this Game its Seat, its route to the service and the storage for
 * that action.
 */
@HiltViewModel(assistedFactory = OnlineGameViewModel.Factory::class)
class OnlineGameViewModel @AssistedInject constructor(
    @Assisted matchId: String,
    repository: OnlinePlayerRepository
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(matchId: String): OnlineGameViewModel
    }

    private val online = repository.openGame(matchId)

    private val state = MutableStateFlow(
        online.initialGame?.let {
            OnlineGameState(game = it.game, seat = it.seat, took = online.tookIn(it.game))
        } ?: OnlineGameState()
    )
    val uiState = state.asStateFlow()
    private var generation = 0L
    private var refreshSequence = 0L

    /** The unresolved action, which the screen shows as unconfirmed for as long as there is one. */
    private var pending: OnlineAction?
        get() = state.value.unconfirmedAction
        set(value) = state.update { it.copy(unconfirmedAction = value) }

    /**
     * The revision a rejected action was first said over: it is said until the game moves on
     * from there (online-game#C38).
     */
    private var rejectedAt: Long? = null

    init {
        pending = online.pendingAction
        if (pending != null) sendPending()
    }

    private fun canSubmit(game: Snapshot): Boolean = pending == null &&
        state.value.connection == Connection.Current &&
        state.value.game == game

    /**
     * The board is visible and active for as long as this runs: it refreshes on entry, then
     * every two seconds, until the caller's scope cancels it. The screen calls it inside its
     * `repeatOnLifecycle(RESUMED)`. It runs on the caller's dispatcher, whose scheduler also
     * drives the delay, so a test injects both by calling it from a test dispatcher (rule 2.10).
     */
    suspend fun refreshWhileVisible() {
        onForeground()
        while (state.value.game?.state != Snapshot.State.MatchOver ||
            state.value.connection != Connection.Current
        ) {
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
        val refresh = ++refreshSequence
        val reply = online.fetch()
        if (started != generation ||
            refresh != refreshSequence ||
            pending != null ||
            !online.isCurrent()
        ) {
            return
        }
        when (reply) {
            is ServiceReply.Game -> accept(reply, fromLookup = true)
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

    /**
     * Sends [move], or does nothing when it can't be made now. Returns whether it was accepted,
     * which is before it is saved or sent.
     */
    fun move(move: Move): Boolean {
        val current = state.value
        val game = current.game ?: return false
        if (!canSubmit(game) ||
            game.state != Snapshot.State.Playing ||
            game.position?.sideToMove != current.seat ||
            move !in game.legalMoves
        ) {
            return false
        }
        submit(
            OnlineAction(
                UUID.randomUUID().toString(),
                game.revision,
                move.from.name,
                move.to.name,
                move.promotion?.name?.lowercase(),
                gameId = game.id
            )
        )
        return true
    }

    /** Offers a draw once this turn, without confirmation and without moving a piece. */
    fun offerDraw() {
        val current = state.value
        val game = current.game ?: return
        if (!canSubmit(game) ||
            game.state != Snapshot.State.Playing ||
            game.position?.sideToMove != current.seat ||
            !game.offerDrawAvailable
        ) {
            return
        }
        submitAction("offerDraw", game)
    }

    fun acceptDraw() = answerDraw("acceptDraw")

    fun declineDraw() = answerDraw("declineDraw")

    private fun answerDraw(kind: String) {
        val current = state.value
        val game = current.game ?: return
        val offer = current.seat?.let(game::drawOfferTo) ?: return
        if (!canSubmit(game) || game.state != Snapshot.State.Playing) return
        submitAction(kind, game, offer.offerId)
    }

    fun offerDouble() {
        val current = state.value
        val game = current.game ?: return
        val seat = current.seat ?: return
        if (!canSubmit(game) || !game.mayDouble(seat)) return
        submitAction("offerDouble", game)
    }

    /** Resigns the game, on either player's turn: it belongs to the game, not to a position. */
    fun resign() {
        val game = state.value.game ?: return
        if (!canSubmit(game) || game.state != Snapshot.State.Playing) return
        submitAction("resign", game)
    }

    /**
     * Answers the live automatic decision with this Seat's own choice. The decision's identity is
     * sent with it, so a delayed answer can never answer a later decision.
     */
    fun answerAutomatic(continuePlay: Boolean) {
        val current = state.value
        val game = current.game ?: return
        val decision = game.pendingAutomatic ?: return
        if (!canSubmit(game) ||
            game.state != Snapshot.State.AwaitingAutomatic ||
            decision.yourAnswer != null
        ) {
            return
        }
        submit(
            OnlineAction(
                actionId = UUID.randomUUID().toString(),
                expectedRevision = game.revision,
                kind = "answerAutomatic",
                decisionId = decision.decisionId,
                answer = if (continuePlay) "continue" else "stop",
                gameId = game.id
            )
        )
    }

    fun answerDouble(take: Boolean) {
        val current = state.value
        val game = current.game ?: return
        if (!canSubmit(game) ||
            game.state != Snapshot.State.AwaitingDouble ||
            game.pendingDouble?.responder != current.seat
        ) {
            return
        }
        submitAction(if (take) "take" else "decline", game)
    }

    fun nextGame() {
        val current = state.value
        val game = current.game ?: return
        val seat = current.seat ?: return
        if (!canSubmit(game) ||
            game.state != Snapshot.State.BetweenGames ||
            game.match.ready?.of(seat) != false
        ) {
            return
        }
        submitAction("nextGame", game)
    }

    fun leaveMatch() {
        val current = state.value
        val game = current.game ?: return
        if (!canSubmit(game) ||
            !game.canLeaveMatch
        ) {
            return
        }
        submitAction("leaveMatch", game)
    }

    private fun submitAction(kind: String, game: Snapshot, offerId: String? = null) = submit(
        OnlineAction(
            UUID.randomUUID().toString(),
            game.revision,
            kind = kind,
            gameId = game.id,
            offerId = offerId
        )
    )

    private fun submit(action: OnlineAction) {
        pending = action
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
                        online.savePendingAction(null)
                        pending = null
                        if (reply.game.match.id == online.matchId) {
                            accept(reply, fromLookup = false)
                        } else {
                            // The saved request can belong to a match this Player has since left.
                            state.update { it.copy(connection = Connection.Checking) }
                            refresh()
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
                                if (state.value.game?.id == action.gameId) {
                                    gone(reply.code, generation)
                                } else {
                                    online.savePendingAction(null)
                                    pending = null
                                    refresh()
                                }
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

    private suspend fun accept(reply: ServiceReply.Game, fromLookup: Boolean) {
        if (!online.publish(reply, fromLookup)) {
            if (state.value.connection != Connection.Current) {
                state.update { it.copy(connection = Connection.Disconnected) }
            }
            return
        }
        if (reply.game.match.id == online.matchId) {
            if (state.value.actionRejected) {
                val at = rejectedAt
                when {
                    // It came too late, so the loss on time says it (online-game#C69).
                    reply.game.result?.reason == EndReason.OutOfTime -> rejected(false)
                    at == null -> rejectedAt = reply.game.revision
                    reply.game.revision > at -> rejected(false)
                }
            }
            state.update {
                it.copy(
                    game = reply.game,
                    seat = reply.seat,
                    connection = Connection.Current,
                    took = tookAfter(it, reply.game)
                )
            }
            online.rememberTook(reply.game, state.value.took)
        }
    }

    /**
     * Who took the last double once [game] replaces what [old] showed: a take this phone saw
     * happen, from an offer to the same position at twice the stake, kept until the position
     * changes or a draw offer opens (online-game#C10).
     */
    private fun tookAfter(old: OnlineGameState, game: Snapshot): Took? {
        val previous = old.game ?: return null
        val taker = game.nextDoubler
        if (game.state != Snapshot.State.Playing ||
            game.position != previous.position ||
            game.pendingDraw != null
        ) {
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
     * The action this phone sent that the service hasn't confirmed, also while disconnected
     * (online-game#C38). [game] stays the last confirmed one.
     */
    val unconfirmedAction: OnlineAction? = null,
    /**
     * Who took the last double and at what stake, from the take this phone saw until the next
     * move or draw offer, through Home and back (online-game#C10). Not saved: a phone that
     * didn't see the take, or was relaunched since, doesn't show it.
     */
    val took: Took? = null
) {
    /** Whether there is a board to show: a confirmed position and this phone's Seat. */
    val hasBoard: Boolean get() = game?.position != null && seat != null

    val actionUnconfirmed: Boolean get() = unconfirmedAction != null

    /** The move, when that action is one, marked on the board as not confirmed. */
    val unconfirmedMove: Move? get() = unconfirmedAction?.asMove()

    /** Whether that action is this phone's own double. */
    val doubleUnconfirmed: Boolean get() = unconfirmedAction?.kind == "offerDouble"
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
private fun OnlineAction.asMove(): Move? = if (kind == "move") {
    Move(
        Square.of(from),
        Square.of(to),
        promotion?.let(OnlineReply::promotion)
    )
} else {
    null
}
