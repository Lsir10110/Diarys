package dev.localdiary.app.feature.timeline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.MetadataRules
import dev.localdiary.app.domain.model.EntryQuery
import kotlinx.coroutines.delay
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
    initialQuery: EntryQuery? = null,
) : ViewModel() {
    // Null selects the home timeline. Search, favorites and day lists have independent owners.
    private val _query = MutableStateFlow(initialQuery)
    val query = _query.asStateFlow()
    private val _state = MutableStateFlow(TimelineUiState())
    val state: StateFlow<TimelineUiState> = _state.asStateFlow()

    private var refreshJob: Job? = null
    private var loadMoreJob: Job? = null
    private var generation = 0

    fun filter(next: EntryQuery) {
        val old = _query.value
        if (next == old) return
        _query.value = next
        _state.value = TimelineUiState()
        refresh(debounce = old?.text != next.text && next.text.isNotBlank())
    }

    private suspend fun page(query: EntryQuery?, previous: List<EntrySummary>): List<EntrySummary> {
        if (query != null) return repository.search(query, previous.size)
        val cursor = previous.lastOrNull()?.let { TimelineCursor(it.diaryDate, it.minute, it.id) }
        return repository.timeline(cursor)
    }

    fun refresh() = refresh(debounce = false)

    private fun refresh(debounce: Boolean) {
        val query = _query.value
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
                if (query != null && !MetadataRules.validLine(query.text.trim(), MetadataRules.MAX_QUERY)) {
                    _state.value = TimelineUiState(loading = false, endReached = true)
                    return@launch
                }
                if (debounce) delay(200)
                // Keep the old list visible until every previously visible page has been refreshed.
                val rows = mutableListOf<EntrySummary>()
                var lastPage: Boolean
                do {
                    val next = page(query, rows)
                    if (expectedGeneration != generation) return@launch
                    rows.addAll(next)
                    lastPage = next.size < EntryRules.PAGE_SIZE
                } while (!lastPage && rows.size < current.items.size)
                _state.value = TimelineUiState(
                    loading = false,
                    items = rows.distinctBy { it.id },
                    endReached = lastPage,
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
        val query = _query.value
        val lastId = current.items.last().id
        val expectedGeneration = generation
        _state.update { it.copy(loadingMore = true, loadMoreError = false) }
        loadMoreJob = viewModelScope.launch {
            try {
                val page = page(query, current.items)
                if (expectedGeneration != generation) return@launch
                _state.update { state ->
                    if (state.items.lastOrNull()?.id != lastId) return@update state.copy(loadingMore = false)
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
        fun factory(repository: DiaryRepository, query: EntryQuery? = null): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { TimelineViewModel(repository, query) }
            }
    }
}
