package md.alasdair.cute.onlinegame

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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

/**
 * The name on a player strip of the online board (design: PlayerStrip; online-game#C32): the
 * Seat's colour square and its name in `label`, uppercase as the design sets it. A name too
 * long for the first line wraps onto the second and is never cut short; screen readers hear
 * [spoken], such as “Grace is Black” or “You, White”.
 */
@Composable
internal fun StripName(side: Side, shown: String, spoken: String, modifier: Modifier = Modifier) {
    val style = CuteTheme.type.label
    // The colour square sits on the name's first line, also when a long name wraps.
    val firstLine = with(LocalDensity.current) { (style.fontSize * style.lineHeight.value).toDp() }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = CuteTheme.sizes.stripH)
            .padding(horizontal = CuteTheme.spacing.space3),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space2)) {
            Box(Modifier.height(firstLine), contentAlignment = Alignment.Center) {
                SeatSwatch(side, STRIP_SWATCH)
            }
            Text(
                shown.uppercase(),
                Modifier.weight(1f).semantics { contentDescription = spoken },
                style = style,
                color = CuteTheme.colors.ink
            )
        }
    }
}

/** The opponent's strip name: their captured name and colour, or their colour alone. */
@Composable
internal fun OpponentStripName(side: Side, name: String?, modifier: Modifier = Modifier) {
    val text = name?.let { stringResource(R.string.online_opponent_identity, it, sideName(side)) }
        ?: sideName(side)
    StripName(side, text, text, modifier)
}

/** This phone's strip name: You, announced with your colour. */
@Composable
internal fun YourStripName(side: Side, modifier: Modifier = Modifier) {
    StripName(
        side,
        stringResource(R.string.online_you),
        stringResource(R.string.online_you_spoken, sideName(side)),
        modifier
    )
}

@Composable
internal fun sideName(side: Side) =
    stringResource(if (side == Side.White) R.string.side_white else R.string.side_black)

/** The design's 10 colour square on a strip (PlayerStrip). */
private val STRIP_SWATCH = 10.dp

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun WaitingForOpponentPreview() {
    CuteTheme { WaitingForOpponent(Side.Black, "Grace", Connection.Current, {}, {}) }
}

@Preview(widthDp = 360)
@Composable
private fun StripNamePreview() {
    CuteTheme { OpponentStripName(Side.Black, "Bartholomew Ashworth") }
}
