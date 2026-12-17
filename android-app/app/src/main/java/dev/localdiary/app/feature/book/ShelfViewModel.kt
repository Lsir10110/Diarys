package dev.localdiary.app.feature.book

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.BookRules
import dev.localdiary.app.domain.model.BookSummary
import dev.localdiary.app.domain.model.RetainedBook
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ShelfItem(
    val summary: BookSummary,
    val related: RetainedBook? = null,
)

data class ShelfUiState(
    val loading: Boolean = true,
    val items: List<ShelfItem> = emptyList(),
    val error: Boolean = false,
)

class ShelfViewModel(
    private val repository: DiaryRepository,
    private val sourceId: String? = null,
    private val related: Boolean = false,
) : ViewModel() {
    private val mutable = MutableStateFlow(ShelfUiState())
    val state = mutable.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        mutable.update { it.copy(loading = it.items.isEmpty(), error = false) }
        viewModelScope.launch {
            try {
                val books = repository.books()
                if (!related) {
                    mutable.value = ShelfUiState(
                        loading = false,
                        items = books.map { ShelfItem(it) },
                        error = false,
                    )
                } else {
                    val retained = repository.planPurge(sourceId).books
                    val byId = books.associateBy { it.id }
                    val items = retained.map { item ->
                        val summary = byId[item.id] ?: BookSummary(
                            id = item.id,
                            title = item.title,
                            cover = BookRules.DEFAULT_COVER,
                            createdMs = 0L,
                            chapterCount = item.copies,
                            imageCount = 0,
                        )
                        ShelfItem(summary, item)
                    }
                    mutable.value = ShelfUiState(loading = false, items = items, error = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutable.update { it.copy(loading = false, error = true) }
            }
        }
    }

    companion object {
        fun factory(
            repository: DiaryRepository,
            sourceId: String?,
            related: Boolean,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { ShelfViewModel(repository, sourceId, related) }
        }
    }
}
