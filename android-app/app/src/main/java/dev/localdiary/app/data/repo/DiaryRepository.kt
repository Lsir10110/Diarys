package dev.localdiary.app.data.repo

import dev.localdiary.app.domain.model.Entry
import dev.localdiary.app.domain.model.EntryDraftInput
import dev.localdiary.app.domain.model.EntrySummary
import dev.localdiary.app.domain.model.SaveEntryResult
import dev.localdiary.app.domain.model.TimelineCursor

interface DiaryRepository {
    suspend fun timeline(cursor: TimelineCursor?): List<EntrySummary>

    suspend fun getEntry(id: String): Entry?

    suspend fun createEntry(draft: EntryDraftInput): SaveEntryResult

    suspend fun updateEntry(
        id: String,
        expectedRevision: Long,
        draft: EntryDraftInput,
    ): SaveEntryResult
}
