package md.alasdair.cute.onlinegame

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import md.alasdair.cute.R
import md.alasdair.cute.more.MoreSheet
import md.alasdair.cute.ui.components.BodyText
import md.alasdair.cute.ui.components.CuteButton
import md.alasdair.cute.ui.components.OutsideGameScreen

/**
 * The online game destination: waiting for an opponent, the board, or why there is neither.
 * The board is refreshed only while this destination is foreground-visible.
 */
@Composable
fun OnlineGameScreen(
    viewModel: OnlineGameViewModel,
    onCancel: () -> Unit = {},
    onJoinNew: () -> Unit = {},
    onHome: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.refreshWhileVisible() }
    }
    var confirmingResignation by remember { mutableStateOf(false) }
    var moreOpen by rememberSaveable { mutableStateOf(false) }
    val waiting = state.game?.takeIf { it.state == Snapshot.State.Waiting }
    val waitingSeat = state.seat
    if (waiting != null && waitingSeat != null) {
        WaitingForOpponent(
            waitingSeat,
            waiting.names.of(waitingSeat),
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
            buttons = { CuteButton(stringResource(R.string.online_join_game), onJoinNew) }
        ) { BodyText(stringResource(gone)) }
        return
    }
    if (OnlineBoardView.of(state) == null) {
        NoBoard(state.connection, viewModel::retry)
        return
    }
    OnlineBoardScreen(
        state,
        OnlineActions(
            onMove = viewModel::move,
            onOfferDouble = viewModel::offerDouble,
            onAnswerDouble = viewModel::answerDouble,
            onAnswerAutomatic = viewModel::answerAutomatic,
            onResign = { confirmingResignation = true },
            onMore = { moreOpen = true },
            onRetry = viewModel::retry,
            onJoinAnother = onJoinNew,
            onHome = onHome
        )
    )
    // Online More's own sections come with the rest of online More (#190); Help is here now.
    if (moreOpen) MoreSheet(onDone = { moreOpen = false }) {}
    val resigning = state.seat
    if (confirmingResignation && resigning != null) {
        AlertDialog(
            onDismissRequest = { confirmingResignation = false },
            title = { Text(stringResource(R.string.confirm_resign, sideName(resigning))) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingResignation = false
                    viewModel.resign()
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    confirmingResignation = false
                }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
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
