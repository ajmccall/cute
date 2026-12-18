package md.alasdair.cute.localgame

import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.isInCheck
import md.alasdair.cute.localgame.data.GameRecord

/**
 * What the board shows. [game] is always the last committed game, never a change that hasn't
 * been saved; it is null while loading and when the saved game couldn't be read.
 */
data class LocalGameUiState(
    val saveStatus: SaveStatus = SaveStatus.Saving(loading = true),
    val automaticDoubles: Boolean = false,
    val game: GameRecord? = null,
    val selection: Square? = null,
    val destinations: Set<Square> = emptySet(),
    /** A pawn move waiting for its promotion piece; nothing is committed until one is chosen. */
    val promotion: Move? = null,
    val confirmation: Confirmation? = null,
    /**
     * Whether the last committed change was a take, so the band above tells it until the next
     * move. Not saved: it follows the take on this board only.
     */
    val took: Boolean = false
) {
    /**
     * The notice the board shows, if any: a failed save, or, with no game and nothing under
     * way, a saved game that couldn't be read.
     */
    val failure: Failure? get() = when (val status = saveStatus) {
        SaveStatus.Idle -> if (game == null) Failure.Read else null
        is SaveStatus.Saving -> status.notice
        is SaveStatus.GameNotSaved, is SaveStatus.SwitchNotSaved -> Failure.Write
    }

    /** Whether the saved game is being read, at launch or on Retry. */
    val loading: Boolean get() = (saveStatus as? SaveStatus.Saving)?.loading == true

    val sideToMove: Side get() = game?.position?.sideToMove ?: Side.White

    /**
     * The side whose pieces are drawn at the bottom: the side to move, or, while a double
     * awaits an answer, the side that must answer it. The chess turn doesn't change.
     */
    val bottomSide: Side get() = game?.automaticResponder
        ?: game?.takeIf { it.cube.pending }?.let { it.cube.responder(it.position) }
        ?: sideToMove

    val inCheck: Boolean get() = game?.let { it.result == null && it.position.isInCheck() } ?: false

    /**
     * What the board's status line reports: who answers a pending double, the result, or the
     * side to move; null without a game.
     */
    val status: BoardStatus? get() {
        val game = game ?: return null
        val automaticResponder = game.automaticResponder
        return when {
            automaticResponder != null ->
                BoardStatus.AnswerAutomaticDouble(automaticResponder, (game.cube.stake ?: 1) * 2)
            game.cube.pending -> BoardStatus.AnswerDouble(game.cube.responder(game.position))
            game.result != null -> BoardStatus.Finished(game.result)
            else -> BoardStatus.ToMove(sideToMove, inCheck)
        }
    }

    /** Whether the side to move may offer a double now (GameRecord.canOfferDouble). */
    val canOfferDouble: Boolean get() = game?.canOfferDouble ?: false
}

enum class Failure { Read, Write }

/**
 * Whether a save is under way or has failed, which decides what the players may do next. A
 * failed save keeps what Retry saves again.
 */
sealed interface SaveStatus {
    data object Idle : SaveStatus

    /**
     * The saved game is [loading], or a change is saving. [notice] is the failure shown before
     * it started, which stays until it finishes; [failed] is the failed save it follows, such as
     * the one Retry saves again, whose controls keep their look until it finishes.
     */
    data class Saving(
        val notice: Failure? = null,
        val loading: Boolean = false,
        val failed: SaveStatus? = null
    ) : SaveStatus

    /** A game change couldn't be saved; the board still shows the game before it. */
    data class GameNotSaved(val record: GameRecord) : SaveStatus

    /** The Automatic doubles switch couldn't be saved; it still shows its saved value. */
    data class SwitchNotSaved(val enabled: Boolean) : SaveStatus

    /**
     * Whether a game action may run: not while anything is saving, and not until a failed
     * switch is saved (#71).
     */
    val allowsGameActions: Boolean get() = this == Idle || this is GameNotSaved

    /**
     * Whether the Automatic doubles switch may change: not while anything is saving, and not
     * until a failed game change is saved (#71).
     */
    val allowsSwitch: Boolean get() = this == Idle || this is SwitchNotSaved

    /**
     * Whether the board shows game actions enabled: as [allowsGameActions], except that while
     * saving they keep the look they had before it started and the tap is ignored
     * (local-game#C4).
     */
    val enablesGameActions: Boolean get() = when (this) {
        is Saving -> failed?.enablesGameActions ?: true
        else -> allowsGameActions
    }

    /**
     * Whether the board shows the Automatic doubles switch enabled: as [allowsSwitch], except
     * that while saving it keeps the look it had before it started and the tap is ignored
     * (local-game#C4).
     */
    val enablesSwitch: Boolean get() = when (this) {
        is Saving -> failed?.enablesSwitch ?: true
        else -> allowsSwitch
    }
}

/** An action waiting for the players at the board to confirm or cancel it. */
enum class Confirmation { Resign, Draw, Replace }
