package md.alasdair.cute.onlinegame

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import md.alasdair.cute.R
import md.alasdair.cute.ui.components.BodyText
import md.alasdair.cute.ui.components.ButtonKind
import md.alasdair.cute.ui.components.CuteButton
import md.alasdair.cute.ui.components.OutsideGameScreen
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * Waiting for an opponent (design 1.6, with the schema's copy): the headline, the explanation
 * that the search continues for up to 24 hours even after leaving, and Cancel waiting at the
 * bottom, paused in place until the connection is current (online-game#C32). The confirmed
 * target is the destination's title, “Match to {target}”, read with point units. Neither the
 * board nor the assigned colour is shown or announced before pairing. When the connection can't
 * be confirmed, Retry is the one next step above it.
 */
@Composable
internal fun WaitingForOpponent(connection: Connection, onCancel: () -> Unit, onRetry: () -> Unit) {
    OutsideGameScreen(
        headline = stringResource(R.string.online_waiting),
        buttons = {
            if (connection == Connection.Disconnected) {
                CuteButton(stringResource(R.string.retry), onRetry)
            }
            CuteButton(
                stringResource(R.string.online_cancel_waiting),
                onCancel,
                kind = ButtonKind.Secondary,
                paused = connection != Connection.Current
            )
        }
    ) {
        BodyText(stringResource(R.string.online_waiting_explanation))
        when (connection) {
            Connection.Checking -> BodyText(stringResource(R.string.online_checking))
            Connection.Disconnected -> BodyText(stringResource(R.string.online_disconnected))
            else -> Unit
        }
    }
}

/** A line about a Seat outside a game, in `button`, such as the resume block's headline. */
@Composable
internal fun SeatLine(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = CuteTheme.type.button, color = CuteTheme.colors.ink)
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun WaitingForOpponentPreview() {
    CuteTheme { WaitingForOpponent(Connection.Current, {}, {}) }
}
