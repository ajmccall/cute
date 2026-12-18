package md.alasdair.cute.localgame

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.text
import md.alasdair.cute.R
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.Position
import md.alasdair.cute.chess.Side
import md.alasdair.cute.localgame.data.GameRecord
import md.alasdair.cute.localgame.data.MatchScore

/*
 * The game screen's words: what each band, the cube and the board say for a GameScreen, as
 * shown and as screen readers hear them (local-game, Interface text).
 */

/** The band above the board as shown, and as a screen reader reads it. */
internal class BandAboveText(
    val eyebrow: String?,
    val signal: Boolean,
    val headline: Spoken,
    val caption: String?,
    val reason: Spoken?,
    val took: String? = null
) {
    /** Eyebrow, headline and caption or reason, then any take, as one phrase. */
    val spoken: String get() = listOfNotNull(
        eyebrow,
        headline.spoken.removeSuffix("."),
        caption,
        reason?.spoken?.removeSuffix("."),
        took
    ).joinToString(". ", postfix = ".")

    /** The headline as the board's summary names it. */
    val summaryHeadline: String get() = headline.spoken.removeSuffix(".")
}

/** The ledger as shown, and read as one phrase with units. */
internal class LedgerText(
    val white: Spoken,
    val black: Spoken,
    val shown: String,
    val spoken: String
)

internal fun plain(text: String) = Spoken(text, text)

internal class ConfirmText(
    val eyebrow: String,
    val question: String,
    val consequence: String?,
    val action: String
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
        caption = if (line == BandLine.Check) stringResource(R.string.check) else null,
        reason = when (line) {
            is BandLine.OnlyOneWins ->
                plain(stringResource(R.string.automatic_only_one, points(line.stake)))
            is BandLine.Reason -> reasonText(line, game)
            else -> null
        },
        took = above.took?.let { stringResource(R.string.took, sideName(it.taker), it.stake) }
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
        EndReason.Agreement -> stringResource(R.string.ended_agreed)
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

/**
 * The prompt a doubling decision announces once as it arrives (`prompt`): the band above, then
 * each answer with its consequence; null while no decision waits.
 */
@Composable
internal fun promptText(screen: GameScreen, above: BandAboveText): String? {
    val band = above.spoken.removeSuffix(".")
    return when (val below = screen.below) {
        is BandBelow.DoubleAnswers -> stringResource(
            R.string.prompt,
            band,
            stringResource(R.string.take),
            lowerFirst(stringResource(R.string.play_for, points(below.stake * 2))),
            stringResource(R.string.decline),
            declineConsequence(below)
        )
        is BandBelow.AutomaticAnswers -> stringResource(
            R.string.prompt,
            band,
            stringResource(R.string.automatic_continue),
            lowerFirst(
                stringResource(R.string.automatic_continue_effect, points(below.stake * 2))
            ),
            stringResource(R.string.automatic_stop),
            lowerFirst(
                stringResource(R.string.automatic_stop_effect, pointsTotal(below.stake).spoken)
            )
        )
        else -> null
    }
}

/** A consequence inside the prompt's sentence: “Take: play for 8 points.” */
internal fun lowerFirst(text: String) = text.replaceFirstChar { it.lowercaseChar() }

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

/** The cube's label by its place (`cube`, `cubeFree`, `cubeOffered`, `cubeFinal`). */
@Composable
internal fun cubeLabel(cube: CubeView): String {
    val automatic = cube.state == CubeState.Automatic
    return when (val place = cube.place) {
        is CubePlace.Free -> stringResource(
            if (automatic) R.string.cube_free_automatic else R.string.cube_free,
            cube.stake
        )
        is CubePlace.Owned -> stringResource(
            if (automatic) R.string.cube_owned_automatic else R.string.cube_owned,
            cube.stake,
            sideName(place.side)
        )
        CubePlace.Centre -> stringResource(R.string.cube_offered, cube.stake)
        is CubePlace.Final -> place.winner?.let {
            stringResource(R.string.cube_final, cube.stake, sideName(it))
        } ?: stringResource(R.string.cube_final_draw, cube.stake, pointsTotal(cube.stake).spoken)
    }
}

/** The board's summary (`boardSummary`): who is at the bottom, the headline and the pieces. */
@Composable
internal fun boardSummary(bottom: Side, headline: String, position: Position): String {
    val listed = boardPieces(position)
    val named = listed.pieces.map { (piece, square) ->
        stringResource(R.string.piece_on, stringResource(piece.nameRes), square.name)
    }
    val separator = stringResource(R.string.pieces_separator)
    val pieces = when {
        listed is BoardPieces.All -> named.joinToString(separator)
        named.isEmpty() -> stringResource(R.string.every_piece)
        else -> (named + stringResource(R.string.every_other_piece)).joinToString(separator)
    }
    return stringResource(R.string.board_summary, sideName(bottom), headline, pieces)
}
