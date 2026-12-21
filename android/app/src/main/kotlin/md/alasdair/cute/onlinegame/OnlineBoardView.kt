package md.alasdair.cute.onlinegame

import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.kingSquare
import md.alasdair.cute.game.CubePlace
import md.alasdair.cute.game.CubeState
import md.alasdair.cute.game.CubeView
import md.alasdair.cute.localgame.data.MatchScore

/**
 * What the online game screen says on this phone (online-game, Screens and surfaces): the band
 * above the board, the tag on each strip, the cube's place and state, whether Resign is live in
 * the actions row, and what the answer row holds. Your Seat is always the bottom strip. The
 * screen words these; nothing here is text.
 */
data class OnlineBoardView(
    val above: OnlineAbove,
    val cube: CubeView,
    /** Whether the cube in the centre answers the offer: only the responder's, while current. */
    val cubeAnswers: Boolean,
    val yourTag: StripTag?,
    val opponentTag: StripTag?,
    /** Resign acts only on your turn while nothing waits; otherwise it pauses in place. */
    val resignLive: Boolean,
    /**
     * Offer draw acts only on your turn while nothing waits and this turn's offer is unused
     * (online-game#C51); otherwise it pauses in place.
     */
    val offerDrawLive: Boolean = false,
    /**
     * Whether a move chosen on the board is queued, after Queue move confirms it, rather than
     * played: the draw offerer's one private move while the offer waits (online-game#C53).
     */
    val queuing: Boolean = false,
    val answers: OnlineAnswers?,
    val answersLive: Boolean,
    /** Whether a piece of yours can be selected and moved now. */
    val canMove: Boolean,
    /**
     * Whether the board is dimmed: while a decision waits, except for a draw offerer who may
     * still queue a move, and during promotion.
     */
    val locked: Boolean,
    /** The king marked in check while the game is played, or the mated king on the result. */
    val check: Square?,
    /**
     * Where the move this phone sent that isn't confirmed goes: its destination is marked, and
     * the piece stays where it was, never shown as played (design: 2.4).
     */
    val unconfirmed: Set<Square> = emptySet(),
    /** Your confirmed match total, in half points, on your strip (online-game#C42). */
    val yourTotal: Int = 0,
    /** The opponent's confirmed match total, in half points, on their strip. */
    val opponentTotal: Int = 0
) {
    /**
     * This screen while the resign confirmation is open: the game actions, the cube, the answers
     * and the board pause, as they do while a decision waits; the same as [of] with confirming.
     */
    fun whileConfirming(): OnlineBoardView = copy(
        cube = if (cube.state == CubeState.Live) cube.copy(state = CubeState.Held) else cube,
        cubeAnswers = false,
        resignLive = false,
        offerDrawLive = false,
        queuing = false,
        answers = null,
        answersLive = false,
        canMove = false,
        locked = true
    )

    companion object {
        /**
         * The screen for [state] with a [promotion] pending on that square, or while the resign
         * confirmation is open, [confirming]; null without a confirmed position and Seat to
         * show. Either one pauses the game actions and the cube, as a decision does.
         */
        fun of(
            state: OnlineGameState,
            promotion: Square? = null,
            confirming: Boolean = false
        ): OnlineBoardView? {
            val game = state.game ?: return null
            val seat = state.seat ?: return null
            val position = game.position ?: return null
            val current = state.connection == Connection.Current && !confirming
            val playing = game.state == Snapshot.State.Playing
            val yourTurn = playing && position.sideToMove == seat
            // Whose move it is is said only over a current board: a cached one is not
            // presented as current (online-game, Checking or retry status).
            val turnShown = playing && state.connection == Connection.Current
            // Your move now: current, your turn, and no promotion choice open.
            val yourMoveNow = current && yourTurn && promotion == null
            val offer = game.pendingDouble?.takeIf { game.state == Snapshot.State.AwaitingDouble }
            // The draw offerer's one queued move, before it is confirmed.
            val queuing = current && game.canQueueFrom(seat)
            val mayDouble = yourMoveNow &&
                !game.atMaximumStake &&
                (game.nextDoubler == null || game.nextDoubler == seat)
            val answers = answersOf(game, seat, state.connection, promotion)
                .takeUnless { confirming }
            return OnlineBoardView(
                above = aboveOf(state, game, seat, promotion),
                cube = game.cubeView(seat, mayDouble),
                cubeAnswers = current && offer?.responder == seat,
                yourTag = when {
                    state.connection == Connection.Disconnected -> StripTag.Paused
                    state.connection == Connection.ActionPending -> StripTag.NotConfirmed
                    turnShown && position.sideToMove == seat -> StripTag.YourMove
                    else -> null
                },
                opponentTag = StripTag.ToMove.takeIf {
                    turnShown && position.sideToMove == seat.opponent
                },
                resignLive = yourMoveNow,
                offerDrawLive = yourMoveNow && game.offerDrawAvailable,
                queuing = queuing,
                answers = answers,
                answersLive = when (answers) {
                    OnlineAnswers.Retry, is OnlineAnswers.CancelPromotion -> true
                    else -> current
                },
                canMove = yourMoveNow || (queuing && promotion == null),
                locked = offer != null ||
                    game.state == Snapshot.State.AwaitingAutomatic ||
                    (game.state == Snapshot.State.AwaitingDraw && !game.canQueueFrom(seat)) ||
                    promotion != null ||
                    confirming,
                check = game.checkedKing(),
                unconfirmed = state.unconfirmedMove?.let { setOf(it.to) }.orEmpty(),
                yourTotal = game.match.score.halvesOf(seat),
                opponentTotal = game.match.score.halvesOf(seat.opponent)
            )
        }

        private fun answersOf(
            game: Snapshot,
            seat: Side,
            connection: Connection,
            promotion: Square?
        ): OnlineAnswers? {
            val automatic = game.pendingAutomatic
                ?.takeIf { game.state == Snapshot.State.AwaitingAutomatic }
            return when {
                connection == Connection.Disconnected -> OnlineAnswers.Retry
                promotion != null -> OnlineAnswers.CancelPromotion(promotion)
                game.state == Snapshot.State.MatchOver -> OnlineAnswers.NextSteps
                game.state == Snapshot.State.BetweenGames ->
                    OnlineAnswers.BetweenGames(nextGame = game.match.ready?.of(seat) == false)
                game.state == Snapshot.State.AwaitingDraw &&
                    game.pendingDraw?.responder == seat -> OnlineAnswers.Draw(game.stake)
                game.state == Snapshot.State.AwaitingDouble &&
                    game.pendingDouble?.responder == seat ->
                    OnlineAnswers.Double(game.stake, game.awardEndsMatch(seat.opponent))
                automatic != null && automatic.yourAnswer == null ->
                    OnlineAnswers.Automatic(automatic.currentStake, automatic.proposedStake)
                else -> null
            }
        }

        private fun aboveOf(
            state: OnlineGameState,
            game: Snapshot,
            seat: Side,
            promotion: Square?
        ): OnlineAbove {
            val lastConfirmed = OnlineEyebrow.LastConfirmed
            // A rejected action is said over the position as it was, once the refresh after it
            // is current. While play goes on it is the headline; when the refresh lands on
            // something that comes to you, a double, an automatic double or the result, it is
            // said under that one's headline, so neither is lost (online-game#C38).
            val rejected = state.actionRejected
            return when {
                state.connection == Connection.Disconnected ->
                    OnlineAbove(lastConfirmed, OnlineHeadline.Disconnected)
                state.connection == Connection.ActionPending ->
                    OnlineAbove(headline = OnlineHeadline.CheckingAction)
                state.connection == Connection.Checking ->
                    OnlineAbove(lastConfirmed, OnlineHeadline.Checking)
                rejected && game.state == Snapshot.State.Playing ->
                    OnlineAbove(headline = OnlineHeadline.Rejected)
                promotion != null -> OnlineAbove(headline = OnlineHeadline.PromotePawn)
                rejected -> game.aboveFor(seat, state).let { above ->
                    above.copy(lines = listOf(OnlineLine.Rejected) + above.lines)
                }
                else -> game.aboveFor(seat, state)
            }
        }

        private fun Snapshot.aboveFor(seat: Side, state: OnlineGameState): OnlineAbove {
            val position = checkNotNull(position)
            val offer = pendingDouble
            val automatic = pendingAutomatic
            val result = result
            val draw = pendingDraw
            val matchResult = match.result
            return when {
                // Conceded: the match result alone, with no game award (online-game#C48).
                this.state == Snapshot.State.MatchOver &&
                    matchResult?.reason == MatchResult.Reason.Concession -> OnlineAbove(
                    headline = if (matchResult.winner == seat) {
                        OnlineHeadline.WonByConcession
                    } else {
                        OnlineHeadline.LostByConcession
                    }
                )
                (
                    this.state == Snapshot.State.BetweenGames ||
                        this.state == Snapshot.State.MatchOver
                    ) &&
                    result != null -> OnlineAbove(
                    OnlineEyebrow.GameOver,
                    when {
                        this.state == Snapshot.State.MatchOver && matchResult != null ->
                            when (matchResult.winner) {
                                null -> OnlineHeadline.MatchDrawn
                                seat -> OnlineHeadline.YouWonMatch
                                else -> OnlineHeadline.YouLostMatch
                            }
                        // Your Next game is confirmed (online-game#C44).
                        this.state == Snapshot.State.BetweenGames &&
                            match.ready?.of(seat) == true -> OnlineHeadline.WaitingReady
                        result.winner == null -> OnlineHeadline.Draw(stake)
                        result.winner == seat -> OnlineHeadline.YouWin(stake)
                        else -> OnlineHeadline.Wins(result.winner, stake)
                    },
                    listOfNotNull(
                        OnlineLine.Reason(
                            result.reason,
                            byYou = result.winner != null && result.winner != seat
                        ),
                        readiness(seat)
                    )
                )
                this.state == Snapshot.State.AwaitingDraw && draw != null ->
                    if (draw.responder == seat) {
                        OnlineAbove(headline = OnlineHeadline.DrawOffered(draw.offerer))
                    } else {
                        OnlineAbove(
                            headline = OnlineHeadline.WaitingFor(draw.responder),
                            // One caption: You offered a draw, then the queued move in its
                            // place once confirmed (online-game, queuedMove).
                            lines = listOf(
                                queuedMove?.let { OnlineLine.QueuedMove(it) }
                                    ?: OnlineLine.YouOfferedDraw
                            )
                        )
                    }
                this.state == Snapshot.State.AwaitingDouble && offer != null ->
                    if (offer.responder == seat) {
                        OnlineAbove(headline = OnlineHeadline.Doubles(offer.offerer, stake * 2))
                    } else {
                        OnlineAbove(
                            headline = OnlineHeadline.WaitingFor(offer.responder),
                            lines = listOf(OnlineLine.YouDoubled(stake * 2))
                        )
                    }
                this.state == Snapshot.State.AwaitingAutomatic && automatic != null -> {
                    val onlyOne = OnlineLine.OnlyOneWins(automatic.currentStake)
                    val answer = automatic.yourAnswer
                    if (answer == null) {
                        OnlineAbove(
                            OnlineEyebrow.ChoiceIsPrivate,
                            OnlineHeadline.AutomaticDouble,
                            listOf(onlyOne)
                        )
                    } else {
                        OnlineAbove(
                            OnlineEyebrow.ChoiceIsPrivate,
                            OnlineHeadline.WaitingFor(seat.opponent),
                            listOf(OnlineLine.YouChose(answer), onlyOne)
                        )
                    }
                }
                else -> {
                    val took = state.took
                    OnlineAbove(
                        headline = if (position.sideToMove == seat) {
                            OnlineHeadline.YourMove
                        } else {
                            OnlineHeadline.ToMove(position.sideToMove)
                        },
                        lines = listOfNotNull(
                            OnlineLine.Check.takeIf { inCheck == true },
                            when {
                                position.sideToMove != seat -> null
                                state.queueMoveTooLate -> OnlineLine.QueueTooLate
                                // This turn's offer is used and the game is playing again: it
                                // was declined (online-game#C55).
                                !offerDrawAvailable -> OnlineLine.DrawDeclined
                                else -> null
                            },
                            when {
                                took == null -> null
                                took.taker == seat -> OnlineLine.YouTook(took.stake)
                                else -> OnlineLine.Took(took.taker, took.stake)
                            },
                            OnlineLine.BothContinued.takeIf {
                                automaticOutcome?.outcome ==
                                    AutomaticOutcome.Outcome.BothContinued
                            }
                        )
                    )
                }
            }
        }

        /**
         * Both Players' readiness between games, by captured name, the opponent's first, as
         * their strip is above yours; none once the match is over (online-game#C44).
         */
        private fun Snapshot.readiness(seat: Side): OnlineLine.Readiness? {
            val ready = match.ready?.takeIf { state == Snapshot.State.BetweenGames }
                ?: return null
            return OnlineLine.Readiness(
                listOf(seat.opponent, seat).map { PlayerReady(names.of(it), ready.of(it)) }
            )
        }

        /** The cube's place and state on [seat]'s phone, live there when it [mayDouble]. */
        private fun Snapshot.cubeView(seat: Side, mayDouble: Boolean): CubeView {
            val result = result?.takeIf { finished }
            val held = nextDoubler ?: seat
            return when {
                result != null ->
                    CubeView(
                        stake,
                        CubePlace.Final(result.winner ?: held, result.winner),
                        CubeState.Held
                    )
                state == Snapshot.State.AwaitingDouble ->
                    CubeView(stake * 2, CubePlace.Centre, CubeState.Offered)
                else -> CubeView(
                    stake,
                    nextDoubler?.let { CubePlace.Owned(it) } ?: CubePlace.Free(seat),
                    when {
                        state == Snapshot.State.AwaitingAutomatic -> CubeState.Automatic
                        mayDouble -> CubeState.Live
                        else -> CubeState.Held
                    }
                )
            }
        }

        /** Whether a game of the match has finished and its board shows the result. */
        private val Snapshot.finished: Boolean
            get() = state == Snapshot.State.BetweenGames || state == Snapshot.State.MatchOver

        private fun Snapshot.checkedKing(): Square? {
            val position = position ?: return null
            val marked = when (state) {
                Snapshot.State.BetweenGames, Snapshot.State.MatchOver ->
                    result?.reason == EndReason.Checkmate
                else -> inCheck == true
            }
            return position.kingSquare().takeIf { marked }
        }
    }
}

