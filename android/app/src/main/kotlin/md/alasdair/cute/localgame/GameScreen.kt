package md.alasdair.cute.localgame

import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.isInCheck
import md.alasdair.cute.chess.kingSquare
import md.alasdair.cute.game.CubePlace
import md.alasdair.cute.game.CubeState
import md.alasdair.cute.game.CubeView
import md.alasdair.cute.game.Took
import md.alasdair.cute.localgame.data.GameRecord
import md.alasdair.cute.localgame.data.MatchScore

/**
 * What the Pass-and-play game screen says, as values (local-game, The game screen): the band
 * above the board, the one row below it, the cube's place and state, the king marked in check,
 * and the strip that carries the To move tag. The screen words these; nothing here is text.
 */
data class GameScreen(
    val above: BandAbove,
    val below: BandBelow,
    val cube: CubeView?,
    val check: Square?,
    /** The side whose strip shows To move: the side to move while the game is played. */
    val toMove: Side?,
    /** Whether the board is locked: during either kind of doubling decision and promotion. */
    val locked: Boolean
) {
    /**
     * Whether More can be open: while playing and between games, but not while a decision, a
     * promotion or a failed save waits, nor once the match is over (local-game#C31).
     */
    val moreAvailable: Boolean get() = below is BandBelow.Actions || below == BandBelow.NextSteps

    companion object {
        /** The screen for [state], or null without a game, as after a failed read. */
        fun of(state: LocalGameUiState): GameScreen? {
            val game = state.game ?: return null
            val failed = state.failure == Failure.Write
            val promotion = state.promotion
            return GameScreen(
                above = when {
                    failed -> BandAbove(headline = Headline.ChangeNotSaved)
                    promotion != null -> BandAbove(headline = Headline.PromotePawn)
                    else -> game.bandAbove().let { above ->
                        val taker = game.cube.nextDoubler
                        val stake = game.cube.stake
                        val turn = above.headline is Headline.ToMove
                        if (state.took && turn && taker != null && stake != null) {
                            above.copy(took = Took(taker, stake))
                        } else {
                            above
                        }
                    }
                },
                below = when {
                    failed -> BandBelow.Retry
                    promotion != null -> BandBelow.CancelPromotion(promotion.from)
                    else -> game.bandBelow()
                },
                cube = game.cubeView(),
                check = game.checkedKing(),
                toMove = game.position.sideToMove.takeIf { game.canPlay && promotion == null },
                locked = !game.canPlay && game.result == null || promotion != null
            )
        }
    }
}

/**
 * The band above the board: an [eyebrow] when needed, the [headline], a caption or reason, and,
 * after a take until the next move, who [took] it at what stake.
 */
data class BandAbove(
    val eyebrow: Eyebrow? = null,
    val headline: Headline,
    val line: BandLine? = null,
    val took: Took? = null
)

sealed interface Eyebrow {
    /** `response`: who answers a double. */
    data class ToAnswer(val responder: Side) : Eyebrow

    /** `automaticChoose`: who answers an automatic double now. */
    data class ChoosePrivately(val responder: Side) : Eyebrow

    /** `gameOver`. */
    data object GameOver : Eyebrow
}

sealed interface Headline {
    /** `turn`. */
    data class ToMove(val side: Side) : Headline

    /** `doubled`: the [offerer] doubles to [stake], the next stake. */
    data class Doubles(val offerer: Side, val stake: Int) : Headline

    /** `automaticTitle`. */
    data object AutomaticDouble : Headline

    /** `win`; without a [stake] for a game finished in a save from before the cube. */
    data class Wins(val winner: Side, val stake: Int?) : Headline

    /** `draw`: half the [stake] each; without one for a save from before the cube. */
    data class Draw(val stake: Int?) : Headline

    /** `matchWin`. */
    data class WinsMatch(val winner: Side) : Headline

    /** `matchDraw`, with the equal totals. */
    data class MatchDrawn(val score: MatchScore) : Headline

    /** `promotion`. */
    data object PromotePawn : Headline

    /** `writeFailure`, over the last committed board. */
    data object ChangeNotSaved : Headline
}

sealed interface BandLine {
    /** `check`: the caption under the turn. */
    data object Check : BandLine

    /** `automaticOnlyOne`: the sole player continuing wins the current [stake]. */
    data class OnlyOneWins(val stake: Int) : BandLine

