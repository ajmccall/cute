package md.alasdair.cute.localgame

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import md.alasdair.cute.ui.components.ButtonKind
import md.alasdair.cute.ui.components.CuteButton
import md.alasdair.cute.ui.theme.CuteTheme

/** The one next step on the game screen: a primary [CuteButton], paused unless [enabled]. */
@Composable
internal fun NextStepButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    minHeight: Dp = CuteTheme.sizes.buttonH
) = CuteButton(
    text,
    onClick,
    modifier,
    kind = ButtonKind.Primary,
    paused = !enabled,
    minHeight = minHeight,
    horizontalPadding = CuteTheme.spacing.space2
)

/**
 * A game action or second choice on the game screen: a secondary [CuteButton] at least the
 * touch target high, narrow enough for a row of three or four, paused unless [enabled].
 */
@Composable
internal fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    minHeight: Dp = CuteTheme.sizes.tapMin
) = CuteButton(
    text,
    onClick,
    modifier,
    kind = ButtonKind.Secondary,
    paused = !enabled,
    minHeight = minHeight,
    horizontalPadding = CuteTheme.spacing.space1
)
