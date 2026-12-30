package md.alasdair.cute.game

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import md.alasdair.cute.R
import md.alasdair.cute.chess.Square
import md.alasdair.cute.ui.components.AnswerButton
import md.alasdair.cute.ui.theme.CuteTheme

/*
 * What comes to a player on either board: the two answers to a double, an automatic double or,
 * online, a draw offer, each with its consequence, and the prompt that reads them as it
 * arrives; Retry; and Cancel during promotion.
 */

/**
 * One answer to a doubling decision: its [label], its [consequence] as the button shows and reads
 * it and as the prompt reads it, [inPrompt], and what it does.
 */
internal class Answer(
    val label: String,
    val consequence: Spoken,
    val inPrompt: String,
    val onClick: () -> Unit
)

/**
 * Take, to play for twice the [stake], and Decline, with its [decline] consequence, as the
 * prompt reads it, [declineInPrompt]. The stake is shown with its unit where [units] says so.
 */
@Composable
internal fun doubleAnswers(
    stake: Int,
    decline: Spoken,
    declineInPrompt: String,
    onTake: () -> Unit,
    onDecline: () -> Unit,
    units: Boolean = true
): List<Answer> {
    val take = pointsOnButton(halves = stake * 2 * 2, units).within(R.string.play_for)
    return listOf(
        Answer(stringResource(R.string.take), take, lowerFirst(take.spoken), onTake),
        Answer(stringResource(R.string.decline), decline, declineInPrompt, onDecline)
    )
}

/**
 * Accept draw, for half the [stake] each, and Decline draw, to play on: the recipient's answers
 * to an online draw offer.
 */
@Composable
internal fun drawAnswers(stake: Int, onAccept: () -> Unit, onDecline: () -> Unit): List<Answer> {
    val each = pointsTotal(stake)
    val play = stringResource(R.string.online_play_on)
    return listOf(
        Answer(
            stringResource(R.string.online_accept_draw),
            each.within(R.string.draw_each),
            stringResource(R.string.online_each, each.spoken),
            onAccept
        ),
        Answer(
            stringResource(R.string.online_decline_draw),
            plain(play),
            lowerFirst(play),
            onDecline
        )
    )
}

/**
 * Continue, to play for the [proposed] stake if both do, and Stop, a draw at the current
 * [stake] if both do. Stakes are shown with their unit where [units] says so.
 */
@Composable
internal fun automaticAnswers(
    stake: Int,
    proposed: Int,
    onContinue: () -> Unit,
    onStop: () -> Unit,
    units: Boolean = true
): List<Answer> {
    val proceed = pointsOnButton(halves = proposed * 2, units)
        .within(R.string.automatic_continue_effect)
    val stop = pointsOnButton(halves = stake, units).within(R.string.automatic_stop_effect)
    return listOf(
        Answer(
            stringResource(R.string.automatic_continue),
            proceed,
            lowerFirst(proceed.spoken),
            onContinue
        ),
        Answer(
            stringResource(R.string.automatic_stop),
            stop,
            lowerFirst(stop.spoken),
            onStop
        )
    )
}

/**
 * The prompt a decision announces once as it arrives (`prompt`): the [band] above as spoken,
 * then each of the two [answers] with its consequence.
 */
@Composable
internal fun promptText(band: String, answers: List<Answer>): String {
    val (first, second) = answers
    return stringResource(
        R.string.prompt,
        band.removeSuffix("."),
        first.label,
        first.inPrompt,
        second.label,
        second.inPrompt
    )
}

/** The [answers] as answer buttons, paused unless [enabled]. */
internal fun answerButtons(
    answers: List<Answer>,
    enabled: Boolean
): List<@Composable (Modifier) -> Unit> = answers.map { answer ->
    { modifier ->
        AnswerButton(
            answer.label,
            answer.consequence.shown,
            answer.onClick,
            modifier,
            enabled,
            spoken = answer.consequence.spoken
        )
    }
}

/** Retry, the one next step after a failure. */
internal fun retryButtons(onRetry: () -> Unit): List<@Composable (Modifier) -> Unit> =
    listOf { modifier -> NextStepButton(stringResource(R.string.retry), onRetry, modifier) }

/** Cancel during promotion, keeping the pawn on [square]. */
internal fun cancelPromotionButtons(
    square: Square,
    onCancel: () -> Unit
): List<@Composable (Modifier) -> Unit> = listOf { modifier ->
    ActionButton(stringResource(R.string.promotion_cancel, square.name), onCancel, modifier)
}

@Preview(widthDp = 360)
@Composable
private fun AnswersPreview() {
    CuteTheme {
        Column(Modifier.background(CuteTheme.colors.paper).padding(CuteTheme.spacing.space3)) {
            ButtonGroup(
                columns = false,
                answerButtons(automaticAnswers(stake = 2, proposed = 4, {}, {}), enabled = true)
            )
        }
    }
}
