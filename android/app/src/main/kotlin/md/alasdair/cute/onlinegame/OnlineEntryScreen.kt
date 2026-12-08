package md.alasdair.cute.onlinegame

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import md.alasdair.cute.DestinationWithUp
import md.alasdair.cute.R

@Composable
fun OnlineEntryRoute(
    onResume: () -> Unit,
    viewModel: OnlineEntryViewModel = hiltViewModel(),
    onUp: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshOnReturn() }
    LaunchedEffect(state) {
        if (state is OnlineEntryState.Joined) {
            viewModel.joinedHandled()
            onResume()
        }
    }
    OnlineEntryScreen(state, onResume, viewModel::retry, viewModel::join, onUp)
}

@Composable
fun OnlineGameRoute(entry: OnlineEntryViewModel = hiltViewModel()) {
    val state by entry.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state) {
        if (state is OnlineEntryState.Joined) entry.joinedHandled()
    }
    if (state is OnlineEntryState.Ready) {
        val seat = (state as OnlineEntryState.Ready).seat
        val client = remember(seat.baseUrl) { OnlineServiceClient(seat.baseUrl) }
        val initialReply = remember(seat.gameId) { entry.joinSnapshots.take(seat.gameId) }
        val game = hiltViewModel<OnlineGameViewModel, OnlineGameViewModel.Factory>(
            key = seat.gameId,
            creationCallback = { factory ->
                factory.create(client, seat, entry.store, initialReply)
            }
        )
        OnlineGameScreen(game) { entry.removeConfirmedSeat(seat) }
    } else {
        OnlineEntryScreen(state, {}, entry::retry, entry::join)
    }
}

@Composable
fun OnlineEntryScreen(
    state: OnlineEntryState,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onJoin: (String) -> Unit = {},
    onUp: (() -> Unit)? = null
) {
    var joining by rememberSaveable { mutableStateOf(false) }
    var invite by remember { mutableStateOf("") }
    BackHandler(
        enabled =
        joining && (state == OnlineEntryState.NoSeat || state == OnlineEntryState.InvalidInvite)
    ) { joining = false }
    val content: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Text(stringResource(R.string.online_play))
            when (state) {
                OnlineEntryState.Checking -> Text(stringResource(R.string.online_checking))
                OnlineEntryState.NoSeat, OnlineEntryState.InvalidInvite -> {
                    if (state == OnlineEntryState.InvalidInvite) {
                        Text(stringResource(R.string.online_invalid_invite))
                    }
                    if (joining) {
                        OutlinedTextField(
                            value = invite,
                            onValueChange = { invite = it },
                            label = { Text(stringResource(R.string.online_invite)) }
                        )
                        Button(onClick = { onJoin(invite) }, enabled = invite.isNotBlank()) {
                            Text(stringResource(R.string.online_join))
                        }
                    } else {
                        Button(onClick = {
                            joining = true
                        }) { Text(stringResource(R.string.online_join_game)) }
                    }
                }
                OnlineEntryState.GameRemoved -> {
                    Text(stringResource(R.string.online_game_removed))
                    Button(onClick = {
                        joining = true
                        onRetry()
                    }) { Text(stringResource(R.string.online_join_game)) }
                }
                OnlineEntryState.PendingJoin -> Button(onClick = onRetry) {
                    Text(stringResource(R.string.online_resume))
                }
                OnlineEntryState.JoinChecking -> Text(stringResource(R.string.online_join_checking))
                OnlineEntryState.JoinDisconnected -> {
                    Text(stringResource(R.string.online_disconnected))
                    Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
                OnlineEntryState.Unreadable -> {
                    Text(stringResource(R.string.online_seat_unreadable))
                    Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
                is OnlineEntryState.Joined -> Text(stringResource(R.string.online_join_checking))
                is OnlineEntryState.Ready -> Button(onClick = onResume) {
                    Text(stringResource(R.string.online_resume))
                }
            }
        }
    }
    if (onUp != null) {
        DestinationWithUp(
            onUp = {
                if (joining &&
                    (state == OnlineEntryState.NoSeat || state == OnlineEntryState.InvalidInvite)
                ) {
                    joining = false
                } else {
                    onUp()
                }
            },
            content = content
        )
    } else {
        content()
    }
}
