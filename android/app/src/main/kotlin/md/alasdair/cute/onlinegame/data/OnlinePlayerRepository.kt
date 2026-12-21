package md.alasdair.cute.onlinegame.data

import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import md.alasdair.cute.chess.Side
import md.alasdair.cute.game.Took
import md.alasdair.cute.localgame.data.IoDispatcher
import md.alasdair.cute.onlinegame.CancelReply
import md.alasdair.cute.onlinegame.NameReply
import md.alasdair.cute.onlinegame.OnlineAction
import md.alasdair.cute.onlinegame.OnlineTarget
import md.alasdair.cute.onlinegame.PendingActionStore
import md.alasdair.cute.onlinegame.PendingRequest
import md.alasdair.cute.onlinegame.PendingRequestKind
import md.alasdair.cute.onlinegame.PendingRequestStore
import md.alasdair.cute.onlinegame.PlayerSignIn
import md.alasdair.cute.onlinegame.PlayerSignInStore
import md.alasdair.cute.onlinegame.SavedPendingAction
import md.alasdair.cute.onlinegame.ServiceReply
import md.alasdair.cute.onlinegame.SessionReply
import md.alasdair.cute.onlinegame.Snapshot

/** How far a saved join or cancellation has got. */
enum class PendingStep {
    /** Saved before the app last opened, waiting for Resume or Retry to resolve it. */
    Waiting,

    /** Sent, and its answer is awaited. */
    Checking,

    /** Sent without an answer that settles it; kept for an identical retry. */
    NoAnswer,

    /** It could not be saved securely, so nothing was sent. */
    NotSaved
}

/** The Player's game as the last confirmed lookup or join saw it. */
sealed interface SignedInGame {
    data object Checking : SignedInGame
    data object None : SignedInGame
    data class Active(val snapshot: Snapshot, val seat: Side) : SignedInGame
    data object Removed : SignedInGame
    data object Expired : SignedInGame
    data object Cancelled : SignedInGame

    /** The latest lookup could not be confirmed; the saved sign-in is kept. */
    data object Unreachable : SignedInGame
}

sealed interface PendingUi {
    data class Join(val step: PendingStep) : PendingUi
    data class Cancel(val step: PendingStep) : PendingUi
}

enum class SignedOutReason { Invalidated, SignInFailed }

/** The online sign-in and game state as this phone last confirmed it. */
sealed interface OnlineStatus {
    data object Checking : OnlineStatus

    data class SignedOut(val reason: SignedOutReason? = null) : OnlineStatus

    data object SigningIn : OnlineStatus

    /** Google returned an ID token, but the service exchange could not be reached. */
    data object SignInUnreachable : OnlineStatus

    /** Signed in, without a confirmed chosen name yet. */
    data class ChoosingName(val suggestion: String?) : OnlineStatus

    data class SignedIn(
        val name: String,
        val game: SignedInGame = SignedInGame.Checking,
        val pending: PendingUi? = null
    ) : OnlineStatus

    /** A saved record could not be read; nothing is assumed and nothing is discarded. */
    data object CannotReadSignIn : OnlineStatus
}

/** What a name save settled as. */
sealed interface NameSaveResult {
    data object Saved : NameSaveResult
    data class Rejected(val error: NameError) : NameSaveResult
    data object Unreachable : NameSaveResult
    data object SignedOut : NameSaveResult
    data object Failed : NameSaveResult
}

enum class NameError { Taken, Invalid }

/** What Choose name or Change name prefills. */
data class NameDraft(val firstSignIn: Boolean, val name: String)

/**
 * The one owner of this phone's Player sign-in, chosen name, pending join or cancellation and
 * unresolved action. One credential, the Player token, authenticates every game route.
 */
