package md.alasdair.cute.onlinegame

/** This phone's route to the online game service. Its calls block: never the main thread. */
interface OnlineGameService {
    /** Sends a Pending join. Sending the same one again is answered as the first was. */
    fun join(pending: PendingJoin): JoinResult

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

    /** Nothing that settles the join: it may or may not have reached the service. */
    data object NoAnswer : JoinResult
}
