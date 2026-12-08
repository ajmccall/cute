package md.alasdair.cute.onlinegame.data

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.nio.file.Files
import md.alasdair.cute.onlinegame.OnlineSeat
import md.alasdair.cute.onlinegame.OnlineServiceClient
import org.json.JSONObject

/** The debug build's operator tools: files an operator streams into the app's sandbox. */
@Module
@InstallIn(SingletonComponent::class)
object OnlineOperatorModule {
    @Provides
    fun provideServerAddress(@ApplicationContext context: Context): ServerAddressSource =
        OnlineEndpointFile(context.filesDir.resolve("online-endpoint.json"))

    @Provides
    fun providePreassignedSeat(@ApplicationContext context: Context): PreassignedSeatSource =
        PreassignedSeatFile(context.filesDir.resolve("online-seat.json"))
}

/** The server address an operator configured: `{"baseUrl":"https://<host>:<port>"}`. */
class OnlineEndpointFile(private val file: File) : ServerAddressSource {
    override fun read(): String =
        JSONObject(file.readText()).getString("baseUrl").also { OnlineServiceClient(it) }
}

/** A preassigned Seat's private input. It is removed only once the Seat is saved. */
class PreassignedSeatFile(private val file: File) : PreassignedSeatSource {
    override fun read(): OnlineSeat? {
        if (Files.notExists(file.toPath())) return null
        val input = JSONObject(file.readText())
        val seat = OnlineSeat(
            input.getString("baseUrl"),
            input.getString("gameId"),
            input.getString("credential")
        )
        require(seat.gameId.isNotBlank() && seat.credential.isNotBlank())
        OnlineServiceClient(seat.baseUrl)
        return seat
    }

    override fun discard() = check(file.delete()) { "Could not remove provisioning input" }
}
