package md.alasdair.cute.game

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import md.alasdair.cute.R
import md.alasdair.cute.ui.components.focusInPlace
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * Whether More is [open] on a game screen, kept across recreation. Done and Back close it with
 * [done], which returns focus to More where it is (local-game#C33); an action in it that leaves
 * the board closes it with [close].
 */
@Stable
internal class MoreState(open: Boolean) {
    var open by mutableStateOf(open)
        private set

    /** Focus for the More button, which takes it back when the sheet closes. */
    val focus = FocusRequester()

    var closed by mutableIntStateOf(0)
        private set

    fun show() {
        open = true
    }

    fun done() {
        open = false
        closed++
    }

    fun close() {
        open = false
    }

    companion object {
        val Saver = Saver<MoreState, Boolean>(save = { it.open }, restore = { MoreState(it) })
    }
}

/** A [MoreState] for this game screen, closed at first. */
@Composable
internal fun rememberMore(): MoreState {
    val more = rememberSaveable(saver = MoreState.Saver) { MoreState(false) }
    LaunchedEffect(more.closed) { if (more.closed > 0) more.focus.requestFocus() }
    return more
}

/** More, which opens the sheet and takes focus back, where it is, when it closes. */
@Composable
internal fun MoreButton(
    more: MoreState?,
    modifier: Modifier = Modifier,
    minHeight: Dp = CuteTheme.sizes.tapMin
) = ActionButton(
    stringResource(R.string.more),
    { more?.show() },
    if (more == null) modifier else modifier.focusRequester(more.focus).focusInPlace(),
    minHeight = minHeight
)
