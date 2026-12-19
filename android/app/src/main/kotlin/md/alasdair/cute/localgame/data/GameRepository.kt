package md.alasdair.cute.localgame.data

import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.automaticResult
import md.alasdair.cute.chess.captured
import md.alasdair.cute.chess.material
import md.alasdair.cute.chess.play

/**
 * White's and Black's points in the match, counted in half points so that a drawn game's split
 * stake of one point stays whole: [whiteHalves] 9 is 4½ points.
 */
data class MatchScore(val whiteHalves: Int = 0, val blackHalves: Int = 0) {
    operator fun plus(other: MatchScore) =
        MatchScore(whiteHalves + other.whiteHalves, blackHalves + other.blackHalves)

    /** The side with the higher total, or null while the totals are equal. */
    val leader: Side? get() = when {
        whiteHalves > blackHalves -> Side.White
        blackHalves > whiteHalves -> Side.Black
        else -> null
    }

    /** Whether either total has reached the target, 15 points, which ends the match. */
    val reachedTarget: Boolean get() = maxOf(whiteHalves, blackHalves) >= TARGET_HALVES

    companion object {
        /** The target: a match ends once either total is 15 points or more. */
        const val TARGET = 15
        const val TARGET_HALVES = TARGET * 2
        val Zero = MatchScore()
    }
}

/**
 * The opponent's pieces each side has captured in this game, in the order taken: [white] holds
 * the kinds of Black's pieces that White has taken, and [black] those of White's that Black has.
 */
data class Captures(
    val white: List<PieceType> = emptyList(),
    val black: List<PieceType> = emptyList()
) {
    fun of(side: Side): List<PieceType> = if (side == Side.White) white else black

    /** These captures with [type] added to [side]'s. */
    fun withCapture(side: Side, type: PieceType): Captures =
        if (side == Side.White) copy(white = white + type) else copy(black = black + type)

    companion object {
        val None = Captures()
    }
}

/** The side with more material on the board, and by how much. */
data class MaterialAdvantage(val side: Side, val amount: Int)

/**
 * The side ahead in material on this position, counted from the pieces on it rather than from
 * the captures, so that a promotion counts; null while material is equal.
 */
fun Position.materialAdvantage(): MaterialAdvantage? {
    val difference = material(Side.White) - material(Side.Black)
    return when {
        difference > 0 -> MaterialAdvantage(Side.White, difference)
        difference < 0 -> MaterialAdvantage(Side.Black, -difference)
        else -> null
    }
}

/** The stake, voluntary offer right and unanswered offer saved together for one game. */
data class DoublingCube(
    val stake: Int? = 1,
    val nextDoubler: Side? = null,
    val pending: Boolean = false
) {
    fun offerer(position: Position): Side = position.sideToMove

    fun responder(position: Position): Side = offerer(position).opponent

    fun canPlay(result: GameResult?, automaticPending: AutomaticDecision?): Boolean =
        result == null && !pending && automaticPending == null

    fun canOffer(position: Position, result: GameResult?, automaticPending: AutomaticDecision?) =
        canPlay(result, automaticPending) &&
            stake != null &&
            stake < MAX_STAKE &&
            (nextDoubler == null || nextDoubler == offerer(position))

    val doubledStake: Int? get() = stake?.times(2)

    fun taken(position: Position): DoublingCube =
        copy(stake = doubledStake, nextDoubler = responder(position), pending = false)

    companion object {
        const val MAX_STAKE = 64

        /** 1, 2, 4, … 64. */
        fun validStake(stake: Int): Boolean = stake in 1..MAX_STAKE && stake.countOneBits() == 1
    }
}

data class AutomaticDecision(val firstAnswer: Boolean? = null)

/**
 * The current game as last committed, with the match score: its position, its result once it
 * has ended, and its [cube]. Its stake is the points the game is played for; it is null
 * only for a game that had already finished in a save from before the cube, which has no point
 * award. The cube's next doubler is the only side that may offer the next double, or null while
 * either may. While its offer is pending, the side to move has offered and the other side must
 * answer it. [captures] are the pieces each side has taken in this game. [matchScore] includes
 * this game's award once it has ended.
 */
