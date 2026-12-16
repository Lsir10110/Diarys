package dev.localdiary.app.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.model.Entry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailUiState(
    val loading: Boolean = true,
    val entry: Entry? = null,
    val missing: Boolean = false,
    val error: Boolean = false,
)

class DetailViewModel(
    private val repository: DiaryRepository,
    private val entryId: String,
) : ViewModel() {
    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()
    private var loadJob: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        _state.update {
            it.copy(
                loading = it.entry == null,
                missing = false,
                error = false,
            )
        }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            try {
                val entry = repository.getEntry(entryId)
                if (entry == null) {
                    _state.value = DetailUiState(
                        loading = false,
                        entry = null,
                        missing = true,
                    )
                } else {
                    _state.value = DetailUiState(
                        loading = false,
                        entry = entry,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(loading = false, error = true) }
            }
        }
    }

    companion object {
        fun factory(
            repository: DiaryRepository,
            entryId: String,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { DetailViewModel(repository, entryId) }
        }
    }
}
