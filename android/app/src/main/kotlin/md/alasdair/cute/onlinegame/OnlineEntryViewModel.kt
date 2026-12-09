package md.alasdair.cute.onlinegame

import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import md.alasdair.cute.onlinegame.data.OnlineSeatRepository

/** The Online play screen: what this phone holds, read when the screen opens. */
@HiltViewModel
class OnlineEntryViewModel @Inject constructor(repository: OnlineSeatRepository) :
    OnlineSeatViewModel(repository, OnlineEntryState.Checking) {
    /**
     * The Online game is in front. This screen keeps what it showed until it returns, when
     * [refreshOnReturn] reads again whatever the game's destination did meanwhile.
     */
    private var away = false

    init {
        step { repository.load() }
        observe { if (!away) state.value = it.toEntryState() }
    }

    /**
     * The screen is in front again. Back from the Online game it always reads again; otherwise
     * only a screen that shows a Seat does.
     */
    fun refreshOnReturn() {
        if (!away && state.value !is OnlineEntryState.Ready) return
        away = false
        step { repository.load() }
        state.value = repository.status.value.toEntryState()
    }

    /** The route reports that it has opened the Online game, from Resume or a confirmed join. */
    fun gameOpened() {
        (state.value as? OnlineEntryState.Joined)?.let {
            state.value = OnlineEntryState.Ready(it.seat)
        }
        away = true
    }
}
