package md.alasdair.cute.onlinegame

import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.localgame.BoardStatus
import md.alasdair.cute.localgame.data.Captures
import md.alasdair.cute.localgame.data.MatchScore

/**
 * A Game as the service confirmed it, in the app's own Game concepts. The server is
 * authoritative: snapshots and legal moves are never computed by this client.
 */
data class Snapshot(
    val id: String,
    val match: OnlineMatch,
    val revision: Long,
    val state: State,
    /** Null only while the Game waits for an opponent. */
    val position: Position?,
    val inCheck: Boolean?,
    val stake: Int,
    val nextDoubler: Side?,
    val captures: Captures,
    val legalMoves: List<Move>,
    val pendingDouble: PendingDouble? = null,
    /** The open draw offer while [state] is [State.AwaitingDraw]. */
    val pendingDraw: PendingDraw? = null,
    /** This Seat's own confirmed queued move; always null for the responder. */
    val queuedMove: Move? = null,
    /** This Seat may submit a draw offer now. */
    val offerDrawAvailable: Boolean = false,
    /** How the Game ended, once it has. It comes with [award]. */
    val result: GameResult? = null,
    /** The half points the ended Game awards each side. */
    val award: MatchScore? = null,
    /** The live automatic decision, as this Seat sees it. */
    val pendingAutomatic: PendingAutomatic? = null,
    /** The most recent resolved decision, kept until the next one replaces it. */
    val automaticOutcome: AutomaticOutcome? = null,
    /** The names captured on each occupied Seat when it was taken. */
    val names: SeatNames = SeatNames.None
) {
    enum class State {
        Waiting,
        Playing,
        AwaitingDouble,
        AwaitingAutomatic,
        AwaitingDraw,
        BetweenGames,
        MatchOver
    }

    /** Once a Game is played for the highest stake, neither side can offer a double. */
    val atMaximumStake: Boolean get() = stake >= MAX_STAKE

    val canLeaveMatch: Boolean get() = when (state) {
        State.Playing, State.AwaitingDouble, State.AwaitingAutomatic, State.AwaitingDraw,
        State.BetweenGames -> true
        State.Waiting, State.MatchOver -> false
    }

    /** Whether [side] may privately queue one move while its draw offer waits. */
    fun canQueueFrom(side: Side): Boolean =
        state == State.AwaitingDraw && pendingDraw?.offerer == side && queuedMove == null

    companion object {
        const val MAX_STAKE = 64
    }
}

data class OnlineMatch(
    val id: String,
    val target: Int,
    val score: MatchScore,
    val ready: MatchReadiness?,
    val result: MatchResult?
)

data class MatchReadiness(val white: Boolean, val black: Boolean) {
    fun of(side: Side): Boolean = if (side == Side.White) white else black
}

data class MatchResult(val winner: Side?, val reason: Reason) {
    enum class Reason { TargetReached, Concession }
}

data class PendingDouble(val offerer: Side, val responder: Side)

data class PendingDraw(val offerer: Side, val responder: Side)

/** The names captured on White's and Black's Seats when each was taken; null on an open Seat. */
data class SeatNames(val white: String?, val black: String?) {
    fun of(side: Side): String? = if (side == Side.White) white else black

    companion object {
        val None = SeatNames(null, null)
    }
}

/**
 * The one choice an automatic decision gives each Seat, as this Seat's own answer and as a
 * recorded choice: the contract's `continue` or `stop`.
 */
enum class AutomaticAnswer { Continue, Stop }

/**
 * The live automatic decision: the stakes it names, and this Seat's own answer, which stays null
 * until it commits one. The opponent's answer is never part of what a Seat reads.
 */
data class PendingAutomatic(
    val decisionId: String,
    val currentStake: Int,
    val proposedStake: Int,
    val yourAnswer: AutomaticAnswer?
)

/** Both Seats' choices, public once both answers commit, and what resolving them did. */
data class AutomaticOutcome(
    val proposedStake: Int,
    val whiteChoice: AutomaticAnswer,
    val blackChoice: AutomaticAnswer,
    val outcome: Outcome
) {
    /** What resolving both choices did to the Game. */
    enum class Outcome { BothContinued, WhiteContinued, BlackContinued, BothStopped }
}

/**
 * What the board's status line reports to [seat], once the Game has a position. While a double
 * waits for its answer, the offerer is told it waits for the responder and the responder is
 * asked to answer. Check is what the service says. While an automatic decision waits, no move is
 * legal: its own panel carries the stakes, the consequences and this Seat's choice, so no turn
 * or check is announced beside it.
 */