    /** `reason`, then `reaches` or `reachesMatch` when someone [reaches] a total. */
    data class Reason(val reason: EndReason, val winner: Side?, val reaches: Reaches?) : BandLine
}

/**
 * The total a [side] reaches, in half points: `reaches` (of 15) after a game won below the
 * target, or `reachesMatch` when they win the [match].
 */
data class Reaches(val side: Side, val halves: Int, val match: Boolean)

/** The one row below the board (local-game#C31). */
sealed interface BandBelow {
    /** Agree draw, Resign and More: the cube is the only doubling control (local-game#C26). */
    data object Actions : BandBelow

    /** Take and Decline, each with its consequence. */
    data class DoubleAnswers(val offerer: Side, val stake: Int, val declineEndsMatch: Boolean) :
        BandBelow

    /** Continue and Stop at an automatic double at the current [stake]. */
    data class AutomaticAnswers(val stake: Int) : BandBelow

    /** Cancel, keeping the pawn on [square]. */
    data class CancelPromotion(val square: Square) : BandBelow

    data object Retry : BandBelow

    /** Next game, New match and More, after a game below 15. */
    data object NextSteps : BandBelow

    /** New match and Home, once the match is over. */
    data object MatchOverSteps : BandBelow
}

private fun GameRecord.bandAbove(): BandAbove {
    val result = result
    val responder = automaticResponder
    val stake = cube.stake
    return when {
        result != null -> {
            val winner = result.winner
            val matchWinner = matchScore.leader
            val headline = when {
                matchOver && matchWinner == null -> Headline.MatchDrawn(matchScore)
                matchOver -> Headline.WinsMatch(checkNotNull(matchWinner))
                winner == null -> Headline.Draw(stake)
                else -> Headline.Wins(winner, stake)
            }
            val reaches = when {
                matchOver -> matchWinner?.let { Reaches(it, matchScore.halvesOf(it), true) }
                winner != null && stake != null ->
                    Reaches(winner, matchScore.halvesOf(winner), match = false)
                else -> null
            }
            BandAbove(Eyebrow.GameOver, headline, BandLine.Reason(result.reason, winner, reaches))
        }
        responder != null -> BandAbove(
            Eyebrow.ChoosePrivately(responder),
            Headline.AutomaticDouble,
            BandLine.OnlyOneWins(stake ?: 1)
        )
        cube.pending -> BandAbove(
            Eyebrow.ToAnswer(cube.responder(position)),
            Headline.Doubles(cube.offerer(position), cube.doubledStake ?: 2)
        )
        else -> BandAbove(
            headline = Headline.ToMove(position.sideToMove),
            line = BandLine.Check.takeIf { position.isInCheck() }
        )
    }
}

private fun GameRecord.bandBelow(): BandBelow = when {
    matchOver -> BandBelow.MatchOverSteps
    result != null -> BandBelow.NextSteps
    automaticPending != null -> BandBelow.AutomaticAnswers(cube.stake ?: 1)
    cube.pending -> BandBelow.DoubleAnswers(
        cube.offerer(position),
        cube.stake ?: 1,
        declineEndsMatch
    )
    else -> BandBelow.Actions
}

private fun MatchScore.halvesOf(side: Side) = if (side == Side.White) whiteHalves else blackHalves

/** The cube's place and state, which follow from the saved game (local-game, Data). */
private fun GameRecord.cubeView(): CubeView? {
    val stake = cube.stake ?: return null
    val result = result
    val held = cube.nextDoubler ?: position.sideToMove
    return when {
        result != null -> CubeView(
            stake,
            CubePlace.Final(result.winner ?: held, result.winner),
            CubeState.Held
        )
        cube.pending -> CubeView(cube.doubledStake ?: stake, CubePlace.Centre, CubeState.Offered)
        else -> CubeView(
            stake,
            cube.nextDoubler?.let { CubePlace.Owned(it) } ?: CubePlace.Free(position.sideToMove),
            when {
                automaticPending != null -> CubeState.Automatic
                canOfferDouble -> CubeState.Live
                else -> CubeState.Held
            }
        )
    }
}

/** The king in check while the game is played, or the mated king on the result. */
private fun GameRecord.checkedKing(): Square? {
    val marked = when (result?.reason) {
        null -> position.isInCheck()
        EndReason.Checkmate -> true
        else -> false
    }
    return position.kingSquare().takeIf { marked }
}
