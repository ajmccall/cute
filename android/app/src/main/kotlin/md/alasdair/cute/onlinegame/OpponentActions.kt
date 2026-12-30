package md.alasdair.cute.onlinegame

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.Side

/**
 * Emits once for each update that brings the opponent's move, their double, or their take or
 * decline of this phone's double to the open board (online-game#C86). The first board confirmed
 * after this is collected is what the next is compared with, and emits nothing.
 */
internal fun Flow<OnlineGameState>.opponentActions(): Flow<Unit> = flow {
    var last: Snapshot? = null
    collect { state ->
        val game = state.game
        val seat = state.seat
        if (state.connection != Connection.Current || game == null || seat == null) return@collect
        val before = last
        last = game.takeIf { it.state != Snapshot.State.Waiting }
        if (before != null && game.opponentActedSince(before, seat)) emit(Unit)
    }
}

/**
 * Whether [seat]'s opponent moved, doubled, or took or declined [seat]'s double between [before]
 * and this, the board confirmed next.
 */
private fun Snapshot.opponentActedSince(before: Snapshot, seat: Side): Boolean {
    val opponent = seat.opponent
    // The next game starts afresh.
    val earlier = before.takeIf { it.id == id }
    val moved = movesBy(opponent) > (earlier?.movesBy(opponent) ?: 0)
    val doubled = pendingDouble?.offerer == opponent && earlier?.pendingDouble == null
    // Only a take gives them the cube: an automatic double leaves it where it was.
    val took = nextDoubler == opponent && earlier?.nextDoubler != opponent
    // Your double can also stop waiting because they left the match.
    val declined = earlier?.result == null &&
        result?.reason == EndReason.DoubleDeclined &&
        result.winner == seat
    return moved || doubled || took || declined
}

/** How many of this game's moves [side] made: White made the first, and they alternate. */
private fun Snapshot.movesBy(side: Side): Int =
    if (side == Side.White) (moveHistory.size + 1) / 2 else moveHistory.size / 2
