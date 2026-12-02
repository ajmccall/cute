package md.alasdair.cute

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlinx.serialization.Serializable

@Serializable private data object LocalBoard : NavKey

@Serializable private data object OnlineEntry : NavKey

@Serializable private data object OnlineGame : NavKey

@Composable
fun CuteNavigation(
    local: @Composable (() -> Unit) -> Unit,
    online: @Composable (() -> Unit) -> Unit,
    game: @Composable () -> Unit
) {
    val backStack = rememberNavBackStack(LocalBoard)
    NavDisplay(
        backStack = backStack,
        onBack = { if (backStack.size > 1) backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator()
        ),
        entryProvider = entryProvider {
            entry<LocalBoard> { local { backStack.add(OnlineEntry) } }
            entry<OnlineEntry> { online { backStack.add(OnlineGame) } }
            entry<OnlineGame> { game() }
        }
    )
}
