package md.alasdair.cute.onlinegame

import md.alasdair.cute.onlinegame.data.OnlineStatus
import md.alasdair.cute.onlinegame.data.PendingUi
import md.alasdair.cute.onlinegame.data.SignedInGame
import md.alasdair.cute.onlinegame.data.SignedOutReason

/** What the Online play entry and the Online game destination show for the Player's status. */
sealed interface OnlineEntryState {
    data object Checking : OnlineEntryState
    data class SignedOut(val reason: SignedOutReason? = null) : OnlineEntryState
    data object SigningIn : OnlineEntryState
    data object SignInUnreachable : OnlineEntryState
    data class ChoosingName(val suggestion: String?, val open: Boolean = true) :
        OnlineEntryState
    data class SignedIn(
        val name: String,
        val game: SignedInGame,
        val pending: PendingUi? = null,
        /** The target selected for the next Play; a fresh choice starts at 15. */
        val target: OnlineTarget = OnlineTarget.default
    ) : OnlineEntryState
    data object UnreadableSignIn : OnlineEntryState

    /** A join or a matched cancellation just confirmed: the route opens its game and reports it. */
    data class Joined(val matchId: String) : OnlineEntryState

    /** The Online game destination shows this game. */
    data class Ready(val matchId: String) : OnlineEntryState
}

internal fun OnlineStatus.toEntryState(openName: Boolean = true): OnlineEntryState = when (this) {
    OnlineStatus.Checking -> OnlineEntryState.Checking
    is OnlineStatus.SignedOut -> OnlineEntryState.SignedOut(reason)
    OnlineStatus.SigningIn -> OnlineEntryState.SigningIn
    OnlineStatus.SignInUnreachable -> OnlineEntryState.SignInUnreachable
    is OnlineStatus.ChoosingName -> OnlineEntryState.ChoosingName(suggestion, openName)
    is OnlineStatus.SignedIn -> OnlineEntryState.SignedIn(name, game, pending)
    OnlineStatus.CannotReadSignIn -> OnlineEntryState.UnreadableSignIn
}

/**
 * Whether Online play offers the target choice and Play for this state (online-game#C59, C61):
 * only with no pending join or cancellation, and when the match is absent, over or gone.
 */
internal val OnlineEntryState.SignedIn.canChooseTarget: Boolean
    get() = pending == null &&
        when (val game = game) {
            SignedInGame.None,
            SignedInGame.Removed,
            SignedInGame.Expired,
            SignedInGame.Cancelled -> true
            is SignedInGame.Active -> game.snapshot.state == Snapshot.State.MatchOver
            else -> false
        }

/** A fresh choice starts with 15 selected (online-game#C59). */
internal fun OnlineEntryState.withFreshTarget(): OnlineEntryState =
    if (this is OnlineEntryState.SignedIn) copy(target = OnlineTarget.default) else this

/** The game destination shows a confirmed active game directly; every other status stands in. */
internal fun OnlineStatus.toGameDestinationState(): OnlineEntryState = toEntryState().let { state ->
    if (state is OnlineEntryState.SignedIn && state.pending == null) {
        val active = state.game as? SignedInGame.Active
        if (active != null) OnlineEntryState.Ready(active.snapshot.match.id) else state
    } else {
        state
    }
}