/**
 * Whether [winner] winning this game's stake now takes them to the match's target or past it,
 * so a resignation or a decline would end the match too (online-game#C62).
 */
internal fun Snapshot.awardEndsMatch(winner: Side): Boolean =
    match.score.halvesOf(winner) + stake * 2 >= match.target * 2

/** [side]'s total in half points. */
private fun MatchScore.halvesOf(side: Side): Int =
    if (side == Side.White) whiteHalves else blackHalves

/** The band above the board: an [eyebrow] when needed, the [headline], then its [lines]. */
data class OnlineAbove(
    val eyebrow: OnlineEyebrow? = null,
    val headline: OnlineHeadline,
    val lines: List<OnlineLine> = emptyList()
)

sealed interface OnlineEyebrow {
    /** `lastConfirmed`, over a board that may be out of date. */
    data object LastConfirmed : OnlineEyebrow

    /** `automaticPrivate`. */
    data object ChoiceIsPrivate : OnlineEyebrow

    /** `gameOver`. */
    data object GameOver : OnlineEyebrow
}

sealed interface OnlineHeadline {
    /** `turn`, on your turn. */
    data object YourMove : OnlineHeadline

    /** `turn`, on the opponent's: the [side] to move. */
    data class ToMove(val side: Side) : OnlineHeadline

