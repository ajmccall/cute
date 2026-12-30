package md.alasdair.cute.onlinegame

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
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
    private var job: Job? = null
    private var away = false
    private var left = false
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
                state.value = status.toEntryState(openName = !nameOpened).withFreshTarget()
            }
        }
    }

    fun signIn(context: Context? = null) = step {
        openWhenActive = false
        repository.signIn()
    }

    /** Takes over from a check still waiting for the service (online-game#C30). */
    fun signOut() {
        openWhenActive = false
        job?.cancel()
        step { repository.signOut() }
    }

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

    /** Replaces the target selection without submitting it; only Play submits it (C59). */
    fun selectTarget(target: OnlineTarget) {
        state.value = state.value.selectTarget(target)
    }

    fun matchmake() = step {
        val target = state.value.targetToPlay ?: return@step
        openWhenActive = true
        repository.matchmake(target)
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

    /** The screen stopped, or another one covered it: when it next resumes, it is coming back. */
    fun screenLeft() {
        left = true
    }

    /**
     * The screen resumed. If it is coming back, read the sign-in and confirmed game again, even
     * if the next screen hadn't finished opening over it. It also resumes once it has finished
     * opening itself, by when it has already read them.
     */
    fun refreshOnReturn() {
        if (!left && !away) return
        left = false
        val shown = state.value
        if (!away &&
            (
                shown is OnlineEntryState.Checking ||
                    shown is OnlineEntryState.SignedOut ||
                    shown is OnlineEntryState.SigningIn ||
                    shown is OnlineEntryState.SignInUnreachable ||
                    shown is OnlineEntryState.Joined
                )
        ) {
            return
        }
        val abandonedName = shown is OnlineEntryState.ChoosingName &&
            !shown.open &&
            repository.status.value is OnlineStatus.ChoosingName
        away = false
        nameOpened = false
        // Skipped while a join is being checked, so that it still opens its match.
        step {
            openWhenActive = false
            if (abandonedName) repository.abandonFirstNameChoice()
            repository.load()
        }
    }

    private fun step(run: suspend () -> Unit) {
        if (job?.isActive == true) return
        job = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            run()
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
