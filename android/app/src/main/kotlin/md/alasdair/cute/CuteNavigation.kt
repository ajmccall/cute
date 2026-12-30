package md.alasdair.cute

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlinx.serialization.Serializable
import md.alasdair.cute.ui.components.CuteTopAppBar
import md.alasdair.cute.ui.components.LocalTopBarSlot
import md.alasdair.cute.ui.components.TopBarSlot
import md.alasdair.cute.ui.components.TopBarTitleText
import md.alasdair.cute.ui.theme.CuteTheme

@Serializable private data object Home : NavKey

@Serializable private data object LocalBoard : NavKey

@Serializable private data object OnlineEntry : NavKey

@Serializable private data object OnlineName : NavKey

@Serializable private data object OnlineGame : NavKey

@Composable
fun CuteNavigation(
    local: @Composable (home: () -> Unit) -> Unit,
    online: @Composable (resume: () -> Unit, chooseName: () -> Unit, up: () -> Unit) -> Unit,
    name: @Composable (done: () -> Unit) -> Unit,
    game: @Composable (backToEntry: () -> Unit, chooseName: () -> Unit, home: () -> Unit) -> Unit
) {
    val backStack = rememberNavBackStack(Home)
    val home = { while (backStack.size > 1) backStack.removeLastOrNull() }
    NavDisplay(
        backStack = backStack,
        onBack = { if (backStack.size > 1) backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator()
        ),
        entryProvider = entryProvider {
            entry<Home> {
                HomeScreen(
                    onLocal = { backStack.add(LocalBoard) },
                    onOnline = { backStack.add(OnlineEntry) }
                )
            }
            entry<LocalBoard> {
                DestinationWithUp(
                    { backStack.removeLastOrNull() },
                    { local(home) }
                )
            }
            entry<OnlineEntry> {
                online(
                    { backStack.add(OnlineGame) },
                    { backStack.add(OnlineName) },
                    { backStack.removeLastOrNull() }
                )
            }
            entry<OnlineName> {
                DestinationWithUp(
                    { backStack.removeLastOrNull() },
                    { name { backStack.removeLastOrNull() } }
                )
            }
            entry<OnlineGame> {
                DestinationWithUp(
                    { backStack.removeLastOrNull() },
                    {
                        game(
                            { backStack.removeLastOrNull() },
                            { backStack.add(OnlineName) },
                            home
                        )
                    }
                )
            }
        }
    )
}

/**
 * A destination below Home, under the app's top bar with its up arrow (home#C12). Its content
 * can give the bar a [TopBarTitle] and put [TopBarActions] at its end.
 */
@Composable
internal fun DestinationWithUp(
    onUp: () -> Unit,
    content: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val slot = remember { TopBarSlot() }
    Scaffold(
        modifier = modifier,
        topBar = {
            CuteTopAppBar(
                onUp = onUp,
                title = { slot.title?.let { TopBarTitleText(it, slot.spoken) } },
                actions = { slot.actions?.invoke(this) }
            )
        }
    ) { innerPadding ->
        Box(Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)) {
            CompositionLocalProvider(LocalTopBarSlot provides slot) { content() }
        }
    }
}

@Preview
@Composable
private fun DestinationWithUpPreview() {
    CuteTheme { DestinationWithUp({}, { Text(stringResource(R.string.online_play)) }) }
}
