package md.alasdair.cute.onlinegame.data

import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import md.alasdair.cute.onlinegame.HttpsServiceTransport
import md.alasdair.cute.onlinegame.MatchmakingStore
import md.alasdair.cute.onlinegame.OnlineSeatStore
import md.alasdair.cute.onlinegame.PendingJoinStore
import md.alasdair.cute.onlinegame.PreferencesOnlineSeatStore
import md.alasdair.cute.onlinegame.SecureMatchmakingStore
import md.alasdair.cute.onlinegame.SecurePendingJoinStore
import md.alasdair.cute.onlinegame.ServiceTransport

/**
 * What [OnlineSeatRepository] is given in the app. The server address and the preassigned Seat
 * are operator tools, bound by each build type's `OnlineOperatorModule`.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class OnlineStoreModule {
    @Binds
    abstract fun bindSeatStore(store: PreferencesOnlineSeatStore): OnlineSeatStore

    @Binds
    abstract fun bindPendingJoinStore(store: SecurePendingJoinStore): PendingJoinStore

    @Binds
    abstract fun bindMatchmakingStore(store: SecureMatchmakingStore): MatchmakingStore

    @Binds
    abstract fun bindService(service: ClientOnlineGameService): OnlineGameService

    @Binds
    abstract fun bindTransport(transport: HttpsServiceTransport): ServiceTransport

    companion object {
        const val PREFERENCES_NAME = "online-play"
        const val PENDING_JOIN_FILE = "pending-join"
        const val PENDING_JOIN_KEY = "cute-pending-join"

        @Provides
        @Singleton
        fun provideMatchmakingStore(@ApplicationContext context: Context): SecureMatchmakingStore =
            SecureMatchmakingStore(
                context.noBackupFilesDir.resolve("matchmaking"),
                "cute-matchmaking"
            )

        @Provides
        @Singleton
        fun provideSeatStore(@ApplicationContext context: Context): PreferencesOnlineSeatStore =
            PreferencesOnlineSeatStore(
                context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE),
                context.dataDir.resolve("shared_prefs/$PREFERENCES_NAME.xml")
            )

        @Provides
        @Singleton
        fun providePendingJoinStore(@ApplicationContext context: Context): SecurePendingJoinStore =
            SecurePendingJoinStore(
                context.noBackupFilesDir.resolve(PENDING_JOIN_FILE),
                PENDING_JOIN_KEY
            )
    }
}
