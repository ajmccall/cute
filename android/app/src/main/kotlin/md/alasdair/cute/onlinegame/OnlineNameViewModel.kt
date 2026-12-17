package md.alasdair.cute.onlinegame

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import md.alasdair.cute.onlinegame.data.NameDraft
import md.alasdair.cute.onlinegame.data.NameError
import md.alasdair.cute.onlinegame.data.NameSaveResult
import md.alasdair.cute.onlinegame.data.OnlinePlayerRepository

enum class NameFieldError { Taken, Invalid, Unreachable }

data class OnlineNameState(
    val firstSignIn: Boolean,
    val name: String,
    val saving: Boolean = false,
    val error: NameFieldError? = null,
    val done: Boolean = false,
    val invalidated: Boolean = false
)

/** Choose name on first sign-in, or change the confirmed name prefilled with the current one. */
@HiltViewModel
class OnlineNameViewModel @Inject constructor(private val repository: OnlinePlayerRepository) :
    ViewModel() {
    private val draft = repository.nameDraft() ?: NameDraft(firstSignIn = true, name = "")
    private val state = MutableStateFlow(
        OnlineNameState(firstSignIn = draft.firstSignIn, name = draft.name)
    )
    val uiState = state.asStateFlow()
    private var busy = false

    fun updateName(value: String) {
        state.update { old ->
            if (old.done ||
                old.invalidated ||
                old.saving
            ) {
                old
            } else {
                old.copy(name = value, error = null)
            }
        }
    }

    fun save() {
        if (busy || state.value.done || state.value.invalidated) return
        busy = true
        val name = state.value.name
        state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                when (val result = repository.saveName(name)) {
                    NameSaveResult.Saved -> state.update {
                        it.copy(saving = false, done = true)
                    }
                    is NameSaveResult.Rejected -> state.update {
                        it.copy(
                            saving = false,
                            error = when (result.error) {
                                NameError.Taken -> NameFieldError.Taken
                                NameError.Invalid -> NameFieldError.Invalid
                            }
                        )
                    }
                    NameSaveResult.Unreachable, NameSaveResult.Failed -> state.update {
                        it.copy(saving = false, error = NameFieldError.Unreachable)
                    }
                    NameSaveResult.SignedOut -> state.update {
                        it.copy(saving = false, invalidated = true)
                    }
                }
            } finally {
                busy = false
            }
        }
    }

    fun retry() = save()

    override fun onCleared() {
        val shown = state.value
        if (shown.firstSignIn && !shown.done && !shown.invalidated) {
            repository.abandonFirstNameChoice()
        }
    }
}
