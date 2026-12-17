package md.alasdair.cute.onlinegame

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import md.alasdair.cute.R
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.rightToOffer

/** The online board is refreshed only while this destination is foreground-visible. */
@Composable
fun OnlineGameScreen(
    viewModel: OnlineGameViewModel,
    onCancel: () -> Unit = {},
    onJoinNew: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.refreshWhileVisible() }
    }
    var confirmingResignation by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())) {
        if (state.actionRejected) Text(stringResource(R.string.online_action_rejected))
        when (state.connection) {
            Connection.Checking -> {
                Text(stringResource(R.string.online_checking))
                if (state.game?.position != null && state.seat != null) {
                    Text(stringResource(R.string.online_last_confirmed))
                }
            }
            Connection.ActionPending -> {
                Text(stringResource(R.string.online_action_checking))
                if (state.game?.position != null && state.seat != null) {
                    Text(stringResource(R.string.online_last_confirmed))
                }
            }
            Connection.Disconnected -> {
                Text(stringResource(R.string.online_disconnected))
                if (state.game != null) Text(stringResource(R.string.online_last_confirmed))
                Button(onClick = viewModel::retry) { Text(stringResource(R.string.retry)) }
            }
            Connection.Removed, Connection.Expired, Connection.Cancelled -> {
                Text(
                    stringResource(
                        when (state.connection) {
                            Connection.Expired -> R.string.online_expired
                            Connection.Cancelled -> R.string.online_cancelled
                            else -> R.string.online_game_removed
                        }
                    )
                )
                Button(onClick = onJoinNew) { Text(stringResource(R.string.online_join_game)) }
            }
            Connection.SignedOut -> Text(stringResource(R.string.online_signed_out))
            Connection.Current -> Unit
        }
        val game = state.game
        val seat = state.seat
        if (game?.state == Snapshot.State.Finished && state.connection == Connection.Current) {
            Button(onClick = onJoinNew) { Text(stringResource(R.string.online_join_game)) }
        }
        if (game?.state == Snapshot.State.Waiting) {
            if (seat != null) {
                game.names.of(seat)?.let { ownName ->
                    Text(
                        stringResource(
                            R.string.online_waiting_identity,
                            sideName(seat),
                            ownName
                        )
                    )
                }
            }
            Text(stringResource(R.string.online_waiting))
            if (state.connection == Connection.Current) {
                Button(onClick = onCancel) { Text(stringResource(R.string.online_cancel_waiting)) }
            }
        }
        val position = game?.position
        if (game != null && position != null && seat != null) {
            game.names.of(seat.opponent)?.let { opponentName ->
                Text(
                    stringResource(
                        R.string.online_opponent_identity,
                        opponentName,
                        sideName(seat.opponent)
                    )
                )
            }
            OnlineBoard(game, seat, state.connection == Connection.Current, viewModel::move)
            val current = state.connection == Connection.Current
            val sideToMove = position.sideToMove
            // A pending automatic decision shows the current stake in its own panel, and neither
            // seat may offer, so the board advertises neither a stake nor a right to offer.
            // A finished Game keeps its stake beside the result, but no seat may offer, so it
            // advertises no right to offer.
            if (game.state != Snapshot.State.AwaitingAutomatic) {
                Text(
                    stringResource(
                        R.string.stake,
                        pluralStringResource(R.plurals.points, game.stake, game.stake)
                    )
                )
                if (game.state != Snapshot.State.Finished) {
                    Text(rightToOffer(game.stake, game.nextDoubler))
                }
            }
            game.automaticOutcome?.let { AutomaticResolution(it) }
            game.pendingAutomatic?.takeIf { game.state == Snapshot.State.AwaitingAutomatic }
                ?.let { decision ->
                    AutomaticDecision(decision, current, viewModel::answerAutomatic)
                }
            val offer = game.pendingDouble?.takeIf {
                game.state == Snapshot.State.AwaitingDouble
            }
            // The status above the board names the responder.
            if (offer != null) {
                val offerer = sideName(offer.offerer)
                Text(
                    stringResource(
                        R.string.take_effect,
                        pluralStringResource(
                            R.plurals.points,
                            game.stake * 2,
                            game.stake * 2
                        )
                    )
                )
                Text(
                    stringResource(
                        R.string.decline_effect,
                        offerer,
                        pluralStringResource(R.plurals.points, game.stake, game.stake)
                    )
                )
                if (seat == offer.responder) {
                    Button(onClick = {
                        viewModel.answerDouble(true)
                    }, enabled = current) { Text(stringResource(R.string.take)) }
                    Button(onClick = {
                        viewModel.answerDouble(false)
                    }, enabled = current) { Text(stringResource(R.string.decline)) }
                }
            }
            if (game.state == Snapshot.State.Playing && sideToMove == seat) {
                Button(onClick = { confirmingResignation = true }, enabled = current) {
                    Text(stringResource(R.string.resign))
                }
            }
            if (game.state == Snapshot.State.Playing &&
                sideToMove == seat &&
                !game.atMaximumStake &&
                (game.nextDoubler == null || game.nextDoubler == seat)
            ) {
                Button(onClick = viewModel::offerDouble, enabled = current) {
                    Text(stringResource(R.string.offer_double))
                }
            }
        }
    }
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

@Composable
private fun sideName(side: Side) =
    stringResource(if (side == Side.White) R.string.side_white else R.string.side_black)
