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

enum class BookmarkNotice { SAVED, REMOVED, FAILED }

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
    /** Prefetched neighbor chapters used as the paper on the other side of a boundary turn. */
    val previousChapter: ReadingChapter? = null,
    val nextChapter: ReadingChapter? = null,
    val anchor: BookProgress? = null,
    val preferLastPage: Boolean = false,
    val savedProgress: BookProgress? = null,
    val progressFailed: Boolean = false,
    /** The book's single BOOKMARK anchor; independent of PROGRESS. */
    val bookmark: BookProgress? = null,
    val bookmarkNotice: BookmarkNotice? = null,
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
    private var prefetchJob: Job? = null
    private var bookmarkJob: Job? = null
    private var generation = 0
    private val progressWrites = Channel<BookProgress>(Channel.CONFLATED)
    private val chapterCache = object : LinkedHashMap<Int, ReadingChapter>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ReadingChapter>?): Boolean =
            size > MAX_CACHED_CHAPTERS
    }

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
        cancelReading()
        chapterCache.clear()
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
            val bookmark = detail.bookmark?.takeIf { anchor -> chapters.any { it.ordinal == anchor.ordinal } }
            if (chapters.isEmpty()) {
                _state.value = ReaderUiState(
                    loading = false,
                    book = detail.summary,
                    chapters = chapters,
                    place = ReaderPlace.END,
                    savedProgress = saved,
                    bookmark = bookmark,
                )
                return@launch
            }
            _state.value = ReaderUiState(
                loading = false,
                book = detail.summary,
                chapters = chapters,
                place = ReaderPlace.COVER,
                savedProgress = saved,
                bookmark = bookmark,
            )
            val requested = initialOrdinal
            val requestedValid = requested != null && chapters.any { it.ordinal == requested }
            when {
                requestedValid -> showChapter(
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
            cancelReading()
            generation++
            _state.update {
                it.copy(
                    place = ReaderPlace.END,
                    chapterOrdinal = null,
                    chapter = null,
                    chapterLoading = false,
                    chapterError = false,
                    previousChapter = null,
                    nextChapter = null,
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
        cancelReading()
        generation++
        _state.update {
            it.copy(
                place = ReaderPlace.COVER,
                chapterOrdinal = null,
                chapter = null,
                chapterLoading = false,
                chapterError = false,
                previousChapter = null,
                nextChapter = null,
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

    /** Stores or replaces the book's bookmark at the current page's start anchor. */
    fun saveBookmark(anchor: BookProgress) {
        val s = _state.value
        if (s.bookmark == anchor) return
        bookmarkJob?.cancel()
        bookmarkJob = viewModelScope.launch {
            val result = try {
                repository.saveBookmark(bookId, anchor)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ProgressSaveResult.Failure(e)
            }
            if (result is ProgressSaveResult.Success) {
                _state.update { it.copy(bookmark = anchor, bookmarkNotice = BookmarkNotice.SAVED) }
            } else {
                _state.update { it.copy(bookmarkNotice = BookmarkNotice.FAILED) }
            }
        }
    }

    fun clearBookmark() {
        bookmarkJob?.cancel()
        bookmarkJob = viewModelScope.launch {
            val result = try {
                repository.clearBookmark(bookId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ProgressSaveResult.Failure(e)
            }
            if (result is ProgressSaveResult.Success) {
                _state.update { it.copy(bookmark = null, bookmarkNotice = BookmarkNotice.REMOVED) }
            } else {
                _state.update { it.copy(bookmarkNotice = BookmarkNotice.FAILED) }
            }
        }
    }

    fun dismissBookmarkNotice() {
        _state.update { it.copy(bookmarkNotice = null) }
    }

    private fun showChapter(
        ordinal: Int,
        anchor: BookProgress?,
        preferLastPage: Boolean,
        commit: Boolean,
    ) {
        cancelReading()
        val request = ++generation
        val cached = cachedChapter(ordinal)
        val (previous, next) = neighborPreviews(ordinal)
        if (cached != null) {
            // The chapter was prefetched as the paper on the other side of a
            // turn: show it immediately so a boundary turn lands without a spinner.
            _state.update {
                it.copy(
                    place = ReaderPlace.CHAPTER,
                    chapterOrdinal = ordinal,
                    chapter = cached,
                    chapterLoading = false,
                    chapterError = false,
                    previousChapter = previous,
                    nextChapter = next,
                    anchor = anchor,
                    preferLastPage = preferLastPage,
                    navigationId = it.navigationId + 1,
                )
            }
            if (commit && !preferLastPage && anchor != null) persist(anchor)
            prefetchNeighbors(ordinal, request)
            return
        }
        _state.update {
            it.copy(
                place = ReaderPlace.CHAPTER,
                chapterOrdinal = ordinal,
                chapter = null,
                chapterLoading = true,
                chapterError = false,
                previousChapter = previous,
                nextChapter = next,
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
            chapterCache[loaded.ordinal] = loaded
            _state.update {
                it.copy(
                    chapter = loaded,
                    chapterLoading = false,
                    chapterError = false,
                    previousChapter = cachedChapterOrNull(ordinal - 1),
                    nextChapter = cachedChapterOrNull(ordinal + 1),
                )
            }
            if (commit && !preferLastPage && anchor != null) persist(anchor)
            prefetchNeighbors(ordinal, request)
        }
    }

    private fun cancelReading() {
        chapterJob?.cancel()
        chapterJob = null
        prefetchJob?.cancel()
        prefetchJob = null
    }

    private fun cachedChapterOrNull(ordinal: Int): ReadingChapter? = chapterCache[ordinal]?.also {
        chapterCache[ordinal] = it
    }

    private fun cachedChapter(ordinal: Int): ReadingChapter? {
        val chapter = chapterCache[ordinal] ?: return null
        // Touch the entry so it is not the eldest when the prefetch adds more.
        chapterCache[ordinal] = chapter
        return chapter
    }

    private fun neighborPreviews(ordinal: Int): Pair<ReadingChapter?, ReadingChapter?> =
        cachedChapterOrNull(ordinal - 1) to cachedChapterOrNull(ordinal + 1)

    /** Loads the chapters just before and after [ordinal] so boundary turns can draw them. */
    private fun prefetchNeighbors(ordinal: Int, request: Int) {
        val ordinals = _state.value.chapters.map { it.ordinal }.toSet()
        val targets = listOf(ordinal - 1, ordinal + 1).filter { it in ordinals && chapterCache[it] == null }
        if (targets.isEmpty()) return
        prefetchJob = viewModelScope.launch {
            for (target in targets) {
                // Keep the current chapter's slot: trim the cache back to the budget
                // before the new layout competes for it.
                val loaded = try {
                    repository.readingChapter(bookId, target)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                } ?: continue
                chapterCache[target] = loaded
                if (request != generation) return@launch
                val current = _state.value
                if (current.chapterOrdinal != ordinal) return@launch
                _state.update {
                    it.copy(
                        previousChapter = if (target == ordinal - 1) loaded else it.previousChapter,
                        nextChapter = if (target == ordinal + 1) loaded else it.nextChapter,
                    )
                }
            }
        }
    }

    private fun persist(anchor: BookProgress) {
        _state.update { it.copy(savedProgress = anchor) }
        progressWrites.trySend(anchor)
    }

    companion object {
        const val MAX_CACHED_CHAPTERS = 3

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
