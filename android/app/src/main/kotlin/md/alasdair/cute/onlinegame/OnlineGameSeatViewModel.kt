package md.alasdair.cute.onlinegame

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * The Online game destination's view of this phone's Seat: the Game to show, or what stands in
 * its place once its Game was removed and the player selected Join game. The Seat is the one the
 * repository already holds. Only a destination that opens before anything was read, as one
 * restored into a new process does, reads what is saved.
 */
@HiltViewModel
class OnlineGameSeatViewModel @Inject constructor(repository: OnlineSeatRepository) :
    OnlineSeatViewModel(repository, repository.status.value.toGameDestinationState()) {
    init {
        if (repository.status.value == OnlineSeatStatus.Checking) step { repository.load() }
        observe { state.value = it.toGameDestinationState() }
    }

    fun removeConfirmedSeat(seat: OnlineSeat) = step { repository.removeSeat(seat) }
}

/** A join confirmed here opens its game here, so there is nothing for a route to open. */
private fun OnlineSeatStatus.toGameDestinationState(): OnlineEntryState = toEntryState().let {
    if (it is OnlineEntryState.Joined) OnlineEntryState.Ready(it.seat) else it
}
