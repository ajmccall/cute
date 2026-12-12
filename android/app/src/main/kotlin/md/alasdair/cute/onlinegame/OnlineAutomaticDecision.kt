package md.alasdair.cute.onlinegame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import md.alasdair.cute.R
import md.alasdair.cute.ui.theme.CuteTheme

/**
 * The live automatic decision: the same stakes and consequences for both seats, this seat's own
 * choices while it has not answered, and only its own choice once it has. The opponent's answer is
 * never part of this state.
 */
@Composable
fun AutomaticDecision(decision: PendingAutomatic, enabled: Boolean, onAnswer: (Boolean) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().testTag("automaticDecision")
    ) {
        val ownAnswer = decision.yourAnswer
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Text(
                    stringResource(R.string.automatic_title),
                    style = MaterialTheme.typography.titleMedium
                )
                // The stake has not increased yet, so the current one is shown beside the proposed one.
                Text(
                    stringResource(
                        R.string.stake,
                        points(decision.currentStake)
                    )
                )
                // A confirmed answer replaces the question with this seat's own choice and a wait that
                // never names the other seat's; the proposed stake stays in the consequences below.
                if (ownAnswer == null) {
                    Text(
                        stringResource(
                            R.string.automatic_question,
                            points(decision.proposedStake)
                        )
                    )
                } else {
                    Text(stringResource(R.string.automatic_own_choice, choiceName(ownAnswer)))
                    Text(stringResource(R.string.automatic_waiting))
                }
                Text(
                    stringResource(
                        R.string.automatic_effects,
                        points(decision.proposedStake),
                        points(decision.currentStake),
                        halfOf(decision.currentStake)
                    )
                )
            }
            if (ownAnswer == null) {
                OutlinedButton(onClick = { onAnswer(true) }, enabled = enabled) {
                    Text(stringResource(R.string.automatic_continue))
                }
                OutlinedButton(onClick = { onAnswer(false) }, enabled = enabled) {
                    Text(stringResource(R.string.automatic_stop))
                }
            }
        }
    }
}

/** Both seats' choices once they have both committed, with what the resolution did to the game. */
@Composable
fun AutomaticResolution(outcome: AutomaticOutcome) {
    Column(
        Modifier.padding(horizontal = 16.dp).testTag("automaticResolution")
            .semantics(mergeDescendants = true) {}
    ) {
        Text(
            stringResource(
                R.string.automatic_choices,
                choiceName(outcome.whiteChoice),
                choiceName(outcome.blackChoice)
            )
        )
        if (outcome.outcome == AutomaticOutcome.Outcome.BothContinued) {
            Text(stringResource(R.string.automatic_continued, points(outcome.proposedStake)))
        }
    }
}

@Composable
private fun choiceName(answer: AutomaticAnswer) = stringResource(
    when (answer) {
        AutomaticAnswer.Continue -> R.string.automatic_continue
        AutomaticAnswer.Stop -> R.string.automatic_stop
    }
)

@Composable
private fun points(count: Int) = pluralStringResource(R.plurals.points, count, count)

/** The half of a stake, shown as ½ point at a stake of one. */
@Composable
private fun halfOf(stake: Int) = if (stake == 1) {
    stringResource(R.string.half_point)
} else {
    points(stake / 2)
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun AutomaticDecisionPreview() {
    CuteTheme {
        AutomaticDecision(PendingAutomatic(DECISION, 1, 2, null), true) {}
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun AutomaticResolutionPreview() {
    CuteTheme {
        AutomaticResolution(
            AutomaticOutcome(
                2,
                AutomaticAnswer.Continue,
                AutomaticAnswer.Continue,
                AutomaticOutcome.Outcome.BothContinued
            )
        )
    }
}

private const val DECISION = "7d1c8a3e-1f2b-4a55-9a1e-3e5f6a7b8c90"