internal fun Snapshot.status(seat: Side): BoardStatus? {
    val position = position ?: return null
    if (state == Snapshot.State.AwaitingAutomatic || state == Snapshot.State.AwaitingDraw) {
        return null
    }
    if (state == Snapshot.State.BetweenGames || state == Snapshot.State.MatchOver) {
        return result?.let { BoardStatus.Finished(it) }
    }
    val offer = pendingDouble?.takeIf { state == Snapshot.State.AwaitingDouble }
    return when {
        offer != null && seat == offer.offerer -> BoardStatus.WaitingForAnswer(offer.responder)
        offer != null -> BoardStatus.AnswerDouble(offer.responder)
        else -> BoardStatus.ToMove(position.sideToMove, inCheck = inCheck == true)
    }
}

/** Game wire values and the decoded match supplied with every snapshot. */
internal data class WireGame(
    val id: String,
    val revision: Long,
    val state: String,
    val fen: String?,
    val inCheck: Boolean?,
    val stake: Int,
    val nextDoubler: String?,
    val whiteCaptures: List<String>,
    val blackCaptures: List<String>,
    val legalMoves: List<WireMove>,
    val pendingDouble: WireDouble? = null,
    val pendingDraw: WireDraw? = null,
    val queuedMove: WireMove? = null,
    val offerDrawAvailable: Boolean = false,
    val result: WireResult? = null,
    val pendingAutomatic: WireAutomatic? = null,
    val automaticOutcome: WireOutcome? = null,
    val names: WireNames = WireNames(null, null),
    val match: OnlineMatch
)

internal data class WireNames(val white: String?, val black: String?)

internal data class WireMove(val from: String, val to: String, val promotion: String?)

internal data class WireDouble(val offerer: String, val responder: String)

internal data class WireDraw(val offerer: String, val responder: String)

internal data class WireAutomatic(
    val decisionId: String,
    val currentStake: Int,
    val proposedStake: Int,
    val yourAnswer: String?
)

internal data class WireOutcome(
    val decisionId: String,
    val currentStake: Int,
    val proposedStake: Int,
    val choices: WireChoices,
    val outcome: String
)

internal data class WireChoices(val white: String, val black: String)

internal data class WireResult(
    val winner: String?,
    val reason: String,
    val whiteAwardHalfPoints: Int,
    val blackAwardHalfPoints: Int
)

/** A reply holding a value the app can't translate. Nothing guesses a fallback for it. */
internal class UntranslatableReplyException(message: String) : Exception(message)

/**
 * The one place a reply from the online game service becomes the app's Game concepts: side,
 * [Position], result reason, award, [Captures], legal moves and stake. It is the only check of
 * what a reply says. An unknown state, reason, piece kind or side makes the whole reply
 * untranslatable, and [OnlineServiceClient] answers it as it answers any reply it can't read.
 */
internal object OnlineReply {
    /** The service's Game, confirmed to the Seat it names as [seat]. */
    fun game(seat: String, game: WireGame, acceptedRevision: Long?): ServiceReply.Game =
        ServiceReply.Game(side(seat), snapshot(game), acceptedRevision)

    fun snapshot(wire: WireGame): Snapshot {
        ensure(wire.id.isNotBlank() && wire.revision >= 0) { "Not a game: ${wire.id}" }
        val state = state(wire.state)
        val position = if (wire.fen == null) {
            ensure(state == Snapshot.State.Waiting) { "No position in a started game" }
            null
        } else {
            translated { positionFromFen(wire.fen) }
        }
        val (result, award) = wire.result?.let(::ending) ?: Pair(null, null)
        return Snapshot(
            id = wire.id,
            match = wire.match,
            revision = wire.revision,
            state = state,
            position = position,
            inCheck = wire.inCheck,
            stake = wire.stake,
            nextDoubler = wire.nextDoubler?.let(::side),
            captures = Captures(
                wire.whiteCaptures.map(::capturedPiece),
                wire.blackCaptures.map(::capturedPiece)
            ),
            legalMoves = wire.legalMoves.map(::move),
            pendingDouble = wire.pendingDouble?.let {
                PendingDouble(side(it.offerer), side(it.responder))
            },
            pendingDraw = wire.pendingDraw?.let {
                PendingDraw(side(it.offerer), side(it.responder))
            },
            queuedMove = wire.queuedMove?.let(::move),
            offerDrawAvailable = wire.offerDrawAvailable,
            result = result,
            award = award,
            pendingAutomatic = wire.pendingAutomatic?.let {
                PendingAutomatic(
                    it.decisionId,
                    it.currentStake,
                    it.proposedStake,
                    it.yourAnswer?.let(::answer)
                )
            },
            automaticOutcome = wire.automaticOutcome?.let {
                AutomaticOutcome(
                    it.proposedStake,
                    answer(it.choices.white),
                    answer(it.choices.black),
                    outcome(it.outcome)
                )
            },
            names = SeatNames(wire.names.white, wire.names.black)
        )
    }

