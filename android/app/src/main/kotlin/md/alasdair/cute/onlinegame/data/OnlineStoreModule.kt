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
import md.alasdair.cute.onlinegame.PendingActionStore
import md.alasdair.cute.onlinegame.PendingRequestStore
import md.alasdair.cute.onlinegame.PlayerSignInStore
import md.alasdair.cute.onlinegame.SecurePendingActionStore
import md.alasdair.cute.onlinegame.SecurePendingRequestStore
import md.alasdair.cute.onlinegame.SecurePlayerSignInStore
import md.alasdair.cute.onlinegame.ServiceTransport

/**
 * What [OnlinePlayerRepository] is given in the app. The server address is an operator tool,
 * bound by each build type's `OnlineOperatorModule`; Google sign-in uses Credential Manager with
 * the locally configured web client ID.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class OnlineStoreModule {
    @Binds
    abstract fun bindSignInStore(store: SecurePlayerSignInStore): PlayerSignInStore

    @Binds
    abstract fun bindPendingRequestStore(store: SecurePendingRequestStore): PendingRequestStore

    @Binds
    abstract fun bindPendingActionStore(store: SecurePendingActionStore): PendingActionStore

    @Binds
    abstract fun bindService(service: ClientOnlineGameService): OnlineGameService

    @Binds
    abstract fun bindTransport(transport: HttpsServiceTransport): ServiceTransport

    @Binds
    abstract fun bindGoogleSignIn(signIn: CredentialManagerGoogleSignIn): GoogleSignIn

    companion object {
        const val SIGN_IN_FILE = "player-sign-in"
        const val SIGN_IN_KEY = "cute-player-sign-in"
        const val PENDING_REQUEST_FILE = "player-request"
        const val PENDING_REQUEST_KEY = "cute-player-request"
        const val PENDING_ACTION_FILE = "player-action"
        const val PENDING_ACTION_KEY = "cute-player-action"

        @Provides
        @Singleton
        fun provideSignInStore(@ApplicationContext context: Context): SecurePlayerSignInStore =
            SecurePlayerSignInStore(
                context.noBackupFilesDir.resolve(SIGN_IN_FILE),
                SIGN_IN_KEY
            )

        @Provides
        @Singleton
        fun providePendingRequestStore(
            @ApplicationContext context: Context
        ): SecurePendingRequestStore = SecurePendingRequestStore(
            context.noBackupFilesDir.resolve(PENDING_REQUEST_FILE),
            PENDING_REQUEST_KEY
        )

        @Provides
        @Singleton
        fun providePendingActionStore(
            @ApplicationContext context: Context
        ): SecurePendingActionStore = SecurePendingActionStore(
            context.noBackupFilesDir.resolve(PENDING_ACTION_FILE),
            PENDING_ACTION_KEY
        )
    }
}
