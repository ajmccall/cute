package md.alasdair.cute.onlinegame

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import md.alasdair.cute.R
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.Side
import md.alasdair.cute.game.Answer
import md.alasdair.cute.game.BandAboveText
import md.alasdair.cute.game.Spoken
import md.alasdair.cute.game.plain
import md.alasdair.cute.game.points
import md.alasdair.cute.game.pointsTotal
import md.alasdair.cute.game.promptText
import md.alasdair.cute.game.sideName

/*
 * The online board's words: what the band above and the strips say for an OnlineBoardView,
 * from this phone's point of view, as shown and as screen readers hear them (online-game,
 * Interface text).
 */

/**
 * The band above for [above] on [seat]'s phone, as shown and as read. A draw offer's hint is read
 * apart, with the offer itself once it has been announced in full, [offerAnnounced], as the
 * heading then reads the turn alone (online-game#C58).
 */
@Composable
internal fun onlineAboveText(
    above: OnlineAbove,
    seat: Side,
    offerAnnounced: Boolean = false
): BandAboveText {
    val offered = above.headline is OnlineHeadline.DrawOffered
    val opponent = sideName(seat.opponent)
    val captions = mutableListOf<OnlineLine.Caption>()
    var reason: Spoken? = null
    above.lines.forEach { line ->
        when (line) {
            is OnlineLine.OnlyOneWins ->
                reason = plain(stringResource(R.string.automatic_only_one, points(line.stake)))
            is OnlineLine.Reason -> reason = plain(onlineReasonText(line, opponent))
            is DrawHint -> reason = plain(drawHintText(line, opponent))
            OnlineLine.YourClockRuns ->
                reason = plain(stringResource(R.string.online_offline_clock))
            OnlineLine.ResultOnReconnecting ->
                reason = plain(stringResource(R.string.online_offline_zero))
            is OnlineLine.Caption -> captions += line
        }
    }
    val headline = onlineHeadlineText(above.headline)
    val hint = reason?.spoken.orEmpty()
    return BandAboveText(
        eyebrow = above.eyebrow?.let { onlineEyebrowText(it, opponent) },
        signal = above.eyebrow == OnlineEyebrow.ChoiceIsPrivate,
        headline = headline,
        captions = if (captions.isEmpty()) {
            emptyList()
        } else {
            listOf(onOneLine(captions.map { onlineCaptionText(it) }))
        },
        reason = reason,
        apart = when {
            offered && offerAnnounced -> "${headline.spoken} $hint"
            offered -> hint
            offerAnnounced && above.withoutOffer() != null ->
                "${stringResource(R.string.online_you_offered_draw)}. $hint"
            else -> null
        }
    )
}

/**
 * How a draw offer to answer is announced in full (`drawOfferedAnnouncement`): the [offer] with
 * the turn as it stands, then each of the [answers], then what else declines it.
 */
@Composable
internal fun drawOfferedText(offer: String, answers: List<Answer>): String =
    promptText(offer, answers) + " " + stringResource(R.string.online_draw_also_declines)

/** The line under a draw message's caption, naming the [opponent] by colour. */
@Composable
private fun drawHintText(hint: DrawHint, opponent: String): String = when (hint) {
    DrawHint.AnswerOrWait -> stringResource(R.string.online_draw_answer_or_wait)
    DrawHint.OrPlayOn -> stringResource(R.string.online_draw_or_play_on)
    DrawHint.StandsUntilAnswer -> stringResource(R.string.online_draw_stands, opponent)
    DrawHint.MoveDeclines -> stringResource(R.string.online_draw_move_declines, opponent)
    DrawHint.OfferAgainNextTurn -> stringResource(R.string.online_draw_offer_again)
    DrawHint.PromotionDeclines -> stringResource(R.string.online_draw_promotion_declines)
}

/** The eyebrow over the headline, as shown and as read. */
@Composable
private fun onlineEyebrowText(eyebrow: OnlineEyebrow, opponent: String): Spoken = when (eyebrow) {
    OnlineEyebrow.LastConfirmed -> plain(stringResource(R.string.online_last_confirmed))
    OnlineEyebrow.ChoiceIsPrivate -> plain(stringResource(R.string.online_choice_private))
    OnlineEyebrow.GameOver -> plain(stringResource(R.string.game_over))
    is OnlineEyebrow.OpponentReady -> onOneLine(
        listOf(
            plain(stringResource(R.string.game_over)),
            plain(stringResource(R.string.online_ready, eyebrow.name ?: opponent))
        )
    )
    OnlineEyebrow.Rejected -> plain(stringResource(R.string.online_action_rejected))
}

