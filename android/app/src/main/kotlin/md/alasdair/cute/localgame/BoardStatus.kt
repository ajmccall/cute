package md.alasdair.cute.localgame

import androidx.annotation.StringRes
import md.alasdair.cute.R
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Side

/**
 * What a board's status line reports: whose turn it is, who must answer a double, or how the
 * game ended. The pass-and-play and online boards each give it as values, so one function words
 * it for both.
 */
sealed interface BoardStatus {
    /** The side to move, and whether it is in check. */
    data class ToMove(val side: Side, val inCheck: Boolean) : BoardStatus

    /** A voluntary double waits for the [responder]'s answer. */
    data class AnswerDouble(val responder: Side) : BoardStatus

    /** This phone's Seat offered the double and waits for the [responder] (online only). */
    data class WaitingForAnswer(val responder: Side) : BoardStatus

    /**
     * The [responder] decides whether to continue an automatic double at [proposedStake]
     * (pass-and-play only).
     */
    data class AnswerAutomaticDouble(val responder: Side, val proposedStake: Int) : BoardStatus

    data class Finished(val result: GameResult) : BoardStatus
}

/**
 * A status sentence as resources: the string [text], filled in order with [side]'s name, the
 * [reason] string and a number of [points], each where the sentence takes it.
 */
data class StatusSentence(
    @param:StringRes val text: Int,
    val side: Side? = null,
    @param:StringRes val reason: Int? = null,
    val points: Int? = null
)

/** The sentence a board's status line shows for [status]. */
fun statusSentence(status: BoardStatus): StatusSentence = when (status) {
    is BoardStatus.ToMove ->
        StatusSentence(if (status.inCheck) R.string.turn_check else R.string.turn, status.side)
    is BoardStatus.AnswerDouble -> StatusSentence(R.string.answer_double, status.responder)
    is BoardStatus.WaitingForAnswer ->
        StatusSentence(R.string.online_wait_double, status.responder)
    is BoardStatus.AnswerAutomaticDouble ->
        StatusSentence(R.string.automatic_response, status.responder, points = status.proposedStake)
    is BoardStatus.Finished -> {
        val reason = when (status.result.reason) {
            EndReason.Checkmate -> R.string.reason_checkmate
            EndReason.Resignation -> R.string.reason_resignation
            EndReason.DoubleDeclined -> R.string.reason_double_declined
            EndReason.OpponentStopped -> R.string.reason_opponent_stopped
            EndReason.BothStopped -> R.string.reason_both_stopped
            EndReason.Stalemate -> R.string.reason_stalemate
            EndReason.InsufficientMaterial -> R.string.reason_insufficient_material
            EndReason.Agreement -> R.string.reason_agreement
            EndReason.AgreedDraw -> R.string.reason_agreed_draw
        }
        val winner = status.result.winner
        if (winner == null) {
            StatusSentence(R.string.draw, reason = reason)
        } else {
            StatusSentence(R.string.win, winner, reason)
        }
    }
}