    fun match(
        id: String,
        target: Int,
        score: MatchScore,
        ready: MatchReadiness?,
        winner: String?,
        reason: String?
    ): OnlineMatch {
        ensure(id.isNotBlank() && target == MatchScore.TARGET) { "Invalid match" }
        val result = reason?.let {
            val resultReason = when (it) {
                "targetReached" -> MatchResult.Reason.TargetReached
                "concession" -> MatchResult.Reason.Concession
                else -> untranslatable("match result reason", it)
            }
            ensure(resultReason != MatchResult.Reason.Concession || winner != null) {
                "Concession without a match winner"
            }
            MatchResult(winner?.let(::side), resultReason)
        }
        return OnlineMatch(id, target, score, ready, result)
    }

    private fun side(name: String): Side = when (name) {
        "white" -> Side.White
        "black" -> Side.Black
        else -> untranslatable("side", name)
    }

    private fun answer(name: String): AutomaticAnswer = when (name) {
        "continue" -> AutomaticAnswer.Continue
        "stop" -> AutomaticAnswer.Stop
        else -> untranslatable("automatic answer", name)
    }

    private fun outcome(name: String): AutomaticOutcome.Outcome = when (name) {
        "bothContinued" -> AutomaticOutcome.Outcome.BothContinued
        "whiteContinued" -> AutomaticOutcome.Outcome.WhiteContinued
        "blackContinued" -> AutomaticOutcome.Outcome.BlackContinued
        "bothStopped" -> AutomaticOutcome.Outcome.BothStopped
        else -> untranslatable("automatic outcome", name)
    }

    private fun state(name: String): Snapshot.State = when (name) {
        "waiting" -> Snapshot.State.Waiting
        "playing" -> Snapshot.State.Playing
        "awaitingDouble" -> Snapshot.State.AwaitingDouble
        "awaitingAutomatic" -> Snapshot.State.AwaitingAutomatic
        "awaitingDraw" -> Snapshot.State.AwaitingDraw
        "betweenGames" -> Snapshot.State.BetweenGames
        "matchOver" -> Snapshot.State.MatchOver
        else -> untranslatable("state", name)
    }

    /**
     * How the Game ended, and its award. A decisive reason needs a winner, and a draw reason has
     * none. The winner earns the whole stake, or each side the same half of it.
     */
    private fun ending(wire: WireResult): Pair<GameResult, MatchScore> {
        val reason = when (wire.reason) {
            "checkmate" -> EndReason.Checkmate
            "resignation" -> EndReason.Resignation
            "doubleDeclined" -> EndReason.DoubleDeclined
            "opponentStopped" -> EndReason.OpponentStopped
            "bothStopped" -> EndReason.BothStopped
            "stalemate" -> EndReason.Stalemate
            "insufficientMaterial" -> EndReason.InsufficientMaterial
            "agreedDraw" -> EndReason.AgreedDraw
            else -> untranslatable("reason", wire.reason)
        }
        ensure(reason.decisive == (wire.winner != null)) { "${wire.reason} won by ${wire.winner}" }
        val winner = wire.winner?.let(::side)
        val white = wire.whiteAwardHalfPoints
        val black = wire.blackAwardHalfPoints
        ensure(white >= 0 && black >= 0) { "A negative award" }
        when (winner) {
            Side.White -> ensure(white % 2 == 0) { "A win of $white half points" }
            Side.Black -> ensure(black % 2 == 0) { "A win of $black half points" }
            null -> ensure(white == black) { "A draw of $white and $black half points" }
        }
        return GameResult(winner, reason) to MatchScore(white, black)
    }

    private fun move(wire: WireMove): Move = Move(
        square(wire.from),
        square(wire.to),
        wire.promotion?.let(::promotion)
    )

    private fun capturedPiece(name: String): PieceType = when (name) {
        "pawn" -> PieceType.Pawn
        "knight" -> PieceType.Knight
        "bishop" -> PieceType.Bishop
        "rook" -> PieceType.Rook
        "queen" -> PieceType.Queen
        else -> untranslatable("captured piece kind", name)
    }

    private fun promotion(name: String): PieceType = when (name) {
        "queen" -> PieceType.Queen
        "rook" -> PieceType.Rook
        "bishop" -> PieceType.Bishop
        "knight" -> PieceType.Knight
        else -> untranslatable("promotion piece kind", name)
    }

    private fun square(name: String): Square = translated { Square.of(name) }

    private fun <T> translated(value: () -> T): T = try {
        value()
    } catch (e: IllegalArgumentException) {
        throw UntranslatableReplyException(e.message ?: "Untranslatable value")
    }

    private fun ensure(condition: Boolean, message: () -> String) {
        if (!condition) throw UntranslatableReplyException(message())
    }

    private fun untranslatable(what: String, name: String): Nothing =
        throw UntranslatableReplyException("Unknown $what: $name")
}
