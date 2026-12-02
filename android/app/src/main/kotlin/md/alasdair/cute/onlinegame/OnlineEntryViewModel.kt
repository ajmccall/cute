package md.alasdair.cute.onlinegame

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import md.alasdair.cute.localgame.data.IoDispatcher

@Module
@InstallIn(SingletonComponent::class)
object OnlineStoreModule {
    const val PREFERENCES_NAME = "online-play"

    @Provides
    @Singleton
    fun provideStore(@ApplicationContext context: Context): PreferencesOnlineSeatStore =
        PreferencesOnlineSeatStore(
            context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE),
            context.dataDir.resolve("shared_prefs/$PREFERENCES_NAME.xml")
        )
}

@HiltViewModel
class OnlineEntryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    val store: PreferencesOnlineSeatStore,
    @IoDispatcher private val dispatcher: CoroutineDispatcher
) : ViewModel() {
    private val state = MutableStateFlow<OnlineEntryState>(OnlineEntryState.Checking)
    val uiState = state.asStateFlow()

    init {
        retry()
    }

    fun retry() {
        state.value = OnlineEntryState.Checking
        viewModelScope.launch {
            try {
                val seat = withContext(dispatcher) {
                    val saved = store.load()
                    if (saved != null) {
                        saved
                    } else if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE !=
                        0
                    ) {
                        store.importPreassigned(context.filesDir.resolve("online-seat.json"))
                    } else {
                        null
                    }
                }
                state.value =
                    if (seat == null) OnlineEntryState.NoSeat else OnlineEntryState.Ready(seat)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.value = OnlineEntryState.Unreadable
            }
        }
    }
}

sealed interface OnlineEntryState {
    data object Checking : OnlineEntryState
    data object NoSeat : OnlineEntryState
    data object Unreadable : OnlineEntryState
    data class Ready(val seat: OnlineSeat) : OnlineEntryState
}
