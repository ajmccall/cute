package md.alasdair.cute.onlinegame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import md.alasdair.cute.R
import md.alasdair.cute.game.ActionButton
import md.alasdair.cute.game.ButtonGroup
import md.alasdair.cute.game.MoreButton
import md.alasdair.cute.game.MoreState
import md.alasdair.cute.game.actionWidth
import md.alasdair.cute.game.actionsNeedColumn
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * The actions row (online-game#C36): Offer draw, live only as online-game#C51 allows and reading
 * Draw offered while your offer is open, Resign, live on either player's turn while nothing
 * waits, each otherwise paused in place, More, always live, and the move [arrows]. As [columns]
 * of full-width buttons at the largest text sizes, the arrows come first in a row of their own.
 * Once the game is over only the arrows stay, where they were. Offer draw sends at once.
 * Offer draw and Resign become new controls whenever they change, so a touch already on one
 * can't act on it (local-game#C32).
 */
@Composable
internal fun OnlineActionsRow(
    view: OnlineBoardView,
    columns: Boolean,
    onOfferDraw: () -> Unit,
    onResign: () -> Unit,
    more: MoreState,
    arrows: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier
) {
    val sizes = CuteTheme.sizes
    val minHeight = if (columns) sizes.buttonH else sizes.tapMin
    val offerDraw: @Composable (Modifier) -> Unit = { buttonModifier ->
        key(view.offerDrawLive) {
            ActionButton(
                stringResource(
                    if (view.drawOfferOpen) {
                        R.string.online_draw_open
                    } else {
                        R.string.online_offer_draw
                    }
                ),
                onOfferDraw,
                buttonModifier,
                enabled = view.offerDrawLive,
                minHeight = minHeight
            )
        }
    }
    val resign: @Composable (Modifier) -> Unit = { buttonModifier ->
        key(view.resignLive) {
            ActionButton(
                stringResource(R.string.resign),
                onResign,
                buttonModifier,
                enabled = view.resignLive,
                minHeight = minHeight
            )
        }
    }
    val moreButton: @Composable (Modifier) -> Unit = { buttonModifier ->
        MoreButton(more, buttonModifier, minHeight)
    }
    val gap = CuteTheme.spacing.space2
    if (columns) {
        Column(modifier.testTag("actions"), verticalArrangement = Arrangement.spacedBy(gap)) {
            arrows(Modifier.fillMaxWidth().height(minHeight))
            if (!view.gameOver) ButtonGroup(true, listOf(offerDraw, resign, moreButton))
        }
        return
    }
    BoxWithConstraints(modifier.fillMaxWidth().testTag("actions")) {
        val widths = onlineActionWidths(maxWidth)
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(gap, Alignment.End)
        ) {
            if (!view.gameOver && widths != null) {
                // The rest of the row, so that the arrows never give way to a rounded pixel.
                offerDraw(Modifier.weight(1f).fillMaxHeight())
                resign(Modifier.width(widths.resign).fillMaxHeight())
                moreButton(Modifier.width(widths.more).fillMaxHeight())
            }
            arrows(Modifier.width(sizes.tapMin * 2).heightIn(min = minHeight).fillMaxHeight())
        }
    }
}

/** How wide Resign and More are in the row. Offer draw takes the rest beside the arrows. */
private class OnlineActionWidths(val resign: Dp, val more: Dp)

/**
 * The widths of the game actions in a [row] of that width (design: Layout specification): More
 * is `more-width`, and Offer draw and Resign share what the arrows and the gaps leave 3 to 2.
 * Each is at least as wide as its longest label needs on one line, whether or not a draw offer is
 * open. Null when they can't all fit, so they need columns.
 */
@Composable
private fun onlineActionWidths(row: Dp): OnlineActionWidths? {
    val sizes = CuteTheme.sizes
    val (offerDraw, resign, moreLabel) = onlineActionLabels().map { actionWidth(it) }
    val more = maxOf(sizes.moreWidth, moreLabel)
    val shared = row - more - sizes.tapMin * 2 - CuteTheme.spacing.space2 * 3
    if (offerDraw + resign > shared) return null
    return OnlineActionWidths((shared * 2 / 5).coerceIn(resign, shared - offerDraw), more)
}

/**
 * The longest each online game action reads, in their order (online-game, Interface text:
 * offerDraw), so the layout is the same whether or not a draw offer is open.
 */
@Composable
private fun onlineActionLabels() =
    listOf(R.string.online_draw_open, R.string.resign, R.string.more).map { stringResource(it) }

/**
 * Whether the online game actions go full width, one under another, on a screen this [width]:
 * once they don't fit three equal buttons in a row, or one row with the arrows. The strips take
 * two lines from the same text size, so that captures have a line of their own as soon as they
 * may need it (online-game#C40).
 */
@Composable
internal fun onlineActionsNeedColumns(width: Dp): Boolean =
    actionsNeedColumn(onlineActionLabels(), width) ||
        onlineActionWidths(width - CuteTheme.spacing.space3 * 2) == null

/** The game actions side by side, as high as the actions row, measured and never drawn. */
@Composable
internal fun OnlineActionsRowTemplate() {
    ButtonGroup(
        columns = false,
        onlineActionLabels().map { label -> { modifier -> ActionButton(label, {}, modifier) } }
    )
}
