package md.alasdair.cute.onlinegame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import md.alasdair.cute.DestinationWithUp
import md.alasdair.cute.R
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.GameStatus
import md.alasdair.cute.onlinegame.data.PendingStep
import md.alasdair.cute.onlinegame.data.PendingUi
import md.alasdair.cute.onlinegame.data.SignedInGame
import md.alasdair.cute.onlinegame.data.SignedOutReason
import md.alasdair.cute.ui.theme.CuteTheme

@Composable
fun OnlineEntryRoute(
    onResume: () -> Unit,
    onChooseName: () -> Unit,
    viewModel: OnlineEntryViewModel = hiltViewModel(),
    onUp: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshOnReturn() }
    LaunchedEffect(state) {
        when (val shown = state) {
            is OnlineEntryState.Joined -> {
                viewModel.gameOpened(shown.matchId)
                onResume()
            }
            is OnlineEntryState.ChoosingName -> if (shown.open) {
                viewModel.nameOpened()
                onChooseName()
            }
            else -> Unit
        }
    }
    OnlineEntryScreen(
        state = state,
        onSignIn = { viewModel.signIn(context) },
        onResume = {
            val shown = viewModel.uiState.value
            if (shown is OnlineEntryState.SignedIn && shown.pending != null) {
                viewModel.resume()
            } else {
                onResume()
            }
        },
        onRetry = viewModel::retry,
        onJoin = viewModel::matchmake,
        onChangeName = {
            viewModel.nameOpened()
            onChooseName()
        },
        onSignOut = viewModel::signOut,
        onUp = onUp
    )
}

@Composable
fun OnlineNameRoute(onDone: () -> Unit, viewModel: OnlineNameViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.done, state.invalidated) {
        if (state.done || state.invalidated) onDone()
    }
    OnlineNameScreen(state, viewModel::updateName, viewModel::save, viewModel::retry)
}

@Composable
fun OnlineGameRoute(
    viewModel: OnlineGameSeatViewModel = hiltViewModel(),
    onSignedOut: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val matchId = (state as? OnlineEntryState.Ready)?.matchId
    if (matchId != null) {
        val game = hiltViewModel<OnlineGameViewModel, OnlineGameViewModel.Factory>(
            key = matchId,
            creationCallback = { factory -> factory.create(matchId) }
        )
        OnlineGameScreen(
            game,
            onCancel = viewModel::cancelWaiting,
            onJoinNew = viewModel::joinAnother
        )
    } else {
        LaunchedEffect(state) {
            if (state is OnlineEntryState.SignedOut) onSignedOut()
        }
        OnlineEntryScreen(
            state = state,
            onSignIn = { viewModel.signIn(context) },
            onResume = viewModel::retry,
            onRetry = viewModel::retry,
            onJoin = viewModel::matchmake,
            onSignOut = viewModel::signOut
        )
    }
}

@Composable
fun OnlineEntryScreen(
    state: OnlineEntryState,
    onSignIn: () -> Unit = {},
    onResume: () -> Unit = {},
    onRetry: () -> Unit = {},
    onJoin: () -> Unit = {},
    onChangeName: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onUp: (() -> Unit)? = null
) {
    val content: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                stringResource(R.string.online_play),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall
            )
            when (state) {
                OnlineEntryState.Checking -> Text(stringResource(R.string.online_checking))
                is OnlineEntryState.SignedOut -> {
                    when (state.reason) {
                        SignedOutReason.Invalidated -> Text(
                            stringResource(R.string.online_signed_out)
                        )
                        SignedOutReason.SignInFailed ->
                            Text(stringResource(R.string.online_sign_in_failed))
                        null -> Unit
                    }
                    Button(onClick = onSignIn) { Text(stringResource(R.string.online_sign_in)) }
                }
                OnlineEntryState.SigningIn -> Text(stringResource(R.string.online_signing_in))
                OnlineEntryState.SignInUnreachable -> {
                    Text(stringResource(R.string.online_service_unreachable))
                    Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
                is OnlineEntryState.ChoosingName -> if (!state.open) {
                    Button(onClick = onSignIn) { Text(stringResource(R.string.online_sign_in)) }
                } else {
                    Text(stringResource(R.string.online_checking))
                }
                OnlineEntryState.UnreadableSignIn -> {
                    Text(stringResource(R.string.online_sign_in_unreadable))
                    Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
                is OnlineEntryState.Joined -> Text(stringResource(R.string.online_join_checking))
                is OnlineEntryState.Ready -> Button(onClick = onResume) {
                    Text(stringResource(R.string.online_resume))
                }
                is OnlineEntryState.SignedIn -> SignedInEntry(
                    state,
                    onResume,
                    onRetry,
                    onJoin,
                    onChangeName,
                    onSignOut
                )
            }
        }
    }
    if (onUp != null) {
        DestinationWithUp(onUp = onUp, content = content)
    } else {
        content()
    }
}

