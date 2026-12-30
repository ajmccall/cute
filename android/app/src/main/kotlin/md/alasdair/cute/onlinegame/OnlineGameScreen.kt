package md.alasdair.cute.onlinegame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import md.alasdair.cute.R
import md.alasdair.cute.game.light
import md.alasdair.cute.game.points
import md.alasdair.cute.ui.components.BodyText
import md.alasdair.cute.ui.components.CuteButton
import md.alasdair.cute.ui.components.OutsideGameScreen
import md.alasdair.cute.ui.components.TopBarActions
import md.alasdair.cute.ui.components.TopBarTitle

/**
 * The online game destination: waiting for an opponent, the board, titled with the confirmed
 * target, “Match to {target}”, while waiting and on the board (online-game#C32, C42, C63), or
 * why there is neither.
 * The connection chip is at the end of the nav bar on the board and while waiting, the
 * surfaces the schema gives it (online-game, Screens and surfaces), and on no other. The board is
 * refreshed only while this destination is foreground-visible. This phone's move gives the light
 * haptic as it is sent, and the opponent's action as it reaches the open board (online-game#C86).
 * Play again, or a match this phone can no longer show, returns to Online play for a fresh target
 * choice without joining.
 */
@Composable
fun OnlineGameScreen(
    viewModel: OnlineGameViewModel,
    onHome: () -> Unit,
    onCancel: () -> Unit = {},
    onPlayAgain: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(viewModel, lifecycle, haptics) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // It starts at once, so collecting starts with the game already being checked again.
            launch(start = CoroutineStart.UNDISPATCHED) { viewModel.refreshWhileVisible() }
            viewModel.uiState.opponentActions().collect { haptics.light() }
        }
    }
    val waiting = state.game?.takeIf { it.state == Snapshot.State.Waiting }
    val waitingSeat = state.seat
    if (waiting != null && waitingSeat != null) {
        ConnectionChipInBar(state.connection)
        MatchTitle(waiting.match.target)
        WaitingForOpponent(
            state.connection,
            onCancel,
            viewModel::retry
        )
        return
    }
    val gone = when (state.connection) {
        Connection.Expired -> R.string.online_expired
        Connection.Cancelled -> R.string.online_cancelled
        Connection.Removed -> R.string.online_game_removed
        else -> null
    }
    if (gone != null) {
        OutsideGameScreen(
            headline = stringResource(R.string.online_play),
            buttons = { CuteButton(stringResource(R.string.online_play_again), onPlayAgain) }
        ) { BodyText(stringResource(gone)) }
        return
    }
    if (!state.hasBoard) {
        NoBoard(state.connection, viewModel::retry)
        return
    }
    ConnectionChipInBar(state.connection)
    state.game?.let { MatchTitle(it.match.target) }
    OnlineBoardScreen(
        state,
        OnlineActions(
            onMove = { if (viewModel.move(it)) haptics.light() },
            onOfferDraw = viewModel::offerDraw,
            onOfferDouble = viewModel::offerDouble,
            onAnswerDouble = viewModel::answerDouble,
            onAnswerAutomatic = viewModel::answerAutomatic,
            onAcceptDraw = viewModel::acceptDraw,
            onDeclineDraw = viewModel::declineDraw,
            onResign = viewModel::resign,
            onRetry = viewModel::retry,
            onPlayAgain = onPlayAgain,
            onNextGame = viewModel::nextGame,
            onLeaveMatch = viewModel::leaveMatch,
            onHome = onHome
        )
    )
}

/**
 * No confirmed board to show yet, or one the phone couldn't read: what the connection says,
 * with Retry once it can't be confirmed.
 */
@Composable
private fun NoBoard(connection: Connection, onRetry: () -> Unit) {
    OutsideGameScreen(
        headline = stringResource(R.string.online_play),
        buttons = {
            if (connection == Connection.Disconnected) {
                CuteButton(stringResource(R.string.retry), onRetry)
            }
        }
    ) {
        when (connection) {
            Connection.Disconnected -> BodyText(stringResource(R.string.online_disconnected))
            Connection.SignedOut -> BodyText(stringResource(R.string.online_signed_out))
            Connection.ActionPending -> BodyText(stringResource(R.string.online_action_checking))
            else -> BodyText(stringResource(R.string.online_checking))
        }
    }
}

/**
 * The confirmed target in the destination's title, “Match to {target}”, read with its point
 * units (online-game#C42, C63).
 */
@Composable
private fun MatchTitle(target: Int) {
    TopBarTitle(
        stringResource(R.string.online_match_title, target),
        stringResource(R.string.online_match_title_spoken, points(target))
    )
}

/** The connection chip at the end of the nav bar, while there is a game to be current. */
@Composable
private fun ConnectionChipInBar(connection: Connection) {
    connection.chip()?.let { chip -> TopBarActions { ConnectionChip(chip) } }
}
