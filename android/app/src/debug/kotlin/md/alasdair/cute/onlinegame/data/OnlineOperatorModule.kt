package md.alasdair.cute.onlinegame.data

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import md.alasdair.cute.onlinegame.OnlineServiceClient
import org.json.JSONObject

/** The debug build's operator tool: the endpoint file streamed into the app's sandbox. */
@Module
@InstallIn(SingletonComponent::class)
object OnlineOperatorModule {
    @Provides
    fun provideServerAddress(@ApplicationContext context: Context): ServerAddressSource =
        OnlineEndpointFile(context.filesDir.resolve("online-endpoint.json"))
}

/** The server address an operator configured: `{"baseUrl":"https://<host>:<port>"}`. */
class OnlineEndpointFile(private val file: File) : ServerAddressSource {
    override fun read(): String =
        JSONObject(file.readText()).getString("baseUrl").also { OnlineServiceClient(it) }
}
