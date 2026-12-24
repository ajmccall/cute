package md.alasdair.cute.onlinegame

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import md.alasdair.cute.R
import md.alasdair.cute.ui.components.CuteIcons
import md.alasdair.cute.ui.components.outline
import md.alasdair.cute.ui.components.tapGuarded
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * Previous move and Next move (design: MoveArrows): two joined buttons that step the board
 * through this game's moves, as wide and as high as [modifier] makes them. Each keeps its place
 * when it is paused. Next move is live only while the player looks back, and is filled then, so
 * that the way forward stands out.
 */
@Composable
internal fun MoveArrows(
    previousLive: Boolean,
    nextLive: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val corner = CuteTheme.radii.sm
    Row(modifier) {
        MoveArrow(
            CuteIcons.Previous,
            stringResource(R.string.online_previous_move),
            previousLive,
            filled = false,
            RoundedCornerShape(topStart = corner, bottomStart = corner),
            onPrevious,
            Modifier.weight(1f)
        )
        MoveArrow(
            CuteIcons.Next,
            stringResource(R.string.online_next_move),
            nextLive,
            filled = nextLive,
            RoundedCornerShape(topEnd = corner, bottomEnd = corner),
            onNext,
            Modifier.weight(1f)
        )
    }
}

/** One arrow, [name]d for screen readers; paused, like every button, unless [live]. */
@Composable
private fun MoveArrow(
    icon: ImageVector,
    name: String,
    live: Boolean,
    filled: Boolean,
    shape: Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = CuteTheme.colors
    Box(
        modifier
            .fillMaxHeight()
            .clip(shape)
            .then(if (filled) Modifier.background(colors.ink) else Modifier)
            .outline(
                if (live) colors.ink else colors.disabledRule,
                CuteTheme.borders.rule,
                dashed = !live,
                shape
            )
            .tapGuarded()
            .clickable(enabled = live, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = name,
            Modifier.size(with(LocalDensity.current) { minOf(ARROW.toDp(), ARROW_LARGEST) }),
            tint = when {
                filled -> colors.onInk
                live -> colors.ink
                else -> colors.disabledInk
            }
        )
    }
}

/** The square a triangle is drawn in, which grows with the text size (design: MoveArrows). */
private val ARROW = 16.sp

/** The most it grows to, as the design draws it at 200% text (design: Largest text sizes). */
private val ARROW_LARGEST = 17.dp

@Preview
@Composable
private fun MoveArrowsPreview() {
    CuteTheme {
        val sizes = CuteTheme.sizes
        Row(
            Modifier.background(CuteTheme.colors.paper).padding(CuteTheme.spacing.space3),
            horizontalArrangement = Arrangement.spacedBy(CuteTheme.spacing.space4)
        ) {
            for ((previous, next) in listOf(
                true to false,
                true to true,
                false to true,
                false to false
            )) {
                MoveArrows(previous, next, {}, {}, Modifier.size(sizes.tapMin * 2, sizes.tapMin))
            }
        }
    }
}
