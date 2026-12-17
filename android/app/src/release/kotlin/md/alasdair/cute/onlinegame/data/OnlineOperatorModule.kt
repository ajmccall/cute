package md.alasdair.cute.onlinegame.data

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** A release build has no operator tools: no server address. */
@Module
@InstallIn(SingletonComponent::class)
object OnlineOperatorModule {
    @Provides
    fun provideServerAddress(): ServerAddressSource =
        ServerAddressSource { error("This build has no server address") }
}
