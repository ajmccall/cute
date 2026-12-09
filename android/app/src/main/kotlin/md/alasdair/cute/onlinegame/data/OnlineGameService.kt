package md.alasdair.cute.onlinegame.data

import javax.inject.Inject
import md.alasdair.cute.onlinegame.CancelReply
import md.alasdair.cute.onlinegame.MatchmakingJoin
import md.alasdair.cute.onlinegame.MoveAction
import md.alasdair.cute.onlinegame.OnlineSeat
import md.alasdair.cute.onlinegame.OnlineServiceClient
import md.alasdair.cute.onlinegame.PendingJoin
import md.alasdair.cute.onlinegame.ServiceReply
import md.alasdair.cute.onlinegame.ServiceTransport

/** This phone's route to the online game service. Its calls block: never the main thread. */
interface OnlineGameService {
    /** Sends a Pending join. Sending the same one again is answered as the first was. */
    fun join(pending: PendingJoin): JoinResult

    fun associate(seat: OnlineSeat, installation: String): ServiceReply

    fun matchmake(pending: MatchmakingJoin): JoinResult

    fun cancelWaiting(seat: OnlineSeat, cancelId: String): CancelReply

    fun game(seat: OnlineSeat): ServiceReply

    fun act(seat: OnlineSeat, action: MoveAction): ServiceReply
}

/** What the service said to a Pending join. */
sealed interface JoinResult {
    /** The Seat is this phone's. [reply] is the Game as the service confirmed it. */
    data class Joined(val seat: OnlineSeat, val reply: ServiceReply.Game) : JoinResult

    /** The Invite can't be used, and never will be for this Pending join. */
    data object Refused : JoinResult

    /** The Game the Pending join claimed a Seat in has been removed. */
    data object Removed : JoinResult

    data object Expired : JoinResult

    /** Nothing that settles the join: it may or may not have reached the service. */
    data object NoAnswer : JoinResult
}

/** The service over HTTPS, at each Seat's or Pending join's own address. */
class ClientOnlineGameService @Inject constructor(private val transport: ServiceTransport) :
    OnlineGameService {
    override fun join(pending: PendingJoin): JoinResult {
        val reply = client(pending.baseUrl).join(pending.invite, pending.credential)
        return when {
            reply is ServiceReply.Game && reply.seat == "black" && reply.game.id.isNotBlank() ->
                JoinResult.Joined(
                    OnlineSeat(pending.baseUrl, reply.game.id, pending.credential),
                    reply
                )
            reply is ServiceReply.Error &&
                reply.status == 403 &&
                reply.code == "inviteUnavailable" -> JoinResult.Refused
            reply is ServiceReply.Error && reply.status == 410 && reply.code == "gameRemoved" ->
                JoinResult.Removed
            else -> JoinResult.NoAnswer
        }
    }

    override fun associate(seat: OnlineSeat, installation: String): ServiceReply =
        client(seat.baseUrl).associate(seat.gameId, seat.credential, installation)

    override fun matchmake(pending: MatchmakingJoin): JoinResult {
        val reply = client(
            pending.baseUrl
        ).matchmake(pending.installation, pending.joinId, pending.credential)
        return if (reply is ServiceReply.Game &&
            reply.seat in listOf("white", "black") &&
            reply.game.id.isNotBlank()
        ) {
            JoinResult.Joined(OnlineSeat(pending.baseUrl, reply.game.id, pending.credential), reply)
        } else if (reply is ServiceReply.Error &&
            reply.status == 410 &&
            reply.code == "gameExpired"
        ) {
            JoinResult.Expired
        } else if (reply is ServiceReply.Error &&
            reply.status == 410 &&
            reply.code in listOf("gameRemoved", "gameCancelled")
        ) {
            JoinResult.Removed
        } else {
            JoinResult.NoAnswer
        }
    }

    override fun cancelWaiting(seat: OnlineSeat, cancelId: String): CancelReply =
        client(seat.baseUrl).cancelWaiting(seat.gameId, seat.credential, cancelId)

    override fun game(seat: OnlineSeat): ServiceReply =
        client(seat.baseUrl).getGame(seat.gameId, seat.credential)

    override fun act(seat: OnlineSeat, action: MoveAction): ServiceReply =
        client(seat.baseUrl).move(seat.gameId, seat.credential, action)

    private fun client(baseUrl: String) = OnlineServiceClient(baseUrl, transport)
}
