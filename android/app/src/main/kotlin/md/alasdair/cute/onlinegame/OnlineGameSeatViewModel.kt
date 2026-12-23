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

/**
 * The Online game destination's view of the Player's status: the Game to show, or what stands in
 * its place when the Game was removed, cancelled, finished and replaced, or the sign-in ended.
 */
@HiltViewModel
class OnlineGameSeatViewModel @Inject constructor(private val repository: OnlinePlayerRepository) :
    ViewModel() {
    private val state = MutableStateFlow(
        repository.status.value.toGameDestinationState().withFreshTarget()
    )
    val uiState = state.asStateFlow()
    private var job: Job? = null

    init {
        val status = repository.status.value
        val active = status is OnlineStatus.SignedIn && status.game is SignedInGame.Active
        if (!active) step { repository.load() }
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            repository.status.collect {
                state.value = it.toGameDestinationState().withFreshTarget()
            }
        }
    }

    fun cancelWaiting() = step { repository.cancelWaiting() }

    /** Replaces the target selection without submitting it; only Play submits it (C59). */
    fun selectTarget(target: OnlineTarget) {
        state.value = state.value.selectTarget(target)
    }

    fun retry() = step { repository.retry() }

    /**
     * The screen returned to the foreground: look for the Player's Game again where Online play
     * stands in for one (online-game#C7). A Game on show refreshes itself.
     */
    fun refreshOnReturn() {
        if (state.value is OnlineEntryState.SignedIn) step { repository.load() }
    }

    fun matchmake() = step {
        val target = state.value.targetToPlay ?: return@step
        repository.matchmake(target)
    }

    fun signIn(context: Context? = null) = step { repository.signIn() }

    /** Takes over from a check still waiting for the service (online-game#C30). */
    fun signOut() {
        job?.cancel()
        step { repository.signOut() }
    }

    private fun step(run: suspend () -> Unit) {
        if (job?.isActive == true) return
        job = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { run() }
    }
}
