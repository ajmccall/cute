package md.alasdair.cute.onlinegame

import md.alasdair.cute.chess.Side

/**
 * What a draw offer has to say on one phone now. [OnlineBoardView] decides which, if any
 * (online-game#C52, C55); [drawAbove] decides how it looks.
 */
internal sealed interface DrawNotice {
    /** The opponent, on [offerer]'s side, offered a draw that this phone can answer. */
    data class Offered(val offerer: Side) : DrawNotice

    /** This phone's own offer is open. */
    data object YouOffered : DrawNotice

    /** This phone's own offer was declined, and it hasn't moved since. */
    data class Declined(val canOfferAgain: Boolean) : DrawNotice
}

/** The line under a draw message's caption, or under promotion's headline. */
enum class DrawHint : OnlineLine {
    /** `drawOfferedHint`, on the opponent's turn. */
    AnswerOrWait,

    /** `drawOfferedHint`, on your turn. */
    OrPlayOn,

    /** `youOfferedDrawHint`, before you move. */
    StandsUntilAnswer,

    /** `youOfferedDrawHint`, after you move. */
    MoveDeclines,

    /** `drawDeclinedHint`, until your next turn starts. */
    OfferAgainNextTurn,

    /** `promotionDeclinesDraw`, while you choose a piece with the opponent's offer open. */
    PromotionDeclines
}

/**
 * The headline, the one caption and the hint under it that say [notice], with the [turn] headline
 * and [check] they share the band with (online-game, Interface text: drawOffered, youOfferedDraw,
 * drawDeclined; design: 3.5 to 3.14). The answers beside them are composed in `decisionAnswers`.
 */
internal fun drawAbove(notice: DrawNotice, turn: OnlineHeadline, check: Boolean): OnlineAbove {
    val inCheck = OnlineLine.Check.takeIf { check }
    val yourTurn = turn == OnlineHeadline.YourMove
    return when (notice) {
        is DrawNotice.Offered -> OnlineAbove(
            headline = OnlineHeadline.DrawOffered(notice.offerer),
            lines = drawLines(
                OnlineLine.Turn(turn),
                inCheck,
                hint = if (yourTurn) DrawHint.OrPlayOn else DrawHint.AnswerOrWait
            )
        )
        DrawNotice.YouOffered -> OnlineAbove(
            headline = turn,
            lines = drawLines(
                inCheck,
                OnlineLine.YouOfferedDraw,
                hint = if (yourTurn) DrawHint.StandsUntilAnswer else DrawHint.MoveDeclines
            )
        )
        is DrawNotice.Declined -> OnlineAbove(
            headline = turn,
            lines = drawLines(
                inCheck,
                OnlineLine.DrawDeclined,
                hint = DrawHint.OfferAgainNextTurn.takeUnless { notice.canOfferAgain }
            )
        )
    }
}

private fun drawLines(vararg caption: OnlineLine.Caption?, hint: DrawHint?): List<OnlineLine> =
    listOfNotNull(OnlineLine.DrawCaption(caption.filterNotNull()), hint)
