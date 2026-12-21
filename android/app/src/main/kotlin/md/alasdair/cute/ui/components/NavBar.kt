package md.alasdair.cute.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.sp
import md.alasdair.cute.R
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * The bar at the top of every screen below Home (design: NavBar; home#C12): Material's top app
 * bar, 56 dp, on paper, with the platform's up arrow in a 48 dp target, tinted ink. Up goes one
 * level, as system back does; it never acts on the game. [title] is set in `button` and
 * [actions] hold the online connection chip.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CuteTopAppBar(
    onUp: () -> Unit,
    modifier: Modifier = Modifier,
    title: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {}
) {
    val colors = CuteTheme.colors
    TopAppBar(
        title = { ProvideTextStyle(CuteTheme.type.button, title) },
        modifier = modifier,
        navigationIcon = {
            IconButton(onClick = onUp, modifier = Modifier.size(CuteTheme.sizes.tapMin)) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.navigation_up)
                )
            }
        },
        actions = actions,
        expandedHeight = CuteTheme.sizes.navBar,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = colors.paper,
            scrolledContainerColor = colors.paper,
            navigationIconContentColor = colors.ink,
            titleContentColor = colors.ink,
            actionIconContentColor = colors.ink
        )
    )
}

/**
 * What a destination puts in its top app bar: its [title], such as Pass-and-play on the board,
 * and at the end [actions], such as the online connection chip. The destination's content fills
 * them with [TopBarTitle] and [TopBarActions], and the bar shows them.
 */
@Stable
class TopBarSlot {
    var title: String? by mutableStateOf(null)
    var spoken: String? by mutableStateOf(null)
    var actions: (@Composable RowScope.() -> Unit)? by mutableStateOf(null)
}

/** The top app bar slot of the destination this content is in, or none outside one. */
val LocalTopBarSlot = staticCompositionLocalOf<TopBarSlot?> { null }

/**
 * Shows [content] at the end of the destination's top app bar for as long as this is composed.
 * Outside a destination with a top app bar it shows nothing.
 */
@Composable
fun TopBarActions(content: @Composable RowScope.() -> Unit) {
    val slot = LocalTopBarSlot.current ?: return
    val latest by rememberUpdatedState(content)
    DisposableEffect(slot) {
        slot.actions = { latest() }
        onDispose { slot.actions = null }
    }
}

/**
 * Shows [title] as the destination's top app bar title, read as the screen's heading, for as
 * long as this is composed. Screen readers hear [spoken] instead when given, such as the
 * online match title with point units. Outside a destination with a top app bar it shows
 * nothing.
 */
@Composable
fun TopBarTitle(title: String, spoken: String? = null) {
    val slot = LocalTopBarSlot.current ?: return
    DisposableEffect(slot, title, spoken) {
        slot.title = title
        slot.spoken = spoken
        onDispose {
            if (slot.title == title) {
                slot.title = null
                slot.spoken = null
            }
        }
    }
}

/**
 * A destination's title in its top app bar: one line, read as the screen's heading. Like the
 * system bars it keeps its standard size at every font scale (design: Design values, Not
 * scaled), so the target stays whole at 200% text.
 */
@Composable
internal fun TopBarTitleText(title: String, spoken: String? = null) {
    val base = CuteTheme.type.button
    val fontScale = LocalDensity.current.fontScale
    Text(
        title,
        Modifier.testTag("title").semantics {
            heading()
            if (spoken != null) contentDescription = spoken
        },
        style = base.copy(fontSize = (base.fontSize.value / fontScale).sp),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Preview
@Composable
private fun CuteTopAppBarPreview() {
    CuteTheme { CuteTopAppBar(onUp = {}) }
}
