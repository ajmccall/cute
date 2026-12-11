package md.alasdair.cute.localgame

import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Side
import md.alasdair.cute.chess.positionFromFen
import md.alasdair.cute.localgame.data.AutomaticDecision
import md.alasdair.cute.localgame.data.DoublingCube
import md.alasdair.cute.localgame.data.GameRecord
import md.alasdair.cute.localgame.data.GameRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Every board action against every save status (#71, #107). While anything is saving, nothing
 * runs; after a failed game save, the switch is refused until a game change is saved; after a
 * failed switch save, game actions are refused until the switch is saved. A refused action
 * changes nothing and saves nothing. The board shows a control disabled only after a failed
 * save; while saving, it keeps its look and the tap is ignored (local-game#C4).
 */
class SaveStatusTest {
    @get:Rule val main = MainDispatcherRule()

    /** White to move, with a pawn on b7 that promotes on b8. */
    private val playing = Start(
        GameRecord(positionFromFen("4k3/1P6/8/8/8/8/8/4K3 w - - 0 1"), result = null)
    ) { onOfferDoubleRequested() }

    private val finished = Start(
        GameRecord.New.ended(GameResult(Side.White, EndReason.Resignation))
    ) { onNextGameRequested() }

    private val offered = Start(
        GameRecord.New.copy(cube = DoublingCube(pending = true)),
        switchShown = false
    ) { onDoubleTaken() }

    private val deciding = Start(
        GameRecord.New.copy(automaticPending = AutomaticDecision()),
        switchShown = false
    ) { onAutomaticAnswer(true) }

    private val actions = listOf(
        Action("Select a piece", playing) { tap("e1") },
        Action("Move", playing, prepare = { tap("e1") }) { tap("d1") },
        Action("Choose a promotion", playing, prepare = { tap("b7", "b8") }) {
            onPromotionChosen(PieceType.Queen)
        },
        Action("Resign", playing) { onResignRequested() },
        Action("Agree draw", playing) { onDrawRequested() },
        Action("Confirm", playing, prepare = { onResignRequested() }) { onConfirmed() },
        Action("Offer double", playing) { onOfferDoubleRequested() },
        Action("New match", playing) { onNewMatchRequested() },
        Action("Next game", finished) { onNextGameRequested() },
        Action("Take", offered) { onDoubleTaken() },
        Action("Decline", offered) { onDoubleDeclined() },
        Action("Continue", deciding) { onAutomaticAnswer(true) },
        Action("Stop", deciding) { onAutomaticAnswer(false) },
        Action("Automatic doubles switch", playing, isSwitch = true) {
            onAutomaticDoublesChanged(true)
        }
    )

    @Test
    fun `each action runs, and looks enabled, as the save status says`() = runTest {
        for (action in actions) {
            for (status in Status.entries) {
                // A failed switch save can't happen while a decision awaits its answer: the
                // switch is refused then, and no game action can run until it's saved.
                if (status.afterSwitchFailure && !action.start.switchShown) continue
                val case = "${action.name} when $status"
                val repository = ScriptedRepository(action.start.game)
                val board = LocalGameViewModel(repository)
                board.enter(status, action, repository)
                val before = board.state
                val saves = repository.saves
                assertTrue(case, status.reached(before.saveStatus))

                action.act(board)

                val expected = if (action.isSwitch) status.switch else status.gameActions
                val ran = board.state != before || repository.saves != saves
                assertEquals("$case: runs", expected, ran)
                val enabled = if (action.isSwitch) {
                    before.saveStatus.enablesSwitch
                } else {
                    before.saveStatus.enablesGameActions
                }
                val shown = if (action.isSwitch) status.switchEnabled else status.gameEnabled
                assertEquals("$case: enabled", shown, enabled)
            }
        }
    }

    /** Puts the board in [status] with [action] ready to run on its starting game. */
    private fun LocalGameViewModel.enter(
        status: Status,
        action: Action,
        repository: ScriptedRepository
    ) {
        val start = action.start
        when (status) {
            Status.Idle -> action.prepare(this)
            Status.Saving -> {
                action.prepare(this)
                repository.next = Outcome.Wait
                if (start.switchShown) onAutomaticDoublesChanged(true) else start.saveAChange(this)
            }
            Status.GameNotSaved -> {
                repository.next = Outcome.Fail
                start.saveAChange(this)
                repository.next = Outcome.Succeed
                action.prepare(this)
            }
            Status.SwitchNotSaved -> {
                action.prepare(this)
                repository.next = Outcome.Fail
                onAutomaticDoublesChanged(true)
                repository.next = Outcome.Succeed
            }
            Status.RetryingGameSave -> {
                enter(Status.GameNotSaved, action, repository)
                repository.next = Outcome.Wait
                onRetry()
            }
            Status.RetryingSwitchSave -> {
                enter(Status.SwitchNotSaved, action, repository)
                repository.next = Outcome.Wait
                onRetry()
            }
        }
    }

    /**
     * Each save status, with whether game actions and the switch may run in it, and whether the
     * board shows them enabled. While a Retry saves, the board keeps the look of the failure.
     */
    private enum class Status(
        val gameActions: Boolean,
        val switch: Boolean,
        val gameEnabled: Boolean,
        val switchEnabled: Boolean,
        val reached: (SaveStatus) -> Boolean
    ) {
        Idle(true, true, true, true, { it == SaveStatus.Idle }),
        Saving(false, false, true, true, { it is SaveStatus.Saving && it.failed == null }),
        GameNotSaved(true, false, true, false, { it is SaveStatus.GameNotSaved }),
        SwitchNotSaved(false, true, false, true, { it is SaveStatus.SwitchNotSaved }),
        RetryingGameSave(
            false,
            false,
            true,
            false,
            { it is SaveStatus.Saving && it.failed is SaveStatus.GameNotSaved }
        ),
        RetryingSwitchSave(
            false,
            false,
            false,
            true,
            { it is SaveStatus.Saving && it.failed is SaveStatus.SwitchNotSaved }
        );

        /** Whether the switch failed to save, which can't happen while a decision is pending. */
        val afterSwitchFailure: Boolean get() = this == SwitchNotSaved || this == RetryingSwitchSave
    }

    /** A game the board opens on, and a game change that can be saved from it. */
    private class Start(
        val game: GameRecord,
        val switchShown: Boolean = true,
        val saveAChange: LocalGameViewModel.() -> Unit
    )

    /** A board action: the game it starts from, what makes it available, and the action. */
    private class Action(
        val name: String,
        val start: Start,
        val prepare: LocalGameViewModel.() -> Unit = {},
        val isSwitch: Boolean = false,
        val act: LocalGameViewModel.() -> Unit
    )

    private enum class Outcome { Succeed, Fail, Wait }

    /** The saved game in memory, whose saves succeed, fail or never finish, as [next] says. */
    private class ScriptedRepository(private var saved: GameRecord) : GameRepository {
        var next = Outcome.Succeed
        var saves = 0

        override suspend fun load() = saved

        override suspend fun save(record: GameRecord) {
            attempt()
            saved = record
        }

        override suspend fun saveAutomaticDoubles(enabled: Boolean) = attempt()

        private suspend fun attempt() {
            saves++
            when (next) {
                Outcome.Succeed -> Unit
                Outcome.Fail -> throw IOException("not saved")
                Outcome.Wait -> awaitCancellation()
            }
        }
    }
}