/** [parts] on one line, shown with a dot between them and read as sentences. */
@Composable
private fun onOneLine(parts: List<Spoken>) = Spoken(
    parts.joinToString(stringResource(R.string.online_caption_separator)) { it.shown },
    parts.joinToString(". ") { it.spoken.removeSuffix(".") }
)

/** One caption under the headline, as shown and as read. */
@Composable
private fun onlineCaptionText(line: OnlineLine.Caption): Spoken = when (line) {
    OnlineLine.Check -> plain(stringResource(R.string.check))
    OnlineLine.Rejected -> plain(stringResource(R.string.online_action_rejected))
    is OnlineLine.YouDoubled -> plain(stringResource(R.string.online_you_doubled, line.stake))
    is OnlineLine.YouTook -> plain(stringResource(R.string.online_you_took, line.stake))
    is OnlineLine.Took -> plain(stringResource(R.string.took, sideName(line.side), line.stake))
    OnlineLine.BothContinued -> plain(stringResource(R.string.online_both_continued))
    OnlineLine.ClocksStartAfterYourMove ->
        plain(stringResource(R.string.online_first_move))
    is OnlineLine.Turn -> onlineHeadlineText(line.headline)
    OnlineLine.YouOfferedDraw -> plain(stringResource(R.string.online_you_offered_draw))
    OnlineLine.DrawDeclined -> plain(stringResource(R.string.online_draw_declined))
    is OnlineLine.DrawCaption -> onOneLine(line.parts.map { onlineCaptionText(it) })
    is OnlineLine.YouChose ->
        plain(stringResource(R.string.online_you_chose, onlineChoiceName(line.answer)))
}

/** The band above's headline, as shown and as read (online-game, Interface text). */
@Composable
internal fun onlineHeadlineText(headline: OnlineHeadline): Spoken = when (headline) {
    OnlineHeadline.YourMove -> plain(stringResource(R.string.your_move))
    is OnlineHeadline.ToMove -> plain(stringResource(R.string.turn, sideName(headline.side)))
    is OnlineHeadline.Doubles ->
        plain(stringResource(R.string.doubled, sideName(headline.offerer), headline.stake))
    is OnlineHeadline.WaitingFor ->
        plain(stringResource(R.string.online_waiting_for, sideName(headline.side)))
    OnlineHeadline.AutomaticDouble -> plain(stringResource(R.string.automatic_title))
    is OnlineHeadline.YouWin -> plain(
        stringResource(R.string.online_you_win, points(headline.stake))
    )
    is OnlineHeadline.Wins ->
        plain(stringResource(R.string.win_points, sideName(headline.side), points(headline.stake)))
    is OnlineHeadline.Draw -> {
        val each = pointsTotal(headline.stake)
        Spoken(
            stringResource(R.string.draw_each, each.shown),
            stringResource(R.string.draw_each, each.spoken)
        )
    }
    OnlineHeadline.YouWonMatch -> plain(stringResource(R.string.online_match_win))
    OnlineHeadline.YouLostMatch -> plain(stringResource(R.string.online_match_loss))
    OnlineHeadline.MatchDrawn -> plain(stringResource(R.string.online_match_draw))
    OnlineHeadline.WonByConcession -> plain(stringResource(R.string.online_won_by_concession))
    OnlineHeadline.LostByConcession -> plain(stringResource(R.string.online_lost_by_concession))
    is OnlineHeadline.DrawOffered ->
        plain(stringResource(R.string.online_draw_offered, sideName(headline.offerer)))
    OnlineHeadline.Checking -> plain(stringResource(R.string.online_checking))
    OnlineHeadline.CheckingAction -> plain(stringResource(R.string.online_action_checking))
    OnlineHeadline.Disconnected -> plain(stringResource(R.string.online_disconnected))
    OnlineHeadline.Rejected -> plain(stringResource(R.string.online_action_rejected))
    OnlineHeadline.PromotePawn -> plain(stringResource(R.string.promotion))
}

/** The reason line on the finished board, naming the [opponent] by colour and you as you. */
@Composable
private fun onlineReasonText(line: OnlineLine.Reason, opponent: String): String =
    when (line.reason) {
        EndReason.Checkmate -> stringResource(R.string.ended_checkmate)
        EndReason.Stalemate -> stringResource(R.string.ended_stalemate)
        EndReason.InsufficientMaterial -> stringResource(R.string.ended_insufficient_material)
        EndReason.Agreement, EndReason.AgreedDraw -> stringResource(R.string.ended_agreed)
        EndReason.Resignation -> if (line.byYou) {
            stringResource(R.string.online_you_resigned)
        } else {
            stringResource(R.string.ended_resigned, opponent)
        }
        EndReason.DoubleDeclined -> if (line.byYou) {
            stringResource(R.string.online_you_declined)
        } else {
            stringResource(R.string.online_declined_yours, opponent)
        }
        EndReason.OpponentStopped -> if (line.byYou) {
            stringResource(R.string.online_you_stopped, opponent)
        } else {
            stringResource(R.string.online_you_continued, opponent)
        }
        EndReason.OutOfTime -> if (line.byYou) {
            stringResource(R.string.online_you_ran_out_of_time)
        } else {
            stringResource(R.string.ended_out_of_time, opponent)
        }
        EndReason.BothStopped -> stringResource(R.string.ended_both_stopped)
    }

