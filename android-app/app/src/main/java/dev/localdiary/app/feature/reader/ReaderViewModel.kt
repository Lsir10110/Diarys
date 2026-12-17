package dev.localdiary.app.feature.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.model.BookChapterSummary
import dev.localdiary.app.domain.model.BookProgress
import dev.localdiary.app.domain.model.BookSummary
import dev.localdiary.app.domain.model.ProgressSaveResult
import dev.localdiary.app.domain.model.ReadingChapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ReaderPlace { COVER, CHAPTER, END }

data class ReaderUiState(
    val loading: Boolean = true,
    val missing: Boolean = false,
    val error: Boolean = false,
    val book: BookSummary? = null,
    val chapters: List<BookChapterSummary> = emptyList(),
    val place: ReaderPlace = ReaderPlace.COVER,
    val chapterOrdinal: Int? = null,
    val chapter: ReadingChapter? = null,
    val chapterLoading: Boolean = false,
    val chapterError: Boolean = false,
    val anchor: BookProgress? = null,
    val preferLastPage: Boolean = false,
    val savedProgress: BookProgress? = null,
    val progressFailed: Boolean = false,
    val navigationId: Int = 0,
)

/**
 * Reader state. Only page turns, table-of-contents jumps and chapter
 * transitions write PROGRESS; simply opening the book, rotating or changing
 * the font size never writes. Progress writes are serialized on one channel and
 * conflated so an older pending anchor can never overwrite a newer page.
 */
