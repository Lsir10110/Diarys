package dev.localdiary.app.feature.book

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.localdiary.app.R
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.BookRules
import dev.localdiary.app.domain.EntryRules
import dev.localdiary.app.domain.model.BookCandidate
import dev.localdiary.app.domain.model.BookCreateResult
import dev.localdiary.app.domain.model.BookCursor
import dev.localdiary.app.domain.model.BookEntryRef
import dev.localdiary.app.domain.model.BookPickQuery
import dev.localdiary.app.domain.model.BookSpec
import dev.localdiary.app.domain.model.BookValidationError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BookIssue(
    val title: Int,
    val names: List<String>,
)

data class BookCreateUiState(
    val adding: Boolean = false,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val moreError: Boolean = false,
    val listError: Boolean = false,
    val candidates: List<BookCandidate> = emptyList(),
    val next: BookCursor? = null,
    val selected: List<BookCandidate> = emptyList(),
    val tags: List<String> = emptyList(),
    val query: BookPickQuery = BookPickQuery(),
    val title: String = "",
    val cover: String = BookRules.DEFAULT_COVER,
    val submitting: Boolean = false,
    val validationMessage: Int? = null,
    val notice: Int? = null,
    val issue: BookIssue? = null,
    val createdBookId: String? = null,
)