    /** `doubled`, for the responder: the [offerer] doubles to [stake], the next stake. */
    data class Doubles(val offerer: Side, val stake: Int) : OnlineHeadline

    /** `waitingResponse` or `automaticWaiting`: waiting for [side] to answer. */
    data class WaitingFor(val side: Side) : OnlineHeadline

    /** `automaticTitle`. */
    data object AutomaticDouble : OnlineHeadline

    /** `win`, from this phone's point of view. */
    data class YouWin(val stake: Int) : OnlineHeadline

    /** `loss`: the opponent's [side] wins [stake]. */
    data class Wins(val side: Side, val stake: Int) : OnlineHeadline

    /** `draw`: half the [stake] each. */
    data class Draw(val stake: Int) : OnlineHeadline

    /** `matchWin`. */
    data object YouWonMatch : OnlineHeadline

    /** `matchLoss`. */
    data object YouLostMatch : OnlineHeadline

    /** `matchDraw`. */
    data object MatchDrawn : OnlineHeadline

    /** `wonByConcession`. */
    data object WonByConcession : OnlineHeadline

    /** `lostByConcession`. */
    data object LostByConcession : OnlineHeadline

    /** `waitingReady`: your Next game is confirmed and the opponent's isn't. */
    data object WaitingReady : OnlineHeadline

