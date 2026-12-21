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
    private var busy = false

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
        val shown = state.value as? OnlineEntryState.SignedIn ?: return
        if (!shown.canChooseTarget) return
        state.value = shown.copy(target = target)
    }

    fun retry() = step { repository.retry() }

    fun matchmake() = step {
        val shown = state.value as? OnlineEntryState.SignedIn ?: return@step
        if (!shown.canChooseTarget) return@step
        repository.matchmake(shown.target)
    }

    fun signIn(context: Context? = null) = step { repository.signIn() }

    fun signOut() = step { repository.signOut() }

    private fun step(run: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                run()
            } finally {
                busy = false
            }
        }
    }
}
