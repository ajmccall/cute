package md.alasdair.cute.onlinegame.data

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import md.alasdair.cute.onlinegame.OnlineSeat

/** A release build has no operator tools: no server address, and no preassigned Seat. */
@Module
@InstallIn(SingletonComponent::class)
object OnlineOperatorModule {
    @Provides
    fun provideServerAddress(): ServerAddressSource =
        ServerAddressSource { error("This build has no server address") }

    @Provides
    fun providePreassignedSeat(): PreassignedSeatSource = object : PreassignedSeatSource {
        override fun read(): OnlineSeat? = null

        override fun discard() = Unit
    }
}
