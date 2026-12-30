package md.alasdair.cute.onlinegame

import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Piece
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.kingSquare
import md.alasdair.cute.chess.play
import md.alasdair.cute.game.CubePlace
import md.alasdair.cute.game.CubeState
import md.alasdair.cute.game.CubeView
import md.alasdair.cute.game.Took
import md.alasdair.cute.localgame.data.MatchScore

/**
 * What the online game screen says on this phone (online-game, Screens and surfaces): the band
 * above the board, how each strip's Clock looks, the cube's place and state, whether Resign is
 * live in the actions row, and what the answer row holds. Your Seat is always the bottom strip.
 * The screen words these; nothing here is text.
 */
data class OnlineBoardView(
    /** What the board alone shows. Everything else here is about the latest position. */
    val shown: ShownPosition,
    val above: OnlineAbove,
    val cube: CubeView,
    /** Whether the cube in the centre answers the offer: only the responder's, while current. */
    val cubeAnswers: Boolean,
    /** Whether your strip says Not confirmed, its one tag (`tags`). */
    val notConfirmed: Boolean,
    val yourClock: ClockLook,
    val opponentClock: ClockLook,
    /**
     * Whether Resign acts now: on either player's turn while nothing waits, whether or not a
     * draw offer is open (online-game#C46); otherwise it pauses in place.
     */
    val resignLive: Boolean,
    /**
     * Offer draw acts only on your turn while nothing waits, no draw offer is open and this
     * turn's offer is unused (online-game#C51); otherwise it pauses in place.
     */
    val offerDrawLive: Boolean = false,
    /** Whether your own draw offer is open: Offer draw then reads Draw offered (`drawOfferOpen`). */
    val drawOfferOpen: Boolean = false,
    val answers: OnlineAnswers?,
    val answersLive: Boolean,
    /** Whether a piece of yours can be selected and moved now. */
    val canMove: Boolean,
    /**
     * Whether the board is dimmed: while a doubling decision waits, during promotion, and while
     * the player looks back.
     */
    val locked: Boolean,
    /**
     * Whether the move arrows work. Both pause while a promotion piece is being chosen, while
     * this phone's own move or double is unconfirmed and while a double or an automatic double
     * waits; they need no connection (online-game#C82).
     */
    val canStep: Boolean,
    /** Whether the game is over: only the move arrows are left in the actions row. */
    val gameOver: Boolean,
    /**
     * Where the move this phone sent that isn't confirmed goes: its destination is marked, also
     * offline, where the board shows the last confirmed position (online-game#C38).
     */
    val unconfirmed: Set<Square> = emptySet(),
    /** Your confirmed match total, in half points, on your strip (online-game#C42). */
    val yourTotal: Int = 0,
    /** The opponent's confirmed match total, in half points, on their strip. */
    val opponentTotal: Int = 0
) {
    /**
     * This screen while the player looks back at [earlier]: the board alone changes, dimmed and
     * not playable, and the cube lies flat (online-game#C79).
     */
    fun lookingBackAt(earlier: ShownPosition): OnlineBoardView =
        withCubePaused().copy(shown = earlier, canMove = false, locked = true)

    /**
     * This screen while a confirmation is open: the game actions, the move arrows, the cube, the
     * answers and the board pause where they are.
     */
    fun whileConfirming(): OnlineBoardView = withCubePaused().copy(
        resignLive = false,
        offerDrawLive = false,
        answersLive = false,
        canMove = false,
        locked = true,
        canStep = false
    )

    /** This screen with the cube lying flat where it is, doing nothing (online-game#C35). */
    private fun withCubePaused(): OnlineBoardView = copy(
        cube = when (cube.state) {
            CubeState.Live -> cube.copy(state = CubeState.Held)
            CubeState.Offered -> cube.copy(state = CubeState.Waiting)
            else -> cube
        },
        cubeAnswers = false
    )

    companion object {
        /**
         * The screen for [state], or null without a confirmed position and Seat to show. A
         * [promotion] pending on that square pauses the game actions and the cube, as a decision
         * does, and so does a running Clock at zero, [ranOut], until the service decides
         * (online-game#C69).
         */
        fun of(
            state: OnlineGameState,
            promotion: Square? = null,
            ranOut: Boolean = state.game?.clocks?.ranOut == true
        ): OnlineBoardView? {
            val game = state.game ?: return null
            val seat = state.seat ?: return null
            val position = game.position ?: return null
            val current = state.connection == Connection.Current
            val playing = game.state == Snapshot.State.Playing
            // Play goes on: current, nothing waits for an answer, no promotion choice open and
            // time left on the running Clock.
            val playingNow = current && playing && promotion == null && !ranOut
            val yourMoveNow = playingNow && position.sideToMove == seat
            val offer = game.pendingDouble?.takeIf { game.state == Snapshot.State.AwaitingDouble }
            val answers = answersOf(game, seat, state.connection, promotion)
            // A saved move can meet a game that already holds it, where it isn't legal again.
            val sent = state.unconfirmedMove
                ?.takeIf { state.connection == Connection.ActionPending && it in game.legalMoves }
            return OnlineBoardView(
                shown = ShownPosition(
                    sent?.let(position::play) ?: position,
                    lastMove = game.moveHistory.lastOrNull()?.let { playedMove(it, position) },
                    check = game.checkedKing().takeIf { sent == null }
                ),
                above = aboveOf(state, game, seat, promotion, ranOut),
                cube = game.cubeView(seat, mayDouble = playingNow && game.mayDouble(seat)),
                cubeAnswers = current && offer?.responder == seat,
                notConfirmed = state.actionUnconfirmed,
                yourClock = game.clockLook(seat, ranOut),
                opponentClock = game.clockLook(seat.opponent, ranOut),
                resignLive = playingNow,
                offerDrawLive = yourMoveNow && game.offerDrawAvailable,
                drawOfferOpen = playing && game.pendingDraw?.offerer == seat,
                answers = answers,
                answersLive = when (answers) {
                    OnlineAnswers.Retry, is OnlineAnswers.CancelPromotion -> true
                    else -> current && !ranOut
                },
                canMove = yourMoveNow,
                locked = offer != null ||
                    game.state == Snapshot.State.AwaitingAutomatic ||
                    promotion != null,
                canStep = promotion == null &&
                    state.unconfirmedMove == null &&
                    !state.doubleUnconfirmed &&
                    (playing || game.finished),
                gameOver = game.finished,
                unconfirmed = state.unconfirmedMove?.let { setOf(it.to) }.orEmpty(),
                yourTotal = game.match.score.halvesOf(seat),
                opponentTotal = game.match.score.halvesOf(seat.opponent)
            ).let { if (current) it else it.withCubePaused() }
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
                game.state == Snapshot.State.Playing &&
                    game.drawOfferTo(seat) != null -> OnlineAnswers.Draw(game.stake)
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
            promotion: Square?,
            ranOut: Boolean
        ): OnlineAbove {
            val lastConfirmed = OnlineEyebrow.LastConfirmed
            // A rejected action is said over the position as it was, once the refresh after it
            // is current. While play goes on it is the headline, over any draw message's
            // caption; when the refresh lands on something that comes to you, a double, an
            // automatic double, a draw offer or the result, that headline stays, and this
            // takes the eyebrow's place, or comes first in the caption where there is no
            // eyebrow, so it never adds a line (online-game#C38, C85).
            val rejected = state.actionRejected
            return when {
                state.connection == Connection.Disconnected ->
                    OnlineAbove(
                        lastConfirmed,
                        OnlineHeadline.Disconnected,
                        listOfNotNull(
                            when {
                                ranOut -> OnlineLine.ResultOnReconnecting
                                game.clocks.running == seat -> OnlineLine.YourClockRuns
                                else -> null
                            }
                        )
                    )
                state.connection == Connection.ActionPending ->
                    OnlineAbove(headline = OnlineHeadline.CheckingAction)
                state.connection == Connection.Checking ->
                    OnlineAbove(lastConfirmed, OnlineHeadline.Checking)
                rejected &&
                    game.state == Snapshot.State.Playing &&
                    game.drawOfferTo(seat) == null ->
                    OnlineAbove(
                        headline = OnlineHeadline.Rejected,
                        lines = game.aboveFor(seat, state).lines
                            .filter { it is OnlineLine.DrawCaption || it is DrawHint }
                    )
                promotion != null -> OnlineAbove(
                    headline = OnlineHeadline.PromotePawn,
                    lines = listOfNotNull(
                        DrawHint.PromotionDeclines.takeIf { game.drawOfferTo(seat) != null }
                    )
                )
                rejected -> game.aboveFor(seat, state).let { above ->
                    if (above.eyebrow != null) {
                        above.copy(eyebrow = OnlineEyebrow.Rejected)
                    } else {
                        above.copy(lines = listOf(OnlineLine.Rejected) + above.lines)
                    }
                }
                else -> game.aboveFor(seat, state)
            }
        }

        private fun Snapshot.aboveFor(seat: Side, state: OnlineGameState): OnlineAbove {
            val position = checkNotNull(position)
            val offer = pendingDouble
            val automatic = pendingAutomatic
            val result = result
            val matchResult = match.result
            val ready = match.ready?.takeIf { this.state == Snapshot.State.BetweenGames }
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
                    if (ready?.of(seat) == false && ready.of(seat.opponent)) {
                        OnlineEyebrow.OpponentReady(names.of(seat.opponent))
                    } else {
                        OnlineEyebrow.GameOver
                    },
                    when {
                        this.state == Snapshot.State.MatchOver && matchResult != null ->
                            when (matchResult.winner) {
                                null -> OnlineHeadline.MatchDrawn
                                seat -> OnlineHeadline.YouWonMatch
                                else -> OnlineHeadline.YouLostMatch
                            }
                        // Your Next game is confirmed (online-game#C44).
                        ready?.of(seat) == true -> OnlineHeadline.WaitingFor(seat.opponent)
                        result.winner == null -> OnlineHeadline.Draw(stake)
                        result.winner == seat -> OnlineHeadline.YouWin(stake)
                        else -> OnlineHeadline.Wins(result.winner, stake)
                    },
                    listOf(
                        OnlineLine.Reason(
                            result.reason,
                            byYou = result.winner != null && result.winner != seat
                        )
                    )
                )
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
                            headline = OnlineHeadline.WaitingFor(seat.opponent),
                            lines = listOf(OnlineLine.YouChose(answer), onlyOne)
                        )
                    }
                }
                else -> {
                    val took = state.took
                    val turn = if (position.sideToMove == seat) {
                        OnlineHeadline.YourMove
                    } else {
                        OnlineHeadline.ToMove(position.sideToMove)
                    }
                    val check = inCheck == true
                    // A draw message shows alone (online-game#C10, C24).
                    drawNotice(seat, took)?.let { drawAbove(it, turn, check) } ?: OnlineAbove(
                        headline = turn,
                        lines = listOfNotNull(
                            OnlineLine.Check.takeIf { check },
                            when {
                                took == null -> null
                                took.taker == seat -> OnlineLine.YouTook(took.stake)
                                else -> OnlineLine.Took(took.taker, took.stake)
                            },
                            OnlineLine.BothContinued.takeIf {
                                automaticOutcome?.outcome ==
                                    AutomaticOutcome.Outcome.BothContinued
                            }
                        ).ifEmpty {
                            // Black's first move, once White has made theirs (online-game#C65).
                            listOfNotNull(
                                OnlineLine.ClocksStartAfterYourMove.takeIf {
                                    turn == OnlineHeadline.YourMove &&
                                        seat == Side.Black &&
                                        position.fullmoveNumber == 1
                                }
                            )
                        }
                    )
                }
            }
        }

        /**
         * What a draw offer has to say on [seat]'s phone during play: an open offer, or your own
         * declined one, which waits while the message of a take lasts (online-game#C52, C55).
         */
        private fun Snapshot.drawNotice(seat: Side, took: Took?): DrawNotice? = when {
            drawOfferTo(seat) != null -> DrawNotice.Offered(seat.opponent)
            pendingDraw != null -> DrawNotice.YouOffered
            drawDeclined && took == null -> DrawNotice.Declined(canOfferAgain = offerDrawAvailable)
            else -> null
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
                    CubeView(
                        stake * 2,
                        CubePlace.Centre,
                        if (pendingDouble?.offerer == seat) CubeState.Waiting else CubeState.Offered
                    )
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

        /**
         * How [side]'s Clock looks: marked while the game is under way and [side] is to move,
         * filled while it runs and outlined while it doesn't, whether or not this board is
         * current; otherwise plain (online-game#C64, C66).
         */
        private fun Snapshot.clockLook(side: Side, ranOut: Boolean): ClockLook = when {
            finished || position?.sideToMove != side -> ClockLook.Plain
            clocks.running == side && !ranOut -> ClockLook.Filled
            else -> ClockLook.Outlined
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
 * The position on the board, with the marks that belong to it: the last confirmed one, or, until
 * the service replies to a move this phone sent, the one that move makes. That one is only ever
 * shown, never kept (online-game#C38).
 */
data class ShownPosition(
    val position: Position,
    /**
     * The last confirmed move, whoever made it, or none at the opening position. A move that
     * waits for its reply isn't it (online-game#C77).
     */
    val lastMove: PlayedMove?,
    /**
     * The king marked in check while the game is played, or the mated king on the result; none
     * while a move of yours waits for its reply.
     */
    val check: Square?
)

/** A confirmed [move], with the [piece] that made it: a pawn, when it promoted. */
data class PlayedMove(val piece: Piece, val move: Move)

/** [move] as it was played to reach [position]. */
internal fun playedMove(move: Move, position: Position): PlayedMove? = position[move.to]?.let {
    PlayedMove(if (move.promotion == null) it else it.copy(type = PieceType.Pawn), move)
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

/**
 * The band above the board: an [eyebrow] when needed, the [headline], then its [lines]: captions,
 * which share one line, and a reason or hint. With an eyebrow there is no caption, so the band
 * fits above the board (online-game#C85).
 */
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

    /** `gameOver`, then `ready`: the opponent, captured as [name], is ready for the next game. */
    data class OpponentReady(val name: String?) : OnlineEyebrow

    /**
     * `rejectedAction`, in place of the eyebrow of an automatic double or a result that the
     * refresh after a rejection landed on.
     */
    data object Rejected : OnlineEyebrow
}

sealed interface OnlineHeadline {
    /** `turn`, on your turn. */
    data object YourMove : OnlineHeadline

    /** `turn`, on the opponent's: the [side] to move. */
    data class ToMove(val side: Side) : OnlineHeadline

    /** `doubled`, for the responder: the [offerer] doubles to [stake], the next stake. */
    data class Doubles(val offerer: Side, val stake: Int) : OnlineHeadline

    /**
     * `waitingResponse` or `automaticWaiting`, for [side] to answer; or `waitingReady`, for their
     * Next game once yours is confirmed.
     */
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
    /** A caption under the headline. */
    sealed interface Caption : OnlineLine

    /** `check`: the caption under the turn. */
    data object Check : Caption

    /**
     * `rejectedAction`, under the headline of what the refresh after a rejection landed on, where
     * that has no eyebrow: a double, an answered automatic double, a draw offer or a concession.
     */
    data object Rejected : Caption

    /** `youDoubled`: the offerer's caption, at the next [stake]. */
    data class YouDoubled(val stake: Int) : Caption

    /** `took`: you took the double, now at [stake]. */
    data class YouTook(val stake: Int) : Caption

    /** `took`: the opponent's [side] took your double, now at [stake]. */
    data class Took(val side: Side, val stake: Int) : Caption

    /** `turn` as a caption, under an offer's headline: [headline] is the turn's own. */
    data class Turn(val headline: OnlineHeadline) : Caption

    /** `youOfferedDraw`: the offerer's caption while their offer is open. */
    data object YouOfferedDraw : Caption

    /** `drawDeclined`: the offerer's caption after a decline, until they move. */
    data object DrawDeclined : Caption

    /** A draw message's one caption: its [parts] on one line, read one after another. */
    data class DrawCaption(val parts: List<Caption>) : Caption

    /** `automaticBothContinued`. */
    data object BothContinued : Caption

    /** `firstMove`: under the turn on Black's first move, unless another caption shows. */
    data object ClocksStartAfterYourMove : Caption

    /** `offlineClock`: the line under the headline while your own Clock runs. */
    data object YourClockRuns : OnlineLine

    /** `offlineZero`: the line under the headline once the running Clock is at zero. */
    data object ResultOnReconnecting : OnlineLine

    /** `automaticOwnChoice`: your own confirmed [answer]. */
    data class YouChose(val answer: AutomaticAnswer) : Caption

    /** `automaticOnlyOne`: the sole player continuing wins the current [stake]. */
    data class OnlyOneWins(val stake: Int) : OnlineLine

    /**
     * `reason`: why the game ended, [byYou] when you resigned, declined or stopped and lost
     * for it.
     */
    data class Reason(val reason: EndReason, val byYou: Boolean) : OnlineLine
}

/** How a Clock marks whose turn it is (design: Clock). */
enum class ClockLook {
    /** Its Player is to move, and it runs. */
    Filled,

    /** Its Player is to move, and it is stopped. */
    Outlined,

    /** Its Player isn't to move, or the game is over. */
    Plain
}

/** What the answer row holds: everything that comes to you (online-game#C36). */
sealed interface OnlineAnswers {
    /**
     * Take and Decline at the current [stake]; Decline [endsMatch] when the offerer's award
     * would take them to the match's target or past it (online-game#C62).
     */
    data class Double(val stake: Int, val endsMatch: Boolean = false) : OnlineAnswers

    /** Accept draw, for half the [stake] each, and Decline draw, to play on, on either turn. */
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