data class GameRecord(
    val position: Position,
    val result: GameResult?,
    val cube: DoublingCube = DoublingCube(),
    val captures: Captures = Captures.None,
    val matchScore: MatchScore = MatchScore.Zero,
    val openingAvailable: Boolean = true,
    val endgameAvailable: Boolean = true,
    val automaticPending: AutomaticDecision? = null
) {
    /** This game's award once it has ended: the stake to the winner, or half to each on a draw. */
    val award: MatchScore get() = award(result, cube.stake)

    /** The side ahead in material on the board, and by how much ([Position.materialAdvantage]). */
    val materialAdvantage: MaterialAdvantage? get() = position.materialAdvantage()

    /**
     * This game after the side to move plays [move], which must be legal: the new position,
     * any captured piece added to the mover's captures, and any automatic ending with its award.
     */
    fun played(move: Move, automaticDoubles: Boolean = false): GameRecord {
        val taken = position.captured(move)
        val next = copy(
            position = position.play(move),
            captures = taken?.let { captures.withCapture(position.sideToMove, it.type) } ?: captures
        )
        next.position.automaticResult()?.let { return next.ended(it) }
        if (!automaticDoubles) return next
        val endgame = next.endgameAvailable &&
            next.position.board.values.count {
                it.type != PieceType.King && it.type != PieceType.Pawn
            } <= 4
        val starting = mapOf(
            "b1" to md.alasdair.cute.chess.Piece(Side.White, PieceType.Knight),
            "g1" to md.alasdair.cute.chess.Piece(Side.White, PieceType.Knight),
            "c1" to md.alasdair.cute.chess.Piece(Side.White, PieceType.Bishop),
            "f1" to md.alasdair.cute.chess.Piece(Side.White, PieceType.Bishop),
            "b8" to md.alasdair.cute.chess.Piece(Side.Black, PieceType.Knight),
            "g8" to md.alasdair.cute.chess.Piece(Side.Black, PieceType.Knight),
            "c8" to md.alasdair.cute.chess.Piece(Side.Black, PieceType.Bishop),
            "f8" to md.alasdair.cute.chess.Piece(Side.Black, PieceType.Bishop)
        )
        val opening = next.openingAvailable &&
            starting.count { (square, piece) ->
                next.position[md.alasdair.cute.chess.Square.of(square)] != piece
            } >= 6
        if (!endgame && !opening) return next
        return next.copy(
            openingAvailable = false,
            endgameAvailable = if (endgame) false else next.endgameAvailable,
            automaticPending = if (next.cube.stake != null &&
                next.cube.stake < DoublingCube.MAX_STAKE
            ) {
                AutomaticDecision()
            } else {
                null
            }
        )
    }

    /** Whether this game has ended and taken either total to the target, ending the match. */
    val matchOver: Boolean get() = result != null && matchScore.reachedTarget

    /**
     * Whether Next game can follow: this game has ended with the match still under way. False
     * both during play and once the match is over.
     */
    val canStartNextGame: Boolean get() = result != null && !matchOver

    /** This game ended with [result]: no offer pending, and its award added to the match score. */
    fun ended(result: GameResult): GameRecord = copy(
        result = result,
        cube = cube.copy(pending = false),
        matchScore = matchScore + award(result, cube.stake)
    )

    /**
     * This game after the side to move resigns: won by the other side, at the stake as it is.
     */
    fun resigned(): GameRecord =
        ended(GameResult(position.sideToMove.opponent, EndReason.Resignation))

    /** This game after the players agree a draw: the stake split between them. */
    fun drawAgreed(): GameRecord = ended(GameResult(null, EndReason.Agreement))

    /**
     * This game after the side to move offers a double: the offer pending, with the position,
     * turn and stake as they are.
     */
    fun doubleOffered(): GameRecord = copy(cube = cube.copy(pending = true))

    /**
     * This game after the responder takes a double: the same position, with the offerer to
     * move, at twice the stake, and only the taker may offer the next double.
     */
    fun doubleTaken(): GameRecord = copy(cube = cube.taken(position))

    /**
     * The side that answers the pending automatic double now: first the mover, the side not
     * to move, then the side to move. Null while no automatic double is pending.
     */
    val automaticResponder: Side? get() = automaticPending?.let {
        if (it.firstAnswer == null) position.sideToMove.opponent else position.sideToMove
    }

    /**
     * This game after the [automaticResponder] answers the pending automatic double with
     * Continue ([continuePlaying]) or Stop. The first answer is saved as it is. After the
     * second, both continuing doubles the stake, keeping the position, turn and voluntary offer
     * right; otherwise the game ends at the stake as it was, won by the sole player continuing,
     * or drawn when both stop.
     */
    fun automaticAnswered(continuePlaying: Boolean): GameRecord {
        val pending = checkNotNull(automaticPending) { "No automatic double is pending" }
        val first = pending.firstAnswer
            ?: return copy(automaticPending = AutomaticDecision(continuePlaying))
        if (first && continuePlaying) {
            val doubled = checkNotNull(cube.doubledStake) { "An automatic double has a stake" }
            return copy(automaticPending = null, cube = cube.copy(stake = doubled))
        }
        // The mover answered first; the side to move answers second.
        val winner = when {
            first -> position.sideToMove.opponent
            continuePlaying -> position.sideToMove
            else -> null
        }
        val reason = if (winner == null) EndReason.BothStopped else EndReason.OpponentStopped
        return copy(automaticPending = null).ended(GameResult(winner, reason))
    }

    /**
     * This game after the responder declines a double: won by the offerer, the side to move,
     * without a move, at the stake as it was.
     */
    fun doubleDeclined(): GameRecord =
        ended(GameResult(cube.offerer(position), EndReason.DoubleDeclined))

    /** Whether declining a double would end the match, by taking the offerer to the target. */
    val declineEndsMatch: Boolean get() = doubleDeclined().matchOver

    /**
     * The match's next game: the opening position at one point, with no captures, keeping the
     * match score.
     */
    fun nextGame(): GameRecord = New.copy(matchScore = matchScore)

    /** Whether moves and ordinary game actions are allowed at this moment. */
    val canPlay: Boolean get() = cube.canPlay(result, automaticPending)

    /**
     * Whether the side to move may offer a double now: during play, with no offer pending,
     * below the maximum stake, when either side may offer or the right is theirs. This
     * includes the opening turn and turns in check.
     */
    val canOfferDouble: Boolean get() = cube.canOffer(position, result, automaticPending)

    companion object {
        /** The first game of a new match, at 0 to 0. */
        val New = GameRecord(Position.Opening, result = null)

        /** What a game ending in [result] at [stake] awards; nothing without either. */
        fun award(result: GameResult?, stake: Int?): MatchScore {
            if (result == null || stake == null) return MatchScore.Zero
            return when (result.winner) {
                null -> MatchScore(stake, stake)
                Side.White -> MatchScore(whiteHalves = stake * 2)
                Side.Black -> MatchScore(blackHalves = stake * 2)
            }
        }
    }
}

/** The single source of truth for the device's one current game. */
interface GameRepository {
    suspend fun loadAutomaticDoubles(): Boolean = false
    suspend fun saveAutomaticDoubles(enabled: Boolean) = Unit

    /** The saved game, or null when none has been saved. Throws when it can't be read. */
    suspend fun load(): GameRecord?

    /** Replaces the saved game with [record], whole or not at all. Throws when it can't. */
    suspend fun save(record: GameRecord)

    /**
     * Remembers, for as long as the app runs, that [record] is the game just after a take, so
     * the board can say who took until the next move, through Home and back; null forgets it.
     * Not saved: a relaunch doesn't say it.
     */
    fun rememberTake(record: GameRecord?) = Unit

    /** The game [rememberTake] last remembered, if any. */
    fun rememberedTake(): GameRecord? = null
}
