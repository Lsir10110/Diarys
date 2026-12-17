package dev.localdiary.app.domain.model

import java.time.LocalDate

/** Lightweight shelf projection: only book metadata and counts. */
data class BookSummary(
    val id: String,
    val title: String,
    val cover: String,
    val createdMs: Long,
    val chapterCount: Int,
    val imageCount: Int,
)

/** One chapter in a book's table of contents. Never contains the full body. */
data class BookChapterSummary(
    val id: String,
    val ordinal: Int,
    val sourceId: String?,
    val diaryDate: LocalDate,
    val minute: Int,
    val title: String,
    val preview: String,
    val imageCount: Int,
)

data class BookProgress(
    val ordinal: Int,
    val block: Int,
    val offset16: Int,
)

data class BookDetail(
    val summary: BookSummary,
    val chapters: List<BookChapterSummary>,
    val progress: BookProgress? = null,
    val bookmark: BookProgress? = null,
)

/** Active formal entry available to the book picker. */
data class BookCandidate(
    val entryId: String,
    val diaryDate: LocalDate,
    val minute: Int,
    val revision: Long,
    val title: String,
    val preview: String,
    val imageCount: Int,
    val thumb: String? = null,
)

data class BookPickQuery(
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val tag: String? = null,
)

/** Stable ascending cursor for the book picker (date, minute, id). */
data class BookCursor(
    val diaryDate: LocalDate,
    val minute: Int,
    val entryId: String,
)

data class BookPickPage(
    val items: List<BookCandidate>,
    val next: BookCursor? = null,
)

/** Snapshot reference captured by the picker. */
data class BookEntryRef(
    val entryId: String,
    val revision: Long,
)

data class BookSpec(
    val title: String,
    val cover: String,
    val entries: List<BookEntryRef>,
)

sealed interface BookValidationError {
    data object EmptySelection : BookValidationError
    data object TooManyEntries : BookValidationError
    data object DuplicateEntry : BookValidationError
    data object InvalidTitle : BookValidationError
    data object InvalidCover : BookValidationError
    data class ImageMissing(val entryIds: List<String>) : BookValidationError
    data class EntriesChanged(val entryIds: List<String>) : BookValidationError
}

sealed interface BookCreateResult {
    data class Success(val bookId: String) : BookCreateResult
    data class Invalid(val error: BookValidationError) : BookCreateResult
    data class Failure(val cause: Throwable) : BookCreateResult
}

sealed interface BookUpdateResult {
    data object Success : BookUpdateResult
    data class Invalid(val error: BookValidationError) : BookUpdateResult
    data object NotFound : BookUpdateResult
    data class Failure(val cause: Throwable) : BookUpdateResult
}
