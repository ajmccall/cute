package md.alasdair.cute.localgame

import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.Square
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
     * move, through Home and back. Not saved: a relaunch doesn't tell it.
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

    /** Whether the game actions act: the save lets them and no confirmation is open. */
    val actionsEnabled: Boolean get() = saveStatus.enablesGameActions && confirmation == null

    /** Whether the cube acts: as the game actions do, and not during promotion. */
    val cubeEnabled: Boolean get() = actionsEnabled && promotion == null

    /**
     * The side whose pieces are drawn at the bottom: the side to move, or, while a double
     * awaits an answer, the side that must answer it. The chess turn doesn't change.
     */
    val bottomSide: Side get() = game?.automaticResponder
        ?: game?.takeIf { it.cube.pending }?.let { it.cube.responder(it.position) }
        ?: sideToMove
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