@Composable
private fun onlineChoiceName(answer: AutomaticAnswer) = stringResource(
    when (answer) {
        AutomaticAnswer.Continue -> R.string.automatic_continue
        AutomaticAnswer.Stop -> R.string.automatic_stop
    }
)

/**
 * The tallest things the band above ever holds on [seat]'s phone, at this width and text size:
 * each draw message with the turn in check, the turn in check after a take and an automatic
 * double, a double, an automatic double before and after answering, the longest results, with the
 * opponent ready by the [names] captured for this match, the first move's caption, and the
 * connection and action headlines. What can have a rejected action said beside it in the caption
 * has it.
 */
@Composable
internal fun onlineAboveTemplates(seat: Side, names: SeatNames): List<BandAboveText> {
    val drawMessages = listOf(OnlineHeadline.YourMove, OnlineHeadline.ToMove(Side.Black))
        .flatMap { turn ->
            val offered = drawAbove(DrawNotice.Offered(Side.Black), turn, check = true)
            listOf(
                offered.copy(lines = listOf(OnlineLine.Rejected) + offered.lines),
                drawAbove(DrawNotice.YouOffered, turn, check = true),
                drawAbove(DrawNotice.Declined(canOfferAgain = false), turn, check = true)
            )
        }
    val templates = drawMessages + listOf(
        OnlineAbove(
            headline = OnlineHeadline.ToMove(Side.Black),
            lines = listOf(
                OnlineLine.Check,
                OnlineLine.Took(Side.Black, 64),
                OnlineLine.BothContinued
            )
        ),
        OnlineAbove(
            headline = OnlineHeadline.Doubles(Side.Black, 64),
            lines = listOf(OnlineLine.Rejected)
        ),
        OnlineAbove(
            headline = OnlineHeadline.WaitingFor(Side.Black),
            lines = listOf(OnlineLine.Rejected, OnlineLine.YouDoubled(64))
        ),
        OnlineAbove(
            OnlineEyebrow.ChoiceIsPrivate,
            OnlineHeadline.AutomaticDouble,
            listOf(OnlineLine.OnlyOneWins(32))
        ),
        OnlineAbove(
            headline = OnlineHeadline.WaitingFor(Side.Black),
            lines = listOf(
                OnlineLine.Rejected,
                OnlineLine.YouChose(AutomaticAnswer.Continue),
                OnlineLine.OnlyOneWins(32)
            )
        ),
        OnlineAbove(
            OnlineEyebrow.OpponentReady(names.of(seat.opponent)),
            OnlineHeadline.Wins(Side.Black, 32),
            listOf(OnlineLine.Reason(EndReason.OpponentStopped, byYou = true))
        ),
        OnlineAbove(
            OnlineEyebrow.OpponentReady(names.of(seat.opponent)),
            OnlineHeadline.Draw(32),
            listOf(OnlineLine.Reason(EndReason.BothStopped, byYou = false))
        ),
        OnlineAbove(
            OnlineEyebrow.GameOver,
            OnlineHeadline.YouLostMatch,
            listOf(OnlineLine.Reason(EndReason.OpponentStopped, byYou = true))
        ),
        OnlineAbove(
            OnlineEyebrow.LastConfirmed,
            OnlineHeadline.Disconnected,
            listOf(OnlineLine.ResultOnReconnecting)
        ),
        OnlineAbove(
            headline = OnlineHeadline.YourMove,
            lines = listOf(OnlineLine.ClocksStartAfterYourMove)
        ),
        OnlineAbove(OnlineEyebrow.LastConfirmed, OnlineHeadline.Checking),
        OnlineAbove(
            headline = OnlineHeadline.PromotePawn,
            lines = listOf(DrawHint.PromotionDeclines)
        ),
        OnlineAbove(headline = OnlineHeadline.CheckingAction),
        OnlineAbove(headline = OnlineHeadline.Rejected)
    )
    return templates.map { onlineAboveText(it, seat) }
}
