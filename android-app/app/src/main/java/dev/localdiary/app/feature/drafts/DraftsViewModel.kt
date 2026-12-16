package dev.localdiary.app.feature.drafts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.model.DraftSummary
import dev.localdiary.app.domain.model.DraftDiscardResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DraftsUiState(
    val loading: Boolean = true,
    val drafts: List<DraftSummary> = emptyList(),
    val error: Boolean = false,
)

class DraftsViewModel(
    private val repository: DiaryRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(DraftsUiState())
    val state: StateFlow<DraftsUiState> = _state.asStateFlow()
    private var refreshJob: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            _state.update { it.copy(loading = it.drafts.isEmpty(), error = false) }
            try {
                val drafts = repository.drafts()
                _state.value = DraftsUiState(loading = false, drafts = drafts, error = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(loading = false, error = true) }
            }
        }
    }

    fun discard(draft: DraftSummary) {
        if (_state.value.loading) return
        refreshJob?.cancel()
        _state.update { it.copy(loading = true) }
        refreshJob = viewModelScope.launch {
            val result = repository.discardDraft(draft.id, draft.revision)
            try {
                val drafts = repository.drafts()
                _state.value = DraftsUiState(
                    loading = false, drafts = drafts, error = result != DraftDiscardResult.Success,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(loading = false, error = true) }
            }
        }
    }

    companion object {
        fun factory(repository: DiaryRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { DraftsViewModel(repository) }
        }
    }
}
