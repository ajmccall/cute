package md.alasdair.cute.localgame

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import md.alasdair.cute.chess.EndReason
import md.alasdair.cute.chess.GameResult
import md.alasdair.cute.chess.Move
import md.alasdair.cute.chess.PieceType
import md.alasdair.cute.chess.Square
import md.alasdair.cute.chess.legalMovesFrom
import md.alasdair.cute.localgame.data.AutomaticDecision
import md.alasdair.cute.localgame.data.GameRecord
import md.alasdair.cute.localgame.data.GameRepository

/**
 * The current game at the board. Every change is saved before it is shown, so the board only
 * ever shows a committed game. The save status decides which actions may run
 * ([SaveStatus.allowsGameActions], [SaveStatus.allowsSwitch]).
 */
@HiltViewModel
class LocalGameViewModel @Inject constructor(private val repository: GameRepository) :
    ViewModel() {
    private val _uiState = MutableStateFlow(LocalGameUiState())
    val uiState: StateFlow<LocalGameUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun onAutomaticDoublesChanged(enabled: Boolean) {
        if (!_uiState.value.saveStatus.allowsSwitch ||
            _uiState.value.game?.cube?.pending == true ||
            _uiState.value.game?.automaticPending != null
        ) {
            return
        }
        _uiState.update { it.saving() }
        viewModelScope.launch {
            try {
                repository.saveAutomaticDoubles(enabled)
                _uiState.update {
                    it.copy(automaticDoubles = enabled, saveStatus = SaveStatus.Idle)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(saveStatus = SaveStatus.SwitchNotSaved(enabled)) }
            }
        }
    }

    fun onAutomaticAnswer(continuePlaying: Boolean) {
        if (!_uiState.value.saveStatus.allowsGameActions) return
        val game = _uiState.value.game ?: return
        val pending = game.automaticPending ?: return
        val first = pending.firstAnswer
        if (first == null) {
            save(game.copy(automaticPending = AutomaticDecision(continuePlaying)))
        } else if (first && continuePlaying) {
            val doubled = game.cube.doubledStake!!
            save(
                game.copy(
                    automaticPending = null,
                    cube = game.cube.copy(stake = doubled)
                )
            )
        } else {
            val winner = when {
                first -> game.position.sideToMove.opponent
                continuePlaying -> game.position.sideToMove
                else -> null
            }
            val reason = if (winner == null) EndReason.BothStopped else EndReason.OpponentStopped
            save(game.copy(automaticPending = null).ended(GameResult(winner, reason)))
        }
    }

    fun onSquareTapped(square: Square) {
        val state = _uiState.value
        if (!state.saveStatus.allowsGameActions ||
            state.promotion != null ||
            state.confirmation != null
        ) {
            return
        }
        val game = state.game?.takeIf { it.canPlay } ?: return
        val position = game.position
        val selection = state.selection
        if (position[square]?.side == position.sideToMove) {
            val moves = position.legalMovesFrom(square)
            _uiState.update {
                it.copy(selection = square, destinations = moves.map(Move::to).toSet())
            }
        } else if (selection != null && square in state.destinations) {
            val promotes = position.legalMovesFrom(selection)
                .any { it.to == square && it.promotion != null }
            if (promotes) {
                _uiState.update { it.copy(promotion = Move(selection, square)) }
            } else {
                commit(game, Move(selection, square))
            }
        } else {
            // Neither an own piece nor a legal destination: clear the selection (#5, 1a).
            _uiState.update { it.copy(selection = null, destinations = emptySet()) }
        }
    }

    fun onPromotionChosen(type: PieceType) {
        val state = _uiState.value
        if (!state.saveStatus.allowsGameActions) return
        val move = state.promotion ?: return
        val game = state.game ?: return
        _uiState.update { it.copy(promotion = null) }
        commit(game, move.copy(promotion = type))
    }

    fun onPromotionCancelled() {
        _uiState.update { it.copy(promotion = null) }
    }

    fun onResignRequested() = askDuringPlay(Confirmation.Resign)

    fun onDrawRequested() = askDuringPlay(Confirmation.Draw)

    /**
     * The side to move offers a double, when they may: the offer is saved at once, with nothing
     * to confirm, and can't be withdrawn. The position, turn and stake stay as they are.
     */
    fun onOfferDoubleRequested() {
        val state = _uiState.value
        if (!state.saveStatus.allowsGameActions ||
            state.promotion != null ||
            state.confirmation != null
        ) {
            return
        }
        val game = state.game?.takeIf { it.canOfferDouble } ?: return
        save(game.copy(cube = game.cube.copy(pending = true)))
    }

    /**
     * Once a game has finished with the match still under way, starts the match's next game at
     * once, without confirmation, keeping the match score.
     */
    fun onNextGameRequested() {
        val state = _uiState.value
        if (!state.saveStatus.allowsGameActions || state.confirmation != null) return
        val game = state.game?.takeIf { it.canStartNextGame } ?: return
        save(game.nextGame())
    }

    /**
     * Once the match is over, starts a new match at once. While the match is under way, or
     * when the saved game couldn't be read and so might still be under way, asks first. Not
     * while a double awaits its answer.
     */
    fun onNewMatchRequested() {
        val state = _uiState.value
        if (!state.saveStatus.allowsGameActions ||
            state.game?.cube?.pending == true ||
            state.game?.automaticPending != null
        ) {
            return
        }
        if (state.game?.matchOver == true) {
            save(GameRecord.New)
        } else {
            _uiState.update { it.copy(confirmation = Confirmation.Replace) }
        }
    }

    fun onConfirmed() {
        val state = _uiState.value
        if (!state.saveStatus.allowsGameActions) return
        val confirmation = state.confirmation ?: return
        _uiState.update { it.copy(confirmation = null) }
        val game = state.game
        val record = when (confirmation) {
            Confirmation.Replace -> GameRecord.New
            Confirmation.Resign -> game?.ended(
                GameResult(game.position.sideToMove.opponent, EndReason.Resignation)
            )
            Confirmation.Draw -> game?.ended(GameResult(null, EndReason.Agreement))
        } ?: return
        save(record)
    }

    fun onCancelled() {
        _uiState.update { it.copy(confirmation = null) }
    }

    /**
     * The responder takes the pending double: the game goes on from the same position, with
     * the offerer to move, at twice the stake, and only the taker may offer the next double.
     */
    fun onDoubleTaken() {
        val game = pendingDouble() ?: return
        if (game.cube.doubledStake == null) return
        save(game.copy(cube = game.cube.taken(game.position)))
    }

    /**
     * The responder declines the pending double: the game ends without a move, won by the
     * offerer at the stake as it was.
     */
    fun onDoubleDeclined() {
        val game = pendingDouble() ?: return
        save(game.doubleDeclined())
    }

    /** Tries the failed read or save again. */
    fun onRetry() {
        val state = _uiState.value
        when (val status = state.saveStatus) {
            is SaveStatus.GameNotSaved -> save(status.record)
            is SaveStatus.SwitchNotSaved -> onAutomaticDoublesChanged(status.enabled)
            SaveStatus.Idle -> if (state.failure == Failure.Read) load()
            is SaveStatus.Saving -> Unit
        }
    }

    private fun askDuringPlay(confirmation: Confirmation) {
        val state = _uiState.value
        val game = state.game
        if (!state.saveStatus.allowsGameActions ||
            game == null ||
            !game.canPlay
        ) {
            return
        }
        _uiState.update { it.copy(confirmation = confirmation) }
    }

    /** The game while a double awaits its answer and nothing else is under way, or null. */
    private fun pendingDouble(): GameRecord? {
        val state = _uiState.value
        if (!state.saveStatus.allowsGameActions || state.confirmation != null) return null
        return state.game?.takeIf { it.cube.pending && it.result == null }
    }

    private fun commit(game: GameRecord, move: Move) {
        save(game.played(move, _uiState.value.automaticDoubles))
    }

    /**
     * Saves [record] and shows it once saved. If it can't be saved, the board shows the saved
     * game as it was, with nothing selected, and Retry can try the same change again. Each
     * caller first checks that the save status allows it.
     */
    private fun save(record: GameRecord) {
        _uiState.update { it.saving() }
        viewModelScope.launch {
            val saved = try {
                repository.save(record)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            _uiState.update {
                it.copy(
                    game = if (saved) record else it.game,
                    selection = null,
                    destinations = emptySet(),
                    saveStatus = if (saved) SaveStatus.Idle else SaveStatus.GameNotSaved(record)
                )
            }
        }
    }

    /**
     * The board with a change saving, keeping the notice and the failed save it follows, if
     * any, until it finishes.
     */
    private fun LocalGameUiState.saving() = copy(
        saveStatus = SaveStatus.Saving(
            notice = failure,
            failed = saveStatus.takeUnless { it == SaveStatus.Idle }
        )
    )

    /** Reads the saved game; with nothing saved, a new match starts. */
    private fun load() {
        _uiState.update { it.copy(saveStatus = SaveStatus.Saving(it.failure, loading = true)) }
        viewModelScope.launch {
            try {
                val game = repository.load() ?: GameRecord.New
                val automaticDoubles = repository.loadAutomaticDoubles()
                _uiState.update {
                    it.copy(
                        saveStatus = SaveStatus.Idle,
                        game = game,
                        automaticDoubles = automaticDoubles
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(saveStatus = SaveStatus.Idle, game = null) }
            }
        }
    }
}