    /** `drawOffered`, for the recipient: the [offerer] offered a draw. */
    data class DrawOffered(val offerer: Side) : OnlineHeadline

    /** `checking`. */
    data object Checking : OnlineHeadline

    /** `checkingAction`. */
    data object CheckingAction : OnlineHeadline

    /** `disconnected`. */
    data object Disconnected : OnlineHeadline

    /** `rejectedAction`. */
    data object Rejected : OnlineHeadline

    /** `promotion`. */
    data object PromotePawn : OnlineHeadline
}

sealed interface OnlineLine {
    /** `check`: the caption under the turn. */
    data object Check : OnlineLine

    /**
     * `rejectedAction`, under the headline of a double, an automatic double or a result that
     * the refresh after a rejection landed on.
     */
    data object Rejected : OnlineLine

    /** `youDoubled`: the offerer's caption, at the next [stake]. */
    data class YouDoubled(val stake: Int) : OnlineLine

    /** `took`: you took the double, now at [stake]. */
    data class YouTook(val stake: Int) : OnlineLine

    /** `took`: the opponent's [side] took your double, now at [stake]. */
    data class Took(val side: Side, val stake: Int) : OnlineLine

    /** `youOfferedDraw`: the offerer's caption while the offer waits. */
    data object YouOfferedDraw : OnlineLine