@Composable
private fun SignedInEntry(
    state: OnlineEntryState.SignedIn,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onJoin: () -> Unit,
    onChangeName: () -> Unit,
    onSignOut: () -> Unit
) {
    val pending = state.pending
    if (pending != null) {
        when (pending) {
            is PendingUi.Join -> when (pending.step) {
                PendingStep.Waiting -> Button(onClick = onResume) {
                    Text(stringResource(R.string.online_resume))
                }
                PendingStep.Checking -> Text(stringResource(R.string.online_join_checking))
                PendingStep.NoAnswer -> {
                    Text(stringResource(R.string.online_service_unreachable))
                    Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
                PendingStep.NotSaved -> {
                    Text(stringResource(R.string.online_sign_in_unreadable))
                    Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
            }
            is PendingUi.Cancel -> when (pending.step) {
                PendingStep.Checking -> Text(stringResource(R.string.online_cancel_checking))
                PendingStep.Waiting, PendingStep.NoAnswer -> {
                    Text(stringResource(R.string.online_cancel_unconfirmed))
                    Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
                PendingStep.NotSaved -> {
                    Text(stringResource(R.string.online_sign_in_unreadable))
                    Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
            }
        }
    } else {
        when (val game = state.game) {
            SignedInGame.Checking -> Text(stringResource(R.string.online_checking))
            SignedInGame.None -> Button(onClick = onJoin) {
                Text(stringResource(R.string.online_join_game))
            }
            SignedInGame.Removed -> {
                Text(stringResource(R.string.online_game_removed))
                Button(onClick = onJoin) { Text(stringResource(R.string.online_join_game)) }
            }
            SignedInGame.Expired -> {
                Text(stringResource(R.string.online_expired))
                Button(onClick = onJoin) { Text(stringResource(R.string.online_join_game)) }
            }
            SignedInGame.Cancelled -> {
                Text(stringResource(R.string.online_cancelled))
                Button(onClick = onJoin) { Text(stringResource(R.string.online_join_game)) }
            }
            SignedInGame.Unreachable -> {
                Text(stringResource(R.string.online_service_unreachable))
                Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
            is SignedInGame.Active -> {
                if (game.snapshot.state == Snapshot.State.Waiting) {
                    Text(stringResource(R.string.online_waiting))
                } else if (game.snapshot.state == Snapshot.State.AwaitingAutomatic) {
                    Text(stringResource(R.string.automatic_title))
                } else if (game.snapshot.state == Snapshot.State.AwaitingDraw) {
                    game.snapshot.pendingDraw?.let { offer ->
                        if (game.seat == offer.offerer) {
                            Text(stringResource(R.string.online_draw_waiting))
                        } else {
                            val side = if (offer.offerer == Side.White) {
                                R.string.side_white
                            } else {
                                R.string.side_black
                            }
                            Text(
                                stringResource(
                                    R.string.online_draw_offered,
                                    stringResource(side)
                                )
                            )
                        }
                    }
                } else {
                    game.snapshot.status(game.seat)?.let { GameStatus(it, game.snapshot.award) }
                }
                Button(onClick = onResume) { Text(stringResource(R.string.online_resume)) }
                if (game.snapshot.state == Snapshot.State.MatchOver) {
                    Button(onClick = onJoin) {
                        Text(stringResource(R.string.online_join_another_match))
                    }
                }
            }
        }
    }
    Button(onClick = onChangeName) { Text(stringResource(R.string.online_change_name)) }
    Button(onClick = onSignOut) { Text(stringResource(R.string.online_sign_out)) }
}

@Composable
fun OnlineNameScreen(
    state: OnlineNameState,
    onNameChange: (String) -> Unit,
    onSave: () -> Unit,
    onRetry: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            stringResource(
                if (state.firstSignIn) R.string.online_choose_name else R.string.online_change_name
            ),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall
        )
        OutlinedTextField(
            value = state.name,
            onValueChange = onNameChange,
            label = { Text(stringResource(R.string.online_name)) },
            supportingText = { Text(stringResource(R.string.online_name_rules)) },
            isError = state.error != null,
            enabled = !state.saving && !state.done,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        state.error?.let { error ->
            Text(
                stringResource(
                    when (error) {
                        NameFieldError.Taken -> R.string.online_name_taken
                        NameFieldError.Invalid -> R.string.online_invalid_name
                        NameFieldError.Unreachable -> R.string.online_service_unreachable
                    }
                ),
                Modifier.testTag("nameError").semantics { liveRegion = LiveRegionMode.Assertive }
            )
        }
        Button(onClick = onSave, enabled = !state.saving && !state.done) {
            Text(stringResource(R.string.online_save_name))
        }
        if (state.error == NameFieldError.Unreachable) {
            Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun OnlineEntryPreview() {
    CuteTheme {
        OnlineEntryScreen(
            OnlineEntryState.SignedIn("Ada", SignedInGame.None)
        )
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun OnlineNamePreview() {
    CuteTheme {
        OnlineNameScreen(OnlineNameState(true, "Ada"), {}, {}, {})
    }
}