class BookCreateViewModel(
    private val repository: DiaryRepository,
    private val initialEntryId: String? = null,
) : ViewModel() {
    private val mutable = MutableStateFlow(BookCreateUiState(adding = initialEntryId != null))
    val state = mutable.asStateFlow()
    private var listJob: Job? = null
    private var pageJob: Job? = null
    private val order = compareBy<BookCandidate>({ it.diaryDate }, { it.minute }, { it.entryId })

    init {
        viewModelScope.launch {
            try {
                val tags = repository.activeTags()
                mutable.update { it.copy(tags = tags) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Tag filtering is optional; the picker still works without tags.
            }
        }
        if (initialEntryId != null) {
            viewModelScope.launch {
                try {
                    val candidate = repository.bookCandidate(initialEntryId)
                    if (candidate == null) {
                        mutable.update { it.copy(notice = R.string.book_entry_unavailable) }
                    } else {
                        addSelected(candidate)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    mutable.update { it.copy(notice = R.string.book_entry_unavailable) }
                }
            }
        }
        loadFirst()
    }

    private fun addSelected(candidate: BookCandidate, announceLimit: Boolean = false) {
        val current = mutable.value
        if (current.selected.any { it.entryId == candidate.entryId }) return
        if (current.selected.size >= BookRules.MAX_ENTRIES) {
            if (announceLimit) mutable.update { it.copy(validationMessage = R.string.book_max_entries) }
            return
        }
        val selected = (current.selected + candidate).sortedWith(order)
        mutable.update { it.copy(selected = selected, validationMessage = null) }
    }

    fun toggle(candidate: BookCandidate) {
        if (mutable.value.submitting) return
        val current = mutable.value
        if (current.selected.any { it.entryId == candidate.entryId }) {
            mutable.update { it.copy(selected = it.selected.filterNot { s -> s.entryId == candidate.entryId }) }
        } else {
            addSelected(candidate, announceLimit = true)
        }
    }

    fun moveUp(entryId: String) {
        val list = mutable.value.selected.toMutableList()
        val index = list.indexOfFirst { it.entryId == entryId }
        if (index <= 0) return
        val item = list.removeAt(index)
        list.add(index - 1, item)
        mutable.update { it.copy(selected = list, validationMessage = null) }
    }

    fun moveDown(entryId: String) {
        val list = mutable.value.selected.toMutableList()
        val index = list.indexOfFirst { it.entryId == entryId }
        if (index < 0 || index >= list.size - 1) return
        val item = list.removeAt(index)
        list.add(index + 1, item)
        mutable.update { it.copy(selected = list, validationMessage = null) }
    }

    fun removeSelected(entryId: String) {
        if (mutable.value.submitting) return
        mutable.update { it.copy(selected = it.selected.filterNot { s -> s.entryId == entryId }) }
    }

    fun clearSelected() {
        if (mutable.value.submitting) return
        mutable.update { it.copy(selected = emptyList(), validationMessage = null) }
    }

    fun setTitle(value: String) {
        mutable.update { it.copy(title = value, validationMessage = null) }
    }

    fun setCover(value: String) {
        if (value !in BookRules.covers) return
        mutable.update { it.copy(cover = value, validationMessage = null) }
    }

    fun applyFilter(query: BookPickQuery) {
        if (mutable.value.submitting) return
        val normalized = query.copy(tag = query.tag?.trim()?.takeIf { it.isNotEmpty() })
        mutable.update {
            it.copy(
                query = normalized,
                validationMessage = null,
                notice = null,
                listError = false,
            )
        }
        loadFirst()
    }

    fun retry() = loadFirst()

    private fun loadFirst() {
        listJob?.cancel()
        pageJob?.cancel()
        mutable.update {
            it.copy(
                loading = true,
                loadingMore = false,
                moreError = false,
                listError = false,
                candidates = emptyList(),
                next = null,
            )
        }
        val query = mutable.value.query
        listJob = viewModelScope.launch {
            try {
                val page = repository.bookCandidates(query, null, PAGE_SIZE)
                if (mutable.value.query == query) {
                    mutable.update {
                        it.copy(
                            loading = false,
                            listError = false,
                            candidates = page.items,
                            next = page.next,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (mutable.value.query == query) {
                    mutable.update { it.copy(loading = false, listError = true) }
                }
            }
        }
    }

    fun loadMore() {
        val current = mutable.value
        val cursor = current.next ?: return
        if (current.loading || current.loadingMore || current.submitting) return
        mutable.update { it.copy(loadingMore = true, moreError = false) }
        val query = current.query
        pageJob = viewModelScope.launch {
            try {
                val page = repository.bookCandidates(query, cursor, PAGE_SIZE)
                if (mutable.value.query == query) {
                    mutable.update {
                        val known = it.candidates.map { c -> c.entryId }.toSet()
                        it.copy(
                            loadingMore = false,
                            moreError = false,
                            candidates = it.candidates + page.items.filterNot { c -> c.entryId in known },
                            next = page.next,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (mutable.value.query == query) {
                    mutable.update { it.copy(loadingMore = false, moreError = true) }
                }
            }
        }
    }

    fun submit() {
        val current = mutable.value
        if (current.submitting) return
        val spec = BookSpec(
            title = current.title,
            cover = current.cover,
            entries = current.selected.map { BookEntryRef(it.entryId, it.revision) },
        )
        BookRules.validate(spec)?.let { error ->
            mutable.update { it.copy(validationMessage = messageFor(error)) }
            return
        }
        mutable.update {
            it.copy(
                submitting = true,
                validationMessage = null,
                notice = null,
                issue = null,
            )
        }
        viewModelScope.launch {
            try {
                when (val result = repository.createBook(spec)) {
                    is BookCreateResult.Success -> mutable.update {
                        it.copy(submitting = false, createdBookId = result.bookId)
                    }
                    is BookCreateResult.Invalid -> handleInvalid(result.error, current, spec)
                    is BookCreateResult.Failure -> mutable.update {
                        it.copy(submitting = false, validationMessage = R.string.book_create_failed)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutable.update {
                    it.copy(submitting = false, validationMessage = R.string.book_create_failed)
                }
            }
        }
    }

    private fun handleInvalid(
        error: BookValidationError,
        previous: BookCreateUiState,
        spec: BookSpec,
    ) {
        when (error) {
            is BookValidationError.EntriesChanged -> {
                val ids = error.entryIds.toSet()
                val names = previous.selected
                    .filter { it.entryId in ids }
                    .map { EntryRules.displayTitle(it.title, it.preview) }
                    .ifEmpty { ids.toList() }
                mutable.update {
                    it.copy(
                        submitting = false,
                        selected = it.selected.filterNot { s -> s.entryId in ids },
                        issue = BookIssue(R.string.book_changed_title, names),
                    )
                }
                loadFirst()
            }
            is BookValidationError.ImageMissing -> {
                val ids = error.entryIds.toSet()
                val names = previous.selected
                    .filter { it.entryId in ids }
                    .map { EntryRules.displayTitle(it.title, it.preview) }
                    .ifEmpty { ids.toList() }
                mutable.update {
                    it.copy(
                        submitting = false,
                        issue = BookIssue(R.string.book_images_missing_title, names),
                    )
                }
            }
            else -> mutable.update {
                it.copy(submitting = false, validationMessage = messageFor(error))
            }
        }
    }

    private fun messageFor(error: BookValidationError): Int = when (error) {
        BookValidationError.EmptySelection -> R.string.book_select_at_least_one
        BookValidationError.TooManyEntries -> R.string.book_max_entries
        BookValidationError.DuplicateEntry -> R.string.book_duplicate_entry
        BookValidationError.InvalidTitle -> R.string.book_name_invalid
        BookValidationError.InvalidCover -> R.string.book_cover_invalid
        is BookValidationError.ImageMissing -> R.string.book_images_missing
        is BookValidationError.EntriesChanged -> R.string.book_changed_title
    }

    fun dismissValidation() {
        mutable.update { it.copy(validationMessage = null) }
    }

    fun dismissNotice() {
        mutable.update { it.copy(notice = null) }
    }

    fun dismissIssue() {
        mutable.update { it.copy(issue = null) }
    }

    companion object {
        const val PAGE_SIZE = 60

        fun factory(
            repository: DiaryRepository,
            initialEntryId: String?,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { BookCreateViewModel(repository, initialEntryId) }
        }
    }
}