    /** `queuedMove`: the offerer's own confirmed queued [move], under the waiting headline. */
    data class QueuedMove(val move: Move) : OnlineLine

    /** `drawDeclined`: under the offerer's turn after a decline, until they move. */
    data object DrawDeclined : OnlineLine

    /** `queueMoveTooLate`: as [DrawDeclined], when their queue arrived after it. */
    data object QueueTooLate : OnlineLine

    /**
     * `ready` / `notReady`: each Player's readiness between games, the caption under the
     * result's reason line.
     */
    data class Readiness(val players: List<PlayerReady>) : OnlineLine

    /** `automaticBothContinued`. */
    data object BothContinued : OnlineLine

    /** `automaticOwnChoice`: your own confirmed [answer]. */
    data class YouChose(val answer: AutomaticAnswer) : OnlineLine

    /** `automaticOnlyOne`: the sole player continuing wins the current [stake]. */
    data class OnlyOneWins(val stake: Int) : OnlineLine

    /**
     * `reason`: why the game ended, [byYou] when you resigned, declined or stopped and lost
     * for it.
     */
    data class Reason(val reason: EndReason, val byYou: Boolean) : OnlineLine
}

/** Whether the Player captured as [name] is [ready] for the next game. */
data class PlayerReady(val name: String?, val ready: Boolean)

/** The tag on a strip (`tags`). */
enum class StripTag { YourMove, ToMove, NotConfirmed, Paused }

/** What the answer row holds: everything that comes to you (online-game#C36). */
sealed interface OnlineAnswers {
    /**
     * Take and Decline at the current [stake]; Decline [endsMatch] when the offerer's award
     * would take them to the match's target or past it (online-game#C62).
     */
    data class Double(val stake: Int, val endsMatch: Boolean = false) : OnlineAnswers

    /** Accept draw, for half the [stake] each, and Decline draw, to play on. */
    data class Draw(val stake: Int) : OnlineAnswers

    /** Continue and Stop at an automatic double from [stake] to [proposed]. */
    data class Automatic(val stake: Int, val proposed: Int) : OnlineAnswers

    data object Retry : OnlineAnswers

    /** Cancel, keeping the pawn on [square]. */
    data class CancelPromotion(val square: Square) : OnlineAnswers

    /**
     * Between games: Next game, while yours isn't confirmed ([nextGame]), and Leave match
     * (online-game#C44, C47).
     */
    data class BetweenGames(val nextGame: Boolean) : OnlineAnswers

    /** Play again and Home, at match over (online-game#C48). */
    data object NextSteps : OnlineAnswers
}

/** What the connection chip says (online-game, Connection chip): the word carries the state. */
enum class ConnectionChipState { Connected, Checking, Offline }

/** The connection chip for this connection, or none once there is no game to be current. */
fun Connection.chip(): ConnectionChipState? = when (this) {
    Connection.Current -> ConnectionChipState.Connected
    Connection.Checking, Connection.ActionPending -> ConnectionChipState.Checking
    Connection.Disconnected -> ConnectionChipState.Offline
    Connection.Removed, Connection.Expired, Connection.Cancelled, Connection.SignedOut -> null
}
