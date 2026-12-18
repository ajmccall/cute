package md.alasdair.cute.ui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ProvideTextStyle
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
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
 * What a destination puts at the end of its top app bar, such as the online connection chip:
 * the destination's content fills it with [TopBarActions], and the bar shows it.
 */
@Stable
class TopBarSlot {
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

@Preview
@Composable
private fun CuteTopAppBarPreview() {
    CuteTheme { CuteTopAppBar(onUp = {}) }
}
