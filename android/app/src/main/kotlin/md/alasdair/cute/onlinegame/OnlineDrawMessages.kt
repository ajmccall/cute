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
    data object Declined : DrawNotice
}

/**
 * The headline and the one caption that say [notice], with the [turn] headline and [check] they
 * share the band with (online-game, Interface text: drawOffered, youOfferedDraw, drawDeclined).
 * The answers beside them are composed in `decisionAnswers`. These screens haven't been redrawn
 * for play going on under an offer, so a new layout changes only these two places.
 */
internal fun drawAbove(notice: DrawNotice, turn: OnlineHeadline, check: Boolean): OnlineAbove {
    val inCheck = OnlineLine.Check.takeIf { check }
    return when (notice) {
        is DrawNotice.Offered -> OnlineAbove(
            headline = OnlineHeadline.DrawOffered(notice.offerer),
            lines = drawCaption(OnlineLine.Turn(turn), inCheck)
        )
        DrawNotice.YouOffered ->
            OnlineAbove(headline = turn, lines = drawCaption(inCheck, OnlineLine.YouOfferedDraw))
        DrawNotice.Declined ->
            OnlineAbove(headline = turn, lines = drawCaption(inCheck, OnlineLine.DrawDeclined))
    }
}

private fun drawCaption(vararg parts: OnlineLine.Caption?): List<OnlineLine> =
    listOf(OnlineLine.DrawCaption(parts.filterNotNull()))
