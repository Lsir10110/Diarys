package dev.localdiary.app.data.repo

import dev.localdiary.app.domain.model.PurgePlan
import dev.localdiary.app.domain.model.TrashItem
import dev.localdiary.app.domain.model.TrashResult
import dev.localdiary.app.domain.model.Entry
import dev.localdiary.app.domain.model.EntryDraftInput
import dev.localdiary.app.domain.model.EntrySummary
import dev.localdiary.app.domain.model.SaveEntryResult
import dev.localdiary.app.domain.model.TimelineCursor
import dev.localdiary.app.domain.model.Draft
import dev.localdiary.app.domain.model.DraftCommitResult
import dev.localdiary.app.domain.model.DraftDiscardResult
import dev.localdiary.app.domain.model.DraftSaveResult
import dev.localdiary.app.domain.model.DraftSnapshot
import dev.localdiary.app.domain.model.DraftSummary
import dev.localdiary.app.domain.model.OpenDraftResult
import dev.localdiary.app.domain.model.ImageSource
import dev.localdiary.app.domain.model.ImageInsertion
import dev.localdiary.app.domain.model.ImageAttachResult
import dev.localdiary.app.domain.model.EntryQuery
import dev.localdiary.app.domain.model.BookCandidate
import dev.localdiary.app.domain.model.BookCreateResult
import dev.localdiary.app.domain.model.BookCursor
import dev.localdiary.app.domain.model.BookDetail
import dev.localdiary.app.domain.model.BookPickPage
import dev.localdiary.app.domain.model.BookPickQuery
import dev.localdiary.app.domain.model.BookSpec
import dev.localdiary.app.domain.model.BookSummary
import dev.localdiary.app.domain.model.BookUpdateResult
import dev.localdiary.app.domain.model.BookProgress
import dev.localdiary.app.domain.model.ProgressSaveResult
import dev.localdiary.app.domain.model.ReadingChapter
import java.time.YearMonth
import java.time.LocalDate

interface DiaryRepository {
    suspend fun timeline(cursor: TimelineCursor?): List<EntrySummary>

    suspend fun search(query: EntryQuery, skip: Int): List<EntrySummary>
    suspend fun month(month: YearMonth): Map<LocalDate, Int>
    suspend fun activeTags(): List<String>
    suspend fun places(): List<String>
    suspend fun setFavorite(id: String, revision: Long, value: Boolean): Boolean

    suspend fun trash(id: String, revision: Long): TrashResult
    suspend fun trashed(limit: Int): List<TrashItem>
    suspend fun trashedEntry(id: String): Entry?
    suspend fun restore(id: String, revision: Long): TrashResult
    suspend fun planPurge(sourceId: String?): PurgePlan
    suspend fun purge(plan: PurgePlan): TrashResult

    suspend fun getEntry(id: String): Entry?

    suspend fun createEntry(draft: EntryDraftInput): SaveEntryResult

    suspend fun updateEntry(
        id: String,
        expectedRevision: Long,
        draft: EntryDraftInput,
    ): SaveEntryResult

    suspend fun openDraft(entryId: String?, date: LocalDate): OpenDraftResult

    suspend fun openDraftById(draftId: String): OpenDraftResult

    suspend fun drafts(): List<DraftSummary>

    suspend fun flushDraft(
        draftId: String,
        expectedRevision: Long,
        snapshot: DraftSnapshot,
    ): DraftSaveResult

    suspend fun attachImage(
        draftId: String,
        expectedRevision: Long,
        snapshot: DraftSnapshot,
        target: ImageInsertion? = null,
        source: ImageSource,
    ): ImageAttachResult

    suspend fun commitDraft(draftId: String, expectedRevision: Long): DraftCommitResult

    suspend fun saveDraftAsNew(draftId: String, expectedRevision: Long): DraftCommitResult

    suspend fun discardDraft(draftId: String, expectedRevision: Long): DraftDiscardResult

    suspend fun books(): List<BookSummary>

    suspend fun book(bookId: String): BookDetail?

    suspend fun bookCandidate(entryId: String): BookCandidate?

    suspend fun bookCandidates(
        query: BookPickQuery,
        after: BookCursor?,
        limit: Int,
    ): BookPickPage

    suspend fun createBook(spec: BookSpec): BookCreateResult

    suspend fun renameBook(bookId: String, title: String): BookUpdateResult

    suspend fun deleteBook(bookId: String): BookUpdateResult

    suspend fun readingChapter(bookId: String, ordinal: Int): ReadingChapter?

    suspend fun saveProgress(bookId: String, progress: BookProgress): ProgressSaveResult

    /** Stores (or replaces) the book's single bookmark. Independent of PROGRESS. */
    suspend fun saveBookmark(bookId: String, progress: BookProgress): ProgressSaveResult

    /** Removes the book's bookmark if present. Independent of PROGRESS. */
    suspend fun clearBookmark(bookId: String): ProgressSaveResult
}
