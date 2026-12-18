package md.alasdair.cute.onlinegame

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import md.alasdair.cute.R
import md.alasdair.cute.chess.Side
import md.alasdair.cute.ui.components.BodyText
import md.alasdair.cute.ui.components.ButtonKind
import md.alasdair.cute.ui.components.CuteButton
import md.alasdair.cute.ui.components.OutsideGameScreen
import md.alasdair.cute.ui.components.RuledBlock
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * Waiting for an opponent (design 1.6, with the schema's copy): the headline, your Seat's
 * colour and captured name between rules, and Cancel waiting at the bottom, paused in place
 * until the connection is current. When the connection can't be confirmed, Retry is the one
 * next step above it.
 */
@Composable
internal fun WaitingForOpponent(
    seat: Side,
    name: String?,
    connection: Connection,
    onCancel: () -> Unit,
    onRetry: () -> Unit
) {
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
        if (name != null) {
            RuledBlock {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space4),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SeatSwatch(seat, CuteTheme.sizes.cubeStrip)
                    SeatLine(
                        stringResource(R.string.online_waiting_identity, sideName(seat), name),
                        Modifier.weight(1f)
                    )
                }
            }
        }
        when (connection) {
            Connection.Checking -> BodyText(stringResource(R.string.online_checking))
            Connection.Disconnected -> BodyText(stringResource(R.string.online_disconnected))
            else -> Unit
        }
    }
}

/** A line about a Seat outside a game, in `button`, such as “You are Black · Grace”. */
@Composable
internal fun SeatLine(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = CuteTheme.type.button, color = CuteTheme.colors.ink)
}

/** A Seat's colour as the design draws it: a square of [side]'s colour in a 2 ink border. */
@Composable
internal fun SeatSwatch(side: Side, size: Dp, modifier: Modifier = Modifier) {
    val colors = CuteTheme.colors
    Box(
        modifier
            .size(size)
            .background(if (side == Side.White) colors.white else colors.ink)
            .border(CuteTheme.borders.ruleStrong, colors.ink)
    )
}

@Composable
internal fun sideName(side: Side) =
    stringResource(if (side == Side.White) R.string.side_white else R.string.side_black)

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun WaitingForOpponentPreview() {
    CuteTheme { WaitingForOpponent(Side.Black, "Grace", Connection.Current, {}, {}) }
}