class ReaderViewModel(
    private val repository: DiaryRepository,
    private val bookId: String,
    private val initialOrdinal: Int?,
) : ViewModel() {
    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private var chapterJob: Job? = null
    private var generation = 0
    private val progressWrites = Channel<BookProgress>(Channel.CONFLATED)

    init {
        viewModelScope.launch {
            for (anchor in progressWrites) {
                val result = try {
                    repository.saveProgress(bookId, anchor)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ProgressSaveResult.Failure(e)
                }
                if (result !is ProgressSaveResult.Success) {
                    _state.update { it.copy(progressFailed = true) }
                }
            }
        }
        load()
    }

    fun load() {
        chapterJob?.cancel()
        generation++
        _state.value = ReaderUiState(loading = true)
        viewModelScope.launch {
            val detail = try {
                repository.book(bookId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = ReaderUiState(loading = false, error = true)
                return@launch
            }
            if (detail == null) {
                _state.value = ReaderUiState(loading = false, missing = true)
                return@launch
            }
            val chapters = detail.chapters
            val saved = detail.progress?.takeIf { progress -> chapters.any { it.ordinal == progress.ordinal } }
            if (chapters.isEmpty()) {
                _state.value = ReaderUiState(
                    loading = false,
                    book = detail.summary,
                    chapters = chapters,
                    place = ReaderPlace.END,
                    savedProgress = saved,
                )
                return@launch
            }
            _state.value = ReaderUiState(
                loading = false,
                book = detail.summary,
                chapters = chapters,
                place = ReaderPlace.COVER,
                savedProgress = saved,
            )
            val requested = initialOrdinal
            val requestedValid = requested != null && chapters.any { it.ordinal == requested }
            when {
                requestedValid && requested != null -> showChapter(
                    ordinal = requested,
                    anchor = BookProgress(requested, 0, 0),
                    preferLastPage = false,
                    commit = true,
                )
                saved != null -> showChapter(
                    ordinal = saved.ordinal,
                    anchor = saved,
                    preferLastPage = false,
                    commit = false,
                )
            }
        }
    }

    fun enterBook() {
        val s = _state.value
        if (s.loading || s.missing || s.error || s.chapters.isEmpty()) return
        val saved = s.savedProgress
        if (saved != null && s.chapters.any { it.ordinal == saved.ordinal }) {
            showChapter(saved.ordinal, saved, preferLastPage = false, commit = false)
        } else {
            val first = s.chapters.first().ordinal
            showChapter(first, BookProgress(first, 0, 0), preferLastPage = false, commit = true)
        }
    }

    fun nextChapter(ordinal: Int) {
        val s = _state.value
        val index = s.chapters.indexOfFirst { it.ordinal == ordinal }
        if (index < 0) return
        if (index + 1 < s.chapters.size) {
            val next = s.chapters[index + 1]
            showChapter(next.ordinal, BookProgress(next.ordinal, 0, 0), preferLastPage = false, commit = true)
        } else {
            chapterJob?.cancel()
            generation++
            _state.update {
                it.copy(
                    place = ReaderPlace.END,
                    chapterOrdinal = null,
                    chapter = null,
                    chapterLoading = false,
                    chapterError = false,
                    anchor = null,
                    preferLastPage = false,
                )
            }
        }
    }

    fun prevChapter(ordinal: Int) {
        val s = _state.value
        val index = s.chapters.indexOfFirst { it.ordinal == ordinal }
        if (index <= 0) {
            openCover()
            return
        }
        val previous = s.chapters[index - 1]
        showChapter(previous.ordinal, null, preferLastPage = true, commit = true)
    }

    fun prevFromEnd() {
        val last = _state.value.chapters.lastOrNull() ?: return
        showChapter(last.ordinal, null, preferLastPage = true, commit = true)
    }

    fun jumpToChapter(ordinal: Int) {
        if (_state.value.chapters.none { it.ordinal == ordinal }) return
        showChapter(ordinal, BookProgress(ordinal, 0, 0), preferLastPage = false, commit = true)
    }

    fun openCover() {
        chapterJob?.cancel()
        generation++
        _state.update {
            it.copy(
                place = ReaderPlace.COVER,
                chapterOrdinal = null,
                chapter = null,
                chapterLoading = false,
                chapterError = false,
                anchor = null,
                preferLastPage = false,
            )
        }
    }

    fun retryChapter() {
        val s = _state.value
        if (s.place != ReaderPlace.CHAPTER || s.chapterLoading) return
        val ordinal = s.chapterOrdinal ?: return
        showChapter(
            ordinal = ordinal,
            anchor = s.anchor,
            preferLastPage = s.preferLastPage,
            commit = !s.preferLastPage && s.anchor != null,
        )
    }

    /** Confirms a page turn within the current chapter and writes PROGRESS. */
    fun onPageSettled(anchor: BookProgress) {
        val s = _state.value
        if (s.place != ReaderPlace.CHAPTER || s.chapter?.ordinal != anchor.ordinal) return
        _state.update { it.copy(anchor = anchor, preferLastPage = false) }
        persist(anchor)
    }

    /** Confirms the last page after entering a chapter from the end or the next chapter. */
    fun onLastPageSettled(anchor: BookProgress) {
        val s = _state.value
        if (s.place != ReaderPlace.CHAPTER || s.chapter?.ordinal != anchor.ordinal) return
        if (!s.preferLastPage) return
        _state.update { it.copy(anchor = anchor, preferLastPage = false) }
        persist(anchor)
    }

    fun dismissProgressError() {
        _state.update { it.copy(progressFailed = false) }
    }

    private fun showChapter(
        ordinal: Int,
        anchor: BookProgress?,
        preferLastPage: Boolean,
        commit: Boolean,
    ) {
        chapterJob?.cancel()
        val request = ++generation
        _state.update {
            it.copy(
                place = ReaderPlace.CHAPTER,
                chapterOrdinal = ordinal,
                chapter = null,
                chapterLoading = true,
                chapterError = false,
                anchor = anchor,
                preferLastPage = preferLastPage,
                navigationId = it.navigationId + 1,
            )
        }
        chapterJob = viewModelScope.launch {
            val loaded = try {
                repository.readingChapter(bookId, ordinal)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (request != generation) return@launch
            if (loaded == null) {
                _state.update { it.copy(chapterLoading = false, chapterError = true) }
                return@launch
            }
            _state.update { it.copy(chapter = loaded, chapterLoading = false, chapterError = false) }
            if (commit && !preferLastPage && anchor != null) persist(anchor)
        }
    }

    private fun persist(anchor: BookProgress) {
        _state.update { it.copy(savedProgress = anchor) }
        progressWrites.trySend(anchor)
    }

    companion object {
        fun factory(
            repository: DiaryRepository,
            bookId: String,
            initialOrdinal: Int?,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(ReaderViewModel::class.java)) {
                    return ReaderViewModel(repository, bookId, initialOrdinal) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }
}
