package md.alasdair.cute.onlinegame

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import md.alasdair.cute.onlinegame.data.OnlineSeatRepository
import md.alasdair.cute.onlinegame.data.OnlineSeatStatus

/**
 * The Online game destination's view of this phone's Seat: the Game to show, or what stands in
 * its place once its Game was removed and the player selected Join game.
 *
 * A Seat the repository holds is shown at once. Anything else it holds may be what an earlier
 * step left there, so the destination reads what is saved before it shows it.
 */
@HiltViewModel
class OnlineGameSeatViewModel @Inject constructor(repository: OnlineSeatRepository) :
    OnlineSeatViewModel(repository, repository.status.value.toGameDestinationState()) {
    init {
        if (repository.status.value !is OnlineSeatStatus.Seat) step { repository.load() }
        observe { state.value = it.toGameDestinationState() }
    }

    fun cancelWaiting() = step { repository.cancelWaiting() }

    fun removeConfirmedSeat(seat: OnlineSeat) = step { repository.removeSeat(seat) }

    fun joinAnother(seat: OnlineSeat) = step {
        repository.removeSeat(seat)
        if (repository.status.value == OnlineSeatStatus.NoSeat) repository.matchmake()
    }
}

/** A join confirmed here opens its game here, so there is nothing for a route to open. */
private fun OnlineSeatStatus.toGameDestinationState(): OnlineEntryState = toEntryState().let {
    if (it is OnlineEntryState.Joined) OnlineEntryState.Ready(it.seat) else it
}
