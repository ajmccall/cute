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
 * Whether a confirmed game leaves Play and the target choice available: the match is absent,
 * over or gone (online-game#C59, C61).
 */
internal fun SignedInGame.allowsFreshJoin(): Boolean = when (this) {
    SignedInGame.None,
    SignedInGame.Removed,
    SignedInGame.Expired,
    SignedInGame.Cancelled -> true
    is SignedInGame.Active -> snapshot.state == Snapshot.State.MatchOver
    SignedInGame.Checking,
    SignedInGame.Unreachable -> false
}

/** Whether Online play offers the target choice and Play for this state (online-game#C59, C61). */
internal val OnlineEntryState.SignedIn.canChooseTarget: Boolean
    get() = pending == null && game.allowsFreshJoin()

/** Replaces the target selection when the choice is offered; only Play submits it (C59). */
internal fun OnlineEntryState.selectTarget(target: OnlineTarget): OnlineEntryState =
    if (this is OnlineEntryState.SignedIn && canChooseTarget) copy(target = target) else this

/** The target Play submits, or null when Play is not offered (online-game#C59, C61). */
internal val OnlineEntryState.targetToPlay: OnlineTarget?
    get() = (this as? OnlineEntryState.SignedIn)?.takeIf { it.canChooseTarget }?.target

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
