package md.alasdair.cute.onlinegame.data

import javax.inject.Inject
import md.alasdair.cute.onlinegame.CancelReply
import md.alasdair.cute.onlinegame.NameReply
import md.alasdair.cute.onlinegame.OnlineAction
import md.alasdair.cute.onlinegame.OnlineServiceClient
import md.alasdair.cute.onlinegame.OnlineTarget
import md.alasdair.cute.onlinegame.ServiceReply
import md.alasdair.cute.onlinegame.ServiceTransport
import md.alasdair.cute.onlinegame.SessionReply

/** This phone's route to the online game service. Its calls block: never the main thread. */
interface OnlineGameService {
    fun exchange(baseUrl: String, idToken: String, nonce: String): SessionReply

    fun signOut(baseUrl: String, playerToken: String)

    fun lookup(baseUrl: String, playerToken: String): ServiceReply

    fun setName(baseUrl: String, playerToken: String, name: String): NameReply

    fun matchmake(
        baseUrl: String,
        playerToken: String,
        joinId: String,
        target: OnlineTarget
    ): ServiceReply

    fun cancelWaiting(baseUrl: String, playerToken: String, cancelId: String): CancelReply

    fun act(baseUrl: String, playerToken: String, action: OnlineAction): ServiceReply
}

/** The service over HTTPS at the Player's configured address, authenticated by Player token. */
class ClientOnlineGameService @Inject constructor(private val transport: ServiceTransport) :
    OnlineGameService {
    override fun exchange(baseUrl: String, idToken: String, nonce: String): SessionReply =
        client(baseUrl).session(idToken, nonce)

    override fun signOut(baseUrl: String, playerToken: String) =
        client(baseUrl).signOut(playerToken)

    override fun lookup(baseUrl: String, playerToken: String): ServiceReply =
        client(baseUrl).lookup(playerToken)

    override fun setName(baseUrl: String, playerToken: String, name: String): NameReply =
        client(baseUrl).setName(playerToken, name)

    override fun matchmake(
        baseUrl: String,
        playerToken: String,
        joinId: String,
        target: OnlineTarget
    ): ServiceReply = client(baseUrl).matchmake(playerToken, joinId, target)

    override fun cancelWaiting(
        baseUrl: String,
        playerToken: String,
        cancelId: String
    ): CancelReply = client(baseUrl).cancelWaiting(playerToken, cancelId)

    override fun act(baseUrl: String, playerToken: String, action: OnlineAction): ServiceReply =
        client(baseUrl).move(playerToken, action)

    private fun client(baseUrl: String) = OnlineServiceClient(baseUrl, transport)
}
