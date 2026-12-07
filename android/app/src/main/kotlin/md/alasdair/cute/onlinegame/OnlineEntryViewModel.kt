package md.alasdair.cute.onlinegame

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import md.alasdair.cute.localgame.data.IoDispatcher
import org.json.JSONObject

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

@Singleton
class OnlineJoinSnapshots @Inject constructor() {
    private var reply: ServiceReply.Game? = null

    @Synchronized fun remember(reply: ServiceReply.Game) {
        this.reply = reply
    }

    @Synchronized fun take(gameId: String): ServiceReply.Game? {
        val saved = reply?.takeIf { it.game.id == gameId }
        if (saved != null) reply = null
        return saved
    }
}

@HiltViewModel
class OnlineEntryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    val store: PreferencesOnlineSeatStore,
    @IoDispatcher private val dispatcher: CoroutineDispatcher,
    val joinSnapshots: OnlineJoinSnapshots = OnlineJoinSnapshots()
) : ViewModel() {
    private val pendingStore = SecurePendingJoinStore(
        context.noBackupFilesDir.resolve("pending-join"),
        "cute-pending-join"
    )
    private val state = MutableStateFlow<OnlineEntryState>(OnlineEntryState.Checking)
    val uiState = state.asStateFlow()
    private var busy = false

    init {
        load(resumePending = false)
    }

    fun retry() = load(resumePending = true)

    private fun load(resumePending: Boolean) {
        if (busy) return
        if (state.value == OnlineEntryState.GameRemoved) {
            startNewJoin()
            return
        }
        busy = true
        state.value = OnlineEntryState.Checking
        viewModelScope.launch {
            try {
                val pending = withContext(dispatcher) { pendingStore.load() }
                if (pending != null) {
                    if (resumePending) send(pending) else state.value = OnlineEntryState.PendingJoin
                } else {
                    val seat = withContext(dispatcher) {
                        val saved = store.load()
                        if (saved != null) {
                            saved
                        } else if (isDebug()) {
                            store.importPreassigned(context.filesDir.resolve("online-seat.json"))
                        } else {
                            null
                        }
                    }
                    state.value =
                        if (seat == null) OnlineEntryState.NoSeat else OnlineEntryState.Ready(seat)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.value = OnlineEntryState.Unreadable
            } finally {
                busy = false
            }
        }
    }

    fun refreshOnReturn() {
        if (state.value is OnlineEntryState.Ready) load(resumePending = false)
    }

    fun join(invite: String) {
        if (busy ||
            (
                state.value != OnlineEntryState.NoSeat &&
                    state.value != OnlineEntryState.InvalidInvite
                ) ||
            invite.isBlank()
        ) {
            return
        }
        busy = true
        state.value = OnlineEntryState.JoinChecking
        viewModelScope.launch {
            try {
                val pending = withContext(dispatcher) {
                    check(isDebug())
                    check(store.load() == null && pendingStore.load() == null)
                    val config =
                        JSONObject(context.filesDir.resolve("online-endpoint.json").readText())
                    val base = config.getString("baseUrl")
                    OnlineServiceClient(base)
                    val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
                    val credential = Base64.encodeToString(
                        bytes,
                        Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
                    )
                    PendingJoin(base, invite.trim(), credential).also { pendingStore.save(it) }
                }
                send(pending)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.value = OnlineEntryState.Unreadable
            } finally {
                busy = false
            }
        }
    }

    private fun startNewJoin() {
        busy = true
        state.value = OnlineEntryState.Checking
        viewModelScope.launch {
            try {
                withContext(dispatcher) {
                    val pending = checkNotNull(pendingStore.load())
                    store.clearRemoved(pending.baseUrl, pending.credential)
                    pendingStore.clear()
                }
                state.value = OnlineEntryState.NoSeat
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.value = OnlineEntryState.Unreadable
            } finally {
                busy = false
            }
        }
    }

    private suspend fun send(pending: PendingJoin) {
        state.value = OnlineEntryState.JoinChecking
        val reply = withContext(dispatcher) {
            OnlineServiceClient(pending.baseUrl).join(pending.invite, pending.credential)
        }
        when (reply) {
            is ServiceReply.Game -> if (reply.seat == "black" && reply.game.id.isNotBlank()) {
                val seat = OnlineSeat(pending.baseUrl, reply.game.id, pending.credential)
                withContext(dispatcher) {
                    store.save(seat)
                    pendingStore.clear()
                }
                joinSnapshots.remember(reply)
                state.value = OnlineEntryState.Joined(seat)
            } else {
                state.value = OnlineEntryState.JoinDisconnected
            }
            is ServiceReply.Error -> when {
                reply.status == 410 && reply.code == "gameRemoved" -> {
                    state.value = OnlineEntryState.GameRemoved
                }
                reply.status == 403 && reply.code == "inviteUnavailable" -> {
                    withContext(dispatcher) { pendingStore.clear() }
                    state.value = OnlineEntryState.InvalidInvite
                }
                else -> state.value = OnlineEntryState.JoinDisconnected
            }
            ServiceReply.Uncertain -> state.value = OnlineEntryState.JoinDisconnected
        }
    }

    fun removeConfirmedSeat(seat: OnlineSeat) {
        if (busy) return
        busy = true
        state.value = OnlineEntryState.Checking
        viewModelScope.launch {
            try {
                withContext(dispatcher) { store.clearRemoved(seat.baseUrl, seat.credential) }
                state.value = OnlineEntryState.NoSeat
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.value = OnlineEntryState.Unreadable
            } finally {
                busy = false
            }
        }
    }

    fun joinedHandled() {
        val joined = state.value as? OnlineEntryState.Joined ?: return
        state.value = OnlineEntryState.Ready(joined.seat)
    }

    private fun isDebug() = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
}

sealed interface OnlineEntryState {
    data object Checking : OnlineEntryState
    data object NoSeat : OnlineEntryState
    data object Unreadable : OnlineEntryState
    data object PendingJoin : OnlineEntryState
    data object JoinChecking : OnlineEntryState
    data object JoinDisconnected : OnlineEntryState
    data object InvalidInvite : OnlineEntryState
    data object GameRemoved : OnlineEntryState
    data class Ready(val seat: OnlineSeat) : OnlineEntryState
    data class Joined(val seat: OnlineSeat) : OnlineEntryState
}
