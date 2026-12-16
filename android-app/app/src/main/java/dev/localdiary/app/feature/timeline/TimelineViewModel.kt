package dev.localdiary.app.feature.timeline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.model.EntrySummary
import dev.localdiary.app.domain.model.TimelineCursor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TimelineUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val items: List<EntrySummary> = emptyList(),
    val endReached: Boolean = false,
    val error: Boolean = false,
    val loadMoreError: Boolean = false,
)

class TimelineViewModel(
    private val repository: DiaryRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(TimelineUiState())
    val state: StateFlow<TimelineUiState> = _state.asStateFlow()

    private var refreshJob: Job? = null
    private var loadMoreJob: Job? = null
    private var generation = 0

    fun refresh() {
        val current = _state.value
        _state.value = current.copy(
            loading = current.items.isEmpty(),
            refreshing = true,
            loadingMore = false,
            error = false,
            loadMoreError = false,
        )
        refreshJob?.cancel()
        loadMoreJob?.cancel()
        val expectedGeneration = ++generation
        refreshJob = viewModelScope.launch {
            try {
                val page = repository.timeline(cursor = null)
                if (expectedGeneration != generation) return@launch
                _state.value = TimelineUiState(
                    loading = false,
                    items = page,
                    endReached = page.size < EntryRules.PAGE_SIZE,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (expectedGeneration != generation) return@launch
                _state.update { it.copy(loading = false, refreshing = false, loadingMore = false, error = true) }
            }
        }
    }

    fun loadMore() {
        val current = _state.value
        if (current.loading || current.refreshing || current.loadingMore || current.endReached ||
            current.error || current.items.isEmpty()
        ) {
            return
        }
        val cursor = current.items.last().let { TimelineCursor(it.diaryDate, it.minute, it.id) }
        val expectedGeneration = generation
        _state.update { it.copy(loadingMore = true, loadMoreError = false) }
        loadMoreJob = viewModelScope.launch {
            try {
                val page = repository.timeline(cursor)
                if (expectedGeneration != generation) return@launch
                _state.update { state ->
                    if (state.items.lastOrNull()?.id != cursor.id) return@update state.copy(loadingMore = false)
                    val seen = state.items.mapTo(HashSet()) { it.id }
                    val merged = state.items + page.filter { seen.add(it.id) }
                    state.copy(
                        loadingMore = false,
                        items = merged,
                        endReached = page.size < EntryRules.PAGE_SIZE,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (expectedGeneration != generation) return@launch
                _state.update { it.copy(loadingMore = false, loadMoreError = true) }
            }
        }
    }

    companion object {
        fun factory(repository: DiaryRepository): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { TimelineViewModel(repository) }
            }
    }
}
