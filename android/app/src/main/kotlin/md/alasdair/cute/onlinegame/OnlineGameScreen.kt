package md.alasdair.cute.onlinegame

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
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
fun OnlineGameScreen(viewModel: OnlineGameViewModel) {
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
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (state.actionRejected) Text(stringResource(R.string.online_action_rejected))
        when (state.connection) {
            Connection.Checking -> Text(stringResource(R.string.online_checking))
            Connection.ActionPending -> Text(stringResource(R.string.online_action_checking))
            Connection.Disconnected -> {
                Text(stringResource(R.string.online_disconnected))
                if (state.game != null) Text(stringResource(R.string.online_last_confirmed))
                Button(onClick = viewModel::retry) { Text(stringResource(R.string.retry)) }
            }
            Connection.Current -> Unit
        }
        val game = state.game
        val seat = state.seat
        if (game?.state == "waiting") {
            Text(stringResource(R.string.online_waiting))
        }
        if (game?.fen != null && seat != null) {
            OnlineBoard(game, seat, state.connection == Connection.Current, viewModel::move)
        }
    }
}
