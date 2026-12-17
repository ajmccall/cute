package md.alasdair.cute

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlinx.serialization.Serializable
import md.alasdair.cute.ui.theme.CuteTheme

@Serializable private data object Home : NavKey

@Serializable private data object LocalBoard : NavKey

@Serializable private data object OnlineEntry : NavKey

@Serializable private data object OnlineName : NavKey

@Serializable private data object OnlineGame : NavKey

@Composable
fun CuteNavigation(
    local: @Composable () -> Unit,
    online: @Composable (resume: () -> Unit, chooseName: () -> Unit, up: () -> Unit) -> Unit,
    name: @Composable (done: () -> Unit) -> Unit,
    game: @Composable (backToEntry: () -> Unit) -> Unit
) {
    val backStack = rememberNavBackStack(Home)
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
            entry<LocalBoard> { DestinationWithUp({ backStack.removeLastOrNull() }, local) }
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
                    { game { backStack.removeLastOrNull() } }
                )
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DestinationWithUp(
    onUp: () -> Unit,
    content: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onUp, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.navigation_up)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)) {
            content()
        }
    }
}

@Preview
@Composable
private fun DestinationWithUpPreview() {
    CuteTheme { DestinationWithUp({}, { Text(stringResource(R.string.online_play)) }) }
}
