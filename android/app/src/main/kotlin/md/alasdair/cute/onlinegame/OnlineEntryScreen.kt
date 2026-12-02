package md.alasdair.cute.onlinegame

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import md.alasdair.cute.R

@Composable
fun OnlineEntryRoute(onResume: () -> Unit, viewModel: OnlineEntryViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    OnlineEntryScreen(state, onResume, viewModel::retry)
}

@Composable
fun OnlineGameRoute(entry: OnlineEntryViewModel = hiltViewModel()) {
    val state by entry.uiState.collectAsStateWithLifecycle()
    if (state is OnlineEntryState.Ready) {
        val seat = (state as OnlineEntryState.Ready).seat
        val client = remember(seat.baseUrl) { OnlineServiceClient(seat.baseUrl) }
        val game = hiltViewModel<OnlineGameViewModel, OnlineGameViewModel.Factory>(
            creationCallback = { factory -> factory.create(client, seat, entry.store) }
        )
        OnlineGameScreen(game)
    } else {
        OnlineEntryScreen(state, {}, entry::retry)
    }
}

@Composable
fun OnlineEntryScreen(state: OnlineEntryState, onResume: () -> Unit, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Text(stringResource(R.string.online_play))
        when (state) {
            OnlineEntryState.Checking -> Text(stringResource(R.string.online_checking))
            OnlineEntryState.NoSeat -> Text(stringResource(R.string.online_no_seat))
            OnlineEntryState.Unreadable -> {
                Text(stringResource(R.string.online_seat_unreadable))
                Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
            is OnlineEntryState.Ready -> Button(onClick = onResume) {
                Text(stringResource(R.string.online_resume))
            }
        }
    }
}
