package md.alasdair.cute.localgame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import md.alasdair.cute.R
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.Side
import md.alasdair.cute.game.BandAboveText
import md.alasdair.cute.game.ConfirmText
import md.alasdair.cute.game.Spoken
import md.alasdair.cute.game.bareTotal
import md.alasdair.cute.game.plain
import md.alasdair.cute.game.points
import md.alasdair.cute.game.pointsTotal
import md.alasdair.cute.game.sideName
import md.alasdair.cute.localgame.data.GameRecord
import md.alasdair.cute.localgame.data.MatchScore

/*
 * The game screen's words: what each band, the cube and the board say for a GameScreen, as
 * shown and as screen readers hear them (local-game, Interface text).
 */

/** The ledger as shown, and read as one phrase with units. */
internal class LedgerText(
    val white: Spoken,
    val black: Spoken,
    val shown: String,
    val spoken: String
)

@Composable
internal fun confirmText(confirmation: Confirmation, game: GameRecord?): ConfirmText {
    val stake = game?.cube?.stake ?: 1
    return when (confirmation) {
        Confirmation.Resign -> {
            val side = game?.position?.sideToMove ?: Side.White
            val endsMatch = game?.resigned()?.matchOver == true
            ConfirmText(
                stringResource(R.string.resign),
                stringResource(R.string.confirm_resign, sideName(side)),
                stringResource(
                    if (endsMatch) {
                        R.string.confirm_resign_consequence_match
                    } else {
                        R.string.confirm_resign_consequence
                    },
                    sideName(side.opponent),
                    points(stake)
                ),
                stringResource(R.string.resign)
            )
        }
        Confirmation.Draw -> ConfirmText(
            stringResource(R.string.agree_draw),
            stringResource(R.string.confirm_draw),
            stringResource(
                R.string.confirm_draw_consequence,
                pointsTotal(stake).shown,
                stake
            ),
            stringResource(R.string.agree_draw)
        )
        Confirmation.Replace -> ConfirmText(
            stringResource(R.string.new_match),
            stringResource(R.string.confirm_replace),
            game?.matchScore?.let {
                stringResource(
                    R.string.confirm_replace_consequence,
                    bareTotal(it.whiteHalves).shown,
                    bareTotal(it.blackHalves).shown
                )
            },
            stringResource(R.string.start_new_match)
        )
    }
}

/** The band above for [screen], as shown and as read. */
@Composable
internal fun bandAboveText(screen: GameScreen, game: GameRecord): BandAboveText {
    val above = screen.above
    val eyebrow = when (val e = above.eyebrow) {
        is Eyebrow.ToAnswer -> stringResource(R.string.response, sideName(e.responder))
        is Eyebrow.ChoosePrivately ->
            stringResource(R.string.automatic_choose, sideName(e.responder))
        Eyebrow.GameOver -> stringResource(R.string.game_over)
        null -> null
    }
    val line = above.line
    return BandAboveText(
        eyebrow = eyebrow,
        signal = above.eyebrow is Eyebrow.ToAnswer || above.eyebrow is Eyebrow.ChoosePrivately,
        headline = headlineText(above.headline),
        captions = listOfNotNull(
            stringResource(R.string.check).takeIf { line == BandLine.Check },
            above.took?.let { stringResource(R.string.took, sideName(it.taker), it.stake) }
        ),
        reason = when (line) {
            is BandLine.OnlyOneWins ->
                plain(stringResource(R.string.automatic_only_one, points(line.stake)))
            is BandLine.Reason -> reasonText(line, game)
            else -> null
        }
    )
}

@Composable
internal fun headlineText(headline: Headline): Spoken = when (headline) {
    is Headline.ToMove -> plain(stringResource(R.string.turn, sideName(headline.side)))
    is Headline.Doubles ->
        plain(stringResource(R.string.doubled, sideName(headline.offerer), headline.stake))
    Headline.AutomaticDouble -> plain(stringResource(R.string.automatic_title))
    is Headline.Wins -> plain(
        if (headline.stake == null) {
            stringResource(R.string.win_plain, sideName(headline.winner))
        } else {
            stringResource(R.string.win_points, sideName(headline.winner), points(headline.stake))
        }
    )
    is Headline.Draw -> if (headline.stake == null) {
        plain(stringResource(R.string.draw_plain))
    } else {
        val each = pointsTotal(headline.stake)
        Spoken(
            stringResource(R.string.draw_each, each.shown),
            stringResource(R.string.draw_each, each.spoken)
        )
    }
    is Headline.WinsMatch ->
        plain(stringResource(R.string.match_winner, sideName(headline.winner)))
    is Headline.MatchDrawn -> {
        val white = bareTotal(headline.score.whiteHalves)
        val black = bareTotal(headline.score.blackHalves)
        Spoken(
            stringResource(R.string.match_draw, white.shown, black.shown),
            stringResource(R.string.match_draw, white.spoken, black.spoken)
        )
    }
    Headline.PromotePawn -> plain(stringResource(R.string.promotion))
    Headline.ChangeNotSaved -> plain(stringResource(R.string.write_failure))
}

@Composable
internal fun reasonText(line: BandLine.Reason, game: GameRecord): Spoken {
    val winner = line.winner
    val loser = winner?.opponent ?: game.position.sideToMove
    val ended = when (line.reason) {
        EndReason.Checkmate -> stringResource(R.string.ended_checkmate)
        EndReason.Stalemate -> stringResource(R.string.ended_stalemate)
        EndReason.InsufficientMaterial -> stringResource(R.string.ended_insufficient_material)
        EndReason.Resignation -> stringResource(R.string.ended_resigned, sideName(loser))
        EndReason.DoubleDeclined -> stringResource(R.string.ended_declined, sideName(loser))
        EndReason.Agreement, EndReason.AgreedDraw -> stringResource(R.string.ended_agreed)
        EndReason.OpponentStopped ->
            stringResource(R.string.ended_one_stopped, sideName(loser.opponent), sideName(loser))
        EndReason.BothStopped -> stringResource(R.string.ended_both_stopped)
    }
    val reaches = line.reaches ?: return plain(ended)
    val total = bareTotal(reaches.halves)
    val res = if (reaches.match) R.string.reaches_match else R.string.reaches
    val name = sideName(reaches.side)
    return Spoken(
        "$ended ${stringResource(res, name, total.shown)}",
        "$ended ${stringResource(res, name, total.spoken)}"
    )
}

@Composable
internal fun ledgerText(score: MatchScore): LedgerText {
    val white = bareTotal(score.whiteHalves)
    val black = bareTotal(score.blackHalves)
    return LedgerText(
        white,
        black,
        stringResource(R.string.ledger, MatchScore.TARGET, white.shown, black.shown),
        stringResource(
            R.string.ledger_spoken,
            points(MatchScore.TARGET),
            pointsTotal(score.whiteHalves).spoken,
            pointsTotal(score.blackHalves).spoken
        )
    )
}