@Singleton
class OnlinePlayerRepository @Inject constructor(
    private val signIns: PlayerSignInStore,
    private val requests: PendingRequestStore,
    private val actions: PendingActionStore,
    private val service: OnlineGameService,
    private val address: ServerAddressSource,
    private val google: GoogleSignIn,
    @IoDispatcher private val dispatcher: CoroutineDispatcher
) {
    private val operations = Mutex()
    private val state = MutableStateFlow<OnlineStatus>(OnlineStatus.Checking)
    val status: StateFlow<OnlineStatus> = state.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    @Volatile private var activeSignIn: PlayerSignIn? = null

    @Volatile private var activeEpoch = 0L
    private var pendingExchange: PendingExchange? = null
    private var pendingActionCache: SavedPendingAction? = null

    /** The take this phone last saw, kept while the app runs, never saved. */
    @Volatile private var rememberedTake: RememberedTake? = null
    private var signedOutReason: SignedOutReason? = null
    private var abandonName = false

    private data class PendingExchange(
        val baseUrl: String?,
        val idToken: String,
        val nonce: String,
        val playerKey: String
    )

    /** Reads what is saved and looks up the signed-in Player's game without sending a request. */
    suspend fun load() = operations.withLock { read(sendPending = false) }

    /** Resolves a pending join or cancellation, or reloads the confirmed game state. */
    suspend fun resume() = operations.withLock { read(sendPending = true) }

    /** Retries a failed sign-in exchange or the saved request the screen asked to check again. */
    suspend fun retry() = operations.withLock {
        if (pendingExchange != null) exchangePending() else read(sendPending = true)
    }

    private suspend fun read(sendPending: Boolean) {
        state.value = OnlineStatus.Checking
        try {
            var signIn = withContext(dispatcher) { signIns.load() }
            if (abandonName) {
                if (signIn?.name == null) {
                    if (signIn != null) {
                        try {
                            withContext(dispatcher) { signIns.clear() }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            state.value = OnlineStatus.CannotReadSignIn
                            return
                        }
                    }
                    abandonName = false
                    signIn = null
                } else {
                    abandonName = false
                }
            }
            if (signIn == null) {
                clearActive()
                state.value = OnlineStatus.SignedOut(signedOutReason)
                return
            }
            activate(signIn)
            if (signIn.name == null) {
                pendingActionCache = null
                state.value = OnlineStatus.ChoosingName(signIn.suggestedName)
                return
            }
            val request = withContext(dispatcher) { requests.load() }
                ?.takeIf { it.playerKey == signIn.playerKey }
            pendingActionCache = withContext(dispatcher) { actions.load() }
                ?.takeIf { it.playerKey == signIn.playerKey }
            if (request != null) {
                if (sendPending) {
                    when (request.kind) {
                        PendingRequestKind.Join -> sendJoin(signIn, request, replay = true)
                        PendingRequestKind.Cancel -> sendCancel(signIn, request)
                    }
                } else {
                    checkPendingOnLoad(signIn, request)
                }
                return
            }
            lookupAndShow(signIn)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state.value = OnlineStatus.CannotReadSignIn
        }
    }

    /** Checks the saved sign-in and current game without replaying a request on entry. */
    private suspend fun checkPendingOnLoad(signIn: PlayerSignIn, request: PendingRequest) {
        val name = signIn.name ?: return
        val epoch = activeEpoch
        state.value = OnlineStatus.SignedIn(name, SignedInGame.Checking, pendingFor(request))
        val reply = withContext(dispatcher) { service.lookup(signIn.baseUrl, signIn.playerToken) }
        if (!isActive(epoch)) return
        when (request.kind) {
            PendingRequestKind.Join -> {
                if (reply is ServiceReply.Error && reply.isInvalidCredential()) {
                    invalidateLocked()
                    return
                }
                // The current game or removal can predate this join; only replay checks its ID.
                val game = when (reply) {
                    is ServiceReply.Game -> SignedInGame.Active(reply.game, reply.seat)
                    is ServiceReply.Error -> if (reply.isGone()) {
                        goneGame(reply.code)
                    } else {
                        SignedInGame.Unreachable
                    }
                    ServiceReply.NoGame -> SignedInGame.None
                    ServiceReply.Uncertain -> SignedInGame.Unreachable
                }
                state.value = OnlineStatus.SignedIn(name, game, pendingFor(request))
            }
            PendingRequestKind.Cancel -> when (reply) {
                is ServiceReply.Game -> if (reply.game.state == Snapshot.State.Waiting) {
                    state.value = OnlineStatus.SignedIn(
                        name,
                        SignedInGame.Active(reply.game, reply.seat),
                        PendingUi.Cancel(PendingStep.Waiting)
                    )
                } else {
                    if (!clearRequest(request)) {
                        state.value = OnlineStatus.CannotReadSignIn
                        return
                    }
                    state.value = OnlineStatus.SignedIn(
                        name,
                        SignedInGame.Active(reply.game, reply.seat)
                    )
                }
                is ServiceReply.Error -> when {
                    reply.isInvalidCredential() ->
                        invalidateLocked()
                    reply.isGone() -> {
                        if (!clearRequest(request)) {
                            state.value = OnlineStatus.CannotReadSignIn
                            return
                        }
                        gameGone(signIn, reply.code)
                    }
                    else -> state.value = OnlineStatus.SignedIn(
                        name,
                        SignedInGame.None,
                        PendingUi.Cancel(PendingStep.Waiting)
                    )
                }
                ServiceReply.NoGame, ServiceReply.Uncertain ->
                    state.value =
                        OnlineStatus.SignedIn(
                            name,
                            SignedInGame.None,
                            PendingUi.Cancel(PendingStep.Waiting)
                        )
            }
        }
    }

    private suspend fun lookupAndShow(signIn: PlayerSignIn) {
        val epoch = activeEpoch
        state.value = OnlineStatus.SignedIn(signIn.name ?: "", SignedInGame.Checking)
        val reply = withContext(dispatcher) { service.lookup(signIn.baseUrl, signIn.playerToken) }
        if (!isActive(epoch)) return
        when (reply) {
            is ServiceReply.Game -> {
                state.value = OnlineStatus.SignedIn(
                    signIn.name ?: "",
                    SignedInGame.Active(reply.game, reply.seat)
                )
            }
            ServiceReply.NoGame ->
                state.value =
                    OnlineStatus.SignedIn(signIn.name ?: "", SignedInGame.None)
            is ServiceReply.Error -> when {
                reply.isInvalidCredential() -> invalidateLocked()
                reply.isGone() -> gameGone(signIn, reply.code)
                reply.status == 422 && reply.code == "actionNotAllowed" -> {
                    pendingActionCache = null
                    state.value = OnlineStatus.ChoosingName(signIn.suggestedName)
                }
                else ->
                    state.value =
                        OnlineStatus.SignedIn(signIn.name ?: "", SignedInGame.Unreachable)
            }
            ServiceReply.Uncertain ->
                state.value =
                    OnlineStatus.SignedIn(signIn.name ?: "", SignedInGame.Unreachable)
        }
    }

    private fun gameGone(signIn: PlayerSignIn, code: String) {
        state.value = OnlineStatus.SignedIn(signIn.name ?: "", goneGame(code))
    }

    private fun goneGame(code: String): SignedInGame = when (code) {
        "gameExpired" -> SignedInGame.Expired
        "gameCancelled" -> SignedInGame.Cancelled
        else -> SignedInGame.Removed
    }

    /** Starts Google sign-in and exchanges its ID token for the Player token. */
    suspend fun signIn() = operations.withLock {
        pendingExchange = null
        signedOutReason = null
        abandonName = false
        state.value = OnlineStatus.SigningIn
        val nonce = newNonce()
        when (val result = google.signIn(nonce)) {
            GoogleSignInResult.Cancelled -> state.value = OnlineStatus.SignedOut()
            GoogleSignInResult.Failed -> {
                signedOutReason = SignedOutReason.SignInFailed
                state.value = OnlineStatus.SignedOut(SignedOutReason.SignInFailed)
            }
            is GoogleSignInResult.SignedIn -> {
                val playerKey = GoogleIdToken.subject(result.idToken)
                if (playerKey == null) {
                    signedOutReason = SignedOutReason.SignInFailed
                    state.value = OnlineStatus.SignedOut(SignedOutReason.SignInFailed)
                } else {
                    val baseUrl = try {
                        withContext(dispatcher) { address.read() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    pendingExchange = PendingExchange(baseUrl, result.idToken, nonce, playerKey)
                    exchangePending()
                }
            }
        }
    }

    private suspend fun exchangePending() {
        val exchange = pendingExchange ?: return
        state.value = OnlineStatus.SigningIn
        val baseUrl = exchange.baseUrl ?: try {
            withContext(dispatcher) { address.read() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state.value = OnlineStatus.SignInUnreachable
            return
        }
        pendingExchange = exchange.copy(baseUrl = baseUrl)
        val reply = withContext(dispatcher) {
            service.exchange(baseUrl, exchange.idToken, exchange.nonce)
        }
        when (reply) {
            is SessionReply.Error -> {
                pendingExchange = null
                signedOutReason = SignedOutReason.SignInFailed
                state.value = OnlineStatus.SignedOut(SignedOutReason.SignInFailed)
            }
            SessionReply.Uncertain -> state.value = OnlineStatus.SignInUnreachable
            is SessionReply.SignedIn -> {
                pendingExchange = null
                signedOutReason = null
                val signIn = PlayerSignIn(
                    baseUrl,
                    exchange.playerKey,
                    reply.playerToken,
                    reply.name,
                    if (reply.name == null) reply.suggestedName else null
                )
                try {
                    withContext(dispatcher) { signIns.save(signIn) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    state.value = OnlineStatus.CannotReadSignIn
                    return
                }
                activate(signIn)
                pendingActionCache = null
                clearOtherPlayerPending(signIn)
                read(sendPending = false)
            }
        }
    }

    /** A different Player's sign-in never inherits the previous Player's saved requests. */
    private suspend fun clearOtherPlayerPending(signIn: PlayerSignIn) {
        val request = try {
            withContext(dispatcher) { requests.load() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (request != null && request.playerKey != signIn.playerKey) {
            try {
                withContext(dispatcher) { requests.clear(request) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep a record that cannot be cleared; it is still scoped to the other Player.
            }
        }
        val action = try {
            withContext(dispatcher) { actions.load() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (action != null && action.playerKey != signIn.playerKey) {
            try {
                withContext(dispatcher) { actions.clear(action) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep a record that cannot be cleared; it is still scoped to the other Player.
            }
        }
    }

    /** Clears this phone's saved sign-in locally, then tells Google and the service if reachable. */
    suspend fun signOut() = operations.withLock {
        val signIn = try {
            withContext(dispatcher) { signIns.load() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val cleared = try {
            withContext(dispatcher) { signIns.clear() }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        pendingExchange = null
        pendingActionCache = null
        signedOutReason = null
        abandonName = false
        clearActive()
        state.value = if (cleared) {
            OnlineStatus.SignedOut()
        } else {
            OnlineStatus.CannotReadSignIn
        }
        scope.launch { google.signOut() }
        if (signIn != null) {
            scope.launch { service.signOut(signIn.baseUrl, signIn.playerToken) }
        }
    }

    /** Native back left first-time name choice without confirming a name. */
    fun abandonFirstNameChoice() {
        if (state.value !is OnlineStatus.ChoosingName) return
        abandonName = true
        clearActive()
        pendingActionCache = null
        signedOutReason = null
        state.value = OnlineStatus.SignedOut()
        scope.launch {
            operations.withLock {
                if (!abandonName) return@withLock
                try {
                    val saved = withContext(dispatcher) { signIns.load() }
                    if (saved != null && saved.name == null) {
                        withContext(dispatcher) { signIns.clear() }
                    }
                    abandonName = false
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Never discard an unreadable record; the next read reports it.
                }
            }
        }
    }

    /** What the name screen opens with: the suggestion on first sign-in, or the current name. */
    fun nameDraft(): NameDraft? = when (val current = state.value) {
        is OnlineStatus.ChoosingName -> NameDraft(
            firstSignIn = true,
            name =
            current.suggestion ?: ""
        )
        is OnlineStatus.SignedIn -> NameDraft(firstSignIn = false, name = current.name)
        else -> null
    }

    /** Saves the chosen or changed name only after the service confirms it. */
    suspend fun saveName(name: String): NameSaveResult = operations.withLock {
        val signIn = try {
            withContext(dispatcher) { signIns.load() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state.value = OnlineStatus.CannotReadSignIn
            return@withLock NameSaveResult.Failed
        } ?: run {
            clearActive()
            state.value = OnlineStatus.SignedOut()
            return@withLock NameSaveResult.SignedOut
        }
        activate(signIn)
        val reply = withContext(dispatcher) {
            service.setName(signIn.baseUrl, signIn.playerToken, name)
        }
        when (reply) {
            is NameReply.Saved -> {
                val updated = signIn.copy(name = reply.name, suggestedName = null)
                try {
                    withContext(dispatcher) { signIns.save(updated) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    state.value = OnlineStatus.CannotReadSignIn
                    return@withLock NameSaveResult.Failed
                }
                activate(updated)
                val current = state.value
                if (current is OnlineStatus.SignedIn) {
                    state.value = current.copy(name = reply.name)
                } else {
                    lookupAndShow(updated)
                }
                NameSaveResult.Saved
            }
            is NameReply.Error -> when {
                reply.isInvalidCredential() -> {
                    invalidateLocked()
                    NameSaveResult.SignedOut
                }
                reply.status == 409 && reply.code == "nameTaken" ->
                    NameSaveResult.Rejected(NameError.Taken)
                reply.status == 422 && reply.code == "invalidName" ->
                    NameSaveResult.Rejected(NameError.Invalid)
                reply.status == 409 || reply.status == 422 ->
                    NameSaveResult.Rejected(NameError.Invalid)
                else -> NameSaveResult.Unreachable
            }
            NameReply.Uncertain -> NameSaveResult.Unreachable
        }
    }

    /**
     * Joins the oldest waiting game at [target] or creates one, after saving the exact request
     * and its target first (online-game#C4, C59). Every retry and replay uses the saved target.
     */
    suspend fun matchmake(target: OnlineTarget) = operations.withLock {
        try {
            val signIn = withContext(dispatcher) { signIns.load() } ?: return@withLock
            activate(signIn)
            val name = signIn.name ?: return@withLock
            val current = state.value as? OnlineStatus.SignedIn ?: return@withLock
            if (current.pending != null || pendingActionCache != null) return@withLock
            if (!joinAllowed(current.game)) return@withLock
            val existing = withContext(dispatcher) { requests.load() }
                ?.takeIf { it.playerKey == signIn.playerKey }
            if (existing != null) {
                state.value = current.copy(pending = pendingFor(existing))
                return@withLock
            }
            val request = PendingRequest(
                signIn.playerKey,
                signIn.baseUrl,
                PendingRequestKind.Join,
                UUID.randomUUID().toString(),
                target
            )
            try {
                withContext(dispatcher) { requests.save(request) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.value = OnlineStatus.SignedIn(
                    name,
                    current.game,
                    PendingUi.Join(PendingStep.NotSaved)
                )
                return@withLock
            }
            sendJoin(signIn, request)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state.value = OnlineStatus.CannotReadSignIn
        }
    }

    private fun joinAllowed(game: SignedInGame): Boolean = when (game) {
        SignedInGame.None -> true
        SignedInGame.Removed, SignedInGame.Expired, SignedInGame.Cancelled -> true
        is SignedInGame.Active -> game.snapshot.state == Snapshot.State.MatchOver
        else -> false
    }

    private suspend fun sendJoin(
        signIn: PlayerSignIn,
        request: PendingRequest,
        replay: Boolean = false
    ) {
        val name = signIn.name ?: return
        val target = checkNotNull(request.target) { "A saved join keeps its target" }
        val baseGame = (state.value as? OnlineStatus.SignedIn)?.game ?: SignedInGame.None
        state.value = OnlineStatus.SignedIn(
            name,
            baseGame,
            PendingUi.Join(PendingStep.Checking)
        )
        val reply = withContext(dispatcher) {
            service.matchmake(signIn.baseUrl, signIn.playerToken, request.requestId, target.points)
        }
        when (reply) {
            is ServiceReply.Game -> {
                val cleared = clearRequest(request)
                if (!cleared) {
                    state.value = OnlineStatus.CannotReadSignIn
                    return
                }
                if (replay && reply.game.state == Snapshot.State.MatchOver) {
                    // This receipt confirms the join, not which match is current now.
                    lookupAndShow(signIn)
                } else {
                    state.value = OnlineStatus.SignedIn(
                        name,
                        SignedInGame.Active(reply.game, reply.seat)
                    )
                }
            }
            is ServiceReply.Error -> when {
                reply.isInvalidCredential() -> invalidateLocked()
                reply.status == 409 && reply.code == "activeGame" -> {
                    if (!clearRequest(request)) {
                        state.value = OnlineStatus.CannotReadSignIn
                        return
                    }
                    lookupAndShow(signIn)
                }
                reply.isGone() -> {
                    if (!clearRequest(request)) {
                        state.value = OnlineStatus.CannotReadSignIn
                        return
                    }
                    if (replay) lookupAndShow(signIn) else gameGone(signIn, reply.code)
                }
                reply.status == 422 && reply.code == "actionNotAllowed" -> {
                    state.value = OnlineStatus.ChoosingName(signIn.suggestedName)
                }
                // Any other refusal, such as a joinIdReused conflict, leaves the saved request
                // and its target intact for the identical retry (online-game#C4, C60).
                else -> state.value = OnlineStatus.SignedIn(
                    name,
                    baseGame,
                    PendingUi.Join(PendingStep.NoAnswer)
                )
            }
            ServiceReply.Uncertain, ServiceReply.NoGame -> state.value = OnlineStatus.SignedIn(
                name,
                baseGame,
                PendingUi.Join(PendingStep.NoAnswer)
            )
        }
    }

    /** Cancels a confirmed waiting game; uncertain replies stay pending for an identical retry. */
    suspend fun cancelWaiting() = operations.withLock {
        try {
            val signIn = withContext(dispatcher) { signIns.load() } ?: return@withLock
            activate(signIn)
            val name = signIn.name ?: return@withLock
            val current = state.value as? OnlineStatus.SignedIn ?: return@withLock
            if (current.pending != null) return@withLock
            val active = current.game as? SignedInGame.Active ?: return@withLock
            if (active.snapshot.state != Snapshot.State.Waiting) return@withLock
            val existing = withContext(dispatcher) { requests.load() }
                ?.takeIf { it.playerKey == signIn.playerKey }
            if (existing != null && existing.kind != PendingRequestKind.Cancel) return@withLock
            val request = existing ?: PendingRequest(
                signIn.playerKey,
                signIn.baseUrl,
                PendingRequestKind.Cancel,
                UUID.randomUUID().toString()
            ).also {
                try {
                    withContext(dispatcher) { requests.save(it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    state.value = OnlineStatus.SignedIn(
                        name,
                        current.game,
                        PendingUi.Cancel(PendingStep.NotSaved)
                    )
                    return@withLock
                }
            }
            sendCancel(signIn, request)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state.value = OnlineStatus.CannotReadSignIn
        }
    }

    private suspend fun sendCancel(signIn: PlayerSignIn, request: PendingRequest) {
        val name = signIn.name ?: return
        val baseGame = (state.value as? OnlineStatus.SignedIn)?.game ?: SignedInGame.Checking
        state.value = OnlineStatus.SignedIn(
            name,
            baseGame,
            PendingUi.Cancel(PendingStep.Checking)
        )
        val result = withContext(dispatcher) {
            service.cancelWaiting(signIn.baseUrl, signIn.playerToken, request.requestId)
        }
        when (result) {
            CancelReply.Cancelled -> {
                if (!clearRequest(request)) {
                    state.value = OnlineStatus.CannotReadSignIn
                    return
                }
                state.value = OnlineStatus.SignedIn(name, SignedInGame.Cancelled)
            }
            is CancelReply.Other -> when (val reply = result.reply) {
                is ServiceReply.Game -> {
                    if (!clearRequest(request)) {
                        state.value = OnlineStatus.CannotReadSignIn
                        return
                    }
                    state.value = OnlineStatus.SignedIn(
                        name,
                        SignedInGame.Active(reply.game, reply.seat)
                    )
                }
                is ServiceReply.Error -> when {
                    reply.isInvalidCredential() -> invalidateLocked()
                    reply.isGone() -> {
                        if (!clearRequest(request)) {
                            state.value = OnlineStatus.CannotReadSignIn
                            return
                        }
                        gameGone(signIn, reply.code)
                    }
                    else -> state.value = OnlineStatus.SignedIn(
                        name,
                        baseGame,
                        PendingUi.Cancel(PendingStep.NoAnswer)
                    )
                }
                ServiceReply.NoGame, ServiceReply.Uncertain ->
                    state.value =
                        OnlineStatus.SignedIn(
                            name,
                            baseGame,
                            PendingUi.Cancel(PendingStep.NoAnswer)
                        )
            }
        }
    }

    private suspend fun clearRequest(request: PendingRequest): Boolean = try {
        withContext(dispatcher) { requests.clear(request) }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private fun pendingFor(request: PendingRequest): PendingUi = when (request.kind) {
        PendingRequestKind.Join -> PendingUi.Join(PendingStep.Waiting)
        PendingRequestKind.Cancel -> PendingUi.Cancel(PendingStep.Waiting)
    }

    /**
     * Opens the Player's match. A saved action keeps its original game ID even if this
     * lookup has already moved on to another game.
     */
    fun openGame(matchId: String): OnlineGameSession {
        val signIn = activeSignIn ?: error("No signed-in Player")
        val epoch = activeEpoch
        val saved = pendingActionCache
            ?.takeIf { it.playerKey == signIn.playerKey }
        val active = (state.value as? OnlineStatus.SignedIn)?.game as? SignedInGame.Active
        val initial = active
            ?.takeIf { it.snapshot.match.id == matchId }
            ?.let { ServiceReply.Game(it.seat, it.snapshot, null) }
        return OnlineGameSession(signIn, matchId, saved?.action, epoch, initial)
    }

    fun isActive(epoch: Long): Boolean = activeEpoch == epoch

    /** Replaces the active sign-in, bumping the epoch when the Player or its token changes. */
    private fun activate(signIn: PlayerSignIn) {
        val previous = activeSignIn
        val changed = previous != null &&
            (previous.playerKey != signIn.playerKey || previous.playerToken != signIn.playerToken)
        if (changed) {
            activeEpoch++
            pendingActionCache = null
        }
        activeSignIn = signIn
    }

    private fun clearActive() {
        if (activeSignIn != null) activeEpoch++
        activeSignIn = null
    }

    /**
     * Clears this phone's saved sign-in, but keeps pending records scoped to that Player so a
     * different Player can never see or replay them. The next sign-in for the same Player keeps
     * them and sends with the current Player token.
     */
    private suspend fun invalidateLocked() {
        try {
            withContext(dispatcher) { signIns.clear() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Hide the session regardless; the next read reports an unreadable record.
        }
        pendingExchange = null
        pendingActionCache = null
        signedOutReason = SignedOutReason.Invalidated
        abandonName = false
        clearActive()
        state.value = OnlineStatus.SignedOut(SignedOutReason.Invalidated)
    }

    /** One Player's Online game as this phone reaches it, authenticated by the Player token. */
    inner class OnlineGameSession internal constructor(
        private val signIn: PlayerSignIn,
        val matchId: String,
        val pendingAction: OnlineAction?,
        private val epoch: Long,
        val initialGame: ServiceReply.Game?
    ) {
        fun isCurrent(): Boolean = isActive(epoch) &&
            activeSignIn?.playerKey == signIn.playerKey &&
            activeSignIn?.playerToken == signIn.playerToken

        suspend fun fetch(): ServiceReply =
            withContext(dispatcher) { service.lookup(signIn.baseUrl, signIn.playerToken) }

        suspend fun send(action: OnlineAction): ServiceReply =
            withContext(dispatcher) { service.act(signIn.baseUrl, signIn.playerToken, action) }

        /**
         * Who took the last double while [game] is still the game just after that take, so the
         * board says it until the next move, through Home and back (online-game#C10).
         */
        fun tookIn(game: Snapshot): Took? = rememberedTake?.takeIf {
            it.playerKey == signIn.playerKey &&
                it.game.match.id == matchId &&
                it.game.id == game.id &&
                it.game.position == game.position &&
                it.game.stake == game.stake &&
                game.state == Snapshot.State.Playing
        }?.took

        /** Remembers who [took] in [game], or that nobody did, for [tookIn]. */
        fun rememberTook(game: Snapshot, took: Took?) {
            rememberedTake = took?.let { RememberedTake(signIn.playerKey, game, it) }
        }

        /** Lookup can establish a different current match; an action receipt never can. */
        suspend fun publish(reply: ServiceReply.Game, fromLookup: Boolean): Boolean =
            operations.withLock {
                if (!isCurrent()) return@withLock false
                val current = state.value as? OnlineStatus.SignedIn ?: return@withLock false
                if (current.pending != null) return@withLock false
                val previous = (current.game as? SignedInGame.Active)?.snapshot
                if (previous != null && previous.match.id != matchId) return@withLock false
                if (!fromLookup && reply.game.match.id != matchId) return@withLock false
                if (previous != null &&
                    previous.match.id == reply.game.match.id &&
                    reply.game.revision < previous.revision
                ) {
                    return@withLock false
                }
                if (previous != null &&
                    previous.match.id == reply.game.match.id &&
                    previous.state == Snapshot.State.AwaitingDraw &&
                    previous.queuedMove != null &&
                    reply.game.state == Snapshot.State.AwaitingDraw &&
                    reply.game.revision == previous.revision &&
                    reply.game.queuedMove == null
                ) {
                    return@withLock false
                }
                state.value = current.copy(game = SignedInGame.Active(reply.game, reply.seat))
                true
            }

        /** Returns only after [action], or its absence, is saved for this Player. */
        suspend fun savePendingAction(action: OnlineAction?) = operations.withLock {
            if (!isCurrent()) error("Stale Player sign-in")
            withContext(dispatcher) {
                if (action == null) {
                    val saved = pendingActionCache
                    if (saved != null &&
                        saved.playerKey == signIn.playerKey
                    ) {
                        actions.clear(saved)
                        pendingActionCache = null
                    }
                } else {
                    val record = SavedPendingAction(signIn.playerKey, action)
                    actions.save(record)
                    pendingActionCache = record
                }
            }
        }

        /** The service confirmed the game is gone; keep the sign-in and clear its pending action. */
        suspend fun confirmGone(code: String) = operations.withLock {
            if (!isCurrent()) return@withLock
            val saved = pendingActionCache
            if (saved != null &&
                saved.playerKey == signIn.playerKey
            ) {
                try {
                    withContext(dispatcher) { actions.clear(saved) }
                    pendingActionCache = null
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Leave an unreadable record in place.
                }
            }
            val current = state.value
            if (current is OnlineStatus.SignedIn) {
                val gone = when (code) {
                    "gameExpired" -> SignedInGame.Expired
                    "gameCancelled" -> SignedInGame.Cancelled
                    else -> SignedInGame.Removed
                }
                state.value = current.copy(game = gone, pending = null)
            }
        }

        /** The service confirmed this saved sign-in is invalid; clear it and its game data. */
        suspend fun invalidateSignIn() = operations.withLock {
            if (isCurrent()) invalidateLocked()
        }
    }

    private fun ServiceReply.Error.isInvalidCredential(): Boolean =
        status == 401 && code == "invalidCredential"

    private fun ServiceReply.Error.isGone(): Boolean = status == 410

    private fun NameReply.Error.isInvalidCredential(): Boolean =
        status == 401 && code == "invalidCredential"

    private fun newNonce(): String {
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}

/** A take seen on this phone: by [playerKey]'s board, in [game], just after it. */
private class RememberedTake(val playerKey: String, val game: Snapshot, val took: Took)
