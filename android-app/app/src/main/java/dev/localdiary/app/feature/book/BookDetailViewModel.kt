package dev.localdiary.app.feature.book

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.localdiary.app.R
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.BookRules
import dev.localdiary.app.domain.model.BookDetail
import dev.localdiary.app.domain.model.BookUpdateResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BookDetailUiState(
    val loading: Boolean = true,
    val detail: BookDetail? = null,
    val missing: Boolean = false,
    val error: Boolean = false,
    val busy: Boolean = false,
    val renameOpen: Boolean = false,
    val renameTitle: String = "",
    val renameError: Int? = null,
    val deleteOpen: Boolean = false,
    val actionError: Int? = null,
    val deleted: Boolean = false,
)

class BookDetailViewModel(
    private val repository: DiaryRepository,
    private val bookId: String,
) : ViewModel() {
    private val mutable = MutableStateFlow(BookDetailUiState())
    val state = mutable.asStateFlow()
    private var loadJob: Job? = null
    private var actionJob: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        if (actionJob?.isActive == true) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            mutable.update { it.copy(loading = it.detail == null, error = false) }
            try {
                val detail = repository.book(bookId)
                mutable.update {
                    it.copy(
                        loading = false,
                        detail = detail,
                        missing = detail == null,
                        error = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutable.update { it.copy(loading = false, error = true) }
            }
        }
    }

    fun openRename() {
        val detail = mutable.value.detail ?: return
        if (mutable.value.busy || mutable.value.deleted) return
        mutable.update {
            it.copy(
                renameOpen = true,
                renameTitle = detail.summary.title,
                renameError = null,
                actionError = null,
            )
        }
    }

    fun dismissRename() {
        if (mutable.value.busy) return
        mutable.update { it.copy(renameOpen = false, renameError = null) }
    }

    fun setRenameTitle(value: String) {
        mutable.update { it.copy(renameTitle = value, renameError = null) }
    }

    fun confirmRename() {
        val current = mutable.value
        if (current.busy || actionJob?.isActive == true) return
        val raw = current.renameTitle
        if (!BookRules.validTitle(raw)) {
            mutable.update { it.copy(renameError = R.string.book_name_invalid) }
            return
        }
        val title = BookRules.normalizeTitle(raw)
        actionJob = viewModelScope.launch {
            mutable.update { it.copy(busy = true, renameError = null, actionError = null) }
            try {
                when (val result = repository.renameBook(bookId, title)) {
                    BookUpdateResult.Success -> mutable.update {
                        val detail = it.detail?.let { detail ->
                            detail.copy(summary = detail.summary.copy(title = title))
                        }
                        it.copy(
                            busy = false,
                            detail = detail,
                            renameOpen = false,
                            renameTitle = title,
                            renameError = null,
                        )
                    }
                    BookUpdateResult.NotFound -> mutable.update {
                        it.copy(busy = false, renameOpen = false, missing = true)
                    }
                    is BookUpdateResult.Invalid -> mutable.update {
                        it.copy(
                            busy = false,
                            renameError = if (it.renameError != null) it.renameError else R.string.book_name_invalid,
                        )
                    }
                    is BookUpdateResult.Failure -> mutable.update {
                        it.copy(busy = false, actionError = R.string.book_rename_failed)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutable.update { it.copy(busy = false, actionError = R.string.book_rename_failed) }
            }
        }
    }

    fun openDelete() {
        if (mutable.value.busy || mutable.value.deleted) return
        mutable.update { it.copy(deleteOpen = true, actionError = null) }
    }

    fun dismissDelete() {
        if (mutable.value.busy) return
        mutable.update { it.copy(deleteOpen = false) }
    }

    fun confirmDelete() {
        if (mutable.value.busy || actionJob?.isActive == true) return
        actionJob = viewModelScope.launch {
            mutable.update { it.copy(busy = true, deleteOpen = false, actionError = null) }
            try {
                when (repository.deleteBook(bookId)) {
                    BookUpdateResult.Success, BookUpdateResult.NotFound ->
                        mutable.update { it.copy(busy = false, deleted = true) }
                    is BookUpdateResult.Invalid, is BookUpdateResult.Failure ->
                        mutable.update { it.copy(busy = false, actionError = R.string.book_delete_failed) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutable.update { it.copy(busy = false, actionError = R.string.book_delete_failed) }
            }
        }
    }

    fun dismissActionError() {
        mutable.update { it.copy(actionError = null) }
    }

    companion object {
        fun factory(
            repository: DiaryRepository,
            bookId: String,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { BookDetailViewModel(repository, bookId) }
        }
    }
}
