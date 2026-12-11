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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import md.alasdair.cute.R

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
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.onForeground()
            while (isActive) {
                delay(2_000)
                viewModel.refresh()
            }
        }
    }
    var confirmingResignation by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())) {
        if (state.actionRejected) Text(stringResource(R.string.online_action_rejected))
        when (state.connection) {
            Connection.Checking -> {
                Text(stringResource(R.string.online_checking))
                if (state.game?.fen != null && state.seat != null) {
                    Text(stringResource(R.string.online_last_confirmed))
                }
            }
            Connection.ActionPending -> {
                Text(stringResource(R.string.online_action_checking))
                if (state.game?.fen != null && state.seat != null) {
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
            Connection.Current -> Unit
        }
        val game = state.game
        val seat = state.seat
        if (game?.state == "finished" && state.connection == Connection.Current) {
            Button(onClick = onJoinNew) { Text(stringResource(R.string.online_join_game)) }
        }
        if (game?.state == "waiting") {
            if (seat == "white" || seat == "black") {
                Text(
                    stringResource(
                        R.string.online_assigned_colour,
                        stringResource(
                            if (seat ==
                                "white"
                            ) {
                                R.string.side_white
                            } else {
                                R.string.side_black
                            }
                        )
                    )
                )
            }
            Text(stringResource(R.string.online_waiting))
            if (state.connection == Connection.Current) {
                Button(onClick = onCancel) { Text(stringResource(R.string.online_cancel_waiting)) }
            }
        }
        if (game?.fen != null && seat != null) {
            OnlineBoard(game, seat, state.connection == Connection.Current, viewModel::move)
            val current = state.connection == Connection.Current
            val sideToMove = runCatching { md.alasdair.cute.chess.positionFromFen(game.fen) }
                .getOrNull()?.sideToMove?.name?.lowercase()
            Text(
                stringResource(
                    R.string.stake,
                    pluralStringResource(R.plurals.points, game.stake, game.stake)
                )
            )
            Text(
                stringResource(
                    when {
                        game.stake >= 64 -> R.string.double_right_max
                        game.nextDoubler == null -> R.string.double_right_either
                        else -> R.string.double_right_only
                    },
                    if (game.nextDoubler ==
                        "black"
                    ) {
                        stringResource(R.string.side_black)
                    } else {
                        stringResource(R.string.side_white)
                    }
                )
            )
            game.automaticOutcome?.let { AutomaticResolution(it) }
            game.pendingAutomatic?.takeIf { game.state == "awaitingAutomatic" }?.let { decision ->
                AutomaticDecision(decision, current, viewModel::answerAutomatic)
            }
            game.pendingDouble?.takeIf { game.state == "awaitingDouble" }?.let { offer ->
                val responder = stringResource(
                    if (offer.responder ==
                        "black"
                    ) {
                        R.string.side_black
                    } else {
                        R.string.side_white
                    }
                )
                val offerer = stringResource(
                    if (offer.offerer ==
                        "black"
                    ) {
                        R.string.side_black
                    } else {
                        R.string.side_white
                    }
                )
                Text(
                    stringResource(
                        if (seat ==
                            offer.responder
                        ) {
                            R.string.answer_double
                        } else {
                            R.string.online_wait_double
                        },
                        responder
                    )
                )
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
            if (game.state == "playing" && sideToMove == seat) {
                Button(onClick = { confirmingResignation = true }, enabled = current) {
                    Text(stringResource(R.string.resign))
                }
            }
            if (game.state == "playing" &&
                sideToMove == seat &&
                game.stake < 64 &&
                (game.nextDoubler == null || game.nextDoubler == seat)
            ) {
                Button(onClick = viewModel::offerDouble, enabled = current) {
                    Text(stringResource(R.string.offer_double))
                }
            }
        }
    }
    if (confirmingResignation) {
        AlertDialog(
            onDismissRequest = { confirmingResignation = false },
            title = {
                Text(
                    stringResource(
                        R.string.confirm_resign,
                        stringResource(
                            if (state.seat ==
                                "black"
                            ) {
                                R.string.side_black
                            } else {
                                R.string.side_white
                            }
                        )
                    )
                )
            },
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
