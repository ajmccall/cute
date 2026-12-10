package md.alasdair.cute.onlinegame

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import md.alasdair.cute.onlinegame.data.JoinStep
import md.alasdair.cute.onlinegame.data.OnlineSeatRepository
import md.alasdair.cute.onlinegame.data.OnlineSeatStatus

/**
 * What both online destinations do with this phone's Seat. Each observes [OnlineSeatRepository]
 * and asks it for one step at a time: a step asked for while another runs is ignored, as a
 * second tap is. A step ends with its ViewModel, so a join it leaves unanswered stays a Pending
 * join.
 */
abstract class OnlineSeatViewModel(
    protected val repository: OnlineSeatRepository,
    initial: OnlineEntryState
) : ViewModel() {
    protected val state = MutableStateFlow(initial)
    val uiState = state.asStateFlow()
    private var busy = false

    /** Retry, Resume for a Pending join, and Join game where a Game was removed. */
    fun retry() = step {
        if (state.value == OnlineEntryState.GameRemoved ||
            state.value == OnlineEntryState.JoinExpired
        ) {
            repository.discardRemovedJoin()
        } else {
            repository.resume()
        }
    }

    fun matchmake() {
        val shown = state.value
        if (shown != OnlineEntryState.NoSeat &&
            shown != OnlineEntryState.InvalidInvite &&
            shown != OnlineEntryState.GameRemoved &&
            shown != OnlineEntryState.CancellationConfirmed &&
            shown != OnlineEntryState.WaitingExpired &&
            shown != OnlineEntryState.SeatRemoved &&
            shown != OnlineEntryState.JoinExpired
        ) {
            return
        }
        step {
            if (shown == OnlineEntryState.GameRemoved ||
                shown == OnlineEntryState.JoinExpired
            ) {
                repository.discardRemovedJoin()
            }
            if (repository.status.value == OnlineSeatStatus.NoSeat ||
                repository.status.value == OnlineSeatStatus.InviteRefused ||
                repository.status.value == OnlineSeatStatus.CancellationConfirmed ||
                repository.status.value == OnlineSeatStatus.WaitingExpired ||
                repository.status.value == OnlineSeatStatus.SeatRemoved
            ) {
                repository.matchmake()
            }
        }
    }

    fun join(invite: String) {
        val shown = state.value
        if ((shown != OnlineEntryState.NoSeat && shown != OnlineEntryState.InvalidInvite) ||
            invite.isBlank()
        ) {
            return
        }
        step { repository.join(invite) }
    }

    /** Runs [run] at once, up to its first wait, so the status it sets is the next one shown. */
    protected fun step(run: suspend () -> Unit) {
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

    protected fun observe(show: (OnlineSeatStatus) -> Unit) {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            repository.status.collect { show(it) }
        }
    }
}

/** The entry screen's state for what this phone holds: what the screen showed before #110. */
internal fun OnlineSeatStatus.toEntryState(): OnlineEntryState = when (this) {
    OnlineSeatStatus.Checking -> OnlineEntryState.Checking
    OnlineSeatStatus.NoSeat -> OnlineEntryState.NoSeat
    OnlineSeatStatus.CancellationConfirmed -> OnlineEntryState.CancellationConfirmed
    OnlineSeatStatus.WaitingExpired -> OnlineEntryState.WaitingExpired
    OnlineSeatStatus.SeatRemoved -> OnlineEntryState.SeatRemoved
    is OnlineSeatStatus.PendingJoin -> when (step) {
        JoinStep.Waiting -> OnlineEntryState.PendingJoin
        JoinStep.Checking -> OnlineEntryState.JoinChecking
        JoinStep.NoAnswer -> OnlineEntryState.JoinDisconnected
        JoinStep.NotSaved -> OnlineEntryState.Unreadable
    }
    is OnlineSeatStatus.PendingCancellation -> when (step) {
        JoinStep.Waiting, JoinStep.NoAnswer -> OnlineEntryState.CancelDisconnected
        JoinStep.Checking -> OnlineEntryState.CancelChecking
        JoinStep.NotSaved -> OnlineEntryState.Unreadable
    }
    OnlineSeatStatus.InviteRefused -> OnlineEntryState.InvalidInvite
    OnlineSeatStatus.GameRemoved -> OnlineEntryState.GameRemoved
    OnlineSeatStatus.JoinExpired -> OnlineEntryState.JoinExpired
    is OnlineSeatStatus.Seat ->
        if (joinReply == null) OnlineEntryState.Ready(seat) else OnlineEntryState.Joined(seat)
    OnlineSeatStatus.CannotRead -> OnlineEntryState.Unreadable
}

sealed interface OnlineEntryState {
    data object Checking : OnlineEntryState
    data object NoSeat : OnlineEntryState
    data object CancellationConfirmed : OnlineEntryState
    data object WaitingExpired : OnlineEntryState
    data object SeatRemoved : OnlineEntryState
    data object Unreadable : OnlineEntryState
    data object PendingJoin : OnlineEntryState
    data object JoinChecking : OnlineEntryState
    data object JoinDisconnected : OnlineEntryState
    data object CancelChecking : OnlineEntryState
    data object CancelDisconnected : OnlineEntryState
    data object InvalidInvite : OnlineEntryState
    data object GameRemoved : OnlineEntryState
    data object JoinExpired : OnlineEntryState
    data class Ready(val seat: OnlineSeat) : OnlineEntryState

    /** A join was just confirmed: the route opens the Online game and reports it. */
    data class Joined(val seat: OnlineSeat) : OnlineEntryState
}
