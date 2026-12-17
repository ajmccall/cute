package md.alasdair.cute.onlinegame

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import md.alasdair.cute.onlinegame.data.OnlinePlayerRepository
import md.alasdair.cute.onlinegame.data.OnlineStatus
import md.alasdair.cute.onlinegame.data.SignedInGame

/** The Online play entry: the Player's saved sign-in, confirmed name and game status. */
@HiltViewModel
class OnlineEntryViewModel @Inject constructor(private val repository: OnlinePlayerRepository) :
    ViewModel() {
    private val state = MutableStateFlow<OnlineEntryState>(OnlineEntryState.Checking)
    val uiState = state.asStateFlow()
    private var busy = false
    private var away = false
    private var openWhenActive = false
    private var nameOpened = false

    init {
        step { repository.load() }
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            repository.status.collect { status ->
                if (status !is OnlineStatus.ChoosingName) nameOpened = false
                if (away) return@collect
                if (openWhenActive) {
                    val signedIn = status as? OnlineStatus.SignedIn
                    val active = signedIn?.takeIf {
                        it.pending == null
                    }?.game as? SignedInGame.Active
                    if (active != null) {
                        state.value = OnlineEntryState.Joined(active.snapshot.match.id)
                        return@collect
                    }
                }
                state.value = status.toEntryState(openName = !nameOpened)
            }
        }
    }

    fun signIn(context: Context? = null) = step {
        openWhenActive = false
        repository.signIn()
    }

    fun signOut() = step { repository.signOut() }

    fun retry() {
        val shown = state.value
        if (shown !is OnlineEntryState.SignedIn &&
            shown !is OnlineEntryState.UnreadableSignIn &&
            shown !is OnlineEntryState.SignInUnreachable
        ) {
            return
        }
        val pending = (shown as? OnlineEntryState.SignedIn)?.pending
        step {
            openWhenActive = pending != null
            repository.retry()
        }
    }

    /** Resume checks a saved pending join or cancellation, or fetches the confirmed game. */
    fun resume() = retry()

    fun matchmake() = step {
        val shown = state.value
        if (shown !is OnlineEntryState.SignedIn || !canJoin(shown)) return@step
        openWhenActive = true
        repository.matchmake()
    }

    private fun canJoin(shown: OnlineEntryState.SignedIn): Boolean {
        if (shown.pending != null) return false
        return when (val game = shown.game) {
            SignedInGame.None,
            SignedInGame.Removed,
            SignedInGame.Expired,
            SignedInGame.Cancelled -> true
            is SignedInGame.Active -> game.snapshot.state == Snapshot.State.MatchOver
            else -> false
        }
    }

    /** The route is about to show the Choose name or Change name destination. */
    fun nameOpened() {
        if (state.value is OnlineEntryState.ChoosingName) {
            nameOpened = true
            state.value = (state.value as OnlineEntryState.ChoosingName).copy(open = false)
        }
        away = true
    }

    /** The route reports that it has opened the Online game, from Resume or a confirmed join. */
    fun gameOpened(matchId: String) {
        state.value = OnlineEntryState.Ready(matchId)
        openWhenActive = false
        away = true
    }

    /** The screen returned to the foreground; read the sign-in and confirmed game again. */
    fun refreshOnReturn() {
        val shown = state.value
        if (!away &&
            (
                shown is OnlineEntryState.Checking ||
                    shown is OnlineEntryState.SignedOut ||
                    shown is OnlineEntryState.SigningIn
                )
        ) {
            return
        }
        val abandonedName = shown is OnlineEntryState.ChoosingName &&
            !shown.open &&
            repository.status.value is OnlineStatus.ChoosingName
        away = false
        nameOpened = false
        openWhenActive = false
        step {
            if (abandonedName) repository.abandonFirstNameChoice()
            repository.load()
        }
    }

    private fun step(run: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                run()
            } finally {
                busy = false
            }
            if (openWhenActive) {
                val status = repository.status.value
                val active = (status as? OnlineStatus.SignedIn)
                    ?.takeIf { it.pending == null }
                    ?.game as? SignedInGame.Active
                if (active == null) openWhenActive = false
            }
        }
    }
}
